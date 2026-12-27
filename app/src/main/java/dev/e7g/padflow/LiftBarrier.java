package dev.e7g.padflow;

import java.util.function.BooleanSupplier;

/** Per-switch receipt. A late host frame can only mark its own receipt; it has
 * no reference to the launcher, task objects, or a runnable that opens a window. */
final class LiftBarrier implements Runnable {
    // Keep the first clover gesture serial unless the host has committed
    // a frame after settle. A dropped cover disallows this exception.
    static final class Startup {
        private boolean warm,first=true;
        boolean serial(boolean clover) { return clover && !warm; }
        boolean coldCandidate() { return first; }
        // Returning a borrowed layer can invalidate the first grid tile
        // even after a committed pose. Keep the cold handoff serial.
        void stackedLanding() { first=false; }
        void submitted() { warm=true; first=false; }
        void lostCover() { warm=false; first=false; }
        static boolean current(long release,long generation,Object expected,Object actual) {
            return release==generation && expected==actual;
        }
    }

    // A launcher's first grid layout can replace the running card. Keep
    // this token per release, never treat a render callback as permission
    // to open a task. The normal ownership checks must also pass.
    static final class Settled {
        private final int task,width,height;
        private final long generation,settled;
        private long committed=-1;

        Settled(int task,int width,int height,long generation,long settled) {
            this.task=task;
            this.width=width;
            this.height=height;
            this.generation=generation;
            this.settled=settled;
        }

        boolean commit(long now) {
            if (committed>=0 || now<settled || now-settled>48) return false;
            committed=now;
            return true;
        }

        boolean matches(int id,int w,int h,long current,long now) {
            return committed>=0 && now>=committed && now-committed<=16 && now-settled<=48 &&
                    task>=0 && task==id && width>0 && height>0 && width==w && height==h &&
                    generation==current;
        }
    }

    // A static thumbnail can detach before the last live write. This
    // grace is for projection only, never a receipt for starting a task.
    static boolean liveTail(long elapsed,long release,long generation,Object controller,Object current) {
        return elapsed>=0 && elapsed<=160 && controller!=null &&
                Startup.current(release,generation,controller,current);
    }

    // One main-thread rendezvous, not a launch receipt. The result is
    // consumed inside the callback; this ticket never owns image data.
    static final class Transfer {
        static final int WAIT=40;
        private final long generation,start;
        private final int task;
        private boolean done;

        Transfer(int task,long generation,long start) {
            this.task=task; this.generation=generation; this.start=start;
        }

        boolean take(int id,long current,long now) {
            if (done) return false;
            done=true;
            return task>=0 && id==task && generation==current && now>=start && now-start<=150;
        }

        // Match GestureState.getRunningTaskIds for this exact capture.
        // A solitary thumbnail is not evidence of a solitary running task.
        static boolean single(int expected,int[] running,boolean split) {
            return !split && expected>=0 && running!=null && running.length==1 &&
                    running[0]==expected;
        }

        static boolean waiting(boolean requested,boolean completed,boolean split) {
            return requested && !completed && !split;
        }
    }

    // Per static switch. A frame commit alone cannot end the wait:
    // require the same host handler to have observed its first draw.
    static final class Draw implements Runnable {
        private final long start;
        private volatile boolean committed;
        private Object first;
        private boolean done;

        Draw(long start) { this.start=start; }
        @Override public void run() { committed=true; }

        boolean credit(Object handler,int remaining,long now) {
            if (done) return false;
            if (handler!=null && first==null && remaining==2 && now>=start && now-start<=150) {
                first=handler;
                return false;
            }
            done=true;
            return committed && first!=null && first==handler && remaining==1 &&
                    now>=start && now-start<=150;
        }
    }

    // Never extend the original 550 ms visual cover window. A successful
    // finish authorizes one attempt at reusing a released static tile only.
    static long remaining(int expected,int task,long start,long now,boolean busy) {
        if (busy || task<0 || task!=expected || start<=0 || now<start || now-start>240)
            return 0;
        return 550-(now-start);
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
