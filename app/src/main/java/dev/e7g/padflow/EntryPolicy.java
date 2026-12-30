package dev.e7g.padflow;

/** No titles, message data, intents or device identifiers retained. */
final class EntryPolicy {
    // One main-loop dispatch, one context. This only controls the
    // presentation of buttons, never the authorization of a click.
    static final class HeaderPass<C,R> {
        private final C context;
        private final java.util.ArrayList<R> rows=new java.util.ArrayList<>(4);
        private Boolean visible;

        HeaderPass(C context) { this.context=context; }

        boolean offer(C owner,R row) {
            if (owner!=context || rows.size()>=8 || visible!=null) return false;
            rows.add(row);
            return true;
        }

        int size() { return rows.size(); }
        R row(int index) { return rows.get(index); }

        boolean display(C owner,java.util.function.Predicate<C> check) {
            if (owner!=context) return false;
            if (visible==null) visible=check.test(owner);
            return visible;
        }
    }

    // A retained notification may be opened again. Suppress rapid taps
    // across a rebind without a timer or retaining a notification object.
    static final class RowTap {
        private long next;
        static boolean matches(String bound,long posted,Object expected,
                               String live,long current,Object actual) {
            return posted==current && bound!=null && bound.equals(live) && expected!=null && expected.equals(actual);
        }
        boolean take(long now) {
            if (now<next) return false;
            next=now+500;
            return true;
        }
    }

    // Travel is never paused. Only the outgoing opacity clock can wait
    // for the exact opening transaction, not for an app's first buffer.
    static final class Reveal {
        static final int TRAVEL=244, FADE=100, LIMIT=216;
        // A linked launch starts fading earlier. Let its peer clear the
        // overlap before the desktop's 88 ms fade and the banner exit.
        static final int LINKED_FADE=112;
        static final int DEADLINE=LIMIT+LINKED_FADE;
        static final int PLACED_DEADLINE=SideArrival.PLACED_MS+LINKED_FADE;
        private volatile float start=-1;
        private int limit=LIMIT;

        // Start at the actual release pose, never jump ahead to make up for
        // time spent waiting for a new-root request. Only a placed pair may wait longer.
        static Reveal admitted(float elapsed) {
            return admitted(elapsed,false);
        }

        static Reveal admitted(float elapsed,boolean placedPair) {
            // On a 60 Hz device the first callback after a 55-61 ms
            // placement often lands at 67 or 83 ms. The unresolved card
            // is still at the release pose. Never redirect after fade-out
            // begins at 40% of TRAVEL, or extend a stationary reuse hint.
            if (!(elapsed>=0 && elapsed<=(placedPair ? 96 : 64))) return null;
            Reveal result=new Reveal();
            if (placedPair) result.limit=SideArrival.PLACED_MS;
            result.limit-=(int)Math.ceil(elapsed);
            return result;
        }
        boolean joined;
        // Published with start. The independent surface samples the same
        // tail, but neither shortens it nor acknowledges the OPEN itself.
        private int tail=FADE;

        float phase(float elapsed,boolean committed) {
            return phase(elapsed,committed,false);
        }

        float phase(float elapsed,boolean committed,boolean linked) {
            float ms=Math.max(0,elapsed);
            if (start<0 && (committed || ms>=limit)) {
                joined=committed && ms<=limit;
                // Only a confirmed moving peer needs the shade out of the
                // way early. Never fade before full opacity or backdate an ack.
                boolean moving=joined && linked;
                int earliest=moving ? 100 : TRAVEL-FADE;
                // Leave time for the destination to become opaque. A
                // shorter tail can expose the launch layer mid-fade.
                if (moving) tail=LINKED_FADE;
                start=Math.max(earliest,Math.min(ms,limit));
            }
            return sample(ms);
        }

        // Keep the original position and velocity until the earlier fade.
        // Ease the small outstanding distance into the same landing time.
        float travel(float elapsed) {
            float at=start;
            if (at>=0 && elapsed>at && at<TRAVEL-tail)
                elapsed+=(TRAVEL-tail-at)*smooth((elapsed-at)/tail);
            return Math.min(1,Math.max(0,elapsed)/TRAVEL);
        }

        // The shade owns the commit clock. A separate compositor pulse
        // may sample it, but can never advance or confirm the launch.
        float sample(float ms) {
            float at=start;
            int duration=at<0 ? FADE : tail;
            if (at<0) at=limit;
            if (ms<=at) return Math.min(.4f,Math.max(0,ms)/TRAVEL);
            return .4f+.6f*Math.min(1,(ms-at)/duration);
        }
    }

    // The shade is also the cover's host. Wait for both delivery and the
    // tail of the fade; neither one is sufficient to end a banner alone.
    static final class Exit {
        private boolean delivered,done;
        void confirm() { delivered=true; }
        boolean take(float phase) {
            if (done || !delivered || !(phase>=.89f && phase<=1)) return false;
            done=true;
            return true;
        }
    }

    static final int SHADE_LIMIT=120;
    static boolean lastLayout(long age,boolean layout,boolean hidden,boolean attached,
                              boolean listening,boolean forced) {
        return age>=0 && age<SHADE_LIMIT && layout && hidden && attached && listening && !forced;
    }

    static boolean staleUnpin(boolean pinned,boolean leaving,boolean listening,boolean collapsed) {
        return !pinned && leaving && !listening && collapsed;
    }

    // Only the exit for the very same row, synchronously caused by a
    // confirmed handoff. Do not change a stack-wide animation preference.
    static boolean coverOwnsExit(boolean opening,boolean sameEntry,boolean sameRow,
                                 boolean sameBinding,boolean collapsed,boolean pending,
                                 boolean liveCover) {
        return !opening && sameEntry && sameRow && sameBinding && collapsed && !pending && liveCover;
    }

    // Time is measured from explicit release/threshold confirmation. A
    // canceled, superseded or stale handoff cannot become a delayed launch.
    static final class Dispatch {
        private final long issued;
        private boolean done;
        Dispatch(long now) { issued=now; }
        synchronized void cancel() { done=true; }
        synchronized boolean take(long now) {
            if (done) return false;
            done=true;
            return issued>=0 && now>=issued && now-issued<=80;
        }
    }
    // Without a travelling cover there is no animation callback to own
    // cancellation. This UI-thread slot retains no row or PendingIntent.
    static final class BannerSend {
        private Dispatch pending;

        Dispatch begin(long now) {
            cancel();
            return pending=new Dispatch(now);
        }

        void cancel() {
            if (pending!=null) pending.cancel();
            pending=null;
        }

        boolean finish(Dispatch ticket,boolean delivered,long now) {
            if (ticket==null || pending!=ticket) return false;
            cancel();
            return delivered && now>=ticket.issued && now-ticket.issued<=Reveal.DEADLINE;
        }
    }

    // Distances are physical pixels after slop. Keep the short fling threshold
    // separate from the slow pull, and never promote a reversal to a fling.
    static int pullDirection(float dx,float dy,int slop) {
        if (!Float.isFinite(dx+dy) || slop<=0) return -1;
        if (Math.max(Math.abs(dx),Math.abs(dy))<=slop) return 0;
        return dy>Math.abs(dx) ? 1 : -1;
    }

    static float pullLimit(boolean landscape,float d) { return (landscape ? 50 : 60)*d; }

    // UP may be the first sample outside slop. No reliable instantaneous
    // velocity then: require twice the fling travel, a short time window and
    // stronger vertical intent. Never use this to override a tracked reversal.
    static boolean releaseOnly(float dx,float dy,int slop,float d,long ms) {
        if (ms<16 || ms>80 || slop<=0 || !(d>0) || !Float.isFinite(dx+dy+d)) return false;
        // Slop guards the distance, not the velocity. The clock starts at
        // DOWN, so use the displacement over that same interval (px/ms).
        return dy>2*Math.abs(dx) && dy-slop>30*d && dy>ms;
    }

    // With just one MOVE, the tracker can still describe the slower first
    // segment on UP. Require a straight, accelerating finish as well as a
    // fast whole stroke. Never override a reversal or a sufficient estimate.
    static boolean lateAcceleration(float tracked,float peak,float dx,float dy,int slop,float d,
                                    long ms,float midX,float midY,long moveMs) {
        if (!(tracked>=0 && tracked<=1000) || peak!=dy ||
                !releaseOnly(dx,dy,slop,d,ms) || moveMs<8 || moveMs>=ms) return false;
        long tailMs=ms-moveMs;
        float tail=dy-midY;
        return tailMs>=8 && tailMs<=40 && midY>slop && midY>2*Math.abs(midX) &&
                tail>slop && tail>2*Math.abs(dx-midX) && tail>tailMs && tail*moveMs>midY*tailMs;
    }

    // No intermediate event at all: allow roughly one extra 60 Hz
    // interval, but only for a longer, very straight two-point pull.
    static boolean twoPoint(float dx,float dy,int slop,float d,long ms,boolean sparse) {
        if (releaseOnly(dx,dy,slop,d,ms)) return true;
        return sparse && ms>=16 && ms<=96 && slop>0 && d>0 && Float.isFinite(dx+dy+d) &&
                dy>4*Math.abs(dx) && dy-slop>32*d && dy>.80f*ms;
    }

    // Only prebuild for a deliberate drag. This is not an opening threshold.
    static boolean stageIcon(float travel,boolean normal,boolean releaseOnly) {
        return normal && !releaseOnly && travel>=.6f && travel<=1;
    }

    static boolean iconFits(float width,float height,int side) {
        // View uses a radius of min(24dp, 35% of the shorter edge).
        // Never replace a reduced glyph with a full-size buffer.
        return side>0 && Float.isFinite(width+height) && Math.min(width,height)*.7f>=side;
    }

    static boolean transfer(float phase,float opacity,float mix,boolean normal) {
        return normal && phase>0 && phase<=.55f && opacity>=.2f && opacity<=1 && mix==1;
    }

    static float surfaceTime(float elapsed,long stamp,long pulse) {
        return elapsed+Math.max(0,pulse-stamp)/1_000_000f;
    }

    // The tracker may still report a downward fling on UP after a
    // pullback. Use the real release position, including batched motion.
    static float releaseVelocity(float velocity,float peak,float dy,int slop) {
        return slop>0 && Float.isFinite(velocity+peak+dy) && peak-dy<=slop ? velocity : 0;
    }

    static boolean pullLaunch(float travel,float velocity,float d,boolean landscape,int width,int height) {
        if (!(d>0 && Float.isFinite(travel+velocity+d)) || width<=0 || height<=0) return false;
        float limit=pullLimit(landscape,d);
        if (travel>limit) return true;
        return velocity>1000 && bannerGrowth(bannerShift(travel,limit,width,height))>15*d;
    }

    static float pullOffset(float travel,float limit) {
        if (!(limit>0 && Float.isFinite(travel+limit))) return 0;
        float r=1-Math.max(0,Math.min(1,travel/limit));
        return limit*(1-r*r*r)/3;
    }

    // Keep the top anchored and avoid distorting very short rows.
    static float rowScale(float travel,float limit,int height) {
        return height<=0 ? 1 : 1+Math.min(.12f,pullOffset(travel,limit)/height);
    }

    // The screen span (not the trigger threshold) controls row resistance.
    // The top moves by half the resisted displacement. The card also
    // grows by the full displacement, measured from that moving top.
    static float bannerShift(float travel,float limit,int width,int height) {
        if (!(limit>0 && Float.isFinite(limit+travel)) || width<=0 || height<=0) return 0;
        return .5f*pullOffset(Math.min(travel,limit),height);
    }

    static float bannerGrowth(float shift) { return 2*shift; }
    static float bannerBottom(float shift) { return shift+bannerGrowth(shift); }

    // The return fades the whole indicator, including its minimum opacity.
    static float promptAlpha(float travel,float limit) {
        return .65f+.35f*bannerProgress(travel,limit);
    }

    static float promptSize(float preferred,float measured,float available) {
        if (!(preferred>0 && measured>0 && available>0 && Float.isFinite(preferred+measured+available)))
            return 0;
        return preferred*Math.min(1,available/measured);
    }

    static float bannerProgress(float travel,float limit) {
        return limit>0 && Float.isFinite(travel+limit) ? Math.max(0,Math.min(1,travel/limit)) : 0;
    }

    static float bannerIcon(float opacity) {
        return opacity>=.2f ? Math.min(1,opacity) : 0;
    }

    // Only accept a late icon while the cover is still becoming opaque.
    // The blend shares its frame clock, including any system animation scale.
    static boolean acceptIcon(float phase) {
        return phase>=0 && phase<=.4f;
    }

    static float iconMix(float arrival,float phase) {
        if (!acceptIcon(arrival) || !Float.isFinite(phase)) return 0;
        return smooth((phase-arrival)*5);
    }

    // Launch admission can reset the movement clock, but never the artwork.
    // Carry only the part actually drawn before release or a rebound catch.
    static final class IconFade {
        private float flight,arrival=-1,carried;
        private long last=-1;

        void advance(float elapsed) {
            if (Float.isFinite(elapsed)) flight=Math.max(flight,Math.min(1,elapsed/Reveal.TRAVEL));
        }

        boolean accepts() { return acceptIcon(flight); }
        boolean blending() { return arrival>=0; }
        void arrive(boolean visibleGlyph) { if (visibleGlyph) arrival=flight; }
        void pause() { last=-1; }

        void drag(long now,float scale) {
            if (!blending() || carried>=.2f) return;
            if (!(scale>0) || !Float.isFinite(scale)) carried=.2f;
            else if (last>=0 && now>last)
                carried=Math.min(.2f,carried+(now-last)/(Reveal.TRAVEL*scale));
            last=Math.max(last,now);
        }

        float mix() { return blending() ? iconMix(arrival,flight+carried) : 1; }
    }

    private static float smooth(float t) {
        if (t<=0) return 0;
        if (t>=1) return 1;
        return t*t*(3-2*t);
    }

    // Keep a fast fling continuous even when it is released before full coverage.
    static float coverAlpha(float start,float fraction) {
        return coverAlpha(start,fraction,null);
    }

    static float coverAlpha(float start,float fraction,Reveal reveal) {
        float f=bannerProgress(fraction,1);
        if (f<.4f) return 1-(1-start)*pullReturn(f/.4f);
        float u=(f-.4f)/.6f;
        // The shade can disappear a display interval before the last
        // submitted frame. Only after a matched commit, leave less of the
        // outgoing plate in that interval. Do not advance the exit clock.
        if (reveal!=null && reveal.joined) u+=.7f*u*(1-u);
        return 1-smooth(u);
    }

    // Limit a missed early draw, not the animation clock. Keep at most
    // 16% of the path outstanding, and pay it back before the nominal fade.
    // At normal 60 Hz the steepest cubic step is 19.2%.
    static float coverStep(float shown,float phase) {
        float ideal=1-pullReturn(phase);
        float debt=.16f*(1-smooth((phase-.25f)/.33f));
        return Math.max(ideal-debt,Math.min(ideal,shown+.235f));
    }

    // A cancelled banner has two clocks. The row returns to its own
    // position; the temporary cover fades independently of the row.
    static final class Rebound {
        private static final double RATE=2*Math.PI/.4;
        private static final double DECAY=RATE*.82;
        private static final double FREQ=Math.sqrt(RATE*RATE-DECAY*DECAY);
        static final int DURATION=282; // first zero, no upward excursion
        static final int FADE=150;

        // The prompt has a 65% floor on a fresh drag, but no floor during
        // rebound. Carry its last draw independently of the plate opacity.
        // Rejoin by distance, with no new animator or admission delay.
        static float prompt(float drawn,float travel,float limit,int slop) {
            if (!(drawn>=0 && drawn<=1 && limit>0 && slop>0 && Float.isFinite(travel+limit)))
                return promptAlpha(travel,limit);
            if (travel<=0) return drawn*Math.max(0,1+travel/slop);
            float floor=promptAlpha(0,limit);
            float blend=smooth(travel/Math.min(limit*.5f,3f*slop));
            float start=drawn+Math.max(0,floor-drawn)*blend;
            return start+(1-start)*bannerProgress(travel,limit);
        }

        // Only the drawing inherits a return in progress. Spend the residual
        // over the remaining range; reversing to DOWN must erase all of it.
        static float caught(float ordinary,float residual,float cap,float travel,int slop) {
            if (!(cap>0 && slop>0 && residual>0 && Float.isFinite(residual+cap+travel)) ||
                    ordinary>=cap || travel<=-slop) return ordinary;
            float left=Math.min(residual,cap);
            if (travel<0) left*=1+travel/slop;
            return Math.min(cap,ordinary+left*(1-ordinary/cap));
        }

        static float position(float ms) {
            if (!Float.isFinite(ms) || ms>=DURATION) return 0;
            if (ms<=0) return 1;
            double t=ms*.001;
            return (float)Math.max(0,Math.exp(-DECAY*t)*
                    (Math.cos(FREQ*t)+DECAY/FREQ*Math.sin(FREQ*t)));
        }

        static float opacity(float ms) {
            if (!Float.isFinite(ms) || ms>=FADE) return 0;
            return ms<=0 ? 1 : (float)(1-Math.sin(Math.PI*.5*ms/FADE));
        }

        // A fresh animator can repeat time zero on the next frame.
        // Keep system animation scaling authoritative when customized.
        static float elapsed(float fraction,long sinceRelease,boolean normal) {
            float ms=DURATION*fraction;
            return normal ? Math.min(DURATION,Math.max(ms,sinceRelease)) : ms;
        }
    }

    // Remaining displacement, continuous at release, zero velocity at rest.
    static float pullReturn(float elapsed) {
        if (!Float.isFinite(elapsed)) return 0;
        float left=1-Math.max(0,Math.min(1,elapsed));
        return left*left*left;
    }

    // Once a vertical scroll has won the stream it must never turn into a launch.
    static int sideDirection(float inward,float vertical,int slop) {
        if (!Float.isFinite(inward+vertical) || slop<=0 || inward < -slop) return -1;
        float dy=Math.abs(vertical);
        if (dy>slop && inward<=dy*1.4f) return -1;
        return inward>slop && inward>dy*1.4f ? 1 : 0;
    }
    static <C> boolean notification(boolean sameUser,int uid,int creator,boolean activity,
                                    boolean fullscreen,boolean summary,C context,
                                    HeaderPass<C,?> pass,java.util.function.Predicate<C> unlocked) {
        return sameUser && uid>=0 && uid==creator && activity &&
                !fullscreen && !summary &&
                (pass==null ? unlocked.test(context) : pass.display(context,unlocked));
    }

    static boolean openEdge(float dx,float dy,float density,int slop,long elapsed) {
        if (!(density>0 && slop>0 && elapsed>=0 && elapsed<=1200 &&
                Float.isFinite(dx) && Float.isFinite(dy))) return false;
        if (dx*dx+dy*dy<=slop*slop) return elapsed<500;
        return -dx>=Math.max(slop,18*density) && -dx>1.25f*Math.abs(dy);
    }

    static int edgeY(int height,int length) {
        return Math.max(0,Math.min(height-length,Math.round(.36f*height-length*.5f)));
    }

    static boolean drop(float travel,int threshold,float x,float y) {
        return threshold>0 && travel>=threshold && x>=0 && y>=0 && Float.isFinite(travel+x+y);
    }

    // Visual only: leave the first quarter quiet, then grow to the exact
    // launch rectangle. Reversing follows the same curve without a timer.
    static float sideReveal(float travel,int threshold) {
        if (threshold<=0 || !Float.isFinite(travel)) return 0;
        return smooth((travel/threshold*4-1)/3);
    }

    static int position(float pointer,int length,int low,int high) {
        return Math.max(low,Math.min(high-length,Math.round(pointer-length*.5f)));
    }

    static int span(int requested,int low,int high) {
        return Math.max(0,Math.min(requested,high-low));
    }
}
