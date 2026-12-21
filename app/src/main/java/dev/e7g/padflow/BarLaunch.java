package dev.e7g.padflow;

/** One local, Shell-thread request. A task number alone cannot transfer
 * either the temporary input hold or the requested mini placement. */
final class BarLaunch {
    record Request(int task,int user,Object token,Object transition,boolean mini,long at,BarPose.Drop drop) {}
    private Request pending;

    void sent(int task,int user,Object token,Object transition,boolean mini,long now) {
        sent(task,user,token,transition,mini,now,null);
    }

    void sent(int task,int user,Object token,Object transition,boolean mini,long now,BarPose.Drop drop) {
        pending=task<0 || user<0 || token==null || transition==null || now<0 ? null :
                new Request(task,user,token,transition,mini,now,mini ? null : drop);
    }

    Request take(int task,int user,Object token,long now) {
        Request p=pending;
        if (p==null) return null;
        if (now<p.at || now-p.at>1200) { pending=null; return null; }
        if (task!=p.task) return null;
        pending=null;
        return p.user==user && p.token.equals(token) ? p : null;
    }
}
