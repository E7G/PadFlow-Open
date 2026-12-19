package dev.e7g.padflow;

/** One-shot placement for two projected windows. No per-frame search or resize. */
final class FittedPair {
    private int frontTravel,peerTravel,frontX,frontY,peerX,peerY;

    boolean separate(Motion front,Motion peer,long now) {
        if (front.x>=Math.round(peer.x+peer.finalWidth()) ||
                peer.x>=Math.round(front.x+front.finalWidth()) ||
                front.y>=Math.round(peer.y+peer.finalHeight()) ||
                peer.y>=Math.round(front.y+front.finalHeight())) return false;
        frontTravel=Integer.MAX_VALUE;
        candidate(peer,front,true,true);
        candidate(front,peer,true,false);
        candidate(peer,front,false,true);
        candidate(front,peer,false,false);
        if (frontTravel==Integer.MAX_VALUE) return false;
        boolean moved=peer.slideTo(peerX,peerY,now);
        return front.slideTo(frontX,frontY,now) || moved;
    }

    // Put a before b on one axis. Keep the entering task still whenever
    // possible; otherwise shift it just enough to clear the projected peer.
    private void candidate(Motion a,Motion b,boolean horizontal,boolean frontLast) {
        int start=Math.round(horizontal ? a.left+a.fit.inset : a.top);
        int end=Math.round(horizontal ? b.right-b.fit.inset : b.bottom);
        int length=Math.round(horizontal ? a.finalWidth() : a.finalHeight());
        int last=end-Math.round(horizontal ? b.finalWidth() : b.finalHeight());
        int gap=Math.min((int)(20*a.density),last-start-length);
        if (gap<0) return;
        int posA=Math.round(horizontal ? a.x : a.y),posB=Math.round(horizontal ? b.x : b.y);
        if (posA<start || posB>last) return;
        int distance=length+gap;
        int nextA=frontLast ? Math.max(start,posB-distance) : Math.min(posA,last-distance);
        int nextB=frontLast ? Math.max(posB,start+distance) : Math.min(last,posA+distance);
        int df=frontLast ? nextB-posB : posA-nextA;
        int dp=frontLast ? posA-nextA : nextB-posB;
        if (df>frontTravel || (df==frontTravel && dp>=peerTravel)) return;
        frontTravel=df; peerTravel=dp;
        Motion front=frontLast ? b : a,peer=frontLast ? a : b;
        int f=frontLast ? nextB : nextA,p=frontLast ? nextA : nextB;
        frontX=horizontal ? f : Math.round(front.x);
        frontY=horizontal ? Math.round(front.y) : f;
        peerX=horizontal ? p : Math.round(peer.x);
        peerY=horizontal ? Math.round(peer.y) : p;
    }
}
