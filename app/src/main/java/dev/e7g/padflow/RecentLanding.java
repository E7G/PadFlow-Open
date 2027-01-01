package dev.e7g.padflow;

/** Wait for the new task's first visible geometry and focus without polling.
 * Times are elapsedRealtime milliseconds; no lifecycle event extends the deadline. */
final class RecentLanding {
    // One chance per Shell process. Only the Shell thread arms this;
    // the background worker observes cancellation between class loads.
    static final class FirstWindow {
        static final int DELAY=480;
        private long offered=-1;
        private volatile boolean appeared;
        private long started=-1;

        boolean offer(long now,boolean focused,boolean empty,boolean shell) {
            if (appeared || offered>=0 || now<0 || !focused || !empty || !shell) return false;
            offered=now;
            return true;
        }

        void appeared() { appeared=true; }

        boolean due(long now) {
            return !appeared && offered>=0 && now>=offered &&
                    now-offered>=DELAY && now-offered<=DELAY+320;
        }

        boolean begin(long now) {
            if (!due(now) || started>=0) return false;
            started=now;
            return true;
        }

        boolean more(long now) {
            return !appeared && started>=0 && now>=started && now-started<80;
        }
    }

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

    // One per invisible clover swipe. This is not an input lease. A
    // different user, display geometry, side or late callback starts fresh.
    record Stage(int user,int rotation,int width,int height,int side,long at) {
        static final int TTL=240;
        boolean matches(int uid,int r,int w,int h,int corner,long now) {
            return uid==user && rotation==r && width==w && height==h &&
                    side==corner && now>=at && now-at<=TTL;
        }
    }

    // One spare after a second same-column landing. This does not extend
    // the incoming task's much shorter Stage deadline.
    record Reserve(Stage size) {
        static final int DELAY=520, TTL=10000;
        // Once the hidden view has expired, keep only its geometry.
        // One further focus change may prepare a new view, never poll.
        boolean retry(long now,int user,int rotation,int side,int width,int height) {
            return now>=size.at && now-size.at>=TTL && now-size.at<6L*TTL &&
                    user==0 && size.user==user && rotation==1 && size.rotation==rotation &&
                    DockLaunch.isCorner(side) && side==size.side &&
                    width==size.width && height==size.height;
        }
        boolean accepts(Stage target,long now) {
            return target!=null && DockLaunch.isCorner(size.side) && target.side==size.side &&
                    size.user==target.user && size.rotation==target.rotation &&
                    size.width==target.width && size.height==target.height &&
                    size.at<=target.at && target.at<=now && now-size.at<TTL &&
                    now-target.at<=Stage.TTL;
        }
    }

    Stage stage(int uid,int rotation,int sw,int sh,float density,long now) {
        if (!lifted() || visible || now<deadline-1600 || now>deadline-1600+120) return null;
        return geometry(uid,rotation,sw,sh,density,side,now);
    }

    static Stage geometry(int uid,int rotation,int sw,int sh,float density,int side,long now) {
        if (uid<0 || density!=1.75f || (side!=0 && side!=1) ||
                !(rotation==1 && sw==1920 && sh==1200 ||
                  rotation==0 && sw==1200 && sh==1920)) return null;
        return new Stage(uid,rotation,DockCrop.taskWidth(sw,density),
                DockCrop.taskHeight(sh,density),side,now);
    }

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
