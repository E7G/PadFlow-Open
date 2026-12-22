package dev.e7g.padflow;

/** Last in-bounds native task homes on the Shell thread. No surfaces, contexts,
 * screenshots or app identities. Eviction just loses the proportional anchor. */
final class ReopenPlacement {
    private final Home[] homes=new Home[8];
    private int cursor;

    private static final class Home {
        Object token;
        int id;
        final Anchor anchor=new Anchor();
    }

    // One normal home per compact task, independent of the shared reopen
    // cache. Never infer a normal origin from a mini, badge or IME offset.
    static final class Anchor {
        private int user;
        private float density,width,height,x,y,w,h,u,v;

        private void remember(Motion m,float px,float py) {
            user=m.slotUser; density=m.density;
            width=m.displayWidth; height=m.displayHeight;
            x=px; y=py; w=m.w; h=m.h;
            float pad=margin(m);
            u=RotationFit.fraction(x,m.left+pad,m.right-pad,w);
            v=RotationFit.fraction(y,m.top,m.bottom,h);
        }

        private boolean rotated(Motion m,float px,float py) {
            return width>0 && height>0 && user==m.slotUser && density==m.density &&
                    x==px && y==py && w==m.w && h==m.h &&
                    width==m.displayHeight && height==m.displayWidth && width!=height;
        }

        private Target target(Motion m) {
            float pad=margin(m);
            return new Target(Math.round(m.left+pad+u*(m.right-m.left-2*pad-m.w)),
                    Math.round(m.top+v*(m.bottom-m.top-m.h)));
        }

        private LiveRotation.Layout original;
        private LiveRotation.Hop pending;

        private static LiveRotation.Layout screen(Motion m) {
            return new LiveRotation.Layout(m.slotRotation,(int)m.displayWidth,(int)m.displayHeight,
                    (int)m.left,(int)m.top,(int)m.right,(int)m.bottom);
        }

        void clear() { width=0; original=null; pending=null; }

        void layout(Motion m) {
            if (m.fit.active() || m.w<=0 || m.h<=0) { clear(); return; }
            LiveRotation.Hop move=pending;
            pending=null;
            if (!overflow(m,m.homeX,m.homeY)) {
                original=screen(m);
                // Remember only on an exact native acknowledgement. Avoidance,
                // timeout, resize or a new display layout can change the target.
                if (move!=null && user==m.slotUser && m.mode==Motion.Mode.NORMAL &&
                        move.end().equals(new LiveRotation.Home(original,Math.round(m.homeX),
                                Math.round(m.homeY),(int)m.w,(int)m.h)))
                    m.liveRotation.remember(move.start(),move.end());
                remember(m,m.homeX,m.homeY);
            } else if (m.mode==Motion.Mode.NORMAL || !rotated(m,m.homeX,m.homeY)) clear();
        }

        boolean restore(Motion m) {
            if (m.mode!=Motion.Mode.NORMAL || m.scale!=1 || m.w>m.right-m.left ||
                    m.h>m.bottom-m.top || !rotated(m,m.x,m.y) || !overflow(m,m.x,m.y)) return false;
            LiveRotation.Home start=new LiveRotation.Home(original,(int)x,(int)y,(int)w,(int)h);
            LiveRotation.Layout layout=screen(m);
            LiveRotation.Home end=m.liveRotation.reverse(start,layout,(int)w,(int)h);
            if (end==null) {
                Target to=target(m);
                end=new LiveRotation.Home(layout,to.x,to.y,(int)w,(int)h);
            }
            pending=new LiveRotation.Hop(start,end);
            m.x=end.x(); m.y=end.y();
            return true;
        }
    }

    private static boolean nativeHome(Motion m) {
        return m.atHome() && !m.fit.active() && m.w>0 && m.h>0 &&
                m.right-m.left>=m.w && m.bottom-m.top>=m.h;
    }

    static boolean outside(Motion m) {
        return nativeHome(m) && overflow(m,m.x,m.y);
    }

    private static boolean overflow(Motion m,float x,float y) {
        return x<m.left || y<m.top || x+m.w>m.right || y+m.h>m.bottom;
    }

    private static float margin(Motion m) {
        float pad=Math.round((Math.min(m.displayWidth,m.displayHeight)/m.density>=600 ? 20 : 6)*m.density);
        return Math.min(pad,(int)((m.right-m.left-m.w)*.5f));
    }

    void remember(int id,Object owner,Motion m) {
        if (id<0 || owner==null || !nativeHome(m) || outside(m)) return;
        Home a=null;
        for (Home item:homes) if (item!=null && item.id==id) { a=item; break; }
        if (a==null) {
            if (homes[cursor]==null) homes[cursor]=new Home();
            a=homes[cursor];
            cursor=(cursor+1)%homes.length;
        }
        a.id=id; a.token=owner;
        a.anchor.remember(m,m.x,m.y);
    }

    record Target(int x,int y) {}

    // Pure preview: creating an animation must not change WM, focus or the
    // gesture's native home. Only a matching, visible listener may commit.
    Target preview(int id,Object owner,Motion m) {
        if (!outside(m) || id<0 || owner==null) return null;
        for (Home a:homes) {
            if (a!=null && a.id==id && a.token.equals(owner) && a.anchor.rotated(m,m.x,m.y))
                return a.anchor.target(m);
        }
        // No trustworthy old layout: expose the entire task with minimum movement.
        return new Target(Math.round(Math.max(m.left,Math.min(m.x,m.right-m.w))),
                Math.round(Math.max(m.top,Math.min(m.y,m.bottom-m.h))));
    }

    boolean correct(int id,Object owner,Motion m) {
        Target target=preview(id,owner,m);
        if (target==null) return false;
        m.x=target.x;
        m.y=target.y;
        return true;
    }
}
