package dev.e7g.padflow;

/** Only a standalone freeform root may use the ordinary caption path.
 * Never turn a failed minimize into a removal, or retry a submitted transition. */
enum WindowExit {
    CANCEL, DESKTOP, SEND_BACK, CLOSE;

    static boolean phoneMaximize(int target,Object ours,Object changed,boolean raised,boolean focused) {
        return (target==0 || target==1) && ours!=null && ours==changed && raised && focused;
    }

    // Once the record has left pending, Shell already owns the animation.
    // A second request, replacement record or a late callback cancels cleanup.
    static boolean pendingPhoneClose(Object expected,Object known,java.util.List<?> pending,
                                     int knownCount,long age) {
        return expected!=null && expected==known && knownCount==1 && pending!=null &&
                pending.size()==1 && pending.get(0)==expected && age>=64 && age<=220;
    }

    static WindowExit route(Motion.Action action,boolean same,boolean focused,boolean visible,
                            boolean desktop,boolean child,boolean pinned) {
        if (!same || !focused || !visible ||
                (action!=Motion.Action.MINIMIZE && action!=Motion.Action.CLOSE)) return CANCEL;
        if (desktop || pinned) return DESKTOP;
        if (child) return CANCEL;
        return action==Motion.Action.MINIMIZE ? SEND_BACK : CLOSE;
    }
}
