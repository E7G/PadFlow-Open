package dev.e7g.padflow;

/** The two Infinity positioners share the bottom-corner and screen-area
 * destinations. Keep the task bounds fixed until the system accepts UP. */
final class CornerDrop {
    static final int FULL=8;
    static final int SWITCH=6;

    static boolean hasLabel(int zone) {
        return zone==FULL || zone==SWITCH || RatioLevels.isLevel(zone);
    }

    static boolean fullscreen(boolean left,float sw,float sh,float x,float y,float dx,float dy,
                              float startWidth,float startHeight,float density) {
        if (!(sw>0 && sh>0 && x>=0 && x<sw && y>=0 && y<sh) ||
                !Float.isFinite(dx+dy) || !(startWidth>0 && startHeight>0) ||
                x-dx<0 || x-dx>=sw || y-dy<0 || y-dy>=sh) return false;
        float grow=left ? -dx : dx;
        // Don't promote a tap, a shrinking gesture or a window being dragged
        // back from the target, even if it began near the bottom corner.
        float intent=12*density;
        if (grow<0 || dy<0 || grow*grow+dy*dy<intent*intent) return false;
        float edge=left ? x : sw-x, base=sh-y, radius=.06f*Math.min(sw,sh);
        if (edge*edge+base*base<=radius*radius) return true;
        // Fixed-aspect clover apps cannot express the OEM's resizable grid.
        // Compare the proposed two-axis extent, not the resisted surface.
        float before=startWidth*startHeight;
        float limit=.85f*sw*sh;
        return before<limit && Math.min(sw,startWidth+grow)*Math.min(sh,startHeight+dy)>=limit;
    }

    static int widthDp(float swDp) { return swDp>=711 ? 44 : 40; }
    static int heightDp(float swDp) { return swDp>=711 ? 40 : 32; }

    static boolean tick(int old,int next) {
        return old!=next && (next>=0 || old==SWITCH || old==FULL);
    }
}
