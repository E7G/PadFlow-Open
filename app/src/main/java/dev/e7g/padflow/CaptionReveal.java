package dev.e7g.padflow;

/** Task-local placement. Keep the grip centre stationary while the panel
 * grows; undo the parent's fitted scale exactly once. */
final class CaptionReveal {
    private final float left,top,anchorX,anchorY,inverse;
    float amount,x,y,scale;

    CaptionReveal(CaptionPlan plan,float density,float zoom) {
        left=plan.left;
        top=plan.top;
        anchorX=plan.title==null ? left+plan.width*.5f : plan.title.center();
        anchorY=(plan.title==null ? Math.round(24*density) : plan.title.row())*.5f;
        inverse=1/zoom;
    }

    void set(float fraction) {
        amount=Math.max(0,Math.min(1,fraction));
        // Avoid a singular input transform even at zero opacity.
        float f=Math.max(1f/1024,amount);
        x=(anchorX+(left-anchorX)*f)*inverse;
        y=(anchorY+(top-anchorY)*f)*inverse;
        scale=f*inverse;
    }
}
