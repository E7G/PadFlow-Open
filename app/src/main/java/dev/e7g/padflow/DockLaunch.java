package dev.e7g.padflow;

/** One explicit recent or sidebar launch, never a general rule for opening a window. */
final class DockLaunch {
    final int task,rotation;
    final int left,top,width,height;
    final long issued;
    final boolean expanding,fromCard,pairedPull;
    final SideTap tap;
    final float fromX,fromY,toX,toY,fromScale,toScale;

    // Only for a matched sidebar drop. The preview already occupies the end rect.
    DockLaunch(int task,int rotation,int x,int y,int w,int h,long now) {
        this(task,rotation,x,y,w,h,now,null);
    }

    DockLaunch(int task,int rotation,int x,int y,int w,int h,long now,SideTap tap) {
        this(task,rotation,x,y,w,h,now,tap,false);
    }

    DockLaunch(int task,int rotation,int x,int y,int w,int h,long now,SideTap tap,boolean pull) {
        this.task=task; this.rotation=rotation; issued=now;
        this.tap=tap;
        pairedPull=pull && tap==null;
        left=x; top=y; width=w; height=h;
        expanding=false; fromCard=false;
        toScale=1; toX=x; toY=y;
        fromScale=tap==null ? 1 : tap.scale;
        fromX=tap==null ? x : tap.x;
        fromY=tap==null ? y : tap.y;
    }

    DockLaunch(int task,int side,int sw,int sh,float d,int x,int y,int w,int h,int rotation,long now) {
        this(task,side,sw,sh,d,x,y,w,h,rotation,now,null);
    }

    static DockLaunch plan(int task,int side,int sw,int sh,float d,int x,int y,int w,int h,
                           int rotation,long now,CardOrigin source) {
        if (task<0 || w<=0 || h<=0 || sw<w || sh<h || x<0 || y<0 || x>sw-w || y>sh-h ||
                !Float.isFinite(d) || d<=0 || rotation<0 || rotation>3) return null;
        if (side < -1 || side>1) return null;
        if (source==null || !source.matches(sw,sh,rotation) || source.fit(w,h)<.05f) {
            if (side==-1) return null;
            source=null;
        }
        return new DockLaunch(task,side,sw,sh,d,x,y,w,h,rotation,now,source);
    }

    private DockLaunch(int task,int side,int sw,int sh,float d,int x,int y,int w,int h,
                       int rotation,long now,CardOrigin source) {
        tap=null;
        pairedPull=false;
        this.task=task; this.rotation=rotation; issued=now;
        left=x; top=y; width=w; height=h;
        expanding=side==-1;
        fromCard=source!=null;
        toScale=expanding ? 1 : Math.min(.78f,LiftDock.scale(sw,sh,d,w,h));
        toX=expanding ? x : LiftDock.left(side,sw,d,w*toScale);
        toY=expanding ? y : LiftDock.top(sh,d);
        if (fromCard) {
            fromScale=source.fit(w,h);
            fromX=source.centerX-w*fromScale*.5f;
            fromY=source.top;
        } else {
            // Swipe's static cover already settled at the corner.
            fromScale=toScale;
            fromX=toX;
            fromY=toY;
        }
    }

    boolean matches(int id,int currentRotation,int x,int y,int w,int h,long now) {
        return task==id && rotation==currentRotation && issued<=now && now-issued<=900 &&
                left==x && top==y && width==w && height==h;
    }

    // A local preview is never a launch request. Transfer its clock only
    // to an identical, newly armed normal window, not a drag or sidebar.
    boolean continues(DockLaunch preview) {
        return expanding && fromCard && preview!=null && preview.expanding && preview.fromCard &&
                preview.matches(task,rotation,left,top,width,height,issued) &&
                issued-preview.issued<=320 && fromX==preview.fromX && fromY==preview.fromY &&
                fromScale==preview.fromScale;
    }

    // Only an already landed swipe, not a drag, sidebar or notification.
    // Compare the cropped edges, allowing rounding in thumbnail coordinates.
    boolean covers(int id,int turn,long now,float l,float t,float r,float b) {
        return !expanding && !fromCard && toScale<1 && task==id && turn==rotation &&
                now>=issued && now-issued<=240 && l<r && t<b &&
                Math.abs(toX-l)<=2 && Math.abs(toY-t)<=2 &&
                Math.abs(toX+width*toScale-r)<=2 && Math.abs(toY+height*toScale-b)<=2;
    }

    boolean fresh(long now) { return now>=issued && now-issued<=80; }

    static final int COVER_MS=280;
    boolean freshForCover(long now) {
        return !expanding && !fromCard && toScale<1 && now>=issued && now-issued<=COVER_MS;
    }

    // Only measured corner slots on the primary display. Never
    // infer orientation from aspect ratio (reverse rotations differ).
    static final int COVER_HEIGHT=277;
    static int coverWidth(int turn,float sw,float sh) {
        if (turn==1 && sw==1920 && sh==1200) return 224;
        if (turn==0 && sw==1200 && sh==1920) return 192;
        return 0;
    }

    static boolean isCorner(int side) { return side==0 || side==1; }

    // Only a measured fixed child can switch its input region without
    // renegotiating window dimensions. The parent still owns placement.
    static boolean fixedCover(int turn,int sw,int sh,int densityDpi,int w,int h) {
        return densityDpi==280 && w>0 && w==coverWidth(turn,sw,sh) && h==COVER_HEIGHT;
    }

    static boolean coverBounds(int side,int turn,float sw,float sh,float x,float y,float w,float h) {
        int expected=coverWidth(turn,sw,sh);
        return expected!=0 && isCorner(side) && Math.round(x)==(side==0 ? 21 : sw-21-expected) &&
                Math.round(y)==70 &&
                Math.round(w)==expected && Math.round(h)==COVER_HEIGHT;
    }

    // Before a launch receipt exists, accept only the measured corner
    // footprint, with the same edge rounding tolerance as covers().
    static boolean stageBounds(int side,int turn,int sw,int sh,int densityDpi,
                               float l,float t,float r,float b) {
        int w=coverWidth(turn,sw,sh);
        if (w==0 || !isCorner(side) || densityDpi!=280) return false;
        int x=side==0 ? 21 : sw-21-w;
        return Math.abs(l-x)<=2 && Math.abs(t-70)<=2 &&
                Math.abs(r-x-w)<=2 && Math.abs(b-70-COVER_HEIGHT)<=2;
    }

    boolean coverSlot(int id,int turn,int sw,int sh,int side,long now) {
        return id==task && task>=0 && rotation==turn && freshForCover(now) &&
                coverBounds(side,turn,sw,sh,toX,toY,width*toScale,height*toScale);
    }

    // Quickstep can omit a second starting surface only for a fresh
    // landed swipe. A card drag, sidebar or notification has no such tile.
    boolean replaceSplash(int id,int turn,int sw,int sh,int side,long now,boolean aligned) {
        return aligned && fresh(now) && coverSlot(id,turn,sw,sh,side,now);
    }

    private static final String STATE="com.android.quickstep.task.thumbnail.TaskThumbnailUiState$";
    static final String SNAPSHOT=STATE+"SnapshotSplash";
    static boolean keepsTile(String state,boolean gridShown) {
        return SNAPSHOT.equals(state) || (!gridShown && (STATE+"Uninitialized").equals(state));
    }

    static final class Contact {
        private long down=-1,last;
        private int pointer;
        private float x,y;
        private boolean done;
        private long draining=-1;
        boolean active() { return down>=0 && !done; }

        // Fade finished during a press. The real task is above this tile.
        // Let that stream finish, within BOTH the original tap and launch
        // budgets. Never start a new DOWN or renew the deadline on MOVE.
        boolean draining() { return draining>=0; }
        long drain(long now,long launchAge) {
            if (!active() || draining() || now<last || now-down>=180 ||
                    launchAge<0 || launchAge>=COVER_MS) return 0;
            long wait=Math.min(COVER_MS-launchAge,180-(now-down));
            draining=now+wait;
            return wait;
        }
        void cancel() { done=true; }

        // Android DOWN / UP / MOVE. One pointer, one complete in-bounds
        // tap. Multitouch, CANCEL and movement retire this press forever.
        boolean receive(int action,long start,long time,int id,float u,float v,int w,int h,int slop) {
            if (done) return false;
            if (!(u>=0 && u<w && v>=0 && v<h) || start<0 || id<0 ||
                    time<start || time-start>180 || time<last || (draining>=0 && time>draining)) {
                cancel();
                return false;
            }
            if (action==0 && down<0) {
                down=start; last=time; pointer=id; x=u; y=v;
                return false;
            }
            last=time;
            float dx=x-u,dy=y-v;
            if (start!=down || id!=pointer || dx*dx+dy*dy>slop*slop || (action!=1 && action!=2)) {
                cancel();
                return false;
            }
            done=action==1;
            return done;
        }
    }

    // Four refresh intervals including the last opaque transaction. A matching
    // task number alone is not enough: it can be a different swipe.
    long coveredDuration(DockLaunch owner,long original,long fade,float hz,float scale,long now) {
        return owner==this && toScale<1 && now>=issued && now-issued<=320 &&
                hz>=59 && hz<=61 && scale==1 && original==300 && fade==100 &&
                boundsDuration(original,fade)==fade ? 64 : fade;
    }

    // Only for an exact notification OPEN with an overlapping peer.
    // Keep the host bounds animator alive for the whole 100 ms: it also
    // submits the final opaque state. Never retime recents or a side tap.
    long fadeDuration(long original,long alpha,float animationScale) {
        return pairedPull && animationScale==1 && original==300 && alpha==100 &&
                boundsDuration(original,alpha)==alpha ? 88 : alpha;
    }

    // A swipe already landed on the live surface. The launcher still needs
    // the alpha animator and the matching frame transactions, not another
    // 200 ms of identical positions after the crossfade ends.
    long boundsDuration(long original,long alpha) {
        return !expanding && !fromCard && fromX==toX && fromY==toY && fromScale==toScale &&
                original==300 && alpha==100 ? alpha : original;
    }
}
