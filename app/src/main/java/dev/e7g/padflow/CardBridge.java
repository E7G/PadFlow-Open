package dev.e7g.padflow;

import android.animation.ValueAnimator;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import static de.robv.android.xposed.XposedHelpers.*;

/** Move only the existing, already switched Quickstep thumbnail. Never
 * duplicate a view, take a screenshot, or wait for a frame before launch. */
final class CardBridge implements ViewTreeObserver.OnPreDrawListener,Runnable {
    private final DockLaunch launch;
    private final CardOrigin source;
    private final CardFlight flight;
    private final OverviewEntry.Chip chip;
    private final FrameLayout card;
    private final View root,tile;
    private final ViewTreeObserver observer;
    private final Matrix matrix=new Matrix(),inverse=new Matrix();
    private final RectF bounds=new RectF();
    private final Rect clip=new Rect(),check=new Rect();
    private final int[] origin=new int[2];
    private final float[] pivot=new float[2];
    private final float durationScale;
    private float sx,sy,tx,ty,tz,outSx,outSy,outTx,outTy,outZ;
    private boolean owns,stopped;
    private ValueAnimator remote;
    private float shared=-1;
    private int frames,first=-1,followed;

    private CardBridge(OverviewEntry.Chip item,View thumbnail,DockLaunch a,CardOrigin start) {
        chip=item; card=item.card; tile=thumbnail; root=card.getRootView();
        launch=a; source=start; flight=new CardFlight(a,start);
        observer=root.getViewTreeObserver();
        durationScale=ValueAnimator.getDurationScale();
    }

    static CardBridge begin(OverviewEntry.Chip chip,DockLaunch a,CardOrigin source) {
        if (!a.fromCard || chip==null || chip.snapshot!=null || chip.bridge!=null ||
                !ValueAnimator.areAnimatorsEnabled() || !chip.card.isHardwareAccelerated()) return null;
        try {
            View[] tiles=(View[])callMethod(chip.card,"getSnapshotViews");
            if (tiles==null || tiles.length!=1 || tiles[0]==null) return null;
            CardBridge b=new CardBridge(chip,tiles[0],a,source);
            // In RecentsView.lambda$finishRecentsAnimation$48 the callback that
            // launches the task comes BEFORE onRecentsAnimationComplete. Check
            // the live/snapshot state at pre-draw, not in that callback.
            if (!b.observer.isAlive() || !b.root.postDelayed(b,920)) return null;
            chip.bridge=b;
            b.observer.addOnPreDrawListener(b);
            b.root.postInvalidateOnAnimation();
            return b;
        } catch (Throwable error) { ShellEntry.report(error); return null; }
    }

    private boolean valid() {
        if (stopped || (shared<0 && !RemoteDock.current(launch)) || !observer.isAlive() ||
                !card.isAttachedToWindow() || !tile.isShown() || card.getRootView()!=root ||
                tile.getRootView()!=root || chip.getParent()!=card || !chip.gate.boundTo(launch.task) ||
                root.getWindowVisibility()!=View.VISIBLE || root.getDisplay()==null ||
                !source.matches(root.getWidth(),root.getHeight(),root.getDisplay().getRotation()) ||
                card.getRotation()!=0 || card.getRotationX()!=0 || card.getRotationY()!=0 ||
                card.getAnimationMatrix()!=null || (boolean)callMethod(card,"isBeingDismissed"))
            return false;
        for (View v=tile;v!=root;) {
            if (v.getAlpha()<=.01f || !(v.getParent() instanceof View parent)) return false;
            v=parent;
        }
        if (!owns) return !card.getClipBounds(check);
        return card.getScaleX()==outSx && card.getScaleY()==outSy &&
                card.getTranslationX()==outTx && card.getTranslationY()==outTy &&
                card.getTranslationZ()==outZ && card.getClipBounds(check) && clip.equals(check);
    }

    @Override public boolean onPreDraw() {
        try {
            if (!valid()) { stop(); return true; }
            if ((boolean)callMethod(card,"isRunningTask") && !getBooleanField(card,"shouldShowScreenshot")) {
                if (owns) stop();
                return true;
            }
            if (!owns) {
                if (!OverviewEntry.sameTask(card,launch.task) || tile.getWidth()!=card.getWidth() ||
                        tile.getHeight()!=card.getHeight()) { stop(); return true; }
                // Restore the drag's saved pose, then replace it before this draw.
                chip.drag.reset();
                sx=outSx=card.getScaleX(); sy=outSy=card.getScaleY();
                tx=outTx=card.getTranslationX(); ty=outTy=card.getTranslationY();
                tz=outZ=card.getTranslationZ();
                if (sx<=0 || sy<=0) { stop(); return true; }
                owns=true;
                chip.display();
                card.setTranslationZ(outZ=tz+chip.dp(24));
            }
            if (shared>=0) {
                // Don't restore the original full-size thumbnail in the gap
                // between creating the remote animator and its first frame.
                if (remote!=null && remote.isStarted()) {
                    float p=remote.getAnimatedFraction();
                    if (Float.isFinite(p) && p>shared) { shared=p; followed++; }
                }
                flight.projectProgress(shared);
                if (!place()) stop();
                else if (shared<1) root.postInvalidateOnAnimation();
                return true;
            }
            long elapsed=SystemClock.elapsedRealtime()-launch.issued;
            float phase=CardFlight.phase(elapsed,durationScale);
            flight.project(phase);
            if (!place()) { stop(); return true; }
            observer.registerFrameCommitCallback(()->{
                if (stopped) return;
                flight.commit(phase);
                if (frames++==0) first=(int)(SystemClock.elapsedRealtime()-launch.issued);
            });
            root.postInvalidateOnAnimation();
        } catch (Throwable error) { stop(); ShellEntry.report(error); }
        return true;
    }

    private boolean place() {
        if (!(card.getParent() instanceof View parent)) return false;
        matrix.reset(); tile.transformMatrixToGlobal(matrix);
        bounds.set(0,0,tile.getWidth(),tile.getHeight());
        if (!matrix.isAffine() || !matrix.mapRect(bounds) || bounds.isEmpty()) return false;
        root.getLocationOnScreen(origin);
        bounds.offset(-origin[0],-origin[1]);
        float zoom=Math.max(flight.width/bounds.width(),flight.height/bounds.height());
        matrix.reset(); card.transformMatrixToGlobal(matrix);
        pivot[0]=card.getPivotX(); pivot[1]=card.getPivotY();
        matrix.mapPoints(pivot);
        pivot[0]=LiftDock.shift(bounds.centerX(),pivot[0]-origin[0],flight.center,zoom);
        pivot[1]=LiftDock.shift(bounds.top,pivot[1]-origin[1],flight.top,zoom);
        matrix.reset(); parent.transformMatrixToGlobal(matrix);
        if (!matrix.isAffine() || !matrix.invert(inverse)) return false;
        inverse.mapVectors(pivot);
        float x=outTx+pivot[0],y=outTy+pivot[1],w=outSx*zoom,h=outSy*zoom;
        if (w<=0 || h<=0 || !Float.isFinite(x+y+w+h)) return false;
        int cw=card.getWidth(),ch=card.getHeight();
        int inset=Math.max(0,Math.round(cw*.5f*(1-flight.width/(bounds.width()*zoom))));
        int bottom=Math.min(ch,Math.round(ch*flight.height/(bounds.height()*zoom)));
        if (2*inset>=cw || bottom<=0) return false;
        clip.set(inset,0,cw-inset,bottom);
        card.setClipBounds(clip);
        card.setScaleX(outSx=w); card.setScaleY(outSy=h);
        card.setTranslationX(outTx=x); card.setTranslationY(outTy=y);
        return true;
    }

    @Override public void run() { stop(); }

    float handoff() {
        if (!owns || frames==0 || !valid()) return stop();
        float phase=flight.close();
        shared=CardOrigin.progress(phase);
        root.removeCallbacks(this);
        if (!root.postDelayed(this,Math.min(1500,Math.round(380*durationScale)+180))) stop();
        return phase;
    }

    void follow(ValueAnimator animator) {
        if (stopped || shared<0) return;
        if (animator==null || animator.isStarted()) { stop(); return; }
        remote=animator;
        animator.addListener(new android.animation.AnimatorListenerAdapter(){
            @Override public void onAnimationEnd(android.animation.Animator a) {
                a.removeListener(this);
                if (!stopped) root.postOnAnimation(CardBridge.this);
            }
            @Override public void onAnimationCancel(android.animation.Animator a) { stop(); }
        });
    }

    float stop() {
        float phase=flight.close();
        if (stopped) return phase;
        stopped=true;
        remote=null;
        RemoteDock.detach(this,phase);
        root.removeCallbacks(this);
        if (observer.isAlive()) observer.removeOnPreDrawListener(this);
        if (chip.bridge==this) chip.bridge=null;
        if (owns) {
            if (card.getClipBounds(check) && clip.equals(check)) card.setClipBounds(null);
            if (card.getScaleX()==outSx) card.setScaleX(sx);
            if (card.getScaleY()==outSy) card.setScaleY(sy);
            if (card.getTranslationX()==outTx) card.setTranslationX(tx);
            if (card.getTranslationY()==outTy) card.setTranslationY(ty);
            if (card.getTranslationZ()==outZ) card.setTranslationZ(tz);
            chip.display();
        }
        OverviewEntry.stage(1073741824,"bridge frames="+frames+" firstMs="+first+
                " endMs="+(SystemClock.elapsedRealtime()-launch.issued)+" phase="+Math.round(1000*phase)+
                " followed="+followed);
        return phase;
    }
}
