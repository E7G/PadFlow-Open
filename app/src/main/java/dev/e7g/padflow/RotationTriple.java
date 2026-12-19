package dev.e7g.padflow;

import static dev.e7g.padflow.LiveRotation.*;

/** Three visible normal tasks, front to back. Only used while assembling
 * the display-change WCT. All comparisons use projected, not raw, extents. */
final class RotationTriple {
    record Result(Home front,Home middle,Home back) {}

    private final Home[] home;
    private final int[] inset=new int[3],height=new int[3];
    // Coordinates 0..2 are x, 3..5 are y. Each pair contributes one
    // inequality p[to] >= p[from] + distance.
    private final int[] from=new int[3],to=new int[3],distance=new int[3];
    private final int[] min=new int[6],max=new int[6],aim=new int[6],
            lo=new int[6],hi=new int[6],best=new int[6];
    private int blocked=4,spacing=-1;
    private long cost=Long.MAX_VALUE;

    static Result place(Hop a,Hop b,Hop c,float density) {
        if (a==null || b==null || c==null || !(density>0 && Float.isFinite(density)) ||
                !a.start().layout().equals(b.start().layout()) || !a.start().layout().equals(c.start().layout()) ||
                !a.end().layout().equals(b.end().layout()) || !a.end().layout().equals(c.end().layout())) return null;
        Home x=a.end(),y=b.end(),z=c.end();
        if (!inside(x) || !inside(y) || !inside(z)) return null;
        if (separate(x,y,z)) return new Result(x,y,z);
        RotationTriple r=new RotationTriple(x,y,z,density);
        int gap=Math.round(20*density);
        if (!(a.reverse() && b.reverse() && c.reverse()) && separate(a.start(),b.start(),c.start())) {
            if (r.solve(true,gap) || r.solve(true,0)) return r.result();
        }
        if (r.clear(r.aim,0,1) && r.clear(r.aim,0,2) && r.clear(r.aim,1,2)) return new Result(x,y,z);
        if (!r.solve(false,gap) || r.blocked>0) r.solve(false,0);
        return r.blocked==4 ? null : r.result();
    }

    private static boolean inside(Home h) {
        Layout l=h.layout();
        return l.fits(h.w(),h.h()) && h.x()>=l.left() && h.x()<=l.right()-h.w()
                && h.y()>=l.top() && h.y()<=l.bottom()-h.h();
    }

    private static boolean separate(Home a,Home b,Home c) {
        return !a.overlaps(b) && !a.overlaps(c) && !b.overlaps(c);
    }

    private RotationTriple(Home x,Home y,Home z,float d) {
        home=new Home[]{x,y,z};
        Layout l=x.layout();
        for (int i=0;i<3;i++) {
            Home h=home[i];
            inset[i]=Math.max(0,(h.w()-Math.round(76*d))/2-1);
            height[i]=Math.min(h.h(),Math.round(24*d));
            int margin=l.pad(h.w(),d);
            min[i]=l.left()+margin; max[i]=l.right()-margin-h.w();
            min[i+3]=l.top(); max[i+3]=l.bottom()-h.h();
            aim[i]=h.x(); aim[i+3]=h.y();
        }
    }

    private boolean clear(int[] p,int i,int j) {
        return p[i]+home[i].w()<=p[j]+inset[j] || p[j]+home[j].w()-inset[j]<=p[i] ||
                p[i+3]+home[i].h()<=p[j+3] || p[j+3]+height[j]<=p[i+3];
    }

    // For each pair put the rear grip (or entire body) to the right, left,
    // below or above the front body. 4^3 combinations, no pixel search.
    private boolean solve(boolean bodies,int gap) {
        for (int code=0;code<64;code++) {
            constrain(0,0,1,code&3,bodies,gap);
            constrain(1,0,2,(code>>2)&3,bodies,gap);
            constrain(2,1,2,code>>4,bodies,gap);
            System.arraycopy(min,0,lo,0,6);
            System.arraycopy(max,0,hi,0,6);
            if (!tighten()) continue;
            long score=0;
            for (int i=0;i<3;i++) {
                long dx=pin(i),dy=pin(i+3);
                score+=(3-i)*(dx*dx+dy*dy);
                if (!tighten()) { score=-1; break; }
            }
            if (score<0) continue;
            // Prefer arrangements which also survive refocusing a lower task.
            int hidden=(clear(lo,1,0)?0:1)+(clear(lo,2,0)?0:1)+(clear(lo,2,1)?0:1);
            if (hidden>blocked || (hidden==blocked && (gap<spacing || (gap==spacing && score>=cost)))) continue;
            blocked=hidden;
            spacing=gap;
            cost=score;
            System.arraycopy(lo,0,best,0,6);
        }
        return blocked<4;
    }

    private void constrain(int k,int i,int j,int dir,boolean bodies,int gap) {
        int side=bodies ? 0 : inset[j];
        int a=(dir&1)==0 ? i : j,b=i+j-a;
        if (dir<2) {
            from[k]=a; to[k]=b;
            distance[k]=gap+home[a].w()-side;
        } else {
            from[k]=a+3; to[k]=b+3;
            distance[k]=gap+(bodies || a==i ? home[a].h() : height[a]);
        }
    }

    // With three vertices per axis any simple path has at most two edges.
    // A third pass that still changes an interval implies an infeasible cycle.
    private boolean tighten() {
        for (int pass=0;pass<3;pass++) {
            boolean changed=false;
            for (int k=0;k<3;k++) {
                int a=from[k],b=to[k],d=distance[k];
                if (hi[b]-lo[a]<d) return false;
                if (lo[b]<lo[a]+d) { lo[b]=lo[a]+d; changed=true; }
                if (hi[a]>hi[b]-d) { hi[a]=hi[b]-d; changed=true; }
            }
            if (!changed) return true;
        }
        return false;
    }

    private long pin(int i) {
        lo[i]=hi[i]=Math.max(lo[i],Math.min(hi[i],aim[i]));
        return lo[i]-aim[i];
    }

    private Home at(int i) { return home[i].offset(best[i]-aim[i],best[i+3]-aim[i+3]); }
    private Result result() { return new Result(at(0),at(1),at(2)); }
}
