package dev.e7g.padflow;

import org.junit.Test;
import static org.junit.Assert.*;

public class DockPoseTest {
    private final DockZone z=DockZone.create(1920,1200,1.75f,0,49,1920,1102);
    private final DockPose p=new DockPose();

    @Test public void openingKeepsCenterAndDoesNotExtrapolateEarlyPulse() {
        z.move(901,600,true,false);
        p.begin(1000,1);
        assertTrue(p.step(z,900));
        assertEquals(95,p.sx*z.previewWidth,.001f);
        assertEquals(95,p.sy*z.previewHeight,.001f);
        assertEquals(901,p.x+p.sx*z.previewWidth/2,.001f);
        assertEquals(600,p.y,0);
        assertTrue(p.step(z,65_001_000));
        assertTrue(p.sx>.4 && p.sx<.5 && p.sy<p.sx);
        assertTrue(p.moving);
        assertTrue(p.step(z,600_001_000));
        assertFalse(p.moving);
        assertEquals(z.previewX,p.x,0);
    }

    @Test public void newestPositionWinsAndUnchangedPulseDoesNotSubmit() {
        p.begin(0,0);
        z.move(590,600,true,false);
        z.move(820,610,true,false);
        assertTrue(p.step(z,0));
        assertEquals(540,p.x,0);
        assertEquals(1,p.sx,0);
        assertEquals(1,p.sy,0);
        assertFalse(p.moving);
        assertFalse(p.step(z,200));
        z.move(700,750,true,false);
        assertTrue(p.step(z,300));
        assertEquals(420,p.x,0);
        assertEquals(z.previewY,p.y,0);
    }

    @Test public void reentryAtSamePointStillShowsLayer() {
        z.move(590,600,true,false);
        p.begin(0,0);
        assertTrue(p.step(z,0));
        assertFalse(z.move(0,600,true,false));
        assertTrue(z.move(590,600,true,false));
        p.begin(300,Float.NaN);
        assertTrue(p.step(z,301));
        assertFalse(p.moving);
    }

    @Test public void droppingBeforeNextPulseUsesNewBounds() {
        z.move(750,590,true,false);
        p.begin(0,1);
        p.step(z,0);
        z.move(1360,600,true,false);
        assertTrue(z.take(true,true,1920,1200));
        p.alignLaunch(z);
        assertEquals(1360-z.width/2,z.x);
    }

    @Test public void positionUsesShorterSpringThanTheOpeningSize() {
        z.move(850,300,true,false);
        p.begin(0,1);
        p.step(z,0);
        z.move(950,200,true,false);
        p.step(z,50_000_000);
        float cx=p.x+p.sx*z.previewWidth/2;
        assertEquals(917.6635f,cx,.001);
        assertEquals(300-(cx-850),p.y,.001);
        assertTrue(p.sy<.4f);
        p.alignLaunch(z);
        assertEquals((int)p.x+(int)(p.sx*z.previewWidth)/2-z.width/2,z.x);
        assertTrue(z.y<200-z.height/2+z.previewHeight/2);
    }

    @Test public void heldTargetIsIndependentOfFrameRate() {
        for (int fps:new int[]{30,60,90,120,144}) {
            z.move(840,320,true,false);
            p.begin(0,1);
            p.step(z,0);
            z.move(1040,520,true,false);
            for (int i=1;i<fps*.1;i++) p.step(z,1_000_000_000L*i/fps);
            p.step(z,100_000_000);
            assertEquals(1035.17527,p.x+p.sx*z.previewWidth/2,.001);
            assertEquals(515.17527,p.y,.001);
            assertEquals(.6286962,p.sy,.0001);
        }
    }

    @Test public void longGapResetsMomentumAndIdleStopsPosting() {
        z.move(750,110,true,false);
        p.begin(0,1);
        p.step(z,0);
        z.move(1300,555,true,false);
        p.step(z,18_000_000);
        assertTrue(p.moving);
        p.step(z,800_000_000);
        assertEquals(1020,p.x,0);
        assertEquals(555,p.y,0);
        assertFalse(p.moving);
        assertFalse(p.step(z,816_000_000));
    }

    @Test public void reversalCarriesVelocityButReentryStartsFresh() {
        z.move(840,310,true,false);
        p.begin(0,1);
        p.step(z,0);
        z.move(1040,310,true,false);
        p.step(z,24_000_000);
        float turn=p.x+p.sx*z.previewWidth/2;
        z.move(840,310,true,false);
        p.step(z,25_000_000);
        assertTrue(p.x+p.sx*z.previewWidth/2>turn);
        p.step(z,145_000_000);
        assertTrue(p.x+p.sx*z.previewWidth/2<turn);
        assertFalse(z.move(5,310,true,false));
        assertTrue(z.move(900,310,true,false));
        p.begin(155_000_000,1);
        p.alignLaunch(z);
        assertEquals(541,z.x);
        p.step(z,155_000_000);
        assertEquals(900,p.x+p.sx*z.previewWidth/2,.001);
    }

    @Test public void noAnimationWhileSystemScaleDisabledAndDoubleScaleSlowsBoth() {
        for (float multiplier:new float[]{0,-1,Float.NaN,Float.POSITIVE_INFINITY,1,2}) {
            z.move(750,180,true,false);
            p.begin(0,multiplier);
            p.step(z,0);
            z.move(850,280,true,false);
            boolean animate=multiplier==1 || multiplier==2;
            p.step(z,animate ? Math.round(50_000_000d*multiplier) : 1);
            assertEquals(animate,p.moving);
            assertEquals(animate ? 247.66346 : 280,p.y,.001);
            assertEquals(animate ? .341455 : 1,p.sy,.0001);
        }
    }

    @Test public void dropUsesCurrentPreviewEvenWhenFinalMoveIsPending() {
        z.move(850,220,true,false);
        p.begin(0,1);
        p.step(z,800_000_000);
        z.move(904,265,true,false);
        assertTrue(z.take(true,true,1920,1200));
        p.alignLaunch(z);
        assertEquals(850-z.width/2,z.x);
        assertEquals(220+z.previewHeight/2-z.height/2,z.y);
    }
}
