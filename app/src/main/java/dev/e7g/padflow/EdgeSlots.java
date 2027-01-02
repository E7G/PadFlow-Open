package dev.e7g.padflow;

import java.util.ArrayList;

/** Compact destinations on one display. Reserve on release, not on animation completion. */
final class EdgeSlots {
    private final ArrayList<Motion> occupied=new ArrayList<>();
    private final MiniStack stack=new MiniStack();
    // Separate from compact reservations: a newly restored normal window
    // must already count while its surface is still growing.
    private final ArrayList<Motion> visible=new ArrayList<>();
    private final RestoreSpace restore=new RestoreSpace();
    private final FittedPair pair=new FittedPair();
    final OpenFocus openFocus=new OpenFocus();
    final ReopenPlacement reopen=new ReopenPlacement();
    private final VacantSpace vacant=new VacantSpace();
    final SideRail rail=new SideRail();
    Runnable railChanged;

    void refreshRail() {
        if (railChanged!=null) railChanged.run();
    }

    int railY(int width,int height,int user,int rotation,float density) {
        return rail.resolve(visible,width,height,user,rotation,density,imeTop);
    }

    boolean placeRail(int width,int height,int rotation,boolean left,int center) {
        return rail.place(visible,imeTop,width,height,rotation,left,center);
    }

    // Consume every pending compact projection. Only a pane on the
    // handle's current side needs to move the strip in its transaction.
    boolean followForRail(Motion m) {
        return m.followSlot() && rail.sharesEdge(m.slotRightEdge);
    }

    int railForKeyboard() { return rail.reflow(visible,imeTop); }

    void show(Motion m,boolean focused) {
        refreshRail();
        int i=visible.indexOf(m);
        if (i>=0) {
            if (!focused || i==visible.size()-1) return;
            visible.remove(i);
        }
        visible.add(m);
    }

    void hide(Motion m) {
        visible.remove(m);
        forget(m);
        refreshRail();
    }

    Motion normalPeer(Motion m) {
        for (int i=visible.size()-1;i>=0;i--) {
            Motion other=visible.get(i);
            if (other==m || other.mode!=Motion.Mode.NORMAL || !sameLayout(m,other) ||
                    m.displayWidth!=other.displayWidth || m.displayHeight!=other.displayHeight) continue;
            // Use the foremost eligible normal task only. Never displace
            // another task, or cascade through unrelated windows.
            return other;
        }
        return null;
    }

    Motion[] rotationFour(Motion front,Motion second) {
        if (imeTop!=Integer.MAX_VALUE || visible.size()!=4 ||
                visible.get(3)!=front || visible.get(2)!=second) return null;
        Motion[] order=new Motion[4];
        for (int i=0;i<4;i++) {
            Motion w=visible.get(3-i);
            if (w.mode!=Motion.Mode.NORMAL || w.slotUser!=front.slotUser ||
                    w.slotRotation!=front.slotRotation ||
                    !sameLayout(w,front) || w.displayWidth!=front.displayWidth ||
                    w.displayHeight!=front.displayHeight) return null;
            order[i]=w;
        }
        return order;
    }

    LiveRotation.Home[] placeFour(LiveRotation.Hop[] hops,float density) {
        return vacant.rotateFour(hops,density,restore);
    }

    boolean rotationOrder(Motion front,Motion middle,Motion back) {
        return visible.size()==3 && visible.get(2)==front && visible.get(1)==middle &&
                visible.get(0)==back && front.slotUser==middle.slotUser && front.slotUser==back.slotUser &&
                sameLayout(front,middle) && sameLayout(front,back);
    }

    boolean avoidOnRestore(Motion m) {
        Motion peer=normalPeer(m);
        if (peer==null) return false;
        boolean moved=peer.planAround(m,restore);
        if (visible.size()>2 && imeTop==Integer.MAX_VALUE)
            moved|=vacant.refine(visible,m,restore,Math.round(m.w*m.scale),Math.round(m.h*m.scale),false);
        if (!moved || (restore.x==Math.round(m.x) && restore.y==Math.round(m.y))) return false;
        m.x=restore.x; m.y=restore.y;
        m.fit.clearClamp();
        return true;
    }

    void refineInstance(Motion source,RestoreSpace space,int width,int height) {
        if (visible.size()>1 && imeTop==Integer.MAX_VALUE)
            vacant.refine(visible,source,space,width,height,true);
    }

    boolean avoidThird(Motion front,Motion middle,Motion back,long now) {
        if (imeTop!=Integer.MAX_VALUE || !rotationOrder(front,middle,back) ||
                front.slotRotation!=middle.slotRotation || front.slotRotation!=back.slotRotation ||
                !front.atHome() || !middle.atHome() || !back.atHome()) return false;
        return avoidGroup(front,3,now);
    }

    boolean avoidGroup(Motion front,int count,long now) {
        if (count<3 || count>4 || imeTop!=Integer.MAX_VALUE || visible.size()!=count ||
                visible.get(count-1)!=front) return false;
        for (int i=0;i<count;i++) {
            Motion w=visible.get(i);
            if (!w.atHome() || w.mode!=Motion.Mode.NORMAL || !sameLayout(w,front) ||
                    w.slotUser!=front.slotUser || w.slotRotation!=front.slotRotation ||
                    w.displayWidth!=front.displayWidth || w.displayHeight!=front.displayHeight) return false;
        }
        return vacant.openGroup(visible,front,restore,now);
    }

    boolean avoidNewWindow(Motion front,Motion peer,long now) {
        if (peer==null || imeTop!=Integer.MAX_VALUE || !front.atHome() || !peer.atHome() ||
                peer.slotUser!=front.slotUser || peer.slotRotation!=front.slotRotation ||
                peer!=normalPeer(front)) return false;
        if (front.fit.active() || peer.fit.active()) {
            if (visible.size()!=2 || !visible.contains(front)) return false;
            if (pair.separate(front,peer,now)) return true;
        }
        boolean shifted=front.planAround(peer,restore);
        // A centred launch can leave two strips narrower than the old task
        // even though both bodies fit together. Don't displace the new task
        // if moving its peer alone would already suffice.
        if (visible.size()==2 && visible.contains(front) && !front.fit.active() && !peer.fit.active() &&
                restore.x<front.x+front.finalWidth() && restore.x+peer.finalWidth()>front.x &&
                restore.y<front.y+front.finalHeight() && restore.y+peer.finalHeight()>front.y &&
                pair.separate(front,peer,now)) return true;
        return shifted && peer.slideTo(restore.x,restore.y,now);
    }

    private int imeTop=Integer.MAX_VALUE;

    // A projected landscape pair may clamp to nearly the same origin in
    // portrait. Only move the back window if its 76 x 24 dp handle is covered.
    boolean revealOnRotation(Motion back) {
        if (visible.size()!=2 || !visible.contains(back) || imeTop!=Integer.MAX_VALUE ||
                back.mode!=Motion.Mode.NORMAL ||
                back.animating() || back.scale!=1 || back.scaleX()!=1) return false;
        if (!back.fit.returningToNative() && back.x==back.homeX && back.y==back.homeY) return false;
        Motion front=normalPeer(back);
        if (front==null || front.slotUser!=back.slotUser || front.slotRotation!=back.slotRotation ||
                front.stableFront==null || !front.stableFront.getAsBoolean() ||
                !front.atHome() || back.fit.keepPhoneHomes(back,front) ||
                !covered(back,back.x,back.y,front)) return false;
        if (!front.planAround(back,restore) || covered(back,restore.x,restore.y,front)) return false;
        back.fit.rememberClamp(back);
        back.x=restore.x; back.y=restore.y;
        // Treat this as the original automatic clamp. Keep the landscape
        // fraction until the user actually moves the task.
        back.fit.expectClamp(restore.x,restore.y);
        return true;
    }

    private static boolean covered(Motion back,float x,float y,Motion front) {
        float center=x+back.w*.5f,half=Math.min(back.w,Math.round(76*back.density))*.5f;
        return center+half>front.x && center-half<front.x+front.finalWidth() &&
                y+Math.round(24*back.density)>front.y && y<front.y+front.finalHeight();
    }

    Runnable keyboardChanged;
    int keyboardTop() { return imeTop; }
    private boolean stacksDirty=true;

    // OPEN can outlast several frames of the landing. Preview only the
    // displaced prefix of a top-aligned column. Keep every real reservation
    // until the matching task actually docks. The chain is bottom first.
    java.util.function.Predicate<Room> driveColumn;
    static final class Room {
        final Motion peer;
        final float next;
        final Room above;
        boolean held,finished,landed,independent;
        Advance owner;
        private Runnable onFinish;

        boolean observe(Runnable signal) {
            if (finished || onFinish!=null || owner==null || signal==null) return false;
            onFinish=signal;
            return true;
        }

        void detach() { onFinish=null; }

        // Observers only enqueue work. Never reorder a task from inside
        // the layout or before the entire column has been resolved.
        void finish(boolean committed) {
            finished=true;
            landed=committed;
            Runnable signal=onFinish;
            detach();
            if (signal!=null) signal.run();
        }

        // The finger stopped a projected shift. A tap (unlike a drag)
        // rejoins the same column, never the old, still reserved slot.
        void releaseTap() {
            if (!finished && held && owner!=null) {
                held=false;
                peer.projectedY=next;
            }
        }

        Room(Motion peer,float next,Room above) {
            this.peer=peer; this.next=next; this.above=above;
        }
    }
    private Room room;
    private Motion arriving;

    // A positive, settled launcher release may precede onTaskAppeared.
    // Only lend the column; a matching organizer token must still adopt it.
    record Advance(int id,Object token,RecentLanding.Stage stage) {
        static final int HOLD=480;
    }
    private Advance advance,provisional;

    // Target choice and final settle belong to the same Shell transition.
    // No early hint alone may authorize a dock or restart a spring.
    boolean predictRoom(Advance hint,long now,boolean outgoingRail) {
        if (!advanceRoom(hint,now,outgoingRail,true)) return false;
        provisional=hint;
        return true;
    }

    Advance settleRoom(Advance hint,int side,long now) {
        if (hint==null || provisional!=hint || advance!=hint) return null;
        RecentLanding.Stage s=hint.stage;
        if (side!=s.side() || now<s.at() || now-s.at()>Advance.HOLD) {
            expireRoom(hint);
            return null;
        }
        provisional=null;
        return advance=new Advance(hint.id,hint.token,new RecentLanding.Stage(
                s.user(),s.rotation(),s.width(),s.height(),s.side(),now));
    }

    boolean advanceRoom(Advance hint,long now) { return advanceRoom(hint,now,false); }

    boolean advanceRoom(Advance hint,long now,boolean outgoingRail) {
        return advanceRoom(hint,now,outgoingRail,false);
    }

    private boolean advanceRoom(Advance hint,long now,boolean outgoingRail,boolean predicting) {
        if (hint==null || hint.id<0 || hint.token==null || hint.stage==null ||
                !DockLaunch.isCorner(hint.stage.side()) || room!=null) return false;
        advance=hint;
        try {
            return prepare(null,hint.stage,1.75f,now,outgoingRail,predicting);
        } finally {
            if (room==null) advance=null;
        }
    }

    void expireRoom(Advance hint) {
        if (hint!=null && hint==advance) rollback(null);
    }

    void revokeAdvance() { expireRoom(advance); }

    boolean adoptRoom(int id,Object token,Motion incoming,RecentLanding.Stage stage) {
        Advance hint=advance;
        if (hint==null) return false;
        if (provisional!=null || hint.id!=id || !hint.token.equals(token) || incoming.mode!=Motion.Mode.NORMAL ||
                incoming.density!=1.75f || !hint.stage.matches(stage.user(),stage.rotation(),
                stage.width(),stage.height(),stage.side(),stage.at())) {
            rollback(null);
            return false;
        }
        advance=null;
        arriving=incoming;
        return true;
    }

    boolean stageRoom(Motion incoming,RecentLanding.Stage stage,long now) {
        return incoming.mode==Motion.Mode.NORMAL && prepare(incoming,stage,incoming.density,now,false,false);
    }

    private boolean prepare(Motion incoming,RecentLanding.Stage stage,float density,long now,
                            boolean outgoingRail,boolean predicting) {
        int n=occupied.size();
        if (room!=null || imeTop!=Integer.MAX_VALUE || n==0 || visible.size()!=n) return false;
        Motion first=occupied.get(n-1);
        boolean right=stage.side()==1;
        float gap=6*first.density,top=first.top+2*gap;
        if (first.slotTop!=top) return false;
        float next=top;
        Room chain=null;
        for (int i=n-1;i>=0;i--) {
            Motion p=occupied.get(i);
            if (p==incoming || !visible.contains(p) || p.slotUser!=stage.user() ||
                    p.slotRotation!=stage.rotation() || p.slotRightEdge!=right ||
                    p.density!=density || p.w!=stage.width() || p.h!=stage.height() ||
                    p.displayWidth!=(stage.rotation()==1 ? 1920 : 1200) ||
                    p.displayHeight!=(stage.rotation()==1 ? 1200 : 1920) ||
                    !sameLayout(first,p) || p.slotScale!=first.slotScale ||
                    !p.miniTranslationOnly() || p.y!=p.slotTop || p.projectedY!=p.slotTop ||
                    p.projectedScale!=p.slotScale || p.slotScale!=p.scale || p.x!=p.projectedX)
                return false;
            // As in MiniStack.push, consume any gap before displacing a
            // lower neighbour. Never preview half a blocked column.
            float height=p.h*p.slotScale;
            next=next+height+gap;
            if (next<=p.slotTop+.01f) break;
            // Only the departing fullscreen task can lend its own strip.
            // A live handle farther down the edge need not delay this column.
            if (next+height>p.bottom-2*gap || (!outgoingRail && rail.blocksDescent(p,next)) ||
                    p.canShift==null || p.slotShifted==null ||
                    !p.canShift.getAsBoolean()) return false;
            chain=new Room(p,next,chain);
        }
        if (chain==null) return false;
        arriving=incoming;
        room=chain;
        for (Room r=chain;r!=null;r=r.above) r.peer.previewRoom(r.next,now,predicting);
        if (chain.above==null || driveColumn==null || !driveColumn.test(chain))
            for (Room r=chain;r!=null;r=r.above) r.peer.slotShifted.run();
        return true;
    }

    void cancelRoom(Motion incoming) {
        if (room!=null && incoming!=null && arriving==incoming) rollback(null);
    }

    private void rollback(Motion removed) {
        Room chain=room;
        provisional=null;
        advance=null;
        room=null;
        arriving=null;
        for (Room r=chain;r!=null;r=r.above) {
            r.finish(false);
            if (r.peer==removed) removed.projectedY=removed.slotTop;
            else if (!r.held) r.peer.returnToSlot();
        }
    }

    // Starting another TO_FRONT here would finish the incoming
    // recents animation before its owner can commit the new corner.
    Room borrow(Motion peer,long now) {
        Advance hint=advance;
        if (hint==null || now<hint.stage.at() || now-hint.stage.at()>Advance.HOLD) return null;
        for (Room r=room;r!=null;r=r.above) if (r.peer==peer && !r.held &&
                peer.mode==Motion.Mode.MINI && peer.slotUser==hint.stage.user() &&
                peer.slotRotation==hint.stage.rotation() && visible.contains(peer)) {
            r.owner=hint;
            return r;
        }
        return null;
    }

    // A grab owns just this pose. Its reservation and those of the other
    // peers still belong to the pending OPEN until the finger chooses a slot.
    void grabbed(Motion m) {
        for (Room r=room;r!=null;r=r.above) if (r.peer==m) {
            r.held=true;
            m.projectedY=m.slotTop;
            return;
        }
    }

    private void unstage(Motion m) {
        for (Room r=room;r!=null;r=r.above) if (r.peer==m) {
            rollback(m);
            return;
        }
    }

    private void resolveRoom(Motion m,boolean right,float requested,boolean active) {
        if (room==null) return;
        // A real drag of the lower peer can end before OPEN's finish
        // transaction. If its new slot clears even the projected upper
        // peer, release only that loan. Reversing the whole column here
        // makes the animating upper peer block the incoming corner.
        if (active && m==room.peer && room.held && room.owner!=null &&
                arriving!=null && room.above!=null && room.above.above==null &&
                occupied.size()==2 && occupied.get(0)==m && occupied.get(1)==room.above.peer &&
                m.mode==Motion.Mode.MINI && right==m.slotRightEdge && m.scale==m.slotScale &&
                requested>=room.next && imeTop==Integer.MAX_VALUE &&
                !rail.blocksDescent(m,requested)) {
            Room lower=room,upper=room.above;
            Motion p=upper.peer;
            if (!upper.held && p.mode==Motion.Mode.MINI && p.projectedY==upper.next &&
                    p.slotUser==m.slotUser && p.slotRotation==m.slotRotation &&
                    p.slotRightEdge==right && sameLayout(m,p) && !rail.blocksDescent(p,upper.next) &&
                    requested>=upper.next+p.h*p.slotScale+spacing(p,m)) {
                room=upper;
                lower.independent=true;
                lower.finish(false);
                return;
            }
        }
        if (!active || m!=arriving || m.mode!=Motion.Mode.MINI) {
            rollback(m);
            return;
        }
        // Validate all peers before committing any. The ordering is unchanged.
        for (Room r=room;r!=null;r=r.above) {
            Motion p=r.peer;
            if (p.slotRightEdge!=right || p.slotUser!=m.slotUser ||
                    p.slotRotation!=m.slotRotation || !sameLayout(p,m) ||
                    p.displayWidth!=m.displayWidth || p.displayHeight!=m.displayHeight ||
                    p.w!=m.w || p.h!=m.h || m.scale!=p.slotScale ||
                    (r.above==null && requested!=p.slotTop) ||
                    p.projectedY!=(r.held ? p.slotTop : r.next) ||
                    rail.blocksDescent(p,r.next)) {
                rollback(null);
                return;
            }
        }
        for (Room r=room;r!=null;r=r.above) {
            r.peer.shiftMini(r.next);
            r.finish(true);
        }
        room=null;
        arriving=null;
    }

    void forget(Motion m) {
        unstage(m);
        cancelRoom(m);
        if (occupied.remove(m)) {
            stacksDirty=true;
            if (imeTop!=Integer.MAX_VALUE) project(null);
            refreshRail();
        }
    }

    void keyboard(int top) {
        if (imeTop==top) return;
        if (room!=null) rollback(null);
        imeTop=top;
        project(null,keyboardChanged==null);
        if (keyboardChanged!=null) keyboardChanged.run();
    }

    float movableBottom(Motion m) {
        if (imeTop==Integer.MAX_VALUE || imeTop<=m.top) return m.bottom;
        // Shell reports display-space y, not a height to subtract from the
        // stable frame. Give up padding in a nearly closed viewport.
        float floor=imeTop-20f-(int)(7.5f*m.density);
        return Math.min(m.bottom,Math.max(floor,m.top+(imeTop-m.top)*.5f));
    }

    // Membership changes at dock/hide/layout time, not on every IME sample.
    // Cache indices (never task references) and a single height per stack.
    private void rebuildStacks() {
        for (int i=0;i<occupied.size();i++) {
            Motion m=occupied.get(i);
            m.slotBelow=-1;
            m.stackHeight=m.h*m.slotScale;
            for (int k=i-1;k>=0;k--) {
                Motion lower=occupied.get(k);
                if (lower.slotRightEdge!=m.slotRightEdge || !sameLayout(m,lower)) continue;
                m.slotBelow=k;
                m.stackHeight+=lower.stackHeight+spacing(m,lower);
                break;
            }
        }
        for (int i=occupied.size()-1;i>=0;i--) {
            Motion m=occupied.get(i);
            if (m.slotBelow>=0) occupied.get(m.slotBelow).stackHeight=m.stackHeight;
        }
        stacksDirty=false;
    }

    // Keep unoccluded reservations immutable. Work bottom-up, moving a
    // neighbour only if its usual position no longer fits. No per-tick list.
    private void project(Motion placing) { project(placing,true); }

    private void project(Motion placing,boolean notifyPanes) {
        if (stacksDirty && imeTop!=Integer.MAX_VALUE) rebuildStacks();
        for (int i=0;i<occupied.size();i++) {
            Motion m=occupied.get(i);
            float x=m.slotLeft,y=m.slotTop,s=m.slotScale;
            float floor=movableBottom(m);
            if (floor<m.bottom) {
                float ratio=Math.min(1,(floor-m.top)/m.stackHeight);
                s*=ratio;
                if (m.mode==Motion.Mode.TAB) x=m.bubble.x(m.left,m.right,m.slotRightEdge,m.h*s);
                else if (m.slotRightEdge && ratio<1) x=m.slotRight-m.w*s;
                if (m.slotBelow>=0) {
                    Motion below=occupied.get(m.slotBelow);
                    floor=Math.min(floor,below.projectedY-spacing(m,below)*ratio);
                }
                y=Math.max(m.top,Math.min(y,floor-m.h*s));
            }
            if (x==m.projectedX && y==m.projectedY && s==m.projectedScale) continue;
            m.projectedX=x; m.projectedY=y; m.projectedScale=s;
            m.projectionPending=m!=placing;
            if (notifyPanes && m!=placing && m.projectionChanged!=null) m.projectionChanged.run();
        }
    }

    static boolean sameLayout(Motion a,Motion b) {
        return a.left==b.left && a.top==b.top && a.right==b.right && a.bottom==b.bottom &&
                a.density==b.density;
    }

    private static float spacing(Motion a,Motion b) {
        return a.mode==Motion.Mode.TAB || b.mode==Motion.Mode.TAB ? a.bubble.space : a.density*6;
    }

    boolean place(Motion m,boolean right,float requested,float minY,float maxY,float gap,boolean active) {
        resolveRoom(m,right,requested,active);
        m.projectionPending=false;
        stacksDirty=true;
        occupied.remove(m);
        for (int side=0;side<2;side++,right=!right) {
            boolean bubble=m.mode==Motion.Mode.TAB;
            float height=m.h*m.scale, width=bubble ? height : m.w*m.scale;
            float x=bubble ? m.bubble.x(m.left,m.right,right,height) :
                    right ? m.right-width-gap : m.left+gap;
            float best=Float.POSITIVE_INFINITY, result=0;
            boolean reserve=rail.blocks(m,right,x,x+width) && imeTop==Integer.MAX_VALUE;
            float padding=m.bubble.space;
            // A rejected drop must not publish a speculative peer animation.
            // Only displace neighbours if this exact requested slot can win.
            if (side==0 && active && m.mode==Motion.Mode.MINI && imeTop==Integer.MAX_VALUE && !occupied.isEmpty() &&
                    requested>=minY && requested<=maxY &&
                    !(reserve && rail.overlaps(requested,height,padding)))
                stack.makeRoom(occupied,m,right,requested,rail);
            // The closest legal y is either the requested value or an obstacle edge.
            for (int k=reserve ? -3 : -1;k<occupied.size()*2;k++) {
                float candidate=requested;
                if (k==-3) candidate=rail.top-height-padding;
                if (k==-2) candidate=rail.bottom+padding;
                if (k>=0) {
                    Motion other=occupied.get(k/2);
                    if (!sameLayout(m,other)) continue;
                    float spacing=spacing(m,other);
                    candidate=k%2==0 ? other.slotTop-height-spacing : other.slotBottom+spacing;
                }
                if (candidate<minY || candidate>maxY || Math.abs(candidate-requested)>=best) continue;
                if (reserve && rail.overlaps(candidate,height,padding)) continue;
                boolean clear=true;
                for (int i=0;i<occupied.size();i++) {
                    Motion o=occupied.get(i);
                    // During rotation each task receives its replacement bounds
                    // separately. Do not collide with a stale portrait slot.
                    if (!sameLayout(m,o)) continue;
                    if (right!=o.slotRightEdge && (x+width<=o.slotLeft || x>=o.slotRight)) continue;
                    float spacing=spacing(m,o);
                    if (candidate+height+spacing>o.slotTop+.01f && candidate<o.slotBottom+spacing-.01f) {
                        clear=false; break;
                    }
                }
                if (clear) { best=Math.abs(candidate-requested); result=candidate; }
            }
            if (Float.isFinite(best)) {
                m.slotLeft=m.x=x; m.slotRight=x+width;
                m.slotTop=m.y=result; m.slotBottom=result+height;
                m.slotScale=m.scale; m.slotRightEdge=right;
                int i=0;
                while (i<occupied.size() && occupied.get(i).slotTop>result) i++;
                occupied.add(i,m);
                refreshRail();
                if (imeTop!=Integer.MAX_VALUE) project(m);
                else {
                    m.projectedX=x; m.projectedY=result; m.projectedScale=m.scale;
                }
                return true;
            }
        }
        if (imeTop!=Integer.MAX_VALUE) project(null);
        return false;
    }
}
