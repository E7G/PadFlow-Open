package dev.e7g.padflow;

import android.view.SurfaceControl;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import static de.robv.android.xposed.XposedHelpers.findMethodExact;

/** Optional host API. Resolve once, use the existing transaction, and
 * avoid reflection argument arrays/boxing during a resize. */
final class TaskCurve {
    private static MethodHandle corner=resolve();

    static boolean available() { return corner!=null; }

    private static MethodHandle resolve() {
        try {
            return MethodHandles.lookup().unreflect(findMethodExact(SurfaceControl.Transaction.class,
                    "setCornerRadius",SurfaceControl.class,float.class));
        } catch (Throwable unsupported) {
            ShellEntry.report(unsupported);
            return null;
        }
    }

    static void apply(SurfaceControl.Transaction tx,SurfaceControl leash,float radius) {
        if (corner==null) return;
        try {
            SurfaceControl.Transaction result=(SurfaceControl.Transaction)corner.invokeExact(tx,leash,radius);
        } catch (Throwable unavailable) {
            corner=null;
            ShellEntry.report(unavailable);
        }
    }
}
