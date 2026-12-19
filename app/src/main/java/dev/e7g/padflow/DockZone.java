package dev.e7g.padflow;

/** Geometry and one-shot routing of a native taskbar icon drag. Physical
 * coordinates throughout; never use a previous preview for a new session. */
final class DockZone {
    final int sw,sh,width,height;
    final int previewWidth,previewHeight,icon;
    final float zoom;
    private final int inset,keepInset,enterY,keepY,left,top,right,bottom;
    private final ReleaseVelocity velocity=new ReleaseVelocity();
    private final float limit;
    private boolean ended,eligible;
    long deadline;
    boolean active;
    int x,y,previewX,previewY;

    private DockZone(int w,int h,float d,int l,int t,int r,int b) {
        sw=w; sh=h;
        limit=600*d;
        left=l; top=t; right=r; bottom=b;
        inset=Math.round(w*.14f);
        keepInset=Math.round(w*.044f);
        enterY=Math.min(Math.round(h*.094f),Math.round(80*d));
        keepY=Math.min(Math.round(h*.04f),Math.round(32*d));
        width=Math.min(r-l,Math.min(Math.round(w*.72f),Math.round(410*d)));
        height=Math.min(b-t,Math.min(Math.round(h*.74f),Math.round(590*d)));
        // OS 4 icon (MIRROR -> FREEFORM), not a pre-existing freeform
        // task. Cap the diagonal after the common scale, not each axis.
        zoom=Math.min(.78f,(float)(700*d/Math.hypot(width,height)));
        previewWidth=Math.max(1,Math.round(width*zoom));
        previewHeight=Math.max(1,Math.round(height*zoom));
        // clover Trebuchet taskbar_icon_drag_icon_size, not a task dimension.
        icon=Math.min(Math.min(previewWidth,previewHeight),Math.max(1,Math.round(54*d)));
    }

    static DockZone create(int w,int h,float d,int l,int t,int r,int b) {
        if (!(d>0 && Float.isFinite(d)) || l<0 || t<0 || r>w || b>h ||
                r<=l || b<=t || r-l<240*d || b-t<240*d) return null;
        return new DockZone(w,h,d,l,t,r,b);
    }

    boolean move(int px,int py,boolean nativeTarget,boolean bubbles) {
        return move(px,py,nativeTarget,bubbles,0);
    }

    boolean move(int px,int py,boolean nativeTarget,boolean bubbles,long now) {
        boolean allowed=!ended && nativeTarget && !bubbles && px>=left && px<right &&
                py>=0 && py<bottom;
        boolean fast=allowed && velocity.fastDrag(now,px,py,limit);
        if (!allowed) velocity.clear();
        int edge=active?keepInset:inset;
        eligible=allowed && px>=edge && px<sw-edge && py>=(active?keepY:enterY);
        if (!fast) active=eligible;
        // clover may stop dispatching when held still. A single delayed
        // check ends a fast crossing even if there's no final slow event.
        deadline=active!=eligible ? now+100 : 0;
        if (active || eligible) {
            // Hot area 3 uses center X and top Y. The drag window crops the
            // hint, not the finger path. Clamp only the real task on launch.
            previewX=px-previewWidth/2;
            previewY=py;
            place(px,py+previewHeight/2);
        }
        return active;
    }

    boolean settle(long now) {
        if (deadline==0 || now<deadline || ended) return false;
        deadline=0;
        active=eligible;
        return true;
    }

    void place(int cx,int cy) {
        x=origin(cx,width,left,right);
        y=origin(cy,height,top,bottom);
    }

    private static int origin(int center,int size,int start,int end) {
        return Math.max(start,Math.min(center-size/2,end-size));
    }

    boolean take(boolean sameSession,boolean sameTarget,int w,int h) {
        boolean route=eligible && sameSession && sameTarget && w==sw && h==sh;
        cancel();
        return route;
    }

    void cancel() { ended=true; active=eligible=false; deadline=0; }
}
