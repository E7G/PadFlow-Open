package dev.e7g.padflow;

import org.junit.Test;
import static org.junit.Assert.*;

public class BarPoseTest {
    private Motion task(boolean portrait) {
        Motion m=new Motion(1.75f);
        if (portrait) m.sync(0,49,1200,1822,718,1033,241,444,1200,1920);
        else m.sync(0,49,1920,1102,718,888,601,156,1920,1200);
        return m;
    }

    @Test public void continuousFullscreenToSlotInBothOrientations() {
        for (boolean portrait:new boolean[]{false,true}) {
            Motion m=task(portrait);
            BarPose p=BarPose.reserve(m,1);
            assertNotNull(p);
            assertFalse(m.animating());
            assertEquals(m.displayWidth,p.sx(0)*m.w,.001);
            assertEquals(m.displayHeight,p.sy(0)*m.h,.001);
            float lastX=0,lastY=0,lastW=m.displayWidth,lastH=m.displayHeight;
            for (int i=1;i<=400;i++) {
                float f=i/400f,x=p.x*f,y=p.y*f,w=p.sx(f)*m.w,h=p.sy(f)*m.h;
                assertTrue(p.accepts(f));
                assertTrue(x>=lastX && y>=lastY && w<=lastW && h<=lastH);
                assertTrue(x+w<=m.displayWidth+.001f && y+h<=m.displayHeight+.001f);
                lastX=x; lastY=y; lastW=w; lastH=h;
            }
            assertEquals(m.x,lastX,0); assertEquals(m.y,lastY,0);
            assertEquals(m.scale,p.sx(1),0); assertEquals(m.scale,p.sy(1),0);
        }
    }

    @Test public void rejectsInvalidFractionsAndStaleFrames() {
        Motion m=task(false);
        BarPose p=BarPose.reserve(m,1);
        assertFalse(p.accepts(Float.NaN));
        assertFalse(p.accepts(-.01f));
        assertFalse(p.accepts(1.01f));
        assertNull(BarPose.reserve(m,0));
        p.cancel();
        assertFalse(p.accepts(.5f)); assertFalse(p.accepts(1));
    }

    @Test public void slowSystemAnimationsKeepOwnershipUntilFinish() {
        assertEquals(1000,BarPose.watchdog(1));
        assertEquals(1000,BarPose.watchdog(Float.NaN));
        assertEquals(2600,BarPose.watchdog(5));
        assertEquals(4600,BarPose.watchdog(Float.POSITIVE_INFINITY));
    }

    @Test public void noSlotChangeOnBadGeometryOrMissingTicket() {
        Motion m=task(false);
        assertNull(BarPose.reserve(m,-1));
        m.displayWidth=360;
        assertNull(BarPose.reserve(m,1));
        assertEquals(Motion.Mode.NORMAL,m.mode);
    }
}
