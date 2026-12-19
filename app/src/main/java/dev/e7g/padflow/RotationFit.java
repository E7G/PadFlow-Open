package dev.e7g.padflow;

/**
 * The native task rectangle belongs to WM. Project an oversized task into
 * the new work area without permanently shrinking the application buffer.
 * The anchor is a fraction of the available travel, not of the screen.
 */
final class RotationFit {
    float zoom=1,x,y,inset;
    private int rawX,rawY,rawW,rawH;
    private float fractionX,fractionY;
    private boolean anchored,autoMove;
    private int autoX,autoY;

    // Only an acknowledged automatic clamp may preserve the previous
    // anchor across a changed native origin. A user move always replaces it.
    void expectClamp(int left,int top) {
        autoMove=anchored;
        autoX=left;
        autoY=top;
    }

    void clearClamp() { autoMove=false; }

    // WM may report a new native origin during rotation, invalidating the
    // old projection. Keep the edge we clamped to, not the later avoidance.
    void rememberClamp(Motion m) {
        if (anchored || active() || (m.x==m.homeX && m.y==m.homeY)) return;
        float margin=Math.min(Math.round(20*m.density),Math.max(0,(m.right-m.left-m.w)*.5f));
        fractionX=fraction(m.x,m.left+margin,m.right-margin,m.w);
        fractionY=fraction(m.y,m.top,m.bottom,m.h);
        anchored=true;
    }

    static float fraction(float at,float start,float end,float length) {
        float range=end-start-length;
        if (range<=0) return 0;
        return Math.max(0,Math.min(1,(at-start)/range));
    }

    static float inset(float roomX,float shortSide,float density) {
        return Math.min(Math.round((shortSide/density>=600 ? 20 : 6)*density),roomX*.1f);
    }

    static float projection(float roomX,float roomY,int w,int h,float margin) {
        return Math.min((roomX-2*margin)/w,roomY/h);
    }

    void sync(Motion old,float l,float t,float r,float b,int w,int h,int px,int py,float shortSide) {
        boolean same=rawW==w && rawH==h &&
                ((rawX==px && rawY==py) || (autoMove && autoX==px && autoY==py));
        autoMove=false;
        if (!same) anchored=false;
        rawX=px; rawY=py; rawW=w; rawH=h;
        x=px; y=py;
        float roomX=r-l,roomY=b-t;
        if (w<=0 || h<=0 || roomX<=0 || roomY<=0 || (w<=roomX && h<=roomY)) {
            zoom=1; inset=0;
            return;
        }
        inset=inset(roomX,shortSide,old.density);
        // A round trip may pass through a layout with no horizontal
        // travel. Do not replace a user's fraction with its zero fallback.
        if (same && !anchored) {
            float margin=Math.min(Math.round((shortSide/old.density>=600 ? 20 : 6)*old.density),
                    Math.max(0,(old.right-old.left-w)*.5f));
            fractionX=fraction(px,old.left+margin,old.right-margin,w);
            fractionY=fraction(py,old.top,old.bottom,h);
        }
        zoom=projection(roomX,roomY,w,h,inset);
        if (!same) {
            // A new task or an explicit move while fitted defines a fresh home.
            fractionX=fraction(px,l+inset,r-inset,w*zoom);
            fractionY=fraction(py,t,b,h*zoom);
        }
        anchored=true;
        x=Math.round(l+inset+fractionX*Math.max(0,roomX-2*inset-w*zoom));
        y=Math.round(t+fractionY*Math.max(0,roomY-h*zoom));
        // Origin and extent can both round up at a half pixel. Keep the
        // integer visual rectangle inside the same limits used by placement.
        x=Math.min(x,Math.round(r-inset)-Math.round(w*zoom));
        y=Math.min(y,Math.round(b)-Math.round(h*zoom));
    }

    boolean active() { return zoom<1; }
    boolean returningToNative() { return anchored && !active(); }
}
