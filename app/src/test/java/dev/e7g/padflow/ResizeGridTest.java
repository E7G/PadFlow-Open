package dev.e7g.padflow;

import org.junit.Test;
import java.util.Random;
import static dev.e7g.padflow.Motion.Action.*;
import static dev.e7g.padflow.Motion.Grip.*;
import static org.junit.Assert.*;

public class ResizeGridTest {
    private static Motion task(boolean flex) {
        Motion m=new Motion(1.75f);
        m.sync(0,45,1920,1102,718,888,601,156,1920,1200);
        m.limits(-1,-1,220,flex);
        m.begin();
        return m;
    }

    private static Motion.Action release(Motion m,Motion.Grip g,float dx,float dy) {
        m.drag(g,dx,dy);
        return m.end(g,(g==LEFT ? 630 : 1291)+dx,1023+dy,dx,dy,0,0,false,0);
    }

    @Test public void tieDownSnapInsideAndNonGridFallback() {
        ResizeGrid g=new ResizeGrid(1.75f);
        assertEquals(700,g.snap(717.5f,400,1000,800),0);
        assertEquals(735,g.snap(717.6f,400,1000,800),0);
        assertEquals(735,g.snap(709,704,1000,800),0);
        assertEquals(700,g.snap(729,400,729,800),0);
        assertEquals(713,g.snap(713,710,723,800),0);
        assertEquals(718,g.snap(721,400,1000,718),0);
    }

    @Test public void horizontalDragDoesNotChangeHeight() {
        Motion m=task(true);
        assertEquals(COMMIT,release(m,RIGHT,259,0));
        assertEquals(977,m.scaleX()*m.w,.001f);
        m.step(210_000_000);
        assertEquals(980,m.scaleX()*m.w,.001f);
        assertEquals(1,m.scale,0);
        assertEquals(601,m.x,0);
    }

    @Test public void leftGripKeepsRightEdgeThroughoutSpring() {
        Motion m=task(true);
        assertEquals(COMMIT,release(m,LEFT,-220,-180));
        for (int i=0;i<=220;i+=5) {
            m.step(i*1_000_000L);
            assertEquals(1319,m.x+m.w*m.scaleX(),.001f);
            assertEquals(156,m.y,.001f);
        }
        // Diagonal at 938/708 now selects the 4:3 level, not the grid.
        assertEquals(944,m.w*m.scaleX(),.001f);
        assertEquals(708,m.h*m.scale,.001f);
    }

    @Test public void verticalDragKeepsOffGridWidth() {
        Motion m=task(true);
        assertEquals(COMMIT,release(m,RIGHT,3,-293));
        m.step(Long.MAX_VALUE);
        assertEquals(718,m.scaleX()*m.w,.001f);
        assertEquals(595,m.scale*m.h,.001f);
    }

    @Test public void unsupportedKeepsAspect() {
        Motion m=task(false);
        release(m,RIGHT,259,0);
        m.step(Long.MAX_VALUE);
        assertEquals(m.scale,m.scaleX(),0);
        m=task(true);
        m.limits(800,400,0,true);
        m.drag(LEFT,-60,-160);
        assertEquals(m.scale,m.scaleX(),0);
    }

    @Test public void diagonalMiniNeedsBothAxesAndCanRetreat() {
        Motion m=task(true);
        m.drag(RIGHT,-520,0); assertFalse(m.resizeToMini());
        m.drag(RIGHT,0,-650); assertFalse(m.resizeToMini());
        m.drag(RIGHT,-520,-650); assertTrue(m.resizeToMini());
        m.drag(RIGHT,-300,-200); assertFalse(m.resizeToMini());
        assertEquals(NONE,release(m,RIGHT,-520,-650));
        m.step(Long.MAX_VALUE);
        assertEquals(Motion.Mode.MINI,m.mode);
        assertEquals(m.scale,m.scaleX(),0);
        m.begin();
        m.end(MOVE,0,0,0,0,0,0,true,0);
        m.step(Long.MAX_VALUE);
        assertEquals(1,m.scaleX(),0);
    }

    @Test public void regrabAndCancelRetainNoResidualWidth() {
        Motion m=task(true);
        release(m,LEFT,-220,-180);
        m.step(31_000_000);
        float w=m.scaleX(),h=m.scale;
        m.begin(); m.drag(LEFT,0,0);
        assertEquals(w,m.scaleX(),.0001f);
        assertEquals(h,m.scale,.0001f);
        m.drag(LEFT,-90,-150);
        assertEquals(1319,m.x+m.w*m.scaleX(),.001f);
        m.cancel(); m.step(Long.MAX_VALUE);
        assertEquals(1,m.scaleX(),0);
        assertEquals(601,m.x,0);
    }

    @Test public void fullCarriesVisualWidthAndResyncClearsTransform() {
        Motion m=task(true);
        assertEquals(FULL,release(m,RIGHT,600,157));
        ExitPose p=new ExitPose(1,0,new Object(),0,m);
        assertEquals(Math.min(1920,Math.round(m.x+m.w*m.scaleX())),p.right);
        assertNotEquals(Math.round(m.x+m.w*m.scale),p.right);
        m.sync(0,45,1200,1800,640,920,120,170);
        assertEquals(1,m.scaleX(),0);
    }

    @Test public void randomizedLandingsRespectSizeAnchorAndDisplay() {
        Random rng=new Random(15);
        for (int i=0;i<10_000;i++) {
            Motion m=task(true);
            Motion.Grip g=rng.nextBoolean()?LEFT:RIGHT;
            if (release(m,g,rng.nextInt(3000)-1500,rng.nextInt(2500)-1250)!=COMMIT) continue;
            m.step(Long.MAX_VALUE);
            float w=m.w*m.scaleX(),h=m.h*m.scale;
            assertTrue(w>=384.99f && h>=437.49f && m.x>=0 && m.x+w<=1920.01f && m.y+h<=1102.01f);
            assertTrue(w<=h*2+.01f && h<=w*2+.01f);
            assertEquals(g==LEFT ? 1319 : 601,g==LEFT ? m.x+w : m.x,.001f);
        }
    }
}
