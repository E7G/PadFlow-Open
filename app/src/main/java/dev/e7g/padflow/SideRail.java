package dev.e7g.padflow;

import java.util.ArrayList;

/** The actual touch strip, not just its painted line. Shell thread only.
 * Compact drops yield to it. Existing reservations and regular windows
 * have priority when the backing task becomes visible or rotates. */
final class SideRail {
    private int width,height,user,rotation,strip,gap;
    private float density;
    int top=-1,bottom;

    // A parked host owns no screen space. Only a validated backing
    // session may call resolve() to make its strip usable again.
    private boolean parked;
    boolean parked() { return parked; }
    void park() { top=-1; parked=true; }
    void clear() { top=-1; parked=false; }

    // The compound drawable is placed at logical START by TextView,
    // independent of text gravity. Match the centred controls to one pixel.
    static int columnStart(int width,int icon) {
        return icon>0 && width>icon ? (width-icon)/2 : 0;
    }

    // Same 48-unit tile in the list, the drag preview and the uploaded texture.
    static float iconUnit(int width,int height) {
        return Math.max(0,Math.min(width,height))/48f;
    }

    // 32 cache entries, at most 36 KiB of additional ARGB pixels each.
    // Never stretch a prepared tile across a density or bounds change.
    static boolean tileFits(int edge,int width,int height) {
        return edge>0 && edge<=96 && width==edge && height==edge;
    }

    // One bounded dialog buffer for both panel widths. Retain the original
    // window sizing on small displays, large densities and low-RAM devices.
    record Host(int width,int height,int inset) {
        static Host fit(int screenW,int screenH,int browser,int height,int inset) {
            long w=browser+2L*inset,h=height+2L*inset;
            if (inset<=0 || browser<=0 || height<=0 || w>screenW || h>screenH ||
                    w*h>600_000) return null;
            return new Host((int)w,(int)h,inset);
        }

        // Only a DOWN in the transparent margin can dismiss the dialog.
        // A drag from an app row still belongs to the original child.
        static boolean outside(boolean down,float x,float y,int left,int top,int right,int bottom) {
            return down && left<right && top<bottom && Float.isFinite(x+y) &&
                    (x<left || x>=right || y<top || y>=bottom);
        }

        enum Press { DELIVER, SETTLE, DISMISS }

        // The page is laid out at its destination before the background
        // catches up. Its retreating part is not a list or a transparent
        // margin: a new DOWN there completes the fold and nothing else.
        static Press press(boolean outsidePage,boolean pending,boolean moving,float x,float y,
                           int l,int t,int r,int b,int radius,int safe) {
            if (!outsidePage) {
                return pending || moving && outside(true,x,y,l+safe,t+safe,r-safe,b-safe)
                        ? Press.SETTLE : Press.DELIVER;
            }
            if (!moving || l>=r || t>=b || outside(true,x,y,l,t,r,b)) return Press.DISMISS;
            float corner=Math.max(0,Math.min(radius,Math.min(r-l,b-t)*.5f));
            float dx=Math.max(0,Math.max(l+corner-x,x-(r-corner)));
            float dy=Math.max(0,Math.max(t+corner-y,y-(b-corner)));
            return dx*dx+dy*dy<=corner*corner ? Press.SETTLE : Press.DISMISS;
        }
    }

    // The inner edge moves; the physical screen edge stays put even in RTL.
    // One layout at the final width. Do not interpolate list row bounds.
    static final class Reveal {
        // Keep the last drawn extent, not the old target, across a reversal.
        private int fromW,fromH,toW,toH,ms;
        private long epoch;
        private float progress;

        void start(int w,int h,int targetW,int targetH,int duration,long frame,long age) {
            fromW=w;
            fromH=h;
            toW=targetW;
            toH=targetH;
            ms=duration;
            epoch=frame-credit(duration,age);
            progress=0;
            advance(frame);
        }

        void advance(long frame) {
            progress=ms<=0 ? 1 : Math.max(progress,Math.min(1,(frame-epoch)/(float)ms));
        }

        int width() { return span(fromW,toW,progress); }
        int height() { return span(fromH,toH,progress); }
        boolean running() { return ms>0 && progress<1 && (width()!=toW || height()!=toH); }
        boolean targets(int w,int h) { return w==toW && h==toH; }
        void stop() { ms=0; }

        static int span(int from,int to,float fraction) {
            if (!Float.isFinite(fraction) || fraction>=1) return to;
            if (fraction<=0) return from;
            float rest=1-fraction;
            return to+Math.round((from-to)*rest*rest*rest);
        }

        static int left(boolean fromLeft,int screen,int margin,int width) {
            return fromLeft ? margin : screen-margin-width;
        }

        // Largest axis-aligned rectangle with equal integer margins
        // inside the curve. Less than the strip's 8 dp horizontal padding.
        static int inset(int radius) {
            return (int)Math.ceil(Math.max(0,radius)*(1-Math.sqrt(.5)));
        }

        static int credit(int duration,long age) {
            if (age<=0 || duration<=0) return 0;
            return (int)Math.min(age,Math.min(12,duration/10));
        }

        static int duration(boolean fold,long since,boolean enabled,float scale) {
            if (!enabled || scale!=1 || since<0) return 0;
            if (since<250) return 72;
            return fold ? 104 : 136;
        }
    }

    // Three single-use passes after the compact panel has drawn. An
    // interrupted panel never restarts this work, even when folded again.
    static final class Prep {
        private long first=-1;
        private int step;
        void stop() { step=3; }
        boolean pending() { return step<3; }
        int take(long now,boolean ready) {
            if (first<0) first=now;
            if (!ready || now<0 || now<first || now-first>180) stop();
            return pending() ? step++ : -1;
        }

        static int width(int host,int margin,int padding,int start,int end) {
            if (host<=0 || margin<0 || padding<0 || start<0 || end<0) return 0;
            long w=host-2L*margin-2L*padding-start-end;
            return (int)Math.max(0,w);
        }
    }

    // Header only. No interception on app rows, search or action buttons.
    static final class Sweep {
        private float x,y;
        private int pointer=-1;
        private long start;

        void begin(int id,float u,float v,long time) {
            x=u; y=v; start=time;
            pointer=Float.isFinite(u+v) && time>=0 ? id : -1;
        }

        void reset() { pointer=-1; }

        boolean sample(int id,float u,float v,long time,boolean up,boolean left,int slop,float d) {
            if (pointer<0 || pointer!=id || time<start || time-start>700 ||
                    !Float.isFinite(u+v) || slop<=0 || !(d>0)) { reset(); return false; }
            float dx=(left ? x-u : u-x),dy=Math.abs(y-v);
            if (dx < -slop || (dy>slop && dy>Math.max(slop,dx))) { reset(); return false; }
            if (!up) return false;
            reset();
            float needed=Math.max(2*slop,(time-start<=180 ? 20 : 36)*d);
            return dx>=needed && dx>1.5f*dy;
        }
    }

    // A single safe mark while the local icon is decoding. Don't display
    // standalone controls, half an emoji sequence or a package identifier.
    static String initial(String label) {
        for (int at=0;at<label.length();) {
            int c=label.codePointAt(at);
            if (Character.isLetterOrDigit(c))
                return Character.toString(Character.toUpperCase(c));
            if (!Character.isSpaceChar(c) && !Character.isWhitespace(c) &&
                    Character.getType(c)!=Character.FORMAT) break;
            at+=Character.charCount(c);
        }
        return "";
    }

    static String description(String label,boolean pinned,boolean folded) {
        return pinned ? "已置顶，"+label : folded ? label : null;
    }

    // Stable adapter ID, not the position of a filtered search result.
    record Anchor(int position,long id,int offset) {
        boolean matches(int count,long current) {
            return position>=0 && position<count && id>=0 && current==id;
        }

        int correction(Anchor placed,int height) {
            if (id!=placed.id || position!=placed.position || height<=0 ||
                    offset>0 || placed.offset>0 || offset<=-height || placed.offset<=-height) return 0;
            return placed.offset-offset;
        }
    }

    // Work in pixels. At 280 dpi the 510 dp panel is an odd number
    // of pixels; spare rounding belongs to the separator, not a seventh
    // sliver of an app. The expanded browser keeps the full height.
    record Panel(int height,int before,int after) {
        static Panel fit(int limit,int pad,int button,int gap,int row,int line,int minimum) {
            int fixed=2*pad+button+(gap>0 ? button+gap : 0)+line;
            int room=limit-fixed;
            if (room<row+2*minimum) {
                int space=Math.max(0,Math.min(2*minimum,room-row));
                return new Panel(limit,space/2,space-space/2);
            }
            int rows=(room-2*minimum)/row;
            int space=Math.min(2*pad+1,room-rows*row);
            return new Panel(fixed+row*rows+space,space/2,space-space/2);
        }
    }

    static final String CURRENT="dev.e7g.padflow.rail.current";
    static final int HIDE_HANDLE=1, HIDE_DOTS=2, HIDE_IN_OVERVIEW=4;
    static boolean validFlags(int flags) { return (flags & ~(HIDE_HANDLE|HIDE_DOTS|HIDE_IN_OVERVIEW))==0; }

    static final int CHANGED=1;

    // One authenticated mailbox. Do not show the defaults while the
    // device is still loading a saved opt-out. A drag supersedes only
    // the saved location, not subsequent changes to the switches.
    static final class Entries {
        private Object ticket;
        private int owner=-1,flags=HIDE_HANDLE|HIDE_DOTS;
        private boolean pending,loaded,position;
        boolean hidden(int mask) { return (flags&mask)!=0; }
        boolean needsRead() { return !pending && !loaded; }

        Object begin(int uid) {
            if (uid<0) throw new IllegalArgumentException();
            owner=uid;
            pending=position=true;
            return ticket=new Object();
        }

        boolean expire(Object request) {
            if (!pending || ticket!=request) return false;
            pending=loaded=false;
            ticket=null;
            return true;
        }

        void moved() { position=false; }

        boolean receive(Object request,int uid,int what,int place,int hidden,SideRail rail) {
            if (ticket==null || ticket!=request || uid!=owner || !validFlags(hidden)) return false;
            if (what==0) {
                if (!pending || !valid(place)) return false;
                if (position) rail.restore(place);
            } else if (what!=CHANGED || pending || place!=0) return false;
            pending=false;
            flags=hidden;
            loaded=true;
            return true;
        }
    }

    static final String LEFT="dev.e7g.padflow.rail.left";
    static final String STORE="dev.e7g.padflow.rail.position";
    // Signed centre in ten-thousandths of the display; zero is stock.
    private int position;
    boolean left() { return position<0; }
    int position() { return position; }

    static boolean valid(int value) { return value>-10000 && value<10000; }
    void restore(int value) { if (valid(value)) position=value; }

    boolean sharesEdge(boolean right) { return right!=left(); }

    boolean blocks(Motion m,boolean right,float x,float end) {
        return top>=0 && sameScreen(m) && sharesEdge(right) &&
                (left() ? x<strip+gap : end>width-strip-gap);
    }

    // Vertical interval for a footprint already checked by blocks().
    // Use the same clearance for the incoming slot and every shifted peer.
    boolean overlaps(float y,float h,float padding) {
        return y+h+padding>top+.01f && y<bottom+padding-.01f;
    }

    // A top-corner preview only translates down, at fixed width and scale.
    // Protect the whole sweep, including the vacated slot of the new tile.
    // Round outwards just as reflow() does for the touch strip.
    boolean blocksDescent(Motion peer,float next) {
        return blocks(peer,peer.slotRightEdge,peer.slotLeft,peer.slotRight) &&
                Math.floor(peer.slotTop)<bottom+gap &&
                Math.ceil(next+peer.h*peer.slotScale)+gap>top;
    }

    // Reject a fully occupied destination. Do not hide the only handle or
    // save an incidental IME/mini-window avoidance as the new preference.
    boolean place(ArrayList<Motion> windows,int keyboard,int w,int h,int r,boolean onLeft,int center) {
        if (top<0 || width!=w || height!=h || rotation!=r || h<=0) return false;
        int old=position;
        int margin=Math.round(56*density)+Math.round(74*density)/2;
        int bounded=Math.max(margin,Math.min(h-margin-gap,center));
        int value=Math.round(10000f*bounded/h);
        if (Math.abs(bounded-.36f*h)<=density*4) value=3600;
        position=onLeft ? -value : value==3600 ? 0 : value;
        if (reflow(windows,keyboard)>=0) return true;
        position=old;
        reflow(windows,keyboard);
        return false;
    }

    // The visible line is independent of the full edge reservation.
    // Only the child transforms; pointer coordinates and exclusions never move.
    static final class Capsule {
        final int width,height,inset;
        private final float travel;
        private final int room;
        Capsule(float density,int strip) {
            width=Math.max(1,Math.round(3*density));
            height=Math.max(1,Math.round(66*density));
            inset=Math.max(0,Math.round(6*density));
            travel=36*density;
            room=Math.max(0,strip-inset-width);
        }
        float offset(boolean left,float pull) {
            float x=Math.min(travel*pull,Math.max(0,room-width*.025f));
            return left ? inset-room+x : -x;
        }
    }

    static final class Drag {
        static final int HOLD_MS=300;
        private boolean tracking,eligible;
        boolean held,moving;
        private float x,y;
        int dx,dy;
        void begin(float px,float py) {
            x=px; y=py; dx=dy=0;
            tracking=eligible=Float.isFinite(px) && Float.isFinite(py);
            held=moving=false;
        }
        void cancel() { tracking=eligible=held=moving=false; }
        boolean hold() {
            if (!tracking || !eligible || held) return false;
            held=true;
            return true;
        }
        void update(float px,float py,int slop,long elapsed) {
            if (!tracking) return;
            if (!Float.isFinite(px) || !Float.isFinite(py) || elapsed<0) { cancel(); return; }
            float u=px-x,v=py-y;
            dx=Math.round(u); dy=Math.round(v);
            if (elapsed>=HOLD_MS) hold();
            if (u*u+v*v>slop*slop) {
                if (held) moving=true;
                else eligible=false;
            }
        }
        // Normalized elastic travel: (1 - (1 - t)^3) / 3.
        // Reverse along the same curve. Never turn a tap, a held drag or
        // a cancelled pointer into a panel preview or change click policy.
        float pull(boolean left,int width,long elapsed) {
            if (!tracking || eligible || held || width<=0 || elapsed<0 || elapsed>1200) return 0;
            float inward=left ? dx : -(float)dx;
            if (inward<=1.25f*Math.abs((float)dy)) return 0;
            float t=Math.min(1,inward/width);
            return t*(1-t+t*t/3);
        }
        boolean open(boolean left,float density,int slop,long elapsed) {
            return tracking && !held && (eligible || Math.abs(dx)>slop) &&
                    EntryPolicy.openEdge(left ? -dx : dx,dy,density,slop,elapsed);
        }
        boolean goesLeft(boolean left,int width) {
            return x+dx==width*.5f ? left : x+dx<width*.5f;
        }
    }

    private boolean sameScreen(Motion m) {
        return m.displayWidth==width && m.displayHeight==height &&
                m.slotRotation==rotation && m.slotUser==user;
    }

    int resolve(ArrayList<Motion> windows,int w,int h,int uid,int r,float density,int keyboard) {
        parked=false;
        width=w; height=h; user=uid; rotation=r;
        this.density=density;
        strip=Math.round(18*density);
        gap=Math.round(6*density);
        return reflow(windows,keyboard);
    }

    int reflow(ArrayList<Motion> windows,int keyboard) {
        if (parked) return -1;
        int length=Math.round(74*density);
        int margin=Math.round(56*density);
        int lo=margin,hi=Math.min(height-margin,keyboard)-length-gap;
        top=-1;
        if (lo>hi || length<=0 || width<=strip) return -1;
        int desired=position==0 ? EntryPolicy.edgeY(height,length) :
                Math.round(Math.abs(position)*.0001f*height-length*.5f);
        int preferred=Math.min(hi,Math.max(lo,desired));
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
        if (m.mode==Motion.Mode.NORMAL)
            return left() ? m.finalX()<strip+gap : m.finalX()+m.finalWidth()>width-strip-gap;
        if (!sharesEdge(m.slotRightEdge)) return false;
        float x=m.projectionPending ? m.x : m.projectedX;
        return left() ? x<strip+gap :
                x+(m.mode==Motion.Mode.TAB ? m.h : m.w)*scale(m)>width-strip-gap;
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
