package dev.e7g.padflow;

/** Visible task geometry for a bottom caption pull. Distances are display pixels. */
final class BottomPull {
    float x,y,scale;

    static float damp(float delta,float range) {
        if (!(range>0)) return 0;
        float u=Math.min(1,Math.abs(delta)/range);
        return Math.copySign(range*u*(1-u+u*u/3),delta);
    }

    void resolve(float left,float top,float w,float h,float zoom,float mini,
                 float displayWidth,float displayHeight,float dx,float dy) {
        float across=damp(Math.round(dx),displayWidth*.5f);
        int distance=Math.round(dy);
        float cx=left+w*zoom*.5f,cy=top+h*zoom*.5f;
        if (distance<0) {
            float pull=progress(distance,displayHeight);
            float weight=(1+pull)*.5f;
            cx+=across*weight*weight;
            cy-=400*pull;
            scale=Math.max(mini,zoom*(1-pull));
        } else if (distance>0) {
            // The normalized input to both frictionPer calls is negative
            // on a downward drag. Both stay on the linear branch.
            float stretch=damp(distance/Math.max(1,top+h*zoom),1)*.25f;
            cx+=across*.25f;
            cy*=1+stretch;
            scale=zoom*(1+stretch);
        } else {
            x=left; y=top; scale=zoom;
            return;
        }
        x=cx-w*scale*.5f;
        y=cy-h*scale*.5f;
    }

    static boolean vertical(float dx,float dy) {
        return Math.abs(dy)>Math.abs(dx)*1.25f;
    }

    static float progress(int distance,float height) {
        return 2*damp(-(float)distance,height)/Math.max(1,height);
    }

    static boolean full(boolean wide,float bottom,float downY,int distance,float density) {
        float travel=Math.min(wide ? 25 : 300,Math.max(24*density,(bottom-downY)*.75f));
        return distance>travel;
    }
}
