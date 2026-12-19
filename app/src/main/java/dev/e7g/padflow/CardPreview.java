package dev.e7g.padflow;

/** Display geometry of the thumbnail, not the enclosing TaskView with its icon row. */
final class CardPreview {
    float left,top,width,height,zoom,x,y,dx,dy;
    final DockCrop crop=new DockCrop();
    private float ax,ay,compact,density;

    boolean begin(CardPull pull,float d,float l,float t,float w,float h,float downX,float downY) {
        if (!Float.isFinite(l+t+w+h+downX+downY+d) || w<=0 || h<=0 || d<=0 ||
                downX<l || downX>l+w || downY<t || downY>t+h) return false;
        left=x=l; top=y=t; width=w; height=h; density=d;
        zoom=1; dx=dy=0;
        crop.set(pull.width,pull.height,d,w,h,1,0);
        ax=(downX-l)/w; ay=(downY-t)/h;
        compact=LiftDock.scale(pull.width,pull.height,d,w,h);
        return true;
    }

    // Convert a screen-space correction vector to parent space only after
    // clamping. The card and its optional live surface share this same pose.
    void project(CardPull pull,float fx,float fy) {
        float progress=Math.max(0,Math.min(1,(1-pull.scale)/.38f));
        float edge=Math.min(fx,pull.width-fx);
        float enter=DockCrop.approach(edge,fy,pull.radius);
        float free=Math.max(compact,.62f);
        // Keep the same visible grip even on UP. The corner is the end of
        // CardFlight, not a new pose to substitute for the last input sample.
        float base=1+progress*(free+(compact-free)*enter-1);
        crop.set(pull.width,pull.height,density,width,height,base,enter*progress);
        zoom=crop.zoom;
        float w=crop.width,h=crop.height;
        float heldX=fx-ax*w,heldY=fy-ay*h;
        float clampedX=LiftDock.grip(fx,ax,w,pull.width);
        float clampedY=LiftDock.grip(fy,ay,h,pull.height);
        x=heldX+(clampedX-heldX)*progress;
        y=heldY+(clampedY-heldY)*progress;
        x-=crop.pad;
        dx=x-(fx-ax*width*zoom); dy=y-(fy-ay*height*zoom);
    }

    float screenX(float fraction) { return left+(x-left)*fraction; }
    float screenY(float fraction) { return top+(y-top)*fraction; }
    float scale(float fraction) { return 1+(zoom-1)*fraction; }
}
