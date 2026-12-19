package dev.e7g.padflow;

/** A hint can only be consumed once, by a newly appearing freeform task. */
final class CornerTicket {
    private static final long MAX_AGE=1800;
    private long issued=-1;
    private int id=-1, corner=-1;
    private boolean swipe;

    synchronized void offer(int task,int side,long time,long now) {
        offer(task,side,time,now,false);
    }

    synchronized void offer(int task,int side,long time,long now,boolean lifted) {
        if (task<0 || (side!=0 && side!=1) || time<0 || time<=issued ||
                time>now || now-time>MAX_AGE) return;
        issued=time; id=task; corner=side; swipe=lifted;
    }

    synchronized boolean deliver(int task,long appeared,long now,RecentLanding landing) {
        int side=takeForAppearance(task,appeared,now);
        if (side<0) return false;
        landing.offer(side,now,swipe);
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
