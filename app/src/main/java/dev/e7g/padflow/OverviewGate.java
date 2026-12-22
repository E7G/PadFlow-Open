package dev.e7g.padflow;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.AnimatorSet;
import android.os.Handler;
import android.os.SystemClock;

/** A card is pooled by Quickstep. Never send a click to a task from a previous binding. */
final class OverviewGate {
    // Only the launcher's horizontal hand-off may change its own options.
    // Missing task metadata, a different user, split and special modes fail closed.
    static boolean fullscreenSwitch(boolean quick,int user,int currentUser,int display,int window,
                                    int requested,boolean locked) {
        return quick && !locked && user>=0 && user==currentUser && display==0 &&
                (window==5 || window==1) && (requested==0 || requested==5);
    }

    static boolean releaseBeforeSwitch(int id,long started,long request,long now) {
        return id>=0 && started>=0 && request>=started && request-started<=2400 &&
                now>=request && now-request<=48;
    }

    static boolean retryCandidate(int id,long age,int[] started) {
        return id>=0 && age>=0 && age<=500 && started!=null && started.length==1 && started[0]==id;
    }

    static boolean recentsFront(int mode,Object token,Object container,int user,int current,
                                int display,int type) {
        return mode==3 && token!=null && token.equals(container) && user>=0 && user==current &&
                display==0 && (type==2 || type==3);
    }

    static boolean forwarded(boolean enabled,boolean visible,boolean resumed,
                             boolean animation,boolean finishing) {
        // finishRecentsAnimation can release the controller before focus returns.
        return enabled && visible && resumed && (animation || finishing);
    }

    // A successful freeform launch can leave the launcher itself in
    // OVERVIEW. Never send HOME (that would minimize the new window).
    private static final long MAX_AGE=900;

    enum Grid { KEEP, UNSETTLED, LEAVE }

    static Grid grid(long request,long current,long age,boolean active,boolean stable,
                     boolean split,boolean modal,boolean gesturing) {
        if (request!=current || age<0 || age>MAX_AGE || !active || split || modal || gesturing)
            return Grid.KEEP;
        return stable ? Grid.LEAVE : Grid.UNSETTLED;
    }

    // Only the original transition may complete a receipt. No frame polling,
    // no new launch, and no delayed HOME if another interaction wins.
    static final class GridWait {
        final long deadline;
        private final Object owner;
        private final int change;
        private boolean ended,closed;

        private GridWait(long now,long age,Object manager,int change) {
            deadline=now+Math.min(160,MAX_AGE-age);
            this.owner=manager;
            this.change=change;
        }

        static GridWait arm(long now,long age,Object manager,int change,
                            boolean swipe,boolean toGrid,boolean running) {
            if (age<0 || age>=MAX_AGE || manager==null || !swipe || !toGrid || !running) return null;
            return new GridWait(now,age,manager,change);
        }

        boolean listen(Handler main,AnimatorSet animation,Runnable check) {
            class Listener extends AnimatorListenerAdapter implements Runnable {
                @Override public void run() {
                    cancel();
                    animation.removeListener(this);
                    main.removeCallbacks(this);
                }
                @Override public void onAnimationCancel(Animator a) { run(); }
                @Override public void onAnimationEnd(Animator a) {
                    animation.removeListener(this);
                    main.removeCallbacks(this);
                    // Read stable state only after the host finishes its own listeners.
                    if (a==animation && end(SystemClock.uptimeMillis())) main.post(check);
                }
            }
            Listener listener=new Listener();
            if (!main.postAtTime(listener,deadline)) return false;
            animation.addListener(listener);
            return true;
        }

        void cancel() { closed=true; }

        boolean end(long now) {
            if (closed || ended || now>deadline) return false;
            ended=true;
            return true;
        }

        boolean accept(long now,Object manager,int id,boolean stable,boolean moving) {
            if (!ended || closed) return false;
            closed=true;
            return now<=deadline && owner==manager && change==id && stable && !moving;
        }
    }

    private int bound=-1;
    private long next;
    private float progress;
    private boolean supported,quiet;

    // A confirmed corner drop passes through RECENTS, not its button.
    // Continue tracking progress and eligibility while the button is hidden.
    boolean hideButton(Object host,Object owner,boolean attached,boolean moving) {
        if (quiet || !supported || host==null || host!=owner || !attached || moving || bound<0) return false;
        quiet=true;
        return true;
    }

    boolean hidden() { return quiet; }
    void restoreButton() { quiet=false; }
    boolean fading() { return supported && bound>=0 && progress>.75f; }

    void bind(int id) {
        bound=id;
        supported=quiet=false;
        progress=0;
        next=0;
    }

    void progress(float value) {
        progress=Float.isFinite(value) ? Math.max(0,Math.min(value,1)) : 0;
    }

    void support(boolean available) { supported=available; }

    float alpha() {
        return !quiet && fading() ? (progress-.75f)*4 : 0;
    }

    boolean ready() { return alpha()>=.98f; }

    String diagnostic() { return (supported?"supported":"unavailable")+":"+progress; }

    boolean matches(int id) { return ready() && id==bound; }

    boolean boundTo(int id) { return supported && id>=0 && id==bound; }

    // Only for a dwell-confirmed, settled Quickstep drop. The button's
    // animation progress is not the system gesture's completion state.
    boolean acceptSwipe(int current,int corner,boolean busy,long now) {
        if (!boundTo(current) || (corner!=0 && corner!=1) || busy || now<next) return false;
        next=now+600;
        return true;
    }

    boolean accept(int current, boolean single, boolean busy, long now) {
        if (!matches(current) || !single || busy || now<next) return false;
        next=now+600;
        return true;
    }
}
