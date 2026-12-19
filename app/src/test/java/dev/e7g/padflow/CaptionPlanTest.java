package dev.e7g.padflow;

import java.util.Random;
import org.junit.Test;
import static org.junit.Assert.*;

public class CaptionPlanTest {
    @Test public void cloverNormal() {
        CaptionPlan p=CaptionPlan.fit(718,1033,1.75f);
        assertEquals(378,p.width);
        assertEquals(119,p.height);
        assertEquals(170,p.left,0);
        assertEquals(46,p.top);
    }

    @Test public void smallAndCropped() {
        CaptionPlan p=CaptionPlan.fit(315,192,1.75f);
        assertEquals(293,p.width);
        assertEquals(90,p.height);
        assertEquals(11,p.left,0);
        assertNull(CaptionPlan.fit(315,168,1.75f));
        assertNull(CaptionPlan.fit(273,192,1.75f));
    }

    @Test public void rejectInvalidGeometry() {
        for (float v:new float[]{Float.NaN,Float.POSITIVE_INFINITY,0,-1}) {
            assertNull(CaptionPlan.fit(v,700,1));
            assertNull(CaptionPlan.fit(700,v,1));
            assertNull(CaptionPlan.fit(700,700,v));
        }
    }

    @Test public void menuNeverOverlapsGrips() {
        Random random=new Random(2500);
        for (int i=0;i<20000;i++) {
            float d=.75f+random.nextFloat()*3;
            float w=random.nextFloat()*2000,h=random.nextFloat()*2400;
            CaptionPlan p=CaptionPlan.fit(w,h,d);
            if (p==null) {
                assertTrue(w<160*d || h<110*d);
                continue;
            }
            assertTrue(p.left>=0 && p.left+p.width<=w);
            assertEquals(w/2,p.left+p.width/2f,.001);
            assertTrue(p.width>=144*d && p.height>=48*d);
            assertTrue(p.top>=Math.round(24*d));
            assertTrue(p.top+p.height<=h-Math.round(32*d));
        }
    }

    @Test public void slideCannotClose() {
        CaptionPlan.Press p=new CaptionPlan.Press();
        p.down(1,150,32);
        assertFalse(p.within(2,151,32,10));
        assertFalse(p.within(1,150,32,10));
        p.down(2,200,40);
        assertTrue(p.within(2,206,48,10));
        assertFalse(p.within(2,206,49,10));
        assertFalse(p.within(2,200,40,10));
    }

    @Test public void cancelAndOutside() {
        CaptionPlan.Press p=new CaptionPlan.Press();
        assertFalse(p.within(2,0,0,16));
        p.down(2,0,0);
        p.cancel();
        assertFalse(p.within(2,0,0,16));
        p.down(0,0,0);
        assertFalse(p.within(-1,0,0,16));
        p.down(0,0,0);
        assertFalse(p.within(0,Float.NaN,0,16));
        p.down(0,0,0);
        assertTrue(p.within(0,0,0,16));
    }
}
