package dev.e7g.padflow;

/** One cold OPEN may finish before the organizer transfers focus. Shell thread
 * only. Keys identify individual listener lifetimes, never task numbers or
 * references to windows. No timer, no rearming on an ordinary focus change. */
final class OpenFocus {
    // Request focus, not another launch, only for two ordinary roots.
    // This policy grants neither focus nor a license to operate on a new task.
    static boolean directPair(int count,int backId,int frontId,int user,int frontUser,
                              int rotation,int frontRotation,int displayRotation,
                              boolean managedBack,boolean managedFront) {
        return count==2 && backId>=0 && frontId>=0 && backId!=frontId &&
                user>=0 && user==frontUser && rotation>=0 && rotation<=3 &&
                rotation==frontRotation && rotation==displayRotation &&
                !managedBack && !managedFront;
    }

    // A DOWN retires placement, but OPEN may still write the old origin.
    // Hold only the last submitted transform, never a future drag target.
    static final class Grab {
        private final Object incoming;
        final SideLanding.Plan plan;
        private final long start;
        private boolean deferred,used;
        float x,y,sx,sy;

        Grab(Object token,SideLanding.Plan plan,long now,float x,float y) {
            incoming=token;
            this.plan=plan;
            start=now;
            submitted(x,y,1,1);
        }

        void submitted(float left,float top,float scaleX,float scaleY) {
            x=left; y=top; sx=scaleX; sy=scaleY;
        }

        // Called only at slop crossing. No focus, timer or retry state.
        boolean canTranslate(long now,float left,float top) {
            return fresh(now) && sx==1 && sy==1 && Float.isFinite(left) &&
                    Float.isFinite(top) && (x!=left || y!=top);
        }

        boolean matches(Object token) { return incoming!=null && incoming.equals(token); }

        // Only the OPEN which raced the original DOWN can consume the
        // one focus request. No timer or retry if its identity is stale.
        boolean deferFront(long now) {
            if (incoming==null || used || !fresh(now) || now-start>240) return false;
            used=true;
            deferred=true;
            return true;
        }

        boolean takeFront(long now) {
            if (!deferred) return false;
            deferred=false;
            return fresh(now) && now-start<=320;
        }

        boolean accepts(Object token,int user,int rotation,int x,int y,int w,int h) {
            return matches(token) && plan.user()==user && plan.rotation()==rotation &&
                    plan.target(x,y,w,h);
        }

        boolean fresh(long now) { return now>=start && now-start<540; }
    }

    // One opportunity to bridge a missed pulse during the initial lift.
    // No delayed work: only a real MOVE can spend the opportunity.
    static final class Start {
        private long start,last;
        private float x,y;
        private boolean armed;
        void begin(long now,float px,float py) {
            start=last=now;
            x=px; y=py;
            armed=Float.isFinite(x) && Float.isFinite(y);
        }
        void clear() { armed=false; }
        boolean active() { return armed; }
        private boolean current(long now,float px,float py) {
            if (!armed) return false;
            if (now<last || now-start>=100_000_000L ||
                    !Float.isFinite(px) || !Float.isFinite(py)) clear();
            return armed;
        }
        // Coordinates before the visual scale correction: a frame changing
        // only width, height or corner radius has not moved the title pivot.
        void sent(long now,float px,float py) {
            if (!current(now,px,py) || (px==x && py==y)) return;
            x=px; y=py; last=now;
        }
        boolean take(long now,boolean scheduled,boolean latched,float px,float py) {
            if (!current(now,px,py) || !scheduled || latched || now-last<18_000_000L) return false;
            // One real, visible correction, after a missed 60 Hz interval.
            float dx=px-x,dy=py-y;
            if (dx*dx+dy*dy<1) return false;
            clear();
            return true;
        }
    }

    private Object front,back,third,fourth;
    private long start,appeared;
    private boolean gained,blurred;

    private SideLanding.Plan preview;

    void cancel() {
        front=back=third=fourth=null;
        preview=null;
    }

    // A preview which has already displaced its peer must not become a
    // second generic placement request if focus arrives after a new grab.
    boolean awaitPreview(Object target,Object peer,long birth,long now,boolean focused,
                         boolean peerFocused,SideLanding.Plan plan) {
        if (plan==null || plan.key()!=peer) return false;
        await(target,peer,birth,now,focused,peerFocused);
        if (!waiting()) return false;
        preview=plan;
        return true;
    }

    SideLanding.Plan preview() { return preview; }

    void retire(SideLanding.Plan plan) {
        if (plan!=null && preview==plan) cancel();
    }
    boolean waiting() { return front!=null; }
    boolean isFront(Object key) { return front!=null && front==key; }

    void await(Object target,Object peer,long birth,long now,boolean focused,boolean peerFocused) {
        await(target,peer,null,null,birth,now,focused,peerFocused);
    }

    void await(Object target,Object peer,Object older,Object oldest,long birth,long now,
               boolean focused,boolean peerFocused) {
        cancel();
        if (target==null || peer==null || target==peer || now<birth || now-birth>=1200 ||
                (focused && !peerFocused)) return;
        if (older!=null && (older==target || older==peer) ||
                oldest!=null && (older==null || oldest==older || oldest==target || oldest==peer)) return;
        front=target; back=peer; third=older; fourth=oldest;
        appeared=birth; start=now;
        gained=focused; blurred=!peerFocused;
    }

    boolean take(Object target,Object peer,long now,boolean focused,boolean peerFocused) {
        return take(target,peer,null,null,now,focused,peerFocused);
    }

    boolean take(Object target,Object peer,Object older,Object oldest,long now,
                 boolean focused,boolean peerFocused) {
        if (!isFront(target) || back!=peer || third!=older || fourth!=oldest ||
                now<start || now-start>500 || now-appeared>1200 ||
                (gained && !focused) || (blurred && peerFocused)) {
            cancel();
            return false;
        }
        gained=focused;
        blurred=!peerFocused;
        if (!gained || !blurred) return false;
        cancel();
        return true;
    }
}
