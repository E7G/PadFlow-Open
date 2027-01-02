package dev.e7g.padflow;

/** Physical display coordinates. A single mutable state per task, no objects per sample. */
final class Motion {
    enum Mode { NORMAL, MINI, TAB }
    enum Grip { MOVE, LEFT, RIGHT, BAR }
    enum Action { NONE, CLOSE, FULL, COMMIT, MINIMIZE }
    static final int FREE = -1;
    final float density;
    float left, top, right, bottom, w, h;
    float x, y, scale = 1, homeX, homeY;
    private float startX, startY, startScale, targetX, targetY, targetScale;
    private long startNs, durationNs;
    private boolean tabPrimed;
    private long tabPulse,tabLead,tabSpan,tabSample;
    private float tabProgress;
    private static final long FRAME_60=16_666_667L, LINKED_MISS=10_400_000L;
    private Linked linked;
    private float minScale, resizeTarget, miniScale, miniBoundary;
    private final ResizeGrid grid;
    private final BottomPull pull=new BottomPull();
    private final BarCatch barCatch=new BarCatch();
    private boolean flexible,gridDrag,carrySize;
    private boolean projectedCorner;
    private float minWidth,minHeight,extraX,startExtra,targetExtra;
    private Grip resizeGrip;
    private float resizeMin,resizeMax,previewMin,previewMax,stretchCap;
    private Grip returning;
    private static final double STIFFNESS=2000, DECAY=.99*Math.sqrt(STIFFNESS);
    private static final double FREQ=Math.sqrt(STIFFNESS-DECAY*DECAY);
    private static final double END_RESPONSE=response(.21);
    private static final double TAP_OMEGA=2*Math.PI/.30, TAP_DECAY=.95*TAP_OMEGA;
    private static final double TAP_FREQ=Math.sqrt(TAP_OMEGA*TAP_OMEGA-TAP_DECAY*TAP_DECAY);
    private static final double TAP_END=response(.4,TAP_DECAY,TAP_FREQ);
    private float tapFraction=-1;
    private float roomFraction=-1;
    private enum RoomCurve { SPRING, WIDE, UPRIGHT }
    private RoomCurve roomCurve=RoomCurve.SPRING;
    private long roomPulse;
    private long tapPulse,tapSample;
    MiniTap.Launch tapLaunch;
    private record HeldTap(float x,float y,float scale,float extra,long elapsed,long duration) {}
    private HeldTap heldTap;
    // The peak slope of the normalized tap curve is below .161 per
    // 60 Hz pulse. Leave some jitter margin without replaying lost frames.
    private static final float TAP_STEP=.165f;
    private static final double REST_DISTANCE=.5*.75, REST_SPEED=REST_DISTANCE*1000/60;
    Mode mode = Mode.NORMAL;
    private final EdgeSlots slots;
    private final FlingPath flight;
    float displayWidth,displayHeight;
    private boolean departing,tabFromMini;
    final PinBubble bubble;
    final RotationFit fit=new RotationFit();
    final LiveRotation liveRotation=new LiveRotation();
    private final ReopenPlacement.Anchor compactHome=new ReopenPlacement.Anchor();
    final MoveLift lift=new MoveLift();
    private boolean dropping,caughtDrop;
    private float tabPull;
    float slotLeft,slotTop,slotRight,slotBottom,slotScale;
    boolean slotRightEdge;
    int slotBelow;
    float stackHeight;
    float projectedX,projectedY,projectedScale;
    boolean projectionPending;
    Runnable projectionChanged;
    int slotUser,slotRotation;
    java.util.function.BooleanSupplier canShift,stableFront;
    Runnable slotShifted,endRoom;
    private boolean edgeRight;
    private float edgeFraction,cornerShift;

    Motion(float density) { this(density,new EdgeSlots()); }
    Motion(float density,EdgeSlots slots) {
        this.density=density; this.slots=slots; flight=new FlingPath(density);
        bubble=new PinBubble(density);
        grid=new ResizeGrid(density);
    }
    // A hidden task releases its space, not its docking intent. sync() will
    // resolve a fresh destination on the current display when it reappears.
    void suspend() {
        compactHome.clear();
        fit.forgetPlacement();
        resetTransient();
        fit.clearClamp();
        slots.hide(this); durationNs=0; returning=null; departing=false;
        extraX=0; gridDrag=carrySize=false;
    }
    void hide() { suspend(); mode=Mode.NORMAL; bubble.snap(false); }

    boolean reserveCorner(int corner) {
        if (mode!=Mode.NORMAL || animating() || (corner!=0 && corner!=1)) return false;
        toMini(corner);
        return mode==Mode.MINI;
    }

    void sync(float l, float t, float r, float b, int width, int height, int px, int py) {
        sync(l,t,r,b,width,height,px,py,Math.min(r-l,b-t));
    }

    void sync(float l, float t, float r, float b, int width, int height, int px, int py,
              int screenWidth,int screenHeight) {
        displayWidth=screenWidth; displayHeight=screenHeight;
        layout(l,t,r,b,width,height,px,py,Math.min(screenWidth,screenHeight));
    }

    void sync(float l, float t, float r, float b, int width, int height, int px, int py,
              float displayShortSide) {
        displayWidth=r; displayHeight=b;
        layout(l,t,r,b,width,height,px,py,displayShortSide);
    }

    private void layout(float l,float t,float r,float b,int width,int height,int px,int py,
                        float displayShortSide) {
        departing=false;
        fit.sync(this,l,t,r,b,width,height,px,py,displayShortSide);
        resetTransient();
        left=l; top=t; right=r; bottom=b;
        w=width; h=height;
        extraX=0;
        gridDrag=carrySize=false;
        // OS 4 pad: the short side is from the full display, not the inset
        // work area. Keep space for docking even for ultrawide applications.
        float targetHeight=LiftDock.height(displayShortSide,displayShortSide,density);
        miniScale=Math.min(.78f,Math.min(targetHeight/h,
                Math.min((r-l)*.46f/w,(b-t)*.40f/h)));
        miniBoundary=(int)((miniScale+.1f*fit.ceiling)*w)/w;
        projectedCorner=fit.adjusted();
        limits(-1,-1,0);
        homeX=fit.x; homeY=fit.y;
        compactHome.layout(this);
        slots.show(this,false);
        if (mode == Mode.NORMAL) {
            x=homeX; y=homeY; scale=fit.zoom;
        } else rebindSlot();
        bubble.snap(mode==Mode.TAB);
        durationNs=0;
        returning=null;
    }

    // Shell reports per-task minima in physical px; its default fallback is dp.
    void limits(int minWidth,int minHeight,int defaultDp) {
        limits(minWidth,minHeight,defaultDp,false);
    }

    void limits(int minWidth,int minHeight,int defaultDp,boolean flexible) {
        float mw=minWidth>0 ? minWidth : Math.max(220,defaultDp)*density;
        float mh=minHeight>0 ? minHeight : Math.max(250,defaultDp)*density;
        this.minWidth=Math.max(180*density,mw);
        this.minHeight=Math.max(140*density,mh);
        this.flexible=flexible;
        minScale=Math.min(1,Math.max(mw/w,mh/h));
    }

    private static double response(double t) {
        return response(t,DECAY,FREQ);
    }

    private static double response(double t,double decay,double freq) {
        return 1-Math.exp(-decay*t)*(Math.cos(freq*t)+decay/freq*Math.sin(freq*t));
    }

    // Cubic compression with an initial slope of 13/25. Overpull is visual
    // only; the task manager must never receive an oversize or undersize rect.
    static float resistance(float excess,float range) {
        if (range<=0 || excess<=0) return 0;
        float q=Math.max(0,1-excess/range);
        return (13f/75f)*range*(1-q*q*q);
    }

    boolean canRegrab(Grip grip) {
        return animating() && (grip==Grip.LEFT || grip==Grip.RIGHT ||
                (grip==Grip.BAR && mode==Mode.NORMAL && visualMode()==Mode.NORMAL &&
                        !departing && targetScale>0 && targetScale+targetExtra>0));
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(value, max));
    }

    void discardHeldTap() {
        if (heldTap==null) return;
        heldTap=null;
        tapFraction=-1;
    }

    private void resetTransient() {
        tabPrimed=false;
        tapLaunch=null;
        roomFraction=-1;
        heldTap=null;
        tapFraction=-1;
        barCatch.clear();
        dropping=caughtDrop=false;
        lift.hold(1);
    }

    // A second drag can catch the return halfway. Split its visual scale
    // back out before storing the new origin; never multiply two lifts.
    void beginMove() { beginMove(false); }

    void beginMove(boolean commit) {
        if (!dropping || !animating() || mode!=Mode.NORMAL) {
            // A header DOWN pauses the previous action. A real drag starts
            // from the drawn frame; a tap still owes WM the landing bounds.
            boolean deferred=commit && mode==Mode.NORMAL && visualMode()==Mode.NORMAL &&
                    !departing && targetScale>0 && targetScale+targetExtra>0;
            begin();
            caughtDrop=deferred;
            if (deferred && (targetScale!=fit.zoom || targetExtra!=0)) carrySize=true;
            return;
        }
        float visible=scale;
        x+=w*(visible-fit.zoom)*.5f;
        scale=fit.zoom;
        dropping=false;
        begin();
        caughtDrop=true;
        lift.hold(visible/scale);
    }

    // Preserve only the clock and origin of an interrupted mini restore.
    // beginMove still arms a real drag at the visible pose, not the mini.
    void beginTitle(boolean commit) {
        if (!animating() || tapFraction<0 || mode!=Mode.NORMAL || visualMode()!=Mode.NORMAL ||
                departing || dropping || (!commit && (targetX!=homeX || targetY!=homeY ||
                targetScale!=fit.zoom || targetExtra!=0))) {
            beginMove(commit);
            return;
        }
        HeldTap hold=new HeldTap(startX,startY,startScale,startExtra,
                Math.max(0,tapPulse-startNs),durationNs);
        float fraction=tapFraction;
        beginMove(commit);
        heldTap=hold;
        tapFraction=fraction; // keep the matching buffer radius while stationary
    }

    boolean holdingTap() { return heldTap!=null; }

    Action resumeHeldTap(long now,boolean animate) {
        HeldTap hold=heldTap;
        if (hold==null) return null;
        heldTap=null;
        Action action=caughtDrop ? Action.COMMIT : Action.NONE;
        caughtDrop=false;
        startX=hold.x; startY=hold.y;
        startScale=hold.scale; startExtra=hold.extra;
        startNs=now-hold.elapsed;
        tapPulse=now;
        durationNs=hold.duration;
        if (!animate) step(Long.MAX_VALUE);
        return action;
    }

    boolean finishCaughtDrop(long now,boolean animate) {
        if (!caughtDrop) return false;
        boolean lifted=lift.factor>1;
        float left=lift.left(x,w*scaleX()),sx=scaleX()*lift.factor,sy=scale*lift.factor;
        resetTransient();
        float dx=targetX-left,dy=targetY-y;
        float error=Math.max(Math.max(Math.abs(dx),Math.abs(dy)),
                Math.max(Math.abs(dx+w*(targetScale+targetExtra-sx)),Math.abs(dy+h*(targetScale-sy))));
        if (animate && error>2) {
            // Smooth a large remaining slide instead of teleporting the
            // task to its menu. Continue with the existing vsync callback.
            startX=x=left; startY=y;
            startScale=scale=sy; startExtra=extraX=sx-sy;
            dropping=lifted;
            startNs=now;
            durationNs=error>48*density ? 160_000_000L : 80_000_000L;
        } else {
            x=targetX; y=targetY; scale=targetScale; extraX=targetExtra;
        }
        return true;
    }

    // The new gesture owns the old destination, not the stale WM rectangle.
    // Keep the displayed frame until the finger actually starts moving.
    void beginBar(boolean commit) {
        if (!canRegrab(Grip.BAR)) { begin(); return; }
        dropping=false;
        begin();
        startX=targetX; startY=targetY;
        startScale=targetScale; startExtra=targetExtra;
        barCatch.hold(commit,x-startX,y-startY,scale-startScale,extraX-startExtra);
    }

    void begin() {
        slots.grabbed(this);
        // A corner grab must never treat visual enlargement as a resize.
        if (dropping && animating()) step(Long.MAX_VALUE);
        resetTransient();
        fit.clearClamp();
        // A grab during restore belongs to the badge until it disappears.
        if (visualMode()==Mode.TAB) {
            if (mode!=Mode.TAB) slots.forget(this);
            mode=Mode.TAB;
            tabPull=0;
            bubble.begin();
        } else bubble.snap(false);
        departing=false;
        resizeGrip=null;
        gridDrag=false;
        resizeTarget=scale;
        returning=null;
        durationNs=0;
        startX=x; startY=y; startScale=scale;
        startExtra=extraX;
    }

    boolean beginVisibleResize(int pixels) {
        if (!flexible || pixels<=0 || pixels>=h || mode!=Mode.NORMAL ||
                w*fit.zoom<minWidth || h*fit.zoom<minHeight || w>2*h || h>2*w) return false;
        float sx=scaleX();
        scale=scale*pixels/h;
        extraX=sx-scale;
        return true;
    }

    // WM's minimum is for layout, not a lower bound on the visible
    // rectangle of a portrait buffer already fitted below that minimum.
    void phoneCorner() {
        projectedCorner=fit.adjusted() || (mode==Mode.NORMAL && fit.active() &&
                displayWidth>displayHeight && h>bottom-top && h>w &&
                (w*fit.zoom<minWidth || h*fit.zoom<minHeight));
    }

    boolean localDrop() {
        return mode==Mode.NORMAL && projectedCorner && fit.active() &&
                (fit.adjusted() || scale!=fit.zoom);
    }

    boolean placeLocal() {
        if (!localDrop() || animating() || gridDrag || extraX!=0 ||
                !(scale>=miniBoundary && scale<=fit.ceiling &&
                x>=left && y>=top && x+w*scale<=right+.5f && y+h*scale<=bottom+.5f)) return false;
        fit.place(this);
        carrySize=false;
        return true;
    }

    private void prepareResize(Grip grip) {
        resizeGrip=grip;
        float maxX=grip==Grip.LEFT ? startX+w*(startScale+startExtra)-left : right-startX;
        float maxY=bottom-(mode==Mode.MINI ? top : startY);
        boolean local=projectedCorner && mode==Mode.NORMAL;
        gridDrag=!local && flexible && mode==Mode.NORMAL &&
                grid.prepare(w*fit.zoom,h*fit.zoom,minWidth,minHeight,maxX,maxY,
                        miniScale/fit.zoom,Math.min(displayWidth,displayHeight));
        resizeMin=Math.min(fit.zoom,Math.max(minScale,miniBoundary));
        resizeMax=Math.max(fit.zoom,Math.min(maxX/w,maxY/h));
        if (local) {
            // Leave both bottom corners and at least 48dp of the middle
            // grip usable. Pulling past the mini threshold still docks.
            float controls=(2*CornerDrop.widthDp(displayHeight/density)+48)*density;
            resizeMin=Math.min(fit.zoom,Math.max(controls/w,miniBoundary));
            resizeMax=Math.min(resizeMax,fit.ceiling);
        }
        // Preview may pass the app minimum. On takeover, count any existing
        // overshoot against the budget, without compressing it a second time.
        float floor=mode==Mode.MINI ? miniScale : miniBoundary;
        previewMin=Math.min(floor,startScale);
        previewMax=Math.max(resizeMax,startScale);
        float used=Math.abs(startScale-clamp(startScale,floor,resizeMax));
        stretchCap=Math.max(0,32*density/Math.max(w,h)-used);
    }

    float titleX(float origin,float width,float dx) {
        float reach=Math.min(48*density,width);
        return clamp(origin+dx,left-width+reach,right-reach);
    }

    float titleY(float origin,float height,float dy) {
        return clamp(origin+dy,Math.min(top,origin),bottom-Math.min(36*density,height));
    }

    void drag(Grip grip, float dx, float dy) {
        if (!Float.isFinite(dx) || !Float.isFinite(dy)) return;
        discardHeldTap();
        caughtDrop=false;
        if (grip == Grip.MOVE) {
            if (mode==Mode.TAB) {
                bubble.step(false,0);
                scale=startScale;
                float width=w*scaleX(),height=h*scale;
                float exposed=Math.min(width,bubble.visible(height));
                x=clamp(startX+dx,left-width+exposed,right-exposed);
                y=clamp(startY+dy,Math.min(top,startY),bottom-height);
                return;
            }
            x=titleX(startX,w*scaleX(),dx);
            y=titleY(startY,h*scale,dy);
        } else if (grip == Grip.BAR) {
            if (barCatch.active) {
                float ratio=startExtra/startScale;
                pull.resolve(startX,startY,w*(1+ratio),h,startScale,miniScale,displayWidth,displayHeight,dx,dy);
                float residual=barCatch.weight(dx,dy,density);
                x=pull.x+barCatch.x*residual;
                y=pull.y+barCatch.y*residual;
                scale=pull.scale+barCatch.scale*residual;
                extraX=pull.scale*ratio+barCatch.extra*residual;
            } else {
                pull.resolve(startX,startY,w,h,fit.zoom,miniScale,displayWidth,displayHeight,dx,dy);
                scale=pull.scale; x=pull.x; y=pull.y;
            }
        } else {
            boolean fromLeft=grip==Grip.LEFT;
            if (resizeGrip!=grip) prepareResize(grip);
            if (gridDrag) {
                float sw=w*(startScale+startExtra),sh=h*startScale;
                grid.drag(sw+(fromLeft ? -dx : dx),sh+dy,sw,sh,w*fit.zoom,h*fit.zoom);
                scale=grid.height/h;
                extraX=grid.width/w-scale;
                x=fromLeft ? startX+sw-grid.width : startX;
                y=startY;
                return;
            }
            extraX=0;
            float sx=(fromLeft ? -dx : dx)/w, sy=dy/h;
            float dominant=Math.abs(sx)>Math.abs(sy) ? sx : sy;
            // Ignore small cross-axis jitter, blend opposing deltas through zero
            // instead of abruptly switching from shrinking to growing.
            if (sx*sy<0) {
                float ratio=Math.min(Math.abs(sx),Math.abs(sy))/Math.abs(dominant);
                if (ratio>.1f) dominant*=(1-ratio)/.9f;
            }
            float raw=startScale+dominant;
            float preview=clamp(raw,previewMin,previewMax);
            float excess=raw-preview;
            scale=excess==0 ? raw : preview+Math.copySign(
                    Math.min(resistance(Math.abs(excess),preview),stretchCap),excess);
            resizeTarget=clamp(raw,resizeMin,resizeMax);
            x=fromLeft ? startX+w*(startScale-scale) : startX;
            if (mode==Mode.MINI) x=clamp(x,left,right-w*scale);
            y=mode==Mode.MINI ? Math.max(top,Math.min(startY,bottom-h*scale)) : startY;
        }
    }

    boolean pinsOnRelease(float x,float y,float vx,float vy) {
        flight.resolve(x,y,vx,vy,displayWidth,displayHeight,false);
        return intentionalPin(x,vx,vy);
    }

    // High horizontal velocity alone can predict a crossing hundreds of
    // pixels away. A title swipe must approach the actual edge to stash.
    private boolean intentionalPin(float x,float vx,float vy) {
        if (!flight.pin) return false;
        // A compact window is already a reserved, visible surface.  Do not
        // turn an ordinary horizontal pass across its title area into a
        // hidden side tab merely because the velocity projection crosses an
        // edge.  Stashing is still available when the release is actually in
        // the outward edge corridor, in the same direction as the fling.
        if (mode==Mode.MINI) {
            float edge=Math.min(displayWidth*.18f,110*density);
            boolean outward=vx<0 ? x<=edge : x>=displayWidth-edge;
            return Math.abs(vx)>Math.abs(vy) && outward;
        }
        if (mode!=Mode.NORMAL) return flight.pin;
        float edge=Math.min(displayWidth*.12f,76*density);
        return Math.abs(vx)>Math.abs(vy) &&
                (vx<0 ? x<=edge : x>=displayWidth-edge);
    }

    int zone(float fx,float fy) {
        if (mode == Mode.TAB || !Float.isFinite(fx) || !Float.isFinite(fy)) return FREE;
        float dx=Math.min(Math.abs(fx-left),Math.abs(right-fx));
        float dy=Math.min(Math.abs(fy-top),Math.abs(bottom-fy));
        float radius=Math.min(108*density,.16f*Math.min(right-left,bottom-top));
        if (mode==Mode.NORMAL && dx*dx+dy*dy<=radius*radius) return nearest(fx,fy);
        if (dx<=28*density && dy>radius) return fx<(left+right)*.5f ? 4 : 5;
        return FREE;
    }

    private int nearest(float cx,float cy) {
        return (cx >= (left+right)*.5f ? 1 : 0) | (cy >= (top+bottom)*.5f ? 2 : 0);
    }

    boolean changingAspect() { return gridDrag && mode==Mode.NORMAL; }
    void submittedResize() { if (changingAspect()) grid.submitted(); }
    boolean resizeToMini() { return gridDrag ? grid.mini : scale<miniBoundary; }

    float bufferRadius(boolean resizing) {
        return bufferRadius(resizing,scale);
    }

    float bufferRadius(boolean resizing,float appliedY) {
        boolean mini=resizing ? resizeToMini() : mode==Mode.MINI;
        float pixels=Math.round((mini ? 12 : 18)*density);
        if (!resizing && tapFraction>=0) {
            float small=Math.round(12*density);
            pixels=small+(pixels-small)*tapFraction;
        }
        float sx=scaleX(),zoom=Math.max(scale,sx);
        float taskRadius=Math.min(.25f*Math.min(w,h),pixels/Math.max(.01f,zoom));
        return bubble.radius(taskRadius,w,h,sx,appliedY);
    }

    int resizeHint(Grip edge,float fx,float fy,float dx,float dy) {
        if (edge!=resizeGrip || (edge!=Grip.LEFT && edge!=Grip.RIGHT)) return FREE;
        if (CornerDrop.fullscreen(edge==Grip.LEFT,displayWidth,displayHeight,fx,fy,dx,dy,
                w*(startScale+startExtra),h*startScale,density)) return CornerDrop.FULL;
        if (resizeToMini()!=(mode==Mode.MINI)) return CornerDrop.SWITCH;
        return gridDrag ? grid.levels.hint : FREE;
    }

    boolean resizeTick(int previous,int next) {
        if (gridDrag && RatioLevels.isLevel(next) && previous!=CornerDrop.FULL && previous!=CornerDrop.SWITCH)
            return grid.levels.notifyChange(w/h,grid.width/grid.height);
        return CornerDrop.tick(previous,next);
    }

    boolean dockedRight() { return edgeRight; }

    // Hit-test in physical pixels, independent of the compact host's buffer size.
    Grip compactGrip(float u,float v) {
        if (mode!=Mode.MINI) return Grip.MOVE;
        float sw=Math.min(displayWidth,displayHeight)/density;
        float side=Math.min(CornerDrop.widthDp(sw)*density,.34f*w*scale);
        float rise=Math.min(CornerDrop.heightDp(sw)*density,.34f*h*scale);
        if (!(u>=0 && u<=1 && v>=0 && v<=1) || (1-v)*h*scale>rise) return Grip.MOVE;
        if (u*w*scale<=side) return Grip.LEFT;
        return (1-u)*w*scale<=side ? Grip.RIGHT : Grip.MOVE;
    }

    int barHint(float dx,float dy,float downY) {
        return barHint(dx,dy,downY,false);
    }

    private int barHint(float dx,float dy,float downY,boolean release) {
        if (BottomPull.vertical(dx,dy) &&
                BottomPull.full(right-left>bottom-top,bottom,downY,Math.round(dy),density))
            return CornerDrop.FULL;
        return nearMini(dx,dy,release) ? CornerDrop.SWITCH : FREE;
    }

    boolean nearMini(float dx,float dy) { return nearMini(dx,dy,false); }

    private boolean nearMini(float dx,float dy,boolean release) {
        int distance=Math.round(dy);
        if (distance>=0 || !BottomPull.vertical(dx,dy)) return false;
        float zoom=barCatch.active ? startScale : fit.zoom;
        float projected=(1-BottomPull.progress(distance,displayHeight))*zoom;
        float limit=Math.min(.90f*zoom,miniScale+.30f*zoom);
        return release ? projected<=limit : projected<limit;
    }

    private void rebindSlot() {
        scale=mode==Mode.MINI ? miniScale : tabScale();
        dock(edgeRight,edgeFraction,cornerShift*(h*scale+6*density),false);
    }

    private void dock(boolean atRight,float fraction,float shift,boolean active) {
        float gap=mode==Mode.MINI ? 12*density : 0;
        edgeRight=atRight;
        edgeFraction=clamp(fraction,0,1);
        float lo=top+gap, hi=bottom-gap-h*scale;
        if (mode==Mode.TAB) {
            float first=Math.max(top,bubble.margin);
            float last=Math.min(bottom,displayHeight-bubble.margin)-h*scale;
            if (first<=last) { lo=first; hi=last; }
        }
        float py=clamp(top+(bottom-top)*edgeFraction-h*scale*.5f,lo,hi);
        float requested=clamp(py+shift,lo,hi);
        if (!slots.place(this,atRight,requested,lo,hi,gap,active)) normal();
        else {
            edgeRight=slotRightEdge;
            rememberSlot(py,lo,hi);
            x=projectedX; y=projectedY; scale=projectedScale;
        }
    }

    // Preserve corner offsets in slot pitches and mid-edge drops in relative
    // display coordinates. Never derive these from an IME or animation frame.
    private void rememberSlot(float py,float lo,float hi) {
        cornerShift=0;
        if (Math.abs(slotTop-py)<=.01f || bottom<=top) return;
        if (py==lo || py==hi) {
            edgeFraction=py==lo ? 0 : 1;
            cornerShift=(slotTop-py)/(h*slotScale+6*density);
        } else edgeFraction=clamp((slotTop+h*slotScale*.5f-top)/(bottom-top),0,1);
    }

    // The pending peer shift owns only projectedY. Start the reverse
    // from the current visual position, not the proposed destination.
    void returnToSlot() {
        if (endRoom!=null) endRoom.run();
        roomFraction=-1;
        projectedY=slotTop;
        durationNs=0;
        slotShifted.run();
    }

    void previewRoom(float next,long now,boolean predicting) {
        roomCurve=!predicting ? RoomCurve.SPRING :
                slotRotation==0 ? RoomCurve.UPRIGHT : RoomCurve.WIDE;
        roomPulse=0;
        roomFraction=0;
        projectedY=next;
        resumeMini(now);
    }

    void shiftMini(float y) {
        float height=h*slotScale,lo=top+12*density,hi=bottom-12*density-height;
        slotTop=projectedY=y;
        slotBottom=y+height;
        rememberSlot(clamp(top+(bottom-top)*edgeFraction-height*.5f,lo,hi),lo,hi);
    }

    // Consume during frame/finish, never on a pointer drag or IME callback.
    // A pending landing keeps its original clock.
    // DOWN freezes the frame for a possible drag. If it turns out to be
    // a tap, don't jump to the dock while waiting for the second DOWN.
    void resumeMini(long now) {
        if (mode!=Mode.MINI || animating() || departing ||
                (x==projectedX && y==projectedY && scale==projectedScale && extraX==0)) return;
        startX=x; startY=y; startScale=scale; startExtra=extraX;
        targetX=projectedX; targetY=projectedY; targetScale=projectedScale; targetExtra=0;
        startNs=now;
        durationNs=MiniTap.WINDOW_MS*1_000_000L;
    }

    boolean followSlot() {
        if (mode==Mode.NORMAL || departing) return false;
        boolean changed=projectionPending;
        projectionPending=false;
        if (animating()) {
            targetX=projectedX; targetY=projectedY; targetScale=projectedScale;
        } else {
            x=projectedX; y=projectedY; scale=projectedScale;
        }
        return changed;
    }

    private void toMini(int corner) {
        toMini((corner&1)!=0,(corner&2)==0 ? 0 : 1);
    }

    private void toMini(boolean atRight,float fraction) {
        mode=Mode.MINI;
        scale=miniScale;
        dock(atRight,fraction,0,true);
    }

    private void toTab(boolean atRight,float fraction) {
        if (mode!=Mode.TAB) {
            tabFromMini=mode==Mode.MINI;
        }
        mode=Mode.TAB;
        scale=tabScale();
        dock(atRight,fraction,0,false);
    }

    private float tabScale() { return Math.min(bubble.size,Math.min(right-left,bottom-top))/h; }

    float scaleX() { return bubble.scaleX(w,h,scale)+extraX; }
    float downCenterX() { return startX+w*(startScale+startExtra)*.5f; }
    float downScaleY() { return startScale; }
    Mode visualMode() { return bubble.showing() ? Mode.TAB : mode; }

    private void restoreTab() {
        if (tabFromMini) toMini(edgeRight,edgeFraction);
        else normal();
    }

    boolean pullingTab(float fx) {
        return mode==Mode.TAB && bubble.preview(fx,displayWidth,h*startScale);
    }

    // Run after drag() on the same sample. Keep the input shield and original
    // reservation; preview the real surface without committing task bounds.
    boolean previewTab(float fx,float fy,boolean fast) {
        float side=h*startScale;
        if (!bubble.canPreview()) return pullingTab(fx);
        if (!fast) tabPull=bubble.pull(fx,displayWidth,side);
        if (tabPull<=0) return false;
        float desired=tabFromMini ? miniScale : fit.zoom;
        float endX=clamp(fx-w*desired*.5f,left,right-w*desired);
        float endY=clamp(fy-(tabFromMini?0:side*.5f)-h*desired*.5f,top,
                slots.movableBottom(this)-h*desired);
        bubble.step(false,tabPull);
        // Undo the square transform around the badge centre. Anchoring
        // the top left used to move the icon sideways and shrink it in
        // portrait before the user had even reached the preview.
        float widthAtUnit=w*bubble.scaleX(w,h,1);
        float base=Math.max(startScale,Math.min(desired,side/Math.min(widthAtUnit,h)));
        x+=(side-widthAtUnit*base)*.5f;
        y+=(side-h*base)*.5f;
        float grow=Math.max(0,(tabPull-.2f)*1.25f);
        scale=base+(desired-base)*grow;
        x+=(endX-x)*grow;
        y+=(endY-y)*grow;
        return true;
    }

    private Action releaseTab(float fx,float fy,float dx,float dy,float vx,float vy) {
        float side=h*startScale;
        bubble.release(fx,fy,startX+dx,startY+dy,side,vx,vy,displayWidth,displayHeight);
        if (bubble.edge) {
            toTab(bubble.right,(bubble.edgeY+side*.5f-top)/(bottom-top));
        } else if (tabFromMini) {
            toMini(bubble.centerX>displayWidth*.5f,(bubble.centerY-top)/(bottom-top));
        } else {
            normal();
            x=clamp(bubble.centerX-w*scale*.5f,left,right-w*scale);
            y=clamp(bubble.centerY-(side+h*scale)*.5f,top,slots.movableBottom(this)-h*scale);
            return Action.COMMIT;
        }
        return Action.NONE;
    }

    boolean departing() { return departing; }
    boolean canMinimize(boolean focused,boolean visible,boolean sameTask) {
        return departing && !animating() && mode==Mode.MINI && focused && visible && sameTask;
    }

    private void normal() {
        slots.forget(this);
        mode=Mode.NORMAL;
        scale=fit.zoom;
        x=homeX; y=homeY;
    }

    // Read my visual destination, not a transient animation or IME offset.
    // Only the restoring task changes. Its normal WCT acknowledgement
    // establishes the new home; cancelling before then keeps the old home.
    float finalX() { return animating() ? targetX : x; }
    float finalY() { return animating() ? targetY : y; }
    float finalWidth() { return w*(animating() ? targetScale+targetExtra : scaleX()); }
    float finalHeight() { return h*(animating() ? targetScale : scale); }

    void refineInstance(RestoreSpace space,int width,int height) {
        slots.refineInstance(this,space,width,height);
    }

    boolean planAround(Motion restored,RestoreSpace space) {
        float px=finalX(),py=finalY();
        return space.place(Math.round(left+restored.fit.inset),Math.round(top),
                Math.round(right-restored.fit.inset),Math.round(bottom),
                Math.round(restored.x),Math.round(restored.y),Math.round(restored.w*restored.scale),
                Math.round(restored.h*restored.scale),Math.round(px),Math.round(py),
                Math.round(px+finalWidth()),Math.round(py+finalHeight()),(int)(20*density));
    }

    // MOVE is expressed in physical display pixels even when the task is
    // projected. Only the exact resting matrix can skip the layout pass.
    // A move may catch a resize, a tab, or the last frame of a docking
    // animation. Only the settled mini transform is safe to reuse.
    boolean miniTranslationOnly() {
        return mode==Mode.MINI && visualMode()==Mode.MINI && !animating() && !departing &&
                !projectionPending && !gridDrag && !carrySize && !lift.rising() && lift.factor==1 &&
                scale>0 && scale==miniScale && scaleX()==scale && extraX==0;
    }

    boolean translationOnly() {
        return mode==Mode.NORMAL && visualMode()==Mode.NORMAL && !animating() &&
                scale>0 && scale==fit.zoom && extraX==0 && !gridDrag && !carrySize;
    }

    // Only a settled projection can lend Quickstep a stationary parent.
    // A square tab has two different scales; a normal 1:1 task needs none.
    boolean launcherProjection(Mode drawn,boolean transformed) {
        if (!transformed || drawn!=mode || departing || projectionPending ||
                lift.rising() || lift.factor!=1) return false;
        if (mode==Mode.TAB) return visualMode()==Mode.TAB && !animating() &&
                !gridDrag && !carrySize && extraX==0 && scale>0 && scaleX()>0 &&
                x==projectedX && y==projectedY && scale==projectedScale;
        if (mode==Mode.MINI) return miniTranslationOnly() &&
                x==projectedX && y==projectedY && scale==projectedScale;
        return mode==Mode.NORMAL && fit.active() && atHome() && scaleX()==scale;
    }

    // The aligned origin is temporary. Never reuse it over a lifted,
    // fitted, displaced or not-yet-submitted normal window.
    boolean switchPose(Mode drawn,boolean transformed,int left,int top) {
        if (drawn!=mode) return false;
        if (mode==Mode.MINI) return transformed && miniTranslationOnly();
        return mode==Mode.NORMAL && !transformed && atHome() && x==left && y==top &&
                !departing && !projectionPending && !lift.rising() && lift.factor==1 &&
                !fit.active() && scale==1 && scaleX()==1;
    }

    boolean atHome() {
        return translationOnly() && x==homeX && y==homeY;
    }

    // Move only the visual origin. Keep the current projection throughout
    // the slide, including when the user grabs it before WM acknowledgement.
    boolean slideTo(int px,int py,long now) {
        if (x==px && y==py) return false;
        linked=null;
        heldTap=null;
        fit.clearClamp();
        targetX=px; targetY=py;
        startX=x; startY=y;
        startScale=targetScale=scale;
        startExtra=targetExtra=0;
        returning=null;
        carrySize=gridDrag=false;
        tapFraction=-1;
        startNs=now;
        durationNs=200_000_000L;
        return true;
    }

    // A position-only drop must not turn a temporary rotation projection
    // into a permanent resize. A deliberate corner resize does change WM.
    boolean keepBuffer() {
        return fit.active() && Math.abs(scale-fit.zoom)*h<.5f && Math.abs(scaleX()-fit.zoom)*w<.5f;
    }

    // Preserve the app's actual size. If a rotation made the old home
    // unreachable, move it only as far as necessary to expose the controls.
    boolean fitRestored() {
        if (mode!=Mode.NORMAL || scale!=1 || right<=left || bottom<=top) return false;
        float px=clamp(x,left,right-w),py=clamp(y,top,bottom-h);
        if (px==x && py==y) return false;
        fit.expectClamp(Math.round(px),Math.round(py));
        x=px; y=py;
        return true;
    }

    void cancel() {
        resetTransient();
        fit.clearClamp();
        departing=false;
        extraX=0;
        gridDrag=carrySize=false;
        durationNs=0;
        returning=null;
        if (mode==Mode.NORMAL) normal();
        else rebindSlot();
        bubble.snap(mode==Mode.TAB);
    }

    Action end(Grip grip, float fx, float fy, float dx, float dy, float vx, float vy,
               boolean tap, long now) {
        discardHeldTap();
        boolean expand=tap && grip==Grip.MOVE && mode==Mode.MINI;
        boolean tabTap=tap && grip==Grip.MOVE && mode==Mode.TAB;
        float fromX=x, fromY=y, fromScale=scale, fromExtra=extraX;
        Action action=Action.NONE;
        boolean corner=grip==Grip.LEFT || grip==Grip.RIGHT;
        // While the snap is settling the app buffer still has the old size.
        // Grabbing the other corner without moving must not snap it again.
        boolean resume=corner && tap && carrySize && flexible;
        if (corner && !resume) {
            if (!tap && resizeHint(grip,fx,fy,dx,dy)==CornerDrop.FULL) return Action.FULL;
            if (resizeGrip!=grip) drag(grip,0,0);
        }
        extraX=0;
        if (resume) {
            x=targetX; y=targetY; scale=targetScale; extraX=targetExtra;
            returning=grip;
            action=Action.COMMIT;
        } else if (corner) {
            if (resizeToMini()) {
                toMini(x+w*(scale+fromExtra)*.5f>(left+right)*.5f,(y+h*miniScale*.5f-top)/(bottom-top));
            } else {
                slots.forget(this);
                mode=Mode.NORMAL;
                scale=gridDrag ? grid.landHeight/h : resizeTarget;
                if (gridDrag) extraX=grid.landWidth/w-scale;
                if (gridDrag && !tap) {
                    float previewW=grid.releaseWidth(),previewH=grid.releaseHeight();
                    if (previewW!=grid.width || previewH!=grid.height) {
                        if (grip==Grip.LEFT) fromX=startX+w*(startScale+startExtra)-previewW;
                        fromScale=previewH/h;
                        fromExtra=previewW/w-fromScale;
                    }
                }
                float span=w*scaleX();
                x=clamp(grip==Grip.LEFT ? startX+w*(startScale+startExtra)-span : startX,left,right-span);
                // Only an explicit resize can move the real app bounds here.
                // Keep the app minimum even if the IME leaves too little room.
                y=clamp(startY,top,(tap ? bottom : slots.movableBottom(this))-h*scale);
                action=Action.COMMIT;
            }
            if (fromScale!=scale || fromExtra!=extraX) returning=grip;
        } else if (tap) {
            boolean restoring=mode!=Mode.NORMAL;
            if (mode==Mode.TAB) restoreTab();
            else if (mode!=Mode.NORMAL) normal();
            else if (grip==Grip.MOVE) toMini(nearest(x+w*scale/2,y+h*scale/2));
            else normal();
            // A tap restores the normal task, not the mini's corner. Only
            // remap an unchanged native home that no longer fits after rotation.
            if ((restoring && compactHome.restore(this)) || fitRestored()) action=Action.COMMIT;
            if (restoring && mode==Mode.NORMAL && slots.avoidOnRestore(this)) action=Action.COMMIT;
        } else if (grip==Grip.BAR) {
            boolean vertical=BottomPull.vertical(dx,dy);
            // A compact window's bottom capsule is also its drag surface.
            // A horizontal pass across that capsule is an ordinary
            // translation attempt, not a request to restore the full task.
            // Restoring here made a left/right swipe look like the mini had
            // flown away, especially when the next app was being focused.
            // Keep the reserved compact slot until the user makes a real
            // vertical pull or taps the window itself.
            if (mode==Mode.MINI && !vertical) {
                toMini(edgeRight,edgeFraction);
                barCatch.clear();
                return Action.NONE;
            }
            // OS4 bottom caption: a fast upward fling is a close. Slow pulls
            // that reached the mini preview are a separate, reversible action.
            int distance=Math.round(dy);
            if (vertical && distance < -80 && vy < -1000) {
                barCatch.clear();
                return Action.CLOSE;
            }
            int hint=barHint(dx,dy,fy-dy,true);
            if (hint==CornerDrop.FULL || (vertical && distance>80 && vy>1000)) {
                barCatch.clear();
                return Action.FULL;
            }
            normal();
            if (Math.abs(vy)<1000 && hint==CornerDrop.SWITCH) {
                toMini(fromX+w*fromScale/2>=displayWidth*.5f,(startY+h*miniScale/2-top)/(bottom-top));
            }
        } else if (!Float.isFinite(fx) || !Float.isFinite(fy)) {
            cancel();
            return Action.NONE;
        } else if (mode==Mode.TAB) {
            action=releaseTab(fx,fy,dx,dy,vx,vy);
        } else {
            flight.resolve(fx,fy,vx,vy,displayWidth,displayHeight,mode==Mode.MINI);
            int zone=zone(fx,fy);
            boolean stash=intentionalPin(fx,vx,vy);
            if (stash) {
                float center=Math.round(flight.tabY)+h*tabScale()*.5f;
                toTab(flight.right,(center-top)/(bottom-top));
            } else if (flight.exit) {
                // Keep the original slot until Shell acknowledges the exit.
                // A re-grab or cancellation can therefore recover the mini.
                departing=true;
                x=startX+dx+w*scale*.5f+flight.dx>displayWidth*.5f
                        ? right-w*scale-12*density : left+12*density;
                y=-h*scale-100;
                action=Action.MINIMIZE;
            } else if (zone>=4 && flight.slow) {
                // Extra clover affordance: deliberate slow drops and mouse input.
                toTab(zone==5,(fy-top)/(bottom-top));
            } else if (mode==Mode.MINI && flight.pin) {
                // The projection crossed an edge, but the finger did not
                // release in the outward corridor. Keep the existing compact
                // slot instead of following a transformed/rotated pass to a
                // new corner. This is the common left-swipe-on-the-bar case.
                toMini(edgeRight,edgeFraction);
            } else if (mode==Mode.MINI) {
                // Apply predicted displacement to the original grab point,
                // not the clamped preview. Project before testing the midline.
                float cx=startX+Math.round(dx+flight.dx)+w*scale*.5f;
                float cy=startY+Math.round(dy+flight.dy)+h*scale*.5f;
                toMini(cx>displayWidth*.5f,(cy-top)/(bottom-top));
            } else if (zone>=0 && zone<4 && flight.slow) {
                toMini(zone);
            } else {
                float cx=x+w*(scale+fromExtra)/2,cy=y+h*scale/2;
                scale=carrySize ? targetScale : fit.zoom;
                extraX=carrySize ? targetExtra : 0;
                float width=w*scaleX(),height=h*scale;
                x=clamp(cx-width/2,left,right-width);
                y=clamp(carrySize ? y : cy-height/2,top,slots.movableBottom(this)-height);
                action=Action.COMMIT;
            }
        }
        // A tap or a short pull must not roll back the preceding MOVE or
        // resize. Real exits and mini docking supersede the previous commit.
        boolean caught=grip==Grip.BAR && barCatch.active && mode==Mode.NORMAL;
        if (caught) {
            x=startX; y=startY; scale=startScale; extraX=startExtra;
            action=barCatch.commit ? Action.COMMIT : Action.NONE;
        }
        barCatch.clear();
        // Resolve targets from the logical task first. Only the starting
        // pose of the release animation inherits the displayed lift.
        boolean liftOnly=false;
        if (lift.factor>1 && grip==Grip.MOVE && !tap) {
            dropping=mode==Mode.NORMAL && action==Action.COMMIT;
            liftOnly=dropping && x==fromX && y==fromY;
            fromX=lift.left(fromX,w*fromScale);
            fromScale*=lift.factor;
        }
        lift.hold(1);
        carrySize=action==Action.COMMIT && (gridDrag || resume || (carrySize && (grip==Grip.MOVE || caught)));
        targetX=x; targetY=y; targetScale=scale;
        targetExtra=extraX;
        if (x!=fromX || y!=fromY || scale!=fromScale || extraX!=fromExtra || bubble.changing(mode==Mode.TAB)) {
            tabPrimed=false;
            bubble.begin(tabTap && mode!=Mode.TAB);
            startX=x=fromX; startY=y=fromY; startScale=scale=fromScale;
            startExtra=extraX=fromExtra;
            startNs=now;
            tapFraction=expand && mode==Mode.NORMAL ? 0 : -1;
            tapPulse=now;
            tapSample=0;
            tapLaunch=null;
            long base=liftOnly ? 160_000_000L : departing ? 180_000_000L : returning!=null ? 210_000_000L :
                    mode==Mode.NORMAL ? 200_000_000L : 265_000_000L;
            // A deliberate fast release has already supplied the user's
            // intent. Trim only the tail of the settle, never the first
            // frame or the WM acknowledgement path.
            float speed=(float)Math.hypot(vx,vy);
            if (!tap && speed>2600 && !departing && returning==null)
                base=Math.max(150_000_000L,Math.round(base*.80f));
            durationNs=base;
        }
        return action;
    }

    boolean animating() { return durationNs!=0; }

    // All four edges use the same zero-speed spring. In screen pixels the
    // largest start-to-end travel bounds both error and speed at any time.
    // Never truncate a mini transition or an aspect-locked overpull here.
    private boolean gridSettled(double seconds,double fraction) {
        if (!gridDrag || mode!=Mode.NORMAL) return false;
        double dx=targetX-startX,dy=targetY-startY;
        double dh=h*(targetScale-startScale);
        double dw=w*(targetScale-startScale+targetExtra-startExtra);
        double travel=Math.max(Math.max(Math.abs(dx),Math.abs(dy)),
                Math.max(Math.abs(dx+dw),Math.abs(dy+dh)));
        travel=Math.max(travel,Math.max(Math.abs(dw),Math.abs(dh)));
        if (travel*(1-fraction)>=REST_DISTANCE) return false;
        double speed=STIFFNESS*Math.exp(-DECAY*seconds)*Math.sin(FREQ*seconds)/(FREQ*END_RESPONSE);
        return travel*Math.abs(speed)<REST_SPEED;
    }

    float tabOpacity() {
        return visualMode()==Mode.TAB ? bubble.opacity() : 1;
    }

    private void landAnimation() {
        tabPrimed=false;
        tapLaunch=null;
        roomFraction=-1;
        tapFraction=-1;
        dropping=false;
        x=targetX; y=targetY; scale=targetScale;
        extraX=targetExtra;
        bubble.snap(mode==Mode.TAB);
        durationNs=0;
    }

    // The OPEN transaction has already committed. Sample the first display
    // interval, not the random handler-to-vsync remainder (often near zero).
    boolean slideLinked(int px,int py,long now,float hz) {
        if (!slideTo(px,py,now)) return false;
        linked=new Linked(startNs,durationNs,hz,startX,targetX);
        return true;
    }

    // A one-way lease on a single-axis animation. No TaskWindow,
    // gesture, slot or WindowManager state is accessed by the other queue.
    // Publish the phase only after the transaction was accepted. Revocation
    // serializes with that write; it does not wait for a callback or a frame.
    static final class Linked {
        // One callback per watched write, not a presentation fence. The callback
        // must not own the task, lease or animation thread.
        static final class Receipt {
            final int position;
            Receipt() { this(1); }
            private Receipt(int position) { this.position=position; }
            Receipt follow() {
                if (position!=1 || !checked || !committed || token>=0) throw new IllegalStateException();
                return new Receipt(2);
            }
            long origin(long lead) { return position==1 ? lead : lead+FRAME_60/2; }
            private volatile boolean committed;
            private long sent;
            void confirm() { committed=true; }
            void sent(long now) { sent=now; }
            boolean pending(int positions,long now) {
                return position==1 && positions==2 && sent>0 && now-sent>=28_000_000L && !committed;
            }

            // A 60 Hz sidebar lead can fall just before the animator's
            // clock tick. Keep the normal 8 ms guard. Only a receipt for
            // that first write can unlock one later sample in this frame.
            private long token=-1,tick,midpoint;
            private boolean checked;

            // The first animator pulse can arrive more than a display
            // interval after Shell's write. Check once on that same queue.
            long leadDelay(long now) {
                if (sent<=0 || now<sent || now-sent>=12_000_000L) return -1;
                return Math.max(0,9_000_000L-(now-sent)+999_999L)/1_000_000L;
            }

            long early(long lead,boolean waiting,long id,int count,long now) {
                if (position!=1 || checked) return -1;
                checked=true;
                if (count!=1 || lead<=0 || sent<lead || !committed || now-sent<8_000_000L ||
                        now-sent>=12_000_000L || now-lead>=FRAME_60) return -1;
                if (waiting) {
                    long half=lead+FRAME_60/2;
                    return id<0 && token<0 && now>=half ? half : -1;
                }
                // Never consume the scheduled frame's opportunity early
                // if its own midpoint or transaction is not ready yet.
                return token>=0 && token==id && now>=midpoint ? take(id,count,now) : -1;
            }

            long schedule(long id,long lead,long frame,long now,long deadline,long present) {
                if (token>=0 || id<0 || lead<=0 || sent<lead || now<sent ||
                        frame<lead || frame-lead>=8_000_000L || now<frame ||
                        now-frame>=12_000_000L || deadline-frame<16_000_000L ||
                        present<=deadline || present-frame<28_000_000L ||
                        present-frame>60_000_000L) return -1;
                token=id;
                tick=frame;
                midpoint=lead+(FRAME_60+(frame-lead))/2;
                return Math.max(0,9_500_000L-(now-frame)+999_999L)/1_000_000L;
            }

            long take(long id,int count,long now) {
                long expected=token;
                token=-1;
                if (expected<0 || expected!=id || count!=position || !committed ||
                        now<midpoint || now-sent<8_000_000L || now-tick>=12_000_000L) return -1;
                return midpoint;
            }
        }

        // Built from fresh vertical leases on Shell, then owned by exactly
        // one animator. Shell only ever reclaims one lease at a time.
        static final class Column {
            interface Batch { void positions(int active,float[] y); }
            static final int MAX=4;
            private final Linked[] peers;
            private final float[] y;
            private long pulse;
            private float fraction;

            Column(Linked[] tracks) {
                if (tracks.length<2 || tracks.length>MAX) throw new IllegalArgumentException();
                peers=tracks.clone();
                y=new float[peers.length];
                pulse=peers[0].startNs;
                for (int i=0;i<peers.length;i++) {
                    Linked p=peers[i];
                    if (!p.vertical || p.startNs!=pulse || p.durationNs!=peers[0].durationNs ||
                            p.roomCurve!=peers[0].roomCurve ||
                            p.retired || p.linkedPulse!=Long.MIN_VALUE) throw new IllegalArgumentException();
                    for (int k=0;k<i;k++) if (p==peers[k]) throw new IllegalArgumentException();
                }
            }

            boolean submit(long now,Batch writer) {
                return fraction<1 && lock(0,0,now,writer);
            }

            // Bounded bottom-first locks protect the physical apply and its
            // publication together. A re-grab drops only that member.
            private boolean lock(int i,int mask,long now,Batch writer) {
                if (i<peers.length) {
                    Linked p=peers[i];
                    synchronized (p) {
                        return lock(i+1,p.retired ? mask : mask | (1<<i),now,writer);
                    }
                }
                if (mask==0) return false;
                if (now<=pulse) return true;
                float f=roomStep(now-peers[0].startNs,peers[0].durationNs,fraction,peers[0].roomCurve);
                for (int k=0;k<peers.length;k++) if ((mask & (1<<k))!=0) {
                    Linked p=peers[k];
                    y[k]=f>=1 ? p.to : p.from+(p.to-p.from)*f;
                }
                writer.positions(mask,y);
                for (int k=0;k<peers.length;k++) if ((mask & (1<<k))!=0) {
                    peers[k].fraction=f;
                    peers[k].linkedPulse=now;
                }
                pulse=now;
                fraction=f;
                return f<1;
            }
        }

        interface Writer { void position(float x); }
        private final long startNs,durationNs;
        private final boolean linked60;
        private final float from,to;
        private long linkedPulse=Long.MIN_VALUE,linkedElapsed;
        private boolean resumeLinked,retired,primed,sidebar,skipped,spaced;
        private float fraction;

        final boolean vertical;
        private final RoomCurve roomCurve;

        Linked(long start,long duration,float hz,float from,float to) {
            this(start,duration,hz,from,to,false,RoomCurve.SPRING);
        }

        private Linked(long start,long duration,float hz,float from,float to,boolean vertical,RoomCurve roomCurve) {
            this.roomCurve=roomCurve;
            this.vertical=vertical;
            startNs=start; durationNs=duration;
            this.from=from; this.to=to;
            linked60=hz>=59 && hz<=61;
            linkedElapsed=Float.isFinite(hz) && hz>60 ? Math.round(1e9/hz) : FRAME_60;
        }

        // One unlabelled position when a matched paired OPEN has already
        // committed. Do not stack a second position on a bunched pulse.
        boolean prime(long now,Writer writer) {
            return prime(now,writer,false,0);
        }

        // The callback can sit behind the closing sidebar. Repay at most
        // the ramp's half-width, so the first displacement never exceeds
        // one normal cruise step. No change to deadlines or pulse spacing.
        boolean primeSidebar(long now,long stamp,Writer writer) {
            long delay=stamp>=0 && stamp<=now ? now-stamp : 0;
            return prime(now,writer,true,Math.min(delay,DockPose.RAMP_LOSS_NS));
        }

        synchronized boolean spaced() { return spaced; }

        // No vsync has been observed yet. Stay primed so even a queued
        // older tick cannot bunch another write or run the lease backwards.
        synchronized boolean beforeFirstPulse(long lead,long sample,Writer writer) {
            if (retired || !primed || !sidebar || linkedPulse!=lead ||
                    sample!=lead+FRAME_60/2) return false;
            advance(sample,writer,false,0);
            return true;
        }

        private synchronized boolean prime(long now,Writer writer,boolean side,long delay) {
            if (retired || vertical || !linked60 || linkedPulse!=Long.MIN_VALUE || now<startNs ||
                    now-startNs>=durationNs) return false;
            advance(now,writer,false,delay);
            sidebar=side;
            primed=true;
            return true;
        }

        boolean submit(long now,Writer writer) { return submit(now,writer,false); }

        synchronized boolean submit(long now,Writer writer,boolean pending) {
            if (retired || fraction>=1) return false;
            if (vertical) {
                if (now<=startNs || now<=linkedPulse) return true;
                float f=roomStep(now-startNs,durationNs,fraction,roomCurve);
                writer.position(f>=1 ? to : from+(to-from)*f);
                fraction=f;
                linkedPulse=now;
                return f<1;
            }
            return pulse(now,writer,pending);
        }

        // Also used on Shell after the lease is reclaimed. The first
        // follow-up pulse has the same spacing, even if post() failed.
        private boolean pulse(long now,Writer writer,boolean pending) {
            if (primed && now-linkedPulse<8_000_000L) {
                if (sidebar && now>=linkedPulse) skipped=true;
                return true;
            }
            advance(now,writer,pending,0);
            primed=false;
            return fraction<1;
        }

        synchronized float revoke() {
            retired=true;
            return fraction;
        }

        private void advance(long now,Writer writer,boolean pending,long lead) {
            long elapsed=linkedElapsed+lead;
            boolean intentional=false;
            boolean resume=resumeLinked;
            if (linkedPulse!=Long.MIN_VALUE) {
                if (now<=linkedPulse) return;
                // Limit merged peak writes. On a stable next pulse recover only
                // the unused fraction of one interval, never the missed time.
                long gap=now-linkedPulse;
                // A deliberately skipped pulse at +7.5 ms can put the
                // next regular one at +24.2 ms. Don't penalize it twice.
                intentional=primed && skipped && gap>=24_000_000L && gap<=25_000_000L;
                boolean missed=!intentional && gap>=24_000_000L && linkedElapsed<60_000_000L;
                long step=missed ? (linked60 ? LINKED_MISS : 10_000_000L) : Math.min(gap,18_000_000L);
                // If the first two writes might still be in flight, do not
                // stack another full-speed step. Still submit this pulse.
                boolean soften=pending && linked60 && linkedElapsed<40_000_000L;
                if (soften) step=Math.min(step,6_000_000L);
                else if (resumeLinked && gap>=14_000_000L && gap<=19_000_000L) {
                    // Cap recovery at the clearance shoulder. Before it the
                    // curve is near peak speed: avoid a second visible jump.
                    long cap=linkedElapsed<40_000_000L ? 20_500_000L : 22_000_000L;
                    long spare=Math.min(cap-step,65_500_000L-linkedElapsed-step);
                    if (spare>0) step+=Math.min(spare,FRAME_60-LINKED_MISS);
                }
                resume=soften || (missed && linked60);
                elapsed+=step;
            }
            float f=now-startNs>=durationNs || elapsed>=SideArrival.FADE_MS*1_000_000L
                    ? 1 : DockPose.linkedPosition(elapsed*1e-9);
            if (writer!=null) writer.position(f>=1 ? to : from+(to-from)*f);
            fraction=f;
            linkedPulse=now;
            linkedElapsed=elapsed;
            resumeLinked=resume;
            spaced|=intentional;
        }
    }

    Linked roomTrack() {
        if (roomFraction!=0 || !animating() || mode!=Mode.MINI ||
                startX!=targetX || startY>=targetY || startScale!=targetScale ||
                extraX!=0 || projectedY!=targetY || targetScale!=slotScale) return null;
        return new Linked(startNs,durationNs,60,startY,targetY,true,roomCurve);
    }

    private static float spring(long elapsed,long duration) {
        float t=7f*elapsed/duration;
        return (float)((1-(1+t)*Math.exp(-t))/(1-8*Math.exp(-7)));
    }

    // On a confirmed short swipe, the incoming tile is already moving.
    // Both predictions integrate to 78 ms of cruise and retain the
    // same peak speed, late-pulse cap and 200 ms fallback deadline.
    private static float roomTarget(long elapsed,long duration,RoomCurve curve) {
        if (curve==RoomCurve.SPRING) return spring(elapsed,duration);
        if (elapsed>=102_000_000L) return 1;
        float ms=elapsed*1e-6f;
        if (curve==RoomCurve.UPRIGHT) {
            // Clear the new tile's lower edge before it turns in.
            // 74 ms cruise + 28 ms brake with velocity u^6.
            if (ms<=74) return ms/78;
            float u=(102-ms)/28, cube=u*u*u;
            return 1-(4f/78)*cube*cube*u;
        }
        if (ms<=54) return ms/78;
        float tail=102-ms;
        return 1-tail*tail/(2*48*78);
    }

    // Bound a late step to one normal peak, subject to the original deadline.
    private static float roomStep(long elapsed,long duration,float prior,RoomCurve curve) {
        if (elapsed>=duration) return 1;
        long remaining=1+(duration-elapsed)/FRAME_60;
        float limit=Math.max(.22f,(1-prior)/remaining);
        float progress=roomTarget(elapsed,duration,curve);
        return Math.max(prior,Math.min(progress,prior+limit));
    }

    Linked horizontal() {
        return animating() && startY==targetY ? linked : null;
    }

    boolean clearTail(Object expected,Object front,SideLanding.Plan plan,int left,int right,int gap) {
        return horizontal()!=null && OpenFocus.catching(expected,front,plan,left,right,gap,
                x,y,w,h,finalX(),finalY());
    }

    void reclaim(Linked track) {
        float submitted=track.revoke();
        if (track.vertical) {
            if (roomFraction<0 || !animating() || startNs!=track.startNs ||
                    startY!=track.from || targetY!=track.to) return;
            roomFraction=submitted;
            roomPulse=track.linkedPulse;
            applyLinked(submitted);
        } else if (linked==track && animating()) applyLinked(submitted);
    }

    void stepLinked(long now) {
        if (!animating()) return;
        linked.pulse(now,null,false);
        applyLinked(linked.fraction);
    }

    private void applyLinked(float f) {
        if (f>=1) { landAnimation(); return; }
        x=startX+(targetX-startX)*f;
        y=startY+(targetY-startY)*f;
    }

    // On clover a queued callback can carry a timestamp from BEFORE
    // the click. Retiring the badge at fraction zero leaves a blank,
    // stationary tab. Submit a small first pose on the confirmed click,
    // then let the original clock catch up without moving backwards.
    // The 265 ms mini spring covers less than a pixel on the left
    // edge in a third of a frame. Keep both starts inside one pulse.
    private long tabHead() { return mode==Mode.MINI ? FRAME_60/2 : FRAME_60/3; }
    boolean primeTab(float hz) {
        if (tabPrimed || !bubble.retireGlyph() || !bubble.canPreview() ||
                returning!=null || carrySize || projectionPending || targetExtra!=0 ||
                !(hz>=59 && hz<=61) || scale!=startScale || x!=startX || y!=startY ||
                startScale>=targetScale) return false;
        if (mode==Mode.MINI) {
            // Restore the reserved slot, never the native task bounds. If
            // another window moved the slot, let its regular frame catch up.
            // Compare centers: a wider mini moves its left edge less when
            // restoring from the left side, even for a symmetric pair.
            float travel=targetX-startX+(w*targetScale-h*startScale)*.5f;
            if (!tabFromMini || durationNs!=265_000_000L || !growingTabTap() ||
                    (edgeRight ? -travel : travel)<bubble.size ||
                    targetScale!=projectedScale || targetX!=projectedX || targetY!=projectedY)
                return false;
        } else if (mode!=Mode.NORMAL || durationNs!=200_000_000L ||
                Math.abs(targetX-startX)<bubble.size ||
                targetScale!=fit.zoom || targetX!=homeX || targetY!=homeY) return false;
        tabPrimed=true;
        tabProgress=spring(tabHead(),durationNs);
        place(tabProgress);
        if (mode==Mode.MINI) tapLaunch=new MiniTap.Launch();
        tabSample=tabHead();
        tabPulse=Long.MIN_VALUE;
        return true;
    }

    boolean restoringTab() { return tabPrimed && animating(); }

    void trackNormalTab(boolean single) {
        if (single && mode==Mode.NORMAL && tapLaunch==null &&
                tabPulse==Long.MIN_VALUE && revealTab(true)) tapLaunch=new MiniTap.Launch();
    }

    // A committed prime can be followed by a second composition of the
    // same pose before the first timed transaction. Split only the unused
    // part of that interval, never add a beat or shift the spring clock.
    boolean bridgeTab(long launch,long now) {
        if (!restoringTab() || mode!=Mode.NORMAL || launch!=startNs ||
                tabPulse!=Long.MIN_VALUE || tabSample!=tabHead() ||
                now<launch || now-launch>=2*FRAME_60/3 || !bubble.retireGlyph()) return false;
        tabSample=2*FRAME_60/3;
        // Keep the first timed step's cap anchored at the original prime.
        place(spring(tabSample,durationNs));
        return true;
    }

    // Keep the hit/drag trajectory untouched. Only the rendered task uses
    // a uniform matrix; the bottom clip follows the original lower edge.
    boolean revealTab(boolean singleNormal) {
        return (mode==Mode.MINI || (singleNormal && mode==Mode.NORMAL)) &&
                restoringTab() && bubble.retireGlyph() && growingTabTap() &&
                scale>0 && scaleX()>=scale;
    }

    int revealHeight(float sx) {
        return Math.max(1,Math.min((int)h,Math.round(h*scale/sx)));
    }

    // The untagged prime and first timeline transaction can reach separate
    // displays even when submitted 2 ms apart. Give that first pulse one
    // normal spring interval (not an extra interval on top of the prime).
    // Discharge the phase lead linearly by the original deadline.
    void stepTabFrame(long pulse,long receipt) {
        if (!restoringTab() || pulse<=tabPulse) return;
        long elapsed=pulse-startNs;
        if (elapsed>=durationNs) { landAnimation(); return; }
        if (elapsed<=-FRAME_60 || receipt<startNs) return;
        if (tabPulse==Long.MIN_VALUE) {
            tabLead=Math.max(0,FRAME_60-elapsed);
            tabSpan=durationNs-FRAME_60+tabLead;
        }
        tabPulse=pulse;
        long remaining=durationNs-elapsed;
        long lead=tabLead*remaining/tabSpan;
        long sample=Math.min(receipt-startNs+FRAME_60,elapsed+lead);
        // Two pending updates can merge with this one. Share one beat
        // across the three, without waiting for a compositor callback.
        // Re-anchor the remaining curve so the next frame does not jump.
        if (tapLaunch!=null && remaining>=8*FRAME_60 && tapLaunch.pressure(receipt) &&
                sample>tabSample+FRAME_60/3) {
            sample=tabSample+FRAME_60/3;
            tabLead=sample-elapsed;
            tabSpan=remaining;
        }
        tabSample=Math.max(tabSample,sample);
        // Same critical spring and peak-step bound as a late room pulse.
        tabProgress=roomStep(tabSample,durationNs,tabProgress,RoomCurve.SPRING);
        place(tabProgress);
        // The next clover pulse would fall past the deadline. Finish in
        // this transaction only if *both* far edges are also within one
        // raster pixel. Use the actual pose, not a delayed receipt time.
        if (remaining<=FRAME_60/2 && mode==Mode.NORMAL && !bubble.showing() &&
                Math.abs(Math.round(x)-Math.round(targetX))<=1 &&
                Math.abs(Math.round(y)-Math.round(targetY))<=1 &&
                Math.abs(Math.round(x+w*scaleX())-Math.round(targetX+w*targetScale))<=1 &&
                Math.abs(Math.round(y+h*scale)-Math.round(targetY+h*targetScale))<=1)
            landAnimation();
    }

    boolean startingTap() { return tapFraction==0 && animating(); }
    boolean restoringTap() { return tapFraction>=0 && animating(); }
    boolean watchTap() {
        return tapLaunch!=null && animating() && (tapFraction>.004f ||
                (tabPrimed && tabPulse!=Long.MIN_VALUE));
    }

    // Only real display callbacks consume a step. Absolute seeks (including
    // animation-disabled completion) retain their original semantics.
    void stepFrame(long now) { stepFrame(now,false); }
    void stepFrame(long now,boolean pressure) { step(now,true,pressure); }
    void step(long now) { step(now,false,false); }
    private void step(long now,boolean frame,boolean pressure) {
        if (!animating()) return;
        if (now-startNs>=durationNs) {
            landAnimation();
            return;
        }
        long elapsed=Math.max(frame && tabPrimed ? tabSample : 0,now-startNs);
        float f;
        if (returning!=null) {
            double seconds=elapsed*1e-9;
            double fraction=response(seconds)/END_RESPONSE;
            if (gridSettled(seconds,fraction)) {
                landAnimation();
                return;
            }
            f=(float)fraction;
        } else if (tapFraction>=0) {
            if (frame && now<=tapPulse) return;
            // At launch two transactions can collapse into one visible step.
            // Sample at most one 60 Hz interval ahead of the last sample
            // while accelerating. Keep the real clock for holds and landing.
            long sample=frame && tapSample<2*FRAME_60 && durationNs-elapsed>=7*FRAME_60
                    ? Math.min(elapsed,tapSample+FRAME_60) : elapsed;
            // Keep the natural launch speed. Compress only the long tail to
            // land inside the existing 200 ms budget without snapping the radius.
            double u=(double)sample/durationNs;
            f=(float)(response(.2*u*(1+u*u),TAP_DECAY,TAP_FREQ)/TAP_END);
            if (frame) {
                // After a stall, share the missing travel across the remaining
                // pulses instead of jumping on the next one. Keep the deadline:
                // repeated misses may leave too few pulses for the usual cap.
                long slots=1+(durationNs-elapsed)/FRAME_60;
                float limit=Math.max(TAP_STEP,(1-tapFraction)/slots);
                // Even two consecutive half steps must leave enough time
                // for six ordinary steps before the unchanged deadline.
                if (pressure && slots>=8) limit=Math.min(limit,TAP_STEP*.5f);
                f=Math.max(tapFraction,Math.min(f,tapFraction+limit));
            }
            tapPulse=now;
            tapSample=sample;
            tapFraction=f;
        } else {
            if (roomFraction>=0) {
                if (frame) {
                    if (now<=roomPulse) return;
                    roomPulse=now;
                    roomFraction=f=roomStep(elapsed,durationNs,roomFraction,roomCurve);
                } else f=roomTarget(elapsed,durationNs,roomCurve);
                if (f>=1) { landAnimation(); return; }
            } else f=spring(elapsed,durationNs);
        }
        place(f);
    }

    private boolean growingTabTap() {
        return (mode==Mode.MINI || mode==Mode.NORMAL) && bubble.fromSquareTap() && h>w &&
                startExtra==0 && targetExtra==0 && targetScale>startScale &&
                w*targetScale>=h*startScale;
    }

    private void place(float f) {
        x=startX+(targetX-startX)*f;
        y=startY+(targetY-startY)*f;
        scale=startScale+(targetScale-startScale)*f;
        extraX=startExtra+(targetExtra-startExtra)*f;
        // Releasing a square mask on a tall task can narrow it mid-spring
        // even when the task is growing. Resolve width in screen pixels;
        // both vertical edges follow the resulting height together.
        if (f>0 && growingTabTap()) {
            boolean mini=mode==Mode.MINI;
            bubble.stepTallTap(f,mini);
            float side=h*startScale;
            float width=mini ? side+(w*targetScale-side)*f :
                    PinBubble.normalTapWidth(f,side,w*startScale,w*targetScale);
            scale=clamp(width/(w*bubble.scaleX(w,h,1)),startScale,targetScale);
            float vertical=(scale-startScale)/(targetScale-startScale);
            y=startY+(targetY-startY)*vertical;
        } else bubble.step(mode==Mode.TAB,f);
        if (mode==Mode.TAB) {
            float width=w*scaleX(),keep=Math.min(width,bubble.visible(h*targetScale));
            x=clamp(x,left-width+keep,right-keep);
        }
    }
}
