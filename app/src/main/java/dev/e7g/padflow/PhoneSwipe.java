package dev.e7g.padflow;

import android.app.Activity;
import android.app.ActivityOptions;
import android.app.KeyguardManager;
import android.graphics.PointF;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.ViewGroup;
import android.widget.TextView;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import static de.robv.android.xposed.XposedHelpers.*;

/** Android 15 Launcher3 only. Observe the launcher's own app-to-home gesture.
 * No second input consumer, task scan or replacement recents animation. */
final class PhoneSwipe {
    private static final String QS="com.android.quickstep.";
    private Class<?> launcher,wrapper;
    private Object home;
    private ViewGroup root;
    private TextView badge;
    private long down=-1,serial;
    private int pointer=-1,inputRotation;
    private float x,y;
    private Request pending;

    private record Request(Object handler,Activity owner,int task,int rotation,long serial,long at,
                           int springMs,boolean early) {}

    void install(ClassLoader loader) {
        launcher=findClass(QS+"LauncherSwipeHandlerV2",loader);
        wrapper=findClass("com.android.systemui.shared.system.ActivityManagerWrapper",loader);
        home=getStaticObjectField(findClass(QS+"GestureState$GestureEndTarget",loader),"HOME");
        findMethodExact(wrapper,"startActivityFromRecents",int.class,ActivityOptions.class);
        Class<?> consumer=findClass(QS+"inputconsumers.OtherActivityInputConsumer",loader);
        findAndHookMethod(launcher,"finishRecentsControllerToHome",Runnable.class,new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                Request r=pending;
                if (r==null || r.handler!=p.thisObject || !(p.args[0] instanceof Runnable done)) return;
                pending=null;
                if (!valid(r,1200)) return;
                if (r.early) {
                    try {
                        // We observed a real UP before the animation was
                        // bound. Only accept the exact closing fullscreen.
                        if (!verified(r)) return;
                        android.util.Log.d("PadFlowSwipe","early Home verified");
                    } catch (Throwable unavailable) { ShellEntry.report(unavailable); return; }
                }
                p.args[0]=(Runnable)()->{
                    done.run();
                    long until=SystemClock.uptimeMillis()+((r.rotation&1)==0 ? 180 : 340);
                    r.owner.getWindow().getDecorView().post(()->open(r,until,0));
                };
            }
        });
        findAndHookMethod(QS+"AbsSwipeUpHandler",loader,"calculateEndTarget",PointF.class,
                float.class,boolean.class,boolean.class,new XC_MethodHook(){
            @Override protected void afterHookedMethod(MethodHookParam p) {
                Request r=pending;
                if (r==null || r.handler!=p.thisObject) return;
                pending=null;
                if (p.hasThrowable() || Boolean.TRUE.equals(p.args[3]) || !valid(r,340) ||
                        !(p.getResult() instanceof Enum<?> target) ||
                        !HostProfile.phoneTarget(r.early,target.name())) return;
                try {
                    if (task(r.handler,false,r.early)!=r.task) return;
                    pending=r;
                    if (!r.early) p.setResult(home);
                } catch (Throwable unavailable) { ShellEntry.report(unavailable); }
            }
        });
        findAndHookMethod(consumer,"onConsumerAboutToBeSwitched",new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p) { reset(); }
        });
        findAndHookMethod(consumer,"onMotionEvent",MotionEvent.class,new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                try { track(p.thisObject,(MotionEvent)p.args[0]); }
                catch (Throwable unavailable) { reset(); ShellEntry.report(unavailable); }
            }
        });
        XposedBridge.log("PadFlow: phone swipe ready");
        try { installSpringFinish(loader); }
        catch (Throwable unsupported) { ShellEntry.report(unsupported); }
    }

    // On chiron HOME uses RectFSpringAnim, not the duration-based AnimatorSet.
    // Use the launcher's normal END path; never synthesize controller callbacks
    // or cancel a gesture, another parallel animation, a handoff or PiP.
    private void installSpringFinish(ClassLoader loader) {
        Class<?> base=findClass(QS+"AbsSwipeUpHandler",loader);
        var finish=findMethodExact(base,"endRunningWindowAnim",boolean.class);
        findAndHookMethod(base,"animateToProgressInternal",float.class,float.class,long.class,
                android.view.animation.Interpolator.class,findClass(QS+"GestureState$GestureEndTarget",loader),
                PointF.class,new XC_MethodHook(){
            @Override protected void afterHookedMethod(MethodHookParam p) {
                Request r=pending;
                if (p.hasThrowable() || r==null || r.handler!=p.thisObject || p.args[4]!=home ||
                        r.springMs<0 || !valid(r,600)) return;
                try {
                    Object[] animations=(Object[])getObjectField(r.handler,"mRunningWindowAnim");
                    Object controller=getObjectField(r.handler,"mRecentsAnimationController");
                    if (animations==null || animations.length!=1 || animations[0]==null || controller==null ||
                            !springOwned(r)) return;
                    Object anim=animations[0];
                    Object parallel=getObjectField(r.handler,"mParallelRunningAnim");
                    r.owner.getWindow().getDecorView().postOnAnimationDelayed(()->{
                        try {
                            if (!springOwned(r) || animations[0]!=anim ||
                                    getObjectField(r.handler,"mRunningWindowAnim")!=animations ||
                                    getObjectField(r.handler,"mParallelRunningAnim")!=parallel ||
                                    getObjectField(r.handler,"mRecentsAnimationController")!=controller ||
                                    !verified(r)) return;
                            finish.invoke(r.handler,false);
                        } catch (Throwable unavailable) { ShellEntry.report(unavailable); }
                    },r.springMs);
                } catch (Throwable unavailable) { ShellEntry.report(unavailable); }
            }
        });
    }

    private boolean springOwned(Request r) {
        return pending==r && valid(r,900) && !getBooleanField(r.handler,"mCanceled") &&
                !getBooleanField(r.handler,"mIsSwipingPipToHome") &&
                !getBooleanField(r.handler,"mHandOffAnimationToHome") &&
                callMethod(getObjectField(r.handler,"mGestureState"),"getEndTarget")==home;
    }

    private void reset() {
        down=-1;
        serial++;
        pending=null;
        hide();
    }

    private void hide() {
        if (badge!=null) root.getOverlay().remove(badge);
        badge=null;
        root=null;
    }

    private void track(Object consumer,MotionEvent e) {
        int action=e.getActionMasked();
        if (action==MotionEvent.ACTION_DOWN) {
            reset();
            if (!e.isFromSource(InputDevice.SOURCE_TOUCHSCREEN) || e.getPointerCount()!=1) return;
            inputRotation=(int)callMethod(getObjectField(consumer,"mRotationTouchHelper"),
                    "getCurrentActiveRotation");
            if (inputRotation<0 || inputRotation>3) return;
            down=e.getDownTime();
            pointer=e.getPointerId(0);
            x=e.getX(); y=e.getY();
            return;
        }
        if (down<0) return;
        if (e.getDownTime()!=down || e.getPointerCount()!=1 || e.getPointerId(0)!=pointer ||
                (action!=MotionEvent.ACTION_MOVE && action!=MotionEvent.ACTION_UP)) {
            reset();
            return;
        }
        boolean release=action==MotionEvent.ACTION_UP;
        long duration=e.getEventTime()-down;
        if (release) { down=-1; hide(); }
        float dx=e.getX()-x,up=y-e.getY();
        if (up<100 || Math.abs(dx)<60 || duration>650) { hide(); return; }
        Object handler=getObjectField(consumer,"mInteractionHandler");
        if (!launcher.isInstance(handler) || !(getObjectField(handler,"mContainer") instanceof Activity owner) ||
                owner.isDestroyed() || !(owner.getWindow().getDecorView() instanceof ViewGroup decor)) {
            hide();
            return;
        }
        float d=decor.getResources().getDisplayMetrics().density;
        // Quickstep retains portrait decor while handling a landscape app.
        int shortSide=Math.min(decor.getWidth(),decor.getHeight());
        int longSide=Math.max(decor.getWidth(),decor.getHeight());
        boolean wide=(inputRotation&1)!=0;
        if (!HostProfile.diagonal(x,(wide ? shortSide : longSide)-y,dx,up,
                wide ? longSide : shortSide,d,duration) ||
                !getBooleanField(consumer,"mPassedPilferInputSlop") ||
                !getBooleanField(consumer,"mPassedWindowMoveSlop") ||
                !getBooleanField(consumer,"mPassedSlopOnThisGesture")) {
            hide();
            return;
        }
        if (!release && badge!=null && root==decor) return;
        boolean early=release && getObjectField(handler,"mRecentsAnimationController")==null;
        int id=task(handler,release,early);
        if (id<0 || owner.getDisplay()==null || owner.getDisplay().getDisplayId()!=0) return;
        if (!release) {
            hide();
            root=decor;
            badge=new TextView(owner);
            badge.setText("\u677e\u624b\u5c0f\u7a97");
            badge.setTextColor(0xffffffff);
            badge.setTextSize(15);
            int pad=Math.round(16*d);
            badge.setPadding(pad,pad/2,pad,pad/2);
            GradientDrawable shape=new GradientDrawable();
            shape.setCornerRadius(28*d);
            shape.setColor(0xe62963dc);
            badge.setBackground(shape);
            badge.measure(0,0);
            int left=(decor.getWidth()-badge.getMeasuredWidth())/2,top=Math.round(60*d);
            badge.layout(left,top,left+badge.getMeasuredWidth(),top+badge.getMeasuredHeight());
            decor.getOverlay().add(badge);
            return;
        }
        Request r=new Request(handler,owner,id,inputRotation,serial,SystemClock.uptimeMillis(),
                HostProfile.homeSpringMs(duration),early);
        if (decor.postDelayed(()->{ if (pending==r) pending=null; },1300)) pending=r;
    }

    private static boolean verified(Request r) {
        return task(r.handler,false,false)==r.task && (!r.early || closingFullscreen(r.handler,r.task));
    }

    private static int task(Object handler,boolean release,boolean early) {
        if (!getBooleanField(handler,"mGestureStarted") || getBooleanField(handler,"mCanceled") ||
                (!early && getObjectField(handler,"mRecentsAnimationController")==null)) return -1;
        Object view=getObjectField(handler,"mRecentsView");
        // LauncherRecentsView does not inherit both private RecentsView helpers.
        // Match the two predicates in the Android 15 implementation directly.
        if (view==null || getFloatField(view,"mTaskModalness")>0) return -1;
        Object split=getObjectField(view,"mSplitSelectStateController");
        if (split==null || (boolean)callMethod(split,"isSplitSelectActive")) return -1;
        Object state=getObjectField(handler,"mGestureState");
        if ((boolean)callMethod(state,"isHandlingAtomicEvent")) return -1;
        Object running=callMethod(state,"getRunningTask");
        if (running==null) return -1;
        Object top=getObjectField(running,"mTopTask");
        if (top==null || getIntField(top,"displayId")!=0 || getIntField(top,"userId")!=0 ||
                !android.os.Process.myUserHandle().equals(android.os.UserHandle.getUserHandleForUid(0)) ||
                !getBooleanField(top,"supportsMultiWindow") || (int)callMethod(top,"getActivityType")!=1) return -1;
        int id=getIntField(top,"taskId");
        if (id<0 || id!=(int)callMethod(running,"getTaskId")) return -1;
        int mode=(int)callMethod(top,"getWindowingMode");
        if (mode==1) return id;
        // CachedTaskInfo is not a mode-change receipt. After maximizing a
        // freeform, only the same task's closing animation can supersede it.
        if (mode!=5 || early) return -1;
        boolean match=closingFullscreen(handler,id);
        if (release) android.util.Log.d("PadFlowSwipe","cached freeform, closing fullscreen="+match);
        return match ? id : -1;
    }

    private static boolean closingFullscreen(Object handler,int id) {
        Object targets=getObjectField(handler,"mRecentsAnimationTargets");
        Object target=targets==null ? null : callMethod(targets,"findTask",id);
        Object live=target==null ? null : getObjectField(target,"taskInfo");
        return live!=null && getIntField(target,"mode")==1 &&
                getIntField(live,"taskId")==id && getIntField(live,"displayId")==0 &&
                getIntField(live,"userId")==0 && getBooleanField(live,"supportsMultiWindow") &&
                (int)callMethod(live,"getWindowingMode")==1 && (int)callMethod(live,"getActivityType")==1 &&
                !(boolean)callMethod(live,"hasParentTask");
    }

    private boolean valid(Request r,int limit) {
        return serial==r.serial && SystemClock.uptimeMillis()-r.at<=limit &&
                !r.owner.isFinishing() && !r.owner.isDestroyed() && r.owner.getDisplay()!=null &&
                r.owner.getDisplay().getDisplayId()==0 &&
                HostProfile.returnRotation(r.rotation,r.owner.getDisplay().getRotation());
    }

    // A raised freeform can retain window focus indefinitely over a fully
    // resumed Home. Require the actual visible Home and a different raised
    // root, not just a completed gesture or a launcher animation callback.
    private static Rect peerAboveHome(Activity a,int task) {
        Object state=callMethod(a,"getStateManager");
        Object normal=getStaticObjectField(findClass("com.android.launcher3.LauncherState",
                a.getClassLoader()),"NORMAL");
        if (callMethod(state,"getState")!=normal || callMethod(state,"getCurrentStableState")!=normal ||
                (boolean)callMethod(state,"isInTransition") || !(boolean)callMethod(a,"isResumed")) return null;
        Object atm=callStaticMethod(findClass("android.app.ActivityTaskManager",null),"getService");
        Object peer=callMethod(atm,"getFocusedRootTaskInfo");
        if (peer==null || getIntField(peer,"taskId")==task || getIntField(peer,"displayId")!=0 ||
                getIntField(peer,"userId")!=0 || (int)callMethod(peer,"getActivityType")!=1 ||
                (int)callMethod(peer,"getWindowingMode")!=5 || !getBooleanField(peer,"isVisible")) return null;
        Object cfg=getObjectField(getObjectField(peer,"configuration"),"windowConfiguration");
        if (!(boolean)callMethod(cfg,"isAlwaysOnTop")) return null;
        Object desktop=callMethod(atm,"getRootTaskInfoOnDisplay",0,2,0);
        if (desktop==null || getIntField(desktop,"displayId")!=0 || getIntField(desktop,"userId")!=0 ||
                !getBooleanField(desktop,"isVisible") ||
                !a.getComponentName().equals(getObjectField(desktop,"topActivity"))) return null;
        return (Rect)callMethod(cfg,"getBounds");
    }

    private void open(Request r,long until,int frame) {
        try {
            Activity a=r.owner;
            if (!valid(r,1300) || SystemClock.uptimeMillis()>until ||
                    getBooleanField(r.handler,"mCanceled") ||
                    callMethod(getObjectField(r.handler,"mGestureState"),"getEndTarget")!=home) {
                android.util.Log.d("PadFlowSwipe","expired or interrupted");
                return;
            }
            // The controller can finish before InputDispatcher transfers focus.
            // Yield frames only while this exact Home transition is current.
            Rect peer=null;
            if (!a.hasWindowFocus() && (frame==2 || frame==6)) peer=peerAboveHome(a,r.task);
            if (!a.hasWindowFocus() && peer==null) {
                a.getWindow().getDecorView().postOnAnimation(()->open(r,until,frame+1));
                return;
            }
            if (!valid(r,1300) || SystemClock.uptimeMillis()>until ||
                    ShellEntry.taskLocked(a,null) || a.getSystemService(KeyguardManager.class).isKeyguardLocked())
                return;
            serial++;
            Rect area=a.getWindowManager().getMaximumWindowMetrics().getBounds();
            float d=a.getResources().getDisplayMetrics().density;
            int w=DockCrop.taskWidth(area.width(),d),h=DockCrop.taskHeight(area.height(),d);
            int left=area.centerX()-w/2,top=area.centerY()-h/2;
            if (peer!=null) {
                // Leave the earlier title reachable even with equal launch sizes.
                top=area.top+HostProfile.cascade(area.height(),h,peer.top-area.top,peer.bottom-area.top,d);
            }
            Rect target=new Rect(left,top,left+w,top+h);
            ActivityOptions options=ActivityOptions.makeBasic().setLaunchDisplayId(0).setLaunchBounds(target);
            callMethod(options,"setLaunchWindowingMode",5);
            Object manager=callStaticMethod(wrapper,"getInstance");
            // A raised peer can own focus over the resumed, stable Home.
            // Only the returning task moves in that case; Shell still rejects
            // any transition that also contains a change for the peer.
            long issued=peer!=null || a.hasWindowFocus() ? PhoneReturn.offer(a,r.task,target) : 0;
            boolean sent=false;
            try {
                sent=(boolean)callMethod(manager,"startActivityFromRecents",
                        new Class<?>[]{int.class,ActivityOptions.class},r.task,options);
            } finally {
                if (!sent && issued!=0) PhoneReturn.cancel(a,issued);
            }
            android.util.Log.d("PadFlowSwipe","phone launch="+sent+" peer="+(peer!=null));
        } catch (Throwable unavailable) { ShellEntry.report(unavailable); }
    }
}
