package dev.e7g.padflow;

/** One anonymous launch hint, never a request to move a running task. */
final class SideLanding {
    static final String HINT="dev.e7g.padflow.side.landing";
    static final String CLEARANCE="dev.e7g.padflow.side.clearance";
    private static final long MAX_AGE=8000;

    // A single window might be the target itself. Never infer a new task
    // from failed resolution, or an empty desktop from a late Shell reply.
    enum Placement { EMPTY, GUARDED, PEER }

    // Early notifications may borrow the verified observer queue. This
    // is not a binding for task, input or decoration callbacks.
    static boolean firstPullQueue(Object fullscreen,Object observer,Object ui,boolean empty,
                                  boolean registered,boolean taskBound) {
        return empty && registered && !taskBound && fullscreen!=null && fullscreen==observer && fullscreen!=ui;
    }

    static boolean systemPlacement(Placement state,boolean validPair,boolean exact) {
        return !exact && state!=Placement.EMPTY && !(state==Placement.PEER && validPair);
    }

    static boolean differentApp(String target,String top,String base,int user,int owner) {
        return owner>=0 && owner==user && target!=null && !target.isEmpty() &&
                top!=null && base!=null && !top.isEmpty() && !base.isEmpty() &&
                !target.equals(top) && !target.equals(base);
    }

    // Geometry only. This is not a task handle or an instruction to
    // foreground a window. The original PendingIntent still decides.
    record Reuse(long stamp,int rotation,int sw,int sh,int user,int x,int y,int w,int h) {
        boolean valid(long now,int orientation,int width,int height,int owner,boolean keyboard) {
            return !keyboard && stamp>=0 && now>=stamp && now-stamp<=500 &&
                    rotation>=0 && rotation<=3 && rotation==orientation && user>=0 && user==owner &&
                    sw==width && sh==height && sw>0 && sh>0 && w>0 && h>0 &&
                    x>=0 && y>=0 && w<=sw-x && h<=sh-y;
        }

        // A late hint may animate a stationary fallback only, never alter
        // the submitted options. Bound real time as well as animator time.
        boolean freshForCover(long now,long sent,int orientation,int width,int height,int owner,boolean keyboard) {
            return sent>=0 && now>=sent && now-sent<=64 && now-stamp<=80 &&
                    valid(now,orientation,width,height,owner,keyboard);
        }

        static boolean matches(Object target,Object top,Object base,int owner,int user) {
            return target!=null && owner>=0 && user==owner && target.equals(top) && target.equals(base);
        }
    }

    // A fresh layout can only come from the same opening and the
    // same task. Never renew a timestamp locally or poll while idle.
    static boolean needsRefresh(long[] hint,int orientation,long now) {
        return hint!=null && hint.length==7 && hint[1]==orientation &&
                hint[0]>=0 && now>=hint[0] && now-hint[0]>=MAX_AGE-1000;
    }

    static boolean samePeer(Plan first,Plan current,int orientation,long now) {
        return first!=null && current!=null && first.key==current.key &&
                first.user==current.user && first.rotation==orientation &&
                first.sw==current.sw && first.sh==current.sh && first.w==current.w &&
                first.h==current.h && current.time>=first.time && current.valid(orientation,now);
    }

    // A commit is not proof of presentation. Only separate bunched
    // or overdue submissions near the peak on a 60 Hz display. Never
    // retain a Choreographer object, surface, or future coordinates.
    static final class Beat {
        private long firstSent,sent,heldAt,deadline,id=-1,previousTick;
        private boolean planned,confirmed,overdue,queued;
        int sequence,holds,timeout,stale,misses,skipped,pressure,direct;
        long frame,ackUs=-1,minGapUs=Long.MAX_VALUE;

        boolean watch() { return sequence<3; }
        int begin(long tick) {
            cancel();
            previousTick=tick;
            confirmed=planned=overdue=queued=false;
            sent=0;
            return ++sequence;
        }
        void applied(long now) {
            sent=now;
            if (sequence==1) firstSent=now;
        }

        boolean acknowledge(int step,long now) {
            // A late first callback can contribute timing but never
            // release a different transaction's pending pulse.
            if (step==1 && firstSent>0 && now>=firstSent && ackUs<0)
                ackUs=(now-firstSent)/1000;
            if (step!=sequence || sent<=0 || now<sent || confirmed) return false;
            confirmed=true;
            return held();
        }

        long plan(long token,long tick,long now,long limit,long present) {
            if (planned || sent<=0 || now<sent) return 0;
            planned=true;
            long gap=now-sent;
            minGapUs=Math.min(minGapUs,gap/1000);
            if (confirmed || token<0 || tick<=previousTick || previousTick<=0 ||
                    now<tick || present<=limit || present-now<28_000_000L ||
                    present-now>60_000_000L) return 0;
            // When a pulse was missed, even well-spaced submissions can
            // land together. Give the previous transaction a chance to latch.
            overdue=tick-previousTick>=24_000_000L || gap>=24_000_000L;
            // Both initial writes may still be outstanding even at a
            // perfectly regular 60 Hz cadence. Never stack the peak third
            // step behind them without checking again inside this budget.
            queued=sequence==2 && ackUs<0 && firstSent>0 && now-firstSent>=28_000_000L;
            if (queued) pressure++;
            if (overdue) misses++;
            else if (!queued && gap>=13_000_000L) return 0;
            long spare=Math.min(limit-now-4_000_000L,9_000_000L-(now-tick));
            if (!overdue && !queued) spare=Math.min(16_000_000L-gap,spare);
            if (spare<2_000_000L) return 0;
            // Do not put the clearance frame behind another timer when
            // the cadence is sound. A short apply gap may just reflect
            // the previous hold. Keep the guard for a late first commit,
            // bunched ticks, missed pulses or any outstanding pressure.
            if (sequence==3 && !overdue && ackUs>=0 && ackUs<24_000 &&
                    pressure==0 && misses==0 && stale==0 && gap>=4_000_000L &&
                    tick-previousTick>=14_000_000L && tick-previousTick<=19_000_000L) {
                direct++;
                return 0;
            }
            holds++;
            heldAt=now;
            frame=tick;
            deadline=limit;
            id=token;
            return spare/1_000_000L;
        }

        boolean held() { return id>=0; }
        void cancel() { id=-1; }
        long take(long now) {
            long token=id;
            cancel();
            if (token<0) return -1;
            if (now<heldAt || now-frame>=14_000_000L || deadline-now<1_000_000L) {
                stale++;
                return -1;
            }
            if (!confirmed) {
                // Never skip twice. planned stays true; the already booked
                // next vsync will advance from the last submitted position.
                if (overdue || (queued && ackUs<0)) { skipped++; return -1; }
                timeout++;
            }
            return token;
        }
    }

    // A DOWN delivered to the moving window's own header while its new
    // bounds await WM. No event replay or focus request on acknowledgement.
    static final class Press {
        private final Plan plan;
        private final int pointer;
        private ResizePress held;
        private boolean ready;

        Press(Plan plan,int pointer,float x,float y,long down) {
            this.plan=plan;
            this.pointer=pointer;
            held=ResizePress.start(Motion.Grip.MOVE,true,x,y,down,false);
        }

        boolean acknowledge(Plan actual) {
            if (ready || actual==null || actual!=plan) held=null;
            ready=held!=null;
            return ready;
        }

        // Only a subsequent real MOVE can take the press. Discard a tap
        // rather than opening a menu from an old or withdrawn gesture.
        ResizePress move(int id,long down,float x,float y,int slop) {
            if (id!=pointer || held==null || !held.track(true,down,x,y,slop))
                held=null;
            if (!ready || held==null || !held.moved) return null;
            ResizePress result=held;
            held=null;
            return result;
        }
    }

    // Shell only. Retain an opaque lifetime key, never an Activity, task
    // reference or leash. Share only the hint and a clearance flag.
    record Plan(long time,int rotation,int sw,int sh,int w,int h,int x,
                Object key,int user,int px,int py,int pw,int ph) {
        long[] hint() { return new long[]{time,rotation,sw,sh,w,h,x}; }

        boolean needsClearance() {
            return sw>sh && sh>0 && w>0 && w<=sw/2 && h>0 && h<=sh &&
                    x>=0 && x<=sw-w && (x+w<=sw/2 || x>=sw-sw/2) &&
                    pw>0 && pw<=sw && px>=0 && px<=sw-pw && x<px+pw && px<x+w &&
                    ph>0 && ph<=sh && py>=0 && py<=sh-ph &&
                    py<sh/2-h/2+h && sh/2-h/2<py+ph;
        }

        boolean target(int left,int top,int width,int height) {
            return x==left && sh/2-h/2==top && w==width && h==height;
        }

        boolean current(Object peer,int owner,int orientation,long now,
                        int left,int top,int width,int height) {
            return key==peer && user==owner && valid(orientation,now) &&
                    left==px && top==py && width==pw && height==ph;
        }

        boolean landed(Object peer,int owner,int orientation,long sent,long now,
                       int oldX,int oldY,int left,int top,int width,int height) {
            return sent>=time && now>=sent && now-sent<=750 && left!=oldX && top==oldY &&
                    current(peer,owner,orientation,now,oldX,oldY,width,height);
        }

        // The request is position-only and both ends must belong to
        // this exact path. Never extend the existing landing lifetime.
        boolean repair(Object peer,int owner,int orientation,long sent,long now,
                       int oldX,int oldY,int left,int top,int width,int height,
                       int start,int end,int gap) {
            return landed(peer,owner,orientation,sent,now,oldX,oldY,left,top,width,height) &&
                    left==destination(start,end,gap) &&
                    (left+width<=x || left>=x+w);
        }

        boolean valid(int orientation,long now) {
            return key!=null && user>=0 && rotation==orientation && time>=0 &&
                    now>=time && now-time<=MAX_AGE;
        }

        // Never push a different window or start a second-axis cascade.
        // The general layout pass handles a crowded or projected desktop.
        int destination(int left,int right,int gap) {
            if (x>=px+pw || x+w<=px || gap<0 || px<left || px+pw>right) return px;
            if (x>=px && x-pw>=left) return Math.max(left,x-pw-gap);
            if (x<px && x+w+pw<=right) return Math.min(right-pw,x+w+gap);
            return px;
        }
    }

    // Stay clear of the selected rail. Prefer an empty strip, otherwise leave
    // enough space for the normal OPEN placement pass to slide just the peer.
    static int predictRail(boolean onLeft,int strip,int left,int right,int width,
                           int peerLeft,int peerRight,int gap,int screenWidth) {
        if (strip<0 || strip>=screenWidth) return -1;
        if (onLeft) {
            int mirror=predict(screenWidth-right,Math.min(screenWidth-left,screenWidth-strip),width,
                    screenWidth-peerRight,screenWidth-peerLeft,gap,screenWidth);
            return mirror<0 ? -1 : screenWidth-mirror-width;
        }
        return predict(left,Math.min(right,screenWidth-strip),width,peerLeft,peerRight,gap,screenWidth);
    }

    static int predict(int left,int right,int width,int peerLeft,int peerRight,int gap,int screenWidth) {
        int peer=peerRight-peerLeft;
        if (left<0 || width<=0 || gap<0 || peerLeft<left || peerRight<=peerLeft ||
                peerRight>right || right-left-width<peer) return -1;
        int last=right-width;
        if (peerRight<=last) return Math.min(last,peerRight+gap);
        if (peerLeft>=left+width) return Math.max(left,peerLeft-width-gap);
        return peerLeft<=screenWidth-peerRight ? last : left;
    }

    // A search IME belongs to the picker. Only use a completely
    // empty horizontal strip, never a plan that would move its peer.
    static int searchColumn(int x,int width,int screen,int peer,int span) {
        if (width<=0 || span<=0 || screen<=0 || x<0 || peer<0 ||
                x>screen-width || peer>screen-span) return -1;
        return x+width<=peer || peer+span<=x ? x : -1;
    }

    // Early exit is limited to the live, off-centre target from Shell.
    static boolean finishWithLaunch(long[] hint,long now,int rotation,int width,int height,
                                int w,int h,int target,boolean keyboard) {
        return target>=0 && target!=width/2-w/2 && w>0 && h>0 && h<=height &&
                select(hint,now,rotation,width,height,w,h,-1,keyboard)==target;
    }

    static int select(long[] hint,long now,int rotation,int width,int height,
                      int w,int h,int center,boolean keyboard) {
        if (keyboard || hint==null || hint.length!=7 || hint[0]<0 || now<hint[0] ||
                now-hint[0]>MAX_AGE || hint[1]!=rotation || hint[2]!=width || hint[3]!=height ||
                hint[4]!=w || hint[5]!=h || hint[6]<0 || hint[6]>width-w) return center;
        return (int)hint[6];
    }
}
