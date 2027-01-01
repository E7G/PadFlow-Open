package dev.e7g.padflow;

import android.graphics.*;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.SurfaceControl;
import android.view.View;
import android.widget.EdgeEffect;
import android.widget.FrameLayout;
import java.util.function.BooleanSupplier;
import de.robv.android.xposed.XC_MethodHook;
import static de.robv.android.xposed.XposedHelpers.*;

/** Optional continuation of Quickstep's own single-app swipe. Never consumes an
 * input event, replaces an end target, or starts a task from a package name. */
final class SwipeEntry {
    private static final String Q="com.android.quickstep.";
    private final Handler main=new Handler(Looper.getMainLooper());
    private final SwipeLift lift=new SwipeLift();
    private final SwipeLift.Approach approach=new SwipeLift.Approach();
    private final SwipeLift.Preview preview=new SwipeLift.Preview();
    private final Runnable checkPreview=this::checkPreview;
    private long nextTry;
    private static final boolean QUICK_GUIDE=android.os.Build.VERSION.SDK_INT==37 &&
            "clover".equals(android.os.Build.DEVICE);
    private long remote;
    private int retries,rejections;
    private final Runnable retry=this::retryAttach;
    final LiveCard heldCard=new LiveCard();
    private boolean captureSettled;
    private final LiftSnapshot snapshot=new LiftSnapshot((owner,start)->captureSettled && captureOwner(owner,start),
            this::revealCard,this::retireCard);
    private int captureRequested,captureCompleted;

    private boolean captureOwner(Object controller,boolean start) {
        if (captureRequested==0 || captureCompleted==0 || controller==null ||
                controller!=serialController || releaseGeneration!=RemoteDock.generation() ||
                !finishing || handler==null || !sameRelease() ||
                topId(gesture)!=task ||
                getObjectField(handler,"mRecentsAnimationController")!=controller ||
                android.animation.ValueAnimator.getDurationScale()!=1) return false;
        boolean split=getBooleanField(handler,"mIsSwipeForSplit");
        if (!LiftBarrier.Transfer.single(task,(int[])callMethod(gesture,"getRunningTaskIds",split),split))
            return false;
        if (!start) return true;
        Object state=getObjectField(handler,"mStateCallback");
        return LiftBarrier.Transfer.waiting((boolean)callMethod(state,"hasStates",captureRequested),
                (boolean)callMethod(state,"hasStates",captureCompleted),split);
    }

    private static final String DISPATCH="dev.e7g.padflow.serialDispatch";

    private boolean coldOwner(boolean start) {
        return QUICK_GUIDE && rotation==1 && startup.serial(true) && drawHook &&
                lift.returnedLane(task,rotation,greenReach) &&
                !lift.handingOff() && !attempted && !awaitingSettle && preparation==null &&
                handler!=null && chip!=null && chip.snapshot==null && cutGrid==overview &&
                !gridLost && captureOwner(serialController,start) &&
                getObjectField(overview,"mRecentsAnimationController")==serialController;
    }

    // Only the original single-task capture. Do not change launcher state,
    // prepare the card or invoke a shortcut until the host has returned.
    private void rememberDispatch(XC_MethodHook.MethodHookParam p) {
        if (!waitingForEnd || endWake) return;
        if (android.os.Trace.isEnabled()) android.os.Trace.setCounter("PadFlow.serialJoin",1);
        if (!coldOwner(true)) return;
        if (android.os.Trace.isEnabled()) android.os.Trace.setCounter("PadFlow.serialJoin",2);
        if (!(getObjectField(handler,"mTaskSnapshotCache") instanceof java.util.HashMap<?,?> cache)
                || cache.size()!=1) return;
        Object entry=cache.get(task);
        if (entry==null || callMethod(entry,"getThumbnail")==null) return;
        p.setObjectExtra(DISPATCH,new LiftBarrier.Dispatch(task,releaseGeneration,
                SystemClock.uptimeMillis(),serialController,card,entry));
        ShellEntry.liftPhase(81);
    }

    private void returnedDispatch(XC_MethodHook.MethodHookParam p) {
        if (!(p.getObjectExtra(DISPATCH) instanceof LiftBarrier.Dispatch ticket)) return;
        p.setObjectExtra(DISPATCH,null);
        if (p.hasThrowable() || handler==null || getObjectField(p.thisObject,"f$0")!=handler) return;
        if (android.os.Trace.isEnabled()) android.os.Trace.setCounter("PadFlow.serialJoin",3);
        if (!coldOwner(false)) return;
        Object state=getObjectField(handler,"mStateCallback");
        Object entry=ticket.take(task,releaseGeneration,SystemClock.uptimeMillis(),
                serialController,card,endWake && !waitingForEnd,
                (boolean)callMethod(state,"hasStates",captureCompleted));
        if (android.os.Trace.isEnabled()) android.os.Trace.setCounter("PadFlow.serialJoin",
                (entry!=null ? 8 : 4) + (endWake ? 1 : 0) + (waitingForEnd ? 2 : 0));
        if (entry==null || !chip.swipeReady(task) || !main.hasCallbacks(check)) return;
        // onGestureAnimationEnd has completed inside this exact Runnable.
        // Keep the queued check as fallback. A taken lift rejects a second
        // submission. Never attach the entry to the message or a View.
        ShellEntry.liftPhase(82);
        snapshot.onReturn(entry,task,chip,serialController,check);
    }

    // The host posts this on main after its own UI_HELPER_EXECUTOR job
    // and may clear the cache in the original method. Do not suppress it.
    private void observeCapture(Class<?> swipe) {
        int request=getStaticIntField(swipe,"STATE_CAPTURE_SCREENSHOT");
        int completed=getStaticIntField(swipe,"STATE_SCREENSHOT_CAPTURED");
        // Observe the posted Runnable, not its inlinable private callee.
        Class<?> dispatch=findClass(swipe.getName()+"$$ExternalSyntheticLambda63",swipe.getClassLoader());
        if (findField(dispatch,"f$0").getType()!=swipe) return;
        findAndHookMethod(dispatch,"run",new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (Looper.myLooper()!=main.getLooper() || handler==null ||
                        (!captureSettled && !waitingForEnd)) return;
                try {
                    if (getObjectField(p.thisObject,"f$0")!=handler) return;
                    if (!captureSettled) { rememberDispatch(p); return; }
                    ShellEntry.liftPhase(46);
                    snapshot.captured(getObjectField(handler,"mTaskSnapshotCache"));
                } catch (Throwable unsupported) { /* keep the host path */ }
            }
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (Looper.myLooper()!=main.getLooper() || !startup.serial(QUICK_GUIDE)) return;
                try { returnedDispatch(p); }
                catch (RuntimeException | LinkageError unsupported) { /* keep the queued check */ }
            }
        });
        captureRequested=request;
        captureCompleted=completed;
    }

    private View landingRoot;
    private final java.util.ArrayList<OverviewEntry.Chip> buttons=new java.util.ArrayList<>();

    // Join only chips that actually update in this launcher. No grid walk
    // and no changes to Quickstep's own TaskViews or their launch policy.
    boolean hideButton(OverviewEntry.Chip item) {
        if (landingRoot==null) return false;
        if (!item.gate.hidden()) {
            if (item.gate.hideButton(landingRoot,item.getRootView(),
                    item.isAttachedToWindow(),item.drag.moving())) buttons.add(item);
            return false; // let display() apply the first invisible state
        }
        return true;
    }

    void forgetButton(OverviewEntry.Chip item) {
        if (!item.gate.hidden()) return;
        item.gate.restoreButton();
        buttons.remove(item);
    }

    private void restoreButtons() {
        if (landingRoot==null) return;
        landingRoot=null;
        while (!buttons.isEmpty()) {
            OverviewEntry.Chip item=buttons.remove(buttons.size()-1);
            item.gate.restoreButton();
            try { if (item.isAttachedToWindow()) item.display(); }
            catch (RuntimeException failure) { ShellEntry.report(failure); }
        }
    }
    private final RectF mapped=new RectF();
    private final Matrix save=new Matrix();
    private final LiveClip mask=new LiveClip();
    private final LiftOverlay hint=new LiftOverlay(this::onHeldDraw);
    private final Runnable idle=this::clear, check=this::check, redraw=this::redraw;
    private Object consumer,handler,gesture,simulator,recentsTarget;
    private Object tile,writing;
    private boolean keptLayer;
    private int cropWidth;
    private Matrix tileMatrix;
    private Rect tileCrop;
    private View overview,root;
    private FrameLayout card;
    private OverviewEntry.Chip chip;
    private Matrix matrix,modified;
    private Rect crop;
    private StackReceipt stack,stackReturn;
    private final RectF compactBox=new RectF();
    private Object compactTarget;
    private CancelReturn cancelTail;

    // Keep no MotionEvent, screenshot or second animator. Only the original
    // simulator can ease this task, and only on its own transaction writes.
    private final class CancelReturn implements Runnable {
        final Object source=simulator,target=compactTarget,owner=handler;
        final Object controller=getObjectField(owner,"mRecentsAnimationController");
        final View host=root;
        final int orientation=rotation,id=task;
        final Matrix transform=matrix,backup=new Matrix();
        final Rect clip=crop;
        final LiveClip narrow=new LiveClip();
        final SwipeLift.CancelPose pose=new SwipeLift.CancelPose(SystemClock.uptimeMillis(),
                compactBox.left,compactBox.top,compactBox.width(),compactBox.height());
        final int radius=Math.round(12*host.getResources().getDisplayMetrics().density);
        boolean active;
        int bufferWidth;

        void before(Object app) {
            if (active) return;
            if (app!=target || !host.isAttachedToWindow() || host.getDisplay()==null ||
                    host.getDisplay().getRotation()!=orientation || clip.isEmpty() ||
                    !transform.isAffine() || controller!=getObjectField(owner,"mRecentsAnimationController") ||
                    getIntField(app,"taskId")!=id ||
                    !(getObjectField(app,"leash") instanceof SurfaceControl leash) || !leash.isValid() ||
                    getObjectField(source,"mMatrix")!=transform || getObjectField(source,"mTmpCropRect")!=clip) {
                run(); return;
            }
            mapped.set(clip);
            if (!transform.mapRect(mapped) || !pose.sample(
                    android.view.animation.AnimationUtils.currentAnimationTimeMillis(),
                    mapped.left,mapped.top,mapped.width(),mapped.height())) { run(); return; }
            backup.set(transform);
            bufferWidth=clip.width();
            active=true;
            narrow.apply(clip,transform,mapped,pose.crop,1);
            transform.postScale(pose.scale,pose.scale,mapped.left,mapped.top);
            transform.postTranslate(pose.dx,pose.dy);
        }

        float corner(float original) {
            float factor=pose.scale*mapped.width()/bufferWidth;
            if (!(factor>.001f && Float.isFinite(factor+original))) return original;
            float r=Math.min(clip.width()*.25f,radius/factor);
            return original+(r-original)*(1-pose.phase);
        }

        void restorePose() {
            if (!active) return;
            active=false;
            narrow.restore();
            transform.set(backup);
        }

        @Override public void run() {
            if (cancelTail!=this) return;
            restorePose();
            main.removeCallbacks(this);
            cancelTail=null;
        }
    }

    private void prepareReturn(MotionEvent event) {
        if (!QUICK_GUIDE || compactTarget==null || finishing || !valid() ||
                event.getPointerCount()!=1 || event.getDownTime()!=down ||
                !lift.stackedPreview(rotation) || compactBox.isEmpty() ||
                android.animation.ValueAnimator.getDurationScale()!=1 ||
                getObjectField(consumer,"mInteractionHandler")!=handler ||
                endTarget(gesture)!=null) return;
        CancelReturn tail=new CancelReturn();
        if (tail.controller!=null && tail.controller==getObjectField(overview,"mRecentsAnimationController") &&
                main.postDelayed(tail,SwipeLift.CancelPose.MS+40)) cancelTail=tail;
    }

    // Restore the borrowed rank with the first expanded pose, not while
    // the last compact grip is still wholly behind the stationary window.
    private final class StackReceipt extends android.os.ResultReceiver implements Runnable {
        final int id=task,layer;
        final Object source=simulator;
        final android.content.Context context=root.getContext().getApplicationContext();
        final long opened=SystemClock.uptimeMillis();
        int rank;
        int landedSide=-1;
        int columnSide=-1;
        boolean column;
        StackReceipt(int layer) { super(main); this.layer=layer; }
        @Override protected void onReceiveResult(int code,android.os.Bundle ignored) {
            if (stack==this && (code==CornerRelay.MINI_COLUMN ||
                    code==CornerRelay.MINI_LEFT || code==CornerRelay.MINI_RIGHT)) {
                column=true;
                columnSide=code==CornerRelay.MINI_LEFT ? 0 : code==CornerRelay.MINI_RIGHT ? 1 : -1;
            }
            if (rank==0 && (stack==this || stackReturn==this) && code>=5 && code<=24) rank=code;
        }
        @Override public void run() {
            if (stackReturn==this) stackReturn=null;
            else if (stack==this) stack=null;
            else return;
            main.removeCallbacks(this);
            CornerRelay.preview(context,id,layer,null,landedSide,false);
        }
        void restoreFrame(XC_MethodHook.MethodHookParam p) {
            if (p.thisObject!=source || p.hasThrowable()) return;
            try {
                if (getIntField(p.args[1],"taskId")!=id) return;
                SurfaceControl live=(SurfaceControl)getObjectField(p.args[1],"leash");
                if (!live.isValid() || (int)callMethod(live,"getLayerId")!=layer) return;
                // Respect any explicit layer order from the host.
                if (rank>0 && SystemClock.uptimeMillis()-opened<1200 &&
                        getObjectField(source,"mDrawsBelowRecents")==null &&
                        getObjectField(source,"mDrawAboveOtherApps")==null &&
                        getObjectField(p.args[0],"mSurface")==live) {
                    callMethod(p.args[0],"setLayer",rank);
                }
            } catch (RuntimeException | LinkageError unavailable) { /* Shell fallback */ }
            // Keep the Shell fallback until the frame has had a chance
            // to submit. A new gesture flushes the old receipt first.
            if (stack==this) awaitReturn();
            if (stackReturn==this) rank=-1;
        }
    }

    private void awaitReturn() {
        if (stackReturn!=null) stackReturn.run();
        stackReturn=stack;
        stack=null;
        int timeout=cancelTail!=null ? SwipeLift.CancelPose.MS+40 : 96;
        if (stackReturn!=null && !main.postDelayed(stackReturn,timeout)) stackReturn.run();
    }

    private void endStack() {
        if (stack!=null) stack.run();
    }

    private void stackFrame(XC_MethodHook.MethodHookParam p) {
        if (!lift.stackedPreview(rotation)) {
            if (stack!=null && lift.corner<0 && !lift.compactRetreat()) stack.restoreFrame(p);
            return;
        }
        if (stack!=null) return;
        try {
            SurfaceControl live=(SurfaceControl)getObjectField(p.args[1],"leash");
            int id=(int)callMethod(live,"getLayerId");
            if (id<=0 || !valid()) return;
            if (stackReturn!=null) stackReturn.run();
            stack=new StackReceipt(id);
            CornerRelay.preview(stack.context,task,id,stack,-1,false);
        } catch (RuntimeException | LinkageError unavailable) { /* keep original order */ }
    }

    private int task=-1,rotation;
    private boolean finishing,dirty,posted,shown,wasFollowing,paused;
    private long down,bindTime;
    private LiftBarrier preparation;
    private final LiftBarrier.Startup startup=new LiftBarrier.Startup();
    private long releaseGeneration,submittedAt=-1;
    private boolean waitingForEnd,endWake;
    private Object serialController;
    private final BooleanSupplier aligned=snapshot::aligned, interactive=()->chip.swipeReady(task);
    // Per launcher observer, learned only from successful handoffs.
    private long lastCoverMs=-1;
    private Object preparingController;
    private boolean attempted;
    private boolean overlapQueued,awaitingSettle,greenReach,confirmedLeft;
    private boolean soloHold,heldCover,confirmedHeldRight;
    private long coverGeneration;
    private final Runnable overlap=this::overlap;
    private float lastX,lastY;
    private final MotionEvent.PointerCoords point=new MotionEvent.PointerCoords();
    private boolean signalled;
    private long queuedStill=-1;
    private long checkedDue=-1;
    private final Runnable checkStill=this::checkStill;

    private long guidePosted=-1;
    private final Runnable showGuide=this::showGuide;

    private void trackGuide() {
        long due=lift.guideDue(hint.guideRotation());
        if (due<0 || (guidePosted>=0 && due>=guidePosted)) return;
        if (guidePosted>=0) main.removeCallbacks(showGuide);
        guidePosted=main.postAtTime(showGuide,due) ? due : -1;
    }

    private void showGuide() {
        guidePosted=-1;
        if (handler==null || consumer==null || finishing || !shown) return;
        int lane=hint.guideRotation();
        long now=SystemClock.uptimeMillis(),due=lift.guideDue(lane);
        if (due<0) return;
        if (now<due) { trackGuide(); return; }
        float travel=lift.straightGuide(lane);
        try {
            if (valid() && getObjectField(consumer,"mInteractionHandler")==handler &&
                    getObjectField(handler,"mGestureState")==gesture &&
                    endTarget(gesture)==null &&
                    !atomicEvent(gesture) &&
                    topId(gesture)==task &&
                    !splitSelection(overview) &&
                    !OverviewEntry.isModal(overview) && runningCard(overview)==card &&
                    OverviewEntry.sameTask(card,task) && lift.revealGuide(now,lane))
                hint.revealGuide(lastX,lastY,lift,now,due,travel);
        } catch (Throwable unsupported) { /* optional cue only */ }
    }

    private void trackStill() {
        trackStill(QUICK_GUIDE ? lift.stillCheck(rotation) : lift.pauseDue());
    }

    private void trackStill(long due) {
        if (due<0) {
            cancelStill();
        } else if (queuedStill<0 && checkedDue!=lift.pauseDue()) {
            // The gesture deadline may fall behind a traversal barrier.
            // Use the same Looper, order and cancellation token. Only the
            // check is asynchronous; Quickstep still owns the actual alarm.
            android.os.Message next=android.os.Message.obtain(main,checkStill);
            if (QUICK_GUIDE && lift.quickReach())
                next.setAsynchronous(true);
            if (main.sendMessageAtTime(next,due)) queuedStill=due;
            if (android.os.Trace.isEnabled())
                android.os.Trace.setCounter("PadFlow.stillWait",due-SystemClock.uptimeMillis());
        }
    }

    // Keep one pending check per quiet interval. If a prompt was not
    // eligible, retain the original deadline instead of polling on MOVE.
    // Ask the existing detector to evaluate its own idle alarm.
    // Never write the paused flags, call a listener or set an end target.
    private void checkStill() {
        queuedStill=-1;
        checkStill(SystemClock.uptimeMillis());
    }

    private void cancelStill() {
        if (queuedStill>=0) main.removeCallbacks(checkStill);
        queuedStill=-1;
    }

    // A cold traversal may already own the main thread when the earliest
    // check expires. Only take over that exact check after painting HOLD.
    // Alarm.setAlarm queues its own callback; never run it from draw.
    private void onHeldDraw() {
        if (!QUICK_GUIDE || queuedStill<0 || finishing || !shown ||
                Looper.myLooper()!=main.getLooper() || !hint.heldFor(lift.corner)) return;
        long now=SystemClock.uptimeMillis();
        if (!lift.dueOnPaint(rotation,queuedStill,now)) return;
        long ordinary=lift.pauseDue();
        if (checkedDue==ordinary) return;
        try {
            if (android.os.Trace.isEnabled())
                android.os.Trace.setCounter("PadFlow.stillPaint",now-queuedStill);
            checkStill(now);
            // On a failed detector/owner check the original message stays
            // queued. Its normal fallback must not be suppressed by a draw.
            boolean accepted=checkedDue==ordinary;
            if (accepted) cancelStill();
            if (android.os.Trace.isEnabled())
                android.os.Trace.setCounter("PadFlow.stillPaintEnd",accepted ? 1 : 0);
        } catch (Throwable unsupported) { /* retain the queued check */ }
    }

    private void checkStill(long now) {
        if (handler==null || consumer==null || finishing || !shown) return;
        long ordinary=lift.pauseDue();
        if (android.os.Trace.isEnabled())
            android.os.Trace.setCounter("PadFlow.stillCheck",ordinary<0 ? -999 : now-ordinary);
        if (ordinary<0 || !QUICK_GUIDE) return;
        boolean prompt=ordinary>now;
        boolean lead=false;
        long fallback=ordinary;
        if (prompt) {
            long due=lift.promptDue(rotation);
            boolean held=hint.heldFor(lift.corner);
            if (due>now) {
                long check=lift.stillCheck(rotation);
                if (check>now) { trackStill(check); return; }
                fallback=due;
                android.view.Display display=root==null ? null : root.getDisplay();
                lead=display!=null && lift.canLead(rotation,now,held,display.getRefreshRate());
            }
            if ((!lead && !lift.canPrompt(rotation,now,held)) ||
                    android.animation.ValueAnimator.getDurationScale()!=1) {
                trackStill(fallback);
                return;
            }
        }
        if (!prompt) checkedDue=ordinary;
        if ((!prompt && !lift.canAskPause(now)) || !hint.drewTargets()) {
            if (android.os.Trace.isEnabled()) android.os.Trace.setCounter("PadFlow.stillGate",1);
            return;
        }
        try {
            if (android.os.Trace.isEnabled()) android.os.Trace.setCounter("PadFlow.stillGate",2);
            if (!valid() || getObjectField(consumer,"mInteractionHandler")!=handler ||
                    getObjectField(handler,"mGestureState")!=gesture ||
                    endTarget(gesture)!=null ||
                    atomicEvent(gesture) ||
                    topId(gesture)!=task ||
                    getBooleanField(handler,"mIsMotionPaused") ||
                    getBooleanField(handler,"mIsSwipeForSplit") ||
                    splitSelection(overview) ||
                    OverviewEntry.isModal(overview)) return;
            if (runningCard(overview)!=card || !OverviewEntry.sameTask(card,task)) return;
            Object detector=getObjectField(consumer,"mMotionPauseDetector");
            if (android.os.Trace.isEnabled()) android.os.Trace.setCounter("PadFlow.stillGate",3);
            if (detector==null || getBooleanField(detector,"mDisallowPause") ||
                    getBooleanField(detector,"mMakePauseHarderToTrigger") ||
                    getBooleanField(detector,"mIsTrackpadGesture") ||
                    getBooleanField(detector,"mIsPaused")) return;
            Object listener=getObjectField(detector,"mOnMotionPauseListener");
            if (listener==null || !listener.getClass().getName().equals(Q+"AbsSwipeUpHandler$2") ||
                    getObjectField(listener,"this$0")!=handler) return;
            Object alarm=getObjectField(detector,"mForcePauseTimeout");
            if (android.os.Trace.isEnabled()) android.os.Trace.setCounter("PadFlow.stillGate",4);
            if (alarm!=null && alarm.getClass().getName().equals("com.android.launcher3.Alarm") &&
                    SwipeLift.ordinaryAlarm(SystemClock.uptimeMillis(),getLongField(alarm,"mAlarmTriggerTime"),
                            (long)callMethod(alarm,"getLastSetTimeout"),(boolean)callMethod(alarm,"alarmPending"))) {
                callMethod(alarm,"setAlarm",0L);
                if (android.os.Trace.isEnabled()) android.os.Trace.setCounter("PadFlow.stillGate",5);
                if (lead && android.os.Trace.isEnabled()) {
                    long saved=lift.stillCheck(rotation)+lift.sampleLead(rotation)-now;
                    if (saved>0) android.os.Trace.setCounter("PadFlow.sampleLead",saved);
                }
                checkedDue=ordinary;
                if (prompt) lift.promptRequested(now);
            }
        } catch (Throwable unsupported) { /* keep native dwell on an unknown host */ }
        finally {
            if (prompt && checkedDue!=ordinary && lift.pauseDue()==ordinary) trackStill(fallback);
        }
    }

    private final Runnable dwell=this::signal;
    private void signal() {
        if (!shown || finishing) return;
        boolean ready=lift.ready(SystemClock.uptimeMillis());
        if (signalled==ready) return;
        signalled=ready;
        hint.point(lastX,lastY,lift,ready);
        shadePeers(gridAlpha(ready),ready);
        if (ready) {
            releaseOverscroll();
            OverviewEntry.stage(67108864,"corner ready");
            if (!lift.renewed()) root.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        }
    }

    // RecentsView translates the whole grid with the edge effect while the
    // live task is separately projected under the finger. Start only that
    // spring's normal return during the hold. The pager still owns all input,
    // its scroller, and the final page transition callback.
    private void releaseOverscroll() {
        try {
            if (!valid() || consumer==null || handler==null ||
                    getObjectField(consumer,"mInteractionHandler")!=handler ||
                    getObjectField(handler,"mGestureState")!=gesture ||
                    endTarget(gesture)!=null ||
                    atomicEvent(gesture) ||
                    splitSelection(overview) ||
                    OverviewEntry.isModal(overview) || runningCard(overview)!=card ||
                    !OverviewEntry.sameTask(card,task) || !getBooleanField(overview,"mAllowOverScroll")) return;
            if (!(getObjectField(overview,"mEdgeGlowLeft") instanceof EdgeEffect left) ||
                    !(getObjectField(overview,"mEdgeGlowRight") instanceof EdgeEffect right) ||
                    left.isFinished()==right.isFinished()) return;
            int edge=lift.takeRecoil(topId(gesture),
                    SystemClock.uptimeMillis(),left.getDistance(),right.getDistance());
            if (edge<0) return;
            releasedEdge=edge==0 ? left : right;
            releasedEdge.onRelease();
            overview.postInvalidateOnAnimation();
        } catch (Throwable unavailable) { ShellEntry.report(unavailable); }
    }

    private static boolean drawHook;
    static boolean proofAvailable() { return drawHook; }

    private boolean observeLanding() {
        return heldCover || lift.reachClock() || (greenReach && lift.settledLeft(task,rotation));
    }

    // clover normally defers two additional RT frames after the thumbnail
    // wait. Credit the last one only on the second real onFrame, after the
    // aligned card committed. Keep the original cancellation test, finish
    // runnable and surface cleanup. Never call the host finish ourselves.
    private void installDrawProof(ClassLoader loader) {
        Class<?> frame=findClass(Q+"ViewUtils$FrameHandler",loader);
        findField(frame,"mViewRoot");
        findField(frame,"mFinishCallback");
        findField(frame,"mFinished");
        findField(frame,"mSurfaceCallbackRegistered");
        findField(frame,"mDeferFrameCount");
        // Hook the posted runnable, not the private (potentially inlined)
        // onFrame. Do not install any hooks on RenderThread or Handler.
        Class<?> dispatch=findClass(frame.getName()+"$$ExternalSyntheticLambda0",loader);
        if (findField(dispatch,"f$0").getType()!=frame) return;
        findAndHookMethod(dispatch,"run",new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (Looper.myLooper()!=main.getLooper() || !snapshot.observing()) return;
                if (!finishing || !lift.waitForLanding() || !observeLanding() ||
                        serialController==null || chip==null || chip.snapshot!=snapshot) return;
                try {
                    Object owner=getObjectField(p.thisObject,"f$0");
                    if (!snapshot.committed(owner,card) || !sameRelease() ||
                            !LiftBarrier.Startup.current(releaseGeneration,RemoteDock.generation(),
                                    serialController,getObjectField(overview,"mRecentsAnimationController")) ||
                            topId(gesture)!=task ||
                            !chip.swipeReady(task) || android.animation.ValueAnimator.getDurationScale()!=1)
                        return;
                    setIntField(owner,"mDeferFrameCount",0);
                } catch (Throwable unsupported) { ShellEntry.report(unsupported); }
            }
        });
        drawHook=true;
    }

    private volatile boolean touched;

    // Link just the module classes verified during clover's first task bind.
    // No View, resource, host type or task is created on this worker.
    private void linkCards() {
        try {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
            long start=SystemClock.uptimeMillis();
            ClassLoader loader=SwipeEntry.class.getClassLoader();
            String own=SwipeEntry.class.getName();
            String prefix=own.substring(0,own.lastIndexOf('.')+1);
            for (String name:new String[]{"TaskDrag","RecentFreeform","OverviewEntry$Chip"}) {
                if (touched || SystemClock.uptimeMillis()-start>=40) return;
                Class.forName(prefix+name,true,loader);
            }
        } catch (ClassNotFoundException | RuntimeException | LinkageError ignored) {}
    }

    private OverviewGate.Query endQuery,atomicQuery,splitQuery,cardQuery;

    private Object query(Object host,OverviewGate.Query bound,String name,int path) {
        if (bound!=null && bound.supports(host)) {
            try {
                Object value=bound.read(host);
                readPath(path);
                return value;
            } catch (IllegalAccessException unavailable) { /* use normal host lookup */ }
        }
        return callMethod(host,name);
    }

    private Object endTarget(Object host) {
        return query(host,endQuery,"getEndTarget",8);
    }

    private boolean atomicEvent(Object host) {
        return (boolean)query(host,atomicQuery,"isHandlingAtomicEvent",16);
    }

    private boolean splitSelection(Object host) {
        return (boolean)query(host,splitQuery,"isSplitSelectionActive",32);
    }

    private Object runningCard(Object host) {
        return query(host,cardQuery,"getRunningTaskView",64);
    }

    private OverviewGate.SwipeAccess access;
    private int readPaths;

    // At most one receipt per path per touch, not a trace write per frame.
    private void readPath(int path) {
        if ((readPaths & path)!=0) return;
        readPaths|=path;
        if (android.os.Trace.isEnabled()) android.os.Trace.setCounter("PadFlow.swipeReads",readPaths);
    }

    private int topId(Object state) {
        if (access!=null) {
            try {
                int id=access.top(state);
                readPath(1);
                return id;
            } catch (java.lang.reflect.InvocationTargetException host) {
                // A throwing host getter has already run. Never retry it here.
                throw new IllegalStateException(host.getCause());
            } catch (ReflectiveOperationException | IllegalArgumentException unavailable) {
                access=null;
            }
        }
        return (int)callMethod(state,"getTopRunningTaskId");
    }

    private boolean currentTile(Object candidate) {
        if (access!=null) {
            try {
                boolean matches=access.owns(overview,candidate);
                readPath(4);
                return matches;
            } catch (java.lang.reflect.InvocationTargetException host) {
                throw new IllegalStateException(host.getCause());
            } catch (ReflectiveOperationException | IllegalArgumentException unavailable) {
                access=null;
            }
        }
        Object[] handles=(Object[])callMethod(overview,"getRemoteTargetHandles");
        return candidate!=null && handles!=null && handles.length==1 && handles[0]!=null &&
                callMethod(handles[0],"getTaskViewSimulator")==candidate;
    }

    void install(ClassLoader loader) {
        Class<?> swipe=findClass(Q+"AbsSwipeUpHandler",loader);
        recentsTarget=getStaticObjectField(findClass(Q+"GestureState$GestureEndTarget",loader),"RECENTS");
        if (QUICK_GUIDE) {
            Class<?> state=findClassIfExists(Q+"GestureState",loader);
            Class<?> grid=findClassIfExists(Q+"views.RecentsView",loader);
            endQuery=OverviewGate.Query.bind(state,"getEndTarget",recentsTarget.getClass());
            atomicQuery=OverviewGate.Query.bind(state,"isHandlingAtomicEvent",boolean.class);
            splitQuery=OverviewGate.Query.bind(grid,"isSplitSelectionActive",boolean.class);
            cardQuery=OverviewGate.Query.bind(grid,"getRunningTaskView",findClassIfExists(Q+"views.TaskView",loader));
            try {
                access=new OverviewGate.SwipeAccess(state,grid,
                        findClassIfExists(Q+"RemoteTargetGluer$RemoteTargetHandle",loader),
                        findClassIfExists(Q+"util.TaskViewSimulator",loader),
                        findClassIfExists("android.view.RemoteAnimationTarget",loader),SurfaceControl.class);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                access=null; // Retain the normal Xposed lookup on any other contract.
            }
            main.postDelayed(()->{
                if (touched) return;
                try { new Thread(this::linkCards,"PadFlow-cards").start(); }
                catch (RuntimeException | LinkageError ignored) {}
            },2500);
            newTask=getStaticObjectField(recentsTarget.getClass(),"NEW_TASK");
            groupedPeer=findClassIfExists(Q+"views.GroupedTaskView",loader);
            desktopPeer=findClassIfExists(Q+"views.DesktopTaskView",loader);
            try { observeCapture(swipe); }
            catch (Throwable missing) { /* keep normal screenshot switch */ }
            try { installDrawProof(loader); }
            catch (Throwable missing) { /* keep both host deferrals */ }
            try { guardSwitchCleanup(swipe,loader); }
            catch (Throwable missing) { /* leave host cleanup untouched */ }
            try { observeReady(swipe); }
            catch (RuntimeException | LinkageError missing) { /* input callbacks still work */ }
            try { observeInsets(loader); }
            catch (Throwable missing) { /* optional: keep every layout pass */ }
        }
        try { observeAbsorb(loader); }
        catch (Throwable missing) { ShellEntry.report(missing); }
        try { observeRecoil(loader); }
        catch (Throwable missing) { ShellEntry.report(missing); }
        try { alignSettle(swipe); }
        catch (Throwable missing) { ShellEntry.report(missing); }
        findAndHookMethod(Q+"GestureState",loader,"setEndTarget",Q+"GestureState$GestureEndTarget",
                boolean.class,new XC_MethodHook(){
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (p.thisObject!=gesture || !finishing || Looper.myLooper()!=main.getLooper()) return;
                boolean accepted=!p.hasThrowable() && p.args[0]==recentsTarget;
                lift.destination(accepted);
                if (!accepted) endStack();
                if (!accepted) {
                    restorePeers();
                    restoreButtons();
                    hint.end(false,lift.landingMs());
                } else if (QUICK_GUIDE && lift.canBridge(task) && landingRoot==null) {
                    try {
                        if (valid()) {
                            landingRoot=root;
                            if (greenReach && DockLaunch.isCorner(lift.corner) && stack!=null && stack.column &&
                                    stack.id==task && stack.source==simulator && stack.rank==0 &&
                                    android.animation.ValueAnimator.getDurationScale()==1 &&
                                    sameRelease() && topId(gesture)==task) {
                                CornerRelay.preview(stack.context,task,stack.layer,null,lift.corner,true);
                                if (rotation==0) {
                                    SwipeLift.Route route=lift.routeColumn(task,rotation,stack.columnSide);
                                    if (route==SwipeLift.Route.TURN) ShellEntry.liftPhase(67);
                                    if (android.os.Trace.isEnabled())
                                        android.os.Trace.setCounter("PadFlow.columnRoute",route.ordinal());
                                }
                                ShellEntry.liftPhase(41);
                            }
                            shadePeers(lift.peerAlpha(true),true);
                            chip.display();
                        }
                    } catch (RuntimeException failure) {
                        restoreButtons();
                        ShellEntry.report(failure);
                    }
                }
            }
        });
        // The pause timeout can fire with a perfectly still finger. Do not
        // wait for a second MOVE to display the two corner destinations.
        findAndHookMethod(Q+"AbsSwipeUpHandler$2",loader,"onMotionPauseDetected",new XC_MethodHook(){
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (consumer==null || handler!=null || p.hasThrowable() ||
                        Looper.myLooper()!=main.getLooper()) return;
                try {
                    Object owner=getObjectField(p.thisObject,"this$0");
                    if (owner==getObjectField(consumer,"mInteractionHandler") &&
                            getBooleanField(owner,"mHasMotionEverBeenPaused")) {
                        stopPreview();
                        paused=true;
                        if (!connect(owner,SystemClock.uptimeMillis()) && retries==0)
                            main.postDelayed(retry,24);
                    }
                } catch (Throwable e) { fail(e); }
            }
        });
        findAndHookMethod(Q+"AbsSwipeUpHandler$2",loader,"onMotionPauseChanged",boolean.class,
                new XC_MethodHook(){
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (handler==null || finishing || p.hasThrowable() ||
                        Looper.myLooper()!=main.getLooper()) return;
                try {
                    if (handler!=getObjectField(p.thisObject,"this$0")) return;
                    boolean retry=lift.pauseChanged((boolean)p.args[0],signalled && shown && consumer!=null,
                            SystemClock.uptimeMillis());
                    if (android.os.Trace.isEnabled())
                        android.os.Trace.setCounter("PadFlow.stillGrant",(boolean)p.args[0] ? 1 : 0);
                    if (retry) trackStill();
                    if (lift.corner<0) hint.point(lastX,lastY,lift,false);
                    signal();
                } catch (Throwable e) { fail(e); }
            }
        });
        findAndHookMethod(Q+"views.RecentsView",loader,"onTouchEvent",MotionEvent.class,new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (((MotionEvent)p.args[0]).getActionMasked()==MotionEvent.ACTION_DOWN)
                    interrupt((View)p.thisObject);
            }
        });
        findAndHookMethod(swipe,"onGestureCancelled",new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (Looper.myLooper()!=main.getLooper()) return;
                try {
                    if (handler==p.thisObject || (handler==null && consumer!=null &&
                            getObjectField(consumer,"mInteractionHandler")==p.thisObject)) clear();
                } catch (Throwable e) { fail(e); }
            }
        });
        if (QUICK_GUIDE) {
            // Once the host releases its running card, a frame poll can
            // miss the change until the next vsync. Wake the same check
            // after launcher dispatch, never issue a task request here.
            try {
                findAndHookMethod(Q+"views.RecentsView",loader,"onGestureAnimationEnd",new XC_MethodHook(){
                    @Override protected void afterHookedMethod(MethodHookParam p) {
                        if (Looper.myLooper()!=main.getLooper() || p.hasThrowable() ||
                                !waitingForEnd || p.thisObject!=overview || root==null) return;
                        waitingForEnd=false;
                        android.os.Message next=android.os.Message.obtain(main,check);
                        next.setAsynchronous(true);
                        if (main.sendMessage(next)) {
                            root.removeCallbacks(check);
                            endWake=true;
                        }
                    }
                });
            } catch (RuntimeException | LinkageError missing) { /* keep polling */ }
        }
        findAndHookMethod(swipe,"onSettledOnEndTarget",new XC_MethodHook(){
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (p.thisObject!=handler) return;
                try {
                    if (p.hasThrowable() || !finishing || !valid() ||
                            !lift.settle(topId(gesture),
                                    endTarget(gesture)==recentsTarget,SystemClock.uptimeMillis())) {
                        reject("settle"); return;
                    }
                    if (stack!=null && stack.id==task && stack.source==simulator &&
                            DockLaunch.isCorner(lift.corner) && lift.canBridge(task) && stack.rank==0 &&
                            android.animation.ValueAnimator.getDurationScale()==1) {
                        stack.landedSide=lift.corner;
                        soloHold=QUICK_GUIDE && (confirmedLeft || confirmedHeldRight) &&
                                !stack.column && !startup.serial(true);
                        // Quickstep also starts the capture when no previous
                        // mini needs to move. Keep the column gate for room
                        // making, not for the already requested thumbnail.
                        captureSettled=QUICK_GUIDE && greenReach && !startup.serial(true) &&
                                (lift.settledLeft(task,rotation) || lift.reachClock() && lift.waitForLanding());
                        ShellEntry.liftPhase(28);
                    } else if (stack==null && QUICK_GUIDE && greenReach && !startup.serial(true) &&
                            lift.settledLeft(task,rotation) &&
                            android.animation.ValueAnimator.getDurationScale()==1) {
                        // No column preview here. captureOwner still
                        // requires this controller's pending single-task request.
                        captureSettled=true;
                    }
                    endStack();
                    forgetSnap();
                    cancelFrame();
                    awaitingSettle=false;
                    if (startup.serial(QUICK_GUIDE) || lift.waitForLanding())
                        serialController=getObjectField(overview,"mRecentsAnimationController");
                    bindTime=SystemClock.uptimeMillis();
                    ShellEntry.liftPhase(1);
                    // Latch the exact left dock write at settle, not after
                    // a potentially slow launcher callback.
                    if (QUICK_GUIDE && startup.serial(true))
                        lift.noteLeftDock(task,bindTime,rotation,greenReach);
                    if (QUICK_GUIDE && startup.serial(true) && android.os.Trace.isEnabled()) {
                        int lane=greenReach ? (lift.coldReach(task,bindTime,rotation,true) ? 1 :
                                lift.coldLeft(task,bindTime,rotation) ? 2 : 0) :
                                lift.coldLanding(task,bindTime,rotation,hint.landingDraw(root)) ? 3 : 0;
                        android.os.Trace.setCounter("PadFlow.coldSerial",lane+1);
                    }
                    // Wait for the host call stack to unwind, not for the
                    // launcher's decorative control to finish fading in.
                    // A pending traversal can hold synchronous messages for
                    // several frames on first launch. Keep the same Handler
                    // and cancellation identity, never run inline or ahead of
                    // queued input. All ownership and draw checks still apply.
                    android.os.Message next=android.os.Message.obtain(main,check);
                    if ("clover".equals(android.os.Build.DEVICE)) next.setAsynchronous(true);
                    main.sendMessage(next);
                } catch (Throwable e) { fail(e); }
            }
        });
        findAndHookMethod(Q+"util.TaskViewSimulator",loader,"getCurrentCornerRadius",new XC_MethodHook(){
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (Looper.myLooper()==main.getLooper() && cancelTail!=null && cancelTail.active &&
                        p.thisObject==cancelTail.source && !p.hasThrowable() && p.getResult() instanceof Float value) {
                    p.setResult(cancelTail.corner(value));
                    return;
                }
                // Buffer-space radius, only inside the matching live-tile write.
                if (modified!=null && p.thisObject==writing && Looper.myLooper()==main.getLooper() &&
                        !p.hasThrowable() && p.getResult() instanceof Float radius)
                    p.setResult(lift.radiusInBuffer(radius,mapped.width(),cropWidth));
            }
        });
        findAndHookMethod(Q+"util.TaskViewSimulator",loader,"onBuildTargetParams",
                Q+"util.SurfaceTransaction$SurfaceProperties","android.view.RemoteAnimationTarget",
                Q+"util.TransformParams",new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (modified!=null || Looper.myLooper()!=main.getLooper()) return;
                try {
                    if (simulator==null) {
                        if (cancelTail!=null && p.thisObject==cancelTail.source) {
                            try { cancelTail.before(p.args[1]); }
                            catch (RuntimeException | LinkageError unavailable) { cancelTail.run(); }
                            return;
                        }
                        heldCard.before(p.thisObject,p.args[1]);
                        return;
                    }
                    if (lift.handingOff() && (!valid() || (chip.snapshot!=snapshot && !liveTail()))) {
                        clear(); return;
                    }
                    boolean original=p.thisObject==simulator;
                    if (!original && !lift.canBridge(task)) return;
                    Object app=p.args[1];
                    OverviewGate.SwipeAccess reader=access;
                    if ((reader!=null ? reader.taskId(app) : getIntField(app,"taskId"))!=task) return;
                    if (!original && !ownsTile(p.thisObject)) return;
                    Rect clip=original ? crop : tileCrop;
                    Matrix transform=original ? matrix : tileMatrix;
                    if (clip.isEmpty() || !transform.isAffine()) return;
                    if (!((reader!=null ? reader.surface(app) : getObjectField(app,"leash")) instanceof SurfaceControl live) ||
                            !live.isValid()) { clear(); return; }
                    if (reader!=null) readPath(2);
                    mapped.set(clip);
                    if (!transform.mapRect(mapped)) return;
                    dirty=false;
                    long clock=lift.paced() || lift.reachClock() || lift.leftMotion() || lift.turning()
                            ? android.view.animation.AnimationUtils.currentAnimationTimeMillis()
                            : SystemClock.uptimeMillis();
                    int credit=QUICK_GUIDE && finishing && greenReach && rotation==0 &&
                            lift.releaseAge(clock)<=30 ?
                            lift.secondStep(task,clock,SystemClock.uptimeMillis()) : 0;
                    if (QUICK_GUIDE && finishing && greenReach && rotation==1 &&
                            lift.releaseAge(clock)<=18) {
                        int step=lift.landStep(task,clock,SystemClock.uptimeMillis());
                        if (step>0 && android.os.Trace.isEnabled())
                            android.os.Trace.setCounter("PadFlow.landStep",step);
                    }
                    if (!lift.project(task,mapped.left,mapped.top,mapped.width(),mapped.height(),clock+credit)) return;
                    int grip=lift.holdKind();
                    if (grip!=0 && android.os.Trace.isEnabled())
                        android.os.Trace.setCounter(grip>0 ? "PadFlow.gripHold" : "PadFlow.gripTrace",Math.abs(grip));
                    if (credit>0 && android.os.Trace.isEnabled())
                        android.os.Trace.setCounter("PadFlow.secondStep",credit);
                    if (lift.turning() && lift.releaseAge(clock)<=72 && android.os.Trace.isEnabled())
                        android.os.Trace.setCounter("PadFlow.columnStep",lift.releaseAge(clock));
                    if ((lift.leftMotion() || ((greenReach || lift.heldUpright()) && lift.reachClock())) &&
                            lift.releaseAge(clock)<=32 &&
                            android.os.Trace.isEnabled()) {
                        android.os.Trace.setCounter("PadFlow.liftAge",lift.releaseAge(clock));
                        android.os.Trace.setCounter("PadFlow.rollIn",lift.carryPermille());
                        int direct=lift.directAge();
                        if (direct>=0) android.os.Trace.setCounter("PadFlow.directAge",direct);
                    }
                    if (greenReach && rotation==0 && lift.releaseAge(clock)>=97 &&
                            lift.releaseAge(clock)<=118 && android.os.Trace.isEnabled()) {
                        int direct=lift.directAge();
                        if (direct>=97) android.os.Trace.setCounter("PadFlow.brakeMs",direct);
                    }
                    if (lift.heldUpright() && android.os.Trace.isEnabled()) {
                        long tail=lift.heldRemaining();
                        if (tail>=0 && tail<=32) android.os.Trace.setCounter("PadFlow.heldTail",tail);
                    }
                    if (lift.reachCorrection()>0 && android.os.Trace.isEnabled())
                        android.os.Trace.setCounter("PadFlow.reachEase",lift.reachCorrection());
                    // The host copies this matrix into its own SurfaceTransaction.
                    // Restore it immediately after that call, even on exceptions.
                    save.set(transform);
                    modified=transform;
                    writing=p.thisObject;
                    cropWidth=clip.width();
                    mask.apply(clip,transform,mapped,lift.crop,1);
                    transform.postScale(lift.scale,lift.scale,mapped.left,mapped.top);
                    transform.postTranslate(lift.tx,lift.ty);
                    if (!finishing && lift.corner>=0) hint.project(transform,clip);
                    if (QUICK_GUIDE && finishing && !original && serialController!=null &&
                            lift.keepDockLayer(task,rotation,clock,SystemClock.uptimeMillis()))
                        keepLayer(p.thisObject);
                } catch (Throwable e) { restore(); fail(e); }
            }
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (Looper.myLooper()!=main.getLooper()) return;
                heldCard.after(p.thisObject);
                if (cancelTail!=null && p.thisObject==cancelTail.source) {
                    cancelTail.restorePose();
                    if (p.hasThrowable()) cancelTail.run();
                }
                if (stackReturn!=null && stackReturn.rank>=0 &&
                        (cancelTail==null || cancelTail.pose.phase>=.56f)) stackReturn.restoreFrame(p);
                if (stack!=null && finishing && lift.returnedToGrid()) stack.restoreFrame(p);
                if (modified!=null && writing==p.thisObject) {
                    if (finishing && !p.hasThrowable() && lift.heldUpright() &&
                            (lift.leftClock() || lift.reachClock()) && android.os.Trace.isEnabled())
                        android.os.Trace.setCounter(writing==simulator ? "PadFlow.heldRise" :
                                "PadFlow.tileRise",lift.heldRise(mapped.top));
                    if (QUICK_GUIDE && !finishing && p.thisObject==simulator) {
                        compactTarget=null;
                        if (!p.hasThrowable() && lift.stackedPreview(rotation)) {
                            compactBox.set(crop);
                            if (modified.mapRect(compactBox)) compactTarget=p.args[1];
                        }
                    }
                    restore();
                    if (p.hasThrowable()) {
                        writtenSide=-1;
                        lift.rejectWrite();
                    } else if (QUICK_GUIDE && p.thisObject==simulator) writtenSide=lift.corner;
                    if (QUICK_GUIDE && !finishing && p.thisObject==simulator) {
                        if (p.hasThrowable()) endStack();
                        else {
                            stackFrame(p);
                            joinProjectedGrid();
                        }
                    }
                    if (QUICK_GUIDE && finishing && !overlapQueued && !attempted &&
                            !startup.serial(true) && !p.hasThrowable()) {
                        long now=SystemClock.uptimeMillis();
                        if (greenReach && lift.canCommitReach(task,now)) {
                            coverGeneration=releaseGeneration;
                            waitForFrame(true);
                        } else if (!lift.waitForLanding() && p.thisObject==simulator &&
                                lift.canStartCover(task,now,lastCoverMs)) {
                            coverGeneration=RemoteDock.generation();
                            if (lift.waitForFrame(lastCoverMs)) waitForFrame(false);
                            else overlapQueued=main.post(overlap);
                        }
                    }
                }
            }
        });
        // Install the observer last. An incompatible ROM leaves normal overview intact.
        findAndHookMethod(Q+"inputconsumers.OtherActivityInputConsumer",loader,"onMotionEvent",
                MotionEvent.class,new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (Looper.myLooper()!=main.getLooper()) return;
                try {
                    MotionEvent e=(MotionEvent)p.args[0];
                    if (QUICK_GUIDE && switchUp==null && e.getActionMasked()==MotionEvent.ACTION_UP &&
                            p.thisObject==consumer && e.getDownTime()==down && OverviewEntry.singleTouch(e) &&
                            OverviewGate.switchStroke(e.getRawX()-approach.downX,e.getRawY()-touchY,
                                    e.getEventTime()-down,SystemClock.uptimeMillis()-e.getEventTime()))
                        switchUp=p;
                    observe(p.thisObject,e);
                } catch (Throwable e) { switchUp=null; fail(e); }
            }
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (switchUp==p) switchUp=null;
            }
        });
    }

    // Clover installs the remote handles and sets up the running card
    // before this method returns. Do not wait for another batch of input.
    private void observeReady(Class<?> swipe) {
        findAndHookMethod(swipe,"onRecentsAnimationStart",Q+"RecentsAnimationController",
                Q+"RecentsAnimationTargets","android.window.TransitionInfo",new XC_MethodHook(){
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (Looper.myLooper()!=main.getLooper() || p.hasThrowable() ||
                        consumer==null || handler!=null || finishing || paused) return;
                Object current=p.thisObject;
                long sample;
                boolean uprightWake=false;
                try {
                    if (getObjectField(consumer,"mInteractionHandler")!=current) return;
                    long now=SystemClock.uptimeMillis();
                    remote=now-down;
                    if (!preview.pending() || !approach.upward(lastX,lastY) ||
                            p.args[0]==null || p.args[1]==null ||
                            getObjectField(current,"mRecentsAnimationController")!=p.args[0] ||
                            getObjectField(current,"mRecentsAnimationTargets")!=p.args[1]) return;
                    Object state=getObjectField(consumer,"mGestureState");
                    if (state==null || getObjectField(current,"mGestureState")!=state ||
                            endTarget(state)!=null ||
                            atomicEvent(state) ||
                            !(getObjectField(current,"mRecentsView") instanceof View grid) ||
                            !grid.isAttachedToWindow()) return;
                    View host=grid.getRootView();
                    int id=topId(state);
                    boolean started=getBooleanField(current,"mGestureStarted");
                    int w=host.getWidth(),h=host.getHeight();
                    float density=host.getResources().getDisplayMetrics().density;
                    android.view.Display display=h>w ? host.getDisplay() : null;
                    if (h>w && android.os.Trace.isEnabled()) {
                        android.os.Trace.setCounter("PadFlow.portraitIdle",now-preview.lastMove());
                        android.os.Trace.setCounter("PadFlow.portraitHost",1);
                    }
                    if (approach.quietLane(lastX,lastY,w,h,density) &&
                            preview.wakeQuiet(down,now,state,id,current,started)) {
                        sample=now;
                    } else if (approach.remoteLane(lastX,lastY,w,h,density,
                            display!=null ? display.getRotation() : -1) &&
                            preview.wakeDiagonal(down,now,state,id,current,started)) {
                        uprightWake=h>w;
                        if (uprightWake && android.os.Trace.isEnabled())
                            android.os.Trace.setCounter("PadFlow.portraitHost",2);
                        sample=now;
                    } else {
                        if (!preview.wake(down,now,state,id,current,started,lastY,h)) return;
                        sample=preview.lastMove();
                    }
                } catch (RuntimeException | LinkageError unsupported) { return; }
                try {
                    boolean connected=connect(current,sample);
                    if (uprightWake && android.os.Trace.isEnabled())
                        android.os.Trace.setCounter("PadFlow.portraitHost",connected ? 3 : 4);
                } catch (Throwable failure) { fail(failure); }
            }
        });
    }

    private java.lang.ref.WeakReference<Object> lastSwitch;
    private int switchedTask=-1;
    private Object cancelScope;
    private boolean guardInstalled;

    // The canceled animation's screenshot may complete on the next draw
    // after returning to the launcher. Let its controller finish normally.
    // Only protect a replacement controller from the old callback's final
    // onRecentsAnimationComplete(), which would clear the new running card.
    private void guardSwitchCleanup(Class<?> swipe,ClassLoader loader) {
        findField(findClass(Q+"RecentsAnimationController",loader),"mFinishRequested");
        findAndHookMethod(swipe,"lambda$onActivityInit$5",new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (Looper.myLooper()!=main.getLooper()) return;
                p.setObjectExtra("pfCancelParent",cancelScope);
                cancelScope=p.thisObject;
            }
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (Looper.myLooper()==main.getLooper())
                    cancelScope=p.getObjectExtra("pfCancelParent");
            }
        });
        findAndHookMethod(Q+"views.RecentsView",loader,"onRecentsAnimationComplete",new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (Looper.myLooper()!=main.getLooper() || cancelScope==null ||
                        lastSwitch==null || lastSwitch.get()!=cancelScope) return;
                Object previous=lastSwitch.get();
                lastSwitch=null;
                try {
                    if (!replacementSwipe((View)p.thisObject,previous)) return;
                    p.setResult(null);
                } catch (Throwable unsupported) { /* keep host cleanup */ }
            }
        });
        guardInstalled=true;
    }

    private boolean replacementSwipe(View grid,Object previous) {
        if (consumer==null || finishing || !grid.isAttachedToWindow() ||
                grid.getDisplay()==null || grid.getDisplay().getDisplayId()!=0 ||
                getObjectField(previous,"mRecentsView")!=grid ||
                splitSelection(grid) || OverviewEntry.isModal(grid))
            return false;
        Object current=getObjectField(consumer,"mInteractionHandler");
        if (current==null || current==previous || getObjectField(current,"mRecentsView")!=grid ||
                !getBooleanField(current,"mGestureStarted") || getBooleanField(current,"mIsSwipeForSplit") ||
                getBooleanField(current,"mContinuingLastGesture")) return false;
        Object state=getObjectField(current,"mGestureState");
        Object old=getObjectField(previous,"mGestureState");
        if (state==null || old==null || old==state || getObjectField(consumer,"mGestureState")!=state ||
                endTarget(old)!=newTask || endTarget(state)!=null ||
                (boolean)callMethod(state,"isTrackpadGesture") ||
                atomicEvent(state)) return false;
        int running=topId(state);
        Object live=getObjectField(current,"mRecentsAnimationController");
        return live!=null && OverviewGate.staleSwitch(cancelScope,previous,current,
                getObjectField(previous,"mRecentsAnimationController"),live,
                getObjectField(grid,"mRecentsAnimationController"),getBooleanField(live,"mFinishRequested"),
                switchedTask,running) &&
                runningCard(grid) instanceof FrameLayout view &&
                view.getParent()==grid && view.isAttachedToWindow() && OverviewEntry.sameTask(view,running);
    }

    private Object endScope;
    private XC_MethodHook.MethodHookParam switchUp;
    private Object newTask;
    private float touchY;

    // Quickstep has already selected NEW_TASK and queued its page callback.
    // Only retime the host's initial, still unmoved scroll, in that very UP.
    // Never change an index, dispatch a gesture or complete a transition.
    private void paceSwitch(XC_MethodHook.MethodHookParam p) {
        MotionEvent up=(MotionEvent)switchUp.args[0];
        Object owner=p.thisObject;
        if (getObjectField(switchUp.thisObject,"mInteractionHandler")!=owner ||
                getBooleanField(owner,"mIsSwipeForSplit") || getBooleanField(owner,"mIsMotionPaused") ||
                !(p.args[5] instanceof PointF speed) || !Float.isFinite(speed.x+speed.y) ||
                Math.abs(speed.y)>Math.abs(speed.x)*.35f || speed.x*(up.getRawX()-approach.downX)<=0) return;
        Object state=getObjectField(owner,"mGestureState");
        if (state==null || state!=getObjectField(switchUp.thisObject,"mGestureState") ||
                endTarget(state)!=newTask || (boolean)callMethod(state,"isTrackpadGesture") ||
                atomicEvent(state)) return;
        if (!(getObjectField(owner,"mRecentsView") instanceof View grid) ||
                !grid.isAttachedToWindow() || grid.getDisplay()==null || grid.getDisplay().getDisplayId()!=0 ||
                getBooleanField(grid,"mIsBeingDragged") || !getBooleanField(grid,"mIsPageInTransition") ||
                splitSelection(grid) || OverviewEntry.isModal(grid)) return;
        int from=(int)callMethod(grid,"getRunningTaskIndex"),to=(int)callMethod(grid,"getNextPage");
        if (from<0 || to<0 || Math.abs(from-to)!=1 ||
                !(callMethod(grid,"getTaskViewAt",to) instanceof FrameLayout target) ||
                target.getParent()!=grid || !target.isAttachedToWindow() ||
                (boolean)callMethod(target,"isBeingDismissed")) return;
        java.util.List<?> tasks=(java.util.List<?>)callMethod(target,"getTaskContainers");
        if (tasks.size()!=1) return;
        Object app=callMethod(tasks.get(0),"getTask"),key=getObjectField(app,"key");
        int id=getIntField(key,"id"),mode=getIntField(key,"windowingMode");
        if (mode!=5 || !OverviewEntry.sameTask(target,id) ||
                id==topId(state) ||
                !OverviewGate.fullscreenSwitch(true,getIntField(key,"userId"),
                        (int)callStaticMethod(android.os.UserHandle.class,"myUserId"),
                        getIntField(key,"displayId"),mode,0,getBooleanField(app,"isLocked"))) return;
        if (guardInstalled) {
            lastSwitch=new java.lang.ref.WeakReference<>(owner);
            switchedTask=id;
        }
        android.widget.OverScroller scroll=(android.widget.OverScroller)callMethod(grid,"getScroller");
        int start=scroll.getStartX(),end=scroll.getFinalX();
        int original=(int)callMethod(scroll,"getDuration");
        long shift=(long)p.args[2];
        float density=grid.getResources().getDisplayMetrics().density;
        float velocity=Math.abs(speed.x)/density;
        float dx=up.getRawX()-approach.downX;
        long elapsed=up.getEventTime()-up.getDownTime();
        int baseline=OverviewGate.switchTime(from,to,grid.getWidth(),end-start,velocity,
                original,shift,android.animation.ValueAnimator.getDurationScale(),grid.getDisplay().getRefreshRate(),
                dx,density,elapsed);
        int ms=OverviewGate.sustainedTime(baseline,original,dx,density,elapsed,velocity);
        boolean fresh=!scroll.isFinished() && start==scroll.getCurrX() && start==grid.getScrollX() &&
                scroll.getStartY()==0 && scroll.getCurrY()==0 && scroll.getFinalY()==0 &&
                end==(int)callMethod(grid,"getScrollForPage",to);
        if (fresh && ms<original) {
            scroll.startScroll(start,0,end-start,0,ms);
            if (shift>ms) p.args[2]=(long)ms;
        }
    }


    // The clip observer and the system's live tile have distinct
    // lifetimes. If the former has already gone, keep projecting only
    // the matching host's own final writes, never create a transaction.
    private boolean liveTail() {
        return submittedAt>=0 && chip.snapshot==null && lift.canBridge(task) &&
                LiftBarrier.liveTail(SystemClock.uptimeMillis()-submittedAt,releaseGeneration,
                        RemoteDock.generation(),serialController,
                        getObjectField(overview,"mRecentsAnimationController")) &&
                sameRelease() && callMethod(overview,"getTaskViewByTaskId",task)==card &&
                !(boolean)callMethod(card,"isBeingDismissed");
    }

    private boolean sameRelease() {
        return valid() && getObjectField(handler,"mGestureState")==gesture &&
                endTarget(gesture)==recentsTarget &&
                !atomicEvent(gesture) &&
                !splitSelection(overview) &&
                !OverviewEntry.isModal(overview) && runningCard(overview)==card &&
                OverviewEntry.sameTask(card,task);
    }

    private android.widget.OverScroller returning;
    private EdgeEffect startLeft,startRight;
    private int returnEnd;
    private EdgeEffect releasedEdge,tail,snapStretch;
    private float previousDistance;

    private void forgetSnap() {
        returning=null;
        startLeft=startRight=tail=snapStretch=null;
    }

    private void rememberSnap() {
        if (android.os.Build.VERSION.SDK_INT!=37 || !"clover".equals(android.os.Build.DEVICE)) return;
        try {
            if (!(getObjectField(overview,"mEdgeGlowLeft") instanceof EdgeEffect left) ||
                    !(getObjectField(overview,"mEdgeGlowRight") instanceof EdgeEffect right) ||
                    getBooleanField(overview,"mIsBeingDragged") ||
                    !getBooleanField(overview,"mIsPageInTransition")) return;
            android.widget.OverScroller scroll=(android.widget.OverScroller)callMethod(overview,"getScroller");
            if (scroll.isFinished() || (int)callMethod(scroll,"getDuration")!=lift.pageDuration()) return;
            boolean stationary=scroll.getCurrX()==scroll.getFinalX();
            if (stationary || !left.isFinished() || !right.isFinished() ||
                    left.getDistance()!=0 || right.getDistance()!=0) {
                EdgeEffect active=lift.corner==0 ? right : left;
                EdgeEffect idle=lift.corner==0 ? left : right;
                if (releasedEdge!=active || active.isFinished() || !idle.isFinished() ||
                        idle.getDistance()!=0 || overview.getScrollX()!=scroll.getCurrX()) return;
                previousDistance=active.getDistance();
                if (!(previousDistance>0 && previousDistance<=1)) return;
                if (stationary) tail=active;
                else snapStretch=active;
            }
            returnEnd=scroll.getFinalX();
            startLeft=left; startRight=right;
            returning=scroll;
        } catch (Throwable unavailable) { forgetSnap(); }
    }

    // Clover calls this after onAbsorb and abortScrollerAnimation(false)
    // but before drawing the new edge. Leave the scroll position, haptic,
    // chosen page and transition-end callback under Quickstep's control.
    private void observeAbsorb(ClassLoader loader) {
        if (android.os.Build.VERSION.SDK_INT!=37 || !"clover".equals(android.os.Build.DEVICE)) return;
        findAndHookMethod(Q+"views.RecentsView",loader,"onEdgeAbsorbingScroll",new XC_MethodHook(){
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (Looper.myLooper()!=main.getLooper() || returning==null || p.thisObject!=overview) return;
                android.widget.OverScroller scroll=returning;
                EdgeEffect left=startLeft,right=startRight,stretch=snapStretch;
                boolean stationary=tail!=null;
                forgetSnap();
                if (stationary) return;
                try {
                    if (p.hasThrowable() || !finishing || endScope!=null || !scroll.isFinished() ||
                            scroll.getFinalX()!=returnEnd || scroll.getCurrX()!=returnEnd ||
                            callMethod(overview,"getScroller")!=scroll ||
                            getObjectField(overview,"mEdgeGlowLeft")!=left ||
                            getObjectField(overview,"mEdgeGlowRight")!=right ||
                            !getBooleanField(overview,"mIsPageInTransition") ||
                            getBooleanField(overview,"mIsBeingDragged") || !sameRelease()) return;
                    int id=topId(gesture);
                    long now=SystemClock.uptimeMillis();
                    int edge;
                    if (stretch!=null) {
                        if (stretch!=releasedEdge || stretch.isFinished() ||
                                !(stretch==left ? right : left).isFinished()) return;
                        edge=lift.clampedRecoil(id,now,stretch==left ? 0 : 1,returnEnd,
                                overview.getScrollX(),getIntField(overview,"mMinScroll"),
                                getIntField(overview,"mMaxScroll"));
                    } else edge=lift.absorbedEdge(id,now,!left.isFinished(),!right.isFinished());
                    if (edge<0) return;
                    (edge==0 ? left : right).finish();
                } catch (Throwable unavailable) { /* retain native return */ }
            }
        });
    }

    // Unlike onAbsorb, this stretch existed before UP. The host advances
    // it on draw. Fade its translation, not the scroll position or live
    // task. Let PagedView observe the end in its own draw/compute path.
    private void observeRecoil(ClassLoader loader) {
        if (android.os.Build.VERSION.SDK_INT!=37 || !"clover".equals(android.os.Build.DEVICE)) return;
        findAndHookMethod(Q+"views.RecentsView",loader,"getUndampedOverScrollShift",new XC_MethodHook(){
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (tail==null || endScope!=null || p.thisObject!=overview || Looper.myLooper()!=main.getLooper()) return;
                boolean keep=false;
                try {
                    if (p.hasThrowable() || !(p.getResult() instanceof Float raw) ||
                            !finishing || returning==null ||
                            returning.getFinalX()!=returnEnd || returning.getCurrX()!=returnEnd ||
                            overview.getScrollX()!=returnEnd || tail.isFinished() ||
                            callMethod(overview,"getScroller")!=returning ||
                            getObjectField(overview,"mEdgeGlowLeft")!=startLeft ||
                            getObjectField(overview,"mEdgeGlowRight")!=startRight ||
                            !(tail==startLeft ? startRight : startLeft).isFinished() ||
                            !getBooleanField(overview,"mIsPageInTransition") ||
                            getBooleanField(overview,"mIsBeingDragged") || !sameRelease()) return;
                    float distance=tail.getDistance();
                    if (distance>previousDistance) return;
                    float weight=lift.recoilWeight(topId(gesture),
                            SystemClock.uptimeMillis(),raw,distance,overview.getWidth());
                    if (weight<0) return;
                    previousDistance=distance;
                    if (weight==0) {
                        tail.finish();
                    } else keep=true;
                    if (weight<1) p.setResult(raw*weight);
                } catch (Throwable unavailable) { /* retain native return */ }
                finally { if (!keep) forgetSnap(); }
            }
        });
    }

    // Quickstep uses the same duration for the parallel end animation and
    // its shift animator. Keep both on one clock and let the host start them.
    private void alignSettle(Class<?> swipe) {
        // Its scroller can outlive both animators. Only affect the synchronous
        // snap selected by this particular RECENTS release, never later paging.
        findAndHookMethod(swipe,"handleNormalGestureEnd",float.class,boolean.class,PointF.class,
                boolean.class,boolean.class,new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (Looper.myLooper()!=main.getLooper() || !finishing || p.thisObject!=handler ||
                        lift.corner<0 || endScope!=null) return;
                endScope=p;
            }
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (endScope==p) endScope=null;
            }
        });
        findAndHookMethod(Q+"views.RecentsView",swipe.getClassLoader(),"snapToPage",
                int.class,int.class,int.class,boolean.class,new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (Looper.myLooper()!=main.getLooper() || p.thisObject!=overview) return;
                forgetSnap();
                if (endScope==null || !finishing || !lift.canBridge(task)) return;
                try {
                    if (!sameRelease() || (int)p.args[0]<0) return;
                    int original=(int)p.args[2];
                    int duration=lift.alignPage(topId(gesture),
                            original,SystemClock.uptimeMillis(),android.animation.ValueAnimator.getDurationScale(),
                            (boolean)p.args[3]);
                    if (duration!=original) p.args[2]=duration;
                } catch (Throwable problem) { ShellEntry.report(problem); }
            }
        });
        findAndHookMethod(swipe,"animateGestureEnd",float.class,float.class,long.class,
                android.view.animation.Interpolator.class,recentsTarget.getClass(),PointF.class,
                new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (Looper.myLooper()!=main.getLooper()) return;
                if (switchUp!=null && p.args[4]==newTask) {
                    try { paceSwitch(p); }
                    catch (Throwable unavailable) { ShellEntry.report(unavailable); }
                    return;
                }
                if (p.thisObject!=handler || !finishing || p.args[4]!=recentsTarget ||
                        !lift.canBridge(task)) return;
                try {
                    if (!sameRelease()) return;
                    long original=(long)p.args[2];
                    long duration=lift.alignSettle(topId(gesture),
                            original,SystemClock.uptimeMillis(),android.animation.ValueAnimator.getDurationScale());
                    if (duration!=original) {
                        p.args[2]=duration;
                        rememberSnap();
                        if (insetUpdate!=null && endScope!=null &&
                                lift.mergeReleaseInsets(task,rotation,confirmedLeft))
                            insets.begin(p);
                        if (QUICK_GUIDE && lift.watchOpening()) {
                            if (android.os.Trace.isEnabled())
                                android.os.Trace.setCounter("PadFlow.pageMs",duration);
                            root.postOnAnimation(openingFrame);
                        }
                    }
                } catch (Throwable problem) { ShellEntry.report(problem); }
            }
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (Looper.myLooper()==main.getLooper() && insets.owns(p)) flushInsets();
            }
        });
    }

    private final InsetPass insets=new InsetPass();
    private java.lang.reflect.Method insetUpdate;
    private java.lang.reflect.Method postCommit,removeCommit;
    private android.view.Choreographer insetClock;
    private final Runnable commitInsets=()->drainInsets(1);
    private final Runnable expireInsets=()->drainInsets(2);

    // Clover's stash and state changes both request a complete rebuild.
    // The second reads the latest state for all rotations, including touch
    // regions. Confirmed drops with both clocks can move this rebuild to
    // COMMIT; other releases still rebuild before animateGestureEnd returns.
    private void observeInsets(ClassLoader loader) {
        Class<?> controller=findClass("com.android.launcher3.taskbar.TaskbarInsetsController",loader);
        String update="onTaskbarOrBubblebarWindowHeightOrInsetsChanged";
        java.lang.reflect.Method method=findMethodExact(controller,update);
        if (method.getReturnType()!=void.class ||
                !java.lang.reflect.Modifier.isFinal(method.getModifiers()) ||
                !java.lang.reflect.Modifier.isPublic(method.getModifiers())) return;
        findField(controller,"windowLayoutParams");
        findField(controller,"defaultTouchableRegion");
        findMethodExact(controller,"setProviderInsets",findClass("android.view.InsetsFrameProvider",loader),
                int.class,int.class);
        method.setAccessible(true);
        try {
            Class<?> clock=android.view.Choreographer.class;
            if (getStaticIntField(clock,"CALLBACK_COMMIT")==4) {
                removeCommit=findMethodExact(clock,"removeCallbacks",int.class,Runnable.class,Object.class);
                java.lang.reflect.Method post=findMethodExact(clock,"postCallback",
                        int.class,Runnable.class,Object.class);
                findAndHookMethod(controller,"onDestroy",new XC_MethodHook(){
                    @Override protected void beforeHookedMethod(MethodHookParam p) {
                        if (Looper.myLooper()==main.getLooper() && insets.waitingFor(p.thisObject))
                            drainInsets(3);
                    }
                });
                postCommit=post;
            }
        } catch (RuntimeException | LinkageError missing) { /* synchronous merge */ }
        findAndHookMethod(controller,update,new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (Looper.myLooper()!=main.getLooper()) return;
                // A newer complete rebuild supersedes the queued one.
                if (insets.waitingFor(p.thisObject)) {
                    drainInsets(0);
                    return;
                }
                if (!insets.active()) return;
                switch (insets.offer(p.thisObject,finishing && endScope!=null && lift.canBridge(task))) {
                    case HOLD -> p.setResult(null);
                    case MERGE -> {
                        if (android.os.Trace.isEnabled())
                            android.os.Trace.setCounter("PadFlow.insetMerge",1);
                        if (queueInsets(p.thisObject)) p.setResult(null);
                    }
                    case FLUSH -> flushInsets();
                    case PASS -> { }
                }
            }
        });
        insetUpdate=method;
    }

    // Only move the merged, no-argument recomputation, never the task
    // transaction, pager or gesture. COMMIT follows traversal on clover.
    private boolean queueInsets(Object owner) {
        if (postCommit==null || root==null || !root.isAttachedToWindow()) return false;
        boolean confirmed=lift.deferReleaseInsets(task,rotation,greenReach);
        boolean pending=confirmed && rotation==0 && startup.serial(QUICK_GUIDE) && hint.awaitingLandingDraw(root);
        long now=SystemClock.uptimeMillis();
        long age=lift.releaseAge(now);
        int delay=insets.defer(owner,rotation,confirmed,age,pending);
        if (android.os.Trace.isEnabled()) {
            android.os.Trace.setCounter("PadFlow.insetAge",age);
            android.os.Trace.setCounter("PadFlow.insetBudget",delay);
        }
        if (delay==0) return false;
        try {
            insetClock=android.view.Choreographer.getInstance();
            android.os.Message deadline=android.os.Message.obtain(main,expireInsets);
            deadline.setAsynchronous(true);
            // Base this on the admission sample, not time spent queuing.
            if (main.sendMessageAtTime(deadline,now+delay)) {
                postCommit.invoke(insetClock,4,commitInsets,insets);
                if (android.os.Trace.isEnabled()) android.os.Trace.setCounter("PadFlow.insetQueue",1);
                return true;
            }
        } catch (ReflectiveOperationException | RuntimeException failure) { postCommit=null; }
        drainInsets(0);
        return false;
    }

    private void drainInsets(int reason) {
        Object owner=insets.drain();
        if (owner==null) return;
        main.removeCallbacks(expireInsets);
        if (reason!=1 && insetClock!=null) {
            try { removeCommit.invoke(insetClock,4,commitInsets,insets); }
            catch (ReflectiveOperationException | RuntimeException failure) { postCommit=null; }
        }
        insetClock=null;
        if (android.os.Trace.isEnabled()) android.os.Trace.setCounter("PadFlow.insetDrain",reason);
        if (reason!=0) rebuildInsets(owner);
    }

    private void flushInsets() {
        Object pending=insets.finish();
        if (pending==null) return;
        rebuildInsets(pending);
    }

    private void rebuildInsets(Object pending) {
        try {
            insetUpdate.invoke(pending);
            if (android.os.Trace.isEnabled()) android.os.Trace.setCounter("PadFlow.insetFlush",1);
        } catch (ReflectiveOperationException | RuntimeException failure) {
            insetUpdate=null;
            ShellEntry.report(failure);
        }
    }

    // RecentsView owns a different simulator from the swipe handler. Its
    // redrawLiveTile used to snap the app to the center for the last frame.
    private boolean ownsTile(Object candidate) {
        if (!valid() || !currentTile(candidate)) return false;
        if (tile==candidate) return true;
        Object orientation=callMethod(candidate,"getOrientationState");
        if (rotation!=(int)callMethod(orientation,"getDisplayRotation") ||
                rotation!=(int)callMethod(orientation,"getRecentsActivityRotation")) return false;
        tileMatrix=(Matrix)getObjectField(candidate,"mMatrix");
        tileCrop=(Rect)getObjectField(candidate,"mTmpCropRect");
        tile=candidate;
        return true;
    }

    private void observe(Object owner,MotionEvent e) {
        int a=e.getActionMasked();
        if (a==MotionEvent.ACTION_DOWN) {
            readPaths=0;
            if (!touched) touched=true;
            if (cancelTail!=null) cancelTail.run();
            if (stackReturn!=null) stackReturn.run();
            RemoteDock.clear();
            heldCard.interrupt();
            snapshot.reset();
            clear();
            if (OverviewEntry.singleTouch(e)) {
                consumer=owner; down=e.getDownTime();
                lastX=e.getRawX(); lastY=e.getRawY();
                touchY=lastY;
                approach.start(lastX,lastY);
                remote=-1;
                nextTry=down+SwipeLift.Preview.FIRST;
                retries=0; checkedDue=-1;
                main.postDelayed(idle,8000);
            }
            return;
        }
        if (owner!=consumer) return;
        if (a==MotionEvent.ACTION_CANCEL) {
            prepareReturn(e);
            if (stack!=null) awaitReturn();
        }
        if (e.getPointerCount()!=1 || e.getDownTime()!=down ||
                (a!=MotionEvent.ACTION_MOVE && a!=MotionEvent.ACTION_UP)) { clear(); return; }
        lastX=e.getRawX(); lastY=e.getRawY();
        if (handler==null && a==MotionEvent.ACTION_UP) { clear(); return; }
        long time=e.getEventTime();
        if (handler==null) {
            preview.moved(time);
            if (time<down+SwipeLift.Preview.FIRST) {
                if (!paused && !preview.pending() && time>=down && approach.fastRise(lastX,lastY))
                    armPreview(getObjectField(owner,"mInteractionHandler"),time);
                return;
            }
            boolean tryNow=time>=nextTry;
            boolean gap=QUICK_GUIDE && !paused && approach.firstDiagonal(time-down,lastX,lastY,tryNow);
            boolean check=!paused && preview.awaitingMove() && approach.fastRise(lastX,lastY);
            if (!tryNow && !gap && !check &&
                    (paused || preview.pending() || !approach.upward(lastX,lastY))) return;
            Object current=getObjectField(owner,"mInteractionHandler");
            boolean recent=false;
            if (check && !tryNow && !gap && current!=null) {
                Object state=getObjectField(owner,"mGestureState");
                if (state!=null && getObjectField(current,"mGestureState")==state &&
                        !atomicEvent(state))
                    recent=preview.fresh(down,time,SystemClock.uptimeMillis(),state,
                            topId(state),current);
            }
            if (tryNow || gap || recent) {
                if (tryNow) nextTry=time+SwipeLift.Preview.INTERVAL;
                if (current!=null && connect(current,time,e)) return;
            }
            if (!paused && !preview.pending() && approach.upward(lastX,lastY))
                armPreview(current,time);
            return;
        }
        if (getObjectField(owner,"mInteractionHandler")!=handler || !valid()) { clear(); return; }
        update(time,a==MotionEvent.ACTION_UP,e);
    }

    // Observation only. Never feed history to the host or replay a MOVE.
    private void noteBatch(MotionEvent e,long time) {
        if (lift.corner<0 || !(LiftCue.compactLane(lift.width,lift.height,lift.radius) ||
                (QUICK_GUIDE && LiftCue.portraitLane(lift.width,lift.height,lift.radius,rotation)))) return;
        int i=e.getHistorySize()-1;
        if (i<0 || e.getX()!=lastX || e.getY()!=lastY) return;
        e.getPointerCoords(0,point);
        if (point.isResampled()) {
            e.getHistoricalPointerCoords(0,i,point);
            if (!point.isResampled())
                lift.original(point.x,point.y,e.getHistoricalEventTime(i),time);
        }
        point.clear();
    }

    // No MOVE is guaranteed after the handler has seen the final point.
    // Follow the existing input consumer only, never request a new task.
    private void armPreview(Object current,long time) {
        try {
            Object state=getObjectField(consumer,"mGestureState");
            if (state!=null && preview.arm(state,topId(state),
                    current,time,down+SwipeLift.Preview.FIRST))
                schedulePreview(time);
        } catch (Throwable unsupported) { stopPreview(); }
    }

    private void stopPreview() {
        if (preview.pending()) main.removeCallbacks(checkPreview);
        preview.clear();
    }

    private void finishPolling(long now) {
        if (QUICK_GUIDE && remote<0 && approach.fastRise(lastX,lastY) &&
                preview.awaitHost(down,now)) return;
        stopPreview();
    }

    private void schedulePreview(long now) {
        long due=preview.due(now);
        if (due<0) finishPolling(now);
        else if (!main.postAtTime(checkPreview,due)) stopPreview();
    }

    private void checkPreview() {
        long now=SystemClock.uptimeMillis();
        long due=preview.due(now);
        if (consumer==null || handler!=null || finishing || paused ||
                !approach.upward(lastX,lastY)) { stopPreview(); return; }
        if (due<0) { finishPolling(now); return; }
        if (now<due) { schedulePreview(now); return; }
        try {
            Object current=getObjectField(consumer,"mInteractionHandler");
            Object state=getObjectField(consumer,"mGestureState");
            if (state==null || endTarget(state)!=null ||
                    atomicEvent(state) ||
                    (current!=null && getObjectField(current,"mGestureState")!=state)) {
                stopPreview(); return;
            }
            SwipeLift.Preview.Step step=preview.attempt(now,state,
                    topId(state),current,
                    current!=null && getBooleanField(current,"mGestureStarted"));
            if (step==SwipeLift.Preview.Step.STOP) { stopPreview(); return; }
            if (step==SwipeLift.Preview.Step.WAIT) { schedulePreview(now); return; }
            nextTry=now+SwipeLift.Preview.INTERVAL;
            if (!connect(current,now)) schedulePreview(now);
        } catch (Throwable failure) { fail(failure); }
    }

    // A pause can precede the running card or the remote handle, and a
    // stationary finger may not deliver another MOVE. Retry only briefly.
    private void retryAttach() {
        if (consumer==null || handler!=null || !paused || finishing) return;
        try {
            Object current=getObjectField(consumer,"mInteractionHandler");
            if (current!=null && getBooleanField(current,"mHasMotionEverBeenPaused") &&
                    !connect(current,SystemClock.uptimeMillis()) && ++retries<8)
                main.postDelayed(retry,24);
        } catch (Throwable failure) { fail(failure); }
    }

    private boolean connect(Object current,long time) {
        return connect(current,time,null);
    }

    private boolean connect(Object current,long time,MotionEvent batch) {
        View grid=(View)getObjectField(current,"mRecentsView");
        if (grid==null || !grid.isAttachedToWindow()) return false;
        View host=grid.getRootView();
        boolean rising=approach.sample(lastX,lastY,host.getWidth(),host.getHeight(),
                host.getResources().getDisplayMetrics().density,time-down);
        if (!paused && !rising) return false;
        long wait=!paused && lastY>=host.getHeight()*.5f && approach.fastRise(lastX,lastY)
                ? preview.fadeWait(time) : 0;
        if (!attach(current,wait)) return false;
        main.removeCallbacks(retry);
        update(time,false,batch);
        stopPreview();
        return true;
    }

    private void update(long time,boolean up,MotionEvent batch) {
        boolean greenLeft=QUICK_GUIDE && signalled && lift.leftTarget() && hint.readyFor(0);
        if (up) {
            lift.pause(getBooleanField(handler,"mIsMotionPaused"));
            boolean close=hint.nearDock(lift);
            boolean covered=close && hint.covers(lift,lastX,lastY);
            boolean sampled=lift.hasColumnSample();
            lift.releaseAt(lastX,lastY,time,close,covered,greenLeft);
            // Retain either side's receipt across UP. The host still
            // decides whether to settle, restore the grid or cancel.
            boolean shortTrip=lift.landingMs()==SwipeLift.SHORT_MS;
            boolean green=signalled && hint.readyFor(lift.corner);
            int gate=-1;
            boolean heldLeft=greenLeft && green && (rotation==0 || rotation==1) && lift.leftTarget();
            if ((shortTrip || heldLeft || (QUICK_GUIDE && green && lift.rightReach())) &&
                    root!=null && root.getDisplay()!=null && root.getDisplay().getRotation()==rotation) {
                float hz=root.getDisplay().getRefreshRate();
                if (shortTrip && covered) lift.paceEdge(rotation,hz,SystemClock.uptimeMillis());
                if (QUICK_GUIDE) {
                    float speed=android.animation.ValueAnimator.getDurationScale();
                    if (shortTrip && lift.leftTarget()) {
                        lift.paceLeft(rotation,hz,speed,green);
                        lift.tuneLeft(SystemClock.uptimeMillis());
                    } else if (shortTrip) {
                        lift.paceReach(rotation,hz,speed);
                        lift.tuneReach(SystemClock.uptimeMillis(),green);
                    } else if (heldLeft) gate=lift.paceHeldLeft(rotation,hz,speed,SystemClock.uptimeMillis(),green);
                    else lift.paceHeldReach(rotation,hz,speed,SystemClock.uptimeMillis(),green);
                }
            }
            if (!lift.live()) { clear(); return; }
            // Trace only the decision. Formatting a diagnostic record here
            // delays Quickstep's first opportunity to submit the release.
            if (android.os.Trace.isEnabled()) {
                android.os.Trace.setCounter("PadFlow.liftDrop",lift.corner);
                android.os.Trace.setCounter("PadFlow.liftBlocks",lift.releaseBlocks());
                android.os.Trace.setCounter("PadFlow.liftProof",lift.releaseProof());
                android.os.Trace.setCounter("PadFlow.liftGreen",green ? 1 : 0);
                if (heldLeft && !shortTrip && rotation==1)
                    android.os.Trace.setCounter("PadFlow.wideLeftMs",gate==0 ? lift.landingMs() : -Math.abs(gate));
                if (heldLeft && !shortTrip && rotation==0) {
                    android.os.Trace.setCounter("PadFlow.heldGate",gate);
                    android.os.Trace.setCounter("PadFlow.heldLeft",lift.retainedHeldPoint() ? 2 :
                            lift.heldUpright() ? 1 : 0);
                }
                if (lift.columnSeam()) android.os.Trace.setCounter("PadFlow.columnSeam",1);
                if (lift.rightSeam()) android.os.Trace.setCounter("PadFlow.rightSeam",1);
                if (rotation==0 && lift.leftTarget())
                    android.os.Trace.setCounter("PadFlow.leftGrip",lift.retainedLeftGrip()
                            ? (sampled ? 2 : 1) : (sampled ? -1 : 0));
            }
            // Do not force a second grid scan for an unchanged ready pose.
            // The host's accepted target still forces a fresh collection.
            shadePeers(gridAlpha(green),false);
            greenReach=green && shortTrip;
            confirmedLeft=green && greenLeft && lift.leftTarget();
            confirmedHeldRight=green && !shortTrip && lift.rightReach() &&
                    (rotation==1 || (rotation==0 && lift.heldUpright()));
            releaseGeneration=RemoteDock.generation();
            finishing=true;
            consumer=null;
            hint.release(lastX,lastY,lift);
            stopTracking();
            main.removeCallbacks(idle);
            main.postDelayed(idle,1550);
            return;
        }
        // A handler retry reuses the last MOVE. A live callback has its own
        // event time even after attachment cleared the polling state.
        long sample=batch!=null ? time : preview.lastMove();
        boolean change=lift.move(lastX,lastY,time,sample,greenLeft);
        if (!lift.live()) { clear(); return; }
        if (change) {
            releasedEdge=null;
            signalled=false;
            main.removeCallbacks(dwell);
            if (lift.corner>=0) main.postAtTime(dwell,time+lift.dwellMs());
        }
        // Read this MOVE's physical sample before scheduling its one
        // quiet check. Host-only attachment has no batch to borrow.
        if (batch!=null) noteBatch(batch,time);
        trackStill();
        trackGuide();
        shadePeers(gridAlpha(signalled),false);
        hint.point(lastX,lastY,lift,signalled);
        if (lift.mix>0 || wasFollowing) {
            wasFollowing=lift.mix>0;
            dirty=true;
            if (!posted) { posted=true; root.postOnAnimation(redraw); }
        }
    }

    private boolean attach(Object current,long wait) {
        if (getBooleanField(current,"mIsSwipeForSplit") ||
                getBooleanField(current,"mContinuingLastGesture")) return false;
        gesture=getObjectField(current,"mGestureState");
        if ((boolean)callMethod(gesture,"isTrackpadGesture") || endTarget(gesture)!=null)
            return false;
        Object[] handles=(Object[])getObjectField(current,"mRemoteTargetHandles");
        if (handles==null || handles.length!=1 || handles[0]==null) return false;
        overview=(View)getObjectField(current,"mRecentsView");
        if (overview==null || !overview.isAttachedToWindow() || overview.getDisplay().getDisplayId()!=0 ||
                splitSelection(overview) || OverviewEntry.isModal(overview))
            return false;
        root=overview.getRootView();
        task=topId(gesture);
        card=(FrameLayout)runningCard(overview);
        chip=OverviewEntry.swipeChip(card,task);
        if (chip==null) return false;
        Object candidate=callMethod(handles[0],"getTaskViewSimulator");
        Object state=callMethod(candidate,"getOrientationState");
        rotation=root.getDisplay().getRotation();
        if (rotation!=(int)callMethod(state,"getDisplayRotation") ||
                rotation!=(int)callMethod(state,"getRecentsActivityRotation")) return false;
        if (!lift.begin(task,root.getWidth(),root.getHeight(),
                root.getResources().getDisplayMetrics().density,
                approach.crossed ? approach.x : lastX,approach.crossed ? approach.y : lastY)) return false;
        if (QUICK_GUIDE) lift.reachable(approach.downX,down);
        lift.pause(getBooleanField(current,"mIsMotionPaused"));
        matrix=(Matrix)getObjectField(candidate,"mMatrix");
        crop=(Rect)getObjectField(candidate,"mTmpCropRect");
        simulator=candidate;
        handler=current;
        hint.show(root,lift,wait);
        shown=true;
        dirty=true; posted=true;
        root.postOnAnimation(redraw);
        return true;
    }

    private boolean valid() {
        return root!=null && root.isAttachedToWindow() && root==overview.getRootView() &&
                root.getWidth()==lift.width && root.getHeight()==lift.height &&
                root.getDisplay().getRotation()==rotation && card.isAttachedToWindow() &&
                chip.getParent()==card;
    }

    private final Runnable openingFrame=this::openFrame;

    // Host settling may not submit a new live transform on its first tick.
    // Request the ordinary host update only, never write a leash here.
    private void openFrame() {
        if (!finishing || handler==null) return;
        long frame=android.view.animation.AnimationUtils.currentAnimationTimeMillis();
        boolean request=lift.needsOpeningFrame(task,frame);
        if (!request && (!greenReach || rotation!=1 ||
                !lift.staleOpening(task,frame,SystemClock.uptimeMillis()))) return;
        try {
            if (releaseGeneration!=RemoteDock.generation() || !sameRelease() ||
                    topId(gesture)!=task ||
                    android.animation.ValueAnimator.getDurationScale()!=1 ||
                    getObjectField(handler,"mRecentsAnimationController")==null ||
                    getObjectField(handler,"mRecentsAnimationController")!=
                            getObjectField(overview,"mRecentsAnimationController")) return;
            if (!request) {
                int credit=lift.openingCredit(task,frame,SystemClock.uptimeMillis());
                if (credit>0 && android.os.Trace.isEnabled())
                    android.os.Trace.setCounter("PadFlow.openCredit",credit);
                return;
            }
            callMethod(handler,"applyScrollAndTransform");
            if (android.os.Trace.isEnabled()) android.os.Trace.setCounter("PadFlow.openFrame",1);
        } catch (RuntimeException | LinkageError unsupported) { ShellEntry.report(unsupported); }
    }

    private void redraw() {
        posted=false;
        if (handler==null || finishing || !dirty) return;
        try {
            if (!valid()) { clear(); return; }
            dirty=false;
            // A horizontal move may not change Quickstep's vertical displacement.
            // Only request a frame when the host didn't already submit the sample.
            callMethod(handler,"applyScrollAndTransform");
        } catch (Throwable e) { fail(e); }
    }

    private android.view.ViewTreeObserver frameOwner;
    private Runnable frameReady;

    // One opportunity per release, not a second completion barrier. A
    // missing or late commit leaves Quickstep's normal settle untouched.
    private void waitForFrame(boolean reach) {
        if (reach && android.os.Trace.isEnabled()) android.os.Trace.setCounter("PadFlow.landCover",1);
        overlapQueued=true;
        if (root==null || !root.isAttachedToWindow() || !root.isHardwareAccelerated()) return;
        android.view.ViewTreeObserver observer=root.getViewTreeObserver();
        if (!observer.isAlive()) return;
        frameOwner=observer;
        frameReady=new Runnable() {
            @Override public void run() {
                if (Looper.myLooper()!=main.getLooper() || frameReady!=this) return;
                frameOwner=null;
                frameReady=null;
                if (attempted) return;
                long now=SystemClock.uptimeMillis();
                if (reach) {
                    if (android.os.Trace.isEnabled()) android.os.Trace.setCounter("PadFlow.landCover",2);
                    if (!lift.canCommitReach(task,now) || root==null || !root.isAttachedToWindow()) return;
                    // A frame commit is not a display fence. Leave the next
                    // launcher traversal free to submit its final tile write.
                    root.postOnAnimation(afterCommit);
                } else if (lift.canStartCover(task,now,lastCoverMs)) main.post(overlap);
            }
        };
        try {
            observer.registerFrameCommitCallback(frameReady);
        } catch (RuntimeException unavailable) {
            frameOwner=null;
            frameReady=null;
        }
    }

    private final Runnable afterCommit=this::afterCommit;

    private void afterCommit() {
        if (attempted || !greenReach || !lift.canCommitReach(task,SystemClock.uptimeMillis())) return;
        android.os.Message wake=android.os.Message.obtain(main,overlap);
        wake.setAsynchronous(true);
        main.sendMessage(wake);
    }

    private void cancelFrame() {
        if (greenReach && overlapQueued && root!=null) root.removeCallbacks(afterCommit);
        if (frameReady==null) return;
        Runnable callback=frameReady;
        android.view.ViewTreeObserver observer=frameOwner;
        frameReady=null;
        frameOwner=null;
        try {
            if (observer.isAlive()) observer.unregisterFrameCommitCallback(callback);
        } catch (RuntimeException unavailable) { /* stale identity is inert */ }
    }

    // Outside the simulator's transaction and never from an input hook.
    // A missed opportunity leaves the ordinary post-settle path intact.
    private void overlap() {
        long now=SystemClock.uptimeMillis();
        if (!finishing || handler==null || attempted ||
                coverGeneration!=RemoteDock.generation()) return;
        boolean reach=greenReach && lift.canCommitReach(task,now);
        if (!reach && !lift.canOverlap(task,now)) return;
        if (!reach && !lift.canStartCover(task,now,lastCoverMs)) {
            // The queue consumed the remaining budget. A later projected
            // frame can retry, but never loop by reposting this callback.
            overlapQueued=false;
            return;
        }
        try {
            if (!sameRelease() || topId(gesture)!=task ||
                    callMethod(overview,"getTaskViewByTaskId",task)!=card ||
                    android.animation.ValueAnimator.getDurationScale()!=1 ||
                    getObjectField(handler,"mRecentsAnimationController")!=
                            getObjectField(overview,"mRecentsAnimationController")) return;
            if (!startup.canPrepare(QUICK_GUIDE,false,attempted) ||
                    (reach && getObjectField(handler,"mRecentsAnimationController")==null)) return;
            prepare(now,true);
        } catch (Throwable error) {
            if (preparation!=null) fail(error);
            else snapshot.reset();
        }
    }

    private void prepare(long now,boolean earlyCover) {
        attempted=!earlyCover;
        if (!lift.canBridge(task) || !chip.canPrepare(task,overview) ||
                runningCard(overview)!=card) return;
        Object controller=getObjectField(overview,"mRecentsAnimationController");
        if (controller==null) return;
        snapshot.watch(chip,task,lift.corner);
        if (chip.snapshot!=snapshot) return;
        if (!snapshot.canPrepare()) { snapshot.reset(); return; }
        preparingController=controller;
        LiftBarrier receipt=new LiftBarrier(task,lift.corner,RemoteDock.generation(),now);
        preparation=receipt;
        attempted=true;
        awaitingSettle=earlyCover;
        // Start only the launcher's static switch. Wait for both its actual
        // postFrameDrawn callback and gesture release, in either order.
        ShellEntry.liftPhase(2);
        Runnable drawn=()->{
            ShellEntry.liftPhase(3);
            receipt.run();
            scheduleCheck(receipt);
        };
        if (drawHook && observeLanding()) snapshot.observeDraw(drawn);
        if (earlyCover || !snapshot.queueSwitch(overview,drawn))
            callMethod(overview,"switchToScreenshot",drawn);
        receipt.submitted(SystemClock.uptimeMillis());
        // Only the ordinary path is already inside check(). An early
        // switch must never remove a reentrant settle notification.
        if (!earlyCover) main.removeCallbacks(check);
    }

    // Neither callback can open a task directly. Queue a full revalidation
    // outside the host's callbacks and coalesce with the animation poll.
    private void scheduleCheck(LiftBarrier receipt) {
        if (Looper.myLooper()!=main.getLooper() || preparation!=receipt || awaitingSettle) return;
        root.removeCallbacks(check);
        main.removeCallbacks(check);
        android.os.Message next=android.os.Message.obtain(main,check);
        if (QUICK_GUIDE && observeLanding()) next.setAsynchronous(true);
        main.sendMessage(next);
    }

    private void watchAlignment(LiftBarrier receipt) {
        snapshot.afterAlignment(()->{
            if (Looper.myLooper()==main.getLooper() && receipt.wake(preparation))
                scheduleCheck(receipt);
        });
    }

    // A visible drop target is not a launch receipt. On a cold launcher
    // distinguish pre-launch rejection stages without logging task details.
    private void reject(String reason) {
        if (lift.corner>=0 && rejections++<14) android.util.Log.d("PadFlowLift","drop stopped: "+reason);
        clear();
    }

    private void check() {
        waitingForEnd=false;
        if (handler==null || lift.handingOff() || awaitingSettle) return;
        try {
            long now=SystemClock.uptimeMillis();
            if (!valid()) { reject("host"); return; }
            if (now-bindTime>550) { reject("timeout"); return; }
            if (endTarget(gesture)!=recentsTarget ||
                    topId(gesture)!=task) { reject("target"); return; }
            if (callMethod(overview,"getTaskViewByTaskId",task)!=card ||
                    !OverviewEntry.sameTask(card,task)) { reject("card"); return; }
            boolean serial=startup.serial(QUICK_GUIDE) || lift.waitForLanding();
            if (serial && (!LiftBarrier.Startup.current(releaseGeneration,RemoteDock.generation(),
                    serialController,getObjectField(overview,"mRecentsAnimationController")) ||
                    !sameRelease())) { reject("serial owner"); return; }
            boolean ready=preparation==null && chip.swipeReady(task);
            if (startup.canPrepare(QUICK_GUIDE,ready,attempted)) {
                boolean solo=soloHold && drawHook;
                boolean held=rotation==1 ? lift.canStageHeldWide(task,now,rotation,solo) :
                        lift.leftTarget() ? lift.canStageHeldLeft(task,now,rotation,solo) :
                                lift.canReuseHeldRight(task,now,rotation,solo);
                // A warm short diagonal still needs its actual controller,
                // settle and draw. A cold one never borrows this shortcut.
                if (!serial) prepare(now,false);
                else if (QUICK_GUIDE && (held || lift.canStageReach(task,now) ||
                        lift.canStageLeft(task,now,rotation,greenReach)) &&
                        serialController!=null && android.animation.ValueAnimator.getDurationScale()==1 &&
                        getObjectField(handler,"mRecentsAnimationController")==serialController) {
                    if (held) {
                        // Reuse only this controller's still-pending capture.
                        // The ordinary post-draw barrier still owns the launch.
                        captureSettled=true;
                        heldCover=true;
                    }
                    prepare(now,false);
                    if (held) {
                        if (preparation==null) heldCover=captureSettled=false;
                        else if (android.os.Trace.isEnabled())
                            android.os.Trace.setCounter("PadFlow.heldStage",1);
                    }
                }
            }
            if (preparation!=null) {
                boolean owner=chip.snapshot==snapshot && runningCard(overview)==card &&
                        getObjectField(overview,"mRecentsAnimationController")==preparingController;
                LiftBarrier.State state=preparation.poll(task,lift.corner,RemoteDock.generation(),now,
                        owner,aligned,interactive);
                if (state==LiftBarrier.State.WATCH_ALIGNMENT) watchAlignment(preparation);
                if (state==LiftBarrier.State.DROP) {
                    startup.lostCover();
                    reject(chip.snapshot!=snapshot ? "cover tile" :
                            runningCard(overview)!=card ? "cover running" :
                            !owner ? "cover controller" : "cover receipt");
                    return;
                }
                ready=state==LiftBarrier.State.ACCEPT;
            }
            int destination=lift.take(task,ready,now);
            if (destination>=0) {
                OverviewEntry.Chip target=chip;
                main.removeCallbacks(idle);
                main.postDelayed(idle,560);
                LiftBarrier accepted=preparation;
                if (serial && QUICK_GUIDE && lift.fadePeers()) submittedAt=SystemClock.uptimeMillis();
                boolean launched=target.launchSwipe(task,destination,snapshot,accepted!=null);
                if (preparation!=accepted || target!=chip) return;
                if (!launched) { reject("shortcut"); return; }
                startup.submitted();
                if (accepted!=null) lastCoverMs=accepted.costMs();
                preparation=null; preparingController=null;
                if (target.snapshot!=snapshot && !liveTail()) clear();
            } else if (lift.live()) {
                waitingForEnd=serial && QUICK_GUIDE && !endWake && lift.fadePeers();
                root.postOnAnimation(check);
            }
            else clear();
        } catch (Throwable e) { fail(e); }
    }

    void interrupt(View touched) {
        if (cancelTail!=null) cancelTail.run();
        RemoteDock.clear();
        heldCard.interrupt();
        snapshot.reset();
        if (root!=null && touched.getRootView()==root && finishing) clear();
    }

    // On gesture end, clover moves the live task below Recents and
    // redraws it while the card is still at the grid position. Suppress
    // just that layer write, not blur, crop, radius or the transaction.
    // With both optional layer hints null the simulator returns before
    // setLayer. Never assign a new z-order or touch other app targets.
    private void keepLayer(Object source) {
        try {
            if (getObjectField(source,"mDrawsBelowRecents")!=Boolean.TRUE ||
                    getObjectField(source,"mDrawAboveOtherApps")!=null ||
                    releaseGeneration!=RemoteDock.generation() || !sameRelease() ||
                    getObjectField(overview,"mRecentsAnimationController")!=serialController ||
                    android.animation.ValueAnimator.getDurationScale()!=1) return;
            setObjectField(source,"mDrawsBelowRecents",null);
            keptLayer=true;
        } catch (RuntimeException | LinkageError unavailable) { /* host order */ }
    }

    private void restore() {
        if (keptLayer) {
            keptLayer=false;
            try {
                if (getObjectField(writing,"mDrawsBelowRecents")==null)
                    setObjectField(writing,"mDrawsBelowRecents",Boolean.TRUE);
            } catch (RuntimeException | LinkageError unavailable) { ShellEntry.report(unavailable); }
        }
        mask.restore();
        if (modified!=null) { modified.set(save); modified=null; writing=null; }
    }

    private void stopTracking() {
        if (guidePosted>=0) main.removeCallbacks(showGuide);
        guidePosted=-1;
        cancelStill();
        main.removeCallbacks(dwell);
        shown=false;
        if (posted) { posted=false; root.removeCallbacks(redraw); }
    }

    // Keep the host's scale, page transforms and card layout intact.
    // Drop our matrix and alpha independently if another animator takes over.
    private final class Peer implements View.OnAttachStateChangeListener {
        final View view;
        Matrix depth;
        float alpha=1;
        int width,height;
        boolean scaled;
        Peer(View v) {
            view=v;
            v.addOnAttachStateChangeListener(this);
        }
        boolean apply(float next) {
            if (view.getTransitionAlpha()!=alpha || view.getParent()!=overview ||
                    view.getAnimation()!=null || view==card) return false;
            if (alpha==0 && next==0) return true;
            int w=view.getWidth(),h=view.getHeight();
            if (alpha==next && width==w && height==h) return true;
            Matrix current=view.getAnimationMatrix();
            if (scaled ? !depth.equals(current) : current!=null) return false;
            // An invisible peer need not reset its matrix until release.
            // Keep the ownership check above even for alpha-only writes.
            if (SwipeLift.changeDepth(alpha,next,width!=w || height!=h || !scaled)) {
                float scale=SwipeLift.peerScale(next);
                if (scale<1 && w>0 && h>0) {
                    if (depth==null) depth=new Matrix();
                    depth.setScale(scale,scale,w*.5f,h*.5f);
                    view.setAnimationMatrix(depth);
                    scaled=true;
                } else if (scaled) {
                    view.setAnimationMatrix(null);
                    scaled=false;
                }
            }
            // Hidden frames retain the previous matrix. Keep its actual
            // dimensions too, so retreat after resize recomputes the pivot.
            if (next!=0) { width=w; height=h; }
            view.setTransitionAlpha(next);
            if (next==0 && alpha!=0 && view.getClass()==groupedPeer &&
                    android.os.Trace.isEnabled() && view.getTransitionAlpha()==0)
                android.os.Trace.setCounter("PadFlow.groupHidden",1);
            alpha=next;
            return true;
        }
        void release() {
            view.removeOnAttachStateChangeListener(this);
            if (scaled && depth.equals(view.getAnimationMatrix())) view.setAnimationMatrix(null);
            if (alpha!=1 && view.getTransitionAlpha()==alpha) view.setTransitionAlpha(1);
        }
        @Override public void onViewAttachedToWindow(View v) {}
        @Override public void onViewDetachedFromWindow(View v) {
            if (peers.remove(this)) release();
            collectPeers=true;
        }
    }

    private Class<?> groupedPeer,desktopPeer;
    private final java.util.ArrayList<Peer> peers=new java.util.ArrayList<>();
    private final java.util.ArrayList<View> relinquished=new java.util.ArrayList<>();
    private final android.view.ViewTreeObserver.OnPreDrawListener peerDraw=this::drawPeers;
    private android.view.ViewTreeObserver peerOwner;
    private float peerAlpha=1;
    private boolean collectPeers,awaitingApproach;
    private int previewCorner=-1;
    private static final int NEAR_GRID=-2;
    // View.postInvalidateDelayed cannot retract a stale full-grid redraw.
    // Keep only our own message, using the original absolute uptime.
    private final SwipeLift.GridExpiry gridExpiry=new SwipeLift.GridExpiry() {
        @Override boolean post(long deadline) {
            boolean queued=main.postAtTime(this,deadline);
            if (android.os.Trace.isEnabled()) android.os.Trace.setCounter("PadFlow.nearWake",queued ? 1 : -1);
            return queued;
        }
        @Override void remove() {
            main.removeCallbacks(this);
            if (android.os.Trace.isEnabled()) android.os.Trace.setCounter("PadFlow.nearWake",2);
        }
        @Override void redraw() {
            if (previewCorner!=NEAR_GRID || peerOwner==null || overview==null) return;
            overview.invalidate();
            if (android.os.Trace.isEnabled()) android.os.Trace.setCounter("PadFlow.nearWake",3);
        }
    };
    private int childCount;

    private float gridAlpha(boolean confirmed) {
        return lift.peerAlpha(confirmed,QUICK_GUIDE ? rotation : -1,peerAlpha==0);
    }

    // One receipt per transition, not a list of cards or applications.
    private boolean gridQuiet,traceSharedGrid;
    private void noteGrid(boolean hidden) {
        if (gridQuiet==hidden) return;
        gridQuiet=hidden;
        if (android.os.Trace.isEnabled())
            android.os.Trace.setCounter("PadFlow.peerGrid",hidden ? (finishing ? 2 : 1) : 0);
    }

    // Many MOVE events can arrive before one traversal. Only draw the
    // latest depth; cancellation restores the original views immediately.
    private void shadePeers(float alpha,boolean refresh) {
        awaitingApproach=false;
        if (alpha==1) { restorePeers(); return; }
        if (!(overview instanceof android.view.ViewGroup)) return;
        if (peerOwner==null) {
            android.view.ViewTreeObserver tree=overview.getViewTreeObserver();
            if (!tree.isAlive()) return;
            peerOwner=tree;
            tree.addOnPreDrawListener(peerDraw);
            collectPeers=true;
        }
        // The accepted target still gets a complete scan. Do not dirty
        // the entire RecentsView solely to schedule a second traversal.
        // A confirmed hold has the same pending landing draw. Do not
        // promote it to greenReach: that also controls early handoff.
        boolean join=refresh && QUICK_GUIDE && endScope!=null &&
                (greenReach || (lift.heldUpright() && (confirmedLeft || confirmedHeldRight))) &&
                !collectPeers && peerOwner.isAlive() && peerOwner==root.getViewTreeObserver() &&
                lift.shareGridDraw(task,rotation,peerAlpha,alpha,gridQuiet,hint.awaitingLandingDraw(root)) &&
                (rotation!=1 || (greenReach && quiet && !gridLost && cutGrid==overview &&
                        hiddenSide==lift.corner && lift.cutOverview(task,rotation,writtenSide,hiddenSide) &&
                        overview.getTransitionAlpha()==0 && overview.getAnimation()==null));
        collectPeers|=refresh;
        if (join) {
            if (android.os.Trace.isEnabled()) {
                traceSharedGrid=true;
                android.os.Trace.setCounter("PadFlow.gridJoin",1);
            }
        } else if (alpha!=peerAlpha || refresh) overview.invalidate();
        peerAlpha=alpha;
    }

    // RecentsView.setContentAlpha touches the running task as well. Hide
    // only its independent chrome, including the launcher-owned scrim.
    // Transition alpha is separate from the host's animated View alpha.
    private final View[] chrome=new View[5];
    private boolean quiet;
    private int observedChrome;

    private void bindChrome(int index,Object owner,String field) {
        try {
            if (!(getObjectField(owner,field) instanceof View v) || v==card || v==overview ||
                    v.getRootView()!=root || !v.isAttachedToWindow() || v.getAnimation()!=null ||
                    v.getTransitionAlpha()!=1) return;
            if (index==4 && !v.getClass().getName().equals("com.android.launcher3.views.ScrimView")) return;
            chrome[index]=v;
            v.setTransitionAlpha(0);
        } catch (RuntimeException | LinkageError missing) { /* optional host control */ }
    }

    private void quietChrome(boolean hide) {
        if (hide==quiet) return;
        if (hide) {
            if (splitSelection(overview) || OverviewEntry.isModal(overview)) return;
            quiet=true;
            bindChrome(0,overview,"mActionsView");
            bindChrome(1,overview,"mClearAllButton");
            bindChrome(2,overview,"mAddDesktopButton");
            bindChrome(3,overview,"mEmptyRecentsMessageView");
            try { bindChrome(4,callMethod(card,"getContainer"),"mScrimView"); }
            catch (RuntimeException | LinkageError missing) { /* no launcher scrim */ }
        } else {
            for (int i=0;i<chrome.length;i++) {
                View v=chrome[i];
                chrome[i]=null;
                if (v!=null && v.getTransitionAlpha()==0) v.setTransitionAlpha(1);
            }
            quiet=false;
            observedChrome=0;
        }
        if (android.os.Trace.isEnabled()) android.os.Trace.setCounter("PadFlow.chromeGate",hide ? 1 : 0);
    }

    private void traceChrome() {
        if (!quiet || !android.os.Trace.isEnabled()) return;
        int bits=0;
        for (int i=0;i<chrome.length;i++) {
            View v=chrome[i];
            if (v!=null && v.isShown() && v.getAlpha()>0 && v.getWidth()>0 && v.getHeight()>0 &&
                    v.getTransitionAlpha()==0) bits|=1<<i;
        }
        if (bits!=observedChrome) android.os.Trace.setCounter("PadFlow.chromeMask",observedChrome=bits);
    }

    // The live leash and the pinned thumbnail are outside RecentsView.
    // Suppress the complete container, including its own drawing and children
    // attached after the peer scan. Do not stop the pager or live-tile callbacks.
    private View cutGrid;
    private int writtenSide=-1,hiddenSide=-1;
    private boolean cardRevealed,gridLost,cutObserved;

    // The MOVE attaching the simulator may be the last MOVE. Before the first
    // real crop, peerAlpha is still 1, so no pre-draw observer may exist yet.
    // Hide only the launcher grid, not the live surface or the gesture owner.
    private void joinProjectedGrid() {
        if (cutGrid!=null || gridLost || cardRevealed || signalled || !shown ||
                consumer==null || handler==null) return;
        boolean approach=writtenSide<0;
        if (approach) {
            if (peerOwner!=null || !lift.joinApproach(task,rotation,writtenSide,
                    SystemClock.uptimeMillis())) return;
        } else if (!lift.joinProjection(task,rotation,writtenSide)) return;
        try {
            if (!valid() || card.getParent()!=overview ||
                    getObjectField(consumer,"mInteractionHandler")!=handler ||
                    endTarget(gesture)!=null || topId(gesture)!=task ||
                    splitSelection(overview) || OverviewEntry.isModal(overview) ||
                    overview.getAnimation()!=null || overview.getTransitionAlpha()!=1) return;
            boolean first=peerOwner==null;
            if (first) shadePeers(gridAlpha(false),false);
            if (peerOwner==null || !peerOwner.isAlive() ||
                    peerOwner!=root.getViewTreeObserver()) return;
            // No corner yet. drawPeers must recheck the host and the
            // absolute deadline before changing any view or arming expiry.
            if (approach) {
                awaitingApproach=true;
                if (android.os.Trace.isEnabled()) android.os.Trace.setCounter("PadFlow.nearJoin",1);
                return;
            }
            quietChrome(true);
            if (!quiet) return;
            cutGrid(overview,true,false);
            if (cutGrid==overview && android.os.Trace.isEnabled())
                android.os.Trace.setCounter("PadFlow.projectionJoin",first ? 1 : 2);
        } catch (RuntimeException | LinkageError failure) {
            restorePeers();
            ShellEntry.report(failure);
        }
    }

    private void revealCard() {
        if (!finishing || chip==null || chip.snapshot!=snapshot) return;
        if (quiet && !gridLost && (cutGrid==overview || cardRevealed) &&
                overview.getTransitionAlpha()==(cutGrid==null ? 1 : 0) &&
                overview.getAnimation()==null) {
            if (cutGrid==overview && QUICK_GUIDE && snapshot.stageFace()) {
                // Only the tile was exposed. Keep the pager cut if a
                // serial rebase drops this tile before its replacement.
                cardRevealed=false;
                if (android.os.Trace.isEnabled())
                    android.os.Trace.setCounter("PadFlow.overviewFace",1);
                return;
            }
            boolean clipped=snapshot.restrictGrid(overview);
            if (android.os.Trace.isEnabled())
                android.os.Trace.setCounter("PadFlow.overviewClip",clipped ? 1 : 0);
        }
        cardRevealed=true;
        releaseGrid(2);
    }

    // A pre-draw listener later in the same traversal can relinquish
    // the static card. Cut the parent BEFORE its aperture is removed.
    private void retireCard() {
        if (!QUICK_GUIDE || !finishing || !cardRevealed || !quiet || gridLost ||
                cutGrid!=null || chip==null || chip.snapshot!=snapshot ||
                !lift.handingOff() || !lift.canBridge(task) || !sameRelease() ||
                card.getParent()!=overview || overview.getTransitionAlpha()!=1 ||
                overview.getAnimation()!=null || !LiftBarrier.serialGap(submittedAt,
                    SystemClock.uptimeMillis(),releaseGeneration,RemoteDock.generation(),
                    serialController,getObjectField(overview,"mRecentsAnimationController"),
                    task,topId(gesture))) return;
        cardRevealed=false;
        cutGrid(overview,true,true);
    }

    private void releaseGrid(int reason) {
        View v=cutGrid;
        if (v==null) return;
        snapshot.discardStage();
        cutGrid=null;
        hiddenSide=-1;
        cutObserved=false;
        if (v.getTransitionAlpha()==0) v.setTransitionAlpha(1);
        else gridLost=true;
        if (android.os.Trace.isEnabled())
            android.os.Trace.setCounter("PadFlow.overviewRestore",gridLost ? -1 : reason);
    }

    private void cutGrid(View grid,boolean hide,boolean preDraw) {
        if (cutGrid!=null && (cutGrid!=grid || grid.getTransitionAlpha()!=0 ||
                grid.getAnimation()!=null)) gridLost=true;
        if (!hide || gridLost) { releaseGrid(1); return; }
        if (cutGrid==null) {
            if (grid.getAnimation()!=null || grid.getTransitionAlpha()!=1 ||
                    !grid.isAttachedToWindow() || grid.getRootView()!=root) return;
            cutGrid=grid;
            grid.setTransitionAlpha(0);
            if (android.os.Trace.isEnabled())
                android.os.Trace.setCounter("PadFlow.overviewCut",cardRevealed ? 3 : finishing ? 2 : 1);
        }
        hiddenSide=lift.corner;
        if (preDraw && !cutObserved && android.os.Trace.isEnabled() && grid.isShown() &&
                grid.getAlpha()>0 && grid.getTransitionAlpha()==0) {
            cutObserved=true;
            android.os.Trace.setCounter("PadFlow.overviewDraw",cardRevealed ? 3 : finishing ? 2 : 1);
        }
    }

    private boolean drawPeers() {
        if (peerOwner==null) return true;
        try {
            if (!valid() || !(overview instanceof android.view.ViewGroup grid) ||
                    card.getParent()!=grid) {
                restorePeers();
                return true;
            }
            // Once Quickstep owns an invisible pager, stop walking its
            // children. Keep the pinned tile and its input channel alive;
            // the usual timeout still owns the rest of the swipe state.
            if (QUICK_GUIDE && finishing && quiet && !gridLost && !cardRevealed &&
                    cutGrid==grid && grid.getTransitionAlpha()==0 &&
                    chip.snapshot==snapshot && snapshot.gridIdle(grid)) {
                restorePeers();
                if (android.os.Trace.isEnabled()) android.os.Trace.setCounter("PadFlow.gridIdle",1);
                return true;
            }
            // Do not turn a reversible preview into a receipt for UP.
            // Keep peerAlpha owned by the normal gesture/settle path.
            boolean eligible=QUICK_GUIDE && !finishing && !signalled && shown && consumer!=null;
            long now=eligible && (lift.corner<0 || rotation==0 || previewCorner==NEAR_GRID)
                    ? SystemClock.uptimeMillis() : 0;
            long near=now!=0 && lift.corner<0 ? lift.nearGridUntil(rotation,now) : 0;
            if (eligible && previewCorner==NEAR_GRID && near==0) {
                near=lift.carryGridUntil(rotation,now);
                if (near>0 && android.os.Trace.isEnabled())
                    android.os.Trace.setCounter("PadFlow.gridCarry",near-now);
            }
            boolean preview=near>0 || (eligible && lift.previewGrid(rotation,previewCorner,now));
            if (QUICK_GUIDE) {
                boolean cut=(!cardRevealed || snapshot.inOverlay()) &&
                        lift.cutOverview(task,rotation,writtenSide,hiddenSide);
                // Both clover orientations can present the compact task one
                // display before the launcher buffer. The existing 48 ms
                // approach gate also checks the calibrated lane and crop.
                // Do not use this visual lead as release evidence.
                boolean lead=!cut && near>0 && writtenSide<0 &&
                        !cardRevealed && !gridLost && handler!=null &&
                        getObjectField(consumer,"mInteractionHandler")==handler &&
                        endTarget(gesture)==null && topId(gesture)==task;
                // A rejected write or expired first crop has no prior fade
                // to resume. Do not dim the pager on a stale registration.
                if ((awaitingApproach || near>0) && !cut && !lead) {
                    restorePeers();
                    return true;
                }
                quietChrome(cut || preview || lift.quietChrome(signalled));
                cutGrid(grid,quiet && (cut || lead),true);
                if (awaitingApproach && cutGrid!=grid) {
                    restorePeers();
                    return true;
                }
                awaitingApproach=false;
                if (lead) hiddenSide=-1;
                preview&=quiet;
                traceChrome();
            }
            // The first approach scan can run while RecentsView is still
            // invisible. Visibility does not change getChildCount(). Refresh
            // once on entering the compact preview, not on every frame.
            int nextPreview=!preview ? -1 : near>0 ? NEAR_GRID : lift.corner;
            if (nextPreview!=previewCorner) {
                // No new scan on promotion: the same cards are already
                // hidden. Invalidate once at expiry if the finger stops
                // short. Promotion or reversal already has this traversal.
                if (nextPreview==NEAR_GRID) {
                    if (!gridExpiry.arm(near)) overview.postInvalidateDelayed(near-now);
                    if (android.os.Trace.isEnabled()) {
                        android.os.Trace.setCounter("PadFlow.nearAttach",lift.nearAttachDelay());
                        android.os.Trace.setCounter("PadFlow.nearRemaining",near-now);
                    }
                } else if (previewCorner==NEAR_GRID) gridExpiry.cancel();
                collectPeers|=preview && previewCorner!=NEAR_GRID;
                if (android.os.Trace.isEnabled()) {
                    if (nextPreview==NEAR_GRID || previewCorner==NEAR_GRID)
                        android.os.Trace.setCounter("PadFlow.nearGrid",nextPreview==NEAR_GRID ? 1 : 0);
                    if (previewCorner==-1 || nextPreview==-1)
                        android.os.Trace.setCounter("PadFlow.gridPreview",preview ? 1 : 0);
                }
                previewCorner=nextPreview;
            }
            // The last live tile can arrive between the ready signal and
            // this traversal. Never schedule an extra traversal for it.
            if (!finishing && signalled && QUICK_GUIDE)
                peerAlpha=gridAlpha(true);
            float drawAlpha=preview || cutGrid!=null ? 0 : peerAlpha;
            for (int i=peers.size()-1;i>=0;i--) {
                Peer peer=peers.get(i);
                if (!peer.apply(drawAlpha)) {
                    relinquished.add(peer.view);
                    peers.remove(i);
                    peer.release();
                }
            }
            if (collectPeers || childCount!=grid.getChildCount()) {
                collectPeers=false;
                childCount=grid.getChildCount();
                int scan=0;
                for (int i=0;i<childCount;i++) {
                    View v=grid.getChildAt(i);
                    if (v==card || !SwipeLift.peerType(card.getClass(),v.getClass(),groupedPeer,desktopPeer))
                        continue;
                    // On acceptance the preview's hidden peers are usually
                    // still here. Reject them before walking their ancestors.
                    // During preview retain the complete visibility census.
                    boolean available=v.getTransitionAlpha()==1;
                    if (!preview && !available) continue;
                    boolean visible=v.isShown();
                    scan|=visible ? 1 : 2;
                    // isShown includes all ancestors. A laid-out card can
                    // become visible with the grid without another attach.
                    // Prime only the transition alpha; never change host
                    // visibility or take an animated/relinquished view.
                    if (!visible && !(preview && v.isAttachedToWindow() && v.isLaidOut() &&
                            v.getVisibility()!=View.GONE && v.getWidth()>0 && v.getHeight()>0))
                        continue;
                    if (!available || v.getAnimation()!=null ||
                            relinquished.contains(v)) continue;
                    // RenderNode allocates even when returning null. Peer.apply
                    // checks ownership after listener registration, before any write.
                    Peer peer=new Peer(v);
                    if (peer.apply(drawAlpha)) {
                        peers.add(peer);
                        if (!visible) scan|=4;
                        if (v.getClass()!=card.getClass() && android.os.Trace.isEnabled())
                            android.os.Trace.setCounter("PadFlow.groupPeer",v.getClass()==groupedPeer ? 1 : 2);
                    }
                    else peer.release();
                }
                if (preview && android.os.Trace.isEnabled())
                    android.os.Trace.setCounter("PadFlow.gridScan",scan);
                if (traceSharedGrid) {
                    traceSharedGrid=false;
                    android.os.Trace.setCounter("PadFlow.gridJoin",drawAlpha==0 ? 2 : -1);
                }
            }
            if (drawAlpha!=0 || peers.isEmpty()) noteGrid(false);
            else if (!gridQuiet && peers.get(0).view.getTransitionAlpha()==0) noteGrid(true);
        } catch (RuntimeException | LinkageError failure) {
            restorePeers();
            ShellEntry.report(failure);
        }
        return true;
    }

    private void restorePeers() {
        awaitingApproach=false;
        gridExpiry.cancel();
        traceSharedGrid=false;
        previewCorner=-1;
        snapshot.releaseGrid();
        releaseGrid(1);
        quietChrome(false);
        if (peerOwner==null) return;
        if (peerOwner.isAlive()) peerOwner.removeOnPreDrawListener(peerDraw);
        peerOwner=null;
        for (int i=0;i<peers.size();i++) peers.get(i).release();
        peers.clear();
        relinquished.clear();
        peerAlpha=1;
        noteGrid(false);
    }

    private void clear() {
        endStack();
        if (insets.waiting()) drainInsets(4);
        if (insets.active()) flushInsets();
        restorePeers();
        writtenSide=-1;
        cardRevealed=gridLost=false;
        submittedAt=-1;
        waitingForEnd=endWake=false;
        cancelFrame();
        restoreButtons();
        forgetSnap();
        if (overlapQueued) main.removeCallbacks(overlap);
        captureSettled=greenReach=confirmedLeft=overlapQueued=awaitingSettle=false;
        soloHold=heldCover=confirmedHeldRight=false;
        releasedEdge=null;
        if (preparation!=null) snapshot.reset();
        preparation=null; preparingController=null; serialController=null; attempted=false;
        main.removeCallbacks(idle);
        main.removeCallbacks(check);
        stopPreview();
        main.removeCallbacks(retry);
        if (root!=null) {
            root.removeCallbacks(check);
            root.removeCallbacks(openingFrame);
        }
        stopTracking();
        hint.remove();
        restore();
        lift.clear();
        endScope=consumer=handler=gesture=simulator=tile=null;
        compactTarget=null;
        tileMatrix=null; tileCrop=null;
        root=overview=card=null;
        chip=null; matrix=null; crop=null;
        finishing=dirty=wasFollowing=paused=signalled=false;
        task=-1;
    }

    private void fail(Throwable failure) { clear(); ShellEntry.report(failure); }
}
