package dev.e7g.padflow;

/** Menu bounds in visible pixels, before undoing the parent task scale. */
final class CaptionPlan {
    enum Choice { FULL, MINI, FIRST, LAST, NEW, CLOSE, SMALL }
    final boolean fullscreen;
    final int width,height,top;
    final float left;
    final SplitTarget split;
    final InstanceTarget instance;
    final HostProfile.PhoneTitle title;

    private CaptionPlan(float span,int width,int height,int top,SplitTarget split,InstanceTarget instance,
                        boolean fullscreen,HostProfile.PhoneTitle title) {
        this.title=title;
        this.fullscreen=fullscreen;
        this.split=split;
        this.instance=instance;
        this.width=width;
        this.height=height;
        this.top=top;
        left=(span-width)*.5f;
    }

    static CaptionPlan fit(float span,float visible,float density) {
        return fit(span,visible,density,null);
    }

    static CaptionPlan fit(float span,float visible,float density,SplitTarget split) {
        return fit(span,visible,density,split,null);
    }

    static CaptionPlan fit(float span,float visible,float density,SplitTarget split,InstanceTarget instance) {
        return fit(span,visible,density,split,instance,null);
    }

    static CaptionPlan fit(float span,float visible,float density,SplitTarget split,InstanceTarget instance,
                           HostProfile.PhoneTitle title) {
        if (!(density>0 && Float.isFinite(density) && span>0 && Float.isFinite(span)
                && visible>0 && Float.isFinite(visible))) return null;
        int inset=Math.round(6*density);
        int top=title==null ? Math.round(26*density) : title.row()+Math.round(2*density);
        int available=(int)span-2*inset;
        int min=(int)Math.ceil(48*density);
        if (available<5*min) split=null;
        if (available<(split==null?4:6)*min) instance=null;
        int desired=(split==null?216:320)+(instance==null?0:64);
        int w=Math.min(Math.round(desired*density),available);
        int h=Math.min(Math.round(68*density),(int)visible-top-Math.round(32*density));
        if (w<Math.ceil(144*density) || h<Math.ceil(48*density)) return null;
        return new CaptionPlan(span,w,h,top,split,instance,false,title);
    }

    static CaptionPlan fromBar(int span,int visible,float density,int bar,SplitTarget split) {
        if (span<=0 || visible<=0 || bar<=0 || bar>=visible || !(density>0) ||
                !Float.isFinite(density) || density>10) return null;
        int available=span-2*Math.round(6*density);
        int min=(int)Math.ceil(48*density);
        if (split!=null && (split.route!=SplitTarget.Route.SELECT || available<4*min)) split=null;
        int w=Math.min(available,Math.round((split==null?152:288)*density));
        int top=bar+Math.round(6*density);
        int h=Math.round(68*density);
        if (min<1 || w<min*2 || h<min || visible-bar<Math.round(106*density)) return null;
        return new CaptionPlan(span,w,h,top,split,null,true,null);
    }

    /** Cancel rather than slide between controls, especially into close. */
    static final class Press {
        private int origin=-1;
        private float x,y;
        private boolean tracking;
        private float touchY;

        void begin(int index,float x,float y,float rawY) {
            down(index,x,y);
            touchY=rawY;
            tracking=Float.isFinite(rawY);
        }
        boolean tracking() { return tracking; }
        boolean clickable() { return origin>=0; }

        // Leaving the original button cancels its click, not the independent
        // downward dismissal gesture. Never retarget to another button.
        boolean swipe(float rawY,float density) {
            return tracking && Float.isFinite(rawY) && rawY-touchY>(int)(30*density);
        }
        void down(int index,float x,float y) {
            this.x=x; this.y=y;
            origin=index;
        }
        boolean within(int index,float x,float y,float slop) {
            float dx=x-this.x,dy=y-this.y;
            if (index!=origin || !(dx*dx+dy*dy<=slop*slop)) origin=-1;
            return origin>=0;
        }
        void cancel() { origin=-1; tracking=false; }
    }
}
