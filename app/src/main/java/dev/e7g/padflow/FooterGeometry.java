package dev.e7g.padflow;

/**
 * Keep one local coordinate space for the lifetime of the bottom input host.
 * Relayout at the WM acknowledgement could expose a narrow old buffer for
 * one frame. GripProjection now places the same strip before and after it.
 */
final class FooterGeometry {
    final int buffer;
    int corner,middle,visible;
    float canvasScale;

    FooterGeometry(float screenWidth,float screenHeight) {
        // Short edge, independent of orientation. An even buffer gives the
        // centre grip an exact integer centre at every settled task size.
        buffer=Math.max(2,Math.round(Math.min(screenWidth,screenHeight)) & ~1);
    }

    // Layout only, not MOVE. Both WWM and pointer dispatch use these same
    // half-open local intervals, not rounded coordinates in display space.
    boolean update(int width,int cornerPx,int middlePx) {
        if (width<=0 || width==visible) return false;
        boolean first=visible==0;
        visible=width;
        canvasScale=buffer/(float)width;
        int c=Math.min(buffer/2,Math.round(cornerPx*canvasScale));
        int m=Math.min(buffer/2-c,Math.round(middlePx*canvasScale));
        boolean changed=first || corner!=c || middle!=m;
        corner=c;
        middle=m;
        return changed;
    }
}
