package dev.e7g.padflow;

import java.util.Random;
import org.junit.Test;
import static org.junit.Assert.*;

public class CardOriginTest {
    private final CardOrigin left=CardOrigin.capture(1920,1200,1,119,507,561,783);

    private DockLaunch plan(CardOrigin box,int side) {
        return DockLaunch.plan(71,side,1920,1200,1.75f,601,156,718,888,1,600,box);
    }

    @Test public void horizontalLiveCardExpandsFromTopAndCenterNotDefaultWindow() {
        DockLaunch a=plan(left,-1);
        assertTrue(a.expanding);
        assertEquals(340,a.fromX+359*a.fromScale,.001);
        assertEquals(507,a.fromY,0);
        assertEquals(276,888*a.fromScale,.001);
        assertEquals(601,a.toX,0);
        assertEquals(156,a.toY,0);
        assertEquals(1,a.toScale,0);
        assertTrue(a.matches(71,1,601,156,718,888,1500));
        assertFalse(a.matches(71,1,601,156,718,888,1501));
        assertFalse(a.matches(72,1,601,156,718,888,800));
    }

    @Test public void tapMayOnlyAdvanceAnIdenticalNewlyIssuedRequest() {
        DockLaunch old=plan(left,-1);
        DockLaunch next=DockLaunch.plan(71,-1,1920,1200,1.75f,601,156,718,888,1,920,left);
        assertTrue(next.continues(old));
        assertFalse(old.fresh(920));
        assertTrue(next.fresh(920));
        assertFalse(old.continues(next));
        assertFalse(next.continues(null));
        assertFalse(next.continues(plan(left,0)));
        assertFalse(next.continues(new DockLaunch(71,1,601,156,718,888,700)));
        assertFalse(next.continues(plan(CardOrigin.capture(1920,1200,1,120,507,562,783),-1)));
        assertFalse(next.continues(plan(CardOrigin.capture(1920,1200,1,119,507,561,764),-1)));
        assertFalse(DockLaunch.plan(71,-1,1920,1200,1.75f,601,156,718,888,1,921,left).continues(old));
        assertFalse(DockLaunch.plan(72,-1,1920,1200,1.75f,601,156,718,888,1,720,left).continues(old));
        assertFalse(DockLaunch.plan(71,-1,1920,1200,1.75f,601,157,718,888,1,720,left).continues(old));
    }

    @Test public void portraitIsWidthLimited() {
        CardOrigin box=CardOrigin.capture(1200,1920,0,260,304,600,848);
        DockLaunch a=DockLaunch.plan(71,-1,1200,1920,1.75f,241,443,718,1033,0,100,box);
        assertEquals(260,a.fromX,.001);
        assertEquals(304,a.fromY,0);
        assertEquals(340,a.fromScale*718,.001);
        assertTrue(a.fromScale*1033<544);
    }

    @Test public void cancelStaleOrUnmatchedCard() {
        assertNull(plan(null,-1));
        assertNull(plan(left,2));
        assertNull(plan(CardOrigin.capture(1920,1200,3,119,507,561,783),-1));
        assertNull(plan(CardOrigin.capture(1921,1200,1,119,507,561,783),-1));
        assertNull(plan(CardOrigin.capture(1920,1200,1,1,1,6,6),-1));
        assertNull(DockLaunch.plan(71,-1,1920,1200,1.75f,1600,156,718,888,1,600,left));
    }

    @Test public void invalidFramesAreNotReplacedWithCenter() {
        assertNull(CardOrigin.capture(1920,1200,1,150,140,30,400));
        assertNull(CardOrigin.capture(1920,1200,1,150,140,600,140));
        assertNull(CardOrigin.capture(1920,1200,1,Float.NaN,140,600,400));
        assertNull(CardOrigin.capture(1920,1200,1,0,0,Float.POSITIVE_INFINITY,400));
        assertNull(CardOrigin.capture(1920,1200,1,1799,140,2200,400));
        assertNull(CardOrigin.capture(1920,1200,1,1,1170,170,1240));
    }

    @Test public void partialCardUsesVisiblePortion() {
        CardOrigin box=CardOrigin.capture(1920,1200,1,-160,-80,320,220);
        assertEquals(160,box.centerX,0);
        assertEquals(0,box.top,0);
        assertEquals(220,box.height,0);
        assertEquals(320,box.width,0);
    }

    @Test public void neverConvertsCornerToOrdinaryWindow() {
        for (int i=0;i<2;i++) {
            DockLaunch a=plan(left,i),b=plan(null,i);
            assertFalse(a.expanding);
            assertEquals(b.toScale,a.toScale,0);
            assertEquals(b.toX,a.toX,0);
            assertTrue(a.fromCard);
            assertFalse(b.fromCard);
            assertEquals(left.top,a.fromY,0);
            assertEquals(b.toY,a.toY,0);
            assertEquals(b.toY,b.fromY,0);
        }
    }
    @Test public void staleCardDoesNotMoveTheCornerOfAnotherRotation() {
        for (int i=0;i<2;i++) {
            DockLaunch a=plan(CardOrigin.capture(1920,1200,3,119,507,561,783),i);
            assertFalse(a.fromCard);
            assertEquals(a.toX,a.fromX,0);
            assertEquals(a.toY,a.fromY,0);
            assertEquals(a.toScale,a.fromScale,0);
        }
    }

    @Test public void finiteSpringCannotPassEitherEnd() {
        float last=0;
        for (int i=0;i<=1000;i++) {
            float u=CardOrigin.progress(i*.001f);
            assertTrue(u>=last && u<=1);
            last=u;
        }
        assertEquals(0,CardOrigin.progress(Float.NaN),0);
        assertEquals(0,CardOrigin.progress(-.01f),0);
        assertEquals(1,CardOrigin.progress(1),0);
        assertTrue(CardOrigin.progress(.05f)<.04f);
        assertTrue(CardOrigin.progress(.5f)>.65f && CardOrigin.progress(.5f)<.8f);
    }

    @Test public void sharedProgressKeepsTopCenterAndContentOnScreen() {
        Random r=new Random(221);
        for (int i=0;i<20000;i++) {
            int w=150+r.nextInt(560),h=120+r.nextInt(770);
            int x=r.nextInt(1921-w),y=r.nextInt(1201-h);
            DockLaunch a=plan(CardOrigin.capture(1920,1200,1,x,y,x+w,y+h),-1);
            float u=CardOrigin.progress(r.nextFloat()),v=1-u;
            float scale=a.fromScale*v+a.toScale*u;
            float l=a.fromX*v+a.toX*u,t=a.fromY*v+a.toY*u;
            assertEquals((x+w*.5f)*v+960*u,l+359*scale,.001);
            assertEquals(y*v+156*u,t,.001);
            assertTrue(l>=-.001 && t>=0 && l+718*scale<=1920.001 && t+888*scale<=1200.001);
        }
    }
}
