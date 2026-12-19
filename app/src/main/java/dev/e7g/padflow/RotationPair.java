package dev.e7g.padflow;

import static dev.e7g.padflow.LiveRotation.*;

/** Place two visible ordinary windows before the rotation transaction is sent.
 * Never resize to make a pair fit. Preserve deliberate overlap unless the back
 * grip would become unreachable. No search in a frame or touch callback. */
final class RotationPair {
    record Result(Home front,Home back) {}
    private final Home front,back;
    private final int gap,gripWidth,gripHeight;
    private final float density;
    private long cost=Long.MAX_VALUE;
    private Result best;

    private RotationPair(Home front,Home back,float density) {
        this.front=front; this.back=back; this.density=density;
        gap=Math.round(20*density);
        gripWidth=Math.min(back.w(),Math.round(76*density));
        gripHeight=Math.min(back.h(),Math.round(24*density));
    }

    static Result place(Hop a,Hop b,float density) {
        if (a==null || b==null || !a.start().layout().equals(b.start().layout()) ||
                !a.end().layout().equals(b.end().layout())) return null;
        if (!a.end().overlaps(b.end())) return new Result(a.end(),b.end());
        RotationPair pair=new RotationPair(a.end(),b.end(),density);
        if (!(a.reverse() && b.reverse()) && !a.start().overlaps(b.start())) {
            pair.solve(false);
            if (pair.best!=null) return pair.best;
        }
        Home rear=b.end();
        int left=rear.x()+(rear.w()-pair.gripWidth)/2;
        Home grip=new Home(rear.layout(),left,rear.y(),pair.gripWidth+1,pair.gripHeight);
        if (!grip.overlaps(a.end())) return new Result(a.end(),rear);
        pair.solve(true);
        return pair.best;
    }

    private void solve(boolean grip) {
        int side=grip ? Math.max(0,(back.w()-gripWidth)/2-1) : 0;
        tryAxis(true,true,front.w()-side);
        tryAxis(true,false,back.w()-side);
        tryAxis(false,true,front.h());
        tryAxis(false,false,grip ? gripHeight : back.h());
    }

    // Enforce rightOrigin-leftOrigin >= distance. Prefer shifting the back
    // window and minimise squared travel; keep each window inside its range.
    private void tryAxis(boolean horizontal,boolean frontFirst,int distance) {
        Home a=frontFirst ? front : back,b=frontFirst ? back : front;
        Layout l=a.layout();
        int x=horizontal?a.x():a.y(),y=horizontal?b.x():b.y();
        int lo=horizontal?l.left()+l.pad(a.w(),density):l.top();
        int hi=horizontal?l.right()-l.pad(b.w(),density)-b.w():l.bottom()-b.h();
        if (hi-lo<distance || x<lo || y>hi) return;
        int shift=Math.min(distance+gap,hi-lo)-(y-x);
        if (shift<=0) return;
        int first=Math.max(shift-(hi-y),Math.min(x-lo,Math.round(shift*(frontFirst?1f/3:2f/3))));
        int df=frontFirst ? -first : shift-first;
        int db=frontFirst ? shift-first : -first;
        long score=2L*df*df+(long)db*db;
        if (score>=cost) return;
        cost=score;
        best=horizontal ? new Result(front.offset(df,0),back.offset(db,0))
                        : new Result(front.offset(0,df),back.offset(0,db));
    }
}
