package dev.e7g.padflow;

/** Shared by the standalone picker and Shell; must not link Xposed in the picker. */
final class HostProfile {
    private HostProfile() {}

    static boolean chiron(int sdk,String device) {
        return sdk==35 && "chiron".equals(device);
    }

    static boolean supported(int sdk,String device) {
        return sdk==37 || chiron(sdk,device);
    }

    static boolean phone() {
        return chiron(android.os.Build.VERSION.SDK_INT,android.os.Build.DEVICE);
    }

    // On Android 15 the corner resize WCT must carry bounds only. The
    // resize cover already has a layout-only path that needs no draw fence.
    static boolean watchResizeDraw(int sdk,boolean resizing) {
        return sdk==37 && resizing;
    }

    // Keep the old projection only on growth: a smaller crop could clip it.
    static boolean cornerGrowth(int left,int top,int w,int h,int x,int y,int width,int height,
                                float sx,float sy) {
        return w>0 && h>0 && y==top && (x==left || x+width==left+w) &&
                width>=w && height>=h && (width>w || height>h) &&
                Math.abs(w*sx-width)<=.5f && Math.abs(h*sy-height)<=.5f;
    }

    // A15 SyncTransactionQueue has a 5300 ms fallback of its own. Keep
    // one absolute deadline; never renew it when another WCT arrives.
    static final class GrowthWait {
        private final Object request,callback;
        private final long until;
        private boolean checked;

        GrowthWait(Object request,Object callback,long sent) {
            this.request=request;
            this.callback=callback;
            until=sent+5300;
        }

        long layoutDeadline(long now) { return Math.min(until,now+750); }

        long deadline(long now,Object active,Object head,Object wct,
                      java.util.List<?> callbacks,boolean armed) {
            if (checked) return 0;
            checked=true;
            if (!armed || now>=until || active==null || active!=head ||
                    wct!=request || request==null || callback==null || callbacks==null) return 0;
            for (int i=0;i<callbacks.size();i++)
                if (callbacks.get(i)==callback) return until;
            return 0;
        }
    }

    // Validate the A15 layout before hiding any control. A different
    // caption must keep all of its original affordances.
    static boolean phoneButton(int index,String name) {
        return switch (index) {
            case 0 -> "back_button".equals(name);
            case 2 -> "minimize_window".equals(name);
            case 3 -> "maximize_window".equals(name);
            case 4 -> "close_window".equals(name);
            default -> false;
        };
    }

    record PhoneTitle(int left,int width,int row) {
        static PhoneTitle fit(int span,int stride,float d) {
            return fit(span,stride,d,1);
        }
        // The caption belongs to the scaled task. The grip, reveal anchor
        // and menu plan use display pixels, not the original task bounds.
        static PhoneTitle fit(int span,int stride,float d,float zoom) {
            if (!(d>0 && d<=10 && zoom>0 && zoom<=1) ||
                    stride<32*d || stride>64*d || span<4*stride) return null;
            int visible=Math.round(span*zoom);
            int w=Math.min(visible,Math.round(76*d));
            if (w<Math.ceil(48*d)) return null;
            // The themed 42dp inset is rounded once; button margins are
            // rounded individually, so the stride can be one pixel larger.
            int h=Math.min(stride,Math.round(42*d));
            return new PhoneTitle((visible-w)/2,w,Math.max(Math.round(24*d),Math.round(h*zoom)));
        }
        float center() { return left+width*.5f; }
    }

    // Keep a drag target on both sides of the outline, without reserving
    // the stock 15dp strip over the window underneath. Corners are separate.
    static int phoneEdge(int outset,int dpi) {
        if (dpi<120 || dpi>640 || outset<=0) return outset;
        return Math.min(outset,Math.round(6f*dpi/160));
    }

    // Never suppress Shell's initial radius or carry ownership into a
    // replacement task, another user or an unrelated layout.
    static boolean ownsPhoneCurve(Object bound,Object incoming,int user,float applied,
                                  boolean visible,boolean sameBounds,boolean matchingCommit,boolean sameSurface) {
        return bound!=null && bound.equals(incoming) && user==0 && visible &&
                Float.isFinite(applied) && applied>0 && (sameBounds || matchingCommit) && sameSurface;
    }

    static boolean phoneOpen(int mode,boolean parent,int start,int end,int rotation) {
        return mode==1 && !parent && start>=0 && start<=3 && start==end && end==rotation;
    }

    record PhoneSpan(int top,int bottom) {}

    // Both edges must move in the same direction. Comparing titles alone
    // lets the larger task completely swallow the smaller one on refocus.
    static PhoneSpan cascade(int screen,int height,int top,int bottom,float density,int minimum) {
        int center=screen/2-height/2,margin=Math.round(32*density);
        if (top<0 || bottom<=top || bottom>screen || center<=margin)
            return new PhoneSpan(center,center+height);
        int gap=Math.round(60*density),end=screen-margin;
        int below=Math.max(center,Math.max(top+gap,bottom+gap-height));
        if (below+height<=end) return new PhoneSpan(below,below+height);
        int above=Math.min(center,Math.min(top-gap,bottom-gap-height));
        if (above>=margin) return new PhoneSpan(above,above+height);
        // Only shorten the arriving task if neither full-size order fits.
        // Prefer the older title to a bottom strip. Never shrink the peer.
        if (bottom+gap<=end && end-below>=minimum) return new PhoneSpan(below,end);
        if (top-gap>=margin && bottom-gap-margin>=minimum)
            return new PhoneSpan(margin,bottom-gap);
        // Oversized peer or restrictive app minimum: preserve launch size
        // and leave as much as possible of the older window accessible.
        int y=end-height-top>=bottom-margin-height ? end-height : margin;
        return new PhoneSpan(y,y+height);
    }

    static boolean phoneTarget(boolean early,String target) {
        return "HOME".equals(target) || (!early && ("RECENTS".equals(target) || "NEW_TASK".equals(target)));
    }

    // A short diagonal may end before the closing controller is attached.
    // Only a completed half turn can reverse the axes in a portrait swipe.
    // Leave early horizontal switches and longer Overview gestures alone.
    static boolean fastTurn(boolean early,String target,long duration,int from,int home) {
        return early && from==2 && home==0 && duration>0 && duration<=180 &&
                ("RECENTS".equals(target) || "NEW_TASK".equals(target));
    }

    // A paused end target can be reported even with a clean input path.
    // Check the whole stroke, not the last sample's velocity.
    static boolean straightAfterTurn(int from,float x,float bottom,float dx,float up,
                                     float width,float height,float d,long duration) {
        return from==2 && duration>0 && duration<=180 && d>0 && width>0 && height>width &&
                x>=width*.3f && x<=width*.7f && bottom>=0 && bottom<=32*d &&
                Math.abs(dx)<=28*d && Math.abs(dx)<=up*.16f &&
                up>=128*d && up<=height*.38f && up>=duration*d;
    }

    static boolean straightHome(boolean early,String target,int home) {
        return early && home==0 && ("RECENTS".equals(target) || "LAST_TASK".equals(target) ||
                "NEW_TASK".equals(target));
    }

    // A held finger can keep sending MOVE. Measure from a fixed point rather
    // than the previous sample so slow continuous scrolling is not a pause.
    static final class TurnHold {
        static final long DELAY=300;
        private long since=-1,last;
        private float anchorX,anchorUp,peak,across;
        private boolean done,interrupted;
        void clear() {
            since=-1;
            last=0;
            peak=across=0;
            done=interrupted=false;
        }
        void sample(float dx,float up,float originY,long elapsed) {
            if (done) return;
            if (elapsed<last || elapsed>1400 || !(originY>0) ||
                    !Float.isFinite(dx) || !Float.isFinite(up)) {
                done=true;
                return;
            }
            last=elapsed;
            // A second axis flip can arrive even after the controller binds.
            // A jump from the lower half to the far edge breaks continuity:
            // discard all hold credit, but don't poison the subsequent peak.
            if (elapsed<=250 && peak<=originY*.48f && up>=originY*.80f && up<=originY &&
                    Math.abs(dx)<=originY*.04f) {
                since=-1;
                interrupted=true;
                return;
            }
            peak=Math.max(peak,up);
            across=Math.max(across,Math.abs(dx));
            if (up<originY*.14f || up>originY*.48f || across>up*.16f ||
                    peak-up>originY*.01f) {
                since=-1;
                return;
            }
            float tolerance=originY/350;
            if (since<0 || Math.abs(dx-anchorX)>tolerance || Math.abs(up-anchorUp)>tolerance) {
                since=elapsed;
                anchorX=dx;
                anchorUp=up;
            }
        }
        boolean ready() {
            if (done || since<0 || last-since<DELAY) return false;
            done=true;
            return true;
        }
        boolean interrupted() { return interrupted; }
        boolean straight(float x,float bottom,float width,float height,float d) {
            return width>0 && height>width && d>0 && x>=width*.3f && x<=width*.7f &&
                    bottom>=0 && bottom<=32*d && across<=28*d && anchorUp>=128*d;
        }
    }

    static boolean reversedTurn(boolean early,String target,long duration,int from,int home,
                                int side,float vx,float vy) {
        return early && "LAST_TASK".equals(target) && from==2 && home==0 &&
                duration>0 && duration<=180 && (side==1 || side==-1) &&
                Float.isFinite(vy) && vy>0 && -side*vx>=vy*.30f && -side*vx<=vy;
    }

    static final class TurnPath {
        private float peak,across,left,right;
        void clear() { peak=across=left=right=0; }
        void move(float dx,float up,float originY,long elapsed) {
            // WM and the input surface can disagree for the first samples.
            // Ignore only the opposite-edge glitch, never an ordinary retreat.
            if (elapsed<=100 && up>=originY*.80f && up<=originY) return;
            peak=Math.max(peak,up);
            across=Math.max(across,Math.abs(dx));
            left=Math.max(left,-dx);
            right=Math.max(right,dx);
        }
        // Only called after the regular diagonal gate. Require real progress
        // on both axes before UP and reject an overshoot or change of side.
        int committedSide(float dx,float up,float d) {
            float slack=8*d;
            if (!(d>0 && up>=128*d && peak>=up*.70f && peak<=up+slack &&
                    across>=Math.abs(dx)*.70f && across<=Math.abs(dx)+slack)) return 0;
            if (dx<0 && right<=slack) return -1;
            return dx>0 && left<=slack ? 1 : 0;
        }
        boolean forward(float end,float density) {
            return peak-end<=8*density && across<=28*density && across<=end*.16f;
        }
    }

    record Footprint(int id,int left,int top,int right,int bottom) {
        boolean valid(int width,int height) {
            return id>=0 && left>=0 && top>=0 && left<right && top<bottom && right<=width && bottom<=height;
        }
        private boolean clear(int x,int y,int size) {
            return x>=right || x+size<=left || y>=bottom || y+size<=top;
        }
        // A square in the complement of two rectangles can slide up and
        // left until it touches its own edge or a blocking edge.
        boolean exposed(Footprint a,Footprint b,int size) {
            for (int xi=0;xi<3;xi++) {
                int x=xi==0 ? left : xi==1 ? a.right : b.right;
                if (x<left || x+size>right) continue;
                for (int yi=0;yi<3;yi++) {
                    int y=yi==0 ? top : yi==1 ? a.bottom : b.bottom;
                    if (y>=top && y+size<=bottom && a.clear(x,y,size) && b.clear(x,y,size)) return true;
                }
            }
            return false;
        }
    }

    // Same integer midpoint convention as the final activity launch, even
    // when the height is odd. The spring radius is in source buffer pixels.
    // A late first preview can already be hundreds of pixels from full size.
    // Limit the largest inset, not each edge independently: preserve aspect
    // ratio and the native direction. The clock, not MOVE count, pays it down.
    static final class PreviewLead {
        private long first=-1;
        private long drawing,budget;
        private float prior;
        void reset() { first=-1; prior=0; drawing=budget=0; }
        void skip() { first=-2; }
        boolean active() { return first!=-2; }
        boolean limited(long now) { return active() && first>=0 && drawing>0 && budget<now-first; }
        float fraction(long now,int width,int height,float x,float y,float scale,boolean selected) {
            return fraction(now,width,height,x,y,scale,selected,0);
        }
        float fraction(long now,int width,int height,float x,float y,float scale,boolean selected,long draw) {
            if (first==-2) return 1;
            float inset=Math.max(Math.max(x,y),Math.max(width*(1-scale)-x,height*(1-scale)-y));
            if (!(inset>0) || width<=0 || height<=width || !(scale>0 && scale<=1)) return 1;
            if (first<0) { first=now; drawing=draw; }
            long age=Math.max(0,now-first);
            if (age>=64) { skip(); return 1; }
            // A controller callback and next vsync can both write before
            // the same traversal. Do not spend two visual steps on it.
            // This does not change the 64 ms cutoff or delay a release.
            if (drawing>0 && draw>=drawing && draw<=now) {
                if (draw>drawing) {
                    budget=Math.max(budget,Math.min(age,budget+17));
                    drawing=draw;
                }
                age=budget;
            } else drawing=0; // No reliable root clock: use the original path.
            if (!selected) {
                prior=Math.max(prior,inset);
                return 1;
            }
            float limit=Math.max(prior,width*(.085f+age*.005f));
            return Math.min(1,limit/inset);
        }
    }

    record PhoneLanding(int left,int top,int right,int bottom,float density,int peer,int second) {
        PhoneLanding(int l,int t,int r,int b,float d,int peer) { this(l,t,r,b,d,peer,-1); }
        static PhoneLanding centered(int width,int height,float density) {
            if (width<=0 || height<=width || !Float.isFinite(density) || density<=0) return null;
            int w=DockCrop.taskWidth(width,density),h=DockCrop.taskHeight(height,density);
            if (w<=0 || h<=0) return null;
            int x=width/2-w/2,y=height/2-h/2;
            return new PhoneLanding(x,y,x+w,y+h,density,-1);
        }
        PhoneLanding beside(int screen,int task,int otherTop,int otherBottom,int minimum) {
            if (task<0 || peer>=0 || otherTop<0 || otherBottom<=otherTop || otherBottom>screen) return null;
            if (minimum>bottom-top) return null;
            var span=cascade(screen,bottom-top,otherTop,otherBottom,density,Math.max(minimum,right-left));
            if (Math.abs(span.top-otherTop)<Math.round(60*density)) return null;
            return new PhoneLanding(left,span.top,right,span.bottom,density,task);
        }
        // planLanding checks the actual peers. Both layouts keep the source
        // width, but third() can also move horizontally to expose both peers.
        boolean peerPreview(PhoneLanding source,int width,int height,int task) {
            if (peer<0 || task<0 || peer==task || source==null ||
                    !source.equals(centered(width,height,density)) ||
                    right-left!=source.right-source.left ||
                    bottom-top<right-left || bottom-top>source.bottom-source.top) return false;
            if (second==-1) return left==source.left && top>=0 && bottom<=height;
            if (second<=peer || task==second) return false;
            int pad=Math.round(6*density),margin=Math.round(32*density);
            return top>=margin && bottom<=height-margin && left>=pad && right<=width-pad &&
                    (left==source.left || left==pad || right==width-pad);
        }
        static boolean returned(int width,int height,float density,int minimum,
                                Footprint window,Footprint a,Footprint b) {
            var center=centered(width,height,density);
            if (center==null || a==null || !a.valid(width,height) || window==null ||
                    window.id==a.id || (b!=null && window.id==b.id)) return false;
            var goal=b==null ? center.beside(height,a.id,a.top,a.bottom,minimum)
                    : center.third(width,height,a,b,minimum);
            return goal!=null && goal.left==window.left && goal.top==window.top &&
                    goal.right==window.right && goal.bottom==window.bottom;
        }
        PhoneLanding third(int width,int height,Footprint a,Footprint b,int minimum) {
            if (peer>=0 || a==null || b==null || a.id==b.id ||
                    !a.valid(width,height) || !b.valid(width,height)) return null;
            int pad=Math.round(6*density),margin=Math.round(32*density);
            int gap=Math.round(60*density),touch=Math.round(54*density);
            int w=right-left,h=bottom-top;
            int low=Math.max(top,Math.max(a.top,b.top)+gap);
            int high=Math.min(top,Math.min(a.top,b.top)-gap);
            // Prefer preserving the normal size, then a reachable top strip.
            for (int pass=0;pass<4;pass++) {
                boolean lower=(pass&1)==0;
                int y=lower ? low : Math.max(margin,high);
                int end=Math.min(height-margin,y+h);
                if (!lower && high<margin)
                    end=Math.min(end,Math.min(a.bottom,b.bottom)-gap);
                if (end-y<Math.max(minimum,w) || (end-y==h)!=(pass<2)) continue;
                for (int side=0;side<3;side++) {
                    int x=side==0 ? left : side==1 ? width-w-pad : pad;
                    if (x<pad || x+w>width-pad) continue;
                    Footprint c=new Footprint(-1,x,y,x+w,end);
                    if (a.exposed(b,c,touch) && b.exposed(a,c,touch) && c.exposed(a,b,touch))
                        return new PhoneLanding(x,y,x+w,end,density,Math.min(a.id,b.id),Math.max(a.id,b.id));
                }
            }
            return null;
        }
        // The animation ends on the outgoing display. WM receives the
        // unrotated bounds; the existing buffer stays in display space.
        Footprint projected(int sourceWidth,int sourceHeight,int rotation) {
            if (rotation==0) return new Footprint(0,left,top,right,bottom);
            if (sourceWidth<=sourceHeight || left<0 || top<0 || right>sourceHeight ||
                    bottom>sourceWidth || left>=right || top>=bottom) return null;
            return switch (rotation) {
                case 1 -> new Footprint(0,top,sourceHeight-right,bottom,sourceHeight-left);
                case 3 -> new Footprint(0,sourceWidth-bottom,left,sourceWidth-top,right);
                default -> null;
            };
        }
        float radius(float w,float h) {
            if (!(w>0 && h>0 && Float.isFinite(w) && Float.isFinite(h))) return 0;
            float scale=Math.max((right-left)/w,(bottom-top)/h);
            return Math.min(.25f*Math.min(w,h),Math.round(18*density)/scale);
        }
        // Keep the first frame under Quickstep control. Reserve a frame
        // before END: the fling axes can otherwise stop short of the target.
        static float blend(long elapsed,int duration) {
            if (duration<=40 || elapsed<=20) return 0;
            if (elapsed>=duration-20) return 1;
            float t=(elapsed-20)/(float)(duration-40);
            return t*t*(3-2*t);
        }

        // With no live portrait preview the simulator's predicted Overview
        // thumbnail is not a valid source for a fast release. Never rewind
        // an existing upright preview. Keep the half-turn rule independent.
        boolean fromFull(boolean early,int from,int home,long gesture,float shift,int width,int height,
                         boolean previewed) {
            return early && (from==2 || from==0 && !previewed) && home==0 && gesture>0 && gesture<=180 &&
                    peer<0 && second<0 && shift>0 && Float.isFinite(shift) &&
                    height>width && left>0 && top>0 && right>left && bottom>top &&
                    Math.abs(width-right-left)<=1 && Math.abs(height-bottom-top)<=1;
        }
        static boolean fullCrop(float l,float t,float r,float b,int w,int h) {
            return w>0 && h>w && Math.abs(l)<.5f && Math.abs(t)<.5f &&
                    Math.abs(r-w)<.5f && Math.abs(b-h)<.5f;
        }
        // Some live cards already cross a side slightly before the diagonal
        // is recognized. Never accept a neighbouring thumbnail as the source.
        boolean preview(int w,int h,float l,float t,float r,float b) {
            float width=r-l,height=b-t;
            return peer<0 && second<0 && w>0 && h>w && left>0 && top>0 &&
                    Math.abs(w-left-right)<=1 && Math.abs(h-top-bottom)<=1 &&
                    width>=w*.4f && width<=w+.5f && height>=h*.4f && height<=h+.5f &&
                    l>=-w*.12f && r<=w*1.12f && t>=-.5f && b<=h+.5f &&
                    Math.abs(width/w-height/h)<.005f;
        }
        float previewScale(int w,int h,float sx,float sy,float x,float y) {
            if (!(sx>0 && sy>0 && Math.abs(sx-sy)<.001f) ||
                    !preview(w,h,x,y,x+sx*w,y+sy*h)) return 0;
            return Math.max(sx,(right-left)/(float)w);
        }
        // Before selection, keep the native scale, Y and in-bounds X.
        float edgeShift(int w,int h,float sx,float sy,float x,float y) {
            if (sx>1 || previewScale(w,h,sx,sy,x,y)==0) return 0;
            return previewOffset(x,sx,sx,w)-x;
        }
        static float previewOffset(float start,float before,float after,int length) {
            return Math.max(0,Math.min(length*(1-after),start+(before-after)*length*.5f));
        }
        // Once width stops shrinking, keeping the native center makes
        // both edges climb together, then reverse on the way to Home.
        // Give back part of the extra half-height, approaching the screen
        // midpoint without passing it or moving past the native top.
        static float previewTop(float y,float before,float after,int height) {
            float projected=previewOffset(y,before,after,height);
            float room=height*(1-after)*.5f-projected;
            float extra=y-projected;
            if (after<=before || room<=0 || extra<=0) return projected;
            return projected+room*extra/(room+extra);
        }
        // The first dynamic-animation tick writes its initial value. When
        // that exact preview was submitted earlier, use up to one 60 Hz
        // interval of its age. Keep the same end time, even after a stall.
        static int previewAge(long frame,long preview) {
            if (preview<=0 || frame<=preview || frame-preview>48) return 0;
            return (int)Math.min(frame-preview,16);
        }
        // When the controller arrived after UP the first spring tick would
        // otherwise just re-submit fullscreen. Credit only elapsed time,
        // capped at one 60 Hz interval. Never fast-forward a stale handoff.
        static int releaseAge(long frame,long up) {
            if (up<=0 || frame<=up || frame-up>180) return 0;
            return (int)Math.min(frame-up,16);
        }
        static float shrink(long elapsed,int duration) {
            if (elapsed<=0 || duration<=20) return 0;
            if (elapsed>=duration-20) return 1;
            float t=elapsed/(float)(duration-20);
            return t*t*(3-2*t);
        }

        // The ticket still expires at 120 ms. Issue it closer to END on
        // upright three-window returns, after more of the spring has run.
        int offerDelay(int duration,int rotation) {
            int lead=rotation==0 && second>=0 ? 20 : 48;
            return Math.max(0,duration-lead);
        }
    }

    static boolean returnRotation(int from,int home) {
        // Quickstep can return to its fixed upright Home during the gesture,
        // including from reverse portrait (same dimensions, different axes).
        return from>=0 && from<=3 && (from==home || home==0);
    }

    // A half turn can finish before Quickstep even starts the spring.
    // Never infer this from portrait dimensions: both axes would be reversed.
    static int landingRotation(int from,int home) {
        if (!returnRotation(from,home)) return -1;
        if (from==2) return home==0 ? 0 : -1;
        return from;
    }

    // Android 15 delays an outside freeform press by 50 ms. An earlier
    // receipt may win AFTER a newer title tap. Never wait on the tap or
    // retry an order: only a skipped one gets a single correction.
    static final class TitleOrder {
        private int owner=-1;
        private long down,interrupted=-1;
        private boolean tapped;

        void begin(int id,long time) {
            owner=id;
            down=time;
            interrupted=-1;
            tapped=false;
        }
        void cancel(int id) { if (owner==id) owner=-1; }
        void tap(int id,long time) {
            if (owner==id && down==time) tapped=true;
        }
        // Observe a delayed outside focus while the same finger is still
        // holding the title. This observation alone must never raise a task.
        void duringPress(int id,long now) {
            if (owner==id && !tapped && now>=down && now-down<50) interrupted=now;
        }
        boolean pendingPress(int id,long time) {
            return owner>=0 && owner==id && down==time && !tapped;
        }
        boolean release(int id,long time,long up,long now,int longPress) {
            if (!pendingPress(id,time)) return false;
            owner=-1;
            if (up<down || now<up || now-up>=50 || up-down>=longPress) return false;
            return now-down<50 || (interrupted>=down && interrupted<=up);
        }
        boolean loss(int id,long now) {
            if (owner<0 || owner!=id || !tapped) return false;
            owner=-1;
            return now>=down && now-down<50;
        }
    }

    static final class HomeRaise {
        private Object token;
        private int left,top,right,bottom;
        private long at;

        synchronized void sent(Object task,int l,int t,int r,int b,long now) {
            token=task;
            left=l; top=t; right=r; bottom=b;
            at=now;
        }

        synchronized boolean take(Object task,int l,int t,int r,int b,long now) {
            if (token==null) return false;
            if (now<at || now-at>1000) { token=null; return false; }
            if (!token.equals(task)) return false;
            token=null;
            return left==l && top==t && right==r && bottom==b;
        }
    }

    // A controller belongs to exactly one Quickstep animation. Do not keep
    // its task graph alive if the broadcast arrives after finishInner.
    static final class HomeTicket {
        private static final long TTL=120_000_000L;
        private java.lang.ref.WeakReference<Object> owner;
        private long newest;
        private Offer pending;
        record Offer(int task,int left,int top,int right,int bottom,int peer,int second,int rotation) {
            boolean matches(PhoneLanding expected) {
                return expected!=null && peer==expected.peer && second==expected.second &&
                        left==expected.left && top==expected.top &&
                        right==expected.right && bottom==expected.bottom;
            }
        }
        void offer(Object controller,long stamp,long now,int id,int l,int t,int r,int b,int peer) {
            offer(controller,stamp,now,id,l,t,r,b,peer,-1);
        }
        void offer(Object controller,long stamp,long now,int id,int l,int t,int r,int b,int peer,int second) {
            offer(controller,stamp,now,id,l,t,r,b,peer,second,0);
        }
        synchronized void offer(Object controller,long stamp,long now,int id,int l,int t,int r,int b,int peer,int second,int rotation) {
            if (rotation!=0 && rotation!=1 && rotation!=3) return;
            if (controller==null || stamp<=newest || stamp>now || now-stamp>TTL ||
                    second< -1 || second==id || (second>=0 && (peer<0 || second<=peer)) ||
                    id<0 || peer==id || peer< -1 || l<0 || t<0 || r<=l || b<=t) return;
            newest=stamp;
            owner=new java.lang.ref.WeakReference<>(controller);
            pending=new Offer(id,l,t,r,b,peer,second,rotation);
        }
        synchronized Offer take(Object controller,long now) {
            if (pending==null || controller==null || owner.get()!=controller) return null;
            Offer result=pending;
            pending=null;
            owner=null;
            return now>=newest && now-newest<=TTL ? result : null;
        }
    }

    // Issued after the Home animation, not at gesture start. The next
    // matching task consumes the hint even if its geometry has changed.
    static final class ReturnHint {
        private long newest;
        private volatile int task=-1;
        private int left,top,right,bottom;
        private static final long TTL_NS=350_000_000L;

        synchronized void receive(long stamp,long now,int id,int l,int t,int r,int b) {
            if (stamp<=0 || stamp>now || stamp<newest || now-stamp>TTL_NS) return;
            if (stamp==newest && id>=0) return;
            newest=stamp;
            task=id>=0 && l>=0 && t>=0 && r>l && b>t ? id : -1;
            left=l; top=t; right=r; bottom=b;
        }
        boolean active(long now) {
            if (task<0) return false;
            synchronized (this) {
                if (now<newest) return false;
                if (now-newest>TTL_NS) task=-1;
                return task>=0;
            }
        }
        synchronized boolean take(long now,int id,int l,int t,int r,int b) {
            if (!active(now) || id!=task) return false;
            task=-1;
            return left==l && top==t && right==r && bottom==b;
        }
    }

    // Time for the original Home spring, measured from the start of the
    // animation (not DOWN). A slow, deliberate drag keeps more of the arc.
    static int homeSpringMs(long gestureMs) {
        if (gestureMs<0 || gestureMs>650) return -1;
        return (int)Math.max(120,Math.min(230,60+gestureMs/2));
    }

    // Phone gesture navigation: leave the assistant corners, quick switch,
    // straight-up Home and long Overview holds to the launcher.
    static boolean diagonalDirection(float dx,float up) {
        float across=Math.abs(dx);
        return up>0 && across>=up*.39f && across<=up*.94f;
    }
    // Visual lead-in only. Never use projected travel to select or release.
    static boolean approachingDiagonal(float dx,float up,float d,long ms) {
        if (ms<=0 || ms>180 || !(d>0) || !diagonalDirection(dx,up)) return false;
        // The first native frame can arrive more than two vsyncs before
        // selection. Also arm on real half-travel at a pace that reaches
        // the gate within the fast gesture window. Keep the old 32 ms
        // allowance near its end. Neither path can select a window.
        float fraction=Math.max(.5f,ms/Math.max(180f,ms+32f));
        return Math.abs(dx)>=62*d*fraction && up>=104*d*fraction;
    }
    static boolean retracted(int rotation,float dx,float up,float d) {
        return rotation==0 && d>0 && Math.abs(dx)<=32*d && Math.abs(up)<=32*d;
    }
    static boolean diagonalPath(float startX,float bottom,float dx,float up,float width,float d,long ms) {
        return d>0 && width>0 && startX>=width*.21f && startX<=width*.79f &&
                bottom>=0 && bottom<=32*d && ms>=0 && ms<=650 &&
                diagonalDirection(dx,up);
    }
    static boolean diagonal(float startX,float bottom,float dx,float up,float width,float d,long ms) {
        return Math.abs(dx)>=62*d && up>=104*d && diagonalPath(startX,bottom,dx,up,width,d,ms);
    }

    static boolean retiredPicker(boolean sameOwner,boolean samePicker,boolean focused,
                                 boolean visible,boolean requested) {
        return sameOwner && samePicker && !focused && !visible && !requested;
    }

    // A tall landscape keyboard on chiron leaves 174 px above the IME.
    // Do not stack the search field on top of the only remaining row.
    static boolean beside(boolean side,int width,int height,int ime,int top,int row) {
        return !side && row>0 && ime>0 && top>=0 && width>height && height>0 &&
                width/row>=6 && (long)height-ime-top<3L*row;
    }
}
