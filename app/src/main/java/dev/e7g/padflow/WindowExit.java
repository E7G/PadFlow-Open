package dev.e7g.padflow;

/** Only a standalone freeform root may use the ordinary caption path.
 * Never turn a failed minimize into a removal, or retry a submitted transition. */
enum WindowExit {
    CANCEL, DESKTOP, SEND_BACK, CLOSE;

    static WindowExit route(Motion.Action action,boolean same,boolean focused,boolean visible,
                            boolean desktop,boolean child,boolean pinned) {
        if (!same || !focused || !visible ||
                (action!=Motion.Action.MINIMIZE && action!=Motion.Action.CLOSE)) return CANCEL;
        if (desktop || pinned) return DESKTOP;
        if (child) return CANCEL;
        return action==Motion.Action.MINIMIZE ? SEND_BACK : CLOSE;
    }
}
