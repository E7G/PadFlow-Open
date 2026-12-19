package dev.e7g.padflow;

import android.graphics.Matrix;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.SurfaceControl;
import android.view.View;
import android.widget.FrameLayout;
import static de.robv.android.xposed.XposedHelpers.*;

/** One settled running task, owned by Quickstep. Only modify matrix and crop
 * during its own onBuildTargetParams call. No capture or private transaction. */
final class LiveCard implements Runnable {
    private final Matrix backup=new Matrix();
    private final LiveClip mask=new LiveClip();
    private final RectF bounds=new RectF();
    private OverviewEntry.Chip chip;
    private FrameLayout card;
    private View grid,root;
    private Object simulator,app;
    private SurfaceControl surface;
    private Matrix matrix;
    private Rect crop;
    private CardPreview preview;
    private int id,rotation;
    private float fraction;
    private boolean posted,dirty,matched,writing;

    boolean bind(OverviewEntry.Chip owner,int task,CardPreview pose) {
        if (card!=null || writing) return false;
        FrameLayout item=owner.card;
        View overview=(View)callMethod(item,"getRecentsView");
        if (overview==null || callMethod(overview,"getRunningTaskView")!=item ||
                getObjectField(overview,"mRecentsAnimationController")==null) return false;
        Object[] handles=(Object[])callMethod(overview,"getRemoteTargetHandles");
        if (handles==null || handles.length!=1 || handles[0]==null) return false;
        Object targets=callMethod(callMethod(handles[0],"getTransformParams"),"getTargetSet");
        if (targets==null) return false;
        Object[] apps=(Object[])getObjectField(targets,"apps");
        if (apps==null || apps.length!=1 || apps[0]==null || getIntField(apps[0],"taskId")!=task ||
                !(getObjectField(apps[0],"leash") instanceof SurfaceControl leash) ||
                !leash.isValid()) return false;
        Object candidate=callMethod(handles[0],"getTaskViewSimulator");
        Object state=callMethod(candidate,"getOrientationState");
        rotation=item.getDisplay().getRotation();
        if (rotation!=(int)callMethod(state,"getDisplayRotation") ||
                rotation!=(int)callMethod(state,"getRecentsActivityRotation")) return false;
        matrix=(Matrix)getObjectField(candidate,"mMatrix");
        crop=(Rect)getObjectField(candidate,"mTmpCropRect");
        simulator=candidate; card=item; id=task; grid=overview; root=item.getRootView();
        chip=owner; app=apps[0]; surface=leash;
        preview=pose; matched=false; fraction=0;
        // Establish that the actual leash still receives this simulator's writes
        // before taking the long press away from the normal pager.
        try {
            callMethod(grid,"redrawLiveTile");
            return matched;
        } finally {
            if (!matched) detach(item,false);
        }
    }

    boolean owns(FrameLayout item) { return card==item; }

    void interrupt() {
        if (chip!=null) chip.drag.abort();
    }

    void move(FrameLayout item,float f) {
        if (!owns(item)) return;
        fraction=f;
        dirty=true;
        if (!posted) {
            posted=true;
            root.postOnAnimation(this);
        }
    }

    boolean valid() {
        // getTaskIds constructs a List and IntArray on this ROM. onBind and
        // onRecycle reset the gate. The launch path rechecks the real ID.
        return card!=null && card.isAttachedToWindow() && root==card.getRootView() &&
                root.getDisplay()!=null && root.getDisplay().getRotation()==rotation &&
                grid.getRootView()==root && chip.getParent()==card &&
                chip.gate.boundTo(id) && surface.isValid();
    }

    @Override public void run() {
        posted=false;
        if (!dirty || card==null) return;
        dirty=false;
        try {
            if (valid()) callMethod(grid,"redrawLiveTile");
        } catch (Throwable e) { detach(card,false); ShellEntry.report(e); }
    }

    void before(Object candidate,Object target) {
        if (card==null || simulator!=candidate || target!=app || writing ||
                crop.isEmpty() || !matrix.isAffine() || !valid()) return;
        bounds.set(crop);
        if (!matrix.mapRect(bounds) || bounds.isEmpty()) return;
        dirty=false;
        if (!matched) { matched=true; return; }
        float factor=preview.scale(fraction)*Math.min(preview.width/bounds.width(),preview.height/bounds.height());
        float dx=preview.screenX(fraction)-bounds.left,dy=preview.screenY(fraction)-bounds.top;
        if (!Float.isFinite(factor+dx+dy) || factor<=0) return;
        backup.set(matrix);
        writing=true;
        mask.apply(crop,matrix,bounds,preview.crop,fraction);
        matrix.postScale(factor,factor,bounds.left,bounds.top);
        matrix.postTranslate(dx,dy);
    }

    void after(Object candidate) {
        if (writing && candidate==simulator) {
            mask.restore();
            matrix.set(backup);
            writing=false;
        }
    }

    void detach(FrameLayout item,boolean redraw) {
        if (card==null || item!=card) return;
        View overview=grid;
        if (posted) root.removeCallbacks(this);
        after(simulator);
        posted=dirty=matched=false;
        grid=root=card=null;
        chip=null; simulator=app=null; surface=null; matrix=null; crop=null; preview=null;
        if (redraw && overview.isAttachedToWindow() && item.isAttachedToWindow() &&
                overview.getRootView()==item.getRootView()) {
            try { callMethod(overview,"redrawLiveTile"); }
            catch (Throwable e) { ShellEntry.report(e); }
        }
    }
}
