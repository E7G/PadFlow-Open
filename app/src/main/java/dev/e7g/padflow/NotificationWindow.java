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
    // Keep this optional lookup separate from delivery. Never delay a
    // release behind a package query or read the underlying Intent/extras.
    private static final ThreadPoolExecutor lookup=new ThreadPoolExecutor(0,1,6,TimeUnit.SECONDS,
            new SynchronousQueue<>(),r->new Thread(r,"PadFlow-resolve"));

    static void resolve(ShellHandoff handoff,ShellHandoff.PullHint hint,PendingIntent action,
                        int rotation,int width,int height) {
        try {
            lookup.execute(()->{
                try {
                    if (!action.isImmutable()) return;
                    hint.stage=1;
                    Object items=callMethod(action,"queryIntentComponents",new Class<?>[]{int.class},0);
                    hint.stage=2;
                    if (!(items instanceof java.util.List<?> list) || list.size()!=1 ||
                            !(list.get(0) instanceof android.content.pm.ResolveInfo match)) return;
                    var info=match.activityInfo;
                    if (info==null || info.packageName==null || info.name==null) return;
                    hint.stage=3;
                    handoff.reusePull(hint,android.content.ComponentName.createRelative(info.packageName,info.name),
                            rotation,width,height);
                } catch (Throwable unavailable) { /* optional host lookup; no fallback send */ }
            });
        } catch (RuntimeException busy) { /* launch remains independent */ }
    }

    static void install(ClassLoader loader,ShellHandoff handoff) {
        try { new HeadsUpPull(handoff).install(loader); }
        catch (Throwable unsupported) { ShellEntry.report(unsupported); }
        String row="com.android.systemui.statusbar.notification.row.";
        hook(findClass(row+"NotificationInfo",loader));
        Class<?> conversation=findClassIfExists(row+"NotificationConversationInfo",loader);
        if (conversation!=null) hook(conversation);
        hookRow(findClass(row+"ExpandableNotificationRow",loader));
        hookStack(findClass("com.android.systemui.statusbar.notification.stack.NotificationStackScrollLayout",loader));
    }

    private static void hookStack(Class<?> stack) {
        try {
            XposedBridge.hookAllMethods(stack,"onViewAdded",new XC_MethodHook(){
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    for (Object arg:p.args)
                        if (arg instanceof View view && view.getClass().getName().contains("ExpandableNotificationRow"))
                            scheduleRow(view);
                }
            });
        } catch (Throwable unavailable) { /* host-specific stack API */ }
    }

    private static void scheduleRow(View view) {
        view.post(()->bindRow(view));
        view.postDelayed(()->bindRow(view),120);
        view.postDelayed(()->bindRow(view),360);
        view.postDelayed(()->bindRow(view),800);
    }

    /** Android 17 clover binds ordinary expanded rows without creating the
     * legacy NotificationInfo panel. Attach the same action to the real
     * notification header as a fallback, after the row has its adapter. */
    private static void hookRow(Class<?> row) {
        findField(row,"mEntryAdapter");
        for (String name:new String[]{"setEntry","setEntryAdapter","onNotificationUpdated","onContentUpdated"}) {
            try {
                XposedBridge.hookAllMethods(row,name,new XC_MethodHook(){
                    @Override protected void afterHookedMethod(MethodHookParam p) {
                        if (p.hasThrowable() || !(p.thisObject instanceof View view)) return;
                        scheduleRow(view);
                    }
                });
            } catch (Throwable unavailable) { /* optional host method */ }
        }
    }

    private static void bindRow(View row) {
        try {
            if (!row.isAttachedToWindow() || row.getDisplay()==null) return;
            Object adapter=getObjectField(row,"mEntryAdapter");
            if (adapter==null) return;
            PendingIntent action=target(row.getContext(),callMethod(adapter,"getSbn"));
            if (action==null) return;
            Context ctx=row.getContext();
            int id=ctx.getResources().getIdentifier("notification_header","id","android");
            if (id==0) id=ctx.getResources().getIdentifier("notification_header","id","com.android.systemui");
            View found=id==0 ? null : row.findViewById(id);
            if (found==null && row.getRootView()!=null) found=row.getRootView().findViewById(id);
            if (!(found instanceof android.view.ViewGroup header)) return;
            Button button=header.findViewWithTag("dev.e7g.padflow.notification");
            if (button==null) {
                button=new Button(ctx,null,android.R.attr.borderlessButtonStyle);
                button.setTag("dev.e7g.padflow.notification");
                button.setText("小窗");
                button.setContentDescription("在小窗中打开通知");
                button.setSingleLine();
                button.setMinWidth(0); button.setMinimumWidth(0);
                button.setPadding(0,0,0,0);
                button.setGravity(Gravity.CENTER);
                button.setFilterTouchesWhenObscured(true);
                int side=Math.round(48*ctx.getResources().getDisplayMetrics().density);
                android.view.ViewGroup.LayoutParams lp;
                if (header instanceof android.widget.RelativeLayout) {
                    android.widget.RelativeLayout.LayoutParams relative=
                            new android.widget.RelativeLayout.LayoutParams(side,side);
                    int expand=ctx.getResources().getIdentifier("expand_button","id","android");
                    if (expand==0) expand=ctx.getResources().getIdentifier("expand_button","id","com.android.systemui");
                    if (expand!=0) relative.addRule(android.widget.RelativeLayout.LEFT_OF,expand);
                    relative.addRule(android.widget.RelativeLayout.CENTER_VERTICAL);
                    lp=relative;
                } else lp=new android.view.ViewGroup.LayoutParams(side,side);
                header.addView(button,lp);
            }
            Button current=button;
            current.setVisibility(View.VISIBLE);
            current.setEnabled(true);
            current.setOnClickListener(v->{
                try {
                    PendingIntent latest=target(ctx,callMethod(getObjectField(row,"mEntryAdapter"),"getSbn"));
                    if (latest==null || !latest.equals(action)) return;
                    v.setEnabled(false);
                    prepare(v,v.getHeight(),null).send(ctx,latest);
                } catch (Throwable unavailable) {
                    v.setEnabled(true);
                    Toast.makeText(ctx,"此通知暂时无法以小窗打开",Toast.LENGTH_SHORT).show();
                }
            });
        } catch (Throwable unavailable) { /* row was recycled or host changed */ }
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
        if (settings==null || !(settings.getParent() instanceof android.view.ViewGroup header)) return;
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
            android.view.ViewGroup.LayoutParams lp;
            if (header instanceof LinearLayout linear) {
                lp=new LinearLayout.LayoutParams(side,side);
            } else if (header instanceof android.widget.RelativeLayout) {
                android.widget.RelativeLayout.LayoutParams relative=
                        new android.widget.RelativeLayout.LayoutParams(side,side);
                int anchor=settings.getId();
                if (anchor!=View.NO_ID) {
                    relative.addRule(android.widget.RelativeLayout.END_OF,anchor);
                    relative.addRule(android.widget.RelativeLayout.ALIGN_TOP,anchor);
                } else relative.addRule(android.widget.RelativeLayout.CENTER_VERTICAL);
                lp=relative;
            } else {
                lp=new android.view.ViewGroup.LayoutParams(side,side);
            }
            header.addView(button,Math.min(header.getChildCount(),header.indexOfChild(settings)+1),lp);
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
        return prepare(source,height,pull,false,false);
    }

    static Launch prepare(View source,int height,SideBridge.Pull pull,boolean covered,boolean gesture) {
        Context ctx=source.getContext();
        Rect area=ctx.getSystemService(WindowManager.class).getMaximumWindowMetrics().getBounds();
        float d=ctx.getResources().getDisplayMetrics().density;
        int w=DockCrop.taskWidth(area.width(),d),h=DockCrop.taskHeight(area.height(),d);
        int x=area.centerX()-w/2,y=area.centerY()-h/2;
        int center=x;
        boolean reused=false,paired=false;
        if (pull!=null && source.getDisplay()!=null) {
            android.view.WindowInsets insets=source.getRootWindowInsets();
            boolean keyboard=insets==null || insets.isVisible(android.view.WindowInsets.Type.ime());
            int rotation=source.getDisplay().getRotation();
            long now=android.os.SystemClock.elapsedRealtime();
            SideLanding.Reuse reuse=pull.reuse;
            if (reuse!=null && reuse.valid(now,rotation,area.width(),area.height(),
                    pull.user,keyboard)) {
                reused=true;
                x=reuse.x(); y=reuse.y(); w=reuse.w(); h=reuse.h();
            } else {
                int selected=SideLanding.select(pull.hint,now,rotation,area.width(),area.height(),w,h,-1,keyboard);
                paired=selected>=0;
                if (paired) x=selected;
            }
        }
        // Snapshot only once. Late results must not retarget a flying cover.
        boolean automatic=gesture && SideLanding.systemPlacement(
                pull==null ? null : pull.placement,paired,reused);
        Rect destination=automatic ? null : new Rect(x,y,x+w,y+h);
        ActivityOptions launch=ActivityOptions.makeClipRevealAnimation(source,0,0,source.getWidth(),height)
                .setPendingIntentBackgroundActivityStartMode(
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_IF_VISIBLE);
        if (destination!=null) launch.setLaunchBounds(destination);
        Bundle options=launch.toBundle();
        options.putInt("android.activity.windowingMode",5);
        if (automatic) {
            // No launch bounds in the PendingIntent. Only Shell can tell us
            // that this actually creates a new root rather than reusing one.
            if (covered && paired && pull.placement==SideLanding.Placement.GUARDED &&
                    pull.reuse==null && pull.watchRequest(options,source.getDisplay(),x,y,w,h,
                            ctx.getApplicationContext()))
                return new Launch(null,options,pull);
            return new Launch(null,options,null);
        }
        if (pull!=null && (covered || x!=center))
            pull.watch(options,source.getDisplay(),x,y,w,h,covered ? ctx.getApplicationContext() : null);
        return new Launch(destination,options,pull);
    }
}
