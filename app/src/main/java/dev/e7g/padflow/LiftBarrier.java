package dev.e7g.padflow;

/** Per-switch receipt. A late host frame can only mark its own receipt; it has
 * no reference to the launcher, task objects, or a runnable that opens a window. */
final class LiftBarrier implements Runnable {
    enum State { WAIT, ACCEPT, DROP }
    private final int task,side;
    private final long generation,started;
    private volatile boolean drawn;
    private boolean done;

    LiftBarrier(int task,int side,long generation,long now) {
        this.task=task;
        this.side=side;
        this.generation=generation;
        started=now;
    }

    @Override public void run() { drawn=true; }

    State poll(int id,int corner,long current,long now,boolean owner,boolean interactive) {
        if (done || !owner || task<0 || task!=id || side<0 || side>1 || side!=corner ||
                generation!=current || now<started || now-started>550) {
            done=true;
            return State.DROP;
        }
        if (!drawn || !interactive) return State.WAIT;
        done=true;
        return State.ACCEPT;
    }
}
