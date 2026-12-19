package dev.e7g.padflow;

/** One anonymous launch hint, never a request to move a running task. */
final class SideLanding {
    static final String HINT="dev.e7g.padflow.side.landing";
    private static final long MAX_AGE=8000;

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
