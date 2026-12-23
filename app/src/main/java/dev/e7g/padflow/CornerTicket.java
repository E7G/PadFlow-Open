package dev.e7g.padflow;

/** A hint can only be consumed once, by a newly appearing freeform task. */
final class CornerTicket {
    private static final long MAX_AGE=1800;
    private long issued=-1;
    private int id=-1, corner=-1;
    private boolean swipe;
    private int coverTask=-1;
    private RecentLanding recipient;
    private long tap=-1;

    // The launcher only acknowledges a completed tap on its own pinned
    // tile. No MotionEvent, arbitrary command or app content crosses IPC.
    synchronized boolean pressed(int task,long stamp,long time,long now,long uptime) {
        if (task<0 || task!=coverTask || issued!=stamp || tap>=0 ||
                now<issued || now-issued>320 || time<0 || time>uptime ||
                uptime-time>Math.min(240,now-issued)) return false;
        tap=time;
        return true;
    }

    synchronized long claimPress(int task,RecentLanding owner,long now,long uptime) {
        if (task<0 || task!=coverTask || owner==null || owner!=recipient) return -1;
        coverTask=-1;
        recipient=null;
        return tap>=0 && uptime>=tap && uptime-tap<=320 &&
                now>=issued && now-issued<=480 ? tap : -1;
    }

    synchronized void offer(int task,int side,long time,long now) {
        offer(task,side,time,now,false);
    }

    synchronized void offer(int task,int side,long time,long now,boolean lifted) {
        if (task<0 || (side!=0 && side!=1) || time<0 || time<=issued ||
                time>now || now-time>MAX_AGE) return;
        issued=time; id=task; corner=side; swipe=lifted;
        coverTask=lifted && side==1 ? task : -1;
        recipient=null;
        tap=-1;
    }

    synchronized boolean deliver(int task,long appeared,long now,RecentLanding landing) {
        int side=takeForAppearance(task,appeared,now);
        if (side<0) return false;
        landing.offer(side,now,swipe);
        if (task==coverTask) recipient=landing;
        return true;
    }

    synchronized int take(int task,long now) {
        return takeForAppearance(task,now,now);
    }

    synchronized int takeForAppearance(int task,long appeared,long now) {
        if (task<0 || task!=id || appeared<issued || now<appeared) return -1;
        id=-1;
        return now>=issued && now-issued<=MAX_AGE ? corner : -1;
    }
}
