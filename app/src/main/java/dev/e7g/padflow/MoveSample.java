package dev.e7g.padflow;

/** Resample the visual translation only. Never extrapolate, move the grab
 * point, or use the rendered position as the next gesture's input. */
final class MoveSample {
    private static final long MAX_GAP=16_000_000L, MAX_BACK=7_000_000L;
    private long last, gap;
    private float lastX,lastY,dx,dy;
    private boolean steady;
    float x,y;

    void add(long time,float px,float py) {
        long dt=time-last;
        float vx=px-lastX,vy=py-lastY;
        if (last<=0 || dt<=0 || dt>MAX_GAP || !Float.isFinite(vx) || !Float.isFinite(vy)) {
            gap=0;
            steady=false;
        } else {
            // A stop, a reversal or a sharp turn must respond immediately.
            steady=gap>0 && dx*vx+dy*vy>0 && Math.abs(dx*vy-dy*vx)<=dx*vx+dy*vy;
            gap=dt;
            dx=vx;
            dy=vy;
        }
        last=time;
        lastX=px;
        lastY=py;
    }

    // Returns the amount of interpolation in ns. One more pulse always
    // catches up to the actual position if no further motion arrives.
    long sample(long target,float px,float py,float density) {
        x=px;
        y=py;
        if (!steady || px!=lastX || py!=lastY || target<=0 || target>=last) return 0;
        steady=false;
        long back=Math.min(last-target,Math.min(MAX_BACK,gap));
        float fraction=(float)back/gap;
        float ax=dx*fraction,ay=dy*fraction;
        if (!(ax*ax+ay*ay<=16*density*density)) return 0;
        x-=ax;
        y-=ay;
        return back;
    }

    void reset() {
        last=gap=0;
        steady=false;
    }
}
