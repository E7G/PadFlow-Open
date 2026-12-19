package dev.e7g.padflow;

/** Same monotonic clock in the icon preview and the launcher's window animator.
 * No application identity, views or callbacks travel with the geometry. */
final class SideTap {
    static final int MS=280, FRAME_LIMIT=72;
    // One queue slot per recycled row. A cache hit invalidates the pending
    // miss, but its existing slot can still serve a newer miss before take().
    static final class Load<T> {
        private T next;
        private boolean queued;
        synchronized boolean bind(T miss) {
            next=miss;
            if (queued || miss==null) return false;
            queued=true;
            return true;
        }
        synchronized T take() {
            T result=next;
            next=null;
            queued=false;
            return result;
        }
    }
    // ListView confirms clicks after its pressed state. A frame or timer alone
    // must never be enough to turn a canceled or scrolling gesture into a launch.
    static final class Gate {
        private boolean clicked,rendered,done;
        boolean confirmed() { return clicked; }
        boolean click() { clicked=true; return take(); }
        boolean frame() { rendered=true; return take(); }
        void cancel() { done=true; }
        private boolean take() {
            if (done || !clicked || !rendered) return false;
            done=true;
            return true;
        }
    }
    static final String ICON="dev.e7g.padflow.side.icon", START="dev.e7g.padflow.side.start";
    final float x,y,scale;
    final long start;
    private final float speed;

    static SideTap from(int cx,int cy,int size,int width,int height,int sw,int sh,
                        long start,long now,float speed) {
        if (size<=0 || width<=size || height<=size || width>sw || height>sh ||
                cx<size/2f || cy<size/2f || cx>sw-size/2f || cy>sh-size/2f ||
                start<0 || now<start || now-start>SideArrival.WAIT_MS ||
                !(speed>0 && Float.isFinite(speed))) return null;
        float scale=(float)size/Math.min(width,height);
        float x=cx-width*scale*.5f,y=cy-height*scale*.5f;
        if (x<0 || y<0 || x+width*scale>sw || y+height*scale>sh) return null;
        return new SideTap(x,y,scale,start,speed);
    }

    private SideTap(float x,float y,float scale,long start,float speed) {
        this.x=x; this.y=y; this.scale=scale; this.start=start; this.speed=speed;
    }

    float progress(long now) {
        if (now<=start) return 0;
        float tail=Math.max(0,1-(now-start)/(MS*speed));
        return 1-tail*tail*tail;
    }

    // Keep the original parallel opacity animator running to its own end.
    long remaining(long now) {
        return Math.max(100,MS-Math.round(Math.max(0,now-start)/speed));
    }
}
