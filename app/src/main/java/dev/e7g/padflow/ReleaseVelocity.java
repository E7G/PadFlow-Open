package dev.e7g.padflow;

/** Raw display coordinates only; local coordinates change while the task moves.
 * Evaluate on release for task gestures or continuously for icon hot areas. */
final class ReleaseVelocity {
    private static final int SIZE=10;
    private final long[] t=new long[SIZE];
    private final float[] x=new float[SIZE],y=new float[SIZE];
    private int count,last;
    float vx,vy;

    void clear() { count=last=0; vx=vy=0; }

    boolean fastBubble(long time,float rawX,float rawY) {
        if (count==0 || time<=t[last] || time-t[last]>80) return false;
        float dx=rawX-x[last],dy=rawY-y[last],limit=1.5f*(time-t[last]);
        return dx*dx+dy*dy>limit*limit;
    }

    // Drag-and-drop changes the *preview* only below its speed limit.
    // Unlike a destructive fling, a reversal uses the longer interval;
    // it must not cause a zero-speed flash at a hot-area boundary.
    boolean fastDrag(long time,int rawX,int rawY,float limit) {
        sample(time,rawX,rawY);
        if (count<2) return false;
        int prev=(last+SIZE-1)%SIZE,base=baseIndex(time);
        if (base==last) return false;
        float dx=dragAxis(x,prev,base),dy=dragAxis(y,prev,base);
        return dx*dx+dy*dy>=limit*limit;
    }

    private int baseIndex(long time) {
        int base=last;
        for (int i=1;i<count;i++) {
            int index=(last+SIZE-i)%SIZE;
            long age=time-t[index];
            if (age>=100) break;
            base=index;
            if (age>30) break;
        }
        return base;
    }

    private float dragAxis(float[] a,int prev,int base) {
        long dt=t[last]-t[base];
        float speed=(a[last]-a[base])*1000/dt;
        if (dt>30 && prev!=base) {
            float recent=(a[last]-a[prev])*1000/(t[last]-t[prev]);
            if (recent*speed>0 && Math.abs(recent)>Math.abs(speed)) return recent;
        }
        return speed;
    }

    void sample(long time,float rawX,float rawY) {
        if (!Float.isFinite(rawX) || !Float.isFinite(rawY) || time<0) { clear(); return; }
        if (count>0 && (time<t[last] || time-t[last]>200)) clear();
        if (count==0 || time!=t[last]) {
            last=(last+1)%SIZE;
            if (count<SIZE) count++;
        }
        t[last]=time;
        x[last]=rawX;
        y[last]=rawY;
    }

    void release(long time,float rawX,float rawY,int maxSpeed,int slop) {
        release(time,rawX,rawY,maxSpeed,slop,false);
    }

    void release(long time,float rawX,float rawY,int maxSpeed,int slop,boolean miniMove) {
        if (count==0 || time<t[last] || time-t[last]>80) { clear(); return; }
        // A sub-slop UP in the same millisecond (or immediately after)
        // is an endpoint, not an independent velocity measurement. Keep the
        // last real MOVE interval intact. Motion.end still receives the UP.
        float tailX=rawX-x[last],tailY=rawY-y[last];
        if (count>=3 && time-t[last]<4 && t[last]-t[(last+SIZE-1)%SIZE]<=20 &&
                tailX*tailX+tailY*tailY<(float)slop*slop) {
            time=t[last];
            rawX=x[last];
            rawY=y[last];
        }
        boolean newSample=time>t[last];
        sample(time,rawX,rawY);
        if (count<2) { vx=vy=0; return; }
        int prev=(last+SIZE-1)%SIZE;
        int base=baseIndex(time);
        if (base==last) { vx=vy=0; return; }
        vx=axis(x,prev,base,maxSpeed,slop);
        vy=axis(y,prev,base,maxSpeed,slop);
        if (miniMove && newSample && vy==0 && count>=4 && time-t[prev]<=12) {
            // clover can report UP slightly behind an extrapolated MOVE.
            // Require two fast upward intervals; never relax a bottom-bar close.
            int mid=(prev+SIZE-1)%SIZE, start=(mid+SIZE-1)%SIZE;
            float rebound=rawY-y[prev],step=y[mid]-y[prev];
            long span=time-t[start];
            if (span<100 && rebound>=slop && rebound<2*slop && rebound*3<step &&
                    step>2.3f*(t[prev]-t[mid]) && y[start]-y[mid]>2.3f*(t[mid]-t[start])) {
                float net=(rawY-y[start])*1000/span;
                if (net<-1800 && Math.abs(vx)*2<-net) vy=Math.max(-maxSpeed,net);
            }
        }
    }

    private float axis(float[] a,int prev,int base,int max,int slop) {
        long dt=t[last]-t[base];
        float speed=dragAxis(a,prev,base);
        if (dt>30 && dt<100) {
            float delta=a[last]-a[prev];
            // ACTION_UP commonly repeats the last MOVE coordinate.
            if (delta==0 && count>=3 && prev!=base) {
                delta=a[prev]-a[(prev+SIZE-1)%SIZE];
            }
            // Do not throw in the old direction after an intentional reversal.
            if (delta*speed<0 && Math.abs(delta)>=slop) speed=0;
        }
        return Math.max(-max,Math.min(max,speed));
    }
}
