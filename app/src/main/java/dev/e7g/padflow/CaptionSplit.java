package dev.e7g.padflow;

import android.app.Activity;
import android.app.ActivityManager.RunningTaskInfo;
import android.os.Bundle;
import java.util.Set;
import de.robv.android.xposed.XC_MethodHook;
import static de.robv.android.xposed.XposedHelpers.*;

/** Adapt clover's own split selection and paired task transition. No new IPC endpoint. */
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
