package dev.e7g.padflow;

/** A card is pooled by Quickstep. Never send a click to a task from a previous binding. */
final class OverviewGate {
    static boolean forwarded(boolean enabled,boolean visible,boolean resumed,
                             boolean animation,boolean finishing) {
        // finishRecentsAnimation can release the controller before focus returns.
        return enabled && visible && resumed && (animation || finishing);
    }

    // A successful freeform launch can leave the launcher itself in
    // OVERVIEW. Never send HOME (that would minimize the new window).
    static boolean leaveGrid(long request,long current,long age,boolean active,boolean stable,
                             boolean split,boolean modal,boolean gesturing) {
        return request==current && age>=0 && age<=900 && active && stable &&
                !split && !modal && !gesturing;
    }

    private int bound=-1;
    private long next;
    private float progress;
    private boolean supported;

    void bind(int id) {
        bound=id;
        supported=false;
        progress=0;
        next=0;
    }

    void progress(float value) {
        progress=Float.isFinite(value) ? Math.max(0,Math.min(value,1)) : 0;
    }

    void support(boolean available) { supported=available; }

    float alpha() {
        return supported && bound>=0 ? Math.max(0, (progress-.75f)*4) : 0;
    }

    boolean ready() { return alpha()>=.98f; }

    String diagnostic() { return (supported?"supported":"unavailable")+":"+progress; }

    boolean matches(int id) { return ready() && id==bound; }

    boolean boundTo(int id) { return supported && id>=0 && id==bound; }

    // Only for a dwell-confirmed, settled Quickstep drop. The button's
    // animation progress is not the system gesture's completion state.
    boolean acceptSwipe(int current,int corner,boolean busy,long now) {
        if (!boundTo(current) || (corner!=0 && corner!=1) || busy || now<next) return false;
        next=now+600;
        return true;
    }

    boolean accept(int current, boolean single, boolean busy, long now) {
        if (!matches(current) || !single || busy || now<next) return false;
        next=now+600;
        return true;
    }
}
