package dev.e7g.padflow;

import java.util.ArrayList;

/** The actual touch strip, not just its painted line. Shell thread only.
 * Compact drops yield to it. Existing reservations and regular windows
 * have priority when the backing task becomes visible or rotates. */
final class SideRail {
    private int width,height,user,rotation,left,gap;
    private float density;
    int top=-1,bottom;

    void clear() { top=-1; }

    boolean blocks(Motion m,float right) {
        return top>=0 && sameScreen(m) && right>left-gap;
    }

    private boolean sameScreen(Motion m) {
        return m.displayWidth==width && m.displayHeight==height &&
                m.slotRotation==rotation && m.slotUser==user;
    }

    int resolve(ArrayList<Motion> windows,int w,int h,int uid,int r,float density,int keyboard) {
        width=w; height=h; user=uid; rotation=r;
        this.density=density;
        left=w-Math.round(18*density);
        gap=Math.round(6*density);
        return reflow(windows,keyboard);
    }

    int reflow(ArrayList<Motion> windows,int keyboard) {
        int length=Math.round(74*density);
        int margin=Math.round(56*density);
        int lo=margin,hi=Math.min(height-margin,keyboard)-length-gap;
        top=-1;
        if (lo>hi || length<=0 || left<=0) return -1;
        int preferred=Math.min(hi,Math.max(lo,EntryPolicy.edgeY(height,length)));
        int distance=Integer.MAX_VALUE;
        // The nearest free interval either contains the default or starts
        // immediately above or below a blocker. No screen-sized scan.
        for (int i=-1;i<windows.size()*2;i++) {
            int y=preferred;
            if (i>=0) {
                Motion m=windows.get(i/2);
                if (!reaches(m)) continue;
                y=i%2==0 ? start(m)-gap-length : end(m)+gap;
            }
            if (y<lo || y>hi || Math.abs(y-preferred)>=distance) continue;
            boolean clear=true;
            for (int k=0;k<windows.size();k++) {
                Motion m=windows.get(k);
                if (reaches(m) && y+length+gap>start(m) && y<end(m)+gap) {
                    clear=false; break;
                }
            }
            if (!clear) continue;
            top=y;
            distance=Math.abs(y-preferred);
            if (distance==0) break;
        }
        bottom=top+length;
        return top;
    }

    private boolean reaches(Motion m) {
        if (!sameScreen(m)) return false;
        if (m.mode==Motion.Mode.NORMAL) return m.finalX()+m.finalWidth()>left-gap;
        return m.slotRightEdge && (m.projectionPending ? m.x : m.projectedX)+
                (m.mode==Motion.Mode.TAB ? m.h : m.w)*scale(m)>left-gap;
    }

    // IME callbacks can run one display cycle ahead of the compact leash.
    // Consider each pane at its old position until it joins the transaction.
    private static float scale(Motion m) { return m.projectionPending ? m.scale : m.projectedScale; }
    private static float y(Motion m) { return m.projectionPending ? m.y : m.projectedY; }

    private static int start(Motion m) {
        return (int)Math.floor(m.mode==Motion.Mode.NORMAL ? m.finalY() : y(m));
    }

    private static int end(Motion m) {
        return (int)Math.ceil(m.mode==Motion.Mode.NORMAL ? m.finalY()+m.finalHeight() :
                y(m)+m.h*scale(m));
    }
}
