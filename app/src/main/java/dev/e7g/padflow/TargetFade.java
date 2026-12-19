package dev.e7g.padflow;

import android.animation.ValueAnimator;
import android.os.Handler;
import android.view.Choreographer;
import android.view.SurfaceControl;
import static de.robv.android.xposed.XposedHelpers.callMethod;

/** One instance per release. The WM animation looper advances just the
 * alpha; Shell can re-anchor or cancel without racing disposal. Never
 * retain a task, animation leash, window or application content. */
final class TargetFade implements Choreographer.VsyncCallback,Runnable {
    private SurfaceControl layer;
    private SurfaceControl.Transaction tx;
    private Choreographer clock;
    private Handler owner;
    final int id;
    private long start,duration;
    private float alpha;

    TargetFade(int taskId) { id=taskId; }

    synchronized void start(SurfaceControl outgoing,float from,Object decor) {
        layer=outgoing;
        try {
            duration=TargetPose.duration(ValueAnimator.getDurationScale());
            if (duration==0 || !layer.isValid()) { run(); return; }
            alpha=from;
            start=System.nanoTime();
            owner=ShellEntry.animationHandler(decor);
            if (!owner.postDelayed(this,duration/1_000_000L+100) || !owner.post(this::begin)) run();
        } catch (Throwable e) { run(); ShellEntry.report(e); }
    }

    private synchronized void begin() {
        if (layer==null) return;
        try {
            clock=Choreographer.getInstance();
            tx=new SurfaceControl.Transaction();
            clock.postVsyncCallback(this);
        } catch (Throwable e) { run(); ShellEntry.report(e); }
    }

    // The task may have changed parents by the time Shell starts the
    // confirmed fullscreen animation. Keep the color layer just behind it.
    synchronized void follow(SurfaceControl.Transaction first,SurfaceControl leash) {
        if (layer==null) return;
        try {
            if (!layer.isValid()) { run(); return; }
            callMethod(first,"setRelativeLayer",layer,leash,-1);
        } catch (Throwable e) { run(); ShellEntry.report(e); }
    }

    @Override public synchronized void onVsync(Choreographer.FrameData pulse) {
        if (layer==null) return;
        try {
            float f=TargetPose.fraction(pulse.getFrameTimeNanos()-start,duration);
            if (f>=1 || !layer.isValid() || !ValueAnimator.areAnimatorsEnabled()) {
                run();
                return;
            }
            if (f>0) {
                long timeline=pulse.getPreferredFrameTimeline().getVsyncId();
                if (timeline>=0) tx.setFrameTimeline(timeline);
                tx.setAlpha(layer,alpha*(1-f)).apply();
            }
            clock.postVsyncCallback(this);
        } catch (Throwable e) { run(); ShellEntry.report(e); }
    }

    @Override public synchronized void run() {
        if (layer==null) return;
        SurfaceControl outgoing=layer;
        layer=null;
        try {
            if (owner!=null) owner.removeCallbacks(this);
            if (clock!=null) clock.removeVsyncCallback(this);
            if (tx!=null) tx.close();
        } finally {
            tx=null; owner=null; clock=null;
            PullTarget.dispose(outgoing);
        }
    }
}
