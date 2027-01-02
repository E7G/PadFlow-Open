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
    float dx,dy;
    private boolean released;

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
        if (released || header!=(grip==Motion.Grip.MOVE) || time!=down ||
                !Float.isFinite(px) || !Float.isFinite(py)) return false;
        if (!Float.isFinite(px-x) || !Float.isFinite(py-y)) return false;
        dx=px-x;
        dy=py-y;
        moved|=dx*dx+dy*dy>slop*slop;
        return true;
    }

    boolean translating() { return moved && grip==Motion.Grip.MOVE && !mouse; }

    // Only a real UP wholly inside the work area can finish a translation
    // before layout. No tap, fling, docking or split is synthesized later.
    boolean releaseInside(float left,float top,float right,float bottom) {
        if (!translating() || released || !(dx>=left && dx<=right && dy>=top && dy<=bottom))
            return false;
        released=true;
        return true;
    }

    boolean released() { return released; }

    boolean tap() { return grip==Motion.Grip.MOVE && !moved; }
}
