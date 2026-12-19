package dev.e7g.padflow;

import org.junit.Test;
import static dev.e7g.padflow.CornerDrop.*;
import static dev.e7g.padflow.Motion.FREE;
import static dev.e7g.padflow.Motion.Grip.BAR;
import static org.junit.Assert.*;

public class BarFeedbackTest {
    private final BarFeedback bar=new BarFeedback();

    @Test public void distanceIsAfterTheQuarterStepInPhysicalPixels() {
        bar.begin(100,0,0);
        // sqrt(12^2+16^2)*.75 = 15. Exact boundary does not enter.
        assertFalse(bar.move(108,12,-16,SWITCH));
        assertFalse(bar.mini());
        assertTrue(bar.move(116,12,-16,SWITCH));
        assertTrue(bar.mini());
        assertEquals(-1,bar.deadline());
    }

    @Test public void horizontalDriftContributesEvenWhenVerticalMotionStops() {
        bar.begin(0,100,500);
        assertFalse(bar.move(8,150,500,SWITCH));
        assertFalse(bar.move(16,200,500,SWITCH));
        assertFalse(bar.mini());
    }

    @Test public void latchedUntilThresholdReversed() {
        bar.begin(0,100,500);
        assertTrue(bar.move(16,100,496,SWITCH));
        assertFalse(bar.move(32,200,400,SWITCH));
        assertTrue(bar.mini());
        assertTrue(bar.move(48,200,680,FREE));
        assertFalse(bar.mini());
        assertFalse(bar.move(64,200,700,FREE));
        assertFalse(bar.move(80,200,390,SWITCH));
        assertFalse(bar.mini());
    }

    @Test public void quietHoldHonorsLatestEventAndOnlyTicksOnce() {
        bar.begin(0,100,1000);
        assertFalse(bar.move(10,100,900,SWITCH));
        assertEquals(211,bar.deadline());
        assertFalse(bar.move(30,100,820,SWITCH));
        assertFalse(bar.settle(211));
        assertFalse(bar.settle(230));
        assertTrue(bar.settle(231));
        assertFalse(bar.settle(232));
        assertEquals(-1,bar.deadline());
        assertTrue(bar.mini());
    }

    @Test public void staleCheckAfterGestureOrRetreatDoesNothing() {
        bar.begin(10,960,1075);
        bar.move(20,940,455,SWITCH);
        bar.move(30,960,1010,FREE);
        assertFalse(bar.settle(230));
        bar.move(40,940,455,SWITCH);
        bar.clear();
        assertFalse(bar.settle(999));
        assertFalse(bar.mini());
        assertFalse(bar.full());
    }

    @Test public void fullscreenTicksOnEntryNotOnRetraction() {
        bar.begin(0,300,300);
        assertTrue(bar.move(8,300,350,FULL));
        assertFalse(bar.move(16,300,370,FULL));
        assertTrue(bar.full());
        assertFalse(bar.move(24,300,310,FREE));
        assertFalse(bar.full());
        assertTrue(bar.move(32,300,350,FULL));
        assertFalse(bar.settle(300));
    }

    @Test public void badInputClearsAndNextGrabIsFresh() {
        bar.begin(0,20,80);
        bar.move(10,20,70,SWITCH);
        assertTrue(bar.mini());
        assertFalse(bar.move(11,Float.NaN,50,SWITCH));
        assertFalse(bar.mini());
        bar.begin(20,80,900);
        assertFalse(bar.move(30,80,500,SWITCH));
        assertFalse(bar.mini());
        bar.begin(50,80,500);
        assertFalse(bar.settle(240));
    }

    @Test public void quickPassDoesNotAnnounceMiniOrChangeRelease() {
        Motion m=picker();
        bar.begin(0,960,1075);
        for(int i=1;i<=35;i++) {
            float dx=-98*i/35f,dy=-620*i/35f;
            m.drag(BAR,dx,dy);
            assertFalse(bar.move(i*8,960+dx,1075+dy,m.barHint(dx,dy,1075)));
        }
        assertEquals(SWITCH,m.barHint(-98,-620,1075));
        assertFalse(bar.mini());
        assertEquals(Motion.Action.CLOSE,m.end(BAR,862,455,-98,-620,0,-1850,false,1));
    }

    @Test public void slowPullEntersOnceThenReversesWithoutChangingTaskMode() {
        Motion m=picker();
        bar.begin(0,960,1075);
        int ticks=0;
        for(int i=1;i<=310;i++) {
            m.drag(BAR,0,-2*i);
            if (bar.move(i*8,960,1075-2*i,m.barHint(0,-2*i,1075))) ticks++;
        }
        assertTrue(bar.mini());
        assertEquals(1,ticks);
        assertEquals(Motion.Mode.NORMAL,m.mode);
        m.drag(BAR,0,-150);
        assertTrue(bar.move(2500,960,925,m.barHint(0,-150,1075)));
        assertFalse(bar.mini());
        assertEquals(Motion.Action.NONE,m.end(BAR,960,925,0,-150,0,0,false,1));
        assertEquals(Motion.Mode.NORMAL,m.mode);
    }

    @Test public void lateFlingStillWinsAfterAQuietPreview() {
        Motion m=picker();
        bar.begin(0,960,1075);
        bar.move(40,862,455,SWITCH);
        assertTrue(bar.settle(241));
        m.drag(BAR,-98,-740);
        assertEquals(Motion.Action.CLOSE,m.end(BAR,862,335,-98,-740,0,-1500,false,1));
    }

    private static Motion picker() {
        Motion m=new Motion(1.75f);
        m.sync(0,49,1920,1102,631,1053,644,49,1920,1200);
        m.begin();
        return m;
    }
}
