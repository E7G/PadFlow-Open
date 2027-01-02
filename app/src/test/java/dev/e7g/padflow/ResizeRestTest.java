package dev.e7g.padflow;

import org.junit.Test;
import static org.junit.Assert.*;
import static dev.e7g.padflow.Motion.Grip.*;
import static dev.e7g.padflow.Motion.Action.COMMIT;

public class ResizeRestTest {
    @Test public void heldTitleTracksLastValidDisplacementThroughGrowth() {
        ResizePress held=ResizePress.start(MOVE,true,540,627,77,false);
        assertTrue(held.track(true,77,541,629,20));
        assertFalse(held.translating());
        assertTrue(held.track(true,77,540,723,20));
        assertTrue(held.translating());
        assertFalse(held.track(true,78,440,615,20));
        assertFalse(held.track(false,77,440,615,20));
        assertFalse(held.track(true,77,Float.NaN,615,20));
        assertEquals(0,held.dx,0);
        assertEquals(96,held.dy,0);
        assertFalse(held.released());
        assertTrue(held.releaseInside(-261,-505,169,255));
        assertTrue(held.released());
        assertFalse(held.releaseInside(-261,-505,169,255));
        assertFalse(held.track(true,77,540,627,20));
        assertEquals(96,held.dy,0);
    }

    @Test public void queuedTranslationIsNotAFlingCornerMouseOrTap() {
        ResizePress held=ResizePress.start(MOVE,true,540,627,90,false);
        assertFalse(held.releaseInside(-261,-505,169,255));
        assertTrue(held.tap());
        assertTrue(held.track(true,90,540,940,20));
        assertFalse(held.releaseInside(-261,-505,169,255));
        for (ResizePress p:new ResizePress[]{ResizePress.start(MOVE,true,540,627,90,true),
                ResizePress.start(LEFT,false,540,627,90,false),
                ResizePress.start(RIGHT,false,540,627,90,false)}) {
            assertTrue(p.track(p.grip==MOVE,90,540,723,20));
            assertFalse(p.translating());
            assertFalse(p.releaseInside(-261,-505,169,255));
        }
    }

    @Test public void projectedGripDoesNotStepWhenNewBufferArrives() {
        for (int dx:new int[]{-1000,-211,0,93,1000}) for (int dy:new int[]{-900,-33,96,1800}) {
            Motion m=new Motion(2.5f);
            m.sync(0,70,1080,2080,558,1080,261,575,1080,2160);
            float x=m.titleX(261,650,dx),y=m.titleY(575,1250,dy);
            m.sync(0,70,1080,2080,650,1250,261,575,1080,2160);
            m.beginTitle(false);
            m.drag(MOVE,dx,dy);
            assertEquals(x,m.x,.001);
            assertEquals(y,m.y,.001);
            assertTrue(x>=120-650 && x<=1080-120 && y>=70 && y<=2080-90);
        }
    }

    private static Motion lastFrame(Motion.Grip side,float sent,float finger,boolean restart) {
        Motion m=new Motion(1.75f);
        m.sync(0,49,1920,1102,631,1053,644,49,1920,1200);
        m.limits(-1,-1,220,true);
        m.begin();
        float sign=side==LEFT ? -1 : 1;
        m.drag(side,sign*(sent-631),0);
        m.submittedResize();
        if (restart) { m.cancel(); m.begin(); }
        float dx=sign*(finger-631);
        m.drag(side,dx,0);
        assertEquals(finger,m.w*m.scaleX(),.001);
        assertEquals(COMMIT,m.end(side,(side==LEFT?677:1241)+dx,1080,dx,0,0,0,false,0));
        return m;
    }

    @Test public void unseenMotionCannotBounceOffAnAlreadySubmittedGridLine() {
        for (Motion.Grip side:new Motion.Grip[]{LEFT,RIGHT}) {
            for (int sent:new int[]{870,875,877,881,885}) {
                Motion m=lastFrame(side,sent,881,false);
                assertEquals(875,m.finalWidth(),.001);
                assertEquals(Math.max(875,Math.min(sent,881)),m.w*m.scaleX(),.001);
                float prior=sent;
                for (long ns=0;ns<=225_000_000;ns+=8_000_000) {
                    m.step(ns);
                    float width=m.w*m.scaleX();
                    assertTrue(Math.abs(width-875)<=Math.abs(prior-875)+.001);
                    assertEquals(side==LEFT?1275:644,m.x+(side==LEFT?width:0),.001);
                    prior=width;
                }
                assertEquals(875,prior,.001);
            }
        }
    }

    @Test public void actualUpChoosesGridAndOldSubmissionsExpire() {
        assertEquals(910,lastFrame(RIGHT,875,894,false).finalWidth(),.001);
        Motion again=lastFrame(LEFT,875,881,true);
        assertEquals(881,again.w*again.scaleX(),.001);
        assertTrue(again.animating());
    }

    @Test public void verticalSnapDoesNotSuppressElasticOvershootOrLevelSelection() {
        ResizeGrid g=new ResizeGrid(1.75f);
        assertTrue(g.prepare(718,888,385,385,1300,980,.3f,1200));
        g.drag(718,735,718,888,718,888);
        g.submitted();
        g.drag(718,730,718,888,718,888);
        assertEquals(735,g.releaseHeight(),.001);
        g.drag(718,980,718,888,718,888);
        g.submitted();
        g.drag(718,990,718,888,718,888);
        assertTrue(g.releaseHeight()>980);
        g.drag(600,800,718,888,718,888);
        g.submitted();
        g.drag(605,800,718,888,718,888);
        assertEquals(RatioLevels.PORTRAIT,g.levels.hint);
        assertEquals(605,g.releaseWidth(),.001);
    }

    private static Motion release(Motion.Grip side,float distance,float height) {
        Motion m=new Motion(1.75f);
        m.sync(0,49,1920,1102,718,888,601,156,1920,1200);
        m.limits(-1,-1,220,true);
        m.begin();
        float dx=side==LEFT ? -distance : distance;
        m.drag(side,dx,height);
        assertEquals(COMMIT,m.end(side,(side==LEFT?635:1285)+dx,1021+height,dx,height,0,0,false,0));
        assertTrue(m.changingAspect());
        return m;
    }

    @Test public void smallDistanceAloneCannotEndTheReturn() {
        for (Motion.Grip g:new Motion.Grip[]{LEFT,RIGHT}) {
            Motion m=release(g,163,0);
            assertEquals(881,m.w*m.scaleX(),.001);
            assertEquals(875,m.finalWidth(),.001);
            m.step(120_000_000);
            assertTrue(m.animating());
            assertTrue(Math.abs(m.w*m.scaleX()-875)<.375);
            m.step(121_000_000);
            assertFalse(m.animating());
            assertEquals(875,m.w*m.scaleX(),.001);
            assertEquals(g==LEFT?444:601,m.x,.001);
            assertEquals(888,m.h*m.scale,.001);
            assertFalse(m.keepBuffer());
        }
    }

    @Test public void checksTheVerticalEdgeEvenIfWidthAlreadyFits() {
        Motion m=release(LEFT,0,-136);
        assertEquals(718,m.finalWidth(),.001);
        assertEquals(735,m.finalHeight(),.001);
        m.step(147_000_000);
        assertTrue(m.animating());
        m.step(148_000_000);
        assertFalse(m.animating());
        assertEquals(735,m.h*m.scale,.001);
        assertEquals(601,m.x,.001);
    }

    @Test public void onlySubpixelTailsAreSkippedAtDifferentRefreshRates() {
        for (int hz:new int[]{60,90,120,144}) for (int delta=20;delta<=455;delta+=3) {
            Motion m=release(LEFT,delta,0);
            float dest=m.finalX(),width=m.finalWidth();
            for (int i=0;m.animating();i++) {
                assertTrue(i<40);
                long t=i*1_000_000_000L/hz;
                m.step(t);
                if (!m.animating() && t<210_000_000L) {
                    Motion previous=release(LEFT,delta,0);
                    previous.step(Math.max(0,t-1_000_000_000L/hz));
                    assertEquals(dest,previous.x,.5f);
                    assertEquals(width,previous.w*previous.scaleX(),.5f);
                }
            }
            assertEquals(dest,m.x,.001);
            assertEquals(width,m.w*m.scaleX(),.001);
            assertEquals(1319,m.x+m.w*m.scaleX(),.001);
        }
    }

    @Test public void grabBeforeEquilibriumStillOwnsTheOriginalDestination() {
        Motion m=release(LEFT,163,0);
        m.step(116_000_000);
        m.beginMove(true);
        assertTrue(m.finishCaughtDrop(124_000_000,true));
        assertFalse(m.animating());
        assertEquals(444,m.x,.001);
        assertEquals(875,m.w*m.scaleX(),.001);
    }

    @Test public void onlyMatchingContactsCanFinishAHeaderTap() {
        ResizePress p=ResizePress.start(MOVE,true,836,70,11,false);
        assertNotNull(p);
        assertTrue(p.track(true,11,845,72,10));
        assertTrue(p.tap());
        assertTrue(p.track(true,11,846,71,10));
        assertTrue(p.track(true,11,836,70,10));
        assertFalse(p.tap());
        assertFalse(p.track(false,11,836,70,10));
        assertFalse(p.track(true,12,836,70,10));
        assertFalse(p.track(true,11,Float.NaN,70,10));
    }

    @Test public void onlyHeaderAndCornersCanResumeAndCornerIsNeverAClick() {
        for (Motion.Grip side:new Motion.Grip[]{LEFT,RIGHT}) {
            ResizePress p=ResizePress.start(side,false,623,1014,41,true);
            assertTrue(p.mouse);
            assertTrue(p.track(false,41,623,1014,9));
            assertFalse(p.tap());
            assertNull(ResizePress.start(side,true,623,1014,41,false));
        }
        assertNull(ResizePress.start(MOVE,false,623,1014,41,false));
        assertNull(ResizePress.start(BAR,false,623,1014,41,false));
        assertNull(ResizePress.start(null,true,0,0,41,false));
        assertNull(ResizePress.start(MOVE,true,Float.POSITIVE_INFINITY,0,41,false));
    }
}
