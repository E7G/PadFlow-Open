package dev.e7g.padflow;

/** Shared by the standalone picker and Shell; must not link Xposed in the picker. */
final class HostProfile {
    private HostProfile() {}

    static boolean chiron(int sdk,String device) {
        return sdk==35 && "chiron".equals(device);
    }

    static boolean supported(int sdk,String device) {
        return sdk==37 || chiron(sdk,device);
    }

    static boolean phone() {
        return chiron(android.os.Build.VERSION.SDK_INT,android.os.Build.DEVICE);
    }

    // The A15 caption has one button before the spacer and three after it.
    // Reserve the margins too: the full host, not just the dots, takes input.
    record PhoneTitle(int left,int width,int row) {
        static PhoneTitle fit(int span,int stride,float d) {
            if (!(d>0 && d<=10) || stride<32*d || stride>64*d || span<=0) return null;
            int end=span-3*stride;
            int w=Math.min(Math.round(76*d),end-stride);
            if (w<Math.ceil(48*d)) return null;
            return new PhoneTitle(Math.min((span-w)/2,end-w),w,stride);
        }
        float center() { return left+width*.5f; }
        float x(float centered,float scale) {
            return Math.max(0,Math.min(centered,center()-width*scale*.5f));
        }
    }

    static boolean phoneMinus(boolean raised,boolean focused,Object bound,Object listener,
                              Object expected,Object clicked) {
        return raised && focused && bound!=null && bound.equals(listener) &&
                expected!=null && expected==clicked;
    }

    // Keep a drag target on both sides of the outline, without reserving
    // the stock 15dp strip over the window underneath. Corners are separate.
    static int phoneEdge(int outset,int dpi) {
        if (dpi<120 || dpi>640 || outset<=0) return outset;
        return Math.min(outset,Math.round(6f*dpi/160));
    }

    // Never suppress Shell's initial radius or carry ownership into a
    // replacement task, another user or an unrelated layout.
    static boolean ownsPhoneCurve(Object bound,Object incoming,int user,float applied,
                                  boolean visible,boolean sameBounds,boolean matchingCommit,boolean sameSurface) {
        return bound!=null && bound.equals(incoming) && user==0 && visible &&
                Float.isFinite(applied) && applied>0 && (sameBounds || matchingCommit) && sameSurface;
    }

    static boolean phoneOpen(int mode,boolean parent,int start,int end,int rotation) {
        return mode==1 && !parent && start>=0 && start<=3 && start==end && end==rotation;
    }

    static int cascade(int screen,int height,int top,int bottom,float density) {
        int center=(screen-height)/2;
        int margin=Math.round(32*density);
        if (top<0 || bottom<=top || bottom>screen || center<=margin) return center;
        int gap=Math.round(60*density);
        int limit=screen-height-margin;
        if (top+gap<=limit) return Math.min(limit,Math.max(center,top+gap));
        return Math.max(margin,Math.min(center,bottom-height-gap));
    }

    static boolean returnRotation(int from,int home) {
        return from>=0 && from<=3 && (from==home || ((from&1)!=0 && home==0));
    }

    // Time for the original Home spring, measured from the start of the
    // animation (not DOWN). A slow, deliberate drag keeps more of the arc.
    static int homeSpringMs(long gestureMs) {
        if (gestureMs<0 || gestureMs>650) return -1;
        return (int)Math.max(120,Math.min(230,60+gestureMs/2));
    }

    // Phone gesture navigation: leave the assistant corners, quick switch,
    // straight-up Home and long Overview holds to the launcher.
    static boolean diagonal(float startX,float bottom,float dx,float up,float width,float d,long ms) {
        float across=Math.abs(dx);
        return d>0 && width>0 && startX>=width*.21f && startX<=width*.79f &&
                bottom>=0 && bottom<=32*d && ms>=0 && ms<=650 &&
                across>=62*d && up>=104*d && across>=up*.39f && across<=up*.94f;
    }

    static boolean retiredPicker(boolean sameOwner,boolean samePicker,boolean focused,
                                 boolean visible,boolean requested) {
        return sameOwner && samePicker && !focused && !visible && !requested;
    }

    // A tall landscape keyboard on chiron leaves 174 px above the IME.
    // Do not stack the search field on top of the only remaining row.
    static boolean beside(boolean side,int width,int height,int ime,int top,int row) {
        return !side && row>0 && ime>0 && top>=0 && width>height && height>0 &&
                width/row>=6 && (long)height-ime-top<3L*row;
    }
}
