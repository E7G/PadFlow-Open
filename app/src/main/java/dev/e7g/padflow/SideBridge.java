package dev.e7g.padflow;

import android.app.ActivityManager.RunningTaskInfo;
import android.content.Intent;
import android.content.Context;
import android.graphics.Rect;
import android.os.*;
import android.util.SparseArray;
import android.view.Display;
import android.view.SurfaceControl;
import java.util.List;
import de.robv.android.xposed.XC_MethodHook;
import static de.robv.android.xposed.XposedHelpers.*;

/** Observe the start transaction for the exact launch cookie. No task data
 * crosses back to Picker; a missing callback leaves its local timer intact. */
final class SideBridge {
    private boolean installed;
    private Object opening;
    private Pending pending;
    private final SparseArray<TaskWindow> windows;

    SideBridge(SparseArray<TaskWindow> windows) { this.windows=windows; }

    void install(ClassLoader loader) {
        findAndHookMethod("com.android.wm.shell.freeform.FreeformTaskTransitionObserver",loader,
                "onTransitionReady",IBinder.class,"android.window.TransitionInfo",
                SurfaceControl.Transaction.class,SurfaceControl.Transaction.class,new XC_MethodHook(){
            @Override protected void afterHookedMethod(MethodHookParam p) {
                Pending w=pending;
                if (w==null || p.hasThrowable() || Looper.myLooper()!=w.shell.getLooper()) return;
                try { w.observe(p.args[1],(SurfaceControl.Transaction)p.args[2]); }
                catch (Throwable failure) { w.clear(); ShellEntry.report(failure); }
            }
        });
        installed=true;
    }

    void offer(Intent picker,Handler shell,Context ctx,int uid,int user,SideLanding.Plan plan) {
        if (!installed) return;
        Display display=ctx.getDisplay();
        if (pending!=null) pending.clear();
        Object serial=opening=new Object();
        SideArrival gate=new SideArrival(uid,display.getRotation(),user,SystemClock.elapsedRealtime());
        Messenger channel=new Messenger(new Handler(shell.getLooper(),m->{
            try {
                if (opening!=serial || m.sendingUid!=uid || m.what!=SideArrival.WATCH ||
                        m.replyTo==null || !(m.obj instanceof Rect rect) || rect.isEmpty()) return true;
                IBinder cookie=m.getData().getBinder(SideArrival.COOKIE);
                if (cookie!=null && gate.arm(m.sendingUid,display.getRotation(),SystemClock.elapsedRealtime())) {
                    Pending w=new Pending(shell,display,gate,cookie,m.replyTo);
                    if (plan!=null && m.getData().containsKey(SideTap.ICON) &&
                            plan.target(rect.left,rect.top,rect.width(),rect.height())) w.plan=plan;
                    pending=w;
                    if (!shell.postDelayed(w,SideArrival.WAIT_MS)) w.clear();
                    else SideRelay.send(ctx,cookie,rect,display.getRotation(),
                            m.getData().getParcelable(SideTap.ICON,Rect.class),
                            m.getData().getLong(SideTap.START,-1));
                }
            } catch (Throwable failure) { ShellEntry.report(failure); }
            return true;
        }));
        picker.putExtra(SideArrival.BRIDGE,channel);
    }

    private final class Pending implements Runnable {
        final Handler shell;
        final Display display;
        final SideArrival gate;
        final IBinder cookie;
        SideLanding.Plan plan;
        Object incoming;
        Messenger reply;
        Pending(Handler shell,Display display,SideArrival gate,IBinder cookie,Messenger reply) {
            this.shell=shell; this.display=display; this.gate=gate; this.cookie=cookie; this.reply=reply;
        }

        void observe(Object info,SurfaceControl.Transaction start) {
            if (start==null || (int)callMethod(info,"getRootCount")!=1) return;
            for (Object change:(List<?>)callMethod(info,"getChanges")) {
                int mode=(int)callMethod(change,"getMode");
                if ((mode!=1 && mode!=3) || (int)callMethod(change,"getEndDisplayId")!=0 ||
                        !(callMethod(change,"getTaskInfo") instanceof RunningTaskInfo task) ||
                        !ShellEntry.eligible(task)) continue;
                if (!gate.match(mode,getIntField(task,"userId"),display.getRotation(),
                        (boolean)callMethod(task,"containsLaunchCookie",cookie),SystemClock.elapsedRealtime()))
                    continue;
                start.addTransactionCommittedListener(shell::post,this::committed);
                if (mode==1 && plan!=null && callMethod(change,"getParent")==null &&
                        !(boolean)callMethod(task,"hasParentTask") &&
                        (int)callMethod(change,"getStartRotation")==(int)callMethod(change,"getEndRotation")) {
                    Rect end=(Rect)callMethod(change,"getEndAbsBounds");
                    if (plan.target(end.left,end.top,end.width(),end.height()))
                        incoming=getObjectField(task,"token");
                }
                return;
            }
        }

        void committed() {
            if (pending!=this) return;
            try {
                if (!gate.commit(display.getRotation(),SystemClock.elapsedRealtime())) return;
                reply.send(Message.obtain(null,SideArrival.COMMITTED));
                if (incoming!=null) {
                    try { TaskWindow.previewSlide(windows,plan,incoming); }
                    catch (Throwable unavailable) { ShellEntry.report(unavailable); }
                }
            } catch (RemoteException | RuntimeException ignored) { /* Picker already gone */ }
            finally { clear(); }
        }

        @Override public void run() { clear(); }
        void clear() {
            if (pending==this) pending=null;
            shell.removeCallbacks(this);
            reply=null;
        }
    }
}
