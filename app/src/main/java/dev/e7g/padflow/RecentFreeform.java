package dev.e7g.padflow;

import android.animation.AnimatorSet;
import android.app.ActivityOptions;
import android.content.Context;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.SystemClock;
import android.os.Handler;
import android.os.Looper;
import android.os.UserHandle;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.Toast;
import java.util.List;
import java.util.concurrent.Executor;
import static de.robv.android.xposed.XposedHelpers.*;

/** clover exposes freeform tasks without a desktop workspace. Use the
 * launcher's own task-id API only for an existing, selected regular task. */
final class RecentFreeform implements View.OnClickListener {
    private final FrameLayout card;
    private final Object overview,container;
    private final int task;
    private long start;
    private int side=-1;
    private CardOrigin source;
    private OverviewEntry.Chip originChip;
    private CardBridge early;
    private boolean finishing;
    private boolean homeCleanupScheduled;
    private static int coverReports;
    private OverviewEntry.Chip serialChip;
    private LiftSnapshot serialTile;

    private CardOrigin origin() {
        try {
            View[] tiles=(View[])callMethod(card,"getSnapshotViews");
            View root=card.getRootView();
            if (tiles==null || tiles.length!=1 || tiles[0]==null ||
                    tiles[0].getRootView()!=root || !tiles[0].isAttachedToWindow()) return null;
            Matrix global=new Matrix();
            tiles[0].transformMatrixToGlobal(global);
            RectF box=new RectF(0,0,tiles[0].getWidth(),tiles[0].getHeight());
            Rect visible=new Rect();
            if (tiles[0].getClipBounds(visible) &&
                    !box.intersect(visible.left,visible.top,visible.right,visible.bottom)) return null;
            if (!global.isAffine() || !global.mapRect(box)) return null;
            int[] xy=new int[2];
            root.getLocationOnScreen(xy);
            box.offset(-xy[0],-xy[1]);
            return CardOrigin.capture(root.getWidth(),root.getHeight(),root.getDisplay().getRotation(),
                    box.left,box.top,box.right,box.bottom);
        } catch (Throwable unsupported) { ShellEntry.report(unsupported); return null; }
    }

    private long generation;
    void lifted(int corner) {
        side=corner;
        generation=RemoteDock.generation();
    }

    static View.OnClickListener action(FrameLayout card,Object overview,Object container) {
        if (!card.getContext().getPackageManager().hasSystemFeature("android.software.freeform_window_management")) {
            OverviewEntry.stage(128,"feature missing");
            return null;
        }
        int task=eligible(container);
        if (task>=0) OverviewEntry.stage(256,"freeform eligible");
        return task<0 ? null : new RecentFreeform(card,overview,container,task);
    }
    private static int eligible(Object container) {
        Object item=callMethod(container,"getTask");
        if (!getBooleanField(item,"isDockable") || getBooleanField(item,"isLocked")) {
            OverviewEntry.stage(512,"locked or not dockable");
            return -1;
        }
        Object key=getObjectField(item,"key");
        int user=getIntField(key,"userId");
        if (user<0 || user!=(int)callStaticMethod(UserHandle.class,"myUserId")) {
            OverviewEntry.stage(1024,"other user");
            return -1;
        }
        int display=getIntField(key,"displayId");
        // A detached recent can have no assigned display. Never migrate
        // a task assigned to another display or select a different user.
        if (display==android.view.Display.INVALID_DISPLAY)
            OverviewEntry.stage(16384,"unassigned display");
        else if (display!=0) {
            OverviewEntry.stage(32768,"other display");
            return -1;
        }
        return getIntField(key,"id");
    }
    private RecentFreeform(FrameLayout card,Object overview,Object container,int task) {
        this.card=card; this.overview=overview; this.container=container; this.task=task;
    }
    private boolean valid(boolean finishing) {
        if (generation!=RemoteDock.generation()) return false;
        if (SystemClock.uptimeMillis()-start>1100 || !card.isAttachedToWindow() ||
                !OverviewEntry.interactive(card,finishing) ||
                callMethod(card,"getRecentsView")!=overview || !OverviewEntry.sameTask(card,task) ||
                (boolean)callMethod(overview,"isSplitSelectionActive") ||
                OverviewEntry.isModal(overview) || (boolean)callMethod(card,"isBeingDismissed")) return false;
        List<?> tasks=(List<?>)callMethod(card,"getTaskContainers");
        return tasks.size()==1 && tasks.get(0)==container && eligible(container)==task;
    }
    @Override public void onClick(View v) {
        if (start!=0) return;
        start=SystemClock.uptimeMillis();
        if (side<0) generation=RemoteDock.generation();
        if (valid(false)) {
            // A paused swipe already has a LiftSnapshot at its final slot.
            // Only a held TaskView still needs to fly from the finger.
            if (side<0 || (v instanceof OverviewEntry.Chip item && item.drag.moving())) {
                source=origin();
                if (v instanceof OverviewEntry.Chip chip && chip.card==card) originChip=chip;
            }
            OverviewEntry.stage(2048,"begin switch");
            if (side>=0 && source==null) ShellEntry.liftPhase(2);
            Runnable drawn=()->{
                if (side>=0 && source==null) ShellEntry.liftPhase(3);
                finish();
            };
            if (side==1 && source==null && v instanceof OverviewEntry.Chip item &&
                    item.card==card && item.snapshot!=null) {
                serialChip=item;
                serialTile=item.snapshot;
                if (android.os.Build.VERSION.SDK_INT==37 && "clover".equals(android.os.Build.DEVICE))
                    serialTile.observeSerial(start,generation);
                if (SwipeEntry.proofAvailable()) serialTile.observeDraw(drawn);
            }
            callMethod(overview,"switchToScreenshot",drawn);
            if (!finishing && source!=null && originChip!=null && side<0 &&
                    !originChip.drag.moving() && RemoteDock.idle()) stageTap();
        }
    }
    // Wait for the host's mode change, but not its asynchronous finish
    // callback. No task request, screenshot access or live leash mutation.
    private void stageTap() {
        try {
            if (generation!=RemoteDock.generation() || callMethod(overview,"getRunningTaskView")!=card ||
                    getObjectField(overview,"mRecentsAnimationController")==null) return;
            Object mode=LiftSnapshot.mode(overview);
            if (mode==null || !Boolean.TRUE.equals(callMethod(mode,"getValue"))) return;
            float d=card.getResources().getDisplayMetrics().density;
            int width=source.screenWidth,height=source.screenHeight;
            int w=DockCrop.taskWidth(width,d),h=DockCrop.taskHeight(height,d);
            DockLaunch plan=DockLaunch.plan(task,-1,width,height,d,(width-w)/2,(height-h)/2,
                    w,h,source.rotation,SystemClock.elapsedRealtime(),source);
            if (plan!=null) early=CardBridge.begin(originChip,plan,source,mode);
        } catch (Throwable unsupported) { /* keep the normal callback path */ }
    }

    void launchCovered(int corner) {
        if (start!=0) return;
        start=SystemClock.uptimeMillis();
        lifted(corner);
        OverviewEntry.stage(2048,"prepared switch");
        finish();
    }
    private void finish() {
        finishing=true;
        try {
            if (valid(false)) {
                OverviewEntry.stage(4096,"finish overview");
                if (side>=0 && source==null) ShellEntry.liftPhase(4);
                callMethod(overview,"finishRecentsAnimation",true,false,(Runnable)this::open);
                // Do not compete with the task launch for the window manager.
                // A synchronous finish has already passed this opportunity.
                if (host==null && side==1 && source==null && "clover".equals(android.os.Build.DEVICE)) {
                    try {
                        LiftSnapshot tile=OverviewEntry.cover(card);
                        if (tile!=null) tile.prepareInput(this,task);
                    } catch (RuntimeException | LinkageError unavailable) { /* prepare after HOME */ }
                }
                return;
            }
        } catch (Throwable error) { ShellEntry.report(error); }
        if (early!=null) early.abortStage();
    }
    private long selection;
    private Object host;
    private int orientation;

    // Only after Quickstep's own task-id launch returned success. Its
    // freeform shortcut restores the workspace without starting HOME
    // over the new task. A later interaction invalidates this receipt.
    private void workspace(DockLaunch launch) { workspace(launch,null); }

    private void workspace(DockLaunch launch,OverviewGate.GridWait wait) {
        try {
            if (!(host instanceof android.app.Activity owner) || owner.isDestroyed() ||
                    owner.isFinishing() || !(overview instanceof View grid) ||
                    !grid.isAttachedToWindow() || grid.getDisplay()==null ||
                    grid.getDisplay().getDisplayId()!=0 || grid.getDisplay().getRotation()!=orientation ||
                    grid.getRootView()!=owner.getWindow().getDecorView().getRootView()) return;
            Class<?> states=findClass("com.android.launcher3.LauncherState",host.getClass().getClassLoader());
            Object recents=getStaticObjectField(states,"OVERVIEW");
            Object manager=callMethod(host,"getStateManager");
            long now=SystemClock.uptimeMillis();
            OverviewGate.Grid action=OverviewGate.grid(selection,RemoteDock.selection(),now-start,
                    callMethod(manager,"getState")==recents,callMethod(manager,"getCurrentStableState")==recents,
                    (boolean)callMethod(overview,"isSplitSelectionActive"),OverviewEntry.isModal(overview),
                    (boolean)callMethod(overview,"isGestureActive"));
            // The freeform root can become focused one or two launcher
            // traversals after Quickstep's finish callback.  The stock
            // callback may then re-apply OVERVIEW and leave the task grid as
            // a visible background behind the new window.  OS4 clears that
            // stale launcher surface after the root is accepted.  Schedule a
            // bounded post-launch receipt so a late state write cannot
            // resurrect the grid, while a failed launch still keeps the
            // normal Overview rollback.
            if (launch!=null && !homeCleanupScheduled) {
                homeCleanupScheduled=true;
                settleLauncherHome(manager,grid,launch.task);
            }
            // Once WM has confirmed the exact task as a visible freeform
            // root, the remaining Recents animation is only launcher chrome.
            // OS4 leaves the overview surface immediately at this point;
            // keeping it interactive makes the task-view grid flash above
            // the newly opened window and lets a second gesture hit Recents.
            // This proof is stricter than a launch receipt and does not run
            // for a failed or still-fullscreen start.
            if (launch!=null && focusedFreeform(launch.task)) {
                // Focus can precede the first app buffer. Keep the same
                // corner cover as the slower launcher callback below.
                if (side==1 && source==null && selection==RemoteDock.selection()) {
                    try { RemoteDock.pin(launch,OverviewEntry.cover(card)); }
                    catch (Throwable unavailable) { ShellEntry.report(unavailable); }
                }
                Object normal=getStaticObjectField(states,"NORMAL");
                cutOverviewTail(manager,normal);
                finishLauncherHome(manager,overview);
                if (callMethod(manager,"getState")==normal &&
                        callMethod(manager,"getCurrentStableState")==normal)
                    ShellEntry.liftPhase(19);
                return;
            }
            // Once the exact task is already the focused freeform root, the
            // remaining Overview animation is only launcher chrome.  Do not
            // leave the task-view grid interactive over the newly opened
            // window; finish the launcher state immediately on the clover
            // swipe path.  Before this proof, retain the normal gate below.
            if (action==OverviewGate.Grid.UNSETTLED && side>=0 && source==null &&
                    launch!=null && focusedFreeform(launch.task)) action=OverviewGate.Grid.LEAVE;
            if (action==OverviewGate.Grid.KEEP) return;
            if (wait!=null) {
                if (!wait.accept(now,manager,getIntField(getObjectField(manager,"mConfig"),"changeId"),
                        action==OverviewGate.Grid.LEAVE,(boolean)callMethod(manager,"isInTransition"))) return;
                android.util.Log.d("PadFlowLift","grid settled after receipt");
            } else if (action==OverviewGate.Grid.UNSETTLED) {
                if (side>=0 && source==null && grid.isShown() && OverviewEntry.sameTask(card,task))
                    awaitGrid(manager,recents,launch,now);
                return;
            }
            if (launch!=null && side>=0 && source==null) {
                try { RemoteDock.pin(launch,OverviewEntry.cover(card)); }
                catch (Throwable unavailable) { ShellEntry.report(unavailable); }
            }
            if (side>=0 && source==null && "clover".equals(android.os.Build.DEVICE)) {
                // Same destination as returnToHomescreenAfterFreeformShortcut,
                // with no second full-grid animation after the tile has landed.
                Object normal=getStaticObjectField(states,"NORMAL");
                cutOverviewTail(manager,normal);
                if (callMethod(manager,"getState")==normal &&
                        callMethod(manager,"getCurrentStableState")==normal) {
                    ShellEntry.liftPhase(19);
                    if (side==1 && launch!=null && selection==RemoteDock.selection()) {
                        LiftSnapshot tile=OverviewEntry.cover(card);
                        if (tile!=null) tile.listen(this,launch);
                    }
                }
                finishLauncherHome(manager,overview);
            } else callMethod(host,"returnToHomescreenAfterFreeformShortcut");
        } catch (Throwable unavailable) { ShellEntry.report(unavailable); }
    }

    /**
     * The freeform root is already visible and focused at this point. The
     * remaining AnimatorSet is launcher chrome only; cancel it before the
     * non-animated NORMAL state write so Overview cannot paint one more task
     * grid frame above the newly opened window. Failed launches never call
     * this helper and retain the normal rollback animation.
     */
    private static void cutOverviewTail(Object manager,Object normal) {
        try {
            Object config=getObjectField(manager,"mConfig");
            Object current=getObjectField(config,"currentAnimation");
            if (current instanceof AnimatorSet animation && animation.isStarted())
                animation.cancel();
        } catch (Throwable unavailable) {
            // The state manager layout changed; the immediate NORMAL write is
            // still safer than inventing a host-specific animation call.
        }
        callMethod(manager,"goToState",normal,false);
    }

    /**
     * HyperOS/BetterYAMF clears the launcher-owned Overview properties after
     * the freeform root is confirmed.  A plain goToState(NORMAL) can leave a
     * stale RecentsView alpha/freeze flag alive for one more traversal, which
     * is the task-grid flash seen above the new window.  Run the stock state
     * reapplication and hide only the already-finished Overview view; this is
     * never called for a failed launch.
     */
    private static void finishLauncherHome(Object manager,Object overview) {
        try { callMethod(manager,"reapplyState",Boolean.TRUE); }
        catch (Throwable unavailable) { /* optional Launcher3 API */ }
        if (!(overview instanceof View recents)) return;
        try { recents.animate().cancel(); } catch (Throwable ignored) { }
        try { callMethod(recents,"setOverviewStateEnabled",Boolean.FALSE); }
        catch (Throwable unavailable) { }
        try { callMethod(recents,"setOverlayEnabled",Boolean.FALSE); }
        catch (Throwable unavailable) { }
        try { callMethod(recents,"setFreezeViewVisibility",Boolean.FALSE); }
        catch (Throwable unavailable) { }
        try { callMethod(recents,"setContentAlpha",0f); }
        catch (Throwable unavailable) { }
        recents.setVisibility(View.INVISIBLE);
        recents.setAlpha(1f);
        // This hides only the view, not its launcher window. No
        // onWindowVisibilityChanged receipt follows a forced Home cut.
        OverviewEntry.clearGrid(recents.getContext());
    }

    /**
     * Re-apply the BetterYAMF/HyperOS home cleanup only while this exact task
     * is already the visible freeform root.  The short bounded retry covers
     * the WM/Launcher ordering on clover without disabling a later, explicit
     * invocation of Recents.
     */
    private static void settleLauncherHome(Object manager,View grid,int task) {
        final long[] delays={0,16,48,96,180,320,560};
        for (long delay:delays) {
            if (!grid.postDelayed(()->{
                try {
                    if (!grid.isAttachedToWindow() || !focusedFreeform(task)) return;
                    Class<?> states=findClass("com.android.launcher3.LauncherState",
                            grid.getContext().getClassLoader());
                    Object normal=getStaticObjectField(states,"NORMAL");
                    Object recents=getStaticObjectField(states,"OVERVIEW");
                    Object state=callMethod(manager,"getState");
                    Object stable=callMethod(manager,"getCurrentStableState");
                    if ((boolean)callMethod(grid,"isGestureActive")) return;
                    if (state==recents || stable==recents || grid.isShown() ||
                            grid.getVisibility()!=View.INVISIBLE) {
                        cutOverviewTail(manager,normal);
                        finishLauncherHome(manager,grid);
                    }
                } catch (Throwable unavailable) { ShellEntry.report(unavailable); }
            },delay)) break;
        }
    }

    private static boolean focusedFreeform(int task) {
        try {
            Object service=callStaticMethod(findClass("android.app.ActivityTaskManager",null),"getService");
            Object root=callMethod(service,"getFocusedRootTaskInfo");
            return root!=null && getIntField(root,"taskId")==task &&
                    getIntField(root,"displayId")==0 && getIntField(root,"windowingMode")==5 &&
                    getBooleanField(root,"isVisible");
        } catch (Throwable unavailable) { return false; }
    }

    // Quickstep writes mState at animation start, mCurrentStableState at
    // completion. A successful task request can arrive between the writes.
    private void awaitGrid(Object manager,Object recents,DockLaunch launch,long now) {
        Object config=getObjectField(manager,"mConfig");
        if (!(getObjectField(config,"currentAnimation") instanceof AnimatorSet animation)) return;
        OverviewGate.GridWait wait=OverviewGate.GridWait.arm(now,now-start,manager,
                getIntField(config,"changeId"),side>=0 && source==null,
                callMethod(manager,"getTargetState")==recents,animation.isStarted());
        if (wait==null) return;
        if (wait.listen(new Handler(Looper.getMainLooper()),animation,()->workspace(launch,wait)))
            android.util.Log.d("PadFlowLift","await grid transition");
    }

    private void open() {
        try {
            if (side>=0 && source==null) ShellEntry.liftPhase(5);
            if (!valid(true)) return;
            OverviewEntry.stage(8192,"request window");
            View root=card.getRootView();
            int width=root.getWidth(),height=root.getHeight();
            if (width<=0 || height<=0) return;
            float d=card.getResources().getDisplayMetrics().density;
            int w=DockCrop.taskWidth(width,d),h=DockCrop.taskHeight(height,d);
            int l=(width-w)/2,t=(height-h)/2;
            ActivityOptions options=ActivityOptions.makeBasic().setLaunchBounds(new Rect(l,t,l+w,t+h));
            options.setLaunchDisplayId(0);
            callMethod(options,"setLaunchWindowingMode",5);
            Class<?> wrapper=findClass("com.android.systemui.shared.system.ActivityManagerWrapper",
                    card.getClass().getClassLoader());
            Object manager=callStaticMethod(wrapper,"getInstance");
            DockLaunch launch=RemoteDock.arm(task,side,width,height,d,l,t,w,h,
                    card.getDisplay().getRotation(),source);
            selection=RemoteDock.selection();
            orientation=card.getDisplay().getRotation();
            host=callMethod(card,"getContainer");
            if (launch!=null) {
                // A synchronous Binder call can stall the very frame that
                // covers the live tile. Keep view and selection work on main.
                Executor worker=(Executor)getStaticObjectField(findClass("com.android.launcher3.util.Executors",
                        card.getClass().getClassLoader()),"UI_HELPER_EXECUTOR");
                Handler main=new Handler(Looper.getMainLooper());
                Context context=card.getContext();
                if (side>=0 && source==null) ShellEntry.liftPhase(6);
                // clover TaskView.launchWithoutAnimation also suppresses
                // the WM starting window when Quickstep supplies the cover.
                // Only change this request, never global splash policy.
                if (side==1 && source==null && android.os.Build.VERSION.SDK_INT==37 &&
                        "clover".equals(android.os.Build.DEVICE)) {
                    try {
                        LiftSnapshot tile=OverviewEntry.cover(card);
                        // The first serial layout can retire alignment between
                        // the host screenshot switch and its finish callback.
                        // valid(true) has just rechecked this exact container.
                        if (tile==null && serialTile!=null && serialChip.card==card &&
                                launch.coverSlot(task,orientation,width,height,side,SystemClock.elapsedRealtime()) &&
                                !(boolean)callMethod(overview,"isGestureActive") &&
                                serialTile.recoverStatic(serialChip,task,start,launch)) {
                            tile=serialTile;
                            if (coverReports++<4)
                                android.util.Log.d("PadFlowLift","serial cover realigned");
                        }
                        boolean covered=tile!=null && launch.replaceSplash(task,orientation,width,height,side,
                                SystemClock.elapsedRealtime(),tile.readyToCover(launch));
                        if (covered) callMethod(options,"setDisableStartingWindow",true);
                        else if (coverReports++<4) android.util.Log.d("PadFlowLift",
                                "cover unavailable: "+(tile==null ? "released" :
                                        tile.aligned() ? "geometry" : "unaligned"));
                    } catch (RuntimeException | LinkageError unavailable) { /* stock launch */ }
                }
                worker.execute(()->submit(launch,manager,options,main,context));
                RemoteDock.preview(launch,originChip,source,early);
                return;
            }
            if (side>=0) CornerRelay.send(card.getContext(),task,side,true);
            if (!(boolean)callMethod(manager,"startActivityFromRecents",task,options)) {
                RemoteDock.clear();
                Toast.makeText(card.getContext(),"系统未允许该任务以小窗打开",Toast.LENGTH_SHORT).show();
            } else workspace(null);
        } catch (Throwable error) { RemoteDock.clear(); ShellEntry.report(error); }
        finally {
            if (early!=null) early.abortStage();
            early=null;
        }
    }

    private void submit(DockLaunch launch,Object manager,ActivityOptions options,Handler main,Context context) {
        if (side>=0 && source==null) ShellEntry.liftPhase(7);
        if (!RemoteDock.current(launch)) return;
        try {
            if (launch.fresh(SystemClock.elapsedRealtime())) {
                // Don't leave a landing hint for a cancelled or expired launch.
                if (!launch.expanding) CornerRelay.send(context,launch.task,side,true,launch.issued,-1);
                if (side>=0 && source==null) ShellEntry.liftPhase(8);
                if ((boolean)callMethod(manager,"startActivityFromRecents",launch.task,options)) {
                    if (side>=0 && source==null) ShellEntry.liftPhase(9);
                    // Only a confirmed swipe launch may wake the workspace
                    // through an outstanding traversal barrier. Never jump to
                    // the front of the queue or bypass workspace's checks.
                    android.os.Message done=android.os.Message.obtain(main,()->workspace(launch));
                    if (side>=0 && source==null && android.os.Build.VERSION.SDK_INT==37 &&
                            "clover".equals(android.os.Build.DEVICE)) done.setAsynchronous(true);
                    main.sendMessage(done);
                    return;
                }
            }
        } catch (Throwable failure) { ShellEntry.report(failure); }
        main.post(()->{
            if (!RemoteDock.current(launch)) return;
            RemoteDock.clear();
            if (card.isAttachedToWindow() && OverviewEntry.sameTask(card,launch.task))
                Toast.makeText(card.getContext(),"小窗未启动，请重试",Toast.LENGTH_SHORT).show();
        });
    }
}
