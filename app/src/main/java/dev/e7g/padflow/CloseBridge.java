package dev.e7g.padflow;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.AnimatorSet;
import android.animation.ValueAnimator;
import android.app.ActivityManager.RunningTaskInfo;
import android.graphics.Rect;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Choreographer;
import android.view.SurfaceControl;
import de.robv.android.xposed.XC_MethodHook;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.util.List;
import static de.robv.android.xposed.XposedHelpers.*;

/** Hand an upward release into the existing clover close transition.
 * No second transition, delayed task removal or per-frame system hooks. */
final class CloseBridge implements Runnable {
    private static final String HOST="com.android.wm.shell.desktopmode.CloseDesktopTaskTransitionHandler";
    private static final String KEY="dev.e7g.padflow.close";
    private Class<?> update;
    private MethodHandle vsync;
    private boolean ready;
    private Handler owner;
    private CloseTrack pending;
    private Primer primer;

    void install(ClassLoader loader,ShellHandoff handoff) {
        try {
            update=findClass(HOST+"$createAlphaCloseAnimation$1$1",loader);
            findField(update,"$change");
            findField(update,"$r8$classId");
            findField(ValueAnimator.class,"mUpdateListeners");
            vsync=MethodHandles.lookup().unreflect(findMethodExact(Choreographer.class,"getVsyncId"));
            Class<?> runner=findClass(HOST+"$startAnimation$3",loader);
            findField(runner,"$animations");
            findAndHookMethod(runner,"run",new XC_MethodHook(){
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    try {
                        for (Object a:(List<?>)getObjectField(p.thisObject,"$animations"))
                            if (a instanceof AnimatorSet set && !set.isStarted()) adapt(set);
                    } catch (Throwable e) { ShellEntry.report(e); }
                }
            });
            findAndHookMethod(HOST,loader,"startAnimation",IBinder.class,"android.window.TransitionInfo",
                    SurfaceControl.Transaction.class,SurfaceControl.Transaction.class,
                    "com.android.wm.shell.transition.Transitions$TransitionFinishCallback",new XC_MethodHook(){
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    if (pending==null || Looper.myLooper()!=owner.getLooper()) return;
                    try {
                        if ((int)callMethod(p.args[1],"getType")!=2) return;
                        for (Object c:(List<?>)callMethod(p.args[1],"getChanges")) {
                            if ((int)callMethod(c,"getMode")!=2 ||
                                    !(callMethod(c,"getTaskInfo") instanceof RunningTaskInfo info) ||
                                    info.taskId!=pending.pose.id) continue;
                            CloseTrack track=pending;
                            ClosePose a=track.pose;
                            run();
                            Rect r=(Rect)callMethod(c,"getStartAbsBounds");
                            if (getIntField(info,"displayId")!=0 || (int)callMethod(info,"getWindowingMode")!=5 ||
                                    (int)callMethod(info,"getActivityType")!=1 || (boolean)callMethod(info,"hasParentTask") ||
                                    !a.matches(info.taskId,getIntField(info,"userId"),getObjectField(info,"token"),
                                            r.left,r.top,r.width(),r.height(),SystemClock.elapsedRealtime())) return;
                            SurfaceControl leash=(SurfaceControl)callMethod(c,"getLeash");
                            if (!leash.isValid()) return;
                            // Weak attachment to this exact Change, not a task-id
                            // lookup on the animation thread.
                            setAdditionalInstanceField(c,KEY,track);
                            SurfaceControl.Transaction start=(SurfaceControl.Transaction)p.args[2];
                            apply(start,leash,track);
                            handoff.parkedClose(p.args[1],start,a);
                            return;
                        }
                    } catch (Throwable e) { ShellEntry.report(e); }
                }
            });
            ready=true;
        } catch (Throwable e) { ShellEntry.report(e); }
    }

    static void apply(SurfaceControl.Transaction tx,SurfaceControl leash,CloseTrack track) {
        ClosePose a=track.pose;
        float f=track.geometry(0),s=a.scale(f);
        tx.setPosition(leash,a.x(f),a.y(f)).setScale(leash,s,s).setAlpha(leash,1-track.fade(0));
    }

    CloseTrack offer(Handler shell,RunningTaskInfo info,Object token,Rect bounds,Motion m) {
        if (!ready || shell.getLooper()!=Looper.myLooper() || m.mode!=Motion.Mode.NORMAL ||
                m.scaleX()!=m.scale || bounds.width()!=m.w || bounds.height()!=m.h) return null;
        ClosePose a=new ClosePose(info.taskId,getIntField(info,"userId"),token,
                SystemClock.elapsedRealtime(),bounds.left,bounds.top,m);
        if (!a.valid() || pending!=null || !shell.postDelayed(this,750)) return null;
        owner=shell;
        return pending=new CloseTrack(a,System.nanoTime(),ValueAnimator.getDurationScale());
    }

    void cancel(int id) {
        if (pending!=null && pending.pose.id==id) run();
    }

    void startLead(CloseTrack track,Object decor,SurfaceControl task) {
        if (pending!=track || primer!=null) return;
        try {
            Handler anim=ShellEntry.animationHandler(decor);
            primer=new Primer(track,task);
            if (!anim.post(primer)) stopLead(track);
        } catch (Throwable e) {
            stopLead(track);
            ShellEntry.report(e);
        }
    }

    void stopLead(CloseTrack track) {
        if (pending!=track) return;
        if (primer!=null) primer.stop();
        else track.seal();
        primer=null;
    }

    @Override public void run() {
        if (pending!=null) stopLead(pending);
        if (owner!=null) owner.removeCallbacks(this);
        pending=null; owner=null;
    }

    // Submitting the WCT can block Shell's task looper. Prime on the same
    // animation looper as the host animator, never on a private thread.
    // The gate covers both advance and apply: after stop returns neither a
    // stale callback nor a late post can write over Shell or a recovery.
    private static final class Primer implements Runnable,Choreographer.VsyncCallback {
        private final CloseTrack track;
        private SurfaceControl task;
        private SurfaceControl.Transaction tx;

        Primer(CloseTrack track,SurfaceControl task) {
            this.track=track; this.task=task;
        }

        synchronized void stop() {
            track.seal();
            task=null;
            if (tx!=null) { tx.close(); tx=null; }
        }

        @Override public synchronized void run() {
            if (task==null) return;
            try {
                if (track.waiting()) Choreographer.getInstance().postVsyncCallback(this);
                else stop();
            } catch (Throwable e) { stop(); ShellEntry.report(e); }
        }

        @Override public synchronized void onVsync(Choreographer.FrameData pulse) {
            if (task==null) return;
            try {
                if (!task.isValid()) { stop(); return; }
                if (track.advance(pulse.getFrameTimeNanos())) {
                    if (tx==null) tx=new SurfaceControl.Transaction();
                    apply(tx,task,track);
                    long id=pulse.getPreferredFrameTimeline().getVsyncId();
                    if (id>=0) tx.setFrameTimeline(id);
                    tx.apply();
                }
                run();
            } catch (Throwable e) { stop(); ShellEntry.report(e); }
        }
    }

    private ValueAnimator.AnimatorUpdateListener listener(ValueAnimator a,int branch) {
        if (!(getObjectField(a,"mUpdateListeners") instanceof List<?> list) || list.size()!=1) return null;
        Object l=list.get(0);
        return update.isInstance(l) && getIntField(l,"$r8$classId")==branch ?
                (ValueAnimator.AnimatorUpdateListener)l : null;
    }

    private void adapt(AnimatorSet set) {
        List<Animator> pair=set.getChildAnimations();
        if (pair.size()!=2 || !(pair.get(0) instanceof ValueAnimator bounds) ||
                !(pair.get(1) instanceof ValueAnimator fade) || bounds.getDuration()!=200 ||
                fade.getDuration()!=100 || bounds.isStarted() || fade.isStarted()) return;
        ValueAnimator.AnimatorUpdateListener old=listener(bounds,1),alpha=listener(fade,0);
        if (old==null || alpha==null) return;
        Object c=getObjectField(old,"$change");
        if (c!=getObjectField(alpha,"$change") ||
                !(removeAdditionalInstanceField(c,KEY) instanceof CloseTrack track)) return;
        SurfaceControl leash=(SurfaceControl)callMethod(c,"getLeash");
        if (!leash.isValid()) return;
        // The start transaction and both interpolators agree at local time
        // zero. Keep Shell's alpha writer, finish callback and cancellation.
        Writer writer=new Writer(leash,track.pose,old,vsync);
        bounds.addListener(writer);
        bounds.setDuration(track.remaining());
        fade.setDuration(track.remaining());
        bounds.setInterpolator(track::geometry);
        fade.setInterpolator(track::fade);
        bounds.addUpdateListener(writer);
        bounds.removeUpdateListener(old);
    }

    private static final class Writer extends AnimatorListenerAdapter implements ValueAnimator.AnimatorUpdateListener {
        private final SurfaceControl leash;
        private final ClosePose pose;
        private final ValueAnimator.AnimatorUpdateListener fallback;
        private final MethodHandle vsync;
        private final SurfaceControl.Transaction tx=new SurfaceControl.Transaction();
        private boolean done;

        Writer(SurfaceControl leash,ClosePose pose,ValueAnimator.AnimatorUpdateListener fallback,MethodHandle vsync) {
            this.leash=leash; this.pose=pose; this.fallback=fallback; this.vsync=vsync;
        }

        @Override public void onAnimationUpdate(ValueAnimator animator) {
            if (!leash.isValid()) return;
            if (!done) {
                try {
                    float f=animator.getAnimatedFraction(),s=pose.scale(f);
                    long id=(long)vsync.invokeExact(Choreographer.getInstance());
                    tx.setPosition(leash,pose.x(f),pose.y(f)).setScale(leash,s,s);
                    if (id>=0) tx.setFrameTimeline(id);
                    tx.apply();
                    return;
                } catch (Throwable e) {
                    onAnimationEnd(animator);
                    ShellEntry.report(e);
                }
            }
            fallback.onAnimationUpdate(animator);
        }

        @Override public void onAnimationEnd(Animator a) {
            if (!done) { done=true; tx.close(); }
        }
    }
}
