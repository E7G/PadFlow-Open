package dev.e7g.padflow;

/** One explicit selection. This only acknowledges a start, never requests one. */
final class SideArrival {
    static final String BRIDGE="dev.e7g.padflow.side.arrival";
    static final String COOKIE="android.activity.launchCookie";
    static final int WATCH=1, COMMITTED=2, LINKED=3, RELEASE=4, REFRESH=5, READY=6, RETIRE=7;
    // A real sidebar click may ask once whether it selected the very
    // window that owned focus before the picker. No task handle in IPC.
    static final String RETURNABLE="dev.e7g.padflow.side.returnable";
    static final int CURRENT=8, CHECK_MS=40;
    static final int KEEP=-2, DEFAULT=-1;
    private boolean checked;
    boolean checkCurrent(int sender,int orientation,long sent,long now) {
        if (checked || !available(sender,orientation,now) ||
                sent<opened || sent>now || now-sent>CHECK_MS) return false;
        checked=true;
        return true;
    }

    static boolean sameWindow(Object previous,Object live,Object app,Object top,Object base,
                              int user,int owner) {
        return previous!=null && previous==live &&
                SideLanding.Reuse.matches(app,top,base,user,owner);
    }

    static final long WAIT_MS=240;
    // A paired click can cause the system to change a background task's
    // mode before starting OPEN. Retain only the exact landing, never
    // lengthen the capability for exchanging decoration handles.
    static final String LANDING_SENT="dev.e7g.padflow.side.sent";
    static final long PAIR_MS=420;
    static long pairWindow(long sent,long now) {
        return sent>=0 && now>=sent && now-sent<=WAIT_MS ? PAIR_MS-(now-sent) : WAIT_MS;
    }

    static boolean pairedRoot(int type,int flags,int mode,boolean root,boolean exact,
                              int rotation,int from,int to,boolean cookie) {
        return type==1 && flags==0 && (mode==1 || mode==3) && root && exact && cookie &&
                rotation>=0 && rotation<=3 && from==rotation && to==rotation;
    }

    // A TO_FRONT change inside OPEN may finish an existing paired slide,
    // but is never by itself permission to start a new placement.
    static boolean finishPair(int mode,boolean paired,Object preview,Object incoming) {
        return (mode==1 || (mode==3 && paired)) && preview!=null && preview.equals(incoming);
    }

    static boolean stationary(boolean pair,int mode,boolean exact,int expected,int actual,
                              long sent,long now) {
        return pair && (mode==1 || mode==3) && exact && expected==actual && actual>=0 && actual<=3 &&
                sent>=0 && now>=sent && now-sent<=PAIR_MS && (mode==3 || now-sent>WAIT_MS);
    }

    static final long PULL_WAIT_MS=360;
    // Long launches can outlive the row gesture. No additional time to
    // change a request: only wait for the already placed root to arrive.
    static final int PLACED_MS=640;
    static final int FADE_MS=140;

    // Keep the entire claim / commit / timeout sequence on one queue.
    // Never move task work or the normal launch callback to that queue.
    static boolean offloadOffer(boolean clover,boolean worker,Object animation,
                                 Object current,Object main,boolean alive) {
        return clover && worker && alive && animation!=null && current!=null && main!=null &&
                animation!=current && animation!=main;
    }

    static boolean acceptRetire(int shell,int sender,long sent,long now) {
        return shell>=0 && sender==shell && sent>=0 && now>=sent && now-sent<=WAIT_MS;
    }

    // One ephemeral mailbox per launch. A clock reversal, an old
    // acknowledgement or an unclaimed offer cannot stop the local preview.
    static final class Receipt {
        private final int home;
        private final long start;
        private boolean claimed,done;

        Receipt(int home,long start) { this.home=home; this.start=start; }
        boolean take(int sender,long now,boolean retire) {
            if (done || sender!=home || home<0 || start<0 || now<start ||
                    now-start>WAIT_MS || retire!=claimed) return false;
            if (retire) done=true;
            else claimed=true;
            return true;
        }
    }

    // A notification may have no resolvable target. Do not guess which
    // activity it will start. Only an exact new root in the matching shell
    // request may receive bounds; an existing task always keeps WM's choice.
    static final class Request {
        private final long sent;
        private Object transition,owner;
        private boolean used;
        Request(long sent) { this.sent=sent; }

        boolean arm(Object id,Object organizer,long now,boolean cookie,int type,int flags,
                    boolean ordinary,boolean visible,boolean requested,boolean known,int count) {
            if (used || transition!=null || id==null || organizer==null || !cookie ||
                    type!=1 || flags!=0 || !ordinary || visible || !requested || known || count!=1 ||
                    sent<0 || now<sent || now-sent>120) return false;
            transition=id; owner=organizer;
            return true;
        }

        boolean take(Object id,Object organizer,long now,boolean vacant) {
            if (used || transition==null || transition!=id || owner!=organizer) return false;
            used=true;
            transition=owner=null;
            return vacant && now>=sent && now-sent<=120;
        }
    }

    // One-way signal from Shell to the shade. The target is geometry only;
    // it cannot start or move a task. A centered launch has no peer plan.
    static final class Target {
        final int rotation,user,x,y,w,h;
        final boolean paired;
        volatile boolean committed;
        final boolean deferred;
        volatile boolean placed;
        boolean linked; // published by the committed write
        Target(int rotation,int user,int x,int y,int w,int h) {
            this(rotation,user,x,y,w,h,null);
        }
        Target(int rotation,int user,int x,int y,int w,int h,SideLanding.Plan plan) {
            this(rotation,user,x,y,w,h,plan,false);
        }
        Target(int rotation,int user,int x,int y,int w,int h,SideLanding.Plan plan,boolean request) {
            this.rotation=rotation; this.user=user;
            boolean exact=plan!=null && plan.user()==user && plan.rotation()==rotation &&
                    plan.target(x,y,w,h);
            // A free slot still needs an exact OPEN, but never a peer slide.
            deferred=request && exact;
            paired=exact && x<plan.px()+plan.pw() && x+w>plan.px();
            this.x=x; this.y=y; this.w=w; this.h=h;
        }
        boolean guardedPair() { return deferred && paired; }
        long observationMs() { return guardedPair() ? PLACED_MS : PULL_WAIT_MS; }

        boolean exact(int start,int end,int left,int top,int width,int height) {
            return start==rotation && end==rotation && x==left && y==top && w==width && h==height;
        }
        SideArrival observe(int orientation,long sent,long now,SideLanding.Plan plan) {
            if (rotation<0 || rotation>3 || orientation!=rotation || user<0 || sent<0 ||
                    x<0 || y<0 || w<=0 || h<=0 || now<sent || now-sent>PULL_WAIT_MS) return null;
            if (plan!=null) return plan.user()==user ? pull(plan,rotation,x,y,w,h,sent,now) : null;
            SideArrival gate=new SideArrival(-1,rotation,user,sent);
            gate.pull=true;
            gate.selected=sent;
            return gate;
        }
    }
    static boolean parkedDisplay(int bound,int slot,int current,int layout,
                                 float width,float height,int liveWidth,int liveHeight) {
        return current>=0 && current<=3 && current==bound && current==slot && current==layout &&
                liveWidth>0 && liveHeight>0 && width==liveWidth && height==liveHeight;
    }

    // Only the explicit launcher runner wraps companion CHANGE tasks in a
    // new parent using their start bounds. Exclude desktop and split opens.
    static boolean launcherOpen(String runner,int type,int mode,int activity,int window,int display,
                                boolean root,int from,int to) {
        return "QuickstepLaunch".equals(runner) && (type==1 || type==3) &&
                (mode==1 || mode==3) && activity==1 && window==1 && display==0 && root &&
                from>=0 && from<=3 && from==to;
    }

    // Quickstep reparents the task at local (0,0). During this one
    // transition a focus repaint must use parent-relative coordinates.
    static final class LaunchFrame {
        private final Object transition;
        private final int left,top;
        final int rotation;
        float x,y,sx,sy;

        LaunchFrame(Object owner,int rotation,int left,int top,float scaleX,float scaleY) {
            transition=owner;
            this.rotation=rotation;
            this.left=left;
            this.top=top;
            submitted(left,top,scaleX,scaleY);
        }

        // A focus change with no visual participants may be folded into
        // the OPEN. A real second transition must retain its own geometry.
        static boolean emptyFront(int count,boolean aborted,int type,int flags,int roots,int changes) {
            return count==1 && aborted && type==3 && flags==0 && roots==0 && changes==0;
        }
        static <T> T last(T parent,T start,T finish) {
            return finish!=null ? finish : start!=null ? start : parent;
        }

        boolean owns(Object owner) { return owner!=null && owner==transition; }
        float localX(float x) { return x-left; }
        float localY(float y) { return y-top; }
        void submitted(float x,float y,float sx,float sy) {
            this.x=x; this.y=y; this.sx=sx; this.sy=sy;
        }
    }

    // The old task is not a participant in a standalone notification OPEN.
    // Never infer that from the number of visible windows alone.
    static boolean isolatedOpen(int type,int flags,int roots,int changes,boolean topLevel,
                                int from,int to) {
        return type==1 && flags==0 && roots==1 && changes==1 && topLevel &&
                from>=0 && from<=3 && from==to;
    }

    // Activity exit and preview cleanup are independent. Only a linked
    // commit may start closing the activity before the preview fades.
    static final class Exit {
        private boolean linked,hidden,released,ended;

        boolean link() {
            if (linked || hidden || ended) return false;
            linked=true;
            return true;
        }
        // Only the decorative plate can finish early. Leave the icon's
        // 100 ms clock, popup teardown and peer release handshake alone.
        int plateDuration(int duration) {
            return linked && duration==FADE_MS ? 112 : duration;
        }

        boolean faded() { hidden=true; return ready(); }
        boolean release() { released=true; return ready(); }
        private boolean ready() {
            if (ended || !hidden || (linked && !released)) return false;
            ended=true;
            return true;
        }
    }
    private final int uid,rotation,user;
    private final long opened;
    private long selected=-1;
    private boolean matched,done,returningPull,newOpen;
    private boolean pull;
    private Object placedTransition,placedRoot;

    // Only Shell holds these identities. A mode-3 change is not a new
    // request. It can acknowledge an existing one in its own OPEN only.
    void placed(Object transition,Object root) {
        if (!pull || matched || placedTransition!=null || transition==null || root==null) return;
        placedTransition=transition;
        placedRoot=root;
    }

    boolean placedChange(Object transition,Object root,int type,int flags,int mode,
                         boolean topLevel,boolean exact,int from,int to,boolean cookie) {
        return placedTransition!=null && placedTransition==transition && placedRoot.equals(root) &&
                pairedRoot(type,flags,mode,topLevel,exact,rotation,from,to,cookie);
    }
    private long matchedAt;

    SideArrival(int uid,int rotation,int user,long now) {
        this.uid=uid; this.rotation=rotation; this.user=user; opened=now;
    }

    // In-process only. No Messenger and no authority to start an activity.
    static SideArrival pull(SideLanding.Plan plan,int rotation,int x,int y,int width,int height,
                            long sent,long now) {
        if (plan==null || sent<plan.time() || !plan.valid(rotation,now) ||
                now<sent || now-sent>PULL_WAIT_MS || !plan.target(x,y,width,height))
            return null;
        SideArrival gate=new SideArrival(-1,rotation,plan.user(),sent);
        gate.pull=true;
        gate.selected=sent;
        return gate;
    }

    // The solo sidebar has no peer rectangle to refresh. Ask only on a
    // real row press, never while browsing idly. A new watcher is not an
    // extension of the original split, convert or return-to-peer request.
    static final String SOLO="dev.e7g.padflow.side.solo";
    static final int REPLACE_SOLO=9;
    static boolean due(long opened,long now) {
        return opened>=0 && now>=opened && now-opened>=SidePair.LIFETIME-10_000;
    }

    boolean replaceSolo(int sender,int orientation,long sent,long now,
                        boolean solo,boolean idle,int picker) {
        return solo && idle && picker>=0 && due(opened,sent) &&
                now>=sent && now-sent<=WAIT_MS && requestReplacement(sender,orientation,now);
    }

    private long refreshed=-1;
    private boolean identity(int sender,int orientation,long now) {
        return !pull && uid>=0 && uid==sender && user>=0 && orientation==rotation && selected<0 &&
                opened>=0 && now>=opened;
    }

    private boolean available(int sender,int orientation,long now) {
        return identity(sender,orientation,now) && now-opened<=SidePair.LIFETIME;
    }

    // Don't return an eight-second hint on a channel about to expire.
    // This never moves the deadline or authorizes WATCH on an expired channel.
    boolean needsReplacement(long now) {
        return due(opened,now);
    }

    boolean requestReplacement(int sender,int orientation,long now) {
        return needsReplacement(now) && identity(sender,orientation,now) && throttle(now);
    }

    boolean refresh(int sender,int orientation,long now) {
        return available(sender,orientation,now) && throttle(now);
    }

    private boolean throttle(long now) {
        if (refreshed>=0 && now-refreshed<500) return false;
        refreshed=now;
        return true;
    }

    boolean arm(int sender,int orientation,long now) {
        if (!available(sender,orientation,now)) return false;
        selected=now;
        return true;
    }

    private long pairSent=-1;
    long pair(long sent) {
        if (!pull && !matched && !advised && !done && pairSent<0 && opened>=0 && sent>=opened &&
                selected>=sent && selected-sent<=WAIT_MS) pairSent=sent;
        return pairSent>=0 ? pairWindow(pairSent,selected) : WAIT_MS;
    }

    boolean paired() { return pairSent>=0; }
    boolean late(long now) { return paired() && now-pairSent>WAIT_MS; }

    private boolean live(int orientation,long now) {
        return !done && selected>=0 && orientation==rotation && now>=selected &&
                (paired() ? now-pairSent<=PAIR_MS :
                 now-selected<=(placedTransition!=null ? PLACED_MS : pull ? PULL_WAIT_MS : WAIT_MS));
    }

    // Only the sidebar can leave early. An advisory never consumes the
    // OPEN or supplies the confirmation that authorizes a peer move.
    private boolean advised,converted;

    boolean advise(int mode,int taskUser,int orientation,boolean cookie,long now) {
        if (advised || matched || pull || (mode!=1 && !(paired() && mode==3)) || taskUser!=user || !cookie ||
                !live(orientation,now)) return false;
        advised=true;
        return true;
    }

    boolean needsReady() { return matched && !pull && !advised && !converted && !done; }

    // OPEN may contain a CHANGE for the root and an OPEN for its child.
    // Acknowledge the root only, without a READY, peer move or longer wait.
    boolean conversion(int type,int flags,int mode,boolean root,boolean fullscreen,boolean exact,
                       int from,int to,int orientation,int owner,boolean cookie,long now) {
        if (pull || paired() || advised || matched || !live(orientation,now) || !cookie ||
                type!=1 || flags!=0 || mode!=6 || !root || !fullscreen || !exact ||
                orientation<0 || orientation>3 || from!=rotation || to!=rotation || owner!=user)
            return false;
        converted=true;
        matched=true;
        matchedAt=now;
        return true;
    }

    boolean match(int mode,int taskUser,int orientation,boolean cookie,long now) {
        return match(mode,taskUser,orientation,cookie,now,false);
    }

    boolean match(int mode,int taskUser,int orientation,boolean cookie,long now,boolean verified) {
        boolean placed=placedTransition!=null;
        if (placed!=verified || !cookie || matched || taskUser!=user || !live(orientation,now) ||
                (mode!=1 && (mode!=3 || (pull && !placed)))) return false;
        if (late(now) && !advised) return false;
        matched=true;
        newOpen=mode==1;
        returningPull=placed && mode==3;
        matchedAt=now;
        return true;
    }

    static boolean pullPose(int mode,boolean guarded,boolean exact,int expected,int current,
                            int end,long sent,long now) {
        return guarded && (mode==1 || mode==3) && exact && expected>=0 && expected<=3 &&
                current==expected && end==current && sent>=0 && now>=sent && now-sent<=PLACED_MS;
    }

    static boolean anchor(int mode,boolean cookie,boolean sameRect,int expected,int actual,long start,long now) {
        return mode==1 && cookie && sameRect && expected>=0 && expected<=3 && actual==expected &&
                start>=0 && now>=start && now-start<=WAIT_MS;
    }

    // A matched token is necessary but not enough. Only the real
    // committed listener publishes the timestamp, never the READY path.
    private volatile long confirmed=-1;
    void confirm(long stamp) { confirmed=stamp; }

    // The Shell frame ending is not itself proof that the OPEN landed.
    // Only borrow the listener's timestamp for the same advised new root.
    static final int AFTER_TRAVERSAL=6;
    long afterTraversal(int mode,Object advisedRoot,Object incoming,int orientation,long now) {
        if (!matched || now<matchedAt || !live(orientation,now) || mode!=1 ||
                !newOpen || !paired() || pull || !advised || advisedRoot==null ||
                !advisedRoot.equals(incoming)) return -1;
        return confirmed;
    }

    // An exact paired OPEN can commit before the old task loses focus.
    // READY, an unrelated root or merely bringing a task forward cannot
    // authorize moving the focused window. Only the commit winner asks.
    boolean focusInTransit(int mode,Object advisedRoot,Object incoming,long stamp) {
        return done && newOpen && !pull && paired() && advised && mode==1 &&
                advisedRoot!=null && advisedRoot.equals(incoming) && stamp>=0 && stamp==confirmed;
    }

    // A confirmed launch can become visible between two slow host calls.
    // Only the stack installing the first two grips may make these checks.
    static final int QUEUE=0, BEGIN=1, TOP_HOST=2, BOTH_HOSTS=3, TOP_LAYOUT=4, BOTH_LAYOUTS=5;
    private int checkpoint;
    // Only the exact root previously admitted by the organizer may
    // catch its commit during grip installation. No general pull fast path.
    private boolean mountingRoot(Object expected) {
        return !pull || (returningPull && placedRoot.equals(expected));
    }

    boolean progress(int stage,Object expected,Object current,int owner,int orientation,long now) {
        if (stage!=checkpoint+1 || stage>BOTH_LAYOUTS || !mountingRoot(expected) || !matched ||
                now<matchedAt || !live(orientation,now) || owner!=user ||
                expected==null || !expected.equals(current)) return false;
        checkpoint=stage;
        return confirmed>=0;
    }

    long beforeGrips(Object expected,Object current,int owner,int orientation,long now) {
        long stamp=confirmed;
        if (stamp<0 || !mountingRoot(expected) || !matched || now<matchedAt || !live(orientation,now) ||
                owner!=user || expected==null || !expected.equals(current)) return -1;
        return stamp;
    }

    boolean commit(int orientation,long now) {
        if (!matched || now<matchedAt || !live(orientation,now)) return false;
        done=true;
        return true;
    }
}
