package dev.e7g.padflow;

import android.app.ActivityManager.RunningTaskInfo;
import android.content.Intent;
import android.content.Context;
import android.graphics.Rect;
import android.os.*;
import android.util.SparseArray;
import android.view.Choreographer;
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
    // ShellInit registration alone is insufficient: the observer can be
    // registered before its thread is available. Require both live callbacks
    // on the same non-UI Looper. Neither callback retains a task or surface.
    private volatile Handler firstPull;
    private Looper fullscreen,transition;
    private boolean bound;
    Handler firstPull() { return firstPull; }

    void observeQueue(boolean ready) {
        if (bound || firstPull!=null || !installed ||
                Build.VERSION.SDK_INT!=37 || !"clover".equals(Build.DEVICE)) return;
        Looper here=Looper.myLooper();
        if (here==null || here==Looper.getMainLooper()) return;
        if (ready) transition=here;
        else fullscreen=here;
        if (SideLanding.firstPullQueue(fullscreen,transition,Looper.getMainLooper(),
                windows.size()==0,installed,bound)) firstPull=new Handler(here);
    }

    void taskBound() {
        bound=true;
        firstPull=null;
        fullscreen=transition=null;
    }
    private volatile boolean requestHooks;
    private static int reports;

    private static void reportRequest(String result) {
        if (reports<16) {
            reports++;
            android.util.Log.d("PadFlowPull","paired request="+result);
        }
    }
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
                if (!p.hasThrowable()) observeQueue(true);
                Pending w=pending;
                if (w==null || p.hasThrowable() || Looper.myLooper()!=w.shell.getLooper()) return;
                try { w.observe(p.args[0],p.args[1],(SurfaceControl.Transaction)p.args[2]); }
                catch (Throwable failure) { w.clear(); ShellEntry.report(failure); }
            }
        });
        installed=true;
        if (Build.VERSION.SDK_INT==37 && "clover".equals(Build.DEVICE)) {
            try { installRequest(loader); }
            catch (RuntimeException | LinkageError unsupported) { /* ordinary placement */ }
        }
    }

    // Clover passes the same transition binder to its organizer after
    // dispatch. Do not replace a handler, mutate a shared WCT or start
    // a transition. Join only an otherwise empty host transaction.
    private void installRequest(ClassLoader loader) {
        findAndHookMethod("com.android.wm.shell.transition.Transitions",loader,
                "dispatchRequest",IBinder.class,"android.window.TransitionRequestInfo",
                "com.android.wm.shell.transition.DefaultMixedHandler",new XC_MethodHook(){
            @Override protected void afterHookedMethod(MethodHookParam p) {
                Pending w=pending;
                if (w==null || w.request==null || p.hasThrowable() || p.args[2]!=null ||
                        Looper.myLooper()!=w.shell.getLooper()) return;
                try { w.request(p.thisObject,p.args[0],p.args[1]); }
                catch (RuntimeException | LinkageError unavailable) { reportRequest("unsupported"); }
            }
        });
        findAndHookMethod("android.window.WindowOrganizer",loader,"startTransition",
                IBinder.class,"android.window.WindowContainerTransaction",new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                Pending w=pending;
                if (w==null || w.request==null || w.requestRoot==null ||
                        Looper.myLooper()!=w.shell.getLooper()) return;
                try {
                    Object order=w.bounds(p.thisObject,p.args[0],p.args[1]);
                    if (order!=null) {
                        p.args[1]=order;
                        if (w.target.guardedPair()) w.gate.placed(p.args[0],w.requestRoot);
                        w.target.placed=true;
                        reportRequest("placed");
                    }
                } catch (RuntimeException | LinkageError unsupported) { reportRequest("unavailable"); }
            }
        });
        requestHooks=true;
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

        boolean watchRequest(Bundle options,Display display,int x,int y,int w,int h,Context relay) {
            if (!requestHooks || plan==null || relay==null || placement!=SideLanding.Placement.GUARDED ||
                    !plan.target(x,y,w,h) || plan.user()!=user) return false;
            watch(options,display,x,y,w,h,relay,true);
            return target!=null && target.deferred;
        }

        void watch(Bundle options,Display display,int x,int y,int w,int h,Context relay) {
            watch(options,display,x,y,w,h,relay,false);
        }

        private void watch(Bundle options,Display display,int x,int y,int w,int h,Context relay,boolean request) {
            if (marker!=null || display==null || display.getDisplayId()!=0 ||
                    display.getRotation()!=rotation || (plan!=null && !plan.target(x,y,w,h))) return;
            SideArrival.Target expected=new SideArrival.Target(rotation,user,x,y,w,h,plan,request);
            if (request && !expected.deferred) return;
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
                    if (expected.deferred) {
                        next.requestPlan=plan;
                        next.request=new SideArrival.Request(sent);
                        reportRequest("armed");
                    }
                    pending=next;
                    if (!shell.postDelayed(next,expected.observationMs()-(now-sent))) next.clear();
                    else if (relay!=null && now-sent<=SideArrival.WAIT_MS)
                        SideRelay.send(relay,cookie,new Rect(x,y,x+w,y+h),rotation,null,-1,overlap,expected.guardedPair(),null,null,null);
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
        Object previous=null;
        try {
            previous=TaskWindow.railOrigin(windows,user,ctx.getDisplay().getRotation());
        } catch (RuntimeException | LinkageError unavailable) { /* ordinary launch */ }
        if (previous!=null) picker.putExtra(SideArrival.RETURNABLE,true);
        if (plan!=null && plan.needsClearance()) picker.putExtra(SideLanding.CLEARANCE,true);
        picker.putExtra(SideArrival.BRIDGE,channel(opening,shell,ctx,uid,user,plan,pickerAbove,previous));
        if (plan==null && previous==null)
            picker.putExtra(SideArrival.SOLO,SystemClock.elapsedRealtime());
    }

    private Messenger channel(Object serial,Handler shell,Context ctx,int uid,int user,
                              SideLanding.Plan plan,IntPredicate pickerAbove,Object previous) {
        Display display=ctx.getDisplay();
        SideArrival gate=new SideArrival(uid,display.getRotation(),user,SystemClock.elapsedRealtime());
        SideLanding.Plan[] current={plan};
        return new Messenger(new Handler(shell.getLooper(),m->{
            try {
                if (opening!=serial || m.sendingUid!=uid || m.replyTo==null) return true;
                if (m.what==SideArrival.CURRENT) {
                    if (previous==null || !(m.obj instanceof android.content.ComponentName app)) return true;
                    int rotation=display.getRotation();
                    long sent=m.getData().getLong("sent",-1);
                    if (!gate.checkCurrent(m.sendingUid,rotation,sent,SystemClock.elapsedRealtime())) return true;
                    int choice=pending==null && pickerAbove.test(m.arg1) ?
                            TaskWindow.railChoice(windows,user,rotation,previous,app,m.arg2==1) :
                            SideArrival.DEFAULT;
                    m.replyTo.send(Message.obtain(null,SideArrival.CURRENT,choice,0));
                    return true;
                }
                if (m.what==SideArrival.REPLACE_SOLO) {
                    long now=SystemClock.elapsedRealtime();
                    if (!gate.replaceSolo(m.sendingUid,display.getRotation(),
                            m.getData().getLong("sent",-1),now,plan==null && previous==null,
                            pending==null,m.arg1) || !pickerAbove.test(m.arg1)) return true;
                    Object next=new Object();
                    Message response=Message.obtain(null,SideArrival.REPLACE_SOLO);
                    response.replyTo=channel(next,shell,ctx,uid,user,null,pickerAbove,null);
                    m.replyTo.send(response);
                    opening=next;
                    return true;
                }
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
                        response.getData().putBoolean(SideLanding.CLEARANCE,live.needsClearance());
                        if (replace) {
                            next=new Object();
                            response.replyTo=channel(next,shell,ctx,uid,user,live,pickerAbove,null);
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
                    w.landing=new Rect(rect);
                    SideLanding.Plan latest=current[0];
                    if (latest!=null && m.getData().containsKey(SideTap.ICON) &&
                            latest.target(rect.left,rect.top,rect.width(),rect.height())) w.plan=latest;
                    pending=w;
                    long sent=m.getData().getLong(SideArrival.LANDING_SENT,-1);
                    long wait=w.plan!=null && latest.valid(display.getRotation(),SystemClock.elapsedRealtime())
                            && m.getData().containsKey(SideSurface.RETIRE_TO) ? gate.pair(sent) : SideArrival.WAIT_MS;
                    if (!gate.paired()) m.getData().remove(SideArrival.LANDING_SENT);
                    if (w.plan==null || !w.plan.needsClearance()) m.getData().remove(SideLanding.CLEARANCE);
                    if (!shell.postDelayed(w,wait)) w.clear();
                    else SideRelay.send(ctx,cookie,rect,display.getRotation(),
                            m.getData().getParcelable(SideTap.ICON,Rect.class),
                            m.getData().getLong(SideTap.START,-1),false,false,w.plan!=null ? m.getData() : null,m.replyTo,animator);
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
        if (w!=null && w.reply!=null && w.plan!=null && Trace.isEnabled())
            Trace.setCounter("PadFlow.pairHost",w.incoming==null ? -stage : stage);
        if (w==null || (w.reply==null && !w.returningPull) || w.plan==null || w.incoming==null ||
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
        private Rect landing;
        Messenger reply;
        Pending(Handler shell,Display display,SideArrival gate,IBinder cookie,Messenger reply) {
            this.shell=shell; this.display=display; this.gate=gate; this.cookie=cookie; this.reply=reply;
        }

        private long earlyReady;
        private Object pairedToken;
        private int pairedMode;
        SideArrival.Request request;
        private SideLanding.Plan requestPlan;
        private Object requestRoot;

        void request(Object transitions,Object id,Object info) {
            if (requestRoot!=null || requestPlan==null || target==null ||
                    !(callMethod(info,"getTriggerTask") instanceof RunningTaskInfo task) ||
                    !(boolean)callMethod(task,"containsLaunchCookie",cookie)) return;
            if (callMethod(info,"getDisplayChanges")!=null || callMethod(info,"getPipChange")!=null ||
                    callMethod(info,"getRemoteTransition")!=null || callMethod(info,"getUserChange")!=null ||
                    callMethod(info,"getRequestedLocation")!=null ||
                    callMethod(info,"getFullscreenRequestChange")!=null ||
                    callMethod(info,"getWindowingLayerChange")!=null) { reportRequest("special"); return; }
            Object owner=getObjectField(transitions,"mOrganizer");
            boolean ordinary=ShellEntry.eligible(task) && !(boolean)callMethod(task,"hasParentTask") &&
                    getIntField(task,"userId")==target.user && getBooleanField(task,"isResizeable") &&
                    getBooleanField(task,"supportsMultiWindow") && task.isRunning && task.topActivity!=null &&
                    task.topActivity.equals(task.baseActivity);
            if (!request.arm(id,owner,SystemClock.elapsedRealtime(),true,(int)callMethod(info,"getType"),
                    (int)callMethod(info,"getFlags"),ordinary,getBooleanField(task,"isVisible"),
                    getBooleanField(task,"isVisibleRequested"),windows.get(task.taskId)!=null,
                    task.numActivities)) { reportRequest(ordinary ? "existing" : "ineligible"); return; }
            if (!TaskWindow.differentPeer(windows,requestPlan,task.topActivity,target.user,display.getRotation())) {
                reportRequest("peer"); return;
            }
            requestRoot=getObjectField(task,"token");
            reportRequest("matched");
        }

        Object bounds(Object owner,Object id,Object previous) {
            if (!request.take(id,owner,SystemClock.elapsedRealtime(),previous==null) ||
                    !requestPlan.valid(display.getRotation(),SystemClock.elapsedRealtime()) ||
                    display.getDisplayId()!=0) { reportRequest("occupied"); return null; }
            Object order=newInstance(findClass("android.window.WindowContainerTransaction",null));
            callMethod(order,"setBounds",requestRoot,
                    new Rect(target.x,target.y,target.x+target.w,target.y+target.h));
            return order;
        }

        void advise(Object info) {
            int type=(int)callMethod(info,"getType"),flags=(int)callMethod(info,"getFlags");
            if (type!=1 || flags!=0 || (int)callMethod(info,"getRootCount")!=1 || display.getDisplayId()!=0) return;
            int rotation=display.getRotation();
            for (Object change:(List<?>)callMethod(info,"getChanges")) {
                int mode=(int)callMethod(change,"getMode");
                if ((int)callMethod(change,"getEndDisplayId")!=0 ||
                        !(callMethod(change,"getTaskInfo") instanceof RunningTaskInfo task) ||
                        !ShellEntry.eligible(task)) continue;
                boolean cookieMatch=(boolean)callMethod(task,"containsLaunchCookie",cookie);
                if (gate.paired() && Trace.isEnabled())
                    Trace.setCounter("PF.side.mode",cookieMatch ? mode : -mode);
                if (!cookieMatch || (mode!=1 && !(gate.paired() && mode==3))) continue;
                Rect end=(Rect)callMethod(change,"getEndAbsBounds");
                Object token=getObjectField(task,"token");
                if (end==null || token==null || !SideArrival.pairedRoot(type,flags,mode,
                        callMethod(change,"getParent")==null && !(boolean)callMethod(task,"hasParentTask"),
                        plan.target(end.left,end.top,end.width(),end.height()),rotation,
                        (int)callMethod(change,"getStartRotation"),(int)callMethod(change,"getEndRotation"),
                        cookieMatch)) return;
                long now=SystemClock.elapsedRealtime();
                if (plan.valid(rotation,now) && gate.advise(mode,getIntField(task,"userId"),rotation,true,now)) {
                    pairedToken=token;
                    pairedMode=mode;
                    if (Trace.isEnabled()) Trace.setCounter("PadFlow.pairWatch",1);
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

        private boolean returningPull;

        @SuppressWarnings("deprecation")
        private boolean converted(Object info,Object change,RunningTaskInfo task,int mode) {
            if (landing==null || reply==null || target!=null || gate.paired() ||
                    Build.VERSION.SDK_INT!=37 || !"clover".equals(Build.DEVICE) ||
                    display.getDisplayId()!=0 || (int)callMethod(change,"getStartDisplayId")!=0) return false;
            boolean cookieMatch=(boolean)callMethod(task,"containsLaunchCookie",cookie);
            if (!cookieMatch) return false;
            Rect before=(Rect)callMethod(change,"getStartAbsBounds");
            Rect after=(Rect)callMethod(change,"getEndAbsBounds");
            if (before==null || after==null || !before.contains(after) || before.equals(after)) return false;
            android.graphics.Point size=new android.graphics.Point();
            display.getRealSize(size);
            return gate.conversion((int)callMethod(info,"getType"),(int)callMethod(info,"getFlags"),mode,
                    callMethod(change,"getParent")==null && !(boolean)callMethod(task,"hasParentTask"),
                    before.left==0 && before.top==0 && before.right==size.x && before.bottom==size.y,
                    landing.equals(after),(int)callMethod(change,"getStartRotation"),
                    (int)callMethod(change,"getEndRotation"),display.getRotation(),getIntField(task,"userId"),
                    cookieMatch,SystemClock.elapsedRealtime());
        }

        void observe(Object transition,Object info,SurfaceControl.Transaction start) {
            if (start==null || (int)callMethod(info,"getRootCount")!=1) return;
            for (Object change:(List<?>)callMethod(info,"getChanges")) {
                int mode=(int)callMethod(change,"getMode");
                if ((mode!=1 && mode!=3 && !(mode==6 && landing!=null)) || (int)callMethod(change,"getEndDisplayId")!=0 ||
                        !(callMethod(change,"getTaskInfo") instanceof RunningTaskInfo task) ||
                        !ShellEntry.eligible(task)) continue;
                if (mode==6) {
                    if (!converted(info,change,task,mode)) continue;
                    listen(start);
                    return;
                }
                long observed=SystemClock.elapsedRealtime();
                boolean exact=pairedToken!=null && pairedMode==mode && pairedToken.equals(getObjectField(task,"token"));
                if (gate.paired() && (mode==3 || gate.late(observed)) && !exact) continue;
                boolean cookieMatch=(boolean)callMethod(task,"containsLaunchCookie",cookie);
                boolean guarded=target!=null && target.guardedPair();
                if (guarded) {
                    if (Trace.isEnabled()) Trace.setCounter("PF.side.mode",cookieMatch ? mode : -mode);
                    if (!cookieMatch || !target.placed) continue;
                    Rect end=(Rect)callMethod(change,"getEndAbsBounds");
                    if (end==null || !gate.placedChange(transition,getObjectField(task,"token"),
                            (int)callMethod(info,"getType"),(int)callMethod(info,"getFlags"),mode,
                            callMethod(change,"getParent")==null && !(boolean)callMethod(task,"hasParentTask"),
                            plan!=null && plan.target(end.left,end.top,end.width(),end.height()),
                            (int)callMethod(change,"getStartRotation"),(int)callMethod(change,"getEndRotation"),
                            cookieMatch)) continue;
                }
                if (!gate.match(mode,getIntField(task,"userId"),display.getRotation(),cookieMatch,observed,guarded))
                    continue;
                returningPull=guarded && mode==3;
                if (request!=null && (!target.placed || !getObjectField(task,"token").equals(requestRoot))) {
                    reportRequest("default");
                    clear();
                    return;
                }
                if ((mode==1 || exact || returningPull) && (plan!=null || target!=null)) {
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
                listen(start);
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

        // Timestamp the actual confirmation, not READY. Keep all
        // validation and task access on the original Shell queue.
        private void listen(SurfaceControl.Transaction start) {
            if (Trace.isEnabled()) Trace.setCounter("PadFlow.pairWatch",incoming!=null ? 2 : -2);
            start.addTransactionCommittedListener(Runnable::run,()->{
                long stamp=System.nanoTime();
                gate.confirm(stamp);
                if (Trace.isEnabled()) Trace.setCounter("PadFlow.pairWatch",3);
                shell.post(()->committed(stamp,SideArrival.QUEUE));
            });
            // The new grips may already be mounted when Shell learns the
            // OPEN token. Check once after traversal, never inside draw.
            if (reply==null || plan==null || pairedMode!=1 || !gate.paired() ||
                    incoming==null || !incoming.equals(pairedToken) ||
                    Build.VERSION.SDK_INT!=37 || !"clover".equals(Build.DEVICE) ||
                    Looper.myLooper()!=shell.getLooper()) return;
            try {
                if (getStaticIntField(Choreographer.class,"CALLBACK_COMMIT")==4)
                    callMethod(Choreographer.getInstance(),"postCallback",4,(Runnable)this::afterTraversal,this);
            } catch (RuntimeException | LinkageError unavailable) { /* original queue */ }
        }

        private void afterTraversal() {
            if (pending!=this || reply==null || Looper.myLooper()!=shell.getLooper()) return;
            long now=SystemClock.elapsedRealtime();
            int rotation=display.getRotation();
            long stamp=gate.afterTraversal(pairedMode,pairedToken,incoming,rotation,now);
            if (stamp>=0 && plan.valid(rotation,now)) committed(stamp,SideArrival.AFTER_TRAVERSAL);
        }

        private static void release(Messenger picker) {
            try { picker.send(Message.obtain(null,SideArrival.RELEASE)); }
            catch (RemoteException | RuntimeException ignored) { /* Picker already gone */ }
        }

        void committed(long stamp,int stage) {
            if (Trace.isEnabled()) Trace.setCounter("PadFlow.pairDispatch",pending==this ? stage : -1);
            if (pending!=this) return;
            long wait=System.nanoTime()-stamp;
            try {
                if (!gate.commit(display.getRotation(),SystemClock.elapsedRealtime())) return;
                Messenger picker=reply;
                boolean linked=false;
                if (incoming!=null) {
                    if (Trace.isEnabled()) Trace.setCounter("PadFlow.pairAge",SystemClock.elapsedRealtime()-plan.time());
                    try {
                        boolean transfer=picker!=null && gate.focusInTransit(pairedMode,pairedToken,incoming,stamp);
                        linked=TaskWindow.previewSlide(windows,plan,incoming,animator,stamp,returningPull,transfer,
                                picker==null ? null : ()->release(picker));
                    }
                    catch (Throwable unavailable) { ShellEntry.report(unavailable); }
                    if (Trace.isEnabled()) Trace.setCounter("PadFlow.pairWatch",linked ? 4 : -4);
                }
                if (linked && (picker!=null || returningPull) && leadSamples++<12)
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
