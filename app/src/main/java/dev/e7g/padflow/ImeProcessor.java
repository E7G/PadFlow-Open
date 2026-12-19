package dev.e7g.padflow;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Adapter for the exact clover Shell callback contract. Decline installation
 * on incompatible return types rather than guessing inside SystemUI. */
final class ImeProcessor implements InvocationHandler {
    private final ImeTrack track;
    private final BooleanSupplier onOwnerThread;
    private final Consumer<Runnable> post;
    private final Consumer<Throwable> report;

    ImeProcessor(ImeTrack track,BooleanSupplier owner,Consumer<Runnable> post,
                 Consumer<Throwable> report) {
        this.track=track; onOwnerThread=owner; this.post=post; this.report=report;
    }

    Object create(Class<?> type) throws NoSuchMethodException {
        for (Method method:type.getMethods()) {
            if (method.getDeclaringClass()==Object.class) continue;
            if (method.getReturnType()!=void.class && !(method.getReturnType()==int.class &&
                    method.getName().equals("onImeStartPositioning")))
                throw new NoSuchMethodException(method.getName());
        }
        if (type.getMethod("onImeStartPositioning",int.class,int.class,int.class,
                boolean.class,boolean.class).getReturnType()!=int.class)
            throw new NoSuchMethodException("onImeStartPositioning");
        type.getMethod("onImePositionChanged",int.class,int.class);
        type.getMethod("onImeEndPositioning",int.class,boolean.class);
        type.getMethod("onImeVisibilityChanged",int.class,boolean.class);
        type.getMethod("onImeControlTargetChanged",int.class,boolean.class);
        return Proxy.newProxyInstance(type.getClassLoader(),new Class<?>[]{type},this);
    }

    @Override public Object invoke(Object proxy,Method method,Object[] args) {
        String name=method.getName();
        switch (name) {
            case "equals": return proxy==args[0];
            case "hashCode": return System.identityHashCode(proxy);
            case "toString": return "PadFlow.Ime";
        }
        try {
            if (args!=null && args.length>=2 && args[0] instanceof Integer id &&
                    id==0 && onOwnerThread.getAsBoolean()) {
                switch (name) {
                    case "onImeStartPositioning":
                        track.start((int)args[1],(int)args[2],(boolean)args[3],(boolean)args[4]);
                        break;
                    case "onImePositionChanged": track.position((int)args[1]); break;
                    case "onImeEndPositioning":
                        if (track.end((boolean)args[1])) post.accept(track);
                        break;
                    case "onImeVisibilityChanged":
                        if (!(boolean)args[1]) { track.hidden(); post.accept(track); }
                        break;
                    case "onImeControlTargetChanged":
                        if (!(boolean)args[1]) track.reset();
                        break;
                }
            }
        } catch (Throwable e) { report.accept(e); }
        return method.getReturnType()==int.class ? Integer.valueOf(0) : null;
    }
}
