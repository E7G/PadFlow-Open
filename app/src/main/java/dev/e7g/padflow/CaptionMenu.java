package dev.e7g.padflow;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Region;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.LinearLayout;
import static de.robv.android.xposed.XposedHelpers.*;

/** A transient task child. Neither a full-display input monitor nor a focusable popup. */
@android.annotation.SuppressLint("ViewConstructor")
final class CaptionMenu extends LinearLayout {
    // Accept a quick tap while the menu is still settling. Waiting for 75%
    // of the reveal made fast, deliberate taps disappear on 60 Hz devices.
    // Once a real tap lands, the menu snaps to its final geometry before the
    // choice is dispatched; this removes the needless animation race without
    // changing the normal no-input reveal.
    private static final float INPUT_REVEAL_FRACTION=.10f;

    static boolean inputReady(float amount) {
        return Float.isFinite(amount) && amount>=INPUT_REVEAL_FRACTION;
    }

    interface Owner {
        void choose(CaptionMenu menu,CaptionPlan.Choice choice);
        void dismissCaption(CaptionMenu menu,long down);
        void releaseCaptionHost(SurfaceControlViewHost host);
    }
    private final Owner owner;
    private final CaptionPlan.Press press=new CaptionPlan.Press();
    private final int slop;
    private final int hoverLimit,hoverRadius;
    private final float d;
    private final boolean dark;
    private boolean ignoredPress;
    private SurfaceControl layer;
    private SurfaceControlViewHost host;
    private Object manager;
    private ValueAnimator animation;
    private SurfaceControl.Transaction frame;
    private CaptionReveal reveal;
    private boolean closing;
    private static final int IDLE_MS=8000;
    private final Runnable expire=()->{
        if (!press.tracking()) collapse();
    };

    final SplitTarget split;
    final InstanceTarget instance;
    CaptionMenu(Context ctx,Owner owner,float density,CaptionPlan plan) {
        super(ctx);
        split=plan.split;
        instance=plan.instance;
        setFilterTouchesWhenObscured(true);
        this.owner=owner;
        d=density;
        slop=ViewConfiguration.get(ctx).getScaledTouchSlop();
        hoverLimit=Math.round(1.2f*d);
        hoverRadius=Math.round(99*d);
        dark=(getResources().getConfiguration().uiMode&Configuration.UI_MODE_NIGHT_MASK)
                ==Configuration.UI_MODE_NIGHT_YES;
        setOrientation(HORIZONTAL);
        setLayoutDirection(LAYOUT_DIRECTION_LTR);
        GradientDrawable bg=new GradientDrawable();
        bg.setCornerRadius(20*d);
        bg.setColor(dark ? 0xff26282d : 0xfffafbff);
        bg.setStroke(Math.max(1,Math.round(.75f*d)),dark ? 0x40ffffff : 0x330b1728);
        setBackground(bg);
        if (plan.fullscreen) button(CaptionPlan.Choice.SMALL,"小窗");
        else button(CaptionPlan.Choice.FULL,"全屏");
        button(CaptionPlan.Choice.MINI,"迷你");
        if (split!=null) {
            button(CaptionPlan.Choice.FIRST,split.label(true));
            button(CaptionPlan.Choice.LAST,split.label(false));
        }
        if (instance!=null) button(CaptionPlan.Choice.NEW,"新窗口");
        if (!plan.fullscreen) button(CaptionPlan.Choice.CLOSE,"关闭");
    }

    private void button(CaptionPlan.Choice choice,String label) {
        View v=new Item(getContext(),choice,label);
        v.setOnClickListener(view->owner.choose(this,choice));
        addView(v,new LinearLayout.LayoutParams(0,LayoutParams.MATCH_PARENT,1));
    }

    void show(SurfaceControl task,CaptionPlan plan,float zoom) {
        Context ctx=getContext();
        SurfaceControl.Builder builder=new SurfaceControl.Builder().setParent(task).setName("PadFlow/caption");
        callMethod(builder,"setContainerLayer");
        layer=builder.build();
        manager=newInstance(findClass("android.view.WindowlessWindowManager",null),
                getResources().getConfiguration(),layer,null);
        host=(SurfaceControlViewHost)newInstance(SurfaceControlViewHost.class,ctx,ctx.getDisplay(),
                manager,"PadFlowCaption");
        WindowManager.LayoutParams lp=new WindowManager.LayoutParams(plan.width,plan.height,
                WindowManager.LayoutParams.TYPE_APPLICATION,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE |
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL |
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH |
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                android.graphics.PixelFormat.TRANSLUCENT);
        lp.setTitle("PadFlowCaption");
        callMethod(host,"setView",this,lp);
        reveal=new CaptionReveal(plan,d,zoom);
        frame=new SurfaceControl.Transaction();
        frame.setLayer(layer,1_000_002).setVisibility(layer,true);
        if (ValueAnimator.areAnimatorsEnabled()) {
            place(0);
            animateTo(1);
        } else place(1);
        armIdle();
    }

    // Once collapse has relinquished the input region the remaining layer
    // is only visual. Neither OUTSIDE nor a direct title DOWN may consume
    // the next click on behalf of that layer.
    static long consumedDown(boolean closing,long down) { return closing ? -1 : down; }
    boolean closing() { return closing; }
    void dismiss(long down) { owner.dismissCaption(this,consumedDown(closing,down)); }

    private void place(float fraction) {
        reveal.set(fraction);
        frame.setPosition(layer,reveal.x,reveal.y).setScale(layer,reveal.scale,reveal.scale)
                .setAlpha(layer,reveal.amount).apply();
    }

    private void stopAnimation() {
        if (animation==null) return;
        animation.removeAllUpdateListeners();
        animation.removeAllListeners();
        animation.cancel();
        animation=null;
    }

    private void animateTo(float target) {
        stopAnimation();
        animation=ValueAnimator.ofFloat(reveal.amount,target);
        animation.setDuration(Math.max(1,Math.round((closing ? 140 : 180)*Math.abs(target-reveal.amount))));
        animation.setInterpolator(new android.view.animation.DecelerateInterpolator(1.5f));
        animation.addUpdateListener(a->{
            if (a!=animation || layer==null) return;
            try { place((float)a.getAnimatedValue()); }
            catch (Throwable failure) { ShellEntry.report(failure); dismiss(-1); }
        });
        animation.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator a) {
                if (a!=animation) return;
                animation=null;
                if (closing) dismiss(-1);
            }
        });
        animation.start();
    }

    private void armIdle() {
        removeCallbacks(expire);
        if (host!=null && !closing && !press.tracking()) postDelayed(expire,IDLE_MS);
    }

    private void collapse() {
        if (closing || host==null) return;
        closing=true;
        removeCallbacks(expire);
        press.cancel();
        if (!ValueAnimator.areAnimatorsEnabled() || reveal.amount<=0) { dismiss(-1); return; }
        try {
            // A disappearing panel must no longer claim new taps.
            android.os.IInterface window=(android.os.IInterface)callMethod(host,"getWindowToken");
            callMethod(manager,"setTouchRegion",window.asBinder(),new Region());
            animateTo(0);
        } catch (Throwable unavailable) { ShellEntry.report(unavailable); dismiss(-1); }
    }

    boolean trackingPress() { return press.tracking(); }

    void release() {
        removeCallbacks(expire);
        stopAnimation();
        if (frame!=null) { frame.close(); frame=null; }
        manager=null;
        press.cancel();
        if (host!=null) {
            SurfaceControlViewHost old=host;
            host=null;
            // Never destroy ViewRootImpl inside dispatchTouchEvent.
            owner.releaseCaptionHost(old);
        }
        if (layer!=null) {
            try (SurfaceControl.Transaction tx=new SurfaceControl.Transaction()) {
                if (layer.isValid()) tx.setVisibility(layer,false).reparent(layer,null).apply();
            } catch (Throwable e) { ShellEntry.report(e); }
            layer.release();
            layer=null;
        }
    }

    private int index(float x,float y) {
        if (!(y>=0 && y<getHeight())) return -1;
        for (int i=0;i<getChildCount();i++) {
            View child=getChildAt(i);
            if (x>=child.getLeft() && x<child.getRight()) return i;
        }
        return -1;
    }

    @Override public boolean dispatchHoverEvent(MotionEvent e) {
        if (host!=null && !closing && e.isFromSource(InputDevice.SOURCE_MOUSE) &&
                e.getActionMasked()!=MotionEvent.ACTION_HOVER_MOVE) armIdle();
        return super.dispatchHoverEvent(e);
    }

    private void cancelChild(MotionEvent e) {
        MotionEvent cancel=MotionEvent.obtain(e);
        cancel.setAction(MotionEvent.ACTION_CANCEL);
        try { super.dispatchTouchEvent(cancel); } finally { cancel.recycle(); }
    }

    @Override public boolean dispatchTouchEvent(MotionEvent e) {
        int a=e.getActionMasked();
        if (a==MotionEvent.ACTION_OUTSIDE) { dismiss(e.getDownTime()); return false; }
        if (host==null) return false;
        if (closing) return true;
        if (a==MotionEvent.ACTION_DOWN) {
            int choice=index(e.getX(),e.getY());
            ignoredPress=choice<0 || !Float.isFinite(e.getRawY()) || !inputReady(reveal.amount) ||
                    !GripPointer.primary(e.isFromSource(InputDevice.SOURCE_MOUSE),e.getButtonState());
            if (ignoredPress) return true;
            removeCallbacks(expire);
            if (animation!=null) {
                stopAnimation();
                place(1);
            }
            // Freeze the hit targets until UP. A partly open menu must
            // not move a different choice under a stationary finger.
            press.begin(choice,e.getX(),e.getY(),e.getRawY());
        } else if (ignoredPress) {
            if (a==MotionEvent.ACTION_UP || a==MotionEvent.ACTION_CANCEL) ignoredPress=false;
            return true;
        } else if (a==MotionEvent.ACTION_CANCEL || e.getPointerCount()!=1) {
            cancelChild(e);
            dismiss(-1);
            return true;
        } else {
            boolean had=press.clickable();
            boolean click=press.within(index(e.getX(),e.getY()),e.getX(),e.getY(),slop);
            boolean swipe=press.swipe(e.getRawY(),d);
            if (had && (!click || swipe)) cancelChild(e);
            if (swipe) { collapse(); return true; }
            if (a==MotionEvent.ACTION_UP) {
                if (click) {
                    int selected=index(e.getX(),e.getY());
                    CaptionPlan.Choice choice=selected>=0 && selected<getChildCount() ?
                            ((Item)getChildAt(selected)).choice : null;
                    cancelChild(e);
                    press.cancel();
                    ignoredPress=false;
                    if (choice!=null) owner.choose(this,choice);
                    return true;
                }
                press.cancel();
                if (animation!=null && animation.isPaused()) animation.resume();
                armIdle();
            }
            if (!click) return true;
        }
        return super.dispatchTouchEvent(e);
    }

    @android.annotation.SuppressLint("ViewConstructor")
    private final class Item extends View {
        final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        final CaptionPlan.Choice choice;
        final String label;
        float dx,dy;
        Item(Context ctx,CaptionPlan.Choice choice,String label) {
            super(ctx);
            this.choice=choice; this.label=label;
            setContentDescription(label);
            setPointerIcon(PointerIcon.getSystemIcon(ctx,PointerIcon.TYPE_HAND));
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            p.setTextAlign(Paint.Align.CENTER);
        }

        @Override public CharSequence getAccessibilityClassName() { return "android.widget.Button"; }
        @Override public boolean onHoverEvent(MotionEvent e) {
            if (e.isFromSource(InputDevice.SOURCE_MOUSE)) {
                boolean exit=e.getActionMasked()==MotionEvent.ACTION_HOVER_EXIT;
                float x=exit ? 0 : GripPointer.hoverOffset(e.getX(),getWidth(),hoverLimit);
                float y=exit ? 0 : GripPointer.hoverOffset(e.getY(),getHeight(),hoverLimit);
                if (x!=dx || y!=dy) { dx=x; dy=y; invalidate(); }
            }
            return super.onHoverEvent(e);
        }
        @Override protected void drawableStateChanged() { super.drawableStateChanged(); invalidate(); }
        @Override protected void onDraw(Canvas c) {
            float w=getWidth(),h=getHeight(),cx=w/2,cy=h*.36f,labelY=h*.74f;
            float u=Math.min(d,h/58);
            p.setStyle(Paint.Style.FILL);
            if (isPressed() || isHovered()) {
                // Translate the feedback only. The hit boxes must not follow the pointer.
                boolean mouse=isHovered() && !isPressed();
                float x=mouse ? dx : 0,y=mouse ? dy : 0;
                cx+=x; cy+=y; labelY+=y;
                float radius=mouse ? hoverRadius : 14*u;
                p.setColor(dark ? 0x22ffffff : 0x14012954);
                c.drawRoundRect(4*u+x,4*u+y,w-4*u+x,h-4*u+y,radius,radius,p);
            }
            p.setColor(choice==CaptionPlan.Choice.CLOSE ? (dark ? 0xffff8985 : 0xffbf272a)
                    : (dark ? Color.WHITE : 0xff162039));
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(2*u);
            float r=8*u;
            if (choice==CaptionPlan.Choice.FULL) {
                for (int i=0;i<4;i++) {
                    c.drawLine(cx-r,cy-r,cx-2*u,cy-r,p);
                    c.drawLine(cx-r,cy-r,cx-r,cy-2*u,p);
                    c.rotate(90,cx,cy);
                }
            } else if (choice==CaptionPlan.Choice.SMALL) {
                c.drawRoundRect(cx-10*u,cy-r,cx+10*u,cy+r,3*u,3*u,p);
                c.drawLine(cx-7*u,cy-3*u,cx+7*u,cy-3*u,p);
            } else if (choice==CaptionPlan.Choice.MINI) {
                c.drawRoundRect(cx-10*u,cy-r,cx+10*u,cy+r,3*u,3*u,p);
                p.setStyle(Paint.Style.FILL);
                c.drawRoundRect(cx+u,cy+u,cx+7*u,cy+5*u,u,u,p);
            } else if (choice==CaptionPlan.Choice.NEW) {
                c.drawRoundRect(cx-10*u,cy-r,cx+10*u,cy+r,3*u,3*u,p);
                c.drawLine(cx-4*u,cy,cx+4*u,cy,p);
                c.drawLine(cx,cy-4*u,cx,cy+4*u,p);
            } else if (choice==CaptionPlan.Choice.FIRST || choice==CaptionPlan.Choice.LAST) {
                c.save();
                if (split.axis==SplitTarget.Axis.VERTICAL) c.rotate(90,cx,cy);
                c.drawRoundRect(cx-10*u,cy-r,cx+10*u,cy+r,3*u,3*u,p);
                p.setStyle(Paint.Style.FILL);
                float x=choice==CaptionPlan.Choice.FIRST ? cx-7*u : cx+u;
                c.drawRoundRect(x,cy-5*u,x+6*u,cy+5*u,u,u,p);
                c.restore();
            } else {
                c.drawLine(cx-r,cy-r,cx+r,cy+r,p);
                c.drawLine(cx+r,cy-r,cx-r,cy+r,p);
            }
            p.setStyle(Paint.Style.FILL);
            p.setTextSize(Math.min(12*u,(w-6*u)/label.length()));
            c.drawText(label,cx,labelY-(p.ascent()+p.descent())*.5f,p);
        }
    }
}
