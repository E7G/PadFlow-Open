package dev.e7g.padflow;

import android.app.PendingIntent;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.TextView;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import static de.robv.android.xposed.XposedHelpers.*;

/** Only consider a pinned row already picked by the collapsed-shade helper.
 * Leave taps, horizontal dismissal and ordinary shade scrolling with SystemUI. */
final class HeadsUpPull {
    private Pull active;
    private int seen;

    private void once(int mark) {
        if ((seen & mark)!=0) return;
        seen|=mark;
        XposedBridge.log("PadFlow: pull stage "+mark);
    }

    void install(ClassLoader loader) {
        // The two-column layout can mount the stack outside NotificationPanelView.
        Class<?> panel=findClass("com.android.systemui.shade.NotificationShadeWindowView",loader);
        Class<?> helper=findClass("com.android.systemui.statusbar.notification.headsup.HeadsUpTouchHelper",loader);
        findField(helper,"mPickedChild");
        findField(helper,"mTouchingHeadsUpView");
        findAndHookMethod(panel,"dispatchTouchEvent",MotionEvent.class,new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                Pull a=active;
                if (a==null || a.panel!=p.thisObject) return;
                MotionEvent e=(MotionEvent)p.args[0];
                try {
                    if (e.getActionMasked()==MotionEvent.ACTION_DOWN || e.getDownTime()!=a.down) {
                        a.run();
                        return;
                    }
                    if (a.handle(p,e)) p.setResult(true);
                } catch (Throwable failure) {
                    if (a.owned) p.setResult(true);
                    a.run();
                    ShellEntry.report(failure);
                }
            }
        });
        findAndHookMethod(helper,"onInterceptTouchEvent",MotionEvent.class,new XC_MethodHook(){
            @Override protected void afterHookedMethod(MethodHookParam p) {
                MotionEvent e=(MotionEvent)p.args[0];
                if (p.hasThrowable() || e.getActionMasked()!=MotionEvent.ACTION_DOWN || active!=null) return;
                try {
                    Object h=p.thisObject;
                    if (!getBooleanField(h,"mTouchingHeadsUpView")) return;
                    once(1);
                    if (!safe(e) || !(getObjectField(h,"mPickedChild") instanceof View row) || !eligible(row)) return;
                    once(2);
                    // The helper may pick the top entry even for a DOWN outside it.
                    Rect hit=new Rect();
                    if (!row.getGlobalVisibleRect(hit)) return;
                    int height=Math.min(hit.height(),getIntField(row,"mActualHeight"));
                    hit.bottom=hit.top+height;
                    hit.inset(hit.width()/6,0);
                    if (!hit.contains((int)e.getRawX(),(int)e.getRawY())) return;
                    once(4);
                    Object manager=getObjectField(h,"mHeadsUpManager");
                    Object entry=callMethod(manager,"getHeadsUpEntry",getObjectField(row,"mKey"));
                    if (entry==null || SystemClock.elapsedRealtime()<getLongField(entry,"mPostTime")) return;
                    View parent=row;
                    while (!panel.isInstance(parent) && parent.getParent() instanceof View v) parent=v;
                    if (!panel.isInstance(parent)) return;
                    once(8);
                    Object adapter=getObjectField(row,"mEntryAdapter");
                    PendingIntent action=target(row,adapter);
                    if (action==null) return;
                    active=new Pull((ViewGroup)parent,row,adapter,action,e,height);
                    once(16);
                    if (!parent.postDelayed(active,2500)) active.run();
                } catch (Throwable failure) { ShellEntry.report(failure); }
            }
        });
    }

    private static boolean safe(MotionEvent e) {
        return e.getPointerCount()==1 && e.isFromSource(InputDevice.SOURCE_TOUCHSCREEN) &&
                (e.getFlags() & (MotionEvent.FLAG_WINDOW_IS_OBSCURED |
                        MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED))==0;
    }

    private static boolean eligible(View row) {
        return row.isAttachedToWindow() && row.isShown() && row.getDisplay()!=null &&
                row.getDisplay().getDisplayId()==0 && getBooleanField(row,"mIsHeadsUp") &&
                !getBooleanField(row,"mShowingPublic") && !getBooleanField(row,"mIsSummaryWithChildren") &&
                (boolean)callMethod(row,"isPinned") && !(boolean)callMethod(row,"areGutsExposed");
    }

    private static PendingIntent target(View row,Object adapter) {
        return adapter==null ? null : NotificationWindow.target(row.getContext(),callMethod(adapter,"getSbn"));
    }

    private final class Pull implements Runnable {
        final ViewGroup panel;
        final View row;
        final Object adapter;
        final PendingIntent action;
        final long down;
        final float x,y,d;
        final int slop,height,rotation;
        final boolean landscape;
        final VelocityTracker speed=VelocityTracker.obtain();
        boolean owned,finished;
        TextView badge;
        Matrix stretch;
        boolean displaced,blocked;

        Pull(ViewGroup panel,View row,Object adapter,PendingIntent action,MotionEvent e,int height) {
            this.panel=panel; this.row=row; this.adapter=adapter; this.action=action;
            this.height=height;
            rotation=row.getDisplay().getRotation();
            landscape=panel.getWidth()>panel.getHeight();
            d=row.getResources().getDisplayMetrics().density;
            slop=ViewConfiguration.get(row.getContext()).getScaledTouchSlop();
            down=e.getDownTime(); x=e.getRawX(); y=e.getRawY();
            speed.addMovement(e);
        }

        boolean handle(XC_MethodHook.MethodHookParam p,MotionEvent e) throws Throwable {
            int a=e.getActionMasked();
            boolean up=a==MotionEvent.ACTION_UP;
            if (a==MotionEvent.ACTION_CANCEL || !safe(e) || !row.isAttachedToWindow() ||
                    row.getDisplay()==null || row.getDisplay().getRotation()!=rotation) {
                run(); return owned;
            }
            if (finished) {
                if (up) run();
                return owned;
            }
            speed.addMovement(e);
            float dx=e.getRawX()-x,dy=e.getRawY()-y;
            if (!owned) {
                int cue=EntryPolicy.pullDirection(dx,dy,slop);
                if (a!=MotionEvent.ACTION_MOVE || cue<0 ||
                        e.getEventTime()-down>=ViewConfiguration.getLongPressTimeout()) {
                    run(); return false;
                }
                if (cue==0) return false;
                if (!current()) { run(); return false; }
                // Finish the real child stream once; never inject a DOWN or click.
                MotionEvent cancel=MotionEvent.obtain(e);
                try {
                    cancel.setAction(MotionEvent.ACTION_CANCEL);
                    XposedBridge.invokeOriginalMethod(p.method,p.thisObject,new Object[]{cancel});
                } finally { cancel.recycle(); }
                owned=true;
                once(32);
                showBadge();
            }
            float travel=dy-slop;
            if (up) speed.computeCurrentVelocity(1000);
            boolean commit=EntryPolicy.pullLaunch(travel,up ? speed.getYVelocity() : 0,d,landscape);
            if (up || commit || Math.abs(dx)>Math.max(2*slop,dy)) {
                finished=true;
                try {
                    if (commit && dy>Math.abs(dx) && current()) {
                        follow(travel);
                        int reveal=displaced ? Math.round(height*EntryPolicy.rowScale(travel,
                                EntryPolicy.pullLimit(landscape,d),height)) : height;
                        NotificationWindow.send(row,action,reveal);
                        once(64);
                    }
                } catch (PendingIntent.CanceledException ignored) { /* withdrawn */ }
                finally { removeBadge(); if (up) run(); }
            } else follow(travel);
            return true;
        }

        // Render the existing row only. Never change its layout, pivot, hit
        // region or system-owned scale/translation properties. Yield if the
        // host already owns (or takes over) the transient animation matrix.
        void follow(float travel) {
            float limit=EntryPolicy.pullLimit(landscape,d);
            float offset=EntryPolicy.pullOffset(travel,limit);
            if (!blocked) {
                Matrix live=row.getAnimationMatrix();
                if ((displaced ? !stretch.equals(live) : live!=null) ||
                        row.getAnimation()!=null || adapter!=getObjectField(row,"mEntryAdapter")) {
                    resetStretch();
                    blocked=true;
                } else {
                    float scale=EntryPolicy.rowScale(travel,limit,height);
                    if (scale>1) {
                        if (stretch==null) stretch=new Matrix();
                        stretch.setScale(1,scale);
                        row.setAnimationMatrix(stretch);
                        displaced=true;
                        offset=(scale-1)*height;
                        once(128);
                    } else resetStretch();
                }
            }
            badge.setTranslationY(offset);
            badge.setAlpha(.65f+.35f*Math.max(0,Math.min(1,travel/limit)));
        }

        void resetStretch() {
            if (displaced && stretch.equals(row.getAnimationMatrix())) {
                row.setAnimationMatrix(null);
                once(256);
            }
            displaced=false;
        }

        boolean current() {
            return eligible(row) && adapter==getObjectField(row,"mEntryAdapter") &&
                    action.equals(target(row,adapter));
        }

        void showBadge() {
            int[] xy=new int[2];
            row.getLocationOnScreen(xy);
            int left=xy[0]+row.getWidth()/2,top=xy[1]+height;
            panel.getLocationOnScreen(xy);
            left-=xy[0]; top-=xy[1];
            int w=Math.round(104*d),h=Math.round(32*d);
            badge=new TextView(panel.getContext());
            badge.setText("下拉打开小窗");
            badge.setTextSize(13);
            badge.setTextColor(0xffffffff);
            badge.setGravity(Gravity.CENTER);
            GradientDrawable bg=new GradientDrawable();
            bg.setColor(0xef275ebc);
            bg.setCornerRadius(h*.5f);
            badge.setBackground(bg);
            badge.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));
            badge.layout(left-w/2,top,left-w/2+w,top+h);
            panel.getOverlay().add(badge);
        }

        void removeBadge() {
            resetStretch();
            if (badge!=null) panel.getOverlay().remove(badge);
            badge=null;
        }

        @Override public void run() {
            if (active!=this) return;
            active=null;
            panel.removeCallbacks(this);
            speed.recycle();
            removeBadge();
        }
    }
}
