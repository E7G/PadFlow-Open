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
        private final int slop;
        private final long down;
        private long last;
        private boolean cancelled;
        boolean moved,ready;
        private boolean shown,reached;
        private int shownX,shownY;

        void submitted() {
            shown=ready;
            shownX=x; shownY=y;
        }

        // INPUT resampling can put the last visible MOVE a few pixels
        // ahead of a stationary UP. Match the displayed outline, but do
        // not suppress a genuine last movement or accept an unseen drop.
        boolean finish() {
            if (!ready || !shown || cancelled) return false;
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
            if (cancelled || time<last || time-down>LIMIT ||
                    !(px>=left && px<right && py>=0 && py<bottom)) {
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
                if (ready) reached=true;
                else {
                    shown=false;
                    if (py<=grabY+slop) reached=false;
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
