package dev.e7g.padflow;

import android.app.ActivityManager.RunningTaskInfo;
import android.app.ActivityOptions;
import android.app.PendingIntent;
import android.app.KeyguardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.SystemClock;
import android.os.UserHandle;
import android.util.SparseArray;
import android.view.*;
import android.widget.FrameLayout;
import java.util.Optional;
import de.robv.android.xposed.XC_MethodHook;
import static de.robv.android.xposed.XposedHelpers.*;

/** The dots live INSIDE the existing status bar. No input monitor, no
 * full-screen overlay. The menu belongs to one focused Shell task only. */
final class FullCaption {
    private final BarLaunch launches;
    private final Handler main=new Handler(Looper.getMainLooper());
    private Dots dots; // SystemUI main
    private volatile Session current; // written only on the Shell thread
    private final ShellBubbleEdge exclusions;
    private SidePair sidebar;
    private final SideBridge arrivals;
    private static final String PICKER="dev.e7g.padflow";
    private final EdgeSlots slots;
    private final SparseArray<TaskWindow> windows;
    // Unlike the dots, the handle may remain on a visible backing task
    // while one of our own freeform tasks holds focus.
    private Session backing;
    private final SideRail.Entries entries=new SideRail.Entries();
    private volatile boolean hideDots=true;
    private SidePair currentRequest;
    FullCaption(BarLaunch launches,ShellBubbleEdge exclusions,EdgeSlots slots,SparseArray<TaskWindow> windows,
                SideBridge arrivals) {
        this.launches=launches; this.exclusions=exclusions;
        this.slots=slots; this.windows=windows;
        this.arrivals=arrivals;
        slots.railChanged=()->{ if (backing!=null) backing.scheduleEdge(0); };
    }

    void install(ClassLoader loader) {
        if (!ShellEntry.phone()) try { arrivals.install(loader); }
        catch (Throwable unsupported) { ShellEntry.report(unsupported); }
        Class<?> listener=findClass("com.android.wm.shell.fullscreen.FullscreenTaskListener",loader);
        Class<?> bar=findClass("com.android.systemui.statusbar.phone.PhoneStatusBarView",loader);
        findField(listener,"mTasks");
        findField(listener,"mShellTaskOrganizer");
        findField(listener,"mWindowDecorViewModelOptional");
        findAndHookMethod(listener,"onTaskVanished",RunningTaskInfo.class,watch(true));
        findAndHookMethod(listener,"onTaskInfoChanged",RunningTaskInfo.class,watch(false));
        findAndHookMethod(listener,"onTaskAppeared",RunningTaskInfo.class,SurfaceControl.class,watch(false));
        findAndHookMethod(bar,"onFinishInflate",new XC_MethodHook(){
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (p.hasThrowable() || !(p.thisObject instanceof FrameLayout parent)) return;
                try {
                    if (parent.getContext().getDisplay().getDisplayId()!=0) return;
                    Dots view=new Dots(parent.getContext());
                    parent.addView(view,new FrameLayout.LayoutParams(Math.round(56*view.d),
                            FrameLayout.LayoutParams.MATCH_PARENT,Gravity.CENTER));
                } catch (Throwable failure) { ShellEntry.report(failure); }
            }
        });
        if ("clover".equals(android.os.Build.DEVICE)) {
            try { installSplitHandoff(loader); }
            catch (Throwable unsupported) { ShellEntry.report(unsupported); }
        }
        if (!ShellEntry.phone()) try { installTint(loader); }
        catch (Throwable failure) { ShellEntry.report(failure); }
    }

    // Split selection has two independent starts on clover: the launcher
    // reads a Rect from the select request, while Shell moves the original
    // task under a remote-animation parent. Keep both at the last live pose.
    private void installSplitHandoff(ClassLoader loader) {
        final String shell="com.android.wm.shell.";
        findAndHookMethod(shell+"recents.RecentsTransitionHandler",loader,"startAnimation",
                android.os.IBinder.class,"android.window.TransitionInfo",SurfaceControl.Transaction.class,
                SurfaceControl.Transaction.class,shell+"transition.Transitions$TransitionFinishCallback",
                new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                Session s=current;
                if (s!=null && Looper.myLooper()==s.shell.getLooper() && s.splitPosition>=0 &&
                        s.waiting!=null && s.recents==null) {
                    s.recents=p.args[1];
                    p.setObjectExtra("pfSplit",s);
                }
            }
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (p.getObjectExtra("pfSplit") instanceof Session s) s.recents=null;
            }
        });
        findAndHookMethod(shell+"shared.TransitionUtil",loader,"newTarget","android.window.TransitionInfo$Change",
                int.class,boolean.class,"android.window.TransitionInfo",SurfaceControl.Transaction.class,
                android.util.ArrayMap.class,new XC_MethodHook(){
            @Override protected void afterHookedMethod(MethodHookParam p) {
                Session s=current;
                if (s==null || Looper.myLooper()!=s.shell.getLooper() || s.recents==null ||
                        s.recents!=p.args[3] || s.waiting==null || p.hasThrowable() || p.getResult()==null) return;
                try {
                    Object c=p.args[0];
                    if ((int)callMethod(c,"getMode")!=4 ||
                            !(callMethod(c,"getTaskInfo") instanceof RunningTaskInfo info) || !s.matches(info) ||
                            (int)callMethod(c,"getStartRotation")!=(int)callMethod(c,"getEndRotation") ||
                            !s.area.equals(callMethod(c,"getStartAbsBounds")) ||
                            !s.area.equals(callMethod(c,"getEndAbsBounds")) ||
                            !(callMethod(c,"getLeash") instanceof SurfaceControl task) || !task.isValid() ||
                            !s.leash.isValid() || !(boolean)callMethod(task,"isSameSurface",s.leash)) return;
                    // newTarget zeroes the child's position but not the
                    // existing scale or crop. Fix only that one write, in
                    // the same transaction. Do not apply it here.
                    BarPose.Follow pose=s.waiting.pose;
                    ((SurfaceControl.Transaction)p.args[4]).setPosition(task,pose.x,pose.y);
                    s.recents=null;
                    android.util.Log.d("PadFlowBar","split reparent");
                } catch (Throwable unsupported) { ShellEntry.report(unsupported); }
            }
        });
    }

    // Reuse the bar's own icon policy, including region boundaries. Observe
    // updates, do not replace callbacks or hold on to the bar after detach.
    private void installTint(ClassLoader loader) {
        String phone="com.android.systemui.statusbar.phone.";
        Class<?> policy=findClass("com.android.systemui.plugins.DarkIconDispatcher",loader);
        Class<?> impl=findClass(phone+"DarkIconDispatcherImpl",loader);
        findField(impl,"mTintAreas");
        findField(impl,"mIconTint");
        findAndHookMethod(impl,"applyIconTint",new XC_MethodHook(){
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (!p.hasThrowable() && Looper.myLooper()==main.getLooper() && dots!=null &&
                        dots.dispatcher==p.thisObject) dots.tint();
            }
        });
        findAndHookMethod(phone+"PhoneStatusBarViewController",loader,"onViewAttached",new XC_MethodHook(){
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (p.hasThrowable() || Looper.myLooper()!=main.getLooper()) return;
                try {
                    FrameLayout parent=(FrameLayout)getObjectField(p.thisObject,"mView");
                    Object dispatcher=getObjectField(p.thisObject,"darkIconDispatcher");
                    if (!impl.isInstance(dispatcher)) return;
                    for (int i=0;i<parent.getChildCount();i++) {
                        if (!(parent.getChildAt(i) instanceof Dots view)) continue;
                        view.policy=policy;
                        view.dispatcher=dispatcher;
                        view.tint();
                    }
                } catch (Throwable failure) { ShellEntry.report(failure); }
            }
        });
    }

    private int sheet=-1,railTask=-1;

    private boolean gridActive;
    void overview(boolean visible) {
        if (visible==gridActive) return;
        gridActive=visible;
        if (hideInOverview()) setCover(OverviewGate.Cover.GRID,visible);
    }

    private boolean hideInOverview() { return entries.hidden(SideRail.HIDE_IN_OVERVIEW); }

    // Observe even non-resizable Chooser tasks before the caption gate.
    // Visibility, not focus, owns the cover while a dialog is being dragged.
    private void coverFrom(RunningTaskInfo info,boolean removed) {
        if (info==null || info.taskId<0 || getIntField(info,"displayId")!=0) return;
        ComponentName top=info.topActivity;
        boolean shown=!removed && getBooleanField(info,"isVisible");
        boolean share=shown && top!=null && OverviewGate.shareSheet(top.getPackageName(),top.getClassName());
        boolean rail=shown && top!=null && PICKER.equals(top.getPackageName()) &&
                (PICKER+".Picker$Side").equals(top.getClassName());
        if (share || sheet==info.taskId) {
            sheet=share ? info.taskId : -1;
            setCover(OverviewGate.Cover.SHARE,share);
        }
        if (rail || railTask==info.taskId) {
            railTask=rail ? info.taskId : -1;
            setCover(OverviewGate.Cover.RAIL,rail);
        }
    }

    void coverNewWindow(TaskWindow w) {
        if (gridActive && hideInOverview()) w.cover(OverviewGate.Cover.GRID,true);
        if (sheet>=0) w.cover(OverviewGate.Cover.SHARE,true);
    }

    private void setCover(int reason,boolean active) {
        for (int i=windows.size()-1;i>=0;i--) {
            try { windows.valueAt(i).cover(reason,active); }
            catch (Throwable failure) { ShellEntry.report(failure); }
        }
    }

    private XC_MethodHook watch(boolean removed) {
        return new XC_MethodHook(){
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (Looper.myLooper()==null) return;
                if (!removed && !p.hasThrowable()) arrivals.observeQueue(false);
                RunningTaskInfo info=(RunningTaskInfo)p.args[0];
                try {
                    if (!p.hasThrowable()) coverFrom(info,removed);
                    if (removed || p.hasThrowable() || sheet==info.taskId || !available(info)) {
                        if (current!=null && current.id==info.taskId) publish(null);
                        if (backing!=null && backing.id==info.taskId) anchor(null);
                        else if (backing!=null && removed) backing.scheduleEdge(0);
                        if (removed && backing==null && !p.hasThrowable()) recoverBacking(p.thisObject);
                        return;
                    }
                    boolean focused=getBooleanField(info,"isFocused");
                    if (!focused && current!=null && current.id==info.taskId) publish(null);
                    // A translucent picker gets a fullscreen task of its own.
                    // The still-visible app underneath may receive NO callback
                    // when the picker closes into a focused freeform window.
                    if (PICKER.equals(info.topActivity.getPackageName()) &&
                            (PICKER+".Picker$Side").equals(info.topActivity.getClassName())) {
                        if (focused) {
                            publish(null);
                            if (backing!=null) backing.parkEdge();
                        } else if (backing!=null) backing.scheduleEdge(0);
                        return;
                    }
                    if (!focused && backing!=null && backing.id!=info.taskId) return;
                    Object listener=p.thisObject;
                    Object state=((SparseArray<?>)getObjectField(listener,"mTasks")).get(info.taskId);
                    Object decor=((Optional<?>)getObjectField(listener,"mWindowDecorViewModelOptional")).orElse(null);
                    if (state==null || decor==null) { publish(null); anchor(null); return; }
                    SurfaceControl leash=(SurfaceControl)getObjectField(state,"mLeash");
                    if (backing!=null && backing.leash==leash && backing.matches(info)) {
                        if (focused) publish(backing);
                        backing.scheduleEdge(0);
                        return;
                    }
                    Context ctx=(Context)callMethod(getObjectField(decor,"mDisplayController"),"getDisplayContext",0);
                    Session next=ctx!=null && leash.isValid() ? new Session(ctx,info,leash,decor,
                            getObjectField(listener,"mShellTaskOrganizer")) : null;
                    anchor(next);
                    publish(focused ? next : null);
                } catch (Throwable failure) { publish(null); anchor(null); ShellEntry.report(failure); }
            }
        };
    }

    // A trampoline can vanish after the underlying task already reported
    // visible-but-unfocused. No second focus event follows if a pane owns it.
    // Resolve once after the callbacks drain, never during movement or IME.
    private boolean recovering;
    private void recoverBacking(Object listener) {
        if (recovering) return;
        recovering=new Handler(Looper.myLooper()).postDelayed(()->{
            recovering=false;
            if (backing!=null || current!=null || windows.size()==0) return;
            try {
                int user=(int)callStaticMethod(UserHandle.class,"myUserId");
                boolean focused=false;
                for (int i=0;i<windows.size();i++)
                    if (windows.valueAt(i).focusedAbove(user)) { focused=true; break; }
                if (!focused) return;
                SparseArray<?> tasks=(SparseArray<?>)getObjectField(listener,"mTasks");
                Object organizer=getObjectField(listener,"mShellTaskOrganizer");
                Object decor=((Optional<?>)getObjectField(listener,"mWindowDecorViewModelOptional")).orElse(null);
                if (decor==null) return;
                RunningTaskInfo candidate=null;
                SurfaceControl leash=null;
                for (int i=0;i<tasks.size();i++) {
                    RunningTaskInfo info=(RunningTaskInfo)callMethod(organizer,"getRunningTaskInfo",tasks.keyAt(i));
                    if (!available(info)) continue;
                    if (candidate!=null || getBooleanField(info,"isFocused") ||
                            PICKER.equals(info.topActivity.getPackageName())) return;
                    candidate=info;
                    leash=(SurfaceControl)getObjectField(tasks.valueAt(i),"mLeash");
                }
                if (candidate==null || leash==null || !leash.isValid()) return;
                Context ctx=(Context)callMethod(getObjectField(decor,"mDisplayController"),"getDisplayContext",0);
                if (ctx!=null && unlocked(ctx)) anchor(new Session(ctx,candidate,leash,decor,organizer));
            } catch (Throwable unavailable) { ShellEntry.report(unavailable); }
        },120);
    }

    private static boolean available(RunningTaskInfo info) {
        return info!=null && info.taskId>=0 && info.topActivity!=null &&
                getIntField(info,"displayId")==0 &&
                getBooleanField(info,"isVisible") && (int)callMethod(info,"getActivityType")==1 &&
                (int)callMethod(info,"getWindowingMode")==1 && !(boolean)callMethod(info,"hasParentTask") &&
                getIntField(info,"userId")==(int)callStaticMethod(UserHandle.class,"myUserId") &&
                getBooleanField(info,"supportsMultiWindow") && getBooleanField(info,"isResizeable");
    }

    private static boolean picker(ComponentName top) {
        return top!=null && PICKER.equals(top.getPackageName()) && (PICKER+".Picker").equals(top.getClassName());
    }

    void observePicker(RunningTaskInfo info,Context ctx) {
        if (picker(info.topActivity) && getIntField(info,"userId")==(int)callStaticMethod(UserHandle.class,"myUserId"))
            readEntries(ctx,new Handler(Looper.myLooper()),true);
    }

    private static void store(Context ctx,Intent request) {
        request.setClassName(PICKER,PICKER+".Picker$RailStore");
        ctx.sendBroadcast(request,null,android.app.BroadcastOptions.makeBasic()
                .setShareIdentityEnabled(true).toBundle());
    }

    // The callback belongs to the shell, not to the activity that first
    // requested it. Retaining the Session here would also retain its leash.
    private void readEntries(Context ctx,Handler shell,boolean retry) {
        try {
            int uid=ctx.getPackageManager().getPackageUid(PICKER,0);
            Object request=entries.begin(uid);
            Messenger callback=new Messenger(new Handler(shell.getLooper(),m->{
                try {
                    boolean oldGrid=hideInOverview();
                    boolean oldHandle=entries.hidden(SideRail.HIDE_HANDLE);
                    int oldPosition=slots.rail.position();
                    if (!entries.receive(request,m.sendingUid,m.what,m.arg1,m.arg2,slots.rail)) return true;
                    if (oldGrid!=hideInOverview() && gridActive) setCover(OverviewGate.Cover.GRID,hideInOverview());
                    boolean hidden=entries.hidden(SideRail.HIDE_DOTS);
                    if (hideDots!=hidden) {
                        hideDots=hidden;
                        main.post(()->{ if (dots!=null) dots.refresh(); });
                        if (hidden && current!=null) current.hide();
                    }
                    if (backing!=null) {
                        if (entries.hidden(SideRail.HIDE_HANDLE)) backing.dropEdge();
                        else if (oldHandle || oldPosition!=slots.rail.position()) backing.scheduleEdge(0);
                    }
                } catch (Throwable failure) { ShellEntry.report(failure); }
                return true;
            }));
            shell.postDelayed(()->{
                if (entries.expire(request) && retry && backing!=null)
                    readEntries(backing.ctx,backing.shell,false);
            },1500);
            store(ctx,new Intent(SideRail.STORE).putExtra("reply",callback));
        } catch (Exception failure) { ShellEntry.report(failure); }
    }

    // This handle is a child of the outgoing fullscreen leash; it is
    // already scaled with the recents card, not at its old screen bounds.
    boolean closingEdge(int task,Object token) {
        Session s=backing;
        return s!=null && s.id==task && s.token.equals(token) &&
                s.shell.getLooper()==Looper.myLooper() && s.leash.isValid() &&
                s.edge!=null && s.edge.reusable() && !slots.rail.parked();
    }

    private void anchor(Session next) {
        Session old=backing;
        backing=next;
        if (old!=null) {
            old.shell.removeCallbacks(old.showEdge);
            old.dropEdge();
        }
        if (next!=null) {
            next.scheduleEdge(240);
            if (entries.needsRead() || picker(next.top)) readEntries(next.ctx,next.shell,true);
        }
    }

    private void publish(Session next) {
        Session old=current;
        if (next==old) return;
        current=next;
        if (old!=null) old.hide();
        main.post(()->{ if (dots!=null) dots.refresh(); });
    }

    // Geometry only. Never recreate a host, check lock services or query
    // task membership on each keyboard sample. Opening still calls railSource.
    boolean keyboardFrame(SurfaceControl.Transaction tx) {
        Session s=backing;
        if (s==null) return false;
        if (s.edge==null) {
            if (slots.keyboardTop()==Integer.MAX_VALUE) s.scheduleEdge(0);
            return false;
        }
        try {
            return s.edge.move(s.area.width(),slots.railForKeyboard(),tx);
        } catch (Throwable failure) {
            s.dropEdge();
            ShellEntry.report(failure);
            return false;
        }
    }

    private static boolean unlocked(Context ctx) {
        KeyguardManager km=ctx.getSystemService(KeyguardManager.class);
        return km!=null && !km.isKeyguardLocked() && !km.isDeviceLocked();
    }

    // UI owns the animation until UP. Then the matching Shell session
    // owns the reset, even if the transition is aborted or never arrives.
    private static final class Follow {
        final BarPose.Follow pose=new BarPose.Follow();
        final Rect clip=new Rect();
        final SurfaceControl task,back;
        private SurfaceControl pane;
        private int paintedZone=Motion.FREE;
        final int width,height;
        boolean dirty,closed;

        Follow(SurfaceControl task,SurfaceControl back,Rect area) {
            this.task=task; this.back=back;
            width=area.width(); height=area.height();
        }

        private int lastX,lastY;
        private float lastFraction;

        Rect visibleRect() {
            return new Rect(lastX,lastY,lastX+Math.round(pose.width*pose.zoom),
                    lastY+Math.round(pose.height*pose.zoom));
        }

        // Prepare once on Shell, before the first MOVE. The target is a
        // child of the inputless background, never above the application.
        void preparePane(BarPolicy.Pull plan,SplitTarget split,float density) {
            if (split==null) return;
            try (var tx=new SurfaceControl.Transaction()) {
                var builder=new SurfaceControl.Builder().setParent(back).setName("PadFlow/bar-split");
                callMethod(builder,"setColorLayer");
                pane=builder.build();
                callMethod(tx,"setColor",pane,new float[]{.22f,.49f,.95f});
                TaskCurve.apply(tx,pane,20*density);
                tx.setLayer(pane,1).setVisibility(pane,false).apply();
                plan.route(split);
            } catch (Throwable unsupported) {
                PullTarget.dispose(pane);
                pane=null;
            }
        }

        private void preview(SurfaceControl.Transaction tx,BarPolicy.Pull p,float d) {
            if (TitleDrop.side(p.zone)) {
                int inset=Math.round(10*d);
                int x=p.zone==TitleDrop.RIGHT ? width/2 : p.left;
                int y=p.zone==TitleDrop.BOTTOM ? height/2 : p.top;
                int r=p.zone==TitleDrop.LEFT ? width/2 : p.right;
                int b=p.zone==TitleDrop.TOP ? height/2 : p.bottom;
                clip.set(0,0,r-x-2*inset,b-y-2*inset);
                tx.setPosition(pane,x+inset,y+inset).setCrop(pane,clip)
                        .setAlpha(pane,.72f).setVisibility(pane,true);
            } else tx.setVisibility(pane,false);
            paintedZone=p.zone;
        }

        boolean paint(SurfaceControl.Transaction tx,BarPolicy.Pull p,float y,float d) {
            float f=p.fraction(y);
            boolean changed=p.zone!=paintedZone;
            if (changed) preview(tx,p,d);
            if (dirty && lastX==p.x && lastY==p.y && lastFraction==f) return changed;
            lastX=p.x; lastY=p.y; lastFraction=f;
            pose.set(width,height,p.x,p.y,p.width,p.height,f);
            clip.set(pose.left,0,pose.left+pose.width,pose.height);
            dirty=true;
            tx.setVisibility(back,true).setCrop(task,clip).setPosition(task,pose.x,pose.y)
                    .setScale(task,pose.zoom,pose.zoom);
            TaskCurve.apply(tx,task,pose.curve*20*d);
            return true;
        }

        void release(Rect target) {
            if (closed) return;
            closed=true;
            try (var tx=new SurfaceControl.Transaction()) {
                if (back.isValid()) tx.setVisibility(back,false).reparent(back,null);
                if (dirty && task.isValid()) {
                    tx.setScale(task,1,1).setPosition(task,target.left,target.top);
                    clip.set(0,0,target.width(),target.height());
                    tx.setCrop(task,target.left==0 && target.top==0 ? null : clip);
                    TaskCurve.apply(tx,task,0);
                }
                tx.apply();
            } catch (Throwable failure) { ShellEntry.report(failure); }
            finally {
                if (pane!=null) pane.release();
                back.release();
            }
        }
    }

    @android.annotation.SuppressLint("ViewConstructor")
    private final class Dots extends View {
        final float d;
        final int slop;
        final BarPolicy press=new BarPolicy();
        final Paint ink=new Paint(Paint.ANTI_ALIAS_FLAG);
        final int[] xy=new int[2];
        Object dispatcher;
        Class<?> policy;
        boolean light=true;
        long down=-1;
        Dots(Context ctx) {
            super(ctx);
            d=getResources().getDisplayMetrics().density;
            slop=ViewConfiguration.get(ctx).getScaledTouchSlop();
            setVisibility(GONE);
            setContentDescription("小窗与分屏");
            setFilterTouchesWhenObscured(true);
            setClickable(true);
            setPointerIcon(PointerIcon.getSystemIcon(ctx,PointerIcon.TYPE_HAND));
        }
        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            dots=this;
            refresh();
        }
        @Override protected void onDetachedFromWindow() {
            dispatcher=null;
            if (dots==this) { dots=null; dismiss(); }
            super.onDetachedFromWindow();
        }
        @Override protected void onConfigurationChanged(Configuration configuration) {
            super.onConfigurationChanged(configuration);
            if (dots==this) dismiss();
        }
        @Override protected void onWindowVisibilityChanged(int visibility) {
            super.onWindowVisibilityChanged(visibility);
            if (visibility!=VISIBLE && dots==this) dismiss();
        }
        private void dismiss() {
            endPress();
            Session s=current;
            if (s!=null) s.shell.post(s::hide);
        }
        void refresh() {
            endPress();
            setVisibility(current==null || hideDots ? GONE : VISIBLE);
        }
        @Override protected void onLayout(boolean changed,int left,int top,int right,int bottom) {
            super.onLayout(changed,left,top,right,bottom);
            // PhoneStatusBarView has asymmetric icon padding. Gravity.CENTER
            // centres its content, not the task. Shift both draw and hit box.
            getLocationOnScreen(xy);
            int offset=getRootView().getWidth()/2-xy[0]-getWidth()/2;
            float next=getTranslationX()+offset;
            if (Math.abs(next)<=20*d) setTranslationX(next);
            tint();
        }
        void tint() {
            if (dispatcher==null || getWidth()==0 || getVisibility()!=VISIBLE) return;
            try {
                int color=(int)callStaticMethod(policy,"getTint",
                        getObjectField(dispatcher,"mTintAreas"),this,getIntField(dispatcher,"mIconTint"));
                boolean next=android.graphics.Color.luminance(color)>.18f;
                if (next!=light) { light=next; invalidate(); }
            } catch (Throwable failure) {
                dispatcher=null;
                ShellEntry.report(failure);
            }
        }
        private boolean fits() {
            getLocationOnScreen(xy);
            WindowInsets insets=getRootWindowInsets();
            DisplayCutout cut=insets==null ? null : insets.getDisplayCutout();
            return xy[1]==0 && BarPolicy.fits(getRootView().getWidth(),getHeight(),xy[0]+getWidth()/2,d,
                    cut!=null && !cut.getBoundingRectTop().isEmpty());
        }
        @Override protected void onDraw(Canvas c) {
            if (current==null || !fits()) return;
            float x=getWidth()*.5f,y=getHeight()*.5f;
            if (pull!=null) {
                ink.setStyle(Paint.Style.FILL);
                ink.setColor(0xd63b77d9);
                c.drawRoundRect(x-17*d,y-8*d,x+17*d,y+8*d,8*d,8*d,ink);
            }
            CaptionDots.draw(c,ink,x,y,d,pull!=null || light,true,isPressed() || isHovered(),true);
        }
        @Override protected void drawableStateChanged() {
            super.drawableStateChanged();
            invalidate();
        }
        private Session held;
        private long started;
        private float startX,startY,lastY;
        private int startRotation;
        private Object ticket;
        private BarPolicy.Pull pull;
        private SurfaceControl plate;
        private Follow follow;
        private SurfaceControl.Transaction frame;
        private boolean pendingFrame;
        private final Runnable timeout=this::endPress;
        private final Runnable hold=this::prepare;
        private final Runnable settle=()->{
            BarPolicy.Pull p=pull;
            if (p!=null && p.settle(SystemClock.uptimeMillis())) schedulePaint();
        };
        private void schedulePaint() {
            if (!pendingFrame) {
                pendingFrame=true;
                Choreographer.getInstance().postVsyncCallback(paint);
            }
        }
        private void prepare() {
            Session s=held;
            if (!valid(s) || !unlocked(getContext()) ||
                    !press.accepts(s,SystemClock.uptimeMillis(),startX,startY,slop)) return;
            Object key=ticket;
            int rotation=startRotation;
            long at=started;
            float x=startX,y=startY;
            s.shell.post(()->{
                try {
                    Rect work=s.dragArea(rotation);
                    if (work==null) return;
                    var plan=new BarPolicy.Pull(rotation,s.area.width(),s.area.height(),s.d,
                            work.left,work.top,work.right,work.bottom,x,y,slop,at);
                    Follow candidate=s.prepareFollow(plan);
                    if (!main.post(()->arm(s,key,plan,candidate)) && candidate!=null) candidate.release(s.area);
                } catch (Throwable failure) { ShellEntry.report(failure); }
            });
        }

        private boolean valid(Session s) {
            return s!=null && current==s && dots==this && isShown() && getWindowVisibility()==VISIBLE &&
                    getDisplay()!=null && startRotation==getDisplay().getRotation() && fits();
        }

        private void arm(Session s,Object key,BarPolicy.Pull plan,Follow candidate) {
            if (ticket!=key || held!=s || !valid(s) || !plan.arm(SystemClock.uptimeMillis()) ||
                    !unlocked(getContext()) || getParent()==null) {
                if (candidate!=null) candidate.release(s.area);
                return;
            }
            follow=candidate;
            pull=plan;
            getParent().requestDisallowInterceptTouchEvent(true);
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            invalidate();
        }

        private void endPress() {
            main.removeCallbacks(hold);
            main.removeCallbacks(settle);
            main.removeCallbacks(timeout);
            if (pendingFrame) Choreographer.getInstance().removeVsyncCallback(paint);
            if (pull!=null && getParent()!=null) getParent().requestDisallowInterceptTouchEvent(false);
            pendingFrame=false;
            if (follow!=null) { follow.release(held.area); follow=null; }
            held=null;
            ticket=null;
            pull=null;
            press.cancel();
            setPressed(false);
            if (frame!=null) { frame.close(); frame=null; }
            PullTarget.dispose(plate);
            plate=null;
        }

        // Only transform the selected fullscreen task. No new input
        // target, app buffer, screenshot or duplicate screen content.
        private final Choreographer.VsyncCallback paint=this::paintFrame;
        private void paintFrame(Choreographer.FrameData pulse) {
            pendingFrame=false;
            BarPolicy.Pull p=pull;
            if (p==null) return;
            if (!valid(held) || !held.leash.isValid()) { endPress(); return; }
            try {
                if (frame==null) frame=new SurfaceControl.Transaction();
                if (follow!=null) {
                    if (!follow.paint(frame,p,lastY,d)) {
                        p.submitted(); // identical geometry is already on screen
                        return;
                    }
                } else {
                    outline(p);
                }
                long id=pulse.getPreferredFrameTimeline().getVsyncId();
                if (id>=0) frame.setFrameTimeline(id);
                frame.apply();
                p.submitted();
            } catch (Throwable failure) { endPress(); ShellEntry.report(failure); }
        }

        private void outline(BarPolicy.Pull p) {
            if (plate==null) {
                var builder=new SurfaceControl.Builder().setName("PadFlow/bar-target").setParent(held.leash);
                callMethod(builder,"setColorLayer");
                plate=builder.build();
                callMethod(frame,"setColor",plate,new float[]{.22f,.49f,.95f});
                frame.setCrop(plate,new Rect(0,0,p.width,p.height)).setLayer(plate,Integer.MAX_VALUE);
                TaskCurve.apply(frame,plate,20*d);
            }
            float progress=Math.min(1,Math.max(0,(lastY-p.top)/(64*d)));
            float scale=p.ready ? 1 : .72f+.28f*progress;
            float x=p.x+(1-scale)*p.width*.5f;
            frame.setPosition(plate,x,p.y).setScale(plate,scale,scale)
                    .setAlpha(plate,p.ready ? .35f : .15f).setVisibility(plate,true);
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            int a=e.getActionMasked();
            if (a==MotionEvent.ACTION_DOWN) {
                endPress();
                Session s=current;
                if (s==null || !fits() || e.getPointerCount()!=1 ||
                        !GripPointer.primary(e.isFromSource(InputDevice.SOURCE_MOUSE),e.getButtonState()))
                    return false;
                held=s;
                started=e.getEventTime();
                startRotation=getDisplay().getRotation();
                startX=e.getRawX(); startY=e.getRawY();
                press.begin(s,started,startX,startY);
                setPressed(true);
                if (e.getToolType(0)==MotionEvent.TOOL_TYPE_FINGER &&
                        e.isFromSource(InputDevice.SOURCE_TOUCHSCREEN) &&
                        Math.abs(startX-getRootView().getWidth()*.5f)<=18*d) {
                    ticket=new Object();
                    main.postAtTime(hold,started+BarPolicy.Pull.HOLD);
                }
                main.postAtTime(timeout,started+BarPolicy.Pull.LIMIT);
                return true;
            }
            if (held==null) return true;
            if (e.getPointerCount()!=1 || (a!=MotionEvent.ACTION_UP && a!=MotionEvent.ACTION_MOVE) ||
                    !valid(held)) {
                endPress();
                return true;
            }
            float x=e.getRawX(),y=e.getRawY();
            BarPolicy.Pull p=pull;
            if (p!=null) {
                long due=p.due;
                if (!p.sample(e.getEventTime(),x,y)) { endPress(); return true; }
                if (p.moved) {
                    if (a==MotionEvent.ACTION_UP) {
                        Session s=held;
                        boolean drop=(plate!=null || follow!=null) && p.finish() && unlocked(getContext());
                        SurfaceControl outgoing=plate;
                        Follow moving=follow;
                        if (drop) { plate=null; follow=null; }
                        endPress();
                        if (drop && !s.shell.post(()->s.drop(p,outgoing,moving))) {
                            if (moving!=null) moving.release(s.area);
                            PullTarget.dispose(outgoing);
                        }
                    } else {
                        lastY=y;
                        if (due!=p.due) {
                            main.removeCallbacks(settle);
                            if (p.due>0) main.postAtTime(settle,p.due);
                        }
                        schedulePaint();
                    }
                    return true;
                }
                if (a==MotionEvent.ACTION_MOVE) return true;
            }
            if (!press.accepts(held,e.getEventTime(),x,y,slop)) endPress();
            else if (a==MotionEvent.ACTION_UP) {
                Session s=held;
                endPress();
                if (s!=current) return true;
                down=e.getDownTime();
                try { performClick(); } finally { down=-1; }
            }
            return true;
        }
        @Override public boolean performClick() {
            super.performClick();
            Session s=current;
            if (s==null || dots!=this || !isShown() || getWindowVisibility()!=VISIBLE ||
                    !fits() || !unlocked(getContext())) return false;
            int bar=getHeight(),width=getRootView().getWidth();
            long tapped=down;
            return s.shell.post(()->s.toggle(width,bar,tapped));
        }
    }

    private static Rect bounds(RunningTaskInfo task) {
        return (Rect)callMethod(getObjectField(getObjectField(task,"configuration"),
                "windowConfiguration"),"getBounds");
    }

    private final class Session implements CaptionMenu.Owner {
        final Handler shell=new Handler(Looper.myLooper());
        final int id;
        final ComponentName top;
        int menuRotation;
        final Object token,decor,organizer;
        final SurfaceControl leash;
        final Context ctx;
        final Rect area;
        final float d;
        CaptionMenu menu;
        SideHandle edge;
        boolean queued,recheckedUnlock;
        void scheduleEdge(int delay) {
            if (!queued) queued=shell.postDelayed(showEdge,delay);
        }
        // Keep only the backing task's own tiny, hidden child. It never
        // crosses a Session. The timeout is not extended by focus updates.
        final Runnable expireEdge=()->{
            if (backing==this && slots.rail.parked()) dropEdge();
        };
        void parkEdge() {
            try {
                if (edge==null || !edge.reusable()) { dropEdge(); return; }
                if (slots.rail.parked()) return;
                slots.rail.park();
                edge.move(area.width(),-1); // cancels hold and removes exclusion
                if (!shell.postDelayed(expireEdge,8000)) dropEdge();
            } catch (Throwable failure) {
                dropEdge();
                ShellEntry.report(failure);
            }
        }
        void dropEdge() {
            if (slots.rail.parked()) shell.removeCallbacks(expireEdge);
            slots.rail.clear();
            if (edge!=null) edge.release();
            edge=null;
        }
        private RunningTaskInfo railBacking() {
            if (backing!=this || !leash.isValid() || !unlocked(ctx) ||
                    ShellEntry.taskLocked(ctx,decor)) return null;
            RunningTaskInfo info=(RunningTaskInfo)callMethod(organizer,"getRunningTaskInfo",id);
            return available(info) && matches(info) ? info : null;
        }

        private boolean pickerAbove(int pickerId) {
            if (pickerId<0 || pickerId==id || current!=null) return false;
            RunningTaskInfo source=railBacking();
            if (source==null || getBooleanField(source,"isFocused")) return false;
            RunningTaskInfo front=(RunningTaskInfo)callMethod(organizer,"getRunningTaskInfo",pickerId);
            return available(front) && front.taskId==pickerId && getBooleanField(front,"isFocused") &&
                    new ComponentName(PICKER,PICKER+".Picker$Side").equals(front.topActivity);
        }

        RunningTaskInfo railSource() {
            RunningTaskInfo info=railBacking();
            if (info==null) return null;
            if (getBooleanField(info,"isFocused")) return current==this ? info : null;
            if (current!=null) return null;
            int user=getIntField(info,"userId");
            for (int i=0;i<windows.size();i++)
                if (windows.valueAt(i).focusedAbove(user)) return info;
            return null;
        }
        private void placeEdge(boolean left,int center) {
            if (edge==null || railSource()==null || !slots.placeRail(area.width(),area.height(),
                    ctx.getDisplay().getRotation(),left,center)) return;
            entries.moved();
            edge.move(area.width(),slots.rail.top);
            store(ctx,new Intent(SideRail.STORE).putExtra(SideRail.STORE,slots.rail.position()));
        }

        final Runnable showEdge=this::attachEdge;
        void attachEdge() {
            queued=false;
            if (backing!=this) return;
            try {
                if (area.left!=0 || area.top!=0 || top.getPackageName().equals(PICKER) ||
                        area.width()<12*Math.round(18*d) || area.height()<4*Math.round(74*d)) {
                    dropEdge(); return;
                }
                // On chiron the fullscreen task resumed 403 ms before keyguard
                // cleared. Its first 240 ms attach is too early. Keep only one
                // retry on this Session; a new task cancels it in anchor().
                if (HostProfile.phone() && current==this && !recheckedUnlock && !unlocked(ctx)) {
                    recheckedUnlock=true;
                    dropEdge();
                    scheduleEdge(320);
                    return;
                }
                if (railSource()==null) {
                    // The old focus may disappear before Picker reports its
                    // own. Never retain the view on an invalid backing task.
                    if (edge!=null && current==null && railBacking()!=null) parkEdge();
                    else dropEdge();
                    return;
                }
                // railSource verified the current unlocked fullscreen task.
                // No session, task info or view is passed to the worker.
                ShellEntry.offerFirstWindow(shell,current==this,windows.size()==0);
                if (slots.rail.parked()) {
                    if (edge==null || !edge.reusable()) dropEdge();
                    else shell.removeCallbacks(expireEdge);
                }
                if (entries.hidden(SideRail.HIDE_HANDLE)) { dropEdge(); return; }
                int y=slots.railY(area.width(),area.height(),(int)callStaticMethod(UserHandle.class,"myUserId"),
                        ctx.getDisplay().getRotation(),d);
                if (y<0) { dropEdge(); return; }
                if (edge!=null) edge.move(area.width(),y);
                else {
                    edge=new SideHandle(ctx,this::openEdge,exclusions,slots.rail,this::placeEdge);
                    edge.show(leash,area.width(),y);
                }
            } catch (Throwable failure) {
                dropEdge();
                ShellEntry.report(failure);
            }
        }
        void openEdge() {
            try {
                if (entries.hidden(SideRail.HIDE_HANDLE) || edge==null ||
                        slots.rail.top<0 || !edge.isShown()) return;
                RunningTaskInfo source=railSource();
                if (source==null) return;
                hide();
                Intent picker=new Intent().setClassName(PICKER,PICKER+".Picker$Side")
                        .putExtra(SideRail.LEFT,slots.rail.left())
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
                sidebar=null;
                int uid=ctx.getPackageManager().getPackageUid(PICKER,0);
                SideLanding.Plan plan=null;
                try {
                    plan=TaskWindow.sideLanding(windows,getIntField(source,"userId"),
                            ctx.getDisplay().getRotation(),area.width(),area.height(),d);
                    if (plan!=null) picker.putExtra(SideLanding.HINT,plan.hint());
                } catch (Throwable unavailable) { ShellEntry.report(unavailable); }
                var owner=new java.lang.ref.WeakReference<>(this);
                arrivals.offer(picker,shell,ctx,uid,getIntField(source,"userId"),plan,pickerId->{
                    Session session=owner.get();
                    return session!=null && session.pickerAbove(pickerId);
                });
                SplitTarget target=current==this && getBooleanField(source,"isFocused") ?
                        CaptionSplit.fromBar(decor,source) : null;
                currentRequest=null;
                if (current==this && getBooleanField(source,"isFocused")) {
                    int rotation=ctx.getDisplay().getRotation();
                    long since=SystemClock.elapsedRealtime();
                    SidePair ownerRequest=new SidePair(uid,rotation,null,since);
                    currentRequest=ownerRequest;
                    picker.putExtra(SidePair.SINCE,since);
                    ComponentName entry=SidePair.sameEntry(top,source.topActivity,source.baseActivity) ? top : null;
                    if (entry!=null) picker.putExtra(SidePair.ENTRY,entry);
                    picker.putExtra(SideRail.CURRENT,new Messenger(new Handler(shell.getLooper(),msg->{
                        if (currentRequest!=ownerRequest || msg.sendingUid!=uid || msg.arg1<0 || msg.arg1==id)
                            return true;
                        if (msg.obj!=null && (entry==null || !entry.equals(msg.obj))) return true;
                        try {
                            if (msg.what==SidePair.CHECK && msg.replyTo!=null) {
                                long sent=msg.getData().getLong("sent",-1);
                                boolean above=pickerAbove(msg.arg1);
                                boolean ok=ownerRequest.verify(msg.sendingUid,msg.arg1,ctx.getDisplay().getRotation(),
                                        sent,SystemClock.elapsedRealtime(),above);
                                msg.replyTo.send(Message.obtain(null,SidePair.CHECK,ok ? 1 : 0,0));
                            } else if (msg.what==SidePair.CURRENT ?
                                    ownerRequest.chooseCurrent(msg.sendingUid,SystemClock.elapsedRealtime()) :
                                    msg.what==SidePair.CONFIRM && ownerRequest.confirm(msg.sendingUid,msg.arg1,
                                            msg.getData().getLong("sent",-1),SystemClock.elapsedRealtime())) {
                                resumeCurrent(ownerRequest,msg.arg1,msg.obj==null ? null : entry);
                            }
                        } catch (android.os.RemoteException | RuntimeException unavailable) {
                            ShellEntry.report(unavailable);
                        }
                        return true;
                    })));
                }
                if (target!=null) {
                    SidePair request=new SidePair(uid,ctx.getDisplay().getRotation(),target,
                            SystemClock.elapsedRealtime());
                    Messenger reply=new Messenger(new Handler(shell.getLooper(),message->{
                        accept(request,message);
                        return true;
                    }));
                    picker.putExtra(SidePair.REPLY,reply)
                            .putExtra(SidePair.AXIS,target.axis==SplitTarget.Axis.HORIZONTAL);
                    sidebar=request;
                }
                ctx.startActivity(picker,ActivityOptions.makeBasic().setShareIdentityEnabled(true).toBundle());
            } catch (Throwable failure) { ShellEntry.report(failure); }
        }

        // Chiron can keep the finished Picker$Side task for the full activity
        // destroy timeout. Never wait for process teardown once the original
        // app owns focus and the exact picker is no longer on screen.
        private boolean pickerPending(int closing,Session front) {
            RunningTaskInfo side=(RunningTaskInfo)callMethod(organizer,"getRunningTaskInfo",closing);
            if (side==null) return false;
            if (!HostProfile.phone() || front!=this || current!=this || backing!=this ||
                    sheet>=0 || side.taskId!=closing || getIntField(side,"displayId")!=0 ||
                    side.baseIntent==null) return true;
            return !HostProfile.retiredPicker(
                    getIntField(side,"userId")==(int)callStaticMethod(UserHandle.class,"myUserId"),
                    new ComponentName(PICKER,PICKER+".Picker$Side").equals(side.baseIntent.getComponent()),
                    getBooleanField(side,"isFocused"),getBooleanField(side,"isVisible"),
                    getBooleanField(side,"isVisibleRequested"));
        }

        private void resumeCurrent(SidePair request,int closing,ComponentName entry) {
            if (currentRequest!=request) return;
            try {
                Session front=current;
                // Clover may focus an existing always-on-top tab instead
                // of the fullscreen task when the picker is removed. Never
                // choose that tab: revalidate the original backing session.
                if (front==null && backing==this && sheet<0 && railTask<0) {
                    RunningTaskInfo original=railBacking();
                    if (original!=null && !getBooleanField(original,"isFocused")) {
                        int user=getIntField(original,"userId");
                        for (int i=0;i<windows.size();i++) {
                            TaskWindow w=windows.valueAt(i);
                            if (w.hasTab() && w.focusedAbove(user)) { front=this; break; }
                        }
                    }
                }
                boolean waiting=front==null || front.id==closing ||
                        (front.id==id && pickerPending(closing,front));
                RunningTaskInfo info=waiting ? null : front==this && current==null ? railSource() : front.live();
                boolean same=info!=null && matches(info) && leash==front.leash &&
                        (entry==null || SidePair.sameEntry(entry,info.topActivity,info.baseActivity));
                switch(request.returnToCurrent(SystemClock.elapsedRealtime(),
                        ctx.getDisplay().getRotation(),waiting,same)) {
                    case WAIT -> shell.postDelayed(()->resumeCurrent(request,closing,entry),16);
                    case ABORT -> {
                        currentRequest=null;
                        currentUnavailable();
                    }
                    case LAUNCH -> {
                        currentRequest=null;
                        sidebar=null;
                        front.centeredWindow(info,false);
                    }
                }
            } catch (Throwable failure) { currentRequest=null; currentUnavailable(); ShellEntry.report(failure); }
        }

        private void currentUnavailable() {
            main.post(()->android.widget.Toast.makeText(ctx,"原应用已切换或无法转为小窗",
                    android.widget.Toast.LENGTH_SHORT).show());
        }

        private void accept(SidePair request,Message message) {
            try {
                if (sidebar!=request || !(message.obj instanceof PendingIntent action) ||
                        !action.isActivity() || !action.isImmutable() ||
                        !PICKER.equals(action.getCreatorPackage()) ||
                        !request.select(message.sendingUid,action.getCreatorUid(),message.what,
                                SystemClock.elapsedRealtime())) return;
                // The only supplied id is a *barrier*, never a launch target.
                // The fullscreen task and user are always selected locally.
                int closing=message.arg1;
                if (closing<0 || closing==id) { unavailable(); return; }
                if (!CaptionSplit.launchable(ctx,action,top.getPackageName())) { unavailable(); return; }
                shell.post(()->resumePair(request,action,closing));
            } catch (Throwable failure) { ShellEntry.report(failure); unavailable(); }
        }

        private void resumePair(SidePair request,PendingIntent action,int closing) {
            if (request!=sidebar) return;
            try {
                Session front=current;
                // Focus returns before the outgoing dialog task is removed.
                // activate(includingTopTask=true) would adopt that dying task.
                boolean waiting=callMethod(organizer,"getRunningTaskInfo",closing)!=null;
                boolean wait=front==null || front.top.equals(new ComponentName(PICKER,PICKER+".Picker$Side"))
                        || (waiting && front.id==id);
                RunningTaskInfo info=wait ? null : front.live();
                SplitTarget target=info!=null && matches(info) ? CaptionSplit.fromBar(front.decor,info) : null;
                switch(request.advance(SystemClock.elapsedRealtime(),ctx.getDisplay().getRotation(),wait,target)) {
                    case WAIT -> shell.postDelayed(()->resumePair(request,action,closing),16);
                    case ABORT -> unavailable();
                    case LAUNCH -> {
                        sidebar=null;
                        CaptionSplit.fromSide(front.decor,info,action,request.position());
                    }
                }
            } catch (Throwable failure) { ShellEntry.report(failure); unavailable(); }
        }

        private void unavailable() {
            sidebar=null;
            main.post(()->android.widget.Toast.makeText(ctx,"当前应用组合无法分屏",
                    android.widget.Toast.LENGTH_SHORT).show());
        }
        long dismissed=-1;
        Session(Context ctx,RunningTaskInfo info,SurfaceControl leash,Object decor,Object organizer) {
            this.ctx=ctx; this.leash=leash; this.decor=decor; this.organizer=organizer;
            id=info.taskId;
            token=getObjectField(info,"token");
            area=new Rect(bounds(info));
            top=info.topActivity;
            d=ctx.getResources().getDisplayMetrics().density;
        }
        boolean matches(RunningTaskInfo info) {
            return id==info.taskId && token.equals(getObjectField(info,"token")) &&
                    top.equals(info.topActivity) && area.equals(bounds(info));
        }
        RunningTaskInfo live() {
            if (current!=this || !leash.isValid() || !unlocked(ctx) ||
                    ShellEntry.taskLocked(ctx,decor)) return null;
            RunningTaskInfo info=(RunningTaskInfo)callMethod(organizer,"getRunningTaskInfo",id);
            return available(info) && getBooleanField(info,"isFocused") && matches(info) ? info : null;
        }
        Rect dragArea(int rotation) {
            if (menu!=null || waiting!=null || slots.keyboardTop()!=Integer.MAX_VALUE || live()==null ||
                    area.left!=0 || area.top!=0 || ctx.getDisplay().getRotation()!=rotation) return null;
            Object layout=callMethod(getObjectField(decor,"mDisplayController"),"getDisplayLayout",0);
            if (layout==null || getIntField(layout,"mRotation")!=rotation ||
                    getIntField(layout,"mWidth")!=area.width() ||
                    getIntField(layout,"mHeight")!=area.height()) return null;
            Rect work=new Rect();
            ShellEntry.stableBounds(layout,work);
            return work;
        }

        private TargetFade exit;
        private Follow waiting;
        private int splitPosition=-1;
        private Object recents;
        private final Runnable resetPull=this::releasePull;

        private boolean idleDisplay() {
            Object transitions=getObjectField(decor,"mTransitions");
            return ((java.util.Map<?,?>)getObjectField(transitions,"mKnownTransitions")).isEmpty();
        }

        private Follow prepareFollow(BarPolicy.Pull plan) {
            if (!BarBridge.installed || !"clover".equals(android.os.Build.DEVICE) ||
                    windows.size()!=0 || waiting!=null || !android.animation.ValueAnimator.areAnimatorsEnabled())
                return null;
            SurfaceControl back=null;
            try {
                if (!idleDisplay()) return null;
                RunningTaskInfo info=live();
                if (info==null) return null;
                android.graphics.Point pos=(android.graphics.Point)getObjectField(info,"positionInParent");
                if (pos!=null && (pos.x!=0 || pos.y!=0)) return null;
                Object compat=getObjectField(info,"appCompatTaskInfo");
                if (compat==null || (boolean)callMethod(compat,"isTopActivityLetterboxed") ||
                        (boolean)callMethod(compat,"isTopActivityInSizeCompat")) return null;
                Object root=getObjectField(decor,"mRootTaskDisplayAreaOrganizer");
                var builder=new SurfaceControl.Builder().setName("PadFlow/bar-back");
                callMethod(root,"attachToDisplayArea",0,builder);
                callMethod(builder,"setColorLayer");
                back=builder.build();
                try (var tx=new SurfaceControl.Transaction()) {
                    callMethod(tx,"setRelativeLayer",back,leash,-1);
                    callMethod(tx,"setColor",back,new float[]{.10f,.13f,.18f});
                    tx.setCrop(back,area).setVisibility(back,false).apply();
                }
                Follow candidate=new Follow(leash,back,area);
                candidate.preparePane(plan,CaptionSplit.fromBar(decor,info),d);
                return candidate;
            } catch (Throwable unsupported) {
                PullTarget.dispose(back);
                return null;
            }
        }

        private void releasePull() {
            if (waiting==null) return;
            shell.removeCallbacks(resetPull);
            Follow done=waiting;
            waiting=null;
            splitPosition=-1;
            recents=null;
            Rect target=area;
            try {
                RunningTaskInfo info=(RunningTaskInfo)callMethod(organizer,"getRunningTaskInfo",id);
                if (info!=null && token.equals(getObjectField(info,"token")) &&
                        getIntField(info,"displayId")==0 && !(boolean)callMethod(info,"hasParentTask")) {
                    Rect b=bounds(info);
                    if (!b.isEmpty()) target=b;
                }
            } catch (Throwable unsupported) {
                ShellEntry.report(unsupported);
            } finally { done.release(target); }
        }

        void drop(BarPolicy.Pull p,SurfaceControl outgoing,Follow moving) {
            try {
                Rect work=dragArea(p.rotation);
                if (work==null || !p.ready || work.left!=p.left || work.top!=p.top ||
                        work.right!=p.right || work.bottom!=p.bottom) return;
                Rect target=new Rect(p.x,p.y,p.x+p.width,p.y+p.height);
                if (!work.contains(target)) return;
                RunningTaskInfo info=live();
                if (info==null) return;
                if (moving!=null) {
                    if (waiting!=null || !idleDisplay() || windows.size()!=0 || moving.task!=leash) return;
                    boolean split=TitleDrop.side(p.zone);
                    if (split && (p.split==null || !p.split.matches(CaptionSplit.fromBar(decor,info)))) return;
                    if (!shell.postDelayed(resetPull,900)) return;
                    waiting=moving;
                    moving=null;
                    if (split) {
                        splitPosition=TitleDrop.first(p.zone) ? 0 : 1;
                        if (!CaptionSplit.selectAt(decor,info,splitPosition,waiting.visibleRect())) releasePull();
                    } else toWindow(info,target,false);
                    return;
                }
                if (exit!=null) exit.run();
                exit=new TargetFade(id);
                exit.start(outgoing,.35f,decor);
                outgoing=null;
                toWindow(info,target,false);
            } catch (Throwable failure) { hide(); ShellEntry.report(failure); }
            finally {
                if (moving!=null) moving.release(area);
                PullTarget.dispose(outgoing);
            }
        }

        private void centeredWindow(RunningTaskInfo info,boolean mini) {
            int w=DockCrop.taskWidth(area.width(),d),h=DockCrop.taskHeight(area.height(),d);
            int x=(area.width()-w)/2,y=(area.height()-h)/2;
            toWindow(info,new Rect(x,y,x+w,y+h),mini);
        }

        private void toWindow(RunningTaskInfo info,Rect target,boolean mini) {
            Object wct=newInstance(findClass("android.window.WindowContainerTransaction",null));
            callMethod(wct,"setBounds",token,target);
            callMethod(wct,"setWindowingMode",token,5);
            Object transition=callMethod(getObjectField(decor,"mTransitions"),"startTransition",6,wct,null);
            BarPose.Drop drop=waiting==null ? null : new BarPose.Drop(ctx.getDisplay().getRotation(),
                    area.width(),area.height(),target.left,target.top,target.width(),target.height());
            launches.sent(id,getIntField(info,"userId"),token,transition,mini,SystemClock.elapsedRealtime(),drop);
        }

        void toggle(int width,int bar,long tapped) {
            try {
                if (menu!=null) {
                    boolean closing=menu.closing();
                    hide();
                    if (!closing) return;
                }
                if (hideDots || (tapped>=0 && tapped==dismissed)) return;
                RunningTaskInfo info=live();
                if (info==null || area.left!=0 || area.top!=0 || width!=area.width()) return;
                CaptionPlan p=CaptionPlan.fromBar(width,area.height(),d,bar,CaptionSplit.fromMenu(decor,organizer,info));
                if (p==null) return;
                // Task info can carry the new bounds before Display has
                // advanced. Bind the rotation at actual menu presentation.
                menuRotation=ctx.getDisplay().getRotation();
                menu=new CaptionMenu(ctx,this,d,p);
                menu.show(leash,p,1);
            } catch (Throwable failure) { hide(); ShellEntry.report(failure); }
        }
        void hide() {
            releasePull();
            if (exit!=null) { exit.run(); exit=null; }
            CaptionMenu old=menu;
            menu=null;
            if (old!=null) old.release();
        }
        @Override public void releaseCaptionHost(SurfaceControlViewHost host) {
            shell.post(()->{
                try { host.release(); } catch (Throwable failure) { ShellEntry.report(failure); }
            });
        }
        @Override public void dismissCaption(CaptionMenu panel,long down) {
            if (menu==panel) { dismissed=down; hide(); }
        }
        @Override public void choose(CaptionMenu panel,CaptionPlan.Choice choice) {
            if (panel!=menu) return;
            hide();
            try {
                RunningTaskInfo info=live();
                if (info==null || ctx.getDisplay().getRotation()!=menuRotation) return;
                if (choice==CaptionPlan.Choice.FIRST || choice==CaptionPlan.Choice.LAST) {
                    CaptionSplit.selectMenu(decor,organizer,info,panel.split,choice==CaptionPlan.Choice.FIRST);
                    return;
                }
                if (choice!=CaptionPlan.Choice.SMALL && choice!=CaptionPlan.Choice.MINI) return;
                centeredWindow(info,choice==CaptionPlan.Choice.MINI);
            } catch (Throwable failure) { ShellEntry.report(failure); }
        }
    }
}
