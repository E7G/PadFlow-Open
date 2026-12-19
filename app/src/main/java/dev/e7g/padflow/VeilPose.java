package dev.e7g.padflow;

/** Coordinates in the task buffer. No timer while holding a steady gesture. */
final class VeilPose {
    // A clover relayout can still show the old buffer at +487 ms.
    // Bound lost callbacks separately from TaskWindow's 750 ms layout guard.
    static final int DRAW_TIMEOUT_MS=650;
    private static final long DELAY=300_000_000L;
    private static final double SHOW=.20, HIDE=.30, FASTEST=.18;
    private static final float OCCLUDE=.70f;
    private boolean fullPull,occluded;
    private static final double DAMPING=.9, B=Math.sqrt(1-DAMPING*DAMPING);
    private long since,release;
    private boolean released;
    private float initial;
    private boolean leaving;
    private Object ticket;
    private boolean waiting,committed;
    private double hideResponse;
    float alpha,x,y,scaleX,scaleY;
    boolean moving;
    static final int TINT=1, ICON=2, OPACITY=4;
    private float lastWidth,lastHeight,lastX,lastY,lastSx,lastSy,lastAlpha;

    // Called immediately before writing the shared frame transaction.
    // Reattachment always restores every property: the badge uses the icon too.
    int writes(boolean attached,float w,float h) {
        int flags=0;
        if (!attached || lastWidth!=w || lastHeight!=h) {
            lastWidth=w;
            lastHeight=h;
            flags|=TINT;
        }
        if (!attached || lastX!=x || lastY!=y || lastSx!=scaleX || lastSy!=scaleY) {
            lastX=x; lastY=y; lastSx=scaleX; lastSy=scaleY;
            flags|=ICON;
        }
        if (!attached || lastAlpha!=alpha) {
            lastAlpha=alpha;
            flags|=OPACITY;
        }
        return flags;
    }

    void clear() {
        ticket=null;
        fullPull=occluded=false;
        waiting=released=committed=false;
        alpha=0;
        moving=leaving=false;
    }

    // Start the hide delay at the end of the drag, not after spring settling
    // and the WM/app round trip. A caption tap doesn't restart this clock.
    void released(long now) {
        release=now;
        released=true;
    }

    long wakeAt() { return leaving && !moving ? since : 0; }

    void acknowledged(long now,boolean animate) {
        if (!animate || alpha<=0) { clear(); return; }
        if (ticket!=null) {
            waiting=true;
            moving=false;
            return;
        }
        leaving=true;
        boolean full=released && alpha==1;
        since=full ? Math.max(now,release+DELAY) : now;
        // Never seek into a fade: that would jump the first visible frame.
        // Only repay delay after BOTH the matching commit and relayout.
        // Interrupted/unsupported transactions and timeouts are not commits.
        hideResponse=full && committed ? Math.max(FASTEST,HIDE-(since-release-DELAY)*1e-9) : HIDE;
        moving=now>=since;
        released=committed=false;
        initial=alpha;
    }

    // Both notifications run on the Shell looper, but can arrive in either
    // order. A retired transaction must not release the next resize's tint.
    void watch(Object next) {
        ticket=next;
        leaving=waiting=moving=committed=false;
    }

    boolean signal(Object current,long now,boolean animate,boolean didCommit) {
        if (ticket==null || current!=ticket) return false;
        ticket=null;
        committed=didCommit;
        if (!waiting) return false;
        waiting=false;
        acknowledged(now,animate);
        return true;
    }

    // An open menu does not mean the application has submitted a buffer.
    // Keep a pending fade and its original deadline, never a cancelled drag.
    void captionOpened() {
        if (!leaving && !waiting) clear();
    }

    // Zero-speed unit spring, truncated below one 8-bit alpha step.
    // Avoid doing trigonometry on every MOVE of an already opaque layer.
    private static float remaining(long elapsed,double response) {
        if (elapsed<=0) return 1;
        if (elapsed>=300_000_000L) return 0;
        double t=elapsed*(2*Math.PI*1e-9/response);
        double v=Math.exp(-DAMPING*t)*(Math.cos(B*t)+DAMPING/B*Math.sin(B*t));
        return v<1./255 ? 0 : (float)v;
    }

    static boolean hideGrips(boolean hidden,float iconAlpha) {
        return iconAlpha>=(hidden ? OCCLUDE-.02f : OCCLUDE);
    }

    boolean occluded() { return occluded; }

    // Only the bottom grip has this target. A title pull, resize or menu
    // fullscreen action must never inherit its decoration state.
    void fullTarget(boolean full,boolean animate,long now) {
        if (fullPull!=full) {
            float from=alpha;
            clear();
            if (!full && from==0) return;
            fullPull=full;
            initial=alpha=from;
            since=now;
            leaving=!full;
            hideResponse=SHOW;
        }
        if (!animate) {
            if (full) alpha=1;
            else clear();
        }
    }

    boolean pulling() { return fullPull; }

    // Do not cover uniform resizes, a simple tap, or a pure position change.
    // Once visible, stay up through a direction reversal and the WCT round trip.
    boolean step(float w,float h,float sx,float sy,int side,boolean drag,long now) {
        if (!(w>0 && h>0 && sx>0 && sy>0 && side>0 &&
                Float.isFinite(w*sx) && Float.isFinite(h*sy))) {
            clear();
            return false;
        }
        float distortion=1-Math.min(sx,sy)/Math.max(sx,sy);
        if (fullPull) {
            if (alpha<1) alpha=1-(1-initial)*remaining(now-since,SHOW);
            moving=alpha<1;
            occluded=hideGrips(occluded,alpha);
        } else if (!stepResize(distortion,drag,now)) return false;
        float pixels=Math.min(side,.40f*Math.min(w*sx,h*sy));
        scaleX=(pixels/side)/sx;
        scaleY=(pixels/side)/sy;
        x=(w-side*scaleX)*.5f;
        y=(h-side*scaleY)*.5f;
        return true;
    }

    private boolean stepResize(float distortion,boolean drag,long now) {
        if (drag && distortion>.03f && (alpha==0 || leaving)) {
            if (leaving) released=false;
            leaving=false;
            since=now;
            initial=alpha;
        } else if (alpha==0) return false;
        if (leaving) {
            moving=now>=since;
            alpha=initial*remaining(now-since,hideResponse);
            if (alpha==0) { clear(); return false; }
        } else if (alpha<1) {
            // Fast first movement must not reveal a badly stretched frame.
            float floor=Math.min(1,distortion/.12f);
            float next=floor==1 ? 1 : 1-(1-initial)*remaining(now-since,SHOW);
            alpha=Math.max(alpha,Math.max(floor,next));
            moving=alpha<1;
        } else moving=false;
        return true;
    }
}
