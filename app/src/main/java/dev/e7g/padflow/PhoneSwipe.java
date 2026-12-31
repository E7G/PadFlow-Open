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

    private record Request(Object handler,Activity owner,int task,int rotation,long serial,long at) {}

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
                p.args[0]=(Runnable)()->{
                    done.run();
                    long until=SystemClock.uptimeMillis()+((r.rotation&1)==0 ? 180 : 340);
                    r.owner.getWindow().getDecorView().post(()->open(r,until));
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
                        (target!=home && !"RECENTS".equals(target.name()) &&
                                !"NEW_TASK".equals(target.name()))) return;
                try {
                    if (task(r.handler)!=r.task) return;
                    pending=r;
                    p.setResult(home);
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
        int id=task(handler);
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
        Request r=new Request(handler,owner,id,inputRotation,serial,SystemClock.uptimeMillis());
        if (decor.postDelayed(()->{ if (pending==r) pending=null; },1300)) pending=r;
    }

    private static int task(Object handler) {
        if (!getBooleanField(handler,"mGestureStarted") || getBooleanField(handler,"mCanceled") ||
                getObjectField(handler,"mRecentsAnimationController")==null) return -1;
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
                !getBooleanField(top,"supportsMultiWindow") ||
                (int)callMethod(top,"getWindowingMode")!=1 || (int)callMethod(top,"getActivityType")!=1) return -1;
        int id=getIntField(top,"taskId");
        return id==(int)callMethod(running,"getTaskId") ? id : -1;
    }

    private boolean valid(Request r,int limit) {
        return serial==r.serial && SystemClock.uptimeMillis()-r.at<=limit &&
                !r.owner.isFinishing() && !r.owner.isDestroyed() && r.owner.getDisplay()!=null &&
                r.owner.getDisplay().getDisplayId()==0 &&
                HostProfile.returnRotation(r.rotation,r.owner.getDisplay().getRotation());
    }

    private void open(Request r,long until) {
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
            if (!a.hasWindowFocus()) {
                a.getWindow().getDecorView().postOnAnimation(()->open(r,until));
                return;
            }
            if (ShellEntry.taskLocked(a,null) || a.getSystemService(KeyguardManager.class).isKeyguardLocked())
                return;
            serial++;
            Rect area=a.getWindowManager().getMaximumWindowMetrics().getBounds();
            float d=a.getResources().getDisplayMetrics().density;
            int w=DockCrop.taskWidth(area.width(),d),h=DockCrop.taskHeight(area.height(),d);
            int left=area.centerX()-w/2,top=area.centerY()-h/2;
            ActivityOptions options=ActivityOptions.makeBasic().setLaunchDisplayId(0)
                    .setLaunchBounds(new Rect(left,top,left+w,top+h));
            callMethod(options,"setLaunchWindowingMode",5);
            boolean sent=(boolean)callMethod(callStaticMethod(wrapper,"getInstance"),
                    "startActivityFromRecents",new Class<?>[]{int.class,ActivityOptions.class},r.task,options);
            android.util.Log.d("PadFlowSwipe","phone launch="+sent);
        } catch (Throwable unavailable) { ShellEntry.report(unavailable); }
    }
}
