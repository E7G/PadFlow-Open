package dev.e7g.padflow;

/** No titles, message data, intents or device identifiers retained. */
final class EntryPolicy {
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
}
