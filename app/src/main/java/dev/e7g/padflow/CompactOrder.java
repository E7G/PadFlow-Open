package dev.e7g.padflow;

/** Only compact roots may follow the focused ordinary root. No chains. */
final class CompactOrder {
    record Node(int user,int rotation,int rank,boolean compact,boolean focused) {}
    static final int HOME=1, NORMAL=2, PINNED=3;

    // One queued or running read. Changes while it is running invalidate
    // that result and collapse to a single read of the latest state.
    static final class Gate {
        private boolean pending,dirty;
        boolean change() {
            dirty=true;
            if (pending) return false;
            pending=true;
            return true;
        }
        void begin() { dirty=false; }
        boolean complete() {
            pending=false;
            return !dirty;
        }
        boolean pending() { return pending; }
    }

    // The home task may be last in the root traversal after pressing Home.
    // WM groups it first for layer assignment, even then. Preserve the order
    // inside each group. Do not guess a layer for a partial snapshot.
    static int layer(int[] groups,int position) {
        if (position<0 || position>=groups.length) return -1;
        int result=0;
        for (int i=0;i<groups.length;i++) {
            if (groups[i]<HOME || groups[i]>PINNED) return -1;
            if (groups[i]<groups[position] || (groups[i]==groups[position] && i<position)) result++;
        }
        return result;
    }

    static int above(Node peer,Node anchor,int count) {
        if (peer==null || anchor==null || !peer.compact || peer.focused ||
                anchor.compact || !anchor.focused || peer.user<0 || peer.user!=anchor.user ||
                peer.rotation<0 || peer.rotation>3 || peer.rotation!=anchor.rotation ||
                peer.rank<0 || peer.rank>=anchor.rank || anchor.rank!=count-1) return 0;
        // Preserve the native order of the compact group. No relative links
        // to a second compact surface or to a task behind a separate root.
        return peer.rank+1;
    }
}
