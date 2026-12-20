package dev.e7g.padflow;

/** A frozen launcher-local frame. Never retain a thumbnail, View, or live
 * CardPreview across the asynchronous switch out of recents. */
final class CardOrigin {
    final int screenWidth,screenHeight,rotation;
    final float centerX,top,width,height;

    private CardOrigin(int sw,int sh,int r,float x,float y,float w,float h) {
        screenWidth=sw; screenHeight=sh; rotation=r;
        centerX=x; top=y; width=w; height=h;
    }

    static CardOrigin capture(int sw,int sh,int r,float l,float t,float right,float bottom) {
        if (sw<=0 || sh<=0 || r<0 || r>3 || !Float.isFinite(l+t+right+bottom) ||
                right<=l || bottom<=t || right-l>sw+1 || bottom-t>sh+1) return null;
        float x=Math.max(0,l),y=Math.max(0,t);
        float w=Math.min(sw,right)-x,h=Math.min(sh,bottom)-y;
        if (w<1 || h<1 || w<(right-l)*.5f || h<(bottom-t)*.5f) return null;
        return new CardOrigin(sw,sh,r,x+w*.5f,y,w,h);
    }

    boolean matches(int sw,int sh,int r) {
        return screenWidth==sw && screenHeight==sh && rotation==r;
    }

    // The clover bounds animator exposes one scale. Preserve the real
    // task's aspect ratio inside the source, with top and centre X fixed.
    float fit(int w,int h) { return Math.min(1,Math.min(width/w,height/h)); }

    // Closed-form unit step with zero initial speed. Keep clover's original
    // 300 ms timeline, normalize its finite end instead of snapping the tail.
    private static final double ZETA=.95, OMEGA=2*Math.PI/.40;
    private static final double A=ZETA*OMEGA, B=OMEGA*Math.sqrt(1-ZETA*ZETA);
    private static final double END=step(.300);
    // The sidebar shares the same oscillator but has its own deadline.
    static double step(double t) {
        return 1-Math.exp(-A*t)*(Math.cos(B*t)+(A/B)*Math.sin(B*t));
    }
    // Unit initial velocity, zero initial displacement.
    private static double impulse(double t) {
        return Math.exp(-A*t)*Math.sin(B*t)/B;
    }

    static double stepVelocity(double t) {
        return OMEGA*OMEGA*impulse(t);
    }

    // Continue the same oscillator with the velocity actually reached
    // while the launcher was waiting. Solve the forcing amplitude once
    // to land at the original deadline, without another animator.
    static final class Tail {
        private final float start;
        private final double seconds,amplitude,sine;

        Tail(float phase,double clockRate,long durationMs) {
            start=progress(phase);
            seconds=durationMs*.001;
            double velocity=stepVelocity(phase*.300)*clockRate/END;
            amplitude=durationMs<=0 ? 0 : (1-start-velocity*impulse(seconds))/step(seconds);
            sine=(A*amplitude-velocity)/B;
        }

        float at(float u) {
            if (!(u>0)) return start;
            if (u>=1 || seconds<=0) return 1;
            double t=seconds*u;
            double rest=Math.exp(-A*t)*(amplitude*Math.cos(B*t)+sine*Math.sin(B*t));
            return (float)Math.min(1,Math.max(start,start+amplitude-rest));
        }
    }

    static float progress(float u) {
        if (!(u>0)) return 0;
        if (u>=1) return 1;
        return (float)(step(u*.300)/END);
    }
}
