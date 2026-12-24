package dev.e7g.padflow;

/** Visual state only. SwipeLift owns hit testing, pause, dwell and the drop. */
final class LiftCue {
    static final int NONE=0, NEAR=1, HOLD=2, READY=3;
    private long start,release;
    private int in,out;
    private float from;
    private static final int CONFIRMED_MS=64;
    private long confirmed=-1;
    private float confirmedFrom;
    private int creditMs;
    int credit() { return creditMs; }
    private boolean leaving,normalSpeed;
    float alpha,left,right;
    int phase,side;
    // Cumulative cue statistics can include a previous corner. Never
    // inherit its green frame for a new selection or renewed pause.
    private boolean paintedReady,paintedHold;
    // The pause can mature on UP, one traversal too late for paintedReady.
    // Record the first opaque landing draw separately. It can never arm
    // the drop, accelerate the live projection or stand in for a commit.
    private long landingDraw=-1;
    void painted(long now) {
        painted();
        if (landingDraw<0 && landing() && normalSpeed && side==1 && alpha==1)
            landingDraw=now;
    }
    long landingDraw() { return landing() ? landingDraw : -1; }

    void painted() {
        paintedReady=phase==READY && !leaving && alpha>0;
        paintedHold=phase==HOLD && !leaving && normalSpeed && alpha==1;
    }
    boolean heldFor(int corner) {
        return paintedHold && !leaving && phase==HOLD && side==corner;
    }
    boolean readyFor(int corner) {
        return paintedReady && !leaving && phase==READY && side==corner;
    }

    float guide;
    int l,t,r,b;
    boolean rim;

    // Measured clover landscape: the live card can cover the centre
    // below y=70. Keep a gap for the 56 dp centre status-bar caption.
    static final int LABEL_OFFSET=181, LABEL_HALF=100, LABEL_Y=34, LABEL_HEIGHT=24;
    // Keep the inside edge fixed clear of the status caption. At full
    // width the longest instruction still clears the outer tile rim.
    static final int ACTION_HALF=146;

    float labelHalf(float split) {
        return LABEL_HALF+(ACTION_HALF-LABEL_HALF)*(1-split);
    }

    float labelCenter(float center,float half) {
        float shift=LABEL_OFFSET+half-LABEL_HALF;
        return side==0 ? center-shift : center+shift;
    }

    static boolean compactLane(int width,int height,int radius) {
        return width==1920 && height==1200 && radius==189;
    }

    static boolean portraitLane(int width,int height,int radius,int rotation) {
        return rotation==0 && width==1200 && height==1920 && radius==189;
    }

    // Upright clover: place both cues below the status caption, not
    // across it. Fold the selected one back to centre before the top
    // of the compact task can reach the row. Only the finger drives this.
    static final int UPRIGHT_HALF=128, UPRIGHT_OFFSET=142;
    static float uprightSpace(float y,int radius) {
        if (!(radius>0 && y>2.5f*radius)) return 0;
        float u=Math.min(1,(y-2.5f*radius)/radius);
        return u*u*(3-2*u);
    }

    static float uprightAlternative(float space) {
        // Fade the other label before the selected label crosses it.
        return Math.max(0,Math.min(1,5*space-4));
    }

    // A narrow portrait tile can be just as close as the landscape one.
    // The split text layout is independent of this release decision.
    boolean shortTrip(SwipeLift lift,int rotation) {
        if (phase!=READY || !rim) return false;
        boolean portrait=portraitLane(lift.width,lift.height,lift.radius,rotation);
        return (portrait || compactLane(lift.width,lift.height,lift.radius)) &&
                lift.nearDock(side,l,t,r,b);
    }

    // The first drawable frame may already be inside a corner. Give
    // direction even then, without falsely advertising a successful drop.
    String action() {
        if (landing()) return side==0 ? "选择分屏应用" : "打开小窗";
        if (phase==READY) return side==0 ? "松手分屏" : "松手开小窗";
        if (phase==HOLD && firstHold==side)
            return side==0 ? "向左分屏 · 稍停" : "向右小窗 · 稍停";
        if (phase==HOLD) return side==0 ? "分屏·稍作停留" : "小窗·稍作停留";
        if (phase==NONE) return "左滑分屏 · 右滑小窗";
        return side==0 ? "向左分屏" : "向右小窗";
    }

    float splitWeight() {
        if (leaving || phase>=HOLD) return 0;
        return phase==NONE ? 1 : 1-Math.max(left,right);
    }

    // A cold launcher may draw its first frame already near a corner.
    // Keep the alternative visible briefly, without changing the selected
    // action, rim, hit test or any permission to release.
    private long directions=-1;
    private int firstHold=-1;
    float alternative(float split,long now,float opacity) {
        if (!normalSpeed || leaving || directions==-2) return split;
        // Only when the first readable pair already has a selection:
        // keep its original fade on green, never restart it on retreat.
        if (phase==READY && firstHold<0) { directions=-2; return split; }
        if (directions<0 && opacity*alpha>=.8f) {
            directions=now;
            if (phase==HOLD) firstHold=side;
        }
        if (directions<0 || now<directions) return split;
        long age=now-directions;
        if (age>=112) { directions=-2; return split; }
        return Math.max(split,1-TargetPose.fraction(age-64,48));
    }

    boolean guide(float amount) {
        if (leaving || guide==amount) return false;
        if (amount!=1) confirmed=-1;
        guide=amount;
        return true;
    }

    // The live tile is above the launcher. The original quarter disk can
    // be completely behind it. Outline only a compact tile in this corner,
    // just outside its projected crop. Never change the actual hit region.
    boolean tile(int width,int radius,float x,float y,float right,float bottom) {
        if (leaving || phase<HOLD) return false;
        float near=side==0 ? x : width-right;
        if (!Float.isFinite(x+y+right+bottom) || near< -1 || near>radius+1 ||
                y< -1 || y>radius+1 || right<=x || bottom<=y ||
                right-x>2*radius || bottom-y>2*radius) {
            boolean clear=rim;
            rim=false;
            return clear;
        }
        int x0=Math.round(x),y0=Math.round(y),x1=Math.round(right),y1=Math.round(bottom);
        if (rim && l==x0 && t==y0 && r==x1 && b==y1) return false;
        l=x0; t=y0; r=x1; b=y1;
        rim=true;
        return true;
    }

    void begin(long now,float speed) {
        begin(now,speed,0);
    }

    // At normal speed count part of a verified quiet interval towards
    // entry. Quiet time alone leaves at least 120 ms of the fade.
    void begin(long now,float speed,long wait) {
        long credit=speed==1 && wait>0 && wait<=SwipeLift.Preview.FIRST+SwipeLift.Preview.MAX_WAIT
                ? Math.min(wait,80L) : 0;
        start=now-credit;
        creditMs=0;
        confirmed=-1;
        leaving=paintedReady=paintedHold=false;
        landingDraw=-1;
        normalSpeed=speed==1;
        directions=-1;
        firstHold=-1;
        float scale=Float.isFinite(speed) ? Math.max(0,Math.min(speed,10)) : 0;
        in=Math.round(200*scale);
        out=Math.round(150*scale);
        alpha=TargetPose.fraction(credit,in);
        left=right=guide=0;
        rim=false;
        phase=NONE;
        side=-1;
    }

    // A fast diagonal can traverse the entire guide lane before the time
    // fade catches up. Use actual upward travel as a floor, never a timer
    // for readiness. An ordinary straight hold still uses the time fade.
    boolean follow(float y,int height,float mix) {
        if (!normalSpeed || leaving || alpha>=1 || !(guide>0) || !(mix>0 && mix<=1) ||
                height<=0 || !(y>=0 && y<height*SwipeLift.GUIDE_LIMIT)) return false;
        // Complete the travel ramp before the two-radius approach zone.
        // Even at full-speed the crop's actual pickup still caps the fade.
        float t=Math.min(1,(SwipeLift.GUIDE_LIMIT-y/height)/(SwipeLift.GUIDE_LIMIT-.56f));
        // The portrait shortcut can already be selected below the end
        // of the old fade ramp. Show the hold instruction immediately,
        // without changing the detector or promoting it to ready.
        float reveal=phase>=HOLD ? mix : Math.min(mix,t*t*(3-2*t));
        if (reveal<=alpha) return false;
        alpha=reveal;
        return true;
    }

    // Match the same falloff as the visible crop. Do not advertise a
    // destination when the user is just scrolling horizontally.
    boolean update(float x,float y,int width,int radius,float mix,int corner,boolean ready) {
        if (leaving) return false;
        float a=0,b=0;
        if (mix>0 && Float.isFinite(x+y+mix) && x>=0 && x<width && y>=0) {
            a=DockCrop.approach(x,y,radius)*Math.min(mix,1);
            b=DockCrop.approach(width-x,y,radius)*Math.min(mix,1);
        }
        if (corner==0) a=1;
        if (corner==1) b=1;
        int next=corner>=0 ? (ready?READY:HOLD) : Math.max(a,b)>0 ? NEAR : NONE;
        if (next==phase && a==left && b==right) return false;
        if (next<HOLD || corner!=side) {
            rim=false;
            if (firstHold>=0) { firstHold=-1; directions=-2; }
        }
        if (next!=NONE) confirmed=-1;
        if (next!=READY || corner!=side) paintedReady=false;
        if (next!=HOLD || corner!=side) paintedHold=false;
        phase=next;
        left=a; right=b;
        side=phase==NONE?-1:corner>=0?corner:a>b?0:1;
        return true;
    }

    // Start from the current opacity, not 1, even on a very short swipe.
    // A valid release stays readable during the landing. Quickstep
    // can revoke that hold but cannot restart the fade or promote a miss.
    void end(long now,boolean landed) { end(now,landed,SwipeLift.LANDING_MS); }

    void end(long now,boolean landed,int landingMs) {
        confirmed=-1;
        guide=0;
        rim=false;
        if (leaving) {
            if (!landed) { release=Math.min(now,release); phase=NONE; }
            return;
        }
        leaving=true;
        from=alpha;
        if (!landed || phase!=READY) phase=NONE;
        release=now+(phase==READY && out!=0 ? landingMs : 0);
    }

    // Only the verified quiet callback can shorten the remaining fade.
    // Capture the last drawn opacity, not the age of an earlier MOVE.
    void confirmGuide(long now) { confirmGuide(now,now,true); }

    boolean standard() { return normalSpeed; }

    // After the launcher's quiet check, use the completed portion of
    // the straight stroke as a floor, just as follow() uses crop travel.
    void straightContrast(float travel) {
        if (normalSpeed && !leaving && phase==NONE && guide==1 &&
                travel>alpha && travel<=1) alpha=travel;
    }

    void confirmGuide(long now,long due,boolean drawn) {
        if (!normalSpeed || leaving || phase!=NONE || guide!=1 || alpha>=1 ||
                confirmed>=0 || now<start || now-start>=in-CONFIRMED_MS) return;
        // Only before the first draw can the late host consume part of
        // the verified hold. Never jump forward on an already visible cue.
        creditMs=!drawn && due>=0 && due<=now && now-due<=SwipeLift.Preview.MAX_WAIT
                ? (int)Math.min(now-due,SwipeLift.Preview.INTERVAL) : 0;
        confirmed=now-creditMs;
        confirmedFrom=alpha;
        if (creditMs>0) frame(now);
    }

    boolean frame(long now) {
        if (!leaving) {
            alpha=Math.max(alpha,TargetPose.fraction(now-start,in));
            if (confirmed>=0 && now>confirmed && alpha<1) {
                float t=Math.min(1,(now-confirmed)/(float)CONFIRMED_MS);
                float floor=confirmedFrom+(1-confirmedFrom)*(t*t*(3-2*t));
                alpha=Math.max(alpha,floor);
            }
            return alpha<1;
        }
        alpha=from*(1-TargetPose.fraction(now-release,out));
        return alpha>0;
    }

    boolean done() { return leaving && alpha==0; }
    boolean landing() { return leaving && phase==READY; }
    long delay(long now) { return leaving?Math.max(0,release-now):0; }
}
