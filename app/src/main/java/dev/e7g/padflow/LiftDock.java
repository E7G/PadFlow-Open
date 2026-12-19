package dev.e7g.padflow;

/** Common visual target for live Quickstep, its snapshot view and Shell.
 * Computed locally on both ends: no app content or screen rect over IPC. */
final class LiftDock {
    static float height(float sw,float sh,float density) {
        return .26f*Math.max(density,Math.min(sw,sh)-78*density);
    }
    static float scale(float sw,float sh,float density,float w,float h) {
        return Math.min(1,Math.min(height(sw,sh,density)/h,Math.min(.46f*sw/w,.40f*sh/h)));
    }
    static float left(int side,float sw,float density,float scaledWidth) {
        float gap=Math.min(sw*.05f,12*density);
        return side==0 ? gap : sw-gap-scaledWidth;
    }
    static float top(float sh,float density) { return Math.min(sh*.12f,40*density); }

    // Keep the original contact while there is room. At a display edge
    // slide the contact along the tile instead of pushing the tile out.
    static float grip(float finger,float anchor,float size,float extent) {
        return Math.max(0,Math.min(extent-size,finger-anchor*size));
    }

    static float shift(float edge,float pivot,float target,float zoom) {
        return target-(pivot+(edge-pivot)*zoom);
    }
}
