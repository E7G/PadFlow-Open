package dev.e7g.padflow;

import java.util.function.BooleanSupplier;

/** Per-switch receipt. A late host frame can only mark its own receipt; it has
 * no reference to the launcher, task objects, or a runnable that opens a window. */
final class LiftBarrier implements Runnable {
    // A frame commit alone cannot prove a cold card will keep its binding.
    // Wait for the normal ready-chip path on first use and after cover loss.
    static final class Startup {
        private boolean warm;
        boolean serial(boolean clover) { return clover && !warm; }
        boolean canPrepare(boolean clover,boolean ready,boolean attempted) {
            return !ready && !attempted && !serial(clover);
        }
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

    // Valid only across one host dispatch. Neither this receipt nor a
    // queued check keeps the launcher's thumbnail alive.
    static final class Dispatch {
        private final int task;
        private final long generation,at;
        private final Object controller,card;
        private final java.lang.ref.WeakReference<Object> entry;

        Dispatch(int id,long generation,long now,Object controller,Object card,Object value) {
            task=id; this.generation=generation; at=now;
            this.controller=controller; this.card=card;
            entry=new java.lang.ref.WeakReference<>(value);
        }

        Object take(int id,long current,long now,Object owner,Object bound,
                    boolean ended,boolean captured) {
            Object value=entry.get();
            entry.clear();
            return task>=0 && task==id && generation==current && now>=at &&
                    now-at<=Transfer.WAIT && controller!=null && controller==owner &&
                    card!=null && card==bound && ended && captured ? value : null;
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

    // One correction per boundary: screenshot, prepared input and covered
    // submission. A later phase cannot borrow an unused earlier correction.
    static final class SerialLayout {
        private final int task;
        private final long start,generation;
        private boolean spent,prepared;
        private DockLaunch submitted;

        SerialLayout(int task,long start,long generation) {
            this.task=task; this.start=start; this.generation=generation;
        }

        void submit(DockLaunch launch) {
            if (submitted==null && launch!=null && launch.task==task) {
                submitted=launch;
                spent=false;
            }
        }

        DockLaunch submitted() { return submitted; }

        boolean takePrepared(int id,long current,long now,boolean busy) {
            if (prepared || submitted!=null) return false;
            prepared=true;
            spent=true;
            return current==generation && remaining(task,id,start,now,busy)>0;
        }

        boolean take(int id,long current,long now,boolean busy,boolean pending) {
            if (spent) return false;
            spent=true;
            return current==generation && remaining(task,id,start,now,busy)>0 &&
                    (submitted==null || pending);
        }
    }

    // A cold rebind can retire the aligned thumbnail before open().
    // Never borrow a new gesture's root, controller or timeout.
    static boolean serialGap(long start,long now,long generation,long current,
                             Object controller,Object owner,int expected,int task) {
        return controller!=null && Startup.current(generation,current,controller,owner) &&
                remaining(expected,task,start,now,false)>0;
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
