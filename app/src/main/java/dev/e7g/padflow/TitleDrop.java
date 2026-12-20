package dev.e7g.padflow;

/** Dragging an ordinary task by its dots. Display px, never local View coordinates.
 * Corner and pin gestures are resolved separately and take priority. */
final class TitleDrop {
    static final int LEFT=12, RIGHT=13, TOP=14, BOTTOM=15;
    private static final int NONE=Motion.FREE, FULL=CornerDrop.FULL;
    private final ReleaseVelocity speed=new ReleaseVelocity();
    private int width,height,selected=NONE;
    private int initialWide=NONE,initialStack=NONE;
    private float density,originX,originY;
    private boolean queried,vertical,waiting;
    private SplitTarget split;

    static boolean side(int zone) { return zone>=LEFT && zone<=BOTTOM; }
    static boolean first(int zone) { return zone==LEFT || zone==TOP; }
    static boolean target(int zone) { return side(zone) || zone==FULL; }
    static String label(int zone) {
        return switch (zone) {
            case LEFT -> "左分屏";
            case RIGHT -> "右分屏";
            case TOP -> "上分屏";
            case BOTTOM -> "下分屏";
            default -> "松手全屏";
        };
    }

    void begin(float w,float h,float d,long time,float x,float y) {
        clear();
        width=Math.round(w); height=Math.round(h); density=d;
        originX=x; originY=y;
        initialWide=area(x,y,false,NONE);
        initialStack=area(x,y,true,NONE);
        speed.sample(time,x,y);
    }

    // A real finger DOWN can request focus before Shell reports it. Keep
    // the original hot areas and speed history; never replay an input event.
    void waitForFocus() {
        selected=NONE;
        split=null;
        queried=vertical=false;
        waiting=true;
    }

    boolean waiting() { return waiting; }

    boolean resumeMove(boolean focused,boolean eligible,long time,float x,float y) {
        if (!waiting) return false;
        if (!eligible) {
            clear();
            return false;
        }
        if (focused) {
            waiting=false;
            return true;
        }
        speed.sample(time,Math.round(x),Math.round(y));
        return false;
    }

    void clear() {
        speed.clear();
        selected=initialWide=initialStack=NONE;
        split=null;
        queried=vertical=waiting=false;
        width=height=0;
    }

    // Check both possible split axes before asking Shell for a route. The
    // route is queried at most once on MOVE, then revalidated on a real drop.
    boolean needsRoute(float x,float y) {
        return !waiting && !queried && (area(x,y,false,NONE)!=NONE || area(x,y,true,NONE)!=NONE);
    }

    void route(SplitTarget next) {
        if (queried || waiting) return;
        queried=true;
        split=next;
        vertical=next!=null && next.axis==SplitTarget.Axis.VERTICAL;
    }

    SplitTarget destination() { return split; }

    int area(float x,float y,boolean stacked,int held) {
        if (!(x>=0 && x<width && y>=0 && y<height && density>0)) return NONE;
        int span=Math.round(.24f*width),left=(width-span)/2;
        int cap=Math.min(Math.round(height*(target(held) ? .094f : .04f)),
                Math.round(density*(target(held) ? 80 : 32)));
        if (y<cap && x>=left && x<left+span) return FULL;
        if (stacked) {
            if (y<(int)(height*(held==TOP ? .16f : .10f))) return TOP;
            if (y>=height-(int)(height*.22f)) return BOTTOM;
            return NONE;
        }
        int edge=Math.round(width*(side(held) ? .14f : .044f));
        if (y<cap) return x<width*.5f ? LEFT : RIGHT;
        if (x<edge) return LEFT;
        if (x>=width-edge) return RIGHT;
        return NONE;
    }

    int update(float x,float y,long time,int reserved,boolean release) {
        if (waiting || width==0) return reserved;
        boolean fast=!release && speed.fastDrag(time,Math.round(x),Math.round(y),1000);
        // A title can already lie in a split strip at DOWN. Sliding along it
        // isn't an entry. Remember exits even before Shell supplies the axis.
        if (initialWide!=NONE && initialWide!=area(x,y,false,NONE)) initialWide=NONE;
        if (initialStack!=NONE && initialStack!=area(x,y,true,NONE)) initialStack=NONE;
        int next=area(x,y,vertical,selected);
        if (next==(vertical ? initialStack : initialWide)) next=NONE;
        float dx=x-originX,dy=y-originY,min=32*density;
        if (reserved!=NONE || dx*dx+dy*dy<min*min || (side(next) && split==null) ||
                (next!=selected && (release || fast))) next=NONE;
        selected=next;
        return next==NONE ? reserved : next;
    }
}
