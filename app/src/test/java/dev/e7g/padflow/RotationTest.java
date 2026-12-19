package dev.e7g.padflow;

import org.junit.Test;
import static org.junit.Assert.*;

public class RotationTest {
    private static void layout(Motion m,boolean portrait) {
        m.sync(0,49,portrait?1200:1920,portrait?1822:1102,
                718,888,241,120,portrait?1200:1920,portrait?1920:1200);
    }

    @Test public void displacedMiniKeepsItsOwnSlotWhenNewerTaskRotatesFirst() {
        for (int order=0;order<4;order++) {
            EdgeSlots slots=new EdgeSlots();
            Motion lower=new Motion(1.75f,slots),upper=new Motion(1.75f,slots);
            for (Motion m:new Motion[]{lower,upper}) {
                layout(m,false);
                m.begin();
                m.end(Motion.Grip.MOVE,88,1040,0,0,0,0,false,0);
                m.step(Long.MAX_VALUE);
                assertEquals(Motion.Mode.MINI,m.mode);
            }
            float y=upper.y;
            assertTrue(y+upper.scale*upper.h<lower.y);
            for (boolean portrait:new boolean[]{true,false}) {
                boolean reverse=(order&(portrait?1:2))!=0;
                layout(reverse?upper:lower,portrait);
                layout(reverse?lower:upper,portrait);
                assertTrue(upper.y+upper.scale*upper.h<lower.y);
            }
            assertEquals(y,upper.y,.05);
        }
    }

    @Test public void keyboardProjectionDoesNotBecomeNewRotationAnchor() {
        EdgeSlots slots=new EdgeSlots();
        Motion lower=new Motion(1.75f,slots),upper=new Motion(1.75f,slots);
        layout(lower,false);
        layout(upper,false);
        lower.begin();
        lower.end(Motion.Grip.MOVE,88,1040,0,0,0,0,false,0);
        lower.step(Long.MAX_VALUE);
        slots.keyboard(530);
        upper.begin();
        upper.end(Motion.Grip.MOVE,88,1040,0,0,0,0,false,0);
        upper.step(Long.MAX_VALUE);
        assertTrue(upper.y<upper.slotTop);
        float y=upper.slotTop;
        slots.keyboard(Integer.MAX_VALUE);
        layout(upper,true);
        layout(lower,true);
        layout(upper,false);
        layout(lower,false);
        assertEquals(y,upper.y,.05);
    }

    @Test public void miniKeepsRightEdgeAndCommitsVisibleHomeWhenRestored() {
        Motion m=new Motion(1.75f);
        m.sync(0,49,1200,1850,718,1033,241,443,1200,1920);
        assertTrue(m.reserveCorner(1));
        assertEquals(1179,m.x+m.scale*m.w,.1);
        m.sync(0,49,1920,1130,718,1033,241,443,1920,1200);
        assertEquals(1899,m.x+m.scale*m.w,.1);
        assertFalse(m.fitRestored());
        m.begin();
        assertEquals(Motion.Action.COMMIT,m.end(Motion.Grip.MOVE,0,0,0,0,0,0,true,1));
        m.step(Long.MAX_VALUE);
        assertEquals(241,m.x,0);
        assertEquals(1130,m.y+m.h,0);
        assertEquals(1,m.scale,0);
        assertEquals(443,m.homeY,0); // unacknowledged placement
        assertFalse(m.fitRestored());
    }

    @Test public void portraitCorrectsOnlyTheOverflowingAxisOnce() {
        Motion m=new Motion(1.75f);
        m.sync(0,49,1200,1850,718,888,1050,265,1200,1920);
        assertTrue(m.fitRestored());
        assertEquals(482,m.x,0);
        assertEquals(265,m.y,0);
        assertFalse(m.fitRestored());
    }

    @Test public void originalPlacementSurvivesRapidRoundTrip() {
        Motion m=new Motion(1.75f);
        m.sync(0,49,1200,1850,718,1033,241,443,1200,1920);
        assertTrue(m.reserveCorner(0));
        for(int i=0;i<20;i++) {
            m.sync(0,49,1920,1130,718,1033,241,443,1920,1200);
            m.sync(0,49,1200,1850,718,1033,241,443,1200,1920);
            assertEquals(21,m.x,.1);
        }
        m.begin();
        assertEquals(Motion.Action.NONE,m.end(Motion.Grip.MOVE,0,0,0,0,0,0,true,1));
        m.step(Long.MAX_VALUE);
        assertEquals(443,m.y,0);
    }
}
