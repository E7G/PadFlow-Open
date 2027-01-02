package dev.e7g.padflow;

import android.app.Activity;
import android.app.ActivityOptions;
import android.app.KeyguardManager;
import android.graphics.PointF;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.ViewGroup;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import static de.robv.android.xposed.XposedHelpers.*;

/** Android 15 Launcher3 only. Observe the launcher's own app-to-home gesture.
 * No second input consumer, per-move task scan or replacement recents animation. */
final class PhoneSwipe {
    private static final String QS="com.android.quickstep.";
    private Class<?> launcher,wrapper;
    private OverviewGate.InputAccess input;
    private OverviewGate.SpringPass springPass;
    private Object home;
    private ViewGroup root;
    private final Hint hint=new Hint();
    private Hint badge;
    private long down=-1,serial;
    private int pointer=-1,inputRotation;
    private float x,y;
    private Request pending;
    private Request straight;
    private final HostProfile.TurnPath path=new HostProfile.TurnPath();
    private final HostProfile.TurnHold hold=new HostProfile.TurnHold();
    private java.lang.ref.WeakReference<Object> landingFactory;
    private java.lang.ref.WeakReference<Object> landingRunner;
    private final RectF adjusted=new RectF();
    private long landingAt;
    private long offeredSerial=-1;
    private HostProfile.PhoneLanding landing;
    private boolean turnMapped;
    private final RectF entry=new RectF();
    private final float[] entryMatrix=new float[9];
    private final android.graphics.Matrix previewMatrix=new android.graphics.Matrix();
    private final RectF shown=new RectF();
    private boolean builtPreview,latePortrait;
    private long shownAt,entryAt;
    private int entryAge;
    private final HostProfile.PreviewLead lead=new HostProfile.PreviewLead();
    private java.lang.reflect.Field previewWriter,previewRoot;
    private OverviewGate.Query previewView;
    private java.lang.ref.WeakReference<Object> awaitingController;
    private long awaitingUntil;
    private java.lang.ref.WeakReference<Object> previewTarget;
    private HostProfile.PhoneLanding previewGoal;
    private int previewWidth,previewHeight;
    private java.lang.ref.WeakReference<Object> selectedTarget,returnGesture;
    private long returnUntil;

    private record Request(Object handler,Activity owner,int task,int rotation,long serial,long at,
                           int springMs,boolean early,long gestureMs,int side) {}

    void install(ClassLoader loader) {
        launcher=findClass(QS+"LauncherSwipeHandlerV2",loader);
        wrapper=findClass("com.android.systemui.shared.system.ActivityManagerWrapper",loader);
        home=getStaticObjectField(findClass(QS+"GestureState$GestureEndTarget",loader),"HOME");
        findMethodExact(wrapper,"startActivityFromRecents",int.class,ActivityOptions.class);
        Class<?> consumer=findClass(QS+"inputconsumers.OtherActivityInputConsumer",loader);
        input=OverviewGate.InputAccess.bind(consumer,launcher,findClass(QS+"AbsSwipeUpHandler",loader),
                android.content.Context.class);
        findAndHookMethod(launcher,"finishRecentsControllerToHome",Runnable.class,new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                Request r=pending;
                if (r==null || r.handler!=p.thisObject || !(p.args[0] instanceof Runnable done)) return;
                pending=null;
                if (!valid(r,1200)) return;
                if (r.early) {
                    try {
                        // We observed a real UP before the animation was
                        // bound. Only accept the exact closing fullscreen.
                        if (!verified(r)) return;
                        android.util.Log.d("PadFlowSwipe","early Home verified");
                    } catch (Throwable unavailable) { ShellEntry.report(unavailable); return; }
                }
                boolean checkFinish=offeredSerial==r.serial;
                p.args[0]=(Runnable)()->{
                    done.run();
                    long until=SystemClock.uptimeMillis()+((r.rotation&1)==0 ? 180 : 340);
                    r.owner.getWindow().getDecorView().post(()->{
                        if (checkFinish && alreadyWindowed(r.task)) return;
                        open(r,until,0);
                    });
                };
            }
        });
        findAndHookMethod(QS+"AbsSwipeUpHandler",loader,"calculateEndTarget",PointF.class,
                float.class,boolean.class,boolean.class,new XC_MethodHook(){
            @Override protected void afterHookedMethod(MethodHookParam p) {
                // Never publish this observation as a freeform request. Only
                // correct the early end target on the same handler.
                Request vertical=straight;
                if (vertical!=null && vertical.handler==p.thisObject) {
                    straight=null;
                    try {
                        if (!p.hasThrowable() && !Boolean.TRUE.equals(p.args[3]) &&
                                p.getResult() instanceof Enum<?> target && valid(vertical,180) &&
                                HostProfile.straightHome(vertical.early,target.name(),
                                        vertical.owner.getDisplay().getRotation()) &&
                                !getBooleanField(vertical.handler,"mIsSwipeForSplit") &&
                                !(boolean)callMethod(getObjectField(vertical.handler,"mDeviceState"),
                                        "isOverviewDisabled") &&
                                task(vertical.handler,false,true)==vertical.task &&
                                (getObjectField(vertical.handler,"mRecentsAnimationController")==null ||
                                        verified(vertical))) {
                            p.setResult(home);
                            android.util.Log.d("PadFlowSwipe","straight turn to Home from "+target.name());
                        }
                    } catch (Throwable unavailable) { ShellEntry.report(unavailable); }
                    return;
                }
                Request r=pending;
                if (r==null || r.handler!=p.thisObject) return;
                pending=null;
                if (p.hasThrowable() || Boolean.TRUE.equals(p.args[3]) || !valid(r,340) ||
                        !(p.getResult() instanceof Enum<?> target)) return;
                try {
                    int rotation=r.owner.getDisplay().getRotation();
                    boolean fast=HostProfile.fastTurn(r.early,target.name(),r.gestureMs,r.rotation,rotation);
                    if (!fast && r.side!=0 && p.args[0] instanceof PointF speed &&
                            HostProfile.reversedTurn(r.early,target.name(),r.gestureMs,
                                    r.rotation,rotation,r.side,speed.x,speed.y) &&
                            !(boolean)callMethod(getObjectField(r.handler,"mDeviceState"),"isOverviewDisabled"))
                        fast=true;
                    if (!fast && !HostProfile.phoneTarget(r.early,target.name())) return;
                    if (task(r.handler,false,r.early)!=r.task) return;
                    if (fast) {
                        if (getBooleanField(r.handler,"mIsSwipeForSplit") ||
                                (getObjectField(r.handler,"mRecentsAnimationController")!=null && !verified(r))) return;
                        // Only select the animation here. Both the merged and fallback
                        // openings still require the matching live closing task.
                        android.util.Log.d("PadFlowSwipe","fast diagonal before "+target.name());
                    }
                    pending=r;
                    if (!r.early || fast) p.setResult(home);
                } catch (Throwable unavailable) { ShellEntry.report(unavailable); }
            }
        });
        findAndHookMethod(consumer,"onConsumerAboutToBeSwitched",new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p) { reset(); }
        });
        findAndHookMethod(consumer,"onMotionEvent",MotionEvent.class,new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                try { track(p.thisObject,(MotionEvent)p.args[0]); }
                catch (Throwable unavailable) { reset(); ShellEntry.report(unavailable); }
            }
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (down<0 || inputRotation!=2 || p.hasThrowable()) return;
                try { checkHold(p.thisObject,(MotionEvent)p.args[0]); }
                catch (Throwable unavailable) { ShellEntry.report(unavailable); }
            }
        });
        XposedBridge.log("PadFlow: phone swipe ready");
        try { installSpringFinish(loader); }
        catch (Throwable unsupported) { ShellEntry.report(unsupported); }
        try { installLanding(loader); }
        catch (Throwable unsupported) { ShellEntry.report(unsupported); }
        try { installPreview(loader); }
        catch (Throwable unsupported) { ShellEntry.report(unsupported); }
    }

    // Only the closing app on a diagonal path. Keep the unmodified
    // simulator for hit testing, cancellations, and unrelated recents cards.
    private void installPreview(ClassLoader loader) {
        Class<?> sim=findClass(QS+"util.TaskViewSimulator",loader);
        Class<?> props=findClass(QS+"util.SurfaceTransaction$SurfaceProperties",loader);
        var matrix=findField(sim,"mMatrix");
        var crop=findField(sim,"mTmpCropRect");
        var write=findMethodExact(props,"setMatrix",android.graphics.Matrix.class);
        Class<?> writer=findClassIfExists(QS+"util.SurfaceTransactionApplier",loader);
        if (writer!=null) {
            previewWriter=findFieldIfExists(findClass(QS+"util.TransformParams",loader),"mSyncTransactionApplier");
            previewRoot=findFieldIfExists(writer,"mTargetViewRootImpl");
            if (previewWriter!=null && previewRoot!=null && previewWriter.getType()==writer)
                previewView=OverviewGate.Query.bind(previewRoot.getType(),"getView",android.view.View.class);
        }
        findAndHookMethod(sim,"onBuildTargetParams",props,"android.view.RemoteAnimationTarget",
                QS+"util.TransformParams",new XC_MethodHook(){
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (p.hasThrowable() || landingRunner!=null) return;
                // clearPreview() can retire a hint before UP. Keep separate
                // evidence of a real target build until the gesture resets.
                if (inputRotation==0 && (down>=0 || pending!=null)) builtPreview=true;
                if (awaitingController!=null && down>=0 && previewTarget==null) {
                    try { bindFirstPreview(); }
                    catch (Throwable unavailable) { clearPreview(); ShellEntry.report(unavailable); }
                }
                if (previewTarget==null || previewTarget.get()!=p.args[1]) {
                    // Never pull an already moving task back towards fullscreen.
                    if (down>=0 && inputRotation==0) lead.skip();
                    return;
                }
                shown.setEmpty();
                try {
                    if (down<0 && pending==null) {
                        Object gesture=returnGesture==null ? null : returnGesture.get();
                        if (gesture==null || SystemClock.uptimeMillis()>returnUntil ||
                                !(callMethod(gesture,"getEndTarget") instanceof Enum<?> end) ||
                                !"LAST_TASK".equals(end.name())) return;
                    }
                    int w=previewWidth,h=previewHeight;
                    var bounds=(Rect)crop.get(p.thisObject);
                    if (bounds==null || bounds.left!=0 || bounds.top!=0 ||
                            bounds.right!=w || bounds.bottom!=h) return;
                    var original=(android.graphics.Matrix)matrix.get(p.thisObject);
                    original.getValues(entryMatrix);
                    if (!original.isAffine() || entryMatrix[1]!=0 || entryMatrix[3]!=0) return;
                    float sx=entryMatrix[0],sy=entryMatrix[4],x=entryMatrix[2],y=entryMatrix[5];
                    if (badge==null && pending==null) {
                        float shift=previewGoal.edgeShift(w,h,sx,sy,x,y);
                        float f=1;
                        if (down>=0 && previewGoal.previewScale(w,h,sx,sy,x,y)>0)
                            f=leadFraction(p.args[2],android.view.animation.AnimationUtils.currentAnimationTimeMillis(),
                                    w,h,x+shift,y,sx,SystemClock.uptimeMillis()<=awaitingUntil);
                        if (f<1) {
                            previewMatrix.setScale(1-(1-sx)*f,1-(1-sy)*f);
                            previewMatrix.postTranslate((x+shift)*f,y*f);
                            write.invoke(p.args[0],previewMatrix);
                            return;
                        }
                        if (shift!=0) {
                            previewMatrix.set(original);
                            previewMatrix.postTranslate(shift,0);
                            write.invoke(p.args[0],previewMatrix);
                        }
                        return; // Never seed the spring from an unselected frame.
                    }
                    float scale=previewGoal.previewScale(w,h,sx,sy,x,y);
                    if (scale==0) return;
                    float l=HostProfile.PhoneLanding.previewOffset(x,sx,scale,w);
                    float t=HostProfile.PhoneLanding.previewTop(y,sy,scale,h);
                    long frame=android.view.animation.AnimationUtils.currentAnimationTimeMillis();
                    float f=leadFraction(p.args[2],frame,w,h,l,t,scale,true);
                    if (f<1) {
                        l*=f;
                        t*=f;
                        scale=1-(1-scale)*f;
                    }
                    if (scale!=sx || scale!=sy || x!=l || y!=t) {
                        previewMatrix.setScale(scale,scale);
                        previewMatrix.postTranslate(l,t);
                        write.invoke(p.args[0],previewMatrix);
                    }
                    shown.set(l,t,l+w*scale,t+h*scale);
                    shownAt=frame;
                } catch (Throwable unavailable) {
                    clearPreview();
                    ShellEntry.report(unavailable);
                }
            }
        });
    }

    private float leadFraction(Object params,long now,int w,int h,float x,float y,float scale,boolean armed) {
        if (!lead.active()) return 1;
        long draw=0;
        if (previewView!=null) {
            try {
                Object writer=previewWriter.get(params);
                if (writer!=null && writer.getClass()==previewWriter.getType()) {
                    Object host=previewRoot.get(writer);
                    if (previewView.supports(host) && previewView.read(host) instanceof android.view.View v &&
                            v.isAttachedToWindow() && v.getWidth()==w && v.getHeight()==h)
                        draw=v.getDrawingTime();
                }
            } catch (IllegalAccessException | RuntimeException | LinkageError unsupported) {
                previewView=null; // Never drop a preview because the optional clock failed.
            }
        }
        float f=lead.fraction(now,w,h,x,y,scale,armed,draw);
        if (android.os.Trace.isEnabled() && armed && f<1)
            android.os.Trace.setCounter("PadFlow.previewClock",draw<=0 ? 0 : lead.limited(now) ? 2 : 1);
        return f;
    }

    // The controller can arrive between MOVEs. Its first apply must not
    // jump ahead of the first guarded MOVE. Never create a release here.
    private void bindFirstPreview() {
        Object handler=awaitingController.get();
        awaitingController=null;
        if (handler==null || SystemClock.uptimeMillis()>awaitingUntil ||
                !(getObjectField(handler,"mContainer") instanceof Activity owner) ||
                owner.isDestroyed() || owner.getDisplay()==null || owner.getDisplay().getDisplayId()!=0 ||
                owner.getDisplay().getRotation()!=android.view.Surface.ROTATION_0) return;
        int id=task(handler,false,false);
        if (id<0) return;
        var decor=owner.getWindow().getDecorView();
        armPreview(handler,id,decor.getWidth(),decor.getHeight(),decor.getResources().getDisplayMetrics().density);
    }

    private void armPreview(Object handler,int id,int w,int h,float d) {
        if (inputRotation!=0 || w<=0 || h<=w || getBooleanField(handler,"mIsSwipeForSplit")) return;
        // Match and validate the same live target. Don't resolve findTask
        // twice while handling one MOVE, or carry its result into the next.
        Object targets=getObjectField(handler,"mRecentsAnimationTargets");
        if (targets==null || !(getObjectField(targets,"apps") instanceof Object[] apps) ||
                apps.length!=1 || apps[0]==null) return;
        Object target=apps[0];
        if (target!=callMethod(targets,"findTask",id) || !matchesFullscreen(target,id)) return;
        previewGoal=HostProfile.PhoneLanding.centered(w,h,d);
        if (previewGoal==null) return;
        previewWidth=w;
        previewHeight=h;
        previewTarget=new java.lang.ref.WeakReference<>(target);
        if (badge!=null) selectedTarget=previewTarget;
    }

    // A cancelled diagonal can reach full size before RecentsView's scroll
    // offset has settled. Keep only the horizontal guard, never a launch.
    private void watchReturn(Object handler,Activity owner,android.view.View decor,Object target,float d) {
        if (owner.getDisplay()==null || owner.getDisplay().getDisplayId()!=0 ||
                owner.getDisplay().getRotation()!=android.view.Surface.ROTATION_0) return;
        int id=task(handler,false,false);
        if (id<0) return;
        clearPreview();
        armPreview(handler,id,decor.getWidth(),decor.getHeight(),d);
        if (previewTarget==null || previewTarget.get()!=target) {
            clearPreview();
            return;
        }
        returnGesture=new java.lang.ref.WeakReference<>(getObjectField(handler,"mGestureState"));
        returnUntil=SystemClock.uptimeMillis()+340;
    }

    private void clearPreview() {
        awaitingController=null;
        awaitingUntil=0;
        returnGesture=null;
        previewTarget=null;
        previewGoal=null;
        shown.setEmpty();
        shownAt=0;
    }

    // Keep Quickstep in charge of the actual leash, crop and spring.
    // Use its generic factory, not a workspace icon that can disappear or
    // jump across the screen when the same task returns as a window.
    private void installLanding(ClassLoader loader) {
        Class<?> factory=findClass(QS+"SwipeUpAnimationLogic$HomeAnimationFactory",loader);
        Class<?> generic=findClass(QS+"LauncherSwipeHandlerV2$2",loader);
        Class<?> taskView=findClass(QS+"views.TaskView",loader);
        Class<?> runner=findClass(QS+"SwipeUpAnimationLogic$SpringAnimationRunner",loader);
        Class<?> params=findClass(QS+"util.TransformParams",loader);
        springPass=OverviewGate.SpringPass.bind(android.view.Choreographer.class,runner,params,
                findClassIfExists(QS+"util.SurfaceTransactionApplier",loader),taskView,
                findClassIfExists(QS+"RemoteAnimationTargets",loader));
        var owner=findField(runner,"mAnimationFactory");
        findAndHookMethod(runner,"onUpdate",RectF.class,float.class,new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p) throws IllegalAccessException {
                Request r=pending;
                if (r==null || landingFactory==null || !(p.args[0] instanceof RectF rect) ||
                        rect.isEmpty()) return;
                if (landingRunner==null) {
                    Object f=landingFactory.get();
                    if (f==null || owner.get(p.thisObject)!=f) return;
                    landingRunner=new java.lang.ref.WeakReference<>(p.thisObject);
                    if (r.rotation!=0 || !entry.isEmpty()) {
                        try {
                            android.view.View decor=r.owner.getWindow().getDecorView();
                            int rotation=HostProfile.landingRotation(r.rotation,r.owner.getDisplay().getRotation());
                            var expected=landing.projected(decor.getHeight(),decor.getWidth(),rotation);
                            var map=(android.graphics.Matrix)getObjectField(p.thisObject,"mHomeToWindowPositionMap");
                            adjusted.set(landing.left(),landing.top(),landing.right(),landing.bottom());
                            // A symmetric rectangle alone cannot distinguish a half turn.
                            turnMapped=expected!=null && ((r.rotation&1)!=0 || map.isIdentity()) && map.mapRect(adjusted) &&
                                    Math.round(adjusted.left)==expected.left() && Math.round(adjusted.top)==expected.top() &&
                                    Math.round(adjusted.right)==expected.right() && Math.round(adjusted.bottom)==expected.bottom();
                        } catch (Throwable unavailable) { ShellEntry.report(unavailable); }
                    }
                    landingAt=landingTime();
                    if (turnMapped && r.rotation==0 && !entry.isEmpty())
                        entryAge=latePortrait ? HostProfile.PhoneLanding.releaseAge(landingAt,r.at) :
                                HostProfile.PhoneLanding.previewAge(landingAt,entryAt);
                }
                if (p.thisObject!=landingRunner.get()) return;
                long elapsed=landingTime()-landingAt;
                if (!entry.isEmpty() && turnMapped) {
                    float f=HostProfile.PhoneLanding.shrink(elapsed+entryAge,r.springMs+entryAge);
                    adjusted.set(entry.left+(landing.left()-entry.left)*f,
                            entry.top+(landing.top()-entry.top)*f,
                            entry.right+(landing.right()-entry.right)*f,
                            entry.bottom+(landing.bottom()-entry.bottom)*f);
                    p.args[0]=adjusted;
                    // Only the selected, centered generic Home runner. Its
                    // rectangle is a pure function of this entry and elapsed
                    // time. Never merge different launcher progress values.
                    if (springPass!=null && r.rotation==0 && f<1 && landing.peer()<0 && landing.second()<0 &&
                            android.os.Looper.myLooper()==android.os.Looper.getMainLooper()) {
                        boolean skip=springPass.duplicate(p,android.view.Choreographer.getInstance(),
                                p.thisObject,elapsed,(float)p.args[1]);
                        if (skip) p.setResult(null);
                        if (android.os.Trace.isEnabled()) android.os.Trace.setCounter("PadFlow.springPass",skip ? 2 : 1);
                    }
                    return;
                }
                float w=HostProfile.PhoneLanding.blend(elapsed,r.springMs);
                if (w==0) return;
                // RectFSpringAnim shares its rect with other listeners. Only
                // replace the argument to this runner; keep progress intact.
                adjusted.set(rect.left+(landing.left()-rect.left)*w,
                        rect.top+(landing.top()-rect.top)*w,
                        rect.right+(landing.right()-rect.right)*w,
                        rect.bottom+(landing.bottom()-rect.bottom)*w);
                p.args[0]=adjusted;
            }
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (springPass!=null && springPass.finish(p,!p.hasThrowable() && p.args[0]==adjusted) &&
                        android.os.Trace.isEnabled()) android.os.Trace.setCounter("PadFlow.springPass",3);
            }
        });
        findAndHookMethod(factory,"getWindowAlpha",float.class,new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (landingFactory!=null && p.thisObject==landingFactory.get()) p.setResult(1f);
            }
        });
        findAndHookMethod(factory,"getEndRadius",RectF.class,new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (landingFactory==null || p.thisObject!=landingFactory.get() ||
                        !(p.args[0] instanceof RectF crop)) return;
                float radius=landing.radius(crop.width(),crop.height());
                if (radius>0) p.setResult(radius);
            }
        });
        findAndHookMethod(factory,"getWindowTargetRect",new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                Request r=pending;
                if (r==null || landing==null || p.thisObject.getClass()!=generic) return;
                try {
                    if (getObjectField(p.thisObject,"this$0")!=r.handler ||
                            callMethod(p.thisObject,"getTargetTaskView")!=null || !springOwned(r)) return;
                    landingFactory=new java.lang.ref.WeakReference<>(p.thisObject);
                    p.setResult(new RectF(landing.left(),landing.top(),landing.right(),landing.bottom()));
                    android.util.Log.d("PadFlowSwipe","direct window spring");
                } catch (Throwable missing) { ShellEntry.report(missing); }
            }
        });
        // Resolve the inherited lookup before the first release. Keep the
        // current view and its pooled running card local to this callback.
        var recents=findFieldIfExists(launcher,"mRecentsView");
        var running=OverviewGate.Query.bind(findClassIfExists(QS+"views.RecentsView",loader),
                "getRunningTaskView",taskView);
        findAndHookMethod(launcher,"findWorkspaceView",java.util.List.class,taskView,new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                Request r=pending;
                if (r==null || r.handler!=p.thisObject || landingFactory!=null) return;
                try {
                    if (p.args[1]!=null) {
                        Object view=recents!=null ? recents.get(r.handler) : getObjectField(r.handler,"mRecentsView");
                        if (view==null) return;
                        Object current=running!=null && running.supports(view)
                                ? running.read(view) : callMethod(view,"getRunningTaskView");
                        if (current!=p.args[1]) return;
                    }
                    landing=planLanding(r);
                    if (landing!=null) p.setResult(null);
                } catch (Throwable missing) { ShellEntry.report(missing); }
            }
        });
        // Quickstep applies the simulator's initial transform BEFORE the
        // spring runner's first callback. Measure without submitting that
        // thumbnail, only for a verified generic factory and one closing task.
        findAndHookMethod(QS+"SwipeUpAnimationLogic",loader,"updateProgressForStartRect",
                android.graphics.Matrix[].class,float.class,new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                Request r=pending;
                if (r==null || r.handler!=p.thisObject || landing==null || landingFactory==null ||
                        landingFactory.get()==null || landingRunner!=null || !entry.isEmpty() ||
                        !(p.args[0] instanceof android.graphics.Matrix[] maps) || maps.length!=1 ||
                        (r.rotation!=0 && r.rotation!=2)) return;
                try {
                    var decor=r.owner.getWindow().getDecorView();
                    int w=decor.getWidth(),h=decor.getHeight();
                    if (!springOwned(r) || !closingFullscreen(r.handler,r.task)) return;
                    boolean hasPeers=landing.peer()>=0 || landing.second()>=0;
                    if (hasPeers && (r.rotation!=0 || shown.isEmpty() || previewWidth!=w || previewHeight!=h ||
                            !landing.peerPreview(previewGoal,w,h,r.task))) return;
                    int homeRotation=r.owner.getDisplay().getRotation();
                    if (homeRotation!=android.view.Surface.ROTATION_0) return;
                    boolean full=landing.fromFull(r.early,r.rotation,homeRotation,r.gestureMs,
                            (float)p.args[1],w,h,builtPreview || !shown.isEmpty() || previewTarget!=null);
                    if (r.rotation==2 && !full) return;
                    if (!(getObjectField(r.handler,"mRemoteTargetHandles") instanceof Object[] handles) ||
                            handles.length!=1 || handles[0]==null) return;
                    Object sim=callMethod(handles[0],"getTaskViewSimulator");
                    if (sim==null) return;
                    if (full) {
                        // Resolve the crop without submitting a virtual thumbnail.
                        Object measure=newInstance(params);
                        if (callMethod(measure,"getTargetSet")!=null) return;
                        callMethod(sim,"apply",measure);
                    }
                    var map=new android.graphics.Matrix();
                    callMethod(sim,"applyWindowToHomeRotation",map);
                    if (!map.isIdentity() || !getBooleanField(sim,"mLayoutValid") ||
                            !(callMethod(sim,"getCurrentCropRect") instanceof RectF crop) ||
                            !HostProfile.PhoneLanding.fullCrop(crop.left,crop.top,crop.right,crop.bottom,w,h)) return;
                    var start=new RectF(0,0,w,h);
                    if (!full) {
                        // Read the last live preview BEFORE updateValue predicts
                        // another thumbnail. Never mutate the simulator's matrix.
                        var matrix=(android.graphics.Matrix)callMethod(sim,"getCurrentMatrix");
                        matrix.getValues(entryMatrix);
                        var source=hasPeers ? previewGoal : landing;
                        if (!matrix.isAffine() || entryMatrix[0]<=0 || entryMatrix[4]<=0 ||
                                !matrix.mapRect(start) || !source.preview(w,h,start.left,start.top,
                                start.right,start.bottom)) return;
                        Object live=previewTarget==null ? null : previewTarget.get();
                        if (!shown.isEmpty() && live!=null && source.equals(previewGoal) &&
                                live==callMethod(getObjectField(r.handler,"mRecentsAnimationTargets"),
                                        "findTask",r.task)) {
                            start.set(shown);
                            entryAt=shownAt;
                            android.util.Log.d("PadFlowSwipe","bounded preview handoff");
                        } else if (hasPeers) return; // Never substitute a peer's thumbnail for the live preview.
                    }
                    clearPreview();
                    latePortrait=full && r.rotation==0;
                    entry.set(start);
                    maps[0]=map;
                    p.setResult(new RectF[]{start});
                    android.util.Log.d("PadFlowSwipe",!full ? "portrait preview start" :
                            r.rotation==0 ? "late portrait fullscreen start" :
                            "half turn fullscreen start");
                } catch (Throwable missing) { ShellEntry.report(missing); }
            }
        });
    }

    // The spring may update several axes in one display frame. Use the
    // frame's locked timestamp for the confirmed entry only; do not
    // change uptime deadlines for ownership, the finish or the shell offer.
    private long landingTime() {
        return !entry.isEmpty() && turnMapped ? android.view.animation.AnimationUtils.currentAnimationTimeMillis()
                : SystemClock.uptimeMillis();
    }

    private HostProfile.PhoneLanding planLanding(Request r) {
        if (r.owner.getDisplay()==null ||
                HostProfile.landingRotation(r.rotation,r.owner.getDisplay().getRotation())<0 ||
                !springOwned(r) || getBooleanField(r.handler,"mIsSwipeForSplit") ||
                !closingFullscreen(r.handler,r.task)) return null;
        Object targets=getObjectField(r.handler,"mRecentsAnimationTargets");
        if (!(getObjectField(targets,"apps") instanceof Object[] apps) || apps.length!=1 ||
                !(getObjectField(targets,"unfilteredApps") instanceof Object[] all)) return null;
        for (Object remote:all) {
            Object info=getObjectField(remote,"taskInfo");
            if (info!=null && (int)callMethod(info,"getWindowingMode")==5) return null;
        }
        Rect area=r.owner.getWindowManager().getMaximumWindowMetrics().getBounds();
        if (area.left!=0 || area.top!=0) return null;
        if (r.rotation!=0) {
            android.view.View decor=r.owner.getWindow().getDecorView();
            int w=decor.getWidth(),h=decor.getHeight();
            if (h<=w || w!=Math.min(area.width(),area.height()) || h!=Math.max(area.width(),area.height())) return null;
            area=new Rect(0,0,w,h);
        }
        var target=HostProfile.PhoneLanding.centered(area.width(),area.height(),
                r.owner.getResources().getDisplayMetrics().density);
        // An already raised freeform may not be a participant in Recents.
        // Keep the single-window fast path. Only a visible peer requires
        // checking for a second freeform, never on MOVE or animation ticks.
        Object atm=callStaticMethod(findClass("android.app.ActivityTaskManager",null),"getService");
        Object peer=callMethod(atm,"getRootTaskInfoOnDisplay",5,1,0);
        if (peer==null || !getBooleanField(peer,"isVisible")) return target;
        Object info=getObjectField(apps[0],"taskInfo");
        if (info==null || getIntField(info,"taskId")!=r.task || target==null) return null;
        return withPeers(r,area,target,atm,peer,PhoneReturn.minimumHeight(info,target.density()));
    }

    // The fallback launch and the Home spring use the same two-peer check.
    private static HostProfile.PhoneLanding withPeers(Request r,Rect area,HostProfile.PhoneLanding target,
                                                      Object atm,Object peer,int minimum) {
        int id=getIntField(peer,"taskId");
        if (target==null || id==r.task || getIntField(peer,"displayId")!=0 ||
                getIntField(peer,"userId")!=0 || (int)callMethod(peer,"getActivityType")!=1 ||
                (int)callMethod(peer,"getWindowingMode")!=5 || (boolean)callMethod(peer,"hasParentTask"))
            return null;
        Object cfg=getObjectField(getObjectField(peer,"configuration"),"windowConfiguration");
        if (!(boolean)callMethod(cfg,"isAlwaysOnTop")) return null;
        Rect other=(Rect)callMethod(cfg,"getBounds");
        HostProfile.Footprint second=null;
        boolean matched=false;
        if (!(callMethod(atm,"getAllRootTaskInfosOnDisplay",0) instanceof java.util.List<?> roots)) return null;
        for (Object root:roots) {
            if (!getBooleanField(root,"isVisible") || (int)callMethod(root,"getWindowingMode")!=5) continue;
            int task=getIntField(root,"taskId");
            if (task==r.task || getIntField(root,"displayId")!=0 || getIntField(root,"userId")!=0 ||
                    (int)callMethod(root,"getActivityType")!=1 || (boolean)callMethod(root,"hasParentTask")) return null;
            Object config=getObjectField(getObjectField(root,"configuration"),"windowConfiguration");
            if (!(boolean)callMethod(config,"isAlwaysOnTop")) return null;
            Rect bounds=(Rect)callMethod(config,"getBounds");
            if (task==id) {
                if (matched || !other.equals(bounds) ||
                        !getObjectField(peer,"token").equals(getObjectField(root,"token"))) return null;
                matched=true;
            } else {
                if (second!=null || bounds==null) return null;
                second=PhoneReturn.footprint(task,bounds);
            }
        }
        if (!matched) return null;
        if (second!=null) return target.third(area.width(),area.height(),
                PhoneReturn.footprint(id,other),second,minimum);
        return target.beside(area.height(),id,other.top,other.bottom,minimum);
    }

    // On chiron HOME uses RectFSpringAnim, not the duration-based AnimatorSet.
    // Use the launcher's normal END path; never synthesize controller callbacks
    // or cancel a gesture, another parallel animation, a handoff or PiP.
    private void installSpringFinish(ClassLoader loader) {
        Class<?> base=findClass(QS+"AbsSwipeUpHandler",loader);
        var finish=findMethodExact(base,"endRunningWindowAnim",boolean.class);
        findAndHookMethod(base,"animateToProgressInternal",float.class,float.class,long.class,
                android.view.animation.Interpolator.class,findClass(QS+"GestureState$GestureEndTarget",loader),
                PointF.class,new XC_MethodHook(){
            @Override protected void afterHookedMethod(MethodHookParam p) {
                Request r=pending;
                if (p.hasThrowable() || r==null || r.handler!=p.thisObject || p.args[4]!=home ||
                        r.springMs<0 || !valid(r,600)) return;
                try {
                    Object[] animations=(Object[])getObjectField(r.handler,"mRunningWindowAnim");
                    Object controller=getObjectField(r.handler,"mRecentsAnimationController");
                    if (animations==null || animations.length!=1 || animations[0]==null || controller==null ||
                            !springOwned(r)) return;
                    Object anim=animations[0];
                    Object parallel=getObjectField(r.handler,"mParallelRunningAnim");
                    // Sending at finish races the binder call to Shell. Prepare
                    // shortly before END; only a real finish-to-Home can consume it.
                    if (landingFactory!=null && landing!=null) r.owner.getWindow().getDecorView().postDelayed(()->{
                        try {
                            if (pending!=r || landingRunner==null || landing==null || (r.rotation!=0 && !turnMapped) ||
                                    animations[0]!=anim || getObjectField(r.handler,"mRunningWindowAnim")!=animations ||
                                    getObjectField(r.handler,"mParallelRunningAnim")!=parallel ||
                                    getObjectField(r.handler,"mRecentsAnimationController")!=controller ||
                                    getBooleanField(controller,"mFinishRequested") ||
                                    !landing.equals(planLanding(r)) || !verified(r)) return;
                            Object compat=getObjectField(controller,"mController");
                            int rotation=HostProfile.landingRotation(r.rotation,r.owner.getDisplay().getRotation());
                            if (rotation>=0 && getObjectField(compat,"mAnimationController") instanceof android.os.IInterface remote &&
                                    PhoneReturn.finishHome(r.owner,remote.asBinder(),r.task,landing,rotation))
                                offeredSerial=r.serial;
                        } catch (Throwable unavailable) { ShellEntry.report(unavailable); }
                    },landing.offerDelay(r.springMs,r.rotation));
                    r.owner.getWindow().getDecorView().postOnAnimationDelayed(()->{
                        try {
                            if (!springOwned(r) || animations[0]!=anim ||
                                    getObjectField(r.handler,"mRunningWindowAnim")!=animations ||
                                    getObjectField(r.handler,"mParallelRunningAnim")!=parallel ||
                                    getObjectField(r.handler,"mRecentsAnimationController")!=controller ||
                                    !verified(r)) return;
                            finish.invoke(r.handler,false);
                        } catch (Throwable unavailable) { ShellEntry.report(unavailable); }
                    },r.springMs);
                } catch (Throwable unavailable) { ShellEntry.report(unavailable); }
            }
        });
    }

    private boolean springOwned(Request r) {
        return pending==r && valid(r,900) && !getBooleanField(r.handler,"mCanceled") &&
                !getBooleanField(r.handler,"mIsSwipingPipToHome") &&
                !getBooleanField(r.handler,"mHandOffAnimationToHome") &&
                callMethod(getObjectField(r.handler,"mGestureState"),"getEndTarget")==home;
    }

    private void reset() {
        if (springPass!=null) springPass.clear();
        builtPreview=false;
        latePortrait=false;
        lead.reset();
        selectedTarget=null;
        clearPreview();
        landingFactory=null;
        landingRunner=null;
        turnMapped=false;
        entry.setEmpty();
        entryAt=0;
        entryAge=0;
        landing=null;
        down=-1;
        serial++;
        pending=null;
        straight=null;
        path.clear();
        hold.clear();
        hide();
    }

    // OtherActivityInputConsumer has already updated its own pause gate and
    // restarted its Alarm for this MOVE. Only give back the elapsed hold;
    // the launcher owns cancellation, haptics, resumed motion and end target.
    private void checkHold(Object consumer,MotionEvent e) throws IllegalAccessException {
        if (e.getActionMasked()!=MotionEvent.ACTION_MOVE || e.getDownTime()!=down ||
                e.getPointerCount()!=1 || e.getPointerId(0)!=pointer) return;
        for (int i=0;i<e.getHistorySize();i++)
            hold.sample(e.getHistoricalX(i)-x,y-e.getHistoricalY(i),y,e.getHistoricalEventTime(i)-down);
        hold.sample(e.getX()-x,y-e.getY(),y,e.getEventTime()-down);
        if (!hold.ready() || e.getToolType(0)!=MotionEvent.TOOL_TYPE_FINGER || !passed(consumer)) return;
        Object detector=getObjectField(consumer,"mMotionPauseDetector");
        if (detector==null || getBooleanField(detector,"mIsPaused") ||
                getBooleanField(detector,"mDisallowPause") || getBooleanField(detector,"mIsTrackpadGesture") ||
                getBooleanField(detector,"mMakePauseHarderToTrigger") ||
                getObjectField(detector,"mOnMotionPauseListener")==null) return;
        Object alarm=getObjectField(detector,"mForcePauseTimeout");
        if (alarm==null || !(boolean)callMethod(alarm,"alarmPending") ||
                (long)callMethod(alarm,"getLastSetTimeout")!=HostProfile.TurnHold.DELAY) return;
        Object handler=current(consumer);
        if (!launcher.isInstance(handler) || !(container(handler) instanceof Activity owner) ||
                owner.isFinishing() || owner.isDestroyed() || owner.getDisplay()==null ||
                owner.getDisplay().getDisplayId()!=0 || owner.getDisplay().getRotation()!=android.view.Surface.ROTATION_0 ||
                getBooleanField(handler,"mIsSwipeForSplit") ||
                (boolean)callMethod(getObjectField(handler,"mDeviceState"),"isOverviewDisabled") ||
                callMethod(getObjectField(handler,"mGestureState"),"getEndTarget")!=null) return;
        var decor=owner.getWindow().getDecorView();
        if (!hold.straight(x,decor.getHeight()-y,decor.getWidth(),decor.getHeight(),
                decor.getResources().getDisplayMetrics().density)) return;
        int id=task(handler,false,false);
        if (id<0 || !closingFullscreen(handler,id) || ShellEntry.taskLocked(owner,null) ||
                owner.getSystemService(KeyguardManager.class).isKeyguardLocked()) return;
        // This tracker belongs to the pause detector alone. Duplicate
        // coordinates can leave it reporting fast motion after a real hold.
        // Begin a fresh speed history for subsequent movement. Do not clear
        // the consumer's fling tracker or the detector/listener itself.
        Object provider=getObjectField(detector,"mVelocityProvider");
        if (provider==null || !provider.getClass().getName().equals(
                QS+"util.MotionPauseDetector$SystemVelocityProvider")) return;
        callMethod(provider,"clear");
        callMethod(alarm,"setAlarm",0L);
        android.util.Log.d("PadFlowSwipe",hold.interrupted() ?
                "held turn: stable after axis jump" : "held turn: pause deadline reached");
    }

    // The cue is paint only: no input target, layout pass or retained Activity.
    // Drawable bounds use host coordinates, not the moving task's transform.
    private static final class Hint extends Drawable {
        private static final String LABEL="松手小窗";
        private final Paint text=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fill=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint.FontMetricsInt metrics=new Paint.FontMetricsInt();
        private final Rect ink=new Rect();
        private float radius,baseline;
        private int width,height,weight=Integer.MIN_VALUE;
        private float density;

        Hint() {
            fill.setColor(0xe62963dc);
            text.setColor(0xffffffff);
            text.setTextAlign(Paint.Align.CENTER);
        }

        void place(ViewGroup host,float d) {
            var res=host.getResources();
            var config=res.getConfiguration();
            float size=android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP,
                    15,res.getDisplayMetrics());
            var locales=config.getLocales();
            int adjustment=config.fontWeightAdjustment;
            if (density!=d || text.getTextSize()!=size || weight!=adjustment ||
                    !locales.equals(text.getTextLocales())) {
                var font=android.graphics.Typeface.DEFAULT;
                if (adjustment!=android.content.res.Configuration.FONT_WEIGHT_ADJUSTMENT_UNDEFINED &&
                        adjustment!=0)
                    font=android.graphics.Typeface.create(font,Math.min(1000,Math.max(1,font.getWeight()+adjustment)),false);
                text.setTypeface(font);
                text.setTextSize(size);
                if (!locales.isEmpty()) text.setTextLocales(locales);
                text.getFontMetricsInt(metrics);
                text.getTextBounds(LABEL,0,LABEL.length(),ink);
                int pad=Math.round(16*d);
                int ascent=Math.min(metrics.top,ink.top);
                width=(int)Math.ceil(text.measureText(LABEL))+2*pad;
                height=Math.max(metrics.bottom,ink.bottom)-ascent+2*(pad/2);
                baseline=pad/2-ascent;
                radius=28*d;
                density=d;
                weight=adjustment;
            }
            int left=(host.getWidth()-width)/2,top=Math.round(60*d);
            setBounds(left,top,left+width,top+height);
        }

        @Override public void draw(Canvas c) {
            Rect r=getBounds();
            c.drawRoundRect(r.left,r.top,r.right,r.bottom,radius,radius,fill);
            c.drawText(LABEL,r.exactCenterX(),r.top+baseline,text);
        }

        @Override public void setAlpha(int alpha) {
            fill.setAlpha(230*alpha/255);
            text.setAlpha(alpha);
            invalidateSelf();
        }
        @Override public void setColorFilter(android.graphics.ColorFilter filter) {
            text.setColorFilter(filter);
            fill.setColorFilter(filter);
            invalidateSelf();
        }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    private void hide() {
        if (down>=0) clearPreview();
        if (badge!=null) root.getOverlay().remove(badge);
        badge=null;
        root=null;
    }

    private Object current(Object consumer) throws IllegalAccessException {
        return input!=null && input.matches(consumer) ? input.current(consumer) :
                getObjectField(consumer,"mInteractionHandler");
    }

    private Object container(Object handler) throws IllegalAccessException {
        return input!=null && input.handles(handler) ? input.owner(handler) : getObjectField(handler,"mContainer");
    }

    private boolean passed(Object consumer) throws IllegalAccessException {
        if (input!=null && input.matches(consumer)) return input.passed(consumer);
        return getBooleanField(consumer,"mPassedPilferInputSlop") &&
                getBooleanField(consumer,"mPassedWindowMoveSlop") &&
                getBooleanField(consumer,"mPassedSlopOnThisGesture");
    }

    private void track(Object consumer,MotionEvent e) throws IllegalAccessException {
        int action=e.getActionMasked();
        if (action==MotionEvent.ACTION_DOWN) {
            reset();
            if (!e.isFromSource(InputDevice.SOURCE_TOUCHSCREEN) || e.getPointerCount()!=1) return;
            inputRotation=(int)callMethod(getObjectField(consumer,"mRotationTouchHelper"),
                    "getCurrentActiveRotation");
            if (inputRotation<0 || inputRotation>3) return;
            down=e.getDownTime();
            pointer=e.getPointerId(0);
            x=e.getX(); y=e.getY();
            return;
        }
        if (down<0) return;
        if (e.getDownTime()!=down || e.getPointerCount()!=1 || e.getPointerId(0)!=pointer ||
                (action!=MotionEvent.ACTION_MOVE && action!=MotionEvent.ACTION_UP)) {
            reset();
            return;
        }
        boolean release=action==MotionEvent.ACTION_UP;
        long duration=e.getEventTime()-down;
        float dx=e.getX()-x,up=y-e.getY();
        Object returning=null;
        if (release) {
            if (badge==null) clearPreview();
            down=-1;
            hide();
            if (inputRotation==0 && selectedTarget!=null) returning=selectedTarget.get();
            selectedTarget=null;
        }
        if (!release && inputRotation==2 && duration<=180) {
            path.move(dx,up,y,duration);
            for (int i=e.getHistorySize()-1;i>=0;i--)
                path.move(e.getHistoricalX(i)-x,y-e.getHistoricalY(i),y,e.getHistoricalEventTime(i)-down);
        }
        boolean portraitMove=!release && inputRotation==0;
        boolean tooShort=portraitMove ? !HostProfile.diagonalDirection(dx,up) :
                up<100 || (Math.abs(dx)<60 && !(release && inputRotation==2 && duration<=180));
        boolean rejected=tooShort || duration>650;
        if (rejected && returning==null) { hide(); return; }
        Object handler=current(consumer);
        if (!launcher.isInstance(handler) || !(container(handler) instanceof Activity owner) ||
                owner.isDestroyed() || !(owner.getWindow().getDecorView() instanceof ViewGroup decor)) {
            hide();
            return;
        }
        float d=decor.getResources().getDisplayMetrics().density;
        // Share the UP lookup, not its decision. A return can still need
        // the horizontal guard after a long hold or a very short release.
        if (returning!=null && HostProfile.retracted(inputRotation,dx,up,d)) {
            watchReturn(handler,owner,decor,returning,d);
            return;
        }
        if (rejected) return;
        // Quickstep retains portrait decor while handling a landscape app.
        int shortSide=Math.min(decor.getWidth(),decor.getHeight());
        int longSide=Math.max(decor.getWidth(),decor.getHeight());
        boolean wide=(inputRotation&1)!=0;
        boolean vertical=release && HostProfile.straightAfterTurn(inputRotation,x,longSide-y,dx,up,
                shortSide,longSide,d,duration) && path.forward(up,d);
        boolean selected=vertical || HostProfile.diagonal(x,(wide ? shortSide : longSide)-y,dx,up,
                wide ? longSide : shortSide,d,duration);
        boolean edgeOnly=!selected && portraitMove && badge==null &&
                HostProfile.diagonalPath(x,longSide-y,dx,up,shortSide,d,duration);
        if ((!selected && !edgeOnly) || !passed(consumer)) {
            hide();
            return;
        }
        if (!release && badge!=null && root==decor) return;
        boolean approaching=portraitMove && (selected && duration<=180 ||
                edgeOnly && HostProfile.approachingDiagonal(dx,up,d,duration));
        awaitingUntil=approaching ? e.getEventTime()+48 : 0;
        if (approaching && previewTarget==null &&
                getObjectField(handler,"mRecentsAnimationController")==null) {
            if (awaitingController==null || awaitingController.get()!=handler)
                awaitingController=new java.lang.ref.WeakReference<>(handler);
            return;
        }
        awaitingController=null;
        if (edgeOnly && previewTarget!=null) return;
        boolean early=release && getObjectField(handler,"mRecentsAnimationController")==null;
        if (vertical && !early) return;
        int id=task(handler,release,early);
        if (id<0 || owner.getDisplay()==null || owner.getDisplay().getDisplayId()!=0) return;
        if (edgeOnly) {
            if (owner.getDisplay().getRotation()==android.view.Surface.ROTATION_0)
                armPreview(handler,id,decor.getWidth(),decor.getHeight(),d);
            return;
        }
        if (!release) {
            hide();
            root=decor;
            hint.place(decor,d);
            badge=hint;
            decor.getOverlay().add(badge);
            if (owner.getDisplay().getRotation()==android.view.Surface.ROTATION_0)
                armPreview(handler,id,decor.getWidth(),decor.getHeight(),d);
            return;
        }
        Request r=new Request(handler,owner,id,inputRotation,serial,SystemClock.uptimeMillis(),
                HostProfile.homeSpringMs(duration),early,duration,
                early && inputRotation==2 && !vertical && duration<=180 ? path.committedSide(dx,up,d) : 0);
        if (vertical) {
            if (decor.postDelayed(()->{ if (straight==r) straight=null; },180)) straight=r;
            return;
        }
        if (decor.postDelayed(()->{ if (pending==r) pending=null; },1300)) {
            pending=r;
            if (previewTarget==null && !early && owner.getDisplay().getRotation()==android.view.Surface.ROTATION_0)
                armPreview(handler,id,decor.getWidth(),decor.getHeight(),d);
        }
    }

    private static boolean verified(Request r) {
        return task(r.handler,false,false)==r.task && (!r.early || closingFullscreen(r.handler,r.task));
    }

    private static int task(Object handler,boolean release,boolean early) {
        if (!getBooleanField(handler,"mGestureStarted") || getBooleanField(handler,"mCanceled") ||
                (!early && getObjectField(handler,"mRecentsAnimationController")==null)) return -1;
        Object view=getObjectField(handler,"mRecentsView");
        // LauncherRecentsView does not inherit both private RecentsView helpers.
        // Match the two predicates in the Android 15 implementation directly.
        if (view==null || getFloatField(view,"mTaskModalness")>0) return -1;
        Object split=getObjectField(view,"mSplitSelectStateController");
        if (split==null || (boolean)callMethod(split,"isSplitSelectActive")) return -1;
        Object state=getObjectField(handler,"mGestureState");
        if ((boolean)callMethod(state,"isHandlingAtomicEvent")) return -1;
        Object running=callMethod(state,"getRunningTask");
        if (running==null) return -1;
        Object top=getObjectField(running,"mTopTask");
        if (top==null || getIntField(top,"displayId")!=0 || getIntField(top,"userId")!=0 ||
                !android.os.Process.myUserHandle().equals(android.os.UserHandle.getUserHandleForUid(0)) ||
                !getBooleanField(top,"supportsMultiWindow") || (int)callMethod(top,"getActivityType")!=1) return -1;
        int id=getIntField(top,"taskId");
        if (id<0 || id!=(int)callMethod(running,"getTaskId")) return -1;
        int mode=(int)callMethod(top,"getWindowingMode");
        if (mode==1) return id;
        // CachedTaskInfo is not a mode-change receipt. After maximizing a
        // freeform, only the same task's closing animation can supersede it.
        if (mode!=5 || early) return -1;
        boolean match=closingFullscreen(handler,id);
        if (release) android.util.Log.d("PadFlowSwipe","cached freeform, closing fullscreen="+match);
        return match ? id : -1;
    }

    private static boolean closingFullscreen(Object handler,int id) {
        Object targets=getObjectField(handler,"mRecentsAnimationTargets");
        return targets!=null && matchesFullscreen(callMethod(targets,"findTask",id),id);
    }

    private static boolean matchesFullscreen(Object target,int id) {
        Object live=target==null ? null : getObjectField(target,"taskInfo");
        return live!=null && getIntField(target,"mode")==1 &&
                getIntField(live,"taskId")==id && getIntField(live,"displayId")==0 &&
                getIntField(live,"userId")==0 && getBooleanField(live,"supportsMultiWindow") &&
                (int)callMethod(live,"getWindowingMode")==1 && (int)callMethod(live,"getActivityType")==1 &&
                !(boolean)callMethod(live,"hasParentTask");
    }

    private boolean valid(Request r,int limit) {
        return serial==r.serial && SystemClock.uptimeMillis()-r.at<=limit &&
                !r.owner.isFinishing() && !r.owner.isDestroyed() && r.owner.getDisplay()!=null &&
                r.owner.getDisplay().getDisplayId()==0 &&
                HostProfile.returnRotation(r.rotation,r.owner.getDisplay().getRotation());
    }

    // A raised freeform can retain window focus indefinitely over a fully
    // resumed Home. Require the actual visible Home and a different raised
    // root, not just a completed gesture or a launcher animation callback.
    private static Object peerAboveHome(Activity a,int task) {
        Object state=callMethod(a,"getStateManager");
        Object normal=getStaticObjectField(findClass("com.android.launcher3.LauncherState",
                a.getClassLoader()),"NORMAL");
        if (callMethod(state,"getState")!=normal || callMethod(state,"getCurrentStableState")!=normal ||
                (boolean)callMethod(state,"isInTransition") || !(boolean)callMethod(a,"isResumed")) return null;
        Object atm=callStaticMethod(findClass("android.app.ActivityTaskManager",null),"getService");
        Object peer=callMethod(atm,"getFocusedRootTaskInfo");
        if (peer==null || getIntField(peer,"taskId")==task || getIntField(peer,"displayId")!=0 ||
                getIntField(peer,"userId")!=0 || (int)callMethod(peer,"getActivityType")!=1 ||
                (int)callMethod(peer,"getWindowingMode")!=5 || !getBooleanField(peer,"isVisible")) return null;
        Object cfg=getObjectField(getObjectField(peer,"configuration"),"windowConfiguration");
        if (!(boolean)callMethod(cfg,"isAlwaysOnTop")) return null;
        Object desktop=callMethod(atm,"getRootTaskInfoOnDisplay",0,2,0);
        if (desktop==null || getIntField(desktop,"displayId")!=0 || getIntField(desktop,"userId")!=0 ||
                !getBooleanField(desktop,"isVisible") ||
                !a.getComponentName().equals(getObjectField(desktop,"topActivity"))) return null;
        return peer;
    }

    private static boolean alreadyWindowed(int task) {
        try {
            Object atm=callStaticMethod(findClass("android.app.ActivityTaskManager",null),"getService");
            Object root=callMethod(atm,"getRootTaskInfoOnDisplay",5,1,0);
            return root!=null && getIntField(root,"taskId")==task &&
                    (int)callMethod(root,"getWindowingMode")==5;
        } catch (Throwable missing) { ShellEntry.report(missing); return false; }
    }

    private void open(Request r,long until,int frame) {
        try {
            Activity a=r.owner;
            if (!valid(r,1300) || SystemClock.uptimeMillis()>until ||
                    getBooleanField(r.handler,"mCanceled") ||
                    callMethod(getObjectField(r.handler,"mGestureState"),"getEndTarget")!=home) {
                android.util.Log.d("PadFlowSwipe","expired or interrupted");
                return;
            }
            // The controller can finish before InputDispatcher transfers focus.
            // Yield frames only while this exact Home transition is current.
            Object peer=null;
            if (!a.hasWindowFocus() && (frame==2 || frame==6)) peer=peerAboveHome(a,r.task);
            if (!a.hasWindowFocus() && peer==null) {
                a.getWindow().getDecorView().postOnAnimation(()->open(r,until,frame+1));
                return;
            }
            if (!valid(r,1300) || SystemClock.uptimeMillis()>until ||
                    ShellEntry.taskLocked(a,null) || a.getSystemService(KeyguardManager.class).isKeyguardLocked())
                return;
            Rect area=a.getWindowManager().getMaximumWindowMetrics().getBounds();
            float d=a.getResources().getDisplayMetrics().density;
            int w=DockCrop.taskWidth(area.width(),d),h=DockCrop.taskHeight(area.height(),d);
            int left=area.centerX()-w/2,top=area.centerY()-h/2;
            if (peer!=null) {
                int minimum=h;
                try {
                    Object running=callMethod(getObjectField(r.handler,"mGestureState"),"getRunningTask");
                    Object info=running==null ? null : getObjectField(running,"mTopTask");
                    if (info!=null && getIntField(info,"taskId")==r.task)
                        minimum=Math.max(w,PhoneReturn.minimumHeight(info,d));
                } catch (Throwable unavailable) { ShellEntry.report(unavailable); }
                HostProfile.PhoneLanding goal=null;
                if (area.left==0 && area.top==0 && area.height()>area.width()) {
                    try {
                        Object atm=callStaticMethod(findClass("android.app.ActivityTaskManager",null),"getService");
                        goal=withPeers(r,area,HostProfile.PhoneLanding.centered(area.width(),area.height(),d),
                                atm,peer,minimum);
                    } catch (Throwable unavailable) { ShellEntry.report(unavailable); }
                }
                if (goal!=null) {
                    left=goal.left();
                    top=goal.top();
                    h=goal.bottom()-top;
                } else {
                    Object cfg=getObjectField(getObjectField(peer,"configuration"),"windowConfiguration");
                    Rect other=(Rect)callMethod(cfg,"getBounds");
                    var span=HostProfile.cascade(area.height(),h,other.top-area.top,other.bottom-area.top,d,minimum);
                    top=area.top+span.top();
                    h=span.bottom()-span.top();
                }
            }
            if (!valid(r,1300) || SystemClock.uptimeMillis()>until) return;
            serial++;
            Rect target=new Rect(left,top,left+w,top+h);
            ActivityOptions options=ActivityOptions.makeBasic().setLaunchDisplayId(0).setLaunchBounds(target);
            callMethod(options,"setLaunchWindowingMode",5);
            Object manager=callStaticMethod(wrapper,"getInstance");
            // A raised peer can own focus over the resumed, stable Home.
            // Only the returning task moves in that case; Shell still rejects
            // any transition that also contains a change for the peer.
            long issued=peer!=null || a.hasWindowFocus() ? PhoneReturn.offer(a,r.task,target) : 0;
            boolean sent=false;
            try {
                sent=(boolean)callMethod(manager,"startActivityFromRecents",
                        new Class<?>[]{int.class,ActivityOptions.class},r.task,options);
            } finally {
                if (!sent && issued!=0) PhoneReturn.cancel(a,issued);
            }
            android.util.Log.d("PadFlowSwipe","phone launch="+sent+" peer="+(peer!=null));
        } catch (Throwable unavailable) { ShellEntry.report(unavailable); }
    }
}
