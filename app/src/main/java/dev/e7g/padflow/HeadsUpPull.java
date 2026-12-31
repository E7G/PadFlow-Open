package dev.e7g.padflow;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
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
import android.view.ViewTreeObserver;
import android.widget.TextView;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import static de.robv.android.xposed.XposedHelpers.*;

/** Only consider a pinned row already picked by the collapsed-shade helper.
 * Leave taps, horizontal dismissal and ordinary shade scrolling with SystemUI. */
final class HeadsUpPull {
    private Pull active,settling;
    private Pull ending;
    private PullCover flying;
    private final EntryPolicy.BannerSend bare=new EntryPolicy.BannerSend();
    private int samples,streams,exits;

    private final ShellHandoff handoff;

    HeadsUpPull(ShellHandoff handoff) { this.handoff=handoff; }

    // Resolve the host members once, not in the first DOWN dispatch. No
    // instance, notification, action, icon or lock state is cached here.
    private static void prepareMembers(Class<?> helper,ClassLoader loader) {
        String ns="com.android.systemui.statusbar.notification.";
        try {
            Class<?> row=findField(helper,"mPickedChild").getType();
            findField(helper,"mHeadsUpManager");
            for (String name:new String[]{"mIsHeadsUp","mShowingPublic","mIsSummaryWithChildren",
                    "mActualHeight","mKey","mEntryAdapter"}) findField(row,name);
            findMethodBestMatch(row,"isPinned",new Class<?>[0]);
            findMethodBestMatch(row,"areGutsExposed",new Class<?>[0]);
            Class<?> manager=findClass(ns+"headsup.HeadsUpManagerImpl",loader);
            Class<?> entry=findMethodBestMatch(manager,"getHeadsUpEntry",new Class<?>[]{String.class})
                    .getReturnType();
            findField(entry,"mPostTime");
            findMethodBestMatch(findClass(ns+"collection.NotificationEntryAdapter",loader),
                    "getSbn",new Class<?>[0]);
        } catch (Throwable unavailable) { /* normal per-instance lookup on other builds */ }
    }

    void install(ClassLoader loader) {
        // The two-column layout can mount the stack outside NotificationPanelView.
        Class<?> panel=findClass("com.android.systemui.shade.NotificationShadeWindowView",loader);
        Class<?> helper=findClass("com.android.systemui.statusbar.notification.headsup.HeadsUpTouchHelper",loader);
        findField(helper,"mPickedChild");
        findField(helper,"mTouchingHeadsUpView");
        if (!HostProfile.phone()) prepareMembers(helper,loader);
        if (!HostProfile.phone()) try { installShadeTail(loader); }
        catch (Throwable unavailable) { /* no layout coalescing */ }
        if (!HostProfile.phone()) try { installExit(loader); }
        catch (Throwable unavailable) { /* keep the normal host exit */ }
        findAndHookMethod(panel,"dispatchTouchEvent",MotionEvent.class,new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                MotionEvent e=(MotionEvent)p.args[0];
                if (e.getActionMasked()==MotionEvent.ACTION_DOWN) {
                    bare.cancel();
                    if (flying!=null) flying.close();
                    // Let the original dispatcher hit-test the unmodified row.
                    // No drawing occurs between the two hooks on the UI thread.
                    Pull old=settling;
                    if (old!=null) {
                        if (old.panel==p.thisObject && safe(e) && old.cover!=null &&
                                old.displaced && old.stretch.equals(old.row.getAnimationMatrix())) {
                            old.row.setAnimationMatrix(null);
                            old.displaced=false;
                        } else old.stopReturn();
                    }
                }
                Pull a=active;
                if (a==null || a.panel!=p.thisObject) return;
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

            @Override protected void afterHookedMethod(MethodHookParam p) {
                Pull old=settling;
                if (old==null || ((MotionEvent)p.args[0]).getActionMasked()!=MotionEvent.ACTION_DOWN) return;
                try {
                    Pull next=active;
                    if (!p.hasThrowable() && next!=null && next.matchesReturn(old) &&
                            old.row.getAnimationMatrix()==null && old.atOrigin()) {
                        old.row.setAnimationMatrix(old.stretch);
                        old.displaced=true;
                        return;
                    }
                } catch (Throwable unavailable) { /* discard the old drawing */ }
                old.stopReturn();
            }
        });
        findAndHookMethod(helper,"onInterceptTouchEvent",MotionEvent.class,new XC_MethodHook(){
            @Override protected void afterHookedMethod(MethodHookParam p) {
                MotionEvent e=(MotionEvent)p.args[0];
                if (p.hasThrowable() || e.getActionMasked()!=MotionEvent.ACTION_DOWN || active!=null) return;
                try {
                    Object h=p.thisObject;
                    if (!getBooleanField(h,"mTouchingHeadsUpView")) return;
                    if (!safe(e) || !(getObjectField(h,"mPickedChild") instanceof View row) || !eligible(row)) return;
                    // The helper may pick the top entry even for a DOWN outside it.
                    Rect hit=new Rect();
                    if (!row.getGlobalVisibleRect(hit)) return;
                    int height=Math.min(hit.height(),getIntField(row,"mActualHeight"));
                    hit.bottom=hit.top+height;
                    hit.inset(hit.width()/6,0);
                    if (!hit.contains((int)e.getRawX(),(int)e.getRawY())) return;
                    Object manager=getObjectField(h,"mHeadsUpManager");
                    Object entry=callMethod(manager,"getHeadsUpEntry",NotificationWindow.rowKey(row));
                    if (entry==null || SystemClock.elapsedRealtime()<getLongField(entry,"mPostTime")) return;
                    View parent=row;
                    while (!panel.isInstance(parent) && parent.getParent() instanceof View v) parent=v;
                    if (!panel.isInstance(parent)) return;
                    Object adapter=NotificationWindow.binding(row);
                    PendingIntent action=target(row,adapter);
                    if (action==null) return;
                    active=new Pull((ViewGroup)parent,row,adapter,action,e,height,manager,entry);
                    if (!parent.postDelayed(active,2500)) active.run();
                } catch (Throwable failure) { ShellEntry.report(failure); }
            }
        });
    }

    private ShadeTail shadeTail;
    private java.lang.reflect.Method shadeUpdate;
    private int tails;

    // The notification panel child can be hidden while its full-screen
    // root is still visible. Keep the host's own insets calculation until
    // window visibility catches up. No notification or input is retained.
    private final class ShadeTail implements Runnable, ViewTreeObserver.OnWindowVisibilityChangeListener {
        ViewTreeObserver observer;
        final Object region;
        final View panel;
        final long armed=SystemClock.uptimeMillis();
        ShadeTail(Object region,View panel) { this.region=region; this.panel=panel; }

        boolean defer() {
            try {
                if (!(getObjectField(region,"mNotificationPanelView") instanceof View child)
                        || child.getRootView()!=panel.getRootView()) return false;
                if (!EntryPolicy.lastLayout(SystemClock.uptimeMillis()-armed,
                        panel.isInLayout(),Boolean.FALSE.equals(callMethod(child,"isVisibleToUser")),
                        panel.isAttachedToWindow(),
                        getBooleanField(region,"mShouldAdjustInsets"),
                        getBooleanField(region,"mForceCollapsedUntilLayout"))) return false;
                Object manager=getObjectField(region,"mHeadsUpManager");
                if (getBooleanField(manager,"mHasPinnedNotification") ||
                        !Boolean.FALSE.equals(callMethod(getObjectField(manager,"mHeadsUpAnimatingAway"),
                                "getValue")) ||
                        !Boolean.FALSE.equals(callMethod(region,"shouldMakeEntireScreenTouchable")))
                    return false;
                ViewTreeObserver tree=panel.getViewTreeObserver();
                if (!tree.isAlive() || panel.getWindowVisibility()!=View.VISIBLE) return false;
                tree.addOnWindowVisibilityChangeListener(this);
                observer=tree;
                return true;
            } catch (Throwable unavailable) { return false; }
        }

        @Override public void onWindowVisibilityChanged(int visibility) {
            if (visibility!=View.VISIBLE && shadeTail==this) panel.post(this);
        }

        void clear() {
            shadeTail=null;
            panel.removeCallbacks(this);
            if (observer!=null && observer.isAlive())
                observer.removeOnWindowVisibilityChangeListener(this);
        }

        @Override public void run() {
            if (shadeTail!=this) return;
            boolean pending=observer!=null;
            clear();
            if (!pending) return;
            try { shadeUpdate.invoke(region); }
            catch (Throwable unavailable) { /* host replaced */ }
        }
    }

    private void installShadeTail(ClassLoader loader) {
        Class<?> type=findClass("com.android.systemui.statusbar.phone.ShadeTouchableRegionManager",loader);
        var update=findMethodExact(type,"updateTouchableRegion");
        if (update.getReturnType()!=void.class) return;
        XposedBridge.hookMethod(update,new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                ShadeTail tail=shadeTail;
                if (tail==null || tail.region!=p.thisObject ||
                        android.os.Looper.myLooper()!=android.os.Looper.getMainLooper()) return;
                // A second host request always wins, including re-expansion,
                // a new banner, a screen lock or a different layout.
                boolean deferred=tail.observer==null && tail.defer();
                if (deferred) p.setResult(null);
                else tail.clear();
                if (tails++<12) android.util.Log.d("PadFlowPull","tail="+deferred);
            }
        });
        shadeUpdate=update;
    }

    // Only the animation enqueue, not the removal, visibility or notification
    // lifecycle. The host still handles pending appearances and expanded rows.
    private void installExit(ClassLoader loader) {
        String ns="com.android.systemui.statusbar.notification.";
        Class<?> controller=findClass(ns+"stack.NotificationStackScrollLayoutController",loader);
        Class<?> item=findClass(ns+"collection.NotificationEntry",loader);
        Class<?> stack=findField(controller,"mView").getType();
        findField(stack,"mHeadsUpGoingAwayAnimationsAllowed");
        findField(stack,"mIsExpanded");
        findField(stack,"mWillExpand");
        findField(stack,"mHeadsUpChangeAnimations");
        findField(item,"row");
        var update=findMethodExact(stack,"requestChildrenUpdate");
        if (update.getReturnType()!=void.class) return;
        var enqueue=findMethodExact(controller,"generateHeadsUpAnimation",item,boolean.class);
        if (enqueue.getReturnType()!=void.class) return;
        XposedBridge.hookMethod(enqueue,new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                Pull current=ending;
                if (current==null || !Boolean.FALSE.equals(p.args[1]) ||
                        android.os.Looper.myLooper()!=android.os.Looper.getMainLooper()) return;
                try {
                    Object view=getObjectField(p.thisObject,"mView");
                    if (!(getObjectField(view,"mHeadsUpChangeAnimations") instanceof java.util.Map<?,?> queue))
                        return;
                    if (EntryPolicy.coverOwnsExit(false,p.args[0]==current.endingEntry,
                            getObjectField(p.args[0],"row")==current.row,
                            NotificationWindow.binding(current.row)==current.adapter,
                            !getBooleanField(view,"mIsExpanded") && !getBooleanField(view,"mWillExpand"),
                            queue.containsKey(current.row),
                            flying!=null && flying==current.endingCover && flying.valid())) {
                        // Keep the stack's coalesced pre-draw. It also drains
                        // the host's pending unpin work without an animation.
                        // If unavailable, leave the whole original call intact.
                        update.invoke(view);
                        p.setResult(null);
                        current.skippedExit=true;
                    }
                } catch (Throwable unavailable) { /* ownership not proven: run original */ }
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
        return adapter==null ? null : NotificationWindow.target(row.getContext(),NotificationWindow.notification(adapter));
    }

    private final class Pull implements Runnable {
        final ViewGroup panel;
        final View row;
        final Object adapter,manager,entry;
        final long posted;
        ValueAnimator rebound;
        int ticks;
        long lastTick,maxGap;
        final Runnable timeout=()->{ if (settling==this) stopReturn(); };
        final PendingIntent action;
        final long down;
        final long readyMs;
        long firstMoveMs=-1,releaseMs=-1;
        int moves;
        float firstDx,firstDy;
        boolean accelerated;
        final float x,y,d;
        final int slop,height,rotation;
        final boolean landscape;
        final VelocityTracker speed=VelocityTracker.obtain();
        boolean owned,finished;
        final ShellHandoff.PullHint hint;
        TextView badge;
        float promptOffset,promptAlpha;
        float caughtPrompt=-1;
        int promptFrom=-1,promptTo=-1,promptBase=-1;
        PullCover cover;
        float shift,progress,peakY,catchShift,catchAlpha;
        Matrix stretch;
        boolean displaced,blocked;
        float renderedScale=1;

        Pull(ViewGroup panel,View row,Object adapter,PendingIntent action,MotionEvent e,int height,
             Object manager,Object entry) {
            this.panel=panel; this.row=row; this.adapter=adapter; this.action=action;
            this.manager=manager; this.entry=entry; posted=getLongField(entry,"mPostTime");
            this.height=height;
            rotation=row.getDisplay().getRotation();
            landscape=panel.getWidth()>panel.getHeight();
            d=row.getResources().getDisplayMetrics().density;
            slop=ViewConfiguration.get(row.getContext()).getScaledTouchSlop();
            down=e.getDownTime(); x=e.getRawX(); y=e.getRawY();
            speed.addMovement(e);
            // One asynchronous geometry lookup for a qualified DOWN. It
            // cannot move a task and carries no pending intent or row.
            hint=HostProfile.phone() ? null : handoff.predictPull(rotation,panel.getWidth(),panel.getHeight(),d);
            readyMs=SystemClock.uptimeMillis()-down;
        }

        boolean matchesReturn(Pull old) {
            return old.panel==panel && old.row==row && old.adapter==adapter && old.entry==entry &&
                    old.manager==manager && old.posted==posted && old.action.equals(action) &&
                    old.rotation==rotation && old.height==height && old.d==d && old.shift>0 &&
                    row.getAnimation()==null && old.cover!=null && old.cover.valid() &&
                    ValueAnimator.areAnimatorsEnabled();
        }

        boolean atOrigin() {
            int[] xy=new int[2];
            row.getLocationOnScreen(xy);
            return cover.matches(xy[0],xy[1],row.getWidth(),height);
        }

        boolean handle(XC_MethodHook.MethodHookParam p,MotionEvent e) throws Throwable {
            int a=e.getActionMasked();
            boolean up=a==MotionEvent.ACTION_UP;
            if (a==MotionEvent.ACTION_MOVE && firstMoveMs<0) firstMoveMs=e.getEventTime()-down;
            if (up) releaseMs=e.getEventTime()-down;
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
            // Batches contain extra trajectory data; keep the platform estimate.
            if (e.getHistorySize()!=0) moves=2;
            if (a==MotionEvent.ACTION_MOVE && ++moves==1) {
                firstDx=dx;
                firstDy=dy;
            }
            boolean releaseOnly=false;
            if (!owned) {
                int cue=EntryPolicy.pullDirection(dx,dy,slop);
                releaseOnly=up && EntryPolicy.twoPoint(dx,dy,slop,d,e.getEventTime()-down,
                        firstMoveMs<0 && e.getHistorySize()==0);
                if ((!releaseOnly && a!=MotionEvent.ACTION_MOVE) || cue<0 ||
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
                // Two-point pulls have no MOVE to start lookup. Overlap it with
                // cover setup, but never wait or resolve an ordinary tap.
                if (hint!=null)
                    NotificationWindow.resolve(handoff,hint,action,rotation,panel.getWidth(),panel.getHeight());
                Pull old=settling;
                if (old!=null && !releaseOnly && matchesReturn(old) && old.displaced &&
                        old.stretch.equals(row.getAnimationMatrix())) {
                    // Only the current drawing changes hands. This stream owns
                    // its own DOWN, velocity, launch checks and destination hint.
                    cover=old.cover;
                    old.cover=null;
                    caughtPrompt=cover.resumeDrag();
                    stretch=old.stretch;
                    displaced=true;
                    old.displaced=false;
                    shift=catchShift=old.shift;
                    progress=catchAlpha=old.progress;
                }
                if (old!=null) old.stopReturn();
                if (cover==null) showBadge(releaseOnly);
            }
            float travel=dy-slop;
            float offset=dy-e.getY();
            for (int i=0;i<e.getHistorySize();i++)
                peakY=Math.max(peakY,offset+e.getHistoricalY(i));
            peakY=Math.max(peakY,dy);
            float velocity=0;
            if (up && !releaseOnly) {
                speed.computeCurrentVelocity(1000);
                float tracked=speed.getYVelocity();
                velocity=EntryPolicy.releaseVelocity(tracked,peakY,dy,slop);
                if (moves==1 && catchShift==0 && EntryPolicy.lateAcceleration(
                        tracked,peakY,dx,dy,slop,d,releaseMs,firstDx,firstDy,firstMoveMs)) {
                    velocity=1000f*dy/releaseMs;
                    accelerated=true;
                }
            }
            boolean commit=releaseOnly || EntryPolicy.pullLaunch(travel,velocity,
                    d,landscape,panel.getWidth(),panel.getHeight());
            if (up || commit || Math.abs(dx)>Math.max(2*slop,dy)) {
                finished=true;
                boolean sent=false;
                try {
                    // The last normal drag sample may be one frame behind
                    // UP. Land a short vertical pull at the actual release
                    // before the return starts. Never promote it to a fling.
                    if (up && !commit && displaced && dy>Math.max(slop,Math.abs(dx)) &&
                            peakY-dy<=slop) follow(travel);
                    if (commit && dy>Math.abs(dx) && current()) {
                        follow(travel);
                        int reveal=Math.round(height*renderedScale+EntryPolicy.bannerGrowth(shift));
                        boolean animate=cover!=null && displaced && ValueAnimator.areAnimatorsEnabled();
                        NotificationWindow.Launch launch=NotificationWindow.prepare(row,reveal,
                                hint==null ? null : hint.landing,animate,true);
                        if (animate) {
                            PullCover next=cover;
                            EntryPolicy.Dispatch gate=new EntryPolicy.Dispatch(SystemClock.elapsedRealtime());
                            sent=launch.submit(row,action,gate,delivered->{
                                if (flying!=next) return;
                                if (delivered) exit.confirm();
                                else next.close();
                            });
                            if (sent) {
                                cover=null;
                                flying=next;
                                SideArrival.Target target=launch.pull()==null ? null : launch.pull().target;
                                try { next.launch(launch.destination(),target,
                                        releaseOnly && launch.destination()==null && launch.pull()==null ? hint : null,
                                        target==null ? null : launch.pull().animationHandler(),this::flightFrame,()->{
                                    gate.cancel();
                                    if (flying==next) flying=null;
                                    restoreSource();
                                }); }
                                catch (RuntimeException unavailable) { next.close(); }
                            }
                        } else {
                            // A disabled animation or an occupied row matrix
                            // does not make a pinned pull a shade button tap.
                            // Never perform the send IPC or collapse a panel
                            // on this dispatch, even when no cover was built.
                            EntryPolicy.Dispatch ticket=bare.begin(SystemClock.elapsedRealtime());
                            sent=launch.submit(row,action,ticket,delivered->{
                                if (!bare.finish(ticket,delivered,SystemClock.elapsedRealtime())) return;
                                try {
                                    if (eligible(row) && row.getDisplay().getRotation()==rotation)
                                        endBanner(null); // rechecks original entry and post time
                                } catch (Throwable unavailable) { /* let the host retire its row */ }
                            });
                            if (!sent) bare.cancel();
                        }
                    }
                } finally {
                    if (!sent && displaced && ValueAnimator.areAnimatorsEnabled()) startReturn();
                    else removeBadge();
                    if (up) run();
                }
            } else follow(travel);
            return true;
        }

        // Never change the existing row's layout, pivot, hit
        // region or system-owned scale/translation properties. Yield if the
        // host already owns (or takes over) the transient animation matrix.
        void follow(float travel) {
            float limit=EntryPolicy.pullLimit(landscape,d);
            float offset;
            if (!blocked) {
                Matrix live=row.getAnimationMatrix();
                if ((displaced ? !stretch.equals(live) : live!=null) ||
                        row.getAnimation()!=null || adapter!=NotificationWindow.binding(row) ||
                        (cover!=null && (!cover.valid() || posted!=getLongField(entry,"mPostTime")))) {
                    resetStretch();
                    clearCover();
                    blocked=true;
                } else if (cover!=null) {
                    int w=panel.getWidth(),h=panel.getHeight();
                    float target=EntryPolicy.bannerShift(travel,limit,w,h);
                    float alpha=EntryPolicy.bannerProgress(travel,limit);
                    if (catchShift>0) {
                        if (travel<=-slop) catchShift=catchAlpha=0;
                        target=EntryPolicy.Rebound.caught(target,catchShift,
                                EntryPolicy.bannerShift(limit,limit,w,h),travel,slop);
                        alpha=EntryPolicy.Rebound.caught(alpha,catchAlpha,1,travel,slop);
                    }
                    moveCover(target,alpha);
                } else {
                    render(EntryPolicy.rowScale(travel,limit,height));
                }
            }
            offset=blocked ? EntryPolicy.pullOffset(travel,limit) :
                    (renderedScale-1)*height+EntryPolicy.bannerBottom(shift);
            float ordinary=EntryPolicy.promptAlpha(travel,limit);
            float alpha=ordinary;
            if (cover!=null && caughtPrompt>=0) {
                alpha=EntryPolicy.Rebound.prompt(caughtPrompt,travel,limit,slop);
                if (promptFrom<0) {
                    promptFrom=Math.round(1000*caughtPrompt);
                    promptTo=Math.round(1000*alpha);
                    promptBase=Math.round(1000*ordinary);
                }
                if (travel<=-slop) caughtPrompt=0;
            }
            prompt(offset,alpha);
        }

        void prompt(float offset,float alpha) {
            promptOffset=offset;
            promptAlpha=alpha;
            if (cover!=null) cover.prompt(offset,alpha);
            else if (badge!=null) {
                badge.setTranslationY(offset);
                badge.setAlpha(alpha);
            }
        }

        void moveCover(float distance,float alpha) {
            if (shift==distance && progress==alpha) return;
            if (distance<=0) resetStretch();
            else {
                if (stretch==null) stretch=new Matrix();
                stretch.setTranslate(0,distance);
                row.setAnimationMatrix(stretch);
                displaced=true;
            }
            shift=distance; progress=alpha;
            cover.track(distance,alpha);
        }

        void clearCover() {
            if (cover!=null) cover.close();
            cover=null;
            shift=progress=0;
        }

        // At the resistance cap, don't invalidate the row again for identical samples.
        void render(float scale) {
            if (renderedScale==scale) return;
            if (scale<=1) { resetStretch(); return; }
            if (stretch==null) stretch=new Matrix();
            stretch.setScale(1,scale);
            row.setAnimationMatrix(stretch);
            renderedScale=scale;
            displaced=true;
        }

        void resetStretch() {
            if (displaced && stretch.equals(row.getAnimationMatrix())) {
                row.setAnimationMatrix(null);
            }
            renderedScale=1;
            displaced=false;
        }

        boolean samePost() {
            return adapter==NotificationWindow.binding(row) &&
                    entry==callMethod(manager,"getHeadsUpEntry",NotificationWindow.rowKey(row)) &&
                    posted==getLongField(entry,"mPostTime");
        }

        boolean current() {
            return eligible(row) && samePost() &&
                    action.equals(target(row,adapter));
        }

        // Do not pop the original banner back to its old position under
        // the travelling cover. A new DOWN closes the cover (and restores
        // the row) before dispatch. Never write the host's normal alpha.
        final EntryPolicy.Exit exit=new EntryPolicy.Exit();
        boolean hidden,retired;

        void restoreSource() {
            if (hidden && row.getTransitionAlpha()==0) row.setTransitionAlpha(1);
            hidden=false;
        }

        void flightFrame(float phase) {
            if (retired) return;
            PullCover next=flying;
            if (next==null) return;
            try {
                if (!row.isAttachedToWindow() || !getBooleanField(row,"mIsHeadsUp") ||
                        adapter!=NotificationWindow.binding(row) || posted!=getLongField(entry,"mPostTime") ||
                        row.getTransitionAlpha()!=(hidden ? 0 : 1) || row.getAnimation()!=null) {
                    next.close();
                } else if (exit.take(phase)) {
                    retired=true;
                    restoreSource();
                    endBanner(next);
                } else if (!hidden) {
                    row.setTransitionAlpha(0);
                    hidden=true;
                }
            } catch (Throwable unavailable) { next.close(); }
        }

        // Only the transient heads-up entry, never the notification itself.
        // Unknown SystemUI builds keep their normal banner timeout.
        Object endingEntry;
        PullCover endingCover;
        boolean skippedExit;

        void endBanner(PullCover next) {
            try {
                if (!manager.getClass().getName().equals(
                        "com.android.systemui.statusbar.notification.headsup.HeadsUpManagerImpl") ||
                        !samePost()) return;
                var end=manager.getClass().getDeclaredMethod("removeNotification",
                        String.class,String.class,boolean.class);
                if (end.getReturnType()!=boolean.class) return;
                if (next!=null && ending==null && next==flying && next.valid()) {
                    try {
                        endingEntry=getObjectField(entry,"mEntry");
                        endingCover=next;
                        if (endingEntry!=null) ending=this;
                    } catch (Throwable unavailable) { /* normal exit */ }
                }
                boolean removed;
                try {
                    removed=Boolean.TRUE.equals(end.invoke(manager,NotificationWindow.rowKey(row),"PadFlow",true));
                } finally {
                    if (ending==this) ending=null;
                    endingEntry=null;
                    endingCover=null;
                }
                boolean refreshed=removed && skippedExit && next!=null && next==flying &&
                        next.valid() && refreshUnpin();
                if (exits<8) {
                    exits++;
                    android.util.Log.d("PadFlowPull","coverExit="+skippedExit+" refreshed="+refreshed);
                }
            } catch (ReflectiveOperationException | RuntimeException ignored) { /* timeout */ }
        }

        // Some hosts notify listeners BEFORE publishing the "animating away"
        // state. A last unpin can therefore drop the host's own insets listener
        // for the final visible frames. Recheck once after synchronous removal,
        // never set an input region, edit the host flags or forward touches.
        private boolean refreshUnpin() {
            try {
                if (!(getObjectField(manager,"mHeadsUpPhoneListeners") instanceof java.util.List<?> list)
                        || list.size()!=1) return false;
                Object bridge=list.get(0);
                String name="com.android.systemui.statusbar.phone.ShadeTouchableRegionManager";
                if (!bridge.getClass().getName().equals(name+"$$ExternalSyntheticLambda0")) return false;
                Object region=getObjectField(bridge,"f$0");
                if (!region.getClass().getName().equals(name) ||
                        getObjectField(region,"mHeadsUpManager")!=manager ||
                        getObjectField(region,"mNotificationShadeWindowView")!=panel) return false;
                Object away=getObjectField(manager,"mHeadsUpAnimatingAway");
                if (!EntryPolicy.staleUnpin(getBooleanField(manager,"mHasPinnedNotification"),
                        Boolean.TRUE.equals(callMethod(away,"getValue")),
                        getBooleanField(region,"mShouldAdjustInsets"),
                        Boolean.FALSE.equals(callMethod(region,"shouldMakeEntireScreenTouchable"))))
                    return false;
                if (shadeUpdate==null) return false;
                if (shadeTail!=null) shadeTail.clear();
                shadeUpdate.invoke(region);
                if (!getBooleanField(region,"mShouldAdjustInsets")) return false;
                ShadeTail tail=new ShadeTail(region,panel);
                // The callback normally runs on visibility change. This
                // also bounds retention if the window stays open or detaches.
                if (panel.postDelayed(tail,EntryPolicy.SHADE_LIMIT)) shadeTail=tail;
                return true;
            } catch (Throwable unavailable) { return false; }
        }

        // The input stream may already have ended. Only hold this row's own
        // matrix until it settles, or until SystemUI or a new DOWN takes over.
        void startReturn() {
            if (cover!=null) cover.returning();
            float start=promptOffset,alpha=promptAlpha;
            float from=shift,opacity=progress;
            settling=this;
            rebound=ValueAnimator.ofFloat(0,1);
            long released=android.view.animation.AnimationUtils.currentAnimationTimeMillis();
            boolean normal=ValueAnimator.getDurationScale()==1;
            rebound.setDuration(EntryPolicy.Rebound.DURATION);
            rebound.setInterpolator(null);
            panel.postDelayed(timeout,2200);
            rebound.addUpdateListener(a->{
                if (settling!=this) return;
                try {
                    if (!row.isShown() || row.getDisplay()==null || row.getDisplay().getRotation()!=rotation ||
                            row.getAnimation()!=null || !stretch.equals(row.getAnimationMatrix()) ||
                            adapter!=NotificationWindow.binding(row) || !getBooleanField(row,"mIsHeadsUp") ||
                            posted!=getLongField(entry,"mPostTime") || (cover!=null && !cover.valid())) {
                        stopReturn(); return;
                    }
                    float elapsed=EntryPolicy.Rebound.elapsed(a.getAnimatedFraction(),
                            android.view.animation.AnimationUtils.currentAnimationTimeMillis()-released,normal);
                    float remaining=EntryPolicy.Rebound.position(elapsed);
                    float fade=EntryPolicy.Rebound.opacity(elapsed);
                    long now=SystemClock.uptimeMillis();
                    if (ticks++>0) maxGap=Math.max(maxGap,now-lastTick);
                    lastTick=now;
                    float offset=start*remaining;
                    if (cover!=null) moveCover(from*remaining,opacity*fade);
                    else render(1+offset/height);
                    prompt(offset,alpha*fade);
                } catch (Throwable failure) { stopReturn(); ShellEntry.report(failure); }
            });
            rebound.addListener(new AnimatorListenerAdapter(){
                @Override public void onAnimationEnd(Animator animation) {
                    if (settling==Pull.this) {
                        settling=null; rebound=null;
                        panel.removeCallbacks(timeout);
                        removeBadge();
                        if (samples<6) {
                            samples++;
                            android.util.Log.d("PadFlowPull",
                                "return ticks="+ticks+" maxGapMs="+maxGap);
                        }
                    }
                }
            });
            rebound.start();
        }

        void stopReturn() {
            settling=null;
            panel.removeCallbacks(timeout);
            if (rebound!=null) rebound.cancel();
            rebound=null;
            removeBadge();
        }

        void showBadge(boolean releaseOnly) {
            int[] xy=new int[2];
            row.getLocationOnScreen(xy);
            int left=xy[0]+row.getWidth()/2,top=xy[1]+height;
            panel.getLocationOnScreen(xy);
            left-=xy[0]; top-=xy[1];
            int width=row.getWidth();
            if (xy[0]==0 && xy[1]==0 && left>=width/2 && left+width-width/2<=panel.getWidth() &&
                    top>=height && top+EntryPolicy.bannerBottom(.5f*EntryPolicy.pullLimit(landscape,d))<=panel.getHeight() &&
                    width>=height && panel.isHardwareAccelerated() && ValueAnimator.areAnimatorsEnabled()) {
                try {
                    cover=new PullCover(panel,left-width/2,top-height,width,height,rotation,releaseOnly);
                    cover.show(action.getCreatorPackage());
                    return; // the same drawing owns the tracking prompt
                } catch (RuntimeException unavailable) { clearCover(); }
            }
            int w=Math.round(104*d),h=Math.round(32*d);
            badge=new TextView(panel.getContext());
            badge.setText(PullCover.PROMPT);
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
            clearCover();
            if (badge!=null) panel.getOverlay().remove(badge);
            badge=null;
        }

        @Override public void run() {
            if (active!=this) return;
            active=null;
            panel.removeCallbacks(this);
            speed.recycle();
            if (!owned && settling!=null) settling.stopReturn();
            if (settling!=this) removeBadge();
            if (streams<8) {
                streams++;
                android.util.Log.d("PadFlowPull","stream readyMs="+readyMs+" firstMoveMs="+firstMoveMs+
                        " caught="+(catchShift>0)+" releaseMs="+releaseMs+" owned="+owned+" firstQueue="+(hint!=null && hint.first)+
                        " geometry="+(hint==null ? -1 : hint.stage)+" accelerated="+accelerated+
                        (promptFrom<0 ? "" : " prompt="+promptFrom+"/"+promptTo+"/"+promptBase));
            }
        }
    }
}
