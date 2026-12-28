package dev.e7g.padflow;

import android.content.Context;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.FrameLayout;
import static de.robv.android.xposed.XposedHelpers.*;

/** One small task child, not an overlay spanning the display. Shell looper only. */
@android.annotation.SuppressLint({"ViewConstructor","RtlHardcoded"}) // Physical display edges
final class SideHandle extends FrameLayout {
    private final float d;
    private final int slop;
    private final ShellBubbleEdge exclusions;
    private final BubbleHit strip=new BubbleHit();
    private SurfaceControl layer;
    private SurfaceControlViewHost host;
    interface Commit { void place(boolean left,int center); }
    private final SideRail rail;
    private final Commit commit;
    private final View bar;
    private final SideRail.Capsule line;
    private final SideRail.Drag drag=new SideRail.Drag();
    private final int w,h;
    private int screen,rotation;
    private boolean onLeft;
    private final SurfaceControl.Transaction preview=new SurfaceControl.Transaction();
    private final Runnable hold=this::beginHold;
    private boolean following,emphasized;

    SideHandle(Context ctx,Runnable open,ShellBubbleEdge exclusions,SideRail rail,Commit commit) {
        super(ctx);
        this.exclusions=exclusions;
        this.rail=rail;
        this.commit=commit;
        d=getResources().getDisplayMetrics().density;
        w=Math.round(18*d); h=Math.round(74*d);
        slop=ViewConfiguration.get(ctx).getScaledTouchSlop();
        setContentDescription("小窗侧边栏，向内拉或点按，长按拖动换边");
        setFilterTouchesWhenObscured(true);
        setOnClickListener(v->open.run());
        bar=new View(ctx);
        GradientDrawable bg=new GradientDrawable();
        line=new SideRail.Capsule(d,w);
        bg.setCornerRadius(line.width*.5f);
        boolean night=(getResources().getConfiguration().uiMode &
                android.content.res.Configuration.UI_MODE_NIGHT_MASK)==
                android.content.res.Configuration.UI_MODE_NIGHT_YES;
        // Keep the hit strip unchanged, but use a slimmer contrast-safe
        // capsule instead of the muddy gray block.
        bg.setColor(night ? 0xccdce4ee : 0xcc24334a);
        bg.setStroke(Math.max(1,Math.round(.5f*d)),night ? 0x66ffffff : 0x553fffff);
        bar.setBackground(bg);
        LayoutParams lp=new LayoutParams(line.width,line.height,Gravity.CENTER_VERTICAL|Gravity.RIGHT);
        lp.rightMargin=line.inset;
        addView(bar,lp);
    }

    void show(SurfaceControl task,int width,int top) {
        Context ctx=getContext();
        SurfaceControl.Builder builder=new SurfaceControl.Builder().setParent(task).setName("PadFlow/edge");
        callMethod(builder,"setContainerLayer");
        layer=builder.build();
        Object wm=newInstance(findClass("android.view.WindowlessWindowManager",null),
                getResources().getConfiguration(),layer,null);
        host=(SurfaceControlViewHost)newInstance(SurfaceControlViewHost.class,ctx,ctx.getDisplay(),
                wm,"PadFlowEdge");
        WindowManager.LayoutParams p=new WindowManager.LayoutParams(w,h,
                WindowManager.LayoutParams.TYPE_APPLICATION,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL|
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,PixelFormat.TRANSLUCENT);
        p.setTitle("PadFlowEdge");
        callMethod(host,"setView",this,p);
        move(width,top);
    }

    boolean reusable() {
        return layer!=null && layer.isValid() && host!=null && isAttachedToWindow();
    }

    private boolean current(int width,int top) {
        return !strip.empty() && strip.t==top && screen==width && onLeft==rail.left();
    }

    void move(int width,int top) {
        if (current(width,top) || (top<0 && strip.empty())) return;
        try (SurfaceControl.Transaction tx=new SurfaceControl.Transaction()) {
            if (move(width,top,tx)) tx.apply();
        }
    }

    boolean move(int width,int top,SurfaceControl.Transaction tx) {
        if (current(width,top) || layer==null || !layer.isValid() || (top<0 && strip.empty())) return false;
        cancel(false);
        if (top<0) {
            if (strip.clear()) {
                tx.setVisibility(layer,false);
                exclusions.changed(strip);
            }
            return true;
        }
        screen=width;
        onLeft=rail.left();
        paintPull(0);
        int left=onLeft ? 0 : width-w;
        tx.setPosition(layer,left,top).setLayer(layer,1_000_001).setVisibility(layer,true);
        // Reserve only this task's live strip in logical coordinates.
        strip.l=left; strip.t=top; strip.r=left+w; strip.b=top+h;
        exclusions.changed(strip);
        return true;
    }

    private void paintPull(float pull) {
        float scale=1+.15f*pull;
        bar.setTranslationX(line.offset(onLeft,pull));
        bar.setScaleX(scale);
        bar.setScaleY(scale);
    }

    private void beginHold() { if (drag.hold()) emphasize(); }
    private void emphasize() {
        if (emphasized) return;
        emphasized=true;
        bar.setTranslationX(line.offset(onLeft,0));
        bar.setScaleX(1.6f);
        bar.setScaleY(Math.min(h,72.59f*d)/line.height);
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
    }

    private void cancel(boolean restore) {
        removeCallbacks(hold);
        paintPull(0);
        if (following && restore && !strip.empty() && layer!=null && layer.isValid())
            preview.setPosition(layer,strip.l,strip.t).apply();
        emphasized=following=false;
        drag.cancel();
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        int a=e.getActionMasked();
        if (strip.empty() || layer==null || !layer.isValid()) return false;
        try {
            if (a==MotionEvent.ACTION_DOWN) {
                cancel(true);
                if (!GripPointer.primary(e.isFromSource(InputDevice.SOURCE_MOUSE),e.getButtonState())) return false;
                rotation=getDisplay().getRotation();
                drag.begin(e.getRawX(),e.getRawY());
                postDelayed(hold,SideRail.Drag.HOLD_MS);
            } else if (a==MotionEvent.ACTION_CANCEL || e.getPointerCount()!=1 ||
                    getDisplay().getRotation()!=rotation) {
                cancel(true);
            } else if (a==MotionEvent.ACTION_MOVE || a==MotionEvent.ACTION_UP) {
                long elapsed=e.getEventTime()-e.getDownTime();
                drag.update(e.getRawX(),e.getRawY(),slop,elapsed);
                if (drag.held) emphasize();
                if (a==MotionEvent.ACTION_UP) {
                    boolean moved=drag.moving,open=drag.open(onLeft,d,slop,elapsed);
                    int center=strip.t+h/2+drag.dy;
                    boolean left=drag.goesLeft(onLeft,screen);
                    // A rejected drop retains the original reservation.
                    if (moved) commit.place(left,center);
                    cancel(true);
                    if (open) performClick();
                } else if (drag.moving) {
                    int height=getResources().getDisplayMetrics().heightPixels;
                    int x=Math.max(0,Math.min(screen-w,strip.l+drag.dx));
                    int y=Math.max(0,Math.min(height-h,strip.t+drag.dy));
                    preview.setPosition(layer,x,y).apply();
                    following=true;
                } else if (!drag.held) {
                    paintPull(drag.pull(onLeft,screen,elapsed));
                }
            }
        } catch (RuntimeException | LinkageError stale) {
            cancel(false);
            ShellEntry.report(stale);
        }
        return true;
    }
    @Override public boolean performClick() { return super.performClick(); }

    void release() {
        if (strip.clear()) exclusions.changed(strip);
        cancel(false);
        preview.close();
        setOnClickListener(null);
        try { if (host!=null) host.release(); }
        catch (Throwable failure) { ShellEntry.report(failure); }
        finally { host=null; }
        if (layer==null) return;
        try (SurfaceControl.Transaction tx=new SurfaceControl.Transaction()) {
            if (layer.isValid()) tx.reparent(layer,null).apply();
        } catch (Throwable failure) { ShellEntry.report(failure); }
        finally { layer.release(); layer=null; }
    }
}
