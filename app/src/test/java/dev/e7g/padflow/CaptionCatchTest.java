package dev.e7g.padflow;

import org.junit.Test;

import static dev.e7g.padflow.Motion.Action.*;
import static dev.e7g.padflow.Motion.Grip.*;
import static org.junit.Assert.*;

public class CaptionCatchTest {
    private static Motion picker() {
        Motion m=new Motion(1.75f);
        m.sync(0,49,1920,1102,633,1057,644,49,1920,1200);
        m.limits(-1,-1,220,true);
        return m;
    }

    private static Motion resize(Motion.Grip side) {
        Motion m=picker();
        float dx=side==LEFT ? -250 : 250;
        m.begin();
        m.drag(side,dx,0);
        assertEquals(COMMIT,m.end(side,side==LEFT?427:1491,1080,dx,0,0,0,false,0));
        assertEquals(875,m.finalWidth(),.001);
        assertEquals(1053,m.finalHeight(),.001);
        return m;
    }

    @Test public void bothCornersKeepGridDestinationAfterHeaderTapAtAnyTime() {
        for (Motion.Grip side:new Motion.Grip[]{LEFT,RIGHT}) for (int ms=0;ms<=210;ms++) {
            Motion m=resize(side);
            float x=m.finalX(),y=m.finalY();
            long t=ms*1_000_000L;
            m.step(t);
            float left=m.x,right=m.x+m.w*m.scaleX();
            m.beginMove(true);
            assertFalse(m.animating());
            assertTrue(m.finishCaughtDrop(t,true));
            assertFalse(m.finishCaughtDrop(t,true));
            assertEquals(left,m.x,2.001);
            assertEquals(right,m.x+m.w*m.scaleX(),2.001);
            m.step(t+160_000_000L);
            assertFalse(m.animating());
            assertEquals(x,m.x,.001);
            assertEquals(y,m.y,.001);
            assertEquals(875,m.w*m.scaleX(),.001);
            assertEquals(1053,m.h*m.scale,.001);
            assertFalse(m.keepBuffer());
        }
    }

    @Test public void pureHeightChangeDoesNotNeedOriginChange() {
        Motion m=new Motion(1.75f);
        m.sync(0,49,1920,1102,718,888,601,156,1920,1200);
        m.limits(-1,-1,220,true);
        m.begin();
        m.drag(RIGHT,3,-293);
        assertEquals(COMMIT,m.end(RIGHT,1294,730,3,-293,0,0,false,0));
        m.step(50_000_000);
        m.beginMove(true);
        assertTrue(m.finishCaughtDrop(55_000_000,false));
        assertFalse(m.animating());
        assertEquals(718,m.finalWidth(),.001);
        assertEquals(595,m.finalHeight(),.001);
        assertEquals(601,m.x,0);
        assertEquals(156,m.y,0);
    }

    @Test public void newDragUsesFingerNotStaleMenu() {
        Motion m=resize(RIGHT);
        m.step(24_000_000);
        float x=m.x;
        m.beginMove(true);
        m.drag(MOVE,130,0);
        assertEquals(x+130,m.x,.001);
        assertFalse(m.finishCaughtDrop(30_000_000,true));
        assertEquals(COMMIT,m.end(MOVE,1212,70,130,0,0,0,false,90_000_000));
        m.step(Long.MAX_VALUE);
        assertEquals(875,m.finalWidth(),.001);
        assertTrue(m.x>770);
    }

    @Test public void slideRegrabKeepsDisplayedFrameAndApproachesTargetMonotonically() {
        Motion m=picker();
        assertTrue(m.slideTo(1135,49,0));
        m.step(30_000_000L);
        float left=m.x;
        m.beginMove(true);
        assertTrue(m.finishCaughtDrop(60_000_000L,true));
        assertEquals(left,m.x,.001);
        for (long t=60_000_000L;t<=220_000_000L;t+=1_000_000L) {
            m.step(t);
            assertTrue(m.x>=left && m.x<=1135);
            left=m.x;
        }
        assertEquals(1135,m.x,0);
        assertTrue(m.keepBuffer());
    }

    @Test public void barThenHeaderCannotLoseTheFirstResize() {
        Motion m=resize(LEFT);
        float x=m.finalX();
        m.step(40_000_000L);
        m.beginBar(true);
        m.drag(BAR,0,-40);
        assertEquals(COMMIT,m.end(BAR,835,1040,0,-40,0,0,false,130_000_000L));
        m.step(154_000_000L);
        m.beginMove(true);
        assertTrue(m.finishCaughtDrop(160_000_000L,true));
        m.step(Long.MAX_VALUE);
        assertEquals(x,m.x,.001);
        assertEquals(875,m.finalWidth(),.001);
    }

    @Test public void cancelledOrUncommittedGestureCannotReplayAResize() {
        for (int path=0;path<4;path++) {
            Motion m=resize(RIGHT);
            m.step(22_000_000);
            m.beginMove(path!=0);
            if (path==1) m.cancel();
            if (path==2) m.hide();
            if (path==3) m.sync(0,49,1200,1822,633,1057,320,105,1200,1920);
            assertFalse(m.finishCaughtDrop(50_000_000,true));
        }
    }
}
