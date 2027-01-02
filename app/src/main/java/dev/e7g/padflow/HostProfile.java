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

    // Validate the A15 layout before hiding any control. A different
    // caption must keep all of its original affordances.
    static boolean phoneButton(int index,String name) {
        return switch (index) {
            case 0 -> "back_button".equals(name);
            case 2 -> "minimize_window".equals(name);
            case 3 -> "maximize_window".equals(name);
            case 4 -> "close_window".equals(name);
            default -> false;
        };
    }

    record PhoneTitle(int left,int width,int row) {
        static PhoneTitle fit(int span,int stride,float d) {
            return fit(span,stride,d,1);
        }
        // The caption belongs to the scaled task. The grip, reveal anchor
        // and menu plan use display pixels, not the original task bounds.
        static PhoneTitle fit(int span,int stride,float d,float zoom) {
            if (!(d>0 && d<=10 && zoom>0 && zoom<=1) ||
                    stride<32*d || stride>64*d || span<4*stride) return null;
            int visible=Math.round(span*zoom);
            int w=Math.min(visible,Math.round(76*d));
            if (w<Math.ceil(48*d)) return null;
            // The themed 42dp inset is rounded once; button margins are
            // rounded individually, so the stride can be one pixel larger.
            int h=Math.min(stride,Math.round(42*d));
            return new PhoneTitle((visible-w)/2,w,Math.max(Math.round(24*d),Math.round(h*zoom)));
        }
        float center() { return left+width*.5f; }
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

    record PhoneSpan(int top,int bottom) {}

    // Both edges must move in the same direction. Comparing titles alone
    // lets the larger task completely swallow the smaller one on refocus.
    static PhoneSpan cascade(int screen,int height,int top,int bottom,float density,int minimum) {
        int center=screen/2-height/2,margin=Math.round(32*density);
        if (top<0 || bottom<=top || bottom>screen || center<=margin)
            return new PhoneSpan(center,center+height);
        int gap=Math.round(60*density),end=screen-margin;
        int below=Math.max(center,Math.max(top+gap,bottom+gap-height));
        if (below+height<=end) return new PhoneSpan(below,below+height);
        int above=Math.min(center,Math.min(top-gap,bottom-gap-height));
        if (above>=margin) return new PhoneSpan(above,above+height);
        // Only shorten the arriving task if neither full-size order fits.
        // Prefer the older title to a bottom strip. Never shrink the peer.
        if (bottom+gap<=end && end-below>=minimum) return new PhoneSpan(below,end);
        if (top-gap>=margin && bottom-gap-margin>=minimum)
            return new PhoneSpan(margin,bottom-gap);
        // Oversized peer or restrictive app minimum: preserve launch size
        // and leave as much as possible of the older window accessible.
        int y=end-height-top>=bottom-margin-height ? end-height : margin;
        return new PhoneSpan(y,y+height);
    }

    static boolean phoneTarget(boolean early,String target) {
        // Do not redirect another navigation action before the controller exists.
        return "HOME".equals(target) || (!early && ("RECENTS".equals(target) || "NEW_TASK".equals(target)));
    }

    // Same integer midpoint convention as the final activity launch, even
    // when the height is odd. The spring radius is in source buffer pixels.
    record PhoneLanding(int left,int top,int right,int bottom,float density,int peer) {
        static PhoneLanding centered(int width,int height,float density) {
            if (width<=0 || height<=width || !Float.isFinite(density) || density<=0) return null;
            int w=DockCrop.taskWidth(width,density),h=DockCrop.taskHeight(height,density);
            if (w<=0 || h<=0) return null;
            int x=width/2-w/2,y=height/2-h/2;
            return new PhoneLanding(x,y,x+w,y+h,density,-1);
        }
        PhoneLanding beside(int screen,int task,int otherTop,int otherBottom,int minimum) {
            if (task<0 || peer>=0 || otherTop<0 || otherBottom<=otherTop || otherBottom>screen) return null;
            if (minimum>bottom-top) return null;
            var span=cascade(screen,bottom-top,otherTop,otherBottom,density,Math.max(minimum,right-left));
            if (Math.abs(span.top-otherTop)<Math.round(60*density)) return null;
            return new PhoneLanding(left,span.top,right,span.bottom,density,task);
        }
        float radius(float w,float h) {
            if (!(w>0 && h>0 && Float.isFinite(w) && Float.isFinite(h))) return 0;
            float scale=Math.max((right-left)/w,(bottom-top)/h);
            return Math.min(.25f*Math.min(w,h),Math.round(18*density)/scale);
        }
        // Keep the first frame under Quickstep control. Reserve a frame
        // before END: the fling axes can otherwise stop short of the target.
        static float blend(long elapsed,int duration) {
            if (duration<=40 || elapsed<=20) return 0;
            if (elapsed>=duration-20) return 1;
            float t=(elapsed-20)/(float)(duration-40);
            return t*t*(3-2*t);
        }
    }

    static boolean returnRotation(int from,int home) {
        // Quickstep can return to its fixed upright Home during the gesture,
        // including from reverse portrait (same dimensions, different axes).
        return from>=0 && from<=3 && (from==home || home==0);
    }

    // Android 15 delays an outside freeform press by 50 ms. An earlier
    // receipt may win AFTER a newer title tap. Never wait on the tap or
    // retry an order: only a skipped one gets a single correction.
    static final class TitleOrder {
        private int owner=-1;
        private long down;
        private boolean tapped;

        void begin(int id,long time) {
            owner=id;
            down=time;
            tapped=false;
        }
        void cancel(int id) { if (owner==id) owner=-1; }
        void tap(int id,long time) {
            if (owner==id && down==time) tapped=true;
        }
        boolean loss(int id,long now) {
            if (owner<0 || owner!=id || !tapped) return false;
            owner=-1;
            return now>=down && now-down<50;
        }
    }

    static final class HomeRaise {
        private Object token;
        private int left,top,right,bottom;
        private long at;

        synchronized void sent(Object task,int l,int t,int r,int b,long now) {
            token=task;
            left=l; top=t; right=r; bottom=b;
            at=now;
        }

        synchronized boolean take(Object task,int l,int t,int r,int b,long now) {
            if (token==null) return false;
            if (now<at || now-at>1000) { token=null; return false; }
            if (!token.equals(task)) return false;
            token=null;
            return left==l && top==t && right==r && bottom==b;
        }
    }

    // A controller belongs to exactly one Quickstep animation. Do not keep
    // its task graph alive if the broadcast arrives after finishInner.
    static final class HomeTicket {
        private static final long TTL=120_000_000L;
        private java.lang.ref.WeakReference<Object> owner;
        private long newest;
        private Offer pending;
        record Offer(int task,int left,int top,int right,int bottom,int peer) {
            boolean matches(PhoneLanding expected) {
                return expected!=null && peer==expected.peer && left==expected.left && top==expected.top &&
                        right==expected.right && bottom==expected.bottom;
            }
        }
        synchronized void offer(Object controller,long stamp,long now,int id,int l,int t,int r,int b,int peer) {
            if (controller==null || stamp<=newest || stamp>now || now-stamp>TTL ||
                    id<0 || peer==id || peer< -1 || l<0 || t<0 || r<=l || b<=t) return;
            newest=stamp;
            owner=new java.lang.ref.WeakReference<>(controller);
            pending=new Offer(id,l,t,r,b,peer);
        }
        synchronized Offer take(Object controller,long now) {
            if (pending==null || controller==null || owner.get()!=controller) return null;
            Offer result=pending;
            pending=null;
            owner=null;
            return now>=newest && now-newest<=TTL ? result : null;
        }
    }

    // Issued after the Home animation, not at gesture start. The next
    // matching task consumes the hint even if its geometry has changed.
    static final class ReturnHint {
        private long newest;
        private volatile int task=-1;
        private int left,top,right,bottom;
        private static final long TTL_NS=350_000_000L;

        synchronized void receive(long stamp,long now,int id,int l,int t,int r,int b) {
            if (stamp<=0 || stamp>now || stamp<newest || now-stamp>TTL_NS) return;
            if (stamp==newest && id>=0) return;
            newest=stamp;
            task=id>=0 && l>=0 && t>=0 && r>l && b>t ? id : -1;
            left=l; top=t; right=r; bottom=b;
        }
        boolean active(long now) {
            if (task<0) return false;
            synchronized (this) {
                if (now<newest) return false;
                if (now-newest>TTL_NS) task=-1;
                return task>=0;
            }
        }
        synchronized boolean take(long now,int id,int l,int t,int r,int b) {
            if (!active(now) || id!=task) return false;
            task=-1;
            return left==l && top==t && right==r && bottom==b;
        }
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
