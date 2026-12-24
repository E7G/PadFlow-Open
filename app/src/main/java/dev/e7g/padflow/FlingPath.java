package dev.e7g.padflow;

/** One reusable release calculation per task. All inputs in display px and px/s.
 * Edge classification and the final badge position use different friction. */
final class FlingPath {
    private final int corner,outer,side,stop;
    boolean slow,pin,right,exit;
    float dx,dy,tabY;

    FlingPath(float density) {
        // Base dimensions in piano's OS4 WM Shell resources, rounded like
        // getDimensionPixelSize. The mini outer and pin-edge insets are zero.
        corner=Math.round(163.269989f*density);
        outer=Math.round(145.449982f*density);
        side=Math.round(145.449982f*density);
        stop=Math.round(363.632812f*density);
    }

    void resolve(float x,float y,float vx,float vy,float width,float height,boolean mini) {
        slow=pin=right=exit=false;
        dx=dy=tabY=0;
        if (!Float.isFinite(x) || !Float.isFinite(y) || !Float.isFinite(vx) ||
                !Float.isFinite(vy) || !(width>0 && height>0)) return;
        dx=vx/(4.2f*1.2f);
        dy=vy/(4.2f*1.2f);
        float px=x+dx,py=y+dy;
        slow=vx*vx+vy*vy<stop*stop;
        float ax=Math.abs(vx),ay=Math.abs(vy);
        if (mini) {
            pin=(ax>ay && outside(x,y,px,py,width,height,0)) ||
                    (slow && (x<0 || x>width));
            // A compact title/bar pass must not be interpreted as the
            // upward-dismiss gesture. A diagonal final sample from the
            // horizontal strip should keep the mini in place.
            exit=!pin && py<100 && vy< -1500 && ay>ax*1.15f;
        } else if (!slow) {
            // Compare the ray and the corner without dividing by a zero
            // velocity or a zero distance when released on a display edge.
            float toSide=vx<0 ? x : width-x;
            float toEnd=vy<0 ? y : height-y;
            boolean sideFirst=ax>0 && ax*toEnd>=ay*toSide;
            pin=outside(x,y,px,py,width,height,outer) ||
                    (sideFirst && (px<side || px>width-side));
        }
        if (!pin) return;
        float friction=4.2f*(mini ? 1 : 3);
        float tx=x+vx/friction, ty=y+vy/friction;
        right=tx>width*.5f;
        // Project onto the side in the direction of travel, not the
        // center of the window. Only the final placement is inset-clamped.
        if (mini && slow) tabY=y;
        else if (vx==0) tabY=ty;
        // Cancel the common friction term before division. Subtracting
        // nearly equal projected coordinates amplifies rounding near vertical.
        else tabY=(float)(y+(double)vy/vx*(vx>0 ? width-x : -x));
    }

    private boolean outside(float x,float y,float px,float py,float w,float h,int margin) {
        if (px>=-margin && px<=w+margin && py>=-margin && py<=h+margin) return false;
        if (py>=0 && py<=h) return true;
        float crossing=x;
        if (py!=y) crossing+=((py<0 ? 0 : h)-y)*((px-x)/(py-y));
        return crossing<corner || crossing>w-corner;
    }
}
