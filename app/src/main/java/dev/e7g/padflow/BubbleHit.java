package dev.e7g.padflow;

/** Only the visible slice of a settled pin, in logical display coordinates. */
final class BubbleHit {
    int l,t,r,b;
    boolean empty() { return r<=l || b<=t; }
    boolean clear() {
        if (empty()) return false;
        l=t=r=b=0;
        return true;
    }
    boolean update(Motion m,boolean ready) {
        if (!ready || m.mode!=Motion.Mode.TAB || m.animating() || m.tabOpacity()!=1 ||
                !(m.scale>0) || !Float.isFinite(m.x+m.y+m.scale)) return clear();
        float side=m.h*m.scale;
        if (side>m.bubble.size+.02f || Math.abs(m.w*m.scaleX()-side)>.02f ||
                Math.abs(m.x-m.bubble.x(m.left,m.right,m.dockedRight(),side))>.02f) return clear();
        int left=(int)Math.ceil(Math.max(0,Math.max(m.x,m.left)));
        int top=(int)Math.ceil(Math.max(0,Math.max(m.y,m.top)));
        int right=(int)Math.floor(Math.min(m.displayWidth,Math.min(m.x+side,m.right)));
        int bottom=(int)Math.floor(Math.min(m.displayHeight,Math.min(m.y+side,m.bottom)));
        if (right<=left || bottom<=top || right-left>m.bubble.shown || bottom-top>m.bubble.size)
            return clear();
        if (left==l && top==t && right==r && bottom==b) return false;
        l=left; t=top; r=right; b=bottom;
        return true;
    }
}
