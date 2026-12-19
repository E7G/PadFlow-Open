package dev.e7g.padflow;

/** Display 0 only. Visibility changes precede the animation; cancellation
 * often immediately precedes a reversal. Reconcile once after that turn. */
final class ImeTrack implements Runnable {
    private static final int NONE=Integer.MAX_VALUE;
    private final EdgeSlots slots;
    private int shown,hidden,settled=NONE;
    private boolean showing,active,clear;
    ImeTrack(EdgeSlots slots) { this.slots=slots; }

    void start(int hiddenTop,int shownTop,boolean show,boolean floating) {
        if (floating || shownTop<=0 || hiddenTop<=shownTop) { reset(); return; }
        active=true;
        clear=false;
        showing=show;
        hidden=hiddenTop;
        shown=shownTop;
    }

    void position(int y) {
        if (active) slots.keyboard(y>=hidden ? NONE : Math.max(y,shown));
    }

    boolean end(boolean cancelled) {
        if (!active) return false;
        active=false;
        if (cancelled) return true;
        settled=showing ? shown : NONE;
        slots.keyboard(settled);
        return false;
    }

    void hidden() {
        // Some providers announce visibility again after hide has begun.
        if (!active || showing) clear=true;
    }

    @Override public void run() {
        if (clear) reset();
        else if (!active) slots.keyboard(settled);
    }

    void reset() {
        active=clear=false;
        settled=NONE;
        slots.keyboard(NONE);
    }
}
