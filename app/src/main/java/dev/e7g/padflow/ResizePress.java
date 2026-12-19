package dev.e7g.padflow;

/**
 * A real contact that began in the short WCT -> bounds callback gap.
 * Never retain a MotionEvent or synthesize an action for a finished drag.
 */
final class ResizePress {
    final Motion.Grip grip;
    final float x,y;
    final long down;
    final boolean mouse;
    boolean moved;

    private ResizePress(Motion.Grip grip,float x,float y,long down,boolean mouse) {
        this.grip=grip;
        this.x=x;
        this.y=y;
        this.down=down;
        this.mouse=mouse;
    }

    static ResizePress start(Motion.Grip grip,boolean header,float x,float y,long down,boolean mouse) {
        if (header ? grip!=Motion.Grip.MOVE : grip!=Motion.Grip.LEFT && grip!=Motion.Grip.RIGHT)
            return null;
        if (!Float.isFinite(x) || !Float.isFinite(y)) return null;
        return new ResizePress(grip,x,y,down,mouse);
    }

    boolean track(boolean header,long time,float px,float py,int slop) {
        if (header!=(grip==Motion.Grip.MOVE) || time!=down ||
                !Float.isFinite(px) || !Float.isFinite(py)) return false;
        float dx=px-x,dy=py-y;
        moved|=dx*dx+dy*dy>slop*slop;
        return true;
    }

    boolean tap() { return grip==Motion.Grip.MOVE && !moved; }
}
