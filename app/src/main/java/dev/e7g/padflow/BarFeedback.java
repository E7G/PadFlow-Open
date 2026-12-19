package dev.e7g.padflow;

/** Bottom-bar visuals only. Never use smoothed coordinates to move a task,
 * choose a dock edge or decide whether a fling closes it. */
final class BarFeedback {
    private static final int STALE_MS=200;
    private float tailX,tailY;
    private long last;
    private int target=Motion.FREE;
    private boolean mini;

    void begin(long time,float x,float y) {
        clear();
        last=time;
        tailX=x; tailY=y;
    }

    void clear() {
        last=-1;
        target=Motion.FREE;
        mini=false;
    }

    boolean mini() { return mini; }
    boolean full() { return target==CornerDrop.FULL; }

    boolean move(long time,float x,float y,int next) {
        if (time<0 || !Float.isFinite(x) || !Float.isFinite(y)) {
            clear();
            return false;
        }
        if (last<0 || time<last || time-last>STALE_MS) {
            tailX=x; tailY=y;
        }
        last=time;
        tailX+=(x-tailX)*.25f;
        tailY+=(y-tailY)*.25f;
        float dx=x-tailX,dy=y-tailY;
        boolean wasMini=mini,wasFull=full();
        target=next;
        // Delay entering a mini preview, not leaving one. Stay latched
        // during sideways movement while the size threshold still holds.
        mini=next==CornerDrop.SWITCH && (mini || dx*dx+dy*dy<15*15);
        return mini!=wasMini || (full() && !wasFull);
    }

    // Android need not send MOVE at rest. One delayed check, not a
    // continuously running frame callback, covers this idle case.
    long deadline() {
        return target==CornerDrop.SWITCH && !mini ? last+STALE_MS+1 : -1;
    }

    boolean settle(long now) {
        long due=deadline();
        if (due<0 || now<due) return false;
        mini=true;
        return true;
    }
}
