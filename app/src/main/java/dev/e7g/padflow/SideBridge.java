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

    // Constructed on Shell, armed by the shade only after a confirmed pull.
    // The Binder has no interface. It identifies one native launch, not an app.
    final class Pull {
        private final Handler shell;
        private final SideLanding.Plan plan;
        final long[] hint;
        private IBinder marker;

        Pull(Handler shell,SideLanding.Plan plan) {
            this.shell=shell; this.plan=plan; hint=plan.hint();
        }

        void watch(Bundle options,Display display,int x,int y,int w,int h) {
            if (marker!=null || display==null || display.getDisplayId()!=0 ||
                    !plan.target(x,y,w,h) || x>=plan.px()+plan.pw() || x+w<=plan.px()) return;
            long sent=SystemClock.elapsedRealtime();
            IBinder cookie=new Binder();
            if (!shell.post(()->{
                try {
                    if (!installed || pending!=null) return;
                    long now=SystemClock.elapsedRealtime();
                    SideArrival gate=SideArrival.pull(plan,display.getRotation(),x,y,w,h,sent,now);
                    if (gate==null) return;
                    Pending next=new Pending(shell,display,gate,cookie,null);
                    next.plan=plan;
                    pending=next;
                    if (!shell.postDelayed(next,SideArrival.PULL_WAIT_MS-(now-sent))) next.clear();
                } catch (Throwable unavailable) { ShellEntry.report(unavailable); }
            })) return;
            marker=cookie;
            options.putBinder(SideArrival.COOKIE,cookie);
        }

        void cancel() {
            IBinder cookie=marker;
            if (cookie!=null) shell.post(()->{
                if (pending!=null && pending.cookie==cookie) pending.clear();
            });
        }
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

        private static void release(Messenger picker) {
            try { picker.send(Message.obtain(null,SideArrival.RELEASE)); }
            catch (RemoteException | RuntimeException ignored) { /* Picker already gone */ }
        }

        void committed() {
            if (pending!=this) return;
            try {
                if (!gate.commit(display.getRotation(),SystemClock.elapsedRealtime())) return;
                Messenger picker=reply;
                boolean linked=false;
                if (incoming!=null) {
                    try {
                        linked=TaskWindow.previewSlide(windows,plan,incoming,
                                picker==null ? null : ()->release(picker));
                    }
                    catch (Throwable unavailable) { ShellEntry.report(unavailable); }
                }
                if (picker!=null) picker.send(Message.obtain(null,linked ? SideArrival.LINKED : SideArrival.COMMITTED));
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
