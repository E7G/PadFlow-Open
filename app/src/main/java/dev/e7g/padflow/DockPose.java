package dev.e7g.padflow;

/** Presentation state of one continuous visit to the icon hot area. No
 * separate animation thread: take one latest sample per display pulse. */
final class DockPose {
    private static final double MOVE_W=2*Math.PI/.15, MOVE_DECAY=.86*MOVE_W;
    private static final double MOVE_FREQ=MOVE_W*Math.sqrt(1-.86*.86);
    private static final double SIZE_W=2*Math.PI/.35, SIZE_DECAY=.90*SIZE_W;
    private static final double SIZE_FREQ=SIZE_W*Math.sqrt(1-.90*.90);
    private long start,last;
    private double seconds;
    private double center,top,vx,vy;
    private boolean fresh;
    boolean moving;
    float x,y,sx,sy;

    // Same position response as the moving anchor, for a stationary
    // destination and zero initial velocity. Stop at first contact.
    static float approach(double seconds) {
        double angle=MOVE_FREQ*seconds;
        double rest=Math.exp(-MOVE_DECAY*seconds)*(Math.cos(angle)+MOVE_DECAY/MOVE_FREQ*Math.sin(angle));
        return (float)Math.min(1,1-rest);
    }

    void begin(long now,float durationScale) {
        start=last=now;
        seconds=durationScale>0 && Float.isFinite(durationScale)
                ? 1e-9/Math.min(10,durationScale) : 0;
        fresh=true;
        moving=false;
        vx=vy=0;
    }

    boolean step(DockZone z,long now) {
        now=Math.max(last,now);
        double dt=(now-last)*seconds;
        last=now;
        int tx=z.previewX+z.previewWidth/2,ty=z.previewY;
        // Exact damped response to the newest target, retaining both
        // velocities across changes of direction. A gap resets stale inertia.
        if (fresh || seconds==0 || dt>=.25 || (center==tx && top==ty && vx==0 && vy==0)) {
            center=tx; top=ty; vx=vy=0;
        } else {
            double e=Math.exp(-MOVE_DECAY*dt);
            double s=e*Math.sin(MOVE_FREQ*dt)/MOVE_FREQ;
            double c=e*Math.cos(MOVE_FREQ*dt);
            double a=c+MOVE_DECAY*s,b=c-MOVE_DECAY*s,k=MOVE_W*MOVE_W*s;
            double dx=center-tx,dy=top-ty;
            center=tx+a*dx+s*vx;
            top=ty+a*dy+s*vy;
            vx=b*vx-k*dx;
            vy=b*vy-k*dy;
            if (Math.abs(center-tx)<.1 && Math.abs(vx)<4) { center=tx; vx=0; }
            if (Math.abs(top-ty)<.1 && Math.abs(vy)<4) { top=ty; vy=0; }
        }
        double age=(now-start)*seconds;
        boolean growing=seconds!=0 && age<.6;
        double rest=growing ? Math.exp(-SIZE_DECAY*age)*(Math.cos(SIZE_FREQ*age)
                +SIZE_DECAY/SIZE_FREQ*Math.sin(SIZE_FREQ*age)) : 0;
        float w=(float)(z.previewWidth+(z.icon-z.previewWidth)*rest);
        float h=(float)(z.previewHeight+(z.icon-z.previewHeight)*rest);
        float left=(float)(center-w*.5),upper=(float)top;
        float scaleX=w/z.previewWidth,scaleY=h/z.previewHeight;
        moving=growing || center!=tx || top!=ty || vx!=0 || vy!=0;
        if (!fresh && left==x && upper==y && scaleX==sx && scaleY==sy) return false;
        fresh=false;
        x=left; y=upper; sx=scaleX; sy=scaleY;
        return true;
    }

    void alignLaunch(DockZone z) {
        // Never consume a prior visit, or launch across the display if a
        // discontinuous final move arrived without a corresponding pulse.
        if (fresh || Math.abs(center-(z.previewX+z.previewWidth/2))>z.previewWidth*.5 ||
                Math.abs(top-z.previewY)>z.previewHeight*.5) return;
        z.place((int)x+(int)(sx*z.previewWidth)/2,(int)y+(int)(sy*z.previewHeight)/2);
    }
}
