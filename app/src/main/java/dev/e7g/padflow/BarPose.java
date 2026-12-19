package dev.e7g.padflow;

/** One snapshot of the reserved slot. Shell supplies its already eased fraction.
 * No TaskWindow, slot, view or animator access from the animation thread. */
final class BarPose {
    final float x,y,scale;
    private final float startX,startY;
    private volatile boolean cancelled;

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
        startX=m.displayWidth/m.w;
        startY=m.displayHeight/m.h;
        x=m.x; y=m.y; scale=m.scale;
    }

    void cancel() { cancelled=true; }
    boolean accepts(float f) { return !cancelled && f>=0 && f<=1; }
    float sx(float f) { return scale+(startX-scale)*(1-f); }
    float sy(float f) { return scale+(startY-scale)*(1-f); }
}
