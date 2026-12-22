package dev.e7g.padflow;

/** An ordinary, visible task. The move is planned on the old
 * geometry; WM remains authoritative until the new bounds arrive. */
final class LiveRotation {
    record Layout(int rotation,int width,int height,int left,int top,int right,int bottom) {
        boolean fits(int w,int h) {
            return rotation>=0 && rotation<4 && left>=0 && top>=0 && right<=width &&
                    bottom<=height && w>0 && h>0 && right-left>=w && bottom-top>=h;
        }
        int pad(int w,float d) {
            return Math.min((right-left-w)/2,
                    Math.round((Math.min(width,height)/d>=600 ? 20 : 6)*d));
        }
    }
    record Home(Layout layout,int x,int y,int w,int h) {
        Home offset(int dx,int dy) { return new Home(layout,x+dx,y+dy,w,h); }
        boolean overlaps(Home other) {
            return x<other.x+other.w && x+w>other.x && y<other.y+other.h && y+h>other.y;
        }
    }
    record Hop(Home start,Home end,boolean reverse) {
        Hop(Home start,Home end) { this(start,end,false); }
    }

    private Home source,expected;

    void reset() { source=expected=null; }

    Home plan(Motion m,int from,Layout to) {
        Hop hop=preview(m,from,to,false);
        if (hop==null) return null;
        remember(hop.start,hop.end);
        return hop.end;
    }

    void remember(Home start,Home end) { source=start; expected=end; }

    Home reverse(Home current,Layout to,int w,int h) {
        return current.equals(expected) && source.layout.equals(to) && source.w==w && source.h==h
                ? source : null;
    }

    Hop preview(Motion m,int from,Layout to,boolean pair) {
        if (m.slotRotation!=from || from<0 || from>3 || !m.atHome() ||
                (!pair && (m.fit.active() || m.fit.returningToNative())) ||
                !(m.density>0) || !Float.isFinite(m.density) ||
                ((from^to.rotation)&1)==0 || m.displayWidth!=to.height || m.displayHeight!=to.width ||
                m.displayWidth==m.displayHeight) return null;
        Layout old=new Layout(from,(int)m.displayWidth,(int)m.displayHeight,
                (int)m.left,(int)m.top,(int)m.right,(int)m.bottom);
        int w=Math.round(m.w),h=Math.round(m.h);
        int sw=Math.round(m.w*m.scale),sh=Math.round(m.h*m.scale);
        if (!old.fits(sw,sh) || m.x<old.left || m.y<old.top ||
                m.x+sw>old.right || m.y+sh>old.bottom) return null;
        if (!to.fits(w,h)) {
            if (!pair || !to.fits(1,1)) return null;
            float zoom=RotationFit.projection(to.right-to.left,to.bottom-to.top,w,h,
                    RotationFit.inset(to.right-to.left,Math.min(to.width,to.height),m.density));
            w=Math.round(m.w*zoom); h=Math.round(m.h*zoom);
            if (!to.fits(w,h)) return null;
        }
        Home current=new Home(old,Math.round(m.x),Math.round(m.y),sw,sh);
        // A tall task may have only a few pixels of vertical travel.
        Home next=reverse(current,to,w,h);
        boolean reverse=next!=null;
        if (!reverse) {
            int pad=old.pad(sw,m.density),margin=to.pad(w,m.density);
            float u=RotationFit.fraction(m.x,old.left+pad,old.right-pad,sw);
            float v=RotationFit.fraction(m.y,old.top,old.bottom,sh);
            next=new Home(to,Math.round(to.left+margin+u*(to.right-to.left-2*margin-w)),
                    Math.round(to.top+v*(to.bottom-to.top-h)),w,h);
        }
        return new Hop(current,next,reverse);
    }
}
