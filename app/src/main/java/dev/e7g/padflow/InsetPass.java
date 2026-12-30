package dev.e7g.padflow;

/** One synchronous launcher release. Only a second full recomputation
 * on the same controller can supersede the first request. */
final class InsetPass {
    enum Action { PASS, HOLD, MERGE, FLUSH }
    private Object scope,pending;
    private Object deferred;

    // The original 24 ms admission + 24 ms timeout can put the fallback
    // at UP+48. A cold handoff with its first draw still pending may use
    // up to 8 ms of that timeout for admission, never both budgets in full.
    int defer(Object owner,int rotation,boolean confirmed,long age,boolean coldPending) {
        if (owner==null || active() || deferred!=null || (rotation!=0 && rotation!=1) || !confirmed ||
                age<0 || age>(rotation==0 && coldPending ? 32 : 24)) return 0;
        deferred=owner;
        return Math.min(24,48-(int)age);
    }

    boolean waiting() { return deferred!=null; }
    boolean waitingFor(Object owner) { return deferred!=null && deferred==owner; }
    Object drain() {
        Object owner=deferred;
        deferred=null;
        return owner;
    }

    boolean owns(Object call) { return call!=null && scope==call; }
    boolean active() { return scope!=null; }

    void begin(Object call) {
        if (scope==null) scope=call;
    }

    Action offer(Object controller,boolean eligible) {
        if (!active()) return Action.PASS;
        if (!eligible || controller==null || (pending!=null && pending!=controller))
            return Action.FLUSH;
        if (pending==null) {
            pending=controller;
            return Action.HOLD;
        }
        // Let the actual second invocation run normally. Never hold a third.
        finish();
        return Action.MERGE;
    }

    Object finish() {
        Object result=pending;
        pending=scope=null;
        return result;
    }
}
