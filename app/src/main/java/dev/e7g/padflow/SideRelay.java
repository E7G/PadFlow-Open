package dev.e7g.padflow;

import android.app.ActivityManager.RunningTaskInfo;
import android.app.BroadcastOptions;
import android.content.*;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.os.*;
import de.robv.android.xposed.XC_MethodHook;
import static de.robv.android.xposed.XposedHelpers.*;

/** Short-lived geometry hint to the launcher, not a launch or control channel. */
final class SideRelay extends BroadcastReceiver {
    private static final String ACTION="dev.e7g.padflow.SIDE_PREVIEW";
    private static final String ACCESS="android.permission.MANAGE_ACTIVITY_TASKS";
    private static final String SHELL="com.android.systemui";
    private boolean installed;
    private record Hint(IBinder cookie,Rect rect,int rotation,long time,Rect icon,long start,boolean pairedPull) {}
    private Hint hint;

    static void send(Context context,IBinder token,Rect target,int rotation,Rect icon,long start,boolean pairedPull) {
        Bundle extras=new Bundle();
        extras.putBinder(SideArrival.COOKIE,token);
        if (pairedPull && icon==null) extras.putBoolean("pairedPull",true);
        if (icon!=null) {
            extras.putParcelable(SideTap.ICON,icon);
            extras.putLong(SideTap.START,start);
        }
        Intent intent=new Intent(ACTION).setPackage("com.android.launcher3")
                .addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY | Intent.FLAG_RECEIVER_FOREGROUND)
                .putExtras(extras).putExtra("target",target).putExtra("rotation",rotation)
                .putExtra("time",SystemClock.elapsedRealtime());
        context.sendBroadcast(intent,ACCESS,BroadcastOptions.makeBasic().setShareIdentityEnabled(true).toBundle());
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
                    intent.getBooleanExtra("pairedPull",false));
            hint=next;
            new Handler(Looper.getMainLooper()).postDelayed(()->{
                if (hint==next) hint=null;
            },SideArrival.WAIT_MS-age);
        } catch (Exception failure) { ShellEntry.report(failure); }
    }

    boolean waiting() { return hint!=null; }

    DockLaunch take(Context ctx,Object change,RunningTaskInfo task) {
        Hint h=hint;
        if (h==null || !(boolean)callMethod(task,"containsLaunchCookie",h.cookie)) return null;
        hint=null;
        if (!ShellEntry.eligible(task) || (boolean)callMethod(task,"hasParentTask") ||
                getIntField(task,"userId")!=(int)callStaticMethod(UserHandle.class,"myUserId") ||
                (int)callMethod(change,"getEndDisplayId")!=0 || callMethod(change,"getParent")!=null ||
                (int)callMethod(change,"getStartRotation")!=(int)callMethod(change,"getEndRotation")) return null;
        Rect end=(Rect)callMethod(change,"getEndAbsBounds");
        int rotation=ctx.getSystemService(DisplayManager.class).getDisplay(0).getRotation();
        if (!SideArrival.anchor((int)callMethod(change,"getMode"),true,h.rect.equals(end),
                h.rotation,rotation,h.time,SystemClock.elapsedRealtime())) return null;
        SideTap tap=null;
        if (h.icon!=null) {
            Rect icon=h.icon;
            if (icon.width()!=icon.height() || icon.isEmpty()) return null;
            Rect display=ctx.getSystemService(android.view.WindowManager.class)
                    .getMaximumWindowMetrics().getBounds();
            tap=SideTap.from(icon.centerX(),icon.centerY(),icon.width(),end.width(),end.height(),
                    display.width(),display.height(),h.start,SystemClock.uptimeMillis(),
                    android.animation.ValueAnimator.getDurationScale());
        }
        return new DockLaunch(task.taskId,rotation,end.left,end.top,end.width(),end.height(),h.time,tap,
                h.pairedPull && h.icon==null && h.start==-1);
    }
}
