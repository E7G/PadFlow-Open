package dev.e7g.padflow;

/** One bottom-fling release, in the original task buffer's coordinates.
 * This value can outlive the freeform listener. It never owns a leash. */
final class ClosePose {
    final int id,user,left,top,width,height,endX,endY;
    final Object token;
    final long issued;
    final float x,y,scale,endScale;

    ClosePose(int id,int user,Object token,long now,int left,int top,Motion m) {
        this.id=id; this.user=user; this.token=token; issued=now;
        this.left=left; this.top=top;
        width=Math.round(m.w); height=Math.round(m.h);
        x=m.x; y=m.y; scale=m.scale;
        // The upward close target in piano uses WIDTH for both offsets.
        endScale=.2f*m.downScaleY();
        endX=(int)(m.downCenterX()-width*endScale*.5f);
        endY=(int)(top+width*(m.fit.zoom-endScale)*.5f);
    }

    boolean valid() {
        return id>=0 && token!=null && width>0 && height>0 && Float.isFinite(x) &&
                Float.isFinite(y) && endScale>0 && scale>=endScale && scale<=1;
    }

    boolean matches(int task,int owner,Object next,int l,int t,int w,int h,long now) {
        return valid() && task==id && owner==user && token.equals(next) &&
                l==left && t==top && w==width && h==height && now>=issued && now-issued<=750;
    }

    boolean peer(int task,int owner,int mode,boolean parked,boolean launching) {
        return task>=0 && task!=id && user>=0 && owner==user && mode==6 && parked && !launching;
    }

    float x(float f) { return x+(endX-x)*f; }
    float y(float f) { return y+(endY-y)*f; }
    float scale(float f) { return scale+(endScale-scale)*f; }
}
