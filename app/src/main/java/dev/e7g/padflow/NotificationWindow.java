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
import android.view.ViewGroup;
import android.widget.RelativeLayout;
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
        for (String panel:new String[]{"NotificationInfo","NotificationConversationInfo"}) {
            try { hook(findClass(row+panel,loader)); }
            catch (Throwable unsupported) { ShellEntry.report(unsupported); }
        }
        Class<?> owner=findClass(row+"ExpandableNotificationRow",loader);
        Class<?> content=findClass(row+"NotificationContentView",loader);
        Class<?> wrapper=findClass(row+"wrapper.NotificationHeaderViewWrapper",loader);
        XC_MethodHook update=new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (p.hasThrowable()) return;
                Object candidate=p.thisObject;
                if (content.isInstance(candidate)) candidate=getObjectField(candidate,"mContainingNotification");
                else if (wrapper.isInstance(candidate)) candidate=p.args.length==0 ? null : p.args[0];
                if (owner.isInstance(candidate)) scheduleRow((View)candidate);
            }
        };
        for (String method:new String[]{"onAttachedToWindow",HostProfile.phone() ? "onNotificationUpdated" : "setEntryAdapter","setOnKeyguard","setUserExpanded"})
            XposedBridge.hookAllMethods(owner,method,update);
        XposedBridge.hookAllMethods(content,"setExpandedChild",update);
        XposedBridge.hookAllMethods(wrapper,"onContentUpdated",update);
    }

    private static final String QUEUED="dev.e7g.padflow.rowPending";

    // Keep per-row coalescing. Share only the display check within
    // one bounded UI callback, never a notification or click decision.
    private static EntryPolicy.HeaderPass<Context,View> pending;
    private static void scheduleRow(View row) {
        if (Looper.myLooper()!=Looper.getMainLooper() || !row.isAttachedToWindow() ||
                getAdditionalInstanceField(row,QUEUED)!=null) return;
        Context ctx=row.getContext();
        if (pending==null || !pending.offer(ctx,row)) {
            var pass=new EntryPolicy.HeaderPass<Context,View>(ctx);
            pass.offer(ctx,row);
            if (!row.post(()->flush(pass))) return;
            pending=pass;
        }
        setAdditionalInstanceField(row,QUEUED,Boolean.TRUE);
    }

    private static void flush(EntryPolicy.HeaderPass<Context,View> pass) {
        if (pending==pass) pending=null;
        for (int i=0;i<pass.size();i++) {
            View row=pass.row(i);
            removeAdditionalInstanceField(row,QUEUED);
            if (!row.isAttachedToWindow()) continue;
            try { bindRow(row,pass); }
            catch (Throwable unavailable) { /* isolate incompatible rows */ }
        }
    }

    private static boolean within(View child,View parent) {
        for (View v=child;v!=null;v=v.getParent() instanceof View next ? next : null)
            if (v==parent) return true;
        return false;
    }

    // A row can contain a whole group. Never search the shade, group
    // descendants, public content or the pinned heads-up layout for a header.
    private static RelativeLayout expandedHeader(View row) {
        Object layout=getObjectField(row,"mPrivateLayout");
        if (!(layout instanceof View view) || getObjectField(layout,"mContainingNotification")!=row ||
                !within(view,row)) return null;
        Object wrapper=getObjectField(layout,"mExpandedWrapper");
        if (wrapper==null || !(getObjectField(layout,"mExpandedChild") instanceof View child) ||
                child.getParent()!=layout || getObjectField(wrapper,"mView")!=child ||
                !(getObjectField(wrapper,"mNotificationHeader") instanceof RelativeLayout header) ||
                !within(header,child)) return null;
        return header;
    }

    // Android 15 binds NotificationEntry directly; newer builds use an adapter.
    static Object binding(View row) {
        return getObjectField(row,HostProfile.phone() ? "mEntry" : "mEntryAdapter");
    }

    static Object notification(Object binding) {
        return HostProfile.phone() ? getObjectField(binding,"mSbn") : callMethod(binding,"getSbn");
    }

    static Object rowKey(View row) {
        return getObjectField(HostProfile.phone() ? binding(row) : row,"mKey");
    }

    private static StatusBarNotification current(View owner,boolean panel) {
        Object source=panel ? owner : binding(owner);
        if (source==null) return null;
        Object entry=panel ? getObjectField(source,"mSbn") : notification(source);
        return entry instanceof StatusBarNotification item ? item : null;
    }

    private static void bindRow(View row,EntryPolicy.HeaderPass<Context,View> pass) {
        RelativeLayout header=expandedHeader(row);
        if (header==null) return;
        ActionButton button=existing(header);
        StatusBarNotification item=current(row,false);
        PendingIntent action=target(row.getContext(),item,pass);
        if (action==null) {
            if (button!=null) button.clear();
            return;
        }
        if (button==null) {
            // chiron API 35 binds both children in onFinishInflate but has
            // neither getter. Never search descendants of a grouped row.
            boolean phone=HostProfile.phone();
            Object anchor=phone ? getObjectField(header,"mExpandButton") : callMethod(header,"getExpandButton");
            Object title=phone ? getObjectField(header,"mTopLineView") : callMethod(header,"getTopLineView");
            if (!(anchor instanceof View expand) ||
                    expand.getParent()!=header || expand.getId()==View.NO_ID ||
                    !(title instanceof View line) ||
                    line.getParent()!=header || !(line.getLayoutParams() instanceof RelativeLayout.LayoutParams top) ||
                    !anchored(top,header,expand.getId())) return;
            button=new ActionButton(row.getContext());
            button.setId(View.generateViewId());
            RelativeLayout.LayoutParams lp=new RelativeLayout.LayoutParams(button.side,button.side);
            lp.addRule(RelativeLayout.START_OF,expand.getId());
            lp.addRule(phone ? RelativeLayout.CENTER_VERTICAL : RelativeLayout.ALIGN_PARENT_TOP);
            header.addView(button,lp);
            // RelativeLayout follows START_OF through GONE anchors, so a
            // revoked action hands its space back to the original top line.
            top.addRule(RelativeLayout.START_OF,button.getId());
            line.setLayoutParams(top);
        }
        button.bind(row,false,item,action);
    }

    // After a layout pass resolveRules has moved START_OF into the
    // physical rule and zeroed the logical slot. Never infer an anchor
    // from position or assume the end of a row is always on the right.
    private static boolean anchored(RelativeLayout.LayoutParams top,View header,int expand) {
        int start=top.getRule(RelativeLayout.START_OF);
        if (start!=0) return start==expand;
        int rule=header.getLayoutDirection()==View.LAYOUT_DIRECTION_RTL ?
                RelativeLayout.RIGHT_OF : RelativeLayout.LEFT_OF;
        return top.getRule(rule)==expand;
    }

    private static ActionButton existing(ViewGroup parent) {
        for (int i=0;i<parent.getChildCount();i++)
            if (parent.getChildAt(i) instanceof ActionButton button) return button;
        return null;
    }

    @android.annotation.SuppressLint("AppCompatCustomView")
    private static final class ActionButton extends Button {
        final int side;
        final EntryPolicy.RowTap tap=new EntryPolicy.RowTap();
        private View owner;
        private boolean panel;
        private String key;
        private long posted;
        private PendingIntent action;

        ActionButton(Context ctx) {
            super(ctx,null,android.R.attr.borderlessButtonStyle);
            setText("小窗");
            setContentDescription("在小窗中打开通知");
            setSingleLine();
            setMinWidth(0);
            setMinimumWidth(0);
            setPadding(0,0,0,0);
            setGravity(Gravity.CENTER);
            setFilterTouchesWhenObscured(true);
            side=Math.round(48*ctx.getResources().getDisplayMetrics().density);
            setOnClickListener(v->open());
        }

        // View can post PerformClick after UP. A recycled header must not
        // deliver that click (or a held press) to the replacement action.
        private void cancelPress() {
            cancelPendingInputEvents();
            setPressed(false);
        }

        void clear() {
            cancelPress();
            owner=null;
            key=null;
            action=null;
            posted=0;
            setVisibility(GONE);
        }

        private boolean matches(StatusBarNotification item,PendingIntent candidate) {
            return item!=null && EntryPolicy.RowTap.matches(key,posted,action,
                    item.getKey(),item.getPostTime(),candidate);
        }

        void bind(View row,boolean info,StatusBarNotification item,PendingIntent candidate) {
            if (owner==row && panel==info && getVisibility()==VISIBLE && matches(item,candidate)) return;
            if (owner!=null) cancelPress();
            owner=row;
            panel=info;
            key=item.getKey();
            posted=item.getPostTime();
            action=candidate;
            setVisibility(VISIBLE);
        }

        private void open() {
            try {
                View row=owner;
                if (row==null || !isShown() || getDisplay()==null || getDisplay().getDisplayId()!=0 ||
                        !within(this,row)) return;
                if (!panel && (expandedHeader(row)!=getParent() ||
                        callMethod(row,"getShowingLayout")!=getObjectField(row,"mPrivateLayout"))) return;
                StatusBarNotification latest=current(row,panel);
                PendingIntent checked=target(getContext(),latest);
                if (!matches(latest,checked)) {
                    clear();
                    if (!panel) scheduleRow(row);
                    return;
                }
                if (!tap.take(SystemClock.uptimeMillis())) return;
                prepare(this,getHeight(),null).sendFromPanel(row,checked);
            } catch (Throwable unavailable) {
                Toast.makeText(getContext(),"此通知暂时无法以小窗打开",Toast.LENGTH_SHORT).show();
            }
        }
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

    private static boolean unlocked(Context ctx) {
        KeyguardManager keys=ctx.getSystemService(KeyguardManager.class);
        ActivityManager am=ctx.getSystemService(ActivityManager.class);
        return keys!=null && am!=null && !keys.isKeyguardLocked() && !keys.isDeviceLocked() &&
                am.getLockTaskModeState()==ActivityManager.LOCK_TASK_MODE_NONE;
    }

    static PendingIntent target(Context ctx,Object current) {
        return target(ctx,current,null);
    }

    private static PendingIntent target(Context ctx,Object current,EntryPolicy.HeaderPass<Context,View> pass) {
        if (!(current instanceof StatusBarNotification item)) return null;
        Notification notice=item.getNotification();
        PendingIntent action=notice.contentIntent;
        if (action==null || !item.getPackageName().equals(action.getCreatorPackage())) return null;
        return EntryPolicy.notification(Process.myUserHandle().equals(item.getUser()),
                item.getUid(),action.getCreatorUid(),action.isActivity(),notice.fullScreenIntent!=null,
                (notice.flags&Notification.FLAG_GROUP_SUMMARY)!=0,
                ctx,pass,NotificationWindow::unlocked) ? action : null;
    }

    @android.annotation.SuppressLint("DiscouragedApi")
    private static void bind(LinearLayout panel) {
        Context ctx=panel.getContext();
        int id=ctx.getResources().getIdentifier("info","id","com.android.systemui");
        View settings=id==0 ? null : panel.findViewById(id);
        if (settings==null || !(settings.getParent() instanceof android.view.ViewGroup header)) return;
        ActionButton button=existing(header);
        StatusBarNotification item=current(panel,true);
        PendingIntent action=target(ctx,item);
        if (action==null) {
            if (button!=null) button.clear();
            return;
        }
        if (button==null) {
            button=new ActionButton(ctx);
            int side=button.side;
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
        button.bind(panel,true,item,action);
    }

    record Launch(Rect destination,Bundle options,SideBridge.Pull pull) {
        // Use the same SystemUI starter as the row's own NotificationClicker.
        // Never grant background privileges or change keyguard policy. No fallback
        // send on failure: an accepted native request must only run once.
        private void phoneClick(View source,PendingIntent action) {
            View row=source;
            while (row!=null && !row.getClass().getName().equals(
                    "com.android.systemui.statusbar.notification.row.ExpandableNotificationRow"))
                row=row.getParent() instanceof View v ? v : null;
            if (row==null || !row.isAttachedToWindow() || row.getDisplay()==null ||
                    row.getDisplay().getDisplayId()!=0 || getBooleanField(row,"mShowingPublic") ||
                    !action.equals(target(row.getContext(),current(row,false))))
                throw new IllegalStateException();
            Object click=getObjectField(row,"mOnClickListener");
            if (click==null || !click.getClass().getName().equals(
                    "com.android.systemui.statusbar.notification.NotificationClicker"))
                throw new IllegalStateException();
            Object starter=getObjectField(getObjectField(click,"mNotificationActivityStarter"),"mActivityStarter");
            callMethod(starter,"startPendingIntentWithoutDismissing",action,false,null,null,null,options);
        }

        @android.annotation.SuppressLint("WrongConstant") // SystemUI's hidden statusbar service
        private void sendFromPanel(View source,PendingIntent action) throws PendingIntent.CanceledException {
            Context ctx=source.getContext();
            try {
                if (HostProfile.phone()) phoneClick(source,action);
                else action.send(ctx,0,null,null,null,null,options);
            }
            catch (PendingIntent.CanceledException | RuntimeException failure) {
                if (pull!=null) pull.cancel();
                throw failure;
            }
            try { callMethod(ctx.getSystemService("statusbar"),"collapsePanels"); }
            catch (Throwable ignored) { /* never invite a duplicate */ }
        }

        // Pinned row only. The shade was already collapsed, so never close
        // a panel the user may have opened while waiting for delivery.
        boolean submit(View source,PendingIntent action,EntryPolicy.Dispatch gate,Consumer<Boolean> result) {
            Context ctx=source.getContext();
            Handler main=new Handler(Looper.getMainLooper());
            if (HostProfile.phone()) {
                if (Looper.myLooper()!=Looper.getMainLooper() || !gate.take(SystemClock.elapsedRealtime()))
                    return false;
                try {
                    phoneClick(source,action);
                    main.post(()->result.accept(true));
                    return true;
                } catch (Throwable unavailable) { ShellEntry.report(unavailable); return false; }
            }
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
        boolean automatic=!HostProfile.phone() && gesture && SideLanding.systemPlacement(
                pull==null ? null : pull.placement,paired,reused);
        Rect destination=automatic ? null : new Rect(x,y,x+w,y+h);
        ActivityOptions launch=ActivityOptions.makeClipRevealAnimation(source,0,0,source.getWidth(),height);
        // API 35: keep platform launch policy; never request an unrestricted grant.
        if (android.os.Build.VERSION.SDK_INT>=36)
            launch.setPendingIntentBackgroundActivityStartMode(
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
