package dev.e7g.padflow;

import org.junit.Test;
import java.util.Random;

import static org.junit.Assert.*;
import static dev.e7g.padflow.LiveRotation.*;

public class RotationTripleTest {
    private static final Layout L=new Layout(1,1920,1200,0,49,1920,1102);
    private static final Layout P=new Layout(0,1200,1920,0,49,1200,1822);
    private static final float D=1.75f;

    private static void sync(Motion m,Layout l,int x,int y,int w,int h) {
        m.slotRotation=l.rotation();
        m.sync(l.left(),l.top(),l.right(),l.bottom(),w,h,x,y,l.width(),l.height());
    }

    private static void reachable(Home a,Home b) {
        assertFalse(a.overlaps(new Home(b.layout(),b.x()+(b.w()-133)/2,b.y(),134,42)));
    }

    private static void check(RotationTriple.Result r) {
        assertNotNull(r);
        reachable(r.front(),r.middle());
        reachable(r.front(),r.back());
        reachable(r.middle(),r.back());
        for (Home h:new Home[]{r.front(),r.middle(),r.back()}) {
            Layout l=h.layout();
            assertTrue(h.x()>=l.left() && h.x()+h.w()<=l.right());
            assertTrue(h.y()>=l.top() && h.y()+h.h()<=l.bottom());
        }
    }

    @Test public void cloverNewWindowsAndProjectedPickerReverseAfterRefocusing() {
        Motion[] m={new Motion(D),new Motion(D),new Motion(D)};
        LiveRotation[] plan={new LiveRotation(),new LiveRotation(),new LiveRotation()};
        int[] x={1275,0,644};
        Hop[] out=new Hop[3],back=new Hop[3];
        for (int i=0;i<3;i++) {
            sync(m[i],L,x[i],49,i==2?633:631,i==2?1057:1053);
            out[i]=plan[i].preview(m[i],1,P,true);
        }
        RotationTriple.Result p=RotationTriple.place(out[0],out[1],out[2],D);
        check(p);
        Home[] portrait={p.front(),p.middle(),p.back()};
        for (int i=0;i<3;i++) {
            Home h=portrait[i];
            plan[i].remember(out[i].start(),h);
            sync(m[i],P,h.x(),h.y(),h.w(),h.h());
            back[i]=plan[i].preview(m[i],0,L,true);
            assertTrue(back[i].reverse());
        }
        assertEquals(new RotationTriple.Result(out[2].start(),out[0].start(),out[1].start()),
                RotationTriple.place(back[2],back[0],back[1],D));
    }

    @Test public void noCascadeForReachableManualOverlap() {
        Home a=new Home(P,200,280,700,900),b=a.offset(20,-100),c=b.offset(-20,-100);
        assertEquals(new RotationTriple.Result(a,b,c),RotationTriple.place(
                new Hop(a,a),new Hop(b,b),new Hop(c,c),D));
    }

    @Test public void useFreeSpaceForDisjointWindows() {
        Home x=new Home(P,41,50,520,480),y=x.offset(0,500),z=y.offset(0,500);
        Home t=new Home(L,700,170,520,480);
        RotationTriple.Result r=RotationTriple.place(new Hop(x,t),new Hop(y,t),new Hop(z,t),D);
        check(r);
        assertFalse(r.front().overlaps(r.middle()) || r.front().overlaps(r.back()) ||
                r.middle().overlaps(r.back()));
    }

    @Test public void rejectIncompleteMismatchedAndImpossibleSets() {
        Home h=new Home(P,0,49,1200,1773),other=new Home(L,300,49,600,400);
        Hop a=new Hop(other,h);
        assertNull(RotationTriple.place(a,a,a,D));
        assertNull(RotationTriple.place(a,null,a,D));
        assertNull(RotationTriple.place(a,new Hop(other,other),a,D));
        assertNull(RotationTriple.place(a,new Hop(h,h),a,D));
        assertNull(RotationTriple.place(a,new Hop(other,h.offset(0,1)),a,D));
        assertNull(RotationTriple.place(a,a,a,Float.NaN));
    }

    @Test public void zOrderIsFocusOrderNotTaskId() {
        EdgeSlots slots=new EdgeSlots();
        Motion a=new Motion(D),b=new Motion(D),c=new Motion(D);
        slots.show(a,true); slots.show(b,true); slots.show(c,true);
        assertTrue(slots.rotationOrder(c,b,a));
        slots.show(a,true);
        assertTrue(slots.rotationOrder(a,c,b));
        assertFalse(slots.rotationOrder(c,b,a));
        b.slotUser=1;
        assertFalse(slots.rotationOrder(a,c,b));
        b.slotUser=0;
        slots.hide(c);
        assertFalse(slots.rotationOrder(a,c,b));
    }

    private static void four(Home[] result) {
        assertNotNull(result);
        assertEquals(4,result.length);
        for (int i=0;i<4;i++) {
            Home h=result[i];
            Layout area=h.layout();
            assertTrue(h.x()>=area.left() && h.y()>=area.top() &&
                    h.x()+h.w()<=area.right() && h.y()+h.h()<=area.bottom());
            for (int j=0;j<i;j++) reachable(result[j],h);
        }
    }

    @Test public void fourRoundTripUsesProjectedPositionsNotClampedOrigins() {
        int[] x={1048,621,753,0},y={198,198,156,156};
        LiveRotation[] plans=new LiveRotation[4];
        Hop[] hops=new Hop[4];
        Home[] start=new Home[4];
        EdgeSlots slots=new EdgeSlots();
        for (int i=0;i<4;i++) {
            Motion m=new Motion(D);
            sync(m,L,x[i],y[i],718,888);
            plans[i]=new LiveRotation();
            hops[i]=plans[i].preview(m,1,P,true);
            start[i]=hops[i].start();
        }
        four(start);
        Home[] portrait=slots.placeFour(hops,D);
        four(portrait);
        assertEquals(hops[0].end(),portrait[0]);
        for (int i=0;i<4;i++) {
            Motion m=new Motion(D);
            Home h=portrait[i];
            plans[i].remember(start[i],h);
            sync(m,P,h.x(),h.y(),h.w(),h.h());
            hops[i]=plans[i].preview(m,0,L,true);
            assertTrue(hops[i].reverse());
        }
        assertArrayEquals(start,slots.placeFour(hops,D));
    }

    @Test public void fourAcrossUseTwoRowsInsteadOfCoveringEachOther() {
        int[] x={962,1443,481,0};
        Hop[] hops=new Hop[4];
        for (int i=0;i<4;i++) {
            Motion m=new Motion(D);
            sync(m,L,x[i],260,446,680);
            hops[i]=new LiveRotation().preview(m,1,P,true);
        }
        Home[] result=new EdgeSlots().placeFour(hops,D);
        four(result);
        for (int i=0;i<4;i++) {
            assertEquals(446,result[i].w());
            assertEquals(680,result[i].h());
            for (int j=0;j<i;j++) assertFalse(result[i].overlaps(result[j]));
        }
    }

    @Test public void fourRowReserveOnlyWhenNeeded() {
        Home h=new Home(L,0,49,1920,927);
        Hop a=new Hop(h,h);
        EdgeSlots slots=new EdgeSlots();
        Home[] result=slots.placeFour(new Hop[]{a,a,a,a},D);
        four(result);
        for (int i=0;i<4;i++) assertEquals(49+(3-i)*42,result[i].y());
        Home full=new Home(L,0,49,1920,1053);
        Hop b=new Hop(h,full);
        assertNull(slots.placeFour(new Hop[]{b,b,b,b},D));
    }

    @Test public void fourRejectsLateChangesAndCanReuseScratch() {
        Home h=new Home(P,10,50,410,440);
        Hop a=new Hop(h,h);
        EdgeSlots slots=new EdgeSlots();
        assertNull(slots.placeFour(new Hop[]{a,a,a,null},D));
        assertNull(slots.placeFour(new Hop[]{a,a,a,a},Float.NaN));
        assertNull(slots.placeFour(new Hop[]{a,a,a,new Hop(h,h.offset(0,-2))},D));
        assertNull(slots.placeFour(new Hop[]{a,a,a,new Hop(new Home(L,0,49,600,400),h)},D));
        Hop[] spread={a,new Hop(h.offset(440,0),h),new Hop(h.offset(0,480),h),
                new Hop(h.offset(440,480),h)};
        Home[] result=slots.placeFour(spread,D);
        four(result);
        for (int i=0;i<4;i++)
            for (int j=0;j<i;j++) assertFalse(result[i].overlaps(result[j]));
    }

    @Test public void fourOrderTracksRefocusAndRejectsForeignOrMissingMembers() {
        EdgeSlots slots=new EdgeSlots();
        Motion a=new Motion(D),b=new Motion(D),c=new Motion(D),d=new Motion(D);
        for (Motion w:new Motion[]{a,b,c,d}) slots.show(w,true);
        assertArrayEquals(new Motion[]{d,c,b,a},slots.rotationFour(d,c));
        slots.show(b,true);
        assertArrayEquals(new Motion[]{b,d,c,a},slots.rotationFour(b,d));
        assertNull(slots.rotationFour(d,c));
        a.slotUser++;
        assertNull(slots.rotationFour(b,d));
        a.slotUser--;
        c.slotRotation++;
        assertNull(slots.rotationFour(b,d));
        c.slotRotation--;
        a.mode=Motion.Mode.MINI;
        assertNull(slots.rotationFour(b,d));
        slots.hide(a);
        assertNull(slots.rotationFour(b,d));
    }

    @Test public void fourMixedBodiesReachableWhenEnoughTitleRowsFit() {
        Random random=new Random(150);
        EdgeSlots slots=new EdgeSlots();
        Hop[] hops=new Hop[4];
        for (int n=0;n<1600;n++) {
            Layout l=(n&1)==0 ? L : P;
            for (int i=0;i<4;i++) {
                int w=320+random.nextInt(l.right()-319);
                int h=370+random.nextInt(l.bottom()-l.top()-126-369);
                Home a=new Home(l,random.nextInt(l.right()-w+1),
                        l.top()+random.nextInt(l.bottom()-l.top()-h+1),w,h);
                hops[i]=new Hop(a,a);
            }
            four(slots.placeFour(hops,D));
        }
    }

    @Test public void mixedSizesKeepEveryRearHandleAccessible() {
        Random random=new Random(63);
        Hop[] hops=new Hop[3];
        for (int n=0;n<1600;n++) {
            for (int i=0;i<3;i++) {
                int w=320+random.nextInt(810),h=370+random.nextInt(1220);
                Home a=new Home(P,random.nextInt(1201-w),49+random.nextInt(1774-h),w,h);
                hops[i]=new Hop(a,a);
            }
            check(RotationTriple.place(hops[0],hops[1],hops[2],D));
        }
    }
}
