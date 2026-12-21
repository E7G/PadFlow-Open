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
    private boolean railLoaded;
    private int railGeneration;
    FullCaption(BarLaunch launches,ShellBubbleEdge exclusions,EdgeSlots slots,SparseArray<TaskWindow> windows,
                SideBridge arrivals) {
        this.launches=launches; this.exclusions=exclusions;
        this.slots=slots; this.windows=windows;
        this.arrivals=arrivals;
        slots.railChanged=()->{ if (backing!=null) backing.scheduleEdge(0); };
    }

    void install(ClassLoader loader) {
        try { arrivals.install(loader); }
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
        try { installTint(loader); }
        catch (Throwable failure) { ShellEntry.report(failure); }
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

    private XC_MethodHook watch(boolean removed) {
        return new XC_MethodHook(){
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (Looper.myLooper()==null) return;
                if (!removed && !p.hasThrowable()) arrivals.observeQueue(false);
                RunningTaskInfo info=(RunningTaskInfo)p.args[0];
                try {
                    if (removed || p.hasThrowable() || !available(info)) {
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

    private void anchor(Session next) {
        Session old=backing;
        backing=next;
        if (old!=null) {
            old.shell.removeCallbacks(old.showEdge);
            old.dropEdge();
        }
        if (next!=null) next.scheduleEdge(240);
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
            press.cancel();
            setPressed(false);
            Session s=current;
            if (s!=null) s.shell.post(s::hide);
        }
        void refresh() {
            press.cancel();
            setPressed(false);
            setVisibility(current==null ? GONE : VISIBLE);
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
            CaptionDots.draw(c,ink,x,y,d,light,true,isPressed() || isHovered(),true);
        }
        @Override protected void drawableStateChanged() {
            super.drawableStateChanged();
            invalidate();
        }
        @Override public boolean onTouchEvent(MotionEvent e) {
            int a=e.getActionMasked();
            if (a==MotionEvent.ACTION_DOWN) {
                if (current==null || !fits() ||
                        !GripPointer.primary(e.isFromSource(InputDevice.SOURCE_MOUSE),e.getButtonState()))
                    return false;
                press.begin(current,e.getEventTime(),e.getX(),e.getY());
                setPressed(true);
            } else if (e.getPointerCount()!=1 || a==MotionEvent.ACTION_CANCEL ||
                    !press.accepts(current,e.getEventTime(),e.getX(),e.getY(),slop)) {
                press.cancel();
                setPressed(false);
            } else if (a==MotionEvent.ACTION_UP) {
                press.cancel();
                setPressed(false);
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
        boolean queued;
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
                    (boolean)callMethod(getObjectField(decor,"mLockTaskChangeListener"),"isTaskLocked")) return null;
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
        private void store(Intent request) {
            request.setClassName(PICKER,PICKER+".Picker$RailStore");
            ctx.sendBroadcast(request,null,android.app.BroadcastOptions.makeBasic()
                    .setShareIdentityEnabled(true).toBundle());
        }

        private void restoreEdge() {
            railLoaded=true;
            try {
                int uid=ctx.getPackageManager().getPackageUid(PICKER,0);
                int revision=railGeneration;
                Messenger callback=new Messenger(new Handler(shell.getLooper(),m->{
                    // A user's drag wins over a delayed cold-start reply.
                    if (m.sendingUid==uid && revision==railGeneration && SideRail.valid(m.arg1)) {
                        railGeneration++;
                        if (slots.rail.position()!=m.arg1) {
                            slots.rail.restore(m.arg1);
                            if (backing!=null) backing.scheduleEdge(0);
                        }
                    }
                    return true;
                }));
                store(new Intent(SideRail.STORE).putExtra("reply",callback));
            } catch (Exception failure) { ShellEntry.report(failure); }
        }

        private void placeEdge(boolean left,int center) {
            if (edge==null || railSource()==null || !slots.placeRail(area.width(),area.height(),
                    ctx.getDisplay().getRotation(),left,center)) return;
            railGeneration++;
            edge.move(area.width(),slots.rail.top);
            store(new Intent(SideRail.STORE).putExtra(SideRail.STORE,slots.rail.position()));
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
                if (railSource()==null) {
                    // The old focus may disappear before Picker reports its
                    // own. Never retain the view on an invalid backing task.
                    if (edge!=null && current==null && railBacking()!=null) parkEdge();
                    else dropEdge();
                    return;
                }
                if (slots.rail.parked()) {
                    if (edge==null || !edge.reusable()) dropEdge();
                    else shell.removeCallbacks(expireEdge);
                }
                if (!railLoaded) restoreEdge();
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
                if (edge==null || slots.rail.top<0 || !edge.isShown()) return;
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
                    (boolean)callMethod(getObjectField(decor,"mLockTaskChangeListener"),"isTaskLocked")) return null;
            RunningTaskInfo info=(RunningTaskInfo)callMethod(organizer,"getRunningTaskInfo",id);
            return available(info) && getBooleanField(info,"isFocused") && matches(info) ? info : null;
        }
        void toggle(int width,int bar,long tapped) {
            try {
                if (menu!=null) { hide(); return; }
                if (tapped>=0 && tapped==dismissed) return;
                RunningTaskInfo info=live();
                if (info==null || area.left!=0 || area.top!=0 || width!=area.width()) return;
                CaptionPlan p=CaptionPlan.fromBar(width,area.height(),d,bar,CaptionSplit.fromBar(decor,info));
                if (p==null) return;
                // Task info can carry the new bounds before Display has
                // advanced. Bind the rotation at actual menu presentation.
                menuRotation=ctx.getDisplay().getRotation();
                menu=new CaptionMenu(ctx,this,d,p);
                menu.show(leash,p,1);
            } catch (Throwable failure) { hide(); ShellEntry.report(failure); }
        }
        void hide() {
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
                    if (panel.split!=null && panel.split.matches(CaptionSplit.fromBar(decor,info)))
                        CaptionSplit.launch(decor,info,panel.split,choice==CaptionPlan.Choice.FIRST);
                    return;
                }
                if (choice!=CaptionPlan.Choice.SMALL && choice!=CaptionPlan.Choice.MINI) return;
                int w=DockCrop.taskWidth(area.width(),d),h=DockCrop.taskHeight(area.height(),d);
                int x=(area.width()-w)/2,y=(area.height()-h)/2;
                Object wct=newInstance(findClass("android.window.WindowContainerTransaction",null));
                callMethod(wct,"setBounds",token,new Rect(x,y,x+w,y+h));
                callMethod(wct,"setWindowingMode",token,5);
                Object transition=callMethod(getObjectField(decor,"mTransitions"),"startTransition",6,wct,null);
                launches.sent(id,getIntField(info,"userId"),token,transition,
                        choice==CaptionPlan.Choice.MINI,SystemClock.elapsedRealtime());
            } catch (Throwable failure) { ShellEntry.report(failure); }
        }
    }
}
