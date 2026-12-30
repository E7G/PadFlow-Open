package dev.e7g.padflow;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.hardware.HardwareBuffer;
import android.os.Bundle;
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
    private SurfaceControl card,icon,twin,badge;
    private boolean paired;
    private float hz;
    private volatile boolean attached,retired;
    private volatile long firstTick=Long.MIN_VALUE;
    private float published;
    private boolean advanced;
    private volatile boolean primed;
    private final SideTap.PulseGap gap=new SideTap.PulseGap();
    private final Runnable checkGap=this::bridgeGap;

    boolean primed() { return primed; }

    long firstTick() { return firstTick==Long.MIN_VALUE ? -999 : firstTick; }
    // An optional one-shot readiness signal for a host that has already
    // committed. Never keep the UI or the owning activity alive here.
    private java.lang.ref.WeakReference<Handler> signal;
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
                               SideTap.Plate<Bitmap> spare,int stroke,int radius,boolean paired,Handler prepared) {
        if (!SideTap.Paint.supported(w,h,size,android.animation.ValueAnimator.getDurationScale()) ||
                plate==null || mark==null) return null;
        try {
            Drawable.ConstantState bg=plate.getConstantState(),image=mark.getConstantState();
            if (bg==null || image==null) return null;
            SideSurface result=new SideSurface(w,h,size,bg.newDrawable().mutate(),
                    image.newDrawable().mutate(),spare,stroke,radius);
            result.paired=paired;
            if (prepared!=null) result.signal=new java.lang.ref.WeakReference<>(prepared);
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

    // Only the UI can claim a held press. Never wait for a worker.
    boolean prepared(int width,int height,int pixels,int line,int corner) {
        return prepared(width,height,pixels,line,corner,true);
    }

    boolean prepared(int width,int height,int pixels,int line,int corner,boolean pair) {
        return ready && !closed && paired==pair && !attached && w==width && h==height &&
                size==pixels && stroke==line && radius==corner;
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

    // Only static, density-resolved row artwork. A launch still uses
    // the original drawable and the exact same identity checks as before.
    record Art(Drawable source,Bitmap pixels) {
        private static boolean fixed(Drawable d) {
            if (d==null || d.isStateful() || d.isAutoMirrored() ||
                    d instanceof android.graphics.drawable.Animatable) return false;
            Class<?> type=d.getClass();
            if (type==android.graphics.drawable.AdaptiveIconDrawable.class) {
                var layers=(android.graphics.drawable.AdaptiveIconDrawable)d;
                return fixed(layers.getBackground()) && fixed(layers.getForeground());
            }
            return type==android.graphics.drawable.BitmapDrawable.class ||
                    type==android.graphics.drawable.ColorDrawable.class ||
                    type==android.graphics.drawable.VectorDrawable.class;
        }

        // Existing picker loader, before publishing to the UI. Some
        // hardware-only drawables cannot draw into a software canvas.
        static Art load(Drawable icon,int edge,android.content.res.Resources res) {
            if (!SideRail.tileFits(edge,edge,edge)) return new Art(icon,null);
            Bitmap tile=null;
            try {
                if (!fixed(icon) || icon.getConstantState()==null) return new Art(icon,null);
                Drawable copy=icon.getConstantState().newDrawable(res).mutate();
                if (copy==icon) return new Art(icon,null);
                copy.setBounds(0,0,edge,edge);
                tile=Bitmap.createBitmap(edge,edge,Bitmap.Config.ARGB_8888);
                Canvas canvas=new Canvas(tile);
                copy.draw(canvas);
                // Anti-alias the outside edge once, not a new path clip
                // for each hardware draw of each visible row.
                RoundedIcon.trim(canvas,copy.getBounds());
                tile.prepareToDraw();
                return new Art(icon,tile);
            } catch (RuntimeException unsupported) {
                if (tile!=null) tile.recycle();
                return new Art(icon,null);
            }
        }

        boolean draw(Canvas canvas,Drawable bound,android.graphics.Rect box) {
            if (pixels==null || source!=bound ||
                    !SideRail.tileFits(pixels.getWidth(),box.width(),box.height())) return false;
            canvas.drawBitmap(pixels,null,box,null);
            return true;
        }
    }

    // Each owner gets its own mask. Cache only geometry, never artwork
    // or pixels. The drawing thread can reuse it until the bounds change.
    static class RoundedIcon extends android.graphics.drawable.DrawableWrapper {
        private final android.graphics.Path mask=new android.graphics.Path();

        RoundedIcon(Drawable icon) { super(icon); }

        @Override protected void onBoundsChange(android.graphics.Rect bounds) {
            super.onBoundsChange(bounds);
            shape(mask,bounds);
        }

        // Only for a private ARGB bitmap, never the host canvas.
        static void trim(Canvas canvas,android.graphics.Rect bounds) {
            var mask=new android.graphics.Path();
            shape(mask,bounds);
            mask.toggleInverseFillType();
            var erase=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            erase.setBlendMode(android.graphics.BlendMode.CLEAR);
            canvas.drawPath(mask,erase);
        }

        private static void shape(android.graphics.Path mask,android.graphics.Rect bounds) {
            mask.rewind();
            float unit=SideRail.iconUnit(bounds.width(),bounds.height());
            if (unit>0) mask.addRoundRect(bounds.left+unit,bounds.top+unit,
                    bounds.right-unit,bounds.bottom-unit,14*unit,14*unit,
                    android.graphics.Path.Direction.CW);
        }

        @Override public void draw(Canvas canvas) {
            int save=canvas.save();
            try {
                if (canvas.clipPath(mask)) super.draw(canvas);
            } finally { canvas.restoreToCount(save); }
        }
    }

    private void bind(SurfaceControl surface,SurfaceControl alternate,Bitmap upload) {
        try (HardwareBuffer buffer=upload.getHardwareBuffer()) {
            if (buffer==null) throw new IllegalStateException("no buffer");
            tx.setBuffer(surface,buffer);
            if (alternate!=null) tx.setBuffer(alternate,buffer);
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
            if (paired) {
                twin=new SurfaceControl.Builder().setName("PadFlow/tap-linked-card").setBufferSize(w,h).build();
                badge=new SurfaceControl.Builder().setName("PadFlow/tap-linked-icon").setBufferSize(size,size)
                        .setParent(twin).build();
                tx.setLayer(twin,1).setVisibility(twin,false).setLayer(badge,1).setVisibility(badge,true);
            }
            bind(card,twin,reused ? cached : render(plate,w,h));
            bind(icon,badge,render(new RoundedIcon(mark),size,size));
            tx.setLayer(card,1).setVisibility(card,false).setLayer(icon,1).setVisibility(icon,true).apply();
            // Reserve one pulse while the UI confirms the click. A pulse
            // before attach does nothing and never reschedules itself.
            if (paired) request();
            ready=true;
        } catch (RuntimeException | LinkageError unavailable) {
            dispose();
        } finally {
            plate=mark=null;
            Handler target=signal==null ? null : signal.get();
            signal=null;
            if (target!=null) target.sendEmptyMessage(0);
        }
    }

    // UI: a late preparation is discarded, never awaited. The worker cannot
    // touch the published surfaces until we publish the attached flag.
    boolean attach(View root,SideTap flight,int x,int y,int px,int py) {
        if (!ready || closed || !root.isAttachedToWindow() || !root.isHardwareAccelerated()) return false;
        int[] actual=new int[2];
        root.getLocationOnScreen(actual);
        AttachedSurfaceControl host=root.getRootSurfaceControl();
        if (host==null || actual[0]!=px || actual[1]!=py) return false;
        try (SurfaceControl.Transaction parent=host.buildReparentTransaction(card)) {
            if (parent==null) return false;
            if (twin!=null) {
                try (SurfaceControl.Transaction extra=host.buildReparentTransaction(twin)) {
                    if (extra==null) return false;
                    parent.merge(extra);
                }
            }
            tap=flight;
            if (root.getDisplay()!=null) hz=root.getDisplay().getRefreshRate();
            left=x; top=y;
            pose.init(w,h,size,px,py);
            // Publish exactly once. A late worker update must never undo a
            // visibility switch made by the host in its bounds transaction.
            published=tap.progress(SystemClock.uptimeMillis());
            pose.place(tap,x,y,tap.preview(published),0,0);
            draw(parent,card,icon,pose);
            parent.setVisibility(card,true).apply();
            attached=true;
            if (!queue.post(this::request)) return false;
            if (tap.canStart(hz)) queue.postAtTime(this::prime,tap.start+SideTap.FIRST_MS);
            return true;
        } catch (RuntimeException | LinkageError unavailable) { return false; }
    }

    static void draw(SurfaceControl.Transaction tx,SurfaceControl panel,SurfaceControl mark,SideTap.Paint pose) {
        tx.setScale(panel,pose.scale,pose.scale).setPosition(panel,pose.x,pose.y).setAlpha(panel,pose.alpha);
        tx.setScale(mark,pose.child,pose.child).setPosition(mark,pose.u,pose.v).setAlpha(mark,pose.iconAlpha);
    }

    // Three disposable decorations only. No host parent, task surface,
    // input token, screenshots or application buffers leave the Picker.
    static final String RETIRE_TO="tap.retireTo";

    void offer(Bundle request,int shell) {
        if (closed || twin==null) return;
        Linked.write(request,card,twin,badge,size);
        // Only Shell gets this one-flight endpoint. Its authenticated
        // commit receipt need not queue behind Picker's teardown on main.
        Handler h=queue;
        if (shell<0 || h==null) return;
        long sent=SystemClock.elapsedRealtime();
        var endpoint=Handler.createAsync(h.getLooper(),message->{
            if (message.what==SideArrival.RETIRE && !closed && !retired &&
                    SideArrival.acceptRetire(shell,message.sendingUid,sent,SystemClock.elapsedRealtime())) {
                retire();
                if (android.os.Trace.isEnabled()) android.os.Trace.setCounter("PF.tap.retire",1);
            }
            return true;
        });
        request.putParcelable(RETIRE_TO,new android.os.Messenger(endpoint));
    }

    static final class Linked implements AutoCloseable {
        final SurfaceControl local,panel,mark;
        final int size;
        android.os.Messenger receipt;
        private Linked(SurfaceControl local,SurfaceControl panel,SurfaceControl mark,int size) {
            this.local=local; this.panel=panel; this.mark=mark; this.size=size;
        }
        static void write(Bundle b,SurfaceControl local,SurfaceControl panel,SurfaceControl mark,int size) {
            b.putParcelable("tap.local",local);
            b.putParcelable("tap.panel",panel);
            b.putParcelable("tap.mark",mark);
            b.putInt("tap.size",size);
        }
        static Linked read(Bundle b) {
            if (b==null || !b.containsKey("tap.local")) return null;
            SurfaceControl a=null,c=null,d=null;
            try {
                a=b.getParcelable("tap.local",SurfaceControl.class);
                c=b.getParcelable("tap.panel",SurfaceControl.class);
                d=b.getParcelable("tap.mark",SurfaceControl.class);
                int size=b.getInt("tap.size");
                if (a!=null && c!=null && d!=null && a.isValid() && c.isValid() && d.isValid()
                        && size>0 && size<=256) return new Linked(a,c,d,size);
            } catch (RuntimeException invalid) { /* geometry-only handoff */ }
            if (a!=null) a.release();
            if (c!=null) c.release();
            if (d!=null) d.release();
            return null;
        }
        public void close() { local.release(); panel.release(); mark.release(); }
    }

    private void request() {
        if (closed || scheduled || retired) return;
        scheduled=true;
        clock.postVsyncCallback(this);
    }

    // Only a receipt for the first committed linked frame can retire
    // this local copy. The popup still owns both surfaces until cancel.
    void retire() { retired=true; }

    void fade(int ms) {
        long now=SystemClock.uptimeMillis();
        if (!closed) queue.post(()->{
            fade=now;
            duration=ms;
            request();
        });
    }

    // Same worker as onVsync, once only. No frame token is borrowed.
    // The next pulse still owns normal playback, even if this was late.
    private void prime() {
        if (closed || retired || !attached) return;
        long now=SystemClock.uptimeMillis();
        if (!tap.prime(now,advanced,fade>=0)) return;
        float p=tap.progress(now);
        if (p<=published) return;
        try {
            pose.place(tap,left,top,tap.preview(p),0,0);
            draw(tx,card,icon,pose);
            tx.apply();
            published=p;
            primed=true;
            long age=now-tap.start;
            if (android.os.Trace.isEnabled()) android.os.Trace.setCounter("PF.tap.prime",age);
            long wake=gap.afterPrime(age);
            if (wake>0) queue.postAtTime(checkGap,tap.start+wake);
        } catch (RuntimeException | LinkageError unavailable) { dispose(); }
    }

    private void bridgeGap() {
        if (closed || retired || !attached || !scheduled || fade>=0) return;
        long now=SystemClock.uptimeMillis();
        long wake=gap.wake(now-tap.start);
        if (wake>0) { queue.postAtTime(checkGap,tap.start+wake); return; }
        if (wake!=0) return;
        if (!publishBridge(now,advanced ? "PF.tap.bridge" : "PF.tap.startBridge")) return;
        long last=SideTap.PulseGap.lastWake(now-tap.start,advanced);
        if (last>0) queue.postAtTime(()->finishStart(last),tap.start+last);
    }

    private void finishStart(long at) {
        if (closed || retired || !attached || !scheduled || fade>=0) return;
        long now=SystemClock.uptimeMillis();
        if (SideTap.PulseGap.lastDue(at,now-tap.start,advanced))
            publishBridge(now,"PF.tap.lastBridge");
    }

    private boolean publishBridge(long now,String marker) {
        float p=tap.progress(now);
        if (p<=published) return false;
        try {
            // No borrowed timeline ID, no prediction or replay on a late pulse.
            pose.place(tap,left,top,tap.preview(p),0,0);
            draw(tx,card,icon,pose);
            tx.apply();
            published=p;
            if (android.os.Trace.isEnabled()) android.os.Trace.setCounter(marker,now-tap.start);
            return true;
        } catch (RuntimeException | LinkageError unavailable) {
            dispose();
            return false;
        }
    }

    @Override public void onVsync(Choreographer.FrameData pulse) {
        scheduled=false;
        if (closed || !attached || retired) return;
        try {
            long now=pulse.getFrameTimeNanos()/1_000_000L;
            if (firstTick==Long.MIN_VALUE) firstTick=now-tap.start;
            float p=tap.progress(tap.previewTime(now,paired,hz));
            if (p<=published && fade<0) {
                if (p<1) request();
                return; // never replay an already committed sample
            }
            p=Math.max(published,p);
            advanced=true;
            pose.place(tap,left,top,tap.preview(p),fade<0 ? 0 : now-fade,duration);
            if (pose.alpha<=0) { dispose(); return; }
            draw(tx,card,icon,pose);
            long id=pulse.getPreferredFrameTimeline().getVsyncId();
            if (id>=0) tx.setFrameTimeline(id);
            if (p<1 || fade>=0) request();
            if (fade<0 && tap.canPrime(paired,hz)) {
                long wake=gap.book(now-tap.start);
                if (wake>0) queue.postAtTime(checkGap,tap.start+wake);
            }
            if (android.os.Trace.isEnabled()) {
                android.os.Trace.setCounter("PF.tap.tick",now-tap.start);
                android.os.Trace.beginSection("PF.tap.apply");
                try { tx.apply(); }
                finally { android.os.Trace.endSection(); }
            } else tx.apply();
            published=p;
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
                if (twin!=null) hide.setVisibility(twin,false).reparent(twin,null);
                hide.setVisibility(card,false).reparent(card,null).apply();
            } catch (RuntimeException | LinkageError detached) { /* host already gone */ }
            card.release(); card=null;
        }
        if (icon!=null) { icon.release(); icon=null; }
        if (badge!=null) { badge.release(); badge=null; }
        if (twin!=null) { twin.release(); twin=null; }
        Looper.myLooper().quitSafely();
    }
}
