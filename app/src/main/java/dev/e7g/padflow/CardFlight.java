package dev.e7g.padflow;

/** One spring shared by the launcher's card and its remote window.
 * Time only advances the handoff when a card frame has been submitted. */
final class CardFlight {
    private final DockLaunch launch;
    private final CardOrigin source;
    private float committed;
    private boolean closed;
    float center,top,width,height;

    CardFlight(DockLaunch launch,CardOrigin source) {
        this.launch=launch;
        this.source=source;
    }

    // Do not outrun an application still waiting for its first freeform buffer.
    // Start on the 300 ms clock and gradually slow, leaving the tail for WM.
    static float phase(long elapsed,float speedScale) {
        if (elapsed<=0 || !Float.isFinite(speedScale) || speedScale<=0) return 0;
        double ms=elapsed/(double)speedScale;
        return (float)(.72*ms/(216+ms));
    }

    void project(float phase) {
        projectProgress(CardOrigin.progress(phase));
    }

    // The bounds animator has already applied its interpolator. Never ease twice.
    void projectProgress(float progress) {
        float p=Math.max(0,Math.min(1,progress)),r=1-p;
        float s=launch.fromScale*r+launch.toScale*p;
        center=source.centerX*r+(launch.toX+launch.width*launch.toScale*.5f)*p;
        top=source.top*r+launch.toY*p;
        // Bring the old aspect ratio to the real one by cropping, not stretching.
        // Start with the entire card. At halfway its edges match the window.
        float blend=Math.min(1,2*p);
        blend*=blend*(3-2*blend);
        width=launch.width*s+(source.width-launch.width*launch.fromScale)*r*(1-blend);
        height=launch.height*s+(source.height-launch.height*launch.fromScale)*r*(1-blend);
    }

    void commit(float phase) {
        if (!closed && phase>committed && phase<=.72f) committed=phase;
    }

    float close() {
        closed=true;
        return committed;
    }

    // WindowAnimator uses this same fraction for PointF and uniform scale.
    static float resume(float phase,float u) {
        return CardOrigin.progress(phase+(1-phase)*Math.max(0,Math.min(1,u)));
    }

    static long remaining(float phase) { return Math.round(300*(1-phase)); }
}
