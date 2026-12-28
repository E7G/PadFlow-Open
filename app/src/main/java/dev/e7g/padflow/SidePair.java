package dev.e7g.padflow;

/** One sidebar opening, one selection, one original fullscreen task. Shell thread only. */
final class SidePair {
    static final String REPLY="dev.e7g.padflow.split.reply";
    static final String AXIS="dev.e7g.padflow.split.horizontal";
    static final int FIRST=1, LAST=2, CURRENT=4;
    static final long LIFETIME=90_000, RETURN=1200;
    static final String SINCE="dev.e7g.padflow.rail.since";
    static final String ENTRY="dev.e7g.padflow.rail.entry";
    static final int CHECK=5, CONFIRM=6, CHECK_MS=240;
    private long verified=-1;
    private int picker=-1;

    // A component is a constraint on the existing session, never a task
    // selector. An alias or another activity in the same app is not a match.
    static boolean sameEntry(Object selected,Object top,Object base) {
        return selected!=null && selected.equals(top) && selected.equals(base);
    }

    static boolean rowClick(Object offered,Object selected,Object bound,boolean drop) {
        return !drop && offered!=null && offered.equals(selected) && offered.equals(bound);
    }

    static boolean needsCheck(long since,long now) {
        return since<0 || now<since || now-since>=LIFETIME-1000;
    }

    // An expired offer remains expired. Only an actual click while the
    // original picker is still on top may get a separate one-shot receipt.
    boolean verify(int sender,int closing,int orientation,long sent,long now,boolean above) {
        if (done || chosen>=0 || original!=null || uid<0 || sender!=uid || closing<0 ||
                orientation!=rotation || !above || opened<0 || sent<opened ||
                !needsCheck(opened,sent) || sent<=verified || now<sent || now-sent>CHECK_MS) return false;
        verified=sent;
        picker=closing;
        return true;
    }

    boolean confirm(int sender,int closing,long sent,long now) {
        if (done || chosen>=0 || verified<0 || verified!=sent || sender!=uid ||
                closing!=picker || now<sent || now-sent>CHECK_MS) return false;
        chosen=now;
        return true;
    }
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

    // Separate capability: the picker cannot name a task to convert.
    boolean chooseCurrent(int sender,long now) {
        if (original!=null || done || chosen>=0 || uid<0 || sender!=uid ||
                opened<0 || now<opened || now-opened>LIFETIME) return false;
        chosen=now;
        return true;
    }

    Step returnToCurrent(long now,int orientation,boolean waiting,boolean same) {
        if (original!=null || chosen<0 || done) return Step.ABORT;
        if (now>=chosen && now-chosen<=RETURN && rotation==orientation) {
            if (waiting && !same) return Step.WAIT;
            if (!waiting && same) { done=true; return Step.LAUNCH; }
        }
        done=true;
        return Step.ABORT;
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
        if (original==null || done || chosen<0) return Step.ABORT;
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
