package dev.e7g.padflow;

/** Display-only scale, anchored at the center of the upper edge. Logical
 * gesture coordinates, slots and task bounds never include this factor. */
final class MoveLift {
    static final float PEAK=1.02f;
    private static final long SAMPLE_RAMP_NS=100_000_000L, SETTLE_NS=300_000_000L;
    private static final double Z=.90, OMEGA=2*Math.PI*1e-9/.35, B=Math.sqrt(1-Z*Z);
    private long start=-1;
    private float base=1;
    float factor=1;

    void hold(float value) {
        start=-1;
        base=factor=Math.max(1,Math.min(PEAK,value));
    }

    void start(long now) {
        if (start<0 && factor<PEAK) start=now;
    }

    boolean rising() { return start>=0; }

    // OPEN and focus handoff can consume the first few Shell pulses.
    // Start on vsync, then restore sampling independently of the size spring. Below
    // MoveLatch's minimum the caller paints immediately, without a timer.
    long sampleBudget(long frame) {
        if (!rising() || frame-start>=SAMPLE_RAMP_NS) return MoveLatch.WAIT_NS;
        return Math.max(0,frame-start)*MoveLatch.WAIT_NS/SAMPLE_RAMP_NS;
    }

    void step(long now) {
        if (!rising() || now<=start) return;
        // Uniform size response only. Never put the user's grip position
        // behind this spring. At 300 ms the residual is <0.25 px at 1920.
        long elapsed=now-start;
        if (elapsed>=SETTLE_NS) { hold(PEAK); return; }
        double t=elapsed*OMEGA;
        double remaining=Math.exp(-Z*t)*(Math.cos(B*t)+(Z/B)*Math.sin(B*t));
        factor=Math.max(factor,(float)(PEAK-(PEAK-base)*remaining));
    }

    float left(float x,float width) { return x-width*(factor-1)*.5f; }
}
