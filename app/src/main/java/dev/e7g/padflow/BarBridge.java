package dev.e7g.padflow;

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
                           BarPose pose) {}
    private final ShellHandoff owner;
    private Scope scope; // Shell thread only
    private volatile Binding active;

    BarBridge(ShellHandoff owner) { this.owner=owner; }

    private Scope match(Object binder,Object info) {
        TaskWindow w=owner.awaitingBarMini(binder);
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
                        BarPose pose=w.beginBarMini();
                        if (pose==null) return;
                        active=b=new Binding(new WeakReference<>(p.thisObject),
                                new WeakReference<>(leash),pose);
                    }
                    if (b==null || b.animation.get()!=p.thisObject || b.leash.get()!=leash ||
                            !b.pose.accepts(f) || !leash.isValid()) return;
                    // Leave snapshot fade, crop, duration, vsync and submission to Shell.
                    BarPose pose=b.pose;
                    ((SurfaceControl.Transaction)p.args[0]).setScale(leash,pose.sx(f),pose.sy(f))
                            .setPosition(leash,pose.x*f,pose.y*f);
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
                try {
                    Object copy=owner.sidebarChange(p.args[1],null);
                    if (copy!=null) {
                        p.setObjectExtra("pfSideOriginal",p.args[1]);
                        p.args[1]=copy;
                    }
                } catch (Throwable failure) { ShellEntry.report(failure); }
                try { owner.reorderGrab(p.args[1],(SurfaceControl.Transaction)p.args[2]); }
                catch (Throwable failure) { ShellEntry.report(failure); }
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
    }
}
