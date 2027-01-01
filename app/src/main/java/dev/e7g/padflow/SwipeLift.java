package dev.e7g.padflow;

/** A continuation of a system swipe. Quickstep still owns the final target. */
final class SwipeLift {
    // A short hold can finish just below the quarter-screen line. Allow
    // one percent for the navigation inset and touch noise, for cues only.
    static final float GUIDE_LIMIT=.76f;

    // Remember the first upward crossing, not the late pause position.
    // This is geometry only; it does not grant a corner or a launch.
    static final class Approach {
        float downX;
        private float downY;
        private int width,height;
        float x,y;
        private static final int DIAGONAL_MS=85, STRAIGHT_MS=165;
        private boolean checkedEarly;
        boolean crossed;
        void start(float px,float py) {
            downX=px; downY=py;
            crossed=checkedEarly=false;
        }
        boolean upward(float px,float py) {
            if (py<0 || px<0 || !Float.isFinite(px+py+downX+downY)) return false;
            float rise=downY-py;
            // The consumer can precede the launcher view. Keep a possible
            // high diagonal eligible for the bounded idle recheck; only
            // sample(), with real display dimensions, can admit it.
            return rise>0 && (Math.abs(px-downX)<=rise*1.32f || rise>=.30f*downY);
        }

        // Only queue a recheck for a substantial fast rise. A running card,
        // its actual screen size and the ordinary age test are still required.
        boolean fastRise(float px,float py) {
            return upward(px,py) && downY>0 && py<=downY*GUIDE_LIMIT;
        }

        // Late remote handles may arrive inside the polling interval.
        // Limit this extra opportunity to an already complete short diagonal.
        boolean shortLane(float px,float py,int w,int h,float d) {
            return w>h && h>0 && d>0 && Float.isFinite(d) && downX>=0 && downX<w &&
                    downY>=h*.85f && downY<=h && px>=0 && px<w && py>=h*.32f &&
                    fastRise(px,py) && (!crossed || (width==w && height==h)) &&
                    reach(px,py,downX,w,h,d)>=.999f;
        }

        boolean remoteLane(float px,float py,int w,int h,float d,int rotation) {
            if (w>=h) return shortLane(px,py,w,h,d);
            // Upright: only a complete central diagonal in the lower half.
            // Reuse the actual reach curve, not its near-corner preview.
            int radius=cornerRadius(w,h,d);
            return d==1.75f && LiftCue.portraitLane(w,h,radius,rotation) &&
                    Math.abs(downX-w*.5f)<=56*d && downY>=h*.85f && downY<=h &&
                    px>=radius && px<=w-radius && py>h*.5f && fastRise(px,py) &&
                    (!crossed || (width==w && height==h)) && reach(px,py,downX,w,h,d)==1;
        }

        // An idle host callback may supply the clock, never new travel.
        // Keep the working band clear of both the edge and corner pickup.
        boolean quietLane(float px,float py,int w,int h,float d) {
            if (!fastRise(px,py) || w<=0 || h<=0 || !(d>0) || !Float.isFinite(d) ||
                    py<h*.5f || py>h*GUIDE_LIMIT || Math.abs(px-downX)>6*d) return false;
            int edge=2*cornerRadius(w,h,d);
            return px>=edge && px<=w-edge && downX>=edge && downX<=w-edge &&
                    (!crossed || (width==w && height==h && Math.abs(px-x)<=6*d));
        }

        // A MOVE at 72–84 ms can start the normal 24 ms cooldown even
        // though a diagonal can never attach then. Permit one real MOVE
        // in the gap. No alarm, and a miss must not defer the regular try.
        boolean firstDiagonal(long age,float px,float py,boolean regular) {
            if (checkedEarly || age<DIAGONAL_MS) return false;
            if (regular || age>=Preview.FIRST+Preview.INTERVAL) {
                checkedEarly=true;
                return false;
            }
            if (!fastRise(px,py) || Math.abs(px-downX)<(downY-py)*.25f) return false;
            checkedEarly=true;
            return true;
        }

        boolean sample(float px,float py,int w,int h,float d,long age) {
            if (w<=0 || h<=0 || !(d>0) || age<0 ||
                    !Float.isFinite(px+py+downX+downY+d) || px<0 || px>=w || py<0 || py>=h ||
                    downY<h*.85f || downY>h || downX<0 || downX>=w) return false;
            if (crossed && (width!=w || height!=h)) return false;
            float rise=downY-py,side=Math.abs(px-downX);
            // Keep the corner lane short enough for a comfortable one-handed
            // pull while retaining the real edge/slope checks below.
            if (rise<Math.min(128*d,.16f*h)) return false;
            if (side>rise*1.32f) {
                // A thumb starting on the opposite side can travel further
                // sideways than the fixed slope allows. Require real lift
                // out of the switching lane and a ray that reaches the far
                // edge no lower than the actual corner. No extra hit area.
                if (w<=h || rise<.30f*h) return false;
                float reach=px>downX ? w-downX : downX;
                if (reach<=w*.5f || rise*reach<side*(downY-cornerRadius(w,h,d))) return false;
            }
            if (!crossed) {
                // Even with a late remote target, start at the point where
                // this stroke crossed the working band, not inside a corner.
                float band=Math.min(.80f*h,downY-Math.min(128*d,.16f*h));
                y=Math.max(py,band);
                x=downX+(px-downX)*(downY-y)/rise;
                width=w; height=h;
                crossed=true;
            }
            return age>=DIAGONAL_MS && (side>=Math.min(42*d,w*.065f) || age>=STRAIGHT_MS);
        }
    }

    // The last MOVE can precede the host's task, layout or animation
    // handles. Only revisit an idle stroke. Never replay or retain input.
    static final class Preview {
        static final int FIRST=72, INTERVAL=24, MAX_WAIT=120;
        private static final int MAX_TRIES=4;
        private int tries,task;
        private boolean awakened,hostOnly;
        private long idleWake=-1;
        private long freshAfter=-1;
        private Object gesture,owner;
        private long last=-1,next=-1,gate=-1;
        void clear() {
            tries=0;
            awakened=hostOnly=false;
            idleWake=-1;
            freshAfter=-1;
            gesture=owner=null;
            last=next=gate=-1;
        }
        boolean pending() { return gesture!=null; }
        // Only a matched idle recheck has already waited for this MOVE.
        // A live MOVE updates last first, so it cannot inherit the wait.
        long fadeWait(long now) {
            if (idleWake>=0) return now==idleWake ? now-last : 0;
            return pending() && tries>0 && now>last && now-gate<=MAX_WAIT ? now-last : 0;
        }

        long lastMove() { return last; }
        boolean arm(Object state,int id,Object current,long time) {
            return arm(state,id,current,time,0);
        }
        boolean arm(Object state,int id,Object current,long time,long firstPoll) {
            if (pending() || state==null || id<0 || time<0 ||
                    firstPoll<0 || firstPoll-time>FIRST) return false;
            gesture=state; task=id; owner=current;
            last=time;
            gate=Math.max(time,firstPoll);
            next=gate+INTERVAL;
            return true;
        }
        void moved(long time) {
            if (hostOnly) { clear(); return; }
            idleWake=-1;
            if (pending() && time>last) {
                last=time;
                gate=Math.max(time,gate);
                next=gate+INTERVAL;
            }
        }
        long due(long now) {
            return pending() && !hostOnly && tries<MAX_TRIES && now>=last && now-gate<=MAX_WAIT ? next : -1;
        }
        private boolean quietWindow(long down,long now) {
            return pending() && !awakened && owner!=null && tries>0 &&
                    down>=0 && last>=down && now>=last && now-down<=240 &&
                    now-last>=FIRST && now-last<=FIRST+MAX_WAIT;
        }

        // Four polls may finish before the very first remote target. No
        // extra timer: keep the owner only for its own start callback.
        boolean awaitHost(long down,long now) {
            if (due(now)>=0 || !quietWindow(down,now)) return false;
            hostOnly=true;
            freshAfter=-1;
            return true;
        }

        boolean wakeQuiet(long down,long now,Object state,int id,Object current,boolean started) {
            if (!started || !quietWindow(down,now) || now-down<Approach.STRAIGHT_MS ||
                    gesture!=state || task!=id || owner!=current) return false;
            awakened=true;
            freshAfter=-1;
            idleWake=now;
            return true;
        }

        // Reuse only a real, quiet MOVE of this exact pending gesture.
        // Unlike a fresh sample this must start its visible dwell NOW.
        boolean wakeDiagonal(long down,long now,Object state,int id,Object current,boolean started) {
            if (awakened || !started || current==null || current!=owner || gesture!=state ||
                    task!=id || down<0 || last-down<Approach.DIAGONAL_MS || now-down>240 ||
                    now-last<INTERVAL || now-last>4*INTERVAL || due(now)<0) return false;
            awakened=true;
            freshAfter=-1;
            return true;
        }

        // A real host callback may precede the next eligible MOVE. Only
        // revisit a recent sample in the guide band, never inside a corner.
        // Neither consume an idle attempt nor move its original deadline.
        boolean wake(long down,long now,Object state,int id,Object current,boolean started,
                     float y,int height) {
            if (awakened || !started || current==null || gesture!=state || task!=id ||
                    (owner!=null && current!=owner) || down<0 || last<down || now<last ||
                    now-down>240 || due(now)<0 || height<=0 || !(y>=0 && y<height)) return false;
            // A stale batch cannot stand in for current input. Let the
            // next fresh MOVE use the prepared host instead, once only.
            if (last-down<Approach.DIAGONAL_MS || now-last>=INTERVAL || due(now)<=now ||
                    y<height*.32f || y>height*GUIDE_LIMIT) {
                owner=current;
                freshAfter=now;
                return false;
            }
            owner=current;
            awakened=true;
            freshAfter=-1;
            return true;
        }

        boolean awaitingMove() { return freshAfter>=0; }

        boolean fresh(long down,long time,long now,Object state,int id,Object current) {
            if (freshAfter<0 || time<freshAfter) return false;
            long ready=freshAfter;
            freshAfter=-1;
            return pending() && task==id && gesture==state && owner==current && current!=null &&
                    time-down>=Approach.DIAGONAL_MS && now>=time && now-ready<INTERVAL;
        }

        enum Step { STOP, WAIT, ATTACH }

        // The final MOVE may precede both creation and start of the host
        // handler. Spend the same finite budget while waiting, and never
        // rebind a handler that has already been seen.
        Step attempt(long now,Object state,int id,Object current,boolean started) {
            long due=due(now);
            if (due<0 || now<due || gesture!=state || task!=id ||
                    (owner!=null && owner!=current)) return Step.STOP;
            owner=current;
            tries++;
            next=now+INTERVAL;
            if (current!=null && started) return Step.ATTACH;
            return tries<MAX_TRIES && next-gate<=MAX_WAIT ? Step.WAIT : Step.STOP;
        }
    }

    // A corner dwell is not a motion pause: a finger can traverse
    // the entire target during it. Keep a separate quiet interval,
    // allowing only small sensor jitter about a fixed point.
    static final int DWELL_MS=90, STILL_MS=106;
    private long stillSince,lastPosition;
    private boolean quietStep,renewed;
    boolean renewed() { return renewed; }
    private long guideAt=-1;
    private float guideX,guideY,guidePeakY=Float.NaN;
    private boolean guiding;

    long guideDue() {
        return !live() || released || paused || guiding ? -1 : guideAt;
    }

    // Deep, straight thumb lift. Let travel bring the directions in early
    // after a real stop. Never borrow the fast diagonal's pause check.
    float straightGuide(int rotation) {
        if (rotation!=1 || guideDue()<0 || !reachable || mix!=0 || !guideLane() ||
                !centralStroke(origin,width,height,density) ||
                Math.abs(guideX-origin)>6*density || Math.abs(x-origin)>6*density ||
                lastPosition-begun<165 || lastPosition-begun>280 ||
                y<height*.5f || guideY<height*.5f) return 0;
        float travel=Math.max(0,Math.min(1,(height*.70f-Math.max(y,guideY))/(height*.08f)));
        return travel*travel*(3-2*travel);
    }

    long guideDue(int rotation) {
        return guideDue()-Math.round(40*straightGuide(rotation));
    }

    boolean revealGuide(long now) { return revealGuide(now,-1); }

    boolean revealGuide(long now,int rotation) {
        long due=guideDue(rotation);
        if (due<0 || now<due) return false;
        guiding=true;
        return true;
    }

    // The origin is the working band, not DOWN. A quarter-screen rise
    // can leave just over one slop above it. Keep the normal ascent cone
    // so a horizontal switch never gains a delayed direction label.
    private boolean guideLane() {
        float rise=oy-y;
        if (corner>=0 || rise<holdSlop || (y>height*GUIDE_LIMIT && rise<holdSlop*2) ||
                Math.abs(x-ox)>rise*1.32f) return false;
        float quarter=width*.25f;
        if (x>=quarter && x<=width-quarter) return true;
        // Two-handed tablet use: a straight lift can start outside the
        // middle half. Both the band crossing and the current point must
        // be on this side, clear of the edge. Allow slop at the seam.
        boolean left=x<quarter;
        float origin=left ? ox : width-ox;
        return origin>=radius && origin<=quarter+holdSlop && (left ? x : width-x)>=radius;
    }

    // The visible guide must not depend on a barely started crop blend.
    // This is paint only: never move the card or arm a hit.
    private void trackGuide(long time,long lastMove) {
        if (paused || mix>=1 || !guideLane()) {
            guideAt=-1;
            guiding=false;
            return;
        }
        float dx=x-guideX,dy=y-guideY,jitter=6*density;
        if (guideAt<0 || dx*dx+dy*dy>jitter*jitter) {
            long since=guideAt<0 && lastMove>=0 && lastMove<=time &&
                    time-lastMove<=Preview.FIRST+Preview.MAX_WAIT ? lastMove : time;
            guideX=x; guideY=y;
            guideAt=since+72;
            guiding=false;
        }
    }
    private float stillX,stillY;

    long pauseDue() {
        if (!live() || released || paused || corner<0 || !following || stillSince<0) return -1;
        return Math.max(entered+dwellMs(),stillSince+stillMs());
    }

    // A short thumb stroke can end after the direction was drawn but
    // before the usual 64 ms quiet check. Schedule by real MOVE time;
    // only the check, not a pause or a chosen destination, is earned.
    private boolean compactHold,previewVeto;
    private long promptedAt=-1;

    private static final int PROMPT_LIMIT=280, QUICK_LIMIT=320;

    // A live tile may already be nearly mini-sized one traversal before
    // the corner exists. Borrow only a reversible visual cut. Never let
    // the provisional side qualify a corner, a prompt or a dwell.
    private static final int APPROACH_MS=48;
    private long nearEnd=-1, pendingCut, nearSample;
    private boolean nearStroke,nearPose;

    // Main-loop only. One wake per provisional cut, never per MOVE.
    // Ending a preview is a draw decision: a raw MOVE can still carry
    // the old projection, so it must not disarm the wake by itself.
    abstract static class GridExpiry implements Runnable {
        private boolean pending;
        abstract boolean post(long deadline);
        abstract void remove();
        abstract void redraw();

        final boolean arm(long deadline) {
            if (!pending) pending=post(deadline);
            return pending;
        }

        final void cancel() {
            if (!pending) return;
            pending=false;
            remove();
        }

        @Override public final void run() {
            if (!pending) return;
            pending=false;
            redraw();
        }
    }

    private boolean nearLane(int rotation) {
        return rotation==1 ? LiftCue.compactLane(width,height,radius) :
                density==1.75f && LiftCue.portraitLane(width,height,radius,rotation);
    }

    private long approachDeadline(int rotation,long now) {
        if (!live() || !nearLane(rotation) || !nearPose || corner>=0 || released ||
                paused || previewVeto || nearEnd==0 || now<lastPosition) return 0;
        return nearEnd<0 ? nearSample+APPROACH_MS : nearEnd;
    }

    // The attaching MOVE can precede the first projection. Request a
    // pre-draw, not a cut: only the traversal can start the 48 ms lease.
    boolean joinApproach(int task,int rotation,int writtenSide,long now) {
        return task==id && writtenSide==-1 && nearPose && anchored && nearEnd<0 && now>=0 &&
                now<approachDeadline(rotation,now);
    }

    long nearGridUntil(int rotation,long now) {
        long deadline=approachDeadline(rotation,now);
        if (deadline==0) return 0;
        nearEnd=deadline;
        return now<deadline ? deadline : 0;
    }

    // Only sampled on entry to an actual near preview, not on every MOVE.
    long nearAttachDelay() { return lastPosition-nearSample; }

    // Only for a host already hiding the grid. MOVE can run before the
    // next projection: the last compact tile is still on screen. Do not
    // renew the deadline, borrow a pose for drop or wait past a write.
    long carryGridUntil(int rotation,long now) {
        return pendingCut>now && now>=lastPosition && nearLane(rotation) && live() &&
                !released && !paused && !previewVeto ? pendingCut : 0;
    }

    private void retireNear() {
        pendingCut=nearEnd=0;
        nearStroke=nearPose=false;
    }

    private boolean thumbLane(int rotation) {
        return entered-begun<PROMPT_LIMIT && stillSince-begun<PROMPT_LIMIT && compactThumb(rotation,false);
    }

    private boolean compactThumb(int rotation,boolean continuing) {
        // A longer stroke may cross mid-height or refresh stillSince
        // past the prompt window. Neither is a retreat from a fully
        // projected corner. Only the ongoing visual cut can outlive it.
        return rotation==1 && quick && !renewed && !rolling && mix==1 &&
                centralStroke(origin,width,height,density) &&
                entered-begun>=140 && stillSince>=entered &&
                (continuing || y>=height*.5f) &&
                reach(x,y,origin,width,height,density)==1;
    }

    // Presentation only: the host has already projected a compact task.
    // Don't wait another traversal for the detector or infer a drop from
    // the preview. Motion, pause loss, failed writes and UP all revoke it.
    boolean previewGrid(int rotation) {
        return previewGrid(rotation,-1);
    }

    boolean previewGrid(int rotation,int previousCorner) {
        return previewGrid(rotation,previousCorner,lastPosition);
    }

    boolean previewGrid(int rotation,int previousCorner,long now) {
        if (!live() || released || previewVeto || !compactHold || !anchored || !fadePeers())
            return false;
        boolean continuing=previousCorner==corner;
        // Keep the upright corner receipt independent of the short
        // pre-corner visual cut. No borrowed dwell or pause credit.
        if (LiftCue.portraitLane(width,height,radius,rotation)) {
            // A fast diagonal may already be stationary at 140 ms. Recheck
            // its age on a real traversal, not just on the last MOVE. No
            // timeout, synthetic motion or credit toward confirmation.
            long entry=entered-begun;
            boolean inTime=entry>=140 || (entry>=100 && now>=lastPosition &&
                    now-begun>=140 && (continuing || now-begun<=QUICK_LIMIT));
            return inTime && quick && !renewed && !rolling && mix==1 && columnGrip==corner &&
                    density==1.75f && Math.abs(origin-width*.5f)<=56*density && currentReach()==1 &&
                    (continuing || (stillSince-begun<=QUICK_LIMIT && y>height*.5f));
        }
        // The quick lane lasts through 320 ms. The 280 ms limit belongs
        // to the early pause check, not to a tile already drawn at full
        // contraction. Only start late in the lower half; a tile already
        // crossing the midline needs an existing same-side preview.
        return LiftCue.compactLane(width,height,radius) && (continuing || stillSince-begun<PROMPT_LIMIT ||
                        (stillSince-begun<=QUICK_LIMIT && y>height*.5f)) &&
                compactThumb(rotation,continuing);
    }

    long promptDue(int rotation) {
        long due=pauseDue();
        if (due<0 || !thumbLane(rotation)) return due;
        float u=Math.max(0,(stillSince-begun-200)/80f);
        int quiet=40+Math.round(24*u*u*(3-2*u));
        return stillSince+quiet;
    }

    boolean canPrompt(int rotation,long now,boolean held) {
        long due=promptDue(rotation);
        return due>=0 && now>=due && now>=lastPosition && now<pauseDue() &&
                held && anchored && compactHold;
    }

    // A genuinely stationary short stroke leaves little time for the
    // detector's own callback AND a green draw. Keep at least 34 ms
    // of silence from the actual sample. Even a tiny subsequent
    // MOVE takes this opportunity away. Keep the regular prompt as backup.
    long stillCheck(int rotation) {
        long due=promptDue(rotation);
        if (due<0 || due>=pauseDue() || lastPosition!=stillSince) return due;
        return due-Math.round((64-(due-stillSince))*.25f)-sampleLead(rotation);
    }

    // The predicted end of a batch is not another physical movement.
    // Only adjust the early check, not the dwell or ordinary alarm.
    int sampleLead(int rotation) {
        return rotation==1 && thumbSample && !renewed && !previewVeto &&
                lastPosition==stillSince && stillSince-begun<=200 && thumbTime-begun>=140
                ? (int)Math.min(6,lastPosition-thumbTime) : 0;
    }

    // Only the first, physically backed check, never its fallback. A redraw
    // must neither bring a deadline forward nor borrow another MOVE's time.
    boolean dueOnPaint(int rotation,long queued,long now) {
        return queued>=0 && now>=queued && sampleLead(rotation)>0 &&
                compactHold && anchored && LiftCue.compactLane(width,height,radius) &&
                queued==stillCheck(rotation) && now<promptDue(rotation);
    }

    boolean canLead(int rotation,long now,boolean held,float hz) {
        long due=stillCheck(rotation);
        return due>=0 && now>=due && now<promptDue(rotation) &&
                hz>=59 && hz<=61 && held && anchored && compactHold;
    }

    // Only after Quickstep accepted an ordinary alarm reschedule. Its
    // live pause is still mandatory, even on the UP immediately following.
    void promptRequested(long now) { promptedAt=now; }

    boolean canAskPause(long now) {
        long due=pauseDue();
        return anchored && due>=0 && now>=due && now-due<=48;
    }

    // Only the ordinary pending 300 ms detector timer. The longer
    // trackpad, deliberate-pause and test-harness policies stay intact.
    static boolean ordinaryAlarm(long now,long trigger,long original,boolean pending) {
        return pending && now>=0 && original==300 && trigger>now &&
                trigger-now>16 && trigger-now<=original;
    }

    static final int LANDING_MS=160, SHORT_MS=118;
    private static final int EDGE_MS=96;
    private int landingMs=LANDING_MS;
    private boolean reachable;
    private float origin;
    private long begun;
    private boolean quick;
    void reachable(float downX,long downTime) {
        reachable=live() && downX>=0 && downX<width && downTime>=0;
        origin=downX; begun=downTime;
    }

    // Keep straight home/overview and the horizontal switch lane intact.
    // A short diagonal must progress both upward and to the intended side.
    private boolean rolling;
    private float slopeX,slopeY,rollOut,rollTop;

    private float currentReach() {
        if (rolling) return 1;
        if (!reachable) return 0;
        float lane=reach(x,y,origin,width,height,density);
        // Selection tolerates the last fraction of the smoothstep, but
        // project() needs an exact compact pose to keep the visible grip.
        // Snap only after acquisition; never change the input hit test.
        if ((corner==1 || (corner==0 && LiftCue.compactLane(width,height,radius))) &&
                quick && following && lane>=.999f &&
                centralStroke(origin,width,height,density)) return 1;
        return lane;
    }

    // The thumb lane's required rise grows 1.5 px per outward pixel.
    // A finger still moving up can therefore leave a corner it already
    // earned. Keep only a small continuation from the last real hit.
    // Never expand initial acquisition or accumulate slop across MOVEs.
    private float trackReach(float px,float py,long time,boolean greenLeft) {
        boolean continued=rolling;
        rolling=false;
        if (!reachable) return 0;
        float lane=reach(px,py,origin,width,height,density);
        if (lane>=.999f) {
            slopeX=px;
            slopeY=py;
        } else if (quick && corner>=0 && following &&
                centralStroke(origin,width,height,density) &&
                height-py+8*density>=1.5f*Math.abs(px-origin)) {
            float dx=px-slopeX,dy=py-slopeY,limit=18*density;
            if (dx*dx+dy*dy<=limit*limit) {
                // A small correction between two samples outside the
                // full lane used to restart dwell just before release.
                // The left lane may keep a *painted*, still authorized choice, not
                // acquire one. Measure from the peak, never the last fix.
                float sign=corner==1 ? 1 : -1;
                float out=sign*px;
                if (continued && (corner==1 || (greenLeft && ready(time)))) {
                    float slack=2*density;
                    rolling=sign*dx>=0 && dy<=0 && out>=rollOut-slack && py<=rollTop+slack;
                    rollOut=Math.max(rollOut,out);
                    rollTop=Math.min(rollTop,py);
                } else {
                    rolling=py<=y && (corner==1 ? px>=x : px<=x);
                    rollOut=out;
                    rollTop=py;
                }
            }
        }
        return rolling ? 1 : lane;
    }

    private static boolean centralStroke(float origin,int width,int height,float density) {
        return width==1920 && height==1200 && density==1.75f &&
                Math.abs(origin-width*.5f)<=56*density;
    }

    private static float reach(float px,float py,float origin,int width,int height,float density) {
        float direction=px<width*.5f ? -1 : 1;
        float outward=(px-origin)*direction;
        float shift=(px-width*.5f)*direction;
        float horizontal=Math.min(outward/Math.min(136*density,width*.17f),
                shift/Math.min(172*density,width*.19f));
        // Use the short edge for comparable thumb travel after a turn.
        // On a tall display keep a margin above the ordinary guide lane.
        float rise=Math.max(height*.32f,Math.min(width,height)*.43f);
        float vertical=(height-py)/rise;
        float v=Math.min(horizontal,vertical);
        // Central thumb stroke on clover. Require a steep diagonal until
        // the normal lane takes over. A shallow swipe across the navigation
        // bar, even a long one, must not acquire a corner from this shortcut.
        if (centralStroke(origin,width,height,density)) {
            float side=Math.min(outward/(136*density),shift/(160*density));
            float climb=(height-py)/Math.max(height*.36f,1.5f*outward);
            v=Math.max(v,Math.min(side,climb));
        }
        // Show the corner affordance a little earlier, while retaining the
        // two-axis lane checks above so a shallow overview swipe is not
        // captured. This removes the tiring last reach to the corner.
        float t=Math.max(0,Math.min(1,(v-.66f)/.34f));
        return t*t*(3-2*t);
    }

    // The host resets displacement to zero synchronously on ACTION_CANCEL.
    // Ease from the last submitted screen rectangle into its moving return
    // pose. A uniform scale plus the minimum crop avoids stretching the app.
    static final class CancelPose {
        static final int MS=160;
        final DockCrop crop=new DockCrop();
        final float x,y,w,h;
        final long start;
        float phase,scale,dx,dy;

        CancelPose(long start,float x,float y,float w,float h) {
            this.start=start; this.x=x; this.y=y; this.w=w; this.h=h;
        }

        boolean sample(long now,float left,float top,float width,float height) {
            if (now>=start+MS || now<start-24 || !(width>0 && height>0 && w>0 && h>0) ||
                    !Float.isFinite(x+y+w+h+left+top+width+height)) return false;
            float u=Math.max(0,(now-start)/(float)MS);
            phase=Math.max(phase,u*u*(3-2*u));
            float rest=1-phase;
            float sx=phase+rest*w/width,sy=phase+rest*h/height;
            scale=Math.max(sx,sy);
            if (!(scale>0 && Float.isFinite(scale))) return false;
            crop.inset=.5f*(1-sx/scale);
            crop.trim=1-sy/scale;
            dx=(x-left)*rest-width*scale*crop.inset;
            dy=(y-top)*rest;
            return Float.isFinite(dx+dy);
        }
    }

    // A diagonal already shrinking into a task, not a straight overview,
    // split, edge grab, horizontal switch or a full-screen animation.
    boolean stackedPreview(int rotation) {
        return live() && reachable && !released && anchored && mix>0 &&
                currentReach()>.10f && reachLane(rotation) &&
                crop.width>0 && crop.width<width*.60f &&
                crop.height>0 && crop.height<height*.60f;
    }

    boolean returnedToGrid() {
        return released && recents && corner<0 && live() && coverage<=.16f;
    }

    // On the way to the grid the card can briefly grow, then shrink
    // again inside the old window. Size alone is not an exit signal.
    // Only a return to the bottom band can restore early on MOVE.
    boolean compactRetreat() {
        return !released && corner<0 && mix>0 && (y<height*.75f ||
                (crop.width<width*.42f && crop.height<height*.42f));
    }

    boolean quickReach() { return quick && waitForLanding(); }
    int dwellMs() { return quick ? 52 : DWELL_MS; }
    private int stillMs() { return quick ? 64 : STILL_MS; }
    boolean leftTarget() { return reachable && corner==0; }
    // A short drag is still travelling when the early snapshot is taken.
    // Keep the overview owner through settle, even on a warm launcher.
    boolean waitForLanding() {
        if (!reachable || corner<0) return false;
        float side=corner==0 ? x : width-x;
        return leftTarget() || side*side+y*y>radius*radius;
    }
    // A final transform alone is not a settle receipt. Only the static
    // preparation can overlap settle, never the actual task request.
    private long dockPose=-1;
    private float reachLeft,reachTop;
    private boolean projectedReach,quietReach,guardHeld;
    boolean heldProjection() { return guardHeld && projectedReach && corner==1; }
    void rejectWrite() {
        previousThumb=-1;
        gripResult=0;
        paintedStart=adjacentStart=false;
        retireNear();
        leftDockAtSettle=false;
        columnGrip=-1; dockPose=-1; projectedReach=compactHold=leftReleaseGrip=wideStop=false;
        columnRetreat=columnSeam=seamFrames=false;
    }
    // An already docked clover tile may request ONE render-commit callback
    // before settle. Never qualify a moving tile by its wall clock alone.
    boolean canCommitReach(int task,long now) {
        return quick && reachClock() && !settled && !taken && timed && paged &&
                canBridge(task) && rightReach() && waitForLanding() && projectedReach &&
                LiftCue.compactLane(width,height,radius) && dockPose>=upAt+landingMs &&
                now>=dockPose && now-dockPose<=24 && now-upAt<=landingMs+40;
    }

    // Only the final redraw of an already settled right-hand projection.
    // A return, left drop or rejected surface write must stay with Quickstep.
    boolean keepDockLayer(int task,int rotation,long frame,long now) {
        return settled && timed && paged && rightReach() && waitForLanding() &&
                canBridge(task) && reachLane(rotation) && dockPose==frame &&
                frame>=upAt+landingMs && now>=frame && now-frame<=48 &&
                now-upAt<=landingMs+240;
    }

    private boolean recentDock(long now) {
        return !taken && timed && paged && dockPose>=0 && now>=dockPose && now-dockPose<=40;
    }

    boolean canStageReach(int task,long now) {
        return settled && recentDock(now) && (landingMs==SHORT_MS || reachClock()) &&
                canBridge(task) && rightReach() && waitForLanding();
    }

    // Even with frame pacing, left never borrows a pre-settle cover.
    // Only overlap the static switch after a real
    // end pose AND settle, never because the nominal time has elapsed.
    boolean canStageLeft(int task,long now,int rotation,boolean green) {
        return green && recentDock(now) && settledLeft(task,rotation) &&
                dockPose>=upAt+landingMs;
    }

    // A deliberate upright left hold can use the matched hold duration.
    // Require both the compact MOVE and a fresh, successful dock write.
    // This is not a projection clock or permission to start before settle.
    boolean canStageHeldLeft(int task,long now,int rotation,boolean warmSolo) {
        return warmSolo && settled && canBridge(task) && recentDock(now) &&
                leftTarget() && LiftCue.portraitLane(width,height,radius,rotation) &&
                (landingMs==LANDING_MS || (portraitHold && leftClock())) &&
                upAt-begun>365 && !rolling && !turning() &&
                following && columnGrip==0 && mix==1 && stationary(upAt) &&
                dockPose>=upAt+landingMs && now-upAt<=landingMs+80;
    }

    // A right hold already prepares the settled cover through canStageReach.
    // Reuse only an outstanding host switch, never start preparation sooner.
    boolean canReuseHeldRight(int task,long now,int rotation,boolean warmSolo) {
        return warmSolo && portraitHold && quietReach && projectedReach && reachClock() &&
                LiftCue.portraitLane(width,height,radius,rotation) && columnGrip==1 &&
                !turning() && !rolling && upAt-begun>365 && mix==1 &&
                dockPose>=upAt+landingMs && now-upAt<=landingMs+80 &&
                canStageReach(task,now);
    }

    // Share a pending thumbnail only after the pager, settle and final
    // transform all agree. The held path never borrows a pre-settle frame.
    private boolean wideStop;
    boolean canStageHeldWide(int task,long now,int rotation,boolean warmSolo) {
        return warmSolo && wideStop && rotation==1 && settled && canBridge(task) &&
                LiftCue.compactLane(width,height,radius) && recentDock(now) &&
                quickReach() && following && !rolling && !turning() && compactHold &&
                stationary(upAt) && mix==1 && coverage==1 && currentReach()==1 &&
                dockPose>=upAt+landingMs && now-upAt<=landingMs+80;
    }

    // A first rolling or upright left drop can lose the prepared cover
    // between commit and draw. Wait for binding and use the ordinary
    // ready-chip path with its one-shot serial realignment instead.
    // No early static switch. The left tile must have actually reached
    // its end pose when Quickstep settled, and still be there on return.
    private boolean leftDockAtSettle;

    void noteLeftDock(int task,long now,int rotation,boolean green) {
        leftDockAtSettle=green && leftClock() && coldLeft(task,now,rotation);
    }

    boolean returnedLane(int task,int rotation,boolean green) {
        if (!green || rotation!=1 || !waitForLanding() || !canBridge(task) || taken)
            return false;
        if (rightReach()) return reachClock();
        return leftDockAtSettle && leftClock() && settledLeft(task,rotation) &&
                !rolling && dockPose>=upAt+landingMs;
    }

    boolean coldLeft(int task,long now,int rotation) {
        return rotation==1 && !rolling && canStageLeft(task,now,rotation,true);
    }

    // Keep the edge-only pre-settle shortcuts independent of this clock.
    private boolean reachPaced,portraitHold,directOpening;
    private long reachFrame;
    private long openingFloor=-1;
    private float reachProgress,catchUp;

    // A normal 60 Hz tick uses at most 18/96 of this trip. If a late
    // early tick would jump by over a fifth, spread just the excess over
    // the remaining curve. Bound the additional slope; a major stall must
    // still land on time, not turn into a second animation or a final snap.
    private float reachStep(float target) {
        return reachStep(target,false);
    }

    private float reachStep(float target,boolean lateWide) {
        float remaining=1-target;
        // Keep the original per-step pixel budget on longer turns.
        float limit=columnTurn ? turnLimit : .20f;
        if (remaining>=.5f && target-reachProgress>limit && timed && paged &&
                (lateWide || columnTurn || directOpening || projectedReach || portraitHold || wideLeft ||
                        fastLeft() || columnSeam()) && !settled && !taken) {
            float extra=(target-reachProgress-limit)/remaining;
            catchUp=Math.min(.14f,Math.max(catchUp,extra));
        }
        return target-remaining*catchUp;
    }

    int reachCorrection() { return Math.round(1000*catchUp); }
    private int pageCredit;
    private boolean extendedReach;

    // The live projection starts at UP, not at snapToPage. For a confirmed
    // short green release, give both host clocks the same remaining time.
    // Do not trim the projection itself or extend a shorter host animation.
    int pageDuration() { return landingMs-pageCredit; }

    private boolean rapidReach(int task) {
        return reachClock() && canBridge(task) && !settled && !taken &&
                landingMs<SHORT_MS && projectedReach && rightReach() && waitForLanding();
    }

    private float releaseSpeed,rollIn;
    long releaseAge(long frame) { return frame-upAt; }
    int carryPermille() { return Math.round(1000*rollIn); }

    // A synchronous first pose uses uptime; the next traversal can use
    // a vsync only a few ms newer, despite arriving a full beat later.
    // Split that short interval's deficit with the next ordinary pulse.
    // Never advance past receipt, move UP or start another animation.
    private long firstWrite=-1;
    int secondStep(int task,long frame,long received) {
        if (!timed || !paged || settled || taken || !canBridge(task) || columnTurn ||
                (!leftMotion() && !reachClock()) || frame<=reachFrame) return 0;
        if (reachFrame==upAt) {
            firstWrite=frame-upAt>=9 && frame-upAt<=20 &&
                    received>=frame && received-frame<=2 ? received : -1;
            return 0;
        }
        long first=firstWrite;
        firstWrite=-1;
        long gap=frame-reachFrame,lag=received-frame;
        if (!directOpening || first<0 || gap>10 || lag<6 || lag>20 ||
                received-first<13 || received-first>24) return 0;
        return (int)Math.min(6,Math.min((16-gap)/2,lag/2));
    }

    // In landscape the next vsync may be slightly NEWER than the
    // synchronous first write. It is not a stale callback, but the gap
    // can be much shorter than the interval between actual receipts.
    int landStep(int task,long frame,long received) {
        if (openingFloor>=0 || frame<=reachFrame || !timed || !paged || !extendedReach ||
                rollIn!=0 || !LiftCue.compactLane(width,height,radius) || !rapidReach(task)) return 0;
        long lag=received-frame;
        if (reachFrame==upAt) {
            firstWrite=frame-upAt>=6 && frame-upAt<=12 && lag>=0 && lag<=2 ? received : -1;
            return 0;
        }
        long first=firstWrite;
        firstWrite=-1;
        if (first<0 || frame-reachFrame>6 || lag<3 || lag>10 ||
                received-first<7 || received-first>16) return 0;
        return reserveOpening(frame,frame,(int)Math.min(4,lag/2));
    }

    // A single next-frame opportunity. A real projection (from either
    // simulator) wins. Never move a paused, canceled or superseded task.
    boolean watchOpening() {
        return leftMotion() || reachClock() && (portraitHold || landingMs<SHORT_MS);
    }

    boolean needsOpeningFrame(int task,long frame) {
        boolean held=portraitHold && reachClock() && projectedReach && canBridge(task) &&
                !settled && !taken && rightReach() && waitForLanding();
        boolean left=leftMotion() && canBridge(task) && !settled && !taken;
        return timed && paged && (left || held || rapidReach(task)) && reachFrame==upAt &&
                frame>upAt && frame-upAt<=24;
    }

    // The synchronous end animator may have submitted the first pose
    // with a newer timestamp than the immediately following vsync. On
    // that real callback only, reserve part of the elapsed time for the
    // next host projection. Don't draw here or move the landing deadline.
    boolean staleOpening(int task,long frame,long now) {
        if (openingFloor>=0 || !timed || !paged || !rapidReach(task) ||
                !extendedReach || rollIn!=0 || !LiftCue.compactLane(width,height,radius) ||
                reachFrame<=upAt || reachFrame-upAt>20 || frame>reachFrame ||
                frame<upAt || reachFrame-frame>8 || now-reachFrame<6 ||
                now-upAt>32 || now-frame>24) return false;
        return true;
    }

    int openingCredit(int task,long frame,long now) {
        if (!staleOpening(task,frame,now)) return 0;
        int ms=(int)Math.min(8-(reachFrame-frame)/2,(now-reachFrame+1)/2);
        return reserveOpening(frame,reachFrame,ms);
    }

    private int reserveOpening(long frame,long base,int ms) {
        // A late first pose can otherwise take nearly all of the next
        // interval's distance. Use the earliest regular 60 Hz sample as
        // a ceiling only: credit must leave at least half for step two.
        int ramp=landingMs-cruiseMs();
        float limit=.5f*ramped(frame+16-upAt,landingMs,ramp,0);
        while (ms>0 && ramped(base+ms-upAt,landingMs,ramp,0)>limit) ms--;
        if (ms==0) return 0;
        openingFloor=base+ms;
        return ms;
    }

    // The live clock and cold post-settle receipt must describe the
    // same measured lane. Pre-settle overlap stays landscape-only.
    private boolean reachLane(int rotation) {
        return LiftCue.portraitLane(width,height,radius,rotation) ||
                (rotation==1 && LiftCue.compactLane(width,height,radius));
    }

    boolean coldReach(int task,long now,int rotation,boolean greenShort) {
        return greenShort && reachClock() && reachLane(rotation) && canStageReach(task,now);
    }

    // Post-settle only: a full right-side cue drawn in the first two
    // refresh intervals of the unshortened trip. Require a later dock pose.
    boolean coldLanding(int task,long now,int rotation,long drawn) {
        return rotation==1 && corner==1 && quick && landingMs==SHORT_MS &&
                drawn>=0 && drawn>=upAt && drawn-upAt<=34 && dockPose>=upAt+SHORT_MS &&
                coldReach(task,now,rotation,true);
    }

    private boolean columnTurn;
    private int columnGrip=-1;
    boolean turning() { return columnTurn; }
    private float turnX,turnY,turnFraction,poseX,poseY;
    private float turnEnd,turnCeiling,turnRadius,turnStraight,turnBend,turnLength,turnLimit;

    // Commit once, before the first moving RECENTS frame. A generic compact
    // receipt (including an edge tab) cannot bend this task's trajectory.
    enum Route { TURN, SIDE, OWNER, POSE, GRIP, DISTANCE }

    Route routeColumn(int task,int rotation,int side) {
        if (side!=corner) return Route.SIDE;
        if (!canBridge(task) || !LiftCue.portraitLane(width,height,radius,rotation) ||
                density!=1.75f || landingMs!=SHORT_MS || reachProgress!=0 || settled || taken ||
                columnTurn || (portraitHold && leftPaced)) return Route.OWNER;
        if (!quick || !following || mix!=1 || coverage!=1 || currentReach()!=1 ||
                columnGrip!=side || rolling) return Route.POSE;
        float x0=turnX,y0=turnY;
        // UP is not a rendered frame. Use the same radial tolerance as
        // other compact projections, always starting at the actual MOVE.
        // Never feed that tolerance back into the direction or pause test.
        if (!closeProjection(LiftDock.grip(x,anchorX,crop.width,width)-x0,
                LiftDock.grip(y,anchorY,crop.height,height)-y0,false)) return Route.GRIP;
        float gap=(side==0 ? 1 : -1)*(x0-LiftDock.left(side,width,density,crop.width));
        // Keep narrow/near-edge approaches on their original short path.
        if (!(crop.width>0 && gap>=crop.width && gap<=1.65f*crop.width &&
                y0-LiftDock.top(height,density)>=3*crop.height)) return Route.DISTANCE;
        // Freeze the path, not the simulator's buffer transform. No
        // gesture input can change the selected corner after this point.
        turnFraction=0;
        poseX=turnX;
        poseY=turnY;
        turnEnd=LiftDock.left(side,width,density,crop.width);
        turnCeiling=LiftDock.top(height,density);
        // At the near edge of the old tile, our bottom must be within
        // half the 6 dp gutter. For a tangent quarter circle, the largest
        // safe radius satisfies (r-slack)^2 + (r-allowance)^2 = r^2.
        // Leave the other half for the moving row and pixel rounding.
        float slack=gap-crop.width;
        float allowance=3*density;
        turnRadius=Math.min(crop.width,slack+allowance+
                (float)Math.sqrt(2*slack*allowance));
        turnStraight=turnY-turnCeiling-turnRadius;
        turnBend=(float)(Math.PI*.5)*turnRadius;
        turnLength=turnStraight+turnBend+(gap-turnRadius);
        // Replacing two straight pieces with a quarter circle saves
        // (2 - pi/2) radii. Base the 18/106 allowance on the old path.
        float extra=(2-(float)(Math.PI*.5))*(crop.width-turnRadius);
        turnLimit=.17f*(turnLength-extra)/turnLength;
        reachFrame=upAt;
        columnTurn=true;
        return Route.TURN;
    }

    // A stationary left diagonal needs the same frame time in both
    // simulators, but no rightward grip correction or early staging.
    // Only use a real compact MOVE before this UP.
    private boolean leftPaced,leftReleaseGrip,physicalHold,wideLeft;
    private boolean columnRetreat,columnSeam,seamFrames;
    private int quietLeft=-1;
    // The real UP can retire a quiet MOVE (6 dp slop), even with the
    // same green destination. This fact affects motion only, not dwell.
    private boolean leftGripReady() { return compactHold || leftReleaseGrip; }
    // Trace only: distinguish ordinary grip retention from resampling.
    boolean hasColumnSample() { return columnSample; }
    boolean retainedLeftGrip() { return leftPaced && leftReleaseGrip; }
    boolean columnSeam() { return columnSeam && leftTarget(); }
    boolean rightSeam() { return columnSeam && corner==1 && projectedReach; }
    // The seam can use the host's frame time but never its fast-trip
    // eligibility. Duration, page credit and capture keep their own gates.
    boolean leftMotion() { return leftClock() || (seamFrames && recents && columnSeam()); }
    void paceLeft(int rotation,float hz,float scale,boolean green) {
        if (!green || !released || recents || settled || !leftTarget() || !quick || !following ||
                coverage!=1 || mix!=1 || !ready(upAt) ||
                (rolling && !leftReleaseGrip) ||
                landingMs!=SHORT_MS || upAt-begun>365 || currentReach()<.999f ||
                density!=1.75f || Math.abs(origin-width*.5f)>56*density || !reachLane(rotation) ||
                !(hz>=59 && hz<=61) || scale!=1) return;
        if (!leftGripReady()) {
            columnSeam=columnRetreat && rotation==0 && currentReach()==1;
            if (columnSeam) reachFrame=upAt;
            return; // No speed or settle credit from the release sample.
        }
        reachFrame=upAt;
        leftPaced=true;
    }

    boolean leftClock() { return leftPaced && recents && leftTarget(); }

    // The left lane does not use the right-hand projection guard. Measure
    // its own last accepted MOVE, and never invent one from the UP.
    private float lastLeftX,lastLeftY;
    void tuneLeft(long now) {
        long elapsed=upAt-begun;
        if (!leftPaced || recents || settled || taken || !leftTarget() || !leftGripReady() ||
                landingMs!=SHORT_MS || !LiftCue.compactLane(width,height,radius) ||
                now<upAt || now-upAt>16 || elapsed<190 || elapsed>=350) return;
        float endX=LiftDock.left(0,width,density,crop.width);
        float endY=LiftDock.top(height,density);
        float u=LiftDock.grip(x,anchorX,crop.width,width);
        float v=LiftDock.grip(y,anchorY,crop.height,height);
        if (!(lastLeftX>=endX && lastLeftY>=endY && u>=endX && v>=endY) ||
                !closeProjection(u-lastLeftX,v-lastLeftY,false)) return;
        float distance=(float)Math.hypot(Math.max(lastLeftX,u)-endX,Math.max(lastLeftY,v)-endY);
        // Keep the full 96 ms cruise even on a very short trip. Remove
        // ramp time only; neither clock can select the 96 ms edge path.
        landingMs=Math.max(102,releaseDuration(distance,Math.min(1,(350-elapsed)/45f),radius));
        carryRelease(distance);
    }

    private boolean fastLeft() {
        return leftClock() && landingMs<SHORT_MS;
    }

    void paceReach(int rotation,float hz,float scale) {
        if (!released || recents || settled || !projectedReach ||
                landingMs!=SHORT_MS || !rightReach() || !waitForLanding() ||
                !(hz>=59 && hz<=61) || scale!=1) return;
        if (!reachLane(rotation)) return;
        reachFrame=upAt;
        reachPaced=true;
    }

    // Only accelerate the measured short diagonal with a rendered ready
    // cue. Neither delayed UP delivery nor a stale projection earns time.
    void tuneReach(long now,boolean greenDrawn) {
        long duration=upAt-begun;
        // The right lane already has a clock. Mirror only the visual
        // origin, never the left callback or the landscape page credit.
        if (columnRetreat && columnGrip==1 && reachPaced && greenDrawn && !recents &&
                !settled && !taken && quick && !rolling && rightReach() && ready(upAt) &&
                coverage==1 && mix==1 && currentReach()==1 && density==1.75f &&
                Math.abs(origin-width*.5f)<=56*density) columnSeam=true;
        if (!reachPaced || recents || settled || taken || !greenDrawn || !projectedReach ||
                !quick || !rightReach() || !ready(upAt) || mix!=1 || coverage!=1 ||
                !LiftCue.compactLane(width,height,radius) || !(currentReach()>=.999f) ||
                now<upAt || now-upAt>16 || duration<190 || duration>=350) return;
        float t=Math.min(1,(350-duration)/45f);
        // The original 102 ms clock covers a 620 px trip. A shorter
        // projection can spend less time cruising at the same px/ms cap.
        // Bound both the last live grip and the release grip: UP can
        // retreat without a MOVE, and a wide crop can constrain the edge.
        float endX=LiftDock.left(1,width,density,crop.width);
        float endY=LiftDock.top(height,density);
        if (!(endX>=reachLeft && endY<=reachTop)) return;
        float left=Math.min(reachLeft,LiftDock.grip(x,anchorX,crop.width,width));
        float top=Math.max(reachTop,LiftDock.grip(y,anchorY,crop.height,height));
        float travel=(float)Math.hypot(endX-left,top-endY);
        extendedReach=travel>620;
        landingMs=releaseDuration(travel,t,radius);
        carryRelease(travel);
    }

    private void carryRelease(float travel) {
        if (releaseSpeed>0 && travel>0)
            rollIn=Math.min(.5f,releaseSpeed*cruiseMs()/travel);
    }

    // Shorter finger strokes leave more distance for the tile. Don't
    // switch from 102 to 118 ms in one pixel at the old 620 px cutoff.
    // Fade out the saving over one target radius. Beyond 620 only trim
    // ramp time: the uncorrected peak remains travel / 96 px per ms.
    static int releaseDuration(float distance,float speed,int radius) {
        if (distance<=620) return tripDuration(distance,speed);
        if (!(distance<620f+radius && speed>=0 && speed<=1)) return SHORT_MS;
        float k=(distance-620)/radius;
        return SHORT_MS-Math.round(16*speed*speed*(3-2*speed)*(1-k*k*(3-2*k)));
    }

    static int tripDuration(float distance,float speed) {
        if (!(distance>=0 && distance<=620 && speed>=0 && speed<=1)) return SHORT_MS;
        int cruise=Math.max(82,(int)Math.ceil(distance*96.0/620));
        int room=SHORT_MS-(cruise+6);
        return SHORT_MS-Math.round(room*speed*speed*(3-2*speed));
    }

    // Keep at least 6 ms of acceleration and deceleration. The pager
    // and the shift animator may debit the same elapsed ramp, not cruise.
    private int cruiseMs() {
        return Math.min(96,landingMs-6);
    }

    private boolean shortProjection() { return withinProjection(620); }

    private boolean withinProjection(int limit) {
        float dx=LiftDock.left(1,width,density,crop.width)-reachLeft;
        float dy=LiftDock.top(height,density)-reachTop;
        return dx>=0 && dy<=0 && dx*dx+dy*dy<=limit*limit;
    }

    // A deliberate left hold is not a fast-left drop, even when rounding
    // gives the same duration. Reuse only the motion curve, not capture.
    boolean retainedHeldPoint() { return physicalHold && portraitHold && leftPaced; }

    int paceHeldLeft(int rotation,float hz,float scale,long now,boolean green) {
        if (!green || !released || recents || settled || taken || leftPaced) return 7;
        // A landscape MOVE never sets the portrait column grip. Use the
        // real compact stop from before UP, not a newly acquired point.
        boolean wide=rotation==1 && LiftCue.compactLane(width,height,radius);
        if (!wide && quietLeft!=0) return quietLeft;
        if (!leftTarget() || !quick || !following || rolling || turning() ||
                (wide ? !wideStop : columnGrip!=0)) return 8;
        // wideStop already checked a stationary compact MOVE and the
        // UP delta before move() reset its quiet radius. Use that pose for
        // motion only. canStageHeldWide still checks the post-UP state.
        if (!wide && !physicalHold && (!compactHold || !stationary(upAt))) return 9;
        if (!ready(upAt) || coverage!=1 || mix!=1 || landingMs!=LANDING_MS ||
                upAt-begun<=365 || currentReach()!=1) return 10;
        if (density!=1.75f || Math.abs(origin-width*.5f)>56*density ||
                (!wide && !LiftCue.portraitLane(width,height,radius,rotation)) ||
                !(hz>=59 && hz<=61) || scale!=1) return 11;
        if (now<upAt || now-upAt>16) return 12;
        float dx=lastLeftX-LiftDock.left(0,width,density,crop.width);
        float dy=lastLeftY-LiftDock.top(height,density);
        int limit=wide ? 620 : 1024;
        if (!(dx>0 && dy>0 && dx*dx+dy*dy<=limit*limit)) return 13;
        if (!closeProjection(LiftDock.grip(x,anchorX,crop.width,width)-lastLeftX,
                LiftDock.grip(y,anchorY,crop.height,height)-lastLeftY,false)) return 14;
        wideLeft=wide;
        portraitHold=!wide;
        leftPaced=true;
        paceHold(upAt-begun);
        return 0;
    }

    // Continue the short-trip clock through a longer, stationary hold.
    // Only this confirmed interior lane gets the same projection guard
    // and shared animation frame as a quick release.
    void paceHeldReach(int rotation,float hz,float scale,long now,boolean greenDrawn) {
        long duration=upAt-begun;
        if (!released || recents || settled || taken || reachPaced || !quietReach ||
                !projectedReach || landingMs!=LANDING_MS || duration<=365 || !greenDrawn ||
                !rightReach() || !waitForLanding() || !ready(upAt) || coverage!=1 || mix!=1 ||
                !(currentReach()>=.999f) || !(hz>=59 && hz<=61) || scale!=1 ||
                now<upAt || now-upAt>16) return;
        if (LiftCue.portraitLane(width,height,radius,rotation)) {
            // Upright: the measured interior stroke leaves ~980 px, not
            // the landscape 620 px. Require both a still finger AND a
            // matching submitted grip. Never advance a rim or a stale tile.
            if (!quick || !withinProjection(1024) ||
                    !closeProjection(LiftDock.grip(x,anchorX,crop.width,width)-reachLeft,
                            LiftDock.grip(y,anchorY,crop.height,height)-reachTop,false)) return;
            portraitHold=true;
        } else if (rotation!=1 || !LiftCue.compactLane(width,height,radius) ||
                !shortProjection()) return;
        reachPaced=true;
        paceHold(duration);
    }

    private void paceHold(long duration) {
        float t=Math.min(1,(duration-365)/200f);
        landingMs=SHORT_MS+Math.round((LANDING_MS-SHORT_MS)*t*t*(3-2*t));
        reachFrame=upAt;
    }

    // A held left drop has its own stricter post-settle gate, even when
    // the interpolated duration rounded to the short-trip duration.
    boolean settledLeft(int task,int rotation) {
        return !portraitHold && !wideLeft && settled && leftTarget() && quickReach() && following && canBridge(task) &&
                (landingMs==SHORT_MS || fastLeft()) && reachLane(rotation);
    }

    boolean reachClock() { return reachPaced && recents; }
    boolean heldUpright() { return portraitHold; }
    long heldRemaining() { return landingMs-(reachFrame-upAt); }

    // Diagnostic only: displacement of the successful simulator pose
    // from the last compact MOVE. Not a latch or display receipt.
    int heldRise(float top) {
        return Math.round((corner==0 ? lastLeftY : reachTop)-(top+ty));
    }

    // Stash and state both rebuild the entire taskbar layout. On upright
    // clover require the actual pager AND settle receipts before batching.
    boolean mergeReleaseInsets(int task,int rotation) {
        return mergeReleaseInsets(task,rotation,false);
    }

    boolean mergeReleaseInsets(int task,int rotation,boolean confirmedLeft) {
        if (!timed || settled || taken || !canBridge(task) || !reachLane(rotation)) return false;
        if (leftClock()) return paged;
        // A slower upright left release can lack a projection clock.
        // Both host receipts and the same full layout rebuild still apply.
        // This must not grant early capture, frame credit or a faster curve.
        if (confirmedLeft && paged && rotation==0 && leftTarget() && !turning()) return true;
        // Quickstep can confirm the requested pause immediately before UP,
        // too late for a green draw. A live compact left projection and
        // both host receipts suffice to combine the two synchronous calls.
        // No left clock means no COMMIT deferral or early capture.
        if (rotation==1 && paged && promptedLeft()) return true;
        return reachClock() && rightReach() && (rotation==1 || paged);
    }

    private boolean promptedLeft() {
        return leftTarget() && !turning() && landingMs==SHORT_MS && compactHold && !rolling &&
                promptedAt>=0 && promptedAt<=upAt && ready(upAt);
    }

    // A stationary portrait release can have the same verified pager
    // and settle pair as a short swipe. Move only the merged inset pass;
    // never promote this gesture to a short trip or allow early capture.
    boolean deferReleaseInsets(int task,int rotation,boolean greenShort) {
        if (!reachLane(rotation) || turning() || !paged || !timed || settled || taken ||
                !canBridge(task)) return false;
        // A wide right drop can merge even without the pager receipt.
        // Never move that case, a long hold or a generic overview off UP.
        if (rotation==1) return greenShort && density==1.75f && landingMs<=SHORT_MS &&
                (leftClock() || (reachClock() && rightReach()));
        return greenShort || heldPortraitClock();
    }

    private boolean heldPortraitClock() {
        return portraitHold && (leftClock() || (reachClock() && rightReach()));
    }

    boolean fadePeers() { return reachable && corner>=0 && following; }

    // A newly acquired grid cannot borrow a previous side or a release.
    boolean joinProjection(int task,int rotation,int writtenSide) {
        return !released && cutOverview(task,rotation,writtenSide,-1);
    }

    // A compact live surface is independent of the launcher view tree.
    // A slow diagonal can reach exactly the same pose as a fast one.
    // This is presentation only, never a pause or a destination receipt.
    boolean cutOverview(int task,int rotation,int writtenSide,int hiddenSide) {
        if (!live() || task!=id || !anchored || !fadePeers() || writtenSide!=corner ||
                !(LiftCue.portraitLane(width,height,radius,rotation) ||
                  ((rotation==1 || rotation==3) && LiftCue.compactLane(width,height,radius))))
            return false;
        if (released) return recents || hiddenSide==corner;
        return !previewVeto && mix==1 && currentReach()==1 &&
                (compactHold || hiddenSide==corner);
    }

    // Never suppress chrome for an ordinary pause, an unconfirmed UP or a
    // vetoed destination. Keep the same gate through the screenshot switch.
    boolean quietChrome(boolean ready) {
        return anchored && mix>0 && fadePeers() && (released ? recents : ready && paused);
    }
    // The projected clock and early cover are calibrated for rightward motion only.
    boolean rightReach() { return corner==1 && fadePeers(); }

    float peerAlpha(boolean confirmed,int rotation,boolean hidden) {
        // A confirmed compact tile no longer needs the faint grid behind
        // it. columnGrip is only assigned by a portrait projection. In
        // landscape compactHold is cleared on motion, side change and
        // rejected writes. Never start hiding on an undecided UP.
        if (confirmed && paused && anchored && fadePeers() && mix==1 &&
                (released ? hidden : compactHold && currentReach()==1)) {
            if ((rotation==1 || rotation==3) && LiftCue.compactLane(width,height,radius))
                return 0;
            if (quick && columnGrip==corner && LiftCue.portraitLane(width,height,radius,rotation))
                return 0;
        }
        return peerAlpha(confirmed);
    }

    // Only quiet the other cards. The running task and split picker
    // retain their own transforms. No timer: retract on the same MOVE.
    float peerAlpha(boolean confirmed) {
        if (!reachable || !anchored || mix<=0) return 1;
        if (fadePeers() && (confirmed || released)) return released && recents ? 0 : .015f;
        if (released) return 1;
        return approachAlpha(currentReach()*mix);
    }

    // Spend more of the fade while moving, not on the green tick or UP.
    // No independent animation: reversing the stroke retraces the curve.
    static float approachAlpha(float progress) {
        if (!(progress>0)) return 1;
        if (progress>=1) return .06f;
        return 1-.94f*progress*(1.5f-.5f*progress);
    }

    // Recede about each card's own center as the finger enters the
    // right lane. Finish the depth change before the confirmation tick.
    static float peerScale(float alpha) {
        if (!Float.isFinite(alpha) || alpha<0 || alpha>=1) return 1;
        return 1-.14f*Math.min(1,(1-alpha)/.94f);
    }

    static boolean changeDepth(float before,float after,boolean resized) {
        return after>0 && (resized || peerScale(before)!=peerScale(after));
    }

    // Include split pairs in the grid, not the live task, clear-all,
    // an arbitrary plugin subclass or any child nested inside a pair.
    static boolean peerType(Class<?> running,Class<?> other,Class<?> pair,Class<?> desktop) {
        return running!=null && other!=null && (other==running ||
                ((other==pair || other==desktop) && other.getSuperclass()==running));
    }

    private long edgeFrame;
    private boolean portraitFlush,portraitRim,portraitRelease;
    private float portraitStart=Float.NaN;
    boolean paced() { return !reachPaced && landingMs==EDGE_MS; }
    int landingMs() { return landingMs; }
    private int id=-1;
    int width,height,radius,corner=-1;
    private long entered,upAt;
    private boolean timed,paged,recoiling;
    private float ox,oy,x,y,distance,holdSlop,anchorX,anchorY;
    private boolean anchored,released,settled,recents,following,paused,taken;
    private float density,coverage;
    float mix,tx,ty,scale=1;
    final DockCrop crop=new DockCrop();

    private static int cornerRadius(int w,int h,float density) {
        return Math.max(1,Math.round(Math.min(108*density,.16f*Math.min(w,h))));
    }

    boolean begin(int task,int w,int h,float density,float px,float py) {
        clear();
        if (task<0 || w<=0 || h<=0 || !Float.isFinite(density) || density<=0 ||
                !Float.isFinite(px) || !Float.isFinite(py) || px<0 || px>=w ||
                py<h*.32f || py>h*.92f) return false;
        id=task; width=w; height=h;
        this.density=density;
        radius=cornerRadius(w,h,density);
        holdSlop=Math.min(28*density,h*.045f);
        distance=Math.min(96*density,h*.14f);
        ox=x=px; oy=y=py;
        return true;
    }

    void clear() {
        dockPose=-1;
        projectedReach=quietReach=guardHeld=false;
        previousThumb=-1;
        gripResult=0;
        paintedStart=adjacentStart=false;
        columnTurn=false;
        columnGrip=-1;
        quietLeft=-1;
        leftDockAtSettle=false;
        leftPaced=leftReleaseGrip=physicalHold=reachPaced=portraitHold=wideLeft=directOpening=false;
        columnRetreat=columnSeam=seamFrames=false;
        openingFloor=-1;
        firstWrite=-1;
        reachFrame=-1;
        reachProgress=catchUp=0;
        releaseSpeed=rollIn=0;
        pageCredit=0;
        extendedReach=false;
        reachable=quick=rolling=false;
        landingMs=LANDING_MS;
        portraitFlush=portraitRim=portraitRelease=false;
        portraitStart=Float.NaN;
        pin=Pin.NONE;
        original=columnSample=thumbSample=false;
        releaseBlocks=releaseProof=0;
        id=corner=-1;
        edgeSide=-1;
        lastPosition=stillSince=guideAt=promptedAt=-1;
        nearEnd=-1;
        pendingCut=0;
        nearStroke=nearPose=false;
        compactHold=false;
        quietStep=renewed=previewVeto=wideStop=false;
        guidePeakY=Float.NaN;
        guiding=false;
        anchored=released=settled=recents=following=paused=taken=timed=paged=recoiling=false;
        scale=1;
        coverage=mix=tx=ty=0;
    }

    boolean live() { return id>=0; }

    boolean move(float px,float py,long time) {
        return move(px,py,time,time);
    }

    // A late binding can count actual motionless time, never time in
    // the visible corner. Keep the full corner dwell from attachment.
    boolean move(float px,float py,long time,long lastMove) {
        return move(px,py,time,lastMove,false);
    }

    boolean move(float px,float py,long time,long lastMove,boolean greenLeft) {
        if (!live() || released) return false;
        portraitFlush=portraitRim=false;
        if (!Float.isFinite(px) || !Float.isFinite(py) || px<0 || py<0 || px>=width || py>=height) {
            clear(); return false;
        }
        quietStep=paused && corner>=0 && !renewed && lastPosition>=0 &&
                time-lastPosition>=STILL_MS && closeStep(px,py);
        // Only the immediately preceding projected batch can be a reference.
        // A held pose cannot renew its own allowance on the next MOVE.
        previousThumb=-1;
        adjacentStart=paintedStart && compactHold && projectedReach && corner==1 &&
                time>lastPosition && time-lastPosition<=24;
        if (adjacentStart && thumbSample && x>originalX && y<originalY) {
            previousThumb=thumbTime;
            previousX=originalX;
            previousY=originalY;
        }
        paintedStart=false;
        gripResult=0;
        original=columnSample=thumbSample=false;
        float lane=trackReach(px,py,time,greenLeft);
        long cut=nearPose ? nearEnd : pendingCut;
        boolean advancing=cut>time && time>=lastPosition && !rolling && !paused && !previewVeto &&
                py>height*.5f && py<y && (px-origin)*(px-x)>0 && (px-origin)*(x-origin)>0 &&
                (px-width*.5f)*(x-width*.5f)>0;
        nearPose=false;
        // The lane can round up to the selection threshold one MOVE
        // before following latches, including a central landscape stroke.
        // Keep only an existing cut; never grant a corner or extend its lease.
        boolean bridging=advancing && !following && lane<1;
        // A stationary attach can be 1-4 polls late. Neither the entry
        // band nor its visual deadline can be earned by polling. Keep
        // lastPosition on the host clock for real corner dwell below.
        nearStroke=nearEnd!=0 && lane>=.70f && (lane<.999f || bridging) && corner<0 &&
                lastMove>=0 && lastMove<=time && time-lastMove<APPROACH_MS &&
                lastMove-begun>=140 && lastMove-begun<=220 && py>height*.5f && py<y &&
                (px-origin)*(px-x)>0 && (nearEnd<0 || (px-origin)*(x-origin)>0) &&
                ((LiftCue.compactLane(width,height,radius) && centralStroke(origin,width,height,density)) ||
                 (nearLane(0) && Math.abs(origin-width*.5f)<=56*density));
        if (nearStroke) nearSample=lastMove;
        else if (nearEnd>0) retireNear();
        x=px; y=py; lastPosition=time;
        float up=oy-y;
        // A sideways app switch or pulling back down must not move the live tile.
        if (up < -holdSlop || (!following && up<holdSlop*.5f && Math.abs(x-ox)>width*.25f)) {
            clear(); return false;
        }
        // A straight swipe in the central lane remains entirely Quickstep's.
        // Enter gradually on diagonal travel or if already near the side.
        float side=Math.min(x,width-x);
        float lateral=Math.max(Math.abs(x-ox)-holdSlop,2*radius-side);
        // A long diagonal with only a short vertical rise used to leave the
        // tile hundreds of pixels behind the finger. Count lateral travel
        // once upward intent is established; pure paging stays untouched.
        float rise=(up-holdSlop*.5f)/holdSlop;
        float travel=(up+Math.abs(x-ox)-holdSlop)/distance;
        float intent=Math.min(rise,Math.min(travel,lateral/(radius*.7f)));
        // A portrait stroke may have spent most of its lateral travel by
        // the time Quickstep binds the live tile. The actual DOWN still
        // proves the diagonal. Do not rebase the grip or bypass pause.
        // Blend in the same travel for a late central landscape pickup.
        // A complete lane and an actual rise are still required to select.
        if (height>width || (reachable && centralStroke(origin,width,height,density)))
            intent=Math.max(intent,Math.min(rise,lane));
        float t=Math.min(1,Math.max(0,following ? rise : intent));
        // Once picked up, crossing the center to the other corner must
        // not hand the tile back to the pager for a single frame.
        if (t==1) following=true;
        else if (t==0) following=false;
        mix=t*t*(3-2*t);
        int old=corner;
        boolean tip=side*side+y*y<=radius*radius;
        boolean diagonal=following && lane>=.999f;
        corner=up>=holdSlop*2 && (tip || diagonal) ? (x<width*.5f?0:1) : -1;
        if (old!=corner) projectedReach=false;
        if (corner>=0 && nearEnd!=0) retireNear();
        if (old!=corner) quick=reachable && corner>=0 && time>=begun && time-begun<=QUICK_LIMIT;
        pendingCut=advancing && (nearStroke || (diagonal && corner>=0 && quick)) ? cut : 0;
        trackGuide(time,lastMove);
        if (old!=corner) { entered=time; recoiling=quietStep=renewed=previewVeto=false; }
        if (corner<0) { stillSince=promptedAt=-1; compactHold=false; }
        else {
            float dx=px-stillX,dy=py-stillY,slop=6*density;
            if (old!=corner || stillSince<0 || time<stillSince || dx*dx+dy*dy>slop*slop) {
                compactHold=false;
                promptedAt=-1;
                stillSince=old<0 && lastMove>=0 && lastMove<=time && time-lastMove<=Preview.MAX_WAIT
                        ? lastMove : time;
                stillX=px; stillY=py;
            }
        }
        return old!=corner;
    }

    private int edgeSide=-1;
    private float edgeDistance,edgeTop,edgeGap;
    private boolean constrained;

    // At the end of a diagonal a wide task can contract faster than the
    // finger travels. Keep its nearer edge from retreating under the finger.
    // Spend any correction on actual return travel, never on a frame timer.
    private float followEdge(float left) {
        if (width<=height || mix!=1 || crop.width>width) {
            edgeSide=-1;
            return left;
        }
        int side=x<width*.5f ? 0 : 1;
        float distance=side==0 ? x : width-x;
        float gap=side==0 ? left : Math.max(0,width-crop.width-left);
        boolean limit=side==edgeSide && crop.pad>0 &&
                (constrained || (distance<=edgeDistance && y<=edgeTop));
        constrained=false;
        if (limit && gap>edgeGap) {
            float retreat=Math.max(0,distance-edgeDistance)+Math.max(0,y-edgeTop);
            // Never move the far edge past the touch, even for an unusual aspect.
            float cap=Math.max(distance-crop.width,edgeGap+retreat);
            if (gap>cap) {
                gap=cap;
                left=side==0 ? gap : width-crop.width-gap;
                constrained=true;
            }
        }
        edgeSide=side; edgeDistance=distance; edgeTop=y; edgeGap=gap;
        return left;
    }

    // Same UP and end as the host. Use one monotone frame time across
    // both simulators. Reach uses a distance budget; the unrelated
    // 96 ms edge path still peaks at 1/80 of its travel per ms.
    private float progress(long now) {
        if (columnTurn) {
            if (now<=reachFrame) return reachProgress;
            reachFrame=now;
            // A longer path within the same 118 ms budget. Don't grant
            // any additional task, page or static-cover permissions.
            reachProgress=reachStep(columnProgress(now-upAt));
            return reachProgress;
        }
        if (leftMotion()) {
            // Both simulators can write in one frame. Do not charge a
            // late step twice, or replay it at an earlier timestamp.
            if (now<=reachFrame) return reachProgress;
            boolean held=portraitHold || wideLeft;
            float target=straightProgress(now,held ? Math.min(32,landingMs-cruiseMs()) : landingMs-96);
            // A direct portrait opening can also miss a traversal. Reuse
            // the same remaining-distance budget, not a second clock.
            reachProgress=directOpening || held || fastLeft() ? reachStep(target) : target;
            return reachProgress;
        }
        if (reachClock()) {
            // Quickstep and its live-tile simulator may submit the same
            // timestamp. Never spend the same step twice.
            if (openingFloor>=0 && now>=upAt) now=Math.max(now,openingFloor);
            if (now<=reachFrame) return reachProgress;
            float target=straightProgress(now,Math.min(32,landingMs-cruiseMs()));
            boolean ease=directOpening || portraitHold || ((landingMs==SHORT_MS || extendedReach) &&
                    quick && LiftCue.compactLane(width,height,radius));
            reachProgress=ease ? reachStep(target) : target;
            return reachProgress;
        }
        if (!paced()) {
            // Quickstep can write the moving pager again between UP and
            // setEndTarget. Do not fade the grip toward the grid during
            // that gap. The first target, including a veto, uses the
            // original clock. A missing target still expires on time.
            int hold=!recents && waitForLanding() ? 32 : 0;
            float t=Math.min(1,Math.max(0,(now-upAt-hold)/(float)(landingMs-hold)));
            float target=t*t*(3-2*t);
            if (!recents) return target;
            boolean wide=LiftCue.compactLane(width,height,radius) && promptedLeft();
            if (!wide && !columnSeam()) return target;
            // Late host: stay on uptime and the original smoothstep. Count
            // each pose once and spread only excess early displacement.
            if (now<=reachFrame) return reachProgress;
            // A regular 60 Hz smoothstep can travel over 20% per frame.
            // Only borrow the existing recovery budget after a real gap.
            boolean late=wide && now-Math.max(upAt,reachFrame)>21;
            reachFrame=now;
            reachProgress=reachStep(target,late);
            return reachProgress;
        }
        edgeFrame=Math.max(edgeFrame,now);
        return ramped(edgeFrame-upAt,EDGE_MS,16,0);
    }

    // Both paced lanes already checked the display and rotation. Pick
    // once on the first advancing simulator write, never between frames.
    private float straightProgress(long now,int ramp) {
        long elapsed=now-upAt;
        if (reachFrame==upAt)
            directOpening=elapsed<=24 && timed && paged && !settled && !taken &&
                    landingMs==SHORT_MS && !portraitHold && quick && !rolling &&
                    rollIn==0 && density==1.75f && LiftCue.portraitLane(width,height,radius,0);
        reachFrame=now;
        // A held portrait drop may have a long interval before the last
        // visible step. Keep the same cruise, braking distance and end
        // time. Integrate smoothstep velocity instead of a linear fall:
        // u^3 (1 - u/2) joins cruise at 1/2 with unit slope, and lands
        // with both velocity and acceleration zero. Never borrow time
        // from the host or change the first step, turns or rolling drops.
        long remaining=landingMs-elapsed;
        if (portraitHold && rollIn==0 && remaining>0 && remaining<ramp) {
            float u=remaining/(float)ramp;
            return 1-(ramp/(float)(landingMs-ramp))*u*u*u*(1-.5f*u);
        }
        if (!directOpening) return ramped(elapsed,landingMs,ramp,rollIn);
        // Two simulator writes can share the first displayed frame. Keep
        // the initial response, then ease into cruise instead of reaching
        // full speed at 10 ms. Integrals in cruise-ms: 1.8 + 19.2 + 67 + 8.
        if (elapsed>=113) return 1;
        if (elapsed<=6) return elapsed*elapsed/(20f*96);
        if (elapsed<30) {
            float t=elapsed-6;
            return (1.8f+t*(.6f+t/120))/96;
        }
        if (elapsed<=97) return (elapsed-9)/96f;
        // Integrate smoothstep velocity over 16 ms. Speed stays within
        // cruise, with zero acceleration at both joins. The last 5 ms
        // keep the final pixels still without advancing the host clock.
        float u=(113-elapsed)/16f;
        return 1-u*u*u*(2-u)/12;
    }

    // Trace the pose actually used by the monotonic simulator clock, not
    // the caller's possibly older timestamp. Never evidence of presentation.
    int directAge() {
        return directOpening && !columnTurn && (leftMotion() || reachClock())
                ? (int)(reachFrame-upAt) : -1;
    }

    // Start at a fraction of cruise speed. Lengthening the braking ramp
    // by that same fraction preserves distance, peak speed and deadline.
    private static float ramped(long elapsed,int total,float ramp,float carry) {
        if (elapsed>=total) return 1;
        float span=total-ramp;
        if (elapsed<ramp)
            return elapsed*(carry+(1-carry)*elapsed/(2*ramp))/span;
        float tail=total-elapsed,brake=ramp*(1+carry);
        if (tail<brake) return 1-tail*tail/(2*brake*span);
        return (elapsed-ramp*.5f*(1-carry))/span;
    }

    // The last display may follow a change in presentation cadence.
    // Reduce the distance still exposed then, not the host deadline.
    // A linear 10 ms acceleration and a cubic velocity brake over the
    // last 13 ms meet cruise at unit speed. Integrating the brake gives
    // a quartic distance tail; the last real write is still required.
    private float columnProgress(long elapsed) {
        if (elapsed>=landingMs) return 1;
        float span=landingMs-5-13*.75f;
        if (elapsed<10) return elapsed*elapsed/(20*span);
        long remaining=landingMs-elapsed;
        if (remaining>=13) return (elapsed-5)/span;
        float u=remaining/13f;
        return 1-(13*.25f/span)*u*u*u*u;
    }

    // Travel up the outside of the occupied column and round into its top
    // slot. Progress measures arc length, not separate X and Y eases. The
    // two straight segments meet the quarter circle at matching tangents.
    private void turnIntoColumn(float left,float top,float fraction) {
        if (fraction!=turnFraction) {
            turnFraction=fraction;
            float travel=fraction*turnLength;
            float sign=corner==0 ? -1 : 1;
            if (travel<=turnStraight) {
                poseX=turnX;
                poseY=turnY-travel;
            } else if (travel>=turnStraight+turnBend) {
                poseX=turnEnd-sign*(1-fraction)*turnLength;
                poseY=turnCeiling;
            } else {
                float r=turnRadius;
                double angle=(travel-turnStraight)/r;
                poseX=turnX+sign*r*(1-(float)Math.cos(angle));
                poseY=turnCeiling+r*(1-(float)Math.sin(angle));
            }
        }
        tx=poseX-crop.pad-left;
        ty=poseY-top;
    }

    // Use the first real, already cropped task rectangle to locate the grip.
    // Reproject it on each system animation frame, even if the pager also scrolls.
    boolean project(int task,float left,float top,float w,float h,long now) {
        dockPose=-1;
        pendingCut=0;
        nearPose=false;
        boolean hadGrip=projectedReach;
        if (!released) {
            columnGrip=-1;
            projectedReach=portraitFlush=portraitRim=compactHold=false;
        }
        if (task!=id || !live() || !(w>0 && h>0) ||
                !Float.isFinite(left+top+w+h)) { retireNear(); return false; }
        if (!anchored) {
            anchorX=Math.max(.1f,Math.min(.9f,(ox-left)/w));
            anchorY=Math.max(.1f,Math.min(.9f,(oy-top)/h));
            anchored=true;
        }
        float strength=mix,landing=0;
        if (released) {
            float t=progress(now);
            if (recents && corner>=0) landing=t;
            else strength*=1-t;
        }
        coverage=strength+(1-strength)*landing;
        if (coverage<=0) { edgeSide=-1; scale=1; tx=ty=0; return false; }
        if (columnTurn) {
            // The accepted MOVE is already fully cropped. Re-fit its
            // visible dimensions to each caller, even on an identical tick.
            crop.fit(w,h);
            scale=crop.zoom;
            turnIntoColumn(left,top,landing);
            if (!(scale>0 && Float.isFinite(scale+tx+ty))) return false;
            if (landing==1) dockPose=reachFrame;
            return true;
        }
        float compact=LiftDock.scale(width,height,density,w,h);
        float shrink=Math.max(0,Math.min(1,(oy-y-holdSlop)/Math.max(distance,oy-radius-holdSlop)));
        shrink=shrink*shrink*(3-2*shrink);
        float reach=currentReach();
        float held=1+(compact-1)*Math.max(shrink,reach)*mix;
        float approach=Math.max(DockCrop.approach(Math.min(x,width-x),y,radius),reach)*mix;
        crop.set(width,height,density,w,h,held,approach);
        float leftGrip=followEdge(LiftDock.grip(x,anchorX,crop.width,width));
        // A stationary tile can receive a displaced UP with no intervening
        // frame. Only RECENTS interpolates from its last visible edge.
        if (released && recents && corner>=0 && Float.isFinite(portraitStart))
            leftGrip=portraitStart;
        float topGrip=LiftDock.grip(y,anchorY,crop.height,height);
        if (approach==1 && strength==1 && ((recents && columnSeam()) ||
                ((leftReleaseGrip || portraitHold || wideLeft) && leftClock()))) {
            // Interpolate from the last submitted tile, not an UP-only
            // coordinate. Never do this on an overview veto or a return.
            leftGrip=lastLeftX;
            topGrip=lastLeftY;
        }
        // A compact MOVE can project slightly past the eventual UP.
        // Keep the last grip on retreating axes only, never a different
        // destination. The real UP still controls eligibility and timing.
        if (corner==1 && strength==1 && approach==1 && waitForLanding()) {
            if (!released) {
                // The last MOVE can still be presented after UP. Suppress
                // only tiny backwards corrections of an already compact
                // tile, relative to its submitted grip, not the last sample.
                // Never filter the finger, selection, or cancellation.
                if (hadGrip && quick && lastPosition-begun<=365 &&
                        centralStroke(origin,width,height,density)) {
                    float dx=leftGrip-reachLeft,dy=topGrip-reachTop;
                    float limit=4*density;
                    boolean tiny=dx>=-limit && dy<=limit && closeProjection(dx,dy,false);
                    gripResult=tiny ? 0 : predictionRetreat(dx,dy);
                    if (tiny || gripResult>0) {
                        leftGrip=Math.max(leftGrip,reachLeft);
                        topGrip=Math.min(topGrip,reachTop);
                    }
                }
                paintedStart=stillSince==lastPosition && gripResult<=0;
                projectedReach=true;
                reachLeft=leftGrip;
                reachTop=topGrip;
            } else if (projectedReach && (landingMs==SHORT_MS || reachPaced || guardHeld)) {
                float dx=leftGrip-reachLeft,dy=topGrip-reachTop;
                if (closeProjection(dx,dy,guardHeld) ||
                        (recents && rightSeam() && dx<=0 && dy>=0)) {
                    // A continued thumb stroke has no frame at its UP-only
                    // offset. Start the landing at the submitted MOVE instead.
                    leftGrip=rolling || portraitHold ? reachLeft : Math.max(leftGrip,reachLeft);
                    topGrip=rolling || portraitHold ? reachTop : Math.min(topGrip,reachTop);
                }
            }
        }
        // A tall task is cropped vertically. Never apply the wide tile's
        // horizontal retreat cap. Remember the projection, not the finger.
        if (!released && width<height && corner>=0 && approach==1 && strength==1 && topGrip==0) {
            portraitFlush=leftGrip==(corner==0 ? 0 : width-crop.width);
            portraitRim=onRim(leftGrip);
        }
        tx=(leftGrip-crop.pad-left)*strength;
        ty=(topGrip-top)*strength;
        scale=crop.zoom;
        if (landing>0) {
            crop.set(width,height,density,w,h,1,1);
            scale+=(crop.zoom-scale)*landing;
            tx+=(LiftDock.left(corner,width,density,crop.width)-crop.pad-left-tx)*landing;
            ty+=(LiftDock.top(height,density)-top-ty)*landing;
        } else if (released && strength<mix) {
            float remaining=strength/mix;
            scale=1+(scale-1)*remaining;
            crop.inset*=remaining;
            crop.trim*=remaining;
        }
        if (!(scale>0 && Float.isFinite(scale+tx+ty))) return false;
        // The grip starts at the working-band crossing, not at DOWN.
        // On a steep diagonal the visible crop can already be a mini
        // while the travel latch still lacks the final horizontal pixels.
        // The crop can quiet the grid; only the latch can choose a corner.
        if (nearStroke && !released && coverage>=.8f && !rolling && crop.width>0 && crop.height>0) {
            // The upright pre-compact face is taller. Limit both axes:
            // neither a wide page swipe nor a tall uncropped task qualifies.
            nearPose=nearLane(0)
                    ? crop.width<=1.75f*DockLaunch.coverWidth(0,width,height) &&
                      crop.height<=1.75f*DockLaunch.COVER_HEIGHT
                    : crop.width<=2*DockLaunch.coverWidth(1,width,height) &&
                      crop.height<=4f/3*DockLaunch.COVER_HEIGHT;
        }
        if (!released && corner>=0 && strength==1 && approach==1) {
            if (width<height) {
                columnGrip=corner;
                turnX=leftGrip;
                turnY=topGrip;
            }
            if (now>=stillSince) {
                compactHold=true;
                if (corner==0) {
                    lastLeftX=leftGrip;
                    lastLeftY=topGrip;
                }
            }
        }
        // A visually complete direct brake is not a settle receipt.
        if (landing==1 && (!directOpening || reachFrame>=upAt+landingMs))
            dockPose=leftMotion() ? reachFrame : now;
        return true;
    }

    float radiusInBuffer(float original,float mappedWidth,int cropWidth) {
        float factor=scale*mappedWidth/cropWidth;
        if (!live() || coverage<=0 || cropWidth<=0 || !Float.isFinite(factor) ||
                factor<=.001f || !Float.isFinite(original)) return original;
        float radius=Math.min(cropWidth*.25f,Math.round(12*density)/factor);
        return original+(radius-original)*coverage;
    }

    // A stationary compact tile may have been submitted beyond the UP.
    // Beyond the normal radius, accept only a correction along the same
    // bottom-to-finger diagonal inside the central portrait lane. This
    // selects a visual origin only; move() still consumes the actual UP.
    private boolean alignedRetreat(float px,float py,float inward,float down,long elapsed) {
        if (elapsed<STILL_MS || inward<=0 || down<=0 || x<radius || x>width-radius ||
                y<=height*.5f || py>=height || (x<width*.5f)!=(px<width*.5f) ||
                reach(px,py,origin,width,height,density)!=1) return false;
        float run=Math.abs(px-origin),rise=height-py;
        float cross=inward*rise-down*run,slop=6*density;
        return cross*cross<=slop*slop*(run*run+rise*rise);
    }

    private boolean smallRetreat(float inward,float down) {
        float limit=32*density;
        return inward>=0 && down>=0 && inward*inward+down*down<=limit*limit;
    }

    private boolean closeProjection(float dx,float dy,boolean diagonal) {
        float limit=18*density;
        return dx*dx+dy*dy<=limit*limit ||
                (diagonal && dx<=0 && dy>=0 && dx>=-limit && dy<=limit);
    }

    private boolean closeStep(float px,float py) {
        float dx=px-x,dy=py-y,limit=18*density;
        return dx*dx+dy*dy<=limit*limit;
    }

    // MOVE is observed before the detector runs. If a late, near-identical
    // sample revokes a visible hold, tracking was still suspended during MOVE.
    // Start a fresh quiet interval once per corner, not a synthetic pause.
    boolean pauseChanged(boolean current,boolean indicated,long now) {
        boolean retry=!current && indicated && live() && !released && ready(now) &&
                quietStep && !renewed && following && now>=lastPosition && now-lastPosition<=48;
        pause(current);
        quietStep=false;
        if (!retry) return false;
        renewed=true;
        stillX=x; stillY=y; stillSince=lastPosition;
        return true;
    }

    // The host alone grants a pause, and can revoke it while paging.
    void pause(boolean current) {
        if (!live() || released) return;
        if (current) retireNear();
        if (paused && !current) previewVeto=true;
        paused=current;
        if (!current) promptedAt=-1;
        if (current) { guideAt=-1; guiding=false; }
    }

    // A guide is not a pause. Only Quickstep can authorize a drop.
    float guide() {
        if (!live() || released) return 0;
        if (guiding || (paused && ((Math.abs(x-ox)<=holdSlop && y<=oy) || guideLane()))) return 1;
        return mix;
    }

    // A confirmed direction label must not blink out when the finger
    // resumes moving but the crop is still barely following. The overlay
    // alone samples this latch. Never feed it back into pause or mix.
    float paintedGuide() {
        float amount=guide();
        if (!live() || released || mix>=1 || !guideLane()) {
            guidePeakY=Float.NaN;
        } else if (amount==1) {
            guidePeakY=y;
        } else if (y<=guidePeakY+6*density) {
            guidePeakY=Math.min(y,guidePeakY);
            return 1;
        } else {
            guidePeakY=Float.NaN;
        }
        return amount;
    }

    private boolean dwelt(long now) {
        return now-entered>=dwellMs() || (promptedAt>=0 && now>=promptedAt);
    }

    boolean ready(long now) {
        return paused && anchored && corner>=0 && dwelt(now);
    }

    // Capture the individual blockers before finishRelease clears the corner.
    // No coordinates or task identities are needed to distinguish them.
    private int releaseBlocks;
    int releaseBlocks() { return releaseBlocks; }

    // Physical pager edges, not drop sides: a rightward pull stretches
    // the left edge. Never release a second edge or an unrelated overscroll.
    int takeRecoil(int task,long now,float left,float right) {
        if (!live() || task!=id || released || recoiling || !following || !ready(now) ||
                !Float.isFinite(left+right) || left<0 || right<0 || left>1 || right>1) return -1;
        boolean toRight=corner==1;
        if (toRight ? x-ox<=holdSlop || left==0 || right!=0 :
                ox-x<=holdSlop || right==0 || left!=0) return -1;
        recoiling=true;
        return toRight ? 0 : 1;
    }

    // Use the latest projected crop, not the finger's distance to the
    // corner. A task can still be shrinking while the finger is stationary.
    boolean nearDock(int side,int l,int t,int r,int b) {
        if (corner<0 || side!=corner || mix!=1 || !following) return false;
        int w=DockCrop.taskWidth(width,density),h=DockCrop.taskHeight(height,density);
        float s=Math.min(.78f,LiftDock.scale(width,height,density,w,h));
        if (Math.abs(r-l-w*s)>2 || Math.abs(b-t-h*s)>2) return false;
        float dx=l-LiftDock.left(side,width,density,w*s),dy=t-LiftDock.top(height,density);
        float limit=48*density;
        return dx*dx+dy*dy<=limit*limit;
    }

    void release(long time) { release(time,false); }

    boolean withinTile(float px,float py,int l,int t,int r,int b) {
        return x>=l && x<r && y>=t && y<b && px>=l && px<r && py>=t && py<b;
    }

    // A resampled MOVE may extrapolate past the last real point. Only
    // compare its immediate physical predecessor to UP, never to the pause
    // detector. The next MOVE invalidates this one-sample observation.
    private boolean original,columnSample,thumbSample;
    private long thumbTime;
    private int releaseProof;
    int releaseProof() { return releaseProof; }
    private float originalX,originalY;
    boolean hasOriginal() { return original; }

    void original(float px,float py,long sample,long time) {
        original=columnSample=thumbSample=false;
        if (!live() || released || corner<0 || time!=lastPosition || sample<0 ||
                time<sample || time-sample>12 || !(px>=0 && px<width && py>=0)) return;
        float edge=corner==0 ? px : width-px;
        if (edge*edge+py*py<=radius*radius) {
            originalX=px; originalY=py; original=true;
            return;
        }
        // A resampled MOVE can extrapolate up and left past the physical
        // endpoint. Only retain the adjacent real point in the same lane.
        if (corner==0 && quick && LiftCue.portraitLane(width,height,radius,0) &&
                px>=x && py>=y && closeStep(px,py) && reach(px,py,origin,width,height,density)==1) {
            originalX=px; originalY=py; columnSample=true;
        }
        // For a short central diagonal, compare the final UP with the
        // actual sample immediately before Android's predicted endpoint.
        // Both points must already be inside the same fully acquired lane.
        if (quick && !rolling && sample<time && centralStroke(origin,width,height,density) &&
                LiftCue.compactLane(width,height,radius) && lastPosition==stillSince &&
                (corner==0 ? px>=x && px<width*.5f : px<=x && px>width*.5f) &&
                py>=y && closeStep(px,py) && reach(px,py,origin,width,height,density)==1) {
            originalX=px; originalY=py; thumbTime=sample; thumbSample=true;
        }
    }

    private long previousThumb=-1;
    private float previousX,previousY;
    private boolean paintedStart,adjacentStart;
    private int gripResult;

    boolean heldPrediction() { return holdKind()>0; }
    int holdKind() { return !released && projectedReach ? gripResult : 0; }

    // Positive: hold the projection for one batch. Negative: keep tracking
    // and report only the failed check, never the pointer or task.
    private int predictionRetreat(float dx,float dy) {
        if (dx>=0 || dy<=0) return 0;
        if (!adjacentStart) return -1;
        if (rolling || renewed || previewVeto) return -2;
        float limit=6*density;
        // Inside the same quiet circle, original() deliberately does not
        // grant fresh timing evidence. Hold only its first diagonal recoil.
        if (lastPosition>stillSince && stillSince>=0 && LiftCue.compactLane(width,height,radius))
            return dx*dx+dy*dy<=limit*limit && x<stillX && y>stillY ? 2 : -3;
        if (previousThumb<0) return -4;
        if (!thumbSample) return -5;
        if (thumbTime<=previousThumb || thumbTime-previousThumb>24) return -6;
        float ax=originalX-previousX,ay=previousY-originalY;
        if (ax<0 || ay<0) return -7;
        if (dx>=-limit && dy<=limit) return 1;

        // A larger apparent reversal needs two almost stationary real
        // points and a new prediction already inside the jitter circle.
        // Keep the previous grip only if an UP at the real point could
        // still use that same grip under the ordinary release tolerance.
        if (previousThumb-begun<140 || lastPosition-begun>200 ||
                ax*ax+ay*ay>limit*limit) return -8;
        float rx=x-originalX,ry=originalY-y,jitter=4*density;
        if (rx*rx+ry*ry>jitter*jitter) return -9;
        float u=LiftDock.grip(originalX,anchorX,crop.width,width)-reachLeft;
        float v=LiftDock.grip(originalY,anchorY,crop.height,height)-reachTop;
        return u<=dx && v>=dy && closeProjection(u,v,false) ? 3 : -10;
    }

    private boolean sameThumbStop(float px,float py,long time) {
        if (!thumbSample || !compactHold || !quick || rolling || renewed ||
                promptedAt<lastPosition || time<promptedAt || time-entered>=dwellMs() ||
                !ready(time) || !closeStep(px,py) || reach(px,py,origin,width,height,density)!=1)
            return false;
        float dx=px-originalX,dy=py-originalY,slop=6*density;
        return dx*dx+dy*dy<=slop*slop;
    }

    // Both the painted grip and the physical UP must be within one slop
    // radius of the same real sample. Do not accumulate MOVE corrections.
    private boolean closeColumnSample(float px,float py) {
        return columnSample && closeProjection(px-originalX,py-originalY,false) &&
                closeProjection(LiftDock.grip(originalX,anchorX,crop.width,width)-lastLeftX,
                        LiftDock.grip(originalY,anchorY,crop.height,height)-lastLeftY,false);
    }

    private boolean sameGrip(float px,float py) {
        return LiftDock.grip(py,anchorY,crop.height,height)==0 &&
                LiftDock.grip(px,anchorX,crop.width,width)==(corner==0 ? 0 : width-crop.width);
    }

    // Between the screen edge and the final dock: the horizontal trip
    // cannot exceed that of a flush tile. Never snap the pose to the edge.
    private boolean onRim(float left) {
        float target=LiftDock.left(corner,width,density,crop.width);
        return corner==0 ? left<=target : left>=target;
    }

    private boolean rimGrip(float px,float py) {
        return LiftDock.grip(py,anchorY,crop.height,height)==0 &&
                onRim(LiftDock.grip(px,anchorX,crop.width,width));
    }

    private boolean quietRim(float px,float py) {
        if (!portraitRim || !rimGrip(px,py)) return false;
        if (!original) return px==x && py==y && !portraitFlush;
        float dx=px-x,dy=py-y,rx=px-originalX,ry=py-originalY,limit=48*density;
        return dx*dx+dy*dy<=limit*limit && rx*rx+ry*ry<=1 && rimGrip(originalX,originalY) &&
                !(portraitFlush && sameGrip(originalX,originalY) && sameGrip(px,py));
    }

    // A final outward sample can travel farther than ordinary jitter without
    // pulling the compact tile off the edge. Check the last projected grip,
    // not just the hit zone. Only the cross axis can use stationary slop.
    enum Pin { NONE, STALE, INSET, MOTION, TOP, GRIP, FIXED, ORIGINAL, RIM }
    private Pin pin=Pin.NONE;
    Pin pin() { return pin; }

    private Pin pinnedStep(float px,float py) {
        if (portraitFlush && original && sameGrip(x,y) && sameGrip(originalX,originalY) &&
                sameGrip(px,py)) {
            float dx=px-x,dy=py-y,rx=px-originalX,ry=py-originalY,limit=48*density;
            if (dx*dx+dy*dy<=limit*limit && rx*rx+ry*ry<=1) return Pin.ORIGINAL;
        }
        if (!LiftCue.compactLane(width,height,radius) || edgeSide!=corner ||
                coverage!=1 || mix!=1 || edgeTop!=y ||
                edgeDistance!=(corner==0 ? x : width-x)) return Pin.STALE;
        if (edgeGap!=0) return Pin.INSET;
        float dx=corner==0 ? x-px : px-x,dy=y-py,limit=48*density;
        if (!(dx*dx+dy*dy<=limit*limit)) return Pin.MOTION;
        if (original && (dx<0 || dy<0)) {
            float rx=px-originalX,ry=py-originalY;
            if (rx*rx+ry*ry<=1 && sameGrip(x,y) && sameGrip(originalX,originalY) &&
                    sameGrip(px,py)) return Pin.ORIGINAL;
        }
        if (dx<0 || dy<0) {
            // Resampled diagonals can drift across the direction of travel.
            // Keep only a predominantly outward UP, strictly closer to the
            // same corner. Never grant this tolerance to MOVE or pause.
            float drift=-Math.min(dx,dy),edge=edgeDistance-dx;
            if (drift>6*density || 4*drift>Math.max(dx,dy) ||
                    edge*edge+py*py>=edgeDistance*edgeDistance+y*y) return Pin.MOTION;
        }
        // Only retain an already pinned pose: the last horizontal grip was
        // either clamped directly or capped by followEdge on a wide crop.
        if (LiftDock.grip(y,anchorY,crop.height,height)!=0) return Pin.TOP;
        if (crop.pad>0 && edgeDistance<=crop.width) return Pin.FIXED;
        float left=LiftDock.grip(x,anchorX,crop.width,width);
        return left==(corner==0 ? 0 : width-crop.width) ? Pin.FIXED : Pin.GRIP;
    }

    // UP can report a slightly different position after a long silence.
    // Process it normally first: leaving the corner always wins. Only the
    // projection and the landing clock may retain the already held pose.
    boolean releaseAt(float px,float py,long time,boolean close,boolean covered) {
        return releaseAt(px,py,time,close,covered,false);
    }

    boolean releaseAt(float px,float py,long time,boolean close,boolean covered,boolean greenLeft) {
        if (!live() || released) return false;
        int side=corner;
        float fromX=x,fromY=y;
        long elapsed=time-lastPosition;
        wideStop=compactHold && !close && !covered && !rolling && time-begun>365 &&
                (side==0 ? px<width*.5f : side==1 && px>=width*.5f) &&
                lastPosition>=0 && elapsed>=STILL_MS && stationary(time) && closeStep(px,py) &&
                centralStroke(origin,width,height,density);
        // Remember the quiet interval before move() consumes the UP.
        // A real MOVE back towards the centre must never qualify as jitter.
        boolean quiet=projectedReach && corner==1 && lastPosition>=0 &&
                time-lastPosition>=STILL_MS && stationary(time);
        // A diagonal UP may exceed the radial cutoff even when both
        // individual corrections are small. Allow extra room only for
        // two retreating axes after a long silence, never for speed.
        guardHeld=quiet && time-begun>365 && LiftCue.compactLane(width,height,radius) &&
                shortProjection() && closeProjection(px-x,py-y,true);
        quietReach=quiet && closeStep(px,py);
        // Preserve the first failed check before move() consumes the UP.
        // Only the reason code is traced, never the contact coordinates.
        quietLeft=!greenLeft || side!=0 ? 1 : columnGrip!=0 || !compactHold ? 2 :
                close || covered ? 3 : lastPosition<0 || elapsed<STILL_MS ? 4 :
                !stationary(time) ? 5 : !closeStep(px,py) ? 6 : 0;
        // A resampled MOVE may be >6 dp beyond its adjacent real sample.
        // Prove the quiet UP against that real sample before move() retires
        // it. This is motion evidence only: never restore the dwell timer.
        boolean physicalQuiet=false;
        if (quietLeft==0 && time-begun>365 && !rolling && ready(time) && closeColumnSample(px,py)) {
            float dx=px-originalX,dy=py-originalY,slop=6*density;
            physicalQuiet=dx*dx+dy*dy<=slop*slop;
        }
        boolean held=close && covered && ready(time) && stationary(time) && lastPosition>=0 &&
                time-lastPosition>=STILL_MS;
        float start=Float.NaN;
        if (held && portraitRim && LiftDock.grip(py,anchorY,crop.height,height)==0) {
            float dx=px-x,dy=py-y,limit=48*density;
            if (dx*dx+dy*dy<=limit*limit) start=LiftDock.grip(x,anchorX,crop.width,width);
        }
        if (held && quietRim(px,py)) {
            pin=Pin.RIM;
        } else if (held && !closeStep(px,py)) {
            pin=pinnedStep(px,py);
            held=pin==Pin.FIXED || pin==Pin.ORIGINAL;
        }
        // Check the real UP before a quiet release restores the last MOVE.
        boolean flush=covered && portraitFlush && sameGrip(px,py);
        // Save the projected grip eligibility before UP can reset the
        // 6 dp quiet radius. A rolling UP must move outward on BOTH axes
        // from a real, fully acquired MOVE, not from a previous roll.
        // A quiet portrait UP may reset compactHold even when the same
        // painted MOVE still owns the left corner. Require a real upright
        // projection and quiet interval; never extend landscape roll carry.
        boolean uprightColumn=side>=0 && columnGrip==side && elapsed>=stillMs() &&
                time-begun<=365 && LiftCue.portraitLane(width,height,radius,0);
        boolean upright=greenLeft && side==0 && uprightColumn;
        boolean physical=upright && closeColumnSample(px,py);
        // A quiet UP can retreat farther than the 18 dp pacing tolerance.
        // A larger correction also needs a full quiet interval and a
        // matching diagonal. An intervening drag invalidates compactHold.
        float inward=side==1 ? fromX-px : px-fromX,down=py-fromY;
        columnRetreat=(upright || (uprightColumn && side==1 && projectedReach)) &&
                !held && !rolling && !close && !covered && compactHold &&
                ready(time) && currentReach()==1 && mix==1 &&
                (smallRetreat(inward,down) || alignedRetreat(px,py,inward,down,elapsed));
        boolean leftMove=greenLeft && side==0 && !held && !rolling && quick && compactHold &&
                ready(time) && (physical || (!columnSample && closeStep(px,py) &&
                        (upright || LiftCue.compactLane(width,height,radius))));
        boolean outward=elapsed>0 && elapsed<=64 && py<fromY &&
                (side==0 ? px<fromX : px>fromX);
        long grant=promptedAt;
        boolean stopped=sameThumbStop(px,py,time);
        releaseProof=(thumbSample ? 1 : 0) | (grant>=0 ? 2 : 0) | (ready(time) ? 4 : 0);
        move(px,py,time,time,greenLeft);
        if (!live()) return false;
        // Keep only the existing prompt, never the old pose, pause or
        // corner. The real UP and Quickstep still decide the destination.
        if (grant>=0 && promptedAt<0) {
            releaseProof|=8;
            if (stopped && corner==side && !rolling && following && paused) {
                promptedAt=grant;
                releaseProof|=16;
            }
        }
        physicalHold=physicalQuiet && corner==0 && !compactHold && stillSince==time;
        held=held && corner==side && mix==1 && (stillSince==time || pin==Pin.RIM);
        if (held) { x=fromX; y=fromY; }
        portraitRelease=(flush && corner==side) || (held && pin==Pin.RIM);
        finishRelease(time,close && side==corner && (held || stationary(time)));
        leftReleaseGrip=leftMove && corner==0 && (rolling ? outward : elapsed>=stillMs()) &&
                landingMs==SHORT_MS &&
                currentReach()==1 && (physical || closeProjection(
                LiftDock.grip(x,anchorX,crop.width,width)-lastLeftX,
                LiftDock.grip(y,anchorY,crop.height,height)-lastLeftY,false));
        // The projected tile stays at its last MOVE for an UP-only roll.
        // Keep its outgoing speed instead of accelerating from rest again.
        if (!held && rolling && outward && (leftReleaseGrip || (side==1 && corner==1)) &&
                closeProjection(px-fromX,py-fromY,false))
            releaseSpeed=(float)Math.hypot(px-fromX,py-fromY)/elapsed;
        // The real UP still selects the target and clock. This is not a hold.
        if (!held && corner>=0 && side==corner && mix==1 && landingMs==LANDING_MS)
            portraitStart=start;
        return held;
    }

    // Called only for a covered short trip on clover. Require the actual
    // projected tile to be flush, not just the finger inside the drop zone.
    // A stale UP or a grip moving back into the screen keeps the old clock.
    void paceEdge(int rotation,float hz,long now) {
        if (!released || landingMs!=SHORT_MS || recents || settled || corner<0 ||
                !(hz>=59 && hz<=61) || now<upAt || now-upAt>16 ||
                coverage!=1 || mix!=1) return;
        if (LiftCue.portraitLane(width,height,radius,rotation)) {
            if (!portraitRelease || !(pin==Pin.RIM ? rimGrip(x,y) : sameGrip(x,y))) return;
        } else {
            if (rotation!=1 || !LiftCue.compactLane(width,height,radius) ||
                    edgeSide!=corner || edgeGap!=0 ||
                    LiftDock.grip(edgeTop,anchorY,crop.height,height)!=0 ||
                    LiftDock.grip(y,anchorY,crop.height,height)!=0) return;
            float distance=corner==0 ? x : width-x;
            if (!sameGrip(x,y) && !(constrained && distance<=edgeDistance && y<=edgeTop)) return;
        }
        edgeFrame=upAt;
        landingMs=EDGE_MS;
    }

    private boolean stationary(long time) {
        return stillSince>=0 && time-stillSince>=STILL_MS;
    }

    void release(long time,boolean close) {
        finishRelease(time,close && stationary(time));
    }

    private void finishRelease(long time,boolean shorten) {
        if (!live() || released) return;
        upAt=time;
        released=true;
        releaseBlocks=(paused ? 0 : 1) | (anchored ? 0 : 2) | (corner>=0 ? 0 : 4) |
                (corner<0 || dwelt(time) ? 0 : 8);
        if (!ready(time) || !anchored) corner=-1;
        else if (quick && following && mix==1 && currentReach()>=.999f && time-begun<=365)
            landingMs=SHORT_MS;
        else if (shorten) landingMs=SHORT_MS;
    }

    // Target selection belongs entirely to the system. Revoking RECENTS
    // cancels this drop, even if a later callback refers to the same task.
    void destination(boolean overview) {
        if (!released || !live()) return;
        recents=overview;
        if (!overview) {
            columnTurn=false;
            corner=-1;
            pageCredit=0;
            landingMs=LANDING_MS;
        }
    }

    // Only shorten a known Quickstep settle. Never lengthen a fast release,
    // touch the system animation scale, or bypass the page-finished callback.
    private boolean alignable(int task,long duration,long now,float animatorScale) {
        return canBridge(task) && !settled && !timed && now>=upAt && now-upAt<=80 &&
                duration>LANDING_MS && duration<=350 && animatorScale==1f;
    }

    int alignPage(int task,int duration,long now,float animatorScale,boolean immediate) {
        if (immediate || paged || !alignable(task,duration,now,animatorScale)) return duration;
        paged=true;
        if ((rapidReach(task) || fastLeft()) && now-upAt<=16) {
            // A 96 ms cruise needs room to submit its tail. Discount
            // only the minimum ramp (6 ms), then taper to zero as the
            // two ramps grow. A wider trip must not ALSO finish the
            // launcher earlier just because the tile has a longer ramp.
            int budget=Math.max(0,12-(landingMs-cruiseMs()));
            pageCredit=(int)Math.min(now-upAt,budget);
        }
        return pageDuration();
    }

    long alignSettle(int task,long duration,long now,float animatorScale) {
        if (!alignable(task,duration,now,animatorScale)) return duration;
        timed=true;
        // The ordinary 118 ms seam used to miss the first host update.
        // Join only before motion, within the existing opening deadline.
        seamFrames=columnSeam() && paged && reachFrame==upAt && now-upAt<=24;
        return pageDuration();
    }

    // A returning pager can hit the opposite limit AFTER the finger has
    // left and after the ordinary stretch has already finished. Only the
    // synchronous absorb event of our shortened snap is eligible.
    int absorbedEdge(int task,long now,boolean leftActive,boolean rightActive) {
        if (!canBridge(task) || !timed || !paged || settled || now<upAt ||
                now-upAt>landingMs || leftActive==rightActive) return -1;
        int edge=leftActive ? 0 : 1;
        return edge==corner ? edge : -1;
    }

    // During a moving snap the grid limits can change. Quickstep clamps
    // the View, aborts the scroller at its old target and absorbs velocity
    // into the same stretch we already released. Only consume that second
    // impulse, inside the original landing, never an in-range page turn.
    int clampedRecoil(int task,long now,int edge,int target,int actual,int min,int max) {
        if (!canBridge(task) || !timed || !paged || !recoiling || settled ||
                now<upAt || now-upAt>landingMs || min>max || edge!=1-corner) return -1;
        if (edge==0 && actual==min && target<min) return 0;
        if (edge==1 && actual==max && target>max) return 1;
        return -1;
    }

    // The pager can snap to its *current* X while a previously released
    // stretch still moves the grid behind the live tile. Attenuate only
    // that stretch in the second half of the landing. A negative result
    // hands all subsequent draws back to Quickstep.
    float recoilWeight(int task,long now,float shift,float distance,int span) {
        if (!canBridge(task) || !timed || !paged || !recoiling || settled ||
                now<upAt || now-upAt>2*landingMs || span!=width ||
                !(distance>0 && distance<=1) || !Float.isFinite(shift) ||
                (corner==0 ? shift>=0 : shift<=0) ||
                Math.abs(Math.abs(shift)-distance*span)>.5f) return -1;
        float t=Math.max(0,Math.min(1,(now-upAt)*2f/landingMs-1));
        return 1-t*t*(3-2*t);
    }

    // Leave the constant-speed segment alone. At the start of the final
    // ramp only 10% of vertical travel remains. A frame that skipped the
    // ramp may qualify at rest, but cannot replace a real settle receipt.
    boolean canOverlap(int task,long now) {
        return paced() && canBridge(task) && timed && paged && !settled &&
                edgeFrame-upAt>=EDGE_MS-16 &&
                now>=edgeFrame && now-edgeFrame<=24 && now-upAt<=EDGE_MS+16;
    }

    // At 60 Hz leave headroom for Quickstep to submit the last moving
    // frame. With no accepted cost sample, or a busy frame, only overlap
    // after a real end pose. Elapsed wall time alone is not an end pose.
    boolean canStartCover(int task,long now,long costMs) {
        if (!canOverlap(task,now)) return false;
        if (edgeFrame-upAt>=EDGE_MS) return true;
        return costMs>=0 && costMs<=8 && now-edgeFrame<=12-costMs;
    }

    // A projected end pose isn't necessarily committed by RenderThread.
    // Keep expensive setup out of the last wide launcher traversal.
    boolean waitForFrame(long costMs) {
        return paced() && recents && corner>=0 && timed && paged && !settled &&
                LiftCue.compactLane(width,height,radius) && edgeFrame-upAt>=EDGE_MS &&
                (costMs<0 || costMs>8);
    }

    boolean settle(int task,boolean recents,long now) {
        if (settled) return false;
        if (!recents || !live() || task!=id || !released || corner<0 ||
                now<upAt || now-upAt>1300) { clear(); return false; }
        settled=true;
        this.recents=true;
        return true;
    }

    int take(int task,boolean ready,long now) {
        if (!settled || !live() || taken) return -1;
        if (task!=id || now<upAt || now-upAt>1500) { clear(); return -1; }
        if (!ready) return -1;
        // Quickstep may submit one more live transform during switchToScreenshot.
        // Keep only the projection alive until the matching cover detaches.
        taken=true;
        return corner;
    }

    boolean handingOff() { return taken; }
    // Only share a pending traversal for a fully hidden, unchanged grid.
    // The pre-draw listener must still rescan its children.
    boolean shareGridDraw(int task,int rotation,float previous,float next,
                          boolean hidden,boolean pending) {
        if (!hidden || !pending || previous!=0 || next!=0 || !canBridge(task) ||
                !quick || columnTurn || settled || taken) return false;
        // On a wide short trip the duration may already have been tuned.
        // Require the selected lane's actual clock and unrejected MOVE.
        if (rotation==1 && LiftCue.compactLane(width,height,radius))
            return corner==0 ? leftClock() && leftGripReady() :
                    rightReach() && reachClock() && projectedReach;
        return (landingMs==SHORT_MS || heldPortraitClock()) &&
                LiftCue.portraitLane(width,height,radius,rotation);
    }

    boolean canBridge(int task) {
        return live() && task==id && released && recents && corner>=0;
    }
}
