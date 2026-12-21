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
import java.util.function.IntPredicate;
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

    // Reuse the host's animation queue, never the organizer's queue:
    // launch/relayout work can occupy the latter for multiple pulses.
    private volatile Handler animator;
    private boolean checked;
    void observeAnimator(Object transitionHandler) {
        if (checked) return;
        checked=true;
        try {
            Object executor=getObjectField(transitionHandler,"mAnimExecutor");
            if (getObjectField(executor,"mHandler") instanceof Handler h &&
                    h.getLooper()!=Looper.getMainLooper() && h.getLooper()!=Looper.myLooper())
                animator=h;
        } catch (Throwable unavailable) { /* stay with the canvas */ }
    }

    void install(ClassLoader loader) {
        findAndHookMethod("com.android.wm.shell.freeform.FreeformTaskTransitionObserver",loader,
                "onTransitionReady",IBinder.class,"android.window.TransitionInfo",
                SurfaceControl.Transaction.class,SurfaceControl.Transaction.class,new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                Pending w=pending;
                if (w==null || w.reply==null || w.plan==null || p.args[2]==null ||
                        Looper.myLooper()!=w.shell.getLooper()) return;
                // The OPEN already exists. Only allow the sidebar to request
                // normal finish before Shell creates the new decorations.
                try { w.advise(p.args[1]); }
                catch (RuntimeException | LinkageError ignored) { /* normal observer below */ }
            }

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
        final SideLanding.Plan plan;
        private final int rotation;
        final int user;
        final long[] hint;
        private IBinder marker;
        SideArrival.Target target;

        final SideLanding.Reuse reuse;

        final SideLanding.Placement placement;

        Pull(Handler shell,SideLanding.Plan plan,int rotation,int user,SideLanding.Reuse reuse,
             SideLanding.Placement placement) {
            this.placement=placement;
            this.reuse=reuse;
            this.shell=shell; this.plan=plan; hint=plan==null ? null : plan.hint();
            this.rotation=rotation; this.user=user;
        }

        Handler animationHandler() {
            Handler h=animator;
            return h!=null && h.getLooper()!=shell.getLooper() ? h : null;
        }

        void watch(Bundle options,Display display,int x,int y,int w,int h,Context relay) {
            if (marker!=null || display==null || display.getDisplayId()!=0 ||
                    display.getRotation()!=rotation || (plan!=null && !plan.target(x,y,w,h))) return;
            SideArrival.Target expected=new SideArrival.Target(rotation,user,x,y,w,h,plan);
            boolean overlap=expected.paired;
            if (relay==null && !overlap) return;
            long sent=SystemClock.elapsedRealtime();
            IBinder cookie=new Binder();
            if (!shell.post(()->{
                try {
                    if (!installed || pending!=null) return;
                    long now=SystemClock.elapsedRealtime();
                    SideArrival gate=expected.observe(display.getRotation(),sent,now,plan);
                    if (gate==null) return;
                    Pending next=new Pending(shell,display,gate,cookie,null);
                    next.plan=overlap ? plan : null;
                    next.target=expected;
                    pending=next;
                    if (!shell.postDelayed(next,SideArrival.PULL_WAIT_MS-(now-sent))) next.clear();
                    else if (relay!=null && now-sent<=SideArrival.WAIT_MS)
                        SideRelay.send(relay,cookie,new Rect(x,y,x+w,y+h),rotation,null,-1,overlap,null,null);
                } catch (Throwable unavailable) { ShellEntry.report(unavailable); }
            })) return;
            marker=cookie;
            target=expected;
            options.putBinder(SideArrival.COOKIE,cookie);
        }

        void cancel() {
            IBinder cookie=marker;
            if (cookie!=null) shell.post(()->{
                if (pending!=null && pending.cookie==cookie) pending.clear();
            });
        }
    }

    void offer(Intent picker,Handler shell,Context ctx,int uid,int user,SideLanding.Plan plan,
               IntPredicate pickerAbove) {
        if (!installed) return;
        if (pending!=null) pending.clear();
        opening=new Object();
        picker.putExtra(SideArrival.BRIDGE,channel(opening,shell,ctx,uid,user,plan,pickerAbove));
    }

    private Messenger channel(Object serial,Handler shell,Context ctx,int uid,int user,
                              SideLanding.Plan plan,IntPredicate pickerAbove) {
        Display display=ctx.getDisplay();
        SideArrival gate=new SideArrival(uid,display.getRotation(),user,SystemClock.elapsedRealtime());
        SideLanding.Plan[] current={plan};
        return new Messenger(new Handler(shell.getLooper(),m->{
            try {
                if (opening!=serial || m.sendingUid!=uid || m.replyTo==null) return true;
                if (m.what==SideArrival.REFRESH) {
                    int orientation=display.getRotation();
                    long now=SystemClock.elapsedRealtime();
                    if (plan==null) return true;
                    boolean replace=gate.needsReplacement(now);
                    if (replace) {
                        if (pending!=null || !gate.requestReplacement(m.sendingUid,orientation,now) ||
                                !pickerAbove.test(m.arg1)) return true;
                    } else if (!gate.refresh(m.sendingUid,orientation,now)) return true;
                    current[0]=null;
                    SideLanding.Plan live=TaskWindow.sideLanding(windows,user,orientation,
                            plan.sw(),plan.sh(),ctx.getResources().getDisplayMetrics().density);
                    Message response=Message.obtain(null,SideArrival.REFRESH);
                    Object next=serial;
                    if (SideLanding.samePeer(plan,live,orientation,SystemClock.elapsedRealtime())) {
                        current[0]=live;
                        response.getData().putLongArray(SideLanding.HINT,live.hint());
                        if (replace) {
                            next=new Object();
                            response.replyTo=channel(next,shell,ctx,uid,user,live,pickerAbove);
                        }
                    }
                    try {
                        m.replyTo.send(response);
                        opening=next; // retire the old endpoint only after dispatch
                    } catch (RemoteException gone) { /* picker left */ }
                    return true;
                }
                if (m.what!=SideArrival.WATCH || !(m.obj instanceof Rect rect) || rect.isEmpty()) return true;
                IBinder cookie=m.getData().getBinder(SideArrival.COOKIE);
                if (cookie!=null && gate.arm(m.sendingUid,display.getRotation(),SystemClock.elapsedRealtime())) {
                    Pending w=new Pending(shell,display,gate,cookie,m.replyTo);
                    SideLanding.Plan latest=current[0];
                    if (latest!=null && m.getData().containsKey(SideTap.ICON) &&
                            latest.target(rect.left,rect.top,rect.width(),rect.height())) w.plan=latest;
                    pending=w;
                    if (!shell.postDelayed(w,SideArrival.WAIT_MS)) w.clear();
                    else SideRelay.send(ctx,cookie,rect,display.getRotation(),
                            m.getData().getParcelable(SideTap.ICON,Rect.class),
                            m.getData().getLong(SideTap.START,-1),false,w.plan!=null ? m.getData() : null,m.replyTo);
                }
            } catch (Throwable failure) { ShellEntry.report(failure); }
            return true;
        }));
    }

    private int leadSamples;

    // Only while installing the exact new freeform root on Shell. Do
    // not wait for the callback, force a focus change or dequeue work.
    void mounting(RunningTaskInfo info,Object token,int rotation,Rect bounds,int stage) {
        Pending w=pending;
        if (w==null || w.reply==null || w.plan==null || w.incoming==null ||
                Looper.myLooper()!=w.shell.getLooper() ||
                !w.plan.target(bounds.left,bounds.top,bounds.width(),bounds.height())) return;
        try {
            long now=SystemClock.elapsedRealtime();
            int user=getIntField(info,"userId");
            if (!w.gate.progress(stage,w.incoming,token,user,rotation,now)) return;
            long stamp=w.gate.beforeGrips(w.incoming,token,user,rotation,now);
            if (stamp<0 || !w.plan.valid(rotation,now) || (boolean)callMethod(info,"hasParentTask") ||
                    w.display.getRotation()!=rotation || !ShellEntry.eligible(info)) return;
            w.committed(stamp,stage);
        } catch (RuntimeException | LinkageError unavailable) { /* queued callback still owns it */ }
    }

    private final class Pending implements Runnable {
        final Handler shell;
        final Display display;
        final SideArrival gate;
        final IBinder cookie;
        SideLanding.Plan plan;
        SideArrival.Target target;
        Object incoming;
        Messenger reply;
        Pending(Handler shell,Display display,SideArrival gate,IBinder cookie,Messenger reply) {
            this.shell=shell; this.display=display; this.gate=gate; this.cookie=cookie; this.reply=reply;
        }

        private long earlyReady;

        void advise(Object info) {
            if ((int)callMethod(info,"getType")!=1 || (int)callMethod(info,"getRootCount")!=1 ||
                    (int)callMethod(info,"getFlags")!=0 || display.getDisplayId()!=0) return;
            int rotation=display.getRotation();
            for (Object change:(List<?>)callMethod(info,"getChanges")) {
                if ((int)callMethod(change,"getMode")!=1 || (int)callMethod(change,"getEndDisplayId")!=0 ||
                        !(callMethod(change,"getTaskInfo") instanceof RunningTaskInfo task) ||
                        !ShellEntry.eligible(task) || !(boolean)callMethod(task,"containsLaunchCookie",cookie))
                    continue;
                Rect end=(Rect)callMethod(change,"getEndAbsBounds");
                if (end==null || callMethod(change,"getParent")!=null || (boolean)callMethod(task,"hasParentTask") ||
                        getObjectField(task,"token")==null || (int)callMethod(change,"getStartRotation")!=rotation ||
                        (int)callMethod(change,"getEndRotation")!=rotation ||
                        !plan.target(end.left,end.top,end.width(),end.height())) return;
                long now=SystemClock.elapsedRealtime();
                if (plan.valid(rotation,now) && gate.advise(1,getIntField(task,"userId"),rotation,true,now)) {
                    earlyReady=SystemClock.elapsedRealtimeNanos();
                    ready(earlyReady);
                }
                return;
            }
        }

        private void ready(long sent) {
            Message msg=Message.obtain(null,SideArrival.READY);
            msg.getData().putLong("sentNs",sent);
            try { reply.send(msg); }
            catch (RemoteException | RuntimeException gone) { /* commit still owns the result */ }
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
                if (mode==1 && (plan!=null || target!=null)) {
                    Rect end=(Rect)callMethod(change,"getEndAbsBounds");
                    int from=(int)callMethod(change,"getStartRotation"),to=(int)callMethod(change,"getEndRotation");
                    boolean root=callMethod(change,"getParent")==null && !(boolean)callMethod(task,"hasParentTask");
                    if (target!=null && (!root || !target.exact(from,to,end.left,end.top,end.width(),end.height()))) {
                        clear();
                        return;
                    }
                    if (root && from==to && plan!=null && plan.target(end.left,end.top,end.width(),end.height()))
                        incoming=getObjectField(task,"token");
                }
                // Timestamp the actual confirmation, not READY. Keep all
                // validation and task access on the original Shell queue.
                start.addTransactionCommittedListener(Runnable::run,()->{
                    long stamp=System.nanoTime();
                    gate.confirm(stamp);
                    shell.post(()->committed(stamp,SideArrival.QUEUE));
                });
                // An exact cookie-matched OPEN has its own transition now.
                // Picker can request normal dismissal, but neither the peer
                // nor its preview may move on this advisory message.
                if (incoming!=null && reply!=null) {
                    if (gate.needsReady()) ready(0);
                    else if (earlyReady!=0 && leadSamples<12)
                        android.util.Log.d("PadFlowPlace","ready leadUs="+
                                (SystemClock.elapsedRealtimeNanos()-earlyReady)/1000);
                }
                return;
            }
        }

        private static void release(Messenger picker) {
            try { picker.send(Message.obtain(null,SideArrival.RELEASE)); }
            catch (RemoteException | RuntimeException ignored) { /* Picker already gone */ }
        }

        void committed(long stamp,int stage) {
            if (pending!=this) return;
            long wait=System.nanoTime()-stamp;
            try {
                if (!gate.commit(display.getRotation(),SystemClock.elapsedRealtime())) return;
                Messenger picker=reply;
                boolean linked=false;
                if (incoming!=null) {
                    try {
                        linked=TaskWindow.previewSlide(windows,plan,incoming,animator,stamp,
                                picker==null ? null : ()->release(picker));
                    }
                    catch (Throwable unavailable) { ShellEntry.report(unavailable); }
                }
                if (linked && picker!=null && leadSamples++<12)
                    android.util.Log.d("PadFlowPlace","gripStage="+stage+" dispatchUs="+wait/1000);
                if (target!=null) {
                    target.linked=target.paired && linked;
                    target.committed=true;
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
