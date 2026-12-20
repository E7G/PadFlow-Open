package dev.e7g.padflow;

/** Display-only scale, anchored at the center of the upper edge. Logical
 * gesture coordinates, slots and task bounds never include this factor. */
final class MoveLift {
    static final float PEAK=1.02f;
    private static final long RISE_NS=100_000_000L;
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
    // Start on vsync, then buy back the late sample over the rise. Below
    // MoveLatch's minimum the caller paints immediately, without a timer.
    long sampleBudget(long frame) {
        if (!rising() || frame-start>=RISE_NS) return MoveLatch.WAIT_NS;
        return Math.max(0,frame-start)*MoveLatch.WAIT_NS/RISE_NS;
    }

    void step(long now) {
        if (!rising() || now<=start) return;
        if (now-start>=RISE_NS) { hold(PEAK); return; }
        float u=1-(float)(now-start)/RISE_NS;
        factor=Math.max(factor,PEAK-(PEAK-base)*u*u*u);
    }

    float left(float x,float width) { return x-width*(factor-1)*.5f; }
}
