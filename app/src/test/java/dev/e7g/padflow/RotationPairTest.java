package dev.e7g.padflow;

import org.junit.Test;
import java.util.Random;
import static org.junit.Assert.*;
import static dev.e7g.padflow.LiveRotation.*;

public class RotationPairTest {
    private static final Layout L=new Layout(1,1920,1200,0,49,1920,1102);
    private static final Layout P=new Layout(0,1200,1920,0,49,1200,1822);

    private static void sync(Motion m,Layout a,int x,int y,int w,int h) {
        m.slotRotation=a.rotation();
        m.sync(a.left(),a.top(),a.right(),a.bottom(),w,h,x,y,a.width(),a.height());
    }

    private static void inside(Home a) {
        Layout l=a.layout();
        assertTrue(a.x()>=l.left() && a.x()+a.w()<=l.right());
        assertTrue(a.y()>=l.top() && a.y()+a.h()<=l.bottom());
    }

    private static boolean covered(Home f,Home b) {
        return f.overlaps(new Home(b.layout(),b.x()+(b.w()-133)/2,b.y(),134,42));
    }

    @Test public void cloverProjectedPickerAndCalculatorKeepOriginalLandscapePositions() {
        Motion front=new Motion(1.75f),back=new Motion(1.75f);
        sync(front,L,536,49,633,1057);
        sync(back,L,1202,156,718,888);
        assertTrue(front.fit.active());
        LiveRotation a=new LiveRotation(),b=new LiveRotation();
        Hop h=a.preview(front,1,P,true),k=b.preview(back,1,P,true);
        assertTrue(covered(h.end(),k.end()));
        RotationPair.Result r=RotationPair.place(h,k,1.75f);
        assertNotNull(r);
        assertFalse(covered(r.front(),r.back()));
        inside(r.front()); inside(r.back());
        a.remember(h.start(),r.front()); b.remember(k.start(),r.back());
        sync(front,P,r.front().x(),r.front().y(),633,1057);
        sync(back,P,r.back().x(),r.back().y(),718,888);
        r=RotationPair.place(a.preview(front,0,L,true),b.preview(back,0,L,true),1.75f);
        assertEquals(h.start(),r.front());
        assertEquals(k.start(),r.back());
        assertFalse(r.front().overlaps(r.back()));
    }

    @Test public void preservePartialOverlapWithReachableGrip() {
        Home f=new Home(P,221,534,631,752),b=new Home(P,172,90,600,800);
        RotationPair.Result r=RotationPair.place(new Hop(f,f),new Hop(b,b),1.75f);
        assertEquals(new RotationPair.Result(f,b),r);
    }

    @Test public void reverseCanRestoreIntentionalOverlapButNeverCoverTheRearGrip() {
        Home f=new Home(L,796,49,631,1053),b=new Home(L,1202,156,718,888);
        Home x=new Home(P,80,49,631,710),y=new Home(P,120,872,718,888);
        RotationPair.Result r=RotationPair.place(new Hop(x,f,true),new Hop(y,b,true),1.75f);
        assertEquals(new RotationPair.Result(f,b),r);
        r=RotationPair.place(new Hop(x,f,true),new Hop(y,b.offset(-220,0),true),1.75f);
        assertFalse(covered(r.front(),r.back()));
    }

    @Test public void preferCompleteSeparationIfOriginallyDisjoint() {
        Hop f=new Hop(new Home(L,34,89,600,720),new Home(P,201,118,600,720));
        Hop b=new Hop(new Home(L,987,90,600,720),new Home(P,298,606,600,720));
        RotationPair.Result r=RotationPair.place(f,b,1.75f);
        assertFalse(r.front().overlaps(r.back()));
        assertEquals(35,r.back().y()-r.front().y()-r.front().h());
        inside(r.front()); inside(r.back());
    }

    @Test public void infeasiblePairDoesNotPartiallyCommit() {
        Home full=new Home(P,0,49,1200,1773);
        Hop h=new Hop(full,full);
        assertNull(RotationPair.place(h,h,1.75f));
        assertNull(RotationPair.place(null,h,1.75f));
        assertNull(RotationPair.place(h,new Hop(full,new Home(L,0,49,600,720)),1.75f));
    }

    @Test public void randomPairsStayInBoundsAndRevealWholeGripOrDecline() {
        Random rand=new Random(8621);
        for (int i=0;i<6000;i++) {
            Home[] p=new Home[2];
            for (int j=0;j<2;j++) {
                int w=340+rand.nextInt(820),h=245+rand.nextInt(1520);
                int pad=P.pad(w,1.75f);
                p[j]=new Home(P,pad+rand.nextInt(1201-w-2*pad),
                        49+rand.nextInt(1774-h),w,h);
            }
            RotationPair.Result r=RotationPair.place(new Hop(p[0],p[0]),new Hop(p[1],p[1]),1.75f);
            if (r==null) continue;
            inside(r.front()); inside(r.back());
            assertFalse(covered(r.front(),r.back()));
        }
    }
}
