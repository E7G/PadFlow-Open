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

    // The launcher draws the cover in display pixels. Give the Shell grip
    // the same raster at rest, not a 156 dp buffer scaled down a second time.
    // A staged input host and its eventual live layout must agree exactly.
    static int miniRaster(float sw,float sh,float density,float w,float h) {
        if (density!=1.75f) return 0;
        if (DockLaunch.coverWidth(sw<sh ? 0 : 1,sw,sh)==0) return 0;
        // WM can keep the original task bounds through a display turn.
        // Choose the raster from that task, not from the new orientation.
        boolean portrait=w==DockCrop.taskWidth(1200,density) && h==DockCrop.taskHeight(1920,density);
        if (!portrait && (w!=DockCrop.taskWidth(1920,density) ||
                h!=DockCrop.taskHeight(1200,density))) return 0;
        int width=portrait ? DockLaunch.coverWidth(0,1200,1920) : DockLaunch.coverWidth(1,1920,1200);
        float zoom=scale(sw,sh,density,w,h);
        return Math.round(w*zoom)==width && Math.round(h*zoom)==DockLaunch.COVER_HEIGHT ?
                width : 0;
    }

    static int miniRaster(RecentLanding.Stage stage,float density) {
        if (stage.rotation()!=0 && stage.rotation()!=1) return 0;
        boolean portrait=stage.rotation()==0;
        int sw=portrait ? 1200 : 1920,sh=portrait ? 1920 : 1200;
        int width=miniRaster(sw,sh,density,stage.width(),stage.height());
        return width==DockLaunch.coverWidth(stage.rotation(),sw,sh) ? width : 0;
    }

    // Keep the original contact while there is room. At a display edge
    // slide the contact along the tile instead of pushing the tile out.
    static float grip(float finger,float anchor,float size,float extent) {
        return Math.max(0,Math.min(extent-size,finger-anchor*size));
    }

    static float shift(float edge,float pivot,float target,float zoom) {
        return target-(pivot+(edge-pivot)*zoom);
    }
}
