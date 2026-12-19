package dev.e7g.padflow;

import java.util.Random;
import org.junit.Test;
import static dev.e7g.padflow.Motion.Grip.*;
import static org.junit.Assert.*;

public class VeilPoseTest {
    private final VeilPose p=new VeilPose();

    private boolean step(float sx,float sy,boolean drag,int ms) {
        return p.step(631,1053,sx,sy,112,drag,ms*1_000_000L);
    }

    private boolean bar(boolean full,boolean animate,int ms) {
        p.fullTarget(full,animate,ms*1_000_000L);
        return step(1.02f,1.02f,false,ms);
    }

    @Test public void pullOcclusionTracksTheIconNotTheTargetBorder() {
        assertFalse(VeilPose.hideGrips(false,.699f));
        assertTrue(VeilPose.hideGrips(false,.7f));
        assertTrue(VeilPose.hideGrips(true,.68f));
        assertFalse(VeilPose.hideGrips(true,.679f));
        assertFalse(VeilPose.hideGrips(true,Float.NaN));
        float prior=0;
        for (int ms=0;ms<=260;ms+=4) {
            assertTrue(bar(true,true,ms));
            assertTrue(p.alpha>=prior);
            assertEquals(p.alpha>=.7f,p.occluded());
            assertEquals(112,112*1.02f*p.scaleY,.001);
            prior=p.alpha;
        }
        assertEquals(1,prior,0);
        assertFalse(p.moving);
        p.writes(false,631,1053);
        assertEquals(0,p.writes(true,631,1053));
        assertTrue(bar(false,true,270));
        assertFalse(p.occluded());
        assertEquals(1,p.alpha,0);
        assertFalse(step(1,1,false,470));
        assertEquals(0,p.wakeAt());
    }

    @Test public void pullCanReverseFromActualOpacityOrBeCancelledAtFrameZero() {
        assertTrue(bar(true,true,0));
        assertFalse(bar(false,true,1));
        assertEquals(0,p.wakeAt());
        assertFalse(p.moving);
        assertTrue(bar(true,true,10));
        assertTrue(bar(true,true,110));
        float high=p.alpha;
        assertTrue(p.occluded());
        assertTrue(bar(false,true,111));
        assertTrue(step(1,1,false,136));
        float mid=p.alpha;
        assertTrue(mid>0 && mid<high);
        assertFalse(p.occluded());
        assertTrue(bar(true,true,140));
        assertEquals(mid,p.alpha,1e-6);
        p.clear();
        assertFalse(p.pulling());
        assertFalse(p.occluded());
        assertFalse(step(1,1,false,144));
    }

    @Test public void fullTargetReplacesResizeAndRespectsDisabledAnimations() {
        Object draw=new Object();
        step(1.4f,1,true,0);
        assertFalse(p.occluded());
        p.released(1_000_000L);
        p.watch(draw);
        p.acknowledged(3_000_000L,true);
        assertTrue(bar(true,false,5));
        assertFalse(p.signal(draw,7_000_000L,true,true));
        assertTrue(p.occluded());
        assertFalse(p.moving);
        assertFalse(bar(false,false,10));
        assertFalse(p.occluded());
        assertTrue(step(1.4f,1,true,30));
        assertFalse(p.occluded());
    }

    @Test public void neverCoverTapsMovesOrUniformResizes() {
        assertFalse(step(1,1,true,0));
        assertFalse(step(.6f,.6f,true,10));
        assertFalse(step(.61f,.6f,true,20));
        assertFalse(step(1.55f,.63f,false,30));
        assertFalse(p.moving);
    }

    @Test public void holdAcrossReversalAndWaitForLayout() {
        assertTrue(step(994f/631,658f/1053,true,0));
        assertEquals(1,p.alpha,0);
        assertFalse(p.moving);
        assertTrue(step(1,1,true,100));
        assertTrue(step(398f/631,736f/1053,true,200));
        assertTrue(step(414f/631,736f/1053,false,900));
        assertEquals(1,p.alpha,0);
        assertFalse(p.moving);
    }

    @Test public void releaseIsMonotonicAndEndsWithoutAnotherInputEvent() {
        assertTrue(step(1.4f,1,true,0));
        p.acknowledged(50_000_000L,true);
        for(int i=0;i<=260;i++) {
            float last=p.alpha;
            assertTrue(step(1,1,false,50+i));
            assertTrue(p.alpha<=last && p.alpha>0 && p.moving);
        }
        assertFalse(step(1,1,false,320));
        assertEquals(0,p.alpha,0);
        assertFalse(p.moving);
    }

    @Test public void regrabDuringFadeDoesNotRestartAtZero() {
        step(1.4f,1,true,0);
        p.acknowledged(0,true);
        assertTrue(step(1,1,false,75));
        assertEquals(.506039f,p.alpha,1e-5);
        assertTrue(step(1.04f,1,true,76));
        assertEquals(.506039f,p.alpha,1e-5);
        assertTrue(step(1.04f,1,true,256));
        assertEquals(1,p.alpha,0);
        assertFalse(p.moving);
    }

    @Test public void taskInfoBeforeDrawKeepsTintStillUntilMatchingCommit() {
        Object draw=new Object();
        step(1.4f,1,true,0);
        p.watch(draw);
        p.acknowledged(15_000_000L,true);
        p.captionOpened();
        assertFalse(p.signal(new Object(),100_000_000L,true,true));
        assertTrue(step(1,1,false,295));
        assertEquals(1,p.alpha,0);
        assertFalse(p.moving);
        assertTrue(p.signal(draw,300_000_000L,true,true));
        assertFalse(p.signal(draw,310_000_000L,true,true));
        assertTrue(step(1,1,false,415));
        assertEquals(.261904f,p.alpha,1e-5);
        assertFalse(step(1,1,false,570));
    }

    @Test public void commitBeforeTaskInfoDoesNotLoseAck() {
        Object draw=new Object();
        step(1.4f,1,true,0);
        p.watch(draw);
        assertFalse(p.signal(draw,20_000_000L,true,true));
        p.acknowledged(40_000_000L,true);
        assertTrue(p.moving);
        p.captionOpened();
        assertFalse(step(1,1,false,310));
    }

    @Test public void lateOrCancelledDrawCannotRearmTint() {
        Object old=new Object(),fresh=new Object();
        step(1.4f,1,true,0);
        p.watch(old);
        p.clear();
        step(1.4f,1,true,20);
        p.watch(fresh);
        p.acknowledged(30_000_000L,true);
        assertFalse(p.signal(old,50_000_000L,true,true));
        assertTrue(p.signal(fresh,65_000_000L,false,true));
        assertFalse(p.moving);
        assertFalse(step(1,1,false,70));
    }

    @Test public void menuCannotRevealOldBufferOrExtendFade() {
        step(1.4f,1,true,0);
        p.released(20_000_000L);
        p.acknowledged(100_000_000L,true);
        for (int i=100;i<320;i++) {
            p.captionOpened();
            assertTrue(step(1,1,false,i));
            assertEquals(1,p.alpha,0);
            assertFalse(p.moving);
            assertEquals(320_000_000L,p.wakeAt());
        }
        p.captionOpened();
        assertTrue(step(1,1,false,395));
        assertTrue(p.moving);
        assertEquals(0,p.wakeAt());
        assertEquals(.506039f,p.alpha,1e-5);
        p.captionOpened();
        assertFalse(step(1,1,false,590));
        assertFalse(p.moving);
    }

    @Test public void anInterruptedOrTimedOutWatchNeverSpeedsUpTheFade() {
        for (int last=75;last<=VeilPose.DRAW_TIMEOUT_MS;last++) for (boolean commitFirst:new boolean[]{false,true}) {
            Object draw=new Object();
            p.clear();
            step(1.4f,1,true,0);
            p.released(10_000_000L);
            p.watch(draw);
            if (commitFirst) {
                assertFalse(p.signal(draw,70_000_000L,true,false));
                p.acknowledged(last*1_000_000L,true);
            } else {
                p.acknowledged(70_000_000L,true);
                p.captionOpened();
                assertTrue(p.signal(draw,last*1_000_000L,true,false));
            }
            assertEquals(last<310?310_000_000L:0,p.wakeAt());
            int start=Math.max(310,last);
            assertTrue(step(1,1,false,start));
            assertEquals(1,p.alpha,0);
            assertTrue(step(1,1,false,start+100));
            assertEquals(.34091f,p.alpha,1e-5);
            assertFalse(step(1,1,false,start+270));
        }
    }

    @Test public void delayedBufferStaysOpaqueAcrossTheOldDeadlineAndExpiresOnce() {
        for (boolean arrives:new boolean[]{true,false}) {
            Object draw=new Object();
            step(1.4f,1,true,0);
            p.released(0);
            p.watch(draw);
            p.acknowledged(60_000_000L,true);
            p.captionOpened();
            assertTrue(VeilPose.DRAW_TIMEOUT_MS>500 && VeilPose.DRAW_TIMEOUT_MS<750);
            assertTrue(step(1,1,false,487));
            assertEquals(1,p.alpha,0);
            assertFalse(p.moving);
            int end=arrives?500:VeilPose.DRAW_TIMEOUT_MS;
            assertTrue(p.signal(draw,end*1_000_000L,true,arrives));
            assertFalse(p.signal(draw,(end+1)*1_000_000L,true,!arrives));
            assertTrue(step(1,1,false,end));
            assertEquals(1,p.alpha,0);
            assertEquals(!arrives,step(1,1,false,end+165));
            assertFalse(step(1,1,false,end+270));
        }
    }

    @Test public void committedFadeCatchesUpOnlyAfterBothSignalsAndTheOriginalHold() {
        for (int last=75;last<=650;last++) for (boolean commitFirst:new boolean[]{false,true}) {
            Object draw=new Object();
            p.clear();
            step(1.4f,1,true,0);
            p.released(10_000_000L);
            p.watch(draw);
            if (commitFirst) assertFalse(p.signal(draw,70_000_000L,true,true));
            else p.acknowledged(70_000_000L,true);
            assertTrue(step(1,1,false,last-1));
            assertEquals(1,p.alpha,0);
            if (commitFirst) p.acknowledged(last*1_000_000L,true);
            else assertTrue(p.signal(draw,last*1_000_000L,true,true));
            int start=Math.max(last,310);
            assertEquals(last<310?310_000_000L:0,p.wakeAt());
            p.captionOpened();
            assertTrue(step(1,1,false,start));
            assertEquals(1,p.alpha,0);
            assertTrue(step(1,1,false,start+100));
            assertTrue(p.alpha<=.34092f && p.alpha>0);
            if (last<=310) assertEquals(.34091f,p.alpha,1e-5);
            if (last>=430) {
                assertTrue(step(1,1,false,start+150));
                assertFalse(step(1,1,false,start+162));
            } else assertFalse(step(1,1,false,start+270));
        }
    }

    @Test public void staleCommitCannotShortenReplacementFade() {
        Object first=new Object(),next=new Object();
        step(1.4f,1,true,0);
        p.released(0);
        p.watch(first);
        assertFalse(p.signal(first,20_000_000L,true,true));
        p.watch(next);
        p.acknowledged(400_000_000L,true);
        assertFalse(p.signal(first,410_000_000L,true,true));
        assertTrue(p.signal(next,490_000_000L,true,false));
        assertFalse(p.signal(next,510_000_000L,true,true));
        assertTrue(step(1,1,false,590));
        assertEquals(.34091f,p.alpha,1e-5);
    }

    @Test public void regrabDuringCatchupUsesCurrentAlphaAndANewClock() {
        Object draw=new Object();
        step(1.4f,1,true,0);
        p.released(0);
        p.watch(draw);
        p.acknowledged(100_000_000L,true);
        p.signal(draw,490_000_000L,true,true);
        assertTrue(step(1,1,false,530));
        float alpha=p.alpha;
        assertTrue(step(1.04f,1,true,535));
        assertEquals(alpha,p.alpha,0);
        assertTrue(step(1.4f,1,true,536));
        p.released(570_000_000L);
        p.acknowledged(600_000_000L,true);
        assertEquals(870_000_000L,p.wakeAt());
        assertTrue(step(1,1,false,970));
        assertEquals(.34091f,p.alpha,1e-5);
    }

    @Test public void noRepeatedGeometryOnOpacityFramesAndReattachRestoresAll() {
        int all=VeilPose.TINT|VeilPose.ICON|VeilPose.OPACITY;
        step(1.4f,1,true,0);
        assertEquals(all,p.writes(false,631,1053));
        assertEquals(0,p.writes(true,631,1053));
        step(1.45f,1,true,25);
        assertEquals(VeilPose.ICON,p.writes(true,631,1053));
        p.released(50_000_000L);
        p.acknowledged(120_000_000L,true);
        assertTrue(p.step(875,1053,1,1,112,false,120_000_000L));
        assertEquals(VeilPose.TINT|VeilPose.ICON,p.writes(true,875,1053));
        for (int t=365;t<600;t+=16) {
            assertTrue(p.step(875,1053,1,1,112,false,t*1_000_000L));
            assertEquals(VeilPose.OPACITY,p.writes(true,875,1053));
        }
        assertEquals(all,p.writes(false,875,1053));
    }

    @Test public void newDragTakesOverAnOpaqueDelayWithoutAnOldWakeup() {
        step(1.5f,1,true,0);
        p.released(2_000_000L);
        p.acknowledged(75_000_000L,true);
        assertEquals(302_000_000L,p.wakeAt());
        assertTrue(step(1.2f,1,true,150));
        assertEquals(0,p.wakeAt());
        assertFalse(p.moving);
        p.released(280_000_000L);
        p.acknowledged(295_000_000L,true);
        assertTrue(step(1,1,false,400));
        assertEquals(580_000_000L,p.wakeAt());
        p.clear();
        assertEquals(0,p.wakeAt());
        assertFalse(step(1,1,false,622));
    }

    @Test public void smallStretchUsesFasterShowSpringAndRespectsMinimumCoverage() {
        assertTrue(step(1,.96f,true,0));
        assertEquals(1f/3,p.alpha,1e-5);
        assertTrue(step(1,.96f,true,50));
        assertEquals(1-.506039f,p.alpha,1e-5);
        assertTrue(step(1,.96f,true,100));
        assertEquals(1-.131526f,p.alpha,1e-5);
        assertTrue(step(1,.96f,true,180));
        assertEquals(1,p.alpha,0);
        assertFalse(p.moving);
    }

    @Test public void noHoldForPartialVeilOrCancelledResize() {
        step(1,.96f,true,0);
        float alpha=p.alpha;
        p.released(0);
        p.acknowledged(0,true);
        p.captionOpened();
        assertTrue(step(1,1,false,20));
        assertTrue(p.alpha<alpha);
        step(1.5f,1,true,30);
        p.captionOpened();
        assertFalse(step(1,1,false,31));
    }

    @Test public void smallChangeRampsAndCancelOrReducedMotionRemovesIt() {
        assertTrue(step(1,.96f,true,0));
        assertTrue(p.alpha>0 && p.alpha<.5f && p.moving);
        assertTrue(step(1,.96f,true,180));
        assertEquals(1,p.alpha,0);
        p.clear();
        assertFalse(step(1,1,false,181));
        step(2,1,true,190);
        p.released(200_000_000L);
        p.acknowledged(210_000_000L,false);
        assertEquals(0,p.wakeAt());
        assertFalse(step(1,1,false,211));
        assertFalse(p.moving);
    }

    @Test public void invalidScaleCannotLeaveAnOpaqueLayer() {
        for (float invalid:new float[]{0,-1,Float.NaN,Float.POSITIVE_INFINITY}) {
            assertTrue(step(2,1,true,0));
            assertFalse(step(invalid,1,true,1));
            assertEquals(0,p.alpha,0);
            assertFalse(p.moving);
        }
    }

    @Test public void cloverUsesOnlyFlexibleCorners() {
        for(Motion.Grip grip:Motion.Grip.values()) for(boolean flexible:new boolean[]{true,false}) {
            Motion m=new Motion(1.75f,new EdgeSlots());
            m.sync(0,49,1920,1102,631,1053,644,49,1920,1200);
            m.limits(-1,-1,220,flexible);
            m.begin();
            assertFalse(m.changingAspect());
            m.drag(grip,grip==LEFT?-361:361,-393);
            assertEquals(flexible && (grip==LEFT || grip==RIGHT),m.changingAspect());
            m.cancel();
            assertFalse(m.changingAspect());
        }
    }

    @Test public void badgeRemainsSquareAndCenteredInVisibleViewport() {
        Random random=new Random(35);
        step(2,1,true,0);
        for(int i=0;i<20000;i++) {
            int w=180+random.nextInt(1800),h=96+random.nextInt(1824);
            float sx=.1f+random.nextFloat()*3,sy=.1f+random.nextFloat()*3;
            assertTrue(p.step(w,h,sx,sy,112,true,i));
            float size=Math.min(112,.4f*Math.min(w*sx,h*sy));
            assertEquals(size,112*p.scaleX*sx,.001);
            assertEquals(size,112*p.scaleY*sy,.001);
            assertEquals(w*sx,(2*p.x+112*p.scaleX)*sx,.001);
            assertEquals(h*sy,(2*p.y+112*p.scaleY)*sy,.001);
        }
    }
}
