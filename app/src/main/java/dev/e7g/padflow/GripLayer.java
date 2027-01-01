package dev.e7g.padflow;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.*;
import android.graphics.drawable.Icon;
import android.os.IInterface;
import android.view.*;
import static de.robv.android.xposed.XposedHelpers.*;

/** Small, non-focusable child surface. Never uses a display-wide input monitor or overlay. */
@android.annotation.SuppressLint("ViewConstructor") // Only instantiated inside a specific Shell task.
final class GripLayer extends View implements Choreographer.VsyncCallback {
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float d;
    private TaskWindow owner;
    private final boolean lower;
    private final int span,barSpan,barHeight,cornerHeight;
    private Motion.Grip hover,pressedCorner;
    private boolean pressStart;
    private boolean settlingMouse;
    private float releasedX,releasedY;
    private SurfaceControl layer;
    private SurfaceControlViewHost host;
    private Object manager;
    private int width,height;
    HostProfile.PhoneTitle title;
    private FooterGeometry strip;
    private Motion.Mode mode;
    private Motion motion;
    private boolean rightSide,parkedFooter;
    private boolean dotLight,dotFocused;
    private int zone=-1;
    private Bitmap icon;
    private final RectF iconRect=new RectF();
    private boolean sharedIcon;
    private android.app.ActivityManager.TaskDescription fallback;
    private float lastAlpha=1f,visibility=1f;
    private final CaptionDots.Fade fade;
    private boolean pressedTitle,scheduled;
    private Choreographer clock;
    private SurfaceControl.Transaction pulse;

    GripLayer(Context ctx, TaskWindow owner, boolean lower) {
        super(ctx);
        this.owner=owner;
        this.lower=lower;
        fade=lower ? null : new CaptionDots.Fade();
        setClickable(!lower);
        d=ctx.getResources().getDisplayMetrics().density;
        int sw=ctx.getResources().getConfiguration().smallestScreenWidthDp;
        span=Math.round(CornerDrop.widthDp(sw)*d);
        cornerHeight=Math.round(CornerDrop.heightDp(sw)*d);
        barSpan=Math.round(38*d);
        barHeight=Math.round(24*d);
        paint.setStrokeCap(Paint.Cap.ROUND);
        setContentDescription(lower ? "两角缩放，拉到同侧屏幕底角全屏，中间上甩关闭或下拉全屏" : "拖动小窗，轻点打开窗口菜单");
        if (!lower) ensureHost();
    }

    // Compact windows use only the upper input host. Keep the footer View
    // for gesture identity, but don't create an invisible window and layer.
    void ensureHost() {
        if (host!=null) return;
        Context ctx=getContext();
        try {
            SurfaceControl.Builder b=new SurfaceControl.Builder().setParent(owner.layerTask()).setHidden(true)
                    .setName(lower ? "PadFlow/foot" : "PadFlow/grip");
            callMethod(b,"setContainerLayer");
            layer=b.build();
            manager=newInstance(findClass("android.view.WindowlessWindowManager",null),
                    ctx.getResources().getConfiguration(),layer,null);
            host=(SurfaceControlViewHost)newInstance(SurfaceControlViewHost.class,ctx,ctx.getDisplay(),
                    manager,"PadFlow");
        } catch (Throwable e) {
            release();
            throw e;
        }
    }

    boolean reusable(Motion ownerMotion) {
        return motion==ownerMotion && mode==Motion.Mode.NORMAL && layer!=null && layer.isValid() &&
                hover==null && !settlingMouse && !pressedTitle && pressedCorner==null &&
                zone==Motion.FREE && visibility==1;
    }

    boolean rightSide() { return rightSide; }

    void updateDots(android.app.ActivityManager.TaskDescription task,boolean night,boolean focus) {
        int backdrop=CaptionDots.backdrop(task==null ? 0 : task.getStatusBarColor(),
                task==null ? 0 : task.getBackgroundColor(),night);
        boolean light=Color.luminance(backdrop)<.18f;
        if (dotLight==light && dotFocused==focus) return;
        boolean recolor=dotLight!=light;
        dotLight=light;
        dotFocused=focus;
        if (mode==Motion.Mode.NORMAL) {
            if (recolor) invalidate();
            syncDots();
        }
    }

    private static int compactHeight(int w,float taskWidth,float taskHeight) {
        return Math.max(1,Math.min((int)taskHeight,Math.round(w*taskHeight/taskWidth)));
    }

    private static final boolean PIXEL_MINI="clover".equals(android.os.Build.DEVICE) &&
            android.os.Build.VERSION.SDK_INT==37;

    // A spare never receives a Motion, a visible parent or an active
    // touch region. Only the matching real opening can arm it.
    private boolean inert;
    void prepareMini(RecentLanding.Stage size) {
        if (lower || width!=0 || motion!=null) throw new IllegalStateException();
        mode=Motion.Mode.MINI;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        int raster=PIXEL_MINI ? LiftDock.miniRaster(size,d) : 0;
        int w=raster!=0 ? raster : Math.min(size.width(),Math.round(156*d));
        sizeHost(w,raster!=0 ? DockLaunch.COVER_HEIGHT : compactHeight(w,size.width(),size.height()),true);
    }

    void adoptMini(TaskWindow window,SurfaceControl.Transaction tx) {
        if (!inert || motion!=null || layer==null || !layer.isValid())
            throw new IllegalStateException();
        sizeHost(width,height,false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        owner=window;
        tx.reparent(layer,window.layerTask());
    }

    boolean inert() { return inert; }

    boolean coldFooter() { return lower && host==null && width==0 && motion==null; }

    // Only for a fresh, hidden child. No motion, input, or accessibility
    // until layoutFor arms the real strip in the normal task transaction.
    void stageFooter(Motion m) {
        if (!coldFooter()) throw new IllegalStateException();
        ensureHost();
        strip=new FooterGeometry(m.displayWidth,m.displayHeight);
        strip.update(Math.round(m.w),span,barSpan);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        sizeHost(strip.buffer,cornerHeight,true);
    }

    boolean stagedFooter() {
        return lower && inert && motion==null && layer!=null && layer.isValid() && isLaidOut();
    }

    private void sizeHost(int w,int h,boolean disabled) {
        if (width==w && height==h && inert==disabled) return;
        WindowManager.LayoutParams lp=new WindowManager.LayoutParams(w,h,
                WindowManager.LayoutParams.TYPE_APPLICATION,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE |
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL |
                (disabled ? WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE : 0) |
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED, PixelFormat.TRANSLUCENT);
        lp.setTitle("PadFlow");
        if (width==0) callMethod(host,"setView",this,lp);
        else callMethod(host,"relayout",lp);
        width=w; height=h; inert=disabled;
    }

    void layoutFor(Motion m,SurfaceControl.Transaction tx,Motion.Mode visual,boolean separateGlyph) {
        boolean compact=visual!=Motion.Mode.NORMAL;
        if (lower && compact) {
            parkedFooter=visual==Motion.Mode.TAB;
            hideUntilReady(tx);
            return;
        }
        // Stretch a small, mostly transparent input surface over a compact task. No
        // full task-sized buffer, screenshot, readback or second app instance.
        // A fitted parent has a smaller matrix, not a smaller task buffer.
        // Size the normal buffers once; followResize handles parent scaling.
        float unit=compact ? 1 : m.fit.zoom;
        int visibleWidth=Math.max(1,Math.round(m.w*unit));
        if (lower && strip==null) strip=new FooterGeometry(m.displayWidth,m.displayHeight);
        int w=lower ? strip.buffer : Math.min(visibleWidth,Math.round((compact ? 156 : 76)*d));
        if (!compact && title!=null) w=title.width();
        int h=compact ? compactHeight(w,m.w,m.h) :
                lower ? cornerHeight : Math.round(24*d);
        if (compact && PIXEL_MINI) {
            int raster=LiftDock.miniRaster(m.displayWidth,m.displayHeight,d,m.w,m.h);
            if (raster!=0) {
                w=raster;
                h=DockLaunch.COVER_HEIGHT;
            }
        }
        if (visual==Motion.Mode.TAB) {
            // The full host is the hit target. Both dimensions cancel out
            // in the child scale below, including the physical touch bounds.
            boolean mini=PIXEL_MINI && (mode==Motion.Mode.MINI || mode==Motion.Mode.TAB) &&
                    GripProjection.miniBackdrop(separateGlyph,width,height,w,h,m.bubble.size) &&
                    isLaidOut() && !isLayoutRequested() && getWidth()==width && getHeight()==height;
            boolean title=(mode==Motion.Mode.NORMAL || mode==Motion.Mode.TAB) &&
                    GripProjection.tabRaster(separateGlyph,width,height,m.bubble.size);
            if (motion==m && !inert && (mini || title)) {
                w=width;
                h=height;
            } else w=h=m.bubble.size;
        }
        boolean staged=lower && inert;
        // A parked footer was hidden, not detached. A focus repaint
        // does not change its neutral bar or corner artwork.
        boolean sameStrip=lower && strip.visible==visibleWidth && width==w && height==h;
        boolean reuseInk=sameStrip && (staged || (parkedFooter && reusable(m) &&
                !pressStart && isLaidOut() && !isLayoutRequested() && !isDirty()));
        if (android.os.Trace.isEnabled()) {
            if (!lower && mode==Motion.Mode.TAB && visual==Motion.Mode.NORMAL)
                android.os.Trace.setCounter("PadFlow.tabRaster",w==width && h==height ? 1 : 0);
            if (!lower && mode==Motion.Mode.TAB && visual==Motion.Mode.MINI)
                android.os.Trace.setCounter("PadFlow.tabMiniRaster",w==width && h==height ? 1 : 0);
            if (parkedFooter) android.os.Trace.setCounter("PadFlow.tabFooter",reuseInk ? 1 : 0);
        }
        parkedFooter=false;
        if (staged) setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        sizeHost(w,h,false);
        if (lower && (strip.update(visibleWidth,span,barSpan) || staged)) {
            Region hit=new Region(0,0,strip.corner,h);
            hit.union(new Rect(w-strip.corner,0,w,h));
            hit.union(new Rect(w/2-strip.middle,h-barHeight,w/2+strip.middle,h));
            IInterface window=(IInterface)callMethod(host,"getWindowToken");
            callMethod(manager,"setTouchRegion",window.asBinder(),hit);
        }
        settlingMouse=false;
        hover=null;
        if (visual!=Motion.Mode.MINI) releaseMiniPress();
        mode=visual;
        if (!lower) {
            stopPulse();
            pressedTitle=false;
            fade.reset(compact ? 255 : dotTarget());
        }
        if (mode!=Motion.Mode.TAB) { icon=null; fallback=null; sharedIcon=false; }
        motion=m;
        rightSide=m.dockedRight();
        if (!lower) setContentDescription(mode==Motion.Mode.MINI ?
                "轻点还原，双击全屏，拖动下角放大，向上甩出最小化" :
                mode==Motion.Mode.TAB ? "轻点还原，向内拉展开，拖到另一侧边缘换边" : "拖动小窗，轻点打开窗口菜单，向侧面甩动收纳");
        // A staged or reused strip has the same neutral corners and bar.
        // Always arm the input region above, but don't dirty it again.
        if (!reuseInk) invalidate();
        tx.setLayer(layer,1_000_000+(lower?0:1)).setVisibility(layer,true);
        if (compact) tx.setScale(layer,m.w/w,m.h/h).setPosition(layer,0,0);
    }

    // Use the requested host sizes, not View.getWidth() while a relayout is
    // pending. Apply both child transforms in the parent task transaction.
    void followResize(GripLayer foot,GripProjection p,SurfaceControl.Transaction tx,
                      float taskWidth,float sx,int taskHeight,float sy,boolean reset) {
        int changes=p.update(taskWidth,taskHeight,sx,sy,
                width,height,foot.width,foot.height,reset);
        if ((changes&GripProjection.TOP)!=0) {
            float x=title==null ? p.topX : title.x(p.topX,p.topScale);
            tx.setScale(layer,p.topScale,p.vertical).setPosition(layer,x,0);
        }
        if ((changes&GripProjection.BOTTOM)!=0)
            tx.setScale(foot.layer,p.bottomScale,p.vertical).setPosition(foot.layer,0,p.bottomY);
    }

    void badge(android.app.ActivityManager.TaskDescription description,boolean shared) {
        if (sharedIcon==shared && (shared || fallback==description)) return;
        sharedIcon=shared;
        fallback=shared ? null : description;
        icon=null;
        if (fallback!=null) {
            // Only use the icon already associated with this task. No file or
            // package manager reads on the frame path.
            try {
                Icon raw=(Icon)callMethod(description,"getRawIcon");
                if (raw!=null && (raw.getType()==Icon.TYPE_BITMAP || raw.getType()==Icon.TYPE_ADAPTIVE_BITMAP))
                    icon=(Bitmap)callMethod(raw,"getBitmap");
            }
            catch (Throwable unavailable) { icon=null; }
        }
        invalidate();
    }

    @Override protected void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config);
        if (mode==Motion.Mode.TAB) invalidate();
    }

    void hideUntilReady(SurfaceControl.Transaction tx) {
        if (layer!=null) tx.setVisibility(layer,false);
    }

    void opacity(SurfaceControl.Transaction tx,float alpha) {
        if (layer==null) return;
        visibility=alpha;
        if (!lower && mode==Motion.Mode.NORMAL) {
            if (alpha==0) {
                stopPulse();
                fade.reset(dotTarget());
            }
            alpha=fade.opacity(alpha);
        }
        if (lastAlpha!=alpha) {
            tx.setAlpha(layer,alpha);
            lastAlpha=alpha;
            if (!lower && mode==Motion.Mode.NORMAL)
                CaptionDots.trace(false,dotLight,Math.round(alpha*255));
        }
    }

    // Shared by the launcher child and the Shell grip. Do not tint the
    // rectangular input bounds outside the rounded mini, even for one frame.
    static final class MiniInk {
        static void draw(Canvas c,Paint p,int w,int h,float d,boolean pressed,boolean zone) {
            // The outer edge of a pressed 2 dp stroke meets the 12 dp
            // task clip. Keep all other buffer geometries unchanged.
            float r=d==1.75f && h==DockLaunch.COVER_HEIGHT && (w==192 || w==224) ?
                    Math.round(12*d)-d : 13*d;
            if (pressed) {
                p.setStyle(Paint.Style.FILL);
                p.setColor(0x1cffffff);
                c.drawRoundRect(d,d,w-d,h-d,r,r,p);
            }
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth((zone || pressed ? 2 : 1)*d);
            p.setColor(zone ? 0xff63e4c8 : pressed ? 0xffffffff : 0x66ffffff);
            c.drawRoundRect(d,d,w-d,h-d,r,r,p);
        }
    }

    private final MiniTap.Press miniPress=new MiniTap.Press();
    private final Runnable expirePress=this::releaseMiniPress;
    private static int pressReports;
    private boolean reportPress;

    void pressMini(long down) {
        if (lower || mode!=Motion.Mode.MINI || !isAttachedToWindow()) return;
        removeCallbacks(expirePress);
        long now=android.os.SystemClock.uptimeMillis();
        if (miniPress.begin(down,now)) {
            reportPress=pressReports<8;
            postDelayed(expirePress,miniPress.deadline()-now);
        }
        invalidate();
    }

    void releaseMiniPress() {
        if (!miniPress.clear()) return;
        removeCallbacks(expirePress);
        invalidate();
    }

    void pressTitle(boolean pressed) {
        if (lower || mode!=Motion.Mode.NORMAL || pressed==pressedTitle) return;
        pressedTitle=pressed;
        syncDots();
    }

    private int dotTarget() {
        return CaptionDots.alpha(dotFocused,pressedTitle || zone>=0 || hover==Motion.Grip.MOVE);
    }

    // Only the small child changes opacity. Never schedule a task paint,
    // modify geometry, or generate a new buffer to animate its dots.
    private void syncDots() {
        if (lower || layer==null || mode!=Motion.Mode.NORMAL) return;
        int target=dotTarget();
        if (visibility==0) { fade.reset(target); return; }
        fade.aim(target,System.nanoTime(),android.animation.ValueAnimator.getDurationScale());
        if (!fade.moving() && fade.opacity(visibility)==lastAlpha) {
            stopPulse();
            return;
        }
        if (clock==null) clock=Choreographer.getInstance();
        if (!scheduled) {
            clock.postVsyncCallback(this);
            scheduled=true;
        }
    }

    private void stopPulse() {
        if (scheduled) clock.removeVsyncCallback(this);
        scheduled=false;
    }

    @Override public void onVsync(Choreographer.FrameData data) {
        if (!scheduled) return;
        scheduled=false;
        if (layer==null || !layer.isValid() || mode!=Motion.Mode.NORMAL || visibility==0) return;
        try {
            fade.step(data.getFrameTimeNanos());
            if (lastAlpha!=fade.opacity(visibility)) {
                if (pulse==null) pulse=new SurfaceControl.Transaction();
                opacity(pulse,visibility);
                long id=data.getPreferredFrameTimeline().getVsyncId();
                if (id>=0) pulse.setFrameTimeline(id);
                pulse.apply();
            }
            if (fade.moving()) {
                clock.postVsyncCallback(this);
                scheduled=true;
            }
        } catch (RuntimeException | LinkageError unavailable) {
            if (pulse!=null) { pulse.close(); pulse=null; }
            lastAlpha=-1; // next owner transaction repairs the child
            fade.reset(dotTarget());
        }
    }

    // React to contact before exceeding touch slop, without moving the task
    // or submitting frames while the finger is stationary.
    void pressCorner(Motion.Grip next) {
        if (pressedCorner==next) return;
        pressedCorner=next;
        pressStart=next!=null && android.animation.ValueAnimator.areAnimatorsEnabled();
        invalidate();
    }

    void hint(int value) {
        // The wide footer paints a single active color. Changing the label
        // while still active requires a header redraw only.
        if (lower && value>=0) value=0;
        if (zone!=value) { zone=value; syncDots(); invalidate(); }
    }

    private Motion.Grip hit(MotionEvent e,int index) {
        return GripPointer.hit(motion,mode,lower,width,height,
                lower ? strip.corner : span,lower ? strip.middle : barSpan,barHeight,
                e.getX(index),e.getY(index));
    }

    void mouseReleased(float x,float y) {
        if (!lower) return;
        settlingMouse=true;
        releasedX=x; releasedY=y;
        setPointerIcon(null); // asks this ViewRoot to refresh its own last hover
    }

    private Motion.Grip pointer(MotionEvent e,int index) {
        if (settlingMouse) {
            if (Math.abs(e.getRawX(index)-releasedX)<.5f && Math.abs(e.getRawY(index)-releasedY)<.5f)
                return GripPointer.landing(motion,span,barSpan,barHeight,height,releasedX,releasedY);
            settlingMouse=false;
        }
        return hit(e,index);
    }

    @Override public PointerIcon onResolvePointerIcon(MotionEvent e,int index) {
        if (motion==null) return null;
        if (!e.isFromSource(InputDevice.SOURCE_MOUSE)) return super.onResolvePointerIcon(e,index);
        return PointerIcon.getSystemIcon(getContext(),GripPointer.icon(pointer(e,index),mode));
    }

    @Override public boolean onHoverEvent(MotionEvent e) {
        if (motion==null) return false;
        if (!e.isFromSource(InputDevice.SOURCE_MOUSE)) return super.onHoverEvent(e);
        Motion.Grip next=e.getActionMasked()==MotionEvent.ACTION_HOVER_EXIT ? null : pointer(e,0);
        if (next!=hover) {
            hover=next;
            if (!lower && mode==Motion.Mode.NORMAL) syncDots();
            else invalidate();
        }
        return true;
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (motion==null) return false;
        Motion.Grip grip=null;
        if (e.getActionMasked()==MotionEvent.ACTION_DOWN) {
            settlingMouse=false;
            if (!GripPointer.primary(e.isFromSource(InputDevice.SOURCE_MOUSE),e.getButtonState()))
                return false;
            grip=hit(e,0);
            if (grip==null) return false;
        }
        // Only DOWN chooses the handle. MOVE and UP can be outside the original region.
        if (owner.isTap(this,grip,e)) performClick();
        return true;
    }

    @Override public boolean performClick() {
        if (motion==null) return false;
        if (lower) return false;
        super.performClick();
        return owner.captionClick();
    }

    @Override protected void onDraw(Canvas c) {
        float cx=getWidth()*.5f, cy=getHeight()*.5f;
        paint.setStyle(Paint.Style.FILL);
        if (mode==Motion.Mode.TAB) {
            // Back the task completely. The task leash rounds both the
            // background and the independent glyph in one operation.
            // Host resolution and display aspect are independent. Keep
            // preview strokes and a late icon fallback in square space.
            int save=c.save();
            if (getWidth()!=getHeight()) c.scale(1,getHeight()/(float)getWidth());
            cy=cx;
            float u=getWidth()/64f;
            boolean night=(getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                    ==Configuration.UI_MODE_NIGHT_YES;
            int badgeColor=night ? 0xff262626 : Color.WHITE;
            c.drawColor(badgeColor);
            if (!sharedIcon && icon!=null && !icon.isRecycled() &&
                    (c.isHardwareAccelerated() || icon.getConfig()!=Bitmap.Config.HARDWARE)) {
                float r=28*u;
                iconRect.set(cx-r,cy-r,cx+r,cy+r);
                paint.setColor(Color.WHITE);
                paint.setFilterBitmap(true);
                c.drawBitmap(icon,null,iconRect,paint);
            } else if (!sharedIcon) {
                // The middle 16 dp are outside the screen on either edge.
                // Keep the fallback affordance in the exposed strip.
                paint.setColor(Color.luminance(badgeColor)>.4f ? 0xff152e50 : 0xffe2f2ff);
                float dir=rightSide ? 1 : -1;
                float x=cx-dir*20*u;
                paint.setStrokeWidth(3*u);
                c.drawLine(x-dir*3*u,cy,x+dir*3*u,cy-7*u,paint);
                c.drawLine(x-dir*3*u,cy,x+dir*3*u,cy+7*u,paint);
            }
            if (zone==7) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(3*u);
                paint.setColor(0xff63e4c8);
                c.drawRoundRect(2*u,2*u,getWidth()-2*u,getWidth()-2*u,16*u,16*u,paint);
            }
            c.restoreToCount(save);
        } else if (mode==Motion.Mode.MINI) {
            // Reuse the mini border buffer. No resize or change of hit area
            // while the recognizer still accepts a second tap or a drag.
            boolean pressed=zone<0 && miniPress.visible(android.os.SystemClock.uptimeMillis());
            MiniInk.draw(c,paint,getWidth(),getHeight(),d,pressed,zone>=0);
            if (pressed && reportPress) {
                reportPress=false;
                pressReports++;
                long age=android.os.SystemClock.uptimeMillis()-miniPress.deadline()+MiniTap.WINDOW_MS;
                android.util.Log.d("PadFlowLift","mini press draw ms="+age);
            }
            corners(c,11*d,getWidth());
            if (zone==CornerDrop.FULL) caption(c,cx,cy,"松手全屏");
        } else if (lower) {
            int save=c.save();
            c.scale(strip.canvasScale,1);
            cx=strip.visible*.5f;
            float y=getHeight()-9*d;
            // Keep the middle bar's touch region small even though the
            // corner touch regions extend further inside the task.
            paint.setColor(0x9909101b);
            c.drawRoundRect(cx-33*d,y-3*d,cx+33*d,y+3*d,3*d,3*d,paint);
            paint.setColor(zone>=0 || hover==Motion.Grip.BAR ? 0xff63e4c8 : 0xf5ffffff);
            c.drawRoundRect(cx-32*d,y-2*d,cx+32*d,y+2*d,2*d,2*d,paint);
            corners(c,14*d,strip.visible);
            c.restoreToCount(save);
            // Bridge the pre-slop frame with a two-step accent, not a timer
            // or a task resize. A cancelled press can never relight itself.
            if (pressStart) {
                pressStart=false;
                if (zone<0 && hover!=pressedCorner) postInvalidateOnAnimation();
            }
        } else if (TitleDrop.side(zone)) {
            caption(c,cx,cy,TitleDrop.label(zone));
        } else if (CornerDrop.hasLabel(zone)) {
            caption(c,cx,cy,zone==CornerDrop.FULL ? "松手全屏" :
                    zone==CornerDrop.SWITCH ? "迷你窗" : RatioLevels.label(zone));
        } else {
            CaptionDots.paint(c,paint,cx,cy,d,dotLight,255);
        }
    }

    private void corners(Canvas c,float radius,int spanWidth) {
        float y=getHeight()-5*d-radius;
        paint.setStyle(Paint.Style.STROKE);
        for (int i=0;i<2;i++) {
            paint.setStrokeWidth((i==0 ? 4 : 2.5f)*d);
            float a=5*d,b=spanWidth-a;
            paint.setColor(cornerColor(i,Motion.Grip.LEFT));
            c.drawArc(a,y-radius,a+2*radius,y+radius,96,78,false,paint);
            paint.setColor(cornerColor(i,Motion.Grip.RIGHT));
            c.drawArc(b-2*radius,y-radius,b,y+radius,6,78,false,paint);
        }
    }

    private int cornerColor(int pass,Motion.Grip side) {
        if (pass==0) return 0x99101827;
        if (zone>=0 || hover==side) return 0xff63e4c8;
        if (pressedCorner==side) return pressStart ? 0xf3aff2e3 : 0xff63e4c8;
        return 0xe6ffffff;
    }

    private void caption(Canvas c,float cx,float cy,String text) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xf3097369);
        c.drawRoundRect(cx-32*d,cy-10*d,cx+32*d,cy+10*d,10*d,10*d,paint);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(12*d);
        paint.setColor(Color.WHITE);
        c.drawText(text,cx,cy-(paint.ascent()+paint.descent())*.5f,paint);
    }

    void release() {
        releaseMiniPress();
        stopPulse();
        if (pulse!=null) { pulse.close(); pulse=null; }
        icon=null; fallback=null;
        try { if (host!=null) host.release(); } catch (Throwable ignored) {}
        if (layer!=null) {
            try (SurfaceControl.Transaction t=new SurfaceControl.Transaction()) {
                if (layer.isValid()) t.reparent(layer,null).apply();
            } catch (Throwable ignored) {}
            layer.release();
        }
        host=null; layer=null; manager=null;
    }
}
