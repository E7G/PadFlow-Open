package dev.e7g.padflow;

import org.junit.Test;
import static org.junit.Assert.*;

public class ReleaseVelocityTest {
    private final ReleaseVelocity v=new ReleaseVelocity();

    @Test public void dragThresholdIsInclusiveEuclideanAndUsesEventTime() {
        assertFalse(v.fastDrag(0,5,5,1000));
        assertTrue(v.fastDrag(20,17,21,1000));
        assertFalse(v.fastDrag(20,16,20,1000));
        assertFalse(v.fastDrag(235,1110,700,1000));
        assertFalse(v.fastDrag(234,5,5,1000));
        assertFalse(v.fastDrag(334,700,700,1000));
    }

    @Test public void consistentShortIntervalWinsButReversalKeepsWiderEstimate() {
        v.fastDrag(0,0,0,1050);
        v.fastDrag(20,10,0,1050);
        assertTrue(v.fastDrag(40,34,0,1050));
        v.clear();
        v.fastDrag(0,0,0,1050);
        v.fastDrag(20,59,0,1050);
        assertTrue(v.fastDrag(40,50,0,1050));
        v.clear();
        v.fastDrag(0,0,0,1050);
        v.fastDrag(20,46,0,1050);
        assertFalse(v.fastDrag(40,11,0,1050));
    }

    @Test public void rawBarSamplesKeepFastAndSlowPullsDistinct() {
        for (int duration:new int[]{148,242,812}) for (int cadence:new int[]{2,4,8,16}) {
            v.clear();
            for (int t=0;t<duration;t+=cadence)
                v.sample(t,594,973-488f*t/duration);
            v.release(duration,594,485,8000,14);
            assertEquals(-488000f/duration,v.vy,1f);
            assertEquals(duration!=812,v.vy < -1000);
        }
    }

    @Test public void barLiftAfterOvershootIsNotAllowedToForceClose() {
        for (int t=0;t<=240;t+=16) v.sample(t,594,973-2*t);
        v.release(246,594,514,8000,14);
        assertEquals(0,v.vy,0);
    }

    @Test public void subFrameLiftDoesNotTurnSlowCornerDropIntoPin() {
        FlingPath path=new FlingPath(1.75f);
        for (int sign:new int[]{1,-1}) for (int gap=0;gap<=3;gap++) {
            v.clear();
            float edge=sign>0 ? 1870 : 50;
            for (int t:new int[]{2191,2200,2208,2216,2225,2233})
                v.sample(t,edge-sign*911f*(2240-t)/2240,74);
            v.release(2233+gap,edge,74,8000,14);
            assertEquals(sign*911000f/2240,v.vx,1);
            path.resolve(edge,74,v.vx,v.vy,1920,1200,false);
            assertTrue(path.slow);
            assertFalse(path.pin);
        }
    }

    @Test public void subFrameLiftPreservesRealTossAndDeliberateReversal() {
        for (int gap=0;gap<=3;gap++) {
            v.clear();
            for (int t=0;t<=40;t+=8) v.sample(t,100+2*t,70);
            v.release(40+gap,185,70,8000,14);
            assertEquals(2000,v.vx,.1);
            v.clear();
            for (int t=0;t<=40;t+=8) v.sample(t,100+2*t,70);
            v.release(40+gap,132,70,8000,14);
            assertEquals(0,v.vx,0);
        }
    }

    private float toss(boolean mini,int first,int rebound,int delay,int dx) {
        v.clear();
        v.sample(0,0,first); v.sample(17,dx,251); v.sample(34,2*dx,183);
        v.release(34+delay,3*dx,183+rebound,8000,14,mini);
        return v.vy;
    }
    @Test public void cloverUpCorrectionOnlyAppliesToMini() {
        assertEquals(-120000f/44,toss(true,319,16,10,0),.01);
        assertEquals(0,toss(false,319,16,10,0),0);
    }
    @Test public void sustainedReversalOrWeakOrSidewaysThrowStillCancels() {
        assertEquals(0,toss(true,319,32,10,0),0);
        assertEquals(0,toss(true,319,16,18,0),0);
        assertEquals(0,toss(true,264,16,10,0),0);
        assertEquals(0,toss(true,319,16,10,52),0);
    }
    @Test public void gapDoesNotImportOldMomentum() {
        v.sample(0,0,800); v.sample(50,0,460); v.sample(188,0,100);
        v.release(200,0,100,8000,14,true);
        assertEquals(0,v.vy,0);
        v.release(212,0,76,8000,14,true);
        assertEquals(-1000,v.vy,0);
    }

    @Test public void independentAxesUseStrongestConsistentEstimate() {
        v.sample(0,0,200); v.sample(16,10,152); v.sample(32,24,112);
        v.release(40,40,104,8000,8);
        assertEquals(2000,v.vx,.01);
        assertEquals(-2400,v.vy,.01);
    }
    @Test public void ringWrapKeepsNewestTenWithoutLocalScale() {
        for (int i=0;i<100;i++) v.sample(i*2,10000+i*2,0);
        v.release(200,10200,0,8000,8);
        assertEquals(1000,v.vx,0); assertEquals(0,v.vy,0);
    }
    @Test public void duplicateTimeDoesNotDivideByZero() {
        v.sample(10,5,9); v.release(10,13,9,9000,8);
        assertEquals(0,v.vx,0);
        v.sample(30,40,9); v.release(30,43,9,9000,8);
        assertEquals(1500,v.vx,0);
    }
    @Test public void deliberateReversalDoesNotFireOldDirection() {
        v.sample(0,230,300); v.sample(16,140,300); v.sample(32,50,300);
        v.release(40,72,300,8000,8);
        assertEquals(0,v.vx,0);
        v.release(44,72,300,8000,8);
        assertEquals(0,v.vx,0);
    }
    @Test public void stallCancelAndInvalidSampleDiscardMomentum() {
        v.sample(1,0,0); v.sample(18,120,320);
        v.release(99,124,330,10000,8);
        assertEquals(0,v.vx,0); assertEquals(0,v.vy,0);
        v.sample(119,0,0); v.clear();
        v.release(135,100,100,10000,8); assertEquals(0,v.vx,0);
        v.sample(160,0,10); v.release(165,Float.NaN,120,8000,8);
        assertEquals(0,v.vy,0);
    }
    @Test public void staleOrOutOfOrderHistoryIsNotReused() {
        v.sample(12,0,0); v.sample(250,800,800);
        v.release(265,800,800,9000,8);
        assertEquals(0,v.vx,0);
        v.sample(300,123,88); v.release(299,0,0,9000,8);
        assertEquals(0,v.vx,0);
    }
    @Test public void clampedTraceEntersMiniExitOnlyAfterActualUpwardThrow() {
        v.sample(0,150,510); v.sample(15,150,380); v.sample(32,150,250);
        v.release(43,150,150,6000,8);
        assertEquals(-6000,v.vy,0);
        FlingPath path=new FlingPath(1.75f);
        path.resolve(150,150,v.vx,v.vy,1200,1920,true);
        assertTrue(path.exit); assertFalse(path.pin);
    }
}
