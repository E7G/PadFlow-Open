package dev.e7g.padflow;

/** Per-task single taps, display-wide ordering for doubles. All times are input uptime. */
final class MiniTap {
    static final int WINDOW_MS=200;
    // Only the first three moving transactions of a cold restore.
    // A compositor callback can outlive the task: it owns one bit only.
    static final class Launch {
        static final class Receipt {
            private volatile boolean done;
            void commit() { done=true; }
        }
        private Receipt older,newer;
        private long olderAt,newerAt;
        private int count;
        Receipt sent(long now) {
            if (count>=3) return null;
            count++;
            older=newer;
            olderAt=newerAt;
            newerAt=now;
            return newer=new Receipt();
        }
        int queued() {
            return newer==null || newer.done ? 0 : older==null || older.done ? 1 : 2;
        }
        boolean pressure(long now) {
            // Absence of an acknowledgement is a hint, not proof of a
            // dropped frame. Never wait or replay a transaction.
            return older!=null && now>=newerAt && now-olderAt>=24_000_000L && queued()==2;
        }
    }
    // Leave at least three clover display periods to attach and draw a
    // disabled child. Never delay the single-tap deadline for this work.
    static boolean canStageFooter(long now,long deadline) {
        return now>=0 && deadline>=WINDOW_MS && now>=deadline-WINDOW_MS &&
                now<=deadline-50;
    }
    static boolean mayUseFooter(long now,long deadline) {
        return deadline>=WINDOW_MS && now>=deadline && now-deadline<50;
    }
    // Visual acknowledgement only. Never advance the gesture clock or
    // depend on a matching UP (a different host can finish this gesture).
    static final class Press {
        private long start=-1;
        boolean begin(long down,long now) {
            start=down;
            if (visible(now)) return true;
            clear();
            return false;
        }
        boolean visible(long now) {
            return start>=0 && now>=start && now-start<WINDOW_MS;
        }
        long deadline() { return start<0 ? -1 : start+WINDOW_MS; }
        // Only an accepted UP can bridge the feedback between hosts. It
        // never arms a second press or extends the original DOWN deadline.
        boolean retain(long down,long now,boolean accepted) {
            if (accepted && down==start && visible(now)) return true;
            clear();
            return false;
        }
        boolean clear() {
            boolean changed=start>=0;
            start=-1;
            return changed;
        }
    }

    // Track real contacts on the arriving child. Never retain an
    // event or commit an action while Shell may still abort the OPEN.
    static final class Arrival {
        long down=-1,last=-1;
        float x,y,currentX,currentY;
        private long up=-1;
        enum Result { NONE, SINGLE, FULL }
        private final MiniTap taps;
        private int pointer,corner;
        Arrival(MiniTap taps) { this.taps=taps; }
        private boolean moved;

        boolean active() { return down>=0; }
        boolean complete() { return up>=0; }
        boolean dragging() { return active() && moved && !complete(); }
        private void detach() { down=last=up=-1; moved=false; }
        void clear() {
            if (active()) taps.clear();
            detach();
        }

        boolean start(int side,Motion m,long time,int id,float px,float py) {
            if ((side!=0 && side!=1) || time<0 || id<0) { clear(); return false; }
            float scale=LiftDock.scale(m.displayWidth,m.displayHeight,m.density,m.w,m.h);
            float width=m.w*scale,height=m.h*scale;
            float left=LiftDock.left(side,m.displayWidth,m.density,width);
            float top=LiftDock.top(m.displayHeight,m.density);
            if (!(px>=left && px<left+width && py>=top && py<top+height)) {
                clear();
                return false;
            }
            // Keep the first UP private until a second DOWN or the landing.
            // The shared recognizer owns ordering, distance and the input clock.
            if (complete() && side==corner) taps.up(up,currentX,currentY);
            else taps.clear();
            detach();
            taps.down(time,time,px,py);
            corner=side;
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
            else if (end) up=now;
        }

        Motion.Grip resumeGrip(Motion m,long now) {
            if (!dragging() || now<last || now-down>400 || m.mode!=Motion.Mode.MINI ||
                    m.visualMode()!=Motion.Mode.MINI || m.animating() || m.departing()) return null;
            // The allocator may have relocated the task. Only take over a
            // finger that started on this actual mini, using its original grip.
            float u=(x-m.x)/(m.w*m.scale),v=(y-m.y)/(m.h*m.scale);
            return u>=0 && u<1 && v>=0 && v<1 ? m.compactGrip(u,v) : null;
        }

        Result transfer(Motion m,long now) {
            if (!complete() || now<up || now-down>400 || m.mode!=Motion.Mode.MINI ||
                    !(x>=m.x && x<m.x+m.w*m.scale && y>=m.y && y<m.y+m.h*m.scale)) {
                clear();
                return Result.NONE;
            }
            boolean full=taps.up(up,currentX,currentY);
            detach();
            return full ? Result.FULL : taps.pending() ? Result.SINGLE : Result.NONE;
        }
    }

    static final class Group {
        private MiniTap current;
        private long serial;
        void interrupt() {
            serial++;
            if (current!=null && !current.pending()) current.clear();
            current=null;
        }
    }
    private final Group group;
    private final int slop;
    private float x,y;
    private long down=-1,gesture=-1,up=-1;
    private boolean second;

    private final long opened;
    MiniTap(Group group,int slop) {
        this.group=group;
        this.slop=slop;
        opened=group.serial;
    }

    // Only a completed central tap crosses the launcher/Shell boundary.
    // No coordinates or events leave the owner. Reserve the whole possible
    // first radius plus two pixels of rounding from Android's distance limit.
    private static final int CENTER=64;
    static boolean centered(float dx,float dy) { return dx*dx+dy*dy<=CENTER*CENTER; }

    boolean joinCover(CornerTicket.Press first,float dx,float dy) {
        int range=slop-CENTER-2;
        if (group.current!=this || group.serial!=opened+1 || pending() || second ||
                first.down()<0 || first.centerUp()<first.down() || first.centerUp()>down ||
                gesture<=first.down() || down-first.down()>=WINDOW_MS ||
                range<0 || !(dx*dx+dy*dy<=range*range)) return false;
        // Only arm the native recognizer. It still needs an undragged UP.
        second=true;
        return true;
    }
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
    boolean latest() { return pending() && group.current==this; }
    long deadline() { return pending() ? down+WINDOW_MS : -1; }
    void interrupt() { group.interrupt(); clear(); }
}
