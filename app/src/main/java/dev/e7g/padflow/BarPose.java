package dev.e7g.padflow;

/** One snapshot of the reserved slot. Shell supplies its already eased fraction.
 * No TaskWindow, slot, view or animator access from the animation thread. */
final class BarPose {
    final float x,y,scale;
    private final float startX,startY;
    private volatile boolean cancelled;
    final Drop drop;

    // Keep a single uniform scale throughout the pull. The visible
    // rectangle changes aspect by cropping around the horizontal centre,
    // not by stretching the current application buffer.
    static final class Follow {
        float zoom,x,y,curve;
        int left,width,height;

        void set(int sw,int sh,int targetX,int targetY,int w,int h,float f) {
            float span=sw+(w-sw)*f,tall=sh+(h-sh)*f;
            zoom=Math.max(span/sw,tall/sh);
            width=Math.min(sw,Math.round(span/zoom));
            height=Math.min(sh,Math.round(tall/zoom));
            left=(sw-width)/2;
            x=targetX*f-left*zoom;
            y=targetY*f;
            curve=f/zoom;
        }
    }

    // Pure geometry crosses the fullscreen -> freeform listener change.
    // No SurfaceControl or running task is retained here.
    record Drop(int rotation,int sw,int sh,int left,int top,int width,int height) {
        boolean matches(int r,int displayWidth,int displayHeight,int x,int y,int w,int h) {
            return r==rotation && sw==displayWidth && sh==displayHeight && x==left && y==top &&
                    w==width && h==height && w>0 && h>0 && x>=0 && y>=0 &&
                    x<=sw-w && y<=sh-h;
        }
        float zoom() { return Math.max((float)width/sw,(float)height/sh); }
        float offset() { return -((sw-Math.round(width/zoom()))/2)*zoom(); }
    }

    BarPose(Drop d) {
        drop=d;
        x=d.left; y=d.top;
        scale=startX=startY=1;
    }
    float left(float f) { return drop==null ? x*f : x; }
    float top(float f) { return drop==null ? y*f : y; }


    // Only the default clover clock of a live pull that already landed.
    static final long LANDED_MS=150;
    boolean shorten(long duration,long delay,float speed,boolean started) {
        return drop!=null && !cancelled && duration==400 && delay==0 && speed==1 && !started;
    }

    static long watchdog(float durationScale) {
        // 400 ms clover CHANGE + scheduling slack, bounded even on bad settings.
        return Math.max(1000L,600L+Math.round(400*Math.min(10,durationScale)));
    }

    static BarPose reserve(Motion m,int corner) {
        if (m.w<=0 || m.h<=0 || m.displayWidth<m.w || m.displayHeight<m.h ||
                m.fit.active() || !m.reserveCorner(corner)) return null;
        m.followSlot();
        return new BarPose(m);
    }

    private BarPose(Motion m) {
        drop=null;
        startX=m.displayWidth/m.w;
        startY=m.displayHeight/m.h;
        x=m.x; y=m.y; scale=m.scale;
    }

    void cancel() { cancelled=true; }
    boolean accepts(float f) { return !cancelled && f>=0 && f<=1; }
    float sx(float f) { return scale+(startX-scale)*(1-f); }
    float sy(float f) { return scale+(startY-scale)*(1-f); }
}
