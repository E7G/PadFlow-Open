package dev.e7g.padflow;

import android.app.Activity;
import android.app.ActivityManager.RunningTaskInfo;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Bundle;
import java.util.Set;
import de.robv.android.xposed.XC_MethodHook;
import static de.robv.android.xposed.XposedHelpers.*;

/** Native split selection; paired/replacement transitions are clover only. */
final class CaptionSplit {
    // Quickstep skips its listener when desktop mode and app handles are both off.
    // Use its own controller and lifecycle; don't force desktop mode on the display.
    static void install(ClassLoader loader) {
        findAndHookMethod("com.android.launcher3.uioverrides.QuickstepLauncher",loader,"setupViews",
                new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (p.hasThrowable() || !(p.thisObject instanceof Activity home)) return;
                try {
                    if (home.getDisplay()==null || home.getDisplay().getDisplayId()!=0) return;
                    Object state=getObjectField(home,"mSplitSelectStateController");
                    if (state!=null && getObjectField(state,"mSplitFromDesktopController")==null)
                        callMethod(state,"initSplitFromDesktopController",home);
                } catch (Throwable unavailable) { ShellEntry.report(unavailable); }
            }
        });
        if ("clover".equals(android.os.Build.DEVICE)) {
            try { installPortraitStage(loader); }
            catch (Throwable unsupported) { ShellEntry.report(unsupported); }
        }
    }

    // DesktopSplitRecentsAnimation alone owns mTempRect. Correct its target
    // before Quickstep constructs the staging animation, without changing
    // stage assignment, drawer position, or the system divider.
    private static void installPortraitStage(ClassLoader loader) {
        String staging="com.android.quickstep.split.SplitSelectStateController"+
                "$SplitFromDesktopController$DesktopSplitRecentsAnimation";
        findAndHookMethod(staging,loader,"setUpStagingTaskView","com.android.launcher3.anim.PendingAnimation",
                new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                try {
                    Object stage=p.thisObject;
                    if (getIntField(stage,"mSplitPosition")!=1) return;
                    Object owner=getObjectField(stage,"this$1");
                    if (!(getObjectField(owner,"mLauncher") instanceof Activity home) ||
                            home.isDestroyed() || home.getDisplay()==null || home.getDisplay().getDisplayId()!=0 ||
                            !(getObjectField(owner,"mTaskInfo") instanceof RunningTaskInfo task) ||
                            getIntField(task,"displayId")!=0 || (int)callMethod(task,"getWindowingMode")!=1 ||
                            (boolean)callMethod(task,"hasParentTask")) return;
                    Rect src=(Rect)callMethod(getObjectField(getObjectField(task,"configuration"),"windowConfiguration"),"getBounds");
                    Rect display=home.getWindowManager().getCurrentWindowMetrics().getBounds();
                    if (src.left!=0 || src.top!=0 || !display.equals(src)) return;
                    RectF from=(RectF)getObjectField(stage,"mTaskBounds");
                    Rect dst=(Rect)getObjectField(stage,"mTempRect");
                    if (!BarPolicy.mirrorBottom(display.width(),display.height(),
                            home.getResources().getDisplayMetrics().density,from.left,from.top,
                            from.width(),from.height(),dst.left,dst.top,dst.right,dst.bottom)) return;
                    dst.offsetTo(dst.left,display.height()-dst.bottom);
                    android.util.Log.d("PadFlowBar","bottom stage");
                } catch (Throwable unsupported) { ShellEntry.report(unsupported); }
            }
        });
    }

    // Android 15 CaptionWindowDecorViewModel.setSplitScreenController is a
    // no-op. Follow the real Shell instance, scoped to its task organizer.
    private static volatile java.lang.ref.WeakReference<Object> phoneSplit=
            new java.lang.ref.WeakReference<>(null);

    static void installPhoneShell(ClassLoader loader) {
        Class<?> type=findClass("com.android.wm.shell.splitscreen.SplitScreenController",loader);
        findMethodExact(type,"requestEnterSplitSelect",int.class,RunningTaskInfo.class,
                Rect.class,findClass("android.window.WindowContainerTransaction",null));
        findAndHookMethod(type,"onInit",new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (!p.hasThrowable()) phoneSplit=new java.lang.ref.WeakReference<>(p.thisObject);
            }
        });
    }

    // Only the fullscreen three-dot menu calls this. The side picker and
    // drag targets require different Shell contracts on Android 15.
    static SplitTarget fromMenu(Object decor,Object organizer,RunningTaskInfo source) {
        if (!ShellEntry.phone()) return fromBar(decor,source);
        try {
            return phoneTarget(phoneSplit.get(),organizer,source);
        } catch (Throwable missing) { ShellEntry.report(missing); return null; }
    }

    private static SplitTarget phoneTarget(Object split,Object organizer,RunningTaskInfo source) {
        // FullCaption.live() already verified visibility, fullscreen, user,
        // task identity, resizeability, focus and the unlocked display.
        if (split==null || organizer==null || getObjectField(split,"mTaskOrganizer")!=organizer ||
                getIntField(source,"userId")!=0 || source.baseActivity==null ||
                getObjectField(source,"realActivity")==null) return null;
        Object stage=getObjectField(split,"mStageCoordinator");
        if (stage==null || getObjectField(stage,"mSplitLayout")==null ||
                !(getObjectField(stage,"mSelectListeners") instanceof Set<?> listeners)) return null;
        return SplitTarget.phone(source.taskId,getObjectField(source,"token"),
                (boolean)callMethod(split,"isLeftRightSplit"),listeners.size(),
                (boolean)callMethod(split,"isSplitScreenVisible"),
                (boolean)callMethod(split,"isTaskInSplitScreen",source.taskId),
                getBooleanField(source,"isFocused"));
    }

    static void selectMenu(Object decor,Object organizer,RunningTaskInfo source,SplitTarget target,boolean first) {
        if (target==null) return;
        if (!ShellEntry.phone()) {
            if (target.matches(fromBar(decor,source))) launch(decor,source,target,first);
            return;
        }
        Object split=phoneSplit.get();
        if (!target.matches(phoneTarget(split,organizer,source))) return;
        Object config=getObjectField(getObjectField(source,"configuration"),"windowConfiguration");
        Rect origin=new Rect((Rect)callMethod(config,"getBounds"));
        if (origin.isEmpty()) return;
        // A15 applies this transaction when the chooser OPENS, not on pairing.
        // A fullscreen task needs no desktop exit. Leave its mode alone:
        // Back resets the chooser, but does not undo a staging mode change.
        Object wct=newInstance(findClass("android.window.WindowContainerTransaction",null));
        callMethod(split,"requestEnterSplitSelect",first ? 0 : 1,source,origin,wct);
    }

    private static boolean supported(RunningTaskInfo info) {
        return getBooleanField(info,"supportsMultiWindow") && getBooleanField(info,"isResizeable");
    }

    private static RunningTaskInfo child(Object split,int position) {
        RunningTaskInfo info=(RunningTaskInfo)callMethod(split,"getTaskInfo",position);
        if (info==null || getIntField(info,"displayId")!=0 || !getBooleanField(info,"isVisible") ||
                (int)callMethod(info,"getWindowingMode")!=6 || (int)callMethod(info,"getActivityType")!=1 ||
                !(boolean)callMethod(info,"hasParentTask") ||
                (int)callMethod(split,"getSplitPosition",info.taskId)!=position) return null;
        return info;
    }

    private static boolean replacingAllowed(Object stage) {
        if (getBooleanField(stage,"mIsDropEnteringSplitVisible") ||
                getBooleanField(stage,"mIsDropEnteringSplitInvisible")) return false;
        Object transitions=getObjectField(stage,"mSplitTransitions");
        return getObjectField(transitions,"mPendingEnter")==null &&
                getObjectField(transitions,"mPendingDismiss")==null &&
                getObjectField(transitions,"mPendingResize")==null &&
                getObjectField(transitions,"mAnimatingTransition")==null;
    }

    static SplitTarget preview(Object decor,Object organizer,RunningTaskInfo source) {
        if (ShellEntry.phone()) return null;
        try {
            if (!supported(source) || (boolean)callMethod(source,"hasParentTask")) return null;
            Object controller=getObjectField(decor,"mDesktopTasksController");
            Object split=getObjectField(controller,"splitScreenController");
            if (split==null || (boolean)callMethod(split,"isTaskInSplitScreen$1",source.taskId) ||
                    (boolean)callMethod(getObjectField(controller,"dragToDesktopTransitionHandler"),
                            "getInProgress$1")) return null;
            Object stage=getObjectField(split,"mStageCoordinator");
            if (getObjectField(stage,"mSplitLayout")==null) return null;
            int user=getIntField(source,"userId");
            boolean horizontal=(boolean)callMethod(split,"isLeftRightSplit");
            if ((boolean)callMethod(split,"isSplitScreenVisible")) {
                if (!replacingAllowed(stage)) return null;
                RunningTaskInfo a=child(split,0),b=child(split,1);
                if (a==null || b==null) return null;
                return SplitTarget.replace(source.taskId,user,horizontal,
                        a.taskId,getIntField(a,"userId"),getObjectField(a,"token"),
                        b.taskId,getIntField(b,"userId"),getObjectField(b,"token"));
            }
            SplitTarget.Roots roots=new SplitTarget.Roots(user,source.taskId,
                    horizontal,getObjectField(stage,"mRootTaskToken"));
            for (Object item:(Iterable<?>)callMethod(organizer,"getRunningTasks",0)) {
                if (!(item instanceof RunningTaskInfo task) || !getBooleanField(task,"isVisible")
                        || task.taskId==source.taskId || (int)callMethod(task,"getWindowingMode")!=1
                        || (boolean)callMethod(task,"hasParentTask")) continue;
                roots.offer(task.taskId,getIntField(task,"userId"),getObjectField(task,"token"),
                        (int)callMethod(task,"getActivityType"),supported(task));
            }
            return roots.resolve(getObjectField(stage,"mSelectListeners") instanceof Set<?> listeners
                    && !listeners.isEmpty());
        } catch (Throwable unavailable) { ShellEntry.report(unavailable); return null; }
    }

    static SplitTarget fromBar(Object decor,RunningTaskInfo source) {
        if (ShellEntry.phone()) return null;
        try {
            Object ctrl=getObjectField(decor,"mDesktopTasksController");
            Object split=getObjectField(ctrl,"splitScreenController");
            if (split==null || (boolean)callMethod(split,"isSplitScreenVisible") ||
                    (boolean)callMethod(split,"isTaskInSplitScreen$1",source.taskId) ||
                    (boolean)callMethod(getObjectField(ctrl,"dragToDesktopTransitionHandler"),
                            "getInProgress$1")) return null;
            Object stage=getObjectField(split,"mStageCoordinator");
            if (getObjectField(stage,"mSplitLayout")==null || !replacingAllowed(stage) ||
                    !(getObjectField(stage,"mSelectListeners") instanceof Set<?> listeners) ||
                    listeners.isEmpty()) return null;
            return SplitTarget.fullscreen(source.taskId,getObjectField(source,"token"),
                    (boolean)callMethod(split,"isLeftRightSplit"));
        } catch (Throwable unavailable) { ShellEntry.report(unavailable); return null; }
    }

    static boolean launchable(Context ctx,PendingIntent action,String source) {
        if (!(callMethod(action,"getIntent") instanceof Intent intent) || intent.getComponent()==null ||
                source.equals(intent.getComponent().getPackageName()) ||
                action.getCreatorPackage().equals(intent.getComponent().getPackageName()) ||
                !Intent.makeMainActivity(intent.getComponent()).filterEquals(intent) ||
                intent.getSelector()!=null || intent.getClipData()!=null || intent.getExtras()!=null ||
                (intent.getFlags() & ~Intent.FLAG_ACTIVITY_NEW_TASK)!=0) return false;
        Intent query=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                .setPackage(intent.getComponent().getPackageName());
        for (var result:ctx.getPackageManager().queryIntentActivities(query,0)) {
            ActivityInfo a=result.activityInfo;
            if (a!=null && a.enabled && a.exported && a.permission==null &&
                    a.packageName.equals(intent.getComponent().getPackageName()) &&
                    a.name.equals(intent.getComponent().getClassName()))
                return (boolean)callStaticMethod(ActivityInfo.class,"isResizeableMode",getIntField(a,"resizeMode"));
        }
        return false;
    }

    static void fromSide(Object decor,RunningTaskInfo source,PendingIntent action,int position) {
        Object ctrl=getObjectField(decor,"mDesktopTasksController");
        Object split=getObjectField(ctrl,"splitScreenController");
        // The fullscreen task has regained focus. Shell can reuse a matching
        // recent task or send the picker's immutable launch in the split WCT.
        callMethod(split,"startIntent",action,getIntField(source,"userId"),null,position,new Bundle(),null);
    }

    // clover's requestSplit reads the task's fullscreen configuration.
    // During a live pull that is NOT the launcher's visual start rect.
    // Preserve the controller's density policy and send an independent
    // selection rect; do not edit the task, or intercept other split calls.
    static boolean selectAt(Object decor,RunningTaskInfo source,int position,Rect origin) {
        if (origin.isEmpty() || position<0 || position>1) return false;
        Object ctrl=getObjectField(decor,"mDesktopTasksController");
        Object split=getObjectField(ctrl,"splitScreenController");
        Object wct=newInstance(findClass("android.window.WindowContainerTransaction",null));
        if (getBooleanField(getObjectField(ctrl,"desktopConfig"),"useDesktopOverrideDensity")) {
            Context ctx=(Context)getObjectField(ctrl,"context");
            callMethod(wct,"setDensityDpi",getObjectField(source,"token"),
                    ctx.getResources().getDisplayMetrics().densityDpi);
        }
        boolean accepted=(boolean)callMethod(split,"requestEnterSplitSelect",source,position,origin,true,wct);
        if (accepted) android.util.Log.d("PadFlowBar","split origin");
        return accepted;
    }

    static void launch(Object decor,RunningTaskInfo source,SplitTarget target,boolean first) {
        Object controller=getObjectField(decor,"mDesktopTasksController");
        if (target.route==SplitTarget.Route.SELECT) {
            // requestSplit converts true to position 0 (left/top).
            callMethod(controller,"requestSplit",source,first);
        } else if (target.route==SplitTarget.Route.REPLACE) {
            Object split=getObjectField(controller,"splitScreenController");
            Object stage=getObjectField(split,"mStageCoordinator");
            if (!replacingAllowed(stage)) return;
            // On clover a default startTask$1 requests a new 50:50 snap.
            // Its visible-drop branch samples the live divider and chooses
            // whether the incoming pane requires a resize. Both reads occur
            // synchronously on the Shell thread before startEnterTransition.
            // Scope the hint to this call, including exceptions and rejection.
            setBooleanField(stage,"mIsDropEnteringSplitVisible",true);
            try {
                callMethod(split,"startTask$1",source.taskId,first ? 0 : 1,new Bundle(),null);
            } finally {
                setBooleanField(stage,"mIsDropEnteringSplitVisible",false);
            }
        } else {
            Object split=getObjectField(controller,"splitScreenController");
            Object stage=getObjectField(split,"mStageCoordinator");
            Object layout=getObjectField(stage,"mSplitLayout");
            Object algorithm=getObjectField(layout,"mDividerSnapAlgorithm");
            int middle=getIntField(getObjectField(algorithm,"mMiddleTarget"),"snapPosition");
            // Shell clears both tasks' previous windowing modes and bounds in the
            // same transaction that places them into the two stages.
            callMethod(stage,"startTasks",source.taskId,new Bundle(),target.task,new Bundle(),
                    first ? 0 : 1,middle,null,null);
        }
    }

    private CaptionSplit() {}
}
