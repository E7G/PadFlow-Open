package dev.e7g.padflow;

/** Immutable menu-time identity. Never store the source intent or its extras. */
record InstanceTarget(int task,int uid,String pkg,String activity) {
    static InstanceTarget select(int task,int uid,int user,int contextUser,int currentUser,
                                 String pkg,String topPackage,String launcherPackage,String activity,
                                 boolean multi,boolean exported,boolean standard,boolean restricted) {
        if (task<0 || uid<0 || user!=0 || contextUser!=user || currentUser!=user ||
                pkg==null || pkg.isEmpty() || !pkg.equals(topPackage) || !pkg.equals(launcherPackage) ||
                activity==null || activity.isEmpty() || !multi || !exported || !standard || restricted)
            return null;
        return new InstanceTarget(task,uid,pkg,activity);
    }

    record Bounds(int x,int y,int width,int height) {}

    // Preserve the visual size when possible, including after rotation.
    // A maximally wide window must not hide the entire source caption.
    static Bounds beside(Motion m) {
        int l=Math.round(m.left),t=Math.round(m.top),r=Math.round(m.right),b=Math.round(m.bottom);
        int w=Math.round(m.w*m.scaleX()),h=Math.round(m.h*m.scale);
        if (w<=0 || h<=0 || r<=l || b<=t) return null;
        int width=Math.min(w,Math.round(.72f*(r-l))),height=Math.min(h,b-t);
        int x=Math.round(m.x),y=Math.round(m.y);
        RestoreSpace place=new RestoreSpace();
        place.place(l,t,r,b,Math.max(l,Math.min(x,r-width)),Math.max(t,Math.min(y,b-height)),
                width,height,x,y,x+w,y+h,Math.round(20*m.density));
        if (place.x==x && place.y==y && width<w) place.x=r-width;
        m.refineInstance(place,width,height);
        return new Bounds(place.x,place.y,width,height);
    }
}
