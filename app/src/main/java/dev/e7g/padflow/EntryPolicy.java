package dev.e7g.padflow;

/** No titles, message data, intents or device identifiers retained. */
final class EntryPolicy {
    // Time is measured from explicit release/threshold confirmation. A
    // canceled, superseded or stale handoff cannot become a delayed launch.
    static final class Dispatch {
        private final long issued;
        private boolean done;
        Dispatch(long now) { issued=now; }
        synchronized void cancel() { done=true; }
        synchronized boolean take(long now) {
            if (done) return false;
            done=true;
            return issued>=0 && now>=issued && now-issued<=80;
        }
    }
    // Distances are physical pixels after slop. Keep the short fling threshold
    // separate from the slow pull, and never promote a reversal to a fling.
    static int pullDirection(float dx,float dy,int slop) {
        if (!Float.isFinite(dx+dy) || slop<=0) return -1;
        if (Math.max(Math.abs(dx),Math.abs(dy))<=slop) return 0;
        return dy>Math.abs(dx) ? 1 : -1;
    }

    static float pullLimit(boolean landscape,float d) { return (landscape ? 50 : 60)*d; }

    static boolean pullLaunch(float travel,float velocity,float d,boolean landscape) {
        if (!(d>0 && Float.isFinite(travel+velocity+d))) return false;
        return travel>pullLimit(landscape,d) || (travel>15*d && velocity>1000);
    }

    static float pullOffset(float travel,float limit) {
        if (!(limit>0 && Float.isFinite(travel+limit))) return 0;
        float r=1-Math.max(0,Math.min(1,travel/limit));
        return limit*(1-r*r*r)/3;
    }

    // Keep the top anchored and avoid distorting very short rows.
    static float rowScale(float travel,float limit,int height) {
        return height<=0 ? 1 : 1+Math.min(.12f,pullOffset(travel,limit)/height);
    }

    // The screen span (not the trigger threshold) controls row resistance.
    // Both edges move; the lower edge travels twice as far as the top.
    static float bannerShift(float travel,float limit,int width,int height) {
        if (!(limit>0 && Float.isFinite(limit+travel)) || width<=0 || height<=0) return 0;
        return .5f*pullOffset(Math.min(travel,limit),height);
    }

    static float bannerProgress(float travel,float limit) {
        return limit>0 && Float.isFinite(travel+limit) ? Math.max(0,Math.min(1,travel/limit)) : 0;
    }

    static float bannerIcon(float opacity) {
        return opacity>=.2f ? Math.min(1,opacity) : 0;
    }

    // Keep a fast fling continuous even when it is released before full coverage.
    static float coverAlpha(float start,float fraction) {
        float f=bannerProgress(fraction,1);
        if (f<.4f) return 1-(1-start)*pullReturn(f/.4f);
        float u=(f-.4f)/.6f;
        return Math.max(0,1-u*u*(3-2*u));
    }

    // Remaining displacement, continuous at release, zero velocity at rest.
    static float pullReturn(float elapsed) {
        if (!Float.isFinite(elapsed)) return 0;
        float left=1-Math.max(0,Math.min(1,elapsed));
        return left*left*left;
    }

    // Once a vertical scroll has won the stream it must never turn into a launch.
    static int sideDirection(float inward,float vertical,int slop) {
        if (!Float.isFinite(inward+vertical) || slop<=0 || inward < -slop) return -1;
        float dy=Math.abs(vertical);
        if (dy>slop && inward<=dy*1.4f) return -1;
        return inward>slop && inward>dy*1.4f ? 1 : 0;
    }
    static boolean notification(boolean sameUser,int uid,int creator,boolean activity,
                                boolean fullscreen,boolean summary,boolean unlocked) {
        return sameUser && uid>=0 && uid==creator && activity &&
                !fullscreen && !summary && unlocked;
    }

    static boolean openEdge(float dx,float dy,float density,int slop,long elapsed) {
        if (!(density>0 && slop>0 && elapsed>=0 && elapsed<=1200 &&
                Float.isFinite(dx) && Float.isFinite(dy))) return false;
        if (dx*dx+dy*dy<=slop*slop) return elapsed<500;
        return -dx>=Math.max(slop,18*density) && -dx>1.25f*Math.abs(dy);
    }

    static int edgeY(int height,int length) {
        return Math.max(0,Math.min(height-length,Math.round(.36f*height-length*.5f)));
    }

    static boolean drop(float travel,int threshold,float x,float y) {
        return threshold>0 && travel>=threshold && x>=0 && y>=0 && Float.isFinite(travel+x+y);
    }

    static int position(float pointer,int length,int low,int high) {
        return Math.max(low,Math.min(high-length,Math.round(pointer-length*.5f)));
    }

    static int span(int requested,int low,int high) {
        return Math.max(0,Math.min(requested,high-low));
    }
}
