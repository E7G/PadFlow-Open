package dev.e7g.padflow;

import android.animation.ValueAnimator;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.hardware.HardwareBuffer;
import android.view.AttachedSurfaceControl;
import android.view.Choreographer;
import android.view.SurfaceControl;
import android.view.View;
import android.view.ViewGroup;

/** One inputless child of the Shell drag window per icon drag. Nothing
 * persists across sessions, including after a native split-zone exit. */
final class DockSurface implements Choreographer.VsyncCallback, View.OnAttachStateChangeListener {
    private final ViewGroup parent;
    private final DockZone zone;
    private final DockPreview hint;
    private final DockPose pose=new DockPose();
    private final int[] offset=new int[2];
    private SurfaceControl layer;
    private SurfaceControl.Transaction frame;
    private Choreographer clock;
    private boolean fallback,visible,scheduled;

    DockSurface(ViewGroup parent,DockZone zone) {
        this.parent=parent;
        this.zone=zone;
        hint=new DockPreview(parent.getContext(),zone);
    }

    private boolean attach() {
        AttachedSurfaceControl root=parent.getRootSurfaceControl();
        int w=zone.previewWidth,h=zone.previewHeight;
        if (root==null || (long)w*h>2_000_000) return false;
        layer=new SurfaceControl.Builder().setName("PadFlow/dock-preview").setBufferSize(w,h).build();
        try (SurfaceControl.Transaction tx=root.buildReparentTransaction(layer)) {
            if (tx==null) return false;
            Bitmap pixels=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
            try {
                hint.render(new Canvas(pixels));
                Bitmap gpu=pixels.copy(Bitmap.Config.HARDWARE,false);
                try (HardwareBuffer buffer=gpu.getHardwareBuffer()) {
                    tx.setBuffer(layer,buffer).setLayer(layer,1).setVisibility(layer,false).apply();
                } finally { gpu.recycle(); }
            } finally { pixels.recycle(); }
        }
        frame=new SurfaceControl.Transaction();
        return true;
    }

    void show() {
        visible=true;
        if (clock==null) {
            clock=Choreographer.getInstance();
            parent.addOnAttachStateChangeListener(this);
        }
        pose.begin(System.nanoTime(),ValueAnimator.areAnimatorsEnabled()
                ? ValueAnimator.getDurationScale() : 0);
        if (!fallback) {
            try {
                if (layer!=null || attach()) {
                    parent.getLocationInWindow(offset);
                    return;
                }
            } catch (Throwable failure) { ShellEntry.report(failure); }
            dispose();
            fallback=true;
        }
        hint.show(parent);
    }

    void follow() {
        if (!visible) return;
        if (!scheduled) {
            clock.postVsyncCallback(this);
            scheduled=true;
        }
    }

    @Override public void onVsync(Choreographer.FrameData pulse) {
        scheduled=false;
        if (!visible || !zone.active) return;
        try {
            if (pose.step(zone,pulse.getFrameTimeNanos())) {
                if (fallback) hint.follow(pose);
                else frame.setPosition(layer,offset[0]+pose.x,offset[1]+pose.y)
                        .setScale(layer,pose.sx,pose.sy).setVisibility(layer,true)
                        .setFrameTimeline(pulse.getPreferredFrameTimeline().getVsyncId()).apply();
            }
            if (pose.moving) follow();
        } catch (Throwable failure) {
            ShellEntry.report(failure);
            if (fallback) return;
            dispose();
            fallback=true;
            try {
                hint.show(parent);
                hint.follow(pose);
                if (pose.moving) follow();
            }
            catch (Throwable problem) { ShellEntry.report(problem); }
        }
    }

    void alignLaunch() {
        if (visible) pose.alignLaunch(zone);
    }

    private void unschedule() {
        if (scheduled) clock.removeVsyncCallback(this);
        scheduled=false;
    }

    void hide() {
        if (!visible) return;
        visible=false;
        unschedule();
        if (fallback) hint.hide(parent);
        else if (layer!=null && layer.isValid()) frame.setVisibility(layer,false).apply();
    }

    private void dispose() {
        unschedule();
        PullTarget.dispose(layer);
        layer=null;
        if (frame!=null) frame.close();
        frame=null;
    }

    void release() {
        try { hide(); }
        catch (Throwable failure) { ShellEntry.report(failure); }
        finally {
            parent.removeOnAttachStateChangeListener(this);
            clock=null;
            dispose();
        }
    }

    @Override public void onViewAttachedToWindow(View v) {}
    @Override public void onViewDetachedFromWindow(View v) { release(); }
}
