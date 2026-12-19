package dev.e7g.padflow;

/** Reversible 200 ms pull-down target. A new target starts at the last painted frame. */
final class TargetPose {
    private long start,duration;
    private int sx,sy,sr,sb;
    private float from;
    private int region=Motion.FREE;
    float amount;
    boolean moving;
    int x,y,w,h;

    // clover draws the border outside the crop with a small filter margin.
    int inset(float density) {
        return Math.max(0,Math.min((Math.min(w,h)-1)/2,(int)Math.ceil(5*density)+2));
    }

    boolean settled(int zone) { return !moving && region==zone; }
    boolean settled(boolean show) { return settled(show ? CornerDrop.FULL : Motion.FREE); }

    void reset() {
        from=amount=0;
        region=Motion.FREE;
        moving=false;
    }

    static long duration(float scale) {
        if (!(scale>0) || !Float.isFinite(scale)) return 0;
        return Math.round(200_000_000d*Math.min(10f,scale));
    }

    // The reference uses ValueAnimator's default accelerate/decelerate curve.
    static float fraction(long elapsed,long duration) {
        if (duration<=0 || elapsed>=duration) return 1;
        if (elapsed<=0) return 0;
        return (float)(.5-.5*Math.cos(Math.PI*elapsed/duration));
    }

    float releaseAmount() { return region==CornerDrop.FULL ? amount : 0; }

    void update(boolean show,float scale,long now,float left,float top,float width,float height,
                int screenWidth,int screenHeight) {
        update(show ? CornerDrop.FULL : Motion.FREE,scale,now,left,top,width,height,screenWidth,screenHeight);
    }

    void update(int zone,float scale,long now,float left,float top,float width,float height,
                int screenWidth,int screenHeight) {
        boolean show=zone!=Motion.FREE;
        int l=Math.max(0,Math.round(left)),t=Math.max(0,Math.round(top));
        int r=Math.min(screenWidth,Math.round(left+width));
        int b=Math.min(screenHeight,Math.round(top+height));
        if (zone!=region) {
            // Freeze the last painted edges, not a blend of the *new*
            // finger position and the previous expansion percentage.
            boolean painted=amount>0;
            sx=painted ? x : l; sy=painted ? y : t;
            sr=painted ? x+w : r; sb=painted ? y+h : b;
            start=now;
            duration=duration(scale);
            from=amount;
            region=zone;
            moving=true;
        }
        float f=moving && scale>0 ? fraction(now-start,duration) : 1;
        moving=f<1;
        amount=from+((show?1:0)-from)*f;
        // Only a retracting target has a moving destination.
        if (show) {
            l=zone==TitleDrop.RIGHT ? screenWidth/2 : 0;
            t=zone==TitleDrop.BOTTOM ? screenHeight/2 : 0;
            r=zone==TitleDrop.LEFT ? screenWidth/2 : screenWidth;
            b=zone==TitleDrop.TOP ? screenHeight/2 : screenHeight;
        }
        x=sx+(int)((l-sx)*f);
        y=sy+(int)((t-sy)*f);
        w=Math.max(1,sr+(int)((r-sr)*f)-x);
        h=Math.max(1,sb+(int)((b-sb)*f)-y);
    }
}
