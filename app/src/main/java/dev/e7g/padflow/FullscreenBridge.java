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
                        // Some ready callbacks precede onTaskVanished. In that
                        // order the animator itself owns the reset, not the timer.
                        if (restore!=null && restore.exit==a) restore.clear();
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
        if (android.os.Build.VERSION.SDK_INT==37) {
            try { observeDraw(loader); }
            catch (RuntimeException | LinkageError unavailable) { /* use unpin redraw */ }
        }
    }

    private boolean drawHooks;
    private volatile DrawOffer offer;

    private final class DrawOffer implements Runnable {
        final Handler owner;
        final OverviewGate.SwitchDraw gate;
        final java.lang.ref.WeakReference<SurfaceControl> leash;
        DrawOffer(Handler owner,OverviewGate.SwitchRoot root,SurfaceControl task) {
            leash=new java.lang.ref.WeakReference<>(task);
            this.owner=owner;
            gate=new OverviewGate.SwitchDraw(root,SystemClock.elapsedRealtime());
        }
        @Override public void run() {
            if (offer==this) offer=null;
        }
    }

    boolean supportsSwitchDraw(Handler owner) {
        return drawHooks && Looper.myLooper()==owner.getLooper() && offer==null;
    }

    boolean armSwitchDraw(Handler owner,int id,int user,Object token,SurfaceControl task,int width,int height) {
        DrawOffer draw=new DrawOffer(owner,new OverviewGate.SwitchRoot(id,user,token,width,height),task);
        if (!owner.postDelayed(draw,161)) return false;
        offer=draw;
        return true;
    }

    // Same request boundary as SideBridge, but only after a matching
    // freeform unpin and only for the selected freeform TO_FRONT root.
    // Never alter a handler's WCT or submit a transition ourselves.
    private void observeDraw(ClassLoader loader) {
        findAndHookMethod("com.android.wm.shell.transition.Transitions",loader,
                "dispatchRequest",android.os.IBinder.class,"android.window.TransitionRequestInfo",
                "com.android.wm.shell.transition.DefaultMixedHandler",new XC_MethodHook(){
            @Override protected void afterHookedMethod(MethodHookParam p) {
                DrawOffer draw=offer;
                if (draw==null || Looper.myLooper()!=draw.owner.getLooper() ||
                        p.hasThrowable() || p.args[2]!=null) return;
                try {
                    Object info=p.args[1];
                    if (!(callMethod(info,"getTriggerTask") instanceof RunningTaskInfo task) ||
                            !ShellEntry.eligible(task) || !task.isRunning ||
                            !getBooleanField(task,"isFocused") || !getBooleanField(task,"isVisible") ||
                            !getBooleanField(task,"isResizeable") || !getBooleanField(task,"supportsMultiWindow") ||
                            !draw.gate.root.sameRoot(task.taskId,getIntField(task,"userId"),
                                    getObjectField(task,"token"),getIntField(task,"displayId"),
                                    (boolean)callMethod(task,"hasParentTask")) ||
                            callMethod(info,"getDisplayChanges")!=null || callMethod(info,"getPipChange")!=null ||
                            callMethod(info,"getRemoteTransition")!=null || callMethod(info,"getUserChange")!=null ||
                            callMethod(info,"getRequestedLocation")!=null ||
                            callMethod(info,"getFullscreenRequestChange")!=null ||
                            callMethod(info,"getWindowingLayerChange")!=null) return;
                    Object config=getObjectField(getObjectField(task,"configuration"),"windowConfiguration");
                    Rect end=(Rect)callMethod(config,"getBounds");
                    if (draw.gate.request(p.args[0],getObjectField(p.thisObject,"mOrganizer"),
                            (int)callMethod(info,"getType"),(int)callMethod(info,"getFlags"),
                            (int)callMethod(config,"getRotation"),end.left,end.top,end.width(),end.height(),
                            SystemClock.elapsedRealtime())) CornerRelay.phase(11);
                } catch (RuntimeException | LinkageError unsupported) { draw.run(); }
            }
        });
        findAndHookMethod("android.window.WindowOrganizer",loader,"startTransition",
                android.os.IBinder.class,"android.window.WindowContainerTransaction",new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                DrawOffer draw=offer;
                if (draw==null || Looper.myLooper()!=draw.owner.getLooper() ||
                        !draw.gate.take(p.args[0],p.thisObject,p.args[1]==null,SystemClock.elapsedRealtime())) return;
                draw.run();
                SurfaceControl task=draw.leash.get();
                if (task==null || !task.isValid()) return;
                SurfaceControl.Transaction tx=new SurfaceControl.Transaction();
                try {
                    if (android.os.Trace.isEnabled())
                        tx.addTransactionCommittedListener(draw.owner::post,()->CornerRelay.phase(9));
                    Object wct=newInstance(findClass("android.window.WindowContainerTransaction",null));
                    // A single WM operation changes the mode and couples
                    // the projection reset to that new main-window draw.
                    OverviewGate.SwitchRoot root=draw.gate.root;
                    callMethod(wct,"setWindowingMode",root.token(),1);
                    callMethod(wct,"setBounds",root.token(),new Rect());
                    reset(tx,task,new Rect(0,0,root.width(),root.height()));
                    callMethod(wct,"setBoundsChangeTransaction",root.token(),tx);
                    p.setObjectExtra("pfSwitchDraw",tx);
                    p.args[1]=wct;
                    cut=new Cut(draw,p.args[0]);
                    draw.owner.postDelayed(cut,321);
                    CornerRelay.phase(12);
                } catch (RuntimeException | LinkageError unsupported) { tx.close(); }
            }
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (p.getObjectExtra("pfSwitchDraw") instanceof SurfaceControl.Transaction tx) tx.close();
            }
        });
        observeSizeAnimation(loader);
        drawHooks=true;
    }

    private Cut cut;
    private volatile Object directChange;

    private final class Cut implements Runnable {
        final DrawOffer draw;
        final Object transition;
        Cut(DrawOffer draw,Object transition) {
            this.draw=draw;
            this.transition=transition;
        }
        @Override public void run() {
            if (cut==this) cut=null;
        }
    }

    // The default handler would start a second size animation using the
    // centered WM bounds, not the projected mini. Let only that handler
    // see the no-snapshot path while it processes this exact CHANGE.
    // Leave shared transition data and snapshot ownership with Shell.
    private void observeSizeAnimation(ClassLoader loader) {
        findAndHookMethod("android.window.TransitionInfo$Change",loader,"getSnapshot",new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (p.thisObject!=directChange) return;
                Cut current=cut;
                if (current!=null && Looper.myLooper()==current.draw.owner.getLooper()) p.setResult(null);
            }
        });
        findAndHookMethod("com.android.wm.shell.transition.DefaultTransitionHandler",loader,
                "startAnimation",android.os.IBinder.class,"android.window.TransitionInfo",
                SurfaceControl.Transaction.class,SurfaceControl.Transaction.class,
                "com.android.wm.shell.transition.Transitions$TransitionFinishCallback",new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                Cut c=cut;
                if (c==null || c.transition!=p.args[0] || directChange!=null ||
                        Looper.myLooper()!=c.draw.owner.getLooper()) return;
                try {
                    Object info=p.args[1];
                    if ((int)callMethod(info,"getType")!=3 || (int)callMethod(info,"getFlags")!=0 ||
                            (int)callMethod(info,"getRootCount")!=1) return;
                    SurfaceControl original=c.draw.leash.get();
                    if (original==null || !original.isValid()) return;
                    var gate=c.draw.gate;
                    for (Object change:(java.util.List<?>)callMethod(info,"getChanges")) {
                        if (!matchesRoot(gate.root,(RunningTaskInfo)callMethod(change,"getTaskInfo"))) continue;
                        Rect from=(Rect)callMethod(change,"getStartAbsBounds");
                        Rect end=(Rect)callMethod(change,"getEndAbsBounds");
                        if (callMethod(change,"getParent")!=null || end.left!=0 || end.top!=0 ||
                                !gate.direct((int)callMethod(change,"getMode"),
                                        (int)callMethod(change,"getStartRotation"),
                                        (int)callMethod(change,"getEndRotation"),from.left,from.top,
                                        from.width(),from.height(),end.width(),end.height(),
                                        SystemClock.elapsedRealtime()) ||
                                !(callMethod(change,"getLeash") instanceof SurfaceControl leash) ||
                                !leash.isValid() || !(boolean)callMethod(original,"isSameSurface",leash) ||
                                !(callMethod(change,"getSnapshot") instanceof SurfaceControl old) ||
                                !old.isValid()) return;
                        SurfaceControl.Transaction start=(SurfaceControl.Transaction)p.args[2];
                        reset(start,leash,end);
                        start.setVisibility(leash,true).setAlpha(leash,1).setVisibility(old,false);
                        p.setObjectExtra("pfDirect",c);
                        directChange=change;
                        android.util.Log.d("PadFlowLift","quick direct start");
                        return;
                    }
                } catch (RuntimeException | LinkageError unavailable) { c.run(); }
            }
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (p.getObjectExtra("pfDirect") instanceof Cut c) {
                    directChange=null;
                    c.run();
                }
            }
        });
    }

    private static void reset(SurfaceControl.Transaction tx,SurfaceControl target,Rect full) {
        TaskCurve.apply(tx,target,0);
        tx.setScale(target,1,1).setPosition(target,0,0).setCrop(target,full);
    }

    private static boolean matchesRoot(OverviewGate.SwitchRoot root,RunningTaskInfo info) {
        return info!=null && info.taskId==root.id() && root.matches(info.taskId,
                getIntField(info,"userId"),getObjectField(info,"token"),
                (int)callMethod(info,"getWindowingMode"),getIntField(info,"displayId"),
                (boolean)callMethod(info,"hasParentTask")) && (int)callMethod(info,"getActivityType")==1;
    }

    boolean joinSwitch(Handler owner,Object organizer,SurfaceControl leash,RunningTaskInfo task,
                       Object token,Rect full) {
        return join(owner,organizer,leash,task,token,full,null);
    }

    boolean joinMini(Handler owner,Object organizer,SurfaceControl leash,RunningTaskInfo task,
                     Object token,Rect full) {
        ExitPose a=pending;
        if (a==null || shell==null || shell.getLooper()!=owner.getLooper() ||
                !a.holdMini(task.taskId,getIntField(task,"userId"),token,
                        full.width(),full.height(),SystemClock.elapsedRealtime())) return false;
        return join(owner,organizer,leash,task,token,full,a);
    }

    private boolean join(Handler owner,Object organizer,SurfaceControl leash,RunningTaskInfo task,
                         Object token,Rect full,ExitPose exit) {
        if (!observing || restore!=null || Looper.myLooper()!=owner.getLooper()) return false;
        var root=new OverviewGate.SwitchRoot(task.taskId,getIntField(task,"userId"),token,
                full.width(),full.height());
        Restore r=new Restore(owner,organizer,leash,root,exit);
        if (!owner.postDelayed(r,96)) return false;
        restore=r;
        return true;
    }

    private final class Restore implements Runnable {
        final Handler owner;
        final Object organizer;
        final java.lang.ref.WeakReference<SurfaceControl> borrowed;
        final OverviewGate.SwitchRoot root;
        final ExitPose exit;
        final long issued=SystemClock.elapsedRealtime();

        Restore(Handler owner,Object organizer,SurfaceControl leash,OverviewGate.SwitchRoot root,ExitPose exit) {
            this.owner=owner; this.organizer=organizer; this.root=root;
            this.exit=exit;
            borrowed=new java.lang.ref.WeakReference<>(leash);
        }

        boolean matches(RunningTaskInfo info) {
            return matchesRoot(root,info);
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
                if (exit==null) CornerRelay.phase(8);
                clear();
                android.util.Log.d("PadFlowLift",exit==null ? "quick restore joined" : "mini exit joined");
                return;
            }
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
                android.util.Log.d("PadFlowLift",exit==null ? "quick restore fallback" : "mini exit fallback");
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
        DrawOffer draw=offer;
        if (draw!=null && draw.gate.root.id()==id) draw.run();
        if (cut!=null && cut.draw.gate.root.id()==id) cut.run();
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
