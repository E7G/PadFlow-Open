package dev.e7g.padflow;

import android.app.BroadcastOptions;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.SystemClock;

/** Only Trebuchet may send a direction or finish a matching Shell quick switch.
 * The receiver never launches, focuses or chooses an application. */
final class CornerRelay extends BroadcastReceiver {
    private static final String ACTION="dev.e7g.padflow.RECENT_CORNER";
    private static final String ACCESS="android.permission.MANAGE_ACTIVITY_TASKS";
    private static final String LAUNCHER="com.android.launcher3";
    final CornerTicket ticket=new CornerTicket();
    private boolean installed;
    private static final android.os.IBinder owner=new android.os.Binder();
    private static boolean sentGrid;
    private java.util.function.Consumer<Boolean> gridChanged;
    private android.os.IBinder launcher;
    private android.os.IBinder.DeathRecipient death;

    static final int MINI_COLUMN=-2, MINI_LEFT=-3, MINI_RIGHT=-4;
    interface Stack {
        void target(int task,int layer,long issued,int side);
        void change(int task,int layer,long issued,boolean show,int landedSide,android.os.ResultReceiver reply);
    }
    private Stack stack;
    void stack(Stack value) { stack=value; }

    // Only identities, the temporary leash rank and the target/settled direction cross processes.
    static void preview(Context context,int task,int layer,android.os.ResultReceiver reply,int side,boolean target) {
        try {
            Intent hint=new Intent(ACTION).setPackage("com.android.systemui")
                    .addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY | Intent.FLAG_RECEIVER_FOREGROUND)
                    .putExtra("previewLayer",layer).putExtra("task",task)
                    .putExtra("issued",SystemClock.elapsedRealtimeNanos()).putExtra("rankReceipt",reply);
            // Opening and cancellation carry no direction. Never infer
            // either corner from a missing extra (zero means LEFT).
            if (reply==null && DockLaunch.isCorner(side))
                hint.putExtra(target ? "targetSide" : "settledSide",side);
            context.sendBroadcast(hint,ACCESS,BroadcastOptions.makeBasic()
                    .setShareIdentityEnabled(true).toBundle());
        } catch (RuntimeException unavailable) { ShellEntry.report(unavailable); }
    }

    static void grid(Context context,boolean visible) {
        if (sentGrid==visible) return;
        try {
            Intent hint=new Intent(ACTION).setPackage("com.android.systemui")
                    .addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY | Intent.FLAG_RECEIVER_FOREGROUND)
                    .putExtra("grid",visible);
            android.os.Bundle extra=new android.os.Bundle();
            extra.putBinder("owner",owner);
            context.sendBroadcast(hint.putExtras(extra),ACCESS,BroadcastOptions.makeBasic()
                    .setShareIdentityEnabled(true).toBundle());
            sentGrid=visible;
        } catch (RuntimeException unavailable) { ShellEntry.report(unavailable); }
    }

    private void receiveGrid(android.os.IBinder next,boolean visible) {
        if (next==null || gridChanged==null || (!visible && !next.equals(launcher))) return;
        if (launcher!=null) launcher.unlinkToDeath(death,0);
        launcher=null;
        if (visible) {
            android.os.Handler handler=new android.os.Handler(android.os.Looper.myLooper());
            death=()->handler.post(()->{
                if (launcher==next) { launcher=null; gridChanged.accept(false); }
            });
            try { next.linkToDeath(death,0); launcher=next; }
            catch (android.os.RemoteException dead) { visible=false; }
        }
        gridChanged.accept(visible);
    }
    private volatile Switch pending;
    private record Switch(long started,android.os.Handler shell,java.util.function.IntPredicate finish) {}

    // An offer lives only for the active recents controller and its Shell loop.
    void offerSwitch(java.util.function.IntPredicate finish) {
        android.os.Handler shell=new android.os.Handler(android.os.Looper.myLooper());
        Switch offer=new Switch(SystemClock.elapsedRealtime(),shell,finish);
        pending=offer;
        shell.postDelayed(()->{ if (pending==offer) pending=null; },2500);
    }

    static void tile(int stage) {
        if (android.os.Trace.isEnabled()) android.os.Trace.setCounter("PadFlow.coverTap",stage);
    }

    static void phase(int value) {
        if (android.os.Trace.isEnabled()) android.os.Trace.setCounter("PadFlow.switch",value);
    }

    static boolean beforeFullscreen(int id) {
        if (android.os.Looper.myLooper()==android.os.Looper.getMainLooper()) return false;
        try {
            Context app=android.app.AndroidAppHelper.currentApplication();
            if (app==null) return false;
            java.util.concurrent.CountDownLatch done=new java.util.concurrent.CountDownLatch(1);
            boolean[] collected={false};
            android.os.ResultReceiver response=new android.os.ResultReceiver(null) {
                @Override protected void onReceiveResult(int code,android.os.Bundle data) { collected[0]=code==1; done.countDown(); }
            };
            phase(1);
            long start=SystemClock.elapsedRealtime();
            Intent hint=new Intent(ACTION).setPackage("com.android.systemui")
                    .addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY | Intent.FLAG_RECEIVER_FOREGROUND)
                    .putExtra("task",id).putExtra("release",response).putExtra("time",start);
            app.sendBroadcast(hint,ACCESS,BroadcastOptions.makeBasic().setShareIdentityEnabled(true).toBundle());
            long wait=60-(SystemClock.elapsedRealtime()-start);
            boolean answered=wait>0 && done.await(wait,java.util.concurrent.TimeUnit.MILLISECONDS);
            phase(6);
            android.util.Log.d("PadFlowLift","quick release ms="+(SystemClock.elapsedRealtime()-start));
            return answered && collected[0];
        } catch (InterruptedException stop) { Thread.currentThread().interrupt(); }
        catch (Throwable unsupported) { ShellEntry.report(unsupported); }
        return false;
    }

    private void finishSwitch(int id,long time,android.os.ResultReceiver reply) {
        Switch s=pending;
        phase(2);
        if (s!=null && OverviewGate.releaseBeforeSwitch(id,s.started,time,SystemClock.elapsedRealtime())) {
            // Delivery was already queued. Do not enqueue it a second time
            // on the same Shell loop. An unknown owner uses the old route.
            if (android.os.Looper.myLooper()==s.shell.getLooper()) {
                release(s,id,time,reply);
                return;
            }
            if (s.shell.post(()->release(s,id,time,reply))) return;
        }
        reply.send(0,null);
    }

    private void release(Switch s,int id,long time,android.os.ResultReceiver reply) {
        boolean collect=false;
        try {
            if (pending!=s || !OverviewGate.releaseBeforeSwitch(id,s.started,time,
                    SystemClock.elapsedRealtime())) return;
            pending=null;
            phase(3);
            collect=s.finish.test(id);
        } catch (Throwable unsupported) { ShellEntry.report(unsupported); }
        finally { reply.send(collect ? 1 : 0,null); }
    }

    static void send(Context context,int id,int corner) {
        send(context,id,corner,false);
    }

    static void send(Context context,int id,int corner,boolean swipe) {
        send(context,id,corner,swipe,SystemClock.elapsedRealtime(),-1);
    }

    static void send(Context context,int id,int corner,boolean swipe,long issued,long down) {
        send(context,id,corner,swipe,issued,down,-1,-1);
    }

    static void send(Context context,int id,int corner,boolean swipe,long issued,long down,long centerUp,
                     long drainedUp) {
        try {
            Intent hint=new Intent(ACTION).setPackage("com.android.systemui")
                    .addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY | Intent.FLAG_RECEIVER_FOREGROUND)
                    .putExtra("task",id).putExtra("corner",corner)
                    .putExtra("swipe",swipe)
                    .putExtra("time",issued);
            if (down>=0) hint.putExtra("tileTap",down);
            if (centerUp>=0) hint.putExtra("tileCenterUp",centerUp);
            if (drainedUp>=0) hint.putExtra("tileDrainedUp",drainedUp);
            context.sendBroadcast(hint,ACCESS,BroadcastOptions.makeBasic()
                    .setShareIdentityEnabled(true).toBundle());
        } catch (RuntimeException unavailable) { ShellEntry.report(unavailable); }
    }

    void install(Context app,android.os.Handler queue,java.util.function.Consumer<Boolean> changed) {
        if (queue!=null) gridChanged=changed;
        if (installed || app==null) return;
        try {
            app.registerReceiver(this,new IntentFilter(ACTION),ACCESS,queue,Context.RECEIVER_EXPORTED);
            installed=true;
        } catch (RuntimeException unavailable) { ShellEntry.report(unavailable); }
    }

    @Override public void onReceive(Context context,Intent intent) {
        try {
            if (!ACTION.equals(intent.getAction()) || !LAUNCHER.equals(getSentFromPackage()) ||
                    getSentFromUid()!=context.getPackageManager().getPackageUid(LAUNCHER,0)) return;
            if (intent.hasExtra("previewLayer")) {
                android.os.ResultReceiver receipt=intent.getParcelableExtra(
                        "rankReceipt",android.os.ResultReceiver.class);
                if (stack==null) return;
                int id=intent.getIntExtra("task",-1),layer=intent.getIntExtra("previewLayer",-1);
                long issued=intent.getLongExtra("issued",0);
                if (intent.hasExtra("targetSide")) {
                    int side=intent.getIntExtra("targetSide",-1);
                    if (receipt==null && !intent.hasExtra("settledSide") && DockLaunch.isCorner(side))
                        stack.target(id,layer,issued,side);
                } else stack.change(id,layer,issued,receipt!=null,
                        receipt==null ? intent.getIntExtra("settledSide",-1) : -1,receipt);
                return;
            }
            if (intent.hasExtra("grid")) {
                receiveGrid(intent.getExtras().getBinder("owner"),intent.getBooleanExtra("grid",false));
                return;
            }
            android.os.ResultReceiver reply=intent.getParcelableExtra("release",android.os.ResultReceiver.class);
            if (reply!=null) {
                finishSwitch(intent.getIntExtra("task",-1),intent.getLongExtra("time",-1),reply);
                return;
            }
            if (intent.hasExtra("tileTap")) {
                if (ticket.pressedAt(intent.getIntExtra("corner",-1),intent.getIntExtra("task",-1),
                        intent.getLongExtra("time",-1),
                        intent.getLongExtra("tileTap",-1),SystemClock.elapsedRealtime(),SystemClock.uptimeMillis(),
                        intent.getLongExtra("tileCenterUp",-1),intent.getLongExtra("tileDrainedUp",-1)))
                    tile(3);
                return;
            }
            ticket.offer(intent.getIntExtra("task",-1),intent.getIntExtra("corner",-1),
                    intent.getLongExtra("time",-1),SystemClock.elapsedRealtime(),
                    intent.getBooleanExtra("swipe",false));
        } catch (Exception unavailable) { ShellEntry.report(unavailable); }
    }
}
