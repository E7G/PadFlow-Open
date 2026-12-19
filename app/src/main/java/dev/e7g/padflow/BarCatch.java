package dev.e7g.padflow;

/** Residual from the last drawn pose to the landing pose on a bottom-grip
 * takeover. Dragging back must not resurrect the interrupted animation. */
final class BarCatch {
    boolean active,commit;
    float x,y,scale,extra;
    private float progress;

    void hold(boolean commit,float x,float y,float scale,float extra) {
        this.commit=commit;
        this.x=x; this.y=y;
        this.scale=scale; this.extra=extra;
        active=true;
        progress=0;
    }

    float weight(float dx,float dy,float density) {
        float travel=Math.max(Math.abs(dx),Math.abs(dy));
        progress=Math.max(progress,Math.min(1,travel/(64*density)));
        return 1-progress*progress*(3-2*progress);
    }

    void clear() { active=commit=false; }
}
