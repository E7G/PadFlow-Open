package dev.e7g.padflow;

import android.app.ActivityManager.RunningTaskInfo;
import android.app.AndroidAppHelper;
import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.SparseArray;
import android.view.SurfaceControl;
import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.callbacks.XC_LoadPackage.LoadPackageParam;
import static de.robv.android.xposed.XposedHelpers.*;

/** Observe Shell's freeform lifecycle without replacing its organizer or its callbacks. */
public final class ShellEntry implements IXposedHookLoadPackage {
    private final SparseArray<TaskWindow> windows=new SparseArray<>();
    private final CompactLayers layers=new CompactLayers(windows);
    private final EdgeSlots slots=new EdgeSlots();
    private final MiniTap.Group miniTaps=new MiniTap.Group();
    private final ShellIme ime=new ShellIme(slots,this::displayChanged);
    private final ShellBubbleEdge bubbleEdge=new ShellBubbleEdge();
    private final CornerRelay relay=new CornerRelay();
    private final BarLaunch bars=new BarLaunch();
    private FullCaption caption;
    private final ShellHandoff handoff=new ShellHandoff(windows,relay.ticket,slots);
    private final FullscreenBridge exitAnimation=new FullscreenBridge();
    private final CloseBridge closeAnimation=new CloseBridge();
    private static final String UI="com.android.systemui";
    private static final String HOME="com.android.launcher3";
    private static final String LISTENER="com.android.wm.shell.freeform.FreeformTaskListener";

    static boolean phone() { return HostProfile.phone(); }

    // Stock caption maximize requests fullscreen (or inherits the fullscreen
    // display mode). Keep Shell's own bounds, transition and callbacks.
    private void phoneMaximize(ClassLoader loader) {
        findAndHookMethod("com.android.wm.shell.freeform.FreeformTaskTransitionHandler",loader,
                "startWindowingModeTransition",int.class,"android.window.WindowContainerTransaction",
                new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if ((int)p.args[0]!=1 || p.args[1]==null) return;
                try {
                    if (!((java.util.List<?>)callMethod(p.args[1],"getHierarchyOps")).isEmpty()) return;
                    java.util.Map<?,?> changes=(java.util.Map<?,?>)callMethod(p.args[1],"getChanges");
                    if (changes.size()!=1) return;
                    var entry=changes.entrySet().iterator().next();
                    int target=(int)callMethod(entry.getValue(),"getWindowingMode");
                    for (int i=0;i<windows.size();i++)
                        if (windows.valueAt(i).phoneMaximizing(p.thisObject,entry.getKey(),target)) return;
                } catch (Throwable unavailable) { report(unavailable); }
            }
        });
    }

    // Both stock X and PadFlow submit the same single-task REMOVE here.
    // Observe it, never replace or replay the original transition.
    private void phoneClose(ClassLoader loader) {
        findAndHookMethod("com.android.wm.shell.freeform.FreeformTaskTransitionHandler",loader,
                "startRemoveTransition","android.window.WindowContainerTransaction",new XC_MethodHook(){
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (p.hasThrowable() || !(p.getResult() instanceof android.os.IBinder id)) return;
                try {
                    if (windows.size()!=1 || p.args[0]==null ||
                            !((java.util.Map<?,?>)callMethod(p.args[0],"getChanges")).isEmpty()) return;
                    java.util.List<?> ops=(java.util.List<?>)callMethod(p.args[0],"getHierarchyOps");
                    if (ops.size()!=1) return;
                    Object op=ops.get(0);
                    if ((int)callMethod(op,"getType")!=getStaticIntField(op.getClass(),
                            "HIERARCHY_OP_TYPE_REMOVE_TASK")) return;
                    windows.valueAt(0).phoneClosing(p.thisObject,id,callMethod(op,"getContainer"));
                } catch (Throwable unavailable) { report(unavailable); }
            }
        });
    }

    // This Shell's minus only reorders to bottom. That transition aborts
    // on our always-on-top root. Never hook generic View clicks.
    private void phoneMinus(ClassLoader loader) {
        findAndHookMethod("com.android.wm.shell.windowdecor.CaptionWindowDecorViewModel$CaptionTouchEventListener",
                loader,"onClick",android.view.View.class,new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                try {
                    if (!(p.args[0] instanceof android.widget.Button button) ||
                            !(button.getParent() instanceof android.widget.LinearLayout row) ||
                            row.getChildCount()!=5 || row.getChildAt(2)!=button ||
                            !"minimize_window".equals(button.getResources().getResourceEntryName(button.getId())))
                        return;
                    TaskWindow w=windows.get(getIntField(p.thisObject,"mTaskId"));
                    if (w!=null && w.phoneMinus(button,getObjectField(p.thisObject,"mTaskToken")))
                        p.setResult(null);
                } catch (Throwable unavailable) { report(unavailable); }
            }
        });
    }

    // On chiron the caption writes its theme radius into BOTH transactions,
    // one of which may be applied on a later draw. Do not race it with a
    // second transaction. -1 leaves the current task surface curve alone.
    private void phoneCorners(ClassLoader loader) {
        String ns="com.android.wm.shell.windowdecor.";
        Class<?> caption=findClass(ns+"CaptionWindowDecoration",loader);
        Class<?> params=findClass(ns+"WindowDecoration$RelayoutParams",loader);
        java.lang.reflect.Field radius=findField(params,"mCornerRadius");
        if (radius.getType()!=int.class) return;
        findAndHookMethod(ns+"WindowDecoration",loader,"relayout",params,
                SurfaceControl.Transaction.class,SurfaceControl.Transaction.class,
                "android.window.WindowContainerTransaction",android.view.View.class,
                ns+"WindowDecoration$RelayoutResult",new XC_MethodHook(){
            private static final String KEY="dev.e7g.padflow.captionRadius";
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (p.thisObject.getClass()!=caption || p.args[0]==null) return;
                try {
                    int old=radius.getInt(p.args[0]);
                    if (old<=0 || !(getObjectField(p.args[0],"mRunningTaskInfo") instanceof RunningTaskInfo info))
                        return;
                    TaskWindow w=windows.get(info.taskId);
                    if (w==null || !(getObjectField(p.thisObject,"mTaskSurface") instanceof SurfaceControl leash) ||
                            !w.ownsPhoneCurve(info,leash)) return;
                    p.setObjectExtra(KEY,old);
                    radius.setInt(p.args[0],-1);
                } catch (Throwable unavailable) { report(unavailable); }
            }
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (p.thisObject.getClass()!=caption) return;
                try {
                    // RelayoutParams is reused. Restore even on a throwing
                    // relayout, but never undo a newer host assignment.
                    if (p.getObjectExtra(KEY) instanceof Integer old && radius.getInt(p.args[0])==-1)
                        radius.setInt(p.args[0],old);
                } catch (Throwable unavailable) { report(unavailable); }
            }
        });
    }

    // A new caption can populate the finish transaction before the
    // organizer publishes our grips. The observer runs before Shell
    // applies it. Join that transaction only; never retain or apply it.
    private void phoneOpen(ClassLoader loader) {
        findAndHookMethod("com.android.wm.shell.freeform.FreeformTaskTransitionObserver",loader,
                "onTransitionFinished",android.os.IBinder.class,boolean.class,new XC_MethodHook(){
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (p.hasThrowable() || (boolean)p.args[1] || windows.size()==0) return;
                try {
                    Object transitions=getObjectField(p.thisObject,"mTransitions");
                    Object record=((java.util.Map<?,?>)getObjectField(transitions,"mKnownTransitions")).get(p.args[0]);
                    if (record==null || getBooleanField(record,"mAborted") ||
                            getObjectField(record,"mMerged") instanceof java.util.List<?> merged && !merged.isEmpty() ||
                            !(getObjectField(record,"mFinishT") instanceof SurfaceControl.Transaction finish)) return;
                    Object info=getObjectField(record,"mInfo");
                    if (info==null || (int)callMethod(info,"getRootCount")!=1) return;
                    for (Object change:(java.util.List<?>)callMethod(info,"getChanges")) {
                        if (!(callMethod(change,"getTaskInfo") instanceof RunningTaskInfo task)) continue;
                        TaskWindow w=windows.get(task.taskId);
                        if (w!=null) w.finishPhoneOpen(task,change,finish);
                    }
                } catch (Throwable unavailable) { report(unavailable); }
            }
        });
    }

    // Shell derives both the drag receiver and its outside sink from this
    // one geometry. Never edit a live input channel or forward a tap.
    private static void phoneResize(ClassLoader loader) {
        String ns="com.android.wm.shell.windowdecor.";
        Class<?> geometry=findClass(ns+"DragResizeWindowGeometry",loader);
        findAndHookMethod(ns+"DragResizeInputListener",loader,"setGeometry",geometry,int.class,
                new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                try {
                    Object g=p.args[0];
                    if (g==null || getIntField(p.thisObject,"mDisplayId")!=0 ||
                            !(getObjectField(p.thisObject,"mTaskInfo") instanceof RunningTaskInfo task) ||
                            !eligible(task) || getIntField(task,"userId")!=0 ||
                            (boolean)callMethod(task,"hasParentTask")) return;
                    Object disabled=getObjectField(g,"mDisabledEdge");
                    if (!(disabled instanceof Enum<?> edge) || !"NONE".equals(edge.name())) return;
                    int old=getIntField(g,"mResizeHandleEdgeOutset");
                    int size=HostProfile.phoneEdge(old,((android.content.res.Configuration)
                            getObjectField(task,"configuration")).densityDpi);
                    if (old==size) return;
                    p.args[0]=newInstance(geometry,getIntField(g,"mTaskCornerRadius"),
                            getObjectField(g,"mTaskSize"),size,getIntField(g,"mResizeHandleEdgeInset"),
                            getIntField(getObjectField(g,"mFineTaskCorners"),"mCornerSize"),
                            getIntField(getObjectField(g,"mLargeTaskCorners"),"mCornerSize"),disabled);
                } catch (Throwable unsupported) { /* use the untouched Shell geometry */ }
            }
        });
    }

    static void stableBounds(Object layout,android.graphics.Rect out) {
        callMethod(layout,phone() ? "getStableBounds" : "getStableBoundsForDesktopMode",out);
    }

    static boolean taskLocked(Context context,Object decor) {
        if (!phone()) return (boolean)callMethod(getObjectField(decor,"mLockTaskChangeListener"),"isTaskLocked");
        android.app.ActivityManager am=context.getSystemService(android.app.ActivityManager.class);
        return am==null || am.getLockTaskModeState()!=android.app.ActivityManager.LOCK_TASK_MODE_NONE;
    }

    // Android 15 owns the menu, eligibility and launch. Only size the native
    // freeform choice, never the unrelated shortcuts or the swipe handler.
    private static void phoneShortcut(ClassLoader loader) {
        findAndHookMethod("com.android.quickstep.TaskShortcutFactory$FreeformSystemShortcut",loader,
                "makeLaunchOptions","com.android.quickstep.views.RecentsViewContainer",new XC_MethodHook(){
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (p.hasThrowable() || !(p.getResult() instanceof android.app.ActivityOptions options) ||
                        !(p.args[0] instanceof android.app.Activity owner) || owner.isDestroyed() ||
                        owner.getDisplay()==null || owner.getDisplay().getDisplayId()!=0) return;
                android.graphics.Rect area=owner.getWindowManager().getMaximumWindowMetrics().getBounds();
                if (area.isEmpty()) return;
                float density=owner.getResources().getDisplayMetrics().density;
                int w=DockCrop.taskWidth(area.width(),density),h=DockCrop.taskHeight(area.height(),density);
                int x=area.centerX()-w/2,y=area.centerY()-h/2;
                options.setLaunchBounds(new android.graphics.Rect(x,y,x+w,y+h));
            }
        });
        XposedBridge.log("PadFlow: phone shortcut ready");
        // This Launcher3 routes FLOATING to a secondary display while the
        // native FREE_FORM factory is compiled out. Keep the original menu
        // and eligibility; substitute only its single eligible shortcut.
        String factory="com.android.quickstep.TaskShortcutFactory";
        Class<?> shortcuts=findClass(factory,loader);
        Class<?> floating=findClass(factory+"$FloatingSystemShortcut",loader);
        Class<?> nativeItem=findClass(factory+"$FreeformSystemShortcut",loader);
        Class<?> events=findClass("com.android.launcher3.logging.StatsLogManager$LauncherEvent",loader);
        findAndHookMethod(factory+"$6",loader,"getShortcuts",
                "com.android.quickstep.views.RecentsViewContainer","com.android.quickstep.views.TaskContainer",
                new XC_MethodHook(){
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (p.hasThrowable() || !(p.getResult() instanceof java.util.List<?> items) ||
                        items.size()!=1 || !floating.isInstance(items.get(0)) ||
                        !(p.args[0] instanceof android.app.Activity owner) || owner.isDestroyed() ||
                        owner.getDisplay()==null || owner.getDisplay().getDisplayId()!=0) return;
                try {
                    if (p.thisObject!=getStaticObjectField(shortcuts,"FLOATING") ||
                            (boolean)callMethod(getStaticObjectField(shortcuts,"FREE_FORM"),
                                    "isAvailable",owner)) return;
                    Object task=callMethod(p.args[1],"getTask");
                    Object key=getObjectField(task,"key");
                    if (getIntField(key,"id")<0 || getIntField(key,"userId")!=0 ||
                            getIntField(key,"displayId")!=0 || getIntField(key,"windowingMode")!=1 ||
                            !getBooleanField(task,"isDockable") || taskLocked(owner,null)) return;
                    Object old=items.get(0);
                    Object item=newInstance(nativeItem,getIntField(old,"mIconResId"),
                            getIntField(old,"mLabelResId"),owner,p.args[1],
                            getStaticObjectField(events,"LAUNCHER_SYSTEM_SHORTCUT_FREE_FORM_TAP"));
                    p.setResult(java.util.Collections.singletonList(item));
                } catch (Throwable unavailable) { report(unavailable); }
            }
        });
    }

    @Override public void handleLoadPackage(LoadPackageParam p) {
        if (!HostProfile.supported(Build.VERSION.SDK_INT,Build.DEVICE) || !p.packageName.equals(p.processName)) return;
        if (phone() && HOME.equals(p.packageName)) {
            try { new PhoneSwipe().install(p.classLoader); }
            catch (Throwable missing) { report(missing); }
            try { phoneShortcut(p.classLoader); }
            catch (Throwable missing) { report(missing); }
            try { CaptionSplit.install(p.classLoader); }
            catch (Throwable missing) { report(missing); }
            return;
        }
        if (HOME.equals(p.packageName)) {
            try { DockDrop.installHome(p.classLoader); }
            catch (Throwable missing) { report(missing); }
            try { new IconPopup().install(p.classLoader); }
            catch (Throwable missing) { report(missing); }
            try { OverviewEntry.install(p.classLoader); }
            catch (Throwable missing) { report(missing); }
            try { CaptionSplit.install(p.classLoader); }
            catch (Throwable missing) { report(missing); }
            return;
        }
        if (!UI.equals(p.packageName)) return;
        if (phone()) try { phoneResize(p.classLoader); }
        catch (Throwable unavailable) { report(unavailable); }
        if (phone()) try { phoneCorners(p.classLoader); }
        catch (Throwable unavailable) { report(unavailable); }
        if (phone()) try { phoneOpen(p.classLoader); }
        catch (Throwable unavailable) { report(unavailable); }
        if (phone()) try { phoneMinus(p.classLoader); }
        catch (Throwable unavailable) { report(unavailable); }
        if (phone()) try { phoneClose(p.classLoader); }
        catch (Throwable unavailable) { report(unavailable); }
        if (phone()) try { phoneMaximize(p.classLoader); }
        catch (Throwable unavailable) { report(unavailable); }
        if (phone()) try { CaptionSplit.installPhoneShell(p.classLoader); }
        catch (Throwable unavailable) { report(unavailable); }
        slots.driveColumn=chain->TaskWindow.driveColumn(windows,chain);
        if ("clover".equals(Build.DEVICE)) {
            try { installRecentsFocus(p.classLoader); }
            catch (Throwable missing) { report(missing); }
        }
        try { NotificationWindow.install(p.classLoader,handoff); }
        catch (Throwable missing) { report(missing); }
        try {
            caption=new FullCaption(bars,bubbleEdge,slots,windows,handoff.arrivals);
            caption.install(p.classLoader);
        }
        catch (Throwable missing) { report(missing); }
        if (!phone()) try { new DockDrop().installShell(p.classLoader); }
        catch (Throwable missing) { report(missing); }
        try {
            Class<?> listener=findClass(LISTENER,p.classLoader);
            // Install the cleanup hook first. A partial install must never create an orphan.
            findAndHookMethod(listener,"onTaskVanished",RunningTaskInfo.class,new XC_MethodHook(){
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    RunningTaskInfo info=(RunningTaskInfo)p.args[0];
                    TaskWindow w=windows.get(info.taskId);
                    if (w!=null) {
                        if (stack!=null) stack.close();
                        windows.remove(info.taskId);
                        w.close(info);
                    }
                }
            });
            findAndHookMethod(listener,"onTaskInfoChanged",RunningTaskInfo.class,new XC_MethodHook(){
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    if (p.hasThrowable()) return;
                    RunningTaskInfo info=(RunningTaskInfo)p.args[0];
                    TaskWindow w=windows.get(info.taskId);
                    if (w==null) return;
                    try {
                        if (!w.update(info,handoff.arrivals,null)) drop(info.taskId);
                        else if (slots.openFocus.waiting()) resumePlacement();
                    } catch (Throwable failure) {
                        drop(info.taskId); report(failure);
                    }
                }
            });
            findAndHookMethod(listener,"onTaskAppeared",RunningTaskInfo.class,SurfaceControl.class,
                new XC_MethodHook(){
                    @Override protected void afterHookedMethod(MethodHookParam p) {
                        if (p.hasThrowable() || Looper.myLooper()==null) return;
                        handoff.bindThread();
                        slots.openFocus.cancel();
                        ime.bindThread();
                        RunningTaskInfo info=(RunningTaskInfo)p.args[0];
                        final int id=info.taskId;
                        drop(id);
                        try {
                            SurfaceControl leash=(SurfaceControl)p.args[1];
                            if (!leash.isValid() || !eligible(info)) return;
                            Object decor=getObjectField(p.thisObject,"mWindowDecorationViewModel");
                            if (phone() && (decor==null || !decor.getClass().getName().equals(
                                    "com.android.wm.shell.windowdecor.CaptionWindowDecorViewModel"))) return;
                            if (!phone()) handoff.reopen.bind(decor);
                            Object displays=getObjectField(decor,"mDisplayController");
                            Context ctx=(Context)callMethod(displays,"getDisplayContext",0);
                            Object organizer=getObjectField(p.thisObject,"mShellTaskOrganizer");
                            if (ctx==null || organizer==null) return;
                            if (caption!=null) caption.observePicker(info,ctx);
                            exitAnimation.cancel(id);
                            closeAnimation.cancel(id);
                            FIRST.appeared();
                            liftPhase(10);
                            TaskWindow w=new TaskWindow(ctx,organizer,decor,displays,leash,slots,miniTaps,
                                    bubbleEdge,caption,exitAnimation,closeAnimation,layers,windows,()->drop(id));
                            liftPhase(20);
                            if (stack!=null) stack.close();
                            windows.put(id,w);
                            w.fromBar(bars.take(id,getIntField(info,"userId"),getObjectField(info,"token"),
                                    android.os.SystemClock.elapsedRealtime()));
                            if (!w.update(info,handoff.arrivals,relay.ticket)) drop(id);
                            else {
                                w.acceptHint(relay.ticket);
                                if (caption!=null) caption.coverNewWindow(w);
                            }
                        } catch (Throwable failure) {
                            drop(id); report(failure);
                        }
                    }
                });
            XposedBridge.log("PadFlow: native task listener ready");
            try { bubbleEdge.install(p.classLoader); }
            catch (Throwable missing) { report(missing); }
            slots.keyboardChanged=this::keyboardChanged;
            try { ime.install(p.classLoader); }
            catch (Throwable missing) { report(missing); }
            // The phone reports rotation through DisplayImeController too,
            // but has no matching desktop transition / corner relay hooks.
            if (phone()) return;
            try { installLiveRotation(p.classLoader); }
            catch (Throwable missing) { report(missing); }
            findAndHookMethod("com.android.wm.shell.sysui.ShellInit",p.classLoader,"init",new XC_MethodHook(){
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    if (p.hasThrowable()) return;
                    Looper owner=Looper.myLooper();
                    Handler queue="clover".equals(Build.DEVICE) && owner!=null &&
                            "wmshell.main".equals(owner.getThread().getName()) ? Handler.createAsync(owner) : null;
                    new Handler(Looper.getMainLooper()).post(()->{
                        try { relay.install(AndroidAppHelper.currentApplication(),queue,ShellEntry.this::overview); }
                        catch (Throwable failure) { report(failure); }
                    });
                }
            });
            exitAnimation.install(p.classLoader);
            closeAnimation.install(p.classLoader,handoff);
            handoff.install(p.classLoader);
        } catch (Throwable missing) { report(missing); }
    }

    static boolean eligible(RunningTaskInfo info) {
        return info.taskId>=0 && getIntField(info,"displayId")==0
                && (boolean)callMethod(info,"isFreeform")
                && (int)callMethod(info,"getActivityType")==1;
    }

    private void resumePlacement() {
        try {
            for (int i=0;i<windows.size();i++) {
                TaskWindow front=windows.valueAt(i);
                if (!front.awaitingFocus()) continue;
                front.focusUpdated(windows);
                return;
            }
            slots.openFocus.cancel();
        } catch (Throwable failure) {
            slots.openFocus.cancel();
            report(failure);
        }
    }

    private SurfaceControl.Transaction keyboardFrame;

    private void keyboardChanged() {
        slots.openFocus.cancel();
        // The Shell callback runs immediately before it applies the IME
        // position. A fresh Choreographer callback here would be one tick
        // late. Only append idle geometry; Shell owns the IME and its commit.
        try {
            if (keyboardFrame==null) keyboardFrame=new SurfaceControl.Transaction();
            boolean changed=false;
            for (int i=windows.size()-1;i>=0;i--)
                changed|=windows.valueAt(i).keyboardChanged(keyboardFrame);
            if (caption!=null) changed|=caption.keyboardFrame(keyboardFrame);
            if (changed) ime.submit(keyboardFrame);
        } catch (Throwable failure) {
            report(failure);
            if (keyboardFrame!=null) keyboardFrame.close();
            keyboardFrame=null;
            for (int i=windows.size()-1;i>=0;i--) windows.valueAt(i).keyboardRepair();
            slots.refreshRail();
        }
    }

    // Append to the display change only AFTER all native listeners. This is
    // still before WM consumes the transaction. Never apply it ourselves.
    private void installLiveRotation(ClassLoader loader) {
        findAndHookMethod("com.android.wm.shell.common.DisplayChangeController",loader,
                "dispatchOnDisplayChange",int.class,int.class,int.class,
                "android.window.DisplayAreaInfo","android.window.WindowContainerTransaction",
                new XC_MethodHook(){
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (p.hasThrowable() || (int)p.args[0]!=0 || !handoff.available()) return;
                int from=(int)p.args[1],to=(int)p.args[2];
                if (from<0 || from>3 || to<0 || to>3 || ((from^to)&1)==0) return;
                try {
                    Object displays=getObjectField(p.thisObject,"mDisplayController");
                    Object wct=p.args[4];
                    if (wct==null || !((java.util.List<?>)callMethod(wct,"getHierarchyOps")).isEmpty()) return;
                    for (int i=0;i<windows.size();i++) {
                        if (windows.valueAt(i).rotateWithDisplay(displays,from,to,wct,windows)) break;
                    }
                } catch (Throwable failure) { report(failure); }
            }
        });
    }

    // clover API 37: the enabled input-consumer branch only calls focusTopTask.
    // With a raised freeform this would focus the wrong root and abort Quickstep.
    // Never intercept global focus APIs or the sibling willFinishToHome branch.
    private void installRecentsFocus(ClassLoader loader) {
        Class<?> action=findClass("com.android.wm.shell.recents.RecentsTransitionHandler"+
                "$RecentsController$$ExternalSyntheticLambda1",loader);
        findField(action,"$r8$classId");
        findField(action,"f$1");
        findField(findField(action,"f$0").getType(),"mFinishCB");
        findAndHookMethod(action,"run",new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (!handoff.available()) return;
                try {
                    Object work=p.thisObject;
                    if (getIntField(work,"$r8$classId")!=0 || !getBooleanField(work,"f$1")) return;
                    Object ctrl=getObjectField(work,"f$0");
                    if (getObjectField(ctrl,"mFinishCB")==null) return;
                    Object info=getObjectField(ctrl,"mInfo");
                    if (info==null || (int)callMethod(info,"getRootCount")!=1 ||
                            (int)callMethod(callMethod(info,"getRoot",0),"getDisplayId")!=0) return;
                    int user=(int)callStaticMethod(android.os.UserHandle.class,"myUserId");
                    boolean raised=false;
                    for (int i=0;i<windows.size();i++) {
                        if (windows.valueAt(i).aboveRecents(user)) { raised=true; break; }
                    }
                    if (!raised) return;
                    // The HOME root can still be between focus callbacks.
                    // Use the actual single TO_FRONT change rather than an
                    // unrelated binder snapshot of the topmost floating task.
                    boolean home=false;
                    for (Object change:(java.util.List<?>)callMethod(info,"getChanges")) {
                        RunningTaskInfo task=(RunningTaskInfo)callMethod(change,"getTaskInfo");
                        if (task==null) continue;
                        int mode=(int)callMethod(change,"getMode");
                        if (mode==2 || mode==4) continue;
                        if (home || !OverviewGate.recentsFront(mode,getObjectField(task,"token"),
                                callMethod(change,"getContainer"),getIntField(task,"userId"),user,
                                getIntField(task,"displayId"),getIntField(task,"topActivityType"))) return;
                        home=true;
                    }
                    if (!home) return;
                    Object transition=getObjectField(ctrl,"mFinishCB");
                    relay.offerSwitch(id->{
                        if (!handoff.available() || getObjectField(ctrl,"mFinishCB")!=transition ||
                                getObjectField(ctrl,"mInfo")!=info) return false;
                        TaskWindow w=windows.get(id);
                        return w!=null && w.beforeFullscreen(user);
                    });
                    try { offerPreview(ctrl,info,transition,user); }
                    catch (RuntimeException | LinkageError ignored) { /* optional order only */ }
                    android.util.Log.d("PadFlowLift","preserve recents front");
                    p.setResult(null);
                } catch (Throwable unsupported) { report(unsupported); }
            }
        });
    }

    private PreviewStack stack;

    // The transition root sits below an always-on-top window. Raising a
    // sibling inside that root cannot solve the occlusion. Only borrow
    // the existing closing animation leash; never move either real task.
    private void offerPreview(Object ctrl,Object info,Object finish,int user) {
        slots.revokeAdvance();
        if (stack!=null) stack.close();
        if (windows.size()==0 || Looper.myLooper()==null) return;
        java.util.List<?> changes=(java.util.List<?>)callMethod(info,"getChanges");
        Object match=null;
        int task=-1,rank=-1;
        for (int i=0;i<changes.size();i++) {
            Object c=changes.get(i);
            RunningTaskInfo t=(RunningTaskInfo)callMethod(c,"getTaskInfo");
            if (t==null || (int)callMethod(c,"getMode")==3) continue;
            if (match!=null || !getObjectField(t,"token").equals(callMethod(c,"getContainer")) ||
                    (int)callMethod(c,"getStartRotation")!=(int)callMethod(c,"getEndRotation")) return;
            rank=OverviewGate.previewRank(changes.size(),i,(int)callMethod(c,"getMode"),
                    getIntField(t,"topActivityType"),(int)callMethod(t,"getWindowingMode"),
                    getIntField(t,"userId"),user,getIntField(t,"displayId"),(boolean)callMethod(t,"hasParentTask"));
            if (rank<0 || t.taskId<0 || windows.get(t.taskId)!=null) return;
            task=t.taskId;
            match=c;
        }
        if (match==null) return;
        Object source=callMethod(match,"getLeash");
        Object map=getObjectField(ctrl,"mLeashMap");
        Object candidate=((java.util.Map<?,?>)map).get(source);
        if (!(candidate instanceof SurfaceControl leash) || !leash.isValid() ||
                (boolean)callMethod(leash,"isSameSurface",source)) return;
        int layer=(int)callMethod(leash,"getLayerId");
        if (layer<=0) return;
        PreviewStack next=new PreviewStack(task,layer,user,rank,leash,callMethod(match,"getContainer"),
                ()->getObjectField(ctrl,"mFinishCB")==finish && getObjectField(ctrl,"mInfo")==info &&
                        getObjectField(ctrl,"mLeashMap")==map && ((java.util.Map<?,?>)map).get(source)==leash);
        if (!next.shell.postDelayed(next,1800)) return;
        stack=next;
        relay.stack(next);
        // All mutations to windows invalidate this lease on the same Shell queue.
        // The common single-window path still performs no extra binder reads.
        if (windows.size()==1) next.anchor=windows.valueAt(0);
        else if (!CompactLayers.preview(next.shell,next::resolve)) next.close();
    }

    private final class PreviewStack implements CornerRelay.Stack,Runnable {
        final Handler shell=Handler.createAsync(Looper.myLooper());
        final OverviewGate.PreviewOrder order=new OverviewGate.PreviewOrder();
        final long start=android.os.SystemClock.elapsedRealtimeNanos();
        final int task,layer,user,rank;
        final SurfaceControl leash;
        final Object token;
        TaskWindow anchor;
        android.os.ResultReceiver pending;
        final java.util.function.BooleanSupplier current;
        boolean applied;

        PreviewStack(int task,int layer,int user,int rank,SurfaceControl leash,Object token,
                     java.util.function.BooleanSupplier current) {
            this.task=task; this.layer=layer; this.user=user; this.rank=rank;
            this.leash=leash; this.token=token; this.current=current;
        }
        @Override public void run() { close(); }

        private EdgeSlots.Advance early;
        @Override public void target(int id,int target,long issued,int side) {
            if (stack==this && !applied && id==task && layer==target &&
                    Looper.myLooper()==shell.getLooper() &&
                    order.target(start,issued,android.os.SystemClock.elapsedRealtimeNanos())) advance(true,side);
        }

        @Override public void change(int id,int target,long issued,boolean show,int landedSide,
                                     android.os.ResultReceiver reply) {
            long now=android.os.SystemClock.elapsedRealtimeNanos();
            if (stack!=this || Looper.myLooper()!=shell.getLooper() || id!=task || layer!=target ||
                    !order.change(start,issued,now,show)) return;
            if (!show) {
                pending=null;
                if (applied) reset();
                else if (DockLaunch.isCorner(landedSide) && now-issued<=64_000_000L && now-start<=1_500_000_000L)
                    advance(false,landedSide);
                if (early!=null) { slots.expireRoom(early); early=null; }
                return;
            }
            pending=reply;
            if (anchor!=null) lift();
        }

        private boolean bound(EdgeSlots.Advance hint,int delay) {
            EdgeSlots owner=slots;
            return shell.postDelayed(()->owner.expireRoom(hint),delay);
        }

        private void advance(boolean target,int side) {
            if (anchor==null || !leash.isValid() || !current.getAsBoolean() ||
                    !android.animation.ValueAnimator.areAnimatorsEnabled()) return;
            if (!target && early!=null) {
                EdgeSlots.Advance settled=slots.settleRoom(early,side,android.os.SystemClock.elapsedRealtime());
                if (settled!=null) {
                    if (!bound(settled,RecentLanding.Stage.TTL)) slots.expireRoom(settled);
                    else liftPhase(43);
                    return;
                }
            }
            RecentLanding.Stage stage=anchor.previewColumn(user,side);
            if (stage==null) return;
            EdgeSlots.Advance hint=new EdgeSlots.Advance(task,token,stage);
            if (!bound(hint,target ? EdgeSlots.Advance.HOLD : RecentLanding.Stage.TTL)) return;
            boolean outgoing=caption!=null && caption.closingEdge(task,token);
            if (target) {
                if (slots.predictRoom(hint,System.nanoTime(),outgoing)) {
                    early=hint;
                    liftPhase(42);
                }
            } else if (slots.advanceRoom(hint,System.nanoTime(),outgoing)) liftPhase(29);
        }

        void resolve(CompactLayers.Root[] roots) {
            if (stack!=this) return;
            try {
                CompactLayers.Root top=CompactLayers.Root.top(roots,user);
                TaskWindow w=top==null ? null : windows.get(top.id());
                if (w==null || !w.matchesRoot(top)) { close(); return; }
                anchor=w;
                if (pending!=null) lift();
            } catch (RuntimeException | LinkageError unavailable) { close(); report(unavailable); }
        }

        private void lift() {
            android.os.ResultReceiver reply=pending;
            pending=null;
            if (reply==null || !order.ready(start,android.os.SystemClock.elapsedRealtimeNanos()) ||
                    !leash.isValid() || !current.getAsBoolean()) return;
            if (anchor.compactCandidate()) {
                reply.send(anchor.columnReceipt(user),null);
                return;
            }
            if (!anchor.previewAnchor(user)) return;
            try (SurfaceControl.Transaction tx=new SurfaceControl.Transaction()) {
                callMethod(tx,"setRelativeLayer",leash,anchor.layerTask(),1);
                tx.apply();
                applied=true;
                reply.send(rank,null);
                android.util.Log.d("PadFlowLift","stack above");
            }
        }

        void reset() {
            if (!applied) return;
            applied=false;
            try (SurfaceControl.Transaction tx=new SurfaceControl.Transaction()) {
                if (leash.isValid() && current.getAsBoolean()) {
                    tx.setLayer(leash,rank).apply();
                    android.util.Log.d("PadFlowLift","stack reset");
                }
            } catch (RuntimeException | LinkageError unavailable) { report(unavailable); }
        }

        void close() {
            if (stack!=this) return;
            shell.removeCallbacks(this);
            pending=null;
            if (early!=null) { slots.expireRoom(early); early=null; }
            relay.stack(null);
            stack=null;
            reset();
        }
    }

    private void overview(boolean active) {
        if (caption!=null) caption.overview(active);
    }

    private void displayChanged() {
        slots.revokeAdvance();
        if (stack!=null) stack.close();
        slots.openFocus.cancel();
        // A display rotation can leave a freeform task's own bounds unchanged.
        // Reproject all surviving tasks, not only the one holding focus.
        for (int i=windows.size()-1;i>=0;i--) {
            TaskWindow w=windows.valueAt(i);
            w.displayChanged();
        }
    }

    private void drop(int id) {
        TaskWindow w=windows.get(id);
        if (stack!=null && w!=null) stack.close();
        windows.remove(id);
        if (w!=null) w.close(null);
    }

    // clover's WM animation looper stays responsive during synchronous WCT submission.
    static Handler animationHandler(Object decor) {
        Object controller=getObjectField(decor,"mDesktopTasksController");
        Object mixed=getObjectField(controller,"desktopMixedTransitionHandler");
        Object close=getObjectField(mixed,"closeDesktopTaskTransitionHandler");
        return (Handler)getObjectField(close,"animHandler");
    }

    private static final RecentLanding.FirstWindow FIRST=new RecentLanding.FirstWindow();

    static void offerFirstWindow(Handler queue,boolean focused,boolean empty) {
        if (!focused || !empty || Build.VERSION.SDK_INT!=37 || !"clover".equals(Build.DEVICE)) return;
        Looper owner=queue.getLooper();
        if (!FIRST.offer(android.os.SystemClock.elapsedRealtime(),focused,empty,
                owner==Looper.myLooper() && "wmshell.main".equals(owner.getThread().getName()))) return;
        queue.postDelayed(ShellEntry::startLinking,RecentLanding.FirstWindow.DELAY);
    }

    private static void startLinking() {
        if (!FIRST.due(android.os.SystemClock.elapsedRealtime())) return;
        try {
            new Thread(ShellEntry::linkFirstWindow,"PadFlow-link").start();
        } catch (RuntimeException | LinkageError unavailable) { /* optional */ }
    }

    // Only our own types with no static UI, binder or resource setup.
    // Never construct a TaskWindow, allocate a layer or attach an input
    // surface off the organizer thread. No Shell dispatch waits for this.
    private static void linkFirstWindow() {
        long start=android.os.SystemClock.elapsedRealtime();
        if (!FIRST.begin(start)) return;
        try {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
            ClassLoader loader=ShellEntry.class.getClassLoader();
            String own=ShellEntry.class.getName();
            String prefix=own.substring(0,own.lastIndexOf('.')+1);
            // The first TaskWindow constructs a ResizeVeil, and staging a
            // hidden header loads GripLayer. Resolve both ahead of the
            // optional tail; their constructors still run only on Shell.
            String[] names={"TaskWindow","Motion","Motion$Mode","Motion$Grip","RecentLanding",
                    "ResizeVeil","GripLayer",
                    "GripProjection","ImeViewport","MiniTap","MiniTap$Arrival","LiveRotation",
                    "EnterPose","ResizeGrid","BottomPull","MoveLift","BarCatch","RotationFit",
                    "FlingPath","PinBubble","OpenFocus$Start","ReleaseVelocity","TitleDrop",
                    "PullTarget","MoveLatch","MoveSample","BubbleHit","BarFeedback","DockCrop"};
            int linked=0;
            for (String name:names) {
                if (!FIRST.more(android.os.SystemClock.elapsedRealtime())) break;
                Class.forName(prefix+name,true,loader);
                linked++;
            }
            android.util.Log.d("PadFlowLift","first window types="+linked+
                    " ms="+(android.os.SystemClock.elapsedRealtime()-start));
        } catch (ClassNotFoundException | RuntimeException | LinkageError ignored) {
            // No fallback work on the gesture thread.
        }
    }

    // Fixed phase codes only. No task, coordinates, title or user data.
    // 1-3 Quickstep settle / static switch / drawn; 4-6 finish / open / queue;
    // 7-9 worker / request / accepted; 10 task appears; 11-14 input setup.
    // 15-18 hidden swipe hint / prepare / inert host / matching adoption.
    // 19 launcher reports both current and stable workspace after exit.
    // 20 Shell wrapper constructed, before first task configuration.
    static void liftPhase(int phase) {
        if (android.os.Trace.isEnabled()) android.os.Trace.setCounter("PadFlow.lift",phase);
    }

    static void report(Throwable failure) {
        String where="";
        for (StackTraceElement item:failure.getStackTrace()) {
            if (!item.getClassName().startsWith("dev.e7g.padflow.")) continue;
            where=" "+item.getFileName()+":"+item.getLineNumber()+" "+item.getMethodName();
            break;
        }
        XposedBridge.log("PadFlow: native fallback ("+failure.getClass().getSimpleName()+")"+where);
    }
}
