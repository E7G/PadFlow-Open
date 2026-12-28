package dev.e7g.padflow;

import android.app.ActivityManager.RunningTaskInfo;
import android.content.Context;
import android.graphics.Point;
import android.graphics.Rect;
import android.os.IBinder;
import android.util.SparseArray;
import android.view.SurfaceControl;
import java.util.List;
import de.robv.android.xposed.XC_MethodHook;
import static de.robv.android.xposed.XposedHelpers.*;

/** Trebuchet's UNMINIMIZE is a remote animation: fit a private animation copy,
 * never mutate the transitions registry, task configuration or shared handles. */
final class ReopenBridge extends XC_MethodHook {
    private final ShellHandoff owner;
    private final SparseArray<TaskWindow> windows;
    private final EdgeSlots slots;
    private Object decor;

    ReopenBridge(ShellHandoff owner,SparseArray<TaskWindow> windows,EdgeSlots slots) {
        this.owner=owner; this.windows=windows; this.slots=slots;
    }

    void bind(Object model) { decor=model; }

    void install(ClassLoader loader) {
        findAndHookMethod("com.android.wm.shell.transition.RemoteTransitionHandler",loader,"startAnimation",
                IBinder.class,"android.window.TransitionInfo",SurfaceControl.Transaction.class,
                SurfaceControl.Transaction.class,
                "com.android.wm.shell.transition.Transitions$TransitionFinishCallback",this);
    }

    private boolean launcherOpen(MethodHookParam p,List<?> changes,int type) {
        Object requested=getObjectField(p.thisObject,"mRequestedRemotes");
        if (!(requested instanceof java.util.Map<?,?> requests)) return false;
        Object remote=requests.get(p.args[0]);
        if (remote==null) return false;
        String runner=(String)callMethod(remote,"getDebugName");
        boolean found=false;
        for (int i=0;i<changes.size();i++) {
            Object change=changes.get(i);
            int mode=(int)callMethod(change,"getMode");
            if (mode!=1 && mode!=3) continue;
            RunningTaskInfo task=(RunningTaskInfo)callMethod(change,"getTaskInfo");
            if (task==null) continue;
            if (found || !SideArrival.launcherOpen(runner,type,mode,
                    (int)callMethod(task,"getActivityType"),(int)callMethod(task,"getWindowingMode"),
                    getIntField(task,"displayId"),callMethod(change,"getParent")==null &&
                            !(boolean)callMethod(task,"hasParentTask"),
                    (int)callMethod(change,"getStartRotation"),(int)callMethod(change,"getEndRotation")))
                return false;
            found=true;
        }
        return found;
    }

    @Override protected void beforeHookedMethod(MethodHookParam p) {
        if (!owner.onShellThread() || decor==null) return;
        try {
            Object original=p.args[1];
            int type=(int)callMethod(original,"getType");
            if ((type!=1 && type!=3) || (int)callMethod(original,"getFlags")!=0 ||
                    (int)callMethod(original,"getRootCount")!=1) return;
            List<?> changes=(List<?>)callMethod(original,"getChanges");
            // DesktopWindowLimitUnminimize reparents the launching task
            // and applies Shell's entire start transaction. A companion
            // CHANGE is not animated, but its native offset still gets
            // submitted. Fix that write before it crosses the binder.
            if (changes.size()>1 && owner.available()) {
                SurfaceControl.Transaction start=(SurfaceControl.Transaction)p.args[2];
                owner.sidebarChange(original,start);
                owner.preserveCovers(start);
                // Quickstep's TransitionUtil.createLeash reparents the task
                // and resets its own offset to zero. A transaction-only fix
                // is lost: supply the parked position to setupLeash too.
                if (owner.hasLauncherPose() && launcherOpen(p,changes,type)) {
                    Object copy=owner.launcherChange(original);
                    if (copy!=null) {
                        p.setObjectExtra("pfTabOriginal",original);
                        p.args[1]=copy;
                        if (android.os.Trace.isEnabled())
                            android.os.Trace.setCounter("PadFlow.tabLaunch",1);
                    }
                }
            }
            if (changes.size()!=1 || slots.keyboardTop()!=Integer.MAX_VALUE) return;
            Object c=changes.get(0);
            RunningTaskInfo info=(RunningTaskInfo)callMethod(c,"getTaskInfo");
            if (info==null || !ShellEntry.eligible(info) || (int)callMethod(c,"getMode")!=3 ||
                    callMethod(c,"getParent")!=null || callMethod(c,"getSnapshot")!=null ||
                    callMethod(c,"getTopCompatActivityLeash")!=null ||
                    (int)callMethod(c,"getStartRotation")!=(int)callMethod(c,"getEndRotation")) return;
            Rect end=(Rect)callMethod(c,"getEndAbsBounds");
            Point offset=(Point)callMethod(c,"getEndRelOffset");
            if (end.isEmpty() || end.left!=offset.x || end.top!=offset.y) return;
            TaskWindow w=windows.get(info.taskId);
            boolean fresh=w==null || w.freshForPreview(info);
            Point dst=w!=null ? w.launchPosition(info,end,offset) : null;
            if (dst==null && fresh && windows.size()==(w==null ? 0 : 1)) dst=early(info,end);
            if (android.util.Log.isLoggable("PadFlowPlace",android.util.Log.DEBUG))
                android.util.Log.d("PadFlowPlace","remote registered="+(w!=null)+" fresh="+fresh+
                        " single="+(windows.size()==1)+" remap="+(dst!=null));
            if (dst==null) return;
            p.setObjectExtra("pfRemoteOriginal",original);
            Object copy=callMethod(original,"localRemoteCopy");
            p.setObjectExtra("pfRemoteFit",copy);
            Object change=((List<?>)callMethod(copy,"getChanges")).get(0);
            Rect to=new Rect(end);
            to.offsetTo(dst.x,dst.y);
            callMethod(change,"setEndAbsBounds",to);
            callMethod(change,"setEndRelOffset",dst.x,dst.y);
            p.args[1]=copy;
        } catch (Throwable failure) { ShellEntry.report(failure); }
    }

    // A task may be registered before its first visible layout. Use the
    // animation's final rectangle here and independently recheck the live WCT.
    private Point early(RunningTaskInfo info,Rect end) {
        if ((boolean)callMethod(info,"hasParentTask") ||
                (boolean)callMethod(getObjectField(decor,"mLockTaskChangeListener"),"isTaskLocked"))
            return null;
        Object displays=getObjectField(decor,"mDisplayController");
        Object layout=callMethod(displays,"getDisplayLayout",0);
        if (layout==null) return null;
        Rect work=new Rect();
        callMethod(layout,"getStableBoundsForDesktopMode",work);
        if (work.contains(end) || end.width()>work.width() || end.height()>work.height()) return null;
        Context ctx=(Context)callMethod(displays,"getDisplayContext",0);
        if (ctx==null) return null;
        int rotation=ctx.getDisplay().getRotation();
        if (rotation!=getIntField(layout,"mRotation")) return null;
        Motion scratch=new Motion(ctx.getResources().getDisplayMetrics().density);
        if (end.width()<180*scratch.density || end.height()<140*scratch.density) return null;
        scratch.slotUser=getIntField(info,"userId");
        scratch.sync(work.left,work.top,work.right,work.bottom,end.width(),end.height(),
                end.left,end.top,getIntField(layout,"mWidth"),getIntField(layout,"mHeight"));
        ReopenPlacement.Target dst=slots.reopen.preview(info.taskId,getObjectField(info,"token"),scratch);
        return dst==null ? null : new Point(dst.x(),dst.y());
    }

    @Override protected void afterHookedMethod(MethodHookParam p) {
        if (!owner.onShellThread()) return;
        Object tabs=p.getObjectExtra("pfTabOriginal");
        if (tabs!=null) {
            Object copy=p.args[1];
            p.args[1]=tabs;
            try {
                if (!p.hasThrowable() && Boolean.TRUE.equals(p.getResult()))
                    owner.launcherSent(p.args[0],tabs,copy);
            } catch (Throwable failure) { ShellEntry.report(failure); }
            finally { owner.releaseSidebarCopy(tabs); }
            if (android.os.Trace.isEnabled()) android.os.Trace.setCounter("PadFlow.tabLaunch",0);
            return;
        }
        Object copy=p.getObjectExtra("pfRemoteFit");
        if (copy==null) return;
        p.args[1]=p.getObjectExtra("pfRemoteOriginal");
        // Remote dispatch has parceled its own handles. For a local binder
        // RemoteTransitionHandler itself sends another localRemoteCopy.
        try { callMethod(copy,"releaseAllSurfaces"); }
        catch (Throwable failure) { ShellEntry.report(failure); }
    }
}
