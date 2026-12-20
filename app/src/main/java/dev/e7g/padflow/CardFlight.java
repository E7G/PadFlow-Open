package dev.e7g.padflow;

/** One spring shared by the launcher's card and its remote window.
 * Time only advances the handoff when a card frame has been submitted. */
final class CardFlight {
    private final DockLaunch launch;
    private final CardOrigin source;
    private static final double LIMIT=.72;
    private float committed,projected;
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
        return (float)(LIMIT*ms/(300*LIMIT+ms));
    }

    void project(float phase) {
        projected=CardOrigin.progress(phase);
        projectProgress(projected);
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
        if (!closed && phase>committed && phase<=(float)LIMIT) committed=phase;
    }

    float close() {
        closed=true;
        return committed;
    }

    // A later preview may have been placed but not yet acknowledged.
    // Hold it until the window catches up; never advance WM on that basis.
    float previewFloor() {
        return Math.max(projected,CardOrigin.progress(committed));
    }

    // The derivative of phase(ms) relative to a normal 300 ms clock.
    // Both the PointF and scale animator consume the same eased fraction.
    static CardOrigin.Tail tail(float phase) {
        double ratio=Math.max(0,1-phase/LIMIT);
        return new CardOrigin.Tail(phase,ratio*ratio,remaining(phase));
    }

    static long remaining(float phase) { return Math.round(300*(1-phase)); }
}
