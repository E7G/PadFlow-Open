package dev.e7g.padflow;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Trace;

/** Shared fullscreen and freeform glyph. No sampling of task pixels. */
final class CaptionDots {
    private CaptionDots() {}

    static int radius(float density) { return Math.max(1,Math.round(2*density)); }
    static int alpha(boolean focus,boolean active) { return active ? 255 : focus ? 166 : 77; }

    // Keep the last published value, not the unsampled mathematical
    // curve. Reversing focus must not flash an intermediate endpoint.
    static final class Fade {
        private int from,value=255,to=255,count;
        private long start,duration,last;

        int value() { return value; }
        boolean moving() { return value!=to; }

        void reset(int target) {
            from=value=to=target;
            count=0;
        }

        void aim(int target,long now,float scale) {
            if (target==255 || !(scale>0) || !Float.isFinite(scale)) {
                reset(target);
                return;
            }
            if (to==target) return;
            from=value;
            to=target;
            count=0;
            start=last=now;
            duration=Math.max(1,Math.round(200_000_000d*Math.min(10f,scale)));
        }

        void step(long frame) {
            if (!moving() || frame<=last) return;
            last=frame;
            long elapsed=frame-start;
            if (elapsed>=duration) reset(to);
            else if (++count%4==0)
                value=from+(int)Math.round((to-from)*Math.sin(.5*Math.PI*elapsed/duration));
        }

        float opacity(float visibility) { return visibility*(value/255f); }
    }

    // A transparent status bar is not a reliable indication of light content.
    static int backdrop(int status,int background,boolean night) {
        if ((status>>>24)==255) return status;
        if ((background>>>24)==255) return background;
        return night ? 0xff000000 : 0xffffffff;
    }

    static void draw(Canvas c,Paint ink,float cx,float cy,float density,boolean light,
                     boolean focus,boolean active,boolean bar) {
        int a=alpha(focus,active);
        paint(c,ink,cx,cy,density,light,a);
        trace(bar,light,a);
    }

    static void paint(Canvas c,Paint ink,float cx,float cy,float density,boolean light,int a) {
        int r=radius(density);
        int rgb=light ? 0xffffff : 0;
        // A narrow contrast rim keeps the handle legible on custom backgrounds
        // without a permanent pill covering the app's toolbar.
        float rim=Math.max(1f,density*.55f);
        ink.setStyle(Paint.Style.STROKE);
        ink.setStrokeWidth(rim);
        ink.setColor((a/2<<24)|(rgb^0xffffff));
        circles(c,ink,cx,cy,r+rim*.5f,4*r);
        ink.setStyle(Paint.Style.FILL);
        ink.setColor((a<<24)|rgb);
        circles(c,ink,cx,cy,r,4*r);
    }

    static void trace(boolean bar,boolean light,int a) {
        if (Trace.isEnabled()) {
            Trace.setCounter(bar ? "PadFlow.status.dots" : "PadFlow.window.dots",light ? a : -a);
        }
    }

    private static void circles(Canvas c,Paint ink,float x,float y,float r,int pitch) {
        c.drawCircle(x,y,r,ink);
        c.drawCircle(x-pitch,y,r,ink);
        c.drawCircle(x+pitch,y,r,ink);
    }
}
