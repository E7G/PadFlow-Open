package dev.e7g.padflow;

/** Adds a corner displacement to Shell's own interpolated desktop rectangle.
 * No second timer or interpolation curve. One owner, one task and one reserved slot. */
final class EnterPose {
    private Object owner;
    private Motion slot;
    private int liftSide=-1;
    private boolean cancelled;
    int x,y;
    float scale;

    boolean active() { return owner!=null; }
    boolean owns(Object animation) { return owner!=null && owner==animation; }
    static boolean canStart(float fraction) {
        return Float.isFinite(fraction) && fraction>=0 && fraction<=.12f;
    }
    boolean begin(Object animation,Motion motion,int corner,float fraction) {
        return begin(animation,motion,corner,fraction,false);
    }
    boolean begin(Object animation,Motion motion,int corner,float fraction,boolean lifted) {
        if (active() || animation==null || !canStart(fraction) || !motion.reserveCorner(corner))
            return false;
        owner=animation;
        cancelled=false;
        slot=motion;
        liftSide=lifted ? corner : -1;
        return true;
    }
    boolean sample(Object animation,float fraction,int hostX,int hostY,int width,int height) {
        if (liftSide<0) return sample(animation,fraction,hostX,hostY);
        if (!owns(animation) || cancelled || !Float.isFinite(fraction) ||
                width<=0 || height<=0) return false;
        float f=Math.max(0,Math.min(1,fraction));
        float sw=slot.displayWidth,sh=slot.displayHeight,d=slot.density;
        float base=LiftDock.scale(sw,sh,d,width,height);
        // Shell changes the crop as it resizes. Interpolate visual dimensions,
        // not raw scale: multiplying two shrinking ramps would pulse in size.
        float end=slot.projectedScale*Math.min(slot.w/width,slot.h/height);
        scale=base*(1-f)+end*f;
        // Interpolate the docked edge, not the left edge of a changing
        // right-docked crop. The latter can overshoot on aspect changes.
        float edge=LiftDock.left(liftSide,sw,d,0);
        float dest=slot.projectedX+liftSide*slot.w*slot.projectedScale;
        float left=edge*(1-f)+dest*f-liftSide*width*scale;
        x=Math.round(Math.max(0,Math.min(sw-width*scale,left)));
        y=Math.round(Math.max(0,Math.min(sh-height*scale,LiftDock.top(sh,d)*(1-f)+slot.projectedY*f)));
        return true;
    }
    boolean sample(Object animation,float fraction,int hostX,int hostY) {
        if (!owns(animation) || cancelled || !Float.isFinite(fraction)) return false;
        float f=Math.max(0,Math.min(1,fraction));
        // If the keyboard moves, retarget inside Shell's own frame. The
        // regular task callback must not submit a competing transaction.
        x=hostX+Math.round((slot.projectedX-slot.homeX)*f);
        y=hostY+Math.round((slot.projectedY-slot.homeY)*f);
        scale=1-(1-slot.projectedScale)*f;
        return true;
    }
    void cancel(Object animation) {
        if (owns(animation)) cancelled=true;
    }
    boolean finish(Object animation,float fraction,int relativeX,int relativeY) {
        if (!owns(animation)) return false;
        boolean landed=Float.isFinite(fraction) && fraction>=.999f && sample(animation,1,relativeX,relativeY);
        if (landed) slot.followSlot();
        reset();
        return landed;
    }
    void reset() { owner=null; slot=null; liftSide=-1; }
}
