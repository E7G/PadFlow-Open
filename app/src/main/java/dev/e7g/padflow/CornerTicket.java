package dev.e7g.padflow;

/** A hint can only be consumed once, by a newly appearing freeform task. */
final class CornerTicket {
    private static final long MAX_AGE=1800;
    private long issued=-1;
    private int id=-1, corner=-1;
    private boolean swipe;
    private int coverTask=-1;
    private RecentLanding recipient;
    record Press(long down,long centerUp) {
        static final Press NONE=new Press(-1,-1);
    }
    private long tap=-1,centerUp=-1;
    // A DOWN on the launcher can outlive Shell's finish transaction by
    // a frame. Only wake the original owner; never keep its window alive.
    private static final int GRACE=64;
    private long finished,cutoff;
    private java.lang.ref.WeakReference<Runnable> wake;

    synchronized boolean awaitPress(int task,RecentLanding owner,long now,long uptime,Runnable post) {
        if (post==null || wake!=null || task<0 || task!=coverTask || owner==null ||
                owner!=recipient || tap>=0 || uptime<0 || now<issued || now-issued>320) return false;
        finished=now;
        cutoff=uptime;
        wake=new java.lang.ref.WeakReference<>(post);
        return true;
    }

    private boolean withinGrace(long now,long uptime) {
        return now>=finished && now-finished<=GRACE && uptime>=cutoff && uptime-cutoff<=GRACE;
    }

    synchronized void cancelWait(Runnable post) {
        if (post!=null && wake!=null && wake.get()==post) retire();
    }

    private void retire() {
        coverTask=-1;
        recipient=null;
        wake=null;
    }

    // The launcher only acknowledges a completed tap on its own pinned
    // tile. No MotionEvent, arbitrary command or app content crosses IPC.
    boolean pressed(int task,long stamp,long time,long now,long uptime) {
        return pressed(task,stamp,time,now,uptime,-1);
    }

    synchronized boolean pressed(int task,long stamp,long time,long now,long uptime,long end) {
        if (task<0 || task!=coverTask || issued!=stamp || tap>=0 ||
                now<issued || now-issued>320 || time<0 || time>uptime ||
                uptime-time>Math.min(240,now-issued)) return false;
        // Missing or inconsistent completion timing can only be a single.
        long proof=end>=time && end<=uptime && end-time<=180 ? end : -1;
        if (wake!=null) {
            Runnable post=wake.get();
            if (post==null || time>cutoff || !withinGrace(now,uptime)) return false;
            tap=time; centerUp=proof;
            // This callback only posts to the owning Shell queue.
            post.run();
        } else { tap=time; centerUp=proof; }
        return true;
    }

    synchronized Press claimPress(int task,RecentLanding owner,long now,long uptime) {
        return claimPress(task,owner,now,uptime,null);
    }

    synchronized Press claimPress(int task,RecentLanding owner,long now,long uptime,Runnable post) {
        if (task<0 || task!=coverTask || owner==null || owner!=recipient) return Press.NONE;
        if (wake==null ? post!=null : post==null || wake.get()!=post) return Press.NONE;
        boolean valid=wake==null || withinGrace(now,uptime);
        retire();
        return valid && tap>=0 && uptime>=tap && uptime-tap<=320 &&
                now>=issued && now-issued<=480 ? new Press(tap,centerUp) : Press.NONE;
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
        wake=null;
        tap=centerUp=-1;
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
