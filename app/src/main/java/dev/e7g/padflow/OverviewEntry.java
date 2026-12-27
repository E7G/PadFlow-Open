package dev.e7g.padflow;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;
import java.util.List;

import de.robv.android.xposed.XC_MethodHook;
import static de.robv.android.xposed.XposedHelpers.*;

/** Launcher-only: resolve the original TaskContainer and launch the selected existing task. */
final class OverviewEntry {
    private static final String QUICK="com.android.quickstep.";
    private static final String DESKTOP=QUICK+"DesktopShortcut";
    private static final int ID=View.generateViewId();
    private static final int MENU_ID=View.generateViewId();
    private static boolean menuInstalled;
    private static final OverviewGate.GridHold gridHold=new OverviewGate.GridHold();

    private static TaskbarRefresh refresh;

    static void openingCorner(long selection) {
        if (refresh!=null && android.os.Looper.myLooper()==android.os.Looper.getMainLooper())
            refresh.gate.arm(selection,SystemClock.uptimeMillis());
    }

    // The controller's listener is just a request to re-read the current
    // model. Do not intercept list invalidation, callbacks with data, or
    // requests from Overview. Superseding the owner must not lose a refresh.
    private static final class TaskbarRefresh extends XC_MethodHook implements Runnable {
        final OverviewGate.BarRefresh gate=new OverviewGate.BarRefresh();
        final android.os.Handler main=new android.os.Handler(android.os.Looper.getMainLooper());
        private Object pending;

        void install(ClassLoader loader) {
            Class<?> controller=findClass("com.android.launcher3.taskbar.TaskbarRecentAppsController",loader);
            Class<?> listener=findClass(controller.getName()+"$recentTasksChangedListener$1",loader);
            findField(listener,"this$0");
            findField(controller,"recentTasksChangedListener");
            findField(controller,"controllers");
            findField(controller,"recentsModel");
            findAndHookMethod(controller,"onDestroy",new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    if (pending!=null && getObjectField(pending,"this$0")==p.thisObject) cancel();
                }
            });
            findAndHookMethod(listener,"onRecentTasksChanged",this);
            refresh=this;
        }

        private static boolean active(Object listener) {
            Object controller=getObjectField(listener,"this$0");
            if (getObjectField(controller,"recentTasksChangedListener")!=listener) return false;
            Object controllers=getObjectField(controller,"controllers");
            if (controllers==null || !(getObjectField(controllers,"taskbarActivityContext")
                    instanceof android.content.Context context) || context.getDisplay()==null ||
                    context.getDisplay().getDisplayId()!=0) return false;
            Object model=getObjectField(controller,"recentsModel");
            return getObjectField(model,"recentTasksChangedListeners") instanceof java.util.Collection<?> listeners &&
                    listeners.contains(listener);
        }

        @Override protected void beforeHookedMethod(MethodHookParam p) {
            if (android.os.Looper.myLooper()!=main.getLooper()) return;
            long now=SystemClock.uptimeMillis(),id=RemoteDock.selection();
            if (!gate.accepts(id,now)) {
                // If the deadline message is behind this fresh callback,
                // let the host refresh now, not twice.
                if (pending==p.thisObject) cancel();
                return;
            }
            if (pending!=null && pending!=p.thisObject) return;
            try {
                if (!active(p.thisObject)) return;
                if (pending==null) {
                    long due=gate.reserve(id,now);
                    if (due<0) return;
                    if (!main.postAtTime(this,due)) { gate.reset(); return; }
                    pending=p.thisObject;
                    ShellEntry.liftPhase(58);
                } else ShellEntry.liftPhase(59);
                p.setResult(null);
            } catch (RuntimeException | LinkageError unsupported) { /* keep the host callback */ }
        }

        private void cancel() {
            main.removeCallbacks(this);
            gate.reset();
            pending=null;
        }

        @Override public void run() {
            Object listener=pending;
            pending=null;
            gate.reset();
            try {
                if (listener==null || !active(listener)) return;
                ShellEntry.liftPhase(60);
                callMethod(listener,"onRecentTasksChanged");
            } catch (Throwable failure) { ShellEntry.report(failure); }
        }
    }

    static void clearGrid(android.content.Context context) {
        gridHold.reset();
        CornerRelay.grid(context,false);
    }

    private static void installGridPause(ClassLoader loader,Class<?> grid) {
        Class<?> swipe=findClass(QUICK+"AbsSwipeUpHandler",loader);
        XC_MethodHook end=new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (!gridHold.owns(p.thisObject)) return;
                android.content.Context app=android.app.AndroidAppHelper.currentApplication();
                boolean visible=gridHold.finish(p.thisObject);
                if (app!=null) CornerRelay.grid(app,visible);
            }
        };
        // Install cleanup first. Replacement gestures cannot release another
        // handler's hold and ordinary quick switches never acquire one.
        findAndHookMethod(swipe,"invalidateHandlerWithLauncher",end);
        // onGestureCancelled starts the return animation. Wait for its
        // actual invalidation instead of exposing windows over a moving card.
        findAndHookMethod(QUICK+"AbsSwipeUpHandler$2",loader,"onMotionPauseDetected",new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (p.hasThrowable() || android.os.Looper.myLooper()!=android.os.Looper.getMainLooper()) return;
                try {
                    Object handler=getObjectField(p.thisObject,"this$0");
                    if (!getBooleanField(handler,"mGestureStarted") ||
                            !getBooleanField(handler,"mHasMotionEverBeenPaused") ||
                            getBooleanField(handler,"mIsSwipeForSplit") ||
                            !(getObjectField(handler,"mRecentsView") instanceof View view) ||
                            !grid.isInstance(view) || !view.isAttachedToWindow() ||
                            view.getDisplay()==null || view.getDisplay().getDisplayId()!=0 ||
                            view.getWindowVisibility()!=View.VISIBLE) return;
                    Object state=getObjectField(handler,"mGestureState");
                    if (state==null || callMethod(state,"getEndTarget")!=null ||
                            (boolean)callMethod(state,"isHandlingAtomicEvent")) return;
                    CornerRelay.grid(view.getContext(),gridHold.pause(handler));
                } catch (RuntimeException | LinkageError unavailable) { ShellEntry.report(unavailable); }
            }
        });
    }

    // Trebuchet creates and measures the app menu for each showing. Use
    // its themed row and orientation policy, not an overlay on every card.
    private static void installMenu(ClassLoader loader) {
        Class<?> menu=findClass(QUICK+"views.TaskMenuView",loader);
        findMethodExact(menu,"getTaskView");
        findMethodExact(menu,"getOptionLayout");
        int rowId=getStaticIntField(findClass("com.android.launcher3.R$layout",loader),"task_view_menu_option");
        Class<?> ids=findClass("com.android.launcher3.R$id",loader);
        int labelId=getStaticIntField(ids,"text"),iconId=getStaticIntField(ids,"icon");
        int bg=getStaticIntField(findClass("com.android.launcher3.R$drawable",loader),"app_chip_menu_item_bg");
        findAndHookMethod(menu,"addMenuOptions",new XC_MethodHook(){
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (p.hasThrowable() || !(p.thisObject instanceof android.widget.LinearLayout panel)) return;
                try {
                    Object target=callMethod(panel,"getTaskView");
                    if (!(target instanceof FrameLayout card)) return;
                    int id=single(card);
                    Chip chip=card.findViewById(ID);
                    if (id<0 || chip==null || !chip.gate.boundTo(id) || shortcut(card)==null) return;
                    android.widget.LinearLayout options=(android.widget.LinearLayout)callMethod(panel,"getOptionLayout");
                    if (options.findViewById(MENU_ID)!=null) return;
                    Object owner=getObjectField(panel,"recentsViewContainer");
                    android.view.LayoutInflater inflater=(android.view.LayoutInflater)callMethod(owner,"getLayoutInflater");
                    android.widget.LinearLayout row=(android.widget.LinearLayout)inflater.inflate(rowId,panel,false);
                    TextView label=row.findViewById(labelId);
                    View icon=row.findViewById(iconId);
                    if (label==null || icon==null) return;
                    row.setId(MENU_ID);
                    row.setBackgroundResource(bg);
                    label.setText("小窗");
                    GradientDrawable window=new GradientDrawable();
                    window.setColor(Color.TRANSPARENT);
                    window.setCornerRadius(chip.dp(4));
                    window.setStroke(chip.dp(2),label.getCurrentTextColor());
                    icon.setBackground(new android.graphics.drawable.InsetDrawable(window,chip.dp(3)));
                    callMethod(callMethod(card,"getPagedOrientationHandler"),"setLayoutParamsForTaskMenuOptionItem",
                            row.getLayoutParams(),row,callMethod(owner,"getDeviceProfile"));
                    row.setOnClickListener(v->{
                        try {
                            if (!panel.isShown() || !row.isAttachedToWindow() || !card.isAttachedToWindow() ||
                                    callMethod(panel,"getTaskView")!=card || single(card)!=id ||
                                    chip.getParent()!=card || !chip.swipeReady(id)) return;
                            callMethod(panel,"close",false);
                            if (single(card)==id && chip.getParent()==card) chip.launch(-1);
                        } catch (Throwable e) { ShellEntry.report(e); }
                    });
                    options.addView(row,Math.min(1,options.getChildCount()));
                } catch (Throwable e) { ShellEntry.report(e); }
            }
        });
        menuInstalled=true;
    }

    private static java.lang.reflect.Method canEnter,onDisplay,shortcuts,modal;

    // RecentsView.isModal is private. A best-match lookup starting at
    // LauncherRecentsView deliberately skips private superclass methods.
    static boolean isModal(Object view) {
        try { return (boolean)modal.invoke(view); }
        catch (ReflectiveOperationException e) { ShellEntry.report(e); return true; }
    }
    // With a live tile, recents_animation_input_consumer owns input focus
    // even though Quickstep is resumed and dispatching to its grid. Check
    // the real overview before taking a press and again before committing.
    static boolean interactive(FrameLayout card,boolean finishing) {
        if (!card.isAttachedToWindow() || !card.isShown() ||
                card.getWindowVisibility()!=View.VISIBLE || card.getDisplay()==null ||
                card.getDisplay().getDisplayId()!=0) return false;
        if (card.hasWindowFocus()) return true;
        Object recents=callMethod(card,"getRecentsView");
        if (!(recents instanceof View grid) || !grid.isShown() ||
                grid.getRootView()!=card.getRootView()) return false;
        Object owner=callMethod(card,"getContainer");
        if (!(owner instanceof android.app.Activity host) || host.isFinishing() ||
                host.isDestroyed() || !host.getWindow().getDecorView().isShown()) return false;
        boolean ok=OverviewGate.forwarded(
                getBooleanField(recents,"mOverviewStateEnabled"),
                (boolean)callMethod(owner,"isRecentsViewVisible"),
                (boolean)callMethod(owner,"hasBeenResumed"),
                getObjectField(recents,"mRecentsAnimationController")!=null,finishing);
        if (ok) stage(33554432,"overview forwarded input");
        return ok;
    }

    private static int noted;
    static void stage(int bit,String label) {
        if ((noted&bit)!=0) return;
        noted|=bit;
        de.robv.android.xposed.XposedBridge.log("PadFlow: recents "+label);
    }

    // clover constructs dedicated options for this worker. Do not mutate a
    // cached TaskKey, hook global launches or change ordinary recents clicks.
    private static void installSwitch(ClassLoader loader) {
        Class<?> worker=findClass(QUICK+"views.TaskView$launchWithoutAnimation$2",loader);
        findField(worker,"$isQuickSwitch");
        findField(worker,"$firstTaskContainer");
        findField(worker,"$opts");
        findAndHookMethod(worker,"run",new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                try {
                    if (!getBooleanField(p.thisObject,"$isQuickSwitch")) return;
                    Object container=getObjectField(p.thisObject,"$firstTaskContainer");
                    Object task=callMethod(container,"getTask"),key=getObjectField(task,"key");
                    Object options=getObjectField(p.thisObject,"$opts");
                    if (!(options instanceof android.app.ActivityOptions opts) ||
                            getIntField(key,"id")<0 || opts.getLaunchDisplayId()!=0 ||
                            !OverviewGate.fullscreenSwitch(true,getIntField(key,"userId"),
                                    (int)callStaticMethod(android.os.UserHandle.class,"myUserId"),
                                    getIntField(key,"displayId"),getIntField(key,"windowingMode"),
                                    (int)callMethod(opts,"getLaunchWindowingMode"),getBooleanField(task,"isLocked")))
                        return;
                    callMethod(opts,"setLaunchWindowingMode",1);
                    // Keep the live mode only when Shell accepted ownership
                    // of this exact switch. Timeout retains the full launch.
                    if (getIntField(key,"windowingMode")==5 &&
                            CornerRelay.beforeFullscreen(getIntField(key,"id")))
                        callMethod(opts,"setLaunchWindowingMode",5);
                    switchReceipt=new SwitchReceipt(getIntField(key,"id"),SystemClock.uptimeMillis());
                    android.util.Log.d("PadFlowLift","quick switch fullscreen");
                } catch (Throwable unsupported) { ShellEntry.report(unsupported); }
            }
        });
    }

    private record SwitchReceipt(int id,long time) {}
    private static volatile SwitchReceipt switchReceipt;

    // A mode CHANGE may finish successfully but fail the overview animation
    // merge. The fallback would then launch the card now occupying that page.
    // Only skip a retry after WM confirms the requested single task is front.
    private static void installSwitchReceipt(ClassLoader loader) {
        Object next=getStaticObjectField(findClass(QUICK+"GestureState$GestureEndTarget",loader),"NEW_TASK");
        findAndHookMethod(QUICK+"AbsSwipeUpHandler",loader,"maybeHandleUnfinishedTaskLaunch",
                String.class,new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                try {
                    SwitchReceipt r=switchReceipt;
                    if (r==null) return;
                    Object state=getObjectField(p.thisObject,"mGestureState");
                    if (callMethod(state,"getEndTarget")!=next ||
                            !OverviewGate.retryCandidate(r.id(),SystemClock.uptimeMillis()-r.time(),
                                    (int[])callMethod(state,"getLastStartedTaskIds"))) return;
                    Object atm=callStaticMethod(findClass("android.app.ActivityTaskManager",null),"getService");
                    Object root=callMethod(atm,"getFocusedRootTaskInfo");
                    if (root==null || getIntField(root,"taskId")!=r.id() ||
                            getIntField(root,"userId")!=(int)callStaticMethod(android.os.UserHandle.class,"myUserId") ||
                            getIntField(root,"displayId")!=0 || (int)callMethod(root,"getActivityType")!=1 ||
                            (int)callMethod(root,"getWindowingMode")!=1 || !getBooleanField(root,"isVisible") ||
                            r!=switchReceipt) return;
                    android.util.Log.d("PadFlowLift","quick switch already complete");
                    p.setResult(null);
                } catch (Throwable unsupported) { ShellEntry.report(unsupported); }
            }
        });
    }

    // clover: the Shell handler is offered *every* transition. Only
    // Quickstep knows whether the grid, rather than Home, owns the screen.
    private static void installOverview(ClassLoader loader) {
        Class<?> grid=findClass(QUICK+"views.LauncherRecentsView",loader);
        Class<?> state=findClass("com.android.launcher3.LauncherState",loader);
        Object overview=getStaticObjectField(state,"OVERVIEW");
        Object modalState=getStaticObjectField(state,"OVERVIEW_MODAL_TASK");
        Object split=getStaticObjectField(state,"OVERVIEW_SPLIT_SELECT");
        XC_MethodHook watch=new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (p.hasThrowable() || !grid.isInstance(p.thisObject)) return;
                View view=(View)p.thisObject;
                if (view.getDisplay()==null || view.getDisplay().getDisplayId()!=0) return;
                Object next=p.args[0];
                boolean active=next==overview || next==modalState || next==split;
                if (active || !"onStateTransitionStart".equals(p.method.getName()))
                    CornerRelay.grid(view.getContext(),gridHold.state(active && view.getWindowVisibility()==View.VISIBLE));
            }
        };
        Class<?> parent=findClass(QUICK+"views.RecentsView",loader);
        findAndHookMethod(parent,"onWindowVisibilityChanged",int.class,new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (grid.isInstance(p.thisObject) && (int)p.args[0]!=View.VISIBLE)
                    clearGrid(((View)p.thisObject).getContext());
            }
        });
        findAndHookMethod(grid,"onStateTransitionComplete",state,watch);
        findAndHookMethod(grid,"onStateTransitionStart",state,watch);
        try { installGridPause(loader,grid); }
        catch (Throwable unavailable) { ShellEntry.report(unavailable); }

        // Filter the local layout plan BEFORE page counts and binding. Do
        // not mutate the cached list, pooled views, split groups or WM tasks.
        Class<?> single=findClass(QUICK+"util.SingleTask",loader);
        findAndHookMethod(parent,"applyLoadPlan",List.class,int.class,new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (!grid.isInstance(p.thisObject) || !(p.args[0] instanceof List<?> plan)) return;
                try {
                    java.util.ArrayList<Object> filtered=null;
                    for (int i=0;i<plan.size();i++) {
                        Object group=plan.get(i);
                        if (single.isInstance(group)) {
                            Object key=getObjectField(callMethod(group,"getTask"),"key");
                            if (key!=null && OverviewGate.omitCard(getIntField(key,"windowingMode"),
                                    getIntField(key,"displayId"))) {
                                if (filtered==null) filtered=new java.util.ArrayList<>(plan.subList(0,i));
                                continue;
                            }
                        }
                        if (filtered!=null) filtered.add(group);
                    }
                    if (filtered!=null) p.args[0]=filtered;
                } catch (RuntimeException | LinkageError unavailable) { ShellEntry.report(unavailable); }
            }
        });
    }

    static void install(ClassLoader loader) throws ReflectiveOperationException {
        Class<?> task=findClass(QUICK+"views.TaskView",loader);
        modal=findClass(QUICK+"views.RecentsView",loader).getDeclaredMethod("isModal");
        modal.setAccessible(true);
        canEnter=findClass("com.android.wm.shell.shared.desktopmode.DesktopState",loader)
                .getDeclaredMethod("canEnterDesktopMode");
        onDisplay=canEnter.getDeclaringClass().getDeclaredMethod("isDesktopModeSupportedOnDisplay",android.view.Display.class);
        onDisplay.setAccessible(true);
        shortcuts=findClass(DESKTOP+"$Factory",loader).getDeclaredMethod("getShortcuts",
                findClass(QUICK+"views.RecentsViewContainer",loader),findClass(QUICK+"views.TaskContainer",loader));
        canEnter.setAccessible(true);
        shortcuts.setAccessible(true);
        if ("clover".equals(android.os.Build.DEVICE)) {
            try { new TaskbarRefresh().install(loader); }
            catch (Throwable unavailable) { ShellEntry.report(unavailable); }
            try { installOverview(loader); }
            catch (Throwable unavailable) { ShellEntry.report(unavailable); }
            try { installSwitch(loader); installSwitchReceipt(loader); }
            catch (Throwable unavailable) { ShellEntry.report(unavailable); }
        }
        try { installMenu(loader); }
        catch (Throwable unavailable) { ShellEntry.report(unavailable); }
        SwipeEntry swipe=new SwipeEntry();
        findAndHookMethod(task,"dispatchTouchEvent",MotionEvent.class,new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (((MotionEvent)p.args[0]).getActionMasked()==MotionEvent.ACTION_DOWN)
                    swipe.interrupt((View)p.thisObject);
                if (p.thisObject.getClass()!=task) return;
                FrameLayout card=(FrameLayout)p.thisObject;
                View child=card.findViewById(ID);
                if (!(child instanceof Chip chip)) return;
                try {
                    if (chip.drag.intercept((MotionEvent)p.args[0])) p.setResult(true);
                } catch (Throwable failure) {
                    chip.reset();
                    ShellEntry.report(failure);
                }
            }
        });
        findAndHookMethod(task,"onRecycle",new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (p.thisObject.getClass()!=task) return;
                FrameLayout parent=(FrameLayout)p.thisObject;
                View child=parent.findViewById(ID);
                if (child instanceof Chip chip) {
                    chip.reset();
                    parent.removeView(chip);
                }
            }
        });
        findAndHookMethod(task,"onSettledProgressUpdated",float.class,new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (p.thisObject.getClass()!=task || p.hasThrowable()) return;
                View child=((View)p.thisObject).findViewById(ID);
                if (child instanceof Chip chip) chip.progress((float)p.args[0]);
            }
        });
        findAndHookMethod(task,"onBind",QUICK+"util.RecentsOrientedState",QUICK+"TaskOverlayFactory",
                new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (p.hasThrowable() || p.thisObject.getClass()!=task) return;
                FrameLayout card=(FrameLayout)p.thisObject;
                Chip chip=card.findViewById(ID);
                if (chip!=null) chip.reset();
                try {
                    int id=single(card);
                    if (id<0) return;
                    if (chip==null) {
                        chip=new Chip(card,swipe);
                        int margin=chip.dp(14);
                        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(chip.dp(76),chip.dp(40),
                                Gravity.BOTTOM|Gravity.END);
                        lp.setMarginEnd(margin);
                        lp.bottomMargin=margin;
                        card.addView(chip,lp);
                    }
                    chip.bind(id);
                } catch (Throwable e) { ShellEntry.report(e); }
            }
        });
        // A Home intent can arrive between switching to the thumbnail
        // and the host's finish callback, while the old card is still
        // attached and focused. Retire our request before host dispatch.
        try {
            findAndHookMethod("com.android.launcher3.uioverrides.QuickstepLauncher",loader,
                    "onNewIntent",Intent.class,new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    if (!(p.args[0] instanceof Intent i) || !Intent.ACTION_MAIN.equals(i.getAction()) ||
                            !i.hasCategory(Intent.CATEGORY_HOME) ||
                            !(p.thisObject instanceof android.app.Activity host)) return;
                    android.view.Display display=host.getDisplay();
                    if (display!=null && display.getDisplayId()==0) {
                        RemoteDock.clear();
                        clearGrid(host);
                    }
                }
            });
        } catch (Throwable unavailable) { ShellEntry.report(unavailable); }
        swipe.install(loader);
        try { RemoteDock.install(loader); }
        catch (Throwable unavailable) { ShellEntry.report(unavailable); }
    }

    static boolean sameTask(FrameLayout card,int id) { return id>=0 && single(card)==id; }

    static boolean singleTouch(MotionEvent e) {
        if (e.getPointerCount()!=1) return false;
        int tool=e.getToolType(0);
        return tool==MotionEvent.TOOL_TYPE_FINGER ||
                (tool==MotionEvent.TOOL_TYPE_UNKNOWN && e.isFromSource(android.view.InputDevice.SOURCE_TOUCHSCREEN));
    }

    static LiftSnapshot cover(FrameLayout card) {
        View v=card.findViewById(ID);
        return v instanceof Chip chip && chip.card==card ? chip.snapshot : null;
    }

    static Chip swipeChip(FrameLayout card,int id) {
        if (card==null || !card.isAttachedToWindow() || !sameTask(card,id)) return null;
        View v=card.findViewById(ID);
        if (!(v instanceof Chip chip) || shortcut(card)==null) return null;
        chip.gate.support(true);
        chip.display();
        return chip;
    }

    private static int single(FrameLayout card) {
        int[] ids=(int[])callMethod(card,"getTaskIds");
        return ids.length==1 ? ids[0] : -1;
    }

    /** Do not build the entire menu, change a dockability flag, or cache a TaskContainer. */
    private static View.OnClickListener shortcut(FrameLayout card) {
        try { return resolve(card); }
        catch (ReflectiveOperationException unavailable) { ShellEntry.report(unavailable); return null; }
    }

    private static View.OnClickListener resolve(FrameLayout card) throws ReflectiveOperationException {
        Object overview=callMethod(card,"getRecentsView");
        if (overview==null) { stage(1,"detached"); return null; }
        List<?> tasks=(List<?>)callMethod(card,"getTaskContainers");
        if (tasks.size()!=1) return null;
        Object state=getObjectField(overview,"mDesktopState");
        if (card.getDisplay()==null || card.getDisplay().getDisplayId()!=0) return null;
        if (getObjectField(overview,"mDesktopRecentsTransitionController")==null ||
                !(boolean)canEnter.invoke(state) || !(boolean)onDisplay.invoke(state,card.getDisplay())) {
            stage(2,"freeform path");
            return RecentFreeform.action(card,overview,tasks.get(0));
        }
        Object overlay=callMethod(card,"getTaskOverlayFactory");
        List<?> factories=(List<?>)getObjectField(overlay,"mPerTaskShortcutFactories");
        for (Object factory:factories) {
            if (!factory.getClass().getName().equals(DESKTOP+"$Factory")) continue;
            Object entries=shortcuts.invoke(factory,callMethod(card,"getContainer"),tasks.get(0));
            if (entries instanceof List<?> list && list.size()==1 &&
                    list.get(0) instanceof View.OnClickListener click &&
                    click.getClass().getName().equals(DESKTOP)) {
                stage(4,"desktop path");
                return click;
            }
            stage(8,"desktop action unavailable");
            return null;
        }
        stage(16,"no desktop factory");
        return RecentFreeform.action(card,overview,tasks.get(0));
    }

    @SuppressLint({"ViewConstructor","AppCompatCustomView","SetTextI18n"})
    static final class Chip extends TextView {
        final FrameLayout card;
        final TaskDrag drag;
        final OverviewGate gate=new OverviewGate();
        LiftSnapshot snapshot;
        CardBridge bridge;
        final Runnable check=this::refresh;
        boolean probing;
        private final SwipeEntry swipe;
        Chip(FrameLayout owner,SwipeEntry swipe) {
            super(owner.getContext());
            card=owner;
            this.swipe=swipe;
            drag=new TaskDrag(this,card,swipe.heldCard);
            setId(ID);
            setSaveEnabled(false);
            setVisibility(INVISIBLE);
            setContentDescription("点按开小窗，也可长按任务卡片拖动");
            setText("小窗");
            setGravity(Gravity.CENTER);
            setTextSize(TypedValue.COMPLEX_UNIT_SP,14);
            setTextColor(Color.WHITE);
            setElevation(dp(3));
            GradientDrawable shape=new GradientDrawable();
            shape.setColor(0xe1263449);
            shape.setStroke(dp(1),0x48ffffff);
            shape.setCornerRadius(dp(20));
            setBackground(new RippleDrawable(ColorStateList.valueOf(0x45ffffff),shape,null));
            setOnClickListener(v->launch(-1));
        }

        int dp(int n) { return Math.round(n*getResources().getDisplayMetrics().density); }

        void reset() {
            if (bridge!=null) bridge.stop();
            if (snapshot!=null) snapshot.reset();
            drag.reset();
            removeCallbacks(check);
            swipe.forgetButton(this);
            gate.bind(-1);
            probing=false;
            setEnabled(false);
            setVisibility(INVISIBLE);
        }

        void bind(int id) {
            gate.bind(id);
            progress(getFloatField(card,"settledProgress"));
            if (isAttachedToWindow()) probe();
        }

        private void probe() {
            if (!probing) { probing=true; post(check); }
        }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            probe();
        }

        @Override protected void onDetachedFromWindow() {
            if (bridge!=null) bridge.stop();
            if (snapshot!=null) snapshot.reset();
            drag.reset();
            removeCallbacks(check);
            probing=false;
            swipe.forgetButton(this);
            gate.support(false);
            display();
            super.onDetachedFromWindow();
        }

        @Override public void onWindowFocusChanged(boolean focus) {
            super.onWindowFocusChanged(focus);
            if (!focus && drag!=null) drag.reset();
            if (focus && card!=null && isAttachedToWindow()) probe();
        }

        @Override protected void onVisibilityChanged(View changed,int visibility) {
            super.onVisibilityChanged(changed,visibility);
            if (changed!=this && visibility==VISIBLE && card!=null && isAttachedToWindow()) probe();
        }

        void progress(float value) {
            gate.progress(value);
            if (value>=.995f) stage(32,"settled");
            display();
        }

        void display() {
            // The small-window action belongs in the task's existing app
            // menu (the same menu as app info/split/close), not as a second
            // pill painted on every Recents card. Keep this object only as a
            // non-visual state carrier for the menu and drag hand-off.
            if (!menuInstalled) swipe.hideButton(this);
            if (!gate.ready()) drag.reset();
            if (getAlpha()!=0) setAlpha(0);
            if (isEnabled()) setEnabled(false);
            if (getVisibility()!=INVISIBLE) setVisibility(INVISIBLE);
        }

        @Override public String toString() {
            return super.toString()+" flow="+(gate==null ? "new" : gate.diagnostic());
        }

        private void refresh() {
            probing=false;
            if (!isAttachedToWindow()) return;
            try {
                gate.progress(getFloatField(card,"settledProgress"));
                gate.support(shortcut(card)!=null);
                if (gate.ready()) stage(64,"button ready");
            }
            catch (Throwable failure) { gate.support(false); ShellEntry.report(failure); }
            display();
        }

        boolean canHold(MotionEvent e) {
            return gate.ready() && singleTouch(e) &&
                    (boolean)callMethod(card,"isWithinThumbnailBounds",e);
        }

        private boolean busy() {
            Object overview=callMethod(card,"getRecentsView");
            return overview==null || (boolean)callMethod(card,"isBeingDismissed") ||
                    (boolean)callMethod(overview,"isGestureActive") ||
                    isModal(overview) ||
                    (boolean)callMethod(overview,"isSplitSelectionActive");
        }

        boolean canDrag(LiveCard held,CardPreview pose) {
            if (!card.isShown() || !gate.matches(single(card)) || !interactive(card,false)) {
                stage(2097152,"hold inactive");
                return false;
            }
            if (busy()) { stage(4194304,"overview busy"); return false; }
            if (!(boolean)callMethod(card,"isRunningTask") || getBooleanField(card,"shouldShowScreenshot"))
                return true;
            boolean ready=held.bind(this,single(card),pose);
            stage(ready ? 8388608 : 268435456,ready ? "live hold ready" : "live hold unavailable");
            return ready;
        }

        boolean swipeReady(int task) {
            return gate.boundTo(task) && !busy() && interactive(card,false);
        }

        // After Quickstep has settled it can still be winding down the live
        // gesture. Only prepare the existing single-card fallback, not the
        // workspace shortcut. Keep busy() as a hard gate on launching.
        boolean canPrepare(int original,Object overview) {
            return isAttachedToWindow() && snapshot==null && bridge==null && !drag.moving() &&
                    gate.boundTo(original) && single(card)==original && interactive(card,false) &&
                    callMethod(card,"getRecentsView")==overview &&
                    (boolean)callMethod(overview,"isGestureActive") &&
                    !(boolean)callMethod(overview,"isSplitSelectionActive") &&
                    !isModal(overview) && !(boolean)callMethod(card,"isBeingDismissed") &&
                    (boolean)callMethod(card,"isRunningTask") && !getBooleanField(card,"shouldShowScreenshot") &&
                    shortcut(card) instanceof RecentFreeform;
        }

        boolean selectSplit(int original) {
            if (!isAttachedToWindow() || single(card)!=original || !swipeReady(original)) return false;
            Object grid=callMethod(card,"getRecentsView");
            List<?> tasks=(List<?>)callMethod(card,"getTaskContainers");
            if (grid==null || tasks.size()!=1 || RecentFreeform.action(card,grid,tasks.get(0))==null ||
                    !gate.acceptSwipe(original,0,busy(),SystemClock.uptimeMillis())) return false;
            Object reason=getStaticObjectField(findClass("com.android.launcher3.logging.StatsLogManager$LauncherEvent",
                    card.getClass().getClassLoader()),"LAUNCHER_OVERVIEW_ACTIONS_SPLIT");
            callMethod(grid,"initiateSplitSelect",tasks.get(0),0,reason);
            return true;
        }

        boolean launchSwipe(int original,int corner,LiftSnapshot cover,boolean prepared) {
            if (!isAttachedToWindow() || single(card)!=original || !swipeReady(original)) return false;
            View.OnClickListener click=shortcut(card);
            if (prepared && (snapshot!=cover || !(click instanceof RecentFreeform))) return false;
            if (click==null || single(card)!=original ||
                    !gate.acceptSwipe(original,corner,busy(),SystemClock.uptimeMillis())) return false;
            if (prepared) {
                ((RecentFreeform)click).launchCovered(corner);
                return true;
            }
            cover.watch(this,original,corner);
            if (click instanceof RecentFreeform fallback) fallback.lifted(corner);
            else CornerRelay.send(getContext(),original,corner,true);
            try { click.onClick(this); }
            catch (RuntimeException | Error e) { cover.reset(); throw e; }
            return true;
        }

        boolean launch(int corner) {
            try {
                if (!isAttachedToWindow() || !card.isShown() || !interactive(card,false)) return false;
                int id=single(card);
                if (!gate.accept(id,id>=0,busy(),SystemClock.uptimeMillis())) return false;
                View.OnClickListener click=shortcut(card);
                if (click!=null) {
                    if (corner>=0) {
                        if (click instanceof RecentFreeform fallback) fallback.lifted(corner);
                        else CornerRelay.send(getContext(),id,corner,true);
                    }
                    click.onClick(this);
                    return true;
                }
                gate.support(false);
                display();
            } catch (Throwable failure) {
                reset();
                ShellEntry.report(failure);
            }
            return false;
        }
    }
}
