package dev.e7g.padflow;

import android.animation.Animator;
import android.animation.ValueAnimator;
import android.app.ActivityManager.RunningTaskInfo;
import android.graphics.Point;
import android.graphics.Rect;
import android.os.IBinder;
import android.os.Handler;
import android.os.Looper;
import android.util.SparseArray;
import android.util.SparseBooleanArray;
import android.view.SurfaceControl;
import java.util.List;
import java.util.Map;
import de.robv.android.xposed.XC_MethodHook;
import static de.robv.android.xposed.XposedHelpers.*;

/** clover-only desktop animator and finish observer. No replacement transition
 * handler; original listeners, crop, callbacks and transaction lifetime stay in Shell. */
final class ShellHandoff {
    private static final String ANIM="com.android.wm.shell.desktopmode.animation.EnterDesktopTaskAnimator$animate$";
    private static final String END=ANIM+"lambda$1$$inlined$addListener$default$1";
    private static final String UPDATE=ANIM+"1$2";
    private static final String OFFSET="$endOffset$inlined";
    private final SparseArray<TaskWindow> windows;
    private final CornerTicket ticket;
    private Looper thread;
    private volatile Handler afterFinish;

    final ReopenBridge reopen;
    final SideBridge arrivals;

    ShellHandoff(SparseArray<TaskWindow> windows,CornerTicket ticket,EdgeSlots slots) {
        this.windows=windows; this.ticket=ticket;
        reopen=new ReopenBridge(this,windows,slots);
        arrivals=new SideBridge(windows);
    }

    void bindThread() {
        if (thread==null) {
            thread=Looper.myLooper();
            afterFinish=new Handler(thread);
            arrivals.taskBound();
        }
    }
    boolean onShellThread() { return thread!=null && thread==Looper.myLooper(); }
    boolean available() { return onShellThread() && windows.size()!=0; }

    // Never wait on the organizer from the notification input thread. Only
    // geometry and a one-shot observer cross threads, not notification data.
    static final class PullHint {
        volatile SideBridge.Pull landing;
        // Anonymous progress only. Never log the component, task or intent.
        volatile int stage;
        boolean first;
    }
    PullHint predictPull(int rotation,int width,int height,float density) {
        Handler early=arrivals.firstPull();
        Handler bound=afterFinish;
        Handler shell=bound!=null ? bound : early;
        if (shell==null) return null;
        PullHint reply=new PullHint();
        reply.first=bound==null;
        shell.post(()->{
            try {
                // A real task can arrive between DOWN and this callback.
                // Never treat an unexpected looper as an empty desktop.
                Handler live=afterFinish;
                if (live!=null ? live.getLooper()!=Looper.myLooper() : shell!=arrivals.firstPull()) return;
                int user=(int)callStaticMethod(android.os.UserHandle.class,"myUserId");
                SideLanding.Plan plan=width>height && available() ?
                        TaskWindow.sideLanding(windows,user,rotation,width,height,density) : null;
                reply.landing=arrivals.new Pull(shell,plan,rotation,user,null,
                        available() ? SideLanding.Placement.GUARDED : SideLanding.Placement.EMPTY);
            } catch (Throwable unavailable) { ShellEntry.report(unavailable); }
        });
        return reply;
    }

    // Only a resolved component goes to Shell, not the PendingIntent
    // or notification. Each lookup owns a single gesture-local reply.
    void reusePull(PullHint reply,android.content.ComponentName target,int rotation,int width,int height) {
        Handler shell=afterFinish;
        if (shell==null || reply==null || target==null) return;
        shell.post(()->{
            try {
                if (!available() || reply.landing==null) return;
                int user=(int)callStaticMethod(android.os.UserHandle.class,"myUserId");
                var existing=TaskWindow.reusePull(windows,target,user,rotation,width,height);
                if (existing!=null) {
                    reply.landing=arrivals.new Pull(shell,null,rotation,user,existing,
                            SideLanding.Placement.GUARDED);
                    reply.stage=4;
                } else if (TaskWindow.differentPeer(windows,reply.landing.plan,target,user,rotation)) {
                    reply.landing=arrivals.new Pull(shell,reply.landing.plan,rotation,user,null,
                            SideLanding.Placement.PEER);
                    reply.stage=5;
                }
            } catch (Throwable unavailable) { /* optional host lookup; ordinary placement */ }
        });
    }

    void preserveCovers(SurfaceControl.Transaction tx) {
        if (tx!=null) {
            for (int i=0;i<windows.size();i++) windows.valueAt(i).preserveCover(tx);
        }
    }

    // Only a single-task TO_FRONT can be the focus request for a grab.
    Point reorderGrab(Object info,SurfaceControl.Transaction start) {
        if ((int)callMethod(info,"getType")!=3 || (int)callMethod(info,"getRootCount")!=1) return null;
        List<?> changes=(List<?>)callMethod(info,"getChanges");
        if (changes.size()!=1) return null;
        Object change=changes.get(0);
        if ((int)callMethod(change,"getMode")!=6) return null;
        RunningTaskInfo task=(RunningTaskInfo)callMethod(change,"getTaskInfo");
        TaskWindow w=task==null ? null : windows.get(task.taskId);
        return w==null ? null : w.reorderGrab(task,change,start,false);
    }

    private static boolean sidebar(RunningTaskInfo task) {
        if (task==null || getIntField(task,"displayId")!=0) return false;
        android.content.ComponentName app=task.baseIntent==null ? null : task.baseIntent.getComponent();
        if (app==null) app=task.topActivity;
        return app!=null && "dev.e7g.padflow".equals(app.getPackageName()) &&
                "dev.e7g.padflow.Picker$Side".equals(app.getClassName());
    }

    private boolean observesFinish;
    private boolean hasParkedTab() {
        for (int i=0;i<windows.size();i++)
            if (windows.valueAt(i).hasTab()) return true;
        return false;
    }

    boolean hasLauncherPose() {
        if (!observesFinish) return hasParkedTab();
        for (int i=0;i<windows.size();i++) {
            TaskWindow w=windows.valueAt(i);
            if (w.hasTab() || w.launcherProjected()) return true;
        }
        return false;
    }

    // processReadyQueue reset every root to its native origin. Desktop
    // close animates only CLOSE but submits the whole start transaction.
    // Keep the stationary sibling in that transaction, not a later pulse.
    void parkedClose(Object info,SurfaceControl.Transaction start,ClosePose closing) {
        if (!onShellThread() || !hasParkedTab() || (int)callMethod(info,"getFlags")!=0 ||
                (int)callMethod(info,"getRootCount")!=1) return;
        Point offset=(Point)callMethod(callMethod(info,"getRoot",0),"getOffset");
        if (offset.x!=0 || offset.y!=0) return;
        for (Object c:(List<?>)callMethod(info,"getChanges")) {
            if (!(callMethod(c,"getTaskInfo") instanceof RunningTaskInfo task)) continue;
            TaskWindow w=windows.get(task.taskId);
            if (w==null || !closing.peer(task.taskId,getIntField(task,"userId"),
                    (int)callMethod(c,"getMode"),w.hasTab(),w.inLauncher()) ||
                    (boolean)callMethod(task,"hasParentTask") || callMethod(c,"getSnapshot")!=null ||
                    callMethod(c,"getTopCompatActivityLeash")!=null) continue;
            Point pose=w.launcherPose(task,c,false);
            if (pose==null) continue;
            w.placeSidebar(start,pose);
            if (android.os.Trace.isEnabled()) android.os.Trace.setCounter("PadFlow.closePeer",1);
        }
    }

    Object launcherChange(Object info) {
        return sidebarChange(info,null,null,observesFinish);
    }

    // The private copy is still alive here. Bind only changes actually
    // remapped, and only when RemoteTransitionHandler accepted the launch.
    void launcherSent(Object binder,Object info,Object copy) {
        if (!observesFinish || binder==null) return;
        List<?> original=(List<?>)callMethod(info,"getChanges");
        List<?> sent=(List<?>)callMethod(copy,"getChanges");
        if (sent.size()!=original.size()) return;
        for (int i=0;i<original.size();i++) {
            Object c=original.get(i);
            if ((int)callMethod(c,"getMode")!=6) continue;
            RunningTaskInfo task=(RunningTaskInfo)callMethod(c,"getTaskInfo");
            TaskWindow w=task==null ? null : windows.get(task.taskId);
            if (w==null || !w.launcherProjected()) continue;
            Rect dst=(Rect)callMethod(sent.get(i),"getStartAbsBounds");
            if (!dst.equals(callMethod(c,"getStartAbsBounds")))
                w.launcherSent(binder,task,dst);
        }
    }

    // Only consumers that rebuild positions from bounds see private
    // same-size layouts. Never edit WM's shared Change.
    private final java.util.WeakHashMap<Object,Object> sideCopies=new java.util.WeakHashMap<>();

    Object sidebarChange(Object info,SurfaceControl.Transaction tx) {
        return sidebarChange(info,tx,null);
    }

    // A non-null transaction adjusts only the original position. The
    // default animator and Quickstep also need independent bounds.
    Object sidebarChange(Object info,SurfaceControl.Transaction tx,Point held) {
        return sidebarChange(info,tx,held,false);
    }

    private Object sidebarChange(Object info,SurfaceControl.Transaction tx,Point held,boolean launcher) {
        int type=(int)callMethod(info,"getType");
        if ((type!=1 && type!=2 && type!=3) || (int)callMethod(info,"getRootCount")!=1) return null;
        if (held!=null && (tx!=null || type!=3)) return null;
        if (!launcher && type!=2 && held==null && !hasParkedTab()) return null;
        List<?> changes=(List<?>)callMethod(info,"getChanges");
        if (held!=null && changes.size()!=1) return null;
        int user=-1;
        for (int i=0;type==2 && i<changes.size();i++) {
            Object c=changes.get(i);
            if ((int)callMethod(c,"getMode")!=2) continue;
            RunningTaskInfo side=(RunningTaskInfo)callMethod(c,"getTaskInfo");
            if (sidebar(side)) user=getIntField(side,"userId");
        }
        boolean closingRail=type==2 && user>=0;
        if (type==2 && !closingRail) return null;
        Point offset=(Point)callMethod(callMethod(info,"getRoot",0),"getOffset");
        if (offset.x!=0 || offset.y!=0) return null;
        Object copy=null;
        for (int i=0;i<changes.size();i++) {
            Object c=changes.get(i);
            if ((int)callMethod(c,"getMode")!=6) continue;
            RunningTaskInfo task=(RunningTaskInfo)callMethod(c,"getTaskInfo");
            TaskWindow w=task==null ? null : windows.get(task.taskId);
            if (w==null || (closingRail && getIntField(task,"userId")!=user)) continue;
            Point pose=held!=null ? held : w.launcherPose(task,c,launcher);
            if (pose==null && closingRail) pose=w.sidebarPose(task,c);
            if (pose==null) continue;
            if (tx!=null) {
                w.placeSidebar(tx,pose);
                continue;
            }
            // One private copy per transition, including all stationary peers.
            // DefaultTransitionHandler writes native positions after setupStartState.
            if (copy==null) {
                if (sideCopies.containsKey(info) || (int)callMethod(info,"getFlags")!=0) return null;
                for (int j=0;j<changes.size();j++) {
                    Object item=changes.get(j);
                    if (callMethod(item,"getSnapshot")!=null ||
                            callMethod(item,"getTopCompatActivityLeash")!=null) {
                        if (android.os.Trace.isEnabled()) android.os.Trace.setCounter("PadFlow.tabSkip",13);
                        return null;
                    }
                }
                copy=callMethod(info,"localRemoteCopy");
                sideCopies.put(info,copy);
            }
            try {
                Object fit=((List<?>)callMethod(copy,"getChanges")).get(i);
                Rect target=new Rect((Rect)callMethod(c,"getEndAbsBounds"));
                target.offsetTo(pose.x,pose.y);
                // DefaultTransitionHandler re-crops the leash AFTER our
                // start transaction edits. Use the submitted local height
                // on both ends of this private, same-size focus CHANGE.
                if (held!=null) {
                    int height=w.heldHeight(c,target.height());
                    if (height!=target.height()) {
                        target.bottom=target.top+height;
                        if (android.os.Trace.isEnabled())
                            android.os.Trace.setCounter("PadFlow.frontBounds",height);
                    }
                }
                callMethod(fit,"setStartAbsBounds",target);
                callMethod(fit,"setEndAbsBounds",target);
                callMethod(fit,"setEndRelOffset",pose.x,pose.y);
                if (held!=null) ShellEntry.liftPhase(44);
                if (android.util.Log.isLoggable("PadFlowPlace",android.util.Log.DEBUG))
                    android.util.Log.d("PadFlowPlace","sidebar start mapped");
            } catch (RuntimeException | Error failed) {
                releaseSidebarCopy(info);
                throw failed;
            }
        }
        return copy;
    }

    void releaseSidebarCopy(Object info) {
        if (sideCopies.isEmpty()) return;
        Object copy=sideCopies.remove(info);
        if (copy!=null) {
            try { callMethod(copy,"releaseAllSurfaces"); }
            catch (Throwable failure) { ShellEntry.report(failure); }
        }
    }

    // DefaultTransitionHandler has submitted the start state, possibly
    // replacing an already projected task with its native WM rectangle.
    // Restore compact geometry underneath the display's rotation cover,
    // not only when the finish observer runs. Never hold the transition.
    void rotationStarted(Object info) {
        if ((int)callMethod(info,"getType")!=6 || (int)callMethod(info,"getRootCount")!=1) return;
        List<?> changes=(List<?>)callMethod(info,"getChanges");
        for (int i=0;i<changes.size();i++) {
            Object c=changes.get(i);
            if (!(boolean)callMethod(c,"hasFlags",32) || (int)callMethod(c,"getEndDisplayId")!=0 ||
                    (int)callMethod(c,"getMode")!=6) continue;
            int from=(int)callMethod(c,"getStartRotation"),to=(int)callMethod(c,"getEndRotation");
            if (from<0 || from>3 || to<0 || to>3 || ((from^to)&1)==0) return;
            for (int j=windows.size()-1;j>=0;j--) windows.valueAt(j).rotationStarted(to);
            return;
        }
    }

    TaskWindow awaitingBarPose(Object binder) {
        for (int i=0;i<windows.size();i++) {
            TaskWindow w=windows.valueAt(i);
            if (w.awaitingBarPose(binder)) return w;
        }
        return null;
    }

    void install(ClassLoader loader) {
        try { reopen.install(loader); }
        catch (Throwable missing) { ShellEntry.report(missing); }
        // Only substitute the adapter's private translation. Leave the shared
        // Change, launcher data, crop, initial transaction and timing to Shell.
        try {
            String base="com.android.wm.shell.";
            findAndHookMethod(base+"transition.DefaultSurfaceAnimator",loader,"buildWindowAnimation",
                    android.view.animation.Animation.class,"android.window.TransitionInfo$Change",
                    SurfaceControl.class,java.util.function.Consumer.class,base+"shared.TransactionPool",
                    base+"common.ShellExecutor",Point.class,float.class,Rect.class,
                    base+"transition.TransitionAnimationHelper$RoundedContentPerDisplay",new XC_MethodHook(){
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    if (!onShellThread()) return;
                    try {
                        Object c=p.args[1];
                        if (c==null || p.args[2]!=callMethod(c,"getLeash")) return;
                        RunningTaskInfo info=(RunningTaskInfo)callMethod(c,"getTaskInfo");
                        if (info==null || !ShellEntry.eligible(info)) return;
                        int mode=(int)callMethod(c,"getMode");
                        if ((mode!=1 && mode!=3) || callMethod(c,"getParent")!=null ||
                                (int)callMethod(c,"getStartRotation")!=(int)callMethod(c,"getEndRotation")) return;
                        TaskWindow w=windows.get(info.taskId);
                        Point pos=w==null ? null : w.launchPosition(info,(Rect)callMethod(c,"getEndAbsBounds"),
                                (Point)p.args[6]);
                        if (pos!=null) p.args[6]=pos;
                        if (android.util.Log.isLoggable("PadFlowPlace",android.util.Log.DEBUG))
                            android.util.Log.d("PadFlowPlace","adapter="+mode+" registered="+(w!=null)+
                                    " remap="+(pos!=null));
                    } catch (Throwable failure) { ShellEntry.report(failure); }
                }
            });
        } catch (Throwable missing) { ShellEntry.report(missing); }
        try { new BarBridge(this).install(loader); }
        catch (Throwable missing) { ShellEntry.report(missing); }
        try {
            findAndHookMethod("com.android.wm.shell.freeform.FreeformTaskTransitionObserver",loader,
                    "onTransitionFinished",IBinder.class,boolean.class,new XC_MethodHook(){
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    if (!available()) return;
                    try {
                        if (p.hasThrowable()) return;
                        Object transitions=getObjectField(p.thisObject,"mTransitions");
                        Map<?,?> active=(Map<?,?>)getObjectField(transitions,"mKnownTransitions");
                        Object record=active.get(p.args[0]);
                        if (record==null) return;
                        boolean aborted=(boolean)p.args[1];
                        List<?> merged=(List<?>)getObjectField(record,"mMerged");
                        if (merged==null || merged.isEmpty()) {
                            finish(record,aborted,null);
                        } else {
                            // Repaint merged tasks next frame. Only a proven
                            // empty focus tail may carry the launcher's pose
                            // through the parent's in-flight transaction.
                            SparseBooleanArray seen=new SparseBooleanArray();
                            for (int i=merged.size()-1;i>=0;i--) finish(merged.get(i),aborted,seen);
                            finish(record,aborted,seen);
                        }
                    } catch (Throwable failure) { ShellEntry.report(failure); }
                    finally {
                        // A missing ActiveTransition cannot supply a finish
                        // transaction. Still relinquish its parent offset.
                        for (int i=0;i<windows.size();i++) {
                            TaskWindow w=windows.valueAt(i);
                            if (w.inLauncher()) try { w.finishLauncher(p.args[0],null); }
                            catch (Throwable failure) { ShellEntry.report(failure); }
                        }
                    }
                }
            });
            observesFinish=true;
        } catch (Throwable missing) { ShellEntry.report(missing); }

        // Resolve both listeners and their captures before enabling any frame edits.
        Class<?> end=findClass(END,loader), update=findClass(UPDATE,loader);
        for (String f:new String[]{OFFSET,"$taskId$inlined","$finishTransaction$inlined",
                "$leash$inlined","$endBounds$inlined"}) findField(end,f);
        for (String f:new String[]{"$taskId","$updateTransaction","$leash"}) findField(update,f);
        findAndHookMethod(end,"onAnimationCancel",Animator.class,new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (!available()) return;
                TaskWindow window=windows.get(getIntField(p.thisObject,"$taskId$inlined"));
                if (window!=null) window.cancelEntry(p.args[0]);
            }
        });
        findAndHookMethod(end,"onAnimationEnd",Animator.class,new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (!available() || !(p.args[0] instanceof ValueAnimator animator)) return;
                TaskWindow w=windows.get(getIntField(p.thisObject,"$taskId$inlined"));
                if (w==null || !w.entering(animator)) return;
                try {
                    SurfaceControl leash=(SurfaceControl)getObjectField(p.thisObject,"$leash$inlined");
                    SurfaceControl.Transaction tx=(SurfaceControl.Transaction)
                            getObjectField(p.thisObject,"$finishTransaction$inlined");
                    Point offset=(Point)getObjectField(p.thisObject,OFFSET);
                    Rect bounds=(Rect)getObjectField(p.thisObject,"$endBounds$inlined");
                    if (!leash.isValid()) { w.abortEntry(); return; }
                    EnterPose pose=w.finishEntry(animator,offset,bounds);
                    if (pose==null) { tx.setScale(leash,1,1); return; }
                    // Change only the listener's private capture while it writes
                    // setPosition. Never modify the shared TransitionInfo.Point.
                    p.setObjectExtra("pfOffset",offset);
                    setObjectField(p.thisObject,OFFSET,new Point(pose.x,pose.y));
                    tx.setScale(leash,pose.scale,pose.scale);
                } catch (Throwable failure) {
                    restoreOffset(p); w.abortEntry(); ShellEntry.report(failure);
                }
            }
            @Override protected void afterHookedMethod(MethodHookParam p) { restoreOffset(p); }
            private void restoreOffset(MethodHookParam p) {
                Object original=p.getObjectExtra("pfOffset");
                if (original!=null) setObjectField(p.thisObject,OFFSET,original);
            }
        });
        findAndHookMethod(update,"onAnimationUpdate",ValueAnimator.class,new XC_MethodHook(){
            // Callbacks are serial on the bound Shell looper. No holder per frame.
            private Rect scratch;
            private Object listener;
            private int x,y;

            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (!available() || scratch!=null) return;
                TaskWindow w=windows.get(getIntField(p.thisObject,"$taskId"));
                if (w==null) return;
                ValueAnimator animator=(ValueAnimator)p.args[0];
                try {
                    if (!(animator.getAnimatedValue() instanceof Rect r) || r.isEmpty()) return;
                    SurfaceControl leash=(SurfaceControl)getObjectField(p.thisObject,"$leash");
                    EnterPose pose=w.enterFrame(animator,leash,r,ticket);
                    if (pose==null) return;
                    SurfaceControl.Transaction tx=(SurfaceControl.Transaction)
                            getObjectField(p.thisObject,"$updateTransaction");
                    tx.setScale(leash,pose.scale,pose.scale);
                    // ResizeVeil.relayout writes the parent position again from
                    // this evaluated Rect. Preserve its size and restore on exit.
                    x=r.left; y=r.top; scratch=r; listener=p.thisObject;
                    r.offsetTo(pose.x,pose.y);
                } catch (Throwable failure) {
                    if (w.entering(animator)) w.abortEntry();
                    ShellEntry.report(failure);
                }
            }
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (scratch!=null && listener==p.thisObject && thread==Looper.myLooper()) {
                    scratch.offsetTo(x,y); scratch=null; listener=null;
                }
            }
        });
    }

    // clover Transitions.onFinish submits parent.finish, then each
    // merged start and finish in list order. Even a rootless, aborted
    // TO_FRONT can leave the native task bounds as the last writer.
    // Never edit a live child transition or apply a transaction here.
    private SurfaceControl.Transaction focusTail(Object record) {
        List<?> list=(List<?>)getObjectField(record,"mMerged");
        if (list==null || list.size()!=1) return null;
        Object child=list.get(0);
        Object info=getObjectField(child,"mInfo");
        if (info==null || !SideArrival.LaunchFrame.emptyFront(list.size(),getBooleanField(child,"mAborted"),
                (int)callMethod(info,"getType"),(int)callMethod(info,"getFlags"),
                (int)callMethod(info,"getRootCount"),((List<?>)callMethod(info,"getChanges")).size()))
            return null;
        SurfaceControl.Transaction parent=(SurfaceControl.Transaction)getObjectField(record,"mFinishT");
        SurfaceControl.Transaction start=(SurfaceControl.Transaction)getObjectField(child,"mStartT");
        SurfaceControl.Transaction finish=(SurfaceControl.Transaction)getObjectField(child,"mFinishT");
        SurfaceControl.Transaction tail=SideArrival.LaunchFrame.last(parent,start,finish);
        if (tail!=null && android.os.Trace.isEnabled())
            android.os.Trace.setCounter("PadFlow.focusTail",finish!=null ? 3 : start!=null ? 2 : 1);
        return tail;
    }

    private void finish(Object record,boolean parentAborted,SparseBooleanArray seen) {
        Object info=getObjectField(record,"mInfo");
        boolean aborted=parentAborted || info==null || getBooleanField(record,"mAborted");
        SurfaceControl.Transaction tx=seen==null && !aborted ?
                (SurfaceControl.Transaction)getObjectField(record,"mFinishT") : null;
        for (int i=0;i<windows.size();i++) {
            TaskWindow w=windows.valueAt(i);
            if (!w.inLauncher()) continue;
            try {
                Object binder=getObjectField(record,"mToken");
                if (!w.launcherOwner(binder)) continue;
                SurfaceControl.Transaction pose=tx;
                if (seen!=null && !aborted) try { pose=focusTail(record); }
                catch (Throwable failure) { ShellEntry.report(failure); }
                w.finishLauncher(binder,pose);
            } catch (Throwable failure) { ShellEntry.report(failure); }
        }
        if (info==null) return;
        releaseSidebarCopy(info);
        List<?> changes=(List<?>)callMethod(info,"getChanges");
        boolean closedSide=false;
        for (int i=0;i<changes.size();i++) {
            Object change=changes.get(i);
            RunningTaskInfo task=(RunningTaskInfo)callMethod(change,"getTaskInfo");
            if (task==null) continue;
            int id=task.taskId;
            TaskWindow w=windows.get(id);
            if (w!=null && !w.afterBarTransition(record)) continue;
            if (seen!=null) {
                if (seen.get(task.taskId)) continue;
                seen.put(task.taskId,true);
            }
            int mode=(int)callMethod(change,"getMode");
            if ((mode==1 || (mode==3 && (int)callMethod(info,"getType")==1)) &&
                    (aborted || (tx!=null && ShellEntry.eligible(task)))) {
                Object incoming=getObjectField(task,"token");
                boolean isolated=!aborted && changes.size()==1 && SideArrival.isolatedOpen(
                        (int)callMethod(info,"getType"),(int)callMethod(info,"getFlags"),
                        (int)callMethod(info,"getRootCount"),changes.size(),
                        callMethod(change,"getParent")==null && !(boolean)callMethod(task,"hasParentTask"),
                        (int)callMethod(change,"getStartRotation"),(int)callMethod(change,"getEndRotation"));
                for (int j=0;j<windows.size();j++) {
                    TaskWindow peer=windows.valueAt(j);
                    if (mode==3 && !peer.pairedReturn(incoming)) continue;
                    if (aborted) peer.abortPreview(incoming);
                    else peer.preservePreview(incoming,tx,isolated);
                }
            }
            if (!aborted && mode==2 && sidebar(task)) closedSide=true;
            if (!aborted && mode!=1 && mode!=3 && mode!=6) continue;
            if (w!=null) w.transitionFinished(task,aborted,tx,ticket,mode==6 ? change : null);
            if (!aborted && tx!=null && w!=null && mode==6 && changes.size()==1 &&
                    (int)callMethod(info,"getType")==3 && (int)callMethod(info,"getRootCount")==1)
                w.reorderGrab(task,change,tx,true);
            if (!aborted && w!=null && (mode==3 || mode==6))
                w.finishSlide(tx,task,change,false);
            // The observer is called before finishTransition. The organizer
            // can still have the *old* focus or be missing the new task.
            if (!aborted && seen==null && (mode==1 || mode==3) && ShellEntry.eligible(task)) {
                Object expected=getObjectField(task,"token");
                // Skip the registration grace period only for a ready OPEN
                // group. Focus itself may arrive later, in either callback order.
                boolean early=mode==1 && w!=null && w.placementRegistered(windows);
                int openingMode=mode==1 || (int)callMethod(info,"getType")==1 ? mode : 0;
                afterFinish.postDelayed(()->{
                    TaskWindow current=windows.get(id);
                    if (current==null || (w!=null && w!=current)) return;
                    try { current.afterOpen(expected,windows,openingMode,early); }
                    catch (Throwable e) { ShellEntry.report(e); }
                },early ? 0 : 64);
            }
        }
        preserveCovers(tx);
        if (closedSide && (int)callMethod(info,"getRootCount")==1) {
            for (int i=0;i<windows.size();i++) windows.valueAt(i).finishSlide(tx,null,null,true);
            if (tx!=null) sidebarChange(info,tx);
        }
    }
}
