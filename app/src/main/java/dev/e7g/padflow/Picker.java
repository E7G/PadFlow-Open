package dev.e7g.padflow;

import android.app.Activity;
import android.app.ActivityOptions;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Insets;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import java.text.Collator;
import java.util.ArrayList;

/** No exported command channel: a launch is always an explicit user selection. */
public class Picker extends Activity {
    /** Stores bounded rail placement and visual preferences. No system settings. */
    public static final class RailStore extends android.content.BroadcastReceiver {
        // Main looper only. No Activity or task references. An app restart
        // gets a fresh mailbox on the next settings visit.
        private static Messenger changes;
        private static void update(int hidden) {
            if (changes==null || !SideRail.validFlags(hidden)) return;
            try { changes.send(Message.obtain(null,SideRail.CHANGED,0,hidden)); }
            catch (android.os.RemoteException | RuntimeException gone) { changes=null; }
        }

        @Override public void onReceive(android.content.Context ctx,Intent intent) {
            String key=SideRail.STORE;
            String system="com.android.systemui";
            if (!key.equals(intent.getAction()) || !system.equals(getSentFromPackage())) return;
            try {
                if (getSentFromUid()!=ctx.getPackageManager().getPackageUid(system,0)) return;
                var prefs=ctx.getSharedPreferences("sidebar",MODE_PRIVATE);
                if (intent.hasExtra(key)) {
                    int value=intent.getIntExtra(key,Integer.MAX_VALUE);
                    if (!SideRail.valid(value)) return;
                    if (value==0) prefs.edit().remove(key).apply();
                    else prefs.edit().putInt(key,value).apply();
                } else {
                    Messenger reply=intent.getParcelableExtra("reply",Messenger.class);
                    if (reply==null) return;
                    Message state=Message.obtain();
                    state.arg1=prefs.getInt(key,0);
                    state.arg2=prefs.getInt("hidden",0);
                    reply.send(state);
                    changes=reply;
                }
            } catch (PackageManager.NameNotFoundException | android.os.RemoteException | RuntimeException ignored) {
                // The handle remains usable without persistence.
            }
        }
    }

    public static final class Side extends Picker {}
    private final boolean side=this instanceof Side;
    private record Entry(String name, String pinKey, ComponentName component, String initial) {}
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final PickerIndex.Loader loader=new PickerIndex.Loader();
    // Only accessed by the expiring spelling worker, never by a row or
    // by the UI thread. A panel with no Han labels never creates ICU.
    private static final ThreadLocal<android.icu.text.Transliterator> reading=
            ThreadLocal.withInitial(()->android.icu.text.Transliterator.getInstance("Han-Latin"));
    static String romanize(String label) { return reading.get().transliterate(label); }
    private final android.util.LruCache<ComponentName,SideSurface.Art> icons=
            new android.util.LruCache<>(32);
    private android.graphics.drawable.Drawable original(ComponentName app) {
        var art=icons.get(app);
        return art==null ? null : art.source();
    }
    private final SideTap.Plate<android.graphics.Bitmap> plate=new SideTap.Plate<>();
    private boolean warmRequested;

    private void discardPlate() {
        discardHost();
        var image=plate.discard();
        if (image!=null) image.recycle();
    }

    @Override protected void onDestroy() {
        forgetBack();
        cancelTap();
        endHandoff();
        discardPlate();
        loader.close();
        super.onDestroy();
    }
    private boolean launchPending;
    private DropPreview preparing;
    private void cancelTap() {
        if (preparing==null) return;
        DropPreview old=preparing;
        preparing=null;
        old.close();
    }

    @Override protected void onPause() {
        if (railPanel!=null) railPanel.pause();
        refreshing=null;
        if (conversion!=null) mainHandler.removeCallbacks(conversion);
        conversion=null;
        if (checking!=null) mainHandler.removeCallbacks(checking);
        checking=null;
        discardPlate();
        cancelTap();
        super.onPause();
    }
    private DropPreview handoff;
    private final Runnable handoffTimeout=this::endHandoff;

    private void endHandoff() {
        if (handoff==null) return;
        DropPreview old=handoff;
        handoff=null;
        mainHandler.removeCallbacks(handoffTimeout);
        old.close();
        if (!isFinishing() && !isDestroyed()) finish();
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        if (side && preparing!=null && !preparing.gate.confirmed() &&
                event.getActionMasked()==MotionEvent.ACTION_DOWN) cancelTap();
        if (!side) return super.dispatchTouchEvent(event);
        int action=event.getActionMasked();
        if (action==MotionEvent.ACTION_DOWN || action==MotionEvent.ACTION_CANCEL ||
                event.getPointerCount()!=1) discardPress();
        try {
            return launchPending || conversion!=null || checking!=null || (preparing!=null && preparing.gate.confirmed()) ||
                    super.dispatchTouchEvent(event);
        } finally {
            // The View click can be posted later. The pressed artwork must
            // already have moved to the normal click gate, or be discarded.
            if (action==MotionEvent.ACTION_UP) discardPress();
        }
    }
    private Messenger split,convert;
    private ComponentName currentEntry;
    private boolean compact;
    private int railHeight,expandedWidth;
    private SideRail.Host panelHost;
    private RailPanel railPanel;
    private SideRail.Panel folded;
    private SideRail.Anchor bookmark;
    private android.window.OnBackInvokedCallback foldBack;

    private void forgetBack() {
        if (foldBack==null) return;
        getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(foldBack);
        foldBack=null;
    }

    private void preferences() {
        var prefs=getSharedPreferences("sidebar",MODE_PRIVATE);
        int flags=prefs.getInt("hidden",0);
        boolean[] show={(flags&SideRail.HIDE_HANDLE)==0,(flags&SideRail.HIDE_DOTS)==0,
                (flags&SideRail.HIDE_IN_OVERVIEW)==0};
        String[] labels=HostProfile.phone() ? new String[]{"显示侧边栏","显示全屏应用顶部三点"} :
                new String[]{"显示侧边栏","显示全屏应用顶部三点","任务视图中保留悬浮小窗"};
        new android.app.AlertDialog.Builder(this).setTitle("小窗入口")
                .setMultiChoiceItems(labels,show,
                        (dlg,index,on)->show[index]=on)
                .setPositiveButton("完成",(dlg,which)->{
                    int hidden=(show[0] ? 0 : SideRail.HIDE_HANDLE)|(show[1] ? 0 : SideRail.HIDE_DOTS)|
                            (show[2] ? 0 : SideRail.HIDE_IN_OVERVIEW);
                    prefs.edit().putInt("hidden",hidden).apply();
                    RailStore.update(hidden);
                })
                .setNegativeButton("取消",null).show();
    }

    private Runnable conversion;

    private boolean stillCurrent(View row) {
        return row==null ? compact : currentEntry!=null && row.isShown() &&
                currentEntry.equals(row.getTag());
    }

    private void currentWindow(View row) {
        if (convert==null || conversion!=null || checking!=null || launchPending || isFinishing() ||
                !hasWindowFocus() || getDisplay()==null || !stillCurrent(row)) return;
        long sent=android.os.SystemClock.elapsedRealtime();
        if (!SidePair.needsCheck(getIntent().getLongExtra(SidePair.SINCE,-1),sent)) {
            commitCurrent(-1,row);
            return;
        }
        // Do not finish the picker until Shell has seen it above the same
        // live task. Losing focus or a late reply never commits a new click.
        int rotation=getDisplay().getRotation();
        Runnable timeout=()->{
            conversion=null;
            Toast.makeText(this,"请重新打开侧边栏后再试",Toast.LENGTH_SHORT).show();
        };
        Message check=Message.obtain(null,SidePair.CHECK,getTaskId(),0);
        check.getData().putLong("sent",sent);
        check.replyTo=new Messenger(Handler.createAsync(Looper.getMainLooper(),reply->{
            if (reply.sendingUid!=sender || reply.what!=SidePair.CHECK || conversion!=timeout) return true;
            mainHandler.removeCallbacks(timeout);
            conversion=null;
            long age=android.os.SystemClock.elapsedRealtime()-sent;
            if (hasWindowFocus() && stillCurrent(row) && !isFinishing() && !isDestroyed() && !launchPending &&
                    getDisplay()!=null && getDisplay().getRotation()==rotation) {
                if (reply.arg1==1 && age>=0 && age<=SidePair.CHECK_MS) commitCurrent(sent,row);
                else timeout.run();
            }
            return true;
        }));
        conversion=timeout;
        mainHandler.postDelayed(timeout,SidePair.CHECK_MS);
        try { convert.send(check); }
        catch (android.os.RemoteException unavailable) {
            mainHandler.removeCallbacks(timeout);
            timeout.run();
        }
    }

    private void commitCurrent(long sent,View row) {
        try {
            Message click=Message.obtain(null,sent<0 ? SidePair.CURRENT : SidePair.CONFIRM,getTaskId(),0);
            if (row!=null) click.obj=currentEntry;
            if (sent>=0) click.getData().putLong("sent",sent);
            convert.send(click);
            launchPending=true;
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE,0,0);
            finishAndRemoveTask();
        } catch (android.os.RemoteException failure) { finish(); }
    }

    private android.graphics.drawable.GradientDrawable panel(int color,int radius) {
        var bg=new android.graphics.drawable.GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(dp(radius));
        return bg;
    }

    // Keep the input host and the edge fixed. Change only the rounded
    // outline and its fill during the short reveal, not WM size or rows.
    @android.annotation.SuppressLint("ViewConstructor")
    private final class RailPanel extends FrameLayout {
        private final View page;
        private final android.graphics.drawable.GradientDrawable fill;
        private final Rect box=new Rect();
        private final int radius=dp(24);
        private final int safe=SideRail.Reveal.inset(radius);
        private final SideRail.Reveal reveal=new SideRail.Reveal();
        private final Runnable frame=this::nextFrame;
        private long last=-1;
        private int duration;
        private boolean awaitingLayout;

        RailPanel(View content,android.graphics.drawable.GradientDrawable background) {
            super(Picker.this);
            page=content;
            fill=background;
            setWillNotDraw(false);
            setOutlineProvider(new android.view.ViewOutlineProvider() {
                @Override public void getOutline(View view,android.graphics.Outline outline) {
                    if (box.isEmpty()) outline.setEmpty();
                    else outline.setRoundRect(box,radius);
                }
            });
            // Only background and shadow need rounded geometry. Keep the
            // moving clip out of nested app artwork and text masks.
            setElevation(dp(6));
        }

        private final SideRail.Prep prep=new SideRail.Prep();
        private final Runnable advance=this::prepareNext;
        private View[] controls;

        // The views already belong to this activity. Never show, draw,
        // focus, start an IME or attach a second hierarchy to prepare them.
        void prepare(View heading,View hint,SearchView field) {
            if (!prep.pending() || !compact || sender<0) return;
            controls=new View[]{heading,hint,field};
            postDelayed(advance,200);
        }

        private void stopPreparing() {
            if (controls!=null) removeCallbacks(advance);
            controls=null;
            prep.stop();
        }

        private void prepareNext() {
            if (controls==null) return;
            WindowInsets insets=getRootWindowInsets();
            int i=prep.take(android.os.SystemClock.uptimeMillis(),compact && !reveal.running() &&
                    isAttachedToWindow() && hasWindowFocus() && isShown() && !isLayoutRequested() &&
                    getWidth()==panelHost.width() && getHeight()==panelHost.height() &&
                    !isFinishing() && !isDestroyed() && !launchPending && page.hasFocus() &&
                    insets!=null && !insets.isVisible(WindowInsets.Type.ime()));
            if (i<0 || controls[i].getVisibility()!=GONE || controls[i].getParent()!=page) {
                stopPreparing();
                return;
            }
            Insets bars=insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            int width=SideRail.Prep.width(getWidth(),panelHost.inset(),dp(16),bars.left,bars.right);
            if (width<dp(200)) { stopPreparing(); return; }
            View child=controls[i];
            int h=i==2 ? MeasureSpec.makeMeasureSpec(dp(52),MeasureSpec.EXACTLY)
                    : MeasureSpec.makeMeasureSpec(railHeight,MeasureSpec.AT_MOST);
            android.os.Trace.beginSection("PadFlow.panelPrep");
            try {
                child.measure(MeasureSpec.makeMeasureSpec(width,MeasureSpec.EXACTLY),h);
                child.layout(0,0,width,child.getMeasuredHeight());
            } finally {
                android.os.Trace.endSection();
            }
            if (prep.pending()) postOnAnimationDelayed(advance,16);
            else controls=null;
        }

        void pause() {
            stopPreparing();
            settle();
        }

        @Override public void onWindowFocusChanged(boolean focused) {
            if (!focused) pause();
            super.onWindowFocusChanged(focused);
        }

        void changing() {
            stopPreparing();
            // Reversal is not a lifecycle interruption. Keep the visible box.
            stopClock();
            awaitingLayout=true;
            long now=android.os.SystemClock.uptimeMillis();
            duration=SideRail.Reveal.duration(compact,last<0 ? Long.MAX_VALUE : now-last,
                    isShown() && isHardwareAccelerated() && hasWindowFocus() &&
                    android.animation.ValueAnimator.areAnimatorsEnabled() &&
                    !getContext().getSystemService(android.view.accessibility.AccessibilityManager.class)
                            .isTouchExplorationEnabled(),android.animation.ValueAnimator.getDurationScale());
            last=now;
        }

        private void bounds(int w,int h) {
            int x=SideRail.Reveal.left(fromLeft,getWidth(),panelHost.inset(),w);
            int y=page.getTop()+(page.getHeight()-h)/2;
            if (box.left==x && box.top==y && box.width()==w && box.height()==h) return;
            box.set(x,y,x+w,y+h);
            fill.setBounds(box);
            invalidateOutline();
            invalidate();
            if (android.os.Trace.isEnabled()) android.os.Trace.setCounter("PadFlow.panelWidth",w);
        }

        @Override protected void onDraw(android.graphics.Canvas canvas) {
            super.onDraw(canvas);
            fill.draw(canvas);
        }

        @Override protected void dispatchDraw(android.graphics.Canvas canvas) {
            int saved=canvas.save();
            try {
                if (canvas.clipRect(box.left+safe,box.top+safe,box.right-safe,box.bottom-safe))
                    super.dispatchDraw(canvas);
            } finally {
                canvas.restoreToCount(saved);
            }
        }

        @Override protected void onLayout(boolean changed,int l,int t,int r,int b) {
            super.onLayout(changed,l,t,r,b);
            awaitingLayout=false;
            int ms=duration;
            duration=0;
            int w=page.getWidth(),h=page.getHeight();
            if (!changed && ms==0 && reveal.running() && reveal.targets(w,h)) return;
            stopClock();
            if (changed || ms==0 || box.isEmpty() || (w==box.width() && h==box.height()) ||
                    getWidth()!=panelHost.width() || getHeight()!=panelHost.height()) {
                bounds(w,h);
                return;
            }
            reveal.start(box.width(),box.height(),w,h,ms,
                    android.view.animation.AnimationUtils.currentAnimationTimeMillis(),
                    android.os.SystemClock.uptimeMillis()-last);
            present();
        }

        private void nextFrame() {
            if (!reveal.running()) return;
            if (!hasWindowFocus() || !isShown() ||
                    !android.animation.ValueAnimator.areAnimatorsEnabled() ||
                    android.animation.ValueAnimator.getDurationScale()!=1) {
                settle();
                return;
            }
            reveal.advance(android.view.animation.AnimationUtils.currentAnimationTimeMillis());
            present();
        }

        private void present() {
            bounds(reveal.width(),reveal.height());
            if (reveal.running()) postOnAnimation(frame);
        }

        private void stopClock() {
            duration=0;
            if (reveal.running()) removeCallbacks(frame);
            reveal.stop();
        }

        void settle() {
            boolean moving=reveal.running();
            stopClock();
            if (moving) bounds(page.getWidth(),page.getHeight());
        }

        @Override protected void onDetachedFromWindow() {
            pause();
            super.onDetachedFromWindow();
        }

        @Override public boolean dispatchTouchEvent(MotionEvent event) {
            if (event.getActionMasked()==MotionEvent.ACTION_DOWN) {
                stopPreparing();
                float x=event.getX(),y=event.getY();
                boolean outside=SideRail.Host.outside(true,x,y,page.getLeft(),page.getTop(),
                        page.getRight(),page.getBottom());
                SideRail.Host.Press hit=SideRail.Host.press(outside,awaitingLayout,reveal.running(),
                        x,y,box.left,box.top,box.right,box.bottom,radius,safe);
                if (android.os.Trace.isEnabled())
                    android.os.Trace.setCounter("PadFlow.panelHit",hit.ordinal());
                if (hit==SideRail.Host.Press.DISMISS) {
                    if (hasWindowFocus() && !isFinishing() && !launchPending) finish();
                    return true;
                }
                if (hit==SideRail.Host.Press.SETTLE) { settle(); return true; }
            }
            return super.dispatchTouchEvent(event);
        }
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility") // Adjacent labelled fold button
    private void headerSweep(TextView title,ImageButton fold) {
        SideRail.Sweep swipe=new SideRail.Sweep();
        int slop=ViewConfiguration.get(this).getScaledTouchSlop();
        float density=getResources().getDisplayMetrics().density;
        title.setFilterTouchesWhenObscured(true);
        title.setOnTouchListener((v,e)->{
            int a=e.getActionMasked();
            if (compact || e.getPointerCount()!=1 || !hasWindowFocus() || (e.getFlags()&3)!=0 ||
                    (a!=MotionEvent.ACTION_DOWN && a!=MotionEvent.ACTION_MOVE && a!=MotionEvent.ACTION_UP)) {
                swipe.reset();
                return true;
            }
            int id=e.getPointerId(0);
            if (a==MotionEvent.ACTION_DOWN) swipe.begin(id,e.getX(),e.getY(),e.getEventTime());
            else {
                for (int i=0;i<e.getHistorySize();i++)
                    swipe.sample(id,e.getHistoricalX(i),e.getHistoricalY(i),e.getHistoricalEventTime(i),
                            false,fromLeft,slop,density);
                if (swipe.sample(id,e.getX(),e.getY(),e.getEventTime(),a==MotionEvent.ACTION_UP,
                        fromLeft,slop,density)) fold.performClick();
            }
            return true;
        });
    }

    private enum Tool { CURRENT, ALL, FOLD, CLOSE }

    private ImageButton railButton(Tool action) {
        boolean convertButton=action==Tool.CURRENT;
        boolean night=getResources().getConfiguration().isNightModeActive();
        ImageButton button=new ImageButton(this) {
            private final android.graphics.Paint pen=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(android.graphics.Canvas canvas) {
                super.onDraw(canvas);
                float u=getWidth()/48f;
                pen.setColor(convertButton ? (night ? 0xff94bbff : 0xff2266da)
                        : night ? 0xffeceef5 : 0xff373b44);
                pen.setStyle(android.graphics.Paint.Style.FILL);
                if (action==Tool.CLOSE || action==Tool.FOLD) {
                    pen.setStrokeCap(android.graphics.Paint.Cap.ROUND);
                    pen.setStrokeWidth(2.2f*u);
                    if (action==Tool.CLOSE) {
                        canvas.drawLine(17*u,17*u,31*u,31*u,pen);
                        canvas.drawLine(31*u,17*u,17*u,31*u,pen);
                    } else {
                        boolean rtl=getLayoutDirection()==LAYOUT_DIRECTION_RTL;
                        float tip=(rtl ? 29 : 19)*u,tail=(rtl ? 21 : 27)*u;
                        canvas.drawLine(tail,16*u,tip,24*u,pen);
                        canvas.drawLine(tip,24*u,tail,32*u,pen);
                    }
                } else if (convertButton) {
                    pen.setStyle(android.graphics.Paint.Style.STROKE);
                    pen.setStrokeWidth(2*u);
                    canvas.drawRoundRect(13*u,6*u,35*u,22*u,4*u,4*u,pen);
                    pen.setStyle(android.graphics.Paint.Style.FILL);
                    canvas.drawRoundRect(24*u,13*u,32*u,19*u,1.5f*u,1.5f*u,pen);
                    pen.setTextAlign(android.graphics.Paint.Align.CENTER);
                    pen.setTextSize(10*u);
                    canvas.drawText("转小窗",24*u,38*u,pen);
                } else for (int i=0;i<4;i++) {
                    float x=(i%2)*12*u+13*u,y=(i/2)*12*u+13*u;
                    canvas.drawRoundRect(x,y,x+10*u,y+10*u,3*u,3*u,pen);
                }
            }
        };
        String name=switch(action) {
            case CURRENT -> "当前应用转为小窗";
            case ALL -> "所有应用";
            case FOLD -> "收起列表";
            case CLOSE -> "关闭侧边栏";
        };
        button.setContentDescription(name);
        button.setTooltipText(name);
        button.setFilterTouchesWhenObscured(true);
        if (action==Tool.ALL || action==Tool.FOLD) {
            // These controls disappear in their own click callback. A patterned
            // ripple can outlive the hidden node and resume on the next fold.
            // A stateful fill keeps touch, keyboard and hover feedback without
            // leaving a render-thread animator attached to the hidden button.
            boolean all=action==Tool.ALL;
            int idle=all ? (night ? 0xff393a41 : 0xffebedf2) : 0;
            int active=all ? (night ? 0xff465374 : 0xffcddcf6) : 0x407b91bf;
            var tile=panel(idle,16);
            tile.setColor(new android.content.res.ColorStateList(new int[][]{
                    {android.R.attr.state_pressed}, {android.R.attr.state_focused},
                    {android.R.attr.state_hovered}, {}},new int[]{active,active,active,idle}));
            button.setBackground(tile);
        } else {
            button.setBackground(new android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(0x337b91bf),
                    panel(convertButton ? (night ? 0xff293b57 : 0xffe3eeff) : 0,16),
                    panel(0xffffffff,16)));
        }
        return button;
    }

    private Messenger arrivals;
    private long[] landingHint;
    private boolean needsClearance;
    private static int measured,returns,refreshes;
    private Object refreshing;
    private long checkedAt=-1,soloSince=-1;

    // A delayed reply must not select a row or replay a click. Normal
    // launch and the bounded local fade do not wait for this message.
    private void refreshSolo(long now) {
        int rotation=getDisplay().getRotation();
        int task=getTaskId();
        Message request=Message.obtain(null,SideArrival.REPLACE_SOLO,task,0);
        request.getData().putLong("sent",now);
        checkedAt=now;
        request.replyTo=new Messenger(Handler.createAsync(Looper.getMainLooper(),reply->{
            long at=android.os.SystemClock.elapsedRealtime();
            if (reply.sendingUid==sender && reply.what==SideArrival.REPLACE_SOLO &&
                    reply.replyTo!=null && checkedAt==now && at>=now && at-now<=SideArrival.WAIT_MS &&
                    !launchPending && !isFinishing() && !isDestroyed() && hasWindowFocus() &&
                    getTaskId()==task && getDisplay()!=null && getDisplay().getRotation()==rotation) {
                soloSince=at;
                arrivals=reply.replyTo;
                if (refreshes++<6) android.util.Log.d("PadFlowSide","solo renewed elapsedMs="+(at-now));
            }
            return true;
        }));
        try { arrivals.send(request); }
        catch (android.os.RemoteException | RuntimeException gone) { /* local fade */ }
    }

    // A successful refresh can also prepare a transparent host while the
    // original finger is still down. No icon work, selection or click here.
    private void refreshLanding(SideList list,View touched,long down) {
        long now=android.os.SystemClock.elapsedRealtime();
        if (arrivals==null || sender<0 || getDisplay()==null || !hasWindowFocus() ||
                launchPending || (checkedAt>=0 && now-checkedAt<500)) return;
        if (landingHint==null) {
            if (down>=0 && SideArrival.due(soloSince,now)) refreshSolo(now);
            return;
        }
        if (!SideLanding.needsRefresh(landingHint,getDisplay().getRotation(),now)) return;
        Object key=refreshing=new Object();
        checkedAt=now;
        Message request=Message.obtain(null,SideArrival.REFRESH);
        request.arg1=getTaskId();
        request.replyTo=new Messenger(new Handler(Looper.getMainLooper(),reply->{
            if (refreshing!=key || reply.sendingUid!=sender || reply.what!=SideArrival.REFRESH)
                return true;
            refreshing=null;
            if (launchPending || isFinishing() || isDestroyed() || !hasWindowFocus() ||
                    getDisplay()==null || android.os.SystemClock.elapsedRealtime()-now>SideArrival.WAIT_MS)
                return true;
            long[] fresh=reply.getData().getLongArray(SideLanding.HINT);
            landingHint=fresh!=null && fresh.length==7 && fresh[0]>=now &&
                    fresh[1]==getDisplay().getRotation() ? fresh : null;
            needsClearance=landingHint!=null && reply.getData().getBoolean(SideLanding.CLEARANCE);
            if (landingHint!=null && reply.replyTo!=null) arrivals=reply.replyTo;
            if (landingHint!=null && down>=0 && touched instanceof IconRow icon &&
                    icon.isClickable() && list.row==icon) {
                // The refresh often arrives while the old empty host is still
                // visible. Recheck geometry, not just presence, after the reply.
                if (sparePopup!=null) {
                    warmRow(list,icon,down);
                } else {
                    long[] confirmed=landingHint;
                    warmPress=()->{
                        warmPress=null;
                        if (landingHint==confirmed && list.row==icon && !list.dragging &&
                                icon.contact.mayWarm(down,android.os.SystemClock.uptimeMillis()) &&
                                icon.selected(list)>=0) reserveHost();
                    };
                    mainHandler.postAtTime(warmPress,down+SideTap.Contact.WARM_AFTER);
                }
            }
            if (refreshes<6) {
                refreshes++;
                android.util.Log.d("PadFlowSide","refreshed="+(landingHint!=null)+
                        " renewed="+(reply.replyTo!=null)+" elapsedMs="+(android.os.SystemClock.elapsedRealtime()-now));
            }
            return true;
        }));
        try {
            arrivals.send(request);
            mainHandler.postDelayed(()->{ if (refreshing==key) refreshing=null; },SideArrival.WAIT_MS);
        } catch (android.os.RemoteException | RuntimeException gone) { refreshing=null; }
    }

    private int sender=-1;
    private boolean horizontal,fromLeft;
    private int dp(int units) { return Math.round(getResources().getDisplayMetrics().density*units); }
    private int compactWidth() { return dp(72); }
    @android.annotation.SuppressLint("RtlHardcoded") // Match the physical handle edge in both layouts.
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout page=new LinearLayout(this);
        android.graphics.drawable.GradientDrawable panelBackground=null;
        if (side) {
            if ("com.android.systemui".equals(getLaunchedFromPackage())) {
                arrivals=getIntent().getParcelableExtra(SideArrival.BRIDGE,Messenger.class);
                soloSince=getIntent().getLongExtra(SideArrival.SOLO,-1);
                landingHint=getIntent().getLongArrayExtra(SideLanding.HINT);
                needsClearance=getIntent().getBooleanExtra(SideLanding.CLEARANCE,false);
                sender=getLaunchedFromUid();
                returnable=getIntent().getBooleanExtra(SideArrival.RETURNABLE,false);
                fromLeft=getIntent().getBooleanExtra(SideRail.LEFT,false);
                convert=getIntent().getParcelableExtra(SideRail.CURRENT,Messenger.class);
                if (convert!=null) currentEntry=getIntent().getParcelableExtra(SidePair.ENTRY,ComponentName.class);
                split=getIntent().getParcelableExtra(SidePair.REPLY,Messenger.class);
                horizontal=getIntent().getBooleanExtra(SidePair.AXIS,false);
            }
            compact=true;
            setFinishOnTouchOutside(true);
            boolean dark=getResources().getConfiguration().isNightModeActive();
            var surface=panel(dark ? 0xfa232429 : 0xfafcfcff,24);
            surface.setStroke(1,dark ? 0x30ffffff : 0x12000000);
            Rect screen=getWindowManager().getCurrentWindowMetrics().getBounds();
            expandedWidth=Math.min(dp(310),getWindowManager().getMaximumWindowMetrics()
                    .getBounds().width()-dp(24));
            railHeight=Math.min(dp(510),Math.round(screen.height()*.86f));
            if (android.os.Build.VERSION.SDK_INT==37 && "clover".equals(android.os.Build.DEVICE) &&
                    !getSystemService(android.app.ActivityManager.class).isLowRamDevice())
                panelHost=SideRail.Host.fit(screen.width(),screen.height(),expandedWidth,railHeight,dp(10));
            if (panelHost==null) {
                getWindow().setBackgroundDrawable(surface);
                getWindow().getAttributes().x=dp(10);
                getWindow().setElevation(dp(12));
            } else {
                getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0));
                getWindow().setElevation(0);
                panelBackground=surface;
            }
            getWindow().setGravity((fromLeft ? Gravity.LEFT : Gravity.RIGHT)|Gravity.CENTER_VERTICAL);
            // A system dim layer covers the whole display, even though
            // this panel does not. Keep the existing peer unobscured.
            if (landingHint!=null) getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            else getWindow().setDimAmount(.10f);
        }
        page.setOrientation(LinearLayout.VERTICAL);
        page.setFocusableInTouchMode(true);
        page.requestFocus();
        LinearLayout heading=new LinearLayout(this);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        TextView title=new TextView(this);
        ImageButton fold=side ? railButton(Tool.FOLD) : null;
        if (side) {
            heading.addView(fold,new LinearLayout.LayoutParams(dp(48),dp(48)));
            title.setText("所有应用");
            title.setTypeface(android.graphics.Typeface.create("sans-serif-medium",android.graphics.Typeface.NORMAL));
            headerSweep(title,fold);
            title.setGravity(Gravity.CENTER);
        }
        else title.setText(R.string.title);
        title.setTextSize(side ? 19 : 22);
        title.setSingleLine();
        if (side) title.setMinHeight(dp(48));
        heading.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        page.addView(heading);
        ImageButton currentButton=side && convert!=null ? railButton(Tool.CURRENT) : null;
        if (currentButton!=null) {
            currentButton.setOnClickListener(v->currentWindow(null));
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(48),dp(48));
            lp.gravity=Gravity.CENTER_HORIZONTAL;
            lp.bottomMargin=dp(4);
            page.addView(currentButton,lp);
        }
        boolean supported=HostProfile.supported(android.os.Build.VERSION.SDK_INT,android.os.Build.DEVICE);
        TextView intro=new TextView(this);
        if (side) intro.setText(getString(split==null ? R.string.rail_pin : R.string.rail_split,
                getString(fromLeft ? R.string.pull_right : R.string.pull_left)));
        else intro.setText(HostProfile.phone() ? R.string.phone_intro : supported ? R.string.intro : R.string.unsupported);
        intro.setTextSize(15);
        intro.setPadding(0,dp(8),0,dp(10));
        page.addView(intro);
        if (side) {
            ImageButton close=railButton(Tool.CLOSE);
            close.setOnClickListener(v->finish());
            heading.addView(close,new LinearLayout.LayoutParams(dp(48),dp(48)));
            intro.setGravity(Gravity.CENTER);
            intro.setTextSize(13);
        } else if (supported) {
            Button settings=new Button(this);
            settings.setText("入口设置");
            settings.setOnClickListener(v->preferences());
            heading.addView(settings);
            Button help=new Button(this);
            help.setText(R.string.help);
            help.setContentDescription(getString(R.string.show_guide));
            help.setOnClickListener(v->new android.app.AlertDialog.Builder(this)
                    .setTitle(R.string.title).setMessage(HostProfile.phone() ? R.string.phone_guide : R.string.guide)
                    .setPositiveButton(android.R.string.ok,null).show());
            heading.addView(help);
        }
        SearchView search=new SearchView(this);
        search.setId(R.id.app_search);
        search.setIconifiedByDefault(false);
        search.setQueryHint(getString(R.string.search_apps));
        search.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI |
                EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        search.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        search.setSaveEnabled(false);
        page.addView(search,new LinearLayout.LayoutParams(-1,dp(52)));
        ListView list=side ? new SideList() : new ListView(this);
        page.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        TextView empty=new TextView(this);
        empty.setGravity(Gravity.CENTER);
        empty.setText(R.string.no_results);
        empty.setVisibility(View.GONE);
        page.addView(empty,new LinearLayout.LayoutParams(-1,0,1));
        list.setEmptyView(empty);
        if (side) {
            heading.setVisibility(View.GONE);
            intro.setVisibility(View.GONE);
            search.setVisibility(View.GONE);
            list.setDivider(null);
            list.setVerticalScrollBarEnabled(false);
            list.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
            boolean dark=getResources().getConfiguration().isNightModeActive();
            search.setBackground(panel(dark ? 0xff34353c : 0xffeef0f5,18));
            View divider=new View(this);
            divider.setBackground(panel(dark ? 0x40ffffff : 0x30000000,12));
            folded=SideRail.Panel.fit(railHeight,dp(12),dp(48),currentButton!=null ? dp(4) : 0,
                    dp(60),dp(2),dp(6));
            LinearLayout.LayoutParams separator=new LinearLayout.LayoutParams(dp(24),dp(2));
            separator.topMargin=folded.before();
            separator.bottomMargin=folded.after();
            separator.gravity=Gravity.CENTER_HORIZONTAL;
            page.addView(divider,separator);
            ImageButton expand=railButton(Tool.ALL);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(48),dp(48));
            lp.gravity=Gravity.CENTER_HORIZONTAL;
            page.addView(expand,lp);
            View.OnClickListener toggle=v->{
                if (launchPending || isFinishing() || isDestroyed() || !hasWindowFocus() ||
                        preparing!=null || compact!=(v==expand)) return;
                if (compact) {
                    bookmark=((SideList)list).anchor();
                    foldBack=()->fold.performClick();
                    getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                            android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,foldBack);
                } else {
                    forgetBack();
                    // SearchView.clearFocus asks the IME to hide even if the
                    // user never entered search. Don't reset an empty editor.
                    if (search.hasFocus()) search.clearFocus();
                    page.requestFocus();
                    page.getWindowInsetsController().hide(WindowInsets.Type.ime());
                    if (!android.text.TextUtils.isEmpty(search.getQuery())) search.setQuery("",false);
                }
                SideList rail=(SideList)list;
                rail.stopReturn(false);
                rail.clearDrag();
                rail.cancelPendingInputEvents();
                rail.cancelLongPress();
                discardHost();
                compact=!compact;
                int strip=compact ? View.VISIBLE : View.GONE;
                int browser=compact ? View.GONE : View.VISIBLE;
                expand.setVisibility(strip);
                divider.setVisibility(strip);
                if (currentButton!=null) currentButton.setVisibility(strip);
                heading.setVisibility(browser);
                intro.setVisibility(browser);
                search.setVisibility(browser);
                int width=compact ? compactWidth() : expandedWidth;
                int height=compact ? folded.height() : railHeight;
                if (panelHost==null) getWindow().setLayout(width,height);
                else {
                    railPanel.changing();
                    ViewGroup.LayoutParams bounds=page.getLayoutParams();
                    bounds.width=width;
                    bounds.height=height;
                    page.setLayoutParams(bounds);
                }
                if (list.getAdapter() instanceof BaseAdapter a) {
                    a.notifyDataSetChanged();
                    rail.reposition(compact ? bookmark : null);
                }
                page.requestApplyInsets();
            };
            expand.setOnClickListener(toggle);
            fold.setOnClickListener(toggle);
        }
        page.setOnApplyWindowInsetsListener((v,i)->{
            Insets p=i.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            int ime=i.getInsets(WindowInsets.Type.ime()).bottom;
            if (ime>0 && side) discardHost();
            boolean tight=ime>0 || getResources().getConfiguration().screenHeightDp<400;
            if (compact) {
                // Keep the whole row touchable. Its icon, not the list,
                // is inset so the touch target survives the narrower panel.
                v.setPadding(0,dp(12),0,dp(12));
                return i;
            }
            intro.setVisibility(tight ? View.GONE : View.VISIBLE);
            heading.setVisibility(ime>0 ? View.GONE : View.VISIBLE);
            if (!side && HostProfile.phone()) {
                Rect screen=getWindowManager().getCurrentWindowMetrics().getBounds();
                boolean beside=HostProfile.beside(false,screen.width(),screen.height(),ime,p.top,dp(58));
                int orientation=beside ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL;
                if (page.getOrientation()!=orientation) {
                    page.setOrientation(orientation);
                    search.setLayoutParams(new LinearLayout.LayoutParams(beside ? dp(232) : -1,dp(52)));
                    list.setLayoutParams(new LinearLayout.LayoutParams(beside ? 0 : -1,beside ? -1 : 0,1));
                    empty.setLayoutParams(new LinearLayout.LayoutParams(beside ? 0 : -1,beside ? -1 : 0,1));
                }
                if (beside) {
                    v.setPadding(p.left+dp(12),p.top,p.right+dp(12),Math.max(p.bottom,ime));
                    return i;
                }
            }
            v.setPadding(p.left+dp(16),p.top+dp(12),p.right+dp(16),
                    Math.max(panelHost==null ? 0 : dp(12),Math.max(p.bottom,ime))+
                            (ime>0 && isInMultiWindowMode() ? dp(36) : 0));
            return i;
        });
        if (panelHost==null) {
            setContentView(page);
            if (side) getWindow().setLayout(compactWidth(),folded.height());
        } else {
            // Keep WM bounds fixed; only the visible child changes size.
            // The dialog was already modal. Blank space must behave exactly
            // like tapping outside, never like an invisible list or button.
            RailPanel host=new RailPanel(page,panelBackground);
            railPanel=host;
            int margin=panelHost.inset();
            host.setPadding(margin,margin,margin,margin);
            host.setClipToPadding(false);
            host.addView(page,new FrameLayout.LayoutParams(compactWidth(),folded.height(),
                    (fromLeft ? Gravity.LEFT : Gravity.RIGHT)|Gravity.CENTER_VERTICAL));
            setContentView(host);
            getWindow().setLayout(panelHost.width(),panelHost.height());
        }
        loader.execute(()->{
            PackageManager pm=getPackageManager();
            ArrayList<Entry> apps=new ArrayList<>();
            Intent query=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            for (var r:pm.queryIntentActivities(query,0)) {
                var a=r.activityInfo;
                if (a.exported && !getPackageName().equals(a.packageName)) {
                    String label=r.loadLabel(pm).toString();
                    ComponentName component=new ComponentName(a.packageName,a.name);
                    apps.add(new Entry(label,side ? component.flattenToString() : "",component,
                            side ? SideRail.initial(label) : ""));
                }
            }
            Collator collator=Collator.getInstance();
            apps.sort((a,b)->collator.compare(a.name,b.name));
            var prefs=getSharedPreferences("sidebar",MODE_PRIVATE);
            var pins=new java.util.HashSet<>(prefs.getStringSet("pinned",java.util.Set.of()));
            PickerIndex index=new PickerIndex(apps.size(),i->apps.get(i).name);
            if (side && !pins.isEmpty()) index.rank(pins,i->apps.get(i).pinKey);
            runOnUiThread(()->{
                if (isFinishing() || isDestroyed()) return;
                BaseAdapter adapter=new BaseAdapter(){
                    public int getCount(){ return index.size(); }
                    public Entry getItem(int i){
                        int id=index.id(i);
                        return id<0 ? null : apps.get(id);
                    }
                    public long getItemId(int i){ return index.id(i); }
                    public boolean hasStableIds(){ return true; }
                    public View getView(int i,View old,ViewGroup parent) {
                        TextView row=old==null ? (side ? new IconRow((SideList)parent) : new TextView(Picker.this)) : (TextView)old;
                        if (old==null) {
                            row.setSingleLine();
                            row.setEllipsize(android.text.TextUtils.TruncateAt.END);
                            row.setTextSize(side ? 16 : 18);
                        }
                        // Set the new padding FIRST: it drops the old TextView layout.
                        // Gravity and text would otherwise reshape the same label at
                        // the previous width before ListView measures the new row.
                        int start=compact ? SideRail.columnStart(compactWidth(),dp(48)) : dp(8);
                        if (old==null || row.getPaddingStart()!=start) {
                            row.setPaddingRelative(start,0,0,0);
                            if (side) row.setCompoundDrawablePadding(compact ? 0 : dp(12));
                            row.setMinHeight(dp(compact ? 60 : 58));
                            row.setGravity(compact ? Gravity.CENTER : Gravity.CENTER_VERTICAL);
                        }
                        Entry item=getItem(i);
                        boolean pinned=side && pins.contains(item.pinKey);
                        row.setContentDescription(SideRail.description(item.name,pinned,compact));
                        String label=compact ? "" : item.name;
                        if (!label.contentEquals(row.getText())) row.setText(label);
                        if (row instanceof IconRow iconRow) {
                            iconRow.tile.mark(item.initial,pinned);
                            icon(iconRow,item.component);
                        } else row.setTag(item.component);
                        return row;
                    }
                };
                list.setAdapter(adapter);
                if (railPanel!=null) railPanel.prepare(heading,intro,search);
                var filter=new SearchView.OnQueryTextListener(){
                    private boolean loading;
                    private void message() {
                        empty.setText(loading && index.wantsSpelling() ? R.string.spelling : R.string.no_results);
                    }
                    private void requestSpelling() {
                        if (loading || !index.wantsSpelling() || loader.isShutdown()) return;
                        loading=loader.spell(()->{
                            try { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND); }
                            catch (SecurityException ignored) { /* still isolated from icon loading */ }
                            PickerIndex.Spelling[] result;
                            try {
                                result=index.build(Picker::romanize);
                            } catch (RuntimeException unavailable) {
                                // A ROM without this ICU transform still supports label search.
                                result=null;
                            }
                            if (Thread.currentThread().isInterrupted()) return;
                            var ready=result;
                            runOnUiThread(()->{
                                if (isFinishing() || isDestroyed() || launchPending) return;
                                loading=false;
                                if (index.accept(ready)) adapter.notifyDataSetChanged();
                                message();
                            });
                        });
                    }
                    private void replaced() {
                        list.cancelPendingInputEvents();
                        list.cancelLongPress();
                        if (list instanceof SideList rail) {
                            rail.stopReturn(false);
                            rail.clearDrag();
                            discardPress();
                            if (preparing!=null && !preparing.gate.confirmed()) cancelTap();
                        }
                        adapter.notifyDataSetChanged();
                        list.setSelection(0);
                    }
                    public boolean onQueryTextSubmit(String value) {
                        search.clearFocus();
                        return true;
                    }
                    public boolean onQueryTextChange(String value) {
                        if (!index.filter(value)) return true;
                        requestSpelling();
                        message();
                        replaced();
                        return true;
                    }
                };
                search.setOnQueryTextListener(filter);
                filter.onQueryTextChange(search.getQuery().toString());
                list.setOnItemClickListener((l,v,i,id)->{
                    if (!index.bound(i,id)) return;
                    Entry selected=apps.get(index.id(i));
                    if (selected.component.equals(v.getTag())) launch(selected.component,v,null);
                });
                if (side) list.setOnItemLongClickListener((l,v,i,id)->{
                    if (!index.bound(i,id)) return false;
                    Entry selected=apps.get(index.id(i));
                    ComponentName component=selected.component;
                    if (!component.equals(v.getTag())) return false;
                    String key=selected.pinKey;
                    Runnable toggle=()->{
                        if (!pins.remove(key)) pins.add(key);
                        prefs.edit().putStringSet("pinned",new java.util.HashSet<>(pins)).apply();
                        // A new order supersedes the saved compact position.
                        bookmark=null;
                        index.rank(pins,i2->apps.get(i2).pinKey);
                        filter.replaced();
                    };
                    if (split==null) { toggle.run(); return true; }
                    PopupMenu menu=new PopupMenu(this,v,Gravity.END);
                    menu.getMenu().add(0,SidePair.FIRST,0,horizontal ? "左分屏" : "上分屏");
                    menu.getMenu().add(0,SidePair.LAST,1,horizontal ? "右分屏" : "下分屏");
                    menu.getMenu().add(0,3,2,pins.contains(key) ? "取消置顶" : "置顶");
                    menu.setOnMenuItemClickListener(option->{
                        if (option.getItemId()==3) toggle.run();
                        else pair(component,option.getItemId());
                        return true;
                    });
                    menu.show();
                    return true;
                });
            });
        });
    }

    // Neither the transient, excluded sidebar nor the main picker owns
    // the selected app's back stack. Let Android find its existing task
    // or create the correct root; never force a second instance or clear it.
    private static Intent launcherIntent(ComponentName app) {
        return Intent.makeMainActivity(app).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    private void pair(ComponentName app,int choice) {
        if (launchPending || split==null || isFinishing()) return;
        try {
            Intent intent=launcherIntent(app);
            PendingIntent action=PendingIntent.getActivity(this,getTaskId(),intent,
                    PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_ONE_SHOT|PendingIntent.FLAG_CANCEL_CURRENT);
            split.send(Message.obtain(null,choice,getTaskId(),0,action));
            launchPending=true;
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE,0,0);
            finishAndRemoveTask();
        } catch (android.os.RemoteException | RuntimeException failure) {
            Toast.makeText(this,"请重新打开侧边栏后再试",Toast.LENGTH_SHORT).show();
        }
    }

    // One 48 dp compound drawable per recycled row. Resolving an icon
    // invalidates the slot, not the layout of every row in the list.
    static final class RailIcon extends SideSurface.RoundedIcon {
        private final android.graphics.Paint pen=new android.graphics.Paint(
                android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final boolean dark;
        private final float baseline;
        private String letter="";
        private boolean pinned;

        RailIcon(int edge,boolean dark) {
            super(null);
            this.dark=dark;
            setBounds(0,0,edge,edge);
            pen.setTextAlign(android.graphics.Paint.Align.CENTER);
            pen.setTextSize(21);
            pen.setFakeBoldText(true);
            baseline=24-(pen.ascent()+pen.descent())*.5f;
        }

        private SideSurface.Art prepared;

        void bind(SideSurface.Art art) {
            prepared=art;
            setDrawable(art==null ? null : art.source());
        }

        void mark(String initial,boolean pin) {
            if (pinned==pin && letter.equals(initial)) return;
            letter=initial;
            pinned=pin;
            invalidateSelf();
        }

        @Override public void draw(android.graphics.Canvas canvas) {
            boolean loading=getDrawable()==null;
            if (!loading && (prepared==null || !prepared.draw(canvas,getDrawable(),getBounds())))
                super.draw(canvas);
            if (!loading && !pinned) return;
            Rect b=getBounds();
            int save=canvas.save();
            canvas.translate(b.left,b.top);
            canvas.scale(b.width()/48f,b.height()/48f);
            if (loading) {
                pen.setColor(dark ? 0xff303d52 : 0xffe5edff);
                canvas.drawRoundRect(1,1,47,47,14,14,pen);
                pen.setColor(dark ? 0xffbed5ff : 0xff365ca4);
                if (!letter.isEmpty()) canvas.drawText(letter,24,baseline,pen);
                else {
                    canvas.drawRoundRect(13,15,35,33,4,4,pen);
                    pen.setColor(dark ? 0xff303d52 : 0xffe5edff);
                    canvas.drawRoundRect(15,20,33,31,2,2,pen);
                }
            }
            if (pinned) {
                boolean rtl=getLayoutDirection()==View.LAYOUT_DIRECTION_RTL;
                canvas.translate(rtl ? 9 : 39,39);
                pen.setColor(dark ? 0xff232429 : 0xfffcfcff);
                canvas.drawCircle(0,0,9,pen);
                pen.setColor(0xff2563d4);
                canvas.drawCircle(0,0,7.5f,pen);
                canvas.rotate(rtl ? -35 : 35);
                pen.setColor(0xffffffff);
                canvas.drawRoundRect(-3,-4,3,-2.5f,1,1,pen);
                canvas.drawRect(-2,-3,2,1,pen);
                canvas.drawRoundRect(-3.5f,0,3.5f,1.5f,1,1,pen);
                canvas.drawRoundRect(-.75f,1,.75f,5,.75f,.75f,pen);
            }
            canvas.restoreToCount(save);
        }
    }

    // Only the exact real artwork is eligible for preview or fallback.
    private android.graphics.drawable.Drawable boundIcon(TextView row) {
        if (!(row instanceof IconRow icon) || row.getCompoundDrawablesRelative()[0]!=icon.tile)
            return null;
        return icon.tile.getDrawable();
    }

    @android.annotation.SuppressLint({"ViewConstructor","AppCompatCustomView"})
    private final class IconRow extends TextView {
        final SideTap.Load<ComponentName> load=new SideTap.Load<>();
        final RailIcon tile=new RailIcon(dp(48),getResources().getConfiguration().isNightModeActive());
        private boolean cancelSent;
        final SideTap.Contact contact=new SideTap.Contact();
        private final int slop;
        IconRow(SideList list) {
            super(Picker.this);
            slop=list.slop;
            setCompoundDrawablesRelative(tile,null,null,null);
            if (arrivals==null || sender<0) return;
            // A real View click is posted on release instead of waiting for
            // ListView to clear its pressed selector. ListView still handles
            // scroll interception, keyboard selection and non-row touches.
            setFocusable(false);
            setFilterTouchesWhenObscured(true);
            android.util.TypedValue bg=new android.util.TypedValue();
            if (getTheme().resolveAttribute(android.R.attr.selectableItemBackground,bg,true) &&
                    bg.resourceId!=0) setBackgroundResource(bg.resourceId);
            setOnClickListener(v->{
                int i=selected(list);
                if (i>=0) launch((ComponentName)getTag(),this,null);
            });
            setOnLongClickListener(v->{
                int i=selected(list);
                var listener=list.getOnItemLongClickListener();
                if (i>=0 && listener!=null)
                    listener.onItemLongClick(list,this,i,list.getItemIdAtPosition(i));
                // A stale hold must never turn back into a short tap.
                return true;
            });
        }

        // Cancel only this child's pressed state. The parent continues
        // to own scroll interception and can still take an inward drag.
        @Override public boolean dispatchTouchEvent(MotionEvent e) {
            if (!isClickable()) return super.dispatchTouchEvent(e);
            int action=e.getActionMasked();
            if (action==MotionEvent.ACTION_CANCEL) {
                contact.cancel();
                discardPress();
                return super.dispatchTouchEvent(e);
            }
            int id=e.getPointerId(0),count=e.getPointerCount();
            if (action==MotionEvent.ACTION_DOWN) {
                cancelSent=false;
                contact.begin(id,e.getX(),e.getY(),e.getDownTime());
            } else if (cancelSent) return true;
            for (int i=0;i<e.getHistorySize();i++)
                if (!contact.within(id,count,e.getHistoricalX(i),e.getHistoricalY(i),slop)) break;
            boolean tap=contact.within(id,count,e.getX(),e.getY(),slop);
            if (action==MotionEvent.ACTION_UP) {
                if (tap && press!=null) press.release(e.getDownTime(),this);
                contact.cancel();
            }
            if (tap) return super.dispatchTouchEvent(e);
            discardPress();
            cancelSent=true;
            MotionEvent cancel=MotionEvent.obtainNoHistory(e);
            try {
                cancel.setAction(MotionEvent.ACTION_CANCEL);
                super.dispatchTouchEvent(cancel);
            } finally { cancel.recycle(); }
            return true;
        }

        private int selected(SideList list) {
            if (!hasWindowFocus() || !isShown() || isFinishing() || isDestroyed() ||
                    launchPending || getParent()!=list || !list.isEnabled() || !isEnabled()) return -1;
            int i=list.getPositionForView(this);
            if (i<0 || list.getChildAt(i-list.getFirstVisiblePosition())!=this ||
                    !(list.getItemAtPosition(i) instanceof Entry entry) ||
                    !entry.component.equals(getTag())) return -1;
            return i;
        }
    }

    // The first loaded row queues this behind the existing icon work.
    // No new thread, icon selection or launch authority.
    private void warmPlate() {
        if (warmRequested || arrivals==null || sender<0 || landingHint==null ||
                landingHint.length!=7 || loader.isShutdown() || getDisplay()==null) return;
        warmRequested=true;
        try {
            Rect screen=getWindowManager().getMaximumWindowMetrics().getBounds();
            int w=(int)landingHint[4],h=(int)landingHint[5];
            if (!SideTap.Paint.supported(w,h,dp(52),android.animation.ValueAnimator.getDurationScale()) ||
                    SideLanding.select(landingHint,android.os.SystemClock.elapsedRealtime(),
                            getDisplay().getRotation(),screen.width(),screen.height(),w,h,-1,false)<0)
                return;
            int line=dp(2),corner=dp(22);
            var slot=plate;
            loader.execute(()->SideSurface.warm(slot,w,h,line,corner));
            mainHandler.postDelayed(reserveHost,160);
        } catch (RuntimeException unavailable) { discardPlate(); }
    }

    private PopupWindow sparePopup;
    private SideTap.Host spareHost;
    private boolean hostDrawn;
    private final Runnable reserveHost=this::reserveHost;
    private final Runnable expireHost=this::discardHost;
    private Runnable warmPress;

    private void cancelWarmPress() {
        if (warmPress!=null) mainHandler.removeCallbacks(warmPress);
        warmPress=null;
    }

    // No idle Surfaces. A stationary touch can prepare a hidden local
    // upload, or a linked pair only for an already committed spare host.
    private SideTap.Press press;
    private SideSurface upload;
    private boolean sampledPress;
    private final Runnable expirePress=this::discardPress;

    private void discardPress() {
        if (upload==null) return;
        mainHandler.removeCallbacks(expirePress);
        upload.cancel();
        upload=null;
        press=null;
    }

    private void warmRow(SideList list,IconRow icon,long down) {
        if (currentEntry!=null && currentEntry.equals(icon.getTag())) return;
        boolean pair=landingHint!=null;
        if (sampledPress || refreshing!=null || preparing!=null || warmPress!=null || down<0 ||
                (pair && (spareHost==null || sparePopup==null || !hostDrawn))) return;
        warmPress=()->{
            warmPress=null;
            if (list.row!=icon || list.dragging || preparing!=null || refreshing!=null ||
                    pair!=(landingHint!=null) ||
                    !icon.contact.mayWarm(down,android.os.SystemClock.uptimeMillis()) ||
                    icon.selected(list)<0 || getDisplay()==null ||
                    !android.animation.ValueAnimator.areAnimatorsEnabled()) return;
            var image=original((ComponentName)icon.getTag());
            if (image==null || image!=boundIcon(icon)) return;
            int w,h;
            if (pair) {
                if (!hostDrawn || sparePopup==null || !sparePopup.isShowing() || spareHost==null ||
                        !spareHost.matches(landingHint,android.os.SystemClock.elapsedRealtime(),
                                getDisplay().getRotation())) return;
                w=spareHost.w(); h=spareHost.h();
            } else {
                // No spare window or landing prediction. Upload only the
                // artwork, offscreen, and recheck the actual size on UP.
                var insets=list.getRootWindowInsets();
                if (insets==null || insets.isVisible(WindowInsets.Type.ime())) return;
                var metrics=getResources().getDisplayMetrics();
                w=DockCrop.taskWidth(metrics.widthPixels,metrics.density);
                h=DockCrop.taskHeight(metrics.heightPixels,metrics.density);
            }
            int line=dp(2),corner=dp(22);
            sampledPress=true;
            upload=SideSurface.prepare(w,h,dp(52),SideSurface.background(line,corner),
                    image,plate,line,corner,pair,null);
            if (upload!=null) {
                press=new SideTap.Press(down,icon,image,pair ? sparePopup : list);
                mainHandler.postAtTime(expirePress,down+SideTap.Press.LIMIT);
            }
        };
        mainHandler.postAtTime(warmPress,down+SideTap.Contact.WARM_AFTER);
    }

    private void discardHost() {
        discardPress();
        cancelWarmPress();
        mainHandler.removeCallbacks(reserveHost);
        mainHandler.removeCallbacks(expireHost);
        PopupWindow old=sparePopup;
        sparePopup=null;
        spareHost=null;
        hostDrawn=false;
        if (old!=null) old.dismiss();
    }

    private static PopupWindow previewWindow(FrameLayout root,int width,int height) {
        PopupWindow window=new PopupWindow(root,width,height,false);
        window.setTouchable(false);
        window.setTouchModal(false);
        window.setClippingEnabled(false);
        window.setIsLaidOutInScreen(true);
        window.setAnimationStyle(0);
        return window;
    }

    // The spare contains no application data or artwork. Only the target
    // half of a landscape pair can reserve one; nothing waits for it.
    @android.annotation.SuppressLint("RtlHardcoded")
    private void reserveHost() {
        if (!side || launchPending || preparing!=null || sparePopup!=null ||
                !hasWindowFocus() || isFinishing() || isDestroyed() || getDisplay()==null ||
                landingHint==null || landingHint.length!=7 ||
                !android.animation.ValueAnimator.areAnimatorsEnabled()) return;
        try {
            View decor=getWindow().getDecorView();
            WindowInsets insets=decor.getRootWindowInsets();
            if (!decor.isHardwareAccelerated() || insets==null ||
                    insets.isVisible(WindowInsets.Type.ime())) return;
            Rect screen=getWindowManager().getMaximumWindowMetrics().getBounds();
            int sw=screen.width(),sh=screen.height(),rotation=getDisplay().getRotation();
            int w=(int)landingHint[4],h=(int)landingHint[5];
            int x=SideLanding.select(landingHint,android.os.SystemClock.elapsedRealtime(),
                    rotation,sw,sh,w,h,-1,false);
            SideTap.Host plan=SideTap.Host.reserve(rotation,sw,sh,x,w,h,fromLeft);
            if (plan==null) return;
            SideTap.Path box=plan.box();
            FrameLayout root=new FrameLayout(this);
            root.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            PopupWindow window=previewWindow(root,box.right()-box.left(),box.bottom()-box.top());
            spareHost=plan;
            sparePopup=window;
            window.showAtLocation(decor,Gravity.TOP|Gravity.LEFT,box.left(),box.top());
            root.getViewTreeObserver().registerFrameCommitCallback(()->{
                if (sparePopup==window) hostDrawn=true;
            });
            mainHandler.postDelayed(expireHost,8000);
        } catch (RuntimeException unavailable) { discardHost(); }
    }

    private void icon(IconRow row,ComponentName app) {
        if (app.equals(row.getTag()) || loader.isShutdown()) return;
        if (row.isClickable() && row.getTag()!=null) {
            // A posted View click belongs only to its original binding.
            row.contact.cancel();
            discardPress();
            row.cancelPendingInputEvents();
            row.cancelLongPress();
            row.setPressed(false);
        }
        row.setTag(app);
        var cached=icons.get(app);
        var load=row.load;
        boolean schedule=load.bind(cached==null ? app : null);
        if (cached==null) {
            row.tile.bind(null);
            if (!schedule) return;
            loader.execute(()->{
                ComponentName request=load.take();
                if (request==null || isDestroyed()) return;
                try {
                    var icon=getPackageManager().getActivityIcon(request);
                    var art=SideSurface.Art.load(icon,dp(48),getResources());
                    runOnUiThread(()->{
                        if (isDestroyed() || isFinishing() || !request.equals(row.getTag())) return;
                        icon.setBounds(0,0,dp(48),dp(48));
                        icons.put(request,art);
                        warmPlate();
                        row.tile.bind(art);
                    });
                } catch (PackageManager.NameNotFoundException | RuntimeException ignored) {}
            });
        } else row.tile.bind(cached);
    }

    // One attached, non-interactive preview per drag. No overlay permission,
    // new layout or WindowManager calls on each MOVE.
    private final class DropPreview {
        final Rect area,usable,target;
        final int rotation;
        final int[] origin=new int[2];
        PopupWindow popup;
        TextView hint;
        ImageView emblem;
        Rect iconRect;
        int previewLeft,previewTop;
        SideTap flight;
        SideSurface surface;
        final SideTap.Gate gate=new SideTap.Gate();
        TextView pressed;
        ComponentName component;
        boolean early,reserved,heldUpload;
        Handler buffersReady;
        Runnable ready;
        final Runnable expire=()->{ if (preparing==this && !gate.confirmed()) cancelTap(); };
        final Runnable frame=()->{ if (preparing==this && gate.frame()) ready.run(); };
        android.animation.ValueAnimator expansion;
        boolean waiting,fading;
        final SideArrival.Exit exit=new SideArrival.Exit();
        long submitted,waitMs=SideArrival.WAIT_MS;
        final Runnable fallback=()->fade(false);

        DropPreview() {
            var metrics=getWindowManager().getMaximumWindowMetrics();
            rotation=getDisplay().getRotation();
            area=new Rect(metrics.getBounds());
            usable=new Rect(area);
            usable.inset(metrics.getWindowInsets().getInsetsIgnoringVisibility(
                    WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()));
            float d=getResources().getDisplayMetrics().density;
            target=new Rect(0,0,EntryPolicy.span(DockCrop.taskWidth(area.width(),d),usable.left,usable.right),
                    EntryPolicy.span(DockCrop.taskHeight(area.height(),d),usable.top,usable.bottom));
        }

        private void takeUpload(View source,Object owner,boolean pair) {
            if (!early || press==null || !press.take(android.os.SystemClock.uptimeMillis(),
                    source,original((ComponentName)source.getTag()),owner) ||
                    !upload.prepared(target.width(),target.height(),dp(52),dp(2),dp(22),pair)) return;
            surface=upload;
            heldUpload=true;
            mainHandler.removeCallbacks(expirePress);
            upload=null;
            press=null;
        }

        @android.annotation.SuppressLint("RtlHardcoded")
        void show(View source,SideTap.Path path) {
            if (path!=null && sparePopup!=null && sparePopup.isShowing() && hostDrawn &&
                    spareHost.fits(rotation,area.width(),area.height(),target.left,target.top,
                            target.width(),target.height(),path)) {
                View content=sparePopup.getContentView();
                content.getLocationOnScreen(origin);
                SideTap.Path box=spareHost.box();
                if (content.isAttachedToWindow() && content.isHardwareAccelerated() &&
                        origin[0]==box.left() && origin[1]==box.top() &&
                        content.getWidth()==box.right()-box.left() &&
                        content.getHeight()==box.bottom()-box.top()) {
                    popup=sparePopup;
                    sparePopup=null;
                    path=box;
                    reserved=true;
                    takeUpload(source,popup,true);
                    if (!heldUpload) buffersReady=Handler.createAsync(Looper.getMainLooper(),message->{
                        frame.run();
                        return true;
                    });
                }
            }
            if (!reserved && path!=null && landingHint==null && source.getParent() instanceof SideList list)
                takeUpload(source,list,false);
            discardHost();
            FrameLayout root=reserved ? (FrameLayout)popup.getContentView() : new FrameLayout(Picker.this);
            var cached=original((ComponentName)source.getTag());
            var shape=SideSurface.background(dp(2),dp(22));
            int width=area.width(),height=area.height();
            if (path!=null) {
                previewLeft=path.left();
                previewTop=path.top();
                width=path.right()-previewLeft;
                height=path.bottom()-previewTop;
            }
            // Fresh hosts still need a real frame commit. Prepare buffers
            // alongside it, without inflating invisible TextView/ImageView
            // children. A late worker restores them only after a real click.
            if (surface==null && path!=null && cached!=null && (landingHint!=null || early))
                surface=SideSurface.prepare(target.width(),target.height(),dp(52),
                        shape,cached,plate,dp(2),dp(22),landingHint!=null,buffersReady);
            if (surface==null) addPreviewViews(root,cached,shape);
            // The popup is shown before the first placement frame. Hide a
            // tap-created icon until its source geometry has been installed;
            // otherwise one frame can flash the 52 dp artwork at the origin.
            if (iconRect!=null && hint!=null) {
                hint.setAlpha(0);
                if (emblem!=null) emblem.setAlpha(0);
            }
            if (reserved) return;
            popup=previewWindow(root,width,height);
            try { popup.showAtLocation(source,Gravity.TOP|Gravity.LEFT,previewLeft,previewTop); }
            catch (android.view.WindowManager.BadTokenException gone) { popup=null; }
        }

        @android.annotation.SuppressLint("RtlHardcoded")
        private void addPreviewViews(FrameLayout root,android.graphics.drawable.Drawable cached,
                                     android.graphics.drawable.Drawable shape) {
            root.setClipChildren(false);
            hint=new TextView(Picker.this);
            hint.setGravity(Gravity.CENTER);
            if (iconRect==null) hint.setText("松手打开小窗");
            if (cached!=null && cached.getConstantState()!=null) {
                var icon=cached.getConstantState().newDrawable(getResources()).mutate();
                icon=new SideSurface.RoundedIcon(icon);
                if (iconRect==null) {
                    icon.setBounds(0,0,dp(52),dp(52));
                    hint.setCompoundDrawables(null,icon,null,null);
                    hint.setCompoundDrawablePadding(dp(10));
                } else {
                    emblem=new ImageView(Picker.this);
                    // Use the same square bounds as the uploaded artwork,
                    // regardless of the source drawable's intrinsic density.
                    emblem.setScaleType(ImageView.ScaleType.FIT_XY);
                    emblem.setImageDrawable(icon);
                }
            }
            hint.setTextSize(17);
            hint.setTextColor(0xffffffff);
            hint.setShadowLayer(dp(3),0,dp(1),0xaa000000);
            hint.setBackground(shape);
            root.addView(hint,new FrameLayout.LayoutParams(target.width(),target.height(),Gravity.TOP|Gravity.LEFT));
            if (emblem!=null) root.addView(emblem,new FrameLayout.LayoutParams(
                    dp(52),dp(52),Gravity.TOP|Gravity.LEFT));
        }

        // Resolve the actual compound icon, not the pressed row's entire width.
        // If it hasn't loaded, fall through to the ordinary click immediately.
        boolean prepareTap(ComponentName app,TextView row) {
            if (arrivals==null || sender<0 || !app.equals(row.getTag()) || !row.isHardwareAccelerated() ||
                    !android.animation.ValueAnimator.areAnimatorsEnabled() || target.isEmpty()) return false;
            var cached=original(app);
            if (cached==null || cached.getConstantState()==null ||
                    cached!=boundIcon(row)) return false;
            int size=cached.getBounds().width();
            row.getLocationOnScreen(origin);
            int x=origin[0]+(row.getLayoutDirection()==View.LAYOUT_DIRECTION_RTL ?
                    row.getWidth()-row.getPaddingRight()-size : row.getPaddingLeft());
            int y=origin[1]+(row.getHeight()-size)/2;
            Rect visible=new Rect();
            if (!row.getGlobalVisibleRect(visible)) return false;
            row.getRootView().getLocationOnScreen(origin);
            visible.offset(origin[0],origin[1]);
            SideTap.Path start=SideTap.rowSource(x,y,size,visible.left,visible.top,visible.right,visible.bottom);
            if (start==null) return false;
            iconRect=new Rect(start.left(),start.top(),start.right(),start.bottom());
            int left=tapLeft(row,area,target.width(),target.height(),rotation);
            target.offsetTo(left,area.centerY()-target.height()/2);
            SideTap first=pose(0);
            if (!usable.contains(target) || first==null) return false;
            show(row,first.path(target.left,target.top,target.width(),target.height(),
                    area.width(),area.height(),dp(52)));
            if (popup==null || (emblem==null && surface==null)) { close(); return false; }
            preparing=this;
            pressed=row;
            component=app;
            if (hint!=null) {
                hint.setPivotX(0); hint.setPivotY(0);
                place(first,0);
                if (surface!=null) {
                    // The source row still shows its real icon until confirmation.
                    hint.setAlpha(0); emblem.setAlpha(0);
                } else {
                    // A short tap is a launch, not a drag preview.  Showing
                    // the 52dp fallback here caused the source icon to flash
                    // large for one frame before the click handoff.  Keep
                    // the fallback parked at zero alpha; the surface/WM
                    // launch remains authoritative and no animation is
                    // needed for a tap.
                    hint.setAlpha(0);
                    if (emblem!=null) emblem.setAlpha(0);
                }
            }
            ready=()->{
                if (preparing!=this) return;
                preparing=null;
                mainHandler.removeCallbacks(frame);
                mainHandler.removeCallbacks(expire);
                if (isFinishing() || isDestroyed() || !hasWindowFocus() || !row.isShown() ||
                        !app.equals(row.getTag()) || getDisplay()==null || rotation!=getDisplay().getRotation()) {
                    close(); return;
                }
                flight=pose(android.os.SystemClock.uptimeMillis());
                if (flight==null || !popup.isShowing()) { close(); submit(app,row,null); return; }
                if (surface!=null) {
                    if (needsClearance && android.os.Build.VERSION.SDK_INT==37 &&
                            "clover".equals(android.os.Build.DEVICE) && flight.canStart(getDisplay().getRefreshRate())) {
                        WindowInsets insets=row.getRootWindowInsets();
                        if (SideLanding.finishWithLaunch(landingHint,android.os.SystemClock.elapsedRealtime(),
                                rotation,area.width(),area.height(),target.width(),target.height(),target.left,
                                insets==null || insets.isVisible(WindowInsets.Type.ime())))
                            flight=flight.forPair(target.left,target.width(),area.width());
                    }
                    if (surface.attach(popup.getContentView(),flight,target.left,target.top,
                            previewLeft,previewTop)) {
                        submit(app,row,this);
                        return;
                    }
                    surface.cancel();
                    surface=null;
                    if (hint==null) {
                        if (!gate.restore(cached,boundIcon(row))) {
                            close();
                            return;
                        }
                        try {
                            addPreviewViews((FrameLayout)popup.getContentView(),cached,
                                    SideSurface.background(dp(2),dp(22)));
                            hint.setPivotX(0); hint.setPivotY(0);
                            place(first,0);
                        } catch (RuntimeException unavailable) {
                            close(); submit(app,row,null); return;
                        }
                    }
                    // This path is only a tap handoff.  Do not resurrect the
                    // fallback artwork after the independent texture missed
                    // its deadline; that was the other source of the large
                    // icon flash on fast taps.
                    hint.setAlpha(0);
                    if (emblem!=null) emblem.setAlpha(0);
                }
                expansion=android.animation.ValueAnimator.ofFloat(0,1);
                expansion.setDuration(SideTap.MS);
                expansion.addUpdateListener(a->place(flight,a.getAnimatedFraction()>=1 ? 1 :
                        flight.progress(android.view.animation.AnimationUtils.currentAnimationTimeMillis())));
                expansion.start();
                submit(app,row,this);
            };
            mainHandler.postDelayed(expire,220);
            SideTap.Start wait=SideTap.Start.waitFor(reserved,surface!=null,heldUpload);
            if (wait==SideTap.Start.READY) {
                // Still invisible. Only confirm() after a View click may attach.
                frame.run();
            } else if (wait==SideTap.Start.BUFFERS) {
                // The host already has its first frame. Wait only for the
                // independent buffers; a late worker falls back to the Views.
                mainHandler.postDelayed(frame,Math.min(40,SideTap.FRAME_LIMIT));
            } else {
                mainHandler.postDelayed(frame,SideTap.FRAME_LIMIT);
                popup.getContentView().getViewTreeObserver().registerFrameCommitCallback(frame);
            }
            return true;
        }

        void confirm() {
            mainHandler.removeCallbacks(expire);
            if (gate.click()) ready.run();
        }

        private SideTap pose(long start) {
            return SideTap.from(iconRect.centerX(),iconRect.centerY(),iconRect.width(),target.width(),
                    target.height(),area.width(),area.height(),start,start,
                    android.animation.ValueAnimator.getDurationScale());
        }

        private void place(SideTap tap,float p) {
            p=tap.preview(p);
            float s=tap.scale+(1-tap.scale)*p;
            float l=tap.x+(target.left-tap.x)*p-previewLeft;
            float t=tap.y+(target.top-tap.y)*p-previewTop;
            hint.setScaleX(s); hint.setScaleY(s);
            hint.setTranslationX(l); hint.setTranslationY(t);
            int size=dp(52);
            float ratio=Math.max(0,Math.min(1,iconRect.width()/(float)size));
            float iconScale=p+(1-p)*ratio;
            emblem.setScaleX(iconScale); emblem.setScaleY(iconScale);
            emblem.setTranslationX(l+(target.width()*s-size)/2);
            emblem.setTranslationY(t+(target.height()*s-size)/2);
        }

        final SideTap.Drag pose=new SideTap.Drag();
        boolean armed=true,located;

        boolean current() {
            return !target.isEmpty() && getDisplay()!=null && getDisplay().getRotation()==rotation &&
                    hasWindowFocus() && !isFinishing() && !isDestroyed();
        }

        void paintDrag(View source,boolean drop) {
            float x=pose.x,y=pose.y,progress=pose.amount;
            source.setTranslationX(fromLeft ? pose.shift : -pose.shift);
            source.setAlpha(drop ? .65f : 1);
            if (progress<=0) {
                if (hint!=null) hint.setVisibility(View.INVISIBLE);
                return;
            }
            target.offsetTo(EntryPolicy.position(x,target.width(),usable.left,usable.right),
                    EntryPolicy.position(y,target.height(),usable.top,usable.bottom));
            if (hint==null) {
                show(source,null);
                hint.setPivotX(0);
                hint.setPivotY(0);
            }
            if (popup==null) return;
            if (armed!=drop) {
                armed=drop;
                hint.setTextColor(drop ? 0xffffffff : 0);
                hint.setShadowLayer(drop ? dp(3) : 0,0,dp(1),0xaa000000);
            }
            View content=popup.getContentView();
            if (!located && content.isLaidOut() && content.isAttachedToWindow()) {
                content.getLocationOnScreen(origin);
                located=true;
            }
            hint.setScaleX(progress);
            hint.setScaleY(progress);
            hint.setAlpha(progress);
            hint.setTranslationX(SideTap.Drag.edge(x,target.left,target.width(),progress)-origin[0]);
            hint.setTranslationY(SideTap.Drag.edge(y,target.top,target.height(),progress)-origin[1]);
            hint.setVisibility(View.VISIBLE);
        }

        // The cookie has no callable interface. The separate one-shot reply
        // can only fade this preview, never select an app or open a window.
        void watch(Bundle options) {
            if (arrivals==null || sender<0 || popup==null || !popup.isShowing() ||
                    !android.animation.ValueAnimator.areAnimatorsEnabled()) return;
            try {
                var cookie=new android.os.Binder();
                Message request=Message.obtain(null,SideArrival.WATCH);
                request.obj=new Rect(target);
                request.getData().putBinder(SideArrival.COOKIE,cookie);
                if (flight!=null) {
                    request.getData().putParcelable(SideTap.ICON,iconRect);
                    request.getData().putLong(SideTap.START,flight.start);
                    if (flight.clearance) request.getData().putBoolean(SideLanding.CLEARANCE,true);
                    if (surface!=null) surface.offer(request.getData(),sender);
                }
                // Keep the reply stream FIFO on the UI thread. The exact
                // paired surface need not wait behind a traversal barrier.
                Handler.Callback response=m->{
                    if (m.sendingUid!=sender || handoff!=this || getDisplay()==null ||
                            rotation!=getDisplay().getRotation()) return true;
                    if (m.what==SideArrival.RETIRE) {
                        if (surface!=null) surface.retire();
                    } else if (m.what==SideArrival.READY) {
                        // Wait until Shell has actually matched this OPEN.
                        // Finishing in startActivity can merge CLOSE into it
                        // and delay the peer. The commit still owns the fade.
                        if (waiting && !fading && flight!=null && surface!=null &&
                                !isFinishing() && !isDestroyed()) {
                            var insets=getWindow().getDecorView().getRootWindowInsets();
                            if (SideLanding.finishWithLaunch(landingHint,android.os.SystemClock.elapsedRealtime(),
                                    rotation,area.width(),area.height(),target.width(),target.height(),target.left,
                                    insets==null || insets.isVisible(WindowInsets.Type.ime()))) {
                                long sent=m.getData().getLong("sentNs",0);
                                long start=android.os.SystemClock.elapsedRealtimeNanos();
                                finish();
                                if (measured<8) android.util.Log.d("PadFlowSide","ready waitUs="+
                                        (sent==0 ? -1 : (start-sent)/1000)+" finishUs="+
                                        (android.os.SystemClock.elapsedRealtimeNanos()-start)/1000);
                            }
                        }
                    } else if (m.what==SideArrival.RELEASE) {
                        if (exit.release()) endHandoff();
                    } else if (!fading && (m.what==SideArrival.COMMITTED || m.what==SideArrival.LINKED)) {
                        boolean leave=m.what==SideArrival.LINKED && exit.link();
                        if (leave) {
                            getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE |
                                    android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL);
                        }
                        fade(true);
                        // Only after the new launch is committed. Normal activity
                        // teardown lets the system route a fresh DOWN to the peer.
                        if (leave && !isFinishing() && !isDestroyed()) finish();
                    }
                    return true;
                };
                Looper main=Looper.getMainLooper();
                request.replyTo=new Messenger(flight!=null && surface!=null && landingHint!=null ?
                        Handler.createAsync(main,response) : new Handler(main,response));
                submitted=android.os.SystemClock.elapsedRealtime();
                WindowInsets current=pressed==null ? null : pressed.getRootWindowInsets();
                if (surface!=null && flight!=null && android.os.Build.VERSION.SDK_INT==37 &&
                        "clover".equals(android.os.Build.DEVICE) &&
                        SideLanding.finishWithLaunch(landingHint,submitted,rotation,area.width(),area.height(),
                                target.width(),target.height(),target.left,current==null || current.isVisible(WindowInsets.Type.ime())) &&
                        request.getData().containsKey(SideSurface.RETIRE_TO)) {
                    request.getData().putLong(SideArrival.LANDING_SENT,submitted);
                    waitMs=SideArrival.PAIR_MS;
                }
                arrivals.send(request);
                options.putBinder(SideArrival.COOKIE,cookie);
                waiting=true;
            } catch (android.os.RemoteException | RuntimeException ignored) { /* local fade */ }
        }

        void handOff() {
            if (popup==null || !popup.isShowing() || !android.animation.ValueAnimator.areAnimatorsEnabled()) {
                close(); finish(); return;
            }
            handoff=this;
            mainHandler.postDelayed(handoffTimeout,waitMs+240);
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE,0,0);
            // Preserve the measured icon position; don't relayout the popup on UP.
            if (surface==null) {
                hint.setTextColor(0);
                hint.setShadowLayer(0,0,0,0);
            }
            if (waiting) mainHandler.postDelayed(fallback,Math.max(0,waitMs-
                    (android.os.SystemClock.elapsedRealtime()-submitted)));
            else fade(false);
        }

        void fade(boolean committed) {
            if (handoff!=this || fading) return;
            fading=true;
            mainHandler.removeCallbacks(fallback);
            if (waiting && measured<8) {
                measured++;
                android.util.Log.d("PadFlowSide","commit="+committed+
                        " elapsedMs="+(android.os.SystemClock.elapsedRealtime()-submitted)+
                        " prepared="+early+" reserved="+reserved+" independent="+(surface!=null)+
                        " heldUpload="+heldUpload+" warm="+(surface!=null && surface.reused())+" emptyHost="+(hint==null)+
                        " firstTickMs="+(surface==null ? -999 : surface.firstTick())+
                        " primed="+(surface!=null && surface.primed()));
            }
            getWindow().getDecorView().animate().alpha(0).setDuration(110).start();
            int ms=committed ? SideArrival.FADE_MS : 120;
            if (surface!=null) {
                surface.fade(exit.plateDuration(ms));
                mainHandler.postDelayed(hidden,ms);
                return;
            }
            if (emblem!=null) emblem.animate().alpha(0).setDuration(100).start();
            hint.animate().alpha(0).setDuration(ms).withEndAction(hidden).start();
        }

        final Runnable hidden=()->{
            if (handoff!=this) return;
            if (exit.faded()) endHandoff();
            else {
                // Never leave a transparent touch target over the old task.
                if (popup!=null) popup.dismiss();
                getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE);
            }
        };

        void close() {
            mainHandler.removeCallbacks(fallback);
            gate.cancel();
            if (buffersReady!=null) buffersReady.removeCallbacksAndMessages(null);
            buffersReady=null;
            mainHandler.removeCallbacks(hidden);
            if (surface!=null) { surface.cancel(); surface=null; }
            mainHandler.removeCallbacks(frame);
            mainHandler.removeCallbacks(expire);
            if (expansion!=null) expansion.cancel();
            if (emblem!=null) emblem.animate().cancel();
            if (hint!=null) hint.animate().cancel();
            if (popup!=null) popup.dismiss();
            popup=null;
        }
    }

    @android.annotation.SuppressLint("ViewConstructor")
    private final class SideList extends ListView {
        private final int slop=ViewConfiguration.get(Picker.this).getScaledTouchSlop();
        private View row;
        private Entry item;
        private float x,y;
        private boolean dragging;
        private DropPreview preview;
        private DropPreview returning;
        private View returningRow;
        private ComponentName returningApp;
        private android.animation.ValueAnimator retreat;
        private int ticks;
        private long latest,longest;
        SideList() { super(Picker.this); setFilterTouchesWhenObscured(true); }

        private SideRail.Anchor pendingAnchor;
        private int panelReports;

        private SideRail.Anchor anchor() {
            if (getChildCount()==0) return null;
            return new SideRail.Anchor(getFirstVisiblePosition(),getItemIdAtPosition(getFirstVisiblePosition()),
                    getChildAt(0).getTop()-getListPaddingTop());
        }

        private void reposition(SideRail.Anchor saved) {
            if (getCount()==0) { pendingAnchor=null; return; }
            pendingAnchor=saved!=null && saved.matches(getCount(),getItemIdAtPosition(saved.position()))
                    ? saved : new SideRail.Anchor(0,getItemIdAtPosition(0),0);
            requestLayout();
        }

        @Override protected void layoutChildren() {
            // A bounds change saves the old first row *after* the click.
            // Apply the one-shot anchor here, after size sync and before
            // binding the first frame. Never replay it on IME resize.
            SideRail.Anchor target=pendingAnchor;
            pendingAnchor=null;
            if (target==null || !target.matches(getCount(),getItemIdAtPosition(target.position()))) {
                super.layoutChildren();
                return;
            }
            setSelectionFromTop(target.position(),target.offset());
            super.layoutChildren();
            // Clearing a filtered set and leaving the IME can sync the
            // selected result instead of the first row. Repair only a
            // measured miss, within this traversal, never after input.
            SideRail.Anchor placed=anchor();
            boolean retry=placed!=null && !target.equals(placed);
            if (retry) {
                int delta=target.correction(placed,getChildAt(0).getHeight());
                if (delta!=0) scrollListBy(delta);
                else {
                    setSelectionFromTop(target.position(),target.offset());
                    super.layoutChildren();
                }
            }
            if (android.os.Trace.isEnabled()) {
                int ready=0;
                for (int i=0;i<getChildCount();i++) {
                    if (getChildAt(i) instanceof IconRow r && r.tile.prepared!=null &&
                            r.tile.prepared.pixels()!=null) ready++;
                }
                android.os.Trace.setCounter("PadFlow.preparedRows",ready);
            }
            if (panelReports++<8)
                android.util.Log.d("PadFlowSide","panel folded="+compact+" retry="+retry+
                        " aligned="+target.equals(anchor()));
        }

        private void stopReturn(boolean reuse) {
            if (returning==null) return;
            DropPreview old=returning;
            returning=null;
            retreat.removeAllUpdateListeners();
            retreat.removeAllListeners();
            retreat.cancel();
            retreat=null;
            if (reuse) {
                preview=old;
                preview.pose.catchAt();
            } else {
                old.close();
                returningRow.setTranslationX(0);
                returningRow.setAlpha(1);
            }
            returningRow=null;
            returningApp=null;
            if (returns<8) {
                returns++;
                android.util.Log.d("PadFlowSide","return ticks="+ticks+" gapMs="+longest+" reused="+reuse);
            }
        }

        private boolean sameReturn() {
            return returning!=null && row==returningRow && item!=null &&
                    item.component.equals(returningApp) && returningApp.equals(row.getTag()) &&
                    returning.current();
        }

        private void springBack() {
            if (preview.pose.amount<=0 || preview.popup==null ||
                    !android.animation.ValueAnimator.areAnimatorsEnabled()) return;
            DropPreview old=returning=preview;
            View source=returningRow=row;
            returningApp=item.component;
            float downX=x,downY=y;
            old.pose.release();
            ticks=0;
            longest=0;
            preview=null;
            row=null;
            retreat=android.animation.ValueAnimator.ofFloat(0,1);
            retreat.setInterpolator(null);
            retreat.setDuration(SideTap.Drag.RETURN_MS);
            retreat.addUpdateListener(a->{
                if (returning!=old) return;
                if (!old.current() || !source.isShown() || !returningApp.equals(source.getTag()) ||
                        a.getAnimatedFraction()>=1) { stopReturn(false); return; }
                if (returns<8) {
                    long now=android.os.SystemClock.uptimeMillis();
                    if (ticks++>0) longest=Math.max(longest,now-latest);
                    latest=now;
                }
                old.pose.retract(a.getAnimatedFraction(),downX,downY);
                old.paintDrag(source,false);
            });
            retreat.start();
        }

        private void clearDrag() {
            cancelWarmPress();
            if (preview!=null) preview.close();
            preview=null;
            if (row!=null) { row.setTranslationX(0); row.setAlpha(1); }
            dragging=false; row=null; item=null;
        }

        @Override public void onWindowFocusChanged(boolean focus) {
            if (!focus) {
                discardHost();
                stopReturn(false);
                clearDrag();
            }
            super.onWindowFocusChanged(focus);
        }

        @Override protected void onDetachedFromWindow() {
            stopReturn(false);
            clearDrag();
            super.onDetachedFromWindow();
        }

        @Override public boolean dispatchTouchEvent(MotionEvent e) {
            int action=e.getActionMasked();
            if (action==MotionEvent.ACTION_DOWN) {
                mainHandler.removeCallbacks(reserveHost);
                clearDrag();
                x=e.getRawX(); y=e.getRawY();
                int pos=pointToPosition((int)e.getX(),(int)e.getY());
                View hit=pos<0 ? null : getChildAt(pos-getFirstVisiblePosition());
                if (hit!=null && getItemAtPosition(pos) instanceof Entry entry &&
                        entry.component.equals(hit.getTag())) {
                    item=entry;
                    row=hit;
                    if (onFilterTouchEventForSecurity(e)) {
                        long down=e.getPointerCount()==1 &&
                                e.isFromSource(android.view.InputDevice.SOURCE_TOUCHSCREEN) ?
                                e.getDownTime() : -1;
                        refreshLanding(this,row,down);
                        if (row instanceof IconRow icon && icon.isClickable()) warmRow(this,icon,down);
                    }
                }
                if (!sameReturn()) stopReturn(false);
            }
            if (action==MotionEvent.ACTION_CANCEL || e.getPointerCount()!=1 || !onFilterTouchEventForSecurity(e) ||
                    (row!=null && !item.component.equals(row.getTag()))) {
                stopReturn(false);
                clearDrag();
            }
            float dx=fromLeft ? e.getRawX()-x : x-e.getRawX(),dy=Math.abs(y-e.getRawY());
            if (row!=null && !dragging && action==MotionEvent.ACTION_MOVE) {
                int direction=EntryPolicy.sideDirection(dx,dy,slop);
                if (direction<0 || e.getEventTime()-e.getDownTime()>=ViewConfiguration.getLongPressTimeout()) {
                    stopReturn(false);
                    clearDrag();
                } else if (direction>0) {
                    MotionEvent cancel=MotionEvent.obtain(e);
                    cancel.setAction(MotionEvent.ACTION_CANCEL);
                    super.dispatchTouchEvent(cancel);
                    cancel.recycle();
                    stopReturn(sameReturn());
                    if (preview==null) preview=new DropPreview();
                    dragging=true;
                }
            }
            if (dragging) {
                float rawX=e.getRawX(),rawY=e.getRawY();
                if (!preview.current() || !Float.isFinite(dx+rawX+rawY) || rawX<0 || rawY<0) {
                    clearDrag();
                    return true;
                }
                int threshold=dp(64);
                boolean drop=EntryPolicy.drop(dx,threshold,rawX,rawY);
                preview.pose.track(rawX,rawY,dx,threshold,slop,dp(42));
                preview.paintDrag(row,drop);
                if (action==MotionEvent.ACTION_UP) {
                    View source=row;
                    ComponentName app=item.component;
                    DropPreview landing=drop ? preview : null;
                    if (drop) preview=null;
                    else springBack();
                    clearDrag();
                    if (drop) launch(app,source,landing);
                }
                return true;
            }
            if (action==MotionEvent.ACTION_UP) {
                stopReturn(false);
                View pressed=row;
                Entry selected=item;
                clearDrag();
                boolean handled=super.dispatchTouchEvent(e);
                if (handled && !launchPending && preparing==null && pressed instanceof TextView text &&
                        hasWindowFocus() && !isFinishing() && !isDestroyed() &&
                        e.getEventTime()-e.getDownTime()<ViewConfiguration.getLongPressTimeout() &&
                        dx*dx+dy*dy<=slop*slop && e.isFromSource(android.view.InputDevice.SOURCE_TOUCHSCREEN)) {
                    stage(selected.component,text,true);
                }
                return handled;
            }
            return super.dispatchTouchEvent(e);
        }
    }

    private boolean stage(ComponentName app,TextView row,boolean early) {
        if (app.equals(currentEntry)) return false;
        if (early && refreshing!=null) return false;
        DropPreview tap=null;
        try {
            tap=new DropPreview();
            tap.early=early;
            return tap.prepareTap(app,row);
        } catch (RuntimeException unavailable) {
            if (preparing==tap) preparing=null;
            if (tap!=null) tap.close();
            return false;
        }
    }

    private void launch(ComponentName app,View row,DropPreview landing) {
        if (launchPending || checking!=null || (preparing!=null && preparing.gate.confirmed())) {
            if (landing!=null) landing.close();
            return;
        }
        if (preparing!=null && (landing!=null || preparing.pressed!=row ||
                !app.equals(preparing.component))) cancelTap();
        if (side && landing==null && returnable && arrivals!=null && sender>=0 &&
                hasWindowFocus() && getDisplay()!=null && app.equals(row.getTag())) {
            returnable=false;
            checking=new CurrentClick(app,row);
            checking.ask();
            return;
        }
        launchChecked(app,row,landing);
    }

    private boolean returnable;
    private CurrentClick checking;
    private int searchColumn=SideArrival.DEFAULT;

    // Only a confirmed row click gets a check. A drag is an explicit
    // placement request. Silence, a miss or a late answer never swallows
    // the click or triggers a second launch.
    private final class CurrentClick implements Runnable {
        final ComponentName app;
        final View row;
        final int rotation=getDisplay().getRotation();
        final long sent=android.os.SystemClock.elapsedRealtime();
        CurrentClick(ComponentName app,View row) { this.app=app; this.row=row; }

        void ask() {
            WindowInsets insets=row.getRootWindowInsets();
            boolean keyboard=insets!=null && insets.isVisible(WindowInsets.Type.ime());
            Message m=Message.obtain(null,SideArrival.CURRENT,getTaskId(),keyboard ? 1 : 0,app);
            m.getData().putLong("sent",sent);
            m.replyTo=new Messenger(Handler.createAsync(Looper.getMainLooper(),reply->{
                if (reply.sendingUid==sender && reply.what==SideArrival.CURRENT)
                    complete(reply.arg1);
                return true;
            }));
            if (!mainHandler.postDelayed(this,SideArrival.CHECK_MS)) { run(); return; }
            try { arrivals.send(m); }
            catch (android.os.RemoteException | RuntimeException unavailable) { run(); }
        }

        @Override public void run() { complete(SideArrival.DEFAULT); }

        void complete(int choice) {
            if (checking!=this) return;
            checking=null;
            mainHandler.removeCallbacks(this);
            if (launchPending || isFinishing() || isDestroyed() || !hasWindowFocus() ||
                    !row.isShown() || !app.equals(row.getTag()) || getDisplay()==null ||
                    rotation!=getDisplay().getRotation()) { cancelTap(); return; }
            long elapsed=android.os.SystemClock.elapsedRealtime()-sent;
            if (elapsed<0 || elapsed>SideArrival.CHECK_MS) choice=SideArrival.DEFAULT;
            if (choice==SideArrival.KEEP) {
                launchPending=true;
                cancelTap();
                finish();
                return;
            }
            // A cached preview may have been built for the centre. Rebuild
            // only for this selection; never replace the paired landing hint.
            if (choice>=0) cancelTap();
            searchColumn=choice;
            try { launchChecked(app,row,null); }
            finally { searchColumn=SideArrival.DEFAULT; }
        }
    }

    private void launchChecked(ComponentName app,View row,DropPreview landing) {
        // The existing-window KEEP check runs first. A real drop still
        // owns its explicit placement; only a click can convert in place.
        if (SidePair.rowClick(currentEntry,app,row.getTag(),landing!=null)) {
            cancelTap();
            currentWindow(row);
            return;
        }
        if (side && landing==null && row instanceof TextView text) {
            if (!app.equals(row.getTag())) { cancelTap(); return; }
            if (preparing!=null || stage(app,text,false)) {
                preparing.confirm();
                return;
            }
        }
        submit(app,row,landing);
    }

    // Placement belongs to the click, not to the availability of artwork.
    // Recheck the original hint at use time; never prolong its lifetime.
    private int tapLeft(View row,Rect area,int w,int h,int rotation) {
        WindowInsets insets=row.getRootWindowInsets();
        if (searchColumn>=0 && rotation==1 && area.width()==1920 && area.height()==1200 &&
                w==718 && h==888 && searchColumn<=area.width()-w &&
                insets!=null && insets.isVisible(WindowInsets.Type.ime())) return searchColumn;
        return SideLanding.select(landingHint,android.os.SystemClock.elapsedRealtime(),
                rotation,area.width(),area.height(),w,h,area.centerX()-w/2,
                insets==null || insets.isVisible(WindowInsets.Type.ime()));
    }

    private void submit(ComponentName app,View row,DropPreview landing) {
        Rect target=landing==null ? null : new Rect(landing.target);
        ActivityOptions animation;
        if (target==null) {
            Rect area=getWindowManager().getMaximumWindowMetrics().getBounds();
            float d=getResources().getDisplayMetrics().density;
            int w=DockCrop.taskWidth(area.width(),d),h=DockCrop.taskHeight(area.height(),d);
            int x=area.centerX()-w/2,y=area.centerY()-h/2;
            if (side && arrivals!=null && sender>=0 && getDisplay()!=null)
                x=tapLeft(row,area,w,h,getDisplay().getRotation());
            target=new Rect(x,y,x+w,y+h);
            // No source-rectangle reveal for a tap without a preview.
            animation=ActivityOptions.makeBasic();
        } else {
            int[] xy=new int[2];
            row.getLocationOnScreen(xy);
            animation=ActivityOptions.makeClipRevealAnimation(row,target.left-xy[0],target.top-xy[1],
                    target.width(),target.height());
        }
        Bundle options=animation.setLaunchBounds(target).toBundle();
        // The system remains the authority: non-resizable apps may open fullscreen.
        options.putInt("android.activity.windowingMode",5);
        try {
            launchPending = true;
            if (landing!=null) landing.watch(options);
            if (!side && HostProfile.phone() && row!=null && row.getWindowInsetsController()!=null)
                row.getWindowInsetsController().hide(WindowInsets.Type.ime());
            startActivity(launcherIntent(app),options);
            if (side) {
                if (landing==null) finish();
                else landing.handOff();
                return;
            }
            /*
             * Picker is a launcher task, so leaving it alive after the target
             * starts keeps a fullscreen opaque window above the new freeform
             * task on some MIUI/HyperOS builds. Give ActivityTaskManager a
             * short handoff window, then remove only Picker's own task.
             */
            mainHandler.postDelayed(() -> {
                if (!isFinishing() && !isDestroyed()) finishAndRemoveTask();
            }, 450L);
        }
        catch (RuntimeException denied) {
            if (handoff!=null) { endHandoff(); return; }
            if (landing!=null) landing.close();
            launchPending = false;
            Toast.makeText(this,"系统未允许该应用以小窗启动，请尝试系统最近任务菜单。",Toast.LENGTH_LONG).show();
        }
    }
}
