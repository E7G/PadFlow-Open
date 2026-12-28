package dev.e7g.padflow;

import org.junit.Test;
import dev.e7g.padflow.MiniTap.Arrival.Result;
import static org.junit.Assert.*;

public class MiniTapTest {
    private final MiniTap.Group group=new MiniTap.Group();
    private final MiniTap a=new MiniTap(group,100), b=new MiniTap(group,100);

    private void tap(MiniTap tap,long down,long up) {
        tap.down(down,down,100,90);
        assertFalse(tap.up(up,100,90));
    }
    @Test public void aNewContactRevokesAnyDelayedFocus() {
        tap(a,100,145);
        assertTrue(a.latest());
        b.down(180,180,50,50);
        assertTrue(a.pending());
        assertFalse(a.latest());
        assertFalse(b.latest());
        assertFalse(b.up(200,50,50));
        assertTrue(b.latest());
        b.clear();
        assertFalse(a.latest());
    }
    @Test public void acceptedReleaseKeepsOnlyTheRemainderOfTheOriginalPress() {
        MiniTap.Press p=new MiniTap.Press();
        assertTrue(p.begin(300,312));
        assertTrue(p.retain(300,345,true));
        assertEquals(500,p.deadline());
        assertTrue(p.visible(499));
        assertFalse(p.retain(300,500,true));
        assertEquals(-1,p.deadline());
    }

    @Test public void cancelledMismatchedOrDetachedPressCannotBeRelitByUp() {
        MiniTap.Press p=new MiniTap.Press();
        for (int n=0;n<4;n++) {
            assertTrue(p.begin(300,310));
            if (n==0) p.clear();
            assertFalse(p.retain(n==1 ? 301 : 300,n==2 ? 299 : 350,n!=3));
            assertFalse(p.visible(370));
            assertFalse(p.retain(300,380,true));
        }
    }

    @Test public void feedbackUsesInputTimeAndExpiresWithoutUp() {
        MiniTap.Press press=new MiniTap.Press();
        assertFalse(press.visible(0));
        assertTrue(press.begin(100,148));
        assertEquals(300,press.deadline());
        assertTrue(press.visible(299));
        assertFalse(press.visible(300));
        assertFalse(press.begin(100,301));
        assertFalse(press.begin(401,400));
        assertFalse(press.begin(-1,0));
        assertEquals(-1,press.deadline());
    }

    @Test public void feedbackCancelAndRepressDoNotChangeDoubleTap() {
        MiniTap.Press press=new MiniTap.Press();
        assertTrue(press.begin(0,0));
        tap(a,0,40);
        assertTrue(press.clear());
        assertFalse(press.clear());
        assertFalse(press.visible(50));
        assertTrue(press.begin(180,191));
        a.down(180,180,100,90);
        assertTrue(press.visible(201));
        assertTrue(a.up(225,100,90));
        assertFalse(a.pending());
        assertTrue(press.clear());
    }

    @Test public void completedCoverPairsOnlyOnTheFirstNativeUp() {
        assertTrue(MiniTap.centered(64,0));
        assertFalse(MiniTap.centered(64,1));
        var first=new CornerTicket.Press(100,140,1);
        a.down(299,299,0,0);
        assertTrue(a.joinCover(first,34,0));
        assertFalse(a.joinCover(first,0,0));
        assertTrue(a.up(330,0,0));
        assertFalse(a.pending());
        a.down(350,350,0,0);
        assertFalse(a.joinCover(new CornerTicket.Press(300,320,1),0,0));
    }

    @Test public void coverCannotBypassOrderTimeOrDistance() {
        for (int i=0;i<8;i++) {
            MiniTap.Group g=new MiniTap.Group();
            MiniTap tap=new MiniTap(g,i==7?65:100);
            if (i==0) new MiniTap(g,100).down(160,160,0,0);
            tap.down(i==1?300:210,i==2?100:210,0,0);
            var first=new CornerTicket.Press(100,i==3?-1:i==4?211:180,1);
            assertFalse(tap.joinCover(first,i==5?35:i==6?Float.NaN:0,0));
            assertFalse(tap.up(320,0,0));
        }
    }

    @Test public void coverPairCancelCannotBecomeFull() {
        a.down(200,200,0,0);
        assertTrue(a.joinCover(new CornerTicket.Press(100,150,1),0,0));
        a.clear();
        assertFalse(a.up(230,0,0));
        assertFalse(a.pending());
    }

    private static Motion opening() {
        Motion m=new Motion(1.75f,new EdgeSlots());
        m.sync(0,49,1920,1102,718,888,601,156,1920,1200);
        return m;
    }

    private static void restore(Motion m,int side) {
        assertTrue(m.reserveCorner(side));
        m.begin();
        m.end(Motion.Grip.MOVE,0,0,0,0,0,0,true,0);
        assertTrue(m.animating());
    }

    private static float radius(Motion m) {
        return m.bufferRadius(false)*m.scale;
    }

    @Test public void titleHoldFreezesAndResumesTheExactTapPhase() {
        for (int side=0;side<2;side++) for (int ms=0;ms<200;ms++) {
            Motion m=opening(),ref=opening();
            restore(m,side); restore(ref,side);
            long t=ms*1_000_000L, pause=85_000_000L;
            m.stepFrame(t); ref.stepFrame(t);
            m.beginTitle(false);
            assertTrue(m.holdingTap());
            assertFalse(m.animating());
            m.stepFrame(t+pause);
            assertEquals(ref.x,m.x,0);
            assertEquals(radius(ref),radius(m),0);
            assertEquals(Motion.Action.NONE,m.resumeHeldTap(t+pause,true));
            assertNull(m.resumeHeldTap(t+pause,true));
            for (long dt=0;dt<=220_000_000L;dt+=16_666_667L) {
                m.stepFrame(t+pause+dt); ref.stepFrame(t+dt);
                assertEquals(ref.x,m.x,0);
                assertEquals(ref.y,m.y,0);
                assertEquals(ref.scale,m.scale,0);
                assertEquals(radius(ref),radius(m),0);
            }
            assertTrue(m.atHome());
        }
    }

    @Test public void actualDragTakesTheDrawnOriginAndForgetsTheTap() {
        for (int side=0;side<2;side++) {
            Motion m=opening();
            restore(m,side);
            m.step(93_000_000L);
            float x=m.x,y=m.y,s=m.scale;
            m.beginTitle(false);
            int dx=side==0 ? 42 : -42;
            m.drag(Motion.Grip.MOVE,dx,33);
            assertEquals(x+dx,m.x,0);
            assertEquals(y+33,m.y,0);
            assertEquals(s,m.scale,0);
            assertNull(m.resumeHeldTap(400_000_000L,true));
        }
    }

    @Test public void disabledAnimationLandsAndResetCannotReviveOldTap() {
        for (int path=0;path<6;path++) {
            Motion m=opening();
            restore(m,0);
            m.step(55_000_000L);
            m.beginTitle(false);
            switch (path) {
                case 0 -> m.cancel();
                case 1 -> m.hide();
                case 2 -> m.sync(0,49,1200,1822,718,888,241,516,1200,1920);
                case 3 -> m.discardHeldTap();
                case 4 -> m.slideTo(400,120,90_000_000L);
                default -> {
                    assertEquals(Motion.Action.NONE,m.resumeHeldTap(100_000_000L,false));
                    assertTrue(m.atHome());
                }
            }
            assertNull(m.resumeHeldTap(220_000_000L,true));
        }
    }

    @Test public void titleHoldDoesNotLosePeerAvoidanceCommit() {
        EdgeSlots slots=new EdgeSlots();
        Motion m=new Motion(1.75f,slots),peer=new Motion(1.75f,slots);
        for (Motion a:new Motion[]{peer,m}) {
            a.sync(0,49,1920,1102,718,888,601,156,1920,1200);
            slots.show(a,true);
        }
        assertTrue(m.reserveCorner(1));
        m.begin();
        assertEquals(Motion.Action.COMMIT,m.end(Motion.Grip.MOVE,0,0,0,0,0,0,true,0));
        float x=m.finalX(),y=m.finalY();
        m.step(89_000_000L);
        m.beginTitle(true);
        assertEquals(Motion.Action.COMMIT,m.resumeHeldTap(250_000_000L,true));
        assertFalse(m.finishCaughtDrop(260_000_000L,true));
        m.step(361_000_000L);
        assertEquals(x,m.x,0);
        assertEquals(y,m.y,0);
        assertFalse(m.animating());
    }

    @Test public void tapExpandsRadiusAndBoundsTogetherFromBothCorners() {
        for (int side=0;side<2;side++) for (boolean portrait:new boolean[]{false,true}) {
            Motion m=opening();
            if (portrait) m.sync(0,49,1200,1822,718,888,241,516,1200,1920);
            restore(m,side);
            float x=m.x,y=m.y,s=m.scale;
            assertEquals(21,radius(m),.001f);
            m.step(100_000_000L);
            float f=(m.scale-s)/(1-s);
            assertEquals(.75876f,f,.0001f);
            assertEquals(x+(m.homeX-x)*f,m.x,.001f);
            assertEquals(y+(m.homeY-y)*f,m.y,.001f);
            assertEquals(21+11*f,radius(m),.001f);
            m.step(200_000_000L);
            assertTrue(m.atHome());
            assertEquals(32,radius(m),.001f);
        }
    }

    @Test public void tapHasBoundedStepsAcrossFramePhases() {
        for (int hz:new int[]{60,90,120}) for (int phase=0;phase<16;phase++) {
            Motion m=opening();
            restore(m,0);
            float s=m.scale,prev=0;
            for (long ns=phase*1_000_000L*60/hz;ns<220_000_000L;ns+=1_000_000_000L/hz) {
                m.step(ns);
                float progress=(m.scale-s)/(1-s);
                assertTrue(progress>=prev && progress<=1);
                assertTrue(progress-prev<=.161f*60/hz);
                prev=progress;
            }
            assertTrue(m.atHome());
        }
    }

    @Test public void footerPreparationCannotBorrowFromTheNextGesture() {
        assertFalse(MiniTap.canStageFooter(999,1200));
        assertTrue(MiniTap.canStageFooter(1000,1200));
        assertTrue(MiniTap.canStageFooter(1150,1200));
        assertFalse(MiniTap.canStageFooter(1151,1200));
        assertFalse(MiniTap.canStageFooter(1200,1200));
        assertFalse(MiniTap.canStageFooter(1300,-1));
        assertFalse(MiniTap.canStageFooter(Long.MAX_VALUE,Long.MAX_VALUE));
        assertFalse(MiniTap.mayUseFooter(1199,1200));
        assertTrue(MiniTap.mayUseFooter(1200,1200));
        assertTrue(MiniTap.mayUseFooter(1249,1200));
        assertFalse(MiniTap.mayUseFooter(1250,1200));
        assertFalse(MiniTap.mayUseFooter(0,-1));
    }

    @Test public void onlyInFlightRestorePulsesBelongToTheTap() {
        Motion m=opening();
        assertFalse(m.restoringTap());
        restore(m,0);
        assertTrue(m.restoringTap());
        m.stepFrame(100_000_000L);
        assertTrue(m.restoringTap());
        m.stepFrame(200_000_000L);
        assertFalse(m.restoringTap());
        restore(m,1);
        m.stepFrame(11_000_000L);
        m.beginMove();
        assertFalse(m.restoringTap());
    }

    @Test public void normalVsyncUsesOriginalTapResponse() {
        for (int hz:new int[]{60,90,120}) for (int phase=0;phase<16;phase++) {
            Motion a=opening(),b=opening();
            restore(a,1); restore(b,1);
            assertTrue(a.startingTap());
            for (long ns=phase*1_000_000L*60/hz;ns<220_000_000L;ns+=1_000_000_000L/hz) {
                a.stepFrame(ns);
                b.step(ns);
                assertEquals(b.scale,a.scale,0);
                assertEquals(b.x,a.x,0);
                assertEquals(radius(b),radius(a),0);
            }
            assertTrue(a.atHome());
            assertFalse(a.startingTap());
        }
    }

    @Test public void compactPoseCannotSpendTwoMissingLaunchPulsesAtOnce() {
        // Portrait clover: a traversal ran between the unchanged pose
        // and the first two moving transactions. Only the second was visible.
        for (int side=0;side<2;side++) {
            Motion m=new Motion(1.75f,new EdgeSlots());
            m.sync(0,49,1200,1822,718,1033,241,443,1200,1920);
            restore(m,side);
            float x=m.x,y=m.y,s=m.scale;
            m.stepFrame(0);
            m.stepFrame(32_600_000L);
            assertEquals(218,m.w*m.scale,1);
            float first=m.scale;
            m.stepFrame(32_600_000L);
            m.stepFrame(20_000_000L);
            assertEquals(first,m.scale,0);
            m.stepFrame(49_300_000L);
            assertEquals(279,m.w*m.scale,1);
            float f=(m.scale-s)/(1-s);
            assertEquals(x+(m.homeX-x)*f,m.x,.001f);
            assertEquals(y+(m.homeY-y)*f,m.y,.001f);
            assertEquals(21+11*f,radius(m),.001f);
            assertTrue(m.y+m.h*m.scale-y-m.h*s<190);
            m.stepFrame(200_000_000L);
            assertTrue(m.atHome());
        }
    }

    @Test public void launchReceiptsAreBoundedAndCannotReleaseAnotherPair() {
        MiniTap.Launch l=new MiniTap.Launch();
        MiniTap.Launch.Receipt a=l.sent(0);
        assertFalse(l.pressure(50_000_000L));
        MiniTap.Launch.Receipt b=l.sent(16_000_000L);
        assertFalse(l.pressure(23_999_999L));
        assertTrue(l.pressure(24_000_000L));
        assertTrue(l.pressure(27_180_000L));
        MiniTap.Launch.Receipt c=l.sent(32_000_000L);
        a.commit();
        assertTrue(l.pressure(48_000_000L));
        c.commit();
        assertFalse(l.pressure(48_000_000L));
        assertNull(l.sent(50_000_000L));
        MiniTap.Launch next=new MiniTap.Launch();
        MiniTap.Launch.Receipt first=next.sent(0);
        next.sent(14_000_000L);
        b.commit();
        assertTrue(next.pressure(40_000_000L));
        first.commit();
        assertFalse(next.pressure(40_000_000L));
    }

    @Test public void lateAcknowledgementSlowsOnlyTheCrowdedStart() {
        for (int side=0;side<2;side++) {
            Motion m=opening();
            restore(m,side);
            m.tapLaunch=new MiniTap.Launch();
            assertFalse(m.watchTap());
            float s=m.scale,prev=0;
            for (int i=0;i<12;i++) {
                long now=12_000_000L+i*16_666_667L;
                boolean pressure=m.tapLaunch!=null && m.tapLaunch.pressure(now);
                assertEquals(i==2 || i==3,pressure);
                m.stepFrame(now,pressure);
                if (i<3) {
                    assertTrue(m.watchTap());
                    m.tapLaunch.sent(now);
                }
                float f=(m.scale-s)/(1-s);
                assertTrue(f>=prev && f-prev<=(pressure?.08251f:.16501f));
                assertEquals(21+11*f,radius(m),.001f);
                prev=f;
                if (i==3) {
                    assertNull(m.tapLaunch.sent(now));
                    m.tapLaunch=null;
                }
            }
            m.stepFrame(200_000_000L,true);
            assertTrue(m.atHome());
            assertNull(m.tapLaunch);
            restore(m,side);
            m.tapLaunch=new MiniTap.Launch();
            m.stepFrame(12_000_000L);
            m.beginTitle(false);
            assertNull(m.tapLaunch);
        }
    }

    @Test public void delayedFirstPulsePreservesTheOriginalLandingDeadline() {
        for (int hz:new int[]{60,90,120}) for (int late=17;late<=65;late++) {
            Motion m=opening();
            restore(m,0);
            float s=m.scale,prev=0;
            long at=late*1_000_000L;
            for (;at<200_000_000L;at+=1_000_000_000L/hz) {
                m.stepFrame(at);
                float f=(m.scale-s)/(1-s);
                assertTrue(f>=prev && f-prev<=.16501f);
                if (prev==0) assertTrue(f<=.05f);
                prev=f;
            }
            m.stepFrame(200_000_000L);
            assertTrue(m.atHome());
            assertTrue(1-prev<=.16501f);
        }
    }

    @Test public void lostTwoPulsesDoNotJumpAcrossTheScreen() {
        for (int side=0;side<2;side++) for (int lost=0;lost<=8;lost++) {
            Motion m=opening();
            restore(m,side);
            float x=m.x,y=m.y,s=m.scale,prev=0;
            for (int i=0;i<=12;i++) {
                if (i==lost || i==lost+1) continue;
                long now=11_000_000L+i*16_666_667L;
                m.stepFrame(now);
                float f=(m.scale-s)/(1-s);
                assertTrue(f>=prev && f-prev<=.16501f);
                assertEquals(x+(m.homeX-x)*f,m.x,.001f);
                assertEquals(y+(m.homeY-y)*f,m.y,.001f);
                assertEquals(21+11*f,radius(m),.001f);
                float drawn=m.scale;
                m.stepFrame(now);
                m.stepFrame(now-2_000_000L);
                assertEquals(drawn,m.scale,0);
                prev=f;
            }
            assertTrue(m.atHome());
        }
    }

    @Test public void severeStallStillFinishesOnTimeAndRegrabCancelsRecovery() {
        Motion m=opening();
        restore(m,1);
        float s=m.scale;
        m.stepFrame(10_000_000L);
        m.stepFrame(160_000_000L);
        assertTrue((m.scale-s)/(1-s)>.32f);
        m.stepFrame(180_000_000L);
        m.stepFrame(200_000_000L);
        assertTrue(m.atHome());
        restore(m,0);
        m.stepFrame(11_000_000L);
        m.stepFrame(61_000_000L);
        float drawn=m.scale;
        m.beginMove();
        m.stepFrame(205_000_000L);
        assertEquals(drawn,m.scale,0);
        assertFalse(m.startingTap());
    }

    @Test public void tapRestoresExactlyEvenWithoutFrames() {
        Motion m=opening();
        restore(m,1);
        m.step(Long.MAX_VALUE);
        assertTrue(m.atHome());
        assertEquals(32,radius(m),.001f);
    }

    @Test public void regrabStopsTapClockAndCancelClearsRadius() {
        Motion m=opening();
        restore(m,0);
        m.step(60_000_000L);
        float x=m.x,s=m.scale;
        m.beginMove();
        m.step(200_000_000L);
        assertEquals(x,m.x,0);
        assertEquals(s,m.scale,0);
        m.cancel();
        assertTrue(m.atHome());
        assertEquals(32,radius(m),.001f);
        assertTrue(m.reserveCorner(1));
        assertEquals(21,radius(m),.001f);
    }

    @Test public void slideReplacesTapRatherThanInheritingItsProgress() {
        Motion m=opening();
        restore(m,0);
        m.step(45_000_000L);
        float x=m.x;
        assertTrue(m.slideTo(500,160,45_000_000L));
        m.step(145_000_000L);
        assertEquals(.87f,(m.x-x)/(500-x),.002f);
        assertEquals(32,radius(m),.001f);
    }

    @Test public void arrivalUsesOriginalTapClockAndSupportsASecondTap() {
        MiniTap.Arrival hold=new MiniTap.Arrival(a);
        Motion m=opening();
        assertTrue(hold.start(0,m,1000,2,132,209));
        hold.track(1000,1012,2,135,209,14,false);
        hold.track(1000,1025,2,135,210,14,true);
        assertTrue(hold.complete());
        assertFalse(a.pending());
        assertTrue(m.reserveCorner(0));
        assertEquals(Result.SINGLE,hold.transfer(m,1070));
        assertEquals(1200,a.deadline());
        assertEquals(Result.NONE,hold.transfer(m,1080));
        a.down(1195,1195,132,209);
        assertTrue(a.up(1220,132,209));
    }

    private MiniTap.Arrival first(Motion m,int side,int x) {
        MiniTap.Arrival hold=new MiniTap.Arrival(a);
        assertTrue(hold.start(side,m,10,0,x,209));
        hold.track(10,25,0,x,209,14,true);
        return hold;
    }

    @Test public void twoEarlyContactsCommitOnlyOnceOnEitherSide() {
        for (int side=0;side<2;side++) for (boolean held:new boolean[]{true,false}) {
            Motion m=opening();
            int x=side==0 ? 132:1787;
            MiniTap.Arrival hold=first(m,side,x);
            assertTrue(hold.start(side,m,209,1,x,209));
            assertFalse(a.pending());
            if (held) assertTrue(m.reserveCorner(side));
            hold.track(209,240,1,x,209,14,true);
            if (!held) assertTrue(m.reserveCorner(side));
            assertEquals(Result.FULL,hold.transfer(m,260));
            assertEquals(Result.NONE,hold.transfer(m,261));
            assertFalse(a.pending());
        }
    }

    @Test public void earlyPairUsesSharedTimeDistanceAndTaskRules() {
        for (int n=0;n<4;n++) {
            Motion m=opening();
            MiniTap.Arrival hold=first(m,0,132);
            if (n==0) tap(b,55,80);
            int start=n==1 ? 210:100, x=n==2 ? 233:132;
            if (n==3) hold.clear();
            assertTrue(hold.start(0,m,start,0,x,209));
            hold.track(start,start+25,0,x,209,14,true);
            assertTrue(m.reserveCorner(0));
            assertEquals(Result.SINGLE,hold.transfer(m,260));
            assertEquals(start+200,a.deadline());
        }
    }

    @Test public void movingSecondPressCanDragButNeverMaximizes() {
        Motion m=opening();
        MiniTap.Arrival hold=first(m,0,132);
        assertTrue(hold.start(0,m,70,0,132,209));
        hold.track(70,90,0,220,350,14,false);
        assertTrue(m.reserveCorner(0));
        assertEquals(Motion.Grip.MOVE,hold.resumeGrip(m,105));
        hold.clear();
        assertEquals(Result.NONE,hold.transfer(m,120));
        assertFalse(a.pending());
    }

    @Test public void interruptedOrRelocatedPairCannotFireOnCommit() {
        for (int n=0;n<4;n++) {
            Motion m=opening();
            MiniTap.Arrival hold=first(m,0,132);
            assertTrue(hold.start(0,m,70,0,132,209));
            hold.track(70,95,0,132,209,14,true);
            if (n==0) tap(b,105,110);
            if (n==1) hold.clear();
            assertTrue(m.reserveCorner(n==2 ? 1:0));
            assertEquals(Result.NONE,hold.transfer(m,n==3 ? 471:123));
            assertFalse(a.pending());
            if (n==0) {
                b.down(130,130,100,90);
                assertTrue(b.up(140,100,90));
            }
        }
    }

    @Test public void coverAndNativePairMayFinishInEitherLandingOrder() {
        for (boolean upFirst:new boolean[]{true,false}) {
            Motion m=opening();
            MiniTap taps=new MiniTap(new MiniTap.Group(),100);
            MiniTap.Arrival hold=new MiniTap.Arrival(taps);
            assertTrue(hold.start(1,m,180,0,1787,209));
            if (upFirst) hold.track(180,205,0,1787,209,14,true);
            assertTrue(m.reserveCorner(1));
            assertTrue(taps.joinCover(new CornerTicket.Press(50,75,1),
                    hold.x-(m.x+m.w*m.scale*.5f),hold.y-(m.y+m.h*m.scale*.5f)));
            if (!upFirst) hold.track(180,215,0,1787,209,14,true);
            assertEquals(Result.FULL,hold.transfer(m,220));
            assertFalse(taps.pending());
            assertEquals(Result.NONE,hold.transfer(m,221));
        }
    }

    @Test public void arrivalIsScopedToRawCornerAndActualContact() {
        MiniTap.Arrival hold=new MiniTap.Arrival(a);
        Motion m=opening();
        for (int side:new int[]{-1,0,2}) assertFalse(hold.start(side,m,10,0,1787,209));
        assertFalse(hold.start(1,m,10,0,960,600));
        assertFalse(hold.start(1,m,10,0,1787,349));
        assertFalse(hold.start(1,m,10,0,Float.NaN,209));
        for (int n=0;n<7;n++) {
            assertTrue(hold.start(1,m,10,0,1787,209));
            hold.track(n==0 ? 11:10,n==1 ? 9:75,n==2 ? 1:0,n==3 ? 1820:1787,209,14,n!=4);
            if (n==5) hold.clear();
            assertEquals(Result.NONE,hold.transfer(m,n==6 ? 411:110));
            assertFalse(hold.active());
            assertFalse(a.pending());
        }
    }

    @Test public void arrivalCanEndAfterTheTaskLandsAndRejectsReturningDrags() {
        MiniTap.Arrival hold=new MiniTap.Arrival(a);
        Motion m=opening();
        assertTrue(hold.start(1,m,10,0,1787,209));
        hold.track(10,20,0,1787,230,14,false);
        hold.track(10,30,0,1787,209,14,true);
        assertFalse(hold.complete());
        assertTrue(hold.start(1,m,100,0,1787,209));
        assertTrue(m.reserveCorner(1));
        hold.track(100,185,0,1787,209,14,true);
        assertEquals(Result.SINGLE,hold.transfer(m,185));
        assertEquals(300,a.deadline());
    }

    @Test public void heldFingerMovesFromDownAcrossEitherLandingOrder() {
        for (int side=0;side<2;side++) for (boolean early:new boolean[]{true,false}) {
            Motion m=opening();
            MiniTap.Arrival hold=new MiniTap.Arrival(a);
            int x=side==0 ? 132:1787,dx=side==0 ? 180:-180;
            assertTrue(hold.start(side,m,10,0,x,209));
            if (!early) assertTrue(m.reserveCorner(side));
            hold.track(10,20,0,x+dx,350,14,false);
            if (early) {
                assertNull(hold.resumeGrip(m,20));
                assertTrue(m.reserveCorner(side));
            }
            Motion.Grip grip=hold.resumeGrip(m,30);
            assertEquals(Motion.Grip.MOVE,grip);
            float left=m.x,top=m.y;
            m.beginMove();
            m.drag(grip,hold.currentX-hold.x,hold.currentY-hold.y);
            assertEquals(left+dx,m.x,.1f);
            assertEquals(top+141,m.y,.1f);
            hold.clear();
            assertNull(hold.resumeGrip(m,35));
        }
    }

    @Test public void heldCornerKeepsOriginalGripNotCurrentFingerPosition() {
        for (int side=0;side<2;side++) {
            Motion m=opening();
            MiniTap.Arrival hold=new MiniTap.Arrival(a);
            assertTrue(hold.start(side,m,10,1,side==0 ? 24:1890,337));
            hold.track(10,20,1,960,600,14,false);
            assertTrue(m.reserveCorner(side));
            assertEquals(side==0 ? Motion.Grip.LEFT:Motion.Grip.RIGHT,hold.resumeGrip(m,21));
        }
    }

    @Test public void staleAndRelocatedContactsNeverTakeOver() {
        for (int i=0;i<7;i++) {
            Motion m=opening();
            MiniTap.Arrival hold=new MiniTap.Arrival(a);
            assertTrue(hold.start(0,m,10,1,132,209));
            hold.track(10,50,1,160,222,14,false);
            if (i==0) hold.clear();
            if (i==1) hold.track(10,60,2,165,228,14,false);
            if (i==2) hold.track(10,49,1,165,228,14,false);
            if (i==3) hold.track(10,60,1,165,Float.NaN,14,false);
            assertTrue(m.reserveCorner(i==4 ? 1:0));
            assertNull(hold.resumeGrip(m,i==5 ? 411:i==6 ? 49:90));
        }
    }

    @Test public void returningBeforeFinishDoesNotTurnDragIntoClick() {
        MiniTap.Arrival hold=new MiniTap.Arrival(a);
        Motion m=opening();
        assertTrue(hold.start(0,m,10,0,132,209));
        hold.track(10,20,0,146,209,14,false);
        assertFalse(hold.dragging());
        hold.track(10,25,0,147,209,14,false);
        hold.track(10,30,0,132,209,14,false);
        assertTrue(hold.dragging());
        hold.track(10,35,0,132,209,14,true);
        assertFalse(hold.active());
        assertEquals(Result.NONE,hold.transfer(m,40));
    }

    @Test public void onlySwipeTicketCanAdvertiseAnEarlyCorner() {
        RecentLanding l=new RecentLanding();
        l.offer(0,1);
        assertEquals(-1,l.swipeSide());
        l.offer(1,2,true);
        assertEquals(1,l.swipeSide());
        l.cancel();
        assertEquals(-1,l.swipeSide());
    }

    @Test public void firstPressDurationCountsTowardTheDeadline() {
        for(int duration:new int[]{0,1,45,120,199,200,260,1200}) {
            a.clear();
            tap(a,1000,1000+duration);
            assertEquals(1200,a.deadline());
            assertEquals(Math.max(0,200-duration),Math.max(0,a.deadline()-(1000+duration)));
        }
    }
    @Test public void exactBoundaryIsNotDoubleEvenWithLateHandler() {
        tap(a,30,205);
        tap(a,230,245);
        assertEquals(430,a.deadline());
    }
    @Test public void secondPressCancelsPendingEvenIfItsUpIsLate() {
        tap(a,1,81);
        a.down(200,200,100,90);
        assertEquals(-1,a.deadline());
        assertTrue(a.up(320,100,90));
        assertFalse(a.pending());
    }
    @Test public void replayOfSamePhysicalGestureIsNotDouble() {
        tap(a,50,90);
        a.down(100,50,100,90);
        assertFalse(a.up(110,100,90));
    }
    @Test public void switchingTaskPreservesSinglesAndBreaksDouble() {
        tap(a,10,30);
        tap(b,45,65);
        assertEquals(210,a.deadline());
        assertTrue(b.pending());
        tap(a,100,130);
        assertEquals(245,b.deadline());
        assertEquals(300,a.deadline());
        b.clear();
        assertEquals(300,a.deadline());
    }
    @Test public void lostPointerCannotTakeOverANewerDown() {
        a.down(1,1,100,90);
        b.down(10,10,100,90);
        assertFalse(a.up(13,100,90));
        assertFalse(a.pending());
        assertFalse(b.up(22,100,90));
        assertTrue(b.pending());
        a.interrupt();
        assertTrue(b.pending());
        b.interrupt();
        assertFalse(b.pending());
    }
    @Test public void dragOrCancelDoesNotLeaveLateAction() {
        tap(a,20,45);
        a.down(80,80,100,90);
        a.clear();
        assertFalse(a.up(120,100,90));
        assertEquals(-1,a.deadline());
        tap(a,130,140);
    }
    @Test public void invalidTimeAndOrphanUpCannotSchedule() {
        assertFalse(a.up(900,100,90));
        a.down(1000,1000,100,90);
        assertFalse(a.up(901,100,90));
        assertFalse(a.pending());
    }
    private Motion docking(EdgeSlots slots) {
        Motion m=new Motion(1.75f,slots);
        m.sync(0,49,1920,1102,718,888,601,156,1920,1200);
        m.begin();
        m.end(Motion.Grip.MOVE,0,0,0,0,0,0,true,0);
        m.step(60_000_000L);
        assertEquals(Motion.Mode.MINI,m.mode);
        assertTrue(m.animating());
        return m;
    }
    @Test public void firstTapMidDockDoesNotTeleportToTheSlot() {
        Motion m=docking(new EdgeSlots());
        m.begin();
        float x=m.x,y=m.y,s=m.scale;
        m.resumeMini(100_000_000L);
        m.followSlot(); m.step(100_000_000L);
        assertTrue(m.animating());
        assertEquals(x,m.x,0); assertEquals(y,m.y,0); assertEquals(s,m.scale,0);
        m.step(141_000_000L);
        assertTrue(m.scale<s && m.scale>m.projectedScale);
        float pos=m.x;
        m.begin();
        m.drag(Motion.Grip.MOVE,-60,0);
        assertEquals(pos-60,m.x,.01f);
    }
    @Test public void resumedDockTracksKeyboardAndIdleTapNeedsNoAnimation() {
        EdgeSlots slots=new EdgeSlots();
        Motion m=docking(slots);
        m.begin(); m.resumeMini(90_000_000L);
        slots.keyboard(622); m.followSlot(); m.step(300_000_000L);
        assertEquals(m.projectedY,m.y,0);
        assertTrue(m.y+m.scale*m.h<=590);
        m.begin(); m.resumeMini(500_000_000L);
        assertFalse(m.animating());
    }
}
