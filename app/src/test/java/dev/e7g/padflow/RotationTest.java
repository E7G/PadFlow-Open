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

    @Test public void miniKeepsRightEdgeAndRemapsOverflowingHomeOnRestore() {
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
        // Both axes now use the original normal window's available travel.
        assertEquals(601,m.x,0);
        assertEquals(74,m.y,0);
        assertEquals(241,m.homeX,0);
        assertEquals(1,m.scale,0);
        assertEquals(443,m.homeY,0); // unacknowledged placement
        assertFalse(m.fitRestored());
    }

    private static Motion compact() {
        Motion m=new Motion(1.75f);
        m.sync(0,49,1200,1822,718,1033,241,443,1200,1920);
        assertTrue(m.reserveCorner(0));
        return m;
    }

    private static Motion.Action restore(Motion m) {
        m.begin();
        Motion.Action result=m.end(Motion.Grip.MOVE,0,0,0,0,0,0,true,1);
        m.step(Long.MAX_VALUE);
        return result;
    }

    @Test public void compactRestoreUsesNativeHomeNotTheDockOrTemporaryInsets() {
        Motion m=compact();
        for(int i=0;i<5;i++) m.sync(0,49,1920,1102,718,1033,241,443,1920,1200);
        assertEquals(Motion.Action.COMMIT,restore(m));
        assertEquals(601,m.x,0);
        assertEquals(60,m.y,0);
        assertEquals(1,m.scale,0);
        assertEquals(241,m.homeX,0);
        m.sync(0,49,1920,1102,718,1033,601,60,1920,1200);
        assertTrue(m.atHome());
    }

    @Test public void compactRoundTripPreservesPixelsEvenWithOnlyTwentyPixelsOfTravel() {
        Motion m=compact();
        for (int i=0;i<12;i++) {
            m.slotRotation=1;
            m.sync(0,49,1920,1102,718,1033,241,443,1920,1200);
            assertEquals(Motion.Action.COMMIT,restore(m));
            assertEquals(60,m.y,0);
            m.sync(0,49,1920,1102,718,1033,601,60,1920,1200);
            assertTrue(m.reserveCorner(1));
            m.slotRotation=0;
            m.sync(0,49,1200,1822,718,1033,601,60,1200,1920);
            assertEquals(Motion.Action.COMMIT,restore(m));
            assertEquals(241,m.x,0);
            assertEquals(443,m.y,0);
            m.sync(0,49,1200,1822,718,1033,241,443,1200,1920);
            assertTrue(m.reserveCorner(0));
        }
    }

    @Test public void normalRotationOnlyReversesAnAcknowledgedCompactPlacement() {
        for(int change=0;change<4;change++) {
            Motion m=compact();
            m.slotRotation=1;
            m.sync(0,49,1920,1102,718,1033,241,443,1920,1200);
            assertEquals(Motion.Action.COMMIT,restore(m));
            m.liveRotation.reset(); // TaskWindow submits a position-only WCT
            if (change==2) m.slotUser++;
            m.sync(0,49,1920,1102,718,1033,601,change==1 ? 61 : 60,1920,1200);
            LiveRotation.Layout p=new LiveRotation.Layout(0,1200,1920,0,49,1200,change==3 ? 1810 : 1822);
            LiveRotation.Hop hop=m.liveRotation.preview(m,1,p,false);
            assertNotNull(hop);
            assertEquals(change==0,hop.reverse());
            assertEquals(change==0 ? 443 : change==1 ? 493 : change==2 ? 456 : 449,hop.end().y());
        }
    }

    @Test public void compactRestoreMapsSideTabToTheSameTravelFraction() {
        Motion m=new Motion(1.75f);
        m.sync(0,49,1920,1102,718,888,1080,156,1920,1200);
        m.begin();
        m.end(Motion.Grip.MOVE,1918,512,650,0,0,0,false,0);
        m.step(Long.MAX_VALUE);
        assertEquals(Motion.Mode.TAB,m.mode);
        m.sync(0,49,1200,1822,718,888,1080,156,1200,1920);
        assertEquals(Motion.Action.COMMIT,restore(m));
        assertEquals(Motion.Mode.NORMAL,m.mode);
        assertEquals(415,m.x,0);
        assertEquals(623,m.y,0);
    }

    @Test public void legalOrReplacedHomesAreNeverRecentered() {
        Motion m=new Motion(1.75f);
        m.sync(0,49,1200,1822,718,888,35,120,1200,1920);
        assertTrue(m.reserveCorner(1));
        m.sync(0,49,1920,1102,718,888,35,120,1920,1200);
        assertEquals(Motion.Action.NONE,restore(m));
        assertEquals(35,m.x,0);
        assertEquals(120,m.y,0);
        for (int i=0;i<4;i++) {
            m=compact();
            int x=i==1 ? 301 : 241;
            if (i==0) m.slotUser++;
            m.sync(0,49,1920,1102,i==2 ? 715 : 718,1033,x,443,i==3 ? 1919 : 1920,1200);
            assertEquals(Motion.Action.COMMIT,restore(m));
            assertEquals(x,m.x,0);
            assertEquals(69,m.y,0);
        }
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
