package dev.e7g.padflow;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.AnimatorSet;
import android.os.Handler;
import android.os.SystemClock;

/** A card is pooled by Quickstep. Never send a click to a task from a previous binding. */
final class OverviewGate {
    static boolean tailGuard(boolean currentNormal,boolean stableNormal,boolean animationRunning) {
        return currentNormal && stableNormal && !animationRunning;
    }

    // The NORMAL check runs in the animation phase, before pre-draw. Keep
    // the parent hidden for that entire frame. A second traversal must still
    // belong to the same selection, with the pager hidden by Launcher itself.
    static final class GridTail {
        private long selection,frame=-1;

        void checked(Object request,Object pinned,long owner,long now) {
            if (request==null || request!=pinned || now<0 || frame>=0) return;
            selection=owner;
            frame=now;
        }

        boolean ready(long current,long now,boolean invisible) {
            if (frame<0) return false;
            if (selection!=current || !invisible || now<frame) {
                reset();
                return false;
            }
            return now>frame;
        }

        void reset() { frame=-1; }
    }

    // Bind each zero-argument query independently. A pooled card, the
    // split controller and the gesture's target can all change between reads.
    static final class Query {
        private static final Object[] NONE=new Object[0];
        private final java.lang.reflect.Method method;

        private Query(java.lang.reflect.Method method) { this.method=method; }

        static Query bind(Class<?> owner,String name,Class<?> result) {
            if (owner==null || result==null || result==void.class) return null;
            try {
                java.lang.reflect.Method m=owner.getDeclaredMethod(name);
                if (java.lang.reflect.Modifier.isStatic(m.getModifiers()) || m.getReturnType()!=result)
                    return null;
                m.setAccessible(true);
                return new Query(m);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                return null;
            }
        }

        boolean supports(Object host) { return method.getDeclaringClass().isInstance(host); }

        Object read(Object host) throws IllegalAccessException {
            try { return method.invoke(host,NONE); }
            catch (java.lang.reflect.InvocationTargetException thrown) {
                // The getter ran. Do not invoke it a second time via Xposed.
                throw new IllegalStateException(thrown.getCause());
            }
        }
    }

    private static java.lang.reflect.Field field(Class<?> host,String name,Class<?> type)
            throws ReflectiveOperationException {
        var f=host.getDeclaredField(name);
        if (f.getType()!=type || java.lang.reflect.Modifier.isStatic(f.getModifiers()))
            throw new NoSuchFieldException(name);
        f.setAccessible(true);
        return f;
    }

    // Phone Quickstep can change the handler and each slop bit during a
    // gesture. Bind the layout once, never memoize a value from a MOVE.
    static final class InputAccess {
        private final Class<?> consumer,launcher;
        private final java.lang.reflect.Field handler,container,pilfer,move,gesture;

        private InputAccess(Class<?> host,Class<?> child,Class<?> base,Class<?> context)
                throws ReflectiveOperationException {
            consumer=host;
            launcher=child;
            handler=field(host,"mInteractionHandler",base);
            container=field(base,"mContainer",context);
            pilfer=field(host,"mPassedPilferInputSlop",boolean.class);
            move=field(host,"mPassedWindowMoveSlop",boolean.class);
            gesture=field(host,"mPassedSlopOnThisGesture",boolean.class);
        }

        static InputAccess bind(Class<?> host,Class<?> child,Class<?> base,Class<?> context) {
            if (host==null || child==null || base==null || child.getSuperclass()!=base ||
                    context==null || context.isPrimitive()) return null;
            try {
                // A subclass field with the same name would change the
                // result of a lookup on the actual handler.
                try { child.getDeclaredField("mContainer"); return null; }
                catch (NoSuchFieldException inherited) {
                    return new InputAccess(host,child,base,context);
                }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                return null;
            }
        }

        boolean matches(Object host) { return host!=null && host.getClass()==consumer; }
        boolean handles(Object value) { return value!=null && value.getClass()==launcher; }
        Object current(Object host) throws IllegalAccessException { return handler.get(host); }
        Object owner(Object value) throws IllegalAccessException { return container.get(value); }
        boolean passed(Object host) throws IllegalAccessException {
            return pilfer.getBoolean(host) && move.getBoolean(host) && gesture.getBoolean(host);
        }
    }

    // X, Y and scale can each invoke the same runner in one animation
    // phase. A duplicate is safe only after one successful queued apply,
    // never just because the elapsed milliseconds happen to match.
    static final class SpringPass {
        private final java.lang.reflect.Field callbacks,time,params,card,applier,targets,sequence;
        private java.lang.ref.WeakReference<Object> queue,set;
        private Object inFlight;
        private long frame,elapsed;
        private int number;
        private float progress;
        private boolean submitted;

        private SpringPass(Class<?> clock,Class<?> runner,Class<?> transform,Class<?> writer,
                           Class<?> view,Class<?> remote)
                throws ReflectiveOperationException {
            callbacks=field(clock,"mCallbacksRunning",boolean.class);
            time=field(clock,"mLastFrameTimeNanos",long.class);
            params=field(runner,"mLocalTransformParams",transform);
            card=field(runner,"mTargetTaskView",view);
            applier=field(transform,"mSyncTransactionApplier",writer);
            targets=field(transform,"mTargetSet",remote);
            sequence=field(writer,"mLastSequenceNumber",int.class);
        }

        static SpringPass bind(Class<?> clock,Class<?> runner,Class<?> transform,Class<?> writer,
                               Class<?> view,Class<?> remote) {
            if (writer==null || view==null || remote==null) return null;
            try { return new SpringPass(clock,runner,transform,writer,view,remote); }
            catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) { return null; }
        }

        void clear() {
            queue=set=null;
            inFlight=null;
            submitted=false;
        }

        boolean duplicate(Object event,Object clock,Object runner,long ms,float value) {
            try {
                if (inFlight!=null || ms<0 || !(value>=0 && value<1) ||
                        !callbacks.getBoolean(clock) || card.get(runner)!=null) {
                    clear();
                    return false;
                }
                long now=time.getLong(clock);
                Object local=params.get(runner);
                if (now<=0 || local==null || local.getClass()!=params.getType()) {
                    clear();
                    return false;
                }
                Object sync=applier.get(local),live=targets.get(local);
                if (sync==null || sync.getClass()!=applier.getType() || live==null) {
                    clear();
                    return false;
                }
                int current=sequence.getInt(sync);
                if (queue==null || queue.get()!=sync || set.get()!=live) {
                    queue=new java.lang.ref.WeakReference<>(sync);
                    set=new java.lang.ref.WeakReference<>(live);
                } else if (submitted && frame==now && elapsed==ms && progress==value && number==current) {
                    return true;
                }
                submitted=false;
                frame=now;
                elapsed=ms;
                progress=value;
                number=current;
                inFlight=event;
            } catch (IllegalAccessException | RuntimeException | LinkageError unavailable) { clear(); }
            return false;
        }

        boolean finish(Object event,boolean success) {
            if (inFlight!=event || event==null) return false;
            inFlight=null;
            Object sync=queue.get();
            try {
                if (success && sync!=null && sequence.getInt(sync)==number+1) {
                    number++;
                    submitted=true;
                    return true;
                }
            } catch (IllegalAccessException | RuntimeException | LinkageError unavailable) { clear(); }
            return false;
        }
    }

    // Only member descriptors belong to the launcher lifetime. Quickstep
    // can replace the target array, its sole handle or its simulator mid-swipe.
    static final class SwipeAccess {
        private static final Object[] NONE=new Object[0];
        private final java.lang.reflect.Method running,handles,simulator;
        private final java.lang.reflect.Field id,leash;

        SwipeAccess(Class<?> gesture,Class<?> overview,Class<?> handle,Class<?> transform,
                    Class<?> target,Class<?> surface) throws ReflectiveOperationException {
            if (gesture==null || overview==null || handle==null || transform==null ||
                    target==null || surface==null) throw new ClassNotFoundException("Quickstep swipe");
            running=gesture.getDeclaredMethod("getTopRunningTaskId");
            handles=overview.getDeclaredMethod("getRemoteTargetHandles");
            simulator=handle.getDeclaredMethod("getTaskViewSimulator");
            id=target.getDeclaredField("taskId");
            leash=target.getDeclaredField("leash");
            if (running.getReturnType()!=int.class || handles.getReturnType().getComponentType()!=handle ||
                    simulator.getReturnType()!=transform || id.getType()!=int.class || leash.getType()!=surface ||
                    java.lang.reflect.Modifier.isStatic(running.getModifiers() | handles.getModifiers() |
                            simulator.getModifiers() | id.getModifiers() | leash.getModifiers()))
                throw new NoSuchMethodException("Quickstep swipe contract");
            running.setAccessible(true);
            handles.setAccessible(true);
            simulator.setAccessible(true);
            id.setAccessible(true);
            leash.setAccessible(true);
        }

        int top(Object gesture) throws ReflectiveOperationException {
            return (int)running.invoke(gesture,NONE);
        }

        boolean owns(Object overview,Object candidate) throws ReflectiveOperationException {
            Object[] live=(Object[])handles.invoke(overview,NONE);
            return candidate!=null && live!=null && live.length==1 && live[0]!=null &&
                    simulator.invoke(live[0],NONE)==candidate;
        }

        int taskId(Object app) throws IllegalAccessException { return id.getInt(app); }
        Object surface(Object app) throws IllegalAccessException { return leash.get(app); }
    }

    // Clover TaskView.getTaskIds builds a boxed list and an int[] even
    // for one card. Bind only the accessors, never a pooled card or ID.
    static final class CardId {
        private static final Object[] NONE=new Object[0];
        private final java.lang.reflect.Method containers,task;
        private final java.lang.reflect.Field key,id;

        CardId(Class<?> card,Class<?> container) throws ReflectiveOperationException {
            containers=card.getDeclaredMethod("getTaskContainers");
            task=container.getDeclaredMethod("getTask");
            key=task.getReturnType().getDeclaredField("key");
            id=key.getType().getDeclaredField("id");
            if (containers.getReturnType()!=java.util.List.class || id.getType()!=int.class)
                throw new NoSuchFieldException("TaskView identity");
            containers.setAccessible(true);
            task.setAccessible(true);
            key.setAccessible(true);
            id.setAccessible(true);
        }

        boolean owns(Object card) {
            return card!=null && card.getClass()==containers.getDeclaringClass();
        }

        int read(Object card) throws ReflectiveOperationException {
            if (!owns(card)) return -1;
            java.util.List<?> list=(java.util.List<?>)containers.invoke(card,NONE);
            if (list==null || list.size()!=1) return -1;
            Object owner=list.get(0);
            if (!task.getDeclaringClass().isInstance(owner)) return -1;
            Object current=task.invoke(owner,NONE);
            Object token=current==null ? null : key.get(current);
            return token==null ? -1 : id.getInt(token);
        }
    }

    // Concurrent owners must release only their own cover. Never use
    // timeouts: the user may stay in Overview or Sharesheet indefinitely.
    static final class Cover {
        static final int GRID=1,SHARE=2,RAIL=4;
        private int owners;
        boolean update(int reason,boolean enabled) {
            boolean was=active();
            owners=enabled ? owners|reason : owners&~reason;
            return was!=active();
        }
        boolean active() { return owners!=0; }
    }

    // Trebuchet enters the live grid well before its state transition.
    // The handler that paused and the actual grid own independent holds.
    static final class GridHold {
        private java.lang.ref.WeakReference<Object> swipe;
        private boolean overview;

        boolean pause(Object handler) {
            if (handler!=null) swipe=new java.lang.ref.WeakReference<>(handler);
            return visible();
        }
        boolean finish(Object handler) {
            if (swipe!=null && swipe.get()==handler) swipe=null;
            return visible();
        }
        boolean state(boolean active) {
            overview=active;
            return visible();
        }
        void reset() { overview=false; swipe=null; }
        boolean owns(Object handler) { return swipe!=null && swipe.get()==handler; }
        private boolean visible() { return overview || (swipe!=null && swipe.get()!=null); }
    }

    // Only the taskbar's passive refresh, after the model has already
    // invalidated its own list. No task data, no sliding debounce.
    static final class BarRefresh {
        private long selection,armed=-1,due=-1;

        void arm(long id,long now) {
            if (due>=0) return; // Never extend a pending reload for another gesture.
            selection=id;
            armed=now;
        }

        boolean accepts(long id,long now) {
            return armed>=0 && id==selection && now>=armed && now-armed<160 &&
                    (due<0 || now<due);
        }

        long reserve(long id,long now) {
            if (!accepts(id,now) || due>=0) return -1;
            return due=Math.min(armed+160,now+96);
        }

        void reset() { armed=due=-1; }
    }

    // Compare a cached root and a closing target, never task history.
    // A home, split, translucent host or foreign root is a hard stop.
    static int gestureLayer(int user,int owner,int display,int mode,int type,
                            boolean valid,boolean child,boolean transparent) {
        if (user<0 || user!=owner || display!=0 || type!=1 || !valid || child) return -1;
        if (mode==5) return 0;
        return mode==1 && !transparent ? 1 : -1;
    }

    static boolean omitCard(int mode,int display) {
        return mode==5 && (display==0 || display==-1);
    }

    static int phoneCandidate(int id,int user,int mode,int display) {
        return id>0 && user==0 && omitCard(mode,display) ? id : -1;
    }

    // A recent task may still be labelled freeform after it closed. Resolve
    // live roots once, only if a standalone freeform card was actually found.
    static <T> java.util.List<T> phoneCards(java.util.List<T> plan,
            java.util.function.ToIntFunction<? super T> candidate,
            java.util.function.Supplier<java.util.Set<Integer>> live) {
        java.util.Set<Integer> ids=null;
        java.util.ArrayList<T> copy=null;
        for (int i=0;i<plan.size();i++) {
            T group=plan.get(i);
            int id=candidate.applyAsInt(group);
            if (id>0) {
                if (ids==null) {
                    ids=live.get();
                    if (ids==null || ids.isEmpty()) return plan;
                }
                if (ids.contains(id)) {
                    if (copy==null) copy=new java.util.ArrayList<>(plan.subList(0,i));
                    continue;
                }
            }
            if (copy!=null) copy.add(group);
        }
        return copy==null ? plan : copy;
    }

    static boolean shareSheet(String pkg,String cls) {
        if (pkg==null || cls==null) return false;
        return ("android".equals(pkg) || "com.android.intentresolver".equals(pkg) ||
                "com.android.systemui".equals(pkg)) &&
                (cls.endsWith("ChooserActivityLauncher") || cls.endsWith("ChooserActivity") ||
                 cls.endsWith("ResolverActivity") || cls.endsWith("SharesheetActivity"));
    }

    // Only the launcher's horizontal hand-off may change its own options.
    // Missing task metadata, a different user, split and special modes fail closed.
    static boolean fullscreenSwitch(boolean quick,int user,int currentUser,int display,int window,
                                    int requested,boolean locked) {
        return quick && !locked && user>=0 && user==currentUser && display==0 &&
                (window==5 || window==1) && (requested==0 || requested==5);
    }

    // The pager, not our code, chooses the next page. Shorten only a
    // fresh, one-page scroll to a floating task, before its first step.
    static int switchTime(int page,int next,int width,int pixels,float speed,int original,
                          long shift,float scale,float hz,float dx,float density,long elapsed) {
        if (page<0 || next<0 || Math.abs(page-next)!=1 || width<=0 ||
                pixels==0 || Math.abs((long)pixels)>width ||
                !Float.isFinite(speed) || !Float.isFinite(dx) || !Float.isFinite(density) ||
                density<=0 || elapsed<48 || elapsed>900 || original<240 || original>700 ||
                shift<0 || shift>350 || scale!=1 || !(hz>=59 && hz<=61)) return original;
        int travel=Math.round(48f*Math.abs(pixels)/width);
        if (elapsed<=480 && speed>=1.5f)
            return Math.min(original,180+travel+Math.round(24*Math.max(0,Math.min(1,3-speed))));

        // A deliberate long drag can leave very little paging work even
        // without a fling. Require both sustained travel and a moving UP.
        // Ease into the ordinary page budget; never apply fast-fling credit.
        float distance=Math.abs(dx);
        if (distance<width*.45f || distance<320*density || distance>width) return original;
        float steady=Math.min(speed,distance/density/elapsed);
        if (steady<=.65f) return original;
        float t=Math.min(1,(steady-.65f)/.85f);
        int budget=204+travel+Math.round(96*(1-t*t*(3-2*t)));
        return Math.min(original,budget);
    }

    // Retain most of the scroll when the last sample alone was fast.
    // A long, sustained swipe can spend up to three fewer display frames
    // settling. Preserve the original duration for an ineligible page.
    static int sustainedTime(int baseline,int original,float dx,float density,long elapsed,float speed) {
        if (baseline>=original || baseline<180 || baseline>252 || elapsed<48 || elapsed>480 ||
                !Float.isFinite(dx) || !(density>0) || !Float.isFinite(density) ||
                !Float.isFinite(speed) || Math.abs(dx)<240*density) return baseline;
        float sustained=Math.min(speed,Math.abs(dx)/density/elapsed);
        if (!(sustained>1.75f)) return baseline;
        float t=Math.min(1,(sustained-1.75f)/.95f);
        return Math.max(150,baseline-Math.round(50*t*t*(3-2*t)));
    }

    static boolean switchStroke(float dx,float dy,long elapsed,long age) {
        return elapsed>=48 && elapsed<=900 && age>=0 && age<=48 &&
                Float.isFinite(dx) && Math.abs(dx)>=160 && Math.abs(dy)<=Math.abs(dx)*.25f;
    }

    // During a quick relaunch WM can position the window in fullscreen
    // coordinates before its freeform parent relinquishes its transform.
    // Keep the native offset out of that interval, not out of normal use.
    record SwitchHome(int x,int y,int width,int height,int turn,int inset,long since) {
        static SwitchHome centered(int x,int y,int w,int h,int turn,int sw,int sh,float d,int inset,long now) {
            if (turn!=1 || sw!=1920 || sh!=1200 || d!=1.75f || inset!=49 || now<0 ||
                    w!=DockCrop.taskWidth(sw,d) || h!=DockCrop.taskHeight(sh,d) ||
                    x!=(sw-w)/2 || y!=(sh-h)/2) return null;
            return new SwitchHome(x,y,w,h,turn,inset,now);
        }

        boolean original(int left,int top,int w,int h,int rotation) {
            return left==x && top==y && w==width && h==height && rotation==turn;
        }

        boolean staged(int left,int top,int w,int h,int rotation,long now) {
            return left==0 && top==inset && w==width && h==height && rotation==turn &&
                    now>=since && now-since<=900;
        }
    }

    // A quick switch can release before its transition is collected.
    // Associate exactly one empty organizer submission with its request.
    static final class SwitchDraw {
        final SwitchRoot root;
        final long issued;
        private Object transition,organizer;
        private boolean consumed,submitted;

        SwitchDraw(SwitchRoot root,long issued) {
            this.root=root;
            this.issued=issued;
        }

        boolean request(Object id,Object owner,int type,int flags,int rotation,int x,int y,
                        int width,int height,long now) {
            if (transition!=null || consumed || id==null || owner==null || type!=3 || flags!=0 ||
                    rotation!=1 || x!=601 || y!=156 || width!=718 || height!=888 ||
                    root.width!=1920 || root.height!=1200 || issued<0 || now<issued || now-issued>160) return false;
            transition=id;
            organizer=owner;
            return true;
        }

        boolean take(Object id,Object owner,boolean empty,long now) {
            if (consumed || transition==null || transition!=id || organizer!=owner) return false;
            consumed=true;
            submitted=empty && now>=issued && now-issued<=160;
            return submitted;
        }

        boolean direct(int mode,int from,int to,int x,int y,int w,int h,int width,int height,long now) {
            return submitted && mode==6 && from==1 && to==1 && x==601 && y==156 &&
                    w==718 && h==888 && width==root.width && height==root.height &&
                    now>=issued && now-issued<=320;
        }
    }

    record SwitchRoot(int id,int user,Object token,int width,int height) {
        boolean matches(int task,int owner,Object current,int mode,int display,boolean parent) {
            return mode==1 && sameRoot(task,owner,current,display,parent);
        }
        boolean sameRoot(int task,int owner,Object current,int display,boolean parent) {
            return id>=0 && user>=0 && token!=null && width>0 && height>0 &&
                    task==id && owner==user && token.equals(current) &&
                    display==0 && !parent;
        }
        boolean ready(int change,long age,int from,int to,int w,int h) {
            return (change==6 || change==3) && age>=0 && age<=96 && from==to &&
                    w==width && h==height;
        }
    }

    // Clover RecentsTransitionHandler.startAnimation: a closing non-home
    // app target gets 3 * changeCount - changeIndex. Never apply this to
    // the task itself or to any mixed / nested transition.
    static int previewRank(int count,int index,int mode,int type,int window,
                           int user,int current,int display,boolean parent) {
        if (count<2 || count>8 || index<0 || index>=count || mode!=4 || type!=1 ||
                window!=1 || user<0 || user!=current || display!=0 || parent) return -1;
        return 3*count-index;
    }

    static final class PreviewOrder {
        private long latest,requested;
        private boolean open,predicted;
        boolean target(long start,long issued,long now) {
            if (predicted || !open || issued<=latest || issued<start || now<issued ||
                    now-issued>64_000_000L || now-start>1_500_000_000L) return false;
            predicted=true;
            latest=issued;
            return true;
        }
        boolean ready(long start,long now) {
            return open && requested>=start && now>=requested &&
                    now-requested<=96_000_000L && now-start<=1_500_000_000L;
        }
        boolean change(long start,long issued,long now,boolean show) {
            if (issued<=latest || start<=0 || issued<start || now<issued) return false;
            latest=issued;
            if (show && (now-issued>96_000_000L || now-start>1_500_000_000L)) return false;
            if (open==show) return false;
            open=show;
            requested=issued;
            return true;
        }
    }

    static boolean releaseBeforeSwitch(int id,long started,long request,long now) {
        return id>=0 && started>=0 && request>=started && request-started<=2400 &&
                now>=request && now-request<=48;
    }

    // A canceled screenshot request belongs to its own swipe, even if
    // RecentsView has since been reused for another animation.
    static boolean staleSwitch(Object source,Object previous,Object current,
                               Object oldControl,Object liveControl,Object gridControl,
                               boolean finishing,int switched,int running) {
        return source!=null && source==previous && current!=null && current!=source &&
                liveControl!=null && liveControl==gridControl && liveControl!=oldControl &&
                !finishing && switched>=0 && switched==running;
    }

    static boolean retryCandidate(int id,long age,int[] started) {
        return id>=0 && age>=0 && age<=500 && started!=null && started.length==1 && started[0]==id;
    }

    static boolean recentsFront(int mode,Object token,Object container,int user,int current,
                                int display,int type) {
        return mode==3 && token!=null && token.equals(container) && user>=0 && user==current &&
                display==0 && (type==2 || type==3);
    }

    static boolean forwarded(boolean enabled,boolean visible,boolean resumed,
                             boolean animation,boolean finishing) {
        // finishRecentsAnimation can release the controller before focus returns.
        return enabled && visible && resumed && (animation || finishing);
    }

    // A successful freeform launch can leave the launcher itself in
    // OVERVIEW. Never send HOME (that would minimize the new window).
    private static final long MAX_AGE=900;

    enum Grid { KEEP, UNSETTLED, LEAVE }

    static Grid grid(long request,long current,long age,boolean active,boolean stable,
                     boolean split,boolean modal,boolean gesturing) {
        if (request!=current || age<0 || age>MAX_AGE || !active || split || modal || gesturing)
            return Grid.KEEP;
        return stable ? Grid.LEAVE : Grid.UNSETTLED;
    }

    // Only the original transition may complete a receipt. No frame polling,
    // no new launch, and no delayed HOME if another interaction wins.
    static final class GridWait {
        final long deadline;
        private final Object owner;
        private final int change;
        private boolean ended,closed;

        private GridWait(long now,long age,Object manager,int change) {
            deadline=now+Math.min(160,MAX_AGE-age);
            this.owner=manager;
            this.change=change;
        }

        static GridWait arm(long now,long age,Object manager,int change,
                            boolean swipe,boolean toGrid,boolean running) {
            if (age<0 || age>=MAX_AGE || manager==null || !swipe || !toGrid || !running) return null;
            return new GridWait(now,age,manager,change);
        }

        boolean listen(Handler main,AnimatorSet animation,Runnable check) {
            class Listener extends AnimatorListenerAdapter implements Runnable {
                @Override public void run() {
                    cancel();
                    animation.removeListener(this);
                    main.removeCallbacks(this);
                }
                @Override public void onAnimationCancel(Animator a) { run(); }
                @Override public void onAnimationEnd(Animator a) {
                    animation.removeListener(this);
                    main.removeCallbacks(this);
                    // Read stable state only after the host finishes its own listeners.
                    if (a==animation && end(SystemClock.uptimeMillis())) main.post(check);
                }
            }
            Listener listener=new Listener();
            if (!main.postAtTime(listener,deadline)) return false;
            animation.addListener(listener);
            return true;
        }

        void cancel() { closed=true; }

        boolean end(long now) {
            if (closed || ended || now>deadline) return false;
            ended=true;
            return true;
        }

        boolean accept(long now,Object manager,int id,boolean stable,boolean moving) {
            if (!ended || closed) return false;
            closed=true;
            return now<=deadline && owner==manager && change==id && stable && !moving;
        }
    }

    private int bound=-1;
    private long next,binding;
    private float progress;
    private boolean supported,quiet;

    // A confirmed corner drop passes through RECENTS, not its button.
    // Continue tracking progress and eligibility while the button is hidden.
    boolean hideButton(Object host,Object owner,boolean attached,boolean moving) {
        if (quiet || !supported || host==null || host!=owner || !attached || moving || bound<0) return false;
        quiet=true;
        return true;
    }

    boolean hidden() { return quiet; }
    void restoreButton() { quiet=false; }
    boolean fading() { return supported && bound>=0 && progress>.75f; }

    void bind(int id) {
        binding++;
        bound=id;
        supported=quiet=false;
        progress=0;
        next=0;
    }

    void progress(float value) {
        progress=Float.isFinite(value) ? Math.max(0,Math.min(value,1)) : 0;
    }

    void support(boolean available) { supported=available; }

    // The hidden attachment has no action to render. A pending hold needs
    // geometry, not a shortcut. Resolve only when an entry actually needs it.
    boolean holdCandidate() {
        return bound>=0 && !quiet && (progress-.75f)*4>=.98f;
    }

    boolean resolveFor(int id,java.util.function.BooleanSupplier lookup) {
        if (id<0 || id!=bound) return false;
        long ticket=binding;
        boolean available=lookup.getAsBoolean();
        if (ticket!=binding) return false; // even a rebind of the same task
        supported=available;
        return available;
    }

    float alpha() {
        return !quiet && fading() ? (progress-.75f)*4 : 0;
    }

    boolean ready() { return supported && holdCandidate(); }

    String diagnostic() { return (supported?"supported":"unavailable")+":"+progress; }

    boolean matches(int id) { return ready() && id==bound; }

    boolean boundTo(int id) { return supported && id>=0 && id==bound; }

    // Only for a dwell-confirmed, settled Quickstep drop. The button's
    // animation progress is not the system gesture's completion state.
    boolean acceptSwipe(int current,int corner,boolean busy,long now) {
        if (!boundTo(current) || (corner!=0 && corner!=1) || busy || now<next) return false;
        next=now+600;
        return true;
    }

    boolean accept(int current, boolean single, boolean busy, long now) {
        if (!matches(current) || !single || busy || now<next) return false;
        next=now+600;
        return true;
    }
}
