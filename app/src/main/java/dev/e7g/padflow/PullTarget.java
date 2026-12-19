package dev.e7g.padflow;

import android.animation.ValueAnimator;
import android.graphics.Rect;
import android.util.SparseArray;
import android.view.SurfaceControl;
import static de.robv.android.xposed.XposedHelpers.*;

/** Inputless color layer just behind this task. No view host or display-sized buffer. */
final class PullTarget {
    private final TargetPose pose=new TargetPose();
    private final Rect crop=new Rect();
    private SurfaceControl layer;
    private boolean unavailable;

    boolean active() { return layer!=null; }
    boolean withdrawing() { return layer!=null && !pose.settled(false); }

    private void attach(Object decor,SurfaceControl task,float density) {
        Object root=getObjectField(decor,"mRootTaskDisplayAreaOrganizer");
        SparseArray<?> leashes=(SparseArray<?>)getObjectField(root,"mLeashes");
        if (!(leashes.get(0) instanceof SurfaceControl parent) || !parent.isValid())
            throw new IllegalStateException("No display area");
        SurfaceControl.Builder builder=new SurfaceControl.Builder().setName("PadFlow/full-target");
        callMethod(root,"attachToDisplayArea",0,builder);
        callMethod(builder,"setColorLayer");
        layer=builder.build();
        try (SurfaceControl.Transaction tx=new SurfaceControl.Transaction()) {
            callMethod(tx,"setRelativeLayer",layer,task,-1);
            float grey=196f/255;
            callMethod(tx,"setColor",layer,new float[]{grey,grey,grey});
            Object border=newInstance(findClass("android.gui.BorderSettings",null));
            setIntField(border,"color",0xccc4c4c4);
            setFloatField(border,"strokeWidth",5*density);
            callMethod(tx,"setBorderSettings",layer,border);
            tx.setVisibility(layer,false).apply();
        }
    }

    boolean paint(SurfaceControl.Transaction tx,Object decor,SurfaceControl task,Motion m,
                  ImeViewport view,int zone,long now) {
        // Keep the same layer hidden on reversal until the end of this
        // gesture. No extra writes at a steady endpoint, even on MOVE.
        if (unavailable || pose.settled(zone)) return false;
        try {
            if (layer==null) attach(decor,task,m.density);
            pose.update(zone,ValueAnimator.getDurationScale(),now,m.x,view.y,
                    m.w*m.scaleX(),view.height*view.sy,Math.round(m.displayWidth),Math.round(m.displayHeight));
            int inset=pose.inset(m.density);
            crop.set(0,0,pose.w-2*inset,pose.h-2*inset);
            tx.setCrop(layer,crop).setPosition(layer,pose.x+inset,pose.y+inset)
                    .setAlpha(layer,(77/255f)*pose.amount).setVisibility(layer,pose.amount>0);
            TaskCurve.apply(tx,layer,18*m.density*(1-pose.amount));
            return pose.moving;
        } catch (Throwable failure) {
            unavailable=true;
            release();
            ShellEntry.report(failure);
            return false;
        }
    }

    TargetFade transfer(int taskId,Object decor) {
        float alpha=(77/255f)*pose.releaseAmount();
        if (layer==null || alpha<=0) return null;
        TargetFade fade=new TargetFade(taskId);
        SurfaceControl outgoing=layer;
        layer=null;
        pose.reset();
        fade.start(outgoing,alpha,decor);
        return fade;
    }

    void release() {
        pose.reset();
        SurfaceControl outgoing=layer;
        layer=null;
        dispose(outgoing);
    }

    static void dispose(SurfaceControl layer) {
        if (layer==null) return;
        try (SurfaceControl.Transaction tx=new SurfaceControl.Transaction()) {
            if (layer.isValid()) tx.setVisibility(layer,false).reparent(layer,null).apply();
        } catch (Throwable failure) { ShellEntry.report(failure); }
        finally { layer.release(); }
    }
}
