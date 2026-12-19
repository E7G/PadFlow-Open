package dev.e7g.padflow;

/** One sidebar opening, one selection, one original fullscreen task. Shell thread only. */
final class SidePair {
    static final String REPLY="dev.e7g.padflow.split.reply";
    static final String AXIS="dev.e7g.padflow.split.horizontal";
    static final int FIRST=1, LAST=2;
    static final long LIFETIME=90_000, RETURN=1200;
    enum Step { WAIT, LAUNCH, ABORT }

    private final int uid,rotation;
    private final SplitTarget original;
    private final long opened;
    private long chosen=-1;
    private int position=-1;
    private boolean done;

    SidePair(int uid,int rotation,SplitTarget original,long now) {
        this.uid=uid;
        this.rotation=rotation;
        this.original=original;
        opened=now;
    }

    boolean select(int sender,int creator,int choice,long now) {
        if (done || chosen>=0 || original==null || uid<0 || uid!=sender || uid!=creator ||
                opened<0 || now<opened || now-opened>LIFETIME ||
                (choice!=FIRST && choice!=LAST)) return false;
        position=choice==FIRST ? 0 : 1;
        chosen=now;
        return true;
    }

    Step advance(long now,int orientation,boolean waitingForPicker,SplitTarget foreground) {
        if (done || chosen<0) return Step.ABORT;
        if (now>=chosen && now-chosen<=RETURN && rotation==orientation) {
            if (waitingForPicker && foreground==null) return Step.WAIT;
            if (!waitingForPicker && original.matches(foreground)) {
                done=true;
                return Step.LAUNCH;
            }
        }
        done=true;
        return Step.ABORT;
    }

    int position() { return position; }
}
