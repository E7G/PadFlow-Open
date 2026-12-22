package dev.e7g.padflow;

/** Wait for the new task's first visible geometry and focus without polling.
 * Times are elapsedRealtime milliseconds; no lifecycle event extends the deadline. */
final class RecentLanding {
    private int side=-1;
    private long deadline,readyAt;
    private boolean visible;
    private boolean swipe;

    void offer(int corner,long now) {
        offer(corner,now,false);
    }

    void offer(int corner,long now,boolean lifted) {
        if (corner!=0 && corner!=1) return;
        side=corner;
        deadline=now+1600;
        visible=false;
        swipe=lifted;
    }

    void cancel() { side=-1; }
    boolean pending() { return side>=0; }
    boolean lifted() { return pending() && swipe; }
    int swipeSide() { return lifted() ? side : -1; }

    // Only the matching Shell animator or its completed transition can skip
    // the compatibility delay. Never revive a stale, hidden or cancelled hint.
    int takeForShell(long now,boolean shown,boolean focused) {
        if (!pending()) return -1;
        if (now>deadline || !shown) { cancel(); return -1; }
        if (!visible || !focused) return -1;
        int result=side;
        cancel();
        return result;
    }

    long delay(long now,boolean shown,boolean focused,boolean geometryChanged) {
        if (!pending()) return -1;
        if (now>deadline || (visible && !shown)) { cancel(); return -1; }
        if (!shown) return -1;
        if (!visible) { visible=true; readyAt=now+420; }
        else if (geometryChanged) readyAt=Math.max(readyAt,now+80);
        if (readyAt>deadline) cancel();
        return pending() && focused ? Math.max(0,readyAt-now) : -1;
    }

    int take(long now,boolean shown,boolean focused) {
        if (delay(now,shown,focused,false)!=0) return -1;
        int result=side;
        cancel();
        return result;
    }
}
