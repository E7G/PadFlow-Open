package dev.e7g.padflow;

import android.app.BroadcastOptions;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.SystemClock;

/** A direction hint only. The receiver cannot start, move to front or select tasks. */
final class CornerRelay extends BroadcastReceiver {
    private static final String ACTION="dev.e7g.padflow.RECENT_CORNER";
    private static final String ACCESS="android.permission.MANAGE_ACTIVITY_TASKS";
    private static final String LAUNCHER="com.android.launcher3";
    final CornerTicket ticket=new CornerTicket();
    private boolean installed;

    static void send(Context context,int id,int corner) {
        send(context,id,corner,false);
    }

    static void send(Context context,int id,int corner,boolean swipe) {
        try {
            Intent hint=new Intent(ACTION).setPackage("com.android.systemui")
                    .addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY | Intent.FLAG_RECEIVER_FOREGROUND)
                    .putExtra("task",id).putExtra("corner",corner)
                    .putExtra("swipe",swipe)
                    .putExtra("time",SystemClock.elapsedRealtime());
            context.sendBroadcast(hint,ACCESS,BroadcastOptions.makeBasic()
                    .setShareIdentityEnabled(true).toBundle());
        } catch (RuntimeException unavailable) { ShellEntry.report(unavailable); }
    }

    void install(Context app) {
        if (installed || app==null) return;
        try {
            app.registerReceiver(this,new IntentFilter(ACTION),ACCESS,null,Context.RECEIVER_EXPORTED);
            installed=true;
        } catch (RuntimeException unavailable) { ShellEntry.report(unavailable); }
    }

    @Override public void onReceive(Context context,Intent intent) {
        try {
            if (!ACTION.equals(intent.getAction()) || !LAUNCHER.equals(getSentFromPackage()) ||
                    getSentFromUid()!=context.getPackageManager().getPackageUid(LAUNCHER,0)) return;
            ticket.offer(intent.getIntExtra("task",-1),intent.getIntExtra("corner",-1),
                    intent.getLongExtra("time",-1),SystemClock.elapsedRealtime(),
                    intent.getBooleanExtra("swipe",false));
        } catch (Exception unavailable) { ShellEntry.report(unavailable); }
    }
}
