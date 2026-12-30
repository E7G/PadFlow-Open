package dev.e7g.padflow;

/** Same monotonic clock in the icon preview and the launcher's window animator.
 * No application identity, views or callbacks travel with the geometry. */
final class SideTap {
    static final int MS=280, FRAME_LIMIT=72;
    private static final int PAIR_TRAVEL_MS=136;
    // One generic background per panel. Never store the icon, a View or
    // a Surface. Rendering and disposal happen outside the lock.
    static final class Plate<T> {
        private boolean closed;
        private T value;
        private int w,h,stroke,radius;

        synchronized boolean offer(int width,int height,int line,int corner,T item) {
            if (closed || value!=null || item==null) return false;
            w=width; h=height; stroke=line; radius=corner;
            value=item;
            return true;
        }

        synchronized T take(int width,int height,int line,int corner) {
            if (closed) return null;
            closed=true;
            if (width!=w || height!=h || line!=stroke || corner!=radius) return null;
            return discard();
        }

        synchronized T discard() {
            closed=true;
            T item=value;
            value=null;
            return item;
        }
    }

    static final class Paint {
        private int w,h,size,px,py;
        float x,y,scale,u,v,child,alpha,iconAlpha;

        static boolean supported(int w,int h,int size,float speed) {
            return speed==1 && size>0 && size<=256 && size<=Math.min(w,h) &&
                    (long)w*h<=1_048_576;
        }

        void init(int w,int h,int size,int px,int py) {
            this.w=w; this.h=h; this.size=size; this.px=px; this.py=py;
        }

        private static float opacity(long age,int duration) {
            if (age<=0 || duration<=0) return 1;
            if (age>=duration) return 0;
            return (float)(.5+.5*Math.cos(Math.PI*age/duration));
        }

        void place(SideTap tap,float left,float top,float progress,long age,int duration) {
            scale=tap.scale+(1-tap.scale)*progress;
            x=tap.x+(left-tap.x)*progress-px;
            y=tap.y+(top-tap.y)*progress-py;
            // The icon inherits both scale and opacity. Express its desired
            // on-screen size and earlier fade relative to the parent.
            float first=tap.scale*Math.min(w,h);
            child=(first+(size-first)*progress)/(size*scale);
            u=(w-size*child)*.5f;
            v=(h-size*child)*.5f;
            alpha=opacity(age,duration);
            iconAlpha=alpha>0 ? Math.min(1,opacity(age,100)/alpha) : 0;
        }
    }

    // A matched host can take over once. An animator may seek or repeat a
    // timestamp; neither case should bring a faded decoration back.
    static final class Join {
        private long first=-1,age;
        private int duration;
        boolean advance(float progress,long now,long total) {
            if (now<0 || total<100 || !(progress>=0 && progress<=1)) return false;
            if (first<0) {
                first=now;
                duration=(int)Math.min(112,total);
            }
            age=Math.max(age,now-first);
            return age<duration;
        }
        void place(Paint pose,SideTap tap,float x,float y,float progress) {
            pose.place(tap,x,y,progress,age,duration);
        }
    }

    // Display geometry only. Neither the return nor a new catch can
    // contribute distance to the actual drop test.
    static final class Drag {
        static final int RETURN_MS=156;
        float x,y,amount,shift;
        private float heldX,heldY,heldAmount,heldShift;
        private void remember() {
            heldX=x; heldY=y; heldAmount=amount; heldShift=shift;
        }
        void release() { remember(); }
        void retract(float fraction,float downX,float downY) {
            float f=Float.isFinite(fraction) ? Math.max(0,Math.min(1,fraction)) : 1;
            float left=(1-f)*(1-f)*(1+2*f);
            amount=heldAmount*left;
            shift=heldShift*left;
            x=downX+(heldX-downX)*left;
            y=downY+(heldY-downY)*left;
        }
        void catchAt() { remember(); }
        void track(float px,float py,float travel,int threshold,int slop,int limit) {
            float p=EntryPolicy.sideReveal(travel,threshold);
            float s=Math.min(limit,.4f*Math.max(0,travel));
            if (heldAmount>0 && travel>0 && travel<threshold) {
                float t=Math.max(0,Math.min(1,(travel-slop)/(float)Math.max(1,threshold-slop)));
                float remaining=(1-t)*(1-t)*Math.min(1,travel/Math.max(1,slop));
                x=px+(heldX-px)*remaining;
                y=py+(heldY-py)*remaining;
                amount=p+Math.max(0,heldAmount-p)*remaining;
                shift=s+Math.max(0,heldShift-s)*remaining;
            } else {
                heldAmount=0;
                x=px; y=py; amount=p; shift=s;
            }
        }
        // The hand stays pinned even when the target is clamped to the
        // edge. Use a fixed top-left pivot to avoid rewriting it on MOVE.
        static float edge(float finger,int target,int length,float amount) {
            float pivot=Math.max(target,Math.min(target+length,finger));
            return pivot+(target-pivot)*amount;
        }
    }

    // One queue slot per recycled row. A cache hit invalidates the pending
    // miss, but its existing slot can still serve a newer miss before take().
    static final class Load<T> {
        private T next;
        private boolean queued;
        synchronized boolean bind(T miss) {
            next=miss;
            if (queued || miss==null) return false;
            queued=true;
            return true;
        }
        synchronized T take() {
            T result=next;
            next=null;
            queued=false;
            return result;
        }
    }
    // A wide clickable row can still be pressed after a long outward
    // swipe. Once the finger leaves tap slop the row cannot click again
    // until a fresh DOWN, even if it comes back to the origin.
    static final class Contact {
        private int pointer=-1;
        private float x,y;
        private long pressed=-1;
        static final int WARM_AFTER=12;

        void begin(int id,float left,float top) { begin(id,left,top,-1); }
        void begin(int id,float left,float top,long down) {
            pressed=down;
            pointer=Float.isFinite(left) && Float.isFinite(top) ? id : -1;
            x=left; y=top;
        }
        // Geometry refresh can outlive a gesture. A different DOWN (even
        // from the same pointer) and a return from scrolling are not taps.
        boolean mayWarm(long down,long now) {
            return pointer>=0 && down>=0 && pressed==down && now>=down &&
                    now-down>=WARM_AFTER && now-down<=40;
        }
        void cancel() { pointer=-1; }
        boolean within(int id,int pointers,float left,float top,int slop) {
            float dx=left-x,dy=top-y;
            if (pointer<0 || id!=pointer || pointers!=1 || slop<=0 ||
                    !(dx*dx+dy*dy<=(float)slop*slop)) cancel();
            return pointer>=0;
        }
    }

    // Single gesture, local only. A warm upload is not a launch. It can
    // leave the slot solely during dispatch of its matching row UP.
    static final class Press {
        static final int LIMIT=180;
        private final long down;
        private final Object row,icon,host;
        private boolean released,done;

        Press(long down,Object row,Object icon,Object host) {
            this.down=down;
            this.row=row;
            this.icon=icon;
            this.host=host;
        }

        void release(long time,Object source) {
            if (source!=row || time!=down || released) done=true;
            released=true;
        }

        boolean take(long now,Object source,Object artwork,Object parent) {
            if (done) return false;
            done=true;
            return released && down>=0 && now>=down && now-down<LIMIT &&
                    row!=null && row==source && icon!=null && icon==artwork &&
                    host!=null && host==parent;
        }
    }

    enum Start {
        HOST_FRAME, BUFFERS, READY;

        // A held upload is not proof of a frame. A centred launch has
        // no pre-existing popup and always needs its own first draw.
        static Start waitFor(boolean drawnHost,boolean layer,boolean uploaded) {
            if (!drawnHost || !layer) return HOST_FRAME;
            return uploaded ? READY : BUFFERS;
        }
    }

    // A frame or timer alone must never turn a gesture into a launch.

    static final class Gate {
        private boolean clicked,rendered,done;
        boolean confirmed() { return clicked; }
        boolean click() { clicked=true; return take(); }
        boolean frame() { rendered=true; return take(); }
        private boolean cancelled,restored;
        void cancel() { done=cancelled=true; }
        // A late buffer signal cannot mount fallback views a second time,
        // or after the row/icon which owns this tap has been rebound.
        boolean restore(Object original,Object bound) {
            if (!done || !clicked || !rendered || cancelled || restored) return false;
            restored=true;
            return original!=null && original==bound;
        }
        private boolean take() {
            if (done || !clicked || !rendered) return false;
            done=true;
            return true;
        }
    }
    static final String ICON="dev.e7g.padflow.side.icon", START="dev.e7g.padflow.side.start";
    final float x,y,scale;
    final boolean clearance;
    final long start;
    private final float speed;

    // A scrolled row may expose only a slice of its icon. Start the
    // undistorted emblem inside the visible intersection, never in the
    // search field or another row. A sliver still gets a normal click.
    static Path source(int x,int y,int size,int left,int top,int right,int bottom) {
        if (size<=0 || x>Integer.MAX_VALUE-size || y>Integer.MAX_VALUE-size) return null;
        int l=Math.max(x,left),t=Math.max(y,top);
        int r=Math.min(x+size,right),b=Math.min(y+size,bottom);
        if (r<=l || b<=t) return null;
        int side=Math.min(r-l,b-t);
        // Rect.centerX/Y use integer coordinates in both processes.
        // An even crop avoids a half-pixel excursion above the list.
        if (side<size) side&=~1;
        if (side*4L<size) return null;
        l+=(r-l-side)/2;
        t+=(b-t-side)/2;
        return new Path(l,t,l+side,t+side);
    }

    // Near the list boundary the row can still be a real click target
    // even though its icon has already scrolled away. Keep the same icon
    // column and inscribe a small anchor in the row's visible remainder.
    static Path rowSource(int x,int y,int size,int left,int top,int right,int bottom) {
        Path icon=source(x,y,size,left,top,right,bottom);
        if (icon!=null) return icon;
        if (size<=0 || left>x || (long)x+size>right || top>=bottom) return null;
        long height=(long)bottom-top;
        // Only for a vertically clipped row, not an arbitrary rectangle.
        if (height>=size) return null;
        // Clamp at the smallest even icon crop instead of suddenly
        // expanding to the full row height when it crosses the threshold.
        int side=(int)((size+7L)/8)*2;
        if (height<side) return null;
        int start=x+(size-side)/2,edge=y<top ? top : bottom-side;
        return new Path(start,edge,start+side,edge+side);
    }

    static SideTap from(int cx,int cy,int size,int width,int height,int sw,int sh,
                        long start,long now,float speed) {
        if (size<=0 || width<=size || height<=size || width>sw || height>sh ||
                cx<size/2f || cy<size/2f || cx>sw-size/2f || cy>sh-size/2f ||
                start<0 || now<start || now-start>SideArrival.WAIT_MS ||
                !(speed>0 && Float.isFinite(speed))) return null;
        float scale=(float)size/Math.min(width,height);
        float x=cx-width*scale*.5f,y=cy-height*scale*.5f;
        if (x<0 || y<0 || x+width*scale>sw || y+height*scale>sh) return null;
        return new SideTap(x,y,scale,start,speed,false);
    }

    private SideTap(float x,float y,float scale,long start,float speed,boolean clearance) {
        this.x=x; this.y=y; this.scale=scale; this.start=start; this.speed=speed;
        this.clearance=clearance;
    }

    // Only a same-side icon inside the destination pane can make room
    // by expanding a little less before the old task starts moving.
    SideTap forPair(int left,int width,int screen) {
        if (speed!=1 || clearance || width<=0 || width>screen/2 || left<0 || left>screen-width ||
                (left+width>screen/2 && left<screen-screen/2) ||
                x<left || x+width*scale>left+width) return this;
        return new SideTap(x,y,scale,start,speed,true);
    }

    // Keep the raw clock for scheduling. A slow launch must not let
    // the popup alone sweep all the way across the neighbouring task.
    float preview(float p) {
        return clearance ? .20f*p*(2-p) : p;
    }

    // Release the remaining travel on the host's actual bounds clock.
    // The first sample matches the popup; both ramps have zero end speed.
    float launch(float p,float u) {
        if (!clearance) return p;
        if (u<=0) return preview(p);
        if (u>=1) return 1;
        float base=preview(p);
        float blend=u<.25f ? (8f/3)*u*u : u>.75f ? 1-(8f/3)*(1-u)*(1-u) : (u-.125f)/.75f;
        return base+(1-base)*blend;
    }

    // Each edge, including the centred icon's, is affine in progress.
    // Only the two extrema need space in the popup. Round out for AA.
    record Path(int left,int top,int right,int bottom) {}
    // One bounded empty host for the predicted pane, never a whole-screen
    // overlay. The actual icon path must fit without another relayout.
    record Host(int rotation,int sw,int sh,int left,int top,int w,int h,Path box) {
        static Host reserve(int rotation,int sw,int sh,int left,int w,int h,boolean fromLeft) {
            if (rotation<0 || rotation>3 || sw<=sh || sh<=0 || w<=0 || h<=0 ||
                    w>sw/2 || h>sh || left<0 || left>sw-w ||
                    (fromLeft ? left+w>sw/2 : left<sw-sw/2)) return null;
            int top=sh/2-h/2;
            Path box=new Path(Math.max(0,left-2),Math.max(0,top-2),
                    (int)Math.min(sw,(long)left+w+2),(int)Math.min(sh,(long)top+h+2));
            if ((long)(box.right-box.left)*(box.bottom-box.top)>786432) return null;
            return new Host(rotation,sw,sh,left,top,w,h,box);
        }

        boolean matches(long[] hint,long now,int orientation) {
            return rotation==orientation && SideLanding.select(hint,now,orientation,sw,sh,w,h,-1,false)==left;
        }

        boolean fits(int orientation,int width,int height,int x,int y,int tw,int th,Path flight) {
            return rotation==orientation && sw==width && sh==height &&
                    left==x && top==y && w==tw && h==th && flight!=null &&
                    flight.left>=box.left && flight.top>=box.top &&
                    flight.right<=box.right && flight.bottom<=box.bottom &&
                    flight.left<=x && flight.top<=y && flight.right>=x+tw && flight.bottom>=y+th;
        }
    }

    Path path(int left,int top,int w,int h,int sw,int sh,int emblem) {
        if (left<0 || top<0 || w<=0 || h<=0 || left>sw-w || top>sh-h ||
                emblem<=0 || emblem>Math.min(w,h)) return null;
        return new Path(Math.max(0,Math.min(left,(int)Math.floor(x))-2),
                Math.max(0,Math.min(top,(int)Math.floor(y))-2),
                Math.min(sw,Math.max(left+w,(int)Math.ceil(x+w*scale))+2),
                Math.min(sh,Math.max(top+h,(int)Math.ceil(y+h*scale))+2));
    }

    // Start at rest, unlike a cubic ease-out. Normalize the spring to
    // the local flight duration, then land at rest without replaying its
    // start when the remote bounds animator joins partway through.
    private static final int JOIN_MS=100;
    private static final double END=CardOrigin.step(MS*.001);
    private static final double GAP=1-CardOrigin.step(JOIN_MS*.001)/END;
    private static final double SLOPE=CardOrigin.stepVelocity(JOIN_MS*.001)
            *((MS-JOIN_MS)*.001)/END;

    // The popup is already visible at phase zero when its worker gets
    // its first pulse. Sample within the next half-frame, tapering the
    // lead back to zero. Do not move the launcher's clock or the fade.
    long previewTime(long tick,boolean paired,float hz) {
        if (!canPrime(paired,hz) || tick<0) return tick;
        // A reserved callback can run after attach but carry a frame
        // timestamp just before the click. Use only the part of the same
        // half-frame that falls after the click, never an extra frame.
        long age=tick-start;
        if (age<=-8 || age>=144) return tick;
        return tick+Math.min(8,(144-age+17)/18);
    }

    // A late first wake samples the current position, never the missed one.
    // Stop before two refreshes; the first real advance always wins.
    static final int FIRST_MS=10, LAST_PRIME_MS=32;

    // Only one pending wake. Once the normal clock has advanced, allow
    // at most one bridge during the fast part of the paired flight.
    static final class PulseGap {
        private long due=-1;
        private boolean pending,used;

        // Only a *published* early prime can cover a missing first pulse.
        // Share the normal wake and its one-bridge budget. A regular pulse
        // replaces this deadline, without queuing another timer.
        long afterPrime(long age) {
            if (pending || used || age<FIRST_MS || age>LAST_PRIME_MS) return -1;
            pending=true;
            return due=age+17;
        }

        // Only after a real bridge, never after normal playback. A single
        // terminal check for two missing initial pulses, not a frame loop.
        static long lastWake(long age,boolean advanced) {
            return !advanced && age>=FIRST_MS+17 && age<=33 ? age+17 : -1;
        }

        static boolean lastDue(long at,long age,boolean advanced) {
            return !advanced && at>=FIRST_MS+34 && at<=50 && age>=at && age-at<=4;
        }

        long book(long age) {
            if (used || age<0 || age>86) { due=-1; return -1; }
            due=age+20;
            if (pending) return -1;
            pending=true;
            return due;
        }

        long wake(long age) {
            pending=false;
            if (used || due<0 || age<0 || age>110 || age>due+5) return -1;
            if (age<due) { pending=true; return due; }
            used=true;
            return 0;
        }
    }
    // Local flights can bridge a missing first tick too, but only a
    // paired flight needs the phase lead for the launcher handoff.
    boolean canStart(float hz) {
        return hz>=59 && hz<=61 && speed==1;
    }
    boolean canPrime(boolean paired,float hz) {
        return paired && canStart(hz);
    }
    boolean prime(long now,boolean advanced,boolean fading) {
        return !advanced && !fading && now>=start && now-start>=FIRST_MS && now-start<=LAST_PRIME_MS;
    }

    float progress(long now) {
        if (now<=start) return 0;
        double elapsed=(now-start)/(double)speed;
        if (elapsed>=MS) return 1;
        if (elapsed<JOIN_MS) return (float)(CardOrigin.step(elapsed*.001)/END);
        // Hermite in remaining time: match the spring's position and
        // derivative at the join, with zero residual and velocity at MS.
        double r=(MS-elapsed)/(MS-JOIN_MS);
        return (float)(1-r*r*(GAP*(3-2*r)-SLOPE*(1-r)));
    }

    // Only after the launcher has matched the exact pair and can update
    // both surfaces together. The CLOSE behind OPEN often lands during the
    // next drag. Fit the braking segment to the host's remaining crossfade
    // instead of scaling the whole spring, restarting it or clipping its end.
    record Landing(SideTap source,long at,long end,double gap,double slope) {
        // Leave eight display intervals for the paired host, even when
        // the popup clock is already braking. Do not stretch the fade.
        long boundsDuration(long now) {
            return source.clearance ? Math.max(PAIR_TRAVEL_MS,end-now) : end-now;
        }

        float progress(long tick) {
            if (tick<=at) return source.progress(tick);
            if (tick>=end) return 1;
            double r=(double)(end-tick)/(end-at);
            return (float)(1-r*r*(gap*(3-2*r)-slope*(1-r)));
        }
    }

    // The verified clover pair shares integer play time. Learn the 0..1
    // linear fade on a real interior sample before writing it alongside
    // geometry. Suppress only a subsequent, bit-identical redundant apply.
    static final class Opacity {
        private int previous=-1,pending=-1;
        private boolean matched,staged,disabled;
        void stop() { disabled=true; staged=false; }

        float stage(float fraction,long duration) {
            if (disabled) return -1;
            // AnimatorSet can seed each child twice before moving to
            // the next child. Never pair, merge or count the zero seeds.
            if (previous<0 && pending<0 && fraction==0) return -1;
            if (pending>=0 || duration<116 || duration>240 || !(fraction>=0 && fraction<=1)) {
                stop();
                return -1;
            }
            int ms=Math.round(fraction*duration);
            if (ms<previous || ms>=100 || fraction!=ms/(float)duration) {
                stop();
                return -1;
            }
            pending=ms;
            staged=matched && ms>previous;
            return staged ? ms/100f : -1;
        }

        boolean redundant(float actual) {
            if (disabled) return false;
            if (previous<0 && pending<0 && actual==0) return false;
            if (pending<0 || actual!=pending/100f) {
                stop();
                return false;
            }
            previous=pending;
            pending=-1;
            if (previous>0) matched=true;
            boolean skip=staged;
            staged=false;
            return skip;
        }
    }

    // ValueAnimator synchronously samples zero before its first pulse.
    // The next vsync can have the very same animation clock value. Leave
    // some travel for that pulse. The first sample can be followed by
    // several zero-fraction callbacks within the same millisecond.
    // Never forecast a position or shift the original deadline.
    static final class Transfer {
        private final Landing path;
        private long first=-1;
        private int samples;
        private int reserve;
        int reservedMs() { return reserve; }
        // Only the two provisional, zero-alpha startup writes can leave
        // the visible decoration on its existing local vsync clock.
        boolean localSeed(boolean matchedFade) { return matchedFade && reserve>0; }
        Transfer(Landing path) { this.path=path; }

        float progress(float fraction,long tick,long uptime) {
            if (first<0) {
                first=uptime;
                if (fraction==0 && tick>=0 && tick-path.source.start>=64 &&
                        path.end-tick>=100 && uptime>=tick && uptime-tick<=8) {
                    // The local worker already led its most recent pulse.
                    // A stale frame stamp needs less correction than a
                    // synchronous launch outside the frame callback.
                    reserve=10-(int)(uptime-tick);
                }
            }
            if (fraction>=1) {
                reserve=0;
                return 1;
            }
            if (reserve>0) {
                long age=uptime-first;
                // The two startup writes can latch together or separately.
                // The first sampled time is first-10 (tick minus its reserve).
                // On a second zero, cover at least half the distance from
                // that sample to the current clock, leaving travel for the
                // first pulse even if it repeats the same timestamp.
                if (++samples>2 || fraction!=0 || age<0 || age>=12 ||
                        tick>uptime || uptime-tick>8) reserve=0;
                else if (samples==2) {
                    int half=(int)(tick-(first-10))/2;
                    reserve=Math.min(half,Math.min(reserve,10-(int)(uptime-tick)));
                }
            }
            return path.source.launch(path.progress(tick-reserve),fraction);
        }
    }

    Landing landing(long now,float hz,long duration,long fade) {
        if (speed!=1 || !(hz>=59 && hz<=61) || fade!=100 || now<start ||
                now-start>=MS-116 || start>Long.MAX_VALUE-MS ||
                duration<116 || duration>MS || Math.abs(duration-(MS-(now-start)))>8) return null;
        long at=Math.max(start+JOIN_MS,now);
        long end=Math.max(start+240,now+116);
        if (end-now>=duration) return null;
        double r=(double)(start+MS-at)/(MS-JOIN_MS);
        double gap=r*r*(GAP*(3-2*r)-SLOPE*(1-r));
        // Derivative of the original Hermite polynomial, per millisecond.
        double velocity=r*(6*GAP*(1-r)-SLOPE*(2-3*r))/(MS-JOIN_MS);
        double slope=velocity*(end-at);
        // This cubic must decelerate monotonically all the way to rest.
        if (!(slope>=1.5*gap && slope<=3*gap)) return null;
        return new Landing(this,at,end,gap,slope);
    }

    // After the braking fit expires, keep its travel budget, not its
    // interpolator. A late host still has most of the pane left to open.
    long lateBoundsDuration(long now,float hz,long duration,long fade) {
        if (!clearance || !canStart(hz) || fade!=100 || now<start ||
                now-start<MS-116 || now-start>SideArrival.WAIT_MS ||
                duration<100 || duration>=PAIR_TRAVEL_MS ||
                Math.abs(duration-remaining(now))>8) return duration;
        return PAIR_TRAVEL_MS;
    }

    // Keep the original parallel opacity animator running to its own end.
    long remaining(long now) {
        return Math.max(100,MS-Math.round(Math.max(0,now-start)/speed));
    }
}
