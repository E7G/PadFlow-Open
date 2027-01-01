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
import android.os.Looper;
import android.os.SystemClock;
import java.util.List;
import de.robv.android.xposed.XC_MethodHook;
import static de.robv.android.xposed.XposedHelpers.*;

/** A15: omit the redundant TO_FRONT tween after Quickstep's Home spring.
 * Notification only: no task handles, surfaces or launch authority. */
final class PhoneReturn extends BroadcastReceiver {
    private static final String ACTION="dev.e7g.padflow.PHONE_RETURN";
    private static final String ACCESS="android.permission.MANAGE_ACTIVITY_TASKS";
    private static final String HOME="com.android.launcher3";
    private static final int TO_FRONT=3;
    private final HostProfile.ReturnHint hint=new HostProfile.ReturnHint();

    static long offer(Context context,int task,Rect bounds) {
        long issued=SystemClock.elapsedRealtimeNanos();
        return notifyShell(context,issued,task,bounds) ? issued : 0;
    }

    static void cancel(Context context,long issued) {
        notifyShell(context,issued,-1,null);
    }

    private static boolean notifyShell(Context context,long issued,int task,Rect bounds) {
        try {
            Intent hint=new Intent(ACTION).setPackage("com.android.systemui")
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
            if (bounds==null) {
                if (id!=-1) return;
                bounds=new Rect();
            }
            hint.receive(intent.getLongExtra("stamp",0),SystemClock.elapsedRealtimeNanos(),
                    id,bounds.left,bounds.top,bounds.right,bounds.bottom);
        } catch (Exception unavailable) { ShellEntry.report(unavailable); }
    }

    void install(ClassLoader loader) {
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
