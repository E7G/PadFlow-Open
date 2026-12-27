package dev.e7g.padflow;

import android.animation.ValueAnimator;
import android.app.ActivityManager.RunningTaskInfo;
import android.graphics.Point;
import android.graphics.Rect;
import android.os.IBinder;
import android.view.SurfaceControl;
import java.lang.ref.WeakReference;
import java.util.List;
import de.robv.android.xposed.XC_MethodHook;
import static de.robv.android.xposed.XposedHelpers.*;

/** clover's fullscreen CHANGE uses SizeChangeAnimation, not EnterDesktopTaskAnimator.
 * Bind only its synchronous first apply, under the exact requested transition. */
final class BarBridge {
    private static final String SHELL="com.android.wm.shell.";
    private record Scope(TaskWindow window,SurfaceControl leash,Object snapshot) {}
    private record Binding(WeakReference<Object> animation,WeakReference<SurfaceControl> leash,
                           BarPose pose,WeakReference<Object> snapshot,Rect crop) {}
    static volatile boolean installed;
    private final ShellHandoff owner;
    private Scope scope; // Shell thread only
    private volatile Binding active;

    BarBridge(ShellHandoff owner) { this.owner=owner; }

    private Scope match(Object binder,Object info) {
        TaskWindow w=owner.awaitingBarPose(binder);
        if (w==null || (int)callMethod(info,"getType")!=6) return null;
        List<?> list=(List<?>)callMethod(info,"getChanges");
        for (int i=0;i<list.size();i++) {
            Object c=list.get(i);
            RunningTaskInfo task=(RunningTaskInfo)callMethod(c,"getTaskInfo");
            if (task==null || (int)callMethod(c,"getMode")!=6 ||
                    (int)callMethod(c,"getStartRotation")!=(int)callMethod(c,"getEndRotation")) continue;
            Object snap=callMethod(c,"getSnapshot");
            SurfaceControl leash=(SurfaceControl)callMethod(c,"getLeash");
            if (snap!=null && leash!=null && leash.isValid() &&
                    w.matchesBarChange(task,(Rect)callMethod(c,"getStartAbsBounds"),
                        (Rect)callMethod(c,"getEndAbsBounds"),(Point)callMethod(c,"getEndRelOffset")))
                return new Scope(w,leash,snap);
        }
        return null;
    }

    void install(ClassLoader loader) {
        findAndHookMethod(SHELL+"animation.SizeChangeAnimation",loader,"apply",
                SurfaceControl.Transaction.class,SurfaceControl.class,SurfaceControl.class,
                float.class,new XC_MethodHook(){
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (p.hasThrowable()) return;
                Binding b=active;
                try {
                    float f=(float)p.args[3];
                    SurfaceControl leash=(SurfaceControl)p.args[1];
                    if (f==0 && owner.available() && scope!=null && scope.leash==leash &&
                            scope.snapshot==p.args[2]) {
                        TaskWindow w=scope.window;
                        scope=null;
                        if (b!=null && b.pose.accepts(0)) return;
                        BarPose pose=w.beginBarPose();
                        if (pose==null) return;
                        if (pose.drop!=null) android.util.Log.d("PadFlowBar","matched pull");
                        active=b=new Binding(new WeakReference<>(p.thisObject),
                                new WeakReference<>(leash),pose,new WeakReference<>(p.args[2]),
                                pose.drop==null ? null : new Rect(0,0,pose.drop.width(),pose.drop.height()));
                    }
                    if (b==null || b.animation.get()!=p.thisObject || b.leash.get()!=leash ||
                            !b.pose.accepts(f) || !leash.isValid()) return;
                    // Keep Shell's crossfade, clock, vsync and submission. A
                    // live pull already reached its destination. Do not play
                    // another fullscreen shrink across the same interval.
                    BarPose pose=b.pose;
                    SurfaceControl.Transaction tx=(SurfaceControl.Transaction)p.args[0];
                    if (pose.drop!=null) {
                        if (b.snapshot.get()!=p.args[2] ||
                                !(p.args[2] instanceof SurfaceControl snap) || !snap.isValid()) return;
                        float scale=pose.drop.zoom();
                        tx.setCrop(leash,b.crop).setScale(snap,scale,scale)
                                .setPosition(snap,pose.drop.offset(),0);
                    }
                    tx.setScale(leash,pose.sx(f),pose.sy(f)).setPosition(leash,pose.left(f),pose.top(f));
                } catch (Throwable failure) {
                    if (b!=null && b.animation.get()==p.thisObject) b.pose.cancel();
                    ShellEntry.report(failure);
                }
            }
        });
        findAndHookMethod(SHELL+"transition.DefaultTransitionHandler",loader,"startAnimation",
                IBinder.class,"android.window.TransitionInfo",SurfaceControl.Transaction.class,
                SurfaceControl.Transaction.class,SHELL+"transition.Transitions$TransitionFinishCallback",
                new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                owner.arrivals.observeAnimator(p.thisObject);
                if (!owner.available()) return;
                scope=null;
                Point held=null;
                try { held=owner.reorderGrab(p.args[1],(SurfaceControl.Transaction)p.args[2]); }
                catch (Throwable failure) { ShellEntry.report(failure); }
                try {
                    owner.preserveCovers((SurfaceControl.Transaction)p.args[2]);
                    Object copy=owner.sidebarChange(p.args[1],null,held);
                    if (copy!=null) {
                        p.setObjectExtra("pfSideOriginal",p.args[1]);
                        p.args[1]=copy;
                    }
                } catch (Throwable failure) { ShellEntry.report(failure); }
                try { scope=match(p.args[0],p.args[1]); }
                catch (Throwable failure) { ShellEntry.report(failure); }
            }
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (!owner.onShellThread()) return;
                scope=null;
                Object original=p.getObjectExtra("pfSideOriginal");
                if (original!=null) {
                    p.args[1]=original;
                    // Accepted animations keep their handles until finish.
                    if (p.hasThrowable() || !Boolean.TRUE.equals(p.getResult()))
                        owner.releaseSidebarCopy(original);
                }
                if (!owner.available() || p.hasThrowable() || !Boolean.TRUE.equals(p.getResult())) return;
                try { owner.rotationStarted(p.args[1]); }
                catch (Throwable failure) { ShellEntry.report(failure); }
            }
        });
        installed=true;
        // Optional clover optimization. Never change a shared duration scale
        // or shorten a CHANGE that still has distance to travel.
        try {
            findAndHookMethod(SHELL+"transition.WindowAnimation",loader,"start",new XC_MethodHook(){
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    Binding b=active;
                    if (b==null || b.pose.drop==null || !b.pose.accepts(0)) return;
                    try {
                        Object animation=b.animation.get();
                        SurfaceControl leash=b.leash.get();
                        if (animation==null || leash==null || !leash.isValid() ||
                                !(b.snapshot.get() instanceof SurfaceControl snap) || !snap.isValid() ||
                                !(getObjectField(p.thisObject,"mAnimator") instanceof ValueAnimator clock) ||
                                getObjectField(animation,"mAnimator")!=clock) return;
                        Object change=getObjectField(p.thisObject,"mChange");
                        if (change==null || callMethod(change,"getLeash")!=leash ||
                                callMethod(change,"getSnapshot")!=snap) return;
                        if (b.pose.shorten(clock.getDuration(),clock.getStartDelay(),
                                ValueAnimator.getDurationScale(),clock.isStarted())) {
                            clock.setDuration(BarPose.LANDED_MS);
                            android.util.Log.d("PadFlowBar","matched pull clock "+BarPose.LANDED_MS);
                        }
                    } catch (Throwable unsupported) { ShellEntry.report(unsupported); }
                }
            });
        } catch (Throwable unsupported) { ShellEntry.report(unsupported); }
    }
}
