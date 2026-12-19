package dev.e7g.padflow;

import android.animation.ValueAnimator;
import android.app.ActivityManager.RunningTaskInfo;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.hardware.HardwareBuffer;
import android.os.Handler;
import android.view.SurfaceControl;
import java.lang.ref.WeakReference;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import static de.robv.android.xposed.XposedHelpers.getObjectField;
import static de.robv.android.xposed.XposedHelpers.callMethod;

/** Solid color and one inputless glyph. Never capture app pixels or blur the display. */
final class ResizeVeil {
    private static final int TILE=8;
    private static final ThreadPoolExecutor loader=new ThreadPoolExecutor(0,1,10,TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(),r->new Thread(r,"PadFlowIcon"));
    private final VeilPose pose=new VeilPose();
    private final BadgePose badge=new BadgePose();
    private ComponentName owner;
    private int user,night;
    private volatile int generation;
    private Layers layers;
    private boolean visible;
    private Draw draw;

    // The bounds-change transaction travels with WM's resize. Touch only our
    // own inert tint's existing layer order, never apply a task transform here.
    // This is a commit signal, not a screenshot or a promise of presentation.
    SurfaceControl.Transaction watch(Handler shell,Runnable redraw) {
        if (!visible || layers==null || pose.alpha!=1 || !ValueAnimator.areAnimatorsEnabled()) return null;
        dismissDraw();
        Draw next=new Draw(shell,redraw);
        WeakReference<Draw> ref=new WeakReference<>(next);
        SurfaceControl.Transaction tx=new SurfaceControl.Transaction();
        try {
            tx.setLayer(layers.base,999_998);
            tx.addTransactionCommittedListener(shell::post,()->{
                Draw d=ref.get();
                if (d!=null) d.finish(true,false);
            });
            if (!shell.postDelayed(next,VeilPose.DRAW_TIMEOUT_MS)) { tx.close(); return null; }
            pose.watch(draw=next);
            return tx;
        } catch (RuntimeException | LinkageError unsupported) {
            tx.close();
            return null;
        }
    }

    private final class Draw implements Runnable {
        final Handler shell;
        final Runnable redraw;
        final long start=System.nanoTime();
        Draw(Handler shell,Runnable redraw) { this.shell=shell; this.redraw=redraw; }
        @Override public void run() { finish(false,true); }

        void finish(boolean committed,boolean timeout) {
            if (draw!=this) return;
            dismissDraw();
            long now=System.nanoTime();
            boolean resume=pose.signal(this,now,ValueAnimator.areAnimatorsEnabled(),committed);
            if (android.util.Log.isLoggable("PadFlowPlace",android.util.Log.DEBUG))
                android.util.Log.d("PadFlowPlace","drawMs="+(now-start)/1_000_000+
                        " timeout="+timeout+" committed="+committed+" resume="+resume);
            if (resume) redraw.run();
        }
    }

    private void dismissDraw() {
        if (draw==null) return;
        draw.shell.removeCallbacks(draw);
        draw=null;
    }

    void interruptDraw() {
        if (draw!=null) draw.finish(false,false);
    }

    void bind(Context context,RunningTaskInfo info,int uid,Handler shell,SurfaceControl task,Runnable ready) {
        ComponentName name=info.topActivity;
        int theme=context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        if (name!=null && name.equals(owner) && uid==user && night==theme) return;
        boolean refresh=badge.visible();
        release();
        if (refresh) ready.run();
        if (name==null) return;
        int ticket=generation;
        try {
            ActivityInfo top=(ActivityInfo)getObjectField(info,"topActivityInfo");
            if (top==null || !name.getPackageName().equals(top.packageName)) return;
            owner=name; user=uid; night=theme;
            int side=Math.max(1,Math.round(64*context.getResources().getDisplayMetrics().density));
            loader.execute(()->{
                if (ticket!=generation) return;
                Layers pair=new Layers(side);
                try {
                    pair.prepare(top.loadIcon(context.getPackageManager()),
                            theme==Configuration.UI_MODE_NIGHT_YES);
                    if (pair.icon==null) return;
                    if (shell.post(()->{
                        if (ticket!=generation || !task.isValid()) { pair.dispose(); return; }
                        // TaskWindow owns one immutable leash. Prepare hidden children
                        // before the gesture, not on the first distorted frame.
                        try { pair.attach(task); }
                        catch (RuntimeException | LinkageError unavailable) {
                            pair.dispose();
                            ShellEntry.report(unavailable);
                            return;
                        }
                        layers=pair;
                        ready.run();
                    })) return;
                } catch (Throwable unavailable) { ShellEntry.report(unavailable); }
                pair.dispose();
            });
        } catch (Throwable unavailable) { ShellEntry.report(unavailable); }
    }

    void layoutChanged(boolean resizeAck) {
        if (resizeAck && visible) pose.acknowledged(System.nanoTime(),ValueAnimator.areAnimatorsEnabled());
        else { dismissDraw(); pose.clear(); }
    }

    void captionOpened() { pose.captionOpened(); }
    void released(long now) { pose.released(now); }
    long wakeAt() { return pose.wakeAt(); }

    boolean visible() { return visible || badge.visible(); }
    boolean occluded() { return visible && pose.occluded(); }
    boolean hasGlyph() { return layers!=null; }
    boolean moving() { return pose.moving; }

    void paint(SurfaceControl.Transaction tx,Motion.Mode mode,float opacity,
               boolean resizing,boolean fullPull,float w,int h,float sx,float sy,long now) {
        if (layers==null) return;
        boolean normal=mode==Motion.Mode.NORMAL;
        if (!normal) pose.clear();
        // The same task-local glyph is either above the resize tint or
        // above the pin's grip. Never leave a second copy across a regrab.
        if (mode==Motion.Mode.TAB) {
            if (visible) hide(tx);
            int flags=badge.update(w,h,sx,sy,layers.side,opacity);
            if ((flags&BadgePose.SHOW)!=0)
                layers.showIcon(tx,true);
            if ((flags&BadgePose.PLACE)!=0)
                tx.setScale(layers.icon,badge.scaleX,badge.scaleY).setPosition(layers.icon,badge.x,badge.y);
            if ((flags&BadgePose.FADE)!=0) tx.setAlpha(layers.icon,badge.alpha);
            if ((flags&BadgePose.HIDE)!=0) tx.setVisibility(layers.icon,false);
            return;
        }
        if (badge.clear()!=0) tx.setVisibility(layers.icon,false);
        if (!visible && !resizing && !fullPull) return;
        if (normal && (fullPull || pose.pulling()))
            pose.fullTarget(fullPull,ValueAnimator.areAnimatorsEnabled(),now);
        if (normal && pose.step(w,h,sx,sy,layers.side,resizing,now)) {
            int changes=pose.writes(visible,w,h);
            if (!visible) {
                tx.setVisibility(layers.base,true);
                layers.showIcon(tx,false);
                visible=true;
            }
            if ((changes&VeilPose.TINT)!=0) layers.fitTint(tx,w,h);
            if ((changes&VeilPose.ICON)!=0)
                tx.setScale(layers.icon,pose.scaleX,pose.scaleY).setPosition(layers.icon,pose.x,pose.y);
            if ((changes&VeilPose.OPACITY)!=0)
                tx.setAlpha(layers.base,pose.alpha).setAlpha(layers.icon,pose.alpha);
        } else if (visible) hide(tx);
    }

    private void hide(SurfaceControl.Transaction tx) {
        tx.setVisibility(layers.base,false).setVisibility(layers.icon,false);
        badge.clear();
        visible=false;
    }

    void cancel() {
        dismissDraw();
        pose.clear();
        if (!visible()) return;
        try (SurfaceControl.Transaction tx=new SurfaceControl.Transaction()) {
            hide(tx);
            tx.apply();
        }
    }

    void release() {
        dismissDraw();
        generation++;
        owner=null;
        badge.clear();
        visible=false;
        pose.clear();
        if (layers!=null) { layers.dispose(); layers=null; }
    }

    private static final class Layers {
        final int side;
        SurfaceControl base,icon;
        boolean overTab;
        Rect colorCrop;
        Layers(int side) { this.side=side; }

        void attach(SurfaceControl task) {
            try (SurfaceControl.Transaction tx=new SurfaceControl.Transaction()) {
                tx.reparent(base,task).setLayer(base,999_998).setVisibility(base,false);
                tx.reparent(icon,task).setLayer(icon,999_999).setVisibility(icon,false);
                tx.apply();
            }
        }

        void showIcon(SurfaceControl.Transaction tx,boolean tab) {
            if (overTab!=tab) {
                tx.setLayer(icon,tab ? 1_000_002 : 999_999);
                overTab=tab;
            }
            tx.setVisibility(icon,true);
        }

        // Worker only. Neither surface is attached to a task until Shell has
        // rechecked ownership. Only read the icon raster to select the tint.
        void prepare(Drawable badge,boolean dark) {
            Bitmap glyph=Bitmap.createBitmap(side,side,Bitmap.Config.ARGB_8888);
            badge.setBounds(0,0,side,side);
            badge.draw(new Canvas(glyph));
            int red=0,green=0,blue=0,n=0;
            for (int y=2;y<side;y+=5) for (int x=2;x<side;x+=5) {
                int c=glyph.getPixel(x,y);
                if (Color.alpha(c)<128) continue;
                red+=Color.red(c); green+=Color.green(c); blue+=Color.blue(c); n++;
            }
            if (n==0) return;
            int bias=dark ? 24 : 204;
            int color=Color.rgb(bias+red/(5*n),bias+green/(5*n),bias+blue/(5*n));
            try (SurfaceControl.Transaction tx=new SurfaceControl.Transaction()) {
                base=tint(color,tx);
                icon=buffer("PadFlow/resize-icon",glyph,tx);
                tx.apply();
            }
        }

        // No sampled texture for a flat fill. Resolve optional Shell APIs
        // only on the worker; fall back to the old tile on other builds.
        private SurfaceControl tint(int color,SurfaceControl.Transaction tx) {
            final String name="PadFlow/resize-tint";
            SurfaceControl sc=null;
            try {
                SurfaceControl.Builder b=new SurfaceControl.Builder().setName(name);
                callMethod(b,"setColorLayer");
                sc=b.build();
                callMethod(tx,"setColor",sc,new float[]{
                        Color.red(color)/255f,Color.green(color)/255f,Color.blue(color)/255f});
                tx.setVisibility(sc,false);
                colorCrop=new Rect();
                return sc;
            } catch (Throwable unavailable) {
                if (sc!=null) sc.release();
                if (unavailable instanceof VirtualMachineError fatal) throw fatal;
                Bitmap tile=Bitmap.createBitmap(TILE,TILE,Bitmap.Config.ARGB_8888);
                tile.eraseColor(color);
                return buffer(name,tile,tx);
            }
        }

        void fitTint(SurfaceControl.Transaction tx,float w,int h) {
            if (colorCrop==null) tx.setScale(base,w/TILE,(float)h/TILE);
            else {
                colorCrop.set(0,0,Math.round(w),h);
                tx.setCrop(base,colorCrop);
            }
        }

        private static SurfaceControl buffer(String name,Bitmap pixels,SurfaceControl.Transaction tx) {
            Bitmap gpu=pixels.copy(Bitmap.Config.HARDWARE,false);
            try (HardwareBuffer buffer=gpu.getHardwareBuffer()) {
                SurfaceControl sc=new SurfaceControl.Builder().setName(name)
                        .setBufferSize(pixels.getWidth(),pixels.getHeight()).build();
                try {
                    tx.setBuffer(sc,buffer).setVisibility(sc,false);
                    return sc;
                } catch (Throwable failure) { sc.release(); throw failure; }
            }
        }

        void dispose() {
            try (SurfaceControl.Transaction tx=new SurfaceControl.Transaction()) {
                if (base!=null) tx.reparent(base,null);
                if (icon!=null) tx.reparent(icon,null);
                tx.apply();
            } catch (Throwable unavailable) { ShellEntry.report(unavailable); }
            finally {
                if (base!=null) base.release();
                if (icon!=null) icon.release();
            }
        }
    }
}
