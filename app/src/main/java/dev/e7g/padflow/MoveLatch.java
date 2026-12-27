package dev.e7g.padflow;

/** A one-use ticket for one preferred timeline. No FrameData escapes its callback. */
final class MoveLatch {
    // A real grab of a mini already translating during another OPEN.
    // Keep no coordinates, timer or frame ticket. A burst may update the
    // model many times; only a fresh sample may bypass the next pulse.
    static final class Grab {
        private long down=-1,last=-1;

        void begin(long event,float hz) {
            down=event>=0 && hz>=59 && hz<=61 ? event : -1;
            last=-1;
        }

        boolean active(long now) {
            if (down<0) return false;
            if (now<down || now-down>=EdgeSlots.Advance.HOLD*1_000_000L) {
                clear();
                return false;
            }
            return true;
        }

        boolean take(long now,long event) {
            if (!active(now) || event<down || event>now || now-event>16_000_000L ||
                    (last>=0 && (event<=last || now-last<8_000_000L))) return false;
            last=now;
            return true;
        }

        void clear() { down=last=-1; }
    }

    static final long WAIT_NS=10_000_000L;
    static final long MAX_WAIT_NS=12_000_000L;
    private static final long RESERVE_NS=5_000_000L;
    private static final long MIN_WAIT_NS=4_000_000L;
    private long id=-1,deadline,sampleTime,frameTime;
    private boolean updated,expired,lift;

    void input() { updated=true; }
    boolean armed() { return id>=0; }
    long sampleTime() { return sampleTime; }
    long frameTime() { return armed() ? frameTime : -1; }

    // Only for the clover 60Hz path with ample time before the deadline.
    // Leave room for dispatch and never try to use the previous timeline.
    long plan(long token,long frame,long now,long limit,long presentation,long wait) {
        id=-1;
        lift=false;
        if (token<0 || frame<0 || now<frame || now-frame>7_000_000L ||
                limit<=now || presentation<=limit || presentation-now<28_000_000L ||
                presentation-now>60_000_000L || wait<MIN_WAIT_NS) return 0;
        long until=Math.min(limit-now-RESERVE_NS,Math.min(MAX_WAIT_NS,wait)-(now-frame));
        if (until<MIN_WAIT_NS) return 0;
        id=token;
        frameTime=frame;
        deadline=limit;
        // Aim just behind the freshest unbuffered 120 Hz input, not the
        // (variable) wall time at which the handler happens to run.
        sampleTime=frame+Math.min(MAX_WAIT_NS,wait)-9_000_000L;
        return until/1_000_000L;
    }

    // No translation is due. Reuse only the first 8 ms of this timeline
    // to combine the pending scale with the latest real position. The scale
    // still has to advance when the finger has come to a complete stop.
    long planLift(long token,long frame,long now,long limit,long presentation) {
        long delay=plan(token,frame,now,limit,presentation,8_000_000L);
        if (delay>0) {
            updated=lift=true;
            sampleTime=0; // do not interpolate back across an immediate submission
        }
        return delay;
    }
    boolean lifting() { return armed() && lift; }
    boolean canJoin(long now) {
        return lifting() && now>=frameTime && deadline-now>=RESERVE_NS;
    }

    long take(long now) {
        long token=id;
        id=-1;
        if (!updated || token<0) return -1;
        expired=now>=deadline;
        if (expired) return -1;
        updated=false;
        return token;
    }

    boolean dirty() { return updated; }

    // If the previous sample never got to submit, paint the current
    // position on this pulse, rather than waiting a second time.
    boolean needsCatchUp() { return updated && (armed() || expired); }

    // UP can arrive between the vsync callback and its delayed dispatch.
    // Use that one frame for the real release point, never a stale sample.
    long takeRelease(long now) {
        if (!armed() || now<0 || deadline-now<2_000_000L) {
            reset();
            return -1;
        }
        input();
        return take(now);
    }

    void reset() {
        id=-1;
        updated=expired=lift=false;
    }
}
