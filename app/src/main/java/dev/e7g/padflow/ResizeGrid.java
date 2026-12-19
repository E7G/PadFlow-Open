package dev.e7g.padflow;

/** Per-task working set. The preview tracks the pointer, only the landing
 * rect is quantized. Never ask WM to relayout an app on a MOVE. */
final class ResizeGrid {
    private final int unit;
    private final float overpull;
    final RatioLevels levels;
    private float minW,minH,maxW,maxH,miniW,miniCut;
    float width,height,landWidth,landHeight;
    private float sentWidth,sentHeight;
    private boolean plain;
    boolean mini;

    ResizeGrid(float density) {
        levels=new RatioLevels(density);
        unit=Math.max(1,Math.round(20*density));
        overpull=32*density;
    }

    boolean prepare(float w,float h,float mw,float mh,float roomX,float roomY,float miniScale,
                    float shortSide) {
        sentWidth=sentHeight=0;
        plain=false;
        // Conservative clover aspect envelope; never override a locked layout
        // or start a grid that cannot represent the current task.
        if (w<mw || h<mh || w>roomX || h>roomY || w>2*h || h>2*w) return false;
        minW=mw;
        minH=Math.max(mh,mw*.5f);
        maxW=roomX;
        maxH=Math.min(roomY,roomX*2);
        levels.prepare(shortSide,minW,minH,maxW,maxH);
        miniW=w*miniScale;
        float miniH=h*miniScale;
        miniCut=miniH+Math.max(0,minH-miniH)/4.36f;
        return true;
    }

    float snap(float raw,float low,float high,float original) {
        // Preserve an off-grid untouched axis (also small hand jitter).
        if (original>=low && original<=high && Math.abs(original-raw)<unit*.4f) return original;
        float value=Math.max(low,Math.min(high,raw));
        float rem=value%unit;
        float dest=value-rem+(rem>unit*.5f ? unit : 0);
        if (dest<low) dest+=unit;
        if (dest>high) dest-=unit;
        // A narrow range between the task minimum and an inset may contain no grid point.
        return dest<low || dest>high ? value : dest;
    }

    private float preview(float raw,float low,float high,float start) {
        float bound=Math.max(Math.min(start,low),Math.min(Math.max(start,high),raw));
        if (bound==raw) return raw;
        float range=Math.max(1,bound);
        float u=Math.min(1,Math.abs(raw-bound)/range);
        float pull=.5f*range*u*(1-u+u*u/3);
        float used=Math.max(0,Math.max(low-start,start-high));
        return bound+Math.copySign(Math.min(pull,Math.max(0,overpull-used)),raw-bound);
    }

    void drag(float rawW,float rawH,float startW,float startH,float w,float h) {
        mini=rawH<=miniCut && rawW<=miniW;
        height=preview(rawH,miniCut,maxH,startH);
        width=preview(rawW,Math.max(Math.min(minW,miniW),height*.5f),
                Math.min(maxW,height*2),startW);
        plain=false;
        if (levels.resolve(rawW,rawH,rawW-startW,rawH-startH,mini)) {
            landHeight=levels.height;
            landWidth=levels.width;
            return;
        }
        landHeight=snap(rawH,minH,maxH,h);
        landWidth=snap(rawW,Math.max(minW,landHeight*.5f),Math.min(maxW,landHeight*2),w);
        plain=!mini && width==rawW && height==rawH && width>=minW && height>=minH;
    }

    void submitted() {
        sentWidth=plain ? width : 0;
        sentHeight=plain ? height : 0;
    }

    // UP can cross the snap line between two submissions. Keep the actual UP
    // target, but don't replay unseen travel away from it on the next frame.
    // Only shorten the last half-cell; never suppress elastic or ratio motion.
    private float departure(float sent,float finger,float target) {
        if (!plain || sent<=0 || Math.abs(finger-target)>unit*.5f ||
                Math.abs(sent-target)>unit*.5f) return finger;
        return Math.max(Math.min(sent,target),Math.min(Math.max(sent,target),finger));
    }

    float releaseWidth() { return departure(sentWidth,width,landWidth); }
    float releaseHeight() { return departure(sentHeight,height,landHeight); }
}
