package dev.e7g.padflow;

/** One clock for the outgoing task and Shell's confirmed close.
 * The animation looper advances the lead only until seal(); from then on the
 * animators read the same immutable prefix, without a reference to a task. */
final class CloseTrack {
    static final int MS=300;
    private static final int LIMIT=100;
    private static final double OMEGA=2*Math.PI/.35, A=.95*OMEGA, B=OMEGA*Math.sqrt(1-.95*.95);
    private static final double END=response(MS*.001);
    final ClosePose pose;
    private final long start;
    private final double nanosPerMs;
    private int lead;
    private boolean sealed;

    CloseTrack(ClosePose pose,long start,float durationScale) {
        this.pose=pose;
        this.start=start;
        nanosPerMs=1_000_000d*durationScale;
        sealed=!(durationScale>0 && Float.isFinite(durationScale));
    }

    private static double response(double t) {
        return 1-Math.exp(-A*t)*(Math.cos(B*t)+A/B*Math.sin(B*t));
    }

    boolean waiting() { return !sealed && lead<LIMIT; }
    void seal() { sealed=true; }

    boolean advance(long frame) {
        if (!waiting() || frame<=start) return false;
        int next=(int)Math.min(LIMIT,Math.round((frame-start)/nanosPerMs));
        if (next<=lead) return false;
        lead=next;
        return true;
    }

    int remaining() { return MS-lead; }

    private double time(float local) {
        if (!(local>0)) return lead;
        return local>=1 ? MS : lead+local*(double)remaining();
    }

    float geometry(float local) {
        double t=time(local);
        return t>=MS ? 1 : (float)(response(t*.001)/END);
    }

    // Fraction of a 1 -> 0 alpha animation, not the resulting opacity.
    float fade(float local) {
        return (float)Math.sin((Math.PI*.5/MS)*time(local));
    }
}
