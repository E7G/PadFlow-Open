package dev.e7g.padflow;

import dev.e7g.padflow.SwipeLift.Preview.Step;
import org.junit.Test;
import static org.junit.Assert.*;

public class LiftCueTest {
    private final LiftCue cue=new LiftCue();

    @Test public void finalSampleAndEndNeedNoIntermediatePaintOrNewReadyReceipt() {
        for (int side:new int[]{0,1}) {
            cue.begin(0,1);
            cue.frame(200);
            float x=side==0 ? 331 : 869;
            cue.update(x,1280,1200,189,1,side,false);
            cue.painted();
            assertTrue(cue.heldFor(side));
            assertTrue(cue.update(x,1280,1200,189,1,side,true));
            assertFalse(cue.readyFor(side));
            cue.end(220,true,118);
            assertTrue(cue.frame(220));
            assertEquals(118,cue.delay(220));
            assertTrue(cue.landing());
            assertEquals(side,cue.side);
            assertFalse(cue.readyFor(side));
            cue.end(226,false,118);
            assertFalse(cue.landing());
            assertEquals(0,cue.delay(226));
        }
    }

    @Test public void onlyTheFirstOpaqueRightLandingDrawNeedsTheClock() {
        for (int side=0;side<=1;side++) for (float speed:new float[]{0,1,2}) {
            int[] reads={0};
            java.util.function.LongSupplier clock=()->320+(++reads[0]);
            cue.begin(100,speed);
            cue.update(side==1?1248:672,748,1920,189,1,side,true);
            cue.frame(300);
            cue.painted(clock);
            assertTrue(cue.readyFor(side));
            assertEquals(0,reads[0]);
            cue.end(320,true);
            cue.painted(clock);
            cue.painted(clock);
            assertFalse(cue.readyFor(side));
            boolean eligible=side==1 && speed==1;
            assertEquals(eligible?1:0,reads[0]);
            assertEquals(eligible?321:-1,cue.landingDraw());
            cue.end(330,false);
            assertEquals(-1,cue.landingDraw());
        }
    }

    @Test public void translucentOrCanceledGuideCannotReadTheLandingClock() {
        for (boolean drop:new boolean[]{true,false}) {
            cue.begin(100,1);
            cue.update(1248,748,1920,189,1,1,true);
            cue.frame(drop?115:300);
            cue.end(310,drop);
            cue.painted(()->{ throw new AssertionError(); });
            assertEquals(-1,cue.landingDraw());
            assertFalse(cue.readyFor(1));
        }
    }

    @Test public void straightTravelDoesNotArmOrOverrideAnotherPhase() {
        cue.begin(100,1);
        cue.straightContrast(1);
        assertEquals(0,cue.alpha,0);
        cue.guide(1);
        cue.straightContrast(Float.NaN);
        cue.straightContrast(1.1f);
        assertEquals(0,cue.alpha,0);
        cue.straightContrast(.9f);
        cue.frame(130);
        assertEquals(.9f,cue.alpha,0);
        assertFalse(cue.readyFor(1));
        cue.update(1248,748,1920,189,1,1,false);
        cue.straightContrast(1);
        assertEquals(.9f,cue.alpha,0);
        cue.begin(170,2);
        cue.guide(1);
        cue.straightContrast(1);
        assertEquals(0,cue.alpha,0);
    }

    @Test public void promptRequiresAnOpaqueHoldFromThisSideAndGesture() {
        cue.begin(100,1);
        cue.update(1248,748,1920,189,1,1,false);
        cue.frame(120);
        cue.painted();
        assertFalse(cue.heldFor(1));
        cue.frame(300);
        assertFalse(cue.heldFor(1));
        cue.painted();
        assertTrue(cue.heldFor(1));
        assertFalse(cue.heldFor(0));
        cue.update(672,748,1920,189,1,0,false);
        assertFalse(cue.heldFor(0));
        cue.painted();
        assertTrue(cue.heldFor(0));
        cue.update(672,748,1920,189,1,0,true);
        cue.update(672,748,1920,189,1,0,false);
        assertFalse(cue.heldFor(0));
        cue.painted();
        cue.end(320,false);
        assertFalse(cue.heldFor(0));
        cue.begin(350,0);
        cue.update(672,748,1920,189,1,0,false);
        cue.painted();
        assertFalse(cue.heldFor(0));
    }

    @Test public void shortPortraitPickupShowsHoldBeforeReady() {
        for (int side=0;side<2;side++) {
            LiftCue cue=new LiftCue();
            cue.begin(100,1);
            cue.guide(1);
            cue.update(side==0?331:869,1280,1200,189,1,side,false);
            assertTrue(cue.follow(1280,1920,1));
            assertEquals(1f,cue.alpha,0);
            assertEquals(LiftCue.HOLD,cue.phase);
            assertEquals("小窗·稍作停留",cue.action());
        }
    }

    private SwipeLift corner(int side,boolean portrait,boolean ready) {
        SwipeLift s=new SwipeLift();
        int w=portrait ? 1200:1920, h=3120-w;
        assertTrue(s.begin(23,w,h,1.75f,w/2f,h*.8f));
        s.project(23,0,0,w,h,0);
        float x=side==0 ? 82:w-82;
        assertTrue(s.move(x,86,100));
        assertTrue(s.project(23,0,0,w,h,130));
        s.pause(true);
        cue.begin(0,1);
        cue.update(x,86,w,s.radius,s.mix,s.corner,ready && s.ready(206));
        return s;
    }

    private SwipeLift heldCorner(int side,boolean portrait) {
        SwipeLift s=corner(side,portrait,true);
        int w=portrait ? 192:224,l=side==0 ? 0:s.width-w;
        assertTrue(cue.tile(s.width,s.radius,l,0,l+w,277));
        assertTrue(cue.shortTrip(s,portrait ? 0:1));
        return s;
    }

    @Test public void quietUpOffsetKeepsTheLastProjectionOnBothSides() {
        for (boolean portrait:new boolean[]{true,false}) for (int side=0;side<2;side++) {
            SwipeLift s=heldCorner(side,portrait);
            float x=side==0 ? 107:s.width-107;
            float tx=s.tx,ty=s.ty;
            assertTrue(s.withinTile(x,86,cue.l,cue.t,cue.r,cue.b));
            assertTrue(s.releaseAt(x,86,252,true,true));
            assertEquals(118,s.landingMs());
            s.destination(true);
            assertTrue(s.project(23,0,0,s.width,s.height,252));
            assertEquals(tx,s.tx,.01f);
            assertEquals(ty,s.ty,.01f);
            assertEquals(118,s.alignSettle(23,350,254,1));
            assertTrue(s.project(23,0,0,s.width,s.height,370));
            assertEquals(70,s.ty,.01f);
            assertTrue(s.settle(23,true,380));
            assertEquals(side,s.take(23,true,390));
        }
    }

    private SwipeLift pinned(int side,float edge,float y) {
        SwipeLift s=corner(side,false,true);
        float x=side==0 ? edge:s.width-edge;
        s.move(x,y,124);
        assertTrue(s.project(23,0,0,s.width,s.height,130));
        int l=Math.round(s.tx+s.crop.pad),t=Math.round(s.ty);
        assertTrue(cue.tile(s.width,s.radius,l,t,l+224,t+277));
        assertTrue(cue.shortTrip(s,1));
        return s;
    }

    @Test public void clampedOutwardReleaseKeepsTheIdenticalPoseOnBothSides() {
        for (int side=0;side<2;side++) for (int edge:new int[]{82,98}) {
            SwipeLift s=pinned(side,edge,140);
            float tx=s.tx,ty=s.ty,x=side==0 ? 82:1838;
            assertTrue(s.withinTile(x,86,cue.l,cue.t,cue.r,cue.b));
            assertTrue(s.releaseAt(x,86,260,true,true));
            assertEquals(118,s.landingMs());
            s.destination(true);
            assertTrue(s.project(23,0,0,1920,1200,260));
            assertEquals(tx,s.tx,.001f);
            assertEquals(ty,s.ty,.001f);
            s.destination(false);
            assertEquals(160,s.landingMs());
            assertEquals(-1,s.corner);
        }
    }

    @Test public void wideCropWithGripInsideTheEdgeStaysPinnedWithoutRetreat() {
        SwipeLift s=new SwipeLift();
        assertTrue(s.begin(23,1920,1200,1.75f,672,960));
        s.project(23,0,0,1920,1200,0);
        s.move(106,265,50);
        assertTrue(s.project(23,0,0,1920,1200,50));
        s.move(98,140,100);
        s.pause(true);
        assertTrue(s.project(23,0,0,1920,1200,120));
        assertTrue(s.crop.pad>0);
        assertTrue(LiftDock.grip(98,.35f,s.crop.width,1920)>0);
        assertEquals(0,s.tx+s.crop.pad,.01f);
        assertTrue(s.releaseAt(82,86,250,true,true));
        assertEquals(SwipeLift.Pin.FIXED,s.pin());
        s.clear();
        assertEquals(SwipeLift.Pin.NONE,s.pin());
    }

    @Test public void extrapolationReturningToThePhysicalSampleKeepsBothGrips() {
        for (int side=0;side<2;side++) {
            SwipeLift s=heldCorner(side,false);
            float px=side==0 ? 107:1813;
            float tx=s.tx,ty=s.ty;
            s.original(px,116,94,100);
            assertTrue(s.hasOriginal());
            assertTrue(s.releaseAt(px,116,260,true,true));
            assertFalse(s.hasOriginal());
            assertEquals(SwipeLift.Pin.ORIGINAL,s.pin());
            assertEquals(118,s.landingMs());
            s.destination(true);
            assertTrue(s.project(23,0,0,1920,1200,260));
            assertEquals(tx,s.tx,.001f);
            assertEquals(ty,s.ty,.001f);
        }
    }

    @Test public void predictionDoesNotHideActualMotionOrAMovingTile() {
        for (int step=0;step<4;step++) {
            SwipeLift s=heldCorner(0,false);
            float x=step==2 ? 122:107;
            s.original(x,116,95,100);
            if (step==1) s.move(82,86,110);
            assertFalse(s.releaseAt(x,step==0 ? 118:116,260,true,step!=3));
            assertEquals(160,s.landingMs());
        }
    }

    @Test public void staleForeignOrMalformedSamplesCannotRestoreARelease() {
        SwipeLift s=heldCorner(0,false);
        for (long[] pair:new long[][]{{87,100},{100,99},{101,100},{-1,100},{94,101}}) {
            s.original(107,116,pair[0],pair[1]);
            assertFalse(s.hasOriginal());
        }
        for (float x:new float[]{Float.NaN,-1,175,1813,1920}) {
            s.original(x,116,94,100);
            assertFalse(s.hasOriginal());
        }
        s.original(107,116,94,100);
        s.clear();
        assertFalse(s.hasOriginal());
    }

    @Test public void anOriginalSampleCannotOverrideTheHostOrQuietInterval() {
        for (int step=0;step<3;step++) {
            SwipeLift s=heldCorner(0,false);
            s.original(107,116,94,100);
            if (step==0) s.pause(false);
            assertFalse(s.releaseAt(107,116,step==1 ? 205:260,step!=2,true));
            assertEquals(160,s.landingMs());
            if (step==0) assertEquals(-1,s.corner);
        }
    }

    @Test public void pinnedDoesNotIncludeAnUnclampedGripOrAnOldProjection() {
        for (int side=0;side<2;side++) {
            float x=side==0 ? 82:1838;
            SwipeLift s=pinned(side,124,110);
            assertFalse(s.releaseAt(x,86,260,true,true));
            assertEquals(160,s.landingMs());
            s=pinned(side,82,140);
            s.move(x,132,144);
            assertFalse(s.releaseAt(x,86,260,true,true));
            assertEquals(160,s.landingMs());
        }
    }

    @Test public void crossAxisDriftNeedsOutwardTravelAndACloserCorner() {
        for (int side=0;side<2;side++) {
            SwipeLift s=pinned(side,82,140);
            float tx=s.tx,ty=s.ty;
            assertTrue(s.releaseAt(side==0 ? 90:1830,86,260,true,true));
            assertEquals(118,s.landingMs());
            s.destination(true);
            assertTrue(s.project(23,0,0,1920,1200,260));
            assertEquals(tx,s.tx,.001f);
            assertEquals(ty,s.ty,.001f);
        }
        assertFalse(pinned(0,82,140).releaseAt(92,108,260,true,true));
        assertFalse(pinned(0,44,156).releaseAt(4,166,260,true,true));
        assertFalse(pinned(0,82,140).releaseAt(82,175,260,true,true));
        assertFalse(pinned(0,82,140).releaseAt(82,Float.NaN,260,true,true));
    }

    @Test public void pinnedCannotExpandTheZoneOrSkipSilence() {
        assertFalse(pinned(0,82,140).releaseAt(82,86,229,true,true));
        assertFalse(pinned(0,82,140).releaseAt(82,86,260,true,false));
        assertFalse(pinned(0,82,140).releaseAt(82,86,260,false,true));
        assertFalse(pinned(0,82,140).releaseAt(82,55,260,true,true));
        assertTrue(pinned(0,82,140).releaseAt(82,56,260,true,true));
        assertFalse(pinned(0,82,140).releaseAt(93,86,260,true,true));
        assertFalse(pinned(0,82,140).releaseAt(40,151,260,true,true));
        assertFalse(heldCorner(0,true).releaseAt(82,40,260,true,true));
        SwipeLift s=pinned(0,82,140);
        s.pause(false);
        assertFalse(s.releaseAt(82,86,260,true,true));
        assertEquals(-1,s.corner);
    }

    @Test public void recentMoveEvenInsideTheDeadZoneDoesNotMaskAnUpShift() {
        SwipeLift s=heldCorner(0,true);
        s.move(85,88,230);
        assertFalse(s.releaseAt(107,86,252,true,true));
        assertEquals(160,s.landingMs());
        assertEquals(0,s.corner);
    }

    @Test public void anActualDragOrLargeReleaseStillUsesTheNormalClock() {
        for (boolean dragged:new boolean[]{true,false}) {
            SwipeLift s=heldCorner(0,true);
            if (dragged) s.move(107,86,235);
            assertFalse(s.releaseAt(dragged ? 107:136,86,252,true,true));
            assertEquals(160,s.landingMs());
            assertEquals(0,s.corner);
        }
    }

    @Test public void correctionRequiresBothPointsInTheSameMeasuredTile() {
        SwipeLift s=heldCorner(0,true);
        assertFalse(s.withinTile(107,86,90,0,282,277));
        assertFalse(s.withinTile(107,86,0,0,107,277));
        assertFalse(s.releaseAt(107,86,252,true,false));
        assertEquals(160,s.landingMs());
        s=heldCorner(0,true);
        assertFalse(s.releaseAt(107,86,252,false,true));
        assertEquals(160,s.landingMs());
    }

    @Test public void upCannotRescueARevokedPauseOrChangedDestination() {
        SwipeLift s=heldCorner(0,true);
        s.pause(false);
        assertFalse(s.releaseAt(107,86,252,true,true));
        assertEquals(-1,s.corner);
        s=heldCorner(0,true);
        assertTrue(s.releaseAt(107,86,252,true,true));
        s.destination(false);
        assertEquals(160,s.landingMs());
        assertFalse(s.settle(23,true,470));
    }

    @Test public void finalPointMustStillBeInTheOriginalCorner() {
        for (float x:new float[]{1118,190,Float.NaN,-1}) {
            SwipeLift s=heldCorner(0,true);
            assertFalse(s.releaseAt(x,86,252,true,true));
            assertEquals(-1,s.corner);
            assertEquals(160,s.landingMs());
        }
        SwipeLift s=heldCorner(0,true);
        s.move(158,86,240);
        assertFalse(s.releaseAt(177,86,395,true,true));
        assertEquals(-1,s.corner);
    }

    @Test public void unchangedReleaseStillLandsWithoutCorrectionAndCannotRepeat() {
        SwipeLift s=heldCorner(0,true);
        assertFalse(s.releaseAt(82,86,206,true,true));
        assertEquals(118,s.landingMs());
        assertFalse(s.releaseAt(107,86,350,true,true));
        s.clear();
        assertFalse(s.releaseAt(107,86,510,true,true));
        assertEquals(160,s.landingMs());
    }

    @Test public void quickDiagonalCanRevealDirectionsBeforeTheCropNearZone() {
        for (int w:new int[]{1200,1920}) for (int side:new int[]{0,1}) {
            int h=3120-w;
            var s=new SwipeLift();
            float x=side==0 ? w*.23f:w*.77f, y=h*.38f;
            assertTrue(s.begin(8,w,h,1.75f,w*.5f,h*.8f));
            s.move(x,y,160);
            assertEquals(1,s.mix,0);
            cue.begin(110,1);
            cue.frame(160);
            assertTrue(cue.alpha<.16f);
            cue.update(x,y,w,s.radius,s.mix,s.corner,false);
            cue.guide(s.paintedGuide());
            assertTrue(cue.follow(y,h,s.mix));
            assertEquals(1,cue.alpha,0);
            assertEquals(LiftCue.NONE,cue.phase);
            assertFalse(cue.frame(176));
            assertFalse(s.ready(310));
            assertEquals(-1,s.pauseDue());
            s.release(340);
            assertEquals(-1,s.corner);
        }
    }

    @Test public void lateFirstDrawKeepsBothChoicesButNeverDelaysReady() {
        for (int side=0;side<2;side++) {
            cue.begin(0,1);
            assertFalse(cue.frame(210));
            cue.update(side==0?210:1710,86,1920,189,1,-1,false);
            float split=cue.splitWeight();
            assertTrue(split<.5f);
            assertEquals(1,cue.alternative(split,215,1),0);
            cue.update(side==0?82:1838,86,1920,189,1,side,false);
            assertEquals(1,cue.alternative(0,279,1),0);
            assertEquals(LiftCue.HOLD,cue.phase);
            assertEquals(0,cue.splitWeight(),0);
            assertEquals(.5f,cue.alternative(0,303,1),.001f);
            cue.update(side==0?82:1838,86,1920,189,1,side,true);
            assertEquals(0,cue.alternative(0,304,1),0);
            assertEquals(LiftCue.READY,cue.phase);
            cue.end(305,true);
            assertEquals(0,cue.alternative(0,306,1),0);
        }
    }

    @Test public void aGreenFrameIsValidForOnlyOneContinuousSelection() {
        cue.begin(0,1);
        cue.frame(200);
        cue.update(1330,600,1920,189,1,1,true);
        assertFalse(cue.readyFor(1));
        cue.painted();
        assertTrue(cue.readyFor(1));
        assertFalse(cue.readyFor(0));
        cue.update(590,600,1920,189,1,0,true);
        assertFalse(cue.readyFor(0));
        cue.painted();
        assertTrue(cue.readyFor(0));
        cue.update(590,600,1920,189,1,0,false);
        cue.update(590,600,1920,189,1,0,true);
        assertFalse(cue.readyFor(0));
        cue.painted();
        cue.end(310,true);
        assertFalse(cue.readyFor(0));
        cue.begin(340,1);
        cue.update(590,600,1920,189,1,0,true);
        assertFalse(cue.readyFor(0));
    }

    @Test public void firstReadableHoldNamesDirectionAndDoesNotDelayGreen() {
        for (int side=0;side<2;side++) {
            cue.begin(0,1);
            cue.frame(210);
            cue.update(960,600,1920,189,1,side,false);
            assertEquals(1,cue.alternative(0,210,1),0);
            assertEquals(side==0?"向左小窗 · 稍停":"向右小窗 · 稍停",cue.action());
            cue.update(960,600,1920,189,1,side,true);
            assertEquals(1,cue.alternative(0,252,1),0);
            assertEquals("松手开小窗",cue.action());
            assertEquals(.5f,cue.alternative(0,298,1),.001f);
            assertEquals(0,cue.alternative(0,322,1),0);
        }
    }

    @Test public void latePairNeverSurvivesReleaseRetreatOrSideChange() {
        for (int side=-1;side<2;side++) {
            cue.begin(0,1);
            cue.frame(210);
            cue.update(1330,600,1920,189,1,1,false);
            assertEquals(1,cue.alternative(0,210,1),0);
            cue.update(960,600,1920,189,1,side,side==1);
            if (side==1) cue.end(211,true);
            if (side<0) cue.update(1330,600,1920,189,1,1,false);
            assertEquals(0,cue.alternative(0,212,1),0);
        }
        cue.begin(0,1);
        cue.frame(210);
        cue.update(1330,600,1920,189,1,1,true);
        assertEquals(0,cue.alternative(0,210,1),0);
    }

    @Test public void normalGuideDoesNotRestartOnRetreatOrChangeCustomSpeeds() {
        cue.begin(0,1);
        cue.frame(200);
        assertEquals(1,cue.alternative(1,210,1),0);
        assertEquals(.2f,cue.alternative(.2f,322,1),0);
        assertEquals(.1f,cue.alternative(.1f,340,1),0);
        cue.begin(350,1);
        assertEquals(.1f,cue.alternative(.1f,352,1),0);
        cue.frame(550);
        assertEquals(1,cue.alternative(.1f,551,1),0);
        cue.end(552,false);
        assertEquals(0,cue.alternative(0,553,1),0);
        cue.begin(600,2);
        cue.frame(1100);
        assertEquals(.1f,cue.alternative(.1f,1100,1),0);
    }

    @Test public void travelRevealsBothTargetsBeforeTheLastHalfOfAQuickDiagonal() {
        for (int h:new int[]{1200,1920}) for (int side=0;side<2;side++) {
            int w=3120-h;
            var lift=new SwipeLift();
            assertTrue(lift.begin(12,w,h,1.75f,w*.5f,h*.8f));
            cue.begin(100,1);
            float y=h*.58f,x=side==0 ? .32f*w : .68f*w;
            lift.move(x,y,120);
            cue.update(x,y,w,189,lift.mix,lift.corner,false);
            cue.guide(lift.paintedGuide());
            assertTrue(cue.follow(y,h,lift.mix));
            assertTrue(cue.alpha>.96f);
            assertEquals(LiftCue.NONE,cue.phase);
            assertEquals(1,cue.splitWeight(),0);
            assertEquals(-1,lift.corner);
            assertFalse(lift.ready(500));
        }
    }

    @Test public void approachingChipKeepsItsInsideEdgeAndClearsTheMaximumTile() {
        for (int side=0;side<2;side++) {
            cue.begin(0,1);
            float previous=LiftCue.LABEL_HALF;
            for (int d=378;d>=189;d--) {
                cue.update(side==0?d:1920-d,0,1920,189,1,-1,false);
                if (cue.phase==LiftCue.NONE) continue;
                assertEquals(side,cue.side);
                float half=cue.labelHalf(cue.splitWeight());
                assertTrue(half>=previous && half-previous<.4f);
                float center=cue.labelCenter(960,half);
                float edge=side==0?center:1920-center;
                assertEquals(879,edge+half,.001f);
                assertTrue(edge-half>189*(3+.043f+.046f/2)+1);
                previous=half;
            }
            assertEquals(LiftCue.ACTION_HALF,previous,0);
            for (boolean ready:new boolean[]{false,true}) {
                cue.update(side==0?82:1838,86,1920,189,1,side,ready);
                assertEquals(previous,cue.labelHalf(cue.splitWeight()),0);
                assertTrue(2*previous>cue.action().length()*189*.14f+2*LiftCue.LABEL_HEIGHT);
            }
        }
    }

    @Test public void chipDoesNotKeepAnExpandedSideWhenTheFingerCrossesBack() {
        cue.begin(0,1);
        cue.update(86,82,1920,189,1,0,true);
        assertEquals(733,cue.labelCenter(960,cue.labelHalf(cue.splitWeight())),0);
        cue.update(960,417,1920,189,1,-1,false);
        assertEquals(-1,cue.side);
        assertEquals(100,cue.labelHalf(cue.splitWeight()),0);
        cue.update(1834,82,1920,189,1,1,false);
        assertEquals(1187,cue.labelCenter(960,cue.labelHalf(cue.splitWeight())),0);
        assertEquals("小窗·稍作停留",cue.action());
        cue.end(100,false);
        assertFalse(cue.landing());
    }

    @Test public void travelFadeIsSmoothBoundedAndNeverRunsBackwards() {
        cue.begin(0,1);
        cue.guide(1);
        assertFalse(cue.follow(912,1200,1));
        assertTrue(cue.follow(792,1200,1));
        assertEquals(.5f,cue.alpha,.001f);
        assertFalse(cue.follow(817,1200,1));
        assertFalse(cue.follow(460,1200,.4f));
        assertTrue(cue.frame(40));
        assertEquals(.5f,cue.alpha,.001f);
        assertTrue(cue.frame(170));
        assertTrue(cue.alpha>.94f);
        assertFalse(cue.follow(712,1200,1));
        assertFalse(cue.frame(200));
    }

    @Test public void noTravelCreditForUnconfirmedOrStationaryGuides() {
        cue.begin(0,1,30);
        assertFalse(cue.follow(390,1200,1));
        cue.guide(1);
        assertFalse(cue.follow(390,1200,0));
        assertFalse(cue.follow(390,1200,Float.NaN));
        assertFalse(cue.follow(390,1200,1.1f));
        assertFalse(cue.follow(390,0,1));
        assertFalse(cue.follow(Float.NaN,1200,1));
        assertFalse(cue.follow(-1,1200,1));
        assertEquals(TargetPose.fraction(30,200),cue.alpha,.0001f);
        assertTrue(cue.follow(390,1200,.43f));
        assertEquals(.43f,cue.alpha,.0001f);
    }

    @Test public void travelCannotShortenCustomSpeedsOrChangeCancellation() {
        for (float speed:new float[]{.5f,.9999f,1.0001f,2}) {
            cue.begin(0,speed);
            cue.guide(1);
            assertFalse(cue.follow(300,1200,1));
            assertEquals(0,cue.alpha,0);
        }
        cue.begin(0,1);
        cue.guide(1);
        cue.follow(792,1200,1);
        cue.end(25,false);
        assertFalse(cue.follow(0,1200,1));
        assertTrue(cue.frame(100));
        assertEquals(.25f,cue.alpha,.001f);
        assertFalse(cue.frame(175));
        cue.begin(190,1);
        assertEquals(0,cue.alpha,0);
        assertFalse(cue.follow(360,1200,1));
    }

    @Test public void releaseAndChangingDirectionDoNotGrantAHold() {
        var s=corner(0,true,false);
        cue.guide(s.paintedGuide());
        assertTrue(cue.follow(86,1920,s.mix));
        assertEquals(LiftCue.HOLD,cue.phase);
        assertFalse(cue.shortTrip(s,0));
        s.move(1118,86,170);
        cue.update(1118,86,1200,189,s.mix,s.corner,s.ready(170));
        assertEquals(LiftCue.HOLD,cue.phase);
        assertEquals(1,cue.side);
        s.release(180);
        cue.guide(s.paintedGuide());
        assertFalse(cue.follow(86,1920,s.mix));
        assertEquals(-1,s.corner);
    }

    @Test public void uprightDirectionPairClearsCaptionAndFoldsBeforeLiveTile() {
        int radius=189;
        assertTrue(radius*(.62f-.193f)>70);
        assertTrue(2*LiftCue.UPRIGHT_HALF>8*radius*.14f+40);
        assertEquals(0,LiftCue.uprightSpace(Float.NaN,radius),0);
        assertEquals(0,LiftCue.uprightSpace(1200,0),0);
        float last=0;
        for (int y=0;y<=1920;y++) {
            float room=LiftCue.uprightSpace(y,radius);
            assertTrue(room>=last && room-last<.009f);
            last=room;
            if (y<=472) assertEquals(0,room,0);
            if (y>=662) assertEquals(1,room,0);
            float half=radius*.89f+(LiftCue.UPRIGHT_HALF-radius*.89f)*room;
            float offset=LiftCue.UPRIGHT_OFFSET*room;
            assertTrue(600-offset-half>radius);
            if (room>0) assertTrue(y-277>radius*(.62f+.193f));
            if (LiftCue.uprightAlternative(room)>0)
                assertTrue(offset+LiftCue.UPRIGHT_OFFSET>LiftCue.LABEL_HALF+half+12);
        }
    }

    @Test public void shortUprightPairNeverGrantsOrRenewsPermission() {
        for (int side=0;side<2;side++) {
            cue.begin(0,1);
            cue.update(side==0?331:869,1280,1200,189,1,side,false);
            cue.guide(1);
            cue.follow(1280,1920,1);
            assertEquals(1,cue.alternative(0,140,1),0);
            assertFalse(cue.readyFor(side));
            cue.update(side==0?331:869,1280,1200,189,1,side,true);
            cue.painted();
            assertTrue(cue.readyFor(side));
            assertEquals(1,cue.alternative(0,200,1),0);
            cue.end(202,true);
            assertEquals(0,cue.alternative(0,203,1),0);
            assertFalse(cue.readyFor(side));
        }
    }

    @Test public void portraitTravelOnlyMatchesTheMeasuredLane() {
        assertTrue(LiftCue.portraitLane(1200,1920,189,0));
        assertFalse(LiftCue.portraitLane(1200,1920,189,2));
        assertFalse(LiftCue.portraitLane(1200,1920,160,0));
        assertFalse(LiftCue.portraitLane(1080,1920,189,0));
        assertFalse(LiftCue.portraitLane(1200,1800,189,0));
    }

    @Test public void portraitRimKeepsTheMeasuredLandingAndClock() {
        for (int side=0;side<2;side++) {
            SwipeLift s=corner(side,true,true);
            int x=side==0 ? 0:1006;
            assertFalse(LiftCue.compactLane(s.width,s.height,s.radius));
            assertFalse(cue.shortTrip(s,0));
            assertTrue(cue.tile(s.width,s.radius,x,0,x+192,276));
            assertTrue(cue.shortTrip(s,0));
            assertFalse(cue.shortTrip(s,2));
            s.release(206,cue.shortTrip(s,0));
            s.destination(true);
            assertEquals(118,s.alignPage(23,350,207,1,false));
            assertEquals(118,s.alignSettle(23,350,208,1));
            assertTrue(s.project(23,0,0,1200,1920,324));
            assertEquals(side==0 ? 21:987,s.tx+s.crop.pad,1);
            assertEquals(70,s.ty,.01f);
            assertTrue(s.settle(23,true,350));
            assertEquals(side,s.take(23,true,480));
        }
    }

    @Test public void portraitRejectsUnreadyDistantWrongSizeAndStaleRims() {
        SwipeLift s=corner(0,true,false);
        assertTrue(cue.tile(1200,189,0,0,192,277));
        assertFalse(cue.shortTrip(s,0));
        cue.update(82,86,1200,189,1,0,true);
        assertTrue(cue.shortTrip(s,0));
        assertTrue(cue.tile(1200,189,0,0,224,277));
        assertFalse(cue.shortTrip(s,0));
        assertTrue(cue.tile(1200,189,0,170,192,447));
        assertFalse(cue.shortTrip(s,0));
        assertTrue(cue.tile(1200,189,0,0,192,277));
        assertTrue(s.move(1118,86,212));
        assertFalse(cue.shortTrip(s,0));
    }

    @Test public void portraitPacesOnlyTheMeasuredGripThroughBothLauncherClocks() {
        for (int side=0;side<=1;side++) {
            SwipeLift s=heldCorner(side,true);
            float x=side==0?82:1118;
            s.releaseAt(x,86,260,cue.shortTrip(s,0),true);
            s.paceEdge(0,60,265);
            assertEquals(96,s.landingMs());
            s.destination(true);
            assertEquals(96,s.alignPage(23,350,268,1,false));
            assertEquals(96,s.alignSettle(23,350,269,1));
            float last=0;
            for (int ms=0;ms<=96;ms++) {
                float left=300-ms,top=420+ms;
                assertTrue(s.project(23,left,top,600,960,260+ms));
                float y=top+s.ty;
                assertTrue(y>=last && y-last<=.876f);
                assertEquals(ms>=80,s.canOverlap(23,260+ms));
                assertEquals(-1,s.take(23,true,260+ms));
                last=y;
            }
            assertEquals(70,last,.001f);
            assertEquals(side==0?21:987,204+s.tx+s.crop.pad,1);
            assertTrue(s.settle(23,true,390));
            assertEquals(side,s.take(23,true,394));
        }
    }

    @Test public void tallCropNeedsCurrentProjectionAndActualUpOnTheEdge() {
        for (int i=0;i<8;i++) {
            SwipeLift s=heldCorner(0,true);
            if (i==0) s.move(81,86,135); // newer point without a projection
            if (i==1) assertFalse(s.project(23,0,0,0,1920,190));
            if (i==2) {
                s.move(107,86,136);
                assertTrue(s.project(23,0,0,1200,1920,140));
                assertTrue(s.tx>0);
            }
            s.releaseAt(i==3?107:82,86,260,true,i!=4);
            s.paceEdge(i==5?2:0,i==6?90:60,i==7?277:262);
            assertEquals(118,s.landingMs());
        }
    }

    @Test public void portraitResamplingCannotTurnRetreatIntoAnEdgeDrop() {
        for (int side=0;side<=1;side++) for (int i=0;i<6;i++) {
            SwipeLift s=heldCorner(side,true);
            float x=side==0?82:1118;
            s.original(x,130,i==1?87:92,100);
            if (i==2) s.move(x,86,140);
            if (i==3) s.pause(false);
            boolean held=s.releaseAt(i==4?(side==0?120:1080):x,i==5?133:130,260,true,true);
            assertEquals(i==0,held);
            assertEquals(i==0,s.pin()==SwipeLift.Pin.ORIGINAL);
            s.paceEdge(0,60,262);
            assertEquals(i==0,s.paced());
            s.destination(false);
            assertFalse(s.paced());
            assertFalse(s.canOverlap(23,340));
            assertEquals(-1,s.corner);
        }
    }

    private SwipeLift portraitRim(int side,float edge) {
        SwipeLift s=corner(side,true,true);
        float x=side==0 ? edge:1200-edge;
        s.move(x,86,140);
        assertTrue(s.project(23,0,0,1200,1920,148));
        int l=Math.round(s.tx+s.crop.pad);
        assertTrue(cue.tile(1200,189,l,0,l+192,277));
        assertTrue(cue.shortTrip(s,0));
        return s;
    }

    @Test public void portraitRimKeepsTheLastDrawnPoseWithoutAnOutwardJump() {
        for (int side=0;side<2;side++) for (int edge:new int[]{82,103,112,116}) {
            SwipeLift s=portraitRim(side,edge);
            float x=side==0 ? 108:1092;
            float start=s.tx+s.crop.pad;
            s.original(x,130,132,140);
            assertTrue(s.releaseAt(x,130,260,true,true));
            assertEquals(SwipeLift.Pin.RIM,s.pin());
            s.paceEdge(0,60,269);
            assertTrue(s.paced());
            s.destination(true);
            assertEquals(96,s.alignPage(23,350,270,1,false));
            assertEquals(96,s.alignSettle(23,350,271,1));
            float prev=start,top=0;
            for (int i=0;i<=96;i++) {
                float left=310-i;
                assertTrue(s.project(23,left,430,600,960,260+i));
                float pos=left+s.tx+s.crop.pad,y=430+s.ty;
                if (i==0) assertEquals(start,pos,.001f);
                assertTrue((pos-prev)*(side==0?1:-1)>=-.001f);
                assertTrue(Math.abs(pos-prev)<=21/80f+.001f);
                assertTrue(y>=top && y-top<=70/80f+.001f);
                assertEquals(i>=80,s.canOverlap(23,260+i));
                assertEquals(-1,s.take(23,true,260+i));
                prev=pos; top=y;
            }
            assertEquals(side==0?21:987,prev,1);
            assertEquals(70,top,.001f);
            assertTrue(s.settle(23,true,400));
            assertEquals(side,s.take(23,true,410));
        }
    }

    @Test public void displacedUpKeepsVisualOriginButNotShortClock() {
        for (int side=0;side<=1;side++) {
            SwipeLift s=portraitRim(side,110);
            float start=s.tx+s.crop.pad;
            assertFalse(s.releaseAt(side==0?164:1036,86,260,true,true));
            s.paceEdge(0,60,261);
            assertFalse(s.paced());
            assertEquals(160,s.landingMs());
            s.destination(true);
            assertEquals(160,s.alignSettle(23,350,270,1));
            float prev=start;
            for (int i=0;i<=160;i++) {
                float left=310-i;
                assertTrue(s.project(23,left,430,600,960,260+i));
                float pos=left+s.tx+s.crop.pad;
                if (i==0) assertEquals(start,pos,.001f);
                assertTrue((pos-prev)*(side==0?1:-1)>=-.001f);
                assertTrue(Math.abs(pos-prev)<.1f);
                assertFalse(s.canOverlap(23,260+i));
                assertEquals(-1,s.take(23,true,260+i));
                prev=pos;
            }
            assertEquals(side==0?21:987,prev,1);
            assertTrue(s.settle(23,true,425));
            assertEquals(side,s.take(23,true,430));
        }
    }

    @Test public void displacedUpNeedsCoveredStillRimAndSameRecentsCorner() {
        for (int i=0;i<8;i++) {
            SwipeLift s=portraitRim(0,i==5?125:i==6?78:110);
            if (i==1) s.move(124,86,248);
            if (i==2) s.pause(false);
            assertFalse(s.releaseAt(i==3?194:164,86,260,i!=7,i!=0));
            s.destination(i!=4);
            assertFalse(s.paced());
            if (i==2 || i==3 || i==4) assertEquals(-1,s.corner);
            assertTrue(s.project(23,0,0,1200,1920,260));
            assertTrue(s.tx+s.crop.pad>60);
        }
    }

    @Test public void physicalPortraitHoldDoesNotRequireSyntheticHistory() {
        for (int side=0;side<=1;side++) for (int edge:new int[]{104,116,118,135}) {
            SwipeLift s=portraitRim(side,edge);
            s.releaseAt(side==0 ? edge:1200-edge,86,260,true,true);
            s.paceEdge(0,60,261);
            assertEquals(edge<118,s.paced());
            s.destination(false);
            assertFalse(s.paced());
            assertEquals(-1,s.corner);
        }
    }

    @Test public void rimMustNotConvertRealRetreatStaleOrUncoveredMotion() {
        for (int side=0;side<2;side++) for (int i=0;i<12;i++) {
            SwipeLift s=portraitRim(side,i==0 ? 121:103);
            float physical=side==0?110:1090;
            if (i!=1) s.original(physical,130,i==2?126:134,140);
            if (i==3) s.move(physical,86,155);
            if (i==4) s.pause(false);
            if (i==5) assertFalse(s.project(23,0,0,0,1920,150));
            float x=i==6 ? (side==0?125:1075):physical;
            s.releaseAt(x,i==7?132:130,i==8?205:260,i!=9,i!=10);
            s.paceEdge(i==11?2:0,60,i==8?210:264);
            assertFalse(s.paced());
            if (i!=11) assertNotEquals(SwipeLift.Pin.RIM,s.pin());
        }
    }

    @Test public void portraitJitterOrChangedDestinationKeepsTheOrdinaryClock() {
        for (boolean moved:new boolean[]{false,true}) {
            SwipeLift s=corner(0,true,true);
            assertTrue(cue.tile(1200,189,0,0,192,277));
            if (moved) s.move(60,86,200);
            s.release(206,cue.shortTrip(s,0));
            s.destination(moved);
            assertEquals(SwipeLift.LANDING_MS,s.landingMs());
        }
    }

    @Test public void landscapeRetainsItsShortTripOnEitherSide() {
        for (int side=0;side<2;side++) {
            SwipeLift s=corner(side,false,true);
            int x=side==0 ? 0:1696;
            assertTrue(cue.tile(1920,189,x,0,x+224,277));
            assertTrue(cue.shortTrip(s,1));
            cue.end(207,true,118);
            assertFalse(cue.shortTrip(s,1));
        }
    }

    @Test public void lateFirstDrawCountsOnlyVerifiedQuietTime() {
        for (int late:new int[]{0,5,15,24,40,97,120}) {
            cue.begin(1210,1,150);
            cue.guide(1);
            cue.confirmGuide(1210,1210-late,false);
            int credit=Math.min(late,24);
            assertEquals(credit,cue.credit());
            assertTrue(cue.alpha<.56f);
            cue.frame(1210+40-credit);
            assertTrue(Math.round(cue.alpha*255)>=200);
            assertFalse(cue.frame(1210+64-credit));
            cue.end(1300,false);
            assertTrue(cue.frame(1375));
            assertEquals(.5f,cue.alpha,.001f);
        }
    }

    @Test public void visibleOrStaleConfirmationsNeverAdvanceTheFade() {
        for (long due:new long[]{-1,1079,1170,1201}) {
            cue.begin(1200,1,80);
            assertEquals(0,cue.credit());
            cue.guide(1);
            float old=cue.alpha;
            cue.confirmGuide(1200,due,due==1170);
            assertEquals(0,cue.credit());
            assertEquals(old,cue.alpha,0);
        }
        for (float speed:new float[]{0,.5f,2}) {
            cue.begin(1200,speed,80);
            cue.guide(1);
            cue.confirmGuide(1200,1160,false);
            assertEquals(0,cue.credit());
        }
    }

    @Test public void confirmedThumbHoldReachesContrastBeforeTheShortRelease() {
        for (int width:new int[]{1920,1200}) for (int side:new int[]{7,25}) {
            int x=width*side/32,h=3120-width,y=width==1920 ? 892 : 1428;
            SwipeLift lift=new SwipeLift();
            assertTrue(lift.begin(8,width,h,1.75f,x,h*.8f));
            lift.move(x,y,184,130);
            cue.begin(184,1,54);
            cue.update(x,y,width,lift.radius,lift.mix,lift.corner,false);
            cue.guide(lift.paintedGuide());
            cue.frame(201);
            float before=cue.alpha;
            assertTrue(lift.revealGuide(202));
            cue.guide(lift.paintedGuide());
            cue.confirmGuide(202);
            assertEquals(before,cue.alpha,0);
            assertTrue(cue.frame(218));
            float first=cue.alpha;
            assertTrue(first>before && first<.6f);
            assertTrue(cue.frame(234));
            assertTrue(cue.alpha>first && cue.alpha<.8f);
            assertTrue(cue.frame(250));
            assertTrue(cue.alpha>=.8f);
            assertFalse(cue.frame(266));
            assertEquals(1,cue.alpha,0);
            assertFalse(lift.ready(310));
            lift.release(310);
            assertEquals(-1,lift.corner);
        }
    }

    @Test public void confirmedFadeIsMonotonicBoundedAndDoesNotRestart() {
        for (int phase=0;phase<17;phase++) for (int credit:new int[]{0,32,54,80}) {
            cue.begin(500,1,credit);
            cue.guide(1);
            cue.frame(500);
            cue.confirmGuide(500);
            float prev=cue.alpha;
            for (int dt=phase;dt<90;dt+=17) {
                cue.confirmGuide(500+dt);
                cue.frame(500+dt);
                float a=cue.alpha;
                assertTrue(a>=prev && a<=1 && a>=TargetPose.fraction(credit+dt,200));
                assertTrue(a-prev<.4f);
                cue.frame(499+dt);
                assertEquals(a,cue.alpha,0);
                prev=a;
            }
            assertEquals(1,cue.alpha,0);
        }
    }

    @Test public void unconfirmedOrWithdrawnGuideKeepsOrdinaryClock() {
        for (int path=0;path<6;path++) {
            cue.begin(100,1);
            cue.guide(path==1 ? .99f : 1);
            if (path!=0) cue.confirmGuide(path==2 ? 99 : 100);
            if (path==3) cue.guide(0);
            if (path==4) cue.update(82,86,1920,189,1,0,false);
            if (path==5) cue.begin(100,1);
            assertTrue(cue.frame(164));
            assertEquals(TargetPose.fraction(64,200),cue.alpha,0);
        }
        for (float speed:new float[]{0,.5f,1.5f,2}) {
            cue.begin(100,speed);
            cue.guide(1);
            cue.confirmGuide(100);
            cue.frame(164);
            assertEquals(TargetPose.fraction(64,Math.round(200*speed)),cue.alpha,0);
        }
    }

    @Test public void releaseDuringConfirmationCannotPromoteOrRestartFade() {
        cue.begin(100,1,60);
        cue.guide(1);
        cue.confirmGuide(100);
        cue.frame(132);
        float atRelease=cue.alpha;
        cue.end(132,false);
        cue.confirmGuide(138);
        assertFalse(cue.landing());
        assertTrue(cue.frame(207));
        assertEquals(atRelease*.5f,cue.alpha,.001f);
        assertFalse(cue.frame(282));
        cue.begin(300,1);
        cue.frame(446);
        cue.guide(1);
        cue.confirmGuide(446);
        cue.frame(464);
        assertEquals(TargetPose.fraction(164,200),cue.alpha,0);
    }

    @Test public void matchedIdleCheckCreditsOnlyTheCurrentFingerHold() {
        var pending=new SwipeLift.Preview();
        Object state=new Object(),owner=new Object();
        assertTrue(pending.arm(state,8,owner,1052,1072));
        assertEquals(0,pending.fadeWait(1095));
        for (long time:new long[]{1096,1120,1144,1168})
            assertEquals(Step.ATTACH,pending.attempt(time,state,8,owner,true));
        // The fourth check is valid even though no more checks can run.
        assertEquals(116,pending.fadeWait(1168));
        cue.begin(1168,1,pending.fadeWait(1168));
        assertEquals(TargetPose.fraction(80,200),cue.alpha,0);
        assertTrue(cue.frame(1248));
        assertTrue(cue.alpha>.9f);
        assertFalse(cue.frame(1288));
        assertEquals(0,pending.fadeWait(1193));
        pending.moved(1200);
        assertEquals(0,pending.fadeWait(1200));
        pending.clear();
        assertEquals(0,pending.fadeWait(1224));
    }

    @Test public void shortDockKeepsItsOwnHoldThenUsesTheNormalFade() {
        cue.begin(0,1);
        cue.update(82,86,1920,189,1,0,true);
        cue.frame(210);
        cue.end(210,true,118);
        assertEquals(118,cue.delay(210));
        assertTrue(cue.frame(328));
        assertEquals(1,cue.alpha,0);
        assertTrue(cue.frame(403));
        assertEquals(.5f,cue.alpha,.001f);
        assertFalse(cue.frame(478));
    }

    @Test public void shortWaitCannotChangeExitOrLandingTime() {
        cue.begin(300,1,47);
        assertEquals(TargetPose.fraction(47,200),cue.alpha,0);
        cue.frame(316);
        float atRelease=cue.alpha;
        cue.end(316,false);
        assertFalse(cue.landing());
        assertEquals(0,cue.delay(316));
        assertTrue(cue.frame(391));
        assertEquals(atRelease*.5f,cue.alpha,.001f);
        assertFalse(cue.frame(466));
        cue.begin(600,1,80);
        cue.update(50,20,1200,189,1,0,true);
        cue.frame(730);
        cue.end(730,true);
        assertEquals(160,cue.delay(730));
        assertEquals(1,cue.alpha,0);
    }

    @Test public void staleTimesAndNonstandardAnimationSpeedsNeverBorrowTime() {
        for (long wait:new long[]{0,-10,193,Long.MAX_VALUE}) {
            cue.begin(300,1,wait);
            assertEquals(0,cue.alpha,0);
            assertTrue(cue.frame(400));
            assertEquals(.5f,cue.alpha,.001f);
        }
        for (float speed:new float[]{.5f,2,5}) {
            cue.begin(300,speed,120);
            assertEquals(0,cue.alpha,0);
            assertTrue(cue.frame(300+(long)(100*speed)));
            assertEquals(.5f,cue.alpha,.001f);
        }
        cue.begin(300,0,120);
        assertEquals(1,cue.alpha,0);
        assertFalse(cue.frame(300));
    }

    @Test public void shortHoldDirectionsClearLiveCardAndStatusCaption() {
        assertTrue(LiftCue.compactLane(1920,1200,189));
        assertFalse(LiftCue.compactLane(1200,1920,189));
        assertFalse(LiftCue.compactLane(1920,1200,160));
        assertTrue(LiftCue.LABEL_Y-LiftCue.LABEL_HEIGHT>0);
        for (int top:new int[]{70,82,107}) {
            assertTrue(LiftCue.LABEL_Y+LiftCue.LABEL_HEIGHT<top);
            assertTrue(.62f*189+.193f*189>top);
        }
        assertTrue(LiftCue.LABEL_OFFSET-LiftCue.LABEL_HALF>28*1.75f);
        assertTrue(960-LiftCue.LABEL_OFFSET-LiftCue.LABEL_HALF>189);
        assertTrue(2*LiftCue.LABEL_HALF>5*189*.14f);
    }

    @Test public void firstDrawInsideCornerNamesSideBeforeAndAfterPermission() {
        for (int side=0;side<2;side++) {
            String label="小窗";
            float x=side==0 ? 82:1838;
            cue.begin(0,1);
            assertEquals("左滑小窗 · 右滑小窗",cue.action());
            cue.update(x,86,1920,189,1,side,false);
            assertEquals(label+"·稍作停留",cue.action());
            cue.update(x,86,1920,189,1,side,true);
            assertEquals("松手开小窗",cue.action());
            cue.end(200,true,118);
            assertEquals("打开小窗",cue.action());
        }
    }

    @Test public void changingOrLeavingACornerNeverRetainsTheOldAction() {
        cue.begin(0,1);
        cue.update(82,86,1920,189,1,0,true);
        cue.update(1838,86,1920,189,1,1,false);
        assertEquals("小窗·稍作停留",cue.action());
        cue.update(1700,86,1920,189,1,-1,false);
        assertEquals("向右小窗",cue.action());
        cue.update(960,650,1920,189,1,-1,false);
        assertEquals("左滑小窗 · 右滑小窗",cue.action());
    }

    @Test public void twoDirectionsBlendIntoOneAsFingerNearsEitherCorner() {
        for (int side=0;side<=1;side++) {
            cue.begin(0,1);
            assertEquals(1,cue.splitWeight(),0);
            float previous=1;
            for (int d=378;d>=189;d--) {
                cue.update(side==0?d:1920-d,0,1920,189,1,-1,false);
                float weight=cue.splitWeight();
                assertTrue(weight>=0 && weight<=previous && previous-weight<.01f);
                previous=weight;
            }
            assertEquals(0,previous,0);
            cue.update(side==0?82:1838,86,1920,189,1,side,true);
            assertEquals(0,cue.splitWeight(),0);
            cue.end(200,true);
            assertEquals(0,cue.splitWeight(),0);
        }
    }

    @Test public void outlineOnlyFollowsTheSelectedCropUntilRelease() {
        cue.begin(0,1);
        assertFalse(cue.tile(1920,189,0,0,224,276));
        cue.update(82,86,1920,189,1,0,false);
        assertTrue(cue.tile(1920,189,0,0,224,276));
        assertTrue(cue.rim);
        assertEquals(224,cue.r);
        assertEquals(276,cue.b);
        assertFalse(cue.tile(1920,189,0,0,224.3f,276));
        cue.update(82,86,1920,189,1,0,true);
        assertTrue(cue.rim);
        cue.update(1838,86,1920,189,1,1,false);
        assertFalse(cue.rim);
        assertFalse(cue.tile(1920,189,0,0,224,276));
        assertTrue(cue.tile(1920,189,1696,0,1920,277));
        assertEquals(1696,cue.l);
        cue.update(1838,86,1920,189,1,1,true);
        cue.end(300,true);
        assertFalse(cue.rim);
        assertFalse(cue.tile(1920,189,1696,0,1920,277));
        assertTrue(cue.landing());
    }

    @Test public void badProjectionAndWithdrawalClearTheOutline() {
        cue.begin(0,1);
        cue.update(82,86,1200,189,1,0,false);
        for (float[] bad:new float[][]{{0,0,1200,1920},{0,0,Float.NaN,277},
                {200,0,392,277},{0,200,192,477},{30,0,30,277}}) {
            assertTrue(cue.tile(1200,189,0,0,192,277));
            assertTrue(cue.tile(1200,189,bad[0],bad[1],bad[2],bad[3]));
            assertFalse(cue.rim);
        }
        assertTrue(cue.tile(1200,189,0,0,192,277));
        cue.update(600,640,1200,189,1,-1,false);
        assertFalse(cue.rim);
    }

    @Test public void guideCanAppearBeforeTheCornerButNeverArmsIt() {
        var lift=new SwipeLift();
        cue.begin(0,1);
        assertTrue(lift.begin(8,1920,1200,1.75f,960,960));
        lift.move(960,836,220);
        assertEquals(0,lift.guide(),0);
        lift.pause(true);
        assertTrue(cue.guide(lift.guide()));
        assertEquals(1,cue.guide,0);
        assertFalse(cue.guide(lift.guide()));
        assertFalse(lift.ready(550));
        lift.pause(false);
        assertEquals(0,lift.guide(),0);
        lift.move(1370,560,570);
        assertEquals(1,lift.guide(),0);
        assertEquals(-1,lift.corner);
        lift.release(800);
        assertEquals(0,lift.guide(),0);
        cue.end(800,false);
        assertEquals(0,cue.guide,0);
        assertFalse(cue.guide(1));
        assertEquals(-1,lift.corner);
    }

    @Test public void motionWithoutDiagonalIntentStaysIdle() {
        cue.begin(0,1);
        assertFalse(cue.update(20,30,1920,189,0,-1,false));
        assertFalse(cue.update(960,20,1920,189,1,-1,false));
        assertEquals(LiftCue.NONE,cue.phase);
        assertEquals(-1,cue.side);
    }

    @Test public void bothSidesUseTheSameCropFalloffAndNoStableInvalidation() {
        cue.begin(0,1);
        assertTrue(cue.update(300,45,1920,189,1,-1,false));
        assertEquals(DockCrop.approach(300,45,189),cue.left,0);
        assertEquals(LiftCue.NEAR,cue.phase);
        assertEquals(0,cue.side);
        assertFalse(cue.update(300,45,1920,189,1,-1,false));
        float a=cue.left;
        assertTrue(cue.update(1620,45,1920,189,1,-1,false));
        assertEquals(0,cue.left,0);
        assertEquals(a,cue.right,0);
        assertEquals(1,cue.side);
    }

    @Test public void pauseRevocationAndWithdrawalAreImmediate() {
        cue.begin(0,1);
        cue.update(50,20,1200,189,1,0,false);
        assertEquals(LiftCue.HOLD,cue.phase);
        assertTrue(cue.update(50,20,1200,189,1,0,true));
        assertEquals(LiftCue.READY,cue.phase);
        assertTrue(cue.update(50,20,1200,189,1,0,false));
        assertEquals(LiftCue.HOLD,cue.phase);
        assertTrue(cue.update(480,200,1200,189,1,-1,true));
        assertEquals(LiftCue.NONE,cue.phase);
    }

    @Test public void actualPauseAndMotionDriveTheSameCueAsRelease() {
        SwipeLift lift=new SwipeLift();
        assertTrue(lift.begin(8,1920,1200,1.75f,960,836));
        lift.project(8,200,130,1400,875,0);
        cue.begin(0,1);
        lift.move(1842,83,300);
        lift.pause(true);
        cue.update(1842,83,1920,lift.radius,lift.mix,lift.corner,lift.ready(389));
        assertEquals(LiftCue.HOLD,cue.phase);
        assertEquals(1,cue.side);
        cue.update(1842,83,1920,lift.radius,lift.mix,lift.corner,lift.ready(390));
        assertEquals(LiftCue.READY,cue.phase);
        assertFalse(cue.frame(390));
        lift.release(390);
        cue.end(390,lift.corner>=0);
        assertTrue(cue.landing());
        assertEquals(160,cue.delay(390));
        assertTrue(cue.frame(550));
        assertEquals(1,cue.alpha,0);
        assertTrue(cue.frame(625));
        assertEquals(.5f,cue.alpha,.001f);
        assertFalse(cue.frame(700));
        assertTrue(cue.done());
    }

    @Test public void quickstepCanRevokeButNeverRefreshTheDeadline() {
        cue.begin(0,1);
        cue.frame(200);
        cue.update(50,40,1200,189,1,0,true);
        cue.end(300,true);
        cue.end(333,false);
        assertFalse(cue.landing());
        assertEquals(0,cue.delay(333));
        cue.end(400,true);
        cue.end(410,false);
        assertFalse(cue.update(1180,40,1200,189,1,1,true));
        assertFalse(cue.frame(483));
        assertTrue(cue.done());
    }

    @Test public void cancelMidEntryDoesNotFlashAtFullStrength() {
        cue.begin(100,1);
        assertTrue(cue.frame(200));
        assertEquals(.5f,cue.alpha,.001f);
        cue.end(200,false);
        assertTrue(cue.frame(200));
        assertEquals(.5f,cue.alpha,.001f);
        assertTrue(cue.frame(275));
        assertEquals(.25f,cue.alpha,.001f);
        assertFalse(cue.frame(350));
        assertTrue(cue.done());
    }

    @Test public void reducedMotionAndReuse() {
        for(float scale:new float[]{0,-1,Float.NaN}) {
            cue.begin(0,scale);
            cue.update(50,20,1200,189,1,0,true);
            assertFalse(cue.frame(0));
            assertEquals(1,cue.alpha,0);
            cue.end(20,true);
            assertFalse(cue.frame(20));
            assertTrue(cue.done());
        }
        cue.begin(30,2);
        assertFalse(cue.done());
        assertFalse(cue.landing());
        assertEquals(LiftCue.NONE,cue.phase);
        assertTrue(cue.frame(230));
        assertEquals(.5f,cue.alpha,.001f);
    }
}
