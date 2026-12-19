package dev.e7g.padflow;

import android.graphics.Matrix;
import android.graphics.Rect;
import android.graphics.RectF;

/** Temporary narrowing inside the simulator's own onBuildTargetParams.
 * Map back to buffer coordinates, including quarter-turn displays. */
final class LiveClip {
    private final Rect saved=new Rect();
    private final Matrix inverse=new Matrix();
    private final RectF box=new RectF();
    private Rect active;

    void apply(Rect clip,Matrix transform,RectF mapped,DockCrop crop,float fraction) {
        if (active!=null || fraction<=0 || (crop.inset<=0 && crop.trim<=0)) return;
        if (!transform.invert(inverse)) return;
        box.set(mapped);
        float cut=mapped.width()*crop.inset*fraction;
        box.inset(cut,0);
        box.bottom-=mapped.height()*crop.trim*fraction;
        if (!inverse.mapRect(box) || box.isEmpty()) return;
        int l=Math.max(clip.left,Math.round(box.left));
        int t=Math.max(clip.top,Math.round(box.top));
        int r=Math.min(clip.right,Math.round(box.right));
        int b=Math.min(clip.bottom,Math.round(box.bottom));
        if (l>=r || t>=b) return;
        saved.set(clip);
        active=clip;
        clip.set(l,t,r,b);
    }

    void restore() {
        if (active!=null) { active.set(saved); active=null; }
    }
}
