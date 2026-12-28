package dev.e7g.padflow;

/** Immutable visual handoff. Never keep a SurfaceControl or TaskWindow alive. */
final class ExitPose {
    final int id,user,sw,sh,left,top,right,bottom;
    final Object token;
    private final boolean mini;
    final long issued;

    ExitPose(int id,int user,Object token,long now,Motion m) {
        this.id=id; this.user=user; this.token=token; issued=now;
        mini=m.mode==Motion.Mode.MINI;
        sw=Math.round(m.displayWidth); sh=Math.round(m.displayHeight);
        float width=m.w*m.scaleX(),x=m.lift.left(m.x,width);
        left=Math.max(0,Math.round(x)); top=Math.max(0,Math.round(m.y));
        right=Math.min(sw,Math.round(x+width*m.lift.factor));
        bottom=Math.min(sh,Math.round(m.y+m.h*m.scale*m.lift.factor));
    }

    boolean valid() {
        return id>=0 && token!=null && left<right && top<bottom && sw>0 && sh>0;
    }

    boolean holdMini(int task,int owner,Object next,int w,int h,long now) {
        return mini && matches(task,owner,next,w,h,now);
    }

    boolean matches(int task,int owner,Object next,int w,int h,long now) {
        return valid() && now>=issued && now-issued<=750 && task==id && owner==user &&
                token.equals(next) && w==sw && h==sh;
    }
}
