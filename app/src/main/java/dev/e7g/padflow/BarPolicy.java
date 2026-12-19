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

    boolean accepts(Object current,long time,float px,float py,int slop) {
        float dx=px-x,dy=py-y;
        if (current==null || current!=origin || time<down || time-down>500 || slop<0 ||
                !(dx*dx+dy*dy<=(float)slop*slop)) cancel();
        return origin!=null;
    }
}
