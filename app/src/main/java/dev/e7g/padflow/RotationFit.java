package dev.e7g.padflow;

/**
 * The native task rectangle belongs to WM. Project an oversized task into
 * the new work area without permanently shrinking the application buffer.
 * The anchor is a fraction of the available travel, not of the screen.
 */
final class RotationFit {
    float zoom=1,x,y,inset;
    float ceiling=1;
    private boolean adjusted;
    private Landscape placed;
    // Display coordinates are logical. With the same work area, a half
    // turn needs neither mirroring nor a second round of fitting.
    private record Landscape(int user,float width,float height,float l,float t,float r,float b,
                             float x,float y,float scale,boolean column) {
        boolean matches(Motion m,float left,float top,float right,float bottom) {
            return user==m.slotUser && width==m.displayWidth && height==m.displayHeight &&
                    l==left && t==top && r==right && b==bottom;
        }
    }
    private int rawX,rawY,rawW,rawH;
    private float fractionX,fractionY;
    private boolean anchored,autoMove;
    private boolean phoneColumn;
    private int autoX,autoY;

    // Only an acknowledged automatic clamp may preserve the previous
    // anchor across a changed native origin. A user move always replaces it.
    void expectClamp(int left,int top) {
        autoMove=anchored;
        autoX=left;
        autoY=top;
    }

    void clearClamp() { autoMove=false; }

    // WM may report a new native origin during rotation, invalidating the
    // old projection. Keep the edge we clamped to, not the later avoidance.
    void rememberClamp(Motion m) {
        if (anchored || active() || (m.x==m.homeX && m.y==m.homeY)) return;
        float margin=Math.min(Math.round(20*m.density),Math.max(0,(m.right-m.left-m.w)*.5f));
        fractionX=fraction(m.x,m.left+margin,m.right-margin,m.w);
        fractionY=fraction(m.y,m.top,m.bottom,m.h);
        anchored=true;
    }

    static float fraction(float at,float start,float end,float length) {
        float range=end-start-length;
        if (range<=0) return 0;
        return Math.max(0,Math.min(1,(at-start)/range));
    }

    static float inset(float roomX,float shortSide,float density) {
        return Math.min(Math.round((shortSide/density>=600 ? 20 : 6)*density),roomX*.1f);
    }

    static float projection(float roomX,float roomY,int w,int h,float margin) {
        return Math.min((roomX-2*margin)/w,roomY/h);
    }

    void sync(Motion old,float l,float t,float r,float b,int w,int h,int px,int py,float shortSide) {
        // Park the fitted pose while the native portrait home is shown.
        // Never use a stale projection after a real WM move or resize.
        if (placed!=null) {
            if (rawW!=w || rawH!=h || rawX!=px || rawY!=py || placed.user!=old.slotUser)
                placed=null;
            else if (placed.matches(old,l,t,r,b)) {
                inset=inset(r-l,shortSide,old.density);
                ceiling=projection(r-l,b-t,w,h,inset);
                x=placed.x; y=placed.y; zoom=placed.scale;
                phoneColumn=placed.column;
                adjusted=true;
                return;
            } else if (placed.width!=old.displayHeight || placed.height!=old.displayWidth ||
                    w>r-l || h>b-t) placed=null;
        }
        adjusted=false;
        boolean same=rawW==w && rawH==h &&
                ((rawX==px && rawY==py) || (autoMove && autoX==px && autoY==py));
        autoMove=false;
        if (!same) anchored=false;
        if (!same || px!=rawX || py!=rawY) phoneColumn=false;
        rawX=px; rawY=py; rawW=w; rawH=h;
        x=px; y=py;
        float roomX=r-l,roomY=b-t;
        if (w<=0 || h<=0 || roomX<=0 || roomY<=0 || (w<=roomX && h<=roomY)) {
            ceiling=zoom=1; inset=0;
            return;
        }
        phoneColumn=false;
        inset=inset(roomX,shortSide,old.density);
        // A round trip may pass through a layout with no horizontal
        // travel. Do not replace a user's fraction with its zero fallback.
        if (same && !anchored) {
            float margin=Math.min(Math.round((shortSide/old.density>=600 ? 20 : 6)*old.density),
                    Math.max(0,(old.right-old.left-w)*.5f));
            fractionX=fraction(px,old.left+margin,old.right-margin,w);
            fractionY=fraction(py,old.top,old.bottom,h);
        }
        ceiling=zoom=projection(roomX,roomY,w,h,inset);
        if (!same) {
            // A new task or an explicit move while fitted defines a fresh home.
            fractionX=fraction(px,l+inset,r-inset,w*zoom);
            fractionY=fraction(py,t,b,h*zoom);
        }
        anchored=true;
        x=Math.round(l+inset+fractionX*Math.max(0,roomX-2*inset-w*zoom));
        y=Math.round(t+fractionY*Math.max(0,roomY-h*zoom));
        // Origin and extent can both round up at a half pixel. Keep the
        // integer visual rectangle inside the same limits used by placement.
        x=Math.min(x,Math.round(r-inset)-Math.round(w*zoom));
        y=Math.min(y,Math.round(b)-Math.round(h*zoom));
    }

    // The portrait homes remain WM's source of truth. In landscape, derive
    // every column from those same rectangles, never a half-rotated peer.
    // Only change the fitted origin; leave the anchor and buffer untouched.
    void spreadPhone(Motion m,int id,HostProfile.Footprint[] homes) {
        if (m.fit!=this || adjusted || !active() || !m.atHome() || m.mode!=Motion.Mode.NORMAL ||
                m.displayWidth<=m.displayHeight || homes.length<2 || homes.length>3) return;
        int screenW=Math.round(m.displayWidth),screenH=Math.round(m.displayHeight);
        int start=Math.round(m.left+inset),end=Math.round(m.right-inset);
        int before=0,total=0,rank=0;
        HostProfile.Footprint own=null;
        for (int i=0;i<homes.length;i++) {
            var h=homes[i];
            if (h==null || !h.valid(screenH,screenW)) return;
            for (int j=0;j<i;j++) if (homes[j].id()==h.id()) return;
            if (h.id()==id) own=h;
        }
        if (own==null || rawX!=own.left() || rawY!=own.top() ||
                rawW!=own.right()-rawX || rawH!=own.bottom()-rawY) return;
        for (var h:homes) {
            int w=h.right()-h.left(),height=h.bottom()-h.top();
            if (height<=m.bottom-m.top) return;
            int span=Math.round(w*projection(m.right-m.left,m.bottom-m.top,w,height,inset));
            if (span<=0) return;
            total+=span;
            int dx=h.left()+h.right()-own.left()-own.right();
            if (dx<0 || (dx==0 && (h.top()<own.top() ||
                    (h.top()==own.top() && h.id()<id)))) {
                rank++;
                before+=span;
            }
        }
        int gap=Math.min(Math.round(20*m.density),(end-start-total)/(homes.length-1));
        if (gap<Math.round(6*m.density)) return;
        int origin=start+(end-start-total-gap*(homes.length-1))/2;
        m.x=m.homeX=x=origin+before+rank*gap;
        phoneColumn=true;
    }

    // A title can be behind its peer while the bottom strip is still
    // reachable. Do not commit a new native origin merely for changing
    // focus in landscape. A real clamp or a changed home still wins.
    boolean keepPhoneHomes(Motion back,Motion front) {
        if (back.fit!=this || !phoneColumn || !front.fit.phoneColumn ||
                !returningToNative() || !front.fit.returningToNative() ||
                !back.atHome() || !front.atHome() || back.displayHeight<=back.displayWidth) return false;
        RotationFit other=front.fit;
        int gap=Math.round(54*back.density);
        int dx=rawX-other.rawX,dy=rawY-other.rawY;
        int right=dx+rawW-other.rawW,bottom=dy+rawH-other.rawH;
        return (dx>=gap && right>=gap) || (dx<=-gap && right<=-gap) ||
                (dy>=gap && bottom>=gap) || (dy<=-gap && bottom<=-gap);
    }

    boolean adjusted() { return adjusted; }

    boolean hasPlacement() { return placed!=null; }
    void forgetPlacement() { placed=null; }

    void place(Motion m) {
        adjusted=true;
        placed=new Landscape(m.slotUser,m.displayWidth,m.displayHeight,m.left,m.top,m.right,m.bottom,
                m.x,m.y,m.scale,phoneColumn);
        zoom=m.scale;
        x=m.homeX=m.x;
        y=m.homeY=m.y;
    }

    boolean active() { return zoom<1; }
    boolean returningToNative() { return anchored && !active(); }
}
