package dev.e7g.padflow;

import org.junit.Test;
import static org.junit.Assert.*;

public class SideLandingTest {
    private final Object key=new Object();
    private final SideLanding.Plan plan=new SideLanding.Plan(200,1,1920,1200,718,888,1159,
            key,0,601,156,718,888);

    private Motion slide(float rate) {
        Motion m=new Motion(1.75f);
        m.sync(0,49,1920,1130,718,888,601,156,1920,1200);
        assertTrue(m.slideLinked(406,156,0,rate));
        return m;
    }

    @Test public void firstPulseIsIndependentOfBinderPhase() {
        for (int ms=-2;ms<=21;ms++) {
            Motion a=slide(60);
            for (int i=0;i<4;i++) {
                a.stepLinked(ms*1_000_000L+i*16_666_667L);
                if (i==0) assertEquals(569,a.x,1);
            }
            assertTrue(a.x+718<=1159);
            assertEquals(156,a.y,0);
            assertEquals(1,a.scale,0);
        }
    }

    @Test public void noOvershootOrGiantCatchupAndNoEarlyFinish() {
        for (int rate:new int[]{60,90,120,144}) {
            Motion a=slide(rate);
            float previous=a.x;
            long period=Math.round(1e9/rate);
            for (long t=0;t<=SideArrival.FADE_MS*1_000_000L;t+=period) {
                a.stepLinked(t);
                assertTrue(a.x>=406 && a.x<=previous && previous-a.x<56);
                if (t<90_000_000L) assertTrue(a.animating());
                previous=a.x;
            }
            assertEquals(406,a.x,0);
            assertFalse(a.animating());
        }
        Motion a=slide(Float.NaN);
        a.stepLinked(1);
        float first=a.x;
        a.stepLinked(1);
        a.stepLinked(0);
        assertEquals(first,a.x,0);
        a.stepLinked(60_000_000L);
        assertTrue(first-a.x<60);
        a.stepLinked(200_000_000L);
        assertEquals(406,a.x,0);
        assertFalse(a.animating());
    }

    @Test public void peakTravelIsSpreadWithoutDelayingClearance() {
        for (int rate:new int[]{60,90,120,144}) {
            Motion a=slide(rate);
            long period=Math.round(1e9/rate);
            float x=a.x;
            for (int i=1;i<=rate/6;i++) {
                a.stepLinked((i-1)*period);
                assertTrue(x-a.x<=195*14*period*1e-9+.001);
                if (i*period>=66_666_666L) assertTrue(a.x+718<=1159);
                x=a.x;
            }
        }
        for (int i=0;i<=1400;i++) {
            double s=i/10000d;
            float before=DockPose.linkedPosition(s);
            float after=DockPose.linkedPosition(s+1d/30);
            assertTrue(after>=before && after<=1);
            assertTrue((after-before)*195<90);
            if (s>=.070) assertEquals(DockPose.approach(s),before,0);
        }
    }

    @Test public void joinsAreContinuousInSpeedInEitherDirection() {
        for (double s:new double[]{.009,.060,.070}) {
            double dt=.00001;
            float center=DockPose.linkedPosition(s);
            double incoming=(center-DockPose.linkedPosition(s-dt))/dt;
            double outgoing=(DockPose.linkedPosition(s+dt)-center)/dt;
            assertEquals(incoming,outgoing,.03);
        }
        Motion left=slide(60);
        Motion right=new Motion(1.75f);
        right.sync(0,49,1920,1130,718,888,406,156,1920,1200);
        assertTrue(right.slideLinked(601,156,0,60));
        for (long ns=0;ns<=150_000_000L;ns+=16_666_667L) {
            left.stepLinked(ns);
            right.stepLinked(ns);
            assertEquals(1007,left.x+right.x,.001);
        }
    }

    @Test public void regularLayoutStillUsesFullDurationAndNewLinkResetsClock() {
        Motion a=slide(60);
        a.stepLinked(10);
        a.cancel();
        assertTrue(a.slideTo(406,156,0));
        a.step(140_000_000L);
        assertTrue(a.animating());
        a.step(200_000_000L);
        assertFalse(a.animating());
        assertTrue(a.slideLinked(601,156,300_000_000L,60));
        a.stepLinked(301_000_000L);
        assertEquals(438,a.x,1);
    }

    @Test public void abortRestoresOriginalAndRegrabKeepsTheVisibleOrigin() {
        Motion a=slide(60);
        for (int i=0;i<6;i++) a.stepLinked(i*16_666_667L);
        assertTrue(a.x<601 && a.x>406);
        a.cancel();
        assertEquals(601,a.x,0);
        assertFalse(a.animating());
        Motion b=slide(60);
        for (int i=0;i<7;i++) b.stepLinked(i*16_666_667L);
        float grab=b.x;
        b.beginMove(true);
        assertEquals(grab,b.x,0);
        b.drag(Motion.Grip.MOVE,15,0);
        assertEquals(grab+15,b.x,.001);
    }

    @Test public void shellLifetimeAndExactGeometryOnly() {
        assertTrue(plan.current(key,0,1,400,601,156,718,888));
        assertFalse(plan.current(new Object(),0,1,400,601,156,718,888));
        assertFalse(plan.current(key,1,1,400,601,156,718,888));
        assertFalse(plan.current(key,0,3,400,601,156,718,888));
        assertFalse(plan.current(key,0,1,400,600,156,718,888));
        assertFalse(plan.current(key,0,1,8201,601,156,718,888));
        assertTrue(plan.target(1159,156,718,888));
        assertFalse(plan.target(1160,156,718,888));
        assertFalse(plan.target(1159,156,718,889));
        assertArrayEquals(new long[]{200,1,1920,1200,718,888,1159},plan.hint());
    }

    @Test public void peerHasRoomOnEitherSideOrStaysStill() {
        assertEquals(406,plan.destination(0,1920,35));
        assertEquals(601,plan.destination(445,1920,35));
        assertEquals(753,new SideLanding.Plan(200,1,1920,1200,718,888,0,key,0,601,156,718,888)
                .destination(0,1920,35));
        assertEquals(737,new SideLanding.Plan(200,1,1920,1200,718,888,0,key,0,737,260,446,680)
                .destination(0,1920,35));
    }

    @Test public void reserveRailAndPermitOnlyPeerToSlide() {
        assertEquals(1160,SideLanding.predict(0,1878,718,601,1319,35,1920));
        assertEquals(0,SideLanding.predict(0,1878,718,670,1388,35,1920));
        assertEquals(-1,SideLanding.predict(0,1400,718,370,1088,35,1920));
    }

    @Test public void keepThePeerStillWhenEitherStripFits() {
        assertEquals(0,SideLanding.predict(0,1878,718,737,1183,35,1920));
        assertEquals(1153,SideLanding.predict(0,1878,718,400,1118,35,1920));
        assertEquals(20,SideLanding.predict(20,1480,718,738,1456,35,1920));
        assertEquals(-1,SideLanding.predict(0,1878,718,1202,1920,35,1920));
    }

    @Test public void staleOrIncompatibleHintFallsBackToCenter() {
        long[] hint={200,1,1920,1200,718,888,1160};
        assertEquals(1160,SideLanding.select(hint,250,1,1920,1200,718,888,601,false));
        assertEquals(601,SideLanding.select(hint,199,1,1920,1200,718,888,601,false));
        assertEquals(601,SideLanding.select(hint,8201,1,1920,1200,718,888,601,false));
        assertEquals(601,SideLanding.select(hint,250,3,1920,1200,718,888,601,false));
        assertEquals(601,SideLanding.select(hint,250,1,1920,1200,718,888,601,true));
        assertEquals(601,SideLanding.select(hint,250,1,1920,1200,718,889,601,false));
        hint[6]=Long.MAX_VALUE;
        assertEquals(601,SideLanding.select(hint,250,1,1920,1200,718,888,601,false));
    }
}
