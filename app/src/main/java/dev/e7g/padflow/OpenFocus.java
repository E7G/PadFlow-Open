package dev.e7g.padflow;

/** One cold OPEN may finish before the organizer transfers focus. Shell thread
 * only. Keys identify individual listener lifetimes, never task numbers or
 * references to windows. No timer, no rearming on an ordinary focus change. */
final class OpenFocus {
    private Object front,back,third,fourth;
    private long start,appeared;
    private boolean gained,blurred;

    void cancel() { front=back=third=fourth=null; }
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
