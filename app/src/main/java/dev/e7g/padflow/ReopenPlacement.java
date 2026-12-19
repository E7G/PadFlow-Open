package dev.e7g.padflow;

/** Last in-bounds native task homes on the Shell thread. No surfaces, contexts,
 * screenshots or app identities. Eviction just loses the proportional anchor. */
final class ReopenPlacement {
    private final Home[] homes=new Home[8];
    private int cursor;

    private static final class Home {
        Object token;
        int id,user;
        float density,width,height,x,y,w,h,u,v;

        boolean matches(Motion m,Object owner) {
            return token.equals(owner) && user==m.slotUser && density==m.density &&
                    x==m.x && y==m.y && w==m.w && h==m.h &&
                    width==m.displayHeight && height==m.displayWidth && width!=height;
        }
    }

    private static boolean nativeHome(Motion m) {
        return m.atHome() && !m.fit.active() && m.w>0 && m.h>0 &&
                m.right-m.left>=m.w && m.bottom-m.top>=m.h;
    }

    static boolean outside(Motion m) {
        return nativeHome(m) && (m.x<m.left || m.y<m.top ||
                m.x+m.w>m.right || m.y+m.h>m.bottom);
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
        a.id=id; a.token=owner; a.user=m.slotUser; a.density=m.density;
        a.width=m.displayWidth; a.height=m.displayHeight;
        a.x=m.x; a.y=m.y; a.w=m.w; a.h=m.h;
        float pad=margin(m);
        a.u=RotationFit.fraction(m.x,m.left+pad,m.right-pad,m.w);
        a.v=RotationFit.fraction(m.y,m.top,m.bottom,m.h);
    }

    record Target(int x,int y) {}

    // Pure preview: creating an animation must not change WM, focus or the
    // gesture's native home. Only a matching, visible listener may commit.
    Target preview(int id,Object owner,Motion m) {
        if (!outside(m) || id<0 || owner==null) return null;
        for (Home a:homes) {
            if (a==null || a.id!=id || !a.matches(m,owner)) continue;
            float pad=margin(m);
            return new Target(Math.round(m.left+pad+a.u*(m.right-m.left-2*pad-m.w)),
                    Math.round(m.top+a.v*(m.bottom-m.top-m.h)));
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
