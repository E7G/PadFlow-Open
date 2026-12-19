package dev.e7g.padflow;

/** Visual state only. SwipeLift owns hit testing, pause, dwell and the drop. */
final class LiftCue {
    static final int NONE=0, NEAR=1, HOLD=2, READY=3;
    private long start,release;
    private int in,out;
    private float from;
    private boolean leaving;
    float alpha,left,right;
    int phase,side;

    void begin(long now,float speed) {
        start=now;
        leaving=false;
        float scale=Float.isFinite(speed) ? Math.max(0,Math.min(speed,10)) : 0;
        in=Math.round(200*scale);
        out=Math.round(150*scale);
        alpha=in==0?1:0;
        left=right=0;
        phase=NONE;
        side=-1;
    }

    // Match the same falloff as the visible crop. Do not advertise a
    // destination when the user is just scrolling horizontally.
    boolean update(float x,float y,int width,int radius,float mix,int corner,boolean ready) {
        if (leaving) return false;
        float a=0,b=0;
        if (mix>0 && Float.isFinite(x+y+mix) && x>=0 && x<width && y>=0) {
            a=DockCrop.approach(x,y,radius)*Math.min(mix,1);
            b=DockCrop.approach(width-x,y,radius)*Math.min(mix,1);
        }
        int next=corner>=0 ? (ready?READY:HOLD) : Math.max(a,b)>0 ? NEAR : NONE;
        if (next==phase && a==left && b==right) return false;
        phase=next;
        left=a; right=b;
        side=phase==NONE?-1:corner>=0?corner:a>b?0:1;
        return true;
    }

    // Start from the current opacity, not 1, even on a very short swipe.
    // A valid release stays readable during the 160 ms landing. Quickstep
    // can revoke that hold but cannot restart the fade or promote a miss.
    void end(long now,boolean landed) {
        if (leaving) {
            if (!landed) { release=Math.min(now,release); phase=NONE; }
            return;
        }
        leaving=true;
        from=alpha;
        if (!landed || phase!=READY) phase=NONE;
        release=now+(phase==READY && out!=0 ? SwipeLift.LANDING_MS : 0);
    }

    boolean frame(long now) {
        if (!leaving) {
            alpha=TargetPose.fraction(now-start,in);
            return alpha<1;
        }
        alpha=from*(1-TargetPose.fraction(now-release,out));
        return alpha>0;
    }

    boolean done() { return leaving && alpha==0; }
    boolean landing() { return leaving && phase==READY; }
    long delay(long now) { return leaving?Math.max(0,release-now):0; }
}
