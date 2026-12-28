package dev.e7g.padflow;

/** The visible part of a uniformly scaled task. Keep the top and horizontal
 * centre of the old layout as the new app buffer may have a different aspect. */
final class DockCrop {
    float zoom=1,width,height,pad;
    float inset,trim;

    static int taskWidth(int sw,float d) { return Math.round(Math.min(410*d,sw*.72f)); }
    static int taskHeight(int sh,float d) { return Math.round(Math.min(590*d,sh*.74f)); }

    static float approach(float edge,float top,float radius) {
        float r2=radius*radius, dist=edge*edge+top*top;
        if (r2<=0 || dist>=4*r2) return 0;
        if (dist<=r2) return 1;
        float u=2-(float)Math.sqrt(dist)/radius;
        return u*u*(3-2*u);
    }

    void set(int sw,int sh,float d,float w,float h,float base,float mix) {
        width=w*base; height=h*base;
        zoom=base;
        pad=inset=trim=0;
        if (!(mix>0)) return;
        int tw=taskWidth(sw,d),th=taskHeight(sh,d);
        if (tw<=0 || th<=0 || !(w>0 && h>0)) return;
        float scale=Math.min(.78f,LiftDock.scale(sw,sh,d,tw,th));
        width+=(tw*scale-width)*mix;
        height+=(th*scale-height)*mix;
        fit(w,h);
    }

    // The two simulators can use different buffers for the same visible tile.
    void fit(float w,float h) {
        zoom=Math.max(width/w,height/h);
        pad=Math.max(0,(w*zoom-width)*.5f);
        inset=pad/(w*zoom);
        trim=Math.max(0,1-height/(h*zoom));
    }
}
