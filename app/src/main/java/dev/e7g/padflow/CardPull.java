package dev.e7g.padflow;

/** Launcher-space geometry. Distances and drop zones are in physical screen pixels.
 * Translation is in parent pixels, not the card's transformed input coordinates. */
final class CardPull {
    private float grabX,grabY,travel,slop;
    private float downX,downY;
    int width,height,edge,top,radius,corner;
    float scale=1,tx,ty;
    boolean inside;

    void begin(int w,int h,float density,float x,float y,float anchorX,float anchorY) {
        width=w; height=h;
        // Tablet full-origin hot area. Reserve the whole top row; PadFlow
        // implements only the freeform destination, not the other three zones.
        edge=Math.round(w*.044f);
        top=Math.round(h*.094f);
        radius=Math.round(Math.min(108*density,.16f*Math.min(w,h)));
        grabX=anchorX; grabY=anchorY;
        downX=x; downY=y;
        travel=Math.min(.22f*Math.min(w,h),128*density);
        slop=Math.min(.10f*Math.min(w,h),48*density);
        inside=false;
        corner=-1;
        tx=ty=0; scale=1;
    }

    void move(float x,float y,float parentDx,float parentDy) {
        float dx=x-downX,dy=y-downY;
        float distance2=dx*dx+dy*dy;
        corner=-1;
        if (!Float.isFinite(distance2) || !Float.isFinite(parentDx) || !Float.isFinite(parentDy)) {
            inside=false;
            return;
        }
        boolean moved=distance2>=slop*slop && x>=0 && x<width && y>=0 && y<height;
        float side=Math.min(x,width-x);
        if (moved && y<top && side*side+y*y<=radius*radius) corner=x<width*.5f?0:1;
        inside=corner>=0 || (moved && x>=edge && x<width-edge && y>=top);
        float u=Math.min(1,(float)Math.sqrt(distance2)/travel);
        scale=1-.38f*u*u*(3-2*u);
        // The initial grab offset is relative to the actual pivot, including
        // the launcher's scale. Preserve this point even on a non-centred grid.
        place(scale,parentDx,parentDy);
    }

    void place(float zoom,float parentDx,float parentDy) {
        scale=zoom;
        tx=parentDx+(1-zoom)*grabX;
        ty=parentDy+(1-zoom)*grabY;
    }
}
