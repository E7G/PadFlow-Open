package dev.e7g.padflow;

/** Omnidirectional freeform levels. Physical width / height: normalizing
 * both the input and the levels by the same display ratio cancels out. */
final class RatioLevels {
    static final int PHONE=9, PORTRAIT=10, LANDSCAPE=11;
    private static final float NARROW=9f/16, TALL=3f/4, WIDE=4f/3;
    private final float density;
    private float travel,portraitMin,landscapeMin,ceiling;
    private float lowWidth,highWidth;
    int hint=Motion.FREE;
    float width,height;
    private boolean notified;

    RatioLevels(float density) { this.density=density; }

    void prepare(float shortSide,float minW,float minH,float maxW,float maxH) {
        hint=Motion.FREE;
        notified=false;
        float base=shortSide-78*density;
        portraitMin=Math.max(minH,.54f*base);
        landscapeMin=Math.max(minH,.40f*base);
        ceiling=Math.min(maxH,base);
        lowWidth=minW;
        highWidth=maxW;
        travel=16*density;
    }

    static int nearest(float aspect) {
        if (aspect<=(NARROW+TALL)*.5f) return PHONE;
        return aspect<=(TALL+WIDE)*.5f ? PORTRAIT : LANDSCAPE;
    }

    private static float aspect(int level) {
        return level==PHONE ? NARROW : level==PORTRAIT ? TALL : WIDE;
    }

    static boolean isLevel(int id) { return id>=PHONE && id<=LANDSCAPE; }

    static String label(int level) {
        return level==PHONE ? "9:16" : level==PORTRAIT ? "3:4" : "4:3";
    }

    // The original threshold gates the change notification, not selection.
    // Only one feedback pulse per grab, even when crossing a midpoint repeatedly.
    boolean notifyChange(float original,float current) {
        if (notified || !isLevel(hint)) return false;
        int start=nearest(original);
        float center=aspect(start);
        if (start==hint && current>=.85f*center && current<=1.15f*center) return false;
        notified=true;
        return true;
    }

    boolean resolve(float rawW,float rawH,float dx,float dy,boolean mini) {
        hint=Motion.FREE;
        if (mini || rawW<=0 || rawH<=0) return false;
        // Clover has no MIUI desktop-mode or cloud policy. Keep the grid
        // for single-axis edits, near-axis noise and large snap distances.
        float ax=Math.abs(dx), ay=Math.abs(dy);
        if (Math.min(ax,ay)<Math.max(travel,.15f*Math.max(ax,ay))) return false;
        int level=nearest(rawW/rawH);
        float ratio=aspect(level);
        float floor=level==LANDSCAPE ? landscapeMin : portraitMin;
        float lo=(float)Math.ceil(Math.max(floor,lowWidth/ratio));
        float hi=(float)Math.floor(Math.min(ceiling,highWidth/ratio));
        if (lo>hi) return false;
        float h=Math.max(lo,Math.min(hi,Math.round(rawH)));
        float w=Math.round(h*ratio);
        if (w<lowWidth || w>highWidth || Math.abs(w-rawW)>.15f*w || Math.abs(h-rawH)>.15f*h)
            return false;
        width=w;
        height=h;
        hint=level;
        return true;
    }
}
