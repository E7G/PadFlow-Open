package dev.e7g.padflow;

import android.app.ActivityManager;
import android.app.ActivityOptions;
import android.app.KeyguardManager;
import android.app.Notification;
import android.app.PendingIntent;
import android.content.Context;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.Process;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import android.service.notification.StatusBarNotification;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Toast;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import static de.robv.android.xposed.XposedHelpers.*;

/** Explicit actions only. Never read extras, replace normal clicks or dismiss the item. */
final class NotificationWindow {
    // Do not queue a gesture behind another app launch, or block shade drawing
    // on the synchronous PendingIntent IPC. No retry or alternate intent.
    private static final ThreadPoolExecutor sender=new ThreadPoolExecutor(0,1,10,TimeUnit.SECONDS,
            new SynchronousQueue<>(),r->new Thread(r,"PadFlowPull"));
    static void install(ClassLoader loader,ShellHandoff handoff) {
        try { new HeadsUpPull(handoff).install(loader); }
        catch (Throwable unsupported) { ShellEntry.report(unsupported); }
        String row="com.android.systemui.statusbar.notification.row.";
        hook(findClass(row+"NotificationInfo",loader));
        Class<?> conversation=findClassIfExists(row+"NotificationConversationInfo",loader);
        if (conversation!=null) hook(conversation);
    }

    private static void hook(Class<?> info) {
        findField(info,"mSbn");
        XposedBridge.hookAllMethods(info,"bindNotification",new XC_MethodHook(){
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (p.hasThrowable() || !(p.thisObject instanceof LinearLayout panel)) return;
                try { bind(panel); } catch (Throwable failure) { ShellEntry.report(failure); }
            }
        });
    }

    private static PendingIntent target(LinearLayout panel) {
        return target(panel.getContext(),getObjectField(panel,"mSbn"));
    }

    static PendingIntent target(Context ctx,Object current) {
        KeyguardManager keys=ctx.getSystemService(KeyguardManager.class);
        ActivityManager am=ctx.getSystemService(ActivityManager.class);
        if (keys==null || am==null || am.getLockTaskModeState()!=ActivityManager.LOCK_TASK_MODE_NONE ||
                !(current instanceof StatusBarNotification item)) return null;
        Notification notice=item.getNotification();
        PendingIntent action=notice.contentIntent;
        if (action==null || !item.getPackageName().equals(action.getCreatorPackage())) return null;
        return EntryPolicy.notification(Process.myUserHandle().equals(item.getUser()),
                item.getUid(),action.getCreatorUid(),action.isActivity(),notice.fullScreenIntent!=null,
                (notice.flags&Notification.FLAG_GROUP_SUMMARY)!=0,
                !keys.isKeyguardLocked() && !keys.isDeviceLocked()) ? action : null;
    }

    @android.annotation.SuppressLint("DiscouragedApi")
    private static void bind(LinearLayout panel) {
        Context ctx=panel.getContext();
        int id=ctx.getResources().getIdentifier("info","id","com.android.systemui");
        View settings=id==0 ? null : panel.findViewById(id);
        if (settings==null || !(settings.getParent() instanceof LinearLayout header) ||
                header.getOrientation()!=LinearLayout.HORIZONTAL) return;
        Button button=header.findViewWithTag("dev.e7g.padflow.notification");
        if (button!=null) {
            button.setVisibility(View.GONE);
            button.setOnClickListener(null);
        }
        PendingIntent action=target(panel);
        if (action==null) return;
        if (button==null) {
            button=new Button(ctx,null,android.R.attr.borderlessButtonStyle);
            button.setTag("dev.e7g.padflow.notification");
            button.setText("小窗");
            button.setContentDescription("在小窗中打开通知");
            button.setSingleLine();
            button.setMinWidth(0);
            button.setMinimumWidth(0);
            button.setPadding(0,0,0,0);
            button.setGravity(Gravity.CENTER);
            button.setFilterTouchesWhenObscured(true);
            int side=Math.round(48*ctx.getResources().getDisplayMetrics().density);
            header.addView(button,header.indexOfChild(settings),new LinearLayout.LayoutParams(side,side));
        }
        button.setVisibility(View.VISIBLE);
        button.setEnabled(true);
        button.setOnClickListener(v->{
            try {
                if (!v.isShown() || v.getDisplay()==null || v.getDisplay().getDisplayId()!=0 ||
                        !action.equals(target(panel))) return;
                v.setEnabled(false);
                prepare(v,v.getHeight(),null).send(v.getContext(),action);
            } catch (Throwable unavailable) {
                v.setEnabled(true);
                Toast.makeText(ctx,"此通知暂时无法以小窗打开",Toast.LENGTH_SHORT).show();
            }
        });
    }

    record Launch(Rect destination,Bundle options,SideBridge.Pull pull) {
        @android.annotation.SuppressLint("WrongConstant") // SystemUI's hidden statusbar service
        void send(Context ctx,PendingIntent action) throws PendingIntent.CanceledException {
            try { action.send(ctx,0,null,null,null,null,options); }
            catch (PendingIntent.CanceledException | RuntimeException failure) {
                if (pull!=null) pull.cancel();
                throw failure;
            }
            try { callMethod(ctx.getSystemService("statusbar"),"collapsePanels"); }
            catch (Throwable ignored) { /* never invite a duplicate */ }
        }

        // Pinned row only. The shade was already collapsed, so never close
        // a panel the user may have opened while waiting for delivery.
        boolean submit(Context ctx,PendingIntent action,EntryPolicy.Dispatch gate,Consumer<Boolean> result) {
            Handler main=new Handler(Looper.getMainLooper());
            try {
                sender.execute(()->{
                    boolean sent=false;
                    try {
                        KeyguardManager keys=ctx.getSystemService(KeyguardManager.class);
                        ActivityManager am=ctx.getSystemService(ActivityManager.class);
                        if (keys!=null && am!=null && !keys.isDeviceLocked() && !keys.isKeyguardLocked() &&
                                am.getLockTaskModeState()==ActivityManager.LOCK_TASK_MODE_NONE &&
                                gate.take(SystemClock.elapsedRealtime())) {
                            action.send(ctx,0,null,null,null,null,options);
                            sent=true;
                        }
                    } catch (PendingIntent.CanceledException | RuntimeException ignored) { /* withdrawn */ }
                    if (!sent && pull!=null) pull.cancel();
                    boolean delivered=sent;
                    main.post(()->result.accept(delivered));
                });
                return true;
            } catch (RuntimeException busy) {
                if (pull!=null) pull.cancel();
                return false;
            }
        }
    }

    static Launch prepare(View source,int height,SideBridge.Pull pull) {
        return prepare(source,height,pull,false);
    }

    static Launch prepare(View source,int height,SideBridge.Pull pull,boolean covered) {
        Context ctx=source.getContext();
        Rect area=ctx.getSystemService(WindowManager.class).getMaximumWindowMetrics().getBounds();
        float d=ctx.getResources().getDisplayMetrics().density;
        int w=DockCrop.taskWidth(area.width(),d),h=DockCrop.taskHeight(area.height(),d);
        int x=area.centerX()-w/2,y=area.centerY()-h/2;
        int center=x;
        if (pull!=null && source.getDisplay()!=null) {
            android.view.WindowInsets insets=source.getRootWindowInsets();
            x=SideLanding.select(pull.hint,android.os.SystemClock.elapsedRealtime(),source.getDisplay().getRotation(),
                    area.width(),area.height(),w,h,x,insets==null || insets.isVisible(android.view.WindowInsets.Type.ime()));
        }
        Rect destination=new Rect(x,y,x+w,y+h);
        Bundle options=ActivityOptions.makeClipRevealAnimation(source,0,0,source.getWidth(),height)
                .setLaunchBounds(destination)
                .setPendingIntentBackgroundActivityStartMode(
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_IF_VISIBLE).toBundle();
        options.putInt("android.activity.windowingMode",5);
        if (pull!=null && (covered || x!=center))
            pull.watch(options,source.getDisplay(),x,y,w,h,covered ? ctx.getApplicationContext() : null);
        return new Launch(destination,options,pull);
    }
}
