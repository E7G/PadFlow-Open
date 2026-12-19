package dev.e7g.padflow;

import android.app.PendingIntent;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.PersistableBundle;
import android.os.Process;
import android.os.SystemClock;
import android.os.UserHandle;
import android.util.Log;
import android.view.DragEvent;
import android.view.View;
import android.view.ViewGroup;
import java.util.ArrayList;
import de.robv.android.xposed.XC_MethodHook;
import static de.robv.android.xposed.XposedHelpers.*;

/** Adds a presentation choice to an existing Shell app drag. No new intent
 * sender, drop window, input monitor, permission or background launch mode. */
final class DockDrop {
    private static final String ROOT="com.android.wm.shell.draganddrop.";
    private static final String KEY="dev.e7g.padflow.DOCK_ICON";
    private static final String TAG="PadFlowDock";
    private static final String ACTIVITY="application/vnd.android.activity";
    private Active active;
    private Dispatch sending;

    static void installHome(ClassLoader cl) {
        findAndHookMethod("com.android.launcher3.taskbar.TaskbarDragController",cl,
                "createItemSystemDragClipDescription","com.android.launcher3.model.data.ItemInfo",
                String.class,String.class,new XC_MethodHook(){
            @Override protected void afterHookedMethod(MethodHookParam p) {
                try {
                    if (p.hasThrowable() || !ACTIVITY.equals(p.args[2]) ||
                            !(p.getResult() instanceof ClipDescription description) ||
                            getIntField(p.args[0],"itemType")!=0 ||
                            !Process.myUserHandle().equals(getObjectField(p.args[0],"user"))) return;
                    // A presentation hint only, never an authorization signal.
                    PersistableBundle old=description.getExtras();
                    PersistableBundle extras=old==null ? new PersistableBundle() : new PersistableBundle(old);
                    extras.putInt(KEY,1);
                    description.setExtras(extras);
                } catch (Throwable failure) { ShellEntry.report(failure); }
            }
        });
    }

    void installShell(ClassLoader cl) {
        Class<?> layout=findClass(ROOT+"DragLayout",cl);
        Class<?> policy=findClass(ROOT+"SplitDragPolicy",cl);
        Class<?> target=findClass(ROOT+"SplitDragPolicy$Target",cl);
        Class<?> starter=findClass(ROOT+"SplitDragPolicy$DefaultStarter",cl);
        Class<?> token=findClass("android.window.WindowContainerToken",null);
        findAndHookMethod(layout,"hide",DragEvent.class,Runnable.class,new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p) { clear(p.thisObject); }
        });
        findAndHookMethod(layout,"updateSession",ROOT+"DragSession",new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p) { clear(p.thisObject); }
        });
        findAndHookMethod(starter,"startIntent",PendingIntent.class,int.class,Intent.class,
                int.class,Bundle.class,token,new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                Dispatch d=sending;
                if (d==null || d.starter!=p.thisObject || d.thread!=Thread.currentThread() ||
                        d.intent!=p.args[0] || !Integer.valueOf(-1).equals(p.args[3]) ||
                        !(p.args[4] instanceof Bundle original)) return;
                Bundle options=new Bundle(original);
                options.putInt("android.activity.windowingMode",5);
                options.putParcelable("android:activity.launchBounds",d.bounds);
                p.args[4]=options;
                Log.d(TAG,"window requested");
            }
        });
        findAndHookMethod(policy,"onDropped",target,token,new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                Active a=active;
                if (a==null || a.policy!=p.thisObject || sending!=null) return;
                try {
                    Dispatch d=a.drop(p.args[0],target);
                    if (d==null) return;
                    p.setObjectExtra(KEY,d);
                    d.targets.add(d.target);
                    sending=d;
                    p.args[0]=d.target;
                } catch (Throwable failure) { ShellEntry.report(failure); }
            }
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (!(p.getObjectExtra(KEY) instanceof Dispatch d)) return;
                if (sending==d) sending=null;
                d.targets.remove(d.target);
                p.args[0]=d.original;
            }
        });
        findAndHookMethod(layout,"update",int.class,int.class,new XC_MethodHook(){
            @Override protected void afterHookedMethod(MethodHookParam p) {
                Active a=active;
                if (a==null || a.layout!=p.thisObject) return;
                try {
                    if (p.hasThrowable() || !a.move((int)p.args[0],(int)p.args[1])) clear(a.layout);
                } catch (Throwable failure) { clear(a.layout); ShellEntry.report(failure); }
            }
        });
        findAndHookMethod(layout,"recomputeDropTargets",new XC_MethodHook(){
            @Override protected void afterHookedMethod(MethodHookParam p) {
                clear(p.thisObject);
                try {
                    if (!p.hasThrowable() && active==null && p.thisObject instanceof View view &&
                            view.getDisplay()!=null && view.getDisplay().getDisplayId()==0 &&
                            getBooleanField(view,"mIsShowing")) active=prepare(view,starter);
                } catch (Throwable failure) { ShellEntry.report(failure); }
            }
        });
    }

    private void clear(Object owner) {
        Active a=active;
        if (a==null || a.layout!=owner) return;
        active=null;
        a.zone.cancel();
        try { a.cancel(); } catch (Throwable failure) { ShellEntry.report(failure); }
        finally { a.preview.release(); }
    }

    private static Active prepare(View layout,Class<?> expectedStarter) {
        Object session=getObjectField(layout,"mSession");
        if (session==null || !(getObjectField(session,"mInitialDragData") instanceof ClipData data)
                || data.getItemCount()!=1) return null;
        ClipDescription cd=data.getDescription();
        if (cd.getExtras()==null || cd.getExtras().getInt(KEY)!=1 || !cd.hasMimeType(ACTIVITY) ||
                cd.hasMimeType("application/vnd.android.shortcut") ||
                cd.hasMimeType("application/vnd.android.task")) return null;
        if (!(getObjectField(session,"appData") instanceof Intent app) ||
                !(getObjectField(session,"activityInfo") instanceof ActivityInfo info) ||
                !(boolean)callStaticMethod(ActivityInfo.class,"isResizeableMode",getIntField(info,"resizeMode")) ||
                getIntField(session,"hideDragSourceTaskId")!=-1) return null;
        UserHandle user=app.getParcelableExtra(Intent.EXTRA_USER,UserHandle.class);
        PendingIntent intent=app.getParcelableExtra("android.intent.extra.PENDING_INTENT",PendingIntent.class);
        if (intent==null || !intent.isActivity() || !Process.myUserHandle().equals(user) ||
                !user.equals(intent.getCreatorUserHandle())) return null;
        Object policy=getObjectField(layout,"mPolicy");
        Object starter=getObjectField(policy,"mFullscreenStarter");
        if (!expectedStarter.isInstance(starter) || getObjectField(policy,"mSession")!=session ||
                !(layout.getParent() instanceof ViewGroup parent)) return null;
        Object display=getObjectField(session,"displayLayout");
        Rect area=new Rect();
        callMethod(display,"getStableBoundsForDesktopMode",area);
        DockZone zone=DockZone.create(getIntField(display,"mWidth"),getIntField(display,"mHeight"),
                layout.getResources().getDisplayMetrics().density,area.left,area.top,area.right,area.bottom);
        if (zone==null) return null;
        Log.d(TAG,"icon ready");
        return new Active(layout,parent,session,policy,starter,intent,zone);
    }

    private record Dispatch(Object starter,PendingIntent intent,Thread thread,Rect bounds,
                            ArrayList<Object> targets,Object original,Object target) {}

    private static final class Active implements Runnable {
        final View layout;
        final ViewGroup parent;
        final Object session,policy,starter;
        final PendingIntent intent;
        final DockZone zone;
        final DockSurface preview;
        Object current;
        boolean showing,pending;
        Active(View layout,ViewGroup parent,Object session,Object policy,Object starter,PendingIntent intent,DockZone zone) {
            this.layout=layout; this.parent=parent; this.session=session; this.policy=policy;
            this.starter=starter; this.intent=intent; this.zone=zone;
            preview=new DockSurface(parent,zone);
        }

        boolean move(int x,int y) {
            if (getObjectField(layout,"mSession")!=session || layout.getParent()!=parent ||
                    getBooleanField(layout,"mHasDropped")) return false;
            current=getObjectField(layout,"mCurrentTarget");
            long now=SystemClock.uptimeMillis();
            boolean inside=zone.move(x,y,current!=null,getBooleanField(layout,"mIsOverBubblesDropZone"),now);
            if ((inside || zone.deadline!=0) && !showing && layout.getAlpha()!=1) return false;
            show(inside);
            if (inside) preview.follow();
            if (!pending && zone.deadline!=0)
                pending=layout.postDelayed(this,zone.deadline-now);
            return true;
        }

        @Override public void run() {
            pending=false;
            if (zone.deadline==0) return;
            try {
                if (!layout.isAttachedToWindow() || layout.getParent()!=parent ||
                        getObjectField(layout,"mSession")!=session || getBooleanField(layout,"mHasDropped") ||
                        getObjectField(layout,"mCurrentTarget")!=current ||
                        getBooleanField(layout,"mIsOverBubblesDropZone") ||
                        (!showing && layout.getAlpha()!=1)) return;
                long now=SystemClock.uptimeMillis();
                if (zone.settle(now)) {
                    show(zone.active);
                    if (showing) preview.follow();
                } else if (zone.deadline>now) pending=layout.postDelayed(this,zone.deadline-now);
            } catch (Throwable failure) {
                zone.cancel();
                try { cancel(); } catch (Throwable ignored) {}
                preview.release();
                ShellEntry.report(failure);
            }
        }

        void cancel() {
            if (pending) layout.removeCallbacks(this);
            pending=false;
            show(false);
        }

        void show(boolean visible) {
            if (showing==visible) return;
            showing=visible;
            if (visible) {
                preview.show();
                layout.setAlpha(0);
            } else {
                if (layout.getAlpha()==0) layout.setAlpha(1);
                preview.hide();
            }
        }

        @SuppressWarnings("unchecked")
        Dispatch drop(Object original,Class<?> type) {
            if ((!showing && (zone.deadline==0 || layout.getAlpha()!=1)) ||
                    original==null || !zone.take(getObjectField(policy,"mSession")==session,
                    current==original,layout.getWidth(),layout.getHeight())) return null;
            ArrayList<Object> targets=(ArrayList<Object>)getObjectField(policy,"mTargets");
            if (!targets.contains(original) || getObjectField(policy,"mFullscreenStarter")!=starter) return null;
            preview.alignLaunch();
            Rect bounds=new Rect(zone.x,zone.y,zone.x+zone.width,zone.y+zone.height);
            // Type 0 selects Shell's non-split starter. The real target remains
            // intact and the transient routing entry lives for this call only.
            Object route=newInstance(type,0,new Rect(bounds),new Rect(bounds));
            return new Dispatch(starter,intent,Thread.currentThread(),bounds,targets,original,route);
        }
    }
}
