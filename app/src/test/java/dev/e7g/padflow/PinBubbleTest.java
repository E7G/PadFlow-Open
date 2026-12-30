package dev.e7g.padflow;

import java.util.Random;
import org.junit.Test;
import static org.junit.Assert.*;
import static dev.e7g.padflow.Motion.Action.*;
import static dev.e7g.padflow.Motion.Grip.MOVE;
import static dev.e7g.padflow.Motion.Mode.*;
import static dev.e7g.padflow.MotionTest.*;

public class PinBubbleTest {
    private static Motion pin(boolean right) {
        Motion m=pad();
        m.end(MOVE,right?1190:10,800,0,0,0,0,false,0);
        settle(m);
        return m;
    }

    private static void checkBadge(Motion m,boolean right) {
        assertEquals(TAB,m.mode);
        assertEquals(right,m.dockedRight());
        assertEquals(m.h*m.scale,m.w*m.scaleX(),.002);
        float shown=right ? m.right-m.x : m.x+m.w*m.scaleX()-m.left;
        assertEquals(m.h*m.scale*m.bubble.shown/m.bubble.size,shown,.002);
        assertEquals(1,m.tabOpacity(),0);
        assertTrue(m.y>=m.top-.01f && m.y+m.h*m.scale<=m.bottom+.01f);
    }

    @Test public void fullSquareUsesPixelsFromResourcesAtEachDensity() {
        for (boolean right:new boolean[]{false,true}) for (float d:new float[]{1,1.25f,1.75f,2.625f}) {
            Motion m=new Motion(d);
            m.sync(0,0,1920,1200,1320,385,250,270);
            m.begin(); m.end(MOVE,right?1910:10,600,0,0,0,0,false,0);
            settle(m); checkBadge(m,right);
            assertEquals(Math.round(64*d),m.w*m.scaleX(),.002);
            assertEquals(Math.round(24*d),right ? 1920-m.x : m.x+m.w*m.scaleX(),.002);
        }
    }
    @Test public void statusAndNavigationInsetsAreNotSubtractedTwice() {
        Motion m=pin(true);
        m.sync(0,48,1200,1840,600,900,250,270,1200,1920);
        m.begin(); m.drag(MOVE,0,-1100);
        m.end(MOVE,1190,0,0,-1100,0,0,false,0); settle(m);
        assertEquals(61,m.y,.01);
        m.begin(); m.drag(MOVE,0,1880);
        m.end(MOVE,1190,1910,0,1880,0,0,false,0); settle(m);
        assertEquals(1840,m.y+m.h*m.scale,.01);
        m.sync(0,100,1200,1920,600,900,250,270,1200,1920);
        assertEquals(1920-61,m.y+m.h*m.scale,.01);
    }
    @Test public void tapRemovesGlyphBeforeMovingButKeepsAspectMaskAndRegrab() {
        for (boolean right:new boolean[]{false,true}) {
            Motion m=pin(right);
            assertFalse(m.bubble.retireGlyph());
            m.begin(); m.end(MOVE,right?1190:10,800,0,0,0,0,true,0);
            assertTrue(m.bubble.retireGlyph());
            m.step(13_000_000);
            assertTrue(m.bubble.retireGlyph());
            assertEquals(TAB,m.visualMode());
            assertEquals(1,m.tabOpacity(),0);
            m.begin();
            assertFalse(m.bubble.retireGlyph());
            m.cancel(); checkBadge(m,right);
            tap(m);
            assertFalse(m.bubble.retireGlyph());
        }
    }
    @Test public void dragPreviewDoesNotRetireBadgeLikeATap() {
        Motion m=pin(false);
        m.begin(); m.drag(MOVE,310,40);
        m.previewTab(310,840,false);
        m.end(MOVE,310,840,310,40,0,0,false,0);
        assertFalse(m.bubble.retireGlyph());
    }
    @Test public void clickHeadSurvivesStalePulsesWithoutStealingTheLandingClock() {
        for (boolean right:new boolean[]{false,true}) {
            Motion m=pin(right),control=pin(right);
            long up=1_000_000_000L;
            for (Motion v:new Motion[]{m,control}) {
                v.begin();
                v.end(MOVE,0,0,0,0,0,0,true,up);
            }
            float parked=m.x;
            assertTrue(m.primeTab(60));
            assertFalse(m.primeTab(60));
            assertTrue(m.bubble.retireGlyph());
            assertEquals(TAB,m.visualMode());
            assertEquals(1,m.tabOpacity(),0);
            float head=m.x,y=m.y,scale=m.scale,sx=m.scaleX();
            float lead=(right ? -1 : 1)*(head-parked);
            assertTrue(lead>1 && lead<20);
            for (long t:new long[]{-12_000_000L,0L,3_000_000L}) {
                m.stepFrame(up+t);
                at(m,head,y,scale);
                assertEquals(sx,m.scaleX(),0);
            }
            for (long t:new long[]{16_666_667L,50_000_000L,199_999_999L,200_000_000L}) {
                m.stepFrame(up+t); control.stepFrame(up+t);
                at(m,control.x,control.y,control.scale);
                assertEquals(control.scaleX(),m.scaleX(),0);
                assertEquals(t<200_000_000L,m.animating());
            }
            assertFalse(m.primeTab(60));
        }
    }

    @Test public void firstPoseRequiresSettledTapAndResetsOnInterrupt() {
        Motion m=pin(false);
        assertFalse(m.primeTab(60));
        m.begin(); m.end(MOVE,0,0,0,0,0,0,true,0);
        for (float hz:new float[]{0,Float.NaN,50,90,120}) assertFalse(m.primeTab(hz));
        assertTrue(m.primeTab(59.94f));
        m.begin();
        assertFalse(m.primeTab(60));
        m.cancel(); checkBadge(m,false);
        m.begin(); m.drag(MOVE,310,40); m.previewTab(310,840,false);
        m.end(MOVE,310,840,310,40,0,0,false,0);
        assertFalse(m.primeTab(60));
        m.step(Long.MAX_VALUE);
        assertFalse(m.animating());
        Motion mini=pad();
        tap(mini);
        mini.begin(); mini.end(MOVE,0,0,0,0,0,0,true,0);
        assertFalse(mini.primeTab(60));
    }

    @Test public void cloverDesktopHeightFitStillUsesTheSameTabRelease() {
        Motion m=new Motion(1.75f);
        m.sync(0,49,1920,1102,633,1057,644,96,1920,1200);
        assertTrue(m.fit.active());
        m.begin(); m.end(MOVE,1918,220,0,0,0,0,false,0); settle(m);
        checkBadge(m,true);
        assertEquals(1878,m.x,.01);
        m.begin(); assertEquals(NONE,m.end(MOVE,0,0,0,0,0,0,true,0));
        assertTrue(m.primeTab(60));
        assertTrue(m.x>=1850 && m.x<1878);
        m.stepFrame(200_000_000L);
        at(m,644,49,1053f/1057);
    }

    private static Motion parkedNormal(boolean right,int width) {
        Motion m=new Motion(1.75f);
        if (width==396) m.sync(0,49,1920,1102,396,1053,762,49,1920,1200);
        else m.sync(0,49,1920,1102,width,1057,644,96,1920,1200);
        m.begin(); m.end(MOVE,right?1918:2,220,0,0,0,0,false,0); settle(m);
        checkBadge(m,right);
        m.begin(); assertEquals(NONE,m.end(MOVE,0,0,0,0,0,0,true,0));
        assertEquals(NORMAL,m.mode);
        return m;
    }

    @Test public void threeNormalTabWritesSharingOneDisplayTakeASmallerStep() {
        // Fitted clover task: the last three of these four pulses were
        // grouped on one display. Model pending receipts, not display time.
        for (boolean right:new boolean[]{true,false}) {
            Motion m=parkedNormal(right,633),plain=parkedNormal(right,633);
            assertTrue(m.primeTab(60));
            assertTrue(plain.primeTab(60));
            m.trackNormalTab(true);
            assertFalse(m.watchTap());
            float first=0,previous=m.x;
            for (int i=0;i<12;i++) {
                long stamp=2_500_000L+i*16_666_667L,now=stamp+2_000_000L;
                m.stepTabFrame(stamp,now);
                plain.stepTabFrame(stamp,now);
                if (i==0) first=m.x;
                if (i<3) at(m,plain.x,plain.y,plain.scale);
                if (i==3) {
                    assertTrue(Math.abs(plain.x-first)>(right ? 630 : 360));
                    assertTrue(Math.abs(m.x-first)<(right ? 560 : 325));
                }
                assertTrue((right ? previous-m.x : m.x-previous)>0);
                assertTrue(Math.abs(m.x-previous)<(right ? 280 : 165));
                previous=m.x;
                if (m.watchTap()) {
                    MiniTap.Launch.Receipt r=m.tapLaunch.sent(now);
                    if (r==null) m.tapLaunch=null;
                    else if (i==0) r.commit();
                }
            }
            assertNull(m.tapLaunch);
            m.stepTabFrame(200_000_000L,201_000_000L);
            at(m,644,49,1053f/1057);
            assertFalse(m.restoringTab());
        }
    }

    @Test public void normalTabPromptReceiptsPreserveThePathAndRegrabDropsTheWatcher() {
        Motion m=portraitTap(false),plain=portraitTap(false);
        m.trackNormalTab(true);
        plain.trackNormalTab(false);
        MiniTap.Launch.Receipt last=null;
        for (long t=12_000_000L;t<50_000_000L;t+=16_666_667L) {
            m.stepTabFrame(t,t+1_000_000L);
            plain.stepTabFrame(t,t+1_000_000L);
            at(m,plain.x,plain.y,plain.scale);
            assertFalse(plain.watchTap());
            assertTrue(m.watchTap());
            last=m.tapLaunch.sent(t+1_000_000L);
            if (t<40_000_000L) last.commit();
        }
        m.begin();
        last.commit();
        assertNull(m.tapLaunch);
        assertFalse(m.watchTap());
        assertFalse(m.restoringTab());
    }

    @Test public void watcherCannotStartLateOrReplaceAMiniLaunch() {
        Motion m=portraitTap(true);
        m.stepTabFrame(11_000_000L,12_000_000L);
        m.trackNormalTab(true);
        assertNull(m.tapLaunch);
        Motion mini=restoringMini(true,633,1057);
        assertTrue(mini.primeTab(60));
        MiniTap.Launch original=mini.tapLaunch;
        mini.trackNormalTab(true);
        assertSame(original,mini.tapLaunch);
    }

    @Test public void tallNormalTabNeverPinchesWhileTheSquareMaskReleases() {
        for (int width:new int[]{396,633,446,320,718}) for (boolean right:new boolean[]{false,true}) {
            Motion m=parkedNormal(right,width);
            float lastWidth=112,lastHeight=112;
            for (int ms=0;ms<=200;ms++) {
                m.step(ms*1_000_000L);
                float w=m.scaleX()*m.w,h=m.scale*m.h;
                assertTrue(width+" at "+ms+"ms: "+lastWidth+" -> "+w,w>=lastWidth-.002f);
                assertTrue(h>=lastHeight-.002f);
                if (m.bubble.opacity()<1) assertEquals(m.scale,m.scaleX(),.00001);
                lastWidth=w; lastHeight=h;
            }
            assertFalse(m.animating());
            if (width==396) at(m,762,49,1);
            else at(m,644,49,1053f/1057);
        }
    }

    @Test public void aTallNormalRestoreKeepsItsFadeClockAndDoesNotBorrowMiniCropping() {
        for (boolean right:new boolean[]{false,true}) {
            Motion m=parkedNormal(right,446);
            float start=m.x;
            assertTrue(m.primeTab(60));
            PinBubble control=new PinBubble(1.75f);
            control.snap(true);
            control.begin(true);
            float prior=112;
            for (long t=9_000_000L;t<200_000_000L;t+=16_666_667L) {
                m.stepTabFrame(t,t+800_000L);
                float f=(m.x-start)/(644-start);
                control.step(false,f);
                assertEquals(control.opacity(),m.bubble.opacity(),.00001);
                assertEquals(control.showing() ? TAB : NORMAL,m.visualMode());
                assertFalse(m.revealTab(false));
                float width=m.w*m.scaleX();
                assertTrue(width>=prior-.002f);
                prior=width;
            }
            m.stepTabFrame(200_000_000L,201_000_000L);
            at(m,644,49,1053f/1057);
        }
    }

    @Test public void aSecondPressKeepsTheDisplayedTallPoseAndCanCancel() {
        for (boolean right:new boolean[]{false,true}) {
            Motion m=parkedNormal(right,633);
            assertTrue(m.primeTab(60));
            m.stepTabFrame(10_000_000L,11_000_000L);
            float x=m.x,y=m.y,sx=m.scaleX(),sy=m.scale;
            m.begin();
            assertFalse(m.restoringTab());
            at(m,x,y,sy);
            assertEquals(sx,m.scaleX(),.00001);
            m.cancel();
            checkBadge(m,right);
        }
    }

    private static Motion launchTab(boolean right) {
        Motion m=pin(right);
        m.begin();
        m.end(MOVE,0,0,0,0,0,0,true,0);
        assertTrue(m.primeTab(60));
        return m;
    }

    private static Motion portraitTap(boolean right) {
        Motion m=new Motion(1.75f);
        m.sync(0,49,1200,1822,633,1057,567,96,1200,1920);
        m.begin(); m.end(MOVE,right ? 1173 : 27,357,0,0,0,0,false,0);
        settle(m); checkBadge(m,right);
        m.begin(); m.end(MOVE,0,0,0,0,0,0,true,0);
        assertTrue(m.primeTab(60));
        return m;
    }

    @Test public void portraitTapDoesNotQueueAnotherPulseForOnePixel() {
        for (boolean right:new boolean[]{true,false}) {
            Motion m=portraitTap(right);
            for (long t=13_000_000L;t<190_000_000L;t+=16_666_667L) {
                m.stepTabFrame(t,t+2_000_000L);
                assertTrue(m.animating());
            }
            m.stepTabFrame(196_000_000L,198_000_000L);
            assertFalse(m.animating());
            at(m,567,96,1);
            assertEquals(1,m.scaleX(),0);
            assertEquals(NORMAL,m.visualMode());
        }
    }

    @Test public void onePixelOnTheLeadingEdgeIsNotEnoughToEndATabRestore() {
        Motion left=portraitTap(false);
        left.stepTabFrame(193_000_000L,201_000_000L);
        assertTrue(Math.abs(Math.round(left.x)-567)<=1);
        assertTrue(1200-Math.round(left.x+left.w*left.scaleX())>1);
        assertTrue(left.animating());
        left.stepTabFrame(200_000_000L,202_000_000L);
        at(left,567,96,1);
        Motion mini=restoringMini(true,633,1057);
        assertTrue(mini.primeTab(60));
        mini.stepTabFrame(264_000_000L,266_000_000L);
        assertTrue(mini.animating());
    }

    @Test public void earlyCommitSharesTheFirstBeatWithoutChangingAnyTimedPose() {
        for (boolean right:new boolean[]{false,true})
            for (long first:new long[]{-11_000_000L,1_000_000L,16_000_000L,31_000_000L}) {
                Motion m=launchTab(right),control=launchTab(right);
                float head=m.x,dir=right ? -1 : 1;
                assertTrue(m.bridgeTab(0,8_000_000L));
                float between=m.x;
                assertTrue((between-head)*dir>0);
                assertFalse(m.bridgeTab(0,9_000_000L));
                assertTrue(m.bubble.retireGlyph());
                assertEquals(1,m.tabOpacity(),0);
                m.stepFrame(9_000_000L);
                assertEquals(between,m.x,.001f);
                for (long t=first;t<200_000_000L;t+=16_666_667L) {
                    for (Motion a:new Motion[]{m,control})
                        a.stepTabFrame(t,Math.max(10_000_000L,t+1_000_000L));
                    assertTrue((m.x-between)*dir>0);
                    at(m,control.x,control.y,control.scale);
                    assertEquals(control.scaleX(),m.scaleX(),.001f);
                }
                m.stepTabFrame(200_000_000L,200_000_000L);
                assertFalse(m.restoringTab());
                at(m,250,270,1);
            }
    }

    @Test public void staleCommitNeverOwnsARegrabAnotherTapOrAMini() {
        Motion m=launchTab(false);
        assertFalse(m.bridgeTab(0,-1));
        assertFalse(m.bridgeTab(0,11_111_112L));
        m.begin();
        assertFalse(m.bridgeTab(0,4_000_000L));
        m.cancel();
        m.begin();
        m.end(MOVE,0,0,0,0,0,0,true,5_000_000L);
        assertTrue(m.primeTab(60));
        assertFalse(m.bridgeTab(0,7_000_000L));
        m.stepTabFrame(6_000_000L,8_000_000L);
        assertFalse(m.bridgeTab(5_000_000L,9_000_000L));
        Motion mini=restoringMini(true,633,1057);
        assertTrue(mini.primeTab(60));
        assertFalse(mini.bridgeTab(0,7_000_000L));
    }

    @Test public void queuedPulseThenRealBeatDoesNotHoldTheFirstPoseTwice() {
        for (boolean right:new boolean[]{false,true}) {
            Motion m=launchTab(right);
            float head=m.x;
            m.stepTabFrame(-11_000_000L,8_000_000L);
            Motion limit=launchTab(right);
            limit.stepFrame(16_666_667L);
            at(m,limit.x,limit.y,limit.scale);
            assertTrue((m.x-head)*(right ? -1 : 1)>20);
            m.stepTabFrame(5_666_667L,23_000_000L);
            float second=m.x;
            assertTrue((second-head)*(right ? -1 : 1)>20);
            m.stepTabFrame(5_666_667L,45_000_000L);
            m.stepTabFrame(4_000_000L,46_000_000L);
            assertEquals(second,m.x,0);
            m.stepTabFrame(200_000_000L,212_000_000L);
            assertFalse(m.restoringTab());
            at(m,250,270,1);
        }
    }

    @Test public void callbackStallDoesNotPullTheSpringOrChangeItsDeadline() {
        Motion m=launchTab(true),control=launchTab(true);
        float span=m.x-250;
        for (Motion w:new Motion[]{m,control}) w.stepTabFrame(4_000_000L,16_000_000L);
        m.stepTabFrame(20_666_667L,68_000_000L);
        control.stepTabFrame(20_666_667L,32_666_667L);
        at(m,control.x,control.y,control.scale);
        float before=m.x;
        m.stepTabFrame(70_666_668L,83_000_000L);
        assertTrue(before-m.x>0 && before-m.x<span*.225f);
        m.stepTabFrame(185_000_000L,206_000_000L);
        assertTrue(m.animating());
        m.stepTabFrame(200_000_000L,214_000_000L);
        at(m,250,270,1);
    }

    @Test public void tabPredictionIsBoundedToOneIntervalAndStopsOnRegrab() {
        Motion m=launchTab(true),reference=launchTab(true);
        m.stepTabFrame(-10_000_000L,10_000_000L);
        m.stepTabFrame(6_666_667L,10_500_000L);
        reference.stepFrame(27_166_667L);
        at(m,reference.x,reference.y,reference.scale);
        m.begin();
        assertFalse(m.restoringTab());
    }

    @Test public void separateDisplayAfterPrimeAndSameDisplayMergeShareOneFrameBudget() {
        for (long first:new long[]{-16_666_666L,-1,0,1_500_000L,2_500_000L,16_666_667L}) {
            Motion m=launchTab(true),reference=launchTab(true);
            float head=m.x;
            m.stepTabFrame(-20_000_000L,2_000_000L);
            assertEquals(head,m.x,0);
            m.stepTabFrame(first,Math.max(3_000_000L,first+1_000_000L));
            reference.stepFrame(16_666_667L);
            at(m,reference.x,reference.y,reference.scale);
            float prior=m.x;
            for (long t=first+16_666_667L;t<200_000_000L;t+=16_666_667L) {
                m.stepTabFrame(t,t+3_000_000L);
                assertTrue(m.x<=prior && m.x>=250);
                prior=m.x;
            }
            assertTrue(prior<255);
            m.stepTabFrame(200_000_000L,203_000_000L);
            at(m,250,270,1);
        }
    }

    @Test public void restoreTapReturnsToOriginalRectangle() {
        Motion m=pin(false); tap(m);
        assertEquals(NORMAL,m.mode); at(m,250,270,1);
        assertEquals(1,m.scaleX(),0);
    }
    @Test public void inwardDropUsesVelocityAndTaskSize() {
        Motion m=pin(false); m.begin(); m.drag(MOVE,450,100);
        assertTrue(m.previewTab(470,900,false));
        assertEquals(COMMIT,m.end(MOVE,470,900,450,100,1680,-840,false,0));
        settle(m); at(m,270,344,1);
        assertEquals(1,m.scaleX(),0);
    }
    @Test public void previewUsesBothEdgesAndReturnsToTheSameGrip() {
        Motion m=pin(false); m.begin();
        m.drag(MOVE,390,50);
        assertTrue(m.previewTab(410,850,false));
        at(m,110,344,1);
        assertEquals(0,m.tabOpacity(),0);
        assertEquals(TAB,m.mode);
        assertEquals(-70,m.slotLeft,.01);
        m.drag(MOVE,0,0);
        assertFalse(m.previewTab(20,800,false));
        checkBadge(m,false);
        assertEquals(744,m.y,.01);
        m.drag(MOVE,1160,0);
        assertFalse(m.previewTab(1180,800,false));
        m.end(MOVE,1180,800,1160,0,0,0,false,0);
        settle(m); checkBadge(m,true);
    }
    @Test public void slowVerticalMoveDoesNotRecenterToFinger() {
        Motion m=pin(true);
        float y=m.y;
        m.begin(); m.drag(MOVE,0,80);
        m.end(MOVE,1180,y+90,0,80,0,0,false,0);
        settle(m); checkBadge(m,true);
        assertEquals(y+80,m.y,.002);
    }
    @Test public void fastTossCarriesBubbleAcrossInsteadOfOpeningIt() {
        Motion m=pin(false); m.begin(); m.drag(MOVE,680,-100);
        assertFalse(m.previewTab(700,700,true));
        assertEquals(1,m.tabOpacity(),0);
        m.end(MOVE,700,700,680,-100,7560,840,false,0);
        settle(m); checkBadge(m,true);
        assertEquals(694,m.y,.01);
    }
    @Test public void fastAndSlowBandsAndBoundaryAreInPhysicalPixels() {
        PinBubble b=new PinBubble(1.75f);
        assertFalse(b.preview(255,1200,112));
        assertTrue(b.preview(256,1200,112));
        assertTrue(b.preview(944,1200,112));
        assertFalse(b.preview(945,1200,112));
        b.release(230,600,165,550,112,0,999,1200,1920);
        assertTrue(b.edge);
        b.release(230,600,165,550,112,0,1000,1200,1920);
        assertFalse(b.edge);
        b.release(156,600,90,550,112,0,-1000,1200,1920);
        assertFalse(b.edge);
        b.release(155,600,90,550,112,0,-1000,1200,1920);
        assertTrue(b.edge);
    }
    @Test public void outsideReleaseAndInvalidVelocity() {
        PinBubble b=new PinBubble(1.75f);
        b.release(450,0,410,-401,112,0,0,1200,1920);
        assertTrue(b.edge);
        b.release(450,0,410,-400,112,Float.NaN,Float.POSITIVE_INFINITY,1200,1920);
        assertFalse(b.edge);
        assertEquals(450,b.centerX,0); assertEquals(0,b.centerY,0);
        b.release(450,1920,410,1921,112,0,0,1200,1920);
        assertTrue(b.edge);
    }
    private static Motion restoringMini(boolean right,int w,int h) {
        Motion m=new Motion(1.75f);
        m.sync(0,49,1920,1102,w,h,644,96,1920,1200);
        tap(m);
        assertEquals(MINI,m.mode);
        m.begin();
        m.end(MOVE,right?1919:1,220,0,0,right?1400:-1400,0,false,0);
        settle(m);
        checkBadge(m,right);
        m.begin();
        assertEquals(NONE,m.end(MOVE,0,0,0,0,0,0,true,0));
        assertEquals(MINI,m.mode);
        return m;
    }

    @Test public void singleTallTabExposesContentWithoutChangingTheOuterSpring() {
        for (boolean right:new boolean[]{false,true}) for (int width:new int[]{396,633,718}) {
            Motion m=parkedNormal(right,width);
            assertFalse(m.revealTab(true));
            assertTrue(m.primeTab(60));
            float opacity=1,height=112;
            for (long t:new long[]{0,8,16,33,50,67}) {
                if (t==8) assertTrue(m.bridgeTab(0,8_000_000L));
                if (t>=16) m.stepTabFrame(t*1_000_000L,(t+2)*1_000_000L);
                assertFalse(m.revealTab(false));
                if (m.visualMode()!=TAB) break;
                assertTrue(m.revealTab(true));
                float sx=m.scaleX(),drawn=m.revealHeight(sx)*sx;
                assertEquals(m.h*m.scale,drawn,.501f*sx);
                assertTrue(drawn>=height && m.bubble.revealOpacity()<opacity);
                assertTrue(m.bufferRadius(false,sx)*sx<=32.01f);
                height=drawn;
                opacity=m.bubble.revealOpacity();
                if (t==0) assertTrue(opacity>0 && opacity<.85f && m.tabOpacity()==1);
            }
            assertEquals(NORMAL,m.visualMode());
            assertFalse(m.revealTab(true));
            assertEquals(m.h,m.revealHeight(m.scaleX()),0);
        }
    }

    @Test public void normalRevealStopsOnRegrabAndNeverCropsLandscapeContent() {
        for (boolean right:new boolean[]{false,true}) {
            Motion m=portraitTap(right);
            assertTrue(m.revealTab(true));
            assertTrue(m.revealHeight(m.scaleX())<m.h);
            m.begin();
            assertFalse(m.revealTab(true));
            m.cancel();
            checkBadge(m,right);
            Motion wide=new Motion(1.75f);
            wide.sync(0,0,1920,1200,1320,385,250,270);
            wide.begin(); wide.end(MOVE,right?1910:10,600,0,0,0,0,false,0);
            settle(wide); checkBadge(wide,right);
            wide.begin(); wide.end(MOVE,0,0,0,0,0,0,true,0);
            assertTrue(wide.primeTab(60));
            assertFalse(wide.revealTab(true));
        }
    }

    @Test public void clippedRevealRetiresTheBlankPlateFromTheFirstMovingFrame() {
        for (boolean right:new boolean[]{false,true}) for (int[] task:new int[][]{
                {718,888},{633,1057},{600,900}}) {
            Motion m=restoringMini(right,task[0],task[1]);
            assertFalse(m.revealTab(false));
            assertTrue(m.primeTab(60));
            float opacity=1,bottom=112;
            int frames=0;
            for (long t=16_666_667L;m.visualMode()==TAB;t+=16_666_667L) {
                assertTrue(t<265_000_000L && m.revealTab(false));
                float sx=m.scaleX();
                int clip=m.revealHeight(sx);
                assertTrue(clip>0 && clip<=m.h);
                assertEquals(m.h*m.scale,clip*sx,.501f*sx);
                assertTrue(clip*sx>=bottom);
                assertTrue(m.bubble.revealOpacity()<opacity);
                assertTrue(m.bubble.revealOpacity()<=m.tabOpacity());
                assertTrue(m.bufferRadius(false,sx)*sx<=31.501f);
                opacity=m.bubble.revealOpacity();
                bottom=clip*sx;
                frames++;
                m.stepTabFrame(t,t+2_000_000L);
            }
            assertTrue(frames>=3);
            assertFalse(m.revealTab(false));
            assertEquals(m.scale,m.scaleX(),0);
            assertEquals(m.h,m.revealHeight(m.scaleX()),0);
        }
    }

    @Test public void revealIsNotUsedForOtherTapsOrRegrabs() {
        for (boolean right:new boolean[]{false,true}) {
            assertFalse(launchTab(right).revealTab(false));
            Motion m=restoringMini(right,718,888);
            assertFalse(m.primeTab(90));
            assertFalse(m.revealTab(false));
            assertTrue(m.primeTab(60));
            assertTrue(m.revealTab(false));
            assertTrue(m.revealHeight(m.scaleX())<m.h);
            m.begin();
            assertFalse(m.revealTab(false));
            m.cancel();
            checkBadge(m,right);
            assertFalse(m.revealTab(false));
        }
    }

    @Test public void pinToMiniGrowsOnBothAxesWithoutAnIntermediateSqueeze() {
        for (boolean right:new boolean[]{false,true}) for (int[] task:new int[][]{
                {633,1057},{718,888},{600,900},{510,1200},{900,900}}) {
            Motion m=restoringMini(right,task[0],task[1]);
            float w=112,h=112,x=m.x,y=m.y;
            float endX=m.projectedX,endY=m.projectedY;
            for (int i=0;i<=265;i++) {
                m.stepFrame(i*1_000_000L);
                float width=m.scaleX()*m.w,height=m.scale*m.h;
                assertTrue(i+" ms: "+w+" -> "+width,width+.001f>=w);
                assertTrue(height+.001f>=h);
                assertTrue((endX-x)*(m.x-x)>=-.001f);
                assertTrue((endY-y)*(m.y-y)>=-.001f);
                if (m.tabOpacity()<1 || m.visualMode()!=TAB)
                    assertEquals(m.scale,m.scaleX(),.00001);
                assertEquals(i<265,m.animating());
                w=width; h=height; x=m.x; y=m.y;
            }
            at(m,endX,endY,m.projectedScale);
            assertEquals(MINI,m.visualMode());
        }
    }

    @Test public void regrabWhileReleasingSquareKeepsExactGeometry() {
        for (int t:new int[]{4,12,22,30}) {
            Motion m=restoringMini(true,633,1057);
            m.stepFrame(t*1_000_000L);
            assertEquals(TAB,m.visualMode());
            float x=m.x,y=m.y,sx=m.scaleX(),sy=m.scale;
            m.begin();
            at(m,x,y,sy);
            assertEquals(sx,m.scaleX(),.00001);
            assertFalse(m.bubble.retireGlyph());
            m.cancel();
            checkBadge(m,true);
        }
    }

    @Test public void miniTapRetiresTheIconOnAMovingFrameAndKeepsItsOwnSlot() {
        for (boolean right:new boolean[]{true,false}) {
            Motion m=restoringMini(right,633,1057);
            float x=m.x,dir=right ? -1 : 1;
            assertFalse(m.primeTab(90));
            assertTrue(m.primeTab(60));
            assertTrue(m.bubble.retireGlyph());
            assertTrue(dir*(m.x-x)>1 && dir*(m.x-x)<5);
            assertTrue(m.scaleX()*m.w>=112-.001f);
            float head=m.x;
            m.stepTabFrame(-19_000_000L,1);
            assertEquals(head,m.x,0);
            m.stepTabFrame(-8_000_000L,4_000_000L);
            assertTrue(dir*(m.x-head)>0);
            assertTrue(m.scale*m.h<150);
            float prev=m.x;
            for (long t=8_666_667L;t<265_000_000L;t+=16_666_667L) {
                m.stepTabFrame(t,t+3_000_000L);
                assertTrue(dir*(m.x-prev)>=0);
                assertTrue(m.scaleX()*m.w>=112-.001f);
                prev=m.x;
            }
            assertTrue(m.restoringTab());
            m.stepTabFrame(265_000_000L,270_000_000L);
            assertFalse(m.animating());
            at(m,m.projectedX,m.projectedY,m.projectedScale);
        }
    }

    @Test public void staleMiniSlotsAndATakenOverTapCannotPrime() {
        Motion m=restoringMini(true,633,1057);
        m.projectionPending=true;
        assertFalse(m.primeTab(60));
        m.projectionPending=false;
        float y=m.projectedY;
        m.projectedY+=20;
        assertFalse(m.primeTab(60));
        m.projectedY=y;
        assertTrue(m.primeTab(60));
        m.begin();
        assertFalse(m.restoringTab());
        m.cancel();
        checkBadge(m,true);
        assertFalse(restoringMini(true,320,1200).primeTab(60));
    }

    @Test public void delayedMiniCommitsLimitMergedStepWithoutAOneFrameCatchUp() {
        // Two adjacent unacknowledged transactions, then the fourth
        // pulse. A delayed commit is not a display acknowledgement.
        for (boolean right:new boolean[]{true,false}) {
            Motion m=restoringMini(right,633,1057);
            assertTrue(m.primeTab(60));
            assertFalse(m.watchTap());
            MiniTap.Launch pending=m.tapLaunch;
            assertNotNull(pending);
            float prev=m.x,dir=right ? -1 : 1,first=0;
            long[] stamps={10_500_000L,27_100_000L,43_800_000L,60_800_000L,
                    77_400_000L,94_000_000L,110_700_000L,127_400_000L};
            for (int i=0;i<stamps.length;i++) {
                long time=stamps[i],now=time+1_000_000L;
                m.stepTabFrame(time,now);
                float dx=(m.x-prev)*dir;
                assertTrue(dx>0);
                if (i==0) first=m.x;
                if (i==2 || i==3) assertTrue(dx<10);
                if (i==3) assertTrue((m.x-first)*dir<41);
                if (i>=4) assertTrue(dx<29);
                if (m.watchTap() && pending.sent(now)==null) m.tapLaunch=null;
                prev=m.x;
            }
            assertNull(m.tapLaunch);
            m.stepTabFrame(264_000_000L,265_000_000L);
            assertTrue(m.restoringTab());
            m.stepTabFrame(265_000_000L,266_000_000L);
            at(m,m.projectedX,m.projectedY,m.projectedScale);
            assertFalse(m.restoringTab());
        }
    }

    @Test public void promptMiniReceiptsKeepTheSpringAndNeverOwnANewGesture() {
        Motion m=restoringMini(true,633,1057),control=restoringMini(true,633,1057);
        assertTrue(m.primeTab(60));
        assertTrue(control.primeTab(60));
        assertNotNull(m.tapLaunch);
        MiniTap.Launch.Receipt late=null;
        for (long t=11_000_000L;t<55_000_000L;t+=16_666_667L) {
            m.stepTabFrame(t,t+1_000_000L);
            control.stepTabFrame(t,t+1_000_000L);
            at(m,control.x,control.y,control.scale);
            assertTrue(m.watchTap());
            late=m.tapLaunch.sent(t+1_000_000L);
            if (t<40_000_000L) late.commit();
        }
        m.begin();
        late.commit();
        assertNull(m.tapLaunch);
        assertFalse(m.watchTap());
        assertFalse(launchTab(true).watchTap());
    }

    @Test public void miniAspectDoesNotReleaseItsHeightInOnePulse() {
        Motion m=restoringMini(false,633,1057);
        for (int i=0;i<=80;i++) {
            long t=i*1_000_000L;
            m.step(t);
            float height=m.h*m.scale;
            m.step(t+16_666_667L);
            assertTrue(m.h*m.scale-height<56);
        }
    }

    @Test public void miniPullStaysMiniAndCanLandOnOtherSide() {
        Motion m=pad(); tap(m);
        m.begin(); m.end(MOVE,0,800,0,0,0,0,false,0);
        settle(m); checkBadge(m,false);
        m.begin(); m.drag(MOVE,750,70);
        assertTrue(m.previewTab(770,870,false));
        assertEquals(NONE,m.end(MOVE,770,870,750,70,0,0,false,0));
        settle(m); assertEquals(MINI,m.mode); assertTrue(m.dockedRight());
        assertEquals(870,m.y+m.h*m.scale*.5f,.002);
        assertEquals(m.scale,m.scaleX(),0);
    }
    @Test public void interruptRestoreBeforeBadgeIsGone() {
        Motion m=pin(false);
        m.begin(); m.end(MOVE,0,0,0,0,0,0,true,0);
        m.step(13_000_000);
        assertEquals(TAB,m.visualMode());
        float sx=m.scaleX(),alpha=m.tabOpacity();
        m.begin(); m.drag(MOVE,0,40);
        assertEquals(sx,m.scaleX(),.001);
        assertEquals(alpha,m.tabOpacity(),0);
        m.cancel(); checkBadge(m,false);
    }
    @Test public void rotationDuringPreviewRebindsAndCancelsIt() {
        Motion m=pin(true); m.begin(); m.drag(MOVE,-640,80);
        assertTrue(m.previewTab(540,880,false));
        m.suspend();
        m.sync(0,48,1920,1130,1100,480,280,120,1920,1200);
        checkBadge(m,true); assertFalse(m.animating());
        tap(m); at(m,280,120,1);
    }
    @Test public void visibleApplicationIsNeverStretchedDuringEitherTransition() {
        for (int width:new int[]{320,600,1110}) for (boolean right:new boolean[]{false,true}) {
            Motion m=pad();
            m.sync(0,48,1200,1840,width,1400,40,150);
            for (int k=0;k<2;k++) {
                m.begin(); m.end(MOVE,right?1190:10,800,0,0,0,0,k==1,0);
                for (int i=0;i<270;i++) {
                    m.step(i*1_000_000L);
                    if (m.scaleX()!=m.scale) {
                        assertEquals(TAB,m.visualMode());
                        assertEquals(1,m.tabOpacity(),0);
                    }
                    assertTrue(m.x<1200 && m.x+m.scaleX()*width>0);
                }
            }
            at(m,40,150,1);
        }
    }
    @Test public void bubbleSpacingAndReleasingNeighborWithKeyboard() {
        EdgeSlots slots=new EdgeSlots();
        Motion[] group=new Motion[7];
        for(int i=0;i<group.length;i++) {
            Motion m=group[i]=new Motion(1.75f,slots);
            m.sync(0,48,1200,1840,400+i*100,1100-i*100,40,80);
            m.begin(); m.end(MOVE,1190,800,0,0,0,0,false,0);
            settle(m); checkBadge(m,true);
            for(int k=0;k<i;k++) assertTrue(Math.abs(m.y-group[k].y)>=122.99);
        }
        slots.keyboard(430);
        float before=group[2].projectedScale;
        tap(group[1]);
        for(Motion m:group) if (m.mode==TAB) {
            m.followSlot(); checkBadge(m,true);
            assertTrue(m.y+m.h*m.scale<=397.01);
        }
        assertTrue(group[2].scale>before);
        slots.keyboard(Integer.MAX_VALUE);
        group[2].followSlot(); checkBadge(group[2],true);
        assertEquals(112,group[2].h*group[2].scale,.002);
    }
    @Test public void previewSpeedOnlyUsesFreshSamples() {
        ReleaseVelocity v=new ReleaseVelocity();
        v.sample(101,5,10);
        assertFalse(v.fastBubble(109,5,22));
        assertTrue(v.fastBubble(109,5,23));
        assertTrue(v.fastBubble(109,14,19));
        assertFalse(v.fastBubble(200,500,800));
        v.clear(); assertFalse(v.fastBubble(102,80,90));
    }
    @Test public void randomizedPinPullAndCancelAcrossAspects() {
        Random random=new Random(450);
        Motion m=pad();
        for(int i=0;i<20000;i++) {
            m.hide();
            m.sync(0,48,1200,1840,320+random.nextInt(810),260+random.nextInt(1360),40,70);
            boolean right=random.nextBoolean();
            m.begin(); m.end(MOVE,right?1190:10,840,0,0,0,0,false,0);
            settle(m); checkBadge(m,right);
            m.begin();
            int x=random.nextInt(1201),y=random.nextInt(1921);
            m.drag(MOVE,x-(right?1180:20),y-840);
            m.previewTab(x,y,random.nextBoolean());
            assertTrue(m.scale>0 && m.scaleX()>0 && Float.isFinite(m.x+m.y));
            if(m.tabOpacity()<1) assertEquals(m.scale,m.scaleX(),.00001);
            m.cancel(); checkBadge(m,right);
        }
    }
}
