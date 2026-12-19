package dev.e7g.padflow;

import android.view.MotionEvent;
import android.view.PointerIcon;

/** All coordinates are local to the input host, already unscaled by Android. */
final class GripPointer {
    private GripPointer() {}

    static Motion.Grip hit(Motion m,Motion.Mode visual,boolean lower,int w,int h,
                           int corner,int middle,int barHeight,float x,float y) {
        if (visual==null || !(x>=0 && y>=0 && x<w && y<h)) return null;
        if (!lower) return visual==Motion.Mode.MINI ? m.compactGrip(x/w,y/h) : Motion.Grip.MOVE;
        if (visual!=Motion.Mode.NORMAL) return null;
        // Same half-open rectangles as the footer's WindowlessWindowManager region.
        if (x<corner) return Motion.Grip.LEFT;
        if (x>=w-corner) return Motion.Grip.RIGHT;
        return x>=w/2-middle && x<w/2+middle && y>=h-barHeight ? Motion.Grip.BAR : null;
    }

    // A snap may move the footer out from under a stationary mouse. Android
    // can resolve the last hover using pre-layout local coordinates until
    // the next mouse movement. Only project that last point, never a DOWN.
    static Motion.Grip landing(Motion m,int corner,int middle,int barHeight,int height,
                               float rawX,float rawY) {
        if (m.mode!=Motion.Mode.NORMAL) return null;
        return hit(m,m.mode,true,Math.round(m.finalWidth()),height,corner,middle,barHeight,
                rawX-Math.round(m.finalX()),rawY-Math.round(m.finalY())-Math.round(m.finalHeight())+height);
    }

    static int icon(Motion.Grip grip,Motion.Mode visual) {
        if (grip==Motion.Grip.LEFT) return PointerIcon.TYPE_TOP_RIGHT_DIAGONAL_DOUBLE_ARROW;
        if (grip==Motion.Grip.RIGHT) return PointerIcon.TYPE_TOP_LEFT_DIAGONAL_DOUBLE_ARROW;
        if (grip==Motion.Grip.BAR) return PointerIcon.TYPE_VERTICAL_DOUBLE_ARROW;
        if (grip==Motion.Grip.MOVE) return visual==Motion.Mode.NORMAL ?
                PointerIcon.TYPE_GRAB : PointerIcon.TYPE_HAND;
        return PointerIcon.TYPE_DEFAULT;
    }

    // Some synthetic primary taps arrive with no button bits.
    static boolean primary(boolean mouse,int buttons) {
        return !mouse || buttons==0 || buttons==MotionEvent.BUTTON_PRIMARY;
    }

    static float hoverOffset(float pos,int span,int limit) {
        if (span<=0 || !Float.isFinite(pos)) return 0;
        return Math.max(-1,Math.min(1,pos*2/span-1))*limit;
    }
}
