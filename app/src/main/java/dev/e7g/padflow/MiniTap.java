package dev.e7g.padflow;

/** Per-task single taps, display-wide ordering for doubles. All times are input uptime. */
final class MiniTap {
    static final int WINDOW_MS=200;
    static final class Group {
        private MiniTap current;
        void interrupt() {
            if (current!=null && !current.pending()) current.clear();
            current=null;
        }
    }
    private final Group group;
    private final int slop;
    private float x,y;
    private long down=-1,gesture=-1,up=-1;
    private boolean second;

    MiniTap(Group group,int slop) { this.group=group; this.slop=slop; }
    void clear() {
        if (group.current==this) group.current=null;
        down=gesture=up=-1;
        second=false;
    }
    void down(long time,long gestureId,float px,float py) {
        float dx=px-x, dy=py-y;
        boolean pair=group.current==this && pending() && time>=up && time-down<WINDOW_MS && gestureId!=gesture &&
                dx*dx+dy*dy<=slop*slop;
        group.interrupt();
        up=-1;
        group.current=this;
        down=time;
        gesture=gestureId;
        second=pair;
    }
    boolean up(long time,float px,float py) {
        if (group.current!=this || up>=0) return false;
        if (time<down) { clear(); return false; }
        if (second) { clear(); return true; }
        up=time;
        x=px; y=py;
        return false;
    }
    boolean pending() { return up>=0; }
    long deadline() { return pending() ? down+WINDOW_MS : -1; }
    void interrupt() { group.interrupt(); clear(); }
}
