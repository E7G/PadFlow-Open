package dev.e7g.padflow;

/** One unambiguous acquisition in the current Shell animation callback. */
final class ImeJoin<T> {
    private int depth;
    private Object pool,processors;
    private T pending;

    void enter(Object expected,Object lock) {
        clear();
        if (++depth==1 && expected!=null && lock!=null) {
            pool=expected;
            processors=lock;
        }
    }

    void acquire(Object owner,T value) {
        if (pool==null) return;
        if (pool!=owner || value==null || pending!=null) clear();
        else pending=value;
    }

    void release(Object owner,T value) {
        if (owner==pool && pending==value) clear();
    }

    T take() {
        if (pending==null || !Thread.holdsLock(processors)) return null;
        T value=pending;
        clear();
        return value;
    }

    void exit() {
        clear();
        if (depth>0) depth--;
    }

    private void clear() {
        pending=null;
        pool=processors=null;
    }
}
