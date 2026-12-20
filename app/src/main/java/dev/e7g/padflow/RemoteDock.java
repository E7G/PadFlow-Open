package dev.e7g.padflow;

import android.animation.Animator;
import android.animation.AnimatorSet;
import android.animation.ValueAnimator;
import android.app.ActivityManager.RunningTaskInfo;
import android.content.Context;
import android.graphics.PointF;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.os.Looper;
import android.os.SystemClock;
import android.os.UserHandle;
import android.util.DisplayMetrics;
import android.view.SurfaceControl;
import de.robv.android.xposed.XC_MethodHook;
import java.lang.ref.WeakReference;
import static de.robv.android.xposed.XposedHelpers.*;

/** clover sends TO_FRONT freeform launches to Trebuchet, not necessarily to
 * EnterDesktopTaskAnimator. Adapt only the new animator's geometry and easing. No
 * extra surface transaction. Continue a submitted card's spring on the host animator. */
final class RemoteDock {
    private static final String HELPER="com.android.launcher3.desktop.DesktopAppLaunchAnimatorHelper";
    private static final String ANIM="com.android.wm.shell.shared.animation.WindowAnimator";
    private static volatile DockLaunch pending;
    private static boolean installed;
    private static long generation;
    // The bound chip and its observer own the preview, not this process-wide hook.
    private static WeakReference<CardBridge> preview=new WeakReference<>(null);
    private static float submitted;

    private static float stopPreview() {
        CardBridge active=preview.get();
        return active!=null ? active.stop() : submitted;
    }

    private static float consume() {
        float phase=stopPreview();
        pending=null; submitted=0; generation++;
        return phase;
    }
    static void clear() { consume(); }

    static boolean idle() {
        return installed && pending==null && preview.get()==null;
    }

    static void preview(DockLaunch a,OverviewEntry.Chip chip,CardOrigin source,CardBridge early) {
        if (!current(a) || !a.fromCard) return;
        if (early!=null && early.adopt(a)) {
            preview=new WeakReference<>(early);
            return;
        }
        if (early!=null) early.stop();
        preview=new WeakReference<>(CardBridge.begin(chip,a,source,null));
    }

    static void detach(CardBridge owner,float phase) {
        if (preview.get()==owner) { preview.clear(); submitted=phase; }
    }
    static long generation() { return generation; }

    static boolean current(DockLaunch a) { return a!=null && a==pending; }

    static DockLaunch arm(int task,int side,int sw,int sh,float d,int x,int y,int w,int h,
                          int rotation,CardOrigin source) {
        stopPreview();
        submitted=0;
        pending=installed ? DockLaunch.plan(task,side,sw,sh,d,x,y,w,h,rotation,
                SystemClock.elapsedRealtime(),source) : null;
        return pending;
    }

    static void install(ClassLoader loader) {
        Class<?> helper=findClass(HELPER,loader);
        Class<?> anim=findClass(ANIM,loader);
        Class<?> def=findClass(ANIM+"$BoundsAnimationParams",loader);
        Class<?> change=findClass("android.window.TransitionInfo$Change",loader);
        Object unminimize=getStaticObjectField(findClass(
                "com.android.launcher3.desktop.DesktopAppLaunchTransition$AppLaunchType",loader),"UNMINIMIZE");
        RemoteDock scope=new RemoteDock();
        SideRelay side=new SideRelay();
        try { side.install(loader); }
        catch (Throwable failure) { ShellEntry.report(failure); }
        findAndHookMethod(anim,"createBoundsAnimator",DisplayMetrics.class,def,change,
                SurfaceControl.Transaction.class,new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (Looper.myLooper()!=Looper.getMainLooper() || scope.change!=p.args[2] || scope.pose==null) return;
                try {
                    DockLaunch a=scope.pose;
                    Object old=p.args[1];
                    // The original parameters are a shared constant. Never mutate them.
                    Object copy=newInstance(def,callMethod(old,"getDurationMs"),0f,0f,a.fromScale,a.toScale,
                            callMethod(old,"getInterpolator"),callMethod(old,"getAnimBounds"));
                    p.setObjectExtra("pfDock",a);
                    p.args[1]=copy;
                } catch (Throwable e) { ShellEntry.report(e); }
            }
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (scope.change!=p.args[2] || p.hasThrowable() ||
                        !(p.getObjectExtra("pfDock") instanceof DockLaunch a) ||
                        !(p.getResult() instanceof ValueAnimator animator)) return;
                try {
                    animator.setObjectValues(new PointF(a.fromX,a.fromY),new PointF(a.toX,a.toY));
                    scope.bounds=animator;
                    if (a.tap!=null) {
                        SideTap tap=a.tap;
                        animator.setDuration(tap.remaining(SystemClock.uptimeMillis()));
                        animator.setInterpolator(u->u>=1 ? 1 : tap.progress(
                                android.view.animation.AnimationUtils.currentAnimationTimeMillis()));
                    } else if (a.fromCard) {
                        if (animator.getDuration()==300) {
                            float phase=scope.phase;
                            if (phase>0) animator.setDuration(CardFlight.remaining(phase));
                            CardOrigin.Tail tail=CardFlight.tail(phase);
                            animator.setInterpolator(tail::at);
                        }
                    }
                    if (a.expanding) OverviewEntry.stage(536870912,"remote expansion");
                    else OverviewEntry.stage(134217728,a.fromCard ? "remote card corner" : "remote corner");
                } catch (Throwable e) { ShellEntry.report(e); }
            }
        });
        findAndHookMethod(helper,"createLaunchAnimator",change,SurfaceControl.Transaction.class,
                "kotlin.jvm.functions.Function1",boolean.class,new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (Looper.myLooper()!=Looper.getMainLooper() || (pending==null && !side.waiting()) || scope.change!=null ||
                        (boolean)p.args[3]) return;
                try {
                    Object item=p.args[0];
                    if (getObjectField(p.thisObject,"launchType")!=unminimize ||
                            !(callMethod(item,"getTaskInfo") instanceof RunningTaskInfo info)) return;
                    if (side.waiting()) {
                        DockLaunch landed=side.take((Context)getObjectField(p.thisObject,"context"),item,info);
                        if (landed!=null) {
                            scope.pose=landed;
                            scope.change=item;
                            return;
                        }
                    }
                    if (pending==null || pending.task!=info.taskId) return;
                    DockLaunch a=pending;
                    if (!ShellEntry.eligible(info) || (boolean)callMethod(info,"hasParentTask") ||
                            getIntField(info,"userId")!=(int)callStaticMethod(UserHandle.class,"myUserId") ||
                            (int)callMethod(item,"getMode")!=3 || (int)callMethod(item,"getEndDisplayId")!=0) {
                        clear(); return;
                    }
                    Context ctx=(Context)getObjectField(p.thisObject,"context");
                    Rect r=(Rect)callMethod(item,"getEndAbsBounds");
                    int rotation=ctx.getSystemService(DisplayManager.class).getDisplay(0).getRotation();
                    if (!a.matches(info.taskId,rotation,r.left,r.top,
                            r.width(),r.height(),SystemClock.elapsedRealtime())) { clear(); return; }
                    CardBridge bridge=preview.get();
                    float start=bridge==null ? submitted : bridge.handoff();
                    pending=null; submitted=0; generation++;
                    scope.transfer=bridge;
                    scope.pose=a;
                    scope.phase=start;
                    scope.change=item;
                } catch (Throwable e) { ShellEntry.report(e); }
            }
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (Looper.myLooper()==Looper.getMainLooper() && scope.change==p.args[0]) {
                    try {
                        if (!p.hasThrowable() && p.getResult() instanceof AnimatorSet set) {
                            scope.trimStationaryBounds(set);
                            if (scope.transfer!=null && scope.bounds!=null &&
                                    set.getChildAnimations().contains(scope.bounds)) {
                                scope.transfer.follow(scope.bounds);
                                scope.transfer=null;
                            }
                        }
                    } catch (Throwable e) { ShellEntry.report(e); }
                    finally {
                        if (scope.transfer!=null) scope.transfer.stop();
                        scope.transfer=null;
                        scope.change=null;
                        scope.bounds=null;
                        scope.pose=null;
                        scope.phase=0;
                    }
                }
            }
        });
        installed=true;
    }

    private void trimStationaryBounds(AnimatorSet set) {
        if (pose==null || bounds==null || pose.fromCard || pose.expanding ||
                set.isStarted() || set.getStartDelay()!=0 || set.getDuration()!=-1) return;
        java.util.List<Animator> pair=set.getChildAnimations();
        if (pair.size()!=2 || pair.get(0)!=bounds || pair.get(1)==bounds ||
                !(pair.get(1) instanceof ValueAnimator alpha) ||
                bounds.isStarted() || alpha.isStarted() || bounds.getStartDelay()!=0 ||
                alpha.getStartDelay()!=0 || bounds.getRepeatCount()!=0 || alpha.getRepeatCount()!=0) return;
        long original=bounds.getDuration();
        long fade=alpha.getDuration();
        long duration=pose.boundsDuration(original,fade);
        if (duration!=original) bounds.setDuration(duration);
        if (pose.pairedPull) {
            long adjusted=pose.fadeDuration(original,fade,ValueAnimator.getDurationScale());
            if (adjusted!=fade) alpha.setDuration(adjusted);
        }
    }

    private ValueAnimator bounds;
    private CardBridge transfer;
    private Object change;
    private DockLaunch pose;
    private float phase;
}
