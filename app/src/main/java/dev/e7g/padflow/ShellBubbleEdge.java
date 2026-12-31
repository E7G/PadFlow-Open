package dev.e7g.padflow;

import android.graphics.Region;
import android.os.Handler;
import android.os.Looper;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import static de.robv.android.xposed.XposedHelpers.*;

/** Extend only the existing back exclusion on the primary display.
 * No event hooks, input monitors, gesture setting or repository changes. */
final class ShellBubbleEdge {
    private static final String DISPLAY=HostProfile.phone() ? "mDisplayId" : "mMainDisplayId";
    private static final String BACK="com.android.systemui.navigationbar.gestural.EdgeBackGestureHandler";
    private final ArrayList<BubbleHit> pins=new ArrayList<>();
    private Handler main;
    private WeakReference<Region> target=new WeakReference<>(null);
    private final Region stock=new Region(),combined=new Region();
    private Region slices;
    private boolean applied;
    private volatile boolean installed;
    private final Runnable transfer=this::transfer;
    private final Object lock=new Object();
    private Region pending;
    private boolean posted;

    void install(ClassLoader loader) {
        main=new Handler(Looper.getMainLooper());
        Class<?> host=findClass(BACK,loader);
        Class<?> listener=findClass(BACK+"$1$$ExternalSyntheticLambda0",loader);
        findField(host,DISPLAY);
        findField(host,"mExcludeRegion");
        findField(findClass(BACK+"$1",loader),"this$0");
        findField(listener,"f$0");
        findAndHookMethod(listener,"run",new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (p.hasThrowable() || !installed) return;
                try {
                    Object owner=getObjectField(getObjectField(p.thisObject,"f$0"),"this$0");
                    if (host.isInstance(owner)) observe(owner,true);
                } catch (Throwable e) { ShellEntry.report(e); }
            }
        });
        installed=!XposedBridge.hookAllConstructors(host,new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (p.hasThrowable()) return;
                try { observe(p.thisObject,false); }
                catch (Throwable e) { ShellEntry.report(e); }
            }
        }).isEmpty();
    }

    private void observe(Object owner,boolean refreshed) {
        if (getIntField(owner,DISPLAY)!=0) return;
        Region dest=(Region)getObjectField(owner,"mExcludeRegion");
        if (dest==null) return;
        if (Looper.myLooper()==main.getLooper()) bind(dest,refreshed);
        else main.post(()->bind(dest,refreshed));
    }

    private void bind(Region dest,boolean refreshed) {
        Region previous=target.get();
        if (previous!=dest) {
            if (previous!=null && applied && previous.equals(combined)) previous.set(stock);
            applied=false;
            target=new WeakReference<>(dest);
        } else if (refreshed) applied=false;
        apply(dest);
    }

    // Called on the Shell thread only, when membership or geometry changed.
    void changed(BubbleHit hit) {
        if (!installed) return;
        if (hit.empty()) pins.remove(hit);
        else if (!pins.contains(hit)) pins.add(hit);
        Region next=new Region();
        for (int i=0;i<pins.size();i++) {
            BubbleHit pin=pins.get(i);
            next.op(pin.l,pin.t,pin.r,pin.b,Region.Op.UNION);
        }
        synchronized (lock) {
            pending=next;
            if (!posted) posted=main.post(transfer);
        }
    }

    private void transfer() {
        synchronized (lock) { posted=false; slices=pending; pending=null; }
        Region dest=target.get();
        if (dest!=null) apply(dest);
    }

    // Never subtract a guessed rectangle from the platform's own region.
    private void apply(Region dest) {
        if (!applied || !dest.equals(combined)) stock.set(dest);
        if (slices==null || slices.isEmpty()) {
            if (applied && dest.equals(combined)) dest.set(stock);
            applied=false;
            return;
        }
        combined.set(stock);
        combined.op(slices,Region.Op.UNION);
        dest.set(combined);
        applied=true;
    }
}
