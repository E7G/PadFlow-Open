package dev.e7g.padflow;

import android.app.ActivityManager.RunningTaskInfo;
import android.app.AndroidAppHelper;
import android.app.BroadcastOptions;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Rect;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.view.SurfaceControl;
import java.util.List;
import java.util.Map;
import de.robv.android.xposed.XC_MethodHook;
import static de.robv.android.xposed.XposedHelpers.*;

/** A15: keep the closing task in the Home finish when possible.
 * Otherwise omit the redundant TO_FRONT tween. No task token or surface
 * crosses the process boundary; Shell always uses its own live state. */
final class PhoneReturn extends BroadcastReceiver {
    private static final String ACTION="dev.e7g.padflow.PHONE_RETURN";
    private static final String ACCESS="android.permission.MANAGE_ACTIVITY_TASKS";
    private static final String HOME="com.android.launcher3";
    private static final int TO_FRONT=3;
    private final HostProfile.ReturnHint hint=new HostProfile.ReturnHint();
    private final HostProfile.HomeTicket ticket=new HostProfile.HomeTicket();
    private final android.util.SparseArray<TaskWindow> windows;

    PhoneReturn(android.util.SparseArray<TaskWindow> windows) { this.windows=windows; }

    static int minimumHeight(Object info,float density) {
        int px=getIntField(info,"minHeight");
        return px>0 ? px : (int)Math.ceil(Math.max(250,getIntField(info,"defaultMinSize"))*density);
    }
    private final ThreadLocal<Closing> finishing=new ThreadLocal<>();
    private record Closing(Object transition,Object token,SurfaceControl surface,
                           SurfaceControl.Transaction finish,Rect source,Rect target,Rect visual,float density,
                           boolean pair,int rotation) {}

    // The existing task owns its own always-on-top bit. Only claim the bit
    // we set on the arriving root, so maximize can release it before exit.
    private static final HostProfile.HomeRaise raise=new HostProfile.HomeRaise();

    static boolean takeRaise(Object token,Rect bounds) {
        return raise.take(token,bounds.left,bounds.top,bounds.right,bounds.bottom,
                SystemClock.elapsedRealtime());
    }

    // WindowDecoration.relayout and the abort repair both write window-sized
    // crops. Don't let either clip a still-projected fullscreen buffer.
    private static final class CaptionFence implements Runnable {
        private final Handler owner=new Handler(Looper.myLooper());
        private final Object token;
        private final Rect target;
        private final int rotation;
        private Runnable waiting;

        CaptionFence(Closing c,SurfaceControl.Transaction draw) {
            token=c.token;
            target=c.target;
            rotation=c.rotation;
            draw.addTransactionCommittedListener(owner::post,()->{
                owner.removeCallbacks(this);
                release(true);
            });
        }
        @Override public void run() { release(false); }
        private void release(boolean committed) {
            Runnable next=waiting;
            waiting=null;
            if (!fences.get().remove(token,this)) return;
            if (next!=null) {
                android.util.Log.d("PadFlowSwipe",committed ? "Home draw ready" : "Home draw expired");
                // A watchdog is not proof that the old buffer has been replaced.
                if (committed) next.run();
            }
        }
    }
    // A second app may finish its spring while the first is still drawing.
    // The organizer and commit callbacks run on the owning Shell looper.
    private static final ThreadLocal<Map<Object,CaptionFence>> fences=
            ThreadLocal.withInitial(android.util.ArrayMap::new);

    static boolean projectingTurn(Object token,Rect bounds,int rotation) {
        CaptionFence f=fences.get().get(token);
        return f!=null && rotation!=0 && rotation==f.rotation &&
                f.owner.getLooper()==Looper.myLooper() && f.token.equals(token) && f.target.equals(bounds);
    }

    static void afterHomeDraw(Object token,Rect bounds,Runnable action) {
        CaptionFence f=fences.get().get(token);
        if (f!=null && f.owner.getLooper()==Looper.myLooper() && f.token.equals(token) &&
                f.target.equals(bounds)) f.waiting=action;
        else action.run();
    }

    static boolean finishHome(Context context,IBinder controller,int task,HostProfile.PhoneLanding goal,int rotation) {
        if (controller==null) return false;
        Intent intent=new Intent(ACTION);
        android.os.Bundle extras=new android.os.Bundle();
        // Return the controller only to its owner, not a task identifier
        // that could match a later gesture on the same application.
        extras.putBinder("home",controller);
        extras.putInt("peer",goal.peer());
        extras.putInt("second",goal.second());
        extras.putInt("rotation",rotation);
        intent.putExtras(extras);
        Rect bounds=new Rect(goal.left(),goal.top(),goal.right(),goal.bottom());
        return send(context,intent,SystemClock.elapsedRealtimeNanos(),task,bounds);
    }

    static long offer(Context context,int task,Rect bounds) {
        long issued=SystemClock.elapsedRealtimeNanos();
        return notifyShell(context,issued,task,bounds) ? issued : 0;
    }

    static void cancel(Context context,long issued) {
        notifyShell(context,issued,-1,null);
    }

    private static boolean notifyShell(Context context,long issued,int task,Rect bounds) {
        return send(context,new Intent(ACTION),issued,task,bounds);
    }

    private static boolean send(Context context,Intent intent,long issued,int task,Rect bounds) {
        try {
            Intent hint=intent.setPackage("com.android.systemui")
                    .addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY | Intent.FLAG_RECEIVER_FOREGROUND)
                    .putExtra("stamp",issued).putExtra("task",task).putExtra("bounds",bounds);
            context.sendBroadcast(hint,ACCESS,BroadcastOptions.makeBasic()
                    .setShareIdentityEnabled(true).toBundle());
            return true;
        } catch (RuntimeException unavailable) { ShellEntry.report(unavailable); return false; }
    }

    @Override public void onReceive(Context context,Intent intent) {
        try {
            if (!ACTION.equals(intent.getAction()) || !HOME.equals(getSentFromPackage()) ||
                    getSentFromUid()!=context.getPackageManager().getPackageUid(HOME,0)) return;
            Rect bounds=intent.getParcelableExtra("bounds",Rect.class);
            int id=intent.getIntExtra("task",-1);
            if (intent.hasExtra("home")) {
                IBinder controller=intent.getExtras().getBinder("home");
                if (controller instanceof android.os.Binder && bounds!=null && id>=0)
                    ticket.offer(controller,intent.getLongExtra("stamp",0),SystemClock.elapsedRealtimeNanos(),
                            id,bounds.left,bounds.top,bounds.right,bounds.bottom,intent.getIntExtra("peer",-1),
                            intent.getIntExtra("second",-1),intent.getIntExtra("rotation",-1));
                return;
            }
            if (bounds==null) {
                if (id!=-1) return;
                bounds=new Rect();
            }
            hint.receive(intent.getLongExtra("stamp",0),SystemClock.elapsedRealtimeNanos(),
                    id,bounds.left,bounds.top,bounds.right,bounds.bottom);
        } catch (Exception unavailable) { ShellEntry.report(unavailable); }
    }

    void install(ClassLoader loader) {
        try { installFinish(loader); }
        catch (Throwable unavailable) { ShellEntry.report(unavailable); }
        findAndHookMethod("com.android.wm.shell.transition.TransitionAnimationHelper",loader,
                "loadAttributeAnimation",int.class,"android.window.TransitionInfo",
                "android.window.TransitionInfo$Change",int.class,
                "com.android.internal.policy.TransitionAnimation",boolean.class,new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (!hint.active(SystemClock.elapsedRealtimeNanos())) return;
                try {
                    if (matches(p.args[1],p.args[2])) {
                        // DefaultTransitionHandler already handles a null animation.
                        // Shell still applies both transactions and owns completion.
                        p.setResult(null);
                        android.util.Log.d("PadFlowSwipe","single task return");
                    }
                } catch (Throwable missing) { ShellEntry.report(missing); }
            }
        });
        findAndHookMethod("com.android.wm.shell.sysui.ShellInit",loader,"init",new XC_MethodHook(){
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (p.hasThrowable()) return;
                new Handler(Looper.getMainLooper()).post(()->{
                    try {
                        Context app=AndroidAppHelper.currentApplication();
                        if (app!=null) app.registerReceiver(PhoneReturn.this,new IntentFilter(ACTION),
                                ACCESS,null,Context.RECEIVER_EXPORTED);
                    } catch (RuntimeException unavailable) { ShellEntry.report(unavailable); }
                });
            }
        });
    }

    private void installFinish(ClassLoader loader) {
        findAndHookMethod("com.android.wm.shell.transition.Transitions",loader,"onFinish",
                IBinder.class,"android.window.WindowContainerTransaction",new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                Closing c=finishing.get();
                if (c==null || p.args[0]!=c.transition || p.args[1]==null) return;
                finishing.remove();
                try { merge(p,c); }
                catch (Throwable missing) { ShellEntry.report(missing); }
            }
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (p.getObjectExtra("pfHomeDraw") instanceof SurfaceControl.Transaction draw) draw.close();
            }
        });
        findAndHookMethod("com.android.wm.shell.recents.RecentsTransitionHandler$RecentsController",
                loader,"finishInner",boolean.class,boolean.class,"com.android.internal.os.IResultReceiver",
                String.class,new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                Object controller=p.thisObject;
                var offer=ticket.take(controller,SystemClock.elapsedRealtimeNanos());
                if (offer==null || !(boolean)p.args[0] || p.args[2]==null || finishing.get()!=null) return;
                try {
                    Closing c=closing(controller,offer);
                    if (c!=null) {
                        finishing.set(c);
                        p.setObjectExtra("pfHome",c);
                    }
                } catch (Throwable missing) { ShellEntry.report(missing); }
            }
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (p.getObjectExtra("pfHome")!=null) finishing.remove();
            }
        });
    }

    private Closing closing(Object controller,HostProfile.HomeTicket.Offer offer) {
        Context app=AndroidAppHelper.currentApplication();
        if (app==null || app.getSystemService(android.app.KeyguardManager.class).isKeyguardLocked() ||
                ShellEntry.taskLocked(app,null) || getBooleanField(controller,"mKeyguardLocked") ||
                getBooleanField(controller,"mOpeningSeparateHome") ||
                getBooleanField(controller,"mPausingSeparateHome") ||
                getObjectField(controller,"mPipTransaction")!=null ||
                !(getObjectField(controller,"mPausingTasks") instanceof List<?> list) || list.size()!=1 ||
                !(getObjectField(controller,"mClosingTasks") instanceof List<?> closing) || !closing.isEmpty() ||
                !(getObjectField(controller,"mOpeningTasks") instanceof List<?> opening) || !opening.isEmpty())
            return null;
        Object state=list.get(0);
        if (getBooleanField(state,"mIsTranslucent") ||
                !(getObjectField(state,"mTaskInfo") instanceof RunningTaskInfo task) ||
                task.taskId!=offer.task() || !task.isRunning || getIntField(task,"displayId")!=0 ||
                getIntField(task,"userId")!=0 || !getBooleanField(task,"supportsMultiWindow") ||
                (int)callMethod(task,"getActivityType")!=1 || (int)callMethod(task,"getWindowingMode")!=1 ||
                (boolean)callMethod(task,"hasParentTask")) return null;
        var configuration=(android.content.res.Configuration)getObjectField(task,"configuration");
        Object cfg=getObjectField(configuration,"windowConfiguration");
        Rect area=(Rect)callMethod(cfg,"getBounds");
        int rotation=(int)callMethod(cfg,"getRotation");
        if (area.left!=0 || area.top!=0 || rotation!=offer.rotation()) return null;
        boolean turn=rotation!=0;
        int width=turn ? area.height() : area.width(),height=turn ? area.width() : area.height();
        var goal=HostProfile.PhoneLanding.centered(width,height,configuration.densityDpi/160f);
        if (windows.size()==2) {
            if (goal==null || offer.peer()!=windows.keyAt(0) || offer.second()!=windows.keyAt(1)) return null;
            goal=goal.third(width,height,footprint(offer.peer(),windows.valueAt(0).phoneHomePeer(rotation)),
                    footprint(offer.second(),windows.valueAt(1).phoneHomePeer(rotation)),minimumHeight(task,goal.density()));
        } else if (windows.size()!=0) {
            if (goal==null || windows.size()!=1 || offer.peer()!=windows.keyAt(0)) return null;
            Rect other=windows.valueAt(0).phoneHomePeer(rotation);
            if (other==null) return null;
            goal=goal.beside(height,offer.peer(),other.top,other.bottom,minimumHeight(task,goal.density()));
        }
        if (!offer.matches(goal)) return null;
        var visual=goal.projected(area.width(),area.height(),rotation);
        if (visual==null) return null;
        Object token=getObjectField(state,"mToken"),transition=getObjectField(controller,"mTransition");
        if (transition==null || token==null || !token.equals(getObjectField(task,"token")) ||
                !(getObjectField(state,"mTaskSurface") instanceof SurfaceControl surface) || !surface.isValid() ||
                !(getObjectField(controller,"mFinishTransaction") instanceof SurfaceControl.Transaction finish))
            return null;
        return new Closing(transition,token,surface,finish,new Rect(area),
                new Rect(goal.left(),goal.top(),goal.right(),goal.bottom()),
                new Rect(visual.left(),visual.top(),visual.right(),visual.bottom()),goal.density(),goal.peer()>=0,rotation);
    }

    static HostProfile.Footprint footprint(int id,Rect r) {
        return r==null ? null : new HostProfile.Footprint(id,r.left,r.top,r.right,r.bottom);
    }

    private static void merge(XC_MethodHook.MethodHookParam p,Closing c) {
        Object wct=p.args[1];
        Object active=((Map<?,?>)getObjectField(p.thisObject,"mKnownTransitions")).get(c.transition);
        if (active==null || getBooleanField(active,"mAborted") || !c.surface.isValid() ||
                getObjectField(active,"mFinishT")!=c.finish ||
                getObjectField(active,"mMerged") instanceof List<?> merged && !merged.isEmpty() ||
                !((List<?>)callMethod(wct,"getHierarchyOps")).isEmpty()) return;
        Map<?,?> changes=(Map<?,?>)callMethod(wct,"getChanges");
        if (!changes.isEmpty() && (changes.size()!=1 ||
                !changes.containsKey(callMethod(c.token,"asBinder")))) return;
        Object add=newInstance(wct.getClass());
        callMethod(add,"setWindowingMode",c.token,5);
        callMethod(add,"setBounds",c.token,c.target);
        // TaskDisplayArea orders always-on-top tasks separately. A reorder
        // before joining that group can leave the old input surface above us.
        if (c.pair) callMethod(add,"setAlwaysOnTop",c.token,true);
        callMethod(add,"reorder",c.token,true);
        // The old buffer is still fullscreen when Shell applies mFinishT.
        // Preserve the spring's projection until WM merges the reset into
        // the first main-window draw at the new size (not a timer).
        int w=c.target.width(),h=c.target.height();
        float sx=(float)c.visual.width()/c.source.width(),sy=(float)c.visual.height()/c.source.height();
        float radius=Math.round(18*c.density);
        SurfaceControl.Transaction draw=new SurfaceControl.Transaction();
        p.setObjectExtra("pfHomeDraw",draw);
        draw.setPosition(c.surface,c.target.left,c.target.top)
                .setScale(c.surface,1,1).setCrop(c.surface,new Rect(0,0,w,h));
        TaskCurve.apply(draw,c.surface,radius);
        CaptionFence next=new CaptionFence(c,draw);
        callMethod(add,"setBoundsChangeTransaction",c.token,draw);
        callMethod(wct,"merge",add,true);
        if (c.pair) raise.sent(c.token,c.target.left,c.target.top,c.target.right,c.target.bottom,
                SystemClock.elapsedRealtime());
        c.finish.setPosition(c.surface,c.visual.left,c.visual.top)
                .setScale(c.surface,sx,sy).setCrop(c.surface,c.source).setVisibility(c.surface,true);
        TaskCurve.apply(c.finish,c.surface,radius/Math.max(sx,sy));
        // WindowState.applyWithNextDraw has its own 5 s BLAST timeout on A15.
        // Allow dispatch after that timeout; a normal draw never waits on this timer.
        if (next.owner.postDelayed(next,5500)) {
            CaptionFence stale=fences.get().put(c.token,next);
            if (stale!=null) {
                stale.owner.removeCallbacks(stale);
                stale.waiting=null;
            }
        }
        android.util.Log.d("PadFlowSwipe",c.pair ? "paired Home finish" : "single Home finish");
    }

    private boolean matches(Object transition,Object change) {
        if (!(callMethod(change,"getTaskInfo") instanceof RunningTaskInfo task) ||
                !(callMethod(change,"getEndAbsBounds") instanceof Rect end) ||
                !hint.take(SystemClock.elapsedRealtimeNanos(),task.taskId,end.left,end.top,end.right,end.bottom))
            return false;
        return (int)callMethod(transition,"getType")==TO_FRONT &&
                (int)callMethod(transition,"getFlags")==0 &&
                (int)callMethod(transition,"getRootCount")==1 &&
                callMethod(transition,"getChanges") instanceof List<?> list &&
                list.size()==1 && list.get(0)==change &&
                (int)callMethod(change,"getMode")==TO_FRONT &&
                callMethod(change,"getParent")==null && callMethod(change,"getAnimationOptions")==null &&
                (int)callMethod(change,"getStartRotation")==(int)callMethod(change,"getEndRotation") &&
                getIntField(task,"displayId")==0 && getIntField(task,"userId")==0 &&
                (int)callMethod(task,"getActivityType")==1 && (int)callMethod(task,"getWindowingMode")==5 &&
                !(boolean)callMethod(task,"hasParentTask");
    }
}
