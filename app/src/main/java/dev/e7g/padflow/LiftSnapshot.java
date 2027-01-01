package dev.e7g.padflow;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import static de.robv.android.xposed.XposedHelpers.*;

/** Align the launcher's own static card during its required screenshot switch.
 * No bitmap access. Do not change a live tile or override another animation. */
final class LiftSnapshot implements ViewTreeObserver.OnPreDrawListener,Runnable {
    private final Matrix global=new Matrix(),inverse=new Matrix();
    private final RectF bounds=new RectF();
    private final DockCrop crop=new DockCrop();
    private final TileClip clip=new TileClip(),frame=new TileClip();
    private Object screenshotMode;
    private boolean checkedMode;
    private final float[] point=new float[2];
    private final int[] origin=new int[2];
    private OverviewEntry.Chip chip;
    private FrameLayout card;
    private View thumb,root;
    private ViewTreeObserver observer;
    private Runnable alignmentCommit;
    private Runnable finish;
    private LiftBarrier.Draw draw;

    interface CaptureOwner { boolean current(Object controller,boolean start); }
    private final CaptureOwner captureOwner;
    private Switch transfer;

    private final TileClip aperture=new TileClip();

    // The aligned card still belongs to the pager until pin(). Map its
    // actual clipped face into the pager, including the current scroll.
    // The card and its aperture must be rebased or released together.
    boolean restrictGrid(View grid) {
        if (!owns || pinned!=null || card.getParent()!=grid ||
                grid.getRootView()!=root || !frame.intact()) return false;
        global.reset();
        card.transformMatrixToGlobal(global);
        grid.transformMatrixToLocal(global);
        return aperture.enclose(grid,card,global,bounds);
    }

    void releaseGrid() {
        discardStage();
        aperture.reset();
    }

    private final Runnable revealCard,retireCard;
    boolean inOverlay() { return pinned!=null; }

    LiftSnapshot(CaptureOwner captureOwner,Runnable revealCard,Runnable retireCard) {
        this.captureOwner=captureOwner;
        this.revealCard=revealCard;
        this.retireCard=retireCard;
    }

    private Object selected(Object overview,Object controller,boolean start) {
        if (!captureOwner.current(controller,start) || card==null || pinned!=null || chip.snapshot!=this ||
                staleCard() || callMethod(card,"getRecentsView")!=overview ||
                callMethod(overview,"getRunningTaskView")!=card ||
                callMethod(overview,"getRecentsAnimationController")!=controller) return null;
        java.util.List<?> tasks=(java.util.List<?>)callMethod(card,"getTaskContainers");
        return tasks.size()==1 && RecentFreeform.eligible(tasks.get(0))==id ? tasks.get(0) : null;
    }

    // Stack-scoped only, after the original main-thread dispatch. The
    // normal launch path revalidates settlement, chip and controller.
    private record Returned(Object entry,int task,OverviewEntry.Chip chip,Object controller) {}
    private Returned returned;
    void onReturn(Object entry,int task,OverviewEntry.Chip item,Object owner,Runnable check) {
        if (returned!=null) return;
        returned=new Returned(entry,task,item,owner);
        try { check.run(); }
        finally { returned=null; }
    }

    // Wait only for a switch the same gesture already requested. If it
    // never produces a usable entry, keep Quickstep's original overload.
    boolean queueSwitch(Object overview,Runnable callback) {
        if (!DockLaunch.isCorner(side) || draw==null || finish!=callback || transfer!=null) return false;
        if (returned!=null) {
            Returned result=returned;
            returned=null;
            if (result.task()!=id || result.chip()!=chip || result.controller()==null) return false;
            Object entry=result.entry();
            try {
                if (getObjectField(overview,"mRecentsAnimationController")!=result.controller() ||
                        staleCard() || callMethod(overview,"getRunningTaskView")!=card ||
                        callMethod(entry,"getThumbnail")==null) return false;
                findMethodExact(findClass("com.android.quickstep.views.RecentsView",card.getClass().getClassLoader()),
                        "switchToScreenshot",java.util.HashMap.class,Runnable.class);
            } catch (RuntimeException | LinkageError unavailable) { return false; }
            java.util.HashMap<Integer,Object> map=new java.util.HashMap<>(1);
            map.put(id,entry);
            ShellEntry.liftPhase(83);
            // Never replay the switch if the host throws inside its overload.
            callMethod(overview,"switchToScreenshot",map,callback);
            ShellEntry.liftPhase(84);
            return true;
        }
        try {
            Object controller=getObjectField(overview,"mRecentsAnimationController");
            Object container=selected(overview,controller,true);
            if (container==null) return false;
            findMethodExact(findClass("com.android.quickstep.views.RecentsView",card.getClass().getClassLoader()),
                    "switchToScreenshot",java.util.HashMap.class,Runnable.class);
            Switch job=new Switch(overview,controller,container,callback);
            if (!job.main.postDelayed(job,LiftBarrier.Transfer.WAIT)) return false;
            transfer=job;
            ShellEntry.liftPhase(45);
            return true;
        } catch (RuntimeException | LinkageError unavailable) { return false; }
    }

    void captured(Object cache) {
        if (transfer==null) return;
        Object entry=cache instanceof java.util.HashMap<?,?> entries && entries.size()==1
                ? entries.get(id) : null;
        // Same null check as RecentsViewUtils. Keep no entry, pixel data,
        // screenshot or cache reference beyond this host callback.
        transfer.deliver(entry!=null && callMethod(entry,"getThumbnail")!=null ? entry : null);
    }

    private final class Switch implements Runnable {
        final LiftBarrier.Transfer job=new LiftBarrier.Transfer(id,RemoteDock.generation(),SystemClock.uptimeMillis());
        final android.os.Handler main=new android.os.Handler(android.os.Looper.getMainLooper());
        final Object overview,controller,container;
        final Runnable callback;

        Switch(Object overview,Object controller,Object container,Runnable callback) {
            this.overview=overview; this.controller=controller;
            this.container=container; this.callback=callback;
        }

        @Override public void run() { deliver(null); }

        void deliver(Object entry) {
            if (transfer!=this) return;
            transfer=null;
            main.removeCallbacks(this);
            try {
                if (!job.take(id,RemoteDock.generation(),SystemClock.uptimeMillis()) ||
                        finish!=callback || selected(overview,controller,false)!=container) return;
                if (entry==null) {
                    ShellEntry.liftPhase(48);
                    callMethod(overview,"switchToScreenshot",callback);
                } else {
                    java.util.HashMap<Integer,Object> map=new java.util.HashMap<>(1);
                    map.put(id,entry);
                    ShellEntry.liftPhase(47);
                    callMethod(overview,"switchToScreenshot",map,callback);
                    ShellEntry.liftPhase(49);
                }
            } catch (RuntimeException | LinkageError unsupported) { ShellEntry.report(unsupported); }
        }
    }

    void observeDraw(Runnable callback) {
        if (!DockLaunch.isCorner(side) || card==null || owns || draw!=null || pinned!=null ||
                !root.isHardwareAccelerated()) return;
        finish=callback;
        draw=new LiftBarrier.Draw(SystemClock.uptimeMillis());
        traceDraw(1);
    }

    private static void traceDraw(int stage) {
        if (android.os.Trace.isEnabled()) android.os.Trace.setCounter("PadFlow.draw",stage);
    }

    boolean observing() { return draw!=null; }

    boolean committed(Object owner,FrameLayout expected) {
        if (draw==null || card!=expected || getObjectField(owner,"mFinishCallback")!=finish)
            return false;
        int remaining=getIntField(owner,"mDeferFrameCount");
        traceDraw(remaining==2 ? 2 : remaining==1 ? 3 : 4);
        boolean credit=draw.credit(owner,remaining,SystemClock.uptimeMillis());
        if (credit) traceDraw(5);
        if (!credit || !aligned() || pinned!=null || staleCard() || !modelShowsScreenshot() ||
                !thumb.isShown() || !thumb.isAttachedToWindow() || thumb.getRootView()!=root ||
                thumb.getAlpha()!=1 || thumb.getTransitionAlpha()!=1 || card.getTransitionAlpha()!=1 ||
                getBooleanField(owner,"mFinished") || !getBooleanField(owner,"mSurfaceCallbackRegistered"))
            return false;
        traceDraw(6);
        Object impl=getObjectField(owner,"mViewRoot");
        return impl!=null && callMethod(impl,"getView")==root;
    }

    // Only the prepared swipe path asks for this, after the host draw
    // receipt. Keep the normal next-frame check as a fallback.
    void afterAlignment(Runnable wake) {
        if (card!=null && !owns && observer!=null && observer.isAlive() &&
                root.isHardwareAccelerated()) alignmentCommit=wake;
    }
    private LiftBarrier.SerialLayout serial;
    private static int corrected;

    void observeSerial(long start,long generation) {
        if (card!=null && DockLaunch.isCorner(side) && DockLaunch.coverWidth(rotation,width,height)>0) {
            serial=new LiftBarrier.SerialLayout(id,start,generation);
        }
    }

    void submitted(RecentFreeform request,DockLaunch launch) {
        if (serial==null || pinned!=null || staged==null || input==null || listening ||
                preparedFor!=request || !RemoteDock.current(launch)) return;
        serial.submit(launch);
        // The host already finished its switch. Never re-register its
        // old frame receipt inside a post-submit geometry correction.
        draw=null;
        finish=null;
    }

    // Cold layout can rewrite the scale both before finish and during
    // the asynchronous launch. Correct at most once in each phase,
    // only with intact clips and the original static card.
    private boolean rebaseSerial() {
        if (serial==null || !frame.intact() || !clip.intact() || chip.snapshot!=this) return false;
        DockLaunch launch=serial.submitted();
        boolean busy=chip.drag.moving() || chip.bridge!=null || card.getAnimation()!=null;
        boolean preparing=launch==null && preparedFor!=null;
        if (preparing) {
            if (!serial.takePrepared(id,RemoteDock.generation(),SystemClock.uptimeMillis(),busy) ||
                    staged==null || input==null || inputFace==null || surface==null || !surface.isValid() ||
                    !fixedInput || listening || pinned!=null || !inputSlot() || !preparedFor.preparing(this,chip)) {
                coverStep(-21);
                return false;
            }
            // The host has already finished its screenshot dispatch. As
            // after submit, align() must not re-register that old callback.
            draw=null;
            finish=null;
            coverStep(8);
        } else if (!serial.take(id,RemoteDock.generation(),SystemClock.uptimeMillis(),busy,
                launch!=null && staged!=null && preparedFor!=null && input!=null &&
                        RemoteDock.current(launch) && launch.fresh(SystemClock.elapsedRealtime()))) {
            coverStep(-16);
            return false;
        }
        // finishRecentsAnimation may have released the controller before
        // focus comes back. Only the validated finish callback or submitted
        // request may use the same finishing-state check as open().
        if (!chip.swipeReady(id)) {
            if ((!preparing && launch==null) || !chip.swipeReady(id,true)) {
                coverStep(-17);
                return false;
            }
            coverStep(7);
        }
        if (ValueAnimator.getDurationScale()!=1 || visibleImage()==null) {
            coverStep(-18);
            return false;
        }
        releaseAlignment();
        align();
        if (card==null || !aligned()) { coverStep(-19); return false; }
        if (preparing) {
            if (staged==null || !staged.isAttachedToWindow()) { coverStep(-22); return false; }
            coverStep(9);
        } else if (launch!=null) {
            if (staged==null || !readyToCover(launch)) { coverStep(-20); return false; }
            coverStep(5);
        }
        if (corrected++<4) android.util.Log.d("PadFlowLift","serial tile rebased before draw");
        return true;
    }

    private int id,side,rotation,width,height;
    private boolean owns;
    private float sx,sy,tx,ty,outSx,outSy,outTx,outTy;

    // Quickstep resets the thumbnail children on its next state change.
    // Record only the already visible tile's drawing commands before HOME.
    // No pixel readback, extra window, task snapshot request or input target.
    private final class CornerTile extends View {
        private final android.graphics.RenderNode node=new android.graphics.RenderNode("PadFlow/Tile");
        private int paints;

        CornerTile(View image) {
            super(thumb.getContext());
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            setWillNotDraw(false);
            int x=Math.round(bounds.left),y=Math.round(bounds.top);
            int w=Math.round(bounds.width()),h=Math.round(bounds.height());
            layout(x,y,x+w,y+h);
            node.setPosition(0,0,w,h);
            android.graphics.Canvas canvas=node.beginRecording();
            try {
                android.graphics.Path mask=new android.graphics.Path();
                float r=12*getResources().getDisplayMetrics().density;
                mask.addRoundRect(0,0,w,h,r,r,android.graphics.Path.Direction.CW);
                canvas.clipPath(mask);
                canvas.translate(-x,-y);
                canvas.concat(global);
                canvas.clipRect(tile);
                // Drawing the parent would record a reference to the
                // mutable child RenderNode. Draw the visible leaf itself.
                canvas.translate(image.getLeft()-thumb.getScrollX(),image.getTop()-thumb.getScrollY());
                canvas.concat(image.getMatrix());
                image.draw(canvas);
            } finally { node.endRecording(); }
        }

        @Override protected void onDraw(android.graphics.Canvas canvas) {
            if (ghost!=this || pinned==null || !canvas.isHardwareAccelerated() ||
                    !node.hasDisplayList()) return;
            // The pre-draw listener validates ownership on every traversal.
            canvas.drawRenderNode(node);
            paints++;
        }

        void detach() {
            ((ViewGroup)root).getOverlay().remove(this);
            node.discardDisplayList();
        }
    }

    // Only an unobscured Quickstep image, never an app-lock, placeholder,
    // live tile, masked splash or an image from a previous task binding.
    private View visibleImage() {
        Object state=getObjectField(thumb,"uiState");
        if (state==null || !DockLaunch.SNAPSHOT.equals(state.getClass().getName()) ||
                !(callMethod(thumb,"getThumbnailView") instanceof android.widget.ImageView image) ||
                image.getParent()!=thumb || !image.isShown() || image.getWidth()<=0 ||
                image.getHeight()<=0 || image.getAlpha()!=1 || image.getTransitionAlpha()!=1 ||
                image.getImageAlpha()!=255 || image.getAnimation()!=null ||
                !(callMethod(thumb,"getSplashBackground") instanceof View splash) ||
                splash.getAlpha()!=0) return null;
        return image;
    }

    // Until pin(), the thumbnail may still be changing its own mask.
    // Draw that view as a whole, never the image underneath the mask.
    // This child lives only in the same launcher root during the switch.
    private final class StageFace extends View {
        private final Matrix placement=new Matrix(global);
        private final Rect cropBox=new Rect(tile);
        private final android.graphics.Path mask=new android.graphics.Path();
        private boolean drawn;

        StageFace() {
            super(thumb.getContext());
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            int x=Math.round(bounds.left), y=Math.round(bounds.top);
            int w=Math.round(bounds.width()), h=Math.round(bounds.height());
            layout(x,y,x+w,y+h);
            float radius=12*getResources().getDisplayMetrics().density;
            mask.addRoundRect(0,0,w,h,radius,radius,android.graphics.Path.Direction.CW);
        }
        @Override protected void onDraw(android.graphics.Canvas canvas) {
            if (staged!=this || pinned!=null || !canvas.isHardwareAccelerated() ||
                    !thumb.isShown() || thumb.getRootView()!=root || chip.snapshot!=LiftSnapshot.this) return;
            int save=canvas.save();
            try {
                canvas.clipPath(mask);
                canvas.translate(-getLeft(),-getTop());
                canvas.concat(placement);
                canvas.clipRect(cropBox);
                thumb.draw(canvas);
                if (!drawn && android.os.Trace.isEnabled())
                    android.os.Trace.setCounter("PadFlow.overviewFace",2);
                drawn=true;
            } finally { canvas.restoreToCount(save); }
        }
    }
    private StageFace staged;
    void discardStage() {
        StageFace old=staged;
        staged=null;
        if (old!=null) ((ViewGroup)root).getOverlay().remove(old);
    }
    private static boolean skipFace(int reason) {
        if (android.os.Trace.isEnabled()) android.os.Trace.setCounter("PadFlow.overviewFace",-reason);
        return false;
    }
    boolean stageFace() {
        if (staged!=null || pinned!=null || !aligned()) return skipFace(1);
        if (!inputSlot() || !(root instanceof ViewGroup host) || !host.isHardwareAccelerated() ||
                ValueAnimator.getDurationScale()!=1) return skipFace(2);
        if (card.getTransitionAlpha()!=1 || thumb.getAlpha()!=1 ||
                thumb.getTransitionAlpha()!=1) return skipFace(3);
        if (!thumb.isShown() || thumb.getRootView()!=root || staleCard()) return skipFace(4);
        try {
            if (!mapFace()) return skipFace(6);
            if (!DockLaunch.stageBounds(side,rotation,width,height,
                            root.getResources().getDisplayMetrics().densityDpi,
                            bounds.left,bounds.top,bounds.right,bounds.bottom)) return skipFace(7);
            staged=new StageFace();
            host.getOverlay().add(staged);
            if (staged.isAttachedToWindow()) return true;
        } catch (RuntimeException | LinkageError unavailable) {
            discardStage();
            return skipFace(8);
        }
        discardStage();
        return skipFace(9);
    }

    private View ghost;
    private DockLaunch pinned;
    private final OverviewGate.GridTail gridTail=new OverviewGate.GridTail();

    void homeChecked(DockLaunch request,long selection) {
        gridTail.checked(request,pinned,selection,
                android.view.animation.AnimationUtils.currentAnimationTimeMillis());
    }

    boolean gridIdle(View grid) {
        return pinned!=null && gridTail.ready(RemoteDock.selection(),
                android.view.animation.AnimationUtils.currentAnimationTimeMillis(),
                grid.getVisibility()==View.INVISIBLE && grid.getAnimation()==null);
    }
    private final Rect tile=new Rect();
    private final Matrix local=new Matrix();
    private int tileLeft,tileTop,tileWidth,tileHeight,draws;
    private long since;
    private static int reports;

    // Recheck at both ends of the asynchronous launch. Do not retain a
    // view, bitmap or extra surface on the worker.
    boolean readyToCover(DockLaunch launch) {
        if (card==null || pinned!=null || !aligned() || !thumb.isShown() ||
                !(root instanceof ViewGroup host) || !host.isHardwareAccelerated() ||
                !thumb.isAttachedToWindow() || thumb.getRootView()!=root ||
                root.getWidth()!=width || root.getHeight()!=height ||
                root.getDisplay().getRotation()!=rotation || !OverviewEntry.sameTask(card,id) ||
                ValueAnimator.getDurationScale()!=1 || card.getTransitionAlpha()!=1 ||
                thumb.getAlpha()!=1 || thumb.getTransitionAlpha()!=1) return false;
        return mapFace() && launch.covers(id,rotation,SystemClock.elapsedRealtime(),
                        bounds.left,bounds.top,bounds.right,bounds.bottom);
    }

    private boolean mapFace() {
        global.reset();
        thumb.transformMatrixToGlobal(global);
        root.transformMatrixToLocal(global);
        if (!thumb.getClipBounds(tile)) tile.set(0,0,thumb.getWidth(),thumb.getHeight());
        bounds.set(tile);
        return global.isAffine() && global.mapRect(bounds);
    }

    // Keep only the existing thumbnail at the corner, not its TaskView.
    boolean pin(DockLaunch launch) {
        if (!readyToCover(launch)) {
            if (android.os.Trace.isEnabled()) coverStep(!aligned() ? -4 :
                    !thumb.isShown() ? -5 : staleCard() ? -6 : -7);
            return false;
        }
        ViewGroup host=(ViewGroup)root;
        Class<?> type=findClass("android.view.GhostView",null);
        if (callStaticMethod(type,"getGhost",thumb)!=null) return false;
        local.set(thumb.getMatrix());
        tileLeft=thumb.getLeft(); tileTop=thumb.getTop();
        tileWidth=thumb.getWidth(); tileHeight=thumb.getHeight();
        View image=null;
        if ("clover".equals(android.os.Build.DEVICE) && android.os.Build.VERSION.SDK_INT==37 &&
                launch.coverSlot(id,rotation,width,height,side,SystemClock.elapsedRealtime())) {
            try { image=visibleImage(); }
            catch (RuntimeException | LinkageError unknown) { /* normal ghost */ }
        }
        if (image!=null) {
            CornerTile face=new CornerTile(image);
            host.getOverlay().add(face);
            ghost=face;
        } else {
            ghost=(View)callStaticMethod(type,"addGhost",thumb,host);
            if (ghost==null) return false;
        }
        pinned=launch;
        serial=null;
        if (staged!=null) {
            discardStage();
            if (android.os.Trace.isEnabled()) android.os.Trace.setCounter("PadFlow.overviewFace",3);
        }
        since=SystemClock.elapsedRealtimeNanos();
        draws=0;
        card.setTransitionAlpha(0);
        return true;
    }

    // A non-focusable child of this launcher surface, never a display
    // overlay. The real freeform window naturally outranks it. The child
    // cannot outlive the cover or accept an off-tile gesture.
    private android.view.SurfaceControlViewHost input;
    private android.view.SurfaceControl surface;
    private final Runnable retire=this::stopListening;
    private DockLaunch.Contact press;
    private final Runnable releasePress=()->release(true);

    private RecentFreeform preparedFor;
    private boolean fixedInput;
    private View inputFace;
    private boolean listening;

    private boolean inputSlot() {
        if (root==null || !root.isAttachedToWindow() || root.getDisplay()==null ||
                root.getDisplay().getDisplayId()!=0 || root.getDisplay().getRotation()!=rotation ||
                root.getWidth()!=width || root.getHeight()!=height ||
                !DockLaunch.isCorner(side) || DockLaunch.coverWidth(rotation,width,height)==0) return false;
        root.getLocationOnScreen(origin);
        return origin[0]==0 && origin[1]==0;
    }

    // Overlap local setup with the recents finish callback. No parent, no
    // visible surface and no touchable window until the normal HOME receipt.
    void prepareInput(RecentFreeform request,int task) {
        if (request==null || task!=id || pinned!=null || input!=null ||
                !inputSlot() || !aligned() || staleCard() ||
                ValueAnimator.getDurationScale()!=1) return;
        CornerRelay.tile(6);
        createInput(true);
        if (inputFace!=null) {
            preparedFor=request;
            if (!root.postDelayed(retire,160)) stopListening();
            else CornerRelay.tile(7);
        }
    }

    private static android.view.WindowManager.LayoutParams params(int w,int h,boolean detached) {
        android.view.WindowManager.LayoutParams lp=new android.view.WindowManager.LayoutParams(w,h,
                android.view.WindowManager.LayoutParams.TYPE_APPLICATION,
                android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE |
                android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL |
                (detached ? android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE : 0),
                android.graphics.PixelFormat.TRANSLUCENT);
        lp.setTitle("PadFlow/CoverTap");
        return lp;
    }

    private static final class CoverFace extends View {
        private android.graphics.Paint brush;
        private final MiniTap.Press ink=new MiniTap.Press();
        private final Runnable expire=()->{
            if (ink.clear()) { trace(7); invalidate(); }
        };
        private boolean drawn;

        CoverFace(android.content.Context context) { super(context); }

        @Override public boolean performClick() {
            // This transient surface has no independent action. The real
            // window receives only a completed, validated finger stream.
            return super.performClick();
        }

        private static void trace(int phase) {
            if (android.os.Trace.isEnabled()) android.os.Trace.setCounter("PadFlow.coverInk",phase);
        }

        void feedback(boolean active,boolean accepted,int action,long down) {
            if (active) {
                if (action!=android.view.MotionEvent.ACTION_DOWN ||
                        !ink.begin(down,SystemClock.uptimeMillis())) return;
                android.os.Handler queue=getHandler();
                if (queue==null || !queue.postAtTime(expire,ink.deadline())) {
                    ink.clear();
                    return;
                }
                if (brush==null) brush=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
                drawn=false;
                trace(1);
            } else {
                if (ink.deadline()<0) return;
                // This affects only paint. Never prolong the input channel,
                // resend a tap or wait for a frame before releasing the host.
                if (ink.retain(down,SystemClock.uptimeMillis(),accepted)) {
                    trace(3);
                    return;
                }
                removeCallbacks(expire);
                trace(action==android.view.MotionEvent.ACTION_CANCEL ? 4 : 5);
            }
            invalidate();
        }

        @Override protected void onDetachedFromWindow() {
            removeCallbacks(expire);
            if (ink.clear()) trace(6);
            super.onDetachedFromWindow();
        }

        @Override protected void onDraw(android.graphics.Canvas canvas) {
            if (!ink.visible(SystemClock.uptimeMillis())) return;
            GripLayer.MiniInk.draw(canvas,brush,getWidth(),getHeight(),
                    getResources().getDisplayMetrics().density,true,false);
            if (!drawn) { drawn=true; trace(2); }
        }
    }

    private boolean fixedCover(int w,int h) {
        return android.os.Build.VERSION.SDK_INT==37 && "clover".equals(android.os.Build.DEVICE) &&
                DockLaunch.fixedCover(rotation,width,height,root.getResources().getDisplayMetrics().densityDpi,w,h);
    }

    private void createInput(boolean detached) {
        int w=DockLaunch.coverWidth(rotation,width,height),h=DockLaunch.COVER_HEIGHT;
        if (w==0) return;
        try {
            android.content.Context ctx=root.getContext();
            android.view.SurfaceControl.Builder builder=new android.view.SurfaceControl.Builder()
                    .setName("PadFlow/cover").setHidden(true);
            callMethod(builder,"setContainerLayer");
            surface=builder.build();
            Object manager=newInstance(findClass("android.view.WindowlessWindowManager",null),
                    ctx.getResources().getConfiguration(),surface,null);
            input=(android.view.SurfaceControlViewHost)newInstance(android.view.SurfaceControlViewHost.class,
                    ctx,root.getDisplay(),manager,"PadFlow");
            CoverFace face=new CoverFace(ctx);
            face.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            int slop=android.view.ViewConfiguration.get(ctx).getScaledTouchSlop();
            DockLaunch.Contact contact=new DockLaunch.Contact();
            face.setSoundEffectsEnabled(false);
            face.setOnTouchListener((v,event)->{
                boolean accepted=false;
                try {
                    int action=event.getActionMasked();
                    DockLaunch launch=pinned;
                    if (!listening || inputFace!=v || launch==null || input==null || !inputSlot() ||
                            staleCard() || staleTile() ||
                            !launch.freshForCover(SystemClock.elapsedRealtime()) ||
                            !event.isFromSource(android.view.InputDevice.SOURCE_TOUCHSCREEN) ||
                            event.getPointerCount()!=1 || event.getToolType(0)!=android.view.MotionEvent.TOOL_TYPE_FINGER ||
                            (event.getFlags()&3)!=0) {
                        contact.cancel();
                    } else {
                        for (int i=0;i<event.getHistorySize() && contact.active();i++)
                            contact.receive(2,event.getDownTime(),event.getHistoricalEventTime(i),
                                    event.getPointerId(0),event.getHistoricalX(i),event.getHistoricalY(i),w,h,slop);
                        if (contact.receive(action,event.getDownTime(),event.getEventTime(),
                                event.getPointerId(0),event.getX(),event.getY(),w,h,slop)) {
                            v.performClick();
                            CornerRelay.tile(2);
                            long center=MiniTap.centered(event.getX()-w*.5f,event.getY()-h*.5f)
                                    ? event.getEventTime() : -1;
                            CornerRelay.send(ctx,launch.task,side,true,launch.issued,event.getDownTime(),
                                    center,contact.draining() ? event.getEventTime() : -1);
                            accepted=true;
                        }
                    }
                } catch (RuntimeException | LinkageError stale) { contact.cancel(); }
                face.feedback(contact.active(),accepted,event.getActionMasked(),event.getDownTime());
                // Do not tear down the channel inside dispatchTouchEvent.
                // The original deadline remains armed if posting fails.
                if (press==contact && contact.draining() && !contact.active() && root!=null)
                    root.post(releasePress);
                return true;
            });
            // The hidden, parentless container cannot receive input. Give
            // the fixed child its final bounds now: a separate region IPC
            // after NORMAL can arrive one frame later than the reparent.
            fixedInput=detached && fixedCover(w,h);
            callMethod(input,"setView",face,params(w,h,detached && !fixedInput));
            inputFace=face;
            press=contact;
        } catch (RuntimeException | LinkageError unavailable) { stopListening(); }
    }

    static void coverStep(int phase) {
        if (android.os.Trace.isEnabled()) android.os.Trace.setCounter("PadFlow.coverStep",phase);
    }
    void listen(RecentFreeform request,DockLaunch launch) {
        if (launch!=pinned || launch==null || listening || ghost==null || !inputSlot() ||
                !launch.coverSlot(id,rotation,width,height,side,SystemClock.elapsedRealtime())) return;
        coverStep(3);
        android.view.AttachedSurfaceControl parent=root.getRootSurfaceControl();
        if (parent==null) return;
        int x=Math.round(launch.toX),y=Math.round(launch.toY);
        try {
            if (input!=null && (preparedFor==null || preparedFor!=request)) stopListening();
            if (input==null) createInput(false);
            else {
                root.removeCallbacks(retire);
                preparedFor=null;
                int w=DockLaunch.coverWidth(rotation,width,height),h=DockLaunch.COVER_HEIGHT;
                if (fixedInput) {
                    fixedInput=false;
                    if (inputFace==null || !inputFace.isLaidOut() || inputFace.isLayoutRequested() ||
                            !fixedCover(inputFace.getWidth(),inputFace.getHeight())) {
                        stopListening();
                        createInput(false);
                    } else if (android.os.Trace.isEnabled()) android.os.Trace.setCounter("PadFlow.coverFixed",1);
                } else callMethod(input,"relayout",params(w,h,false));
                CornerRelay.tile(8);
            }
            if (inputFace==null || input==null || staleCard() || staleTile()) {
                stopListening();
                return;
            }
            try (android.view.SurfaceControl.Transaction tx=parent.buildReparentTransaction(surface)) {
                if (tx==null || pinned!=launch || !launch.freshForCover(SystemClock.elapsedRealtime()) ||
                        !root.postDelayed(retire,210)) { stopListening(); return; }
                tx.setLayer(surface,1).setPosition(surface,x,y).setVisibility(surface,true).apply();
                listening=true;
                CornerRelay.tile(1);
            }
        } catch (RuntimeException | LinkageError unavailable) { stopListening(); }
    }

    private void stopListening() {
        listening=false;
        if (press!=null) press.cancel();
        press=null;
        preparedFor=null;
        fixedInput=false;
        inputFace=null;
        if (input==null && surface==null) return;
        if (root!=null) root.removeCallbacks(retire);
        android.view.SurfaceControlViewHost host=input;
        input=null;
        try { if (host!=null) host.release(); } catch (RuntimeException ignored) {}
        if (surface!=null) {
            try (android.view.SurfaceControl.Transaction tx=new android.view.SurfaceControl.Transaction()) {
                if (surface.isValid()) tx.reparent(surface,null).apply();
            } catch (RuntimeException ignored) {}
            surface.release();
            surface=null;
        }
    }

    void unpin() { if (pinned!=null) reset(); }

    void follow(DockLaunch launch,ValueAnimator alpha) {
        if (launch!=pinned) return;
        alpha.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationCancel(Animator a) {
                if (pinned==launch) reset();
            }
            @Override public void onAnimationEnd(Animator a) {
                a.removeListener(this);
                // Do not remove before Quickstep submits the final alpha.
                if (pinned==launch) root.postOnAnimation(()->{
                    if (pinned==launch) finishFade(launch);
                });
            }
        });
    }

    private void finishFade(DockLaunch launch) {
        // Keep the existing child only for a DOWN it already owns. Any
        // cancellation, replacement or normal expiry still tears it down.
        try {
            if (listening && press!=null && press.active() && inputSlot() &&
                    launch.freshForCover(SystemClock.elapsedRealtime()) &&
                    !staleCard() && !staleTile()) {
                long wait=press.drain(SystemClock.uptimeMillis(),
                        SystemClock.elapsedRealtime()-launch.issued);
                if (wait>0 && root.postDelayed(releasePress,wait)) {
                    // Replace the idle timeout only after scheduling the
                    // bounded completion of an existing finger stream.
                    root.removeCallbacks(retire);
                    CornerRelay.tile(11);
                    return;
                }
            }
        } catch (RuntimeException | LinkageError unavailable) { /* release now */ }
        release(true);
    }

    private void removeGhost(boolean faded) {
        stopListening();
        gridTail.reset();
        if (pinned==null) return;
        pinned=null;
        int paints=ghost instanceof CornerTile face ? face.paints : -1;
        try {
            if (ghost instanceof CornerTile face) face.detach();
            else {
                Class<?> type=ghost.getClass();
                if (callStaticMethod(type,"getGhost",thumb)==ghost)
                    callStaticMethod(type,"removeGhost",thumb);
            }
        } catch (Throwable e) { ShellEntry.report(e); }
        finally {
            ghost=null;
            if (card.getTransitionAlpha()==0) card.setTransitionAlpha(1);
        }
        if (reports<4) {
            reports++;
            android.util.Log.d("PadFlowLift","corner cover "+since+" "+SystemClock.elapsedRealtimeNanos()+
                    " draws="+draws+" faded="+faded+" paints="+paints);
        }
    }

    void watch(OverviewEntry.Chip item,int task,int corner) {
        watch(item,task,corner,550);
    }

    // No new switch, start or input target. Reuse only the serial owner's
    // already visible static image if the host left both clips unowned.
    boolean recoverStatic(OverviewEntry.Chip item,int task,int corner,long start,DockLaunch launch) {
        long remaining=LiftBarrier.remaining(id,task,start,SystemClock.uptimeMillis(),
                card!=null || item.snapshot!=null || item.bridge!=null || item.drag.moving());
        if (remaining==0 || !item.gate.boundTo(task) || !item.isAttachedToWindow() ||
                item.getParent()!=item.card || item.card.getClipBounds()!=null ||
                item.card.getAnimation()!=null || !RemoteDock.current(launch)) return false;
        watch(item,task,corner,remaining);
        if (item.snapshot!=this) return false;
        boolean ready=false;
        try {
            if (staleCard() || thumb.getClipBounds()!=null || visibleImage()==null) return false;
            align();
            ready=readyToCover(launch);
            return ready;
        } finally {
            if (!ready) reset();
        }
    }

    private void watch(OverviewEntry.Chip item,int task,int corner,long remaining) {
        reset();
        try {
            FrameLayout target=item.card;
            View[] views=(View[])callMethod(target,"getSnapshotViews");
            if (views==null || views.length!=1 || views[0]==null || !target.isAttachedToWindow()) return;
            card=target; thumb=views[0]; chip=item; id=task; side=corner;
            root=card.getRootView();
            width=root.getWidth(); height=root.getHeight();
            rotation=root.getDisplay().getRotation();
            observer=root.getViewTreeObserver();
            observer.addOnPreDrawListener(this);
            if (!root.postDelayed(this,remaining)) { reset(); return; }
            chip.snapshot=this;
            chip.display();
        } catch (Throwable e) { reset(); ShellEntry.report(e); }
    }

    @Override public void run() { reset(); }

    boolean canPrepare() {
        return card!=null && card.getClipBounds()==null && thumb.getClipBounds()==null &&
                !modelShowsScreenshot() && screenshotMode!=null;
    }

    boolean aligned() {
        return owns && frame.intact() && clip.intact() && card.getScaleX()==outSx &&
                card.getScaleY()==outSy && card.getTranslationX()==outTx && card.getTranslationY()==outTy;
    }

    private boolean staleCard() {
        return !card.isAttachedToWindow() || !root.isAttachedToWindow() ||
                    chip.getParent()!=card || card.getRootView()!=root ||
                    root.getWidth()!=width || root.getHeight()!=height ||
                    root.getDisplay().getRotation()!=rotation ||
                    card.getAnimationMatrix()!=null || card.getRotation()!=0 ||
                    card.getRotationX()!=0 || card.getRotationY()!=0 ||
                    !OverviewEntry.sameTask(card,id) || (boolean)callMethod(card,"isBeingDismissed");
    }

    private boolean staleTile() {
        if (ghost instanceof CornerTile) {
            Object current=getObjectField(thumb,"uiState");
            // onRecycle clears the child before the next HOME traversal.
            // Only the recorded commands may outlive that reset. A different
            // binding, locked tile or visible grid still ends the handoff.
            if (current==null || !DockLaunch.keepsTile(current.getClass().getName(),
                    card.isShown())) return true;
        }
        return !ghost.isAttachedToWindow() || !thumb.isAttachedToWindow() ||
                thumb.getRootView()!=root || !clip.intact() || card.getTransitionAlpha()!=0 ||
                ghost.getVisibility()!=View.VISIBLE || thumb.getAlpha()!=1 ||
                thumb.getLeft()!=tileLeft || thumb.getTop()!=tileTop ||
                thumb.getWidth()!=tileWidth || thumb.getHeight()!=tileHeight ||
                !local.equals(thumb.getMatrix());
    }

    long coveredDuration(DockLaunch launch,long original,long fade) {
        if (launch!=pinned || draws==0 || staleCard() || staleTile()) return fade;
        return launch.coveredDuration(pinned,original,fade,root.getDisplay().getRefreshRate(),
                ValueAnimator.getDurationScale(),SystemClock.elapsedRealtime());
    }

    @Override public boolean onPreDraw() {
        if (card==null) return true;
        try {
            if (staleCard()) {
                coverStep(-10);
                reset(); return true;
            }
            if (pinned!=null) {
                if (staleTile()) reset();
                else draws++;
                return true;
            }
            if ((boolean)callMethod(card,"isRunningTask") && !getBooleanField(card,"shouldShowScreenshot")
                    && !modelShowsScreenshot()) {
                if (owns) { coverStep(-11); reset(); } else frame.reset();
                return true;
            }
            if (owns) {
                if (!aligned()) {
                    coverStep(!frame.intact() || !clip.intact() ? -12 :
                            serial==null ? -13 : serial.submitted()!=null ? 6 : 4);
                    if (!rebaseSerial()) { coverStep(-14); reset(); }
                } else if (staged!=null) {
                    if (!thumb.isShown() || thumb.getRootView()!=root || thumb.getAlpha()!=1 ||
                            thumb.getTransitionAlpha()!=1 || card.getTransitionAlpha()!=1) {
                        coverStep(-15);
                        reset();
                    }
                    else if (thumb.isDirty()) staged.invalidate();
                }
            } else if ((boolean)callMethod(callMethod(card,"getRecentsView"),"isGestureActive")) {
                // Quickstep still owns the grid transforms. The actual live
                // task is already projected at the corner in a separate layer.
                if (!frame.hide(card)) reset();
            } else {
                if (!frame.intact()) { reset(); return true; }
                frame.reset();
                if (thumb.isShown() && thumb.getRootView()==root &&
                        thumb.getWidth()>0 && thumb.getHeight()>0) align();
            }
        } catch (Throwable e) { reset(); ShellEntry.report(e); }
        return true;
    }

    // clover switches the helper's StateFlow before drawing the replacement.
    // The legacy TaskView flag can lag until finishRecentsAnimation completes.
    private boolean modelShowsScreenshot() {
        try {
            Object overview=callMethod(card,"getRecentsView");
            if (overview==null || callMethod(overview,"getRunningTaskView")!=card) return false;
            if (!checkedMode) {
                checkedMode=true;
                screenshotMode=mode(overview);
            }
            return screenshotMode!=null && Boolean.TRUE.equals(callMethod(screenshotMode,"getValue"));
        } catch (Throwable unsupported) {
            screenshotMode=null;
            return false; // other launchers: wait for TaskView
        }
    }

    // This StateFlow holds the host's presentation mode, not the image.
    static Object mode(Object overview) {
        Object helper=getObjectField(overview,"mHelper");
        Object model=getObjectField(helper,"recentsViewModel");
        Object data=getObjectField(model,"recentsViewData");
        return callMethod(data,"getRunningTaskShowScreenshot");
    }

    private void align() {
        if (!(card.getParent() instanceof View parent)) return;
        View ancestor=thumb;
        while (ancestor!=card) {
            if (!(ancestor.getParent() instanceof View next)) { reset(); return; }
            ancestor=next;
        }
        global.reset();
        thumb.transformMatrixToGlobal(global);
        bounds.set(0,0,thumb.getWidth(),thumb.getHeight());
        if (!global.isAffine() || !global.mapRect(bounds) || bounds.isEmpty()) return;
        root.getLocationOnScreen(origin);
        bounds.offset(-origin[0],-origin[1]);
        global.reset();
        card.transformMatrixToGlobal(global);
        point[0]=card.getPivotX(); point[1]=card.getPivotY();
        global.mapPoints(point);
        float d=root.getResources().getDisplayMetrics().density;
        crop.set(width,height,d,bounds.width(),bounds.height(),1,1);
        float zoom=crop.zoom;
        float x=LiftDock.left(side,width,d,crop.width)-crop.pad;
        point[0]=LiftDock.shift(bounds.left,point[0]-origin[0],x,zoom);
        point[1]=LiftDock.shift(bounds.top,point[1]-origin[1],LiftDock.top(height,d),zoom);
        global.reset(); parent.transformMatrixToGlobal(global);
        if (!global.isAffine() || !global.invert(inverse)) return;
        inverse.mapVectors(point);
        sx=card.getScaleX(); sy=card.getScaleY();
        tx=card.getTranslationX(); ty=card.getTranslationY();
        outSx=sx*zoom; outSy=sy*zoom;
        outTx=tx+point[0]; outTy=ty+point[1];
        if (outSx<=0 || outSy<=0 || !Float.isFinite(outTx+outTy+outSx+outSy)) return;
        if (!clip.apply(thumb,crop,1)) { reset(); return; }
        // Clip the icon row and backing as well as the thumbnail. Their local
        // origins need not coincide, particularly on tablets with a header.
        global.reset();
        thumb.transformMatrixToGlobal(global);
        card.transformMatrixToLocal(global);
        if (!frame.enclose(card,thumb,global,bounds)) { reset(); return; }
        owns=true;
        card.setScaleX(outSx); card.setScaleY(outSy);
        card.setTranslationX(outTx); card.setTranslationY(outTy);
        // The grid's pre-draw can precede this one. Reveal the clipped
        // card in this traversal, not a frame later at render commit.
        revealCard.run();
        if (draw!=null && observer.isAlive()) {
            try { observer.registerFrameCommitCallback(draw); traceDraw(7); }
            catch (RuntimeException unsupported) { draw=null; finish=null; }
        }
        if (alignmentCommit!=null && observer.isAlive()) {
            try { observer.registerFrameCommitCallback(alignmentCommit); }
            catch (RuntimeException unavailable) { alignmentCommit=null; }
        }
    }

    void reset() { release(false); }

    private void release(boolean faded) {
        if (card==null) return;
        if (transfer!=null) transfer.main.removeCallbacks(transfer);
        transfer=null;
        LiftBarrier.Draw pending=draw;
        draw=null; finish=null;
        Runnable wake=alignmentCommit;
        alignmentCommit=null;
        if (observer!=null && observer.isAlive()) {
            observer.removeOnPreDrawListener(this);
            if (pending!=null && owns) {
                try { observer.unregisterFrameCommitCallback(pending); }
                catch (RuntimeException unavailable) { /* no remaining owner */ }
            }
            if (wake!=null && owns) {
                try { observer.unregisterFrameCommitCallback(wake); }
                catch (RuntimeException unavailable) { /* receipt rejects stale callbacks */ }
            }
        }
        if (root!=null) {
            root.removeCallbacks(this);
            root.removeCallbacks(releasePress);
        }
        screenshotMode=null; checkedMode=false;
        // releaseAlignment also runs inside a synchronous rebase. Only
        // a true loss of an owned aperture can expose the full pager.
        if (owns && pinned==null && chip.snapshot==this &&
                card.getParent() instanceof View grid && aperture.owns(grid)) {
            try { retireCard.run(); }
            catch (RuntimeException | LinkageError unavailable) { ShellEntry.report(unavailable); }
        }
        removeGhost(faded);
        serial=null;
        releaseAlignment();
        if (chip.snapshot==this) { chip.snapshot=null; chip.display(); }
        chip=null; card=null; thumb=root=null; observer=null;
    }

    private void releaseAlignment() {
        releaseGrid();
        frame.reset(); clip.reset();
        if (owns) {
            owns=false;
            if (card.getScaleX()==outSx) card.setScaleX(sx);
            if (card.getScaleY()==outSy) card.setScaleY(sy);
            if (card.getTranslationX()==outTx) card.setTranslationX(tx);
            if (card.getTranslationY()==outTy) card.setTranslationY(ty);
        }
    }
}
