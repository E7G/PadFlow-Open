package dev.e7g.padflow;

/** Icon transform within the task leash. A pin changes both axes, but the
 * glyph must stay square. Moving the whole tab needs no child transaction. */
final class BadgePose {
    static final int SHOW=1, PLACE=2, FADE=4, HIDE=8;
    float x,y,scaleX,scaleY,alpha;

    boolean visible() { return alpha>0; }

    int clear() {
        boolean was=visible();
        alpha=0;
        return was ? HIDE : 0;
    }

    int update(float w,float h,float sx,float sy,int side,float opacity) {
        if (!(w>0 && h>0 && sx>0 && sy>0 && side>0 && opacity>0 &&
                Float.isFinite(w*sx+h*sy+opacity))) return clear();
        float pixels=Math.min(side,Math.min(w*sx,h*sy))*(56f/64);
        float ax=(pixels/side)/sx,ay=(pixels/side)/sy;
        float left=(w-side*ax)*.5f,top=(h-side*ay)*.5f;
        if (!(pixels>0) || !Float.isFinite(left+top+ax+ay)) return clear();
        int flags=visible() ? 0 : SHOW|PLACE;
        if (x!=left || y!=top || scaleX!=ax || scaleY!=ay) flags|=PLACE;
        opacity=Math.min(1,opacity);
        if (alpha!=opacity) flags|=FADE;
        x=left; y=top; scaleX=ax; scaleY=ay; alpha=opacity;
        return flags;
    }
}
