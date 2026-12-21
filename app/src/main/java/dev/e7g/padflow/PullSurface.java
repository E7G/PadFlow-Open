package dev.e7g.padflow;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.RectF;
import android.hardware.HardwareBuffer;
import android.os.Handler;
import android.os.Looper;
import android.view.AttachedSurfaceControl;
import android.view.Choreographer;
import android.view.SurfaceControl;
import android.view.animation.AnimationUtils;
import static de.robv.android.xposed.XposedHelpers.callMethod;

/** One decorative child of the shade, without an input window. The icon
 * is an installed launcher icon, never the source row or its contents. */
final class PullSurface implements Choreographer.VsyncCallback {
    // Preparation knows neither the launch destination nor its clock.
    // Bind both on the UI thread, before publishing to the animation queue.
    private Handler shell;
    private EntryPolicy.Reveal reveal;
    private float initial;
    private RectF from;
    private Rect end;
    private final Rect crop=new Rect();
    private SurfaceControl card,image;
    private SurfaceControl.Transaction frame;
    private Choreographer clock;
    private boolean paired;
    private int size;
    private long start;
    private float offset,shown;
    private boolean parked;
    private volatile boolean cancelled;
    volatile boolean failed;
    volatile int pulses;

    // Worker: create only hidden, unparented surfaces. No waits on
    // the shade input loop or Shell's window management thread.
    boolean prepare(Bitmap icon,int color,float radius) {
        if (cancelled) return false;
        try {
            size=icon.getWidth();
            if (size<=0 || size!=icon.getHeight()) return false;
            SurfaceControl.Builder b=new SurfaceControl.Builder().setName("PadFlow/pull-card");
            callMethod(b,"setColorLayer");
            card=b.build();
            image=new SurfaceControl.Builder().setParent(card).setName("PadFlow/pull-icon")
                    .setBufferSize(size,size).build();
            frame=new SurfaceControl.Transaction();
            Bitmap gpu=icon.copy(Bitmap.Config.HARDWARE,false);
            try (HardwareBuffer buffer=gpu.getHardwareBuffer()) {
                callMethod(frame,"setColor",card,new float[]{
                        Color.red(color)/255f,Color.green(color)/255f,Color.blue(color)/255f});
                callMethod(frame,"setCornerRadius",card,radius);
                frame.setBuffer(image,buffer).setLayer(image,1).setVisibility(image,true)
                        .setLayer(card,1).setVisibility(card,false).apply();
            } finally { gpu.recycle(); }
            return true;
        } catch (Throwable unsupported) {
            dispose();
            if (unsupported instanceof VirtualMachineError fatal) throw fatal;
            return false;
        }
    }

    // UI: attach hidden first. The only deferred operation is visibility,
    // never a reparent, so a late host draw cannot resurrect a detached card.
    boolean start(AttachedSurfaceControl root,float elapsed,float progress,float alpha,
                  Handler shell,EntryPolicy.Reveal reveal,float initial,RectF from,Rect end,boolean paired) {
        if (root==null || shell.getLooper()==Looper.myLooper() || cancelled || this.shell!=null)
            return false;
        this.shell=shell;
        this.reveal=reveal;
        this.paired=paired;
        this.initial=initial;
        this.from=new RectF(from);
        this.end=new Rect(end);
        try (SurfaceControl.Transaction parent=root.buildReparentTransaction(card);
             SurfaceControl.Transaction show=new SurfaceControl.Transaction()) {
            if (parent==null) return false;
            start=AnimationUtils.currentAnimationTimeMillis()*1_000_000L;
            shown=progress;
            offset=elapsed;
            place(parent,progress,alpha);
            parent.apply();
            if (!root.applyTransactionOnDraw(show.setVisibility(card,true))) return false;
            return shell.post(this::schedule);
        } catch (RuntimeException | LinkageError unavailable) { return false; }
    }

    private void place(SurfaceControl.Transaction tx,float p,float alpha) {
        float x=from.left+(end.left-from.left)*p,y=from.top+(end.top-from.top)*p;
        int w=Math.round(from.width()+(end.width()-from.width())*p);
        int h=Math.round(from.height()+(end.height()-from.height())*p);
        crop.set(0,0,w,h);
        tx.setCrop(card,crop).setPosition(card,x,y).setAlpha(card,alpha);
        // Child inherits parent opacity; do not multiply it twice.
        tx.setPosition(image,(w-size)*.5f,(h-size)*.5f)
                .setVisibility(image,EntryPolicy.bannerIcon(alpha)>0);
    }

    private void schedule() {
        if (cancelled) return;
        try {
            if (clock==null) {
                // Match the horizontal peer on the same animation Looper.
                // Two clocks can assign consecutive writes to one display.
                if (!paired) try {
                    clock=(Choreographer)de.robv.android.xposed.XposedHelpers
                            .callStaticMethod(Choreographer.class,"getSfInstance");
                } catch (RuntimeException | LinkageError ignored) { /* use the application clock */ }
                if (clock==null) clock=Choreographer.getInstance();
            }
            clock.postVsyncCallback(this);
        } catch (RuntimeException | LinkageError unavailable) { failed=true; dispose(); }
    }

    @Override public void onVsync(Choreographer.FrameData pulse) {
        if (cancelled || frame==null) return;
        try {
            long tick=pulse.getFrameTimeNanos();
            // start is rounded down to whole milliseconds by AnimationUtils.
            // A sub-ms delta can be the original UI pulse, not a new step.
            if (tick<=start || (paired && tick-start<1_000_000L)) { schedule(); return; }
            float elapsed=EntryPolicy.surfaceTime(offset,start,tick);
            float phase=reveal.travel(elapsed);
            float fade=reveal.sample(elapsed);
            if (fade>=1) { dispose(); return; }
            float p=Math.max(shown,EntryPolicy.coverStep(shown,phase));
            // Holding a fully opaque, landed cover does not require a
            // new SurfaceControl transaction on every display pulse.
            boolean hold=p==1 && fade==.4f;
            if (hold && parked) { schedule(); return; }
            parked=hold;
            place(frame,p,EntryPolicy.coverAlpha(initial,fade,reveal));
            long id=pulse.getPreferredFrameTimeline().getVsyncId();
            if (id>=0) frame.setFrameTimeline(id);
            // Book the next pulse before a potentially blocking submit.
            // Both callbacks run on this Looper; disposal removes the booking.
            schedule();
            if (frame==null || cancelled) return;
            frame.apply();
            pulses++;
            shown=p;
        } catch (RuntimeException | LinkageError unavailable) {
            failed=true;
            dispose();
        }
    }

    // After start, only Shell writes the surfaces. Preparation that misses
    // the flight is instead disposed by the receiver of the worker result.
    void cancel(boolean running) {
        cancelled=true;
        if (running) shell.post(this::dispose);
    }

    void dispose() {
        if (clock!=null) { clock.removeVsyncCallback(this); clock=null; }
        if (frame!=null) { frame.close(); frame=null; }
        PullTarget.dispose(card);
        card=null;
        if (image!=null) { image.release(); image=null; }
    }
}
