package dev.e7g.padflow;

/** Resample the visual translation only. Never extrapolate, move the grab
 * point, or use the rendered position as the next gesture's input. */
final class MoveSample {
    private static final long MAX_GAP=16_000_000L, MAX_BACK=7_000_000L;
    private long last, gap, previousGap;
    private float previousX,previousY;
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
            previousGap=gap;
            previousX=dx;
            previousY=dy;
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
        return sample(target,px,py,density,false);
    }

    long sample(long target,float px,float py,float density,boolean mini) {
        x=px;
        y=py;
        if (!steady || px!=lastX || py!=lastY || target<=0 || target>=last) return 0;
        steady=false;
        // A short input period can put the desired mini sample just
        // before the penultimate event. Only use the prior segment
        // when add() verified two consecutive, co-directed steps.
        long span=mini ? Math.min(14_000_000L,gap+previousGap) : Math.min(MAX_BACK,gap);
        long back=Math.min(last-target,span);
        float fraction=(float)Math.min(back,gap)/gap;
        float ax=dx*fraction,ay=dy*fraction;
        if (mini) {
            if (back>gap) {
                float prior=(float)(back-gap)/previousGap;
                ax+=previousX*prior;
                ay+=previousY*prior;
            }
            float cap=8*density;
            float squared=ax*ax+ay*ay;
            if (!(cap>0) || !Float.isFinite(squared)) return 0;
            if (squared>cap*cap) {
                float ratio=cap/(float)Math.sqrt(squared);
                ax*=ratio; ay*=ratio;
                back=(long)(back*ratio);
            }
        } else if (!(ax*ax+ay*ay<=16*density*density)) return 0;
        x-=ax;
        y-=ay;
        return back;
    }

    void reset() {
        last=gap=previousGap=0;
        steady=false;
    }
}
