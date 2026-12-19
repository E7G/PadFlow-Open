package dev.e7g.padflow;

import android.app.ActivityManager.RunningTaskInfo;
import android.graphics.Point;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.SurfaceControl;
import de.robv.android.xposed.XC_MethodHook;
import static de.robv.android.xposed.XposedHelpers.*;

/** On clover the task listener can vanish before the exit animator starts.
 * Carry the release rectangle and an optional inputless target fade.
 * Neither holds a task surface or the outgoing TaskWindow. */
final class FullscreenBridge implements Runnable {
    private static final String DESKTOP="com.android.wm.shell.desktopmode.";
    private boolean installed;
    private Handler shell;
    private ExitPose pending;
    private TargetFade fade;

    void install(ClassLoader loader) {
        try {
            Class<?> change=findClass("android.window.TransitionInfo$Change",loader);
            findAndHookMethod(DESKTOP+"animation.DesktopToFullscreenTaskAnimator",loader,"animate",
                    change,SurfaceControl.Transaction.class,
                    "com.android.wm.shell.transition.Transitions$TransitionFinishCallback",
                    DESKTOP+"ExitDesktopTaskTransitionHandler$$ExternalSyntheticLambda0",Point.class,
                    new XC_MethodHook(){
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    if (shell==null || Looper.myLooper()!=shell.getLooper() || pending==null) return;
                    try {
                        Object original=p.args[0];
                        if (!(callMethod(original,"getTaskInfo") instanceof RunningTaskInfo info) ||
                                info.taskId!=pending.id) return;
                        ExitPose a=pending;
                        clearPending();
                        Rect end=(Rect)callMethod(original,"getEndAbsBounds");
                        if (end.left!=0 || end.top!=0 || getIntField(info,"displayId")!=0 ||
                                (int)callMethod(info,"getActivityType")!=1 ||
                                (int)callMethod(info,"getWindowingMode")!=1 ||
                                (boolean)callMethod(info,"hasParentTask") ||
                                !a.matches(info.taskId,getIntField(info,"userId"),getObjectField(info,"token"),
                                        end.width(),end.height(),SystemClock.elapsedRealtime())) {
                            stopFade();
                            return;
                        }
                        SurfaceControl leash=(SurfaceControl)callMethod(original,"getLeash");
                        if (!leash.isValid()) { stopFade(); return; }
                        // The checked host method reads just task, leash, start and end.
                        // Do not write into shared transition info or take leash ownership.
                        Object local=newInstance(change,callMethod(original,"getContainer"),leash);
                        callMethod(local,"setTaskInfo",info);
                        callMethod(local,"setStartAbsBounds",new Rect(a.left,a.top,a.right,a.bottom));
                        callMethod(local,"setEndAbsBounds",end);
                        Point pos=new Point(a.left,a.top);
                        SurfaceControl.Transaction start=(SurfaceControl.Transaction)p.args[1];
                        start.setScale(leash,1,1);
                        TaskCurve.apply(start,leash,0);
                        if (fade!=null && fade.id==a.id) fade.follow(start,leash);
                        p.args[0]=local;
                        p.args[4]=pos;
                    } catch (Throwable e) { run(); ShellEntry.report(e); }
                }
            });
            installed=true;
        } catch (Throwable e) { ShellEntry.report(e); }
    }

    boolean offer(Handler owner,RunningTaskInfo info,Object token,Motion m) {
        if (!installed || owner.getLooper()!=Looper.myLooper()) return false;
        run();
        ExitPose a=new ExitPose(info.taskId,getIntField(info,"userId"),token,SystemClock.elapsedRealtime(),m);
        if (!a.valid() || !owner.postDelayed(this,750)) return false;
        shell=owner; pending=a;
        return true;
    }

    void retire(PullTarget target,Object decor) {
        if (pending!=null) fade=target.transfer(pending.id,decor);
    }

    void cancel(int id) {
        if (fade!=null && fade.id==id) stopFade();
        if (pending!=null && pending.id==id) run();
    }

    @Override public void run() {
        stopFade();
        clearPending();
    }

    private void stopFade() {
        if (fade!=null) { fade.run(); fade=null; }
    }

    private void clearPending() {
        if (shell!=null) shell.removeCallbacks(this);
        pending=null;
        shell=null;
    }
}
