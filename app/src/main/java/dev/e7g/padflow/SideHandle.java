package dev.e7g.padflow;

import android.content.Context;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.FrameLayout;
import static de.robv.android.xposed.XposedHelpers.*;

/** One small task child, not an overlay spanning the display. Shell looper only. */
@android.annotation.SuppressLint({"ViewConstructor","RtlHardcoded"}) // Physical right edge
final class SideHandle extends FrameLayout {
    private final float d;
    private final int slop;
    private final ShellBubbleEdge exclusions;
    private final BubbleHit strip=new BubbleHit();
    private SurfaceControl layer;
    private SurfaceControlViewHost host;
    private float x,y;
    private boolean tracking;

    SideHandle(Context ctx,Runnable open,ShellBubbleEdge exclusions) {
        super(ctx);
        this.exclusions=exclusions;
        d=getResources().getDisplayMetrics().density;
        slop=ViewConfiguration.get(ctx).getScaledTouchSlop();
        setContentDescription("小窗侧边栏，向内拉或点按");
        setFilterTouchesWhenObscured(true);
        setOnClickListener(v->open.run());
        View bar=new View(ctx);
        GradientDrawable bg=new GradientDrawable();
        bg.setCornerRadius(4*d);
        bg.setColor(0xbb728298);
        bg.setStroke(Math.max(1,Math.round(.7f*d)),0xccffffff);
        bar.setBackground(bg);
        LayoutParams lp=new LayoutParams(Math.round(5*d),Math.round(54*d),
                Gravity.CENTER_VERTICAL|Gravity.RIGHT);
        lp.rightMargin=Math.round(3*d);
        addView(bar,lp);
    }

    void show(SurfaceControl task,int width,int top) {
        Context ctx=getContext();
        int w=Math.round(18*d),h=Math.round(74*d);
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

    void move(int width,int top) {
        if (!strip.empty() && strip.t==top && strip.r==width) return;
        if (top<0 && strip.empty()) return;
        try (SurfaceControl.Transaction tx=new SurfaceControl.Transaction()) {
            move(width,top,tx);
            tx.apply();
        }
    }

    boolean move(int width,int top,SurfaceControl.Transaction tx) {
        if (!strip.empty() && strip.t==top && strip.r==width) return false;
        if (layer==null || !layer.isValid()) return false;
        if (top<0 && strip.empty()) return false;
        tracking=false;
        if (top<0) {
            if (strip.clear()) {
                tx.setVisibility(layer,false);
                exclusions.changed(strip);
            }
            return true;
        }
        int w=Math.round(18*d),h=Math.round(74*d);
        tx.setPosition(layer,width-w,top).setLayer(layer,1_000_001).setVisibility(layer,true);
        // Windowless hosts don't forward View gesture exclusions on clover.
        // Reserve only this task's live input strip, in logical coordinates.
        strip.l=width-w; strip.t=top; strip.r=width; strip.b=top+h;
        exclusions.changed(strip);
        return true;
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        int a=e.getActionMasked();
        if (a==MotionEvent.ACTION_DOWN) {
            if (!GripPointer.primary(e.isFromSource(InputDevice.SOURCE_MOUSE),e.getButtonState())) return false;
            x=e.getRawX(); y=e.getRawY();
            tracking=true;
        } else if (a==MotionEvent.ACTION_CANCEL || e.getPointerCount()!=1) {
            tracking=false;
        } else if (a==MotionEvent.ACTION_UP && tracking) {
            tracking=false;
            if (EntryPolicy.openEdge(e.getRawX()-x,e.getRawY()-y,d,slop,e.getEventTime()-e.getDownTime()))
                performClick();
        }
        return true;
    }
    @Override public boolean performClick() { return super.performClick(); }

    void release() {
        if (strip.clear()) exclusions.changed(strip);
        tracking=false;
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
