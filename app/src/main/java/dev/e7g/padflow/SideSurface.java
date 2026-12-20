package dev.e7g.padflow;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.hardware.HardwareBuffer;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.view.AttachedSurfaceControl;
import android.view.Choreographer;
import android.view.SurfaceControl;
import android.view.View;

/** A short-lived decorative pair inside the tap popup. No window, input,
 * application identity, view reference or launch callback on the worker. */
final class SideSurface extends HandlerThread implements Choreographer.VsyncCallback {
    private final int w,h,size;
    private final SideTap.Plate<Bitmap> spare;
    private final int stroke,radius;
    private boolean reused;
    private Drawable plate,mark;
    private SurfaceControl card,icon;
    private SurfaceControl.Transaction tx;
    private Choreographer clock;
    private volatile Handler queue;
    private volatile boolean ready,closed;
    private boolean scheduled;
    private final SideTap.Paint pose=new SideTap.Paint();
    private SideTap tap;
    private float left,top;
    private long fade=-1;
    private int duration;

    private SideSurface(int w,int h,int size,Drawable plate,Drawable mark,
                        SideTap.Plate<Bitmap> spare,int stroke,int radius) {
        super("PadFlow-tap",android.os.Process.THREAD_PRIORITY_DISPLAY);
        this.w=w; this.h=h; this.size=size;
        this.spare=spare; this.stroke=stroke; this.radius=radius;
        this.plate=plate; this.mark=mark;
    }

    static SideSurface prepare(int w,int h,int size,Drawable plate,Drawable mark,
                               SideTap.Plate<Bitmap> spare,int stroke,int radius) {
        if (!SideTap.Paint.supported(w,h,size,android.animation.ValueAnimator.getDurationScale()) ||
                plate==null || mark==null) return null;
        try {
            Drawable.ConstantState bg=plate.getConstantState(),image=mark.getConstantState();
            if (bg==null || image==null) return null;
            SideSurface result=new SideSurface(w,h,size,bg.newDrawable().mutate(),
                    image.newDrawable().mutate(),spare,stroke,radius);
            result.start();
            return result;
        } catch (RuntimeException | LinkageError unavailable) { return null; }
    }

    static Drawable background(int stroke,int radius) {
        var shape=new android.graphics.drawable.GradientDrawable();
        shape.setColor(0x604671ad);
        shape.setStroke(stroke,0xeeafcef9);
        shape.setCornerRadius(radius);
        return shape;
    }

    static void warm(SideTap.Plate<Bitmap> slot,int w,int h,int stroke,int radius) {
        try {
            Bitmap image=render(background(stroke,radius),w,h);
            if (!slot.offer(w,h,stroke,radius,image)) image.recycle();
        } catch (RuntimeException | LinkageError unavailable) { /* cold path */ }
    }

    boolean reused() { return reused; }

    private static Bitmap render(Drawable shape,int width,int height) {
        Bitmap cpu=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);
        try {
            shape.setBounds(0,0,width,height);
            shape.draw(new Canvas(cpu));
            Bitmap upload=cpu.copy(Bitmap.Config.HARDWARE,false);
            if (upload==null) throw new IllegalStateException("no texture");
            return upload;
        } finally { cpu.recycle(); }
    }

    private void bind(SurfaceControl surface,Bitmap upload) {
        try (HardwareBuffer buffer=upload.getHardwareBuffer()) {
            if (buffer==null) throw new IllegalStateException("no buffer");
            tx.setBuffer(surface,buffer);
        } finally { upload.recycle(); }
    }

    @Override protected void onLooperPrepared() {
        queue=new Handler(Looper.myLooper());
        try {
            if (closed) { dispose(); return; }
            clock=Choreographer.getInstance();
            tx=new SurfaceControl.Transaction();
            card=new SurfaceControl.Builder().setName("PadFlow/tap-card").setBufferSize(w,h).build();
            icon=new SurfaceControl.Builder().setName("PadFlow/tap-icon").setBufferSize(size,size)
                    .setParent(card).build();
            Bitmap cached=spare.take(w,h,stroke,radius);
            reused=cached!=null;
            bind(card,reused ? cached : render(plate,w,h));
            bind(icon,render(mark,size,size));
            tx.setLayer(card,1).setVisibility(card,false).setLayer(icon,1).setVisibility(icon,true).apply();
            ready=true;
        } catch (RuntimeException | LinkageError unavailable) {
            dispose();
        } finally { plate=mark=null; }
    }

    // UI: a late preparation is discarded, never awaited. The worker cannot
    // touch the published surfaces again until we post the first pulse.
    boolean attach(View root,SideTap flight,int x,int y,int px,int py) {
        if (!ready || closed || !root.isAttachedToWindow() || !root.isHardwareAccelerated()) return false;
        int[] actual=new int[2];
        root.getLocationOnScreen(actual);
        AttachedSurfaceControl host=root.getRootSurfaceControl();
        if (host==null || actual[0]!=px || actual[1]!=py) return false;
        try (SurfaceControl.Transaction parent=host.buildReparentTransaction(card)) {
            if (parent==null) return false;
            parent.apply();
            tap=flight;
            left=x; top=y;
            pose.init(w,h,size,px,py);
            return queue.post(this::request);
        } catch (RuntimeException | LinkageError unavailable) { return false; }
    }

    private void request() {
        if (closed || scheduled) return;
        scheduled=true;
        clock.postVsyncCallback(this);
    }

    void fade(int ms) {
        long now=SystemClock.uptimeMillis();
        if (!closed) queue.post(()->{
            fade=now;
            duration=ms;
            request();
        });
    }

    @Override public void onVsync(Choreographer.FrameData pulse) {
        scheduled=false;
        if (closed) return;
        try {
            long now=pulse.getFrameTimeNanos()/1_000_000L;
            float p=tap.progress(now);
            pose.place(tap,left,top,p,fade<0 ? 0 : now-fade,duration);
            if (pose.alpha<=0) { dispose(); return; }
            tx.setScale(card,pose.scale,pose.scale).setPosition(card,pose.x,pose.y)
                    .setAlpha(card,pose.alpha).setVisibility(card,true);
            tx.setScale(icon,pose.child,pose.child).setPosition(icon,pose.u,pose.v)
                    .setAlpha(icon,pose.iconAlpha);
            long id=pulse.getPreferredFrameTimeline().getVsyncId();
            if (id>=0) tx.setFrameTimeline(id);
            tx.apply();
            if (p<1 || fade>=0) request();
        } catch (RuntimeException | LinkageError unavailable) { dispose(); }
    }

    void cancel() {
        closed=true;
        Handler h=queue;
        if (h!=null) h.post(this::dispose);
    }

    private void dispose() {
        closed=true;
        if (scheduled) clock.removeVsyncCallback(this);
        if (tx!=null) { tx.close(); tx=null; }
        if (card!=null) {
            try (SurfaceControl.Transaction hide=new SurfaceControl.Transaction()) {
                hide.setVisibility(card,false).reparent(card,null).apply();
            } catch (RuntimeException | LinkageError detached) { /* host already gone */ }
            card.release(); card=null;
        }
        if (icon!=null) { icon.release(); icon=null; }
        Looper.myLooper().quitSafely();
    }
}
