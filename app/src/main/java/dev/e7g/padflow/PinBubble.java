package dev.e7g.padflow;

/** A square slot in display space. The backing task keeps its own logical bounds.
 * The badge covers the app before we change the layer's aspect ratio. */
final class PinBubble {
    final int size,shown,margin,space;
    private float amount,start;
    private boolean tappedOut;
    boolean retireGlyph() { return tappedOut && showing(); }
    // Unlike retireGlyph this survives the end of the mask fade, so the
    // two size tracks keep the same endpoints until the frame lands.
    boolean fromSquareTap() { return tappedOut && start==1; }
    private static final float FADE=.62f, OPAQUE=.84f;
    private static final float FRICTION=4.2f*4;
    float centerX,centerY,edgeY;
    boolean edge,right;

    boolean canPreview() { return start==1; }
    boolean showing() { return amount>FADE; }

    PinBubble(float density) {
        size=Math.max(1,Math.round(64*density));
        shown=Math.max(1,Math.round(24*density));
        margin=Math.round(35*density);
        space=Math.round(6*density);
    }

    float visible(float side) { return side*shown/size; }

    float x(float left,float right,boolean atRight,float side) {
        float exposed=visible(side);
        return atRight ? right-exposed : left+exposed-side;
    }

    // Edge hysteresis is expressed in physical pixels, unlike the artwork.
    // Keep a usable pull-out corridor on exceptionally narrow work areas.
    private static boolean outer(float x,float width,float side,float margin) {
        float band=Math.min(margin,Math.max(0,(width-side)*.4f));
        return x<band || x>width-band;
    }

    boolean preview(float fingerX,float width,float side) {
        float edgeX=fingerX+(fingerX>width*.5f ? side : -side)*.5f;
        return !outer(edgeX,width,side,200);
    }

    // Distance-driven crossfade. No second animator or frame backlog.
    float pull(float fingerX,float width,float side) {
        float room=(width-side)*.5f;
        float boundary=Math.min(200,Math.max(0,room*.8f));
        float travel=Math.min(size,room-boundary);
        if (travel<=0) return 0;
        float depth=Math.min(fingerX,width-fingerX)-side*.5f-boundary;
        float t=Math.min(1,Math.max(0,depth/travel));
        return t*t*(3-2*t);
    }

    void release(float fx,float fy,float viewX,float viewY,float side,float vx,float vy,
                 float width,float height) {
        if (!Float.isFinite(vx)) vx=0;
        if (!Float.isFinite(vy)) vy=0;
        float dx=vx/FRICTION,dy=vy/FRICTION;
        centerX=fx+dx;
        centerY=fy+dy;
        edgeY=viewY+dy;
        float predictedLeft=viewX+dx;
        right=predictedLeft+side*.5f>width*.5f;
        // In the original positioner the mode probe uses the view origin
        // and the edge landing uses the center. Preserve that distinction.
        float probe=fx+(predictedLeft>width*.5f ? side : -side)*.5f;
        float margin=vx*vx+vy*vy<1_000_000f ? 200 : 100;
        edge=probe < -400 || viewY < -400 || probe>width+400 || viewY>height ||
                outer(probe+dx,width,side,margin);
    }

    void snap(boolean pinned) { tappedOut=false; amount=start=pinned ? 1 : 0; }
    boolean changing(boolean pinned) { return amount!=(pinned ? 1 : 0); }
    void begin() { begin(false); }
    void begin(boolean tapExit) { start=amount; tappedOut=tapExit; }
    void step(boolean pinned,float f) {
        amount=start+((pinned ? 1 : 0)-start)*f;
    }

    // A spring already has a slow (quadratic) head. Feeding that straight
    // into square() adds a second slow head and releases nearly the whole
    // height in one pulse. Undo the quadratic onset. Only minis use the
    // extended mask; keep the normal window's original fade and handoff.
    void stepTallTap(float f,boolean mini) {
        float span=mini ? 2*(1-OPAQUE) : 1-OPAQUE;
        if (f<span) amount=1-(1-OPAQUE)*(float)Math.sqrt(f/span);
        else amount=mini ? OPAQUE*((1-f)/(1-span)) : 1-f;
    }

    // Retire only the square's initial padding, not a fraction of the
    // growing task. On narrow tasks the native width at fade start can
    // still be below the badge. Keep a rising floor until it catches up.
    static float normalTapWidth(float f,float side,float from,float to) {
        float padding=(side-from)*Math.max(0,1-f/(1-OPAQUE));
        return Math.max(side+(to-side)*f*f,from+(to-from)*f+padding);
    }

    float opacity() {
        return Math.max(0,Math.min(1,(amount-FADE)/(OPAQUE-FADE)));
    }

    // A uniformly scaled, clipped task needs no opaque stretch guard.
    // Fade on the very first movement, reaching zero at the same handoff.
    float revealOpacity() {
        float left=Math.max(0,Math.min(1,(amount-FADE)/(1-FADE)));
        return left*left;
    }

    private float square() {
        if (amount<=OPAQUE) return 0;
        float t=Math.min(1,(amount-OPAQUE)/(1-OPAQUE));
        return t*t*(3-2*t);
    }

    float scaleX(float w,float h,float scaleY) {
        if (amount<=OPAQUE) return scaleY;
        return scaleY*(1+(h/w-1)*square());
    }

    float radius(float current,float w,float h,float sx,float sy) {
        if (amount<=OPAQUE || !(sx>0 && sy>0)) return current;
        // clover has one buffer radius, not separate X and Y radii.
        // Balance the two screen-space errors; bound very wide tasks.
        float desired=Math.min(size,Math.min(w*sx,h*sy))*(18f/64);
        float radius=Math.min(.4f*Math.min(w,h),2*desired/(sx+sy));
        return current+(radius-current)*square();
    }
}
