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
        if ("clover".equals(android.os.Build.DEVICE)) {
            try { observeSwitch(loader); }
            catch (Throwable unsupported) { ShellEntry.report(unsupported); }
        }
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

    // The organizer can transfer ownership while the app still has its
    // freeform buffer. Do not reveal that buffer at the fullscreen origin.
    // Join the matching Shell start batch; never apply or own that batch.
    private boolean observing;
    private Restore restore;

    private void observeSwitch(ClassLoader loader) {
        findAndHookMethod("com.android.wm.shell.freeform.FreeformTaskTransitionObserver",loader,
                "onTransitionReady",android.os.IBinder.class,"android.window.TransitionInfo",
                SurfaceControl.Transaction.class,SurfaceControl.Transaction.class,new XC_MethodHook(){
            @Override protected void afterHookedMethod(MethodHookParam p) {
                Restore r=restore;
                if (r==null || p.hasThrowable() || Looper.myLooper()!=r.owner.getLooper() ||
                        !(p.args[2] instanceof SurfaceControl.Transaction start)) return;
                try { r.ready(p.args[1],start); }
                catch (Throwable unsupported) { r.run(); ShellEntry.report(unsupported); }
            }
        });
        observing=true;
    }

    boolean joinSwitch(Handler owner,Object organizer,SurfaceControl leash,RunningTaskInfo task,
                       Object token,Rect full) {
        if (!observing || restore!=null || Looper.myLooper()!=owner.getLooper()) return false;
        var root=new OverviewGate.SwitchRoot(task.taskId,getIntField(task,"userId"),token,
                full.width(),full.height());
        Restore r=new Restore(owner,organizer,leash,root);
        if (!owner.postDelayed(r,96)) return false;
        restore=r;
        return true;
    }

    private final class Restore implements Runnable {
        final Handler owner;
        final Object organizer;
        final java.lang.ref.WeakReference<SurfaceControl> borrowed;
        final OverviewGate.SwitchRoot root;
        final long issued=SystemClock.elapsedRealtime();

        Restore(Handler owner,Object organizer,SurfaceControl leash,OverviewGate.SwitchRoot root) {
            this.owner=owner; this.organizer=organizer; this.root=root;
            borrowed=new java.lang.ref.WeakReference<>(leash);
        }

        boolean matches(RunningTaskInfo info) {
            return info!=null && info.taskId==root.id() && root.matches(info.taskId,
                    getIntField(info,"userId"),getObjectField(info,"token"),
                    (int)callMethod(info,"getWindowingMode"),getIntField(info,"displayId"),
                    (boolean)callMethod(info,"hasParentTask")) && (int)callMethod(info,"getActivityType")==1;
        }

        void ready(Object info,SurfaceControl.Transaction start) {
            SurfaceControl original=borrowed.get();
            if (original==null || !original.isValid()) { clear(); return; }
            for (Object c:(java.util.List<?>)callMethod(info,"getChanges")) {
                if (!matches((RunningTaskInfo)callMethod(c,"getTaskInfo"))) continue;
                Rect end=(Rect)callMethod(c,"getEndAbsBounds");
                if (end.left!=0 || end.top!=0 || callMethod(c,"getParent")!=null ||
                        !root.ready((int)callMethod(c,"getMode"),SystemClock.elapsedRealtime()-issued,
                                (int)callMethod(c,"getStartRotation"),(int)callMethod(c,"getEndRotation"),
                                end.width(),end.height()) ||
                        !(callMethod(c,"getLeash") instanceof SurfaceControl leash) || !leash.isValid() ||
                        !(boolean)callMethod(original,"isSameSurface",leash)) return;
                reset(start,leash,end);
                CornerRelay.phase(8);
                clear();
                android.util.Log.d("PadFlowLift","quick restore joined");
                return;
            }
        }

        void reset(SurfaceControl.Transaction tx,SurfaceControl target,Rect full) {
            TaskCurve.apply(tx,target,0);
            tx.setScale(target,1,1).setPosition(target,0,0).setCrop(target,full);
        }

        void clear() {
            owner.removeCallbacks(this);
            if (restore==this) restore=null;
        }

        // Aborted or unobserved transition. Re-read the organizer, never
        // reset an old task id after a rebind or mode change.
        @Override public void run() {
            if (restore!=this) return;
            clear();
            try {
                SurfaceControl target=borrowed.get();
                if (target==null || !target.isValid()) return;
                RunningTaskInfo live=(RunningTaskInfo)callMethod(organizer,"getRunningTaskInfo",root.id());
                if (!matches(live)) return;
                Rect area=(Rect)callMethod(getObjectField(getObjectField(live,"configuration"),
                        "windowConfiguration"),"getBounds");
                Point pos=(Point)getObjectField(live,"positionInParent");
                if (area.isEmpty() || area.left!=0 || area.top!=0 ||
                        (pos!=null && (pos.x!=0 || pos.y!=0))) return;
                try (SurfaceControl.Transaction tx=new SurfaceControl.Transaction()) {
                    reset(tx,target,area);
                    tx.apply();
                }
                android.util.Log.d("PadFlowLift","quick restore fallback");
            } catch (Throwable unsupported) { ShellEntry.report(unsupported); }
        }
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
        if (restore!=null && restore.root.id()==id) restore.clear();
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
