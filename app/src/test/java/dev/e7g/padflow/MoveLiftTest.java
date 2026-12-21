package dev.e7g.padflow;

import org.junit.Test;
import static org.junit.Assert.*;
import static dev.e7g.padflow.Motion.Grip.*;
import static dev.e7g.padflow.Motion.Action.*;

public class MoveLiftTest {
    private final Motion m=new Motion(1.75f);
    private static final long T=320_000_000L;

    private void grab() {
        m.sync(0,49,1920,1102,633,1057,644,49,1920,1200);
        m.beginMove();
        m.lift.start(0);
        m.drag(MOVE,290,0);
    }

    @Test public void focusReturnsAfterThresholdWithoutReplayingDisplacement() {
        TitleDrop title=new TitleDrop();
        title.begin(1920,1200,1.75f,0,944,183);
        title.waitForFocus();
        m.sync(0,49,1920,1102,718,888,524,156,1920,1200);
        m.beginMove();
        m.drag(MOVE,2,-18);
        assertFalse(title.resumeMove(false,true,65,946,165));
        assertTrue(title.resumeMove(true,true,100,947,159));
        float x=m.x,y=m.y;
        m.lift.start(T);
        m.lift.step(T);
        assertEquals(x,m.lift.left(m.x,m.w),0);
        assertEquals(y,m.y,0);
        m.drag(MOVE,3,-24);
        m.lift.step(T+20_000_000L);
        assertTrue(m.lift.factor>1);
        assertEquals(527,m.x,0);
        assertEquals(132,m.y,0);
        assertEquals(m.x+m.w/2,m.lift.left(m.x,m.w)+m.w*m.lift.factor/2,.0002);
    }

    @Test public void focusReturnNeverRestartsAnExistingRise() {
        m.lift.start(T);
        m.lift.step(T+40_000_000L);
        m.lift.start(T+65_000_000L);
        assertEquals(7_000_000L,m.lift.sampleBudget(T+70_000_000L));
        m.lift.step(T+100_000_000L);
        assertEquals(1.0113942f,m.lift.factor,.000001f);
        m.lift.start(T+110_000_000L);
        assertTrue(m.lift.rising());
        m.lift.step(T+300_000_000L);
        assertFalse(m.lift.rising());
        assertEquals(MoveLift.PEAK,m.lift.factor,0);
    }

    @Test public void firstPulsesUseCurrentPositionWithoutWaiting() {
        MoveLatch latch=new MoveLatch();
        m.lift.start(T);
        for (int ms : new int[]{-8,0,16,33,39}) {
            long frame=T+ms*1_000_000L;
            latch.input();
            assertEquals(0,latch.plan(4,frame,frame,frame+25_000_000L,frame+48_000_000L,
                    m.lift.sampleBudget(frame)));
            assertFalse(latch.armed());
            latch.reset();
        }
    }

    @Test public void riseBudgetFollowsTimeNotCallbackCount() {
        MoveLatch latch=new MoveLatch();
        assertEquals(MoveLatch.WAIT_NS,m.lift.sampleBudget(T));
        m.lift.start(T);
        for (int ms : new int[]{40,50,80,100,150}) {
            long frame=T+ms*1_000_000L;
            latch.input();
            assertEquals(Math.min(10,ms/10),latch.plan(ms,frame,frame,frame+25_000_000L,
                    frame+48_000_000L,m.lift.sampleBudget(frame)));
            assertEquals(ms,latch.take(frame+11_000_000L));
        }
        m.lift.step(T+100_000_000L);
        assertTrue(m.lift.rising());
        assertEquals(MoveLatch.WAIT_NS,m.lift.sampleBudget(T+100_000_000L));
        m.lift.step(T+300_000_000L);
        assertFalse(m.lift.rising());
        assertEquals(MoveLatch.WAIT_NS,m.lift.sampleBudget(T));
    }

    @Test public void interruptedRiseDoesNotThrottleNextGrab() {
        m.lift.start(T);
        m.lift.step(T+18_000_000L);
        m.lift.hold(m.lift.factor);
        assertEquals(MoveLatch.WAIT_NS,m.lift.sampleBudget(T+19_000_000L));
        m.lift.start(T+22_000_000L);
        assertEquals(0,m.lift.sampleBudget(T+22_000_000L));
        assertEquals(5_000_000L,m.lift.sampleBudget(T+72_000_000L));
    }

    @Test public void topCenterAnchoredEvenWhenProjected() {
        grab();
        float previous=1;
        for (int i=0;i<=305;i++) {
            m.lift.step(i*1_000_000L);
            float k=m.lift.factor,w=m.w*m.scale;
            assertTrue(k>=previous && k<=1.02f);
            assertEquals(m.x+w/2,m.lift.left(m.x,w)+w*k/2,.0002);
            assertEquals(49,m.y,0);
            assertTrue(m.translationOnly());
            assertTrue(m.keepBuffer());
            previous=k;
        }
        assertEquals(1.02f,m.lift.factor,0);
        assertFalse(m.lift.rising());
        assertEquals(COMMIT,m.end(MOVE,1250,70,290,0,0,0,false,T));
        assertEquals(934,m.finalX(),0);
        assertEquals(49,m.finalY(),0);
        assertEquals(1.02f*m.fit.zoom,m.scale,0);
        assertTrue(m.animating());
        m.step(Long.MAX_VALUE);
        assertEquals(934,m.x,0);
        assertEquals(49,m.y,0);
        assertEquals(m.fit.zoom,m.scale,0);
        assertTrue(m.keepBuffer());
    }

    @Test public void positionAndSamplingNeverWaitForTheSizeSpring() {
        grab();
        for (int hz:new int[]{60,90,120}) {
            m.lift.hold(1);
            m.lift.start(T);
            for (int i=1;i<=hz/5;i++) m.lift.step(T+i*1_000_000_000L/hz);
            assertEquals(1.0183641f,m.lift.factor,.000001f);
            assertEquals(934,m.x,0);
            assertEquals(MoveLatch.WAIT_NS,m.lift.sampleBudget(T+200_000_000L));
            m.lift.step(T+299_999_999L);
            assertTrue((MoveLift.PEAK-m.lift.factor)*1920<.25f);
            m.lift.step(T+300_000_000L);
            assertFalse(m.lift.rising());
        }
    }

    @Test public void interruptedGrowthContinuesFromTheSubmittedScale() {
        m.lift.hold(1.01f);
        m.lift.start(T);
        m.lift.step(T+50_000_000L);
        assertEquals(1.0123683f,m.lift.factor,.000001f);
        float size=m.lift.factor;
        m.lift.step(T+30_000_000L);
        assertEquals(size,m.lift.factor,0);
        m.lift.hold(size);
        m.lift.start(T+80_000_000L);
        m.lift.step(T+80_000_000L);
        assertEquals(size,m.lift.factor,0);
    }

    @Test public void regrabDuringReturnDoesNotGrowOrDrift() {
        grab();
        for (int i=0;i<20;i++) {
            long now=T*(2*i+1);
            m.lift.step(now);
            assertEquals(1.02f,m.lift.factor,0);
            assertEquals(COMMIT,m.end(MOVE,1250,70,40,0,0,0,false,now));
            m.step(now+26_000_000L);
            float x=m.x,s=m.scale;
            m.beginMove();
            assertEquals(x,m.lift.left(m.x,m.w*m.scale),.0002);
            assertEquals(s,m.scale*m.lift.factor,.00001);
            assertTrue(m.translationOnly());
            m.drag(MOVE,i%2==0 ? -40 : 40,0);
            m.lift.start(now+27_000_000L);
        }
        assertEquals(934,m.x,.002);
        m.cancel();
        assertEquals(1,m.lift.factor,0);
        assertTrue(m.atHome());
    }

    @Test public void liftDoesNotInflateMiniOrBubbleDestination() {
        for (int to:new int[]{1912,1900}) {
            grab();
            float y=to==1912 ? 542 : 68;
            m.drag(MOVE,to-960,y-70);
            m.lift.step(T);
            float left=m.lift.left(m.x,m.w*m.scale);
            float scale=m.scale*1.02f;
            assertEquals(NONE,m.end(MOVE,to,y,to-960,y-70,0,0,false,T));
            assertEquals(left,m.x,.0001);
            assertEquals(scale,m.scale,.0001);
            assertEquals(1,m.lift.factor,0);
            m.step(Long.MAX_VALUE);
            if (to==1912) {
                assertEquals(Motion.Mode.TAB,m.mode);
                assertEquals(1878,m.x,0);
            } else {
                assertEquals(Motion.Mode.MINI,m.mode);
                assertEquals(276.51f,m.finalHeight(),.01);
            }
            m.hide();
        }
    }

    @Test public void quickReleaseAndRelayoutNeverKeepLift() {
        grab();
        m.lift.step(16_000_000);
        float f=m.lift.factor;
        assertTrue(f>1 && f<1.02f);
        m.lift.step(12_000_000);
        assertEquals(f,m.lift.factor,0);
        assertEquals(COMMIT,m.end(MOVE,1250,70,290,0,0,0,false,17_000_000));
        assertEquals(f*m.fit.zoom,m.scale,.00001);
        m.sync(0,49,1200,1822,633,1057,420,100,1200,1920);
        assertEquals(1,m.lift.factor,0);
        assertFalse(m.lift.rising());
        assertTrue(m.atHome());
    }

    @Test public void immediateMenuTapKeepsMoveDestinationUnlessDraggingAgain() {
        for (boolean slide:new boolean[]{true,false}) {
            grab();
            m.lift.step(T);
            assertEquals(COMMIT,m.end(MOVE,1250,70,290,0,0,0,false,T));
            m.step(T+20_000_000);
            m.beginMove();
            if (slide) m.drag(MOVE,70,0);
            assertEquals(!slide,m.finishCaughtDrop(T+20_000_000,false));
            assertFalse(m.finishCaughtDrop(T+20_000_000,false));
            assertEquals(slide ? 1004 : 934,m.x,.0002);
            assertTrue(m.keepBuffer());
        }
    }

    @Test public void cornerGrabUsesRestingSizeNotTemporaryLift() {
        grab();
        m.lift.step(T);
        m.end(MOVE,1250,70,290,0,0,0,false,T);
        m.step(T+10_000_000L);
        assertTrue(m.scale>m.fit.zoom);
        m.begin();
        assertEquals(m.fit.zoom,m.scale,0);
        assertEquals(934,m.x,0);
        assertFalse(m.finishCaughtDrop(T+10_000_000,true));
        assertEquals(1,m.lift.factor,0);
    }
}
