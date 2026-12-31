package dev.e7g.padflow;

import android.animation.Animator;
import android.animation.AnimatorSet;
import android.animation.ValueAnimator;
import android.app.ActivityManager.RunningTaskInfo;
import android.content.Context;
import android.graphics.PointF;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.os.Looper;
import android.os.SystemClock;
import android.os.UserHandle;
import android.util.DisplayMetrics;
import android.view.SurfaceControl;
import de.robv.android.xposed.XC_MethodHook;
import java.lang.ref.WeakReference;
import static de.robv.android.xposed.XposedHelpers.*;

/** clover sends TO_FRONT freeform launches to Trebuchet, not necessarily to
 * EnterDesktopTaskAnimator. Adapt only the new animator's geometry and easing. No
 * extra surface transaction. Continue a submitted card's spring on the host animator. */
final class RemoteDock {
    private static final String HELPER="com.android.launcher3.desktop.DesktopAppLaunchAnimatorHelper";
    private static final String ANIM="com.android.wm.shell.shared.animation.WindowAnimator";
    private static volatile DockLaunch pending;
    private static boolean installed;
    private static long generation;
    // The bound chip and its observer own the preview, not this process-wide hook.
    private static WeakReference<CardBridge> preview=new WeakReference<>(null);
    private static float submitted;

    private static float stopPreview() {
        CardBridge active=preview.get();
        return active!=null ? active.stop() : submitted;
    }

    private static float consume() {
        float phase=stopPreview();
        pending=null; submitted=0; generation++;
        return phase;
    }
    // Consuming the matching animator advances generation but does not
    // supersede the launch. New input, another request or an abort does.
    private static long selection;
    static long selection() { return selection; }
    private static WeakReference<LiftSnapshot> landing=new WeakReference<>(null);

    static void pin(DockLaunch launch,LiftSnapshot cover) {
        if (cover==null) LiftSnapshot.coverStep(-1);
        else if (!current(launch)) LiftSnapshot.coverStep(-2);
        else if (cover.pin(launch)) {
            landing=new WeakReference<>(cover);
            LiftSnapshot.coverStep(2);
        } else LiftSnapshot.coverStep(-3);
    }

    private static void supersede() {
        selection++;
        LiftSnapshot last=landing.get();
        landing.clear();
        if (last!=null) last.unpin();
    }

    static void clear() { supersede(); consume(); }

    static boolean idle() {
        return installed && pending==null && preview.get()==null;
    }

    static void preview(DockLaunch a,OverviewEntry.Chip chip,CardOrigin source,CardBridge early) {
        if (!current(a) || !a.fromCard) return;
        if (early!=null && early.adopt(a)) {
            preview=new WeakReference<>(early);
            return;
        }
        if (early!=null) early.stop();
        preview=new WeakReference<>(CardBridge.begin(chip,a,source,null));
    }

    static void detach(CardBridge owner,float phase) {
        if (preview.get()==owner) { preview.clear(); submitted=phase; }
    }
    static long generation() { return generation; }

    static boolean current(DockLaunch a) { return a!=null && a==pending; }

    static DockLaunch arm(int task,int side,int sw,int sh,float d,int x,int y,int w,int h,
                          int rotation,CardOrigin source) {
        supersede();
        stopPreview();
        submitted=0;
        pending=installed ? DockLaunch.plan(task,side,sw,sh,d,x,y,w,h,rotation,
                SystemClock.elapsedRealtime(),source) : null;
        return pending;
    }

    static void install(ClassLoader loader) {
        Class<?> helper=findClass(HELPER,loader);
        Class<?> anim=findClass(ANIM,loader);
        Class<?> def=findClass(ANIM+"$BoundsAnimationParams",loader);
        Class<?> change=findClass("android.window.TransitionInfo$Change",loader);
        Object unminimize=getStaticObjectField(findClass(
                "com.android.launcher3.desktop.DesktopAppLaunchTransition$AppLaunchType",loader),"UNMINIMIZE");
        RemoteDock scope=new RemoteDock();
        SideRelay side=new SideRelay();
        try { side.install(loader); }
        catch (Throwable failure) { ShellEntry.report(failure); }
        findAndHookMethod(anim,"createBoundsAnimator",DisplayMetrics.class,def,change,
                SurfaceControl.Transaction.class,new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (Looper.myLooper()!=Looper.getMainLooper() || scope.change!=p.args[2] || scope.pose==null) return;
                try {
                    DockLaunch a=scope.pose;
                    Object old=p.args[1];
                    // The original parameters are a shared constant. Never mutate them.
                    Object copy=newInstance(def,callMethod(old,"getDurationMs"),0f,0f,a.fromScale,a.toScale,
                            callMethod(old,"getInterpolator"),callMethod(old,"getAnimBounds"));
                    p.setObjectExtra("pfDock",a);
                    p.args[1]=copy;
                } catch (Throwable e) { ShellEntry.report(e); }
            }
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (scope.change!=p.args[2] || p.hasThrowable() ||
                        !(p.getObjectExtra("pfDock") instanceof DockLaunch a) ||
                        !(p.getResult() instanceof ValueAnimator animator)) return;
                try {
                    animator.setObjectValues(new PointF(a.fromX,a.fromY),new PointF(a.toX,a.toY));
                    scope.bounds=animator;
                    scope.transaction=(SurfaceControl.Transaction)p.args[3];
                    if (a.tap!=null) {
                        SideTap tap=a.tap;
                        animator.setDuration(tap.remaining(SystemClock.uptimeMillis()));
                        animator.setInterpolator(u->u>=1 ? 1 : tap.launch(tap.progress(
                                android.view.animation.AnimationUtils.currentAnimationTimeMillis()),u));
                    } else if (a.fromCard) {
                        if (animator.getDuration()==300) {
                            float phase=scope.phase;
                            if (phase>0) animator.setDuration(CardFlight.remaining(phase));
                            CardOrigin.Tail tail=CardFlight.tail(phase);
                            animator.setInterpolator(tail::at);
                        }
                    }
                    if (a.expanding) OverviewEntry.stage(536870912,"remote expansion");
                    else OverviewEntry.stage(134217728,a.fromCard ? "remote card corner" : "remote corner");
                } catch (Throwable e) { ShellEntry.report(e); }
            }
        });
        findAndHookMethod(helper,"createLaunchAnimator",change,SurfaceControl.Transaction.class,
                "kotlin.jvm.functions.Function1",boolean.class,new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (Looper.myLooper()!=Looper.getMainLooper() || (pending==null && !side.waiting()) || scope.change!=null ||
                        (boolean)p.args[3]) return;
                try {
                    Object item=p.args[0];
                    if (getObjectField(p.thisObject,"launchType")!=unminimize ||
                            !(callMethod(item,"getTaskInfo") instanceof RunningTaskInfo info)) return;
                    if (side.waiting()) {
                        DockLaunch landed=side.take((Context)getObjectField(p.thisObject,"context"),item,info,scope);
                        if (landed!=null) {
                            scope.pose=landed;
                            scope.change=item;
                            return;
                        }
                    }
                    if (pending==null || pending.task!=info.taskId) return;
                    DockLaunch a=pending;
                    if (!ShellEntry.eligible(info) || (boolean)callMethod(info,"hasParentTask") ||
                            getIntField(info,"userId")!=(int)callStaticMethod(UserHandle.class,"myUserId") ||
                            (int)callMethod(item,"getMode")!=3 || (int)callMethod(item,"getEndDisplayId")!=0) {
                        clear(); return;
                    }
                    Context ctx=(Context)getObjectField(p.thisObject,"context");
                    Rect r=(Rect)callMethod(item,"getEndAbsBounds");
                    int rotation=ctx.getSystemService(DisplayManager.class).getDisplay(0).getRotation();
                    if (!a.matches(info.taskId,rotation,r.left,r.top,
                            r.width(),r.height(),SystemClock.elapsedRealtime())) { clear(); return; }
                    CardBridge bridge=preview.get();
                    float start=bridge==null ? submitted : bridge.handoff();
                    pending=null; submitted=0; generation++;
                    scope.transfer=bridge;
                    scope.pose=a;
                    scope.phase=start;
                    scope.change=item;
                } catch (Throwable e) { ShellEntry.report(e); }
            }
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (Looper.myLooper()==Looper.getMainLooper() && scope.change==p.args[0]) {
                    try {
                        if (!p.hasThrowable() && p.getResult() instanceof AnimatorSet set) {
                            scope.trimStationaryBounds(set);
                            if (scope.art!=null && scope.join(set)) scope.art=null;
                            if (scope.transfer!=null && scope.bounds!=null &&
                                    set.getChildAnimations().contains(scope.bounds)) {
                                scope.transfer.follow(scope.bounds);
                                scope.transfer=null;
                            }
                        }
                    } catch (Throwable e) { ShellEntry.report(e); }
                    finally {
                        if (scope.transfer!=null) scope.transfer.stop();
                        if (scope.art!=null) scope.art.close();
                        scope.art=null; scope.path=null; scope.transaction=null; scope.hz=0;
                        scope.transfer=null;
                        scope.change=null;
                        scope.bounds=null;
                        scope.pose=null;
                        scope.phase=0;
                    }
                }
            }
        });
        installed=true;
    }

    private void trimStationaryBounds(AnimatorSet set) {
        if (pose==null || bounds==null || pose.fromCard || pose.expanding ||
                set.isStarted() || set.getStartDelay()!=0 || set.getDuration()!=-1) return;
        java.util.List<Animator> pair=set.getChildAnimations();
        if (pair.size()!=2 || pair.get(0)!=bounds || pair.get(1)==bounds ||
                !(pair.get(1) instanceof ValueAnimator alpha) ||
                bounds.isStarted() || alpha.isStarted() || bounds.getStartDelay()!=0 ||
                alpha.getStartDelay()!=0 || bounds.getRepeatCount()!=0 || alpha.getRepeatCount()!=0) return;
        long original=bounds.getDuration();
        long fade=alpha.getDuration();
        long duration=pose.boundsDuration(original,fade);
        if (duration!=original) {
            bounds.setDuration(duration);
            LiftSnapshot cover=landing.get();
            if (cover!=null) {
                cover.follow(pose,alpha);
                long paired=cover.coveredDuration(pose,original,fade);
                if (paired!=fade) {
                    // Bounds submits the alpha, so keep both clocks in step.
                    alpha.setDuration(paired);
                    bounds.setDuration(paired);
                }
            }
        }
        if (pose.pairedPull) {
            long adjusted=pose.fadeDuration(original,fade,ValueAnimator.getDurationScale());
            if (adjusted!=fade) alpha.setDuration(adjusted);
        }
    }

    private SideSurface.Linked art;
    private SideTap.Path path;
    private SurfaceControl.Transaction transaction;

    private float hz;
    void offer(SideSurface.Linked linked,SideTap.Path origin,float rate) {
        art=linked; path=origin; hz=rate;
    }

    // Only this exact, unstarted animator. A normal addUpdateListener would
    // run AFTER the host applies its transaction, shifting the art one frame.
    @SuppressWarnings("unchecked")
    private boolean join(AnimatorSet set) {
        if (pose.tap==null || bounds==null || transaction==null || set.isStarted() ||
                bounds.isStarted() || bounds.getDuration()<100 || bounds.getRepeatCount()!=0 ||
                !set.getChildAnimations().contains(bounds)) return false;
        Object list=getObjectField(bounds,"mUpdateListeners");
        if (!(list instanceof java.util.ArrayList<?> updates) || updates.size()!=1 ||
                !updates.get(0).getClass().getName().equals(ANIM+"$createBoundsAnimator$1$1") ||
                getObjectField(updates.get(0),"$transaction")!=transaction) return false;
        Follow link=new Follow(art,pose,path,transaction);
        fitLanding(set,link,updates.get(0));
        bounds.addListener(link);
        ((java.util.ArrayList<ValueAnimator.AnimatorUpdateListener>)updates).add(0,link);
        return true;
    }

    private void fitLanding(AnimatorSet set,Follow link,Object moving) {
        if (set.getStartDelay()!=0 || set.getDuration()!=-1 || bounds.getStartDelay()!=0 ||
                ValueAnimator.getDurationScale()!=1) return;
        java.util.List<Animator> pair=set.getChildAnimations();
        if (pair.size()!=2 || pair.get(0)!=bounds || pair.get(1)==bounds ||
                !(pair.get(1) instanceof ValueAnimator alpha) || alpha.isStarted() ||
                alpha.getStartDelay()!=0 || alpha.getRepeatCount()!=0) return;
        long now=SystemClock.uptimeMillis();
        SideTap.Landing tail=pose.tap.landing(now,hz,bounds.getDuration(),alpha.getDuration());
        if (tail==null) {
            long duration=pose.tap.lateBoundsDuration(now,hz,bounds.getDuration(),alpha.getDuration());
            if (duration!=bounds.getDuration()) {
                bounds.setDuration(duration);
                if (android.os.Trace.isEnabled())
                    android.os.Trace.setCounter("PadFlow.latePairMs",now-pose.tap.start);
            }
            return;
        }
        SideTap.Transfer transfer=new SideTap.Transfer(tail);
        link.batch=OpacityBatch.install(alpha,moving,change,transaction);
        bounds.setInterpolator(u->{
            link.raw=u;
            long tick=android.view.animation.AnimationUtils.currentAnimationTimeMillis();
            float value=transfer.progress(u,tick,SystemClock.uptimeMillis());
            link.provisional=transfer.localSeed(link.batch!=null);
            if (android.os.Trace.isEnabled())
                android.os.Trace.setCounter("PadFlow.transferMs",tick-tail.source().start-transfer.reservedMs());
            return value;
        });
        bounds.setDuration(tail.boundsDuration(now));
        if (android.os.Trace.isEnabled())
            android.os.Trace.setCounter("PadFlow.landingMs",now-pose.tap.start+bounds.getDuration());
    }

    // Only the exact, unstarted launcher pair sharing one leash and one
    // transaction. Do not change animator order, time, end or cancellation.
    // A mismatch always runs the original update, including the last one.
    private static final class OpacityBatch implements ValueAnimator.AnimatorUpdateListener {
        final SideTap.Opacity gate=new SideTap.Opacity();
        final SurfaceControl leash;
        final ValueAnimator.AnimatorUpdateListener original;

        private OpacityBatch(SurfaceControl leash,ValueAnimator.AnimatorUpdateListener original) {
            this.leash=leash;
            this.original=original;
        }

        @SuppressWarnings("unchecked")
        static OpacityBatch install(ValueAnimator alpha,Object moving,Object change,SurfaceControl.Transaction tx) {
            try {
                if (alpha.getDuration()!=100 ||
                        !(alpha.getInterpolator() instanceof android.view.animation.LinearInterpolator) ||
                        !(getObjectField(alpha,"mUpdateListeners") instanceof java.util.ArrayList<?> list) ||
                        list.size()!=1 || !(list.get(0) instanceof ValueAnimator.AnimatorUpdateListener fade) ||
                        !fade.getClass().getName().equals(HELPER+"$createLaunchAnimator$alphaAnimator$1$1") ||
                        getObjectField(fade,"$transaction")!=tx || getObjectField(fade,"$change")!=change ||
                        !(getObjectField(moving,"$leash") instanceof SurfaceControl leash) ||
                        !leash.isValid() || callMethod(change,"getLeash")!=leash) return null;
                OpacityBatch batch=new OpacityBatch(leash,fade);
                ((java.util.ArrayList<ValueAnimator.AnimatorUpdateListener>)list).set(0,batch);
                return batch;
            } catch (Throwable unsupported) { return null; }
        }

        void stage(float fraction,long duration,SurfaceControl.Transaction tx) {
            float a=gate.stage(fraction,duration);
            if (a<0) return;
            try { tx.setAlpha(leash,a); }
            catch (RuntimeException | LinkageError unavailable) { gate.stop(); }
        }

        @Override public void onAnimationUpdate(ValueAnimator alpha) {
            Object value=alpha.getAnimatedValue();
            boolean merged=gate.redundant(value instanceof Float f ? f : -1);
            if (!merged) original.onAnimationUpdate(alpha);
            if (android.os.Trace.isEnabled()) android.os.Trace.setCounter("PadFlow.mergedAlpha",merged ? 1 : 0);
        }
    }

    private static final class Follow extends android.animation.AnimatorListenerAdapter
            implements ValueAnimator.AnimatorUpdateListener {
        private final SideTap.Join fade=new SideTap.Join();
        private final SideTap.Paint paint=new SideTap.Paint();
        private final DockLaunch launch;
        private SideSurface.Linked art;
        private SurfaceControl.Transaction transaction;
        private boolean switched,provisional;
        private OpacityBatch batch;
        private float raw;

        Follow(SideSurface.Linked art,DockLaunch launch,SideTap.Path path,SurfaceControl.Transaction tx) {
            this.art=art; this.launch=launch; transaction=tx;
            paint.init(launch.width,launch.height,art.size,path.left(),path.top());
        }

        @Override public void onAnimationUpdate(ValueAnimator animator) {
            if (art==null) return;
            try {
                float progress=animator.getAnimatedFraction();
                long now=android.view.animation.AnimationUtils.currentAnimationTimeMillis();
                if ((!switched && (now-launch.tap.start>SideArrival.WAIT_MS ||
                        ValueAnimator.getDurationScale()!=1)) ||
                        !fade.advance(progress,now,animator.getDuration())) {
                    if (switched) transaction.setVisibility(art.panel,false);
                    release();
                    return;
                }
                // A synchronous seed may latch well before the first pulse.
                // The matching launch window is still transparent. Keep the
                // local animation running, with no change to either deadline.
                // The first real update switches both layers atomically.
                if (!switched && provisional) {
                    if (android.os.Trace.isEnabled()) android.os.Trace.setCounter("PF.tap.seed",1);
                    return;
                }
                fade.place(paint,launch.tap,launch.toX,launch.toY,progress);
                SideSurface.draw(transaction,art.panel,art.mark,paint);
                if (!switched) {
                    transaction.setVisibility(art.local,false).setVisibility(art.panel,true);
                    switched=true;
                    SideRelay.retireOnCommit(transaction,art.receipt);
                }
                if (batch!=null) batch.stage(raw,animator.getDuration(),transaction);
                // The next listener stamps and applies this same transaction.
            } catch (RuntimeException | LinkageError detached) { finish(); }
        }

        private void release() {
            art.close(); art=null; transaction=null;
        }
        private void finish() {
            if (art==null) return;
            if (switched) {
                try (SurfaceControl.Transaction hide=new SurfaceControl.Transaction()) {
                    hide.setVisibility(art.panel,false).apply();
                } catch (RuntimeException | LinkageError detached) { /* popup also detaches on exit */ }
            }
            release();
        }
        @Override public void onAnimationEnd(Animator animator) { finish(); }
        @Override public void onAnimationCancel(Animator animator) { finish(); }
    }

    private ValueAnimator bounds;
    private CardBridge transfer;
    private Object change;
    private DockLaunch pose;
    private float phase;
}
