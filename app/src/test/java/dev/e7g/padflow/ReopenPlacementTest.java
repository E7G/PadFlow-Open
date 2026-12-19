package dev.e7g.padflow;

import org.junit.Test;
import static org.junit.Assert.*;

public class ReopenPlacementTest {
    private final ReopenPlacement p=new ReopenPlacement();
    private final Object token=new Object();
    private final int id=56;
    private Motion layout(boolean portrait,int x,int y) {
        Motion m=new Motion(1.75f);
        m.sync(0,49,portrait?1200:1920,portrait?1871:1151,718,888,x,y,
                portrait?1200:1920,portrait?1920:1200);
        return m;
    }

    @Test public void centeredLandscapeReappearsCenteredAfterHiddenRotation() {
        p.remember(id,token,layout(false,601,156));
        Motion m=layout(true,601,156);
        assertTrue(ReopenPlacement.outside(m));
        p.remember(id,token,m); // stale initial WM report cannot replace the source
        assertTrue(p.correct(id,token,m));
        assertEquals(241,m.x,0);
        assertEquals(516,m.y,0);
        assertEquals(718,m.w,0);
        assertEquals(888,m.h,0);
        assertEquals(1,m.scale,0);
        assertFalse(p.correct(id,token,m));
    }

    @Test public void bothEdgesAndOffCenterVerticalTravelSurvive() {
        for (int x:new int[]{0,35,447,482}) {
            p.remember(id,token,layout(true,x,983));
            Motion m=layout(false,x,983);
            assertTrue(p.correct(id,token,m));
            assertEquals(x<100?35:1167,m.x,0);
            assertEquals(263,m.y,0);
        }
        p.remember(id,token,layout(false,884,102));
        Motion m=layout(true,884,102);
        assertTrue(p.correct(id,token,m));
        assertEquals(344,m.x,0);
        assertEquals(280,m.y,0);
    }

    @Test public void staleOwnerUserDimensionsOrPositionFallBackToNearestEdge() {
        p.remember(id,token,layout(false,601,156));
        for (int change=0;change<7;change++) {
            Motion m=layout(true,601,change==3?163:156);
            if (change==2) m.slotUser=10;
            if (change==4) m.displayHeight=1930;
            if (change==5) m.w=714;
            if (change==6) m.h=889;
            assertTrue(p.correct(change==0?57:id,change==1?new Object():token,m));
            assertEquals(m.right,m.x+m.w,0);
            assertEquals(change==3?163:156,m.y,0);
        }
    }

    @Test public void adapterPreviewNeverMovesTaskOrChangesSubsequentCommit() {
        p.remember(id,token,layout(false,601,156));
        Motion m=layout(true,601,156);
        assertEquals(new ReopenPlacement.Target(241,516),p.preview(id,token,m));
        assertTrue(m.atHome());
        assertEquals(601,m.x,0);
        assertEquals(156,m.y,0);
        assertTrue(p.correct(id,token,m));
        assertEquals(241,m.x,0);
        assertEquals(516,m.y,0);
        m=layout(true,241,516);
        assertNull(p.preview(id,token,m));
    }

    @Test public void validNativeOriginAlwaysWinsEvenAfterRotation() {
        p.remember(id,token,layout(false,450,76));
        Motion m=layout(true,450,76);
        assertFalse(p.correct(id,token,m));
        assertEquals(450,m.x,0);
        assertEquals(76,m.y,0);
    }

    @Test public void nonNativeAndInFlightStatesNeverCommit() {
        Motion m=layout(true,601,156);
        m.mode=Motion.Mode.MINI;
        assertFalse(p.correct(id,token,m));
        m.mode=Motion.Mode.TAB;
        assertFalse(p.correct(id,token,m));
        m.mode=Motion.Mode.NORMAL;
        m.slideTo(442,156,100);
        assertFalse(p.correct(id,token,m));
        m.sync(0,49,1200,1871,1400,900,601,156,1200,1920);
        assertTrue(m.fit.active());
        assertFalse(p.correct(id,token,m));
    }

    @Test public void fallbackHandlesAllEdgesAndCacheIsBounded() {
        for (int i=0;i<9;i++) p.remember(id+i,token,layout(false,601,156));
        Motion m=layout(true,601,156);
        assertTrue(p.correct(id,token,m));
        assertEquals(482,m.x,0);
        m=layout(true,-260,-25);
        assertTrue(p.correct(id,token,m));
        assertEquals(0,m.x,0);
        assertEquals(49,m.y,0);
        m=layout(false,1280,340);
        assertTrue(p.correct(id,token,m));
        assertEquals(1202,m.x,0);
        assertEquals(263,m.y,0);
    }
}
