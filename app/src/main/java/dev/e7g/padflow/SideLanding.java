package dev.e7g.padflow;

/** One anonymous launch hint, never a request to move a running task. */
final class SideLanding {
    static final String HINT="dev.e7g.padflow.side.landing";
    private static final long MAX_AGE=8000;

    // Shell only. Retain an opaque lifetime key, never an Activity, task
    // reference or leash. Only hint() is safe to pass to the picker.
    record Plan(long time,int rotation,int sw,int sh,int w,int h,int x,
                Object key,int user,int px,int py,int pw,int ph) {
        long[] hint() { return new long[]{time,rotation,sw,sh,w,h,x}; }

        boolean target(int left,int top,int width,int height) {
            return x==left && sh/2-h/2==top && w==width && h==height;
        }

        boolean current(Object peer,int owner,int orientation,long now,
                        int left,int top,int width,int height) {
            return key==peer && user==owner && valid(orientation,now) &&
                    left==px && top==py && width==pw && height==ph;
        }

        boolean valid(int orientation,long now) {
            return key!=null && user>=0 && rotation==orientation && time>=0 &&
                    now>=time && now-time<=MAX_AGE;
        }

        // Never push a different window or start a second-axis cascade.
        // The general layout pass handles a crowded or projected desktop.
        int destination(int left,int right,int gap) {
            if (x>=px+pw || x+w<=px || gap<0 || px<left || px+pw>right) return px;
            if (x>=px && x-pw>=left) return Math.max(left,x-pw-gap);
            if (x<px && x+w+pw<=right) return Math.min(right-pw,x+w+gap);
            return px;
        }
    }

    // Stay clear of the right rail. Prefer an empty strip, otherwise leave
    // enough space for the normal OPEN placement pass to slide just the peer.
    static int predict(int left,int right,int width,int peerLeft,int peerRight,int gap,int screenWidth) {
        int peer=peerRight-peerLeft;
        if (left<0 || width<=0 || gap<0 || peerLeft<left || peerRight<=peerLeft ||
                peerRight>right || right-left-width<peer) return -1;
        int last=right-width;
        if (peerRight<=last) return Math.min(last,peerRight+gap);
        if (peerLeft>=left+width) return Math.max(left,peerLeft-width-gap);
        return peerLeft<=screenWidth-peerRight ? last : left;
    }

    static int select(long[] hint,long now,int rotation,int width,int height,
                      int w,int h,int center,boolean keyboard) {
        if (keyboard || hint==null || hint.length!=7 || hint[0]<0 || now<hint[0] ||
                now-hint[0]>MAX_AGE || hint[1]!=rotation || hint[2]!=width || hint[3]!=height ||
                hint[4]!=w || hint[5]!=h || hint[6]<0 || hint[6]>width-w) return center;
        return (int)hint[6];
    }
}
