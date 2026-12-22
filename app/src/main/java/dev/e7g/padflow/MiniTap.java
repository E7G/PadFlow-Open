package dev.e7g.padflow;

/** Per-task single taps, display-wide ordering for doubles. All times are input uptime. */
final class MiniTap {
    static final int WINDOW_MS=200;
    // One real finger contact on the arriving child. Never retain an
    // event or commit an action while Shell may still abort the OPEN.
    static final class Arrival {
        long down=-1,last=-1;
        float x,y,currentX,currentY;
        private long up=-1;
        private int pointer;
        private boolean moved;

        boolean active() { return down>=0; }
        boolean complete() { return up>=0; }
        boolean dragging() { return active() && moved && !complete(); }
        void clear() { down=last=up=-1; moved=false; }

        boolean start(int side,Motion m,long time,int id,float px,float py) {
            clear();
            if ((side!=0 && side!=1) || time<0 || id<0) return false;
            float scale=LiftDock.scale(m.displayWidth,m.displayHeight,m.density,m.w,m.h);
            float width=m.w*scale,height=m.h*scale;
            float left=LiftDock.left(side,m.displayWidth,m.density,width);
            float top=LiftDock.top(m.displayHeight,m.density);
            if (!(px>=left && px<left+width && py>=top && py<top+height)) return false;
            pointer=id; last=down=time; currentX=x=px; currentY=y=py;
            return true;
        }

        void track(long gesture,long now,int id,float px,float py,int slop,boolean end) {
            float dx=px-x,dy=py-y;
            if (!active() || complete() || gesture!=down || now<last || now-down>400 ||
                    id!=pointer || !Float.isFinite(px) || !Float.isFinite(py)) { clear(); return; }
            last=now; currentX=px; currentY=py;
            moved|=dx*dx+dy*dy>slop*slop;
            if (end && moved) clear();
            else if (end) { up=now; x=px; y=py; }
        }

        Motion.Grip resumeGrip(Motion m,long now) {
            if (!dragging() || now<last || now-down>400 || m.mode!=Motion.Mode.MINI ||
                    m.visualMode()!=Motion.Mode.MINI || m.animating() || m.departing()) return null;
            // The allocator may have relocated the task. Only take over a
            // finger that started on this actual mini, using its original grip.
            float u=(x-m.x)/(m.w*m.scale),v=(y-m.y)/(m.h*m.scale);
            return u>=0 && u<1 && v>=0 && v<1 ? m.compactGrip(u,v) : null;
        }

        boolean transfer(MiniTap taps,long now) {
            if (!complete() || now<up || now-down>400) { clear(); return false; }
            taps.interrupt();
            taps.down(down,down,x,y);
            taps.up(up,x,y);
            clear();
            return taps.pending();
        }
    }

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
