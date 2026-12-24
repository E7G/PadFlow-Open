package dev.e7g.padflow;

import android.animation.ValueAnimator;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.view.View;

/** One non-interactive strip in the launcher's existing view overlay. */
final class LiftOverlay extends Drawable implements Runnable,View.OnAttachStateChangeListener {
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final LiftCue cue=new LiftCue();
    private View root;
    private int width,radius,rotation;
    private boolean queued,drawn,compactLane,travelFade,upright;
    private float room;
    private int cues,peakGuide,peakPick,guideSpan;
    private int nearFloor;
    private long first=-1,firstContrast=-1;
    long guideContrast(long down) { return firstContrast<0 ? -1 : firstContrast-down; }
    private int initial=-1;
    long firstDraw(long down) { return first<0 ? -1 : first-down; }
    int firstPhase() { return initial; }
    int nearFloor() { return nearFloor==256 ? -1 : nearFloor; }
    int peakPick() { return peakPick; }
    private long firstStrong,bothStart;
    private int span;
    private boolean pairedReady;
    boolean pairedReady() { return pairedReady; }
    int bothSpan() { return span; }
    int guideSpan() { return guideSpan; }
    int peakGuide() { return peakGuide; }
    private final RectF tile=new RectF();
    boolean drewTargets() { return drawn; }
    int cues() { return cues; }
    boolean heldFor(int corner) { return root!=null && cue.heldFor(corner); }

    boolean readyFor(int corner) { return root!=null && cue.readyFor(corner); }
    long landingDraw(View host) {
        return root!=null && root==host && compactLane && rotation==1 ? cue.landingDraw() : -1;
    }

    // Only the current uninterrupted ready phase, before release. This
    // is a draw timestamp, not a presentation receipt or an input gate.
    private long readyAt=-1;
    long readyDraw(long down,int corner) {
        return readyAt>=down && readyFor(corner) ? readyAt-down : -1;
    }

    void project(Matrix transform,Rect clip) {
        if (root==null || cue.phase<LiftCue.HOLD || cue.landing()) return;
        tile.set(clip);
        if (transform.mapRect(tile) && cue.tile(width,radius,tile.left,tile.top,tile.right,tile.bottom))
            invalidateSelf();
    }

    void show(View host,SwipeLift lift,long wait) {
        remove();
        drawn=false; cues=peakGuide=peakPick=guideSpan=0;
        nearFloor=256;
        first=firstContrast=readyAt=initial=-1;
        firstStrong=bothStart=-1;
        span=0;
        pairedReady=false;
        width=lift.width; radius=lift.radius;
        rotation=host.getDisplay().getRotation();
        boolean clover="clover".equals(android.os.Build.DEVICE);
        compactLane=clover && LiftCue.compactLane(width,lift.height,radius);
        travelFade=clover && android.os.Build.VERSION.SDK_INT==37 &&
                ((compactLane && rotation==1) || LiftCue.portraitLane(width,lift.height,radius,rotation));
        float speed=ValueAnimator.getDurationScale();
        upright=travelFade && !compactLane && speed==1;
        room=0;
        cue.begin(SystemClock.uptimeMillis(),speed,clover ? wait : 0);
        root=host;
        setBounds(0,0,width,Math.min(lift.height,3*radius+Math.round(.1f*radius)+2));
        host.addOnAttachStateChangeListener(this);
        host.getOverlay().add(this);
        run();
    }

    void point(float x,float y,SwipeLift lift,boolean ready) {
        if (root==null) return;
        boolean changed=cue.update(x,y,width,radius,lift.mix,lift.corner,ready);
        if (!cue.readyFor(lift.corner)) readyAt=-1;
        changed|=cue.guide(lift.paintedGuide());
        if (travelFade) changed|=cue.follow(y,lift.height,lift.mix);
        if (upright && !cue.landing()) {
            float space=LiftCue.uprightSpace(y,radius);
            changed|=room!=space;
            room=space;
        }
        if (changed) invalidateSelf();
    }

    int guideCredit() { return cue.credit(); }

    int guideRotation() { return travelFade && compactLane && cue.standard() ? rotation : -1; }

    void revealGuide(float x,float y,SwipeLift lift,long now,long due,float travel) {
        if (root==null) return;
        point(x,y,lift,false);
        if (travelFade) {
            cue.straightContrast(travel);
            cue.confirmGuide(now,due,drawn);
        }
    }

    boolean covers(SwipeLift lift,float x,float y) {
        return cue.rim && lift.withinTile(x,y,cue.l,cue.t,cue.r,cue.b);
    }

    boolean nearDock(SwipeLift lift) {
        return root!=null && android.os.Build.VERSION.SDK_INT==37 &&
                "clover".equals(android.os.Build.DEVICE) && cue.shortTrip(lift,rotation) &&
                ValueAnimator.getDurationScale()==1f;
    }

    void end(boolean landed,int landingMs) {
        if (root==null) return;
        if (queued) root.removeCallbacks(this);
        cue.end(SystemClock.uptimeMillis(),landed,landingMs);
        run();
    }

    @Override public void run() {
        queued=false;
        if (root==null) return;
        if (!root.isAttachedToWindow() || root.getWidth()!=width ||
                root.getDisplay()==null || root.getDisplay().getRotation()!=rotation) {
            remove(); return;
        }
        long now=SystemClock.uptimeMillis();
        queued=cue.frame(now);
        if (cue.done()) { remove(); return; }
        invalidateSelf();
        if (queued) root.postOnAnimationDelayed(this,cue.delay(now));
    }

    void remove() {
        View host=root;
        if (host==null) return;
        root=null;
        if (queued) host.removeCallbacks(this);
        queued=false;
        host.removeOnAttachStateChangeListener(this);
        host.getOverlay().remove(this);
    }

    @Override public void onViewDetachedFromWindow(View v) { if (v==root) remove(); }
    @Override public void onViewAttachedToWindow(View v) {}

    private void tint(int rgb,float opacity) {
        p.setColor((Math.round(255*opacity*cue.alpha)<<24) | (rgb&0xffffff));
    }

    @Override public void draw(Canvas c) {
        if (root==null || cue.alpha<=0) return;
        if (!drawn) {
            first=SystemClock.uptimeMillis();
            initial=cue.phase;
            drawn=true;
        }
        float r=radius;
        p.setTextAlign(Paint.Align.CENTER);
        p.setStrokeCap(Paint.Cap.ROUND);
        for(int i=0;i<2;i++) {
            float amount=i==0?cue.left:cue.right;
            float edge=i==0?0:width;
            boolean selected=cue.side==i && cue.phase>=LiftCue.HOLD;
            int color=selected && cue.phase==LiftCue.READY ? 0x087764 : 0x183251;
            float x=edge+(i==0?1:-1)*r*(.35f+.06f*amount),y=r*(.32f+.05f*amount);
            p.setStyle(Paint.Style.FILL);
            tint(color,.56f+amount*.36f);
            c.drawCircle(edge,0,r,p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(r*.014f);
            tint(0xdcecff,.44f+.5f*amount);
            c.drawCircle(edge,0,r*.991f,p);
            tint(Color.WHITE,.83f+.17f*amount);
            p.setStrokeWidth(r*.018f);
            c.drawRoundRect(x-r*.096f,y-r*.112f,x+r*.096f,y+r*.112f,r*.033f,r*.033f,p);
            if (i==0) c.drawLine(x,y-r*.10f,x,y+r*.10f,p);
            else c.drawLine(x-r*.026f,y-r*.068f,x+r*.026f,y-r*.068f,p);
            p.setStyle(Paint.Style.FILL);
            p.setTextSize(r*.128f);
            c.drawText(i==0 ? "分屏" : "小窗",x,y+r*.294f,p);
            if (selected) cues|=cue.phase==LiftCue.READY ? 4 : 2;
        }
        // Keep the action readable when the task or finger covers the corner.
        float opacity=cue.phase==LiftCue.NONE ? cue.guide :
                Math.max(cue.guide,Math.max(cue.left,cue.right));
        if (opacity<=0 || cue.phase!=LiftCue.NONE) firstStrong=-1;
        if (opacity<=0) { bothStart=-1; return; }
        boolean ready=cue.phase==LiftCue.READY;
        if (cue.rim) {
            // Both strokes sit outside the task, including the rounded
            // corners. The inner one stays legible on a light wallpaper.
            float gap=r*.043f,round=r*.155f;
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(r*.046f);
            tint(0x10233b,.72f);
            c.drawRoundRect(cue.l-gap,cue.t-gap,cue.r+gap,cue.b+gap,round,round,p);
            p.setStrokeWidth(r*.026f);
            tint(ready?0x43f3b6:0x77c4ff,1);
            c.drawRoundRect(cue.l-gap,cue.t-gap,cue.r+gap,cue.b+gap,round,round,p);
            p.setStyle(Paint.Style.FILL);
            cues|=ready?4:2;
        }
        long now=SystemClock.uptimeMillis();
        cue.painted(now);
        if (readyAt<0 && cue.readyFor(cue.side)) readyAt=now;
        if (cue.phase==LiftCue.NONE) cues|=1;
        float cx=width*.5f,cy=r*.62f;
        if (upright && room==1 && cue.phase==LiftCue.NONE) {
            label(c,cx-LiftCue.UPRIGHT_OFFSET,cy,LiftCue.LABEL_HALF,r*.193f,"向左分屏",opacity,false);
            label(c,cx+LiftCue.UPRIGHT_OFFSET,cy,LiftCue.LABEL_HALF,r*.193f,"向右小窗",opacity,false);
            recordGuide();
            recordBoth();
            return;
        }
        if (upright && room>0 && cue.phase>=LiftCue.HOLD) {
            // A late first draw can already have a selected side. Keep
            // both destinations identifiable without delaying green.
            float other=cue.alternative(0,root.getDrawingTime(),opacity)*
                    LiftCue.uprightAlternative(room);
            int sign=cue.side==0 ? -1 : 1;
            if (other>0) {
                label(c,cx-sign*LiftCue.UPRIGHT_OFFSET,cy,LiftCue.LABEL_HALF,r*.193f,
                        sign<0 ? "向右小窗" : "向左分屏",opacity*other,false);
                recordBoth();
                if (!queued) { queued=true; root.postOnAnimation(this); }
            } else bothStart=-1;
            float half=r*.89f+(LiftCue.UPRIGHT_HALF-r*.89f)*room;
            label(c,cx+sign*LiftCue.UPRIGHT_OFFSET*room,cy,half,r*.193f,cue.action(),opacity,ready);
            if (!cue.landing()) peakPick=Math.max(peakPick,p.getAlpha());
            return;
        }
        if (upright) bothStart=-1;
        if (compactLane) {
            float split=cue.splitWeight();
            float opposite=travelFade ? cue.alternative(split,root.getDrawingTime(),opacity) : split;
            if (travelFade && cue.phase!=LiftCue.NONE) {
                // Keep one instruction at full guide contrast throughout
                // the approach. Only fade the opposite direction.
                if (opposite>0) {
                    boolean left=cue.side==0;
                    direction(c,cx+(left ? LiftCue.LABEL_OFFSET : -LiftCue.LABEL_OFFSET),
                            left ? "向右小窗" : "向左分屏",opacity*opposite);
                    recordBoth();
                    if (opposite>split && !queued) {
                        queued=true;
                        root.postOnAnimation(this);
                    }
                } else bothStart=-1;
                float half=cue.labelHalf(split);
                label(c,cue.labelCenter(cx,half),LiftCue.LABEL_Y,half,LiftCue.LABEL_HEIGHT,
                        cue.action(),opacity,ready);
                if (cue.phase==LiftCue.NEAR) nearFloor=Math.min(nearFloor,p.getAlpha());
                else if (!cue.landing()) peakPick=Math.max(peakPick,p.getAlpha());
                return;
            }
            if (split>0) {
                direction(c,cx-LiftCue.LABEL_OFFSET,"向左分屏",opacity*split);
                direction(c,cx+LiftCue.LABEL_OFFSET,"向右小窗",opacity*split);
                if (split>=1) { recordGuide(); recordBoth(); return; }
                opacity*=1-split;
            }
        }
        label(c,cx,cy,r*.89f,r*.193f,cue.action(),opacity,ready);
        if (cue.phase==LiftCue.NONE) recordGuide();
        else if (cue.phase>=LiftCue.HOLD && !cue.landing())
            peakPick=Math.max(peakPick,p.getAlpha());
    }
    // Unlike guideSpan, this includes frames which already have a
    // selected side. The opposite label always has the lower opacity.
    private void recordBoth() {
        if (p.getAlpha()<200) { bothStart=-1; return; }
        long now=root.getDrawingTime();
        if (cue.phase==LiftCue.READY) pairedReady=true;
        if (bothStart<0) bothStart=now;
        span=Math.max(span,(int)(now-bothStart));
    }

    // Longest span between high-contrast direction draws, not panel time.
    private void recordGuide() {
        int a=p.getAlpha();
        peakGuide=Math.max(peakGuide,a);
        if (a<200) { firstStrong=-1; return; }
        // Once fully opaque the overlay can stop invalidating itself. Do
        // not keep it drawing just to grow the diagnostic span.
        if (firstContrast<0) firstContrast=SystemClock.uptimeMillis();
        long now=root.getDrawingTime();
        if (firstStrong<0) firstStrong=now;
        guideSpan=Math.max(guideSpan,(int)(now-firstStrong));
    }

    private void direction(Canvas c,float x,String text,float opacity) {
        label(c,x,LiftCue.LABEL_Y,LiftCue.LABEL_HALF,LiftCue.LABEL_HEIGHT,text,opacity,false);
    }

    private void label(Canvas c,float x,float y,float w,float h,String text,float opacity,boolean ready) {
        tint(ready?0x086758:0x152a45,.94f*opacity);
        c.drawRoundRect(x-w,y-h,x+w,y+h,h,h,p);
        tint(Color.WHITE,opacity);
        p.setTextSize(radius*.14f);
        c.drawText(text,x,y-(p.ascent()+p.descent())*.5f,p);
    }

    @Override public void setAlpha(int alpha) {}
    @Override public void setColorFilter(ColorFilter filter) {}
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
