package dev.e7g.padflow;

import android.animation.ValueAnimator;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.view.*;
import android.widget.FrameLayout;
import static de.robv.android.xposed.XposedHelpers.callMethod;

/** One long-press stream on a settled thumbnail. No screenshot, duplicate card or input monitor. */
final class TaskDrag {
    private final OverviewEntry.Chip chip;
    private final FrameLayout card;
    private final float density;
    private final int slop;
    private final Runnable hold=this::activate;
    private final Runnable timeout=this::abort;
    private final CardPull pull=new CardPull();
    private final CardPreview preview=new CardPreview();
    private final LiveCard live;
    private final Matrix parentInverse=new Matrix();
    private final float[] delta=new float[2];
    private final int[] origin=new int[2];
    private final Hint hint=new Hint();
    private ValueAnimator resetAnimation;
    private View root;
    private View thumbnail;
    private final TileClip clip=new TileClip();
    private boolean waiting,active,ownsPose,handingOff;
    private long downTime;
    private float x,y,localX,localY;
    private float sx,sy,tx,ty,tz,px,py;
    private float lastSx,lastSy,lastTx,lastTy,lastZ;

    boolean moving() { return ownsPose; }

    TaskDrag(OverviewEntry.Chip chip, FrameLayout card,LiveCard live) {
        this.chip=chip;
        this.card=card;
        this.live=live;
        density=card.getResources().getDisplayMetrics().density;
        slop=ViewConfiguration.get(card.getContext()).getScaledTouchSlop();
    }

    // A tap, a swipe before the long press or the existing icon menu is Quickstep's.
    boolean intercept(MotionEvent e) {
        int a=e.getActionMasked();
        if (a==MotionEvent.ACTION_DOWN) {
            reset();
            if (!chip.canHold(e) || card.isLongClickable() || !card.isClickable()) return false;
            OverviewEntry.stage(65536,"hold candidate");
            x=e.getRawX(); y=e.getRawY(); localX=e.getX(); localY=e.getY();
            downTime=e.getDownTime();
            // The hold starts at physical DOWN, not when Launcher gets around to handling it.
            long due=downTime+ViewConfiguration.getLongPressTimeout();
            waiting=card.postDelayed(hold,Math.max(0,due-SystemClock.uptimeMillis()));
            return false;
        }
        if (!waiting && !active) return false;
        if (e.getPointerCount()!=1 || a==MotionEvent.ACTION_CANCEL || e.getDownTime()!=downTime) {
            boolean consumed=active;
            reset();
            return consumed;
        }
        float dx=e.getRawX()-x,dy=e.getRawY()-y;
        if (waiting) {
            if (a!=MotionEvent.ACTION_MOVE || dx*dx+dy*dy>slop*slop) reset();
            return false;
        }
        if (!valid() || !unchanged()) { OverviewEntry.stage(131072,"pose replaced"); reset(); return true; }
        if (!Float.isFinite(dx+dy)) { reset(); return true; }
        boolean before=pull.inside;
        int lastCorner=pull.corner;
        float fx=e.getRawX()-origin[0],fy=e.getRawY()-origin[1];
        pull.move(fx,fy,dx,dy);
        preview.project(pull,fx,fy);
        delta[0]=dx+preview.dx; delta[1]=dy+preview.dy;
        parentInverse.mapVectors(delta);
        pull.place(preview.zoom,delta[0],delta[1]);
        pose(1);
        if (!active) return true;
        if (before!=pull.inside || lastCorner!=pull.corner) {
            hint.invalidateSelf();
            if (pull.inside) card.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        }
        if (a==MotionEvent.ACTION_UP) {
            stopInput();
            handingOff=pull.inside;
            if (handingOff && chip.launch(pull.corner)) {
                // Let the launcher read the visual bounds before restoring the card.
                if (ownsPose && !card.postDelayed(timeout,600)) abort();
            } else if (ownsPose) { handingOff=false; springHome(); }
        }
        return true;
    }

    private void activate() {
        if (!waiting) return;
        waiting=false;
        try {
            // Only take over when the card itself owns the press, not a child.
            if (!card.isPressed()) { OverviewEntry.stage(262144,"child owns hold"); return; }
            if (card.isLongClickable() ||
                    !(card.getParent() instanceof View parent) ||
                    card.getRotation()!=0 || card.getRotationX()!=0 || card.getRotationY()!=0) {
                OverviewEntry.stage(524288,"card not idle");
                return;
            }
            Matrix animation=card.getAnimationMatrix();
            if (animation!=null && !animation.isIdentity()) {
                OverviewEntry.stage(16777216,"card transforming");
                return;
            }
            Matrix global=new Matrix();
            parent.transformMatrixToGlobal(global);
            if (!global.isAffine() || !global.invert(parentInverse)) return;
            sx=card.getScaleX(); sy=card.getScaleY();
            if (sx<=0 || sy<=0) return;
            root=card.getRootView();
            root.getLocationOnScreen(origin);
            px=card.getPivotX(); py=card.getPivotY();
            tx=card.getTranslationX(); ty=card.getTranslationY(); tz=card.getTranslationZ();
            pull.begin(root.getWidth(),root.getHeight(),density,x-origin[0],y-origin[1],
                    (localX-px)*sx,(localY-py)*sy);
            View[] tiles=(View[])callMethod(card,"getSnapshotViews");
            if (tiles==null || tiles.length!=1 || tiles[0]==null || tiles[0].getRootView()!=root) {
                reset(); return;
            }
            RectF bounds=new RectF(0,0,tiles[0].getWidth(),tiles[0].getHeight());
            thumbnail=tiles[0];
            global.reset();
            tiles[0].transformMatrixToGlobal(global);
            if (!global.isAffine() || !global.mapRect(bounds) ||
                    !preview.begin(pull,density,bounds.left-origin[0],bounds.top-origin[1],
                            bounds.width(),bounds.height(),x-origin[0],y-origin[1]) ||
                    !chip.canDrag(live,preview)) { reset(); return; }
            // End only this View's pending click. Never dispatch to a window or another task.
            MotionEvent cancel=MotionEvent.obtain(downTime,SystemClock.uptimeMillis(),
                    MotionEvent.ACTION_CANCEL,localX,localY,0);
            try { card.onTouchEvent(cancel); } finally { cancel.recycle(); }
            active=true;
            OverviewEntry.stage(1048576,"hold activated");
            card.requestDisallowInterceptTouchEvent(true);
            hint.setBounds(0,0,pull.width,pull.height);
            root.getOverlay().add(hint);
            ownsPose=true;
            chip.display();
            lastZ=tz+24*density;
            card.setTranslationZ(lastZ);
            pose(1);
            card.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        } catch (Throwable failure) { reset(); ShellEntry.report(failure); }
    }

    private boolean valid() {
        return root!=null && root==card.getRootView() && root.getWidth()==pull.width &&
                root.getHeight()==pull.height && card.getPivotX()==px && card.getPivotY()==py &&
                card.isShown() && card.getWindowVisibility()==View.VISIBLE && chip.gate.ready() &&
                thumbnail!=null && thumbnail.getRootView()==root && clip.intact() &&
                (!live.owns(card) || live.valid());
    }

    private boolean unchanged() {
        return card.getTranslationX()==lastTx && card.getTranslationY()==lastTy &&
                card.getScaleX()==lastSx && card.getScaleY()==lastSy;
    }

    private void pose(float f) {
        if (!clip.apply(thumbnail,preview.crop,f)) { reset(); return; }
        float zoom=1+(pull.scale-1)*f;
        card.setScaleX(lastSx=sx*zoom);
        card.setScaleY(lastSy=sy*zoom);
        card.setTranslationX(lastTx=tx+pull.tx*f);
        card.setTranslationY(lastTy=ty+pull.ty*f);
        live.move(card,f);
    }

    private void springHome() {
        if (!ValueAnimator.areAnimatorsEnabled()) { reset(); return; }
        resetAnimation=ValueAnimator.ofFloat(1,0);
        resetAnimation.setDuration(190);
        resetAnimation.setInterpolator(new android.view.animation.DecelerateInterpolator(1.7f));
        resetAnimation.addUpdateListener(a->{
            if (!valid() || !unchanged() || a.getAnimatedFraction()>=1) reset();
            else pose(1-a.getAnimatedFraction());
        });
        resetAnimation.start();
    }

    private void stopInput() {
        if (waiting) { waiting=false; card.removeCallbacks(hold); }
        if (!active) return;
        active=false;
        card.requestDisallowInterceptTouchEvent(false);
        root.getOverlay().remove(hint);
    }

    void abort() {
        handingOff=false;
        reset();
    }

    void reset() {
        if (!waiting && !active && !ownsPose && root==null) return;
        stopInput();
        card.removeCallbacks(timeout);
        if (resetAnimation!=null) {
            resetAnimation.removeAllUpdateListeners();
            resetAnimation.cancel();
            resetAnimation=null;
        }
        live.detach(card,!handingOff);
        clip.reset();
        thumbnail=null;
        handingOff=false;
        root=null;
        if (!ownsPose) return;
        ownsPose=false;
        // Never undo a new Launcher transition or transform on a recycled task.
        if (card.getScaleX()==lastSx) card.setScaleX(sx);
        if (card.getScaleY()==lastSy) card.setScaleY(sy);
        if (card.getTranslationX()==lastTx) card.setTranslationX(tx);
        if (card.getTranslationY()==lastTy) card.setTranslationY(ty);
        if (card.getTranslationZ()==lastZ) card.setTranslationZ(tz);
        chip.display();
    }

    private final class Hint extends Drawable {
        final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        @Override public void draw(Canvas c) {
            float d=density,cx=pull.width*.5f,cy=pull.top+36*d;
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(2*d);
            p.setColor(pull.inside && pull.corner<0 ? 0xdb64f6cb : 0xaa93c7ff);
            c.drawRoundRect(pull.edge,pull.top,pull.width-pull.edge,pull.height-d,22*d,22*d,p);
            p.setStyle(Paint.Style.FILL);
            int save=c.save();
            c.clipRect(0,0,pull.width,pull.top);
            for (int i=0;i<2;i++) {
                float center=i==0?0:pull.width;
                p.setColor(pull.corner==i ? 0xdb097f71 : 0xbe233c5a);
                c.drawCircle(center,0,pull.radius,p);
                float x=center+(i==0?1:-1)*pull.radius*.42f,y=pull.radius*.53f;
                p.setColor(Color.WHITE);
                p.setTextSize(Math.min(14*d,pull.radius*.18f));
                p.setTextAlign(Paint.Align.CENTER);
                c.drawText("迷你窗",x,y,p);
            }
            c.restoreToCount(save);
            p.setColor(pull.inside ? 0xf0096559 : 0xf01b314c);
            c.drawRoundRect(cx-86*d,cy-21*d,cx+86*d,cy+21*d,21*d,21*d,p);
            p.setTextSize(15*d);
            p.setTextAlign(Paint.Align.CENTER);
            p.setColor(Color.WHITE);
            c.drawText(pull.corner>=0 ? "松手停靠迷你窗" : pull.inside ? "松手打开小窗" :
                    "拖到框内打开小窗",cx,cy-(p.ascent()+p.descent())/2,p);
        }
        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(ColorFilter filter) { p.setColorFilter(filter); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
