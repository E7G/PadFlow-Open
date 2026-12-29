package dev.e7g.padflow;

/** Child transforms in task-buffer coordinates. The horizontal span of the
 * footer belongs to the task; the top grip and both heights are physical px.
 * One cached projection per task. Translation of the parent needs no writes. */
final class GripProjection {
    static final int TOP=1, BOTTOM=2;
    float topX,topScale,bottomY,bottomScale,vertical;
    private float lastX,lastY,lastWidth;
    private int lastBottom,headWidth,headHeight,footWidth,footHeight;

    // The independently drawn glyph is NOT part of this buffer. Reuse
    // just the already laid-out clover title for a solid tab backdrop.
    // A new host or an inline icon still needs a square.
    static boolean tabRaster(boolean separate,int w,int h,int side) {
        return separate && w==133 && h==42 && side==112;
    }

    // Compact hit testing covers the whole buffer in both modes. Keep
    // only an exact, bounded mini raster; no allocation or size guessing.
    static boolean miniBackdrop(boolean separate,int w,int h,int miniW,int miniH,int side) {
        return separate && side==112 && w==miniW && h==miniH &&
                w>=side && w<=273 && h>=side && h<=456;
    }

    // Only native-size, unscaled buffers survive a position-only WM ack.
    // A live resize or a cropped footer must still restore both child layers.
    boolean nativeAt(int width,int height) {
        return headWidth>0 && footWidth>0 && lastWidth==width && lastBottom==height &&
                lastX==1 && lastY==1;
    }

    int update(float width,int bottom,float sx,float sy,int hw,int hh,int fw,int fh,boolean reset) {
        if (!(width>0 && Float.isFinite(width) && bottom>0 && sx>0 && sy>0 &&
                Float.isFinite(sx) && Float.isFinite(sy)) || hw<=0 || hh<=0 || fw<=0 || fh<=0)
            return 0;
        if (!reset && lastX==sx && lastY==sy && lastWidth==width && lastBottom==bottom &&
                hw==headWidth && hh==headHeight && fw==footWidth && fh==footHeight) return 0;
        lastX=sx; lastY=sy; lastWidth=width; lastBottom=bottom;
        headWidth=hw; headHeight=hh; footWidth=fw; footHeight=fh;

        // Never overlap the controls or extend a touch surface past the
        // parent when entering from a compact task or a cropped viewport.
        float tx=Math.min(1/sx,width/hw);
        float fy=Math.min(1/sy,bottom/((float)hh+fh));
        float bx=width/fw;
        float x=Math.max(0,(width-hw*tx)*.5f);
        float y=Math.max(0,bottom-fh*fy);
        int dirty=0;
        if (reset || tx!=topScale || x!=topX || fy!=vertical) dirty|=TOP;
        if (reset || bx!=bottomScale || y!=bottomY || fy!=vertical) dirty|=BOTTOM;
        topX=x; topScale=tx; bottomY=y; bottomScale=bx; vertical=fy;
        return dirty;
    }
}
