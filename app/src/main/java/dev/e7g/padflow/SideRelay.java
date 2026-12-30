package dev.e7g.padflow;

import android.app.ActivityManager.RunningTaskInfo;
import android.app.BroadcastOptions;
import android.content.*;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.os.*;
import de.robv.android.xposed.XC_MethodHook;
import static de.robv.android.xposed.XposedHelpers.*;

/** Short-lived launch geometry and optional popup decorations. No task handles. */
final class SideRelay extends BroadcastReceiver {
    private static final String ACTION="dev.e7g.padflow.SIDE_PREVIEW";
    private static final String ACCESS="android.permission.MANAGE_ACTIVITY_TASKS";
    private static final String HOME="com.android.launcher3";
    private static final String OFFER="tap.offer";
    private static final String SHELL="com.android.systemui";
    private boolean installed;
    private record Hint(IBinder cookie,Rect rect,int rotation,long time,Rect icon,long start,boolean pairedPull,boolean guarded,long sent,boolean clearance) {}
    private Hint hint;
    private SideSurface.Linked linked;

    private void discard() {
        if (linked!=null) linked.close();
        linked=null; hint=null;
    }

    static void send(Context context,IBinder token,Rect target,int rotation,Rect icon,long start,boolean pairedPull,boolean guarded,Bundle decorations,Messenger picker,Handler animator) {
        Bundle extras=new Bundle();
        extras.putBinder(SideArrival.COOKIE,token);
        if (pairedPull && icon==null) {
            extras.putBoolean("pairedPull",true);
            if (guarded) extras.putBoolean("guardedPull",true);
        }
        if (icon!=null) {
            extras.putParcelable(SideTap.ICON,icon);
            extras.putLong(SideTap.START,start);
            if (decorations!=null && decorations.getBoolean(SideLanding.CLEARANCE))
                extras.putBoolean(SideLanding.CLEARANCE,true);
        }
        SideSurface.Linked art=SideSurface.Linked.read(decorations);
        if (art!=null) {
            long sent=decorations.getLong(SideArrival.LANDING_SENT,-1);
            if (sent>=0 && icon!=null) extras.putLong(SideArrival.LANDING_SENT,sent);
            try {
                int home=context.getPackageManager().getPackageUid(HOME,0);
                Messenger worker=decorations.getParcelable(SideSurface.RETIRE_TO,Messenger.class);
                // The organizer can be installing two new caption hosts when
                // the commit arrives. Use its existing animation loop only
                // for the disposable art and one-shot receipt, never a task.
                Looper current=Looper.myLooper();
                Looper loop=animator==null ? null : animator.getLooper();
                boolean separate=SideArrival.offloadOffer(
                        Build.VERSION.SDK_INT==37 && "clover".equals(Build.DEVICE),
                        worker!=null,loop,current,Looper.getMainLooper(),
                        loop!=null && loop.getThread().isAlive());
                Offer offer=new Offer(home,art,worker!=null ? worker : picker,separate ? loop : current);
                Messenger mailbox=new Messenger(offer);
                if (offer.postDelayed(offer,SideArrival.WAIT_MS)) {
                    // The offer queue now owns both the handles and their timeout.
                    art=null;
                    extras.putParcelable(OFFER,mailbox);
                    if (Trace.isEnabled()) Trace.setCounter("PF.tap.queue",separate ? 1 : 0);
                }
                else offer.run();
            } catch (Exception unavailable) { if (art!=null) art.close(); }
        }
        Intent intent=new Intent(ACTION).setPackage(HOME)
                .addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY | Intent.FLAG_RECEIVER_FOREGROUND)
                .putExtras(extras).putExtra("target",target).putExtra("rotation",rotation)
                .putExtra("time",SystemClock.elapsedRealtime());
        context.sendBroadcast(intent,ACCESS,BroadcastOptions.makeBasic().setShareIdentityEnabled(true).toBundle());
    }

    // Broadcast history can retain parceled handles after a popup is gone.
    // Only send a short-lived mailbox through it. Neither the shell nor the
    // launcher waits for a reply; a late reply cannot change a running launch.
    private static final class Offer extends Handler implements Runnable {
        private final SideArrival.Receipt receipt;
        private SideSurface.Linked art;
        private Messenger picker;

        Offer(int home,SideSurface.Linked art,Messenger picker,Looper loop) {
            super(loop);
            receipt=new SideArrival.Receipt(home,SystemClock.elapsedRealtime());
            this.art=art; this.picker=picker;
        }
        @Override public void handleMessage(Message m) {
            if (m.what==SideArrival.RETIRE) {
                if (picker!=null && receipt.take(m.sendingUid,SystemClock.elapsedRealtime(),true)) {
                    if (Trace.isEnabled()) Trace.setCounter("PF.tap.relay",1);
                    signal(picker);
                    picker=null;
                }
                return;
            }
            if (art==null || m.what!=0 || m.replyTo==null ||
                    !receipt.take(m.sendingUid,SystemClock.elapsedRealtime(),false)) return;
            try {
                Message reply=Message.obtain();
                SideSurface.Linked.write(reply.getData(),art.local,art.panel,art.mark,art.size);
                m.replyTo.send(reply);
            } catch (RemoteException | RuntimeException gone) { picker=null; }
            finally { art.close(); art=null; }
        }
        @Override public void run() {
            if (art!=null) art.close();
            art=null;
            picker=null;
        }
    }

    private static void signal(Messenger destination) {
        try { destination.send(Message.obtain(null,SideArrival.RETIRE)); }
        catch (RemoteException | RuntimeException gone) { /* keep ordinary fade */ }
    }

    // No surfaces or UI references in the commit callback. Use only the
    // authenticated Shell mailbox, not an endpoint provided by an app.
    static void retireOnCommit(android.view.SurfaceControl.Transaction tx,Messenger mailbox) {
        if (mailbox==null) return;
        try {
            tx.addTransactionCommittedListener(Runnable::run,()->{
                if (Trace.isEnabled()) Trace.setCounter("PF.tap.receipt",1);
                signal(mailbox);
            });
        }
        catch (RuntimeException | LinkageError unavailable) { /* keep ordinary fade */ }
    }

    private void request(Messenger mailbox,Hint next,int shell) {
        Message ask=Message.obtain();
        ask.replyTo=new Messenger(new Handler(Looper.getMainLooper(),m->{
            if (m.sendingUid!=shell) return true;
            SideSurface.Linked incoming=SideSurface.Linked.read(m.getData());
            if (incoming!=null) {
                if (hint==next && linked==null) {
                    incoming.receipt=mailbox;
                    linked=incoming;
                } else incoming.close();
            }
            return true;
        }));
        try { mailbox.send(ask); }
        catch (RemoteException | RuntimeException gone) { /* geometry only */ }
    }

    void install(ClassLoader loader) {
        findAndHookMethod("com.android.launcher3.desktop.DesktopAppLaunchTransitionManager",loader,
                "registerTransitions",new XC_MethodHook(){
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (p.hasThrowable() || installed) return;
                try {
                    Context app=((Context)getObjectField(p.thisObject,"context")).getApplicationContext();
                    app.registerReceiver(SideRelay.this,new IntentFilter(ACTION),ACCESS,null,Context.RECEIVER_EXPORTED);
                    installed=true;
                } catch (Throwable failure) { ShellEntry.report(failure); }
            }
        });
    }

    @Override public void onReceive(Context ctx,Intent intent) {
        try {
            if (!ACTION.equals(intent.getAction()) || !SHELL.equals(getSentFromPackage()) ||
                    getSentFromUid()!=ctx.getPackageManager().getPackageUid(SHELL,0)) return;
            long time=intent.getLongExtra("time",-1);
            long age=SystemClock.elapsedRealtime()-time;
            if (time<0 || age<0 || age>SideArrival.WAIT_MS || (hint!=null && time<=hint.time)) return;
            IBinder cookie=intent.getExtras().getBinder(SideArrival.COOKIE);
            Rect target=intent.getParcelableExtra("target",Rect.class);
            if (cookie==null || target==null || target.isEmpty()) return;
            Hint next=new Hint(cookie,target,intent.getIntExtra("rotation",-1),time,
                    intent.getParcelableExtra(SideTap.ICON,Rect.class),intent.getLongExtra(SideTap.START,-1),
                    intent.getBooleanExtra("pairedPull",false),intent.getBooleanExtra("guardedPull",false),
                    intent.getLongExtra(SideArrival.LANDING_SENT,-1),intent.getBooleanExtra(SideLanding.CLEARANCE,false));
            discard();
            hint=next;
            new Handler(Looper.getMainLooper()).postDelayed(()->{
                if (hint==next) discard();
            },(next.guarded ? SideArrival.PLACED_MS : SideArrival.pairWindow(next.sent,time))-age);
            if (next.icon!=null) {
                Messenger mailbox=intent.getParcelableExtra(OFFER,Messenger.class);
                if (mailbox!=null) request(mailbox,next,getSentFromUid());
            }
        } catch (Exception failure) { ShellEntry.report(failure); }
    }

    boolean waiting() { return hint!=null; }

    DockLaunch take(Context ctx,Object change,RunningTaskInfo task,RemoteDock scope) {
        Hint h=hint;
        if (h==null || !(boolean)callMethod(task,"containsLaunchCookie",h.cookie)) return null;
        try { return match(ctx,change,task,h,scope); }
        finally { discard(); }
    }

    private DockLaunch match(Context ctx,Object change,RunningTaskInfo task,Hint h,RemoteDock scope) {
        if (!ShellEntry.eligible(task) || (boolean)callMethod(task,"hasParentTask") ||
                getIntField(task,"userId")!=(int)callStaticMethod(UserHandle.class,"myUserId") ||
                (int)callMethod(change,"getEndDisplayId")!=0 || callMethod(change,"getParent")!=null ||
                (int)callMethod(change,"getStartRotation")!=(int)callMethod(change,"getEndRotation")) return null;
        Rect end=(Rect)callMethod(change,"getEndAbsBounds");
        var screen=ctx.getSystemService(DisplayManager.class).getDisplay(0);
        if (screen==null) return null;
        int rotation=screen.getRotation();
        int mode=(int)callMethod(change,"getMode");
        long now=SystemClock.elapsedRealtime();
        if ((h.sent>=0 || h.guarded) && Trace.isEnabled()) Trace.setCounter("PF.side.desktop",h.rect.equals(end) ? mode : -mode);
        // After the icon flight has landed, a second 300 ms restart would
        // move the app away from the preview. Keep the host alpha animator.
        if (SideArrival.stationary(h.icon!=null,mode,h.rect.equals(end),h.rotation,rotation,h.sent,now) &&
                (int)callMethod(change,"getEndRotation")==rotation)
            return new DockLaunch(task.taskId,rotation,end.left,end.top,end.width(),end.height(),h.time);
        // Only the existing UNMINIMIZE animator's geometry. No task,
        // focus, request or peer access from the launcher.
        if (!SideArrival.anchor(mode,true,h.rect.equals(end),h.rotation,rotation,h.time,now) &&
                !SideArrival.pullPose(mode,h.guarded && h.pairedPull && h.icon==null && h.start==-1,
                        h.rect.equals(end),h.rotation,rotation,(int)callMethod(change,"getEndRotation"),h.time,now))
            return null;
        SideTap tap=null;
        if (h.icon!=null) {
            Rect icon=h.icon;
            if (icon.width()!=icon.height() || icon.isEmpty()) return null;
            Rect display=ctx.getSystemService(android.view.WindowManager.class)
                    .getMaximumWindowMetrics().getBounds();
            tap=SideTap.from(icon.centerX(),icon.centerY(),icon.width(),end.width(),end.height(),
                    display.width(),display.height(),h.start,SystemClock.uptimeMillis(),
                    android.animation.ValueAnimator.getDurationScale());
            if (tap!=null && h.clearance) tap=tap.forPair(end.left,end.width(),display.width());
            if (tap!=null && linked!=null && SideTap.Paint.supported(end.width(),end.height(),
                    linked.size,android.animation.ValueAnimator.getDurationScale())) {
                SideTap.Path path=tap.path(end.left,end.top,end.width(),end.height(),display.width(),
                        display.height(),linked.size);
                if (path!=null) {
                    scope.offer(linked,path,screen.getRefreshRate());
                    linked=null;
                }
            }
        }
        return new DockLaunch(task.taskId,rotation,end.left,end.top,end.width(),end.height(),h.time,tap,
                h.pairedPull && h.icon==null && h.start==-1);
    }
}
