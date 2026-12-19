package dev.e7g.padflow;

/** Top-anchored temporary view of a task. Do not reconfigure the application
 * on every IME tick or write the appearance back to the normal task bounds. */
final class ImeViewport {
    float y,sy;
    int height;
    private int held;
    private boolean resize;
    boolean adjusted;

    void clearGrab() { held=0; resize=false; }

    void grab(Motion m,Motion.Grip grip) {
        if (!adjusted || m.mode!=Motion.Mode.NORMAL) return;
        m.y=y;
        held=height;
        if (held<m.h && (grip==Motion.Grip.LEFT || grip==Motion.Grip.RIGHT)) {
            // Start from the visible bottom, displaying the same pixels
            // until WM acknowledges the explicitly requested new layout.
            if (!resize) resize=m.beginVisibleResize(held);
        } else resize=false;
    }

    boolean resizing() { return resize; }

    // A passive IME crop is not a user edit. Rotation uses the full
    // task and its native origin, never this viewport's temporary y/height.
    boolean rotationReady(Motion m) { return held==0 && !resize && m.atHome(); }

    boolean finishRotation(Motion m,int from,int to,int keyboardTop) {
        return adjusted && keyboardTop!=Integer.MAX_VALUE && keyboardTop>m.top &&
                from>=0 && from<4 && to>=0 && to<4 && ((from^to)&1)!=0 &&
                m.slotRotation==to && rotationReady(m) && m.scale==1 && sy==1 &&
                height>0 && height<=m.h && y>=m.top && y+height<=Math.max(200,keyboardTop-20);
    }

    void resolve(Motion m,int imeTop,boolean focused,boolean touching,boolean committing) {
        y=m.y;
        sy=m.scale;
        height=(int)m.h;
        adjusted=false;
        if (m.mode!=Motion.Mode.NORMAL || m.visualMode()!=Motion.Mode.NORMAL) {
            clearGrab();
            return;
        }
        if (held>0 && (touching || committing)) {
            height=held;
            if (resize) sy=m.scale*m.h/height;
            adjusted=true;
            return;
        }
        clearGrab();
        if (touching || committing || m.animating() || !focused ||
                imeTop==Integer.MAX_VALUE || imeTop<=m.top) return;
        float floor=Math.max(200,imeTop-20);
        // Don't put the grips over one another in a collapsed viewport.
        if (floor>=m.bottom || floor-m.top<96*m.density || y+height*sy<=floor) return;
        y=Math.max(m.top,floor-height*sy);
        height=Math.min(height,Math.round((floor-y)/sy));
        adjusted=true;
    }
}
