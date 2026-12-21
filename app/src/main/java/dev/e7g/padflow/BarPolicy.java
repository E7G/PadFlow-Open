package dev.e7g.padflow;

/** Only the narrow centre of the built-in display's real status bar.
 * Capture the focus generation at press, never pick a new task on UP. */
final class BarPolicy {
    private Object origin;
    private long down;
    private float x,y;

    static boolean fits(int display,int bar,int centre,float density,boolean cutout) {
        if (cutout || !(density>0 && density<=10)) return false;
        return display>=320*density && bar>=16*density && bar<=48*density &&
                Math.abs(centre-display*.5f)<=2*density;
    }

    // The clover portrait handler extends the thumbnail above the top
    // of the display even for bottom selection. Mirror only that geometry
    // for a live lower pull; leave every other launcher entry unchanged.
    static boolean mirrorBottom(int displayWidth,int displayHeight,float density,
                                float x,float y,float w,float h,int l,int t,int r,int b) {
        return displayWidth>0 && displayHeight>displayWidth && density>0 && density<=10 &&
                w==DockCrop.taskWidth(displayWidth,density) &&
                h==DockCrop.taskHeight(displayHeight,density) &&
                x>=0 && x+w<=displayWidth && y>=0 && y+h<=displayHeight &&
                y+h*.5f>displayHeight*.5f && l>=0 && l<displayWidth/4 &&
                r==displayWidth-l && t<0 && t>=-displayHeight && b>0 && b<displayHeight/5;
    }

    void begin(Object current,long time,float x,float y) {
        origin=current;
        down=time;
        this.x=x; this.y=y;
    }

    void cancel() { origin=null; }

    // A hold reserves just this dot stream. A direct swipe still belongs
    // to the shade; a stationary release remains an ordinary menu tap.
    static final class Pull {
        static final int HOLD=270, LIMIT=5000;
        final int rotation,width,height,left,top,right,bottom;
        private final float density,grabX,grabY;
        private final int slop,screenHeight;
        private final long down;
        private long last;
        private boolean cancelled;
        boolean moved,ready;
        private boolean shown,reached;
        private int shownX,shownY;
        private ReleaseVelocity speed;
        SplitTarget split;
        int zone=Motion.FREE;
        private int candidate=Motion.FREE;
        private boolean departed;
        long due;

        void route(SplitTarget target) {
            if (target==null || target.route!=SplitTarget.Route.SELECT || moved) return;
            split=target;
            speed=new ReleaseVelocity();
            speed.sample(down,grabX,grabY);
        }

        private int edge(float px,float py) {
            if (!ready) return Motion.FREE;
            if (split.axis==SplitTarget.Axis.HORIZONTAL) {
                int w=right-left;
                if (px<left+Math.round(w*(zone==TitleDrop.LEFT ? .14f : .044f))) return TitleDrop.LEFT;
                if (px>=right-Math.round(w*(zone==TitleDrop.RIGHT ? .14f : .044f))) return TitleDrop.RIGHT;
            } else {
                // DOWN is already at the top. Only a deliberate return
                // from the middle of the display can select the upper half.
                int h=bottom-top;
                if (py>=top+h*.22f) departed=true;
                if (departed && py<top+h*(zone==TitleDrop.TOP ? .16f : .10f)) return TitleDrop.TOP;
                if (py>=bottom-h*.22f) return TitleDrop.BOTTOM;
            }
            return Motion.FREE;
        }

        private void select(int next) {
            if (zone!=next) shown=false; // never drop into an unseen half
            zone=next;
        }

        private void updateEdge(long time,float px,float py) {
            boolean fast=speed.fastDrag(time,Math.round(px),Math.round(py),1000);
            int next=edge(px,py);
            if (next!=candidate) {
                candidate=next;
                due=0;
            }
            if (next!=Motion.FREE && next!=zone && fast) {
                select(Motion.FREE);
                // A stationary finger after a fling generates no more MOVE.
                if (due==0) due=time+96;
            } else {
                select(next);
                due=0;
            }
        }

        boolean settle(long now) {
            if (due==0 || now<due || cancelled || !ready || now-down>LIMIT) return false;
            due=0;
            select(candidate);
            return true;
        }

        void submitted() {
            shown=ready;
            shownX=x; shownY=y;
        }

        // INPUT resampling can put the last visible MOVE a few pixels
        // ahead of a stationary UP. Match the displayed outline, but do
        // not suppress a genuine last movement or accept an unseen drop.
        boolean finish() {
            if (!ready || !shown || cancelled || due!=0) return false;
            shown=false;
            int tolerance=Math.min(slop,Math.round(4*density));
            if (Math.abs(x-shownX)<=tolerance && Math.abs(y-shownY)<=tolerance) {
                x=shownX;
                y=shownY;
            }
            return true;
        }
        int x,y;

        Pull(int rotation,int sw,int sh,float d,int l,int t,int r,int b,
             float px,float py,int slop,long down) {
            this.rotation=rotation;
            screenHeight=sh;
            width=DockCrop.taskWidth(sw,d);
            height=DockCrop.taskHeight(sh,d);
            left=l; top=t; right=r; bottom=b;
            density=d; grabX=px; grabY=py; this.slop=slop;
            this.down=last=down;
            cancelled=rotation<0 || rotation>3 || !(d>0 && d<=10) ||
                    width<1 || height<1 || slop<0 || down<0 ||
                    l<0 || t<0 || r>sw || b>sh || r-l<width || b-t<height ||
                    !(px>=l && px<r && py>=0 && py<t+slop);
        }

        boolean arm(long now) {
            return !cancelled && now>=down && now-down>=HOLD && now-down<=500;
        }

        // Undo the entire shrink on retreat, even on devices whose
        // status bar is taller than the drag slop.
        float fraction(float py) {
            if (!moved || cancelled) return 0;
            float from=grabY+slop;
            // Once armed, the entire release band must stay at the
            // destination size. Re-expand continuously below its inner edge.
            float end=top+(reached ? 40 : 64)*density;
            float f=Math.max(0,Math.min(1,(py-from)/Math.max(1,end-from)));
            return f*f*(3-2*f);
        }

        boolean sample(long time,float px,float py) {
            // The stable rectangle bounds the window, not a finger that
            // is already dragging into the lower split. Keep the window
            // above navigation. Never start a new target from that inset.
            boolean continuing=zone==TitleDrop.BOTTOM || candidate==TitleDrop.BOTTOM;
            if (cancelled || time<last || time-down>LIMIT ||
                    !(px>=left && px<right && py>=0 && py<(continuing ? screenHeight : bottom))) {
                cancelled=true;
                ready=false;
                return false;
            }
            last=time;
            float dx=px-grabX,dy=py-grabY;
            if (!moved && dx*dx+dy*dy>(float)slop*slop) {
                if (time-down<HOLD || dy<=0 || Math.abs(dx)>dy*2) {
                    cancelled=true;
                    return false;
                }
                moved=true;
            }
            if (moved) {
                // Keep the new title centred under the finger, not the
                // middle of a full-height card. Retreat cancels the drop.
                x=Math.max(left,Math.min(right-width,Math.round(px-width*.5f)));
                y=Math.max(top,Math.min(bottom-height,Math.round(py-12*density)));
                ready=py>=top+(ready ? 40 : 64)*density;
                if (split!=null) updateEdge(time,px,py);
                if (ready) reached=true;
                else {
                    shown=false;
                    if (py<=grabY+slop) {
                        reached=false;
                        departed=false;
                    }
                }
            }
            return true;
        }
    }

    boolean accepts(Object current,long time,float px,float py,int slop) {
        float dx=px-x,dy=py-y;
        if (current==null || current!=origin || time<down || time-down>500 || slop<0 ||
                !(dx*dx+dy*dy<=(float)slop*slop)) cancel();
        return origin!=null;
    }
}
