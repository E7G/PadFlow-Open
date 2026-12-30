package dev.e7g.padflow;

/** One cold OPEN may finish before the organizer transfers focus. Shell thread
 * only. Keys identify individual listener lifetimes, never task numbers or
 * references to windows. No timer, no rearming on an ordinary focus change. */
final class OpenFocus {
    // One stationary, unmanaged companion under a known launcher root.
    // An active desk may be tiling another task through SnapController.
    static boolean tabOrder(int count,int task,int slotUser,int user,int turn,int parentTurn,
                            boolean managed,boolean activeDesk) {
        return count==1 && task>=0 && slotUser>=0 && user==slotUser &&
                turn>=0 && turn<=3 && parentTurn==turn && !managed && !activeDesk;
    }

    // Visible roots from ShellTaskOrganizer, scoped to one check on DOWN
    // or a fresh, visual-only check on the confirmed tap.
    // The Home container and its launcher child can both be listed. Never
    // infer focus just because a Home record is visible behind another app.
    static final class HomeTab {
        private final int task,user;
        private boolean rejected,found;
        private int focused=-1,homes;

        HomeTab(int task,int user) { this.task=task; this.user=user; }

        void visible(int id,int owner,int display,int type,int mode,boolean focus,boolean launcher) {
            if (id<0 || owner!=user || display!=0) rejected=true;
            else if (id==task) {
                if (found || focus || type!=1 || mode!=5) rejected=true;
                found=true;
            } else if (type!=2 || mode!=1 || !launcher || ++homes>2) rejected=true;
            else if (focus) {
                if (focused>=0) rejected=true;
                focused=id;
            }
        }

        boolean ready() { return task>=0 && user>=0 && !rejected && found && focused>=0; }
    }

    // Request focus, not another launch, only for two ordinary roots.
    // This policy grants neither focus nor a license to operate on a new task.
    static boolean directPair(int count,int backId,int frontId,int user,int frontUser,
                              int rotation,int frontRotation,int displayRotation,
                              boolean managedBack,boolean managedFront) {
        return count==2 && backId>=0 && frontId>=0 && backId!=frontId &&
                user>=0 && user==frontUser && rotation>=0 && rotation<=3 &&
                rotation==frontRotation && rotation==displayRotation &&
                !managedBack && !managedFront;
    }

    // The preview only qualifies while still paired to this exact front
    // root and already at its horizontal destination. It never grants focus.
    static boolean parked(Object expected,Object front,SideLanding.Plan plan,
                          int left,int right,int gap,float x,float y) {
        if (expected==null || !expected.equals(front) || plan==null || gap<0) return false;
        int end=plan.destination(left,right,gap);
        return end!=plan.px() && x==end && y==plan.py();
    }

    // Unlike a moving grip, a content tap has no right to stop the
    // animation or choose a new origin. Both task edges must be clear.
    static boolean returned(Object expected,Object front,SideLanding.Plan plan,
                            int left,int right,int gap,float x,float y,float w,float h) {
        return parked(expected,front,plan,left,right,gap,x,y) &&
                orderOnly(plan,true,false,x,y,w,h);
    }

    // A horizontal slide may be caught after the visible buffers have
    // cleared each other, but before the final animation pulse. Check the
    // actual submitted point and the destination, never snap to the latter.
    static boolean catching(Object expected,Object front,SideLanding.Plan plan,
                            int left,int right,int gap,float x,float y,float w,float h,
                            float endX,float endY) {
        if (!parked(expected,front,plan,left,right,gap,endX,endY) ||
                !orderOnly(plan,true,false,x,y,w,h)) return false;
        return endX<plan.px() ? x>=endX && x<plan.px() : x<=endX && x>plan.px();
    }

    // The sidebar must be closing and the current task buffers disjoint.
    // A pending layout, ordinary focus tap or notification has no such lease.
    static boolean orderOnly(SideLanding.Plan plan,boolean closingPicker,boolean pending,
                             float left,float top,float width,float height) {
        if (plan==null || !closingPicker || pending || top!=plan.py() ||
                width!=plan.pw() || height!=plan.ph() || width<=0 || height<=0 ||
                plan.w()<=0 || left==plan.px() || left<0 || left+width>plan.sw()) return false;
        return left+width<=plan.x() || left>=plan.x()+plan.w();
    }

    // A Shell callback can trail the already focused incoming root.
    // One synchronous snapshot for this DOWN, not a cached focus grant.
    static boolean confirmedRoot(SideLanding.Plan plan,Object expected,int id,
                                 Object token,int task,int user,int display,boolean focused,
                                 boolean visible,boolean ordinary,int x,int y,int w,int h) {
        return plan!=null && expected!=null && expected.equals(token) && id>=0 && id==task &&
                user>=0 && user==plan.user() && display==0 && focused && visible && ordinary &&
                plan.target(x,y,w,h);
    }

    // Once WM acknowledges the pair, the original preview is gone. Retain
    // only the incoming window's lifetime key, not a token, task or grant.
    // A fresh direct-title check on DOWN is still mandatory.
    static boolean justPlaced(SideLanding.Plan plan,Object partner,Object front,
                              long sidebar,long sent,long now,int x,int y,int w,int h) {
        return partner!=null && partner==front && plan!=null && sidebar>=0 &&
                sidebar==sent && now>=sent && now-sent<=120 && plan.target(x,y,w,h);
    }

    // A single already-authorized order, never a deferred right to
    // inspect the task or choose a target. At the end of DOWN the Shell
    // consumes the job itself unless the worker already claimed it.
    static final class Dispatch implements Runnable {
        private final java.util.concurrent.atomic.AtomicBoolean open=
                new java.util.concurrent.atomic.AtomicBoolean(true);
        private final java.util.function.Consumer<Boolean> write;

        Dispatch(java.util.function.Consumer<Boolean> write) { this.write=write; }

        Dispatch offer(java.util.concurrent.SynchronousQueue<Runnable> idle) {
            if (!idle.offer(this)) finish();
            return this;
        }

        @Override public void run() {
            if (open.compareAndSet(true,false)) write.accept(true);
        }
        void finish() {
            if (open.compareAndSet(true,false)) write.accept(false);
        }
        void cancel() { open.set(false); }
    }

    // Local to the MOVE that resumed a held press. Never posted or saved
    // on the task. A stale target discards the request, even on id reuse.
    static final class Resume {
        private final Object token;
        private final int id;
        private Object service;

        Resume(Object token,int id,Object service) {
            this.token=token;
            this.id=id;
            this.service=service;
        }

        Object take(Object current,int taskId) {
            Object request=service;
            service=null;
            return token!=null && token==current && id>=0 && id==taskId ? request : null;
        }
    }

    // Shell can reset BOTH axes of a projected task during an otherwise
    // stationary TO_FRONT. Only the CHANGE matched on start may finish it.
    static final class Front {
        private final long down;
        private final int turn;
        private java.lang.ref.WeakReference<Object> owner;
        float x,y,sx,sy,radius;
        private int reveal;

        Front(long now,int rotation,float x,float y,float sx,float sy,float radius) {
            down=now;
            turn=rotation;
            submit(x,y,sx,sy,0,radius);
        }

        boolean fresh(long now) { return now>=down && now-down<540; }

        // Buffer-space curvature belongs to this exact submitted matrix.
        // Sampling the next spring position here can replay a badge radius
        // on an already expanded window (or the inverse).
        void submit(float left,float top,float width,float height,int clip,float curve) {
            x=left; y=top; sx=width; sy=height;
            reveal=clip;
            radius=curve;
        }

        // Never substitute a keyboard crop, or replay an older reveal.
        boolean matchesReveal(int crop,int full) {
            return reveal>0 && reveal<full && reveal==crop && sx>0 && sx==sy;
        }

        // Only the CHANGE whose start transaction we just corrected may
        // inherit this clip. Other transitions see native task bounds.
        int changeHeight(Object change,int crop,int full) {
            return change!=null && owner!=null && owner.get()==change &&
                    matchesReveal(crop,full) ? crop : full;
        }

        boolean accept(Object change,boolean end,long now,int rotation) {
            if (change==null || turn!=rotation || turn<0 || turn>3 || !fresh(now) ||
                    !Float.isFinite(x) || !Float.isFinite(y) || !Float.isFinite(sx) ||
                    !Float.isFinite(sy) || sx<=0 || sy<=0 ||
                    !Float.isFinite(radius) || radius<0) return false;
            if (end) return owner!=null && owner.get()==change;
            if (owner!=null) return false;
            owner=new java.lang.ref.WeakReference<>(change);
            return true;
        }
    }

    // A DOWN retires placement, but OPEN may still write the old origin.
    // Hold only the last submitted transform, never a future drag target.
    static final class Grab {
        private final Object incoming;
        final SideLanding.Plan plan;
        private final long start;
        private boolean deferred,used;
        float x,y,sx,sy;

        Grab(Object token,SideLanding.Plan plan,long now,float x,float y) {
            incoming=token;
            this.plan=plan;
            start=now;
            submitted(x,y,1,1);
        }

        void submitted(float left,float top,float scaleX,float scaleY) {
            x=left; y=top; sx=scaleX; sy=scaleY;
        }

        // Called only at slop crossing. No focus, timer or retry state.
        boolean canTranslate(long now,float left,float top) {
            return fresh(now) && sx==1 && sy==1 && Float.isFinite(left) &&
                    Float.isFinite(top) && (x!=left || y!=top);
        }

        boolean matches(Object token) { return incoming!=null && incoming.equals(token); }

        // Only the OPEN which raced the original DOWN can consume the
        // one focus request. No timer or retry if its identity is stale.
        boolean deferFront(long now) {
            if (incoming==null || used || !fresh(now) || now-start>240) return false;
            used=true;
            deferred=true;
            return true;
        }

        boolean takeFront(long now) {
            if (!deferred) return false;
            deferred=false;
            return fresh(now) && now-start<=320;
        }

        boolean accepts(Object token,int user,int rotation,int x,int y,int w,int h) {
            return matches(token) && plan.user()==user && plan.rotation()==rotation &&
                    plan.target(x,y,w,h);
        }

        boolean fresh(long now) { return now>=start && now-start<540; }
    }

    // Bridge an overdue position during the initial lift. At 60 Hz a
    // backlog after focus must not turn into a burst of obsolete positions.
    // No delayed work: only a real MOVE can spend the opportunity.
    static final class Start {
        private long start,last;
        private float x,y;
        private boolean armed,paired,awaiting;
        private int remaining;
        // One fresh follow-up can replace the initial pose before the
        // next pulse. No callback: apply returning is not presentation.
        private long applied=-1;
        private boolean early;
        // Distinct vsync translations, not scale-only paints or input callbacks.
        private long pulseAt=-1,frameAt=-1;
        private boolean paced,compressed,yielded;
        boolean yielded() { return yielded; }
        boolean yieldedToFrame() { return yielded && compressed; }
        private void resetPace() {
            pulseAt=frameAt=-1;
            paced=compressed=yielded=false;
        }
        void firstApplied(long now) {
            if (paired && !awaiting && remaining==2 && applied<0 && last==start &&
                    current(now,x,y)) applied=now;
        }
        boolean early() { return early; }

        private static final long PAIR_INTERVAL=12_000_000L;
        private static boolean recent(long now,long event) {
            return event>=0 && now>=event && now-event<=8_000_000L;
        }
        boolean first(long now,long event,float rate,float px,float py) {
            begin(now,px,py);
            paired=rate>=59 && rate<=61;
            remaining=paired ? 2 : 1;
            awaiting=paired && !recent(now,event);
            return armed && !awaiting;
        }
        void begin(long now,float px,float py) {
            resetPace();
            applied=-1;
            early=false;
            start=last=now;
            paired=awaiting=false;
            remaining=1;
            x=px; y=py;
            armed=Float.isFinite(x) && Float.isFinite(y);
        }
        void clear() {
            resetPace();
            applied=-1;
            early=armed=paired=awaiting=false;
        }
        boolean active() { return armed; }
        private boolean current(long now,float px,float py) {
            if (!armed) return false;
            if (now<last || now-start>=100_000_000L ||
                    !Float.isFinite(px) || !Float.isFinite(py)) clear();
            return armed;
        }
        // Coordinates before the visual scale correction: a frame changing
        // only width, height or corner radius has not moved the title pivot.
        void sent(long now,float px,float py) { sent(now,px,py,false); }
        void sent(long now,float px,float py,boolean pulse) {
            sent(now,px,py,pulse,-1);
        }
        void sent(long now,float px,float py,boolean pulse,long tick) {
            if (!current(now,px,py)) return;
            // Even a vsync carrying the original slop point has consumed
            // the deferred first submission. Never replay it afterwards.
            boolean first=awaiting;
            awaiting=false;
            if (!first && px==x && py==y) return;
            if (paired && pulse && !first) {
                long gap=now-pulseAt;
                paced=pulseAt>=0 && gap>=PAIR_INTERVAL && gap<=20_000_000L;
                // Shell may finish one callback late and the next on time.
                // Distinct position updates can then look like a single burst.
                // Use their own frame times only to disambiguate a short gap.
                boolean fresh=tick>=start && tick<=now && now-tick<=16_666_667L;
                compressed=fresh && frameAt>=0 && tick-frameAt>=PAIR_INTERVAL &&
                        tick-frameAt<=20_000_000L && gap>0 && gap<PAIR_INTERVAL;
                frameAt=fresh ? tick : -1;
                pulseAt=now;
            } else resetPace();
            applied=-1;
            x=px; y=py; last=now;
        }
        // A scale-only pulse shortly after the title was positioned can
        // share its deadline with a new MOVE. Never wait on an unsent pose.
        boolean liftOnly(long now,float px,float py) {
            return paired && !awaiting && current(now,px,py) && now-last<20_000_000L &&
                    x==px && y==py;
        }
        boolean changed(float px,float py) {
            return armed && !awaiting && (x!=px || y!=py);
        }

        // Once the previous position is almost a pulse old, do not put
        // another late-sampling timer in front of an actual displacement.
        // Caller is already on vsync; this does not issue an extra frame.
        boolean due(long now,float px,float py) {
            return paired && current(now,px,py) && changed(px,py) && now-last>=PAIR_INTERVAL;
        }

        // The first fresh translation has already been shown to Shell.
        // If a scale-only pulse is waiting for a MOVE, finish that same
        // pulse now, before a queued transition can occupy the thread.
        // No new bridge, no extrapolation and no extra frame token.
        boolean joinFirstLift(long now,long event,float px,float py) {
            if (!paired || applied<0 || !current(now,px,py) || !recent(now,event) ||
                    now-applied<6_000_000L || now-last>=20_000_000L) return false;
            float dx=px-x,dy=py-y;
            return dx*dx+dy*dy>=4;
        }

        boolean take(long now,boolean scheduled,boolean latched,float px,float py) {
            return take(now,now,scheduled,latched,px,py);
        }
        boolean take(long now,long event,boolean scheduled,boolean latched,float px,float py) {
            early=yielded=false;
            if (!current(now,px,py) || remaining==0 || latched || (paired && !recent(now,event))) return false;
            // A scale-only paint may already have consumed the vsync request.
            // The MOVE caller still schedules the next pulse after this step.
            boolean follow=applied>=0 && now-applied>=6_000_000L && now-last<PAIR_INTERVAL;
            if (!scheduled && !follow) return false;
            if (awaiting) {
                sent(now,px,py);
                return true;
            }
            if (!follow && now-last<(paired ? PAIR_INTERVAL : 18_000_000L)) return false;
            float dx=px-x,dy=py-y;
            if (dx*dx+dy*dy<(follow ? 4 : 1)) return false;
            // After two evenly spaced frame submissions, a MOVE just
            // before the next pulse can steal its translation. Let that
            // frame own it. A late pulse still has the original rescue.
            // A compressed pair cannot extend the rescue deadline.
            if ((paced && now-last<20_000_000L) || (compressed && now-frameAt<20_000_000L)) {
                yielded=true;
                return false;
            }
            early=follow;
            sent(now,px,py);
            // Spending the last bridge must not also forget the last
            // translation. Vsync still needs it through the sampling ramp.
            if (--remaining==0 && !paired) clear();
            return true;
        }
    }

    private Object front,back,third,fourth;
    private long start,appeared;
    private boolean gained,blurred;

    private SideLanding.Plan preview;

    void cancel() {
        front=back=third=fourth=null;
        preview=null;
    }

    // A preview which has already displaced its peer must not become a
    // second generic placement request if focus arrives after a new grab.
    boolean awaitPreview(Object target,Object peer,long birth,long now,boolean focused,
                         boolean peerFocused,SideLanding.Plan plan) {
        if (plan==null || plan.key()!=peer) return false;
        await(target,peer,birth,now,focused,peerFocused);
        if (!waiting()) return false;
        preview=plan;
        return true;
    }

    SideLanding.Plan preview() { return preview; }

    void retire(SideLanding.Plan plan) {
        if (plan!=null && preview==plan) cancel();
    }
    boolean waiting() { return front!=null; }
    boolean isFront(Object key) { return front!=null && front==key; }

    void await(Object target,Object peer,long birth,long now,boolean focused,boolean peerFocused) {
        await(target,peer,null,null,birth,now,focused,peerFocused);
    }

    void await(Object target,Object peer,Object older,Object oldest,long birth,long now,
               boolean focused,boolean peerFocused) {
        cancel();
        if (target==null || peer==null || target==peer || now<birth || now-birth>=1200 ||
                (focused && !peerFocused)) return;
        if (older!=null && (older==target || older==peer) ||
                oldest!=null && (older==null || oldest==older || oldest==target || oldest==peer)) return;
        front=target; back=peer; third=older; fourth=oldest;
        appeared=birth; start=now;
        gained=focused; blurred=!peerFocused;
    }

    boolean take(Object target,Object peer,long now,boolean focused,boolean peerFocused) {
        return take(target,peer,null,null,now,focused,peerFocused);
    }

    boolean take(Object target,Object peer,Object older,Object oldest,long now,
                 boolean focused,boolean peerFocused) {
        if (!isFront(target) || back!=peer || third!=older || fourth!=oldest ||
                now<start || now-start>500 || now-appeared>1200 ||
                (gained && !focused) || (blurred && peerFocused)) {
            cancel();
            return false;
        }
        gained=focused;
        blurred=!peerFocused;
        if (!gained || !blurred) return false;
        cancel();
        return true;
    }
}
