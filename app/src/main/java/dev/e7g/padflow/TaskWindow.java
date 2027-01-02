package dev.e7g.padflow;

import android.animation.ValueAnimator;
import android.app.ActivityManager.RunningTaskInfo;
import android.content.pm.ActivityInfo;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.*;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.SparseArray;
import android.view.*;
import static de.robv.android.xposed.XposedHelpers.*;

/** Shell-thread confined. WCT writes only on a completed gesture, never during MOVE. */
final class TaskWindow implements Choreographer.VsyncCallback,CaptionMenu.Owner {
    private final Context context;
    private final Object organizer;
    private final Object decor,displays;
    private RunningTaskInfo currentInfo;
    private final SurfaceControl task;
    private final CompactLayers layers;
    private final SparseArray<TaskWindow> group;
    private final Runnable detach;
    private final SurfaceControl.Transaction frame=new SurfaceControl.Transaction();
    private final Choreographer clock=Choreographer.getInstance();
    private final Handler handler=new Handler(Looper.myLooper());
    private final Motion m;
    private final EdgeSlots slots;
    private final ImeViewport viewport=new ImeViewport();
    private final GripProjection grips=new GripProjection();
    private final ResizeVeil veil=new ResizeVeil();
    private long veilAlarm;
    private final Runnable resumeVeil=()->{
        veilAlarm=0;
        if (veil.wakeAt()!=0) request();
    };
    private final PullTarget pullTarget=new PullTarget();
    private final TitleDrop titleDrop=new TitleDrop();
    private int imeCrop;
    private boolean tabClipped,normalTabReveal;
    private final ShellBubbleEdge bubbleEdge;
    private final FullCaption caption;
    private final BubbleHit bubbleHit=new BubbleHit();
    private final int slop, maxVelocity;
    private final Rect bounds=new Rect(), pending=new Rect(), localCrop=new Rect();
    private Object token;
    private int offsetX, offsetY, rotation=-1, lastZone=-1;
    private GripLayer header, footer, source;
    private CaptionMenu menu;
    private boolean captionAfterDrop;
    private boolean acceptResizePress;
    private ResizePress resizePress;
    private PhoneGrowth growth;
    private SideLanding.Press slidePress;
    private static int slideContacts;
    private long dismissedDown=-1;
    private Motion.Grip grip;
    private Motion.Mode drawn;
    private Object barTransition;
    private BarPose.Drop barDrop;
    private BarPose barPose;
    private final Runnable revealBarGrips=this::revealBarGrips;
    private float lastRadius=-1;
    private final ReleaseVelocity velocity=new ReleaseVelocity();
    private final BarFeedback barFeedback=new BarFeedback();
    private final Runnable settleBar=this::settleBar;
    private boolean barWait;
    private boolean tracking;
    private final MoveLatch latch=new MoveLatch();
    private final MoveLatch.Grab miniGrab=new MoveLatch.Grab();
    private final MoveSample samples=new MoveSample();
    // Use the same Shell looper as input, without waiting behind a view
    // traversal barrier. Other callbacks keep their original ordering.
    private final Handler motionQueue=Handler.createAsync(Looper.myLooper());

    private final Runnable publishMove=this::publishMove;
    private boolean directTouch;
    private EdgeSlots.Room borrowedDrag,borrowedTap;
    private int miniFrames;
    private static int miniReports;
    private float downX,downY;
    private boolean dragged,scheduled,commit,closed,transformed;
    private SlideBatch slide;
    private Object previewToken;
    private boolean returningPull;
    private OpenFocus.Grab grabbed,settledGrab;
    private OpenFocus.Front pressFront;
    private SideArrival.LaunchFrame launchFrame;
    private static int firstPositions,bridges,liftReports;
    private int heldLifts,joinedLifts,promptLifts;
    private final OpenFocus.Start titleStart=new OpenFocus.Start();
    private static int linkedSamples;
    private int linkedDraws,linkedMoves;
    private long linkedLast,linkedGap;
    private FirstStep firstStep;
    private SlideDriver driver;
    private SideLanding.Plan previewPlan;
    private Runnable releasePicker;
    private final Runnable previewTimeout=this::cancelPreview;
    private long slideSent=-1;
    // CLOSE and TO_FRONT can each carry the same obsolete origin. The
    // first correction must not consume the second one's geometry check.
    private long sidebarSent=-1;
    private Object sidebarPartner;
    private SideLanding.Plan sentPlan;
    private final Rect slideFrom=new Rect(),slideTo=new Rect();
    private boolean lastFocused,acceptLateHint=true;
    private final long appearedAt=SystemClock.elapsedRealtime();
    private boolean opening=true;
    private final Object placementKey=new Object();
    private final Rect stable=new Rect();
    private final EnterPose entry=new EnterPose();
    private final FullscreenBridge exitAnimation;
    private final CloseBridge closeAnimation;
    private CloseTrack lead;
    private boolean leadAlpha;
    private final Runnable entryTimeout=this::abortEntry;
    private final Runnable timeout=this::layoutTimeout;
    private final Runnable reconcileRotation=this::settleRotation;
    private final Runnable confirmRotation=this::confirmRotation;
    private final LiveRotation liveRotation;
    private final Runnable settleReopen=()->restoreHome(true);
    private final Runnable afterReopen=()->restoreHome(false);
    private boolean reopening;
    private ReopenPlacement.Target reopenTarget;
    private final Rect corrected=new Rect();
    private final RecentLanding landing=new RecentLanding();
    private final Runnable recentCorner=this::land;
    private final MiniTap miniTap;
    private final Runnable restoreMini=this::restoreTappedMini;
    private void wakeTappedMini() {
        if (handler.post(restoreMini)) {
            handler.removeCallbacks(expireTapWait);
            ShellEntry.liftPhase(52);
        }
    }

    private final Runnable expireTapWait=this::restoreTappedMini;
    private void restoreTappedMini() {
        EdgeSlots.Room loan=borrowedTap;
        if (loan!=null) loan.detach();
        borrowedTap=null;
        if (!allowSingleTap()) return;
        if (loan!=null && miniTap.latest()) {
            // The time limit only cancels the focus request. A timeout
            // never authorizes a reorder, nor does a provisional adoption.
            long age=SystemClock.uptimeMillis()-miniTap.deadline();
            if (age>=0 && age<RecentLanding.Stage.TTL) {
                if (!loan.finished && loan.observe(this::wakeTappedMini)) {
                    if (handler.postAtTime(expireTapWait,miniTap.deadline()+RecentLanding.Stage.TTL)) {
                        borrowedTap=loan;
                        ShellEntry.liftPhase(53);
                        return;
                    }
                    loan.detach();
                }
                if (loan.landed) selectAfterLanding(loan.owner);
            }
        }
        if (loan!=null) ShellEntry.liftPhase(54);
        toggleCompact(miniTap.deadline());
    }

    // Only move an existing, visible, independent mini above the exact
    // incoming root. A TO_FRONT transition would reset its leash to the
    // normal bounds before the tap animation even starts.
    private void selectAfterLanding(EdgeSlots.Advance owner) {
        try {
            TaskWindow front=group.get(owner.id());
            int displayRotation=context.getDisplay().getRotation();
            int user=m.slotUser;
            if (front==null || front==this || !owner.token().equals(front.token) ||
                    group.get(currentInfo.taskId)!=this || !OrderWriter.supported(organizer) ||
                    user!=owner.stage().user() || rotation!=owner.stage().rotation() ||
                    rotation!=front.rotation || rotation!=displayRotation ||
                    slots.keyboardTop()!=Integer.MAX_VALUE || !pending.isEmpty() || entry.active() ||
                    drawn!=Motion.Mode.MINI || front.m.mode!=Motion.Mode.MINI ||
                    lastFocused || !front.lastFocused || !aboveRecents(user) || !front.aboveRecents(user) ||
                    !liveBounds(false) || !front.liveBounds(true)) return;
            Object wct=newInstance(findClass("android.window.WindowContainerTransaction",null));
            callMethod(wct,"reorder",token,true);
            callMethod(organizer,"applyTransaction",wct);
            ShellEntry.liftPhase(51);
        } catch (RuntimeException | LinkageError unavailable) { ShellEntry.report(unavailable); }
    }
    private boolean allowSingleTap() {
        return miniTap.pending() && m.mode==Motion.Mode.MINI && source==null;
    }

    TaskWindow(Context context,Object organizer,Object decor,Object displays,SurfaceControl task,EdgeSlots slots,
               MiniTap.Group taps,ShellBubbleEdge bubbleEdge,FullCaption caption,FullscreenBridge exitAnimation,
               CloseBridge closeAnimation,CompactLayers layers,SparseArray<TaskWindow> group,Runnable detach) {
        this.group=group;
        this.layers=layers;
        this.exitAnimation=exitAnimation;
        this.closeAnimation=closeAnimation;
        this.bubbleEdge=bubbleEdge;
        this.caption=caption;
        this.context=context; this.organizer=organizer; this.task=task; this.detach=detach;
        this.decor=decor; this.displays=displays;
        this.slots=slots;
        m=new Motion(context.getResources().getDisplayMetrics().density,slots);
        liveRotation=m.liveRotation;
        m.stableFront=()->normalForPlacement(true);
        m.projectionChanged=()->{
            if (!closed && header!=null && source==null && !entry.active() &&
                    pending.isEmpty() && !m.departing()) request();
        };
        ViewConfiguration config=ViewConfiguration.get(context);
        miniTap=new MiniTap(taps,config.getScaledDoubleTapSlop());
        arrival=new MiniTap.Arrival(miniTap);
        m.canShift=()->idle() && barTransition==null && !landing.pending() && !miniTap.pending() &&
                m.visualMode()==Motion.Mode.MINI && !m.departing() &&
                getBooleanField(currentInfo,"isVisible") && !locked();
        m.endRoom=()->{ if (driver!=null && driver.track.vertical) stopDriver(); };
        m.slotShifted=()->{
            if (ValueAnimator.areAnimatorsEnabled()) m.resumeMini(System.nanoTime());
            if (!driveRoom()) request();
        };
        slop=config.getScaledTouchSlop();
        maxVelocity=config.getScaledMaximumFlingVelocity();
    }

    SurfaceControl layerTask() { return task; }

    private HostProfile.TitleOrder phonePair;
    private HostProfile.Footprint[] placedGroup;
    private int phoneFocusEpoch;

    // An outside app touch and the next caption touch reach WM along
    // different paths. Shell's last isFocused bit may predate both.
    private TaskWindow phoneFront() {
        if (phonePair==null || (group.size()!=2 && group.size()!=3) || group.get(currentInfo.taskId)!=this ||
                locked() || context.getDisplay().getRotation()!=android.view.Surface.ROTATION_0) return null;
        try {
            Object atm=callStaticMethod(findClass("android.app.ActivityTaskManager",null),"getService");
            Object root=callMethod(atm,"getFocusedRootTaskInfo");
            if (root==null || getIntField(root,"displayId")!=0 || getIntField(root,"userId")!=0 ||
                    !(boolean)callMethod(root,"isFreeform") || !getBooleanField(root,"isVisible") ||
                    (boolean)callMethod(root,"hasParentTask")) return null;
            TaskWindow front=group.get(getIntField(root,"taskId"));
            if (front==null || front.phonePair!=phonePair || !front.token.equals(getObjectField(root,"token")))
                return null;
            return front;
        } catch (RuntimeException | LinkageError unavailable) { return null; }
    }

    // Only a completed tap that skipped reorder at DOWN can do this.
    // Do not add a focus query to title moves, or replay an issued reorder.
    private boolean correctTitleTap() {
        if (phonePair==null || !phonePair.loss(currentInfo.taskId,SystemClock.uptimeMillis())) return false;
        return restoreTitleFocus();
    }

    private boolean restoreTitleFocus() {
        try {
            TaskWindow front=phoneFront();
            if (front==null || phoneHomePeer(true)==null) return false;
            if (front==this) return true;
            if (front.phoneHomePeer()==null) return false;
            reorderPhone();
            android.util.Log.d("PadFlowSwipe","paired title focus corrected");
            return true;
        } catch (Throwable failure) {
            ShellEntry.report(failure);
            return false;
        }
    }

    private void reorderPhone() {
        Object wct=newInstance(findClass("android.window.WindowContainerTransaction",null));
        callMethod(wct,"reorder",token,true);
        callMethod(organizer,"applyTransaction",wct);
    }

    Rect phoneHomePeer() { return phoneHomePeer(false); }
    Rect phoneHomePeer(int from) { return phoneHomePeer(false,from); }

    // SparseArray is sorted by task id, independent of focus/Z order.
    // A changed neighbour must get a fresh column calculation.
    private HostProfile.Footprint[] phoneGroup() {
        int size=group.size();
        if (size<1 || size>3 || group.get(currentInfo.taskId)!=this) return null;
        var homes=new HostProfile.Footprint[size];
        for (int i=0;i<size;i++) {
            TaskWindow w=group.valueAt(i);
            if (w.closed || w.header==null || w.m.slotUser!=m.slotUser ||
                    !getBooleanField(w.currentInfo,"isVisible") || w.bounds.isEmpty()) return null;
            homes[i]=PhoneReturn.footprint(group.keyAt(i),w.bounds);
        }
        return homes;
    }

    private void spreadPhoneHomes(int id) {
        int size=group.size();
        if (size<2 || size>3 || group.get(id)!=this || slots.keyboardTop()!=Integer.MAX_VALUE) return;
        var homes=new HostProfile.Footprint[size];
        boolean grouped=phonePair!=null;
        for (int i=0;i<size;i++) {
            TaskWindow w=group.valueAt(i);
            if (!w.raised || w.m.slotUser!=0 || w.slots!=slots ||
                    !w.idle() || w.exiting || w.m.mode!=Motion.Mode.NORMAL || w.offsetX!=0 ||
                    w.offsetY!=0 || w.viewport.adjusted || !getBooleanField(w.currentInfo,"isVisible")) return;
            grouped&=w.phonePair==phonePair;
            homes[i]=PhoneReturn.footprint(group.keyAt(i),w.bounds);
        }
        // A rotated TO_FRONT has no shared Home finish. Admit an exact
        // portrait layout for projection only, never for focus or Z order.
        if (!grouped) {
            boolean matched=false;
            for (int i=0;i<size && !matched;i++) {
                int minimum=PhoneReturn.minimumHeight(group.valueAt(i).currentInfo,m.density);
                matched=HostProfile.PhoneLanding.returned(Math.round(m.displayHeight),
                        Math.round(m.displayWidth),m.density,minimum,homes[i],homes[(i+1)%size],
                        size==3 ? homes[(i+2)%size] : null);
            }
            if (!matched) return;
        }
        m.fit.spreadPhone(m,id,homes);
    }

    private Rect phoneHomePeer(boolean refocus) {
        return phoneHomePeer(refocus,0);
    }

    private Rect phoneHomePeer(boolean refocus,int from) {
        if (!idle(refocus) || exiting || rotation!=from || !raised || !m.atHome() ||
                (from==0 && m.fit.active()) ||
                m.mode!=Motion.Mode.NORMAL || viewport.adjusted || (!refocus && menu!=null) || barTransition!=null ||
                offsetX!=0 || offsetY!=0 || veil.visible() || cover.active()) return null;
        RunningTaskInfo live=liveVisibleTask();
        if (!sameBounds(live) || getIntField(live,"userId")!=0) return null;
        Object cfg=getObjectField(getObjectField(live,"configuration"),"windowConfiguration");
        return (boolean)callMethod(cfg,"isAlwaysOnTop") ? new Rect(bounds) : null;
    }

    // WM can already focus the new root while Shell's finish surface still
    // routes overlapping touches to the previous root. Reconcile only this
    // confirmed contiguous group on arrival and on a real change of focus.
    // An open title menu must not prevent the first switch back.
    private void orderPhoneGroup(int id,Rect target,boolean refocus) {
        int count=group.size();
        if ((count!=2 && count!=3) || group.get(id)!=this) return;
        TaskWindow[] members=new TaskWindow[count];
        int[] peers=new int[count-1];
        var pair=phonePair;
        for (int i=0,j=0;i<count;i++) {
            members[i]=group.valueAt(i);
            if (group.keyAt(i)!=id) peers[j++]=group.keyAt(i);
            if (refocus && (pair==null || members[i].phonePair!=pair)) return;
        }
        int epoch=phoneFocusEpoch;
        long at=SystemClock.uptimeMillis();
        Rect expected=new Rect(target);
        CompactLayers.preview(handler,roots->{
            try {
                var order=CompactLayers.Root.phoneOrder(roots,id,peers);
                if (order==null || SystemClock.uptimeMillis()-at>200 || group.size()!=count ||
                        epoch!=phoneFocusEpoch || phonePair!=pair || locked() || !lastFocused) return;
                for (int i=0;i<count;i++) {
                    if (members[i]!=group.valueAt(i)) return;
                    var root=order[i];
                    TaskWindow member=group.get(root.id());
                    if (member==null || !member.matchesRoot(root) || member.lastFocused!=root.focused() ||
                            (refocus && member.phonePair!=pair)) return;
                    Rect current=member.phoneHomePeer(refocus && member==this);
                    if (current==null || (member==this && !expected.equals(current))) return;
                }
                try (SurfaceControl.Transaction tx=new SurfaceControl.Transaction()) {
                    for (var r:order) tx.setLayer(group.get(r.id()).task,r.rank());
                    tx.apply();
                }
                if (!refocus) {
                    var shared=new HostProfile.TitleOrder();
                    for (var member:members) member.phonePair=shared;
                }
                android.util.Log.d("PadFlowSwipe",refocus ? "paired focus order" : "paired surface order");
            } catch (Throwable unavailable) { ShellEntry.report(unavailable); }
        });
    }

    boolean compactCandidate() {
        return !closed && header!=null && m.mode!=Motion.Mode.NORMAL && !m.departing();
    }

    boolean frontCandidate() {
        return !closed && header!=null && lastFocused && m.mode==Motion.Mode.NORMAL;
    }

    boolean focusedMini() {
        return !closed && lastFocused && m.mode==Motion.Mode.MINI && !m.departing();
    }

    boolean landingOwner(CompactLayers.Root root,int user) {
        int displayRotation=context.getDisplay().getRotation();
        return raised && root.user()==user && matchesRoot(root) && root.focused()==lastFocused &&
                idle() && !cover.active() && !m.departing() && !landing.pending() &&
                barTransition==null && !exiting && offsetX==0 && offsetY==0 &&
                rotation==displayRotation && aboveRecents(user);
    }

    boolean matchesRoot(CompactLayers.Root root) {
        return token!=null && token.equals(root.token()) && root.user()==m.slotUser;
    }

    CompactOrder.Node orderNode(CompactLayers.Root root) {
        if (!(compactCandidate() || frontCandidate()) || !task.isValid() || !matchesRoot(root) ||
                !root.eligible() || lastFocused!=root.focused() ||
                offsetX!=0 || offsetY!=0 || barTransition!=null || entry.active() || locked()) return null;
        return new CompactOrder.Node(m.slotUser,rotation,root.rank(),compactCandidate(),lastFocused);
    }

    // Reuse only our own confirmed pure translation. updateDots already
    // handles contrast and focus; don't interrupt its fade with layoutFor.
    private boolean reuseGrips(Rect next,int r,int ox,int oy,int user) {
        return drawn==Motion.Mode.NORMAL && header!=null && footer!=null && source==null &&
                pending.equals(next) && !bounds.equals(next) && rotation==r && user==m.slotUser &&
                next.width()==bounds.width() && next.height()==bounds.height() &&
                ox==0 && oy==0 && offsetX==0 && offsetY==0 && !entry.active() &&
                !landing.pending() && barTransition==null && barPose==null && lead==null &&
                imeCrop==0 && !viewport.adjusted && slots.keyboardTop()==Integer.MAX_VALUE &&
                stable.left==m.left && stable.top==m.top && stable.right==m.right && stable.bottom==m.bottom &&
                m.translationOnly() && !m.fit.active() && grips.nativeAt(next.width(),next.height()) &&
                header.reusable(m) && footer.reusable(m);
    }

    boolean update(RunningTaskInfo info) { return update(info,null,null); }

    boolean update(RunningTaskInfo info,SideBridge arrivals,CornerTicket initial) {
        if (closed || !ShellEntry.eligible(info) || !task.isValid()) return false;
        Object current=getObjectField(info,"token");
        if (current==null || (token!=null && !current.equals(token))) return false;
        token=current;
        currentInfo=info;
        if (getBooleanField(info,"isVisible")) handler.removeCallbacks(deferredMiniHide);
        boolean focused=getBooleanField(info,"isFocused");
        boolean focusChanged=lastFocused!=focused;
        lastFocused=focused;
        if (focusChanged) phoneFocusEpoch++;
        // A new ordinary app can cover an already-unfocused mini without
        // delivering a second focusChanged callback to that mini. Repair the
        // compact root from the real focused-root receipt as part of this
        // task-info turn; the helper is bounded and coalesced below.
        repairMiniForExternalRoot(focusChanged);
        if (focusChanged) { slots.refreshRail(); layers.schedule(); }
        if (!focused) pullTarget.release();
        if (!focused && focusChanged) {
            if (phonePair!=null && group.size()==2 && header!=null && source==header &&
                    grip==Motion.Grip.MOVE && tracking && !dragged && m.mode==Motion.Mode.NORMAL)
                phonePair.duringPress(currentInfo.taskId,SystemClock.uptimeMillis());
            if (expiredMini!=null) retryMini();
            // A parked single window just lost focus. Warm only the idle
            // receiver here, never resolve a target or submit an order.
            if (hasTab() && idle() && group.size()==1 && getBooleanField(info,"isVisible") &&
                    OrderWriter.supported(organizer)) OrderWriter.warm();
            if (header!=null) header.releaseMiniPress();
            if (arrivalQueued) cancelTap();
            discardArrival();
            clearLayoutPress();
            m.discardHeldTap();
            captionAfterDrop=false;
            if (menu==null || menu.closing() || !correctTitleTap()) hideCaption();
            titleStart.clear();
            if (source==header && header!=null && (directTouch || titleDrop.waiting())) {
                // A preview grab can precede the notification OPEN focus
                // transfer. A real subsequent drag may finish its DOWN request.
                if (directTouch && grabbed!=null && grabbed.deferFront(SystemClock.elapsedRealtime()))
                    titleDrop.waitForFocus();
                else titleDrop.clear();
                directTouch=false;
                if (latch.armed()) motionQueue.removeCallbacks(publishMove);
                if (latch.dirty()) request();
                latch.reset();
                samples.reset();
                header.hint(lastZone=Motion.FREE);
            }
            if (source==footer && grip==Motion.Grip.BAR && header!=null) {
                clearBar();
                request();
            }
            // A mini must remain visible above the newly focused app. The
            // first focus transition normally raised it already, but an
            // external OPEN can arrive in the same Shell turn and overwrite
            // that WCT. Retry only for a settled, visible mini; never
            // reorder or focus the task from this callback.
            if (m.mode==Motion.Mode.MINI && !m.animating() && !m.departing()) {
                // HyperOS commits the newly focused task in a later Shell
                // turn.  A single post can therefore be overwritten by that
                // commit.  Use two bounded, coalesced checks: the first is
                // immediate, the second is only a hand-off repair.  Neither
                // check changes focus or reorders the task.
                handler.removeCallbacks(keepMiniAbove);
                handler.post(keepMiniAbove);
                handler.postDelayed(keepMiniAbove,96);
                handler.postDelayed(keepMiniAbove,192);
                handler.postDelayed(keepMiniAbove,320);
            }
        }
        // Hidden tasks can have empty bounds while switching desktops.
        if (!getBooleanField(info,"isVisible")) {
            // A newly focused fullscreen app can report the old mini as
            // hidden for one Shell turn while the AOT transaction is being
            // committed. Releasing its surface here makes the mini appear to
            // fly away. Keep the settled mini through that short hand-off;
            // the delayed path still releases a genuinely hidden task.
            if (m.mode==Motion.Mode.MINI && !m.departing() && !exiting && header!=null) {
                handler.removeCallbacks(deferredMiniHide);
                handler.post(keepMiniAbove);
                handler.postDelayed(keepMiniAbove,96);
                handler.postDelayed(keepMiniAbove,192);
                handler.postDelayed(keepMiniAbove,320);
                handler.postDelayed(deferredMiniHide,MINI_HANDOFF_MS);
                return true;
            }
            exiting=false;
            switchHome=null;
            if (header!=null) {
                boolean minimized=m.departing() && !pending.isEmpty();
                liveRotation.reset();
                stop(); resetTask(); releaseGrips();
                layers.schedule();
                if (minimized) m.hide();
                else m.suspend();
            }
            return true;
        }
        Configuration cfg=(Configuration)getObjectField(info,"configuration");
        Object window=getObjectField(cfg,"windowConfiguration");
        Rect next=(Rect)callMethod(window,"getBounds");
        Point pos=(Point)getObjectField(info,"positionInParent");
        Object layout=callMethod(displays,"getDisplayLayout",0);
        if (layout==null) return false;
        int r=getIntField(layout,"mRotation");
        if (next.isEmpty() || next.width()<180*m.density || next.height()<140*m.density) return false;
        int ox=pos==null ? 0 : pos.x-next.left;
        int oy=pos==null ? 0 : pos.y-next.top;
        ShellEntry.stableBounds(layout,stable);
        if (stable.isEmpty()) return false;
        veil.bind(context,info,getIntField(info,"userId"),handler,task,this::veilReady);
        boolean night=(cfg.uiMode&Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES;
        if (header!=null) header.updateDots(info.taskDescription,night,focused);
        if (header==null && !raised && ShellEntry.phone() &&
                (boolean)callMethod(window,"isAlwaysOnTop") && PhoneReturn.takeRaise(token,next)) {
            raised=true;
            android.util.Log.d("PadFlowSwipe","owned paired raise");
            if (r==0) orderPhoneGroup(info.taskId,next,false);
        } else if (phonePair!=null && focusChanged && focused && raised && r==0 && !exiting) {
            orderPhoneGroup(info.taskId,next,true);
        }
        if (!raised && focused && (header==null || focusChanged) && !exiting) {
            handler.removeCallbacks(raiseVisible);
            handler.post(raiseVisible);
        }
        if (focused && focusChanged && header!=null) slots.show(m,true);
        // Position-only acknowledgement while the same window is leaving.
        // Keep its projected pose AND its normal restore point. Do not
        // consume a rotation, focus change, IME adjustment or resize here.
        if (switchHome!=null && exiting && !focusChanged && !focused && ox==0 && oy==0 &&
                switchHome.staged(next.left,next.top,next.width(),next.height(),r,
                        SystemClock.elapsedRealtime()) && stable.left==m.left && stable.top==m.top &&
                stable.right==m.right && stable.bottom==m.bottom && canStageSwitch()) {
            android.util.Log.d("PadFlowLift","quick alignment acknowledged");
            return true;
        }
        // No late rollback across a new layout or a fresh interaction.
        if (switchHome!=null && (focusChanged || !switchHome.original(next.left,next.top,
                next.width(),next.height(),r))) switchHome=null;
        if (header!=null && bounds.equals(next) && offsetX==ox && offsetY==oy && r==rotation &&
                stable.left==m.left && stable.top==m.top && stable.right==m.right && stable.bottom==m.bottom) {
            scheduleCorner(false);
            if (focusChanged && idle() && (m.mode!=Motion.Mode.NORMAL || m.fit.active() ||
                    viewport.adjusted || slots.keyboardTop()!=Integer.MAX_VALUE) && !locked()) request();
            return true;
        }
        boolean reuse=reuseGrips(next,r,ox,oy,getIntField(info,"userId"));
        boolean firstVisible=header==null;
        cancelReopen();
        boolean wasTransformed=transformed;
        boolean showAfterAck=captionAfterDrop && pending.equals(next) && r==rotation && focused;
        // A freeform launch can leave a fixed crop on clover's task leash.
        // WCT changes the app's frame but not that crop. Only take ownership
        // on acknowledgement of our own size change, never during a Shell
        // transition, an unrelated relayout, or a position-only commit.
        boolean resizeAck=header!=null && r==rotation && !entry.active() &&
                pending.equals(next) && (bounds.width()!=next.width() || bounds.height()!=next.height());
        // Keep the existing projected grips and real press tracker until the
        // matching Shell reply. A different layout goes through immediately.
        if (resizeAck && growth!=null && focused && ox==0 && oy==0 &&
                slots.keyboardTop()==Integer.MAX_VALUE && stable.left==m.left && stable.top==m.top &&
                stable.right==m.right && stable.bottom==m.bottom) {
            growth.layout=info;
            return true;
        }
        ResizePress held=resizeAck && focused && ox==0 && oy==0 ? resizePress : null;
        boolean follow=held!=null && held.translating() && ShellEntry.phone();
        SideLanding.Press arriving=slidePress!=null && r==rotation && ox==0 && oy==0 &&
                pending.equals(next) && pending.equals(slideTo) && bounds.equals(slideFrom) &&
                m.slotUser==getIntField(info,"userId") ? slidePress : null;
        if (rotation!=-1 && rotation!=r) cancelCorner();
        veil.layoutChanged(resizeAck);
        if (lead!=null) closeAnimation.cancel(info.taskId);
        stopGesture();
        bounds.set(next); offsetX=ox; offsetY=oy; rotation=r;
        m.slotUser=getIntField(info,"userId");
        m.slotRotation=r;
        // Local to this initial install. A real commit can arrive during
        // either host constructor or setView; never wait or post a poll.
        SideBridge mounting=firstVisible && ox==0 && oy==0 && barTransition==null ? arrivals : null;
        boolean staged=firstVisible && standby!=null;
        if (firstVisible && !staged) createGrips(info,mounting,night,focused,null);
        if (m.fit.hasPlacement() && (placedGroup==null ||
                !java.util.Arrays.equals(placedGroup,phoneGroup()))) m.fit.forgetPlacement();
        m.sync(stable.left,stable.top,stable.right,stable.bottom,
                bounds.width(),bounds.height(),bounds.left,bounds.top,
                getIntField(layout,"mWidth"),getIntField(layout,"mHeight"));
        if (!m.fit.hasPlacement()) placedGroup=null;
        // The first freeform notification can arrive with portrait bounds
        // while Shell still has the old landscape layout. Its fit is not
        // the transform of the outgoing fullscreen buffer.
        boolean projecting=m.fit.active() && (r==1 || r==3) && ShellEntry.phone() &&
                PhoneReturn.projectingTurn(token,bounds,r);
        if (!projecting && (r==1 || r==3) && m.fit.active() && ShellEntry.phone()) spreadPhoneHomes(info.taskId);
        if (!reuse || !m.atHome() || m.fit.active()) drawn=null;
        if (initial!=null && firstVisible && acceptLateHint && initial.deliver(info.taskId,
                appearedAt,SystemClock.elapsedRealtime(),landing)) acceptLateHint=false;
        if (firstVisible && landing.lifted() && barTransition==null && ox==0 && oy==0 &&
                m.atHome() && !m.fit.active() && slots.keyboardTop()==Integer.MAX_VALUE &&
                !(boolean)callMethod(info,"hasParentTask") && !locked() &&
                bounds.width()==DockCrop.taskWidth(Math.round(m.displayWidth),m.density) &&
                bounds.height()==DockCrop.taskHeight(Math.round(m.displayHeight),m.density) &&
                handler.postDelayed(expireArrival,360)) arrivingSide=landing.swipeSide();
        if (staged) {
            GripLayer ready=takeStandby();
            createGrips(info,mounting,night,focused,ready);
        }
        if (resizeAck) {
            localCrop.set(0,0,bounds.width(),bounds.height());
            frame.setCrop(task,localCrop);
        }
        // Rebase before the first new-buffer paint, even if a stationary
        // finger will never generate a second MOVE after acknowledgement.
        follow=follow && idle() && m.atHome() && !m.fit.active() && !locked() &&
                !viewport.adjusted && imeCrop==0 && slots.keyboardTop()==Integer.MAX_VALUE;
        if (follow) {
            if (held.released()) m.beginMove();
            else beginGrip(header,Motion.Grip.MOVE);
            m.drag(Motion.Grip.MOVE,held.dx,held.dy);
        }
        // A layout acknowledgement can replace the task's corner even
        // when its size is unchanged. The cache belongs to the previous
        // layout. Reassert once in the existing frame, not on every MOVE.
        lastRadius=-1;
        // Don't overwrite Shell's launch transition. Only reset a transform that we own.
        paint(wasTransformed || m.mode!=Motion.Mode.NORMAL || (m.fit.active() && !projecting),null,false,mounting);
        if (firstVisible && ShellEntry.phone() && ox==0 && oy==0)
            checkPhoneCaption(projecting);
        if (firstVisible && arrivingSide>=0) ShellEntry.liftPhase(14);
        if (ox==0 && oy==0 && !(boolean)callMethod(info,"hasParentTask")) {
            if (firstVisible && ShellEntry.phone() && ReopenPlacement.outside(m)) {
                // Home may already have rotated before this first appearance;
                // there is no earlier freeform position to restore on chiron.
                handler.removeCallbacks(reconcileRotation);
                handler.postDelayed(reconcileRotation,520);
            } else if (firstVisible && ReopenPlacement.outside(m)) {
                // Hidden/detached tasks can miss the entire rotation. The
                // transition observer can also run before listener registration.
                reopening=handler.postDelayed(settleReopen,660);
            } else slots.reopen.remember(info.taskId,token,m);
        }
        scheduleCorner(true);
        if (arriving!=null && landed(sentPlan) && idle() && m.atHome() &&
                slideContactAllowed() && arriving.acknowledge(sentPlan)) slidePress=arriving;
        if (follow && held.released()) {
            if (m.x!=bounds.left || m.y!=bounds.top) finish(Motion.Action.COMMIT);
        } else if (follow || (held!=null && !held.released() && idle() && !locked() &&
                m.mode==Motion.Mode.NORMAL && !viewport.adjusted && imeCrop==0 &&
                slots.keyboardTop()==Integer.MAX_VALUE)) {
            if (held.moved || held.grip!=Motion.Grip.MOVE) veil.interruptDraw();
            if (!follow) beginGrip(held.grip==Motion.Grip.MOVE ? header : footer,held.grip);
            downX=held.x;
            downY=held.y;
            dragged=held.moved;
            tracking=grip==Motion.Grip.MOVE && !held.mouse;
            if (tracking) velocity.sample(held.down,downX,downY);
            if (android.util.Log.isLoggable("PadFlowPlace",android.util.Log.DEBUG))
                android.util.Log.d("PadFlowPlace","resize contact resumed "+grip);
        } else if (showAfterAck) captionClick();
        return true;
    }

    private static boolean flexible(RunningTaskInfo info) {
        try {
            if (!getBooleanField(info,"isResizeable") || !getBooleanField(info,"supportsMultiWindow"))
                return false;
            ActivityInfo top=(ActivityInfo)getObjectField(info,"topActivityInfo");
            if (top==null) return false;
            switch (top.screenOrientation) {
                case ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED:
                case ActivityInfo.SCREEN_ORIENTATION_USER:
                case ActivityInfo.SCREEN_ORIENTATION_FULL_USER:
                case ActivityInfo.SCREEN_ORIENTATION_SENSOR:
                case ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR:
                    break;
                default: return false;
            }
            Object compat=getObjectField(info,"appCompatTaskInfo");
            return compat!=null && !(boolean)callMethod(compat,"isTopActivityLetterboxed") &&
                    !(boolean)callMethod(compat,"isTopActivityInSizeCompat");
        } catch (RuntimeException | LinkageError unsupported) {
            return false;
        }
    }

    private boolean rotationReady(Object owner,int from,Object wct,boolean front) {
        if (owner!=displays || rotation!=from || reopening || barTransition!=null ||
                lastFocused!=front || !placementCandidate(true) || locked()) return false;
        if (((java.util.Map<?,?>)callMethod(wct,"getChanges")).containsKey(callMethod(token,"asBinder")))
            return false;
        return liveBounds(front);
    }

    private boolean liveBounds(boolean front) {
        return sameBounds(liveTask(front));
    }

    private ViewGroup phoneRow;
    private View[] phoneHidden;

    private HostProfile.PhoneTitle phoneTitle() {
        try {
            Object caption=((SparseArray<?>)getObjectField(decor,"mWindowDecorByTaskId")).get(currentInfo.taskId);
            return stylePhoneTitle(caption);
        } catch (Throwable incompatible) { return null; }
    }

    // Preserve the caption inset, parent drag listener and layout.
    // Check the full row before making any button non-interactive.
    private HostProfile.PhoneTitle stylePhoneTitle(Object caption) {
        if (m.slotUser!=0 || !task.isValid()) return null;
        try {
            if (caption==null || !caption.getClass().getName().equals(
                    "com.android.wm.shell.windowdecor.CaptionWindowDecoration") ||
                    !(getObjectField(caption,"mTaskSurface") instanceof SurfaceControl leash) ||
                    !leash.isValid() || !(boolean)callMethod(task,"isSameSurface",leash) ||
                    !(getObjectField(getObjectField(caption,"mResult"),"mRootView")
                            instanceof android.widget.LinearLayout row) ||
                    row.getOrientation()!=android.widget.LinearLayout.HORIZONTAL ||
                    row.getLayoutDirection()!=View.LAYOUT_DIRECTION_LTR || row.getVisibility()!=View.VISIBLE ||
                    row.getChildCount()!=5 || row.getPaddingLeft()!=0 || row.getPaddingRight()!=0) return null;
            int stride=0;
            for (int i=0;i<5;i++) {
                View v=row.getChildAt(i);
                if (!(v.getLayoutParams() instanceof android.widget.LinearLayout.LayoutParams lp) ||
                        v.getVisibility()==View.GONE) return null;
                if (i==1) {
                    if (!(v instanceof android.widget.Space) || lp.weight<=0) return null;
                    continue;
                }
                if (!(v instanceof android.widget.Button) || v.getId()==View.NO_ID ||
                        !HostProfile.phoneButton(i,v.getResources().getResourceEntryName(v.getId())) ||
                        lp.weight!=0 || lp.width<=0 ||
                        lp.leftMargin<0 || lp.rightMargin<0) return null;
                int size=lp.width+lp.leftMargin+lp.rightMargin;
                if (i!=0 && size!=stride) return null;
                stride=size;
            }
            HostProfile.PhoneTitle title=HostProfile.PhoneTitle.fit(bounds.width(),stride,m.density,m.fit.zoom);
            if (title!=null) hidePhoneButtons(row);
            return title;
        } catch (Throwable incompatible) { return null; }
    }

    // Rotation or a theme change can replace the caption without
    // replacing the task or relaying out the PadFlow grip.
    void refreshPhoneTitle(Object caption,RunningTaskInfo info) {
        if (closed || header==null || handler.getLooper()!=Looper.myLooper() ||
                !token.equals(getObjectField(info,"token")) || !ShellEntry.eligible(info) ||
                getIntField(info,"userId")!=0) return;
        if (stylePhoneTitle(caption)!=null && header.title==null && drawn==Motion.Mode.NORMAL) {
            // A rotation can publish the native row after the first grip
            // layout. Wait for relayout to finish before consulting its map.
            Object owner=header;
            handler.post(()->{
                if (closed || owner!=header || exiting || group.get(info.taskId)!=this) return;
                try { latePhoneTitle(); }
                catch (Throwable unavailable) { ShellEntry.report(unavailable); }
            });
        }
    }

    private void hidePhoneButtons(ViewGroup row) {
        if (phoneHidden!=null && phoneRow!=row) restorePhoneButtons();
        if (phoneHidden==null) {
            phoneRow=row;
            phoneHidden=new View[5];
        }
        for (int i=0;i<5;i++) {
            if (i==1) continue;
            View v=row.getChildAt(i);
            if (v.getVisibility()!=View.VISIBLE) continue;
            phoneHidden[i]=v;
            v.setVisibility(View.INVISIBLE);
        }
    }

    private void restorePhoneButtons() {
        if (phoneHidden==null) return;
        for (View v:phoneHidden)
            if (v!=null && v.getParent()==phoneRow && v.getVisibility()==View.INVISIBLE)
                v.setVisibility(View.VISIBLE);
        phoneHidden=null;
        phoneRow=null;
    }

    private void latePhoneTitle() {
        if (header.title==null && idle() && drawn==Motion.Mode.NORMAL && menu==null && phoneTitle()!=null) {
            drawn=null;
            paint(false);
        }
    }

    // A no-root TO_FRONT can be aborted after the organizer has already
    // changed mode. The observer then has no Change from which to create the
    // caption or restore the parent position. Reconcile only a missing decor
    // after Shell is idle, never replace an existing caption or replay OPEN.
    private void checkPhoneCaption(boolean turning) {
        try {
            SparseArray<?> captions=(SparseArray<?>)getObjectField(decor,"mWindowDecorByTaskId");
            int id=currentInfo.taskId;
            if (captions.get(id)!=null && !turning) return;
            Object owner=header;
            Rect initial=new Rect(bounds);
            int orientation=rotation;
            java.util.function.LongConsumer reconcile=readyAt->{
                try {
                    if (!idle() || owner!=header || group.get(id)!=this ||
                            !lastFocused || exiting || menu!=null || (turning ? rotation!=0 : rotation!=orientation) ||
                            !bounds.equals(initial) || offsetX!=0 || offsetY!=0 || !m.atHome() ||
                            m.mode!=Motion.Mode.NORMAL || viewport.adjusted || slots.keyboardTop()!=Integer.MAX_VALUE ||
                            SystemClock.elapsedRealtime()-readyAt>1000 || locked()) return;
                    if (captions.get(id)!=null) { latePhoneTitle(); return; }
                    RunningTaskInfo live=liveTask(true);
                    if (!sameBounds(live) || getIntField(live,"userId")!=0 ||
                            !(getObjectField(live,"positionInParent") instanceof Point pos) ||
                            !pos.equals(initial.left,initial.top) ||
                            !(boolean)callMethod(decor,"shouldShowWindowDecor",live)) return;
                    try (SurfaceControl.Transaction show=new SurfaceControl.Transaction();
                         SurfaceControl.Transaction finish=new SurfaceControl.Transaction()) {
                        callMethod(decor,"onTaskChanging",live,task,show,finish);
                        if (captions.get(id)==null) return;
                        // A fullscreen leash has no task clip. Without it the
                        // modal app would still intercept taps outside its frame.
                        show.merge(finish).setPosition(task,pos.x,pos.y)
                                .setCrop(task,new Rect(0,0,initial.width(),initial.height())).apply();
                        latePhoneTitle();
                        android.util.Log.d("PadFlowSwipe","restored missing phone caption");
                    }
                } catch (Throwable unavailable) { ShellEntry.report(unavailable); }
            };
            // Give the organizer batch a frame to publish its transition.
            // runOnIdle also waits for pending, sync-ready and active tracks.
            // Don't add another fixed 96 ms after a no-root abort.
            clock.postFrameCallback(ignored->PhoneReturn.afterHomeDraw(token,initial,()->{
                if (closed || header!=owner) return;
                // Bound time queued behind other transitions, not the app's own draw time.
                long readyAt=SystemClock.elapsedRealtime();
                try { callMethod(getObjectField(decor,"mTransitions"),"runOnIdle",
                        (Runnable)()->reconcile.accept(readyAt)); }
                catch (Throwable unavailable) { ShellEntry.report(unavailable); }
            }));
        } catch (Throwable unavailable) { ShellEntry.report(unavailable); }
    }

    void finishPhoneOpen(RunningTaskInfo info,Object change,SurfaceControl.Transaction finish) {
        if (!idle() || !m.atHome() || m.mode!=Motion.Mode.NORMAL || viewport.adjusted ||
                offsetX!=0 || offsetY!=0 || lastRadius!=m.bufferRadius(false) ||
                !HostProfile.phoneOpen((int)callMethod(change,"getMode"),callMethod(change,"getParent")!=null,
                        (int)callMethod(change,"getStartRotation"),(int)callMethod(change,"getEndRotation"),rotation) ||
                !bounds.equals(callMethod(change,"getEndAbsBounds")) ||
                !(callMethod(change,"getLeash") instanceof SurfaceControl leash) ||
                !ownsPhoneCurve(info,leash)) return;
        TaskCurve.apply(finish,task,lastRadius);
    }

    boolean ownsPhoneCurve(RunningTaskInfo info,SurfaceControl surface) {
        if (handler.getLooper()!=Looper.myLooper() || closed || exiting || header==null ||
                currentInfo==null || currentInfo.taskId!=info.taskId || m.slotUser!=0 ||
                !task.isValid() || !surface.isValid() || !TaskCurve.available() ||
                !getBooleanField(currentInfo,"isVisible") || !ShellEntry.eligible(info) ||
                (boolean)callMethod(info,"hasParentTask")) return false;
        // Shell relayout runs before update() receives the same WCT
        // acknowledgement. A restored window can already be at the new
        // position while bounds still describes its pre-dock home.
        Object config=getObjectField(getObjectField(info,"configuration"),"windowConfiguration");
        Object next=callMethod(config,"getBounds");
        return HostProfile.ownsPhoneCurve(token,getObjectField(info,"token"),getIntField(info,"userId"),
                lastRadius,getBooleanField(info,"isVisible"),bounds.equals(next),
                !pending.isEmpty() && pending.equals(next),
                (boolean)callMethod(task,"isSameSurface",surface));
    }

    private boolean sameBounds(RunningTaskInfo live) {
        return live!=null && bounds.equals(callMethod(getObjectField(getObjectField(live,"configuration"),
                "windowConfiguration"),"getBounds"));
    }

    boolean rotateWithDisplay(Object owner,int from,int to,Object wct,SparseArray<TaskWindow> windows) {
        if (!rotationReady(owner,from,wct,true)) return false;
        Object layout=callMethod(displays,"getDisplayLayout",0);
        if (layout==null || getIntField(layout,"mRotation")!=to) return false;
        Rect area=new Rect();
        ShellEntry.stableBounds(layout,area);
        LiveRotation.Layout next=new LiveRotation.Layout(to,
                getIntField(layout,"mWidth"),getIntField(layout,"mHeight"),
                area.left,area.top,area.right,area.bottom);
        Motion peer=slots.normalPeer(m);
        if (peer==null) {
            LiveRotation.Home move=liveRotation.plan(m,from,next);
            if (move==null) return false;
            appendRotation(wct,move);
        } else {
            if (peer.slotUser!=m.slotUser ||
                    callMethod(wct,"getTaskFragmentOrganizer")!=null ||
                    callMethod(wct,"getErrorCallbackToken")!=null) return false;
            if (windows.size()==4) return rotateFour(owner,from,next,wct,windows,peer);
            if (windows.size()==3) return rotateThree(owner,from,next,wct,windows,peer);
            if (windows.size()!=2) return false;
            TaskWindow back=windows.valueAt(windows.valueAt(0)==this ? 1 : 0);
            if (back.m!=peer || slots.normalPeer(peer)!=m ||
                    !back.rotationReady(owner,from,wct,false)) return false;
            LiveRotation.Hop a=liveRotation.preview(m,from,next,true);
            LiveRotation.Hop b=back.liveRotation.preview(peer,from,next,true);
            RotationPair.Result pair=RotationPair.place(a,b,m.density);
            if (pair==null) return false;
            // Validate both tasks and assemble both changes before touching
            // the host WCT. The visible sizes may be projected: move only.
            Object changes=newInstance(wct.getClass());
            appendRotation(changes,pair.front());
            back.appendRotation(changes,pair.back());
            callMethod(wct,"merge",changes,true);
            liveRotation.remember(a.start(),pair.front());
            back.liveRotation.remember(b.start(),pair.back());
        }
        if (android.util.Log.isLoggable("PadFlowPlace",android.util.Log.DEBUG))
            android.util.Log.d("PadFlowPlace","rotate="+from+"->"+to+" pair="+(peer!=null)+" joined=true");
        return true;
    }

    private boolean rotateFour(Object owner,int from,LiveRotation.Layout next,Object wct,
                               SparseArray<TaskWindow> windows,Motion peer) {
        Motion[] order=slots.rotationFour(m,peer);
        if (order==null) return false;
        TaskWindow[] group=new TaskWindow[4];
        LiveRotation.Hop[] hops=new LiveRotation.Hop[4];
        for (int i=0;i<4;i++) {
            TaskWindow w=null;
            for (int j=0;j<4;j++)
                if (windows.valueAt(j).m==order[i]) w=windows.valueAt(j);
            if (w==null || w.slots!=slots || w.organizer!=organizer ||
                    (i==0 ? w!=this : !w.rotationReady(owner,from,wct,false))) return false;
            for (int j=0;j<i;j++)
                if (group[j].token.equals(w.token) || group[j].currentInfo.taskId==w.currentInfo.taskId)
                    return false;
            group[i]=w;
            hops[i]=w.liveRotation.preview(w.m,from,next,true);
            if (hops[i]==null) return false;
        }
        LiveRotation.Home[] moves=slots.placeFour(hops,m.density);
        if (moves==null) return false;
        Object changes=newInstance(wct.getClass());
        for (int i=0;i<4;i++) group[i].appendRotation(changes,moves[i]);
        callMethod(wct,"merge",changes,true);
        for (int i=0;i<4;i++) group[i].liveRotation.remember(hops[i].start(),moves[i]);
        return true;
    }

    private boolean rotateThree(Object owner,int from,LiveRotation.Layout next,Object wct,
                                SparseArray<TaskWindow> windows,Motion peer) {
        TaskWindow middle=null,back=null;
        for (int i=0;i<3;i++) {
            TaskWindow w=windows.valueAt(i);
            if (w.m==peer) middle=w;
            else if (w!=this) back=w;
        }
        if (middle==null || back==null || !slots.rotationOrder(m,peer,back.m) ||
                !middle.rotationReady(owner,from,wct,false) || !back.rotationReady(owner,from,wct,false))
            return false;
        LiveRotation.Hop a=liveRotation.preview(m,from,next,true);
        LiveRotation.Hop b=middle.liveRotation.preview(peer,from,next,true);
        LiveRotation.Hop c=back.liveRotation.preview(back.m,from,next,true);
        RotationTriple.Result r=RotationTriple.place(a,b,c,m.density);
        if (r==null) return false;
        Object changes=newInstance(wct.getClass());
        appendRotation(changes,r.front());
        middle.appendRotation(changes,r.middle());
        back.appendRotation(changes,r.back());
        callMethod(wct,"merge",changes,true);
        liveRotation.remember(a.start(),r.front());
        middle.liveRotation.remember(b.start(),r.middle());
        back.liveRotation.remember(c.start(),r.back());
        if (android.util.Log.isLoggable("PadFlowPlace",android.util.Log.DEBUG))
            android.util.Log.d("PadFlowPlace","rotate="+from+"->"+next.rotation()+" triple joined=true");
        return true;
    }

    private void appendRotation(Object wct,LiveRotation.Home move) {
        if (move.x()!=bounds.left || move.y()!=bounds.top) {
            Rect end=new Rect(bounds);
            end.offsetTo(move.x(),move.y());
            callMethod(wct,"setBounds",token,end);
        }
    }

    void displayChanged() {
        if (closed || header==null || handler.getLooper()!=Looper.myLooper()) return;
        discardReserve();
        if (driver!=null) { stopDriver(); request(); }
        hideCaption();
        opening=false;
        try {
            cancelRotation();
            if (!update(currentInfo)) { detach.run(); return; }
            // A transition finish may overwrite the position after the layout
            // callback. Coalesce rapid rotations and never interrupt a new drag.
            // Let the front task acknowledge its own clamp before checking
            // whether it hides the back task's grip.
            if (header!=null) handler.postDelayed(reconcileRotation,
                    !lastFocused && slots.normalPeer(m)!=null ? 660 : 520);
        } catch (Throwable e) { fail(e); }
    }

    private void settleRotation() {
        try {
            if (!idle() || locked() || !getBooleanField(currentInfo,"isVisible")) return;
            if (rotation!=getIntField(callMethod(displays,"getDisplayLayout",0),"mRotation")) return;
            if (ShellEntry.phone() && (!sameBounds(liveVisibleTask()) || menu!=null)) return;
            boolean checkGrip=normalForPlacement(false);
            boolean moved=m.fitRestored();
            boolean reveal=checkGrip && slots.revealOnRotation(m);
            if (!lastFocused && slots.normalPeer(m)!=null)
                android.util.Log.d("PadFlowRotation","back="+checkGrip+" clamp="+moved+
                        " grip="+reveal+" anchor="+m.fit.returningToNative()+
                        " front="+slots.normalPeer(m).atHome());
            if (reveal) moved=true;
            if (moved) {
                corrected.set(Math.round(m.x),Math.round(m.y),Math.round(m.x+m.w),Math.round(m.y+m.h));
                paint(true);
                finish(Motion.Action.COMMIT);
                handler.postDelayed(confirmRotation,200);
            } else {
                // Even a normal task can already have the corrected bounds in
                // WM while the transition leash restores its pre-rotation pose.
                if (viewport.adjusted) imeCrop=-1;
                request();
            }
        } catch (Throwable e) { fail(e); }
    }

    boolean freshForPreview(RunningTaskInfo info) {
        return !closed && (opening || reopening) && source==null && menu==null &&
                !commit && pending.isEmpty() && !m.animating() && !entry.active() &&
                !landing.pending() && barTransition==null && m.mode==Motion.Mode.NORMAL &&
                task.isValid() && !viewport.adjusted && info.taskId==currentInfo.taskId &&
                token.equals(getObjectField(info,"token")) &&
                getIntField(info,"userId")==getIntField(currentInfo,"userId");
    }

    Point launchPosition(RunningTaskInfo info,Rect end,Point offset) {
        if (!reopening || !placementCandidate() || barTransition!=null || locked() ||
                slots.keyboardTop()!=Integer.MAX_VALUE || info.taskId!=currentInfo.taskId ||
                !token.equals(getObjectField(info,"token")) || !bounds.equals(end) ||
                offset==null || end.left!=offset.x || end.top!=offset.y ||
                getIntField(info,"userId")!=m.slotUser || slots.normalPeer(m)!=null) return null;
        int displayRotation=context.getDisplay().getRotation();
        if (displayRotation!=rotation) return null;
        reopenTarget=slots.reopen.preview(info.taskId,token,m);
        return reopenTarget==null ? null : new Point(reopenTarget.x(),reopenTarget.y());
    }

    private void cancelReopen() {
        if (!reopening) return;
        reopening=false;
        reopenTarget=null;
        handler.removeCallbacks(afterReopen);
        handler.removeCallbacks(settleReopen);
    }

    // Only for an invalid freshly visible home, never for an ordinary refocus.
    // Shell owns its finish transaction; commit the actual task on the next turn.
    private void restoreHome(boolean fallback) {
        if (!reopening) return;
        if (fallback) cancelReopen();
        try {
            if (!normalForPlacement(true) || barTransition!=null || locked() ||
                    slots.keyboardTop()!=Integer.MAX_VALUE || !ReopenPlacement.outside(m)) return;
            RunningTaskInfo live=focusedTask();
            int displayRotation=context.getDisplay().getRotation();
            if (live==null || rotation!=displayRotation) return;
            Object cfg=getObjectField(live,"configuration");
            if (!bounds.equals(callMethod(getObjectField(cfg,"windowConfiguration"),"getBounds"))) return;
            Object layout=callMethod(displays,"getDisplayLayout",0);
            if (layout==null || rotation!=getIntField(layout,"mRotation")) return;
            Rect work=new Rect();
            ShellEntry.stableBounds(layout,work);
            if (!work.equals(stable)) return;
            cancelReopen();
            if (!slots.reopen.correct(live.taskId,token,m)) return;
            opening=false;
            slots.avoidOnRestore(m);
            paint(true);
            finish(Motion.Action.COMMIT);
        } catch (Throwable failure) {
            cancelReopen();
            ShellEntry.report(failure);
            recover();
        }
    }

    private void cancelRotation() {
        cancelReopen();
        handler.removeCallbacks(reconcileRotation);
        handler.removeCallbacks(confirmRotation);
        corrected.setEmpty();
    }

    private void confirmRotation() {
        try {
            boolean matches=corrected.equals(bounds);
            corrected.setEmpty();
            android.util.Log.d("PadFlowRotation","ack="+matches+" idle="+idle()+
                    " relative="+(offsetX!=0 || offsetY!=0)+" pending="+!pending.isEmpty()+
                    " synced="+(m.x==bounds.left && m.y==bounds.top));
            if (matches && idle() && m.mode==Motion.Mode.NORMAL && !locked() &&
                    m.x==bounds.left && m.y==bounds.top && getBooleanField(currentInfo,"isVisible"))
                request();
        } catch (Throwable e) { fail(e); }
    }

    boolean keyboardChanged(SurfaceControl.Transaction tx) {
        if (arrivalQueued) cancelTap();
        discardArrival();
        if (driver!=null) { stopDriver(); request(); }
        clearLayoutPress();
        m.discardHeldTap();
        captionAfterDrop=false;
        hideCaption();
        if (closed || header==null || source!=null || entry.active() || !pending.isEmpty()) return false;
        boolean normal=m.mode==Motion.Mode.NORMAL;
        if (normal ? !lastFocused && !viewport.adjusted : !m.projectionPending) return false;
        if (!idle() || scheduled || drawn!=m.mode || m.visualMode()!=m.mode || barPose!=null ||
                barTransition!=null || landing.pending() || m.departing() || m.lift.factor!=1 ||
                m.lift.rising() || offsetX!=0 || offsetY!=0 || veil.visible() || veil.moving()) {
            request();
            return false;
        }
        if (!normal) {
            // A changed compact scale, badge or touch region needs full paint.
            if (m.mode!=Motion.Mode.MINI || m.scale!=m.projectedScale || miniTap.pending()) {
                request();
                return false;
            }
            m.followSlot();
            tx.setPosition(task,m.x,m.y);
            return true;
        }
        boolean before=viewport.adjusted;
        float y=viewport.y;
        int h=viewport.height;
        viewport.resolve(m,slots.keyboardTop(),lastFocused,false,false);
        if (before==viewport.adjusted && y==viewport.y && h==viewport.height) return false;
        updateCrop(tx);
        header.followResize(footer,grips,tx,m.w,m.scaleX(),viewport.height,viewport.sy,false);
        tx.setPosition(task,m.x,viewport.y);
        transformed=viewport.adjusted || m.fit.active() || m.x!=bounds.left || m.y!=bounds.top;
        return true;
    }

    void keyboardRepair() {
        if (closed || header==null || source!=null || entry.active() || !pending.isEmpty()) return;
        imeCrop=-1;
        drawn=null;
        request();
    }

    private void updateCrop(SurfaceControl.Transaction tx) {
        updateCrop(tx,viewport.height);
    }

    private void updateCrop(SurfaceControl.Transaction tx,int height) {
        int crop=height<bounds.height() ? height : 0;
        if (crop!=imeCrop) {
            localCrop.set(0,0,bounds.width(),height);
            tx.setCrop(task,localCrop);
            imeCrop=crop;
        }
    }

    private boolean resizing() {
        return source!=null && dragged && (grip==Motion.Grip.LEFT || grip==Motion.Grip.RIGHT);
    }

    private boolean fullPull() {
        return source==footer && dragged && grip==Motion.Grip.BAR && barFeedback.full() &&
                lastFocused && offsetX==0 && offsetY==0;
    }

    private void veilReady() {
        if (!closed && header!=null && (drawn==Motion.Mode.TAB ||
                fullPull() || (resizing() && m.changingAspect()))) request();
    }

    private void paint(boolean changeTask) {
        paint(changeTask,null);
    }

    private void paint(boolean changeTask,Choreographer.FrameData pulse) {
        paint(changeTask,pulse,false);
    }

    private void paint(boolean changeTask,Choreographer.FrameData pulse,boolean retireGrips) {
        paint(changeTask,pulse,retireGrips,null);
    }

    private void paint(boolean changeTask,Choreographer.FrameData pulse,boolean retireGrips,
                       SideBridge mounting) {
        paint(changeTask,pulse,retireGrips,mounting,false);
    }

    private void paint(boolean changeTask,Choreographer.FrameData pulse,boolean retireGrips,
                       SideBridge mounting,boolean traceTap) {
        if (driver!=null) { stopDriver(); request(); }
        restoreLeadAlpha(frame);
        // The parent already carries Quickstep's corner transform. Size
        // our own hit surface now, without moving or reserving the task.
        Motion.Mode visual=arrivingSide>=0 ? Motion.Mode.MINI : m.visualMode();
        boolean layout=drawn!=visual || (visual!=Motion.Mode.NORMAL && header.rightSide()!=m.dockedRight());
        if (layout) {
            layers.schedule();
            if (visual==Motion.Mode.NORMAL) {
                footer.ensureHost();
                if (mounting!=null)
                    mounting.mounting(currentInfo,token,rotation,bounds,SideArrival.BOTH_HOSTS);
            }
            // Size the hidden input host before the CHANGE. Otherwise the
            // first visible mini frame still carries a 133x42 header buffer.
            boolean prepare=barTransition!=null && landing.pending() && visual==Motion.Mode.NORMAL;
            if (mounting!=null && arrivingSide>=0) ShellEntry.liftPhase(66);
            if (ShellEntry.phone())
                header.title=!prepare && visual==Motion.Mode.NORMAL ? phoneTitle() : null;
            header.layoutFor(m,frame,prepare ? Motion.Mode.MINI : visual,veil.hasGlyph());
            if (mounting!=null && arrivingSide>=0) ShellEntry.liftPhase(13);
            if (mounting!=null && !prepare && visual==Motion.Mode.NORMAL)
                mounting.mounting(currentInfo,token,rotation,bounds,SideArrival.TOP_LAYOUT);
            footer.layoutFor(m,frame,visual,false);
            if (mounting!=null && !prepare && visual==Motion.Mode.NORMAL)
                mounting.mounting(currentInfo,token,rotation,bounds,SideArrival.BOTH_LAYOUTS);
            if (barTransition!=null) {
                // During a fullscreen CHANGE the child can already have
                // freeform dimensions while its parent is still at (0,0).
                header.hideUntilReady(frame);
                footer.hideUntilReady(frame);
            }
            drawn=visual;
        }
        // Keep both input hosts and the ongoing pointer stream alive.
        boolean hideBars=retireGrips || (barFeedback.mini() && source==footer && visual==Motion.Mode.NORMAL);
        float opacity=hideBars ? 0 : m.tabOpacity();
        // A tap restores the task, not a flying copy of its icon. Hide both
        // glyph paths in the first transaction. Only reveal a moving app
        // early if we can preserve its aspect ratio in that transaction.
        boolean retired=visual==Motion.Mode.TAB && m.bubble.retireGlyph();
        if (visual==Motion.Mode.TAB) header.badge(currentInfo.taskDescription,retired || veil.hasGlyph());
        boolean before=viewport.adjusted;
        viewport.resolve(m,slots.keyboardTop(),lastFocused && !entry.active(),source!=null,commit);
        changeTask|=before || viewport.adjusted;
        if (layout && viewport.height<bounds.height()) imeCrop=-1;
        if (m.lift.rising()) m.lift.step(System.nanoTime());
        float sx=m.scaleX()*m.lift.factor,sy=viewport.sy*m.lift.factor;
        boolean reveal=retired && m.revealTab(normalTabReveal) && !hideBars && source==null &&
                m.lift.factor==1 && !viewport.adjusted && offsetX==0 && offsetY==0 &&
                m.w==bounds.width() && m.h==bounds.height() && pending.isEmpty() &&
                !entry.active() && !cover.active() && barTransition==null;
        // A regrab or repair may repaint without a normal animation pulse.
        // Undo both the temporary crop and matrix together in that case.
        changeTask|=tabClipped || reveal;
        int height=reveal ? m.revealHeight(sx) : viewport.height;
        tabClipped=reveal && height<viewport.height;
        updateCrop(frame,height);
        if (reveal) {
            sy=sx;
            opacity=m.bubble.revealOpacity();
        }
        boolean bar=source==footer && grip==Motion.Grip.BAR && dragged;
        boolean title=directTouch && dragged && grip==Motion.Grip.MOVE;
        if ((bar || title) && lastFocused && visual==Motion.Mode.NORMAL && offsetX==0 && offsetY==0) {
            int area=TitleDrop.target(lastZone) ? lastZone : Motion.FREE;
            if (pullTarget.paint(frame,decor,task,m,viewport,area,
                    pulse==null ? System.nanoTime() : pulse.getFrameTimeNanos())) request();
        } else if (pullTarget.active()) pullTarget.release();
        if (visual==Motion.Mode.NORMAL)
            header.followResize(footer,grips,frame,m.w,sx,viewport.height,sy,layout);
        boolean corner=resizing();
        boolean mask=bar && visual==Motion.Mode.NORMAL && fullPull();
        if (mask || visual==Motion.Mode.TAB || veil.visible() || (corner && m.changingAspect()))
            veil.paint(frame,visual,retired ? 0 : opacity,corner && m.changingAspect(),mask,
                    m.w,viewport.height,sx,viewport.sy,pulse==null?System.nanoTime():pulse.getFrameTimeNanos());
        // Apply both grip changes in the same transaction as the actual
        // icon alpha. No drawable means no mask and no hidden grips.
        // Keep the actual release destination readable over a fully opaque
        // resize veil. Never keep the three dots up while grips are retired.
        boolean label=corner && source==footer && lastFocused && visual==Motion.Mode.NORMAL &&
                CornerDrop.hasLabel(lastZone);
        header.opacity(frame,veil.occluded() && !label ? 0 : opacity);
        footer.opacity(frame,hideBars || veil.occluded() ? 0 : 1);
        float radius=m.bufferRadius(corner,reveal ? sx : m.scale)/m.lift.factor;
        if (lastRadius!=radius || !changeTask) {
            TaskCurve.apply(frame,task,radius);
            lastRadius=radius;
        }
        if (changeTask) {
            float px=m.lift.left(m.x,m.w*m.scaleX())+offsetX,py=viewport.y+offsetY;
            frame.setScale(task,sx,sy);
            if (launchFrame==null) frame.setPosition(task,px,py);
            else {
                frame.setPosition(task,launchFrame.localX(px),launchFrame.localY(py));
                launchFrame.submitted(px,py,sx,sy);
                if (android.os.Trace.isEnabled()) android.os.Trace.setCounter("PadFlow.launchLocal",1);
            }
            transformed=viewport.adjusted || m.lift.factor!=1 || m.scale!=1 || sx!=1 ||
                    m.x!=bounds.left || m.y!=bounds.top;
        }
        // Only the callback owns this vsync. Never label immediate focus,
        // cancellation or layout repairs with a previous frame's timeline.
        if (pulse!=null) {
            long id=pulse.getPreferredFrameTimeline().getVsyncId();
            if (id>=0) frame.setFrameTimeline(id);
        }
        if (pulse!=null && m.watchTap()) {
            MiniTap.Launch.Receipt receipt=m.tapLaunch.sent(System.nanoTime());
            if (receipt==null) m.tapLaunch=null;
            else try {
                frame.addTransactionCommittedListener(Runnable::run,receipt::commit);
            } catch (RuntimeException | LinkageError unavailable) { m.tapLaunch=null; }
        }
        // apply() returning is a submission, not a presentation or a commit.
        if (traceTap) android.os.Trace.setCounter("PadFlow.tapSubmit",Math.round(m.w*sx));
        frame.apply();
        if (traceTap) android.os.Trace.setCounter("PadFlow.tapReturn",m.animating() ? 1 : 2);
        if (changeTask && titleStart.active()) {
            traceGrip(titleStart.changed(m.x,viewport.y) ? 3 : 5);
            titleStart.sent(System.nanoTime(),m.x,viewport.y,pulse!=null,
                    pulse==null ? -1 : pulse.getFrameTimeNanos());
        }
        if (pressFront!=null && changeTask)
            submittedFront(m.lift.left(m.x,m.w*m.scaleX())+offsetX,viewport.y+offsetY,sx,sy);
        if (grabbed!=null && changeTask)
            grabbed.submitted(m.lift.left(m.x,m.w*m.scaleX())+offsetX,viewport.y+offsetY,sx,sy);
        if (corner && changeTask && !viewport.adjusted && imeCrop==0 && m.lift.factor==1)
            m.submittedResize();
        long wake=veil.wakeAt();
        if (wake!=veilAlarm) {
            if (veilAlarm!=0) handler.removeCallbacks(resumeVeil);
            veilAlarm=wake;
            if (wake!=0) handler.postDelayed(resumeVeil,
                    Math.max(0,(wake-System.nanoTime()+999_999L)/1_000_000L));
        }
        if (veil.moving() || m.lift.rising()) request();
        if (!cover.active() && (visual==Motion.Mode.TAB || !bubbleHit.empty()) &&
                bubbleHit.update(m,source==null && pending.isEmpty() && !closed && !entry.active()))
            bubbleEdge.changed(bubbleHit);
    }

    // This is a WM root ordering property, not a system overlay. Never
    // promote on focus loss, change the focused task or steal a Shell pin.
    private boolean raised,exiting;
    private final Runnable raiseVisible=this::keepVisible;

    private final OverviewGate.Cover cover=new OverviewGate.Cover();

    // Presentation only. No WCT, reordering, focus change or background
    // task removal. Restore the projected pose in the same transaction.
    void cover(int reason,boolean hide) {
        if (closed || !task.isValid() || handler.getLooper()!=Looper.myLooper()) return;
        if (hide && (header==null || (reason==OverviewGate.Cover.RAIL &&
                (!hasTab() || !slots.rail.sharesEdge(m.dockedRight()))))) return;
        if (!cover.update(reason,hide)) return;
        if (hide && bubbleHit.clear()) bubbleEdge.changed(bubbleHit);
        if (hide) {
            handler.removeCallbacks(keepMiniAbove);
            handler.removeCallbacks(raiseVisible);
        }
        try (SurfaceControl.Transaction t=new SurfaceControl.Transaction()) {
            if (!hide) {
                if (currentInfo==null || !getBooleanField(currentInfo,"isVisible")) return;
                compactPose(t);
            }
            t.setVisibility(task,!hide).apply();
        }
        if (!hide) {
            if (hasTab() && bubbleHit.update(m,idle())) bubbleEdge.changed(bubbleHit);
            if (m.mode==Motion.Mode.MINI) handler.post(keepMiniAbove);
            else if (lastFocused) handler.post(raiseVisible);
        }
    }

    private void compactPose(SurfaceControl.Transaction t) {
        if (!idle() || m.mode==Motion.Mode.NORMAL || m.departing() || viewport.adjusted) return;
        t.setScale(task,m.scaleX(),m.scale).setPosition(task,m.x+offsetX,m.y+offsetY);
        TaskCurve.apply(t,task,m.bufferRadius(false));
    }

    void preserveCover(SurfaceControl.Transaction t) {
        if (cover.active() && !closed && task.isValid()) t.setVisibility(task,false);
    }

    private void keepVisible() { keepVisible(false); }

    private boolean tabHasFocus(int user) {
        for (int i=0;i<group.size();i++) {
            TaskWindow w=group.valueAt(i);
            if (w!=this && w.hasTab() && w.focusedAbove(user)) return true;
        }
        return false;
    }

    private void keepVisible(boolean fromCaption) {
        if (cover.active()) return;
        boolean phone=ShellEntry.phone();
        if (closed || raised || exiting || header==null || !task.isValid() ||
                (!phone && !"clover".equals(android.os.Build.DEVICE))) return;
        try {
            RunningTaskInfo live=liveVisibleTask();
            if (live==null || locked()) return;
            int user=getIntField(live,"userId");
            if (user!=(int)callStaticMethod(android.os.UserHandle.class,"myUserId")) return;
            if (!getBooleanField(live,"isFocused") && !(fromCaption && tabHasFocus(user))) return;
            Object config=getObjectField(getObjectField(live,"configuration"),"windowConfiguration");
            if ((boolean)callMethod(config,"isAlwaysOnTop")) return;
            if (phone) {
                // No desktop repository on the Android 15 caption host.
                // Only claim an ordinary, focused root on the primary user.
                if (user==0 && lastFocused && getBooleanField(live,"isFocused") &&
                        decor.getClass().getName().equals("com.android.wm.shell.windowdecor.CaptionWindowDecorViewModel"))
                    setRaised(true);
                return;
            }
            Object controller=getObjectField(decor,"mDesktopTasksController");
            Object repo=callMethod(getObjectField(controller,"userRepositories"),"getProfile",getIntField(live,"userId"));
            if (managedRoot(repo,getObjectField(decor,"mPinnedLayerController"),live.taskId)) return;
            setRaised(true);
        } catch (Throwable unavailable) { ShellEntry.report(unavailable); }
    }

    private static final long MINI_HANDOFF_MS=420;
    private final Runnable keepMiniAbove=this::keepMiniAbove;
    private final Runnable deferredMiniHide=this::deferredMiniHide;
    private long lastMiniRepair=-1;

    /** Keep an existing mini above a newly opened full-screen/freeform root. */
    private void repairMiniForExternalRoot(boolean focusChanged) {
        if (cover.active()) return;
        if (closed || header==null || m.mode!=Motion.Mode.MINI || m.animating() ||
                m.departing() || currentInfo==null || !getBooleanField(currentInfo,"isVisible")) return;
        boolean foreign=focusChanged;
        if (!foreign) {
            try {
                Object service=callStaticMethod(findClass("android.app.ActivityTaskManager",null),"getService");
                Object root=callMethod(service,"getFocusedRootTaskInfo");
                foreign=root!=null && getIntField(root,"taskId")!=currentInfo.taskId &&
                        getIntField(root,"displayId")==0 && getBooleanField(root,"isVisible");
            } catch (Throwable unavailable) { return; }
        }
        if (!foreign) return;
        long now=SystemClock.elapsedRealtime();
        if (lastMiniRepair>=0 && now-lastMiniRepair<240) return;
        lastMiniRepair=now;
        handler.removeCallbacks(keepMiniAbove);
        handler.post(keepMiniAbove);
        handler.postDelayed(keepMiniAbove,96);
        handler.postDelayed(keepMiniAbove,192);
        handler.postDelayed(keepMiniAbove,320);
        layers.schedule();
    }

    private void deferredMiniHide() {
        if (closed || header==null || m.mode!=Motion.Mode.MINI ||
                m.departing() || (currentInfo!=null && getBooleanField(currentInfo,"isVisible"))) return;
        exiting=false;
        switchHome=null;
        liveRotation.reset();
        stop();
        resetTask();
        releaseGrips();
        layers.schedule();
        m.suspend();
    }

    private void keepMiniAbove() {
        if (cover.active() || ShellEntry.phone()) return;
        if (closed || exiting || header==null || m.mode!=Motion.Mode.MINI ||
                m.animating() || m.departing() || !task.isValid()) return;
        try {
            if (locked()) return;
            RunningTaskInfo live=liveVisibleTask();
            if (live==null) {
                // During an external OPEN, RunningTaskInfo can briefly carry
                // the same valid token with isVisible=false. The task is
                // still the owned mini and can safely receive the same AOT
                // repair; do not discard the surface before WM settles.
                live=currentInfo;
            }
            if (live==null || getBooleanField(live,"isFocused") ||
                    getIntField(live,"userId")!=(int)callStaticMethod(android.os.UserHandle.class,"myUserId"))
                return;
            Object config=getObjectField(getObjectField(live,"configuration"),"windowConfiguration");
            if ((boolean)callMethod(config,"isAlwaysOnTop")) return;
            Object controller=getObjectField(decor,"mDesktopTasksController");
            Object repo=callMethod(getObjectField(controller,"userRepositories"),
                    "getProfile",getIntField(live,"userId"));
            if (managedRoot(repo,getObjectField(decor,"mPinnedLayerController"),live.taskId)) return;
            // `raised` records our last submission, not WM's committed
            // state.  Do not let that local bit suppress the one repair that
            // is needed when an external OPEN overwrites our transaction.
            setRaised(true);
        } catch (Throwable unavailable) { ShellEntry.report(unavailable); }
    }

    private void setRaised(boolean value) { setRaised(value,null); }

    // A draw callback can arrive before the fullscreen transition. Synchronizing
    // the redraw alone does not keep the child's native offset inside a mini.
    // On hosts without collection support, retain the interim origin.
    private void setRaised(boolean value,OverviewGate.SwitchHome home) {
        Object wct=newInstance(findClass("android.window.WindowContainerTransaction",null));
        callMethod(wct,"setAlwaysOnTop",token,value);
        // Don't request an independent draw before the fullscreen sync
        // group exists. Retain the old path if request hooks are unavailable.
        boolean collect=home!=null && exitAnimation.supportsSwitchDraw(handler);
        try (SurfaceControl.Transaction draw=home==null || collect ? null : new SurfaceControl.Transaction()) {
            if (draw!=null) {
                try {
                    if (android.os.Trace.isEnabled())
                        draw.addTransactionCommittedListener(handler::post,()->CornerRelay.phase(9));
                    callMethod(wct,"setBoundsChangeTransaction",token,draw);
                } catch (RuntimeException | LinkageError unsupported) { ShellEntry.report(unsupported); }
            }
            if (home!=null && !collect) callMethod(wct,"setBounds",token,
                    new Rect(0,home.inset(),home.width(),home.inset()+home.height()));
            callMethod(organizer,"applyTransaction",wct);
            raised=value;
            if (collect) switchCollect=exitAnimation.armSwitchDraw(handler,currentInfo.taskId,
                    m.slotUser,token,task,Math.round(m.displayWidth),Math.round(m.displayHeight));
        }
    }

    private void lowerForExit() { lowerForExit(null); }

    private void lowerForExit(OverviewGate.SwitchHome home) {
        exiting=true;
        handler.removeCallbacks(raiseVisible);
        if (!raised) return;
        try {
            RunningTaskInfo live=(RunningTaskInfo)callMethod(organizer,"getRunningTaskInfo",currentInfo.taskId);
            if (live!=null && token.equals(getObjectField(live,"token")) &&
                    getIntField(live,"userId")==getIntField(currentInfo,"userId") &&
                    getIntField(live,"displayId")==0) {
                Object pins=ShellEntry.phone() ? null : getObjectField(decor,"mPinnedLayerController");
                if (pins==null || !(boolean)callMethod(pins,"isPinned",live.taskId)) {
                    if (home!=null && (!plainSwitchRoot(live) || !bounds.equals(nativeBounds(live)) ||
                            !getBooleanField(live,"isResizeable") || !getBooleanField(live,"supportsMultiWindow")))
                        home=null;
                    setRaised(false,home);
                    // A successful submission owns rollback, not the draw callback.
                    switchHome=switchCollect ? null : home;
                    if (home!=null) CornerRelay.phase(10);
                }
            }
        } catch (Throwable unavailable) { ShellEntry.report(unavailable); }
    }

    private boolean locked() {
        return ShellEntry.taskLocked(context,decor);
    }

    // One check only, on a real title drag. Do not poll WM from the input
    // loop or reorder from a focus callback. A third visible task, a menu,
    // or an unrelated switch must never become a reason to reclaim focus.
    private boolean finishTitleFocus() {
        TaskWindow front=null;
        for (int i=0;i<group.size();i++) {
            TaskWindow other=group.valueAt(i);
            if (other==this || other.header==null) continue;
            if (front!=null) return false;
            front=other;
        }
        if (front==null || !front.frontCandidate() || !front.idle() || front.menu!=null ||
                !EdgeSlots.sameLayout(m,front.m) ||
                !grabbed.accepts(front.token,front.m.slotUser,front.rotation,front.bounds.left,
                        front.bounds.top,front.bounds.width(),front.bounds.height()) ||
                !validGrab() || !front.liveBounds(true) || !liveBounds(false)) return false;
        focus(false);
        return true;
    }

    private static int pairFocusSamples;

    private boolean previewPeer(TaskWindow front) {
        if (handler.getLooper()!=Looper.myLooper() || lastFocused || !pending.isEmpty() ||
                menu!=null || entry.active() || landing.pending() || driver!=null || slide!=null ||
                m.lift.factor!=1 || m.scale!=1 || offsetX!=0 || offsetY!=0 ||
                !getBooleanField(currentInfo,"isVisible") || (boolean)callMethod(currentInfo,"hasParentTask") ||
                !previewMatches(front)) return false;
        int left=Math.round(m.left),right=Math.round(m.right),gap=(int)(20*m.density);
        if (m.translationOnly())
            return OpenFocus.parked(previewToken,front.token,previewPlan,left,right,gap,m.x,m.y);
        return releasePicker!=null && m.horizontal()!=null && canPositionLinked() &&
                OpenFocus.catching(previewToken,front.token,previewPlan,left,right,gap,
                        m.x,m.y,m.w,m.h,m.finalX(),m.finalY());
    }

    private Object titleFallback(String step) {
        if (previewToken!=null && releasePicker!=null && pairFocusSamples++<12)
            android.util.Log.d("PadFlowPlace","pair fallback="+step);
        return null;
    }

    // Do not replace launch, unminimize, or desktop hierarchy changes.
    // Resolve both live organizer records on the original Shell thread.
    private Object titleFocusService() {
        if (group.size()!=2 || group.get(currentInfo.taskId)!=this ||
                drawn!=Motion.Mode.NORMAL || m.fit.active() || barTransition!=null || veil.visible() ||
                imeCrop!=0 || slots.keyboardTop()!=Integer.MAX_VALUE) return titleFallback("group");
        TaskWindow front=group.valueAt(group.valueAt(0)==this ? 1 : 0);
        boolean placed=normalForPlacement(false);
        if (!placed && !previewPeer(front)) return titleFallback("pose");
        boolean lag=!front.lastFocused;
        if (lag && (releasePicker==null || previewToken==null || !OrderWriter.supported(organizer) ||
                !previewToken.equals(front.token) || placed ||
                !OpenFocus.orderOnly(previewPlan,true,false,m.x,m.y,m.w,m.h)))
            return titleFallback("focus");
        if (!front.placementCandidate()) return titleFallback(lag ? "opening" : "busy");
        if (front.drawn!=Motion.Mode.NORMAL ||
                front.m.fit.active() || front.barTransition!=null || front.veil.visible() ||
                front.imeCrop!=0 || !EdgeSlots.sameLayout(m,front.m) ||
                m.slotUser!=front.m.slotUser) return titleFallback("layout");
        if (!liveBounds(false) || !front.liveBounds(!lag)) return titleFallback("live");
        if (!ordinaryPair(front)) return titleFallback("managed");
        Object service=callStaticMethod(findClass("android.app.ActivityTaskManager",null),"getService");
        if (service!=null) findMethodExact(service.getClass(),"setFocusedTask",int.class);
        if (lag && (service==null || !incomingFocused(service,front))) return titleFallback("snapshot");
        return service;
    }

    // Only an intercepted sidebar DOWN can reach this with two visible,
    // unfocused organizer records. WM may have committed focus before
    // Shell delivers it. Do not mutate either record or trigger a lift.
    private boolean incomingFocused(Object service,TaskWindow front) {
        long start=System.nanoTime();
        boolean match=false;
        try {
            Object root=callMethod(service,"getFocusedRootTaskInfo");
            if (root==null || !previewToken.equals(getObjectField(root,"token"))) return false;
            Rect r=(Rect)getObjectField(root,"bounds");
            int displayRotation=context.getDisplay().getRotation();
            match=r!=null && OpenFocus.confirmedRoot(previewPlan,front.token,front.currentInfo.taskId,
                    getObjectField(root,"token"),getIntField(root,"taskId"),getIntField(root,"userId"),
                    getIntField(root,"displayId"),getBooleanField(root,"isFocused"),
                    getBooleanField(root,"visible") && getBooleanField(root,"isVisible"),
                    (boolean)callMethod(root,"isFreeform") && !(boolean)callMethod(root,"hasParentTask") &&
                    (int)callMethod(root,"getActivityType")==1 && !(boolean)callMethod(getObjectField(
                            getObjectField(root,"configuration"),"windowConfiguration"),"isAlwaysOnTop"),
                    r.left,r.top,r.width(),r.height()) && matchesPreview(previewPlan) &&
                    displayRotation==rotation && !locked();
            return match;
        } finally {
            if (pairFocusSamples<12) android.util.Log.d("PadFlowPlace","root match="+match+
                    " readUs="+(System.nanoTime()-start)/1000);
        }
    }

    private boolean ordinaryPair(TaskWindow front) {
        Object controller=getObjectField(decor,"mDesktopTasksController");
        Object repo=callMethod(getObjectField(controller,"userRepositories"),"getProfile",m.slotUser);
        Object pinned=getObjectField(decor,"mPinnedLayerController");
        return OpenFocus.directPair(group.size(),currentInfo.taskId,front.currentInfo.taskId,
                m.slotUser,front.m.slotUser,rotation,front.rotation,context.getDisplay().getRotation(),
                managedRoot(repo,pinned,currentInfo.taskId),
                managedRoot(repo,pinned,front.currentInfo.taskId));
    }

    private static boolean managedRoot(Object repo,Object pinned,int id) {
        return callMethod(repo,"getDeskIdForTask",id)!=null ||
                (pinned!=null && (boolean)callMethod(pinned,"isPinned",id));
    }

    private Object directTitleService() {
        try { return titleFocusService(); }
        catch (RuntimeException | LinkageError unavailable) { return null; }
    }

    // The verified clover override logs and delegates to WindowOrganizer.
    // Only its synchronous order IPC can leave this thread. No shared
    // animation queue, mutable task, input or SurfaceControl transaction.
    private static final class OrderWriter {
        static final java.util.concurrent.SynchronousQueue<Runnable> idle=
                new java.util.concurrent.SynchronousQueue<>();
        static final java.util.concurrent.ThreadPoolExecutor pool=
                new java.util.concurrent.ThreadPoolExecutor(1,1,6,java.util.concurrent.TimeUnit.SECONDS,
                        idle,r->new Thread(r,"PadFlow-focus"));
        static { pool.allowCoreThreadTimeOut(true); }

        static void warm() {
            try { pool.prestartCoreThread(); }
            catch (RuntimeException unavailable) { /* synchronous fallback on DOWN */ }
        }

        static boolean supported(Object owner) {
            return android.os.Build.VERSION.SDK_INT==37 && "clover".equals(android.os.Build.DEVICE) &&
                    "com.android.wm.shell.ShellTaskOrganizer".equals(owner.getClass().getName());
        }

        static OpenFocus.Dispatch offer(Object owner,Object order,String phase,boolean log) {
            long start=System.nanoTime();
            OpenFocus.Dispatch job=new OpenFocus.Dispatch(worker->{
                long then=System.nanoTime();
                boolean trace="tab".equals(phase) && android.os.Trace.isEnabled();
                if (trace) android.os.Trace.setCounter("PadFlow.tabIpc",worker ? 1 : 3);
                try { callMethod(owner,"applyTransaction",order); }
                catch (Throwable failure) {
                    // A failed reply is not evidence that WM rejected the request.
                    ShellEntry.report(failure);
                    android.util.Log.d("PadFlowPlace","order IPC failed");
                    return;
                }
                if (trace) android.os.Trace.setCounter("PadFlow.tabIpc",worker ? 2 : 4);
                if (log) android.util.Log.d("PadFlowPlace",phase+" focus us="+
                        (System.nanoTime()-then)/1000+" worker="+worker+" claimUs="+(then-start)/1000);
            });
            // No queue: an idle worker must already be waiting.
            return job.offer(idle);
        }
    }

    // Same gesture as the preview path, but the layout callback narrowly
    // won the race. Both live roots have already passed titleFocusService.
    private boolean placedTitleOrder() {
        if (sidebarSent<0 || sidebarPartner==null || !OrderWriter.supported(organizer) ||
                group.size()!=2 || !pending.isEmpty() || !m.atHome() || !landed(sentPlan) ||
                previewToken!=null || releasePicker!=null || !normalForPlacement(false)) return false;
        TaskWindow front=group.valueAt(group.valueAt(0)==this ? 1 : 0);
        Rect r=front.bounds;
        return front.lastFocused && OpenFocus.justPlaced(sentPlan,sidebarPartner,front.placementKey,
                sidebarSent,slideSent,SystemClock.elapsedRealtime(),r.left,r.top,r.width(),r.height()) &&
                OpenFocus.orderOnly(sentPlan,true,false,m.x,m.y,m.w,m.h) &&
                sentPlan.destination(Math.round(m.left),Math.round(m.right),(int)(20*m.density))==m.x;
    }

    private OpenFocus.Dispatch focusTitle(Object service,boolean down) {
        // No second request after dispatch. Wait for the organizer's
        // real focus event before enabling title targets or lift.
        // Only a directTitleService() grant for a preview DOWN reaches
        // this branch with commit still set. Reorder the verified root
        // without opening a second animated TO_FRONT during Picker CLOSE.
        Object order=null;
        boolean placed=down && !commit && placedTitleOrder();
        if (m.scale==1 && m.lift.factor==1 && (placed || (commit && previewToken!=null &&
                OpenFocus.orderOnly(previewPlan,releasePicker!=null,!pending.isEmpty(),
                        m.x,m.y,m.w,m.h)))) {
            try {
                Object wct=newInstance(findClass("android.window.WindowContainerTransaction",null));
                callMethod(wct,"reorder",token,true);
                order=wct;
            } catch (RuntimeException | LinkageError unsupported) { /* not submitted */ }
        }
        if (order!=null && down && OrderWriter.supported(organizer))
            return OrderWriter.offer(organizer,order,placed ? "landed" : m.animating() ? "catch" : "order",pairFocusSamples++<12);
        long then=System.nanoTime();
        if (order!=null) callMethod(organizer,"applyTransaction",order);
        else callMethod(service,"setFocusedTask",currentInfo.taskId);
        if (pairFocusSamples++<12)
            android.util.Log.d("PadFlowPlace",(order!=null ? (m.animating() ? "catch" : "order") : commit ? "parked" : "title")+
                    " focus us="+(System.nanoTime()-then)/1000);
        return null;
    }

    // The clover organizer's getRunningTasks(display) reads its own mTasks,
    // not ActivityTaskManager. A cached last-focused task alone is not proof:
    // Shell can also set it when Home is visible but not focused.
    private boolean idleHomeTab() {
        Object transitions=getObjectField(decor,"mTransitions");
        if (!((java.util.Map<?,?>)getObjectField(transitions,"mKnownTransitions")).isEmpty() ||
                !((java.util.List<?>)getObjectField(transitions,"mPendingTransitions")).isEmpty() ||
                !((java.util.List<?>)getObjectField(transitions,"mReadyDuringSync")).isEmpty()) return false;
        for (Object track:(Iterable<?>)getObjectField(transitions,"mTracks"))
            if (getObjectField(track,"mActiveTransition")!=null ||
                    !((java.util.List<?>)getObjectField(track,"mReadyTransitions")).isEmpty()) return false;
        OpenFocus.HomeTab proof=new OpenFocus.HomeTab(currentInfo.taskId,m.slotUser);
        for (Object item:(Iterable<?>)callMethod(organizer,"getRunningTasks",0)) {
            if (!(item instanceof RunningTaskInfo info)) return false;
            if (!getBooleanField(info,"isVisible")) continue;
            proof.visible(info.taskId,getIntField(info,"userId"),getIntField(info,"displayId"),
                    (int)callMethod(info,"getActivityType"),(int)callMethod(info,"getWindowingMode"),
                    getBooleanField(info,"isFocused"),info.topActivity!=null &&
                    "com.android.launcher3".equals(info.topActivity.getPackageName()));
        }
        return proof.ready();
    }

    // DesktopTasksController.addMoveTaskToFrontChanges: without a desk
    // or a tiling delegate this is exactly one reorder(token,true,true).
    // Don't start a competing TO_FRONT on top of Quickstep's OPEN.
    private Object tabOrder() {
        if (!hasTab() || !idle() || !frontReady() || lastFocused ||
                group.size()!=1 || group.get(currentInfo.taskId)!=this || !OrderWriter.supported(organizer) ||
                !m.launcherProjection(drawn,transformed) || landing.pending() || menu!=null ||
                barPose!=null || viewport.resizing() || !veil.hasGlyph()) return null;
        try {
            if (!projectionDisplay() || !liveBounds(false) ||
                    (launchFrame==null && !idleHomeTab())) return null;
            Object controller=getObjectField(decor,"mDesktopTasksController");
            Object repos=getObjectField(controller,"userRepositories");
            Object repo=callMethod(repos,"getProfile",m.slotUser);
            Object pinned=getObjectField(decor,"mPinnedLayerController");
            if (!OpenFocus.tabOrder(group.size(),currentInfo.taskId,m.slotUser,
                    getIntField(currentInfo,"userId"),rotation,launchFrame==null ? m.slotRotation : launchFrame.rotation,
                    managedRoot(repo,pinned,currentInfo.taskId),
                    callMethod(callMethod(repos,"getCurrent"),"getActiveDeskId",0)!=null)) return null;
            Object order=newInstance(findClass("android.window.WindowContainerTransaction",null));
            callMethod(order,"reorder",token,true,true);
            return order;
        } catch (RuntimeException | LinkageError unavailable) { return null; } // nothing submitted
    }

    private OpenFocus.Dispatch focus(boolean titleFinger) { return focus(titleFinger,false,false); }

    private OpenFocus.Dispatch focus(boolean titleFinger,boolean headerDown,boolean fingerTab) {
        if (getBooleanField(currentInfo,"isFocused")) return null;
        if (ShellEntry.phone()) {
            if (!locked() && liveVisibleTask()!=null && !(boolean)callMethod(currentInfo,"hasParentTask"))
                reorderPhone();
            return null;
        }
        if (fingerTab && headerDown && titleFinger && hasTab()) {
            boolean trace=android.os.Trace.isEnabled();
            boolean home=launchFrame==null;
            if (trace) android.os.Trace.setCounter("PadFlow.tabOrder",home ? 5 : 3);
            Object txn=tabOrder();
            if (txn!=null) {
                // Same validated reorder, same one-shot handoff. The return
                // from offer isn't a focus acknowledgement.
                OpenFocus.Dispatch sent=OrderWriter.offer(organizer,txn,"tab",false);
                if (trace) android.os.Trace.setCounter("PadFlow.tabOrder",home ? 7 : 4);
                return sent;
            }
        }
        Object service=titleFinger ? directTitleService() : null;
        if (service!=null) return focusTitle(service,true);
        Class<?> reason=findClass("com.android.wm.shell.desktopmode.DesktopModeEventLogger$Companion$UnminimizeReason",
                decor.getClass().getClassLoader());
        // A parked icon and a rotated, fitted window can both have
        // perfectly unchanged WM bounds but a different Surface transform.
        if (headerDown && idle() && frontReady() && (hasTab() ||
                (drawn==Motion.Mode.NORMAL && m.atHome() &&
                        (m.x!=bounds.left || m.y!=bounds.top || m.scaleX()!=1 || m.scale!=1))))
            pressFront=new OpenFocus.Front(SystemClock.elapsedRealtime(),rotation,m.x,m.y,m.scaleX(),m.scale,lastRadius);
        boolean traceOrder=headerDown && hasTab() && android.os.Trace.isEnabled();
        if (traceOrder) android.os.Trace.setCounter("PadFlow.tabOrder",1);
        callMethod(getObjectField(decor,"mDesktopTasksController"),"moveTaskToFront",
                currentInfo,null,getStaticObjectField(reason,"UNKNOWN"));
        if (traceOrder) android.os.Trace.setCounter("PadFlow.tabOrder",2);
        return null;
    }

    void fromBar(BarLaunch.Request req) {
        if (req==null) return;
        acceptLateHint=false;
        if (req.mini()) landing.offer(1,appearedAt);
        if (handler.postDelayed(revealBarGrips,1000)) {
            barTransition=req.transition();
            barDrop=req.drop();
        }
    }

    boolean awaitingBarPose(Object binder) {
        return barTransition!=null && barTransition.equals(binder) && (landing.pending() || barDrop!=null);
    }

    boolean matchesBarChange(RunningTaskInfo info,Rect start,Rect end,Point offset) {
        return idle() && info.taskId==currentInfo.taskId &&
                token.equals(getObjectField(info,"token")) && ShellEntry.eligible(info) &&
                bounds.equals(end) && offsetX==0 && offsetY==0 && offset.equals(end.left,end.top) &&
                start.left==0 && start.top==0 && start.right==m.displayWidth &&
                start.bottom==m.displayHeight;
    }

    BarPose beginBarPose() {
        if (!idle() || barTransition==null || m.mode!=Motion.Mode.NORMAL ||
                m.fit.active() || viewport.adjusted || !ValueAnimator.areAnimatorsEnabled()) return null;
        if (barDrop!=null) {
            if (!barDrop.matches(rotation,(int)m.displayWidth,(int)m.displayHeight,
                    bounds.left,bounds.top,bounds.width(),bounds.height())) return null;
            barPose=new BarPose(barDrop);
        } else {
            int side=claim();
            if (side<0) return null;
            barPose=BarPose.reserve(m,side);
        }
        if (barPose!=null) {
            transformed=true;
            // Start the watchdog at the real first frame, not task appearance.
            if (handler.hasCallbacks(revealBarGrips)) {
                handler.removeCallbacks(revealBarGrips);
                handler.postDelayed(revealBarGrips,BarPose.watchdog(ValueAnimator.getDurationScale()));
            }
        }
        return barPose;
    }

    private void endBarPose() {
        if (barPose!=null) barPose.cancel();
        barPose=null;
    }

    private void revealBarGrips() {
        if (barTransition==null) return;
        barTransition=null;
        boolean reserved=barPose!=null && barDrop==null;
        boolean placed=barDrop!=null;
        barDrop=null;
        endBarPose();
        if (closed || header==null || !task.isValid()) return;
        try {
            drawn=null;
            if (reserved && slots.followForRail(m) && caption!=null) caption.keyboardFrame(frame);
            paint(reserved || placed);
            // A verified caption conversion can finish under a focused
            // parked tab. It gets no focus edge, so Home would bury it.
            if (!reserved && !placed && !lastFocused && m.mode==Motion.Mode.NORMAL)
                keepVisible(true);
            scheduleCorner(false);
        } catch (Throwable failure) { fail(failure); }
    }

    boolean afterBarTransition(Object record) {
        if (barTransition==null) return true;
        if (!barTransition.equals(getObjectField(record,"mToken"))) return false;
        // Observers run before the finish transaction. Unhide after it is submitted.
        handler.removeCallbacks(revealBarGrips);
        if (!handler.post(revealBarGrips)) revealBarGrips();
        return true;
    }

    // One verified launcher tap may precede the first visible input host.
    // Only consume it after the actual task wins its requested corner.
    private boolean nativeContact,coverQueued;
    private CornerTicket.Press coverPress=CornerTicket.Press.NONE;
    private int coverRotation;
    private final Runnable restoreCover=this::restoreCover;

    // The launcher reports only a completed tap. If its UP crosses the
    // handoff, recheck it on this task's loop, not inside the receiver.
    private final class CoverWait implements Runnable {
        final CornerTicket ticket;
        final int id;
        CoverWait(CornerTicket ticket,int id) { this.ticket=ticket; this.id=id; }

        @Override public void run() { handler.post(this::accept); }

        private void accept() {
            if (this!=coverWait) return;
            coverWait=null;
            CornerTicket.Press first=ticket.claimPress(id,landing,SystemClock.elapsedRealtime(),
                    SystemClock.uptimeMillis(),this);
            if (first.down()<0 || closed || currentInfo==null || currentInfo.taskId!=id ||
                    m.mode!=Motion.Mode.MINI || arrivingSide>=0 || menu!=null) return;
            CornerRelay.tile(10);
            adoptCover(first);
        }
    }
    private CoverWait coverWait;

    private CornerTicket.Press finishCover(CornerTicket ticket,int id) {
        long now=SystemClock.elapsedRealtime(),uptime=SystemClock.uptimeMillis();
        if (!nativeContact && !arrival.active() && coverWait==null) {
            CoverWait pendingTap=new CoverWait(ticket,id);
            if (ticket.awaitPress(id,landing,now,uptime,pendingTap)) {
                coverWait=pendingTap;
                CornerRelay.tile(9);
                return CornerTicket.Press.NONE;
            }
        }
        return ticket.claimPress(id,landing,now,uptime);
    }

    private void restoreCover() {
        if (!coverQueued) return;
        coverQueued=false;
        try {
            if (!nativeContact && rotation==coverRotation && atCoverSlot(coverPress) &&
                    SystemClock.uptimeMillis()-coverPress.down()<=400 &&
                    arrivingSide<0 && !arrival.active() && !miniTap.pending() &&
                    m.mode==Motion.Mode.MINI && drawn==Motion.Mode.MINI && arrivalReady() &&
                    menu==null && slots.keyboardTop()==Integer.MAX_VALUE && liveBounds(true) &&
                    !context.getSystemService(android.app.KeyguardManager.class).isKeyguardLocked() &&
                    toggleCompact(coverPress.down()+MiniTap.WINDOW_MS)) CornerRelay.tile(5);
        } catch (RuntimeException | LinkageError unavailable) { ShellEntry.report(unavailable); }
    }

    private boolean atCoverSlot(CornerTicket.Press first) {
        return DockLaunch.coverBounds(first.side(),rotation,m.displayWidth,m.displayHeight,
                m.x,m.y,m.w*m.scale,m.h*m.scale);
    }

    // The launcher never requests fullscreen. A second, physical contact
    // on this task can use the first tap only at the original corner.
    private void joinCover(CornerTicket.Press first,float x,float y) {
        if (first.centerUp()<0 || !atCoverSlot(first) || !arrivalReady() || menu!=null ||
                m.mode!=Motion.Mode.MINI || slots.keyboardTop()!=Integer.MAX_VALUE ||
                m.slotUser!=(int)callStaticMethod(android.os.UserHandle.class,"myUserId")) return;
        if (miniTap.joinCover(first,x-(m.x+m.w*m.scale*.5f),y-(m.y+m.h*m.scale*.5f)) &&
                android.os.Trace.isEnabled()) android.os.Trace.setCounter("PadFlow.coverPair",1);
    }

    private void adoptCover(CornerTicket.Press first) {
        long down=first.down();
        if (down<0 || nativeContact || arrival.active() || arrivalQueued || miniTap.pending() ||
                !arrivalReady() || !atCoverSlot(first) || m.slotUser!=(int)callStaticMethod(android.os.UserHandle.class,"myUserId") ||
                slots.keyboardTop()!=Integer.MAX_VALUE) return;
        coverRotation=rotation;
        coverPress=first;
        coverQueued=handler.postAtTime(restoreCover,down+MiniTap.WINDOW_MS);
        if (coverQueued) {
            // Continue the launcher's acknowledgement on the real mini.
            // Only the time remaining from the original DOWN belongs to it.
            if (header!=null) header.pressMini(down);
            CornerRelay.tile(4);
            planFooter();
        }
    }

    private final MiniTap.Arrival arrival;
    private int arrivingSide=-1;
    private boolean arrivalQueued;
    private final Runnable expireArrival=this::discardArrival;

    private void discardArrival() {
        cancelCover();
        if (arrival.active() && header!=null) header.releaseMiniPress();
        arrival.clear();
        if (arrivingSide<0) return;
        slots.cancelRoom(m);
        arrivingSide=-1;
        handler.removeCallbacks(expireArrival);
        if (!closed && header!=null && m.mode==Motion.Mode.NORMAL) request();
    }

    private void arrivalLanded(int side) {
        if (arrivingSide<0) return;
        handler.removeCallbacks(expireArrival);
        if (arrivingSide!=side || !lastFocused || locked()) arrival.clear();
        arrivingSide=-1;
        if (arrival.complete()) queueArrival();
        else if (arrival.dragging()) resumeArrival(true);
    }

    private boolean arrivalReady() {
        int displayRotation=context.getDisplay().getRotation();
        return lastFocused && idle() && rotation==displayRotation && !locked() &&
                getBooleanField(currentInfo,"isVisible");
    }

    private void queueArrival() {
        if (m.mode!=Motion.Mode.MINI || !arrivalReady()) {
            arrival.clear();
            return;
        }
        MiniTap.Arrival.Result result=arrival.transfer(m,SystemClock.uptimeMillis());
        if (result==MiniTap.Arrival.Result.SINGLE) {
            arrivalQueued=handler.postAtTime(restoreMini,miniTap.deadline());
            if (arrivalQueued) planFooter();
        } else if (result==MiniTap.Arrival.Result.FULL)
            arrivalQueued=handler.post(maximizeArrival);
    }

    // Never start a second Shell transition inside the OPEN finish callback.
    private final Runnable maximizeArrival=this::finishArrivalDouble;
    private static int arrivalDoubles;
    private void finishArrivalDouble() {
        if (!arrivalQueued) return;
        arrivalQueued=false;
        try {
            if (m.mode!=Motion.Mode.MINI || !arrivalReady() || focusedTask()==null) return;
            if (arrivalDoubles++<8) android.util.Log.d("PadFlowLift","arrival double");
            finish(Motion.Action.FULL);
        } catch (Throwable failure) { fail(failure); }
    }

    private static int arrivalDrags;

    private void resumeArrival(boolean inFinish) {
        Motion.Grip start=arrival.resumeGrip(m,SystemClock.uptimeMillis());
        if (start==null || drawn!=Motion.Mode.MINI || !arrivalReady()) {
            arrival.clear();
            return;
        }
        // Shell owns the finish transaction. Reuse the current grip and
        // pointer stream, never synthesize DOWN or dispatch a second OPEN.
        cancelTap();
        miniTap.interrupt();
        downX=arrival.x; downY=arrival.y;
        if (start==Motion.Grip.MOVE) veil.interruptDraw();
        beginGrip(header,start);
        dragged=true;
        directTouch=false;
        tracking=grip==Motion.Grip.MOVE;
        if (tracking) {
            velocity.sample(arrival.down,downX,downY);
            velocity.sample(arrival.last,arrival.currentX,arrival.currentY);
        }
        m.drag(grip,arrival.currentX-downX,arrival.currentY-downY);
        arrival.clear();
        request();
        if (arrivalDrags<8) {
            arrivalDrags++;
            android.util.Log.d("PadFlowLift",inFinish ? "arrival drag finish" : "arrival drag move");
        }
    }

    private void arrivalContact(GripLayer view,MotionEvent e) {
        int action=e.getActionMasked();
        if (view!=header || !arrivalReady() || e.getPointerCount()!=1 || (e.getFlags()&3)!=0 ||
                !e.isFromSource(InputDevice.SOURCE_TOUCHSCREEN) ||
                e.getToolType(0)!=MotionEvent.TOOL_TYPE_FINGER) {
            arrival.clear();
        } else if (action==MotionEvent.ACTION_DOWN) {
            if (arrival.start(arrivingSide,m,e.getDownTime(),e.getPointerId(0),e.getRawX(),e.getRawY()))
                view.pressMini(e.getDownTime());
        } else if (action==MotionEvent.ACTION_UP || action==MotionEvent.ACTION_MOVE) {
            arrival.track(e.getDownTime(),e.getEventTime(),e.getPointerId(0),
                    e.getRawX(),e.getRawY(),slop,action==MotionEvent.ACTION_UP);
            if (arrivingSide<0 && arrival.complete()) queueArrival();
            else if (arrivingSide<0 && arrival.dragging()) resumeArrival(false);
        } else arrival.clear();
        if ((!arrival.active() && !arrivalQueued || arrival.dragging()) && header!=null)
            header.releaseMiniPress();
    }

    // Created only for a second same-side mini. No global cache, no
    // task snapshots and no polling while the user is moving a window.
    private MiniReserve reserve;
    private RecentLanding.Reserve expiredMini;

    private void discardReserve() {
        expiredMini=null;
        if (reserve!=null) reserve.clear();
    }

    private boolean quietMini(int user,int r,boolean right) {
        return idle() && drawn==Motion.Mode.MINI && m.miniTranslationOnly() &&
                m.dockedRight()==right && m.slotUser==user && rotation==r && !exiting &&
                !landing.pending() && !cover.active() && !miniTap.pending() &&
                driver==null && menu==null && barTransition==null && !viewport.adjusted &&
                currentInfo!=null && getBooleanField(currentInfo,"isVisible");
    }

    private void miniCommitted() {
        layers.landed(this);
        if (group.size()!=2 || !focusedMini() ||
                !"clover".equals(android.os.Build.DEVICE) || m.density!=1.75f) return;
        for (int i=0;i<2;i++) group.valueAt(i).discardReserve();
        scheduleReserve(false);
    }

    private void retryMini() {
        RecentLanding.Reserve prior=expiredMini;
        expiredMini=null;
        if (reserve!=null || group.size()!=2 || m.density!=1.75f ||
                !prior.retry(SystemClock.elapsedRealtime(),m.slotUser,rotation,
                        m.dockedRight() ? 1 : 0,bounds.width(),bounds.height()) ||
                !quietMini(m.slotUser,rotation,m.dockedRight())) return;
        scheduleReserve(true);
    }

    private void scheduleReserve(boolean retry) {
        reserve=new MiniReserve(retry);
        if (!handler.postDelayed(reserve,RecentLanding.Reserve.DELAY)) reserve=null;
    }

    private final class MiniReserve implements Runnable,android.os.MessageQueue.IdleHandler {
        final long start=SystemClock.elapsedRealtime();
        final boolean right=m.dockedRight();
        final boolean retry;
        int incoming=-1;
        final Runnable expire=this::expire;
        RecentLanding.Reserve key;
        Configuration config;
        GripLayer spare;

        MiniReserve(boolean retry) { this.retry=retry; }

        private void expire() {
            if (reserve==this && !retry && spare!=null && lastFocused && rotation==1)
                expiredMini=key;
            clear();
        }

        private boolean fullscreenPeer() {
            Object service=callStaticMethod(findClass("android.app.ActivityTaskManager",null),"getService");
            Object root=callMethod(service,"getFocusedRootTaskInfo");
            if (root==null || getIntField(root,"userId")!=m.slotUser || getIntField(root,"displayId")!=0 ||
                    !getBooleanField(root,"isFocused") || !getBooleanField(root,"isVisible") ||
                    !getBooleanField(root,"supportsMultiWindow") || !getBooleanField(root,"isResizeable") ||
                    (int)callMethod(root,"getWindowingMode")!=1 || (int)callMethod(root,"getActivityType")!=1 ||
                    (boolean)callMethod(root,"hasParentTask")) return false;
            incoming=getIntField(root,"taskId");
            return incoming>0 && group.get(incoming)==null;
        }

        @Override public void run() {
            if (reserve!=this) return;
            if (handler.postDelayed(expire,RecentLanding.Reserve.TTL))
                Looper.myQueue().addIdleHandler(this);
            else clear();
        }

        @Override public boolean queueIdle() {
            boolean ready=false;
            try {
                long now=SystemClock.elapsedRealtime();
                int currentRotation=context.getDisplay().getRotation();
                if (reserve!=this || now-start>900 || group.size()!=2 || (retry ? lastFocused : !lastFocused) ||
                        !quietMini(m.slotUser,rotation,right) || rotation!=currentRotation ||
                        group.get(currentInfo.taskId)!=TaskWindow.this ||
                        !group.valueAt(group.valueAt(0)==TaskWindow.this ? 1 : 0)
                                .quietMini(m.slotUser,rotation,right) ||
                        slots.keyboardTop()!=Integer.MAX_VALUE || locked() ||
                        context.getSystemService(android.app.KeyguardManager.class).isKeyguardLocked())
                    return false;
                if (retry && (!fullscreenPeer() || SystemClock.elapsedRealtime()-start>900)) return false;
                RecentLanding.Stage size=RecentLanding.geometry(m.slotUser,rotation,
                        Math.round(m.displayWidth),Math.round(m.displayHeight),m.density,right ? 1 : 0,now);
                if (size==null || bounds.width()!=size.width() || bounds.height()!=size.height())
                    return false;
                config=new Configuration(context.getResources().getConfiguration());
                key=new RecentLanding.Reserve(size);
                ShellEntry.liftPhase(61);
                spare=new GripLayer(context,TaskWindow.this,false);
                spare.prepareMini(size);
                ShellEntry.liftPhase(62);
                ready=true;
            } catch (RuntimeException | LinkageError unavailable) {
                // A failed speculation must never detach the real mini.
            } finally {
                if (!ready) clear();
            }
            return false;
        }

        GripLayer take(TaskWindow next,RecentLanding.Stage size) {
            if (spare==null || closed || header==null || !task.isValid() ||
                    (retry && (next.currentInfo==null || next.currentInfo.taskId!=incoming)) ||
                    next.context!=context || next.handler.getLooper()!=handler.getLooper() ||
                    !key.accepts(size,SystemClock.elapsedRealtime()) ||
                    !config.equals(context.getResources().getConfiguration()) ||
                    m.slotUser!=size.user() || rotation!=size.rotation() || !compactCandidate() ||
                    m.dockedRight()!=right ||
                    !getBooleanField(currentInfo,"isVisible")) return null;
            GripLayer result=spare;
            spare=null;
            clear();
            return result;
        }

        void clear() {
            handler.removeCallbacks(this);
            handler.removeCallbacks(expire);
            handler.getLooper().getQueue().removeIdleHandler(this);
            if (reserve==this) reserve=null;
            if (spare!=null) { spare.release(); spare=null; }
        }
    }

    private GripLayer borrowMini(RecentLanding.Stage stage) {
        if (group.size()!=3 || !DockLaunch.isCorner(stage.side())) return null;
        for (int i=0;i<3;i++) {
            TaskWindow w=group.valueAt(i);
            if (w!=this && w.reserve!=null) {
                GripLayer spare=w.reserve.take(this,stage);
                if (spare!=null) return spare;
            }
        }
        return null;
    }

    private GripLayer standby;
    private RecentLanding.Stage stagedSize;
    private final Runnable prime=this::primeHeader, expirePrime=this::clearStandby;

    private void createGrips(RunningTaskInfo info,SideBridge mounting,boolean night,
                             boolean focused,GripLayer prepared) {
        header=prepared;
        if (mounting!=null) mounting.mounting(info,token,rotation,bounds,SideArrival.BEGIN);
        ShellEntry.liftPhase(11);
        if (header==null) header=new GripLayer(context,this,false);
        ShellEntry.liftPhase(12);
        header.updateDots(info.taskDescription,night,focused);
        if (mounting!=null) mounting.mounting(info,token,rotation,bounds,SideArrival.TOP_HOST);
        footer=new GripLayer(context,this,true);
        if (arrivingSide>=0) ShellEntry.liftPhase(65);
    }

    // Do not hold up onTaskAppeared. A matching hint can arrive while
    // the organizer is still waiting for the first visible configuration.
    private void primeHeader() {
        GripLayer candidate=null;
        try {
            if (closed || header!=null || standby!=null || barTransition!=null ||
                    !landing.lifted() || !task.isValid() || currentInfo==null ||
                    getBooleanField(currentInfo,"isVisible") || !ShellEntry.eligible(currentInfo) ||
                    !token.equals(getObjectField(currentInfo,"token")) ||
                    (boolean)callMethod(currentInfo,"hasParentTask") || locked() ||
                    slots.keyboardTop()!=Integer.MAX_VALUE) return;
            Object layout=callMethod(displays,"getDisplayLayout",0);
            if (layout==null) return;
            RecentLanding.Stage stage=landing.stage(getIntField(currentInfo,"userId"),
                    getIntField(layout,"mRotation"),getIntField(layout,"mWidth"),
                    getIntField(layout,"mHeight"),m.density,SystemClock.elapsedRealtime());
            if (stage==null) return;
            ShellEntry.liftPhase(16);
            // Never call setView here: it would compete with the first
            // visibility callback. A spare is still hidden and non-touchable.
            candidate=borrowMini(stage);
            if (candidate==null) candidate=new GripLayer(context,this,false);
            else ShellEntry.liftPhase(63);
            if (closed || header!=null || !handler.postDelayed(expirePrime,RecentLanding.Stage.TTL))
                return;
            stagedSize=stage;
            standby=candidate;
            candidate=null;
            ShellEntry.liftPhase(17);
            if (ValueAnimator.areAnimatorsEnabled()) {
                if (slots.adoptRoom(currentInfo.taskId,token,m,stage)) ShellEntry.liftPhase(30);
                else if (slots.stageRoom(m,stage,System.nanoTime())) ShellEntry.liftPhase(24);
            }
        } catch (RuntimeException | LinkageError unavailable) {
            // The ordinary visible install is independent of this preparation.
        } finally {
            if (candidate!=null) candidate.release();
        }
    }

    private GripLayer takeStandby() {
        if (stagedSize==null || !stagedSize.matches(m.slotUser,rotation,bounds.width(),
                bounds.height(),arrivingSide,SystemClock.elapsedRealtime())) {
            clearStandby();
            return null;
        }
        handler.removeCallbacks(expirePrime);
        GripLayer result=standby;
        standby=null; stagedSize=null;
        ShellEntry.liftPhase(18);
        if (result.inert()) {
            try {
                result.adoptMini(this,frame);
                ShellEntry.liftPhase(64);
            } catch (RuntimeException | LinkageError unavailable) {
                result.release();
                return null;
            }
        }
        return result;
    }

    private void clearStandby() {
        slots.cancelRoom(m);
        handler.removeCallbacks(prime);
        handler.removeCallbacks(expirePrime);
        if (standby!=null) standby.release();
        standby=null; stagedSize=null;
    }

    void acceptHint(CornerTicket ticket) {
        if (!acceptLateHint || closed || !ticket.deliver(currentInfo.taskId,appearedAt,
                SystemClock.elapsedRealtime(),landing)) return;
        acceptLateHint=false;
        scheduleCorner(false);
        if (header==null && landing.lifted() && "clover".equals(android.os.Build.DEVICE) &&
                !getBooleanField(currentInfo,"isVisible")) {
            ShellEntry.liftPhase(15);
            handler.post(prime);
        }
    }

    private void scheduleCorner(boolean geometryChanged) {
        if (!landing.pending()) return;
        handler.removeCallbacks(recentCorner);
        long delay=landing.delay(SystemClock.elapsedRealtime(),header!=null,
                getBooleanField(currentInfo,"isFocused"),geometryChanged);
        // Record visibility but never run the 420 ms fallback spring on top
        // of a fullscreen CHANGE. Finish or its watchdog releases the hold.
        if (delay>=0 && barTransition==null) handler.postDelayed(recentCorner,delay);
    }

    private void land() {
        try {
            if (closed || header==null || !task.isValid() || !pending.isEmpty() ||
                    source!=null || locked() || m.mode!=Motion.Mode.NORMAL || m.animating()) return;
            int side=landing.take(SystemClock.elapsedRealtime(),getBooleanField(currentInfo,"isVisible"),
                    getBooleanField(currentInfo,"isFocused"));
            if (side>=0) animateCorner(side);
        } catch (Throwable failure) { fail(failure); }
    }

    private void animateCorner(int side) {
        discardArrival();
        m.begin();
        m.end(Motion.Grip.MOVE,side==0?m.left:m.right,m.top,0,0,0,0,false,System.nanoTime());
        if (!ValueAnimator.areAnimatorsEnabled()) m.step(Long.MAX_VALUE);
        request();
    }

    private boolean idle() { return idle(false); }

    private boolean idle(boolean allowTitle) {
        return handler.getLooper()==Looper.myLooper() && !closed && header!=null &&
                (source==null || (allowTitle && source==header)) && !commit && pending.isEmpty() && !m.animating() &&
                !entry.active() && task.isValid();
    }

    private int claim() {
        long now=SystemClock.elapsedRealtime();
        if (!landing.pending() || locked()) return -1;
        int side=landing.takeForShell(now,getBooleanField(currentInfo,"isVisible"),lastFocused);
        if (side>=0) handler.removeCallbacks(recentCorner);
        return side;
    }

    EnterPose enterFrame(ValueAnimator animator,SurfaceControl leash,Rect rect,CornerTicket ticket) {
        float f=animator.getAnimatedFraction();
        if (!entry.active()) {
            if (!EnterPose.canStart(f) || !idle() || m.mode!=Motion.Mode.NORMAL ||
                    !leash.isValid() || !(boolean)callMethod(task,"isSameSurface",leash)) return null;
            acceptHint(ticket);
            boolean lifted=landing.lifted();
            int side=claim();
            if (side<0 || !entry.begin(animator,m,side,f,lifted)) return null;
            discardArrival();
            // The system drives these frames. Do not race it with a local spring.
            handler.postDelayed(entryTimeout,1800);
            transformed=true;
        }
        return entry.sample(animator,f,rect.left,rect.top,rect.width(),rect.height()) ? entry : null;
    }

    boolean entering(Object animator) { return entry.owns(animator); }
    void cancelEntry(Object animator) { entry.cancel(animator); }

    EnterPose finishEntry(ValueAnimator animator,Point offset,Rect finalBounds) {
        if (!entry.owns(animator)) return null;
        if (closed || !bounds.equals(finalBounds) || locked() || !task.isValid() ||
                !entry.finish(animator,animator.getAnimatedFraction(),offset.x,offset.y)) {
            abortEntry();
            return null;
        }
        handler.removeCallbacks(entryTimeout);
        // Refresh the hit shield on the first frame after Shell's finish transaction.
        request();
        return entry;
    }

    void abortEntry() {
        handler.removeCallbacks(entryTimeout);
        entry.reset();
        if (closed) return;
        m.hide();
        recover();
    }

    void rotationStarted(int to) {
        if (m.mode==Motion.Mode.NORMAL || !idle() || rotation!=to || m.slotRotation!=to ||
                m.departing() || barTransition!=null || offsetX!=0 || offsetY!=0 ||
                !getBooleanField(currentInfo,"isVisible") || locked() || !liveBounds(lastFocused)) return;
        request();
    }

    private void finishKeyboardRotation(Object change,SurfaceControl.Transaction finish) {
        if (!viewport.adjusted || finish==null || change==null || !lastFocused ||
                reopening || offsetX!=0 || offsetY!=0 || barTransition!=null ||
                !viewport.finishRotation(m,(int)callMethod(change,"getStartRotation"),
                        (int)callMethod(change,"getEndRotation"),slots.keyboardTop()) ||
                !bounds.equals(callMethod(change,"getEndAbsBounds"))) return;
        int displayRotation=context.getDisplay().getRotation();
        if (rotation!=displayRotation || !liveBounds(true)) return;
        // Shell restores the native position and crop here. Repainting on
        // the next vsync alone exposes the full task for a frame.
        finish.setCrop(task,new Rect(0,0,bounds.width(),viewport.height))
                .setPosition(task,m.x,viewport.y);
    }

    void transitionFinished(RunningTaskInfo info,boolean aborted,SurfaceControl.Transaction finish,
                            CornerTicket ticket,Object change) {
        if (closed || handler.getLooper()!=Looper.myLooper() || !token.equals(getObjectField(info,"token")))
            return;
        layers.schedule();
        if (aborted) {
            cancelReopen();
            cancelCorner();
            if (entry.active()) abortEntry();
            if (barPose!=null) { endBarPose(); m.hide(); recover(); }
            return;
        }
        if (!idle() || !ShellEntry.eligible(info) || !getBooleanField(info,"isVisible")) return;
        if (m.mode==Motion.Mode.NORMAL) {
            acceptHint(ticket);
            boolean lifted=landing.lifted();
            int side=claim();
            if (side<0) {
                if (reopening) {
                    if (reopenTarget==null && normalForPlacement(true) && slots.normalPeer(m)==null &&
                            slots.keyboardTop()==Integer.MAX_VALUE)
                        reopenTarget=slots.reopen.preview(info.taskId,token,m);
                    if (finish!=null && reopenTarget!=null && normalForPlacement(true) && !locked())
                        finish.setPosition(task,reopenTarget.x(),reopenTarget.y());
                    handler.post(afterReopen);
                }
                if (finish!=null && !locked()) TaskCurve.apply(finish,task,m.bufferRadius(false));
                if ((m.fit.active() || viewport.adjusted || slots.keyboardTop()!=Integer.MAX_VALUE) &&
                        !locked()) {
                    // Shell's finish may restore the full task crop even when
                    // the new IME top was already delivered before this callback.
                    if (viewport.adjusted) imeCrop=-1;
                    request();
                    finishKeyboardRotation(change,finish);
                }
                return;
            }
            if (!lifted || finish==null) { animateCorner(side); return; }
            // A lifted task has already shrunk in the launcher. Preserve its
            // edge in Shell's own finish transaction instead of replaying
            // a second animation from the ordinary centered bounds.
            if (!m.reserveCorner(side)) { discardArrival(); return; }
            CornerTicket.Press first=DockLaunch.isCorner(side) && arrivingSide==side
                    ? finishCover(ticket,info.taskId) : CornerTicket.Press.NONE;
            if (arrival.active() && !arrival.dragging()) joinCover(first,arrival.x,arrival.y);
            arrivalLanded(side);
            if (group.size()>1) {
                try {
                    finish.addTransactionCommittedListener(handler::post,this::miniCommitted);
                } catch (RuntimeException | LinkageError unavailable) { ShellEntry.report(unavailable); }
            }
            request();
            if (first.down()>=0) adoptCover(first);
        }
        // A focus/reorder transition can overwrite an unchanged compact task.
        // Only append to a simple matching finish; Shell alone submits it.
        if (locked()) return;
        if (finish!=null) {
            if (slots.followForRail(m) && caption!=null) caption.keyboardFrame(finish);
            finish.setScale(task,m.scaleX(),m.scale).setPosition(task,m.x+offsetX,m.y+offsetY);
            TaskCurve.apply(finish,task,m.bufferRadius(false));
            transformed=true;
        } else request();
    }

    // When all layouts already exist the only missing fact can be focus.
    // Check again from the posted callback; never move a task in the observer.
    boolean placementRegistered(SparseArray<TaskWindow> windows) {
        if (!opening || windows.size()<2 || !placementCandidate()) return false;
        windows=visibleForOpen(windows);
        int count=windows.size();
        if (count<2 || count>4 || slots.keyboardTop()!=Integer.MAX_VALUE || !normalGroup(windows))
            return false;
        Motion peer=slots.normalPeer(m);
        boolean found=false;
        for (int i=0;i<count;i++) {
            TaskWindow w=windows.valueAt(i);
            if (w==this) continue;
            if (count==2 && w.m==peer && token.equals(w.previewToken) && lastFocused && !w.lastFocused)
                return true;
            if (!compatible(w)) return false;
            if (w.m==peer) found=true;
        }
        return found;
    }

    // Only a newly appeared task, not every focus change or user drag.
    // Run after Shell applies its finish transaction and recheck both owners.
    void afterOpen(Object expected,SparseArray<TaskWindow> windows,int openingMode,boolean early) {
        boolean newTask=openingMode==1;
        if (reopening && handler.getLooper()==Looper.myLooper() && token.equals(expected)) {
            restoreHome(false);
            return;
        }
        if (windows.size()>1 && android.util.Log.isLoggable("PadFlowPlace",android.util.Log.DEBUG))
            android.util.Log.d("PadFlowPlace","fresh="+opening+" ready="+normalForPlacement(true)
                    +" focus="+lastFocused+" peer="+(slots.normalPeer(m)!=null)
                    +" candidate="+placementCandidate()+" new="+newTask+" early="+early);
        if (!opening || closed || handler.getLooper()!=Looper.myLooper() ||
                !token.equals(expected)) return;
        opening=false;
        long now=SystemClock.elapsedRealtime();
        if (windows.size()<2 || !placementCandidate() || locked() || now-appearedAt>1200) return;
        windows=visibleForOpen(windows);
        Motion peer=slots.normalPeer(m);
        if (peer==null) return;
        if (windows.size()>=3 && normalGroup(windows)) {
            if (newTask) placeGroup(windows,false);
            return;
        }
        for (int i=0;i<windows.size();i++) {
            TaskWindow other=windows.valueAt(i);
            if (other.m!=peer) continue;
            if (windows.size()==2 && SideArrival.finishPair(openingMode,
                    other.releasePicker!=null || other.returningPull,other.previewToken,token)) {
                // A touch on content (not the grip) may have already
                // returned focus. Keep the completed layout, not the focus.
                if (other.acceptReturnedFocus(this)) return;
                // A press during OPEN can temporarily return focus to the old
                // window. Do not rewind a valid visual slide and run it again.
                if ((other.lastFocused || !lastFocused) && other.previewMatches(this) &&
                        slots.openFocus.awaitPreview(placementKey,other.placementKey,appearedAt,
                                now,lastFocused,other.lastFocused,other.previewPlan)) {
                    other.previewEvent("await focus");
                    return; // original preview watchdog remains armed
                }
                if (other.confirmPreview(this)) return;
            }
            if (!compatible(other)) return;
            if (lastFocused && !other.lastFocused) placePair(other);
            else if (newTask && windows.size()==2 && slots.keyboardTop()==Integer.MAX_VALUE) {
                slots.openFocus.await(placementKey,other.placementKey,appearedAt,now,
                        lastFocused,other.lastFocused);
                if (android.util.Log.isLoggable("PadFlowPlace",android.util.Log.DEBUG))
                    android.util.Log.d("PadFlowPlace","awaitFocus="+slots.openFocus.waiting());
            }
            return;
        }
    }

    // An old desktop can keep suspended tasks registered. They have no grip
    // or visible slot and must not count against the active layout.
    private static SparseArray<TaskWindow> visibleForOpen(SparseArray<TaskWindow> all) {
        SparseArray<TaskWindow> visible=null;
        for (int i=0;i<all.size();i++) {
            if (all.valueAt(i).header!=null) continue;
            if (visible==null) visible=all.clone();
            visible.delete(all.keyAt(i));
        }
        return visible==null ? all : visible;
    }

    private static boolean normalGroup(SparseArray<TaskWindow> windows) {
        for (int i=0;i<windows.size();i++)
            if (windows.valueAt(i).m.mode!=Motion.Mode.NORMAL) return false;
        return true;
    }

    private void placeGroup(SparseArray<TaskWindow> windows,boolean retry) {
        int count=windows.size();
        if (count>4 || slots.keyboardTop()!=Integer.MAX_VALUE || !placementCandidate() || locked()) {
            slots.openFocus.cancel();
            return;
        }
        Motion peer=slots.normalPeer(m);
        TaskWindow previous=null,older=null,oldest=null;
        for (int i=0;i<count;i++) {
            TaskWindow w=windows.valueAt(i);
            if (w==this) continue;
            if (!compatible(w) || (w.lastFocused && w.m!=peer)) {
                slots.openFocus.cancel();
                return;
            }
            if (w.m==peer) previous=w;
            else if (older==null) older=w;
            else oldest=w;
        }
        if (previous==null || older==null) { slots.openFocus.cancel(); return; }
        Object last=oldest==null ? null : oldest.placementKey;
        long now=SystemClock.elapsedRealtime();
        if (retry) {
            if (!slots.openFocus.take(placementKey,previous.placementKey,older.placementKey,last,
                    now,lastFocused,previous.lastFocused)) return;
        } else if (!lastFocused || previous.lastFocused) {
            slots.openFocus.await(placementKey,previous.placementKey,older.placementKey,last,
                    appearedAt,now,lastFocused,previous.lastFocused);
            return;
        }
        for (int i=0;i<count;i++)
            if (!windows.valueAt(i).liveBounds(windows.valueAt(i)==this)) return;
        boolean moved=count==3 ? slots.avoidThird(m,peer,older.m,System.nanoTime())
                : slots.avoidGroup(m,count,System.nanoTime());
        if (!moved) return;
        boolean animate=ValueAnimator.areAnimatorsEnabled();
        SlideBatch batch=new SlideBatch();
        for (int i=0;i<count;i++) windows.valueAt(i).commitSlide(animate,batch);
    }

    private boolean compatible(TaskWindow other) {
        return other.placementCandidate() && rotation==other.rotation &&
                getIntField(currentInfo,"userId")==getIntField(other.currentInfo,"userId");
    }

    boolean awaitingFocus() { return slots.openFocus.isFront(placementKey); }

    void focusUpdated(SparseArray<TaskWindow> all) {
        SparseArray<TaskWindow> windows=visibleForOpen(all);
        if (windows.size()>=3 && normalGroup(windows)) { placeGroup(windows,true); return; }
        if (windows.size()!=2) { slots.openFocus.cancel(); return; }
        TaskWindow other=windows.valueAt(windows.valueAt(0)==this ? 1 : 0);
        SideLanding.Plan waiting=slots.openFocus.preview();
        if (!slots.openFocus.take(placementKey,other.placementKey,SystemClock.elapsedRealtime(),
                lastFocused,other.lastFocused)) return;
        if (waiting!=null) {
            if (waiting==other.previewPlan && token.equals(other.previewToken)) {
                if (placementCandidate() && !locked()) other.confirmPreview(this);
                else other.cancelPreview();
            }
            return;
        }
        if (android.util.Log.isLoggable("PadFlowPlace",android.util.Log.DEBUG))
            android.util.Log.d("PadFlowPlace","focusArrived="+(placementCandidate() && compatible(other)));
        // The pair may have moved, hidden, or been reconfigured since OPEN.
        // Consume even a failed match: a later tap must never move old tasks.
        if (placementCandidate() && compatible(other) && !locked()) placePair(other);
    }

    private void placePair(TaskWindow other) {
        if (!slots.avoidNewWindow(m,other.m,System.nanoTime())) return;
        boolean animate=ValueAnimator.areAnimatorsEnabled();
        SlideBatch batch=new SlideBatch();
        other.commitSlide(animate,batch);
        commitSlide(animate,batch);
    }

    private void commitSlide(boolean animate,SlideBatch batch) {
        if (!m.animating()) return;
        slide=batch;
        commit=true;
        if (!animate) m.step(Long.MAX_VALUE);
        request();
    }

    // WM can already have confirmed the new bounds when a header DOWN
    // interrupts the still-running sidebar CLOSE. Keep its old origin as
    // an identity check only, not as a destination for the gesture.
    private boolean landed(SideLanding.Plan plan) {
        return plan!=null && plan==sentPlan && slideTo.equals(bounds) &&
                plan.landed(placementKey,m.slotUser,rotation,slideSent,SystemClock.elapsedRealtime(),
                        slideFrom.left,slideFrom.top,bounds.left,bounds.top,bounds.width(),bounds.height());
    }

    // Use the last submitted pose, not a sampled future drag target.
    // The start copy and the finish observer each revalidate the task.
    boolean hasTab() { return drawn==Motion.Mode.TAB && m.mode==Motion.Mode.TAB; }

    boolean launcherProjected() {
        return launchFrame==null && m.launcherProjection(drawn,transformed);
    }

    boolean inLauncher() { return launchFrame!=null; }
    boolean launcherOwner(Object binder) { return launchFrame!=null && launchFrame.owns(binder); }

    void launcherSent(Object binder,RunningTaskInfo info,Rect dst) {
        if (!token.equals(getObjectField(info,"token")) || dst.left!=Math.round(m.x) ||
                dst.top!=Math.round(m.y) || dst.width()!=bounds.width() || dst.height()!=bounds.height()) return;
        // Also retain the parent of an already parked badge. Otherwise
        // its first focus repaint adds the full side offset a second time
        // and the input region disappears with the task.
        launchFrame=new SideArrival.LaunchFrame(binder,rotation,dst.left,dst.top,m.scaleX(),m.scale);
        if (drawn==Motion.Mode.TAB && group.size()==1 && OrderWriter.supported(organizer))
            OrderWriter.warm();
        if (android.os.Trace.isEnabled()) android.os.Trace.setCounter("PadFlow.launchParent",
                drawn==Motion.Mode.TAB ? 3 : drawn==Motion.Mode.MINI ? 1 : 2);
    }

    // Finish reparents the child back to the display. Restore the last
    // submitted absolute pose in that transaction, not a later focus frame.
    void finishLauncher(Object binder,SurfaceControl.Transaction tx) {
        SideArrival.LaunchFrame p=launchFrame;
        if (p==null || !p.owns(binder)) return;
        launchFrame=null;
        if (android.os.Trace.isEnabled()) android.os.Trace.setCounter("PadFlow.launchParent",0);
        if (closed || header==null || !task.isValid() || !pending.isEmpty() || m.departing() ||
                p.rotation!=rotation || cover.active() || locked()) return;
        if (tx==null) { request(); return; }
        tx.setPosition(task,p.x,p.y).setScale(task,p.sx,p.sy);
        if (tabClipped && imeCrop>0) {
            localCrop.set(0,0,bounds.width(),imeCrop);
            tx.setCrop(task,localCrop);
        }
        TaskCurve.apply(tx,task,tabClipped ? lastRadius : m.bufferRadius(false)/m.lift.factor);
    }

    // A stationary companion is not the app being launched. Only the
    // verified Quickstep runner receives mini or fitted-normal positions.
    Point launcherPose(RunningTaskInfo info,Object change,boolean launcher) {
        // A closing translucent picker can give focus to the pinned
        // task. Focus alone must not invalidate its stationary tab.
        if (!hasTab() && !(launcher && launcherProjected() && !exiting && driver==null &&
                !landing.pending() && !cover.active() && !miniTap.pending() && menu==null &&
                !veil.visible() && !veil.moving() && !leadAlpha && imeCrop==0 &&
                slots.keyboardTop()==Integer.MAX_VALUE && currentInfo!=null &&
                getBooleanField(currentInfo,"isVisible") && !(boolean)callMethod(info,"hasParentTask")))
            return null;
        if (!idle()) return tabSkip(!pending.isEmpty() ? 11 : commit ? 12 : 1);
        if (m.departing() || barTransition!=null) return tabSkip(2);
        if (offsetX!=0 || offsetY!=0 || viewport.adjusted) return tabSkip(3);
        if (!token.equals(getObjectField(info,"token")) || !ShellEntry.eligible(info) ||
                getIntField(info,"userId")!=m.slotUser) return tabSkip(4);
        if (callMethod(change,"getParent")!=null) return tabSkip(5);
        if ((int)callMethod(change,"getStartRotation")!=(int)callMethod(change,"getEndRotation"))
            return tabSkip(6);
        if (!bounds.equals(callMethod(change,"getStartAbsBounds"))) return tabSkip(7);
        if (!bounds.equals(callMethod(change,"getEndAbsBounds"))) return tabSkip(8);
        if (locked()) return tabSkip(9);
        if (!projectionDisplay()) return tabSkip(10);
        return new Point(Math.round(m.x),Math.round(m.y));
    }

    private boolean projectionDisplay() {
        // DisplayController replaces its configuration context on rotation.
        // The one captured at onTaskAppeared can still report the old turn.
        // Re-read both members of the current display record, not a cached
        // Context or just the orientation of the task's unchanged bounds.
        Context live=(Context)callMethod(displays,"getDisplayContext",0);
        Object layout=callMethod(displays,"getDisplayLayout",0);
        android.view.Display display=live==null ? null : live.getDisplay();
        return display!=null && display.getDisplayId()==0 && layout!=null &&
                SideArrival.parkedDisplay(rotation,m.slotRotation,display.getRotation(),
                        getIntField(layout,"mRotation"),m.displayWidth,m.displayHeight,
                        getIntField(layout,"mWidth"),getIntField(layout,"mHeight"));
    }

    private static Point tabSkip(int reason) {
        if (android.os.Trace.isEnabled()) android.os.Trace.setCounter("PadFlow.tabSkip",reason);
        return null;
    }

    Point sidebarPose(RunningTaskInfo info,Object change) {
        if (closed || header==null || !task.isValid() || !token.equals(getObjectField(info,"token")) ||
                !ShellEntry.eligible(info) || callMethod(change,"getParent")!=null ||
                (int)callMethod(change,"getStartRotation")!=(int)callMethod(change,"getEndRotation") ||
                drawn!=Motion.Mode.NORMAL || barTransition!=null || m.fit.active() || viewport.adjusted ||
                slots.keyboardTop()!=Integer.MAX_VALUE || offsetX!=0 || offsetY!=0 || imeCrop!=0) return null;
        Rect original=(Rect)callMethod(change,"getStartAbsBounds");
        int displayRotation=context.getDisplay().getRotation();
        if (!original.equals(callMethod(change,"getEndAbsBounds")) || displayRotation!=rotation) return null;
        if (grabbed!=null && (original.equals(bounds) ||
                (original.equals(slideFrom) && landed(grabbed.plan)))) return validGrab() ?
                    new Point(Math.round(grabbed.x),Math.round(grabbed.y)) : null;
        if (source!=null || m.scaleX()!=1 || m.scale!=1 || m.lift.factor!=1 || locked())
            return null;
        // A matching sidebar CLOSE can precede the final animator pulse.
        // Serialize the two writers before the default handler copies a pose.
        if (driver!=null && original.equals(bounds) && !lastFocused && liveBounds(false))
            reclaimSidebarPose();
        SideLanding.Plan plan=slide==null ? previewPlan : slide.linked;
        if (commit && plan!=null && releasePicker!=null && original.equals(bounds) &&
                pending.isEmpty() && matchesPreview(plan) &&
                ((driver==null && liveBounds(false)) || returnedPose())) {
            return new Point(Math.round(m.x),Math.round(m.y));
        }
        if (driver!=null) return null;
        if (correctSidebarOrigin(original)) return new Point(slideTo.left,slideTo.top);
        long age=SystemClock.elapsedRealtime()-slideSent;
        if (slideSent<0 || age<0 || age>750 || !slideFrom.equals(original) || lastFocused ||
                commit || m.animating() || !liveBounds(false)) return null;
        if (pending.isEmpty() ? !bounds.equals(slideTo) || !placementCandidate() :
                !bounds.equals(slideFrom) || !pending.equals(slideTo)) return null;
        return new Point(slideTo.left,slideTo.top);
    }

    // During a focus change the organizer may have acknowledged the
    // new bounds while the queued transition still names the old ones.
    // Only repair that position. Never request a new layout or focus.
    private boolean correctSidebarOrigin(Rect original) {
        if (sidebarSent<0) return false;
        long now=SystemClock.elapsedRealtime();
        if (now<sidebarSent || now-sidebarSent>750) { sidebarSent=-1; return false; }
        if (sentPlan==null || !slideFrom.equals(original) ||
                group.size()!=2 || group.get(currentInfo.taskId)!=this ||
                closed || header==null || !task.isValid() || source!=null || menu!=null ||
                commit || previewToken!=null || entry.active() || landing.pending() ||
                drawn!=Motion.Mode.NORMAL || !m.translationOnly() || m.fit.active() ||
                m.lift.factor!=1 || m.scale!=1 || viewport.adjusted || veil.visible() ||
                barTransition!=null || offsetX!=0 || offsetY!=0 || imeCrop!=0 ||
                slots.keyboardTop()!=Integer.MAX_VALUE || sentPlan.rotation()!=rotation ||
                m.x!=slideTo.left || m.y!=slideTo.top || m.w!=slideTo.width() || m.h!=slideTo.height())
            return false;
        if (pending.isEmpty() ? !bounds.equals(slideTo) || !placementCandidate() :
                !bounds.equals(slideFrom) || !pending.equals(slideTo)) return false;
        return sentPlan.repair(placementKey,m.slotUser,context.getDisplay().getRotation(),sidebarSent,now,
                original.left,original.top,slideTo.left,slideTo.top,slideTo.width(),slideTo.height(),
                Math.round(m.left),Math.round(m.right),(int)(20*m.density)) &&
                !locked() && liveBounds(lastFocused);
    }

    void placeSidebar(SurfaceControl.Transaction tx,Point pose) {
        if (grabbed!=null) preserveGrab(tx,"sidebar");
        else tx.setPosition(task,pose.x,pose.y);
    }

    // The translucent sidebar can start closing before our peer slide ends.
    // Its finish transaction then restores the old surface position, even
    // though WM has already acknowledged the new task bounds. Correct only
    // that single position, never a new gesture, resize or projected task.
    void finishSlide(SurfaceControl.Transaction tx,RunningTaskInfo info,Object change,boolean sidebar) {
        if (slideSent<0) return;
        long age=SystemClock.elapsedRealtime()-slideSent;
        if (age<0 || age>750) { slideSent=-1; return; }
        if (!sidebar && (info==null || !token.equals(getObjectField(info,"token")) ||
                !slideFrom.equals(callMethod(change,"getEndAbsBounds")))) return;
        int displayRotation=context.getDisplay().getRotation();
        if (lastFocused || !bounds.equals(slideTo) || m.fit.active() ||
                barTransition!=null || slots.keyboardTop()!=Integer.MAX_VALUE ||
                !placementCandidate() || locked() || !liveBounds(false) ||
                displayRotation!=rotation) return;
        slideSent=-1;
        if (tx!=null) {
            tx.setPosition(task,bounds.left,bounds.top);
            TaskCurve.apply(tx,task,m.bufferRadius(false));
        }
        else request();
    }

    // Let every leash paint its last frame before the first synchronous WM
    // call. Only collect finished slides; never wait for an interrupted peer.
    private static final class SlideBatch implements Runnable {
        // OPEN may be confirmed several frames before the peer settles.
        // Retain the geometry for a grip, never the right to replay OPEN.
        SideLanding.Plan linked;
        Object partner;
        private final TaskWindow[] ready=new TaskWindow[4];
        private int size;

        void queue(TaskWindow w) {
            for (int i=0;i<size;i++) if (ready[i]==w) return;
            if (size==0 && !w.handler.post(this)) { w.finish(Motion.Action.COMMIT); return; }
            ready[size++]=w;
        }

        @Override public void run() {
            Object tx=null,owner=null;
            int used=0;
            TaskWindow current=null;
            try {
                for (int i=0;i<size;i++) {
                    TaskWindow w=ready[i];
                    if (w.slide!=this) continue;
                    if (!w.commit || w.closed || w.header==null || w.source!=null ||
                            !w.pending.isEmpty() || w.m.animating()) { w.slide=null; continue; }
                    current=w;
                    if (!w.m.translationOnly() || (owner!=null && owner!=w.organizer)) {
                        w.finish(Motion.Action.COMMIT);
                        current=null;
                        continue;
                    }
                    if (tx==null) {
                        tx=newInstance(findClass("android.window.WindowContainerTransaction",null));
                        owner=w.organizer;
                    }
                    w.finish(Motion.Action.COMMIT,false,tx);
                    if (!w.pending.isEmpty()) ready[used++]=w;
                    current=null;
                }
                if (used>0) callMethod(owner,"applyTransaction",tx);
            } catch (Throwable failure) {
                ShellEntry.report(failure);
                if (current!=null) current.recover();
                for (int i=0;i<used;i++) ready[i].recover();
                for (int i=used;i<size;i++) if (ready[i].slide==this) ready[i].recover();
            } finally {
                while (size>0) ready[--size]=null;
            }
        }
    }

    private boolean normalForPlacement(boolean focused) {
        return lastFocused==focused && placementCandidate();
    }

    private boolean placementCandidate() {
        return placementCandidate(false);
    }

    private boolean placementCandidate(boolean rotating) {
        return idle() && !landing.pending() &&
                (menu==null || (rotating && !menu.trackingPress())) &&
                (rotating ? viewport.rotationReady(m) : !viewport.adjusted && m.atHome()) &&
                offsetX==0 && offsetY==0 &&
                getBooleanField(currentInfo,"isVisible") && !(boolean)callMethod(currentInfo,"hasParentTask");
    }

    private void cancelCorner() {
        clearStandby();
        discardArrival();
        slots.openFocus.cancel();
        opening=false;
        acceptLateHint=false;
        if (landing.pending()) handler.removeCallbacks(recentCorner);
        landing.cancel();
    }

    @Override public void releaseCaptionHost(SurfaceControlViewHost host) {
        handler.post(()->{
            try { host.release(); }
            catch (Throwable e) { ShellEntry.report(e); }
        });
    }

    @Override public void dismissCaption(CaptionMenu panel,long down) {
        if (panel!=menu) return;
        dismissedDown=down;
        hideCaption();
    }

    private void hideCaption() {
        if (menu==null) return;
        if (phonePair!=null) phonePair.cancel(currentInfo.taskId);
        CaptionMenu old=menu;
        menu=null;
        old.release();
    }

    private void resumeTitle(boolean showMenu) {
        Motion.Action action=m.resumeHeldTap(System.nanoTime(),ValueAnimator.areAnimatorsEnabled());
        captionAfterDrop=showMenu;
        commit=action==Motion.Action.COMMIT;
        viewport.clearGrab();
        request();
    }

    boolean captionClick() {
        if (menu!=null) {
            boolean closing=menu.closing();
            hideCaption();
            if (!closing) return true;
        }
        if (m.visualMode()!=Motion.Mode.NORMAL) return toggleCompact();
        try {
            if (!idle() || locked() || !getBooleanField(currentInfo,"isVisible")) return false;
            if (m.holdingTap()) {
                resumeTitle(lastFocused);
                return true;
            }
            // A tap can interrupt a resize or a return. Don't anchor controls
            // to an uncommitted transient buffer transform.
            if (m.finishCaughtDrop(System.nanoTime(),ValueAnimator.areAnimatorsEnabled())) {
                captionAfterDrop=true;
                if (m.animating()) {
                    commit=true;
                    request();
                } else {
                    paint(true);
                    finish(Motion.Action.COMMIT);
                }
                return true;
            }
            m.cancel();
            veil.captionOpened();
            viewport.clearGrab();
            paint(true);
            CaptionPlan p=CaptionPlan.fit(m.w*m.scaleX(),viewport.height*viewport.sy,m.density,
                    CaptionSplit.preview(decor,organizer,currentInfo),
                    CaptionInstance.preview(context,decor,currentInfo),header.title);
            if (p==null) return false;
            menu=new CaptionMenu(context,this,m.density,p);
            menu.show(task,p,m.fit.zoom);
            return true;
        } catch (Throwable e) {
            hideCaption();
            ShellEntry.report(e);
            return false;
        }
    }

    private RunningTaskInfo focusedTask() { return liveTask(true); }

    static boolean differentPeer(SparseArray<TaskWindow> all,SideLanding.Plan plan,
                                 android.content.ComponentName target,int user,int rotation) {
        if (plan==null) return false;
        var visible=visibleForOpen(all);
        if (visible.size()!=1) return false;
        TaskWindow w=visible.valueAt(0);
        Rect b=w.bounds;
        if (w.currentInfo==null || w.rotation!=rotation || w.m.slotUser!=user || w.locked() ||
                w.slots.keyboardTop()!=Integer.MAX_VALUE || w.imeCrop!=0 || w.barTransition!=null ||
                !plan.current(w.placementKey,user,rotation,SystemClock.elapsedRealtime(),
                        b.left,b.top,b.width(),b.height()) || !w.placementCandidate()) return false;
        RunningTaskInfo live=w.liveVisibleTask();
        return w.sameBounds(live) && live.topActivity!=null && live.baseActivity!=null &&
                SideLanding.differentApp(target.getPackageName(),live.topActivity.getPackageName(),
                        live.baseActivity.getPackageName(),getIntField(live,"userId"),user);
    }

    // Match only one existing visible root. A duplicate instance,
    // a different top activity or an unsettled layout makes it ambiguous.
    static SideLanding.Reuse reusePull(SparseArray<TaskWindow> all,android.content.ComponentName target,
                                      int user,int rotation,int width,int height) {
        TaskWindow found=null;
        for (int i=0;i<all.size();i++) {
            TaskWindow w=all.valueAt(i);
            RunningTaskInfo info=w.currentInfo;
            if (w.header==null || info==null || !getBooleanField(info,"isVisible") ||
                    w.m.slotUser!=user || (!target.equals(info.topActivity) && !target.equals(info.baseActivity)))
                continue;
            if (found!=null || !SideLanding.Reuse.matches(target,info.topActivity,info.baseActivity,
                    user,getIntField(info,"userId"))) return null;
            found=w;
        }
        if (found==null || found.rotation!=rotation || found.m.displayWidth!=width ||
                found.m.displayHeight!=height || found.m.mode!=Motion.Mode.NORMAL ||
                found.drawn!=Motion.Mode.NORMAL || found.m.fit.active() || found.barTransition!=null) return null;
        if (found.slots.keyboardTop()!=Integer.MAX_VALUE || found.imeCrop!=0 ||
                !found.placementCandidate() || found.locked()) return null;
        // The shade may temporarily take focus. Check the real task and
        // bounds, not ownership of keyboard focus, for a geometry-only hint.
        RunningTaskInfo live=found.liveVisibleTask();
        if (!found.sameBounds(live) || !SideLanding.Reuse.matches(target,live.topActivity,
                live.baseActivity,user,getIntField(live,"userId"))) return null;
        Rect r=found.bounds;
        return new SideLanding.Reuse(SystemClock.elapsedRealtime(),rotation,width,height,user,
                r.left,r.top,r.width(),r.height());
    }

    // Keep only an opaque identity in Shell. A hidden instance, a second
    // visible task or a changing geometry cannot stand in for this window.
    private static TaskWindow soleNormal(SparseArray<TaskWindow> all,int user,int rotation) {
        TaskWindow found=null;
        for (int i=0;i<all.size();i++) {
            TaskWindow w=all.valueAt(i);
            if (w.header==null || w.currentInfo==null || !getBooleanField(w.currentInfo,"isVisible"))
                continue;
            if (found!=null) return null;
            found=w;
        }
        if (found==null || found.rotation!=rotation || found.m.slotUser!=user ||
                found.m.mode!=Motion.Mode.NORMAL || found.drawn!=Motion.Mode.NORMAL ||
                found.barTransition!=null || found.m.fit.active() || found.menu!=null ||
                !found.idle() || found.locked() || found.landing.pending()) return null;
        return found;
    }

    static Object railOrigin(SparseArray<TaskWindow> all,int user,int rotation) {
        TaskWindow w=soleNormal(all,user,rotation);
        return w!=null && w.lastFocused && w.liveBounds(true) ? w.placementKey : null;
    }

    static int railChoice(SparseArray<TaskWindow> all,int user,int rotation,Object original,
                          android.content.ComponentName app,boolean search) {
        TaskWindow w=soleNormal(all,user,rotation);
        if (w==null || original!=w.placementKey) return SideArrival.DEFAULT;
        RunningTaskInfo live=w.liveTask(false);
        if (!w.sameBounds(live)) return SideArrival.DEFAULT;
        int owner=getIntField(live,"userId");
        if (SideArrival.sameWindow(original,w.placementKey,app,live.topActivity,live.baseActivity,user,owner))
            return SideArrival.KEEP;
        Motion m=w.m;
        if (!search || live.topActivity==null || live.baseActivity==null ||
                !SideLanding.differentApp(app.getPackageName(),live.topActivity.getPackageName(),
                        live.baseActivity.getPackageName(),user,owner) ||
                !w.placementCandidate() || w.imeCrop!=0 ||
                m.displayWidth!=1920 || m.displayHeight!=1200 || m.density!=1.75f ||
                rotation!=1 || !"clover".equals(android.os.Build.DEVICE)) return SideArrival.DEFAULT;
        int width=DockCrop.taskWidth(1920,m.density);
        int x=SideLanding.predictRail(w.slots.rail.left(),Math.round(18*m.density)+Math.round(6*m.density),
                Math.round(m.left),Math.round(m.right),width,w.bounds.left,w.bounds.right,
                (int)(20*m.density),1920);
        return SideLanding.searchColumn(x,width,1920,w.bounds.left,w.bounds.width());
    }

    static SideLanding.Plan sideLanding(SparseArray<TaskWindow> all,int user,int rotation,int width,int height,float d) {
        SparseArray<TaskWindow> visible=visibleForOpen(all);
        if (visible.size()!=1 || width<=height) return null;
        TaskWindow peer=visible.valueAt(0);
        Motion m=peer.m;
        if (m.slotUser!=user || m.slotRotation!=rotation || m.displayWidth!=width ||
                m.displayHeight!=height || m.density!=d || m.fit.active() ||
                peer.slots.keyboardTop()!=Integer.MAX_VALUE || peer.barTransition!=null ||
                !peer.placementCandidate() || !peer.liveBounds(peer.lastFocused)) return null;
        int w=DockCrop.taskWidth(width,d),h=DockCrop.taskHeight(height,d);
        int y=height/2-h/2;
        if (y<m.top || y+h>m.bottom || y>=m.y+m.finalHeight() || y+h<=m.y) return null;
        int x=SideLanding.predictRail(peer.slots.rail.left(),Math.round(18*d)+Math.round(6*d),
                Math.round(m.left),Math.round(m.right),w,Math.round(m.x),
                Math.round(m.x+m.finalWidth()),(int)(20*d),width);
        return x<0 ? null : new SideLanding.Plan(SystemClock.elapsedRealtime(),rotation,width,height,w,h,x,
                peer.placementKey,user,peer.bounds.left,peer.bounds.top,peer.bounds.width(),peer.bounds.height());
    }

    // Start only the old task's visual motion when the exact new OPEN has
    // committed its first transaction. No bounds change until afterOpen.
    static boolean previewSlide(SparseArray<TaskWindow> all,SideLanding.Plan plan,Object incoming,
                                Handler animator,long stamp,boolean returningPull,boolean transfer,Runnable release) {
        boolean debug=android.os.Trace.isEnabled();
        if (debug) android.os.Trace.setCounter("PadFlow.peerBegin",all.size());
        if (!ValueAnimator.areAnimatorsEnabled()) return false;
        boolean pull=release==null;
        TaskWindow peer=null;
        for (int i=0;i<all.size();i++) {
            TaskWindow w=all.valueAt(i);
            if (w.header==null || incoming.equals(w.token)) continue;
            if (peer!=null) return false;
            peer=w;
        }
        // Picker can close before the new root takes focus. Just as for a
        // heads-up launch, only preview a consistent live pose. Neither
        // reorder nor write WM bounds here; afterOpen still owns placement.
        if (debug && peer!=null) android.os.Trace.setCounter("PadFlow.peerCheck",peer.lastFocused ? -1 : 1);
        if (peer==null || (peer.lastFocused && !pull && !transfer) ||
                !peer.placementCandidate() || peer.locked()) return false;
        if (debug) android.os.Trace.setCounter("PadFlow.peerCheck",2);
        if (peer.m.fit.active() || peer.m.displayWidth!=plan.sw() || peer.m.displayHeight!=plan.sh() ||
                peer.barTransition!=null || peer.slots.keyboardTop()!=Integer.MAX_VALUE ||
                peer.releasePicker!=null) return false;
        if (debug) android.os.Trace.setCounter("PadFlow.peerCheck",3);
        if (!peer.matchesPreview(plan)) return false;
        if (debug) android.os.Trace.setCounter("PadFlow.peerCheck",4);
        if (!peer.liveBounds(peer.lastFocused)) return false;
        int x=plan.destination(Math.round(peer.m.left),Math.round(peer.m.right),(int)(20*peer.m.density));
        if (debug) android.os.Trace.setCounter("PadFlow.peerCheck",5);
        if (x==plan.px() || !peer.handler.postDelayed(peer.previewTimeout,540)) return false;
        peer.clearFirstStep();
        peer.linkedDraws=peer.linkedMoves=0;
        peer.linkedLast=peer.linkedGap=0;
        peer.sidebarSent=-1;
        peer.previewToken=incoming;
        peer.returningPull=pull && returningPull;
        peer.previewPlan=plan;
        float rate=peer.context.getDisplay().getRefreshRate();
        if (!peer.m.slideLinked(x,plan.py(),System.nanoTime(),rate)) {
            peer.clearPreview();
            return false;
        }
        if (pull && android.util.Log.isLoggable("PadFlowPlace",android.util.Log.DEBUG))
            android.util.Log.d("PadFlowPlace","preview before focus transfer="+peer.lastFocused);
        peer.commit=true;
        peer.releasePicker=release;
        if (rate>=59 && rate<=61) {
            if (peer.driveSlide(animator,stamp)) return true;
            peer.firstStep=peer.new FirstStep();
        }
        peer.request();
        return true;
    }

    private boolean matchesPreview(SideLanding.Plan plan) {
        return plan.current(placementKey,m.slotUser,rotation,SystemClock.elapsedRealtime(),
                bounds.left,bounds.top,bounds.width(),bounds.height());
    }

    private boolean previewMatches(TaskWindow front) {
        Rect end=front.bounds;
        return previewPlan!=null && commit && source==null && !closed && header!=null &&
                task.isValid() && barTransition==null && !viewport.adjusted && matchesPreview(previewPlan) &&
                previewPlan.target(end.left,end.top,end.width(),end.height()) &&
                m.slotUser==front.m.slotUser && rotation==front.rotation && EdgeSlots.sameLayout(m,front.m) &&
                !front.m.fit.active() && slots.keyboardTop()==Integer.MAX_VALUE;
    }

    private static int previewEvents;
    private void previewEvent(String stage) {
        if (previewEvents<20 && previewToken!=null) {
            previewEvents++;
            android.util.Log.d("PadFlowPlace","pair "+stage+" moving="+m.animating()+" focus="+lastFocused);
        }
    }

    // The original OPEN is confirmed. The old window has already moved
    // on screen; write only that landed position. No retry, no reorder,
    // never move the touched content to a future point.
    private boolean acceptReturnedFocus(TaskWindow front) {
        if (!returnedPeer(front,false)) return false;
        previewEvent("retain");
        commitPreview(null);
        return true;
    }

    // A tap on the app content can also order it in front. A same-bounds
    // CLOSE/TO_FRONT must not restore the pre-slide origin in the interval
    // before afterOpen acknowledges the real layout. Never claim a gesture.
    private void reclaimSidebarPose() {
        if (driver==null || releasePicker==null || previewToken==null || slide!=null ||
                !pending.isEmpty() || driver.track!=m.horizontal() || !canPositionLinked() ||
                !matchesPreview(previewPlan)) return;
        stopDriver();
        request();
    }

    private boolean returnedPose() {
        if (previewToken==null || group.size()!=2 || group.get(currentInfo.taskId)!=this)
            return false;
        return returnedPeer(group.valueAt(group.valueAt(0)==this ? 1 : 0),true);
    }

    // A visual repair can follow the tail. A bounds commit still requires
    // a parked peer. Neither a content touch nor this observer grants focus.
    private boolean returnedPeer(TaskWindow front,boolean visualOnly) {
        if (!lastFocused || front.lastFocused || releasePicker==null ||
                !pending.isEmpty() || slide!=null || menu!=null || veil.visible() ||
                m.lift.factor!=1 || m.scale!=1 || offsetX!=0 || offsetY!=0 || imeCrop!=0 ||
                front.imeCrop!=0 || front.barTransition!=null || front.veil.visible() ||
                !front.normalForPlacement(false) || !previewMatches(front) ||
                (!visualOnly && (driver!=null || !m.translationOnly()))) return false;
        try {
            if (locked() || !liveBounds(true) || !front.liveBounds(false) || !ordinaryPair(front))
                return false;
        } catch (RuntimeException | LinkageError stale) { return false; }
        if (visualOnly) reclaimSidebarPose();
        if (driver!=null) return false;
        int left=Math.round(m.left),right=Math.round(m.right),gap=(int)(20*m.density);
        if (m.translationOnly())
            return OpenFocus.returned(previewToken,front.token,previewPlan,left,right,gap,m.x,m.y,m.w,m.h);
        return visualOnly && canPositionLinked() && m.clearTail(previewToken,front.token,previewPlan,
                left,right,gap);
    }

    private boolean confirmPreview(TaskWindow front) {
        if (lastFocused || !front.lastFocused || !previewMatches(front) ||
                !liveBounds(false) || !front.liveBounds(true)) {
            cancelPreview();
            return false;
        }
        previewEvent("confirm");
        commitPreview(releasePicker!=null && previewToken!=null && previewToken.equals(front.token) ? front.placementKey : null);
        return true;
    }

    private void commitPreview(Object partner) {
        slide=new SlideBatch();
        slide.linked=previewPlan;
        slide.partner=partner;
        clearPreview();
        if (m.animating()) request();
        else slide.queue(this);
    }

    private void clearPreview() {
        if (previewToken==null) return;
        handler.removeCallbacks(previewTimeout);
        slots.openFocus.retire(previewPlan);
        previewToken=null;
        returningPull=false;
        previewPlan=null;
    }

    // Keep this across confirmPreview until update() sees the WM layout.
    // An interruption releases Picker too, without committing a stale target.
    private void releaseSidebar() {
        Runnable callback=releasePicker;
        releasePicker=null;
        if (callback!=null) callback.run();
    }

    boolean pairedReturn(Object incoming) {
        return SideArrival.finishPair(3,releasePicker!=null || returningPull,previewToken,incoming);
    }

    void abortPreview(Object incoming) {
        if (grabbed!=null && grabbed.matches(incoming)) grabbed=null;
        if (settledGrab!=null && settledGrab.matches(incoming)) settledGrab=null;
        if (previewToken!=null && previewToken.equals(incoming)) cancelPreview();
    }

    private boolean frontReady() {
        return frontReady(false);
    }

    private boolean frontReady(boolean submittedReveal) {
        return !closed && header!=null && !exiting && !m.departing() && !commit && pending.isEmpty() &&
                !entry.active() && !cover.active() && !viewport.adjusted && (imeCrop==0 || submittedReveal) && offsetX==0 &&
                offsetY==0 && slots.keyboardTop()==Integer.MAX_VALUE && barTransition==null &&
                driver==null && previewToken==null && grabbed==null && task.isValid();
    }

    // UP can beat Shell. Follow the transform actually submitted by
    // the animation; neither the next spring sample nor the DOWN pose.
    private void submittedFront(float x,float y,float sx,float sy) {
        if (pressFront.fresh(SystemClock.elapsedRealtime()))
            pressFront.submit(x,y,sx,sy,tabClipped ? imeCrop : 0,lastRadius);
        else pressFront=null;
    }

    int heldHeight(Object change,int full) {
        return pressFront!=null && tabClipped && m.revealTab(normalTabReveal) && launchFrame==null &&
                bounds.height()==full ? pressFront.changeHeight(change,imeCrop,full) : full;
    }

    // The reorder requested on DOWN can arrive after OPEN finished.
    // A same-bounds CHANGE can still reset the leash at BOTH ends.
    Point reorderGrab(RunningTaskInfo info,Object change,SurfaceControl.Transaction tx,boolean end) {
        boolean mini=source!=null && source==header && grip==Motion.Grip.MOVE &&
                !closed && drawn==Motion.Mode.MINI && m.miniTranslationOnly() &&
                pending.isEmpty() && !commit && !entry.active() && !viewport.adjusted &&
                !cover.active() && offsetX==0 && offsetY==0 && imeCrop==0 && task.isValid() &&
                slots.keyboardTop()==Integer.MAX_VALUE && barTransition==null && driver==null;
        if ((!mini && pressFront==null && grabbed==null && previewToken==null && sidebarSent<0) || tx==null ||
                !token.equals(getObjectField(info,"token")) || !ShellEntry.eligible(info) ||
                callMethod(change,"getParent")!=null ||
                (int)callMethod(change,"getStartRotation")!=(int)callMethod(change,"getEndRotation")) return null;
        Rect original=(Rect)callMethod(change,"getStartAbsBounds");
        if (original==null || !original.equals(callMethod(change,"getEndAbsBounds"))) return null;
        OpenFocus.Front front=pressFront;
        // A same-bounds focus CHANGE can land between UP and the next
        // pulse. Its start state writes the native matrix and position.
        boolean clipped=front!=null && tabClipped && m.revealTab(normalTabReveal) && launchFrame==null &&
                front.matchesReveal(imeCrop,bounds.height()) && lastRadius>=0;
        if (front!=null && !mini && bounds.equals(original) && frontReady(clipped) &&
                getIntField(info,"userId")==m.slotUser && callMethod(change,"getSnapshot")==null &&
                callMethod(change,"getTopCompatActivityLeash")==null &&
                projectionDisplay() && !locked() && sameBounds(liveVisibleTask()) &&
                front.accept(change,end,SystemClock.elapsedRealtime(),rotation)) {
            tx.setScale(task,front.sx,front.sy).setPosition(task,front.x,front.y);
            if (clipped) {
                localCrop.set(0,0,bounds.width(),imeCrop);
                tx.setCrop(task,localCrop);
                if (android.os.Trace.isEnabled()) android.os.Trace.setCounter("PadFlow.frontClip",imeCrop);
            }
            TaskCurve.apply(tx,task,front.radius);
            if (android.os.Trace.isEnabled())
                android.os.Trace.setCounter("PadFlow.frontCurve",Math.round(front.radius*front.sx));
            if (android.os.Trace.isEnabled()) android.os.Trace.setCounter("PadFlow.frontPose",end ? 2 : 1);
            if (!end) return new Point(Math.round(front.x),Math.round(front.y));
            pressFront=null;
            return null;
        }
        if (mini) {
            // Keep the last held mini pose through both transactions of
            // an isolated same-bounds CHANGE. Never force visibility or focus.
            int displayRotation=context.getDisplay().getRotation();
            if (bounds.equals(original) && (int)callMethod(change,"getEndRotation")==rotation &&
                    displayRotation==rotation && getIntField(info,"userId")==m.slotUser &&
                    sameBounds(liveVisibleTask()) && !locked()) {
                tx.setScale(task,m.scale,m.scale).setPosition(task,m.x,m.y);
                TaskCurve.apply(tx,task,m.bufferRadius(false));
                ShellEntry.liftPhase(end ? 27 : 26);
                if (!end) return new Point(Math.round(m.x),Math.round(m.y));
            }
            return null;
        }
        if (grabbed==null && previewToken==null && correctSidebarOrigin(original)) {
            tx.setPosition(task,slideTo.left,slideTo.top);
            if (previewEvents++<20) android.util.Log.d("PadFlowPlace",end ?
                    "pair repair end" : "pair repair start");
            return null;
        }
        if (!bounds.equals(original)) return null;
        if (grabbed==null) {
            if (returnedPose()) {
                tx.setPosition(task,m.x,m.y);
                previewEvent(end ? "retain end" : "retain start");
            }
            return null;
        }

        boolean saved=preserveGrab(tx,end ? "front end" : "front start");
        if (end) {
            // Reorder can finish between DOWN and slop. Retire the focus
            // ticket now, but retain a validated pose for one MOVE only.
            if (saved && !dragged) settledGrab=grabbed;
            grabbed=null;
        }
        return null;
    }

    private boolean validGrab() {
        OpenFocus.Grab last=grabbed;
        int displayRotation=context.getDisplay().getRotation();
        return last!=null && !closed && header!=null && source==header && grip==Motion.Grip.MOVE &&
                !commit && task.isValid() && pending.isEmpty() && barTransition==null &&
                offsetX==0 && offsetY==0 && !viewport.adjusted && !m.fit.active() && imeCrop==0 &&
                drawn==Motion.Mode.NORMAL && slots.keyboardTop()==Integer.MAX_VALUE &&
                last.fresh(SystemClock.elapsedRealtime()) &&
                (matchesPreview(last.plan) || landed(last.plan)) && !locked() &&
                // DOWN itself requests focus. Both the old and the new focus
                // values are valid here; task identity and geometry must match.
                displayRotation==rotation && sameBounds(liveVisibleTask());
    }

    private boolean preserveGrab(SurfaceControl.Transaction finish,String phase) {
        if (finish==null || !validGrab()) return false;
        finish.setScale(task,grabbed.sx,grabbed.sy).setPosition(task,grabbed.x,grabbed.y);
        if (previewEvents<20) {
            previewEvents++;
            android.util.Log.d("PadFlowPlace","pair preserve grab "+phase+" focus="+lastFocused);
        }
        return true;
    }

    // OPEN can still carry a snapshot of the old task's origin. Keep the
    // last submitted pose in the same finish transaction, not a later frame.
    void preservePreview(Object incoming,SurfaceControl.Transaction finish,boolean isolated) {
        if (grabbed!=null && grabbed.matches(incoming)) {
            preserveGrab(finish,"open");
            return;
        }
        if (previewToken==null || !previewToken.equals(incoming) || finish==null ||
                closed || header==null || !commit || source!=null ||
                !pending.isEmpty() || !task.isValid() || barTransition!=null || offsetX!=0 || offsetY!=0 ||
                viewport.adjusted || m.fit.active() || slots.keyboardTop()!=Integer.MAX_VALUE ||
                !matchesPreview(previewPlan) || locked() || !liveBounds(lastFocused)) return;
        int displayRotation=context.getDisplay().getRotation();
        // No peer geometry in this finish. Let the same queue send the
        // tail, without racing it with an older position from Shell.
        // A DOWN still revokes immediately, and the organizer alone
        // confirms focus/commits bounds. Never do this for sidebar CLOSE.
        if (isolated && releasePicker==null && displayRotation==rotation &&
                driver!=null && canPositionLinked()) {
            previewEvent("keep driver");
            return;
        }
        // Serialize the last submitted position with Shell's finish write.
        if (driver!=null) { stopDriver(); request(); }
        if (displayRotation==rotation) {
            finish.setPosition(task,m.x,m.y);
            // The paired slide can still be in flight, so idle() in
            // transitionFinished cannot repair this root's OPEN finish.
            if (m.mode==Motion.Mode.NORMAL && m.scale==1 && m.scaleX()==1 && m.lift.factor==1)
                TaskCurve.apply(finish,task,m.bufferRadius(false));
        }
    }

    private void cancelPreview() {
        if (previewToken==null) return;
        previewEvent("cancel");
        clearFirstStep();
        clearPreview();
        releaseSidebar();
        if (!closed && header!=null && source==null && commit && pending.isEmpty()) {
            commit=false;
            m.cancel();
            request();
        }
    }

    private long switchAt=-1;
    private OverviewGate.SwitchHome switchHome;

    private boolean canStageSwitch() {
        return idle() && m.switchPose(drawn,transformed,bounds.left,bounds.top) &&
                offsetX==0 && offsetY==0 && !viewport.adjusted && imeCrop==0 && !m.fit.active() &&
                slots.keyboardTop()==Integer.MAX_VALUE && !landing.pending() && !veil.visible() &&
                barTransition==null && driver==null && !miniTap.pending() && !scheduled &&
                m.w==bounds.width() && m.h==bounds.height();
    }

    private static Rect nativeBounds(RunningTaskInfo info) {
        return (Rect)callMethod(getObjectField(getObjectField(info,"configuration"),
                "windowConfiguration"),"getBounds");
    }

    private static boolean plainSwitchRoot(RunningTaskInfo live) {
        return ShellEntry.eligible(live) && getBooleanField(live,"isVisible") &&
                !getBooleanField(live,"isFocused") && !(boolean)callMethod(live,"hasParentTask");
    }

    // Only undo our exact interim origin after an abandoned switch. A
    // rebound task, app-chosen bounds or a new user gesture wins instead.
    private void undoSwitchOrigin() {
        OverviewGate.SwitchHome home=switchHome;
        switchHome=null;
        if (home==null || closed || !exiting || raised || lastFocused || !canStageSwitch()) return;
        try {
            RunningTaskInfo live=liveVisibleTask();
            if (live==null || !plainSwitchRoot(live) || locked() || stable.top!=home.inset()) return;
            Object controller=getObjectField(decor,"mDesktopTasksController");
            Object repo=callMethod(getObjectField(controller,"userRepositories"),"getProfile",m.slotUser);
            if (managedRoot(repo,getObjectField(decor,"mPinnedLayerController"),live.taskId)) return;
            Rect area=nativeBounds(live);
            if (!home.staged(area.left,area.top,area.width(),area.height(),rotation,
                    SystemClock.elapsedRealtime())) return;
            Object wct=newInstance(findClass("android.window.WindowContainerTransaction",null));
            callMethod(wct,"setBounds",token,new Rect(home.x(),home.y(),
                    home.x()+home.width(),home.y()+home.height()));
            callMethod(organizer,"applyTransaction",wct);
        } catch (Throwable unsupported) { ShellEntry.report(unsupported); }
    }

    // Once mode=1, clover reports false and ignores setAlwaysOnTop(false)
    // even if the stored flag would become effective on the next mode=5.
    private boolean switchCollect;

    boolean beforeFullscreen(int user) {
        if (!raised || !idle() || !aboveRecents(user) || lastFocused || barTransition!=null ||
                (int)callStaticMethod(android.os.UserHandle.class,"myUserId")!=user) return false;
        switchCollect=false;
        // Reuse the single unpin transaction. The freeform window is already
        // positioned by Shell; no extra frame or global animation change.
        OverviewGate.SwitchHome home=canStageSwitch() ? OverviewGate.SwitchHome.centered(
                bounds.left,bounds.top,bounds.width(),bounds.height(),rotation,
                Math.round(m.displayWidth),Math.round(m.displayHeight),m.density,stable.top,
                SystemClock.elapsedRealtime()) : null;
        CornerRelay.phase(4);
        lowerForExit(home);
        if (!raised) {
            CornerRelay.phase(5);
            switchAt=SystemClock.elapsedRealtime();
            android.util.Log.d("PadFlowLift",switchCollect ? "quick release collected" : switchHome==null ?
                    "quick release applied" : "quick release aligned");
        }
        handler.postDelayed(restoreAfterSwitch,650);
        if (switchCollect) handler.postDelayed(verifySwitch,180);
        return switchCollect;
    }

    // A host-owned request may have no empty transaction. Repair only
    // this still-visible, now focused target, never a canceled page turn.
    private final Runnable verifySwitch=this::checkSwitch;
    private void checkSwitch() {
        if (!switchCollect || closed || !exiting || raised || !lastFocused ||
                !idle() || switchAt<0 || SystemClock.elapsedRealtime()-switchAt>300) return;
        try {
            RunningTaskInfo live=liveVisibleTask();
            if (!sameBounds(live) || !getBooleanField(live,"isFocused") || locked() ||
                    !canStageSwitch() || rotation!=1 || !getBooleanField(live,"isResizeable") ||
                    !getBooleanField(live,"supportsMultiWindow")) return;
            Object controller=getObjectField(decor,"mDesktopTasksController");
            Object repo=callMethod(getObjectField(controller,"userRepositories"),"getProfile",m.slotUser);
            if (managedRoot(repo,getObjectField(decor,"mPinnedLayerController"),live.taskId)) return;
            Object wct=newInstance(findClass("android.window.WindowContainerTransaction",null));
            callMethod(wct,"setWindowingMode",token,1);
            callMethod(wct,"setBounds",token,new Rect());
            callMethod(organizer,"applyTransaction",wct);
            android.util.Log.d("PadFlowLift","quick focused fallback");
        } catch (Throwable unavailable) { ShellEntry.report(unavailable); }
    }

    private final Runnable restoreAfterSwitch=()->{
        switchAt=-1;
        switchCollect=false;
        undoSwitchOrigin();
        if (!closed && exiting && header!=null && !raised) {
            exiting=false;
            if (lastFocused) keepVisible();
        }
    };

    // Visual routing only. The actual reservation still requires previewColumn.
    int columnReceipt(int user) {
        // Focus can still belong to the old mini when the swipe starts.
        // Its assigned slot already identifies which side to stay clear of.
        if (exiting || m.slotUser!=user || m.mode!=Motion.Mode.MINI || m.departing() ||
                m.slotRotation!=rotation || m.slotScale<=0 || m.slotRight<=m.slotLeft)
            return CornerRelay.MINI_COLUMN;
        return m.slotRightEdge ? CornerRelay.MINI_RIGHT : CornerRelay.MINI_LEFT;
    }

    RecentLanding.Stage previewColumn(int user,int side) {
        int displayRotation=context.getDisplay().getRotation();
        if (!raised || lastFocused || exiting || closed || !m.miniTranslationOnly() ||
                m.slotUser!=user || m.slotRightEdge!=(side==1) || rotation!=displayRotation ||
                !task.isValid() || !m.canShift.getAsBoolean() || !aboveRecents(user)) return null;
        return RecentLanding.geometry(user,rotation,(int)m.displayWidth,(int)m.displayHeight,
                m.density,side,SystemClock.elapsedRealtime());
    }

    // A single, idle, already raised window can anchor a transient
    // animation leash. No task or input ordering changes are requested.
    boolean previewAnchor(int user) {
        return raised && !cover.active() && m.mode==Motion.Mode.NORMAL &&
                !lastFocused && !exiting && placementCandidate() && barTransition==null &&
                imeCrop==0 && !veil.visible() && m.slotUser==user && aboveRecents(user);
    }

    boolean aboveRecents(int user) {
        if (exiting || closed || !task.isValid() || header==null ||
                getIntField(currentInfo,"userId")!=user || locked()) return false;
        RunningTaskInfo live=liveVisibleTask();
        if (live==null) return false;
        // Reopening the same task can inherit the root ordering before this
        // listener is bound. Observe it, but never claim ownership or unpin it.
        Object controller=getObjectField(decor,"mDesktopTasksController");
        Object repo=callMethod(getObjectField(controller,"userRepositories"),"getProfile",user);
        if (managedRoot(repo,getObjectField(decor,"mPinnedLayerController"),live.taskId)) return false;
        return raised || (boolean)callMethod(getObjectField(
                getObjectField(live,"configuration"),"windowConfiguration"),"isAlwaysOnTop");
    }

    boolean focusedAbove(int user) {
        return !closed && lastFocused && header!=null && task.isValid() &&
                getIntField(currentInfo,"userId")==user && liveTask(true)!=null;
    }

    private RunningTaskInfo liveTask(boolean focused) {
        RunningTaskInfo live=liveVisibleTask();
        return live!=null && getBooleanField(live,"isFocused")==focused ? live : null;
    }

    private RunningTaskInfo liveVisibleTask() {
        RunningTaskInfo live=(RunningTaskInfo)callMethod(organizer,"getRunningTaskInfo",currentInfo.taskId);
        return live!=null && live.taskId==currentInfo.taskId && ShellEntry.eligible(live) &&
                token.equals(getObjectField(live,"token")) && getBooleanField(live,"isVisible") &&
                !(boolean)callMethod(live,"hasParentTask") &&
                getIntField(live,"userId")==getIntField(currentInfo,"userId") ? live : null;
    }

    private void launchSplit(RunningTaskInfo live,SplitTarget destination,boolean first) {
        stop();
        resetTask();
        pending.set(bounds);
        handler.postDelayed(timeout,1100);
        lowerForExit();
        CaptionSplit.launch(decor,live,destination,first);
    }

    @Override public void choose(CaptionMenu panel,CaptionPlan.Choice choice) {
        if (panel!=menu) return;
        hideCaption();
        try {
            if (!idle() || locked() || !lastFocused || m.visualMode()!=Motion.Mode.NORMAL) return;
            RunningTaskInfo live=focusedTask();
            if (live==null) return;
            switch (choice) {
                case FULL -> finish(Motion.Action.FULL);
                case MINI -> toggleCompact();
                case FIRST, LAST -> {
                    if (panel.split==null || !panel.split.matches(CaptionSplit.preview(decor,organizer,live)))
                        return;
                    launchSplit(live,panel.split,choice==CaptionPlan.Choice.FIRST);
                }
                case NEW -> CaptionInstance.launch(context,decor,live,panel.instance,m);
                case CLOSE -> finish(Motion.Action.CLOSE);
            }
        } catch (Throwable e) { ShellEntry.report(e); recover(); }
    }

    private GripLayer stagedFooter;
    private long footerDeadline;
    private int footerRotation;
    private final Runnable prepareFoot=this::stageFooter, expireFoot=this::dropFooter;

    private long tapDeadline() {
        return coverQueued ? coverPress.down()+MiniTap.WINDOW_MS : miniTap.deadline();
    }

    private boolean footerCandidate() {
        if (!idle() || !lastFocused) return false;
        int displayRotation=context.getDisplay().getRotation();
        return m.mode==Motion.Mode.MINI && drawn==Motion.Mode.MINI &&
                footer!=null && footer.coldFooter() && arrivingSide<0 && borrowedTap==null &&
                barTransition==null && barPose==null && menu==null && slots.keyboardTop()==Integer.MAX_VALUE &&
                rotation==displayRotation &&
                LiftDock.miniRaster(m.displayWidth,m.displayHeight,m.density,m.w,m.h)!=0;
    }

    private void planFooter() {
        if ("clover".equals(android.os.Build.DEVICE) && android.os.Build.VERSION.SDK_INT==37 &&
                footer!=null && footer.coldFooter() &&
                MiniTap.canStageFooter(SystemClock.uptimeMillis(),tapDeadline()))
            handler.post(prepareFoot);
    }

    private void stageFooter() {
        long deadline=tapDeadline();
        try {
            if (stagedFooter!=null || !MiniTap.canStageFooter(SystemClock.uptimeMillis(),deadline) ||
                    !footerCandidate() || !ValueAnimator.areAnimatorsEnabled()) return;
            stagedFooter=new GripLayer(context,this,true);
            footerRotation=rotation;
            footerDeadline=deadline;
            stagedFooter.stageFooter(m);
            if (!handler.postAtTime(expireFoot,deadline+50)) dropFooter();
            else if (android.os.Trace.isEnabled()) android.os.Trace.setCounter("PadFlow.footStage",1);
        } catch (RuntimeException | LinkageError unavailable) {
            dropFooter();
            ShellEntry.report(unavailable);
        }
    }

    private void dropFooter() {
        handler.removeCallbacks(prepareFoot);
        if (stagedFooter==null) return;
        handler.removeCallbacks(expireFoot);
        stagedFooter.release();
        stagedFooter=null;
        if (android.os.Trace.isEnabled()) android.os.Trace.setCounter("PadFlow.footStage",3);
    }

    private boolean toggleCompact() { return toggleCompact(-1); }

    private boolean singleTabReveal() {
        if (m.mode!=Motion.Mode.NORMAL || launchFrame!=null || pressFront!=null ||
                group.size()!=1 || group.get(currentInfo.taskId)!=this) return false;
        if (lastFocused) return true;
        // UP can now precede the organizer callback. A fresh, local
        // Home-only proof may fade the cover, never confer input focus.
        try { return OrderWriter.supported(organizer) && idleHomeTab(); }
        catch (RuntimeException | LinkageError unavailable) { return false; }
    }

    private boolean toggleCompact(long deadline) {
        if (closed || entry.active() || header==null || source!=null || !pending.isEmpty()) return false;
        try {
            if (locked()) { cancelCorner(); cancelTap(); return false; }
            // Claim before cancelCorner -> discardArrival -> cancelCover
            // retires any unclaimed candidate, including native first taps.
            if (stagedFooter!=null && deadline==footerDeadline && footerRotation==rotation &&
                    footerCandidate() && MiniTap.mayUseFooter(SystemClock.uptimeMillis(),deadline) &&
                    stagedFooter.stagedFooter()) {
                handler.removeCallbacks(expireFoot);
                footer=stagedFooter; // replaced only an unattached, unused View
                stagedFooter=null;
                if (android.os.Trace.isEnabled()) android.os.Trace.setCounter("PadFlow.footStage",2);
            }
            cancelCorner();
            cancelTap();
            // Only a confirmed restore needs the lower host. Do this before
            // starting its clock, not on the first frame or first tap of a double.
            boolean traceTap=m.mode==Motion.Mode.MINI && android.os.Trace.isEnabled();
            boolean fresh=m.mode==Motion.Mode.MINI && (footer.coldFooter() || footer.inert());
            if (traceTap) android.os.Trace.setCounter("PadFlow.tapHost",1);
            if (m.mode==Motion.Mode.MINI) footer.ensureHost();
            if (traceTap) android.os.Trace.setCounter("PadFlow.tapHost",2);
            m.begin();
            long launch=System.nanoTime();
            commit=m.end(Motion.Grip.MOVE,0,0,0,0,0,0,true,launch)==Motion.Action.COMMIT;
            if (!ValueAnimator.areAnimatorsEnabled()) m.step(Long.MAX_VALUE);
            else if (drawn==Motion.Mode.TAB && frontReady() && arrivingSide<0 &&
                    barPose==null && !landing.pending() && !viewport.resizing() &&
                    "clover".equals(android.os.Build.DEVICE) && android.os.Build.VERSION.SDK_INT==37 &&
                    veil.hasGlyph() && m.primeTab(context.getDisplay().getRefreshRate())) {
                // One transaction retires the independent glyph AND moves
                // the real task and hit surface. Never borrow a vsync ID.
                boolean trace=android.os.Trace.isEnabled();
                if (trace) android.os.Trace.setCounter("PadFlow.tabStart",
                        m.mode==Motion.Mode.MINI ? 4 : m.fit.active() ? 3 : 1);
                // Decide once: a later focus change must not start a new
                // crossfade halfway through an existing restore.
                normalTabReveal=singleTabReveal();
                // Like a mini, a single tall window can have three timed
                // poses land on one display. Monitor only timed writes:
                // the untimed prime has its own optional bridge below.
                m.trackNormalTab(normalTabReveal);
                if (trace && normalTabReveal && !lastFocused)
                    android.os.Trace.setCounter("PadFlow.tabHomeReveal",1);
                if (normalTabReveal && lastFocused) {
                    try {
                        frame.addTransactionCommittedListener(handler::post,()->tabCommitted(launch));
                    } catch (RuntimeException | LinkageError unavailable) {
                        // Optional. The normal vsync path is always armed below.
                    }
                }
                paint(true,null);
                if (trace) android.os.Trace.setCounter("PadFlow.tabStart",2);
            } else if (m.startingTap() && drawn==Motion.Mode.MINI && arrivingSide<0 &&
                    barTransition==null && barPose==null && task.isValid() &&
                    "clover".equals(android.os.Build.DEVICE)) {
                // The single tap is confirmed. Lay out the normal input hosts
                // at the exact compact pose now, not inside the first moving
                // vsync. Keep the original clock and skip the double-tap path.
                paint(true,null);
                if (fresh && android.os.Build.VERSION.SDK_INT==37 &&
                        LiftDock.miniRaster(m.displayWidth,m.displayHeight,m.density,m.w,m.h)!=0)
                    m.tapLaunch=new MiniTap.Launch();
                if (traceTap) android.os.Trace.setCounter("PadFlow.tapHost",3);
            }
            request();
            return true;
        } catch (Throwable failure) { fail(failure); return false; }
    }

    private void tabCommitted(long launch) {
        if (android.os.Trace.isEnabled())
            android.os.Trace.setCounter("PadFlow.tabCommitUs",(System.nanoTime()-launch)/1000);
        if (!scheduled || closed || !m.restoringTab() || drawn!=Motion.Mode.TAB ||
                source!=null || !lastFocused || launchFrame!=null || pressFront!=null ||
                slide!=null || menu!=null || group.size()!=1 || barPose!=null ||
                landing.pending() || viewport.resizing() || !frontReady(tabClipped &&
                        normalTabReveal && m.revealTab(true) && imeCrop==m.revealHeight(m.scaleX()))) return;
        try {
            if (!m.bridgeTab(launch,System.nanoTime())) return;
            if (android.os.Trace.isEnabled())
                android.os.Trace.setCounter("PadFlow.tabBridge",Math.round(m.x));
            paint(true,null);
        } catch (Throwable failure) { fail(failure); }
    }

    private void clearLayoutPress() {
        acceptResizePress=false;
        resizePress=null;
        if (growth!=null) growth.revert();
        slidePress=null;
    }

    private boolean slideContactAllowed() {
        int displayRotation=context.getDisplay().getRotation();
        return sentPlan!=null && source==null && menu==null && barTransition==null &&
                drawn==Motion.Mode.NORMAL && !m.fit.active() && !viewport.adjusted &&
                !commit && !landing.pending() && !veil.visible() && imeCrop==0 &&
                offsetX==0 && offsetY==0 && slots.keyboardTop()==Integer.MAX_VALUE &&
                task.isValid() && !locked() && displayRotation==rotation;
    }

    private boolean slideFinger(GripLayer view,MotionEvent e) {
        return view==header && e.getPointerCount()==1 && e.isFromSource(InputDevice.SOURCE_TOUCHSCREEN) &&
                e.getToolType(0)==MotionEvent.TOOL_TYPE_FINGER && e.getDownTime()!=dismissedDown;
    }

    private void holdSlidePress(GripLayer view,Motion.Grip start,MotionEvent e) {
        if (e.getActionMasked()==MotionEvent.ACTION_DOWN) {
            if (slidePress==null && start==Motion.Grip.MOVE && slideFinger(view,e) &&
                    pending.equals(slideTo) && bounds.equals(slideFrom) && slideContactAllowed() &&
                    sentPlan.landed(placementKey,m.slotUser,rotation,slideSent,SystemClock.elapsedRealtime(),
                            bounds.left,bounds.top,pending.left,pending.top,pending.width(),pending.height())) {
                slidePress=new SideLanding.Press(sentPlan,e.getPointerId(0),e.getRawX(),e.getRawY(),e.getDownTime());
                view.requestUnbufferedDispatch(e);
                if (slideContacts++<8) android.util.Log.d("PadFlowPlace","pair title during layout");
            } else slidePress=null;
        } else if (slidePress!=null) {
            if (e.getActionMasked()!=MotionEvent.ACTION_MOVE || !slideFinger(view,e)) slidePress=null;
            else slidePress.move(e.getPointerId(0),e.getDownTime(),e.getRawX(),e.getRawY(),slop);
        }
    }

    private OpenFocus.Resume resumeSlidePress(GripLayer view,MotionEvent e) {
        if (e.getActionMasked()!=MotionEvent.ACTION_MOVE || !slideFinger(view,e)) {
            slidePress=null;
            return null;
        }
        ResizePress held=slidePress.move(e.getPointerId(0),e.getDownTime(),e.getRawX(),e.getRawY(),slop);
        if (held==null) return null;
        slidePress=null;
        if (!idle() || !m.atHome() || !slideContactAllowed() || !landed(sentPlan) ||
                !sameBounds(liveVisibleTask())) return null;
        cancelRotation();
        cancelCorner();
        // Check both roots while still idle. Only the synchronous focus IPC
        // may move behind this same MOVE's first position, never the checks.
        Object service=lastFocused || getBooleanField(currentInfo,"isFocused") ? null : directTitleService();
        if (service==null) focus(false);
        if (!idle() || !m.atHome() || !slideContactAllowed() || !landed(sentPlan)) return null;
        cancelTap();
        beginGrip(header,Motion.Grip.MOVE);
        downX=held.x;
        downY=held.y;
        tracking=true;
        velocity.sample(held.down,downX,downY);
        directTouch=lastFocused && movableTitle();
        titleDrop.begin(m.displayWidth,m.displayHeight,m.density,held.down,downX,downY);
        if (!lastFocused) titleDrop.waitForFocus();
        if (slideContacts<=8) android.util.Log.d("PadFlowPlace","pair title resumed");
        return new OpenFocus.Resume(token,currentInfo.taskId,service);
    }

    // Wait for WM to choose the new coordinate space. Only an uninterrupted
    // header tap can finish here; a held finger resumes on the actual layout.
    private void holdResizePress(GripLayer view,Motion.Grip start,MotionEvent e) {
        if (!acceptResizePress) return;
        int action=e.getActionMasked();
        if (action==MotionEvent.ACTION_DOWN) captionAfterDrop=false;
        if (e.getPointerCount()!=1 || (view!=header && view!=footer) ||
                action==MotionEvent.ACTION_CANCEL || !lastFocused) {
            clearLayoutPress();
        } else if (action==MotionEvent.ACTION_DOWN) {
            if (resizePress!=null || locked() || e.getDownTime()==dismissedDown) {
                clearLayoutPress();
                return;
            }
            resizePress=ResizePress.start(start,view==header,e.getRawX(),e.getRawY(),
                    e.getDownTime(),e.isFromSource(InputDevice.SOURCE_MOUSE));
        } else if (resizePress!=null) {
            if ((action!=MotionEvent.ACTION_MOVE && action!=MotionEvent.ACTION_UP) ||
                    !resizePress.track(view==header,e.getDownTime(),e.getRawX(),e.getRawY(),slop)) {
                clearLayoutPress();
            } else if (action==MotionEvent.ACTION_UP) {
                if (growth!=null && resizePress.releaseInside(m.left-pending.left,m.top-pending.top,
                        m.right-pending.right,m.bottom-pending.bottom)) {
                    growth.preview();
                    return;
                }
                captionAfterDrop=resizePress.tap();
                resizePress=null;
                if (growth!=null) growth.revert();
                if (captionAfterDrop && android.util.Log.isLoggable("PadFlowPlace",android.util.Log.DEBUG))
                    android.util.Log.d("PadFlowPlace","resize tap before layout");
            } else if (growth!=null && resizePress.translating()) growth.preview();
        }
    }

    private void beginGrip(GripLayer view,Motion.Grip start) {
        previewEvent("grab");
        sidebarSent=-1;
        sidebarPartner=null;
        clearFirstStep();
        SideLanding.Plan plan=slide==null ? previewPlan : slide.linked;
        if (view==header && start==Motion.Grip.MOVE && drawn==Motion.Mode.NORMAL &&
                !m.fit.active() && !viewport.adjusted) {
            if (plan!=null && commit && matchesPreview(plan))
                grabbed=new OpenFocus.Grab(previewToken,plan,SystemClock.elapsedRealtime(),m.x,m.y);
            else if (!commit && !m.animating() && m.atHome() && landed(sentPlan))
                grabbed=new OpenFocus.Grab(null,sentPlan,SystemClock.elapsedRealtime(),m.x,m.y);
        }
        clearPreview();
        releaseSidebar();
        slide=null;
        source=view; grip=start;
        // A different Activity can take over an unchanged task rect.
        // Resolve constraints once per corner grab, not on MOVE.
        if (grip==Motion.Grip.LEFT || grip==Motion.Grip.RIGHT) {
            if (view==footer) footer.pressCorner(grip);
            m.limits(getIntField(currentInfo,"minWidth"),getIntField(currentInfo,"minHeight"),
                    getIntField(currentInfo,"defaultMinSize"),flexible(currentInfo));
            if (ShellEntry.phone() && offsetX==0 && offsetY==0 && !viewport.adjusted &&
                    imeCrop==0 && slots.keyboardTop()==Integer.MAX_VALUE) m.phoneCorner();
        }
        viewport.grab(m,grip);
        if (grip==Motion.Grip.MOVE) {
            boolean clear=!viewport.adjusted && imeCrop==0 && slots.keyboardTop()==Integer.MAX_VALUE;
            if (clear && view==header && drawn==Motion.Mode.NORMAL && lastFocused &&
                    offsetX==0 && offsetY==0 && barTransition==null && barPose==null && task.isValid())
                m.beginTitle(commit);
            else m.beginMove(commit && clear);
        } else if (grip==Motion.Grip.BAR) m.beginBar(commit);
        else m.begin();
        commit=dragged=false;
        if (view==header && grip==Motion.Grip.MOVE) header.pressTitle(true);
    }

    /** Advance the gesture; only a completed tap on the header is a click. */
    boolean isTap(GripLayer view, Motion.Grip startGrip, MotionEvent e) {
        if (closed || entry.active() || header==null) return false;
        OpenFocus.Dispatch order=null;
        try {
            CornerTicket.Press first=CornerTicket.Press.NONE;
            if (e.getActionMasked()==MotionEvent.ACTION_DOWN) {
                if (phonePair!=null) phonePair.begin(-1,0);
                if (!nativeContact && coverQueued && rotation==coverRotation && view==header &&
                        e.getPointerCount()==1 && e.isFromSource(InputDevice.SOURCE_TOUCHSCREEN) &&
                        e.getToolType(0)==MotionEvent.TOOL_TYPE_FINGER && (e.getFlags()&3)==0)
                    first=coverPress;
                if (driver!=null && driver.track.vertical) { stopDriver(); request(); }
                nativeContact=true;
                cancelCover();
            }
            if (arrivingSide>=0 || (arrival.active() && e.getActionMasked()!=MotionEvent.ACTION_DOWN)) {
                arrivalContact(view,e);
                return false;
            }
            arrival.clear();
            if (!pending.isEmpty()) {
                if (acceptResizePress) holdResizePress(view,startGrip,e);
                else if (slidePress!=null || (slideSent>=0 && sentPlan!=null))
                    holdSlidePress(view,startGrip,e);
                return false;
            }
            OpenFocus.Resume handoff=slidePress==null ? null : resumeSlidePress(view,e);
            boolean continued=handoff!=null;
            int a=e.getActionMasked();
            if (a==MotionEvent.ACTION_DOWN) {
                captionAfterDrop=false;
                if (menu!=null) menu.dismiss(e.getDownTime());
                cancelRotation();
                cancelCorner();
                if (locked()) return false;
                if (source!=null) { recover(); return false; }
                // A menu tap isn't a new resize. Let the old buffer stay
                // covered until its actual commit, even on a slow redraw.
                if (startGrip!=Motion.Grip.MOVE) veil.interruptDraw();
                pressFront=null;
                boolean titleFinger=startGrip==Motion.Grip.MOVE && slideFinger(view,e);
                // A real DOWN is taking this slide anyway. Reclaim before
                // the focus IPC so the animator cannot move the grip while
                // Shell is checking its position. Never advance the track.
                if (titleFinger && view==header && driver!=null && releasePicker!=null &&
                        previewToken!=null && driver.track==m.horizontal() && canPositionLinked())
                    stopDriver();
                // This finger already owns the mini input surface. During
                // a pending corner launch, moving it needs no WM reorder.
                // Only a real tap should select it instead of the new task.
                borrowedDrag=titleFinger && drawn==Motion.Mode.MINI && !lastFocused &&
                        m.visualMode()==Motion.Mode.MINI && (e.getFlags()&3)==0 &&
                        view==header ? slots.borrow(m,SystemClock.elapsedRealtime()) : null;
                if (borrowedDrag!=null) {
                    ShellEntry.liftPhase(50);
                    miniGrab.begin(e.getEventTimeNanos(),context.getDisplay().getRefreshRate());
                } else {
                    if (phonePair!=null && view==header && startGrip==Motion.Grip.MOVE &&
                            getBooleanField(currentInfo,"isFocused") && m.mode==Motion.Mode.NORMAL)
                        phonePair.begin(currentInfo.taskId,e.getDownTime());
                    order=focus(titleFinger,view==header && startGrip==Motion.Grip.MOVE,
                            (e.getFlags()&3)==0);
                }
                if (m.animating() && startGrip!=Motion.Grip.MOVE &&
                        (!m.canRegrab(startGrip) || (startGrip==Motion.Grip.BAR &&
                                (viewport.adjusted || imeCrop!=0 || slots.keyboardTop()!=Integer.MAX_VALUE))))
                    recover();
                if (closed || header==null) return false;
                cancelTapCallbacks();
                if (m.visualMode()==Motion.Mode.MINI) {
                    miniTap.down(e.getEventTime(),e.getDownTime(),e.getRawX(),e.getRawY());
                    joinCover(first,e.getRawX(),e.getRawY());
                } else miniTap.interrupt();
                beginGrip(view,startGrip);
                downX=e.getRawX(); downY=e.getRawY();
                if (!Float.isFinite(downX) || !Float.isFinite(downY)) { recover(); return false; }
                if (grip==Motion.Grip.BAR) barFeedback.begin(e.getEventTime(),downX,downY);
                tracking=(grip==Motion.Grip.MOVE || grip==Motion.Grip.BAR) &&
                        !e.isFromSource(InputDevice.SOURCE_MOUSE);
                boolean finger=tracking && e.isFromSource(InputDevice.SOURCE_TOUCHSCREEN) &&
                        e.getToolType(0)==MotionEvent.TOOL_TYPE_FINGER;
                boolean title=finger && movableTitle();
                boolean mini=finger && steadyMini();
                if (finger && view==header && lastFocused && m.visualMode()==Motion.Mode.MINI)
                    view.pressMini(e.getDownTime());
                directTouch=mini || (title && lastFocused);
                if (title) {
                    titleDrop.begin(m.displayWidth,m.displayHeight,m.density,e.getEventTime(),downX,downY);
                    if (!lastFocused) titleDrop.waitForFocus();
                }
                // A batched, extrapolated MOVE can overshoot a fast BAR lift
                // and look like a reversal at UP. Request raw delivery instead
                // of weakening the close threshold or ignoring a real reversal.
                // Keep miniature translation independent of title lift and split targeting.
                if (title || mini || (finger && grip==Motion.Grip.BAR))
                    view.requestUnbufferedDispatch(e);
                if (tracking) velocity.sample(e.getEventTime(),downX,downY);
                return false;
            }
            if (source==null) return false;
            if (a==MotionEvent.ACTION_CANCEL && source==view && view==header && !dragged &&
                    m.holdingTap() && lastFocused && task.isValid() && !locked() &&
                    getBooleanField(currentInfo,"isVisible")) {
                recycle();
                resumeTitle(false);
                return false;
            }
            if (source!=view || a==MotionEvent.ACTION_CANCEL || e.getPointerCount()!=1) {
                recover(); return false;
            }
            float x=e.getRawX(), y=e.getRawY();
            if (!Float.isFinite(x) || !Float.isFinite(y)) { recover(); return false; }
            // Focus alone cannot trigger a preview, nor can a late UP.
            // Geometry changes and a second focus loss retire this attempt.
            boolean resumed=false;
            if (a==MotionEvent.ACTION_MOVE && titleDrop.waiting()) {
                directTouch=titleDrop.resumeMove(lastFocused,movableTitle(),e.getEventTime(),x,y);
                resumed=directTouch && dragged;
            }

            float dx=x-downX, dy=y-downY;
            boolean crossed=!dragged && (continued || dx*dx+dy*dy>slop*slop);
            if (crossed) {
                view.releaseMiniPress();
                dragged=true;
                if (grip==Motion.Grip.MOVE) veil.interruptDraw();
            }
            // OPEN can hold focus past slop. Lift from the current pose on
            // the first eligible MOVE, not from DOWN or a focus callback.
            if ((crossed || resumed) && a==MotionEvent.ACTION_MOVE && simpleMove() &&
                    ValueAnimator.areAnimatorsEnabled()) m.lift.start(System.nanoTime());
            // UP often repeats the last MOVE. Don't turn a high-speed toss
            // into a one-frame full-size preview at zero sample velocity.
            if (dragged && !(a==MotionEvent.ACTION_UP && m.mode==Motion.Mode.TAB)) {
                miniTap.clear();
                m.drag(grip,dx,dy);
                int hint;
                if (grip==Motion.Grip.MOVE && m.mode==Motion.Mode.TAB) {
                    boolean fast=tracking && velocity.fastBubble(e.getEventTime(),x,y);
                    hint=m.previewTab(x,y,fast) ? 7 : -1;
                } else if (grip==Motion.Grip.MOVE) {
                    hint=m.zone(x,y);
                    if (directTouch && simpleMove()) {
                        if (a==MotionEvent.ACTION_MOVE && hint==Motion.FREE && titleDrop.needsRoute(x,y))
                            titleDrop.route(CaptionSplit.preview(decor,organizer,currentInfo));
                        hint=titleDrop.update(x,y,e.getEventTime(),hint,a==MotionEvent.ACTION_UP);
                    }
                }
                else if (grip==Motion.Grip.BAR) hint=m.barHint(dx,dy,downY);
                else hint=m.resizeHint(grip,x,y,dx,dy);
                boolean corner=grip==Motion.Grip.LEFT || grip==Motion.Grip.RIGHT;
                boolean bar=grip==Motion.Grip.BAR;
                boolean tick;
                if (bar) {
                    tick=a==MotionEvent.ACTION_MOVE && lastFocused &&
                            barFeedback.move(e.getEventTime(),x,y,hint);
                    if (a==MotionEvent.ACTION_MOVE) checkBarDeadline();
                    // No "mini" label on a fast pass through the threshold.
                    // The quiet preview is signalled by the grips withdrawing.
                    if (hint==CornerDrop.SWITCH) hint=Motion.FREE;
                } else tick=corner ? m.resizeTick(lastZone,hint) : hint>=0 && hint!=lastZone;
                if (tick)
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                if ((corner || bar) && view!=header) header.hint(hint);
                view.hint(hint);
                lastZone=hint;
            }
            if (a==MotionEvent.ACTION_MOVE) {
                if (crossed && (grabbed!=null || settledGrab!=null)) firstTitlePosition(e.getEventTimeNanos());
                else if (titleStart.active()) {
                    traceGrip(0);
                    bridgeTitlePosition(e.getEventTimeNanos());
                }
                if (continued && !lastFocused && !getBooleanField(currentInfo,"isFocused")) {
                    Object service=handoff.take(token,currentInfo.taskId);
                    if (service!=null && validGrab()) focusTitle(service,false);
                }
                if (dragged && !lastFocused && titleDrop.waiting() &&
                        grabbed!=null && grabbed.takeFront(SystemClock.elapsedRealtime()) &&
                        !finishTitleFocus()) titleDrop.clear();
                if (tracking) velocity.sample(e.getEventTime(),x,y);
                if (directTouch && dragged) {
                    if (borrowedDrag!=null) {
                        ShellEntry.liftPhase(55);
                        if (moveBorrowedMini(e.getEventTimeNanos())) return false;
                    }
                    samples.add(e.getEventTimeNanos(),m.x,m.y);
                    latch.input();
                    if (latch.lifting() && titleStart.active()) {
                        long now=System.nanoTime();
                        if (latch.canJoin(now) && titleStart.joinFirstLift(now,e.getEventTimeNanos(),m.x,m.y)
                                && directPositionReady() && simpleMove()) {
                            motionQueue.removeCallbacks(publishMove);
                            traceGrip(9);
                            publishMove();
                            if (closed) return false;
                        }
                    }
                }
                if (dragged) request();
            } else if (a==MotionEvent.ACTION_UP) {
                if (!dragged && viewport.resizing()) { recover(); return false; }
                if (!dragged && (grip==Motion.Grip.MOVE || m.mode==Motion.Mode.MINI)) {
                    EdgeSlots.Room loan=borrowedDrag;
                    recycle();
                    if (m.mode==Motion.Mode.NORMAL && e.getDownTime()==dismissedDown) {
                        recover();
                        return false;
                    }
                    if (m.mode==Motion.Mode.MINI) {
                        if (miniTap.up(e.getEventTime(),x,y)) {
                            finish(Motion.Action.FULL);
                        } else {
                            if (loan!=null && miniTap.pending()) {
                                loan.releaseTap();
                                borrowedTap=loan;
                            }
                            if (miniTap.pending() && miniTap.deadline()<=SystemClock.uptimeMillis()) {
                                restoreTappedMini();
                                return false;
                            }
                            if (miniTap.pending() && handler.postAtTime(restoreMini,miniTap.deadline()))
                                planFooter();
                            if (ValueAnimator.areAnimatorsEnabled()) m.resumeMini(System.nanoTime());
                            request();
                        }
                        return false;
                    }
                    if (phonePair!=null && view==header) {
                        if (!lastFocused && group.size()==2 &&
                                phonePair.pendingPress(currentInfo.taskId,e.getDownTime())) {
                            // A skipped DOWN order must not leave a menu on a
                            // background task if the press expired or lost ownership.
                            if (!phonePair.release(currentInfo.taskId,e.getDownTime(),e.getEventTime(),
                                    SystemClock.uptimeMillis(),ViewConfiguration.getLongPressTimeout()) ||
                                    !restoreTitleFocus()) {
                                recover();
                                return false;
                            }
                        } else {
                            phonePair.tap(currentInfo.taskId,e.getDownTime());
                            if (!lastFocused) correctTitleTap();
                        }
                    }
                    return true;
                }
                if (tracking && dragged) velocity.release(e.getEventTime(),x,y,maxVelocity,slop,
                        grip==Motion.Grip.MOVE && m.mode==Motion.Mode.MINI);
                if (directTouch && dragged && TitleDrop.target(lastZone) && simpleMove() &&
                        !m.pinsOnRelease(x,y,velocity.vx,velocity.vy)) {
                    RunningTaskInfo live=focusedTask();
                    // A rotated root may retain its original task bounds.
                    // Use the same live display pair as the focus handoff.
                    if (android.os.Trace.isEnabled()) {
                        int originalTurn=context.getDisplay().getRotation();
                        android.os.Trace.setCounter("PadFlow.titleOldTurn",rotation==originalTurn ? 0 : 1);
                    }
                    if (live==null || locked() || !task.isValid() || !projectionDisplay()) {
                        recover(); return false;
                    }
                    if (lastZone==CornerDrop.FULL) finish(Motion.Action.FULL);
                    else {
                        SplitTarget next=titleDrop.destination();
                        if (next==null || !next.matches(CaptionSplit.preview(decor,organizer,live))) {
                            recover(); return false;
                        }
                        try { launchSplit(live,next,TitleDrop.first(lastZone)); }
                        catch (Throwable unavailable) { ShellEntry.report(unavailable); recover(); }
                    }
                    return false;
                }
                if (directTouch && dragged && latch.armed() && canSampleMove() && task.isValid()) {
                    // The handler would otherwise discard this timeline on
                    // recycle and leave a two-vsync gap before the return.
                    motionQueue.removeCallbacks(publishMove);
                    long id=latch.takeRelease(System.nanoTime());
                    if (id>=0) {
                        frame.setFrameTimeline(id);
                        paint(true);
                    }
                }
                long released=System.nanoTime();
                Motion.Action action=m.end(grip,x,y,dx,dy,velocity.vx,velocity.vy,!dragged,released);
                if (borrowedDrag!=null && borrowedDrag.independent) ShellEntry.liftPhase(68);
                if (dragged && action==Motion.Action.COMMIT &&
                        (grip==Motion.Grip.LEFT || grip==Motion.Grip.RIGHT))
                    veil.released(released);
                if (grip==Motion.Grip.BAR && action==Motion.Action.FULL &&
                        lastFocused && !barFeedback.full())
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                if (dragged && view==footer && e.isFromSource(InputDevice.SOURCE_MOUSE))
                    view.mouseReleased(x,y);
                // A fullscreen UP can transfer the painted target before
                // stop() recycles the gesture. CANCEL never reaches here.
                if (action!=Motion.Action.FULL) recycle();
                if (action==Motion.Action.CLOSE || action==Motion.Action.FULL) {
                    finish(action,action==Motion.Action.CLOSE && grip==Motion.Grip.BAR);
                } else {
                    commit=action==Motion.Action.COMMIT;
                    if (!ValueAnimator.areAnimatorsEnabled()) m.step(Long.MAX_VALUE);
                    request();
                }
            }
        } catch (Throwable failure) { fail(failure); }
        finally {
            if (order!=null) {
                if (closed || header==null || source!=header || grip!=Motion.Grip.MOVE) order.cancel();
                else order.finish();
            }
        }
        return false;
    }

    private void checkBarDeadline() {
        long due=barFeedback.deadline();
        if (due>=0 && !barWait) barWait=handler.postAtTime(settleBar,due);
        else if (due<0 && barWait) {
            handler.removeCallbacks(settleBar);
            barWait=false;
        }
    }

    private void settleBar() {
        barWait=false;
        if (closed || header==null || source!=footer || grip!=Motion.Grip.BAR ||
                !dragged || !lastFocused || !pending.isEmpty() || !task.isValid()) return;
        try {
            if (barFeedback.settle(SystemClock.uptimeMillis())) {
                if (locked()) { recover(); return; }
                footer.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                request();
            } else checkBarDeadline();
        } catch (Throwable e) { fail(e); }
    }

    private void clearBar() {
        if (barWait) handler.removeCallbacks(settleBar);
        barWait=false;
        barFeedback.clear();
    }

    private void request() {
        if (!scheduled) { scheduled=true; clock.postVsyncCallback(this); }
    }

    private boolean directPositionReady() {
        return launchFrame==null && (directTouch || titleDrop.waiting()) && tracking && lastZone==Motion.FREE &&
                movableTitle() && !m.fit.active() && m.scale==1 && m.w==bounds.width() &&
                m.h==bounds.height() && viewport.sy==1 && viewport.height==m.h &&
                driver==null && barTransition==null && !leadAlpha && !landing.pending() &&
                !pullTarget.active() && !veil.moving() && task.isValid();
    }

    private static void traceGrip(int step) {
        // Fixed categories only; never emit coordinates, task IDs or input data.
        if (android.os.Trace.isEnabled()) android.os.Trace.setCounter("PadFlow.grip",step);
    }

    // The paired OPEN can still occupy Shell at the first drag pulse.
    // Give the compositor the real translation before focus arbitration;
    // vsync still owns lift and grip geometry.
    private void firstTitlePosition(long event) {
        OpenFocus.Grab g=grabbed!=null ? grabbed : settledGrab;
        settledGrab=null;
        if (g==null || m.lift.factor!=1 || !g.canTranslate(SystemClock.elapsedRealtime(),m.x,m.y) ||
                !directPositionReady() || !(matchesPreview(g.plan) || landed(g.plan))) return;
        // A slow focus handoff can queue several old MOVE events. Keep
        // processing the gesture but let the next fresh MOVE or vsync
        // publish the newest position. No timer or synthetic input.
        float rate=context.getDisplay().getRefreshRate();
        traceGrip(0);
        if (!titleStart.first(System.nanoTime(),event,rate,m.x,m.y)) return;
        frame.setPosition(task,m.x,m.y).apply();
        titleStart.firstApplied(System.nanoTime());
        transformed=m.x!=bounds.left || m.y!=bounds.top;
        traceGrip(1);
        g.submitted(m.x,m.y,1,1);
        if (firstPositions<8) {
            firstPositions++;
            android.util.Log.d("PadFlowPlace",grabbed==null ? "pair step after focus" : "pair step during focus");
        }
    }

    // Do not advance lift, sample a future position or steal a pending
    // deadline. Move the entire parent with its already submitted scale.
    private void bridgeTitlePosition(long event) {
        if (!directPositionReady()) return;
        if (!titleStart.take(System.nanoTime(),event,scheduled,latch.armed(),m.x,m.y)) {
            if (titleStart.yielded()) traceGrip(titleStart.yieldedToFrame() ? 8 : 7);
            return;
        }
        float left=m.lift.left(m.x,m.w);
        frame.setPosition(task,left,m.y).apply();
        traceGrip(titleStart.early() ? 6 : 2);
        transformed=m.lift.factor!=1 || m.x!=bounds.left || m.y!=bounds.top;
        if (pressFront!=null) submittedFront(left,m.y,m.lift.factor,m.lift.factor);
        if (grabbed!=null) grabbed.submitted(left,m.y,m.lift.factor,m.lift.factor);
        samples.reset();
        if (bridges<8) {
            bridges++;
            android.util.Log.d("PadFlowPlace","pair step bridge");
        }
    }

    private boolean simpleMove() { return lastFocused && movableTitle(); }

    private boolean movableTitle() {
        return !veil.visible() && source==header && header!=null && grip==Motion.Grip.MOVE &&
                drawn==Motion.Mode.NORMAL && m.translationOnly() &&
                (!m.fit.active() || transformed) &&
                offsetX==0 && offsetY==0 && imeCrop==0 && !viewport.adjusted &&
                slots.keyboardTop()==Integer.MAX_VALUE && !commit;
    }

    private boolean steadyMini() {
        return (lastFocused || borrowedDrag!=null) && tracking && source==header && header!=null &&
                grip==Motion.Grip.MOVE &&
                drawn==Motion.Mode.MINI && lastZone==Motion.FREE && m.miniTranslationOnly() &&
                transformed && m.w==bounds.width() && m.h==bounds.height() &&
                viewport.sy==m.scale && viewport.height==m.h && !viewport.adjusted &&
                imeCrop==0 && slots.keyboardTop()==Integer.MAX_VALUE && offsetX==0 && offsetY==0 &&
                !commit && driver==null && !landing.pending() && barTransition==null &&
                !leadAlpha && !pullTarget.active() && !veil.visible() && !veil.moving();
    }

    private boolean canSampleMove() {
        return launchFrame==null && (m.mode==Motion.Mode.MINI ? steadyMini() : simpleMove());
    }

    // The mini and its touch surface already share a parent. During
    // OPEN, do not make a fresh finger position wait for a layout pass
    // followed by another delayed sample. Never touch an armed timeline.
    private boolean moveBorrowedMini(long event) {
        if (launchFrame!=null || latch.armed() || !pending.isEmpty() || entry.active() || barPose!=null ||
                (borrowedDrag.finished && !borrowedDrag.landed) ||
                !steadyMini() || !task.isValid() || !miniGrab.take(System.nanoTime(),event)) return false;
        latch.reset();
        samples.reset();
        frame.setPosition(task,m.x,m.y).apply();
        miniFrames++;
        ShellEntry.liftPhase(56);
        return true;
    }

    private boolean lateMove(Choreographer.FrameData pulse) {
        if (!directTouch) return false;
        if (latch.armed()) motionQueue.removeCallbacks(publishMove);
        // A stale or coalesced sample still gets the ordinary frame.
        // Do not arm a delay that can later replay a pre-grab position.
        if (borrowedDrag!=null && miniGrab.active(System.nanoTime())) {
            latch.reset();
            samples.reset();
            ShellEntry.liftPhase(57);
            return false;
        }
        if (!latch.needsCatchUp() && dragged && !TitleDrop.target(lastZone) && !pullTarget.withdrawing() &&
                canSampleMove()) {
            long now=System.nanoTime();
            boolean pair=m.lift.rising() && titleStart.active() && directPositionReady();
            boolean hold=pair && titleStart.liftOnly(now,m.x,m.y);
            if (hold || !m.lift.rising() || latch.dirty()) {
                Choreographer.FrameTimeline target=pulse.getPreferredFrameTimeline();
                long time=pulse.getFrameTimeNanos(),id=target.getVsyncId();
                long end=target.getDeadlineNanos(),present=target.getExpectedPresentationTimeNanos();
                long delay=hold ? latch.planLift(id,time,now,end,present) :
                        latch.plan(id,time,now,end,present,m.lift.sampleBudget(time));
                if (delay>0) {
                    if (!hold && pair && titleStart.due(now,m.x,m.y)) {
                        // Use the normal paint below, including the lift. Discard
                        // the proposed latch and its interpolation history.
                        promptLifts++;
                    } else if (motionQueue.postDelayed(publishMove,delay)) return true;
                }
            }
        }
        latch.reset();
        samples.reset();
        return false;
    }

    // Re-read the current geometry, never queue coordinates. Input arriving
    // before this callback can still update the very same display frame.
    private void publishMove() {
        if (!latch.armed()) return;
        boolean lift=latch.lifting();
        long tick=latch.frameTime();
        long id=latch.take(System.nanoTime());
        if (closed || header==null || !directTouch || source==null ||
                entry.active() || !pending.isEmpty()) return;
        try {
            if (id<0) {
                if (latch.dirty()) request();
                return;
            }
            if (!canSampleMove() || TitleDrop.target(lastZone) || pullTarget.withdrawing()) { request(); return; }
            if (!task.isValid()) { detach.run(); return; }
            if (lift) {
                if (!directPositionReady()) { request(); return; }
                samples.reset();
            }
            // Keep a small margin for dispatch jitter on the miniature.
            // This changes the sampling phase, not the submission deadline.
            boolean mini=m.mode==Motion.Mode.MINI;
            long target=latch.sampleTime()-(mini ? 4_000_000L : 0);
            long back=samples.sample(target,m.x,m.y,m.density,mini);
            if (back>0) {
                latch.input();
                request();
            }
            // The same transaction carries the lift and grip correction.
            // Once fully raised, steady movement is position-only again.
            if (m.lift.rising()) {
                m.lift.step(System.nanoTime());
                float zoom=m.scale*m.lift.factor;
                frame.setScale(task,zoom,zoom);
                header.followResize(footer,grips,frame,m.w,zoom,(int)m.h,zoom,false);
                float radius=m.bufferRadius(false)/m.lift.factor;
                if (lastRadius!=radius) {
                    TaskCurve.apply(frame,task,radius);
                    lastRadius=radius;
                }
                if (m.lift.rising()) request();
            }
            frame.setPosition(task,m.lift.left(samples.x,m.w*m.scale),samples.y).setFrameTimeline(id);
            // Even at its native origin a fitted task still owns a matrix;
            // resetTask must clear it on detach or handoff.
            transformed=m.scale!=1 || m.lift.factor!=1 || m.fit.active() ||
                    samples.x!=bounds.left || samples.y!=bounds.top;
            frame.apply();
            if (m.mode==Motion.Mode.MINI) miniFrames++;
            if (lift) {
                heldLifts++;
                if (titleStart.changed(samples.x,samples.y)) joinedLifts++;
            }
            if (titleStart.active()) {
                traceGrip(titleStart.changed(samples.x,samples.y) ? 4 : 5);
                titleStart.sent(System.nanoTime(),samples.x,samples.y,true,tick);
            }
            if (grabbed!=null || pressFront!=null) {
                float scale=m.scale*m.lift.factor;
                float left=m.lift.left(samples.x,m.w*m.scale);
                if (pressFront!=null) submittedFront(left,samples.y,scale,scale);
                if (grabbed!=null) grabbed.submitted(left,samples.y,scale,scale);
            }
        } catch (Throwable failure) { fail(failure); }
    }

    // The grips are children of the task. From a verified normal resting
    // pose the first step can also move just the parent. Keep the last
    // pulse and every IME, veil or transform repair on the full paint path.
    private boolean canPositionLinked() {
        if (!commit || !m.animating() || source!=null || directTouch ||
                drawn!=Motion.Mode.NORMAL || m.visualMode()!=drawn || m.fit.active() ||
                m.scale!=1 || m.scaleX()!=1 || m.lift.factor!=1 || m.lift.rising() ||
                m.w!=bounds.width() || m.h!=bounds.height() || m.y!=bounds.top ||
                viewport.y!=m.y || viewport.sy!=1 || viewport.height!=m.h || viewport.adjusted ||
                offsetX!=0 || offsetY!=0 || imeCrop!=0 || slots.keyboardTop()!=Integer.MAX_VALUE ||
                barTransition!=null || leadAlpha || landing.pending() || pullTarget.active() ||
                !bubbleHit.empty() || veilAlarm!=0 || veil.visible() || veil.moving() ||
                lastRadius!=m.bufferRadius(false)) return false;
        return true;
    }

    // Only a verified resting parent can travel without a grip/layout
    // update. Keep the animation transaction separate from the Shell one.
    private boolean eligibleRoom() {
        if (driver!=null || scheduled || source!=null || commit || closed || header==null ||
                !pending.isEmpty() || drawn!=Motion.Mode.MINI || !transformed ||
                viewport.adjusted || imeCrop!=0 || offsetX!=0 || offsetY!=0 ||
                barTransition!=null || leadAlpha || landing.pending() || pullTarget.active() ||
                !bubbleHit.empty() || veil.visible() || veil.moving() || !task.isValid()) return false;
        return true;
    }

    // A single animation-thread callback and a single SurfaceFlinger
    // transaction per pulse. Never pool the input or lifecycle of the peers.
    static boolean driveColumn(SparseArray<TaskWindow> windows,EdgeSlots.Room chain) {
        int n=0;
        for (EdgeSlots.Room r=chain;r!=null;r=r.above) n++;
        if (n<2 || n>Motion.Linked.Column.MAX || !ValueAnimator.areAnimatorsEnabled()) return false;
        TaskWindow[] owners=new TaskWindow[n];
        SlideDriver[] drivers=new SlideDriver[n];
        Motion.Linked[] tracks=new Motion.Linked[n];
        Handler animator=null;
        boolean posted=false;
        try {
            int i=0;
            for (EdgeSlots.Room r=chain;r!=null;r=r.above,i++) {
                for (int k=0;k<windows.size();k++) {
                    TaskWindow w=windows.valueAt(k);
                    if (w.m==r.peer) { owners[i]=w; break; }
                }
                TaskWindow w=owners[i];
                if (w==null || w.handler.getLooper()!=Looper.myLooper() || !w.eligibleRoom()) return false;
                Handler h=ShellEntry.animationHandler(w.decor);
                if (h==null || h.getLooper()==Looper.myLooper() || h.getLooper()==Looper.getMainLooper() ||
                        (animator!=null && h.getLooper()!=animator.getLooper())) return false;
                animator=h;
                tracks[i]=w.m.roomTrack();
                if (tracks[i]==null) return false;
            }
            ColumnDriver group=new ColumnDriver(tracks,drivers);
            for (int k=0;k<n;k++) {
                TaskWindow w=owners[k];
                SlideDriver d=new SlideDriver(tracks[k],w.task,w.m.x,w.handler,w::slideReturned);
                drivers[k]=w.driver=d;
                if (!w.handler.postDelayed(d.returnToShell,232)) return false;
            }
            posted=animator.post(group);
            return posted;
        } catch (RuntimeException | LinkageError unavailable) { return false; }
        finally {
            if (!posted) for (int k=0;k<n;k++) if (drivers[k]!=null) {
                owners[k].driver=null;
                drivers[k].shell.removeCallbacks(drivers[k].returnToShell);
                drivers[k].transaction.close();
            }
        }
    }

    private static final class ColumnDriver implements Runnable,Choreographer.VsyncCallback,
            Motion.Linked.Column.Batch {
        final Motion.Linked.Column column;
        final SlideDriver[] drivers;
        private Choreographer clock;
        private long id;

        ColumnDriver(Motion.Linked[] tracks,SlideDriver[] drivers) {
            column=new Motion.Linked.Column(tracks);
            this.drivers=drivers;
        }

        @Override public void run() {
            try {
                clock=Choreographer.getInstance();
                clock.postVsyncCallback(this);
            } catch (RuntimeException | LinkageError unavailable) { finish(); }
        }

        @Override public void onVsync(Choreographer.FrameData pulse) {
            try {
                id=pulse.getPreferredFrameTimeline().getVsyncId();
                if (id>=0 && column.submit(pulse.getFrameTimeNanos(),this)) {
                    clock.postVsyncCallback(this);
                    return;
                }
            } catch (RuntimeException | LinkageError unavailable) { /* resume at last applied pose */ }
            finish();
        }

        private void finish() {
            for (SlideDriver d:drivers) d.shell.post(d.returnToShell);
        }

        @Override public void positions(int active,float[] y) {
            // Revocation closes that driver's transaction. Borrow only
            // from a still-locked live member, never from a fixed leader.
            SurfaceControl.Transaction tx=drivers[Integer.numberOfTrailingZeros(active)].transaction;
            for (int k=0;k<drivers.length;k++) if ((active & (1<<k))!=0 &&
                    !drivers[k].task.isValid()) throw new IllegalStateException("task gone");
            tx.setFrameTimeline(id);
            for (int k=0;k<drivers.length;k++) if ((active & (1<<k))!=0) {
                SlideDriver d=drivers[k];
                tx.setPosition(d.task,d.fixed,y[k]);
            }
            tx.apply();
            long now=System.nanoTime();
            for (int k=0;k<drivers.length;k++) if ((active & (1<<k))!=0) drivers[k].record(now);
            if (android.os.Trace.isEnabled()) android.os.Trace.setCounter("PadFlow.column",active);
        }
    }

    private boolean driveRoom() {
        if (!eligibleRoom()) return false;
        Motion.Linked track=m.roomTrack();
        if (track==null) return false;
        try {
            Handler animator=ShellEntry.animationHandler(decor);
            if (animator==null || animator.getLooper()==handler.getLooper() ||
                    animator.getLooper()==Looper.getMainLooper()) return false;
            SlideDriver next=new SlideDriver(track,task,m.x,handler,this::slideReturned);
            driver=next;
            if (handler.postDelayed(next.returnToShell,232) && animator.post(next)) {
                ShellEntry.liftPhase(25);
                return true;
            }
        } catch (RuntimeException | LinkageError unavailable) { /* Shell fallback */ }
        stopDriver();
        return false;
    }

    private boolean driveSlide(Handler animator,long stamp) {
        if (animator==null || animator.getLooper()==handler.getLooper() ||
                animator.getLooper()==Looper.getMainLooper() || !canPositionLinked()) return false;
        Motion.Linked track=m.horizontal();
        if (track==null) return false;
        try {
            SlideDriver next=new SlideDriver(track,task,m.y,handler,this::slideReturned);
            driver=next;
            if (handler.postDelayed(next.returnToShell,212)) {
                // A matched sidebar or placed notification return can
                // publish its first step before handing off to the animator.
                // No other thread can touch the transaction until post().
                if (releasePicker!=null || returningPull) {
                    long now=System.nanoTime();
                    next.firstTick=now;
                    next.confirmDelay=now-stamp;
                    next.primed=track.primeSidebar(now,stamp,next);
                    if (next.primed) {
                        if (releasePicker!=null) next.sidebarQueue=animator;
                        transformed=true;
                        next.primeCost=next.last-now;
                    }
                }
                if (animator.post(next)) {
                    transformed=true;
                    if (releasePicker!=null && OrderWriter.supported(organizer)) OrderWriter.warm();
                    return true;
                }
            }
        } catch (RuntimeException | LinkageError unsupported) { /* normal Shell path */ }
        stopDriver();
        return false;
    }

    private void stopDriver() {
        SlideDriver old=driver;
        if (old==null) return;
        driver=null;
        m.reclaim(old.track);
        if (android.os.Trace.isEnabled()) android.os.Trace.setCounter("PadFlow.peerEnd",old.count);
        handler.removeCallbacks(old.returnToShell);
        old.transaction.close();
        if (linkedSamples<12) {
            linkedSamples++;
            android.util.Log.d("PadFlowPlace","animation positions="+old.count+
                    " primed="+old.primed+" pendingFirst="+old.pending+" applyGapUs="+old.longest/1000+
                    " complete="+!m.animating()+" shellLeadUs="+old.primeCost/1000+
                    " queueUs="+old.queueDelay/1000+" confirmToLeadUs="+old.confirmDelay/1000+
                    " spaced="+old.track.spaced());
        }
    }

    private void slideReturned(SlideDriver sender) {
        if (sender!=driver) return;
        if (sender.track.vertical) {
            stopDriver();
            if (!closed && header!=null && source==null && task.isValid()) request();
            return;
        }
        boolean pure=canPositionLinked() && task.isValid();
        stopDriver();
        // A layout commit, including a timeout fallback, still belongs to
        // the organizer. A stale callback cannot complete another opening.
        if (closed || header==null || !commit || source!=null || !pending.isEmpty() ||
                (previewToken==null && (slide==null || slide.linked==null))) return;
        // The final position is already submitted. Do not issue a ninth
        // identical frame just to wait for the WM bounds acknowledgement.
        if (!pure || m.animating()) request();
        else if (previewToken==null) slide.queue(this);
    }

    private static final class SlideDriver implements Runnable,Choreographer.VsyncCallback,Motion.Linked.Writer {
        final Motion.Linked track;
        final SurfaceControl task;
        final SurfaceControl.Transaction transaction=new SurfaceControl.Transaction();
        final float fixed;
        final Handler shell;
        final Runnable returnToShell;
        private Choreographer clock;
        private Motion.Linked.Receipt receipt=new Motion.Linked.Receipt();
        private boolean pending;
        private boolean primed;
        private long id=-1,last,longest,primeCost,confirmDelay=-1000;
        private volatile long queueDelay=-1000;
        private long firstTick;
        private Handler sidebarQueue;
        private int count;

        SlideDriver(Motion.Linked track,SurfaceControl task,float fixed,Handler shell,
                    java.util.function.Consumer<SlideDriver> returned) {
            this.track=track; this.task=task; this.fixed=fixed; this.shell=shell;
            returnToShell=()->returned.accept(this);
        }

        @Override public void run() {
            try {
                clock=Choreographer.getInstance();
                // Unprimed pulls keep their normal queue-owned start.
                // A revoked track cannot submit even if this post was late.
                if (primed) queueDelay=System.nanoTime()-last;
                else primed=track.prime(System.nanoTime(),this);
                clock.postVsyncCallback(this);
                if (sidebarQueue!=null) {
                    long delay=receipt.leadDelay(System.nanoTime());
                    if (delay==0) checkLead();
                    else if (delay>0) sidebarQueue.postDelayed(this::checkLead,delay);
                }
            } catch (RuntimeException | LinkageError unavailable) { shell.post(returnToShell); }
        }

        private void checkLead() {
            if (count!=1) return;
            boolean waiting=sidebarQueue!=null;
            long now=System.nanoTime();
            long sample=receipt.early(firstTick,waiting,id,count,now);
            if (android.os.Trace.isEnabled()) {
                android.os.Trace.setCounter("PadFlow.peerLeadUs",(now-last)/1000);
                android.os.Trace.setCounter("PadFlow.peerEarly",sample<0 ? 0 : waiting ? 1 : 2);
            }
            if (sample<0) return;
            try {
                if (waiting) {
                    // A close first vsync may need a bridge after this
                    // half-step. It must not use the first write's receipt.
                    receipt=receipt.follow();
                    track.beforeFirstPulse(firstTick,sample,this);
                }
                else track.submit(sample,this);
            } catch (RuntimeException | LinkageError unavailable) { /* keep the scheduled pulse */ }
        }

        @Override public void onVsync(Choreographer.FrameData pulse) {
            Handler queue=sidebarQueue;
            sidebarQueue=null;
            try {
                id=pulse.getPreferredFrameTimeline().getVsyncId();
                if (firstTick!=0 && count<=2 && android.os.Trace.isEnabled()) {
                    long tick=pulse.getFrameTimeNanos(),now=System.nanoTime();
                    var timeline=pulse.getPreferredFrameTimeline();
                    android.os.Trace.setCounter("PadFlow.peerPulse",count);
                    android.os.Trace.setCounter("PadFlow.peerTickUs",(tick-firstTick)/1000);
                    android.os.Trace.setCounter("PadFlow.peerLagUs",(now-tick)/1000);
                    android.os.Trace.setCounter("PadFlow.peerBudgetUs",(timeline.getDeadlineNanos()-now)/1000);
                    android.os.Trace.setCounter("PadFlow.peerExpectedUs",(timeline.getExpectedPresentationTimeNanos()-now)/1000);
                }
                if (count==2) pending=receipt.pending(count,System.nanoTime());
                if (id>=0 && track.submit(pulse.getFrameTimeNanos(),this,count==2 && pending)) {
                    clock.postVsyncCallback(this);
                    if (queue!=null && count==receipt.position) {
                        var timeline=pulse.getPreferredFrameTimeline();
                        long tick=pulse.getFrameTimeNanos();
                        long delay=receipt.schedule(id,receipt.origin(firstTick),tick,System.nanoTime(),
                                timeline.getDeadlineNanos(),timeline.getExpectedPresentationTimeNanos());
                        if (delay==0) bridgeLead(tick);
                        else if (delay>0) queue.postDelayed(()->bridgeLead(tick),delay);
                    }
                    return;
                }
            } catch (RuntimeException | LinkageError unavailable) { /* hand back the last applied step */ }
            shell.post(returnToShell);
        }

        // Same queue as onVsync. The next pulse is already booked. A
        // takeover revokes the track under the lock used by submit().
        private void bridgeLead(long tick) {
            if (count!=receipt.position) return;
            long now=System.nanoTime();
            long sample=receipt.take(id,count,now);
            if (android.os.Trace.isEnabled()) {
                android.os.Trace.setCounter("PadFlow.peerCheckUs",(now-tick)/1000);
                android.os.Trace.setCounter("PadFlow.peerBridge",sample<0 ? 0 : 1);
            }
            if (sample<0) return;
            try { track.submit(sample,this); }
            catch (RuntimeException | LinkageError unavailable) { /* keep the normal pulse */ }
        }

        // Called exclusively under the lease, including the validity check.
        // A callback already in the queue after revoke cannot touch either surface.
        @Override public void position(float x) {
            if (!task.isValid()) throw new IllegalStateException("task gone");
            boolean watch=count+1==receipt.position;
            if (watch) try {
                Motion.Linked.Receipt first=receipt;
                transaction.addTransactionCommittedListener(Runnable::run,()->{
                    first.confirm();
                    if (android.os.Trace.isEnabled()) android.os.Trace.setCounter("PadFlow.peerAck",first.position);
                });
            } catch (RuntimeException | LinkageError unavailable) { watch=false; }
            if (id>=0) transaction.setFrameTimeline(id);
            if (track.vertical) transaction.setPosition(task,fixed,x).apply();
            else transaction.setPosition(task,x,fixed).apply();
            long now=System.nanoTime();
            if (!track.vertical && android.os.Trace.isEnabled())
                android.os.Trace.setCounter("PadFlow.peerX",Math.round(x));
            if (watch) receipt.sent(now);
            record(now);
        }

        private void record(long now) {
            if (count++>0) longest=Math.max(longest,now-last);
            last=now;
        }
    }

    private void clearFirstStep() {
        stopDriver();
        if (firstStep!=null) {
            firstStep.cancel();
            firstStep=null;
        }
    }

    // The shell thread never waits. The normal next pulse stays scheduled
    // even if the compositor does not send a commit callback.
    private final class FirstStep implements Runnable {
        final SideLanding.Beat beat=new SideLanding.Beat();
        void watch(long tick) {
            if (!beat.watch()) return;
            int step=beat.begin(tick);
            try {
                frame.addTransactionCommittedListener(handler::post,()->{
                    if (firstStep==this && beat.acknowledge(step,System.nanoTime())) {
                        handler.removeCallbacks(this);
                        run();
                    }
                });
            } catch (RuntimeException | LinkageError unavailable) { firstStep=null; }
        }

        boolean defer(Choreographer.FrameData pulse) {
            if (beat.sequence==0) return false;
            var timeline=pulse.getPreferredFrameTimeline();
            long delay=beat.plan(timeline.getVsyncId(),pulse.getFrameTimeNanos(),System.nanoTime(),
                    timeline.getDeadlineNanos(),timeline.getExpectedPresentationTimeNanos());
            if (delay==0) return false;
            if (handler.postDelayed(this,delay)) return true;
            beat.cancel();
            return false;
        }

        void cancel() {
            beat.cancel();
            handler.removeCallbacks(this);
        }

        @Override public void run() {
            if (firstStep!=this) return;
            long id=beat.take(System.nanoTime());
            if (id<0 || closed || header==null || entry.active() || barPose!=null ||
                    !pending.isEmpty() || !task.isValid() ||
                    (previewToken==null && (slide==null || slide.linked==null))) return;
            try {
                if (!canPositionLinked()) return;
                m.stepLinked(beat.frame);
                transformed=true;
                watch(beat.frame);
                frame.setPosition(task,m.x,m.y).setFrameTimeline(id).apply();
                appliedLinked(true);
            } catch (Throwable failure) { fail(failure); }
        }
    }

    private void appliedLinked(boolean moved) {
        long now=System.nanoTime();
        if (android.os.Trace.isEnabled()) android.os.Trace.setCounter("PadFlow.peerX",Math.round(m.x));
        SideLanding.Beat b=firstStep==null ? null : firstStep.beat;
        if (b!=null) b.applied(now);
        if (linkedSamples<12 && linkedDraws>=0) {
            if (linkedDraws++>0) linkedGap=Math.max(linkedGap,now-linkedLast);
            linkedLast=now;
            if (moved) linkedMoves++;
            if (!m.animating()) {
                linkedSamples++;
                android.util.Log.d("PadFlowPlace","linked frames="+linkedDraws+
                        " positions="+linkedMoves+" applyGapUs="+linkedGap/1000+
                        (b==null ? "" : " firstAckUs="+b.ackUs+
                        " minGapUs="+(b.minGapUs==Long.MAX_VALUE ? -1 : b.minGapUs)+
                        " held="+b.holds+" timeout="+b.timeout+" stale="+b.stale+
                        " direct="+b.direct+" overdue="+b.misses+" pressure="+b.pressure+" skipped="+b.skipped));
                linkedDraws=-1;
            }
        }
        if (!m.animating()) clearFirstStep();
    }

    @Override public void onVsync(Choreographer.FrameData pulse) {
        scheduled=false;
        if (firstStep!=null && firstStep.beat.held()) firstStep.cancel();
        if (closed || header==null || entry.active() || barPose!=null || !pending.isEmpty()) return;
        try {
            if (!task.isValid()) { detach.run(); return; }
            if (source==null && slots.followForRail(m) && caption!=null)
                caption.keyboardFrame(frame);
            boolean linked=previewToken!=null || (slide!=null && slide.linked!=null);
            if (driver!=null) {
                if (linked && canPositionLinked()) return;
                stopDriver();
            }
            // Capture before stepFrame: landing clears the motion's tap state.
            boolean traceTap=!linked && m.restoringTap() && android.os.Trace.isEnabled();
            if (traceTap) android.os.Trace.setCounter("PadFlow.tapPulse",
                    pulse.getPreferredFrameTimeline().getVsyncId());
            if (linked) {
                if (firstStep!=null && canPositionLinked() && firstStep.defer(pulse)) {
                    request();
                    return;
                }
                m.stepLinked(pulse.getFrameTimeNanos());
            } else {
                boolean pressure=!m.restoringTab() && m.tapLaunch!=null && m.tapLaunch.pressure(System.nanoTime());
                if (traceTap && m.tapLaunch!=null) {
                    android.os.Trace.setCounter("PadFlow.launchPending",m.tapLaunch.queued());
                    if (pressure) android.os.Trace.setCounter("PadFlow.launchPressure",1);
                }
                if (m.restoringTab()) {
                    long stamp=pulse.getFrameTimeNanos(),received=System.nanoTime();
                    if (m.tapLaunch!=null && android.os.Trace.isEnabled())
                        android.os.Trace.setCounter("PadFlow.tabQueue",m.tapLaunch.queued());
                    m.stepTabFrame(stamp,received);
                    if (android.os.Trace.isEnabled()) {
                        android.os.Trace.setCounter("PadFlow.tabLagUs",(received-stamp)/1000);
                        android.os.Trace.setCounter("PadFlow.tabLeft",Math.round(m.x));
                        if (!m.animating()) android.os.Trace.setCounter("PadFlow.tabEnd",1);
                    }
                } else m.stepFrame(pulse.getFrameTimeNanos(),pressure);
            }
            if (lateMove(pulse)) return;
            if (linked && firstStep!=null) firstStep.watch(pulse.getFrameTimeNanos());
            long id=linked ? pulse.getPreferredFrameTimeline().getVsyncId() : -1;
            boolean moved=id>=0 && canPositionLinked();
            if (moved) {
                transformed=true; // detach must restore the original position, even after step one
                frame.setPosition(task,m.x,m.y).setFrameTimeline(id).apply();
            } else paint(true,pulse,false,null,traceTap);
            if (linked) appliedLinked(moved);
            if (m.animating()) request();
            else if (previewToken!=null) return; // wait for OPEN or timeout without polling
            else if (m.departing()) finish(Motion.Action.MINIMIZE);
            else if (commit && slide!=null) slide.queue(this);
            else if (commit) finish(Motion.Action.COMMIT);
            else if (captionAfterDrop && source==null) {
                // Same native bounds: there is no WM acknowledgement to wait for.
                captionAfterDrop=false;
                if (lastFocused && m.atHome()) captionClick();
            }
        } catch (Throwable failure) { fail(failure); }
    }

    private WindowExit exitRoute(Motion.Action action) {
        RunningTaskInfo live=(RunningTaskInfo)callMethod(organizer,"getRunningTaskInfo",currentInfo.taskId);
        if (live==null || !ShellEntry.eligible(live) || live.taskId!=currentInfo.taskId ||
                !token.equals(getObjectField(live,"token"))) return WindowExit.CANCEL;
        int user=getIntField(live,"userId");
        if (ShellEntry.phone()) return WindowExit.route(action,user==getIntField(currentInfo,"userId"),
                lastFocused && getBooleanField(live,"isFocused"),getBooleanField(live,"isVisible"),
                false,(boolean)callMethod(live,"hasParentTask"),false);
        Object controller=getObjectField(decor,"mDesktopTasksController");
        Object repo=callMethod(getObjectField(controller,"userRepositories"),"getProfile",user);
        Object desk=callMethod(repo,"getDeskIdForTask",live.taskId);
        Object pinned=getObjectField(decor,"mPinnedLayerController");
        return WindowExit.route(action,user==getIntField(currentInfo,"userId"),
                lastFocused && getBooleanField(live,"isFocused"),getBooleanField(live,"isVisible"),
                desk!=null,(boolean)callMethod(live,"hasParentTask"),
                pinned!=null && (boolean)callMethod(pinned,"isPinned",live.taskId));
    }

    boolean phoneMaximizing(Object starter,Object changed,int target) {
        if (!idle() || exiting || token==null || m.slotUser!=0 ||
                !WindowExit.phoneMaximize(target,callMethod(token,"asBinder"),changed,raised,lastFocused) ||
                getObjectField(getObjectField(decor,"mTaskOperations"),"mTransitionStarter")!=starter ||
                !sameBounds(liveTask(true)) || locked()) return false;
        lowerForExit();
        if (raised) { exiting=false; return false; }
        // A rejected stock maximize leaves the old task in freeform.
        // A successful one detaches this TaskWindow and cancels the callback.
        handler.removeCallbacks(restoreAfterSwitch);
        handler.postDelayed(restoreAfterSwitch,750);
        return true;
    }

    void phoneClosing(Object starter,android.os.IBinder id,Object container) {
        if (Looper.myLooper()!=handler.getLooper() || closed || exiting || !raised ||
                !lastFocused || m.slotUser!=0 || header==null || !task.isValid() ||
                token==null || callMethod(token,"asBinder")!=container ||
                getObjectField(getObjectField(decor,"mTaskOperations"),"mTransitionStarter")!=starter ||
                liveTask(true)==null || locked()) return;
        Object transitions=getObjectField(starter,"mTransitions");
        java.util.Map<?,?> known=(java.util.Map<?,?>)getObjectField(transitions,"mKnownTransitions");
        Object record=known.get(id);
        if (record==null || getObjectField(record,"mHandler")!=starter) return;
        Object owner=token;
        long start=SystemClock.uptimeMillis();
        handler.postDelayed(()->{
            try {
                if (closed || exiting || !raised || header==null || !task.isValid() ||
                        !owner.equals(token) || group.size()!=1 || group.valueAt(0)!=this ||
                        !WindowExit.pendingPhoneClose(record,known.get(id),
                                (java.util.List<?>)getObjectField(transitions,"mPendingTransitions"),
                                known.size(),SystemClock.uptimeMillis()-start) ||
                        getObjectField(record,"mInfo")!=null || locked()) return;
                // On the last A15 window, the app can pause after the final
                // placement. Releasing our own raise requests another WM
                // traversal. No focus, bounds or transition state is forced.
                setRaised(false);
                android.util.Log.d("PadFlowClose","released pending phone raise");
            } catch (Throwable unavailable) { ShellEntry.report(unavailable); }
        },64);
    }

    private void exit(WindowExit route,Motion.Action action) {
        if (ShellEntry.phone()) {
            Object starter=getObjectField(getObjectField(decor,"mTaskOperations"),"mTransitionStarter");
            if (starter==null) { recover(); return; }
            Object wct=newInstance(findClass("android.window.WindowContainerTransaction",null));
            if (route==WindowExit.CLOSE && action==Motion.Action.CLOSE) {
                callMethod(wct,"removeTask",token);
                callMethod(starter,"startRemoveTransition",wct);
            } else if (route==WindowExit.SEND_BACK && action==Motion.Action.MINIMIZE) {
                exiting=true;
                if (raised) callMethod(wct,"setAlwaysOnTop",token,false);
                callMethod(wct,"reorder",token,false);
                callMethod(starter,"startMinimizedModeTransition",wct);
                raised=false;
            } else recover();
            return;
        }
        Object controller=getObjectField(decor,"mDesktopTasksController");
        if (route==WindowExit.DESKTOP) {
            if (action==Motion.Action.CLOSE) callMethod(decor,"closeTask",currentInfo,Boolean.FALSE);
            else {
                Class<?> reason=findClass("com.android.wm.shell.desktopmode.DesktopModeEventLogger$Companion$MinimizeReason",
                        decor.getClass().getClassLoader());
                callMethod(controller,"minimizeTask",currentInfo,getStaticObjectField(reason,"MINIMIZE_BUTTON"));
            }
            return;
        }
        // Mirror the clover freeform caption: one WCT, submitted once to Shell.
        Object starter=getObjectField(controller,"freeformTaskTransitionStarter");
        if (starter==null) { recover(); return; }
        Object wct=newInstance(findClass("android.window.WindowContainerTransaction",null));
        if (route==WindowExit.SEND_BACK && action==Motion.Action.MINIMIZE) {
            exiting=true;
            if (raised) callMethod(wct,"setAlwaysOnTop",token,false);
            callMethod(wct,"reorder",token,false);
            callMethod(starter,"startMinimizedModeTransition",currentInfo.taskId,wct,false);
            raised=false;
        } else if (route==WindowExit.CLOSE && action==Motion.Action.CLOSE) {
            callMethod(wct,"removeTask",token);
            callMethod(starter,"startRemoveTransition",wct);
        } else recover();
    }

    // Android 15 Shell owns and applies the sync reply. No client transaction
    // travels in the WCT. Never close, apply or retain Shell's transaction.
    private final class PhoneGrowth implements Runnable,Choreographer.VsyncCallback {
        RunningTaskInfo layout;
        HostProfile.GrowthWait waitForReply;
        boolean deferred;
        boolean queued,translated;

        // Only the slow path reads Shell's queue again. A nonempty queue
        // alone is not proof that it still owns this task's resize.
        boolean deferTimeout() {
            if (deferred || waitForReply==null || closed || pending.isEmpty() ||
                    !task.isValid() || !lastFocused || header==null || footer==null ||
                    viewport.adjusted || imeCrop!=0 || slots.keyboardTop()!=Integer.MAX_VALUE ||
                    (layout!=null && layout!=currentInfo)) return false;
            try {
                Object queue=getObjectField(decor,"mSyncQueue");
                if (queue==null || !(getObjectField(queue,"mQueue") instanceof java.util.List<?> list) ||
                        !(getObjectField(queue,"mOnReplyTimeout") instanceof Runnable alarm) ||
                        !(getObjectField(getObjectField(queue,"mMainExecutor"),"mHandler") instanceof Handler owner) ||
                        owner.getLooper()!=Looper.myLooper()) return false;
                boolean armed=owner.hasCallbacks(alarm);
                long until;
                synchronized (list) {
                    Object active=getObjectField(queue,"mInFlight");
                    if (active==null || list.isEmpty() ||
                            !(getObjectField(queue,"mRunnables") instanceof java.util.List<?> callbacks)) return false;
                    until=waitForReply.deadline(SystemClock.uptimeMillis(),active,list.get(0),
                            getObjectField(active,"mWCT"),callbacks,armed);
                }
                deferred=until!=0 && handler.postAtTime(timeout,until);
                return deferred;
            } catch (RuntimeException | LinkageError unsupported) {
                return false;
            }
        }

        void preview() {
            if (!queued) {
                queued=true;
                clock.postVsyncCallback(this);
            }
        }

        void revert() {
            if (translated) preview();
        }

        private boolean position(SurfaceControl.Transaction tx) {
            if (resizePress!=null && resizePress.translating() && lastFocused &&
                    !viewport.adjusted && imeCrop==0 && slots.keyboardTop()==Integer.MAX_VALUE) {
                tx.setPosition(task,m.titleX(pending.left,pending.width(),resizePress.dx),
                        m.titleY(pending.top,pending.height(),resizePress.dy));
                translated=true;
                return true;
            }
            if (!translated) return false;
            translated=false;
            tx.setPosition(task,pending.left,pending.top);
            return true;
        }

        @Override public void onVsync(Choreographer.FrameData pulse) {
            queued=false;
            if (growth!=this || closed || pending.isEmpty() || !task.isValid()) return;
            try {
                if (!position(frame)) return;
                long id=pulse.getPreferredFrameTimeline().getVsyncId();
                if (id>=0) frame.setFrameTimeline(id);
                frame.apply();
            } catch (RuntimeException | LinkageError unsupported) { fail(unsupported); }
        }

        void ready(SurfaceControl.Transaction tx) {
            if (Looper.myLooper()!=handler.getLooper() || growth!=this) return;
            try {
                if (!closed && !pending.isEmpty() && task.isValid() && lastFocused &&
                        header!=null && footer!=null && !viewport.adjusted && imeCrop==0) {
                    int w=pending.width(),h=pending.height();
                    position(tx);
                    tx.setScale(task,1,1).setCrop(task,new Rect(0,0,w,h));
                    TaskCurve.apply(tx,task,Math.round(18*m.density));
                    header.followResize(footer,new GripProjection(),tx,w,1,h,1,true);
                }
            } catch (RuntimeException | LinkageError unsupported) {
                ShellEntry.report(unsupported);
            } finally {
                // Leave the queue's lock and let Shell submit before layout.
                handler.post(this);
            }
        }

        @Override public void run() {
            if (growth!=this) return;
            HostProfile.GrowthWait wait=waitForReply;
            cancelGrowth();
            if (closed || pending.isEmpty()) return;
            if (layout==null || layout!=currentInfo) {
                // Reply before task info: don't leave the ordinary layout
                // recovery waiting for the queue's entire timeout.
                if (deferred && wait!=null)
                    handler.postAtTime(timeout,wait.layoutDeadline(SystemClock.uptimeMillis()));
                return;
            }
            try {
                if (!update(layout)) detach.run();
            } catch (Throwable failure) { fail(failure); }
        }
    }

    // Releasing an in-flight projection here would paint the old buffer
    // at native size while Shell is still waiting for the new draw.
    private void layoutTimeout() {
        if (growth!=null && growth.deferTimeout()) return;
        if (growth!=null && growth.layout!=null && growth.layout==currentInfo) growth.run();
        else recover();
    }

    private void cancelGrowth() {
        if (growth!=null) {
            handler.removeCallbacks(growth);
            if (growth.deferred) handler.removeCallbacks(timeout);
            growth.waitForReply=null;
            if (growth.queued) clock.removeVsyncCallback(growth);
        }
        growth=null;
    }

    private boolean queueGrowth(Object wct) {
        if (!ShellEntry.phone() || !acceptResizePress || !transformed || drawn!=Motion.Mode.NORMAL ||
                veil.visible() || m.fit.active() || m.lift.factor!=1 || m.animating() ||
                launchFrame!=null || entry.active() || !ValueAnimator.areAnimatorsEnabled() ||
                !HostProfile.cornerGrowth(bounds.left,bounds.top,bounds.width(),bounds.height(),
                        pending.left,pending.top,pending.width(),pending.height(),m.scaleX(),m.scale)) return false;
        boolean sent=false;
        try {
            Object queue=getObjectField(decor,"mSyncQueue");
            if (queue==null || !queue.getClass().getName().equals("com.android.wm.shell.common.SyncTransactionQueue") ||
                    !(getObjectField(getObjectField(queue,"mMainExecutor"),"mHandler") instanceof Handler owner) ||
                    owner.getLooper()!=handler.getLooper() || owner.getLooper()!=Looper.myLooper() ||
                    !(getObjectField(queue,"mQueue") instanceof java.util.List<?> list)) return false;
            Class<?> type=findClass(queue.getClass().getName()+"$TransactionRunnable",queue.getClass().getClassLoader());
            findMethodExact(type,"runWithTransaction",SurfaceControl.Transaction.class);
            findMethodExact(queue.getClass(),"queue",wct.getClass());
            findMethodExact(queue.getClass(),"runInSync",type);
            PhoneGrowth next=new PhoneGrowth();
            Object cb=java.lang.reflect.Proxy.newProxyInstance(type.getClassLoader(),new Class<?>[]{type},
                    (proxy,method,args)->{
                        switch (method.getName()) {
                            case "equals": return args[0]==proxy;
                            case "hashCode": return System.identityHashCode(proxy);
                            case "toString": return "PadFlow.Resize";
                            case "runWithTransaction":
                                if (args[0] instanceof SurfaceControl.Transaction tx) next.ready(tx);
                        }
                        return null;
                    });
            synchronized (list) {
                if (!list.isEmpty() || getObjectField(queue,"mInFlight")!=null) return false;
                growth=next;
                // Never retry an ambiguous submission. Existing bounds timeout
                // recovers a lost layout or reply.
                sent=true;
                callMethod(queue,"queue",wct);
                callMethod(queue,"runInSync",cb);
                next.waitForReply=new HostProfile.GrowthWait(wct,cb,SystemClock.uptimeMillis());
            }
        } catch (RuntimeException | LinkageError unsupported) {
            cancelGrowth();
            ShellEntry.report(unsupported);
        }
        return sent;
    }

    private void finish(Motion.Action action) {
        finish(action,false);
    }

    private void finish(Motion.Action action,boolean upward) {
        finish(action,upward,null);
    }

    private void finish(Motion.Action action,boolean upward,Object batch) {
        // batch is the WM transaction, not the slide owner.
        SideLanding.Plan linked=slide==null ? null : slide.linked;
        Object partner=slide==null ? null : slide.partner;
        slide=null;
        commit=false;
        if (locked()) { recover(); return; }
        if (action==Motion.Action.MINIMIZE || action==Motion.Action.CLOSE) {
            // Do not expand the task for a frame just before hiding it.
            // The original compact reservation survives a rejection/timeout.
            if (action==Motion.Action.MINIMIZE && !m.canMinimize(lastFocused,
                    getBooleanField(currentInfo,"isVisible"),token.equals(getObjectField(currentInfo,"token")))) {
                recover(); return;
            }
            try {
                WindowExit route=exitRoute(action);
                if (route==WindowExit.CANCEL) { recover(); return; }
                stop();
                if (action==Motion.Action.CLOSE) {
                    if (upward && offsetX==0 && offsetY==0 && !viewport.adjusted && imeCrop==0 &&
                            ValueAnimator.areAnimatorsEnabled() && !(boolean)callMethod(currentInfo,"hasParentTask"))
                        lead=closeAnimation.offer(handler,currentInfo,token,bounds,m);
                    if (lead!=null) {
                        paint(true);
                        closeAnimation.startLead(lead,decor,task);
                    }
                    else resetTask();
                }
                pending.set(bounds);
                handler.postDelayed(timeout,750);
                exit(route,action);
            } catch (Throwable unavailable) {
                ShellEntry.report(unavailable);
                recover();
            }
            return;
        }
        if (action==Motion.Action.COMMIT) {
            if (m.localDrop()) {
                // No setBounds or draw acknowledgement for a display-only
                // change. Rebuild the caption and both hit regions once.
                boolean show=captionAfterDrop && lastFocused;
                if (ShellEntry.phone() && offsetX==0 && offsetY==0 && !viewport.adjusted &&
                        imeCrop==0 && slots.keyboardTop()==Integer.MAX_VALUE && m.placeLocal()) {
                    placedGroup=phoneGroup();
                    drawn=null;
                }
                recover();
                if (show && !closed) captionClick();
                return;
            }
            Object wct=batch!=null ? batch : newInstance(findClass("android.window.WindowContainerTransaction",null));
            int l=Math.round(m.x), t=Math.round(m.y);
            if (m.keepBuffer()) pending.set(l,t,l+bounds.width(),t+bounds.height());
            else pending.set(l,t,l+Math.round(m.w*m.scaleX()),t+Math.round(m.h*m.scale));
            if (bounds.equals(pending)) {
                // No bounds change means there will be no acknowledgement.
                boolean show=captionAfterDrop && lastFocused;
                recover();
                if (show && !closed) captionClick();
                return;
            }
            // A focus tap, opening a menu or cancelling a drag must not
            // forget the original pair. Invalidate on an actual bounds edit.
            liveRotation.reset();
            sidebarSent=-1;
            boolean sidebar=linked!=null && releasePicker!=null;
            if (batch!=null && (!lastFocused || sidebar) && !m.fit.active() &&
                    bounds.width()==pending.width() && bounds.height()==pending.height()) {
                slideFrom.set(bounds);
                slideTo.set(pending);
                sentPlan=linked;
                long submitted=SystemClock.elapsedRealtime();
                if (sidebar) {
                    sidebarSent=submitted;
                    sidebarPartner=partner;
                }
                slideSent=lastFocused ? -1 : submitted;
            } else slideSent=-1;
            callMethod(wct,"setBounds",token,pending);
            handler.postDelayed(timeout,750);
            boolean resize=(pending.width()!=bounds.width() || pending.height()!=bounds.height()) &&
                    offsetX==0 && offsetY==0 && !viewport.adjusted && imeCrop==0 &&
                    !(boolean)callMethod(currentInfo,"hasParentTask");
            acceptResizePress=resize && lastFocused && source==null && m.mode==Motion.Mode.NORMAL &&
                    slots.keyboardTop()==Integer.MAX_VALUE;
            if (batch!=null) return;
            if (resize && queueGrowth(wct)) return;
            boolean watch=HostProfile.watchResizeDraw(android.os.Build.VERSION.SDK_INT,resize);
            try (SurfaceControl.Transaction draw=watch ? veil.watch(handler,this::request) : null) {
                if (draw!=null) {
                    try { callMethod(wct,"setBoundsChangeTransaction",token,draw); }
                    catch (RuntimeException | LinkageError unsupported) { veil.interruptDraw(); }
                }
                callMethod(organizer,"applyTransaction",wct);
            }
        } else if (action==Motion.Action.FULL) {
            boolean handoff=offsetX==0 && offsetY==0 && lastFocused &&
                    getBooleanField(currentInfo,"isVisible") && !(boolean)callMethod(currentInfo,"hasParentTask") &&
                    exitAnimation.offer(handler,currentInfo,token,m);
            if (handoff && lastZone==CornerDrop.FULL && ((source==footer && grip==Motion.Grip.BAR)
                    || (source==header && grip==Motion.Grip.MOVE)))
                exitAnimation.retire(pullTarget,decor);
            // stop() removes the cover. Don't flash the grips again during
            // the gap before Shell takes the freeform leash. Recovery or a
            // new layout paints normally; no sticky flag crosses the exit.
            boolean retireGrips=handoff && veil.occluded();
            stop();
            if (handoff) paint(true,null,retireGrips);
            else resetTask();
            pending.set(bounds);
            handler.postDelayed(timeout,750);
            if (ShellEntry.phone()) {
                Object starter=getObjectField(getObjectField(decor,"mTaskOperations"),"mTransitionStarter");
                if (starter==null || liveVisibleTask()==null ||
                        (boolean)callMethod(currentInfo,"hasParentTask")) { recover(); return; }
                Object wct=newInstance(findClass("android.window.WindowContainerTransaction",null));
                callMethod(wct,"setWindowingMode",token,1);
                callMethod(wct,"setBounds",token,new Rect());
                // A15 applies mode changes before hierarchy ops. Once in
                // fullscreen Task.setAlwaysOnTop(false) exits early even
                // when the raw flag is still set. Release while freeform.
                lowerForExit();
                callMethod(starter,"startWindowingModeTransition",1,wct);
                return;
            }
            // Use the same transition and lock-task checks as Shell's caption buttons.
            Class<?> type=findClass("com.android.wm.shell.shared.desktopmode.DesktopModeTransitionSource",
                    decor.getClass().getClassLoader());
            lowerForExit();
            callMethod(getObjectField(decor,"mDesktopTasksController"),"moveToFullscreen",
                    currentInfo.taskId,getStaticObjectField(type,"TASK_DRAG"),null);
        }
    }

    private void recycle() {
        if (miniFrames>0) {
            if (miniReports<8) {
                miniReports++;
                android.util.Log.d("PadFlowLift","mini frames="+miniFrames);
            }
            miniFrames=0;
        }
        grabbed=settledGrab=null;
        if (heldLifts!=0 || promptLifts!=0) {
            if (liftReports++<12) android.util.Log.d("PadFlowPlace",
                    "pair lift joined="+joinedLifts+" held="+heldLifts+" prompt="+promptLifts);
            heldLifts=joinedLifts=promptLifts=0;
        }
        titleStart.clear();
        clearBar();
        titleDrop.clear();
        if (pullTarget.active()) pullTarget.release();
        if (latch.armed()) motionQueue.removeCallbacks(publishMove);
        latch.reset();
        samples.reset();
        directTouch=false;
        borrowedDrag=null;
        miniGrab.clear();
        velocity.clear(); tracking=false; source=null; lastZone=-1;
        if (header!=null) {
            header.pressTitle(false);
            header.hint(-1);
        }
        if (footer!=null) {
            footer.pressCorner(null);
            footer.hint(-1);
        }
    }

    private void cancelCover() {
        dropFooter();
        if (coverWait!=null) {
            coverWait.ticket.cancelWait(coverWait);
            coverWait=null;
        }
        if (coverQueued) {
            handler.removeCallbacks(restoreCover);
            if (header!=null) header.releaseMiniPress();
        }
        coverQueued=false;
        coverPress=CornerTicket.Press.NONE;
    }

    private void cancelTapCallbacks() {
        if (borrowedTap!=null) {
            borrowedTap.detach();
            borrowedTap=null;
            handler.removeCallbacks(expireTapWait);
        }
        cancelCover();
        if (header!=null) header.releaseMiniPress();
        if (arrivalQueued) handler.removeCallbacks(maximizeArrival);
        arrivalQueued=false;
        handler.removeCallbacks(restoreMini);
    }

    private void cancelTap() {
        cancelTapCallbacks();
        miniTap.clear();
    }

    private void stop() {
        veil.cancel();
        cancelRotation();
        cancelCorner();
        stopGesture();
    }

    private void stopGesture() {
        cancelGrowth();
        discardArrival();
        previewEvent("stop");
        clearFirstStep();
        clearPreview();
        releaseSidebar();
        slide=null;
        clearLayoutPress();
        if (veilAlarm!=0) handler.removeCallbacks(resumeVeil);
        veilAlarm=0;
        endBarPose();
        captionAfterDrop=false;
        hideCaption();
        viewport.clearGrab();
        if (entry.active()) {
            handler.removeCallbacks(entryTimeout);
            entry.reset();
            m.hide();
        }
        cancelTap();
        handler.removeCallbacks(timeout);
        if (scheduled) clock.removeVsyncCallback(this);
        scheduled=false; commit=false;
        if (lead!=null) {
            closeAnimation.stopLead(lead);
            if (lead.remaining()<CloseTrack.MS) leadAlpha=transformed=true;
            lead=null;
        }
        pending.setEmpty();
        recycle();
    }

    private void recover() {
        if (closed || header==null) return;
        if (exiting) {
            exiting=false;
            handler.post(raiseVisible);
        }
        exitAnimation.cancel(currentInfo.taskId);
        closeAnimation.cancel(currentInfo.taskId);
        try {
            stop(); m.cancel();
            if (getBooleanField(currentInfo,"isVisible")) slots.show(m,lastFocused);
            paint(true);
        }
        catch (Throwable e) { fail(e); }
    }

    private void fail(Throwable e) {
        ShellEntry.report(e);
        detach.run();
    }

    private void restoreLeadAlpha(SurfaceControl.Transaction tx) {
        if (!leadAlpha) return;
        tx.setAlpha(task,1);
        leadAlpha=false;
    }

    private void resetTask() {
        launchFrame=null;
        tabClipped=false;
        if ((transformed || lastRadius>=0 || leadAlpha) && task.isValid()) {
            try (SurfaceControl.Transaction t=new SurfaceControl.Transaction()) {
                restoreLeadAlpha(t);
                if (transformed) t.setScale(task,1,1).setPosition(task,bounds.left+offsetX,bounds.top+offsetY);
                if (imeCrop!=0) {
                    localCrop.set(0,0,bounds.width(),bounds.height());
                    t.setCrop(task,localCrop);
                    imeCrop=0;
                }
                TaskCurve.apply(t,task,0);
                t.apply();
            }
        }
        lastRadius=-1;
        transformed=false;
    }

    private void releaseGrips() {
        restorePhoneButtons();
        dropFooter();
        discardReserve();
        clearStandby();
        veil.release();
        if (bubbleHit.clear()) bubbleEdge.changed(bubbleHit);
        if (header!=null) header.release();
        if (footer!=null) footer.release();
        header=null; footer=null; drawn=null;
    }

    // ShellTaskOrganizer also sends onTaskVanished when only the task
    // listener changes. Never restore the old freeform offset over a full
    // screen relaunch on the same leash.
    private void releaseTransform(RunningTaskInfo next) {
        // Even an untouched normal window can retain Shell's launch crop
        // after an aborted TO_FRONT. transformed only tracks our own motion.
        if (!task.isValid()) return;
        if (next==null || (boolean)callMethod(next,"isFreeform")) {
            resetTask();
            return;
        }
        if (leadAlpha) {
            try (SurfaceControl.Transaction tx=new SurfaceControl.Transaction()) {
                restoreLeadAlpha(tx);
                tx.apply();
            }
        }
        if (token==null || currentInfo==null || next.taskId!=currentInfo.taskId ||
                !token.equals(getObjectField(next,"token")) ||
                getIntField(next,"userId")!=getIntField(currentInfo,"userId") ||
                getIntField(next,"displayId")!=0 || (int)callMethod(next,"getWindowingMode")!=1 ||
                (boolean)callMethod(next,"hasParentTask") ||
                (int)callMethod(next,"getActivityType")!=1) return;
        Configuration cfg=(Configuration)getObjectField(next,"configuration");
        Rect full=(Rect)callMethod(getObjectField(cfg,"windowConfiguration"),"getBounds");
        Point pos=(Point)getObjectField(next,"positionInParent");
        if (full.isEmpty() || full.left!=0 || full.top!=0 || (pos!=null && (pos.x!=0 || pos.y!=0))) return;
        // Do not publish full bounds between onTaskVanished and the
        // animator's first crop. Keep the original mini transform until
        // Shell owns both changes in one start transaction.
        if (exitAnimation.joinMini(handler,organizer,task,next,token,full)) {
            transformed=false;
            return;
        }
        long age=SystemClock.elapsedRealtime()-switchAt;
        // A restored normal window has unit scale but still has its
        // freeform offset. Resetting that offset early flashes at (0,0).
        if (switchAt>=0 && age>=0 && age<=500 &&
                full.width()==Math.round(m.displayWidth) && full.height()==Math.round(m.displayHeight) &&
                exitAnimation.joinSwitch(handler,organizer,task,next,token,full)) {
            CornerRelay.phase(7);
            transformed=false;
            return;
        }
        try (SurfaceControl.Transaction tx=new SurfaceControl.Transaction()) {
            TaskCurve.apply(tx,task,0);
            tx.setScale(task,1,1).setPosition(task,0,0).setCrop(task,full).apply();
        }
        transformed=false;
    }

    void close(RunningTaskInfo next) {
        if (closed) return;
        if (cover.active() && task.isValid() && next!=null && getBooleanField(next,"isVisible") &&
                !(boolean)callMethod(next,"isFreeform")) {
            try (SurfaceControl.Transaction show=new SurfaceControl.Transaction()) {
                show.setVisibility(task,true).apply();
            } catch (RuntimeException failure) { ShellEntry.report(failure); }
        }
        closed=true;
        handler.removeCallbacks(deferredMiniHide);
        handler.removeCallbacks(keepMiniAbove);
        handler.removeCallbacks(restoreAfterSwitch);
        handler.removeCallbacks(verifySwitch);
        lowerForExit();
        stopDriver();
        layers.schedule();
        handler.removeCallbacks(revealBarGrips);
        barTransition=null;
        barDrop=null;
        m.hide();
        stop();
        try { releaseTransform(next); } catch (Throwable failure) { ShellEntry.report(failure); }
        releaseGrips();
        frame.close(); // task belongs to Shell; never release it
    }
}
