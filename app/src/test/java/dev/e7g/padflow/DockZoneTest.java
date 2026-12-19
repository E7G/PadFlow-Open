package dev.e7g.padflow;

import java.util.Random;
import org.junit.Test;
import static org.junit.Assert.*;

public class DockZoneTest {
    private final DockZone z=DockZone.create(1920,1200,1.75f,0,49,1920,1102);

    @Test public void fastPassOverSplitDoesNotFlashOrLoseFinger() {
        assertTrue(z.move(450,440,true,false,10));
        assertTrue(z.move(53,470,true,false,31));
        assertEquals(131,z.deadline);
        assertEquals(53,z.previewX+z.previewWidth/2);
        assertTrue(z.move(500,483,true,false,49));
        assertEquals(0,z.deadline);
        assertFalse(z.settle(151));
        assertTrue(z.take(true,true,1920,1200));
    }

    @Test public void heldEdgeSettlesOnceAndDelayedCallbackCannotResurrect() {
        assertTrue(z.move(560,440,true,false,0));
        assertTrue(z.move(66,440,true,false,16));
        assertTrue(z.move(20,440,true,false,32));
        assertFalse(z.settle(116));
        assertTrue(z.settle(132));
        assertFalse(z.active);
        assertFalse(z.settle(133));
        assertFalse(z.take(true,true,1920,1200));
        assertFalse(z.settle(200));
    }

    @Test public void fastDropIsRoutedByFinalNativeTargetNotDeferredHint() {
        assertTrue(z.move(400,350,true,false,0));
        assertTrue(z.move(48,350,true,false,18));
        assertFalse(z.take(true,true,1920,1200));
        DockZone enter=DockZone.create(1920,1200,1.75f,0,49,1920,1102);
        assertFalse(enter.move(48,300,true,false,0));
        assertFalse(enter.move(732,300,true,false,18));
        assertEquals(373,enter.x);
        assertTrue(enter.take(true,true,1920,1200));
        assertFalse(enter.settle(118));
    }

    @Test public void noDelayForBubblesDisallowedTargetOrDockAndNoResurrection() {
        for (int n=0;n<3;n++) {
            DockZone a=DockZone.create(1920,1200,1.75f,0,49,1920,1102);
            assertTrue(a.move(420,440,true,false,0));
            assertTrue(a.move(47,430,true,false,16));
            assertFalse(a.move(900,n==2?1110:470,n!=0,n==1,26));
            assertEquals(0,a.deadline);
            assertFalse(a.settle(126));
            assertFalse(a.take(true,true,1920,1200));
        }
    }

    @Test public void slowCrossAndHeldEntryChangeAreaWhileStationary() {
        assertTrue(z.move(310,310,true,false,0));
        assertTrue(z.move(89,310,true,false,400));
        assertFalse(z.move(79,310,true,false,415));
        assertFalse(z.move(350,316,true,false,442));
        assertFalse(z.settle(541));
        assertTrue(z.settle(542));
        assertTrue(z.active);
        assertTrue(z.take(true,true,1920,1200));
    }

    @Test public void nativeSideEdgesRemainSplitUntilEnteringMiddle() {
        assertFalse(z.move(268,600,true,false));
        assertFalse(z.move(1651,600,true,false));
        assertTrue(z.move(269,600,true,false));
        assertTrue(z.move(84,600,true,false));
        assertFalse(z.move(83,600,true,false));
        assertTrue(z.move(1650,600,true,false));
        assertTrue(z.move(1835,600,true,false));
        assertFalse(z.move(1836,600,true,false));
    }

    @Test public void topStripUsesSeparateEntryAndRetentionThresholds() {
        assertFalse(z.move(960,112,true,false));
        assertTrue(z.move(960,113,true,false));
        assertEquals(49,z.y);
        assertTrue(z.move(960,48,true,false));
        assertFalse(z.move(960,47,true,false));
        DockZone p=DockZone.create(1200,1920,1.75f,0,49,1200,1822);
        assertFalse(p.move(600,139,true,false));
        assertTrue(p.move(600,140,true,false));
        assertTrue(p.move(600,56,true,false));
        assertFalse(p.move(600,55,true,false));
    }

    @Test public void taskStaysInsideEvenIfHintWouldBeCropped() {
        assertTrue(z.move(960,600,true,false));
        assertEquals(718,z.width);
        assertEquals(888,z.height);
        assertEquals(601,z.x);
        assertEquals(214,z.y);
        assertTrue(z.move(1770,1040,true,false));
        assertEquals(1202,z.x);
        assertEquals(214,z.y);
        assertFalse(z.move(1234,1102,true,false));
    }

    @Test public void previewAndLaunchUseDifferentSizesWithOneCenter() {
        assertTrue(z.move(702,610,true,false));
        assertEquals(.78f,z.zoom,0);
        assertEquals(560,z.previewWidth);
        assertEquals(693,z.previewHeight);
        assertEquals(422,z.previewX);
        assertEquals(610,z.previewY);
        assertEquals(343,z.x);
        assertEquals(214,z.y);
        assertTrue(z.move(1390,241,true,false));
        assertEquals(1110,z.previewX);
        assertEquals(241,z.previewY);
        assertEquals(1031,z.x);
        assertEquals(143,z.y);
    }

    @Test public void previewCanTrackBeyondFinalTaskCenterWithoutEscaping() {
        assertTrue(z.move(960,600,true,false));
        assertTrue(z.move(1610,700,true,false));
        assertEquals(1202,z.x);
        assertEquals(1330,z.previewX);
        assertTrue(z.move(1720,1073,true,false));
        assertEquals(1440,z.previewX);
        assertEquals(1073,z.previewY);
        assertEquals(1202,z.x);
        assertEquals(214,z.y);
        assertTrue(z.move(120,48,true,false));
        assertEquals(-160,z.previewX);
        assertEquals(48,z.previewY);
        assertEquals(0,z.x);
        assertEquals(49,z.y);
    }

    @Test public void dropoutAndReentryUseFreshCenterAndSameGeometry() {
        assertTrue(z.move(1000,601,true,false));
        assertFalse(z.move(40,480,true,false));
        assertFalse(z.move(200,600,true,false));
        assertTrue(z.move(594,545,true,false));
        assertEquals(314,z.previewX);
        assertEquals(545,z.previewY);
        assertEquals(235,z.x);
        assertEquals(214,z.y);
        assertTrue(z.take(true,true,1920,1200));
        assertFalse(z.move(960,601,true,false));
    }

    @Test public void insetRoundingDoesNotChangeRequestedLaunch() {
        for (int size=800;size<2400;size+=37) {
            DockZone a=DockZone.create(size,1920,1.75f,35,49,size-37,1822);
            for (int i=0;i<75;i++) {
                int x=size/2+11*i-315,y=200+i*17;
                if (!a.move(x,y,true,false)) continue;
                assertEquals(Math.max(35,Math.min(x-a.width/2,size-37-a.width)),a.x);
                assertEquals(Math.max(49,Math.min(y+a.previewHeight/2-a.height/2,1822-a.height)),a.y);
                assertEquals(x,a.previewX+a.previewWidth/2);
                assertEquals(y,a.previewY);
                assertTrue(Math.hypot(a.previewWidth,a.previewHeight)<=700*1.75+1);
            }
        }
    }

    @Test public void lastSampleWinsEvenWhenLeavingBeforeDrop() {
        for(int kind=0;kind<4;kind++) {
            DockZone a=DockZone.create(1920,1200,1.75f,0,49,1920,1102);
            assertTrue(a.move(960,600,true,false));
            assertFalse(a.move(kind==2?0:960,kind==3?1110:600,kind!=0,kind==1));
            assertFalse(a.take(true,true,1920,1200));
        }
    }

    @Test public void neverReuseAfterDropOrCancel() {
        assertFalse(z.active);
        assertTrue(z.move(960,600,true,false));
        assertTrue(z.take(true,true,1920,1200));
        assertFalse(z.move(960,600,true,false));
        assertFalse(z.take(true,true,1920,1200));
        DockZone p=DockZone.create(1200,1920,1.75f,0,49,1200,1822);
        assertTrue(p.move(600,900,true,false));
        p.cancel();
        assertFalse(p.take(true,true,1200,1920));
    }

    @Test public void rejectStaleTargetSessionAndRotation() {
        for(int kind=0;kind<3;kind++) {
            DockZone a=DockZone.create(1920,1200,1.75f,0,49,1920,1102);
            assertTrue(a.move(960,600,true,false));
            assertFalse(a.take(kind!=0,kind!=1,kind==2?1200:1920,1200));
            assertFalse(a.take(true,true,1920,1200));
        }
    }

    @Test public void invalidDisplayCannotStealSplit() {
        for (float d:new float[]{0,-1,Float.NaN,Float.POSITIVE_INFINITY})
            assertNull(DockZone.create(1920,1200,d,0,49,1920,1102));
        assertNull(DockZone.create(1920,1200,2,0,49,350,1102));
        assertNull(DockZone.create(1920,1200,2,0,49,1920,1201));
        assertNull(DockZone.create(1920,1200,2,-2,49,1920,1102));
    }

    @Test public void randomInsetsAndRepeatedReversalsNeverEscapeWorkArea() {
        Random r=new Random(3300);
        for (int i=0;i<20000;i++) {
            int w=800+r.nextInt(2000),h=800+r.nextInt(2000);
            int l=r.nextInt(120),t=r.nextInt(120),right=w-r.nextInt(120),b=h-r.nextInt(120);
            DockZone a=DockZone.create(w,h,1+r.nextFloat()*2,l,t,right,b);
            if (a==null) continue;
            for (int j=0;j<12;j++) {
                int x=r.nextInt(w+60)-30,y=r.nextInt(h+60)-30;
                if (!a.move(x,y,true,false)) continue;
                assertTrue(x>=a.x && x<a.x+a.width);
                assertTrue(a.x>=l && a.x+a.width<=right && a.y>=t && a.y+a.height<=b);
            }
        }
    }
}
