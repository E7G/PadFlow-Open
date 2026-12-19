package dev.e7g.padflow;

/** One cold OPEN may finish before the organizer transfers focus. Shell thread
 * only. Keys identify individual listener lifetimes, never task numbers or
 * references to windows. No timer, no rearming on an ordinary focus change. */
final class OpenFocus {
    private Object front,back;
    private long start,appeared;
    private boolean gained,blurred;

    void cancel() { front=back=null; }
    boolean waiting() { return front!=null; }
    boolean isFront(Object key) { return front!=null && front==key; }

    void await(Object target,Object peer,long birth,long now,boolean focused,boolean peerFocused) {
        cancel();
        if (target==null || peer==null || target==peer || now<birth || now-birth>=1200 ||
                (focused && !peerFocused)) return;
        front=target; back=peer;
        appeared=birth; start=now;
        gained=focused; blurred=!peerFocused;
    }

    boolean take(Object target,Object peer,long now,boolean focused,boolean peerFocused) {
        if (!isFront(target) || back!=peer || now<start || now-start>500 || now-appeared>1200 ||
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
