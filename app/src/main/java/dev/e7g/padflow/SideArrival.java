package dev.e7g.padflow;

/** One sidebar selection. This only acknowledges a start, never requests one. */
final class SideArrival {
    static final String BRIDGE="dev.e7g.padflow.side.arrival";
    static final String COOKIE="android.activity.launchCookie";
    static final int WATCH=1, COMMITTED=2;
    static final long WAIT_MS=240;
    static final int FADE_MS=140;
    private final int uid,rotation,user;
    private final long opened;
    private long selected=-1;
    private boolean matched,done;
    private long matchedAt;

    SideArrival(int uid,int rotation,int user,long now) {
        this.uid=uid; this.rotation=rotation; this.user=user; opened=now;
    }

    boolean arm(int sender,int orientation,long now) {
        if (uid<0 || uid!=sender || user<0 || orientation!=rotation || selected>=0 ||
                opened<0 || now<opened || now-opened>SidePair.LIFETIME) return false;
        selected=now;
        return true;
    }

    private boolean live(int orientation,long now) {
        return !done && selected>=0 && orientation==rotation && now>=selected && now-selected<=WAIT_MS;
    }

    boolean match(int mode,int taskUser,int orientation,boolean cookie,long now) {
        if (!cookie || matched || (mode!=1 && mode!=3) || taskUser!=user || !live(orientation,now))
            return false;
        matched=true;
        matchedAt=now;
        return true;
    }

    static boolean anchor(int mode,boolean cookie,boolean sameRect,int expected,int actual,long start,long now) {
        return mode==1 && cookie && sameRect && expected>=0 && expected<=3 && actual==expected &&
                start>=0 && now>=start && now-start<=WAIT_MS;
    }

    boolean commit(int orientation,long now) {
        if (!matched || now<matchedAt || !live(orientation,now)) return false;
        done=true;
        return true;
    }
}
