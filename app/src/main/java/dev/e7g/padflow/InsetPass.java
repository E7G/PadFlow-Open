package dev.e7g.padflow;

/** One synchronous launcher release. Only a second full recomputation
 * on the same controller can supersede the first request. */
final class InsetPass {
    enum Action { PASS, HOLD, MERGE, FLUSH }
    private Object scope,pending;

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
