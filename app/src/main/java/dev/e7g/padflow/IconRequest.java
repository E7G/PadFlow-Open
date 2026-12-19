package dev.e7g.padflow;

/** A synchronous, single-use presentation request. No package or activity
 * names are used for matching a launch, only the actual clicked objects. */
final class IconRequest {
    private Object owner,icon,item;
    private Thread thread;
    private boolean taken,configured;

    boolean begin(Object host,Object source,Object info) {
        if (thread!=null || host==null || source==null || info==null) return false;
        owner=host; icon=source; item=info; thread=Thread.currentThread();
        return true;
    }

    boolean take(Object host,Object source,Object info) {
        if (taken || !matches(host,source,info)) return false;
        taken=true;
        return true;
    }

    private boolean matches(Object host,Object source,Object info) {
        return thread==Thread.currentThread() && owner==host && source==icon && info==item;
    }

    void configured() {
        if (taken && thread==Thread.currentThread()) configured=true;
    }

    boolean accepted(Object host,Object source,Object info,boolean success) {
        if (!configured || !matches(host,source,info)) return false;
        configured=false;
        return success;
    }

    void end() {
        taken=configured=false;
        thread=null;
        owner=icon=item=null;
    }

    static boolean eligible(int type,boolean sameUser,boolean disabled,boolean promise,
                            boolean main,boolean launcher,boolean sameComponent) {
        return type==0 && sameUser && !disabled && !promise && main && launcher && sameComponent;
    }
}
