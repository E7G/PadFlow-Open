package dev.e7g.padflow;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Trace;

/** Shared fullscreen and freeform glyph. No sampling of task pixels. */
final class CaptionDots {
    private CaptionDots() {}

    static int radius(float density) { return Math.max(1,Math.round(2*density)); }
    static int alpha(boolean focus,boolean active) { return active ? 255 : focus ? 166 : 77; }

    // A transparent status bar is not a reliable indication of light content.
    static int backdrop(int status,int background,boolean night) {
        if ((status>>>24)==255) return status;
        if ((background>>>24)==255) return background;
        return night ? 0xff000000 : 0xffffffff;
    }

    static void draw(Canvas c,Paint ink,float cx,float cy,float density,boolean light,
                     boolean focus,boolean active,boolean bar) {
        int r=radius(density),a=alpha(focus,active);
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
