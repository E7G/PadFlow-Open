package dev.e7g.padflow;

/** Snapshot of the exact split destination shown in one caption menu. */
final class SplitTarget {
    enum Axis { HORIZONTAL, VERTICAL }
    enum Route { SELECT, PAIR, REPLACE }
    final Route route;
    final Axis axis;
    final int task;
    private final Object token;
    private final int opposite;
    private final Object oppositeToken;

    private SplitTarget(Axis axis,int task,Object token,Route route,int opposite,Object oppositeToken) {
        this.axis=axis;
        this.task=task;
        this.token=token;
        this.route=route;
        this.opposite=opposite;
        this.oppositeToken=oppositeToken;
    }

    boolean matches(SplitTarget other) {
        return other!=null && axis==other.axis && route==other.route && task==other.task
                && token.equals(other.token) && opposite==other.opposite
                && java.util.Objects.equals(oppositeToken,other.oppositeToken);
    }

    String label(boolean first) {
        if (route==Route.REPLACE) return axis==Axis.HORIZONTAL ?
                (first ? "替换左侧" : "替换右侧") : (first ? "替换上方" : "替换下方");
        return axis==Axis.HORIZONTAL ? (first ? "左分屏" : "右分屏") : (first ? "上分屏" : "下分屏");
    }

    static SplitTarget fullscreen(int task,Object token,boolean horizontal) {
        return task<0 || token==null ? null : new SplitTarget(horizontal ? Axis.HORIZONTAL : Axis.VERTICAL,
                task,token,Route.SELECT,-1,null);
    }

    // The phone caption only requests a first stage. Do not replace an
    // existing pane or start a selection without the launcher listener.
    static SplitTarget phone(int task,Object token,boolean horizontal,int listeners,
                             boolean visible,boolean member,boolean focused) {
        return listeners==1 && !visible && !member && focused ?
                fullscreen(task,token,horizontal) : null;
    }

    // Physical order is independent of MAIN/SIDE (they can be exchanged).
    static SplitTarget replace(int source,int user,boolean horizontal,
                               int first,int firstUser,Object firstToken,
                               int last,int lastUser,Object lastToken) {
        if (source<0 || user<0 || first<0 || last<0 || first==last ||
                source==first || source==last || firstUser!=user || lastUser!=user ||
                firstToken==null || lastToken==null || firstToken.equals(lastToken)) return null;
        return new SplitTarget(horizontal ? Axis.HORIZONTAL : Axis.VERTICAL,
                first,firstToken,Route.REPLACE,last,lastToken);
    }

    static final class Roots {
        private final int user,source;
        private SplitTarget target;
        private boolean ambiguous;
        private final Axis axis;
        private final Object stageToken;

        Roots(int user,int source,boolean horizontal,Object stageToken) {
            this.user=user;
            this.source=source;
            this.stageToken=stageToken;
            axis=horizontal ? Axis.HORIZONTAL : Axis.VERTICAL;
        }

        void offer(int task,int owner,Object token,int activityType,boolean supported) {
            // clover can report the empty split container as a visible
            // fullscreen root even after the divider has been dismissed.
            if (stageToken!=null && stageToken.equals(token)) return;
            if (target!=null || task<0 || task==source || owner!=user || token==null) {
                ambiguous=true;
                return;
            }
            if (activityType==2 || activityType==3) {
                target=new SplitTarget(axis,task,token,Route.SELECT,-1,null);
            } else if (activityType==1 && supported) {
                target=new SplitTarget(axis,task,token,Route.PAIR,-1,null);
            } else ambiguous=true;
        }

        SplitTarget resolve(boolean listener) {
            if (ambiguous || target==null || (target.route==Route.SELECT && !listener)) return null;
            return target;
        }
    }
}
