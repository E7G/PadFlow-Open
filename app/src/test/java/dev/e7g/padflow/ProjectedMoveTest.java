package dev.e7g.padflow;

import org.junit.Test;
import static org.junit.Assert.*;
import static dev.e7g.padflow.Motion.Grip.*;

public class ProjectedMoveTest {
    private final Motion m=new Motion(1.75f);

    @Test public void cloverFittedMoveUsesPhysicalPixelsAndKeepsBuffer() {
        m.sync(0,49,1920,1102,633,1057,644,96,1920,1200);
        assertTrue(m.fit.active());
        assertTrue(m.translationOnly());
        m.begin();
        for (int dx=1;dx<=460;dx++) {
            m.drag(MOVE,dx,0);
            assertEquals(644+dx,m.x,0);
            assertEquals(49,m.y,0);
            assertTrue(m.translationOnly());
            assertFalse(m.atHome());
        }
        assertEquals(Motion.Action.COMMIT,m.end(MOVE,1420,70,460,0,0,0,false,0));
        m.step(Long.MAX_VALUE);
        assertTrue(m.keepBuffer());
        m.sync(0,49,1920,1102,633,1057,1104,49,1920,1200);
        assertTrue(m.atHome());
        assertTrue(m.fit.active());
        assertEquals(1104,m.x,0);
    }

    @Test public void largeProjectionReversalDoesNotScaleOrFeedBackPosition() {
        m.sync(0,49,1200,1822,1750,900,0,380,1200,1920);
        assertTrue(m.scale<.65f);
        m.begin();
        MoveSample s=new MoveSample();
        for (int i=1;i<=3;i++) {
            m.drag(MOVE,0,i*4);
            s.add(8_000_000L*i,m.x,m.y);
        }
        assertTrue(m.translationOnly());
        assertEquals(4_000_000L,s.sample(20_000_000L,m.x,m.y,m.density));
        assertEquals(m.homeY+10,s.y,0);
        assertEquals(m.homeY+12,m.y,0);
        m.drag(MOVE,0,-4);
        s.add(32_000_000L,m.x,m.y);
        assertEquals(0,s.sample(28_000_000L,m.x,m.y,m.density));
        assertEquals(m.homeY-4,s.y,0);
        assertTrue(m.keepBuffer());
    }

    @Test public void excludeMiniHandoffAndTransientScaleEvenInsideRoundingTolerance() {
        m.sync(0,49,1920,1102,633,1057,644,96,1920,1200);
        m.scale-=.0001f;
        assertTrue(m.keepBuffer());
        assertFalse(m.translationOnly());
        m.cancel();
        m.begin();
        m.end(MOVE,0,0,0,0,0,0,true,0);
        assertFalse(m.translationOnly());
        m.step(Long.MAX_VALUE);
        assertFalse(m.translationOnly());
        m.begin();
        m.end(MOVE,0,0,0,0,0,0,true,500_000_000L);
        m.step(560_000_000L);
        assertFalse(m.translationOnly());
        m.begin();
        assertFalse(m.translationOnly());
        m.cancel();
        assertTrue(m.translationOnly());
    }

    @Test public void exactNativeScaleStillNeedsNoResizeOrProjection() {
        m.sync(0,49,1920,1102,718,888,601,156,1920,1200);
        m.begin();
        m.drag(MOVE,300,25);
        assertTrue(m.translationOnly());
        assertFalse(m.fit.active());
        m.cancel();
        m.limits(0,0,0,true);
        m.begin();
        m.drag(RIGHT,96,0);
        assertFalse(m.translationOnly());
    }
}
