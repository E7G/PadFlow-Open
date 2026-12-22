package dev.e7g.padflow;

import java.util.function.BooleanSupplier;

/** Per-switch receipt. A late host frame can only mark its own receipt; it has
 * no reference to the launcher, task objects, or a runnable that opens a window. */
final class LiftBarrier implements Runnable {
    // On a cold clover launcher let Quickstep finish the first gesture
    // before asking for its static tile. Never replay a failed switch.
    static final class Startup {
        private boolean warm;
        boolean serial(boolean clover) { return clover && !warm; }
        void submitted() { warm=true; }
        void lostCover() { warm=false; }
        static boolean current(long release,long generation,Object expected,Object actual) {
            return release==generation && expected==actual;
        }
    }

    // A static thumbnail can detach before the last live write. This
    // grace is for projection only, never a receipt for starting a task.
    static boolean liveTail(long elapsed,long release,long generation,Object controller,Object current) {
        return elapsed>=0 && elapsed<=160 && controller!=null &&
                Startup.current(release,generation,controller,current);
    }

    enum State { WAIT, WATCH_ALIGNMENT, ACCEPT, DROP }
    private final int task,side;
    private final long generation,started;
    private volatile boolean drawn;
    private boolean done,watching,woken;
    private int waits;
    private long costMs=-1;

    // Only charge synchronous setup, never time waiting for a frame.
    void submitted(long at) {
        if (!done && at>=started) costMs=at-started;
    }

    long costMs() { return costMs; }

    int waits() { return waits; }
    boolean woken() { return woken; }

    // A frame is only a wakeup for the existing check, never an acceptance.
    boolean wake(LiftBarrier current) {
        if (current!=this || done || !watching || woken) return false;
        woken=true;
        return true;
    }

    LiftBarrier(int task,int side,long generation,long now) {
        this.task=task;
        this.side=side;
        this.generation=generation;
        started=now;
    }

    @Override public void run() { drawn=true; }

    State poll(int id,int corner,long current,long now,boolean owner,
               BooleanSupplier aligned,BooleanSupplier interactive) {
        if (done || !owner || task<0 || task!=id || side<0 || side>1 || side!=corner ||
                generation!=current || now<started || now-started>550) {
            done=true;
            return State.DROP;
        }
        // Identity and timeout checks stay live on every frame. Delay reading
        // view transforms and Quickstep's busy state until they can matter.
        if (!drawn) { waits++; return State.WAIT; }
        if (!aligned.getAsBoolean()) {
            waits++;
            if (watching) return State.WAIT;
            watching=true;
            return State.WATCH_ALIGNMENT;
        }
        if (!interactive.getAsBoolean()) return State.WAIT;
        done=true;
        return State.ACCEPT;
    }
}
