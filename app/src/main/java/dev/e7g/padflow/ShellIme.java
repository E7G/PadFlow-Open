package dev.e7g.padflow;

import android.content.res.Configuration;
import android.os.Handler;
import android.os.Looper;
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
                } catch (Throwable e) { ShellEntry.report(e); }
            }
        });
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
