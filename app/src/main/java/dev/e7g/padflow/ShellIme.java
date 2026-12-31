package dev.e7g.padflow;

import android.content.res.Configuration;
import android.os.Handler;
import android.os.Looper;
import android.view.SurfaceControl;
import de.robv.android.xposed.XC_MethodHook;
import static de.robv.android.xposed.XposedHelpers.*;

/** A passive Shell position processor. Never changes flags, focus or IME state. */
final class ShellIme {
    private static final String CLASS="com.android.wm.shell.common.DisplayImeController";
    private final ImeTrack track;
    private Handler handler;
    private Object controller;
    private int rotation;
    private volatile Looper taskThread;
    private volatile Thread owner;
    private final ImeJoin<SurfaceControl.Transaction> join=new ImeJoin<>();
    private int stages;
    private void mark(int bit) {
        if ((stages&bit)!=0) return;
        stages|=bit;
        android.util.Log.d("PadFlowIme","stage="+bit);
    }
    private final Runnable displayChanged;
    ShellIme(EdgeSlots slots,Runnable changed) {
        track=new ImeTrack(slots);
        displayChanged=changed;
    }
    void bindThread() { taskThread=Looper.myLooper(); }

    void install(ClassLoader loader) {
        Class<?> host=findClass(CLASS,loader);
        Class<?> processor=findClass(CLASS+"$ImePositionProcessor",loader);
        findAndHookMethod(host,"onDisplayRemoved",int.class,new XC_MethodHook(){
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (owns(p.thisObject,(int)p.args[0])) track.reset();
            }
        });
        findAndHookMethod(host,"onDisplayConfigurationChanged",int.class,Configuration.class,
            new XC_MethodHook(){
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    if (!owns(p.thisObject,(int)p.args[0])) return;
                    // Reset before Shell possibly restarts the IME in the new orientation.
                    try {
                        int next=rotationOf(controller);
                        if (next!=rotation) {
                            rotation=next;
                            // DisplayController invokes listeners under its display lock.
                            // Read the latest layout only once that stack has unwound.
                            handler.removeCallbacks(displayChanged);
                            handler.post(displayChanged);
                            track.reset();
                        }
                    } catch (Throwable e) { ShellEntry.report(e); }
                }
            });
        findAndHookMethod(host,"onDisplayAdded",int.class,new XC_MethodHook(){
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (p.hasThrowable() || (int)p.args[0]!=0 || Looper.myLooper()==null) return;
                try {
                    if (controller!=null) {
                        if (owns(p.thisObject,0)) rotation=rotationOf(controller);
                        return;
                    }
                    rotation=rotationOf(p.thisObject);
                    handler=new Handler(Looper.myLooper());
                    Object proxy=new ImeProcessor(track,()->owns(controller,0),
                            handler::post,ShellEntry::report).create(processor);
                    callMethod(p.thisObject,"addPositionProcessor",proxy);
                    controller=p.thisObject;
                    owner=Thread.currentThread();
                } catch (Throwable e) { ShellEntry.report(e); }
            }
        });
        // Optional. Incompatible builds keep independent geometry submission.
        if (!ShellEntry.phone()) try { installJoin(loader,host); }
        catch (Throwable unavailable) { ShellEntry.report(unavailable); }
    }

    // Shell alone applies and releases its transaction.
    void submit(SurfaceControl.Transaction local) {
        SurfaceControl.Transaction host=join.take();
        if (host==null) { local.apply(); mark(16); }
        else if (host!=local) { host.merge(local); mark(32); }
    }

    private void installJoin(ClassLoader loader,Class<?> host) {
        Class<?> display=findClass(CLASS+"$PerDisplay",loader);
        Class<?> update=findClass(CLASS+"$PerDisplay$$ExternalSyntheticLambda1",loader);
        Class<?> pool=findClass("com.android.wm.shell.shared.TransactionPool",loader);
        if (findField(update,"f$0").getType()!=display || findField(display,"this$0").getType()!=host ||
                findField(host,"mTransactionPool").getType()!=pool) return;
        findField(display,"mAnimation");
        findField(display,"mDisplayId");
        findField(host,"mPositionProcessors");
        // ART may inline the small acquire() into the generated listener.
        // Where supported, limit deoptimization to this one call site.
        try {
            var method=update.getDeclaredMethod("onAnimationUpdate",android.animation.ValueAnimator.class);
            var bridge=de.robv.android.xposed.XposedBridge.class;
            bridge.getMethod("deoptimizeMethod",java.lang.reflect.Member.class).invoke(null,method);
            mark(1);
        } catch (ReflectiveOperationException | RuntimeException unavailable) { /* optional */ }
        findAndHookMethod(pool,"release",SurfaceControl.Transaction.class,new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (Thread.currentThread()==owner) join.release(p.thisObject,(SurfaceControl.Transaction)p.args[0]);
            }
        });
        findAndHookMethod(pool,"acquire",new XC_MethodHook(){
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (Thread.currentThread()==owner) {
                    join.acquire(p.thisObject,p.getResult() instanceof SurfaceControl.Transaction tx ? tx : null);
                    mark(2);
                }
            }
        });
        findAndHookMethod(update,"onAnimationUpdate",android.animation.ValueAnimator.class,new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (Thread.currentThread()!=owner) return;
                mark(4);
                Object expected=null,lock=null;
                try {
                    Object d=getObjectField(p.thisObject,"f$0");
                    Object controller=getObjectField(d,"this$0");
                    if (owns(controller,getIntField(d,"mDisplayId")) && getObjectField(d,"mAnimation")==p.args[0]) {
                        expected=getObjectField(controller,"mTransactionPool");
                        lock=getObjectField(controller,"mPositionProcessors");
                        mark(8);
                    }
                } finally { join.enter(expected,lock); }
            }
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (Thread.currentThread()==owner) join.exit();
            }
        });
        mark(64);
    }

    private static int rotationOf(Object host) {
        Object displays=getObjectField(host,"mDisplayController");
        return getIntField(callMethod(displays,"getDisplayLayout",0),"mRotation");
    }

    private boolean owns(Object host,int display) {
        if (controller==null || host!=controller || display!=0) return false;
        Looper l=Looper.myLooper();
        return l==handler.getLooper() && (taskThread==null || l==taskThread);
    }
}
