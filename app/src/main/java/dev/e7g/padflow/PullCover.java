package dev.e7g.padflow;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import java.lang.ref.WeakReference;
import java.util.concurrent.ForkJoinPool;

/** A drawing in the existing shade. No window, input surface, row snapshot
 * or notification content. The launch is never delayed for this effect. */
@android.annotation.SuppressLint("ViewConstructor")
final class PullCover extends View {
    static final String PROMPT="下拉打开小窗";
    interface Source { void frame(float phase); }
    private static int samples;
    private final ViewGroup host;
    private final int rotation;
    private final boolean releaseOnly;
    private final float d;
    private final int fill;
    private final RectF origin,box=new RectF(),glyph=new RectF();
    private final Paint brush=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Runnable timeout=this::close;
    private Bitmap icon,deferred;
    private float opacity,phase;
    private final EntryPolicy.IconFade fadeIcon=new EntryPolicy.IconFade();
    private boolean glyphDrawn,returning;
    private ValueAnimator flight;
    private EntryPolicy.Reveal reveal;
    private float delay,delayedAlpha;
    private boolean lateReuse;
    private Handler lateAnimator;
    private Runnable finished;
    private boolean closed;
    private PullSurface surface;
    private boolean preparing,prepared,running,tried,readyAtLaunch,paired;
    private int switchedAt=-1;
    private int draws,icons,expansion;
    private int prompts;
    private float position,shown,peak;
    private int limited;
    private float promptTop,promptAlpha,drawnPrompt;
    private final Paint label=new Paint(Paint.ANTI_ALIAS_FLAG);
    private long last,gap,firstFlightGap,flightGap;

    PullCover(ViewGroup host,int left,int top,int width,int height,int rotation,boolean releaseOnly) {
        super(host.getContext());
        this.host=host;
        this.rotation=rotation;
        this.releaseOnly=releaseOnly;
        d=getResources().getDisplayMetrics().density;
        fill=(getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                ==Configuration.UI_MODE_NIGHT_YES ? 0xff272931 : 0xfff6f7fc;
        origin=new RectF(left,top,left+width,top+height);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        int w=host.getWidth(),h=host.getHeight();
        measure(MeasureSpec.makeMeasureSpec(w,MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(h,MeasureSpec.EXACTLY));
        layout(0,0,w,h);
    }

    void prompt(float offset,float alpha) {
        float top=origin.bottom+offset;
        if (promptAlpha==alpha && (alpha==0 || promptTop==top)) return;
        promptTop=top;
        promptAlpha=alpha;
        // track() normally invalidates already. Reversal to zero can
        // update the indicator even when there is no card to draw.
        if (!isDirty()) invalidate();
    }

    // No separate TextView layout or detach on the launch frame. For
    // release-only flings this method never even resolves the font.
    private void drawPrompt(Canvas c) {
        drawnPrompt=0;
        if (promptAlpha<=0 || flight!=null || releaseOnly) return;
        if (prompts++==0) {
            float size=android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP,
                    13,getResources().getDisplayMetrics());
            label.setTextAlign(Paint.Align.CENTER);
            label.setTextSize(size);
            label.setTextSize(EntryPolicy.promptSize(size,label.measureText(PROMPT),90*d));
        }
        float cx=origin.centerX(),cy=promptTop+16*d;
        brush.setColor(0xff275ebc);
        brush.setAlpha(Math.round(239*promptAlpha));
        c.drawRoundRect(cx-52*d,promptTop,cx+52*d,promptTop+32*d,16*d,16*d,brush);
        label.setColor(Color.WHITE);
        label.setAlpha(Math.round(255*promptAlpha));
        c.drawText(PROMPT,cx,cy-(label.ascent()+label.descent())*.5f,label);
        drawnPrompt=promptAlpha;
    }

    void show(String creator) {
        host.getOverlay().add(this);
        // Resolve the creator's installed application icon, never a URI,
        // largeIcon, avatar or custom RemoteViews supplied in a notification.
        WeakReference<PullCover> owner=new WeakReference<>(this);
        PackageManager pm=getContext().getPackageManager();
        int size=Math.max(1,Math.min(192,Math.round(48*d)));
        Handler ui=main;
        try {
            ForkJoinPool.commonPool().execute(()->{
                try {
                    Drawable image=pm.getApplicationIcon(creator).mutate();
                    Bitmap result=Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888);
                    image.setBounds(0,0,size,size);
                    Canvas canvas=new Canvas(result);
                    image.draw(canvas);
                    SideSurface.RoundedIcon.trim(canvas,image.getBounds());
                    result.prepareToDraw();
                    ui.post(()->{
                        PullCover view=owner.get();
                        if (view==null || !view.valid() || !view.fadeIcon.accepts()) return;
                        if (view.returning) { view.deferred=result; return; }
                        view.bindIcon(result);
                    });
                } catch (PackageManager.NameNotFoundException | RuntimeException ignored) { /* glyph */ }
            });
        } catch (RuntimeException ignored) { /* no executor: keep the glyph */ }
    }

    private void bindIcon(Bitmap result) {
        fadeIcon.arrive(glyphDrawn);
        icon=result;
        stageIcon();
        invalidate();
    }

    void returning() { returning=true; fadeIcon.pause(); }

    boolean matches(int left,int top,int width,int height) {
        return returning && !releaseOnly && flight==null && valid() &&
                origin.left==left && origin.top==top && origin.width()==width && origin.height()==height;
    }

    float resumeDrag() {
        returning=false;
        if (deferred!=null) { bindIcon(deferred); deferred=null; }
        return drawnPrompt;
    }

    void track(float shift,float alpha) {
        // After the fade only the system row still moves.
        if (returning && opacity==0 && alpha==0) return;
        box.set(origin.left,origin.top+shift,origin.right,origin.bottom+EntryPolicy.bannerBottom(shift));
        opacity=alpha;
        stageIcon();
        invalidate();
    }

    boolean valid() {
        return !closed && host.isShown() && host.getDisplay()!=null &&
                host.getDisplay().getRotation()==rotation && host.getWidth()==getWidth() &&
                host.getHeight()==getHeight() && host.getWindowVisibility()==VISIBLE;
    }

    private void stageIcon() {
        if (icon==null || preparing || tried || returning || flight!=null || closed ||
                !EntryPolicy.stageIcon(opacity,ValueAnimator.getDurationScale()==1,releaseOnly))
            return;
        prepareSurface();
    }

    // One attempt per gesture. The worker only receives icon pixels and
    // colour; no row, launch token or destination. A reversal never attaches it.
    private void prepareSurface() {
        preparing=true;
        Bitmap pixels=icon;
        PullSurface next=surface=new PullSurface();
        int color=fill;
        float radius=22*d;
        Handler ui=main;
        WeakReference<PullCover> owner=new WeakReference<>(this);
        try {
            ForkJoinPool.commonPool().execute(()->{
                if (!next.prepare(pixels,color,radius)) return;
                if (!ui.post(()->{
                    PullCover view=owner.get();
                    if (view==null || view.closed || view.surface!=next || view.phase>.55f)
                        next.dispose();
                    else view.prepared=true;
                })) next.dispose();
            });
        } catch (RuntimeException busy) { tried=true; }
    }

    private void compose(Handler shell,RectF from,Rect end,float start,float elapsed) {
        if (running || tried || shell==null || reveal==null || icon==null || phase>.55f ||
                shell.getLooper()==Looper.getMainLooper()) return;
        if (!preparing) prepareSurface();
        if (!prepared || !EntryPolicy.iconFits(box.width(),box.height(),icon.getWidth()) ||
                !EntryPolicy.transfer(phase,opacity,fadeIcon.mix(),
                        ValueAnimator.getDurationScale()==1)) return;
        tried=true;
        running=surface.start(host.getRootSurfaceControl(),elapsed,position,opacity,
                shell,reveal,start,from,end,paired);
        if (running) {
            switchedAt=Math.round(elapsed);
            invalidate(); // erase the View in the same shade buffer that shows its child
        }
    }

    void launch(Rect destination,SideArrival.Target target,ShellHandoff.PullHint pending,
                Handler shell,Source source,Runnable done) {
        // No resolved multi-window destination: fade at the release pose.
        Rect end=destination;
        if (end==null) {
            end=new Rect();
            box.round(end);
            if (!end.intersect(0,0,getWidth(),getHeight())) end.setEmpty();
        }
        fly(end,target,pending,shell,source,done);
    }

    private void fly(Rect end,SideArrival.Target target,ShellHandoff.PullHint pending,
                     Handler shell,Source source,Runnable done) {
        finished=done;
        readyAtLaunch=prepared;
        paired=target!=null && target.paired;
        boolean normal=ValueAnimator.getDurationScale()==1;
        boolean guarded=normal && target!=null && target.guardedPair();
        int deadline=guarded ? EntryPolicy.Reveal.PLACED_DEADLINE : EntryPolicy.Reveal.DEADLINE;
        if (!valid() || box.isEmpty() || end.isEmpty() || end.left<0 || end.top<0 ||
                end.right>getWidth() || end.bottom>getHeight() ||
                !main.postDelayed(timeout,deadline+32)) { close(); return; }
        RectF from=new RectF(box);
        float start=opacity;
        flight=ValueAnimator.ofFloat(0,1);
        // Scaled animations keep their original clock and watchdog.
        boolean deferred=target!=null && target.deferred && normal;
        boolean stationary=pending!=null && normal && target==null && releaseOnly;
        long sent=stationary ? SystemClock.elapsedRealtime() : -1;
        if (target!=null && normal && !deferred) reveal=new EntryPolicy.Reveal();
        int duration=reveal==null && !deferred && !stationary ? EntryPolicy.Reveal.TRAVEL : deadline;
        flight.setDuration(duration);
        flight.setInterpolator(null);
        flight.addUpdateListener(a->{
            if (!valid()) { close(); return; }
            float elapsed=a.getAnimatedFraction()*duration;
            if (deferred && reveal==null && target.placed && target.x>=0 && target.y>=0 &&
                    target.x+target.w<=getWidth() && target.y+target.h<=getHeight()) {
                reveal=EntryPolicy.Reveal.admitted(elapsed,guarded);
                if (reveal!=null) {
                    delay=elapsed;
                    delayedAlpha=opacity;
                    end.set(target.x,target.y,target.x+target.w,target.y+target.h);
                }
            }
            // With no MOVE the existing asynchronous lookup may finish
            // a frame after UP. Never change a destination already in flight.
            if (stationary && reveal==null && elapsed<=64) {
                SideBridge.Pull reply=pending.landing;
                if (reply!=null && reply.reuse!=null && reply.plan==null &&
                        reply.placement==SideLanding.Placement.GUARDED) {
                    var r=reply.reuse;
                    var insets=host.getRootWindowInsets();
                    if (insets!=null && r.freshForCover(SystemClock.elapsedRealtime(),sent,rotation,
                            getWidth(),getHeight(),reply.user,insets.isVisible(android.view.WindowInsets.Type.ime()))) {
                        reveal=EntryPolicy.Reveal.admitted(elapsed);
                        if (reveal!=null) {
                            lateReuse=true;
                            lateAnimator=reply.animationHandler();
                            end.set(r.x(),r.y(),r.x()+r.w(),r.y()+r.h());
                            delay=elapsed;
                            delayedAlpha=opacity;
                        }
                    }
                }
            }
            fadeIcon.advance(elapsed);
            elapsed=Math.max(0,elapsed-delay);
            float fade=reveal==null ? Math.min(1,elapsed/EntryPolicy.Reveal.TRAVEL) :
                    reveal.phase(elapsed,target!=null && target.committed,target!=null && target.linked);
            float travel=reveal==null ? fade : reveal.travel(elapsed);
            // Keep the existing compositor admission window and movement metrics.
            phase=lateReuse ? Math.min(1,(elapsed+delay)/EntryPolicy.Reveal.TRAVEL) : travel;
            float p=normal ? EntryPolicy.coverStep(shown,travel) : 1-EntryPolicy.pullReturn(travel);
            if (stationary && !lateReuse) p=0;
            position=p;
            box.set(from.left+(end.left-from.left)*p,from.top+(end.top-from.top)*p,
                    from.right+(end.right-from.right)*p,from.bottom+(end.bottom-from.bottom)*p);
            float initial=(deferred || lateReuse) && reveal!=null ? delayedAlpha : start;
            opacity=EntryPolicy.coverAlpha(initial,fade,reveal);
            source.frame(fade);
            if (fade>=1) close();
            else if (!closed) {
                compose(lateReuse ? lateAnimator : shell,from,end,initial,elapsed);
                if (running && surface.failed) running=false;
                if (!running) invalidate();
            }
        });
        flight.addListener(new AnimatorListenerAdapter(){
            @Override public void onAnimationEnd(Animator animation) { close(); }
        });
        flight.start();
    }

    void close() {
        if (closed) return;
        closed=true;
        main.removeCallbacks(timeout);
        if (flight!=null) {
            flight.removeAllListeners();
            flight.removeAllUpdateListeners();
            flight.cancel();
        }
        if (surface!=null) {
            surface.cancel(switchedAt>=0);
            if (prepared && switchedAt<0) surface.dispose();
        }
        host.getOverlay().remove(this);
        icon=deferred=null;
        if (finished!=null) finished.run();
        if (samples++<8) android.util.Log.d("PadFlowPull","cover draws="+draws+
                " icons="+icons+" blend="+fadeIcon.blending()+" flight="+expansion+" maxGapMs="+gap+
                " joinMs="+firstFlightGap+" flightGapMs="+flightGap+" upOnly="+releaseOnly+
                " admittedMs="+Math.round(delay)+" lateReuse="+lateReuse+" joined="+(reveal!=null && reveal.joined)+" prompts="+prompts+
                " limited="+limited+" peakPermille="+Math.round(peak*1000)+
                " readyAtLaunch="+readyAtLaunch+" switchMs="+switchedAt+" pulses="+(surface==null ? 0 : surface.pulses)+
                " fallback="+(surface!=null && surface.failed));
    }

    @Override protected void onDraw(Canvas c) {
        if (closed || running) return;
        drawPrompt(c);
        if (opacity<=0 || box.isEmpty()) return;
        long now=SystemClock.uptimeMillis();
        if (draws++>0) {
            gap=Math.max(gap,now-last);
            if (flight!=null) {
                if (expansion==0) firstFlightGap=now-last;
                else flightGap=Math.max(flightGap,now-last);
            }
        }
        last=now;
        if (flight!=null) {
            expansion++;
            // onDraw can lag several callbacks. Never advance the reference
            // for intermediate animator values that weren't drawn.
            peak=Math.max(peak,position-shown);
            if (position+.0001f<1-EntryPolicy.pullReturn(phase)) limited++;
            shown=position;
        }
        float radius=Math.min(22*d,box.height()*.5f);
        brush.setColor(fill);
        brush.setAlpha(Math.round(255*opacity));
        c.drawRoundRect(box,radius,radius,brush);
        float alpha=EntryPolicy.bannerIcon(opacity);
        if (alpha<=0) { fadeIcon.pause(); return; }
        float r=Math.min(24*d,Math.min(box.width(),box.height())*.35f);
        float x=box.centerX(),y=box.centerY();
        glyph.set(x-r,y-r,x+r,y+r);
        boolean dragging=flight==null && !returning && fadeIcon.blending();
        if (dragging) fadeIcon.drag(now,ValueAnimator.getDurationScale());
        float mix=icon==null ? 0 : fadeIcon.mix();
        if (dragging && mix<1) postInvalidateOnAnimation();
        if (mix<1) {
            glyphDrawn=true;
            int weight=Math.round(255*alpha*(1-mix));
            brush.setColor(0xff386bda);
            brush.setAlpha(weight);
            float inset=r/24,corner=14*inset;
            c.drawRoundRect(x-r+inset,y-r+inset,x+r-inset,y+r-inset,corner,corner,brush);
            brush.setColor(Color.WHITE);
            brush.setAlpha(weight);
            c.drawRoundRect(x-r*.58f,y-r*.45f,x+r*.58f,y+r*.45f,3*d,3*d,brush);
        }
        if (mix>0) {
            icons++;
            brush.setColor(Color.WHITE);
            brush.setAlpha(Math.round(255*alpha*mix));
            c.drawBitmap(icon,null,glyph,brush);
        }
    }
}
