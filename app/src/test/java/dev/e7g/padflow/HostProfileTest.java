package dev.e7g.padflow;

import org.junit.Test;
import static org.junit.Assert.*;

public class HostProfileTest {
    @Test public void growthSurvivesTheLayoutTimerOnlyWhileShellOwnsTheSameRequest() {
        Object request=new Object(),flight=new Object(),callback=new Object();
        var callbacks=java.util.Arrays.asList(new Object(),callback);
        var wait=new HostProfile.GrowthWait(request,callback,12000);
        assertEquals(17300,wait.deadline(12750,flight,flight,request,callbacks,true));
        // An early reply without configuration gets just the normal layout
        // allowance, never another full Shell deadline.
        assertEquals(13855,wait.layoutDeadline(13105));
        assertEquals(17300,wait.layoutDeadline(17200));
        assertEquals(0,wait.deadline(14000,flight,flight,request,callbacks,true));
    }

    @Test public void growthNeverBorrowsAnotherSyncOrExtendsADeadQueue() {
        // Structural equality is insufficient; the proxy must not be
        // queried via equals() while the queue lock is held.
        Object flight=new String("flight"),request=new String("request");
        Object callback=new Object(){
            @Override public boolean equals(Object other) { throw new AssertionError(); }
            @Override public int hashCode() { return 1; }
        };
        var callbacks=java.util.Collections.singletonList(callback);
        java.util.function.Supplier<HostProfile.GrowthWait> fresh=
                ()->new HostProfile.GrowthWait(request,callback,1000);
        assertEquals(0,fresh.get().deadline(6300,flight,flight,request,callbacks,true));
        assertEquals(0,fresh.get().deadline(1750,null,flight,request,callbacks,true));
        assertEquals(0,fresh.get().deadline(1750,flight,new String("flight"),request,callbacks,true));
        assertEquals(0,fresh.get().deadline(1750,flight,flight,new String("request"),callbacks,true));
        assertEquals(0,fresh.get().deadline(1750,flight,flight,request,null,true));
        assertEquals(0,fresh.get().deadline(1750,flight,flight,request,
                java.util.Collections.singletonList(new Object()),true));
        var disarmed=fresh.get();
        assertEquals(0,disarmed.deadline(1750,flight,flight,request,callbacks,false));
        assertEquals(0,disarmed.deadline(2200,flight,flight,request,callbacks,true));
    }

    @Test public void growingCornersMatchTheSubmittedScaleAndStayAnchored() {
        assertTrue(HostProfile.cornerGrowth(261,575,558,1080,261,575,650,1250,650f/558,1250f/1080));
        assertTrue(HostProfile.cornerGrowth(361,575,550,1100,261,575,650,1300,650f/550,1300f/1100));
        assertTrue(HostProfile.cornerGrowth(261,575,550,1100,261,575,550,1250,1,1250.4f/1100));
        assertTrue(HostProfile.cornerGrowth(261,575,550,1100,161,575,650,1100,649.6f/550,1));
    }

    @Test public void noProjectionForMixedShrinkOrUnrelatedBounds() {
        assertFalse(HostProfile.cornerGrowth(261,575,650,1300,261,575,550,1100,550f/650,1100f/1300));
        assertFalse(HostProfile.cornerGrowth(261,575,650,1300,261,575,700,1100,700f/650,1100f/1300));
        assertFalse(HostProfile.cornerGrowth(261,575,550,1100,261,575,550,1100,1,1));
        assertFalse(HostProfile.cornerGrowth(261,575,550,1100,211,575,650,1300,650f/550,1300f/1100));
        assertFalse(HostProfile.cornerGrowth(261,575,550,1100,261,576,650,1300,650f/550,1300f/1100));
        assertFalse(HostProfile.cornerGrowth(261,575,550,1100,261,575,650,1300,1,1));
        assertFalse(HostProfile.cornerGrowth(261,575,550,1100,261,575,650,1300,Float.NaN,1300f/1100));
    }

    @Test public void onlyAndroid17ResizesMayAttachTheCoverReceipt() {
        for (int sdk:new int[]{34,35,36,37,38}) {
            assertFalse(HostProfile.watchResizeDraw(sdk,false));
            assertEquals(sdk==37,HostProfile.watchResizeDraw(sdk,true));
        }
    }

    @Test public void pairedLandingUsesTheOriginalCenteredPreviewBeforeAvoidance() {
        var src=HostProfile.PhoneLanding.centered(1080,2160,2.5f);
        for (int[] bounds:new int[][]{{925,2005},{575,1655},{343,1818}}) {
            var goal=src.beside(2160,41,bounds[0],bounds[1],625);
            assertTrue(goal.peerPreview(src,1080,2160,42));
            assertFalse(goal.peerPreview(null,1080,2160,42));
            assertFalse(goal.peerPreview(goal,1080,2160,42));
            assertFalse(goal.peerPreview(src,1080,2160,41));
            assertFalse(goal.peerPreview(src,2160,1080,42));
            assertFalse(goal.peerPreview(src,1080,2200,42));
            assertFalse(goal.preview(1080,2160,0,243,778,1799));
        }
    }

    @Test public void unrelatedLayoutsCannotBorrowAPairedStart() {
        var src=HostProfile.PhoneLanding.centered(1080,2160,2.5f);
        assertFalse(src.peerPreview(src,1080,2160,42));
        for (var goal:new HostProfile.PhoneLanding[]{
                new HostProfile.PhoneLanding(151,725,929,2080,2.5f,43,41),
                new HostProfile.PhoneLanding(151,725,929,2080,2f,41),
                new HostProfile.PhoneLanding(152,725,930,2080,2.5f,41),
                new HostProfile.PhoneLanding(151,725,929,1500,2.5f,41),
                new HostProfile.PhoneLanding(151,343,929,1820,2.5f,41),
                new HostProfile.PhoneLanding(151,800,929,2275,2.5f,41)})
            assertFalse(goal.peerPreview(src,1080,2160,42));
    }

    @Test public void thirdWindowTakesItsOwnPreviewEvenWithASideOffset() {
        var src=HostProfile.PhoneLanding.centered(1080,2160,2.5f);
        var a=new HostProfile.Footprint(41,261,575,819,1655);
        var b=new HostProfile.Footprint(43,151,725,929,2080);
        var goal=src.third(1080,2160,a,b,625);
        assertTrue(goal.peerPreview(src,1080,2160,42));
        assertFalse(goal.peerPreview(src,1080,2160,41));
        assertFalse(goal.peerPreview(src,1080,2160,43));
        assertFalse(goal.peerPreview(goal,1080,2160,42));
        assertFalse(goal.peerPreview(null,1080,2160,42));
        assertFalse(goal.peerPreview(src,2160,1080,42));
        for (int x:new int[]{15,151,287})
            assertTrue(new HostProfile.PhoneLanding(x,875,x+778,2080,2.5f,41,43)
                    .peerPreview(src,1080,2160,42));
    }

    @Test public void thirdPreviewRejectsInvalidPeersAndNonCascadeBounds() {
        var src=HostProfile.PhoneLanding.centered(1080,2160,2.5f);
        for (var goal:new HostProfile.PhoneLanding[]{
                new HostProfile.PhoneLanding(287,875,1065,2080,2.5f,41,41),
                new HostProfile.PhoneLanding(287,875,1065,2080,2.5f,-1,43),
                new HostProfile.PhoneLanding(287,875,1065,2080,2.5f,41),
                new HostProfile.PhoneLanding(287,875,1065,2081,2.5f,41,43),
                new HostProfile.PhoneLanding(287,79,1065,1500,2.5f,41,43),
                new HostProfile.PhoneLanding(286,875,1064,2080,2.5f,41,43),
                new HostProfile.PhoneLanding(287,875,1064,2080,2.5f,41,43)})
            assertFalse(goal.peerPreview(src,1080,2160,42));
    }

    @Test public void onlyARecentPreviewFromAnEarlierFrameCanAdvanceTheSpring() {
        assertEquals(0,HostProfile.PhoneLanding.previewAge(16,0));
        assertEquals(0,HostProfile.PhoneLanding.previewAge(100,101));
        assertEquals(0,HostProfile.PhoneLanding.previewAge(100,100));
        assertEquals(9,HostProfile.PhoneLanding.previewAge(109,100));
        assertEquals(16,HostProfile.PhoneLanding.previewAge(117,100));
        assertEquals(16,HostProfile.PhoneLanding.previewAge(148,100));
        assertEquals(0,HostProfile.PhoneLanding.previewAge(149,100));
    }

    @Test public void previewCarryAdvancesTheRepeatedPoseWithoutMovingTheFinish() {
        for (int duration:new int[]{120,130,150,230}) {
            for (int age:new int[]{0,4,9,16}) {
                float prev=0;
                for (int ms=0;ms<=duration;ms++) {
                    float f=HostProfile.PhoneLanding.shrink(ms+age,duration+age);
                    assertTrue(f>=prev && f<=1);
                    if (age==0) assertEquals(HostProfile.PhoneLanding.shrink(ms,duration),f,0);
                    if (ms==0 && age==16) {
                        // The left edge used to be 0 on both adjacent frames.
                        int x=Math.round(151*f);
                        assertTrue(x>0 && x<=8);
                    }
                    if (ms<duration-20) assertTrue(f<1);
                    else assertEquals(1,f,0);
                    prev=f;
                }
            }
        }
    }

    @Test public void fastDiagonalCanPrepareTheFirstPoseButCannotReleaseEarly() {
        for (int side:new int[]{-1,1}) {
            assertTrue(HostProfile.approachingDiagonal(side*214,256,2.5f,74));
            assertFalse(HostProfile.diagonal(540,7,side*214,256,1080,2.5f,74));
            assertTrue(HostProfile.approachingDiagonal(side*165,198,2.5f,57));
            assertFalse(HostProfile.approachingDiagonal(side*165,198,2.5f,170));
            assertFalse(HostProfile.approachingDiagonal(side*165,198,2.5f,0));
            assertFalse(HostProfile.approachingDiagonal(side*165,198,2.5f,181));
            assertFalse(HostProfile.approachingDiagonal(side*90,120,2.5f,10));
            assertFalse(HostProfile.approachingDiagonal(side*260,198,2.5f,57));
        }
    }

    @Test public void mediumDiagonalLimitsTheFirstPoseWithoutSelecting() {
        for (int side:new int[]{-1,1}) {
            // 410 x 491 over 240 ms: real displacement after eight MOVE steps.
            float dx=side*410f/3,up=491f/3;
            assertTrue(HostProfile.approachingDiagonal(dx,up,2.5f,80));
            assertFalse(HostProfile.diagonal(540,7,dx,up,1080,2.5f,80));
            assertFalse(HostProfile.approachingDiagonal(dx,up,2.5f,130));
            assertFalse(HostProfile.approachingDiagonal(side*77,145,2.5f,80));
            assertFalse(HostProfile.approachingDiagonal(side*109,129,2.5f,80));
            var lead=new HostProfile.PreviewLead();
            float f=lead.fraction(100,1080,2160,side<0?0:122,109,958/1080f,true);
            assertEquals(91.8f,135*f,.01f);
            assertEquals(1,lead.fraction(117,1080,2160,side<0?0:153,137,927/1080f,true),0);
        }
    }

    @Test public void latePreviewSharesOneInsetBudgetAcrossAxesAndCallbacks() {
        var lead=new HostProfile.PreviewLead();
        float scale=798/1080f;
        float first=lead.fraction(100,1080,2160,268,254,scale,true);
        assertEquals(91.8f,first*310,.01f);
        assertEquals(first,lead.fraction(100,1080,2160,268,254,scale,true),0);
        float second=lead.fraction(117,1080,2160,302,267,778/1080f,true);
        assertEquals(183.6f,second*337,.01f);
        assertEquals(1,lead.fraction(164,1080,2160,302,223,778/1080f,true),0);
        lead.reset();
        assertEquals(first,lead.fraction(200,1080,2160,14,254,scale,true),.001f);
    }

    private static float previewInset(HostProfile.PreviewLead lead,long now,long drawn) {
        return 337*lead.fraction(now,1080,2160,302,267,778/1080f,true,drawn);
    }

    @Test public void queuedTransformsBeforeTheFirstTraversalShareOneBudget() {
        var lead=new HostProfile.PreviewLead();
        assertEquals(91.8f,previewInset(lead,100,81),.01f);
        assertEquals(91.8f,previewInset(lead,117,81),.01f);
        assertTrue(lead.limited(117));
        assertEquals(183.6f,previewInset(lead,134,117),.01f);
        assertEquals(183.6f,previewInset(lead,139,117),.01f);
        assertEquals(275.4f,previewInset(lead,151,134),.01f);
        assertEquals(337,previewInset(lead,164,134),0);
        assertFalse(lead.active());
    }

    @Test public void newTraversalDoesNotAdvanceBeyondElapsedTimeOrDelayNormalFrames() {
        var a=new HostProfile.PreviewLead();
        var b=new HostProfile.PreviewLead();
        for (long t:new long[]{100,109,117,134,150,164})
            assertEquals(previewInset(a,t,0),previewInset(b,t,t-9),.001f);
    }

    @Test public void missingOrReplacedRootClockFallsBackUntilNextGesture() {
        for (long bad:new long[]{0,85,129}) {
            var lead=new HostProfile.PreviewLead();
            previewInset(lead,100,90);
            assertEquals(183.6f,previewInset(lead,117,bad),.01f);
            assertEquals(275.4f,previewInset(lead,134,130),.01f);
            lead.reset();
            assertEquals(91.8f,previewInset(lead,200,170),.01f);
            assertEquals(91.8f,previewInset(lead,217,170),.01f);
        }
    }

    @Test public void drawBudgetCannotRewindAnEarlierNativeFrameOrRestartAfterSkip() {
        var lead=new HostProfile.PreviewLead();
        assertEquals(1,lead.fraction(100,1080,2160,27,179,880/1080f,false,85),0);
        assertEquals(221,previewInset(lead,117,85),.01f);
        lead.skip();
        assertEquals(337,previewInset(lead,118,85),0);
    }

    @Test public void onsetCannotRewindAnObservedGestureOrTakeOverBeforeSelection() {
        var lead=new HostProfile.PreviewLead();
        assertEquals(1,lead.fraction(20,1080,2160,0,0,1,true),0);
        assertEquals(1,lead.fraction(120,1080,2160,27,179,880/1080f,false),0);
        assertEquals(221,lead.fraction(121,1080,2160,25,231,822/1080f,true)*285,.01f);
        lead.skip();
        assertEquals(1,lead.fraction(122,1080,2160,25,231,822/1080f,true),0);
        lead.reset();
        assertEquals(1,lead.fraction(200,1080,2160,11,42,.96f,true),0);
        assertEquals(1,lead.fraction(217,1080,2160,10,50,.95f,true),0);
    }

    @Test public void returningGuardRequiresTheOriginalBottomArea() {
        assertTrue(HostProfile.retracted(0,0,0,2.5f));
        assertTrue(HostProfile.retracted(0,-80,80,2.5f));
        assertFalse(HostProfile.retracted(0,81,0,2.5f));
        assertFalse(HostProfile.retracted(0,0,81,2.5f));
        assertFalse(HostProfile.retracted(0,294,491,2.5f));
        assertFalse(HostProfile.retracted(2,0,0,2.5f));
        assertFalse(HostProfile.retracted(0,Float.NaN,0,2.5f));
    }

    @Test public void lateScrollCannotDisplaceAFullSizeReturningTask() {
        var a=HostProfile.PhoneLanding.centered(1080,2160,2.5f);
        for (float x:new float[]{56,-58,-32,-20,-12,-7,-3,-1,0})
            assertEquals(0,x+a.edgeShift(1080,2160,1,1,x,0),.001f);
        assertEquals(0,a.edgeShift(1080,2160,1,1,-540,0),0);
    }

    @Test public void unselectedDiagonalOnlyCorrectsHorizontalOverflow() {
        var a=HostProfile.PhoneLanding.centered(1080,2160,2.5f);
        float left=877/1080f,right=872/1080f;
        assertEquals(28,a.edgeShift(1080,2160,left,left,-28,182),.001f);
        assertEquals(-45,a.edgeShift(1080,2160,right,right,253,186),.001f);
        assertEquals(0,a.edgeShift(1080,2160,.6f,.6f,11,230),0);
        assertEquals(0,a.edgeShift(1080,2160,.6f,.7f,-20,230),0);
        assertEquals(0,a.edgeShift(1080,2160,.9f,.9f,-180,14),0);
        assertEquals(0,a.edgeShift(1080,2160,.9f,.9f,-20,-35),0);
        assertEquals(0,a.edgeShift(1080,2160,Float.NaN,.9f,-8,30),0);
        assertEquals(0,new HostProfile.PhoneLanding(151,343,929,1818,2.5f,7)
                .edgeShift(1080,2160,left,left,-28,182),0);
    }

    @Test public void earlyPathCannotSelectAWindowOrClaimQuickSwitch() {
        for (int sign:new int[]{-1,1}) {
            assertTrue(HostProfile.diagonalPath(540,7,sign*60,72,1080,2.5f,80));
            assertFalse(HostProfile.diagonal(540,7,sign*60,72,1080,2.5f,80));
            assertFalse(HostProfile.diagonalPath(540,7,sign*80,72,1080,2.5f,80));
            assertFalse(HostProfile.diagonalPath(540,7,sign*20,72,1080,2.5f,80));
            assertFalse(HostProfile.diagonalPath(540,7,sign*60,72,1080,2.5f,651));
            assertFalse(HostProfile.diagonalPath(540,120,sign*60,72,1080,2.5f,80));
            assertFalse(HostProfile.diagonalPath(990,7,sign*60,72,1080,2.5f,80));
        }
        assertFalse(HostProfile.diagonalPath(540,7,0,0,1080,2.5f,80));
    }

    @Test public void portraitPreviewFloorPreservesScaleAndKeepsTheSelectedCardInBounds() {
        var a=HostProfile.PhoneLanding.centered(1080,2160,2.5f);
        for (float s:new float[]{.55f,.61f,.72f,.78f,.91f,1f}) {
            for (float x:new float[]{-12f,540*(1-s),1080*(1-s)+10}) {
                float scale=a.previewScale(1080,2160,s,s,x,1080*(1-s));
                assertTrue(scale>=s && scale*1080>=777.99f);
                float l=HostProfile.PhoneLanding.previewOffset(x,s,scale,1080);
                assertTrue(l>=0 && l+scale*1080<=1080.01f);
                if (x==540*(1-s)) assertEquals(540,l+540*scale,.001f);
            }
        }
        assertEquals(0,a.previewScale(1080,2160,.61f,.8f,0,0),0);
        assertEquals(0,a.previewScale(1080,2160,Float.NaN,.8f,0,0),0);
        assertEquals(0,a.previewScale(1080,2160,.61f,.61f,-450,0),0);
    }

    @Test public void previewTopPreservesTheNativePathUntilTheWidthFloor() {
        for (float s:new float[]{1,.96f,.8f,778/1080f}) {
            for (float y:new float[]{0,100,260,330,600}) {
                assertEquals(HostProfile.PhoneLanding.previewOffset(y,s,s,2160),
                        HostProfile.PhoneLanding.previewTop(y,s,s,2160),0);
            }
        }
    }

    @Test public void previewTopNeverOverrunsTheSourceOrCrossesCenter() {
        for (float scale:new float[]{.6f,778/1080f,.91f}) {
            float mid=1080*(1-scale);
            for (float nativeScale=.4f;nativeScale<scale;nativeScale+=.01f) {
                for (float y=0;y<=2160*(1-nativeScale);y+=7) {
                    float centerAligned=HostProfile.PhoneLanding.previewOffset(y,nativeScale,scale,2160);
                    float t=HostProfile.PhoneLanding.previewTop(y,nativeScale,scale,2160);
                    assertTrue(t>=centerAligned && t<=y+.001f && t<=2*mid+.001f);
                    if (centerAligned>=mid) assertEquals(centerAligned,t,0);
                    else assertTrue(t<=mid+.001f);
                }
            }
        }
    }

    @Test public void previewTopCanReverseWithoutCarryingAnEarlierSample() {
        float floor=778/1080f;
        float first=HostProfile.PhoneLanding.previewTop(270,floor,floor,2160);
        float under=HostProfile.PhoneLanding.previewTop(270,Math.nextDown(floor),floor,2160);
        assertEquals(first,under,.001f);
        // At the same projected y, a larger scale deficit allows more
        // compensation. Retracting must not keep that correction.
        float a=HostProfile.PhoneLanding.previewTop(275,floor-30/1080f,floor,2160);
        float b=HostProfile.PhoneLanding.previewTop(365,floor-120/1080f,floor,2160);
        assertTrue(245<a && a<b && b<302);
        assertEquals(a,HostProfile.PhoneLanding.previewTop(275,floor-30/1080f,floor,2160),0);
        assertEquals(first,HostProfile.PhoneLanding.previewTop(270,floor,floor,2160),0);
    }

    @Test public void portraitPreviewPreservesLiveCardButNeverAnAdjacentTask() {
        var a=HostProfile.PhoneLanding.centered(1080,2160,2.5f);
        assertTrue(a.preview(1080,2160,325,314,1051,1765));
        assertTrue(a.preview(1080,2160,-11,283,752,1809));
        assertTrue(a.preview(1080,2160,0,0,1080,2160));
        assertFalse(a.preview(1080,2160,-400,283,363,1809));
        assertFalse(a.preview(1080,2160,325,314,1051,1444));
        assertFalse(a.preview(1080,2160,0,0,0,0));
        assertFalse(a.preview(1080,2160,0,0,Float.NaN,2160));
        assertFalse(a.preview(2160,1080,0,0,2160,1080));
        assertFalse(new HostProfile.PhoneLanding(151,343,929,1818,2.5f,7)
                .preview(1080,2160,325,314,1051,1765));
    }

    @Test public void aPartialRotatedOrInvalidCropCannotStandInForTheWholeDisplay() {
        assertTrue(HostProfile.PhoneLanding.fullCrop(0,0,1080.01f,2159.98f,1080,2160));
        assertFalse(HostProfile.PhoneLanding.fullCrop(0,0,2160,1080,1080,2160));
        assertFalse(HostProfile.PhoneLanding.fullCrop(1,0,1080,2160,1080,2160));
        assertFalse(HostProfile.PhoneLanding.fullCrop(0,0,1080,2159,1080,2160));
        assertFalse(HostProfile.PhoneLanding.fullCrop(0,0,Float.NaN,2160,1080,2160));
    }

    @Test public void onlyALateHalfTurnOrUnpreviewedUprightCanStartAtFullscreen() {
        var a=HostProfile.PhoneLanding.centered(1080,2160,2.5f);
        for (int from=0;from<4;from++) for (int home=0;home<4;home++)
            for (boolean preview:new boolean[]{true,false})
                assertEquals((from==2 || from==0 && !preview) && home==0,
                        a.fromFull(true,from,home,120,.8f,1080,2160,preview));
        var peer=new HostProfile.PhoneLanding(151,343,929,1818,2.5f,7);
        for (int from:new int[]{0,2}) {
            assertFalse(a.fromFull(false,from,0,120,.8f,1080,2160,false));
            assertFalse(a.fromFull(true,from,0,181,.8f,1080,2160,false));
            assertFalse(a.fromFull(true,from,0,120,.8f,2160,1080,false));
            for (float shift : new float[]{-1,0,Float.NaN,Float.POSITIVE_INFINITY})
                assertFalse(a.fromFull(true,from,0,120,shift,1080,2160,false));
            assertFalse(peer.fromFull(true,from,0,120,.8f,1080,2160,false));
        }
    }

    @Test public void earlyPortraitFlickCannotSeedTheSpringFromTheSmallOverviewCard() {
        var a=HostProfile.PhoneLanding.centered(1080,2160,2.5f);
        for (int duration:new int[]{65,120,180}) {
            assertTrue(a.fromFull(true,0,0,duration,.75f,1080,2160,false));
            assertFalse(a.fromFull(true,0,0,duration,.75f,1080,2160,true));
            int last=1080;
            for (int ms=0;ms<=HostProfile.homeSpringMs(duration);ms++) {
                float f=HostProfile.PhoneLanding.shrink(ms,HostProfile.homeSpringMs(duration));
                int width=Math.round(1080-(1080-a.right()+a.left())*f);
                assertTrue(width<=last && width>=778);
                last=width;
            }
            assertEquals(778,last);
        }
    }

    @Test public void latePortraitCanUseOneElapsedFrameWithoutFinishingEarly() {
        assertEquals(0,HostProfile.PhoneLanding.releaseAge(50,0));
        assertEquals(0,HostProfile.PhoneLanding.releaseAge(100,101));
        assertEquals(0,HostProfile.PhoneLanding.releaseAge(100,100));
        assertEquals(0,HostProfile.PhoneLanding.releaseAge(281,100));
        for (int delay=1;delay<=180;delay++) {
            int age=HostProfile.PhoneLanding.releaseAge(100+delay,100);
            assertEquals(Math.min(delay,16),age);
            int duration=HostProfile.homeSpringMs(65);
            float first=HostProfile.PhoneLanding.shrink(age,duration+age);
            assertTrue(first>0 && first*343<=18);
            assertTrue(HostProfile.PhoneLanding.shrink(duration-21+age,duration+age)<1);
            assertEquals(1,HostProfile.PhoneLanding.shrink(duration-20+age,duration+age),0);
        }
    }

    @Test public void fullscreenEntryDoesNotShrinkBelowTheLandingAndExpandAgain() {
        for (int duration:new int[]{120,130,150}) {
            float prev=0;
            for (int ms=-2;ms<=duration+20;ms++) {
                float t=HostProfile.PhoneLanding.shrink(ms,duration);
                assertTrue(t>=prev && t<=1 && t-prev<.016f);
                if (ms<=0) assertEquals(0f,t,0);
                if (ms>=duration-20) assertEquals(1f,t,0);
                prev=t;
            }
        }
    }

    @Test public void aSecondHalfTurnJumpMustNotPoisonTheSubsequentHold() {
        var h=new HostProfile.TurnHold();
        h.sample(0,20,2153,15);
        h.sample(0,2084,2153,63);
        h.sample(0,253,2153,144);
        h.sample(0,345,2153,180);
        h.sample(0,1937,2153,196);
        h.sample(0,426,2153,219);
        h.sample(0,494,2153,246);
        h.sample(0,494,2153,545);
        assertFalse(h.ready());
        h.sample(0,494,2153,546);
        assertTrue(h.interrupted());
        assertTrue(h.ready());
        h.clear();
        assertFalse(h.interrupted());
        h.sample(0,494,2153,145);
        h.sample(0,1937,2153,205);
        h.sample(0,494,2153,232);
        h.sample(0,494,2153,480);
        assertFalse(h.ready());
    }

    @Test public void lateExcursionsAndOrdinaryRetreatsRemainExcluded() {
        var h=new HostProfile.TurnHold();
        for (int peak : new int[]{800,1937}) {
            h.clear();
            h.sample(0,494,2153,145);
            h.sample(0,peak,2153,peak==800 ? 205 : 320);
            h.sample(0,494,2153,360);
            h.sample(0,494,2153,670);
            assertFalse(h.ready());
            assertFalse(h.interrupted());
        }
    }

    @Test public void aHalfTurnCanReverseBothVelocityAxesBeforeBinding() {
        for (int side : new int[]{-1,1}) {
            float vx=-side*.709f,vy=1.184f;
            assertTrue(HostProfile.reversedTurn(true,"LAST_TASK",126,2,0,side,vx,vy));
            assertFalse(HostProfile.reversedTurn(true,"LAST_TASK",126,2,0,side,-vx,vy));
            assertFalse(HostProfile.reversedTurn(true,"LAST_TASK",126,2,0,side,vx,-vy));
            assertFalse(HostProfile.reversedTurn(true,"LAST_TASK",126,2,0,side,0,vy));
            assertFalse(HostProfile.reversedTurn(true,"LAST_TASK",126,2,0,side,vx,0));
            assertFalse(HostProfile.reversedTurn(true,"LAST_TASK",126,2,0,side,vx,Float.NaN));
            assertFalse(HostProfile.reversedTurn(true,"LAST_TASK",181,2,0,side,vx,vy));
            assertFalse(HostProfile.reversedTurn(false,"LAST_TASK",126,2,0,side,vx,vy));
            assertFalse(HostProfile.reversedTurn(true,"LAST_TASK",126,0,0,side,vx,vy));
            assertFalse(HostProfile.reversedTurn(true,"LAST_TASK",126,2,2,side,vx,vy));
            assertFalse(HostProfile.reversedTurn(true,"RECENTS",126,2,0,side,vx,vy));
        }
    }

    @Test public void reversingVelocityAloneCannotTurnARetreatIntoAWindow() {
        var path=new HostProfile.TurnPath();
        for (int side : new int[]{-1,1}) {
            path.clear();
            path.move(0,2106,2153,43);
            assertEquals(0,path.committedSide(294*side,491,2.5f));
            path.move(286*side,480,2153,110);
            assertEquals(side,path.committedSide(294*side,491,2.5f));
            assertEquals(0,path.committedSide(-294*side,491,2.5f));
            assertEquals(0,path.committedSide(240*side,491,2.5f));
            assertEquals(0,path.committedSide(294*side,430,2.5f));
            path.move(-65*side,395,2153,115);
            assertEquals(0,path.committedSide(294*side,491,2.5f));
        }
    }

    @Test public void repeatedMovesCreditOneFullStationaryDeadline() {
        var hold=new HostProfile.TurnHold();
        for (int wobble : new int[]{0,2}) {
            hold.clear();
            hold.sample(0,2010,2153,39);
            hold.sample(0,491,2153,460);
            for (int i=1;i<300;i++) {
                hold.sample(wobble*(i%3-1),491+wobble*(i%3-1),2153,460+i);
                assertFalse(hold.ready());
            }
            hold.sample(0,491,2153,760);
            assertTrue(hold.ready());
            assertTrue(hold.straight(540,7,1080,2160,2.5f));
            assertFalse(hold.straight(30,7,1080,2160,2.5f));
            assertFalse(hold.straight(540,90,1080,2160,2.5f));
            hold.sample(0,491,2153,1150);
            assertFalse(hold.ready());
        }
    }

    @Test public void aMovingAnchorOrReversalIsNotAStationaryHold() {
        var hold=new HostProfile.TurnHold();
        for (int slope : new int[]{-1,1}) {
            hold.clear();
            for (int i=0;i<=80;i++) {
                hold.sample(0,491+slope*i,2153,240+i*10);
                assertFalse(hold.ready());
            }
        }
        for (float x : new float[]{294,-294,Float.NaN}) {
            hold.clear();
            hold.sample(x,491,2153,240);
            hold.sample(0,491,2153,400);
            hold.sample(0,491,2153,760);
            assertFalse(hold.ready());
        }
    }

    @Test public void cancelledAndStaleHoldsCannotLeakIntoNextGesture() {
        var hold=new HostProfile.TurnHold();
        hold.clear();
        hold.sample(0,491,2153,230);
        hold.clear();
        hold.sample(0,491,2153,531);
        assertFalse(hold.ready());
        hold.sample(0,491,2153,530);
        hold.sample(0,491,2153,900);
        assertFalse(hold.ready());
        hold.clear();
        hold.sample(0,491,2153,120);
        hold.sample(0,491,2153,1450);
        assertFalse(hold.ready());
    }

    @Test public void onlyClaimTheNewHomeWindowAtItsVerifiedBoundsOnce() {
        var claim=new HostProfile.HomeRaise();
        Object token=new Object();
        claim.sent(token,151,493,929,1968,10);
        assertFalse(claim.take(new Object(),151,493,929,1968,11));
        assertTrue(claim.take(token,151,493,929,1968,11));
        assertFalse(claim.take(token,151,493,929,1968,12));
        claim.sent(token,151,493,929,1968,13);
        assertFalse(claim.take(token,151,343,929,1818,14));
        assertFalse(claim.take(token,151,493,929,1968,15));
        claim.sent(token,151,493,929,1968,16);
        assertFalse(claim.take(token,151,493,929,1968,1017));
    }

    @Test public void homeFinishIsBoundToOneControllerNotJustTheSameTask() {
        var t=new HostProfile.HomeTicket();
        Object a=new String("same"),b=new String("same");
        t.offer(a,1,2,7,151,343,929,1818,-1);
        assertNull(t.take(b,3));
        var offer=t.take(a,4);
        assertEquals(7,offer.task());
        assertTrue(offer.matches(HostProfile.PhoneLanding.centered(1080,2160,2.5f)));
        assertFalse(offer.matches(HostProfile.PhoneLanding.centered(1080,2162,2.5f)));
        assertFalse(offer.matches(null));
        t.offer(a,1,4,7,151,343,929,1818,-1);
        assertNull(t.take(a,5));
    }

    @Test public void invalidExpiredAndSupersededHomeOffersFailClosed() {
        var t=new HostProfile.HomeTicket();
        Object a=new Object(),b=new Object();
        t.offer(a,5,3,7,1,2,3,4,-1);
        t.offer(a,2,3,7,1,2,1,4,-1);
        assertNull(t.take(a,5));
        t.offer(a,6,7,7,1,2,3,4,-1);
        t.offer(b,7,8,7,1,2,3,4,-1);
        assertNull(t.take(a,9));
        assertNull(t.take(b,120000008));
        assertNull(t.take(b,9));
    }

    @Test public void landingLeavesFirstFrameAndSettlesBeforeSpringEnd() {
        assertEquals(0f,HostProfile.PhoneLanding.blend(400,-1),0);
        for (long swipe=0;swipe<=650;swipe++) {
            int duration=HostProfile.homeSpringMs(swipe);
            float previous=0;
            for (int ms=-1;ms<=duration+5;ms++) {
                float weight=HostProfile.PhoneLanding.blend(ms,duration);
                assertTrue(weight>=previous && weight<=1);
                if (ms<=20) assertEquals(0f,weight,0);
                if (ms>=duration-20) assertEquals(1f,weight,0);
                previous=weight;
            }
        }
    }

    @Test public void phoneSpringEndsOnTheSamePixelsAsTheLaunch() {
        var target=HostProfile.PhoneLanding.centered(1080,2160,2.5f);
        assertEquals(new HostProfile.PhoneLanding(151,343,929,1818,2.5f,-1),target);
        assertEquals(45f,target.radius(1080,2160)*778f/1080f,.01f);
        assertEquals(0f,target.radius(Float.NaN,2160),0f);
        assertNull(HostProfile.PhoneLanding.centered(2160,1080,2.5f));
        assertNull(HostProfile.PhoneLanding.centered(1080,2160,0));
        for (int w=701;w<=1440;w++) {
            int h=2*w+1;
            var a=HostProfile.PhoneLanding.centered(w,h,2.75f);
            assertEquals(DockCrop.taskWidth(w,2.75f),a.right()-a.left());
            assertEquals(DockCrop.taskHeight(h,2.75f),a.bottom()-a.top());
            assertEquals(w/2,a.left()+(a.right()-a.left())/2);
            assertEquals(h/2,a.top()+(a.bottom()-a.top())/2);
        }
    }

    @Test public void homeSpringKeepsBothTitlesReachableAfterResize() {
        var a=HostProfile.PhoneLanding.centered(1080,2160,2.5f);
        assertEquals(493,a.beside(2160,9,343,1818,625).top());
        assertEquals(643,a.beside(2160,9,493,1300,625).top());
        assertNull(a.beside(2160,9,-1,600,625));
        for (int top=0;top<=1560;top++) {
            var b=a.beside(2160,9,top,top+600,625);
            assertTrue(b.top()>=top+150 && b.bottom()>=top+600+150 ||
                    b.top()<=top-150 && b.bottom()<=top+600-150);
            assertTrue(b.top()>=80 && b.bottom()<=2080);
            assertTrue(b.bottom()-b.top()>=778 && b.bottom()-b.top()<=1475);
        }
    }

    @Test public void expiredHeldTitleCannotBecomeABackgroundMenuOrRetry() {
        var pair=new HostProfile.TitleOrder();
        pair.begin(-1,0);
        assertFalse(pair.pendingPress(7,100)); // already ordered on DOWN
        pair.begin(7,100);
        pair.duringPress(7,135);
        assertFalse(pair.pendingPress(8,100));
        assertFalse(pair.pendingPress(7,101));
        assertTrue(pair.pendingPress(7,100));
        assertFalse(pair.release(7,100,500,501,400));
        assertFalse(pair.pendingPress(7,100));
        pair.tap(7,100);
        assertFalse(pair.loss(7,140));
        pair.begin(7,600);
        pair.tap(7,600);
        assertFalse(pair.pendingPress(7,600));
        assertTrue(pair.loss(7,640));
    }

    @Test public void priorOutsideFocusCanArriveDuringAStationaryTitlePress() {
        var pair=new HostProfile.TitleOrder();
        pair.begin(7,100);
        pair.duringPress(7,112);
        assertFalse(pair.loss(7,113));
        assertTrue(pair.release(7,100,210,213,400));
        assertFalse(pair.release(7,100,210,214,400));
        assertFalse(pair.loss(7,214));
        pair.begin(7,300);
        assertTrue(pair.release(7,300,303,305,400));
    }

    @Test public void unrelatedStaleOrLongReleasesCannotRenewTheFocusWindow() {
        var pair=new HostProfile.TitleOrder();
        for (long loss:new long[]{99,150,180}) {
            pair.begin(7,100);
            pair.duringPress(7,loss);
            assertFalse(pair.release(7,100,210,211,400));
        }
        pair.begin(7,100);
        pair.duringPress(8,111);
        assertFalse(pair.release(7,100,210,211,400));
        for (long[] end:new long[][]{{110,180},{210,260},{210,209},{500,502},{90,105}}) {
            pair.begin(7,100);
            pair.duringPress(7,120);
            assertFalse(pair.release(7,100,end[0],end[1],400));
        }
        pair.begin(7,100);
        pair.duringPress(7,120);
        assertFalse(pair.release(7,101,210,212,400));
        pair.cancel(7);
        assertFalse(pair.release(7,100,210,212,400));
        pair.begin(7,100);
        pair.duringPress(7,120);
        pair.begin(7,300);
        assertFalse(pair.release(7,300,410,412,400));
    }

    @Test public void delayedOutsideReceiptCanOnlyCorrectOneCompletedTitleTap() {
        var pair=new HostProfile.TitleOrder();
        pair.begin(7,100);
        assertFalse(pair.loss(7,103));
        pair.tap(7,100);
        assertFalse(pair.loss(8,105));
        assertTrue(pair.loss(7,149));
        assertFalse(pair.loss(7,149));
        pair.begin(7,150);
        pair.tap(7,150);
        assertFalse(pair.loss(7,200));
    }

    @Test public void outsideDismissNewGripAndMismatchedUpCancelTheCorrection() {
        var pair=new HostProfile.TitleOrder();
        pair.begin(7,100);
        pair.tap(7,101);
        assertFalse(pair.loss(7,104));
        pair.tap(7,100);
        pair.cancel(7);
        assertFalse(pair.loss(7,105));
        pair.begin(7,110);
        pair.tap(7,110);
        pair.begin(8,119);
        assertFalse(pair.loss(7,122));
        pair.tap(8,119);
        pair.cancel(7);
        assertTrue(pair.loss(8,139));
        pair.begin(7,145);
        pair.tap(7,145);
        pair.begin(-1,0);
        assertFalse(pair.loss(7,148));
    }

    @Test public void thirdWindowLeavesEachTaskReachableEvenAtTheBack() {
        var a=new HostProfile.Footprint(8,261,575,819,1655);
        var b=new HostProfile.Footprint(7,151,725,929,2080);
        var center=HostProfile.PhoneLanding.centered(1080,2160,2.5f);
        var goal=center.third(1080,2160,a,b,625);
        assertEquals(new HostProfile.PhoneLanding(287,875,1065,2080,2.5f,7,8),goal);
        assertEquals(goal,center.third(1080,2160,b,a,625));
        assertNull(center.third(1080,2160,a,b,1475));
        assertNull(center.third(1080,2160,a,a,625));
        assertFalse(a.exposed(b,new HostProfile.Footprint(9,151,343,929,1818),135));
        var low=new HostProfile.Footprint(8,261,925,819,2005);
        var big=new HostProfile.Footprint(7,151,343,929,1818);
        assertEquals(193,center.third(1080,2160,low,big,625).top());
    }

    @Test public void outgoingBufferMapsToTheSamePhysicalPhoneWindow() {
        var g=HostProfile.PhoneLanding.centered(1080,2160,2.5f);
        assertEquals(new HostProfile.Footprint(0,343,151,1818,929),g.projected(2160,1080,1));
        assertEquals(new HostProfile.Footprint(0,342,151,1817,929),g.projected(2160,1080,3));
        assertEquals(new HostProfile.Footprint(0,151,343,929,1818),g.projected(1080,2160,0));
        assertNull(g.projected(2160,1080,2));
        assertNull(g.projected(1080,2160,1));
        assertNull(g.projected(1800,1080,3));
    }

    @Test public void homeTicketCarriesSourceRotationOnlyOnValidTurns() {
        Object c=new Object();
        var t=new HostProfile.HomeTicket();
        t.offer(c,1,1,9,151,343,929,1818,-1,-1,2);
        assertNull(t.take(c,2));
        t.offer(c,3,3,9,151,343,929,1818,-1,-1,3);
        assertEquals(3,t.take(c,4).rotation());
        assertNull(t.take(c,5));
    }

    @Test public void rotatedHomeRequiresAnExactReturnWithBothPeers() {
        var a=new HostProfile.Footprint(8,261,575,819,1655);
        var b=new HostProfile.Footprint(7,151,725,929,2080);
        var c=new HostProfile.Footprint(9,287,875,1065,2080);
        var covered=new HostProfile.Footprint(9,151,343,929,1818);
        assertTrue(HostProfile.PhoneLanding.returned(1080,2160,2.5f,625,b,a,null));
        assertTrue(HostProfile.PhoneLanding.returned(1080,2160,2.5f,625,c,b,a));
        assertFalse(HostProfile.PhoneLanding.returned(1080,2160,2.5f,625,covered,b,a));
        assertFalse(HostProfile.PhoneLanding.returned(1080,2160,2.5f,625,c,b,b));
        assertFalse(HostProfile.PhoneLanding.returned(1080,2160,2.5f,625,c,b,null));
        assertFalse(HostProfile.PhoneLanding.returned(1080,2160,2.5f,1400,c,a,b));
        assertFalse(HostProfile.PhoneLanding.returned(2160,1080,2.5f,625,c,a,b));
    }

    @Test public void onlyUprightThirdWindowMovesItsOfferCloserToEnd() {
        var single=HostProfile.PhoneLanding.centered(1080,2160,2.5f);
        var pair=single.beside(2160,7,575,1655,625);
        var triple=new HostProfile.PhoneLanding(287,875,1065,2080,2.5f,7,8);
        for (int ms:new int[]{120,130,184,230}) {
            assertEquals(ms-48,single.offerDelay(ms,0));
            assertEquals(ms-48,pair.offerDelay(ms,0));
            assertEquals(ms-48,triple.offerDelay(ms,1));
            assertEquals(ms-48,triple.offerDelay(ms,3));
            assertEquals(ms-20,triple.offerDelay(ms,0));
        }
        assertEquals(0,triple.offerDelay(10,0));
    }

    @Test public void replayDelayedFinishWithoutExtendingTheControllerDeadline() {
        var t=new HostProfile.HomeTicket();
        var goal=new HostProfile.PhoneLanding(287,875,1065,2080,2.5f,7,8);
        Object controller=new Object();
        int ms=HostProfile.homeSpringMs(140);
        long old=(ms-48)*1_000_000L;
        long finish=old+139_000_000L;
        t.offer(controller,old,old,9,287,875,1065,2080,7,8);
        assertNull(t.take(controller,finish));
        long later=goal.offerDelay(ms,0)*1_000_000L;
        t.offer(controller,later,later+1_000_000L,9,287,875,1065,2080,7,8);
        assertNull(t.take(new Object(),finish));
        assertTrue(t.take(controller,finish).matches(goal));
        assertNull(t.take(controller,finish));
        long next=finish+1;
        t.offer(controller,next,next,9,287,875,1065,2080,7,8);
        assertNull(t.take(controller,next+120_000_001L));
    }

    @Test public void thirdOfferRejectsSwappedDuplicateAndReplacedPeers() {
        var t=new HostProfile.HomeTicket();
        Object c=new Object();
        t.offer(c,1,1,9,287,875,1065,2080,8,7);
        t.offer(c,2,2,9,287,875,1065,2080,7,7);
        t.offer(c,3,3,9,287,875,1065,2080,7,9);
        assertNull(t.take(c,4));
        t.offer(c,5,5,9,287,875,1065,2080,7,8);
        var offer=t.take(c,6);
        assertTrue(offer.matches(new HostProfile.PhoneLanding(287,875,1065,2080,2.5f,7,8)));
        assertFalse(offer.matches(new HostProfile.PhoneLanding(287,875,1065,2080,2.5f,7,10)));
        assertFalse(offer.matches(new HostProfile.PhoneLanding(287,875,1065,2080,2.5f,7)));
    }

    @Test public void smallSystemWindowRemainsReachableInBothOrders() {
        var a=HostProfile.PhoneLanding.centered(1080,2160,2.5f);
        var goal=a.beside(2160,9,575,1655,625);
        assertEquals(new HostProfile.PhoneLanding(151,725,929,2080,2.5f,9),goal);
        assertEquals(343,a.beside(2160,9,493,1968,625).top());
        assertEquals(275,a.beside(2160,9,600,1900,625).top());
    }

    @Test public void cascadeHonorsMinimumAndExposesOppositeEdgesAtAllNormalSizes() {
        var a=HostProfile.PhoneLanding.centered(1080,2160,2.5f);
        assertNull(a.beside(2160,9,575,1655,1476));
        var tight=a.beside(2160,9,575,1655,1400);
        assertEquals(80,tight.top());
        assertEquals(1505,tight.bottom());
        for (int height:new int[]{625,778,1080,1355,1475,1625})
            for (int y=80;y<=2080-height;y++) {
                var b=a.beside(2160,9,y,y+height,625);
                assertNotNull(b);
                assertTrue(b.top()>=80 && b.bottom()<=2080);
                assertTrue(b.bottom()-b.top()>=778 && b.bottom()-b.top()<=1475);
                assertTrue(b.top()>=y+150 && b.bottom()>=y+height+150 ||
                        b.top()<=y-150 && b.bottom()<=y+height-150);
            }
    }

    @Test public void shellMustConfirmTheSamePeerEvenAtTheSameCoordinates() {
        var a=HostProfile.PhoneLanding.centered(1080,2160,2.5f);
        var t=new HostProfile.HomeTicket();
        Object c=new Object();
        t.offer(c,1,2,7,151,343,929,1818,7);
        assertNull(t.take(c,2));
        t.offer(c,3,4,7,151,343,929,1818,9);
        var offer=t.take(c,5);
        assertTrue(offer.matches(a.beside(2160,9,493,1968,625)));
        assertFalse(offer.matches(a));
        assertFalse(offer.matches(a.beside(2160,10,493,1968,625)));
        assertFalse(offer.matches(a.beside(2160,9,343,1818,625)));
    }

    @Test public void cascadedReturnOnlyMatchesTheNewTaskAtItsOffset() {
        int top=HostProfile.cascade(2160,1475,343,1818,2.5f,778).top();
        assertEquals(493,top);
        var hint=new HostProfile.ReturnHint();
        hint.receive(10,11,2,151,top,929,top+1475);
        assertFalse(hint.take(12,1,151,343,929,1818));
        assertFalse(hint.take(13,1,151,493,929,1968));
        assertTrue(hint.take(14,2,151,493,929,1968));
        assertFalse(hint.take(15,2,151,493,929,1968));
        hint.receive(16,17,2,151,top,929,top+1475);
        assertFalse(hint.take(18,2,151,343,929,1818));
        assertFalse(hint.take(19,2,151,493,929,1968));
    }

    @Test public void returnHintIsBoundToTheTaskAndFirstMatchingChange() {
        var hint=new HostProfile.ReturnHint();
        hint.receive(10,15,42,1,2,51,92);
        assertFalse(hint.take(16,43,1,2,51,92));
        assertTrue(hint.take(17,42,1,2,51,92));
        hint.receive(10,18,42,1,2,51,92);
        assertFalse(hint.take(19,42,1,2,51,92));
        hint.receive(20,20,42,1,2,51,92);
        assertFalse(hint.take(21,42,1,3,51,92));
        assertFalse(hint.take(22,42,1,2,51,92));
    }

    @Test public void returnHintRejectsFailedLaunchesReorderingAndExpiry() {
        var hint=new HostProfile.ReturnHint();
        hint.receive(10,10,3,1,2,51,92);
        hint.receive(10,11,-1,0,0,0,0);
        assertFalse(hint.active(12));
        hint.receive(19,20,-1,0,0,0,0);
        hint.receive(19,21,3,1,2,51,92);
        assertFalse(hint.active(22));
        hint.receive(30,30,3,1,2,51,92);
        hint.receive(29,31,-1,0,0,0,0);
        assertTrue(hint.active(350_000_030));
        assertFalse(hint.take(350_000_031,3,1,2,51,92));
        hint.receive(350_000_080,350_000_040,3,1,2,51,92);
        assertFalse(hint.active(350_000_081));
    }

    @Test public void phoneBarUsesLiveStageOrderAndKeepsBothWindowActions() {
        Object token=new Object();
        for (boolean wide:new boolean[]{false,true}) {
            SplitTarget t=SplitTarget.phone(17,token,wide,1,false,false,true);
            CaptionPlan p=CaptionPlan.fromBar(wide ? 2160 : 1080,wide ? 1080 : 2160,2.5f,70,t);
            assertSame(t,p.split);
            assertEquals(720,p.width);
            assertEquals(wide ? "左分屏" : "上分屏",t.label(true));
            assertEquals(wide ? "右分屏" : "下分屏",t.label(false));
            assertTrue(t.matches(SplitTarget.phone(17,token,wide,1,false,false,true)));
            assertFalse(t.matches(SplitTarget.phone(17,token,!wide,1,false,false,true)));
            assertFalse(t.matches(SplitTarget.phone(18,token,wide,1,false,false,true)));
            assertFalse(t.matches(SplitTarget.phone(17,new Object(),wide,1,false,false,true)));
        }
    }

    @Test public void phoneBarNeedsASingleListenerAndAnUnsplitFocusedTask() {
        Object t=new Object();
        assertNull(SplitTarget.phone(1,t,false,0,false,false,true));
        assertNull(SplitTarget.phone(1,t,false,2,false,false,true));
        assertNull(SplitTarget.phone(1,t,false,1,true,false,true));
        assertNull(SplitTarget.phone(1,t,false,1,false,true,true));
        assertNull(SplitTarget.phone(1,t,false,1,false,false,false));
        assertNull(SplitTarget.phone(1,null,false,1,false,false,true));
    }

    @Test public void onlyKnownButtonsInTheNativeOrderAreHidden() {
        String[] names={"back_button",null,"minimize_window","maximize_window","close_window"};
        for (int i=0;i<names.length;i++) {
            for (int j=0;j<names.length;j++)
                assertEquals(i==j && i!=1,HostProfile.phoneButton(i,names[j]));
            assertFalse(HostProfile.phoneButton(i,"unrelated"));
        }
        assertFalse(HostProfile.phoneButton(5,"close_window"));
    }

    @Test public void phoneDotsStayCenteredAcrossResize() {
        for (int span=424;span<=1080;span++) {
            var t=HostProfile.PhoneTitle.fit(span,106,2.5f);
            assertEquals(190,t.width());
            assertEquals(105,t.row());
            assertEquals(span*.5f,t.center(),.5f);
            assertTrue(t.left()>=0 && t.left()+t.width()<=span);
        }
        assertEquals(279f,HostProfile.PhoneTitle.fit(558,106,2.5f).center(),0);
        assertEquals(389f,HostProfile.PhoneTitle.fit(778,106,2.5f).center(),0);
    }

    @Test public void landscapeCaptionUsesTheProjectedHeightAndKeepsTheMenuBelowIt() {
        float zoom=RotationFit.projection(2160,950,550,1100,15);
        var title=HostProfile.PhoneTitle.fit(550,106,2.5f,zoom);
        assertEquals(91,title.row());
        assertEquals(190,title.width());
        assertEquals(237.5f,title.center(),.5f);
        var plan=CaptionPlan.fit(550*zoom,1100*zoom,2.5f,null,null,title);
        assertEquals(96,plan.top);
        var reveal=new CaptionReveal(plan,2.5f,zoom);
        reveal.set(.5f);
        assertEquals((title.center()+plan.left)*.5f,reveal.x*zoom,.001f);
        assertEquals((45.5f+96)*.5f,reveal.y*zoom,.001f);
        reveal.set(1);
        assertEquals(96,reveal.y*zoom,.001f);
        assertEquals(1,reveal.scale*zoom,.001f);
    }

    @Test public void rotatedGripAndMenuRoundTripWithoutChangingTheTaskBuffer() {
        Motion m=new Motion(2.5f);
        GripProjection projection=new GripProjection();
        for (boolean wide:new boolean[]{false,true,false,true,false}) {
            int w=wide ? 2160 : 1080,h=wide ? 1080 : 2160;
            m.sync(0,70,w,h-60,550,1100,361,575,w,h);
            assertEquals(550,m.w,0);
            assertEquals(1100,m.h,0);
            var title=HostProfile.PhoneTitle.fit((int)m.w,106,m.density,m.fit.zoom);
            assertEquals(wide ? 91 : 105,title.row());
            assertEquals(GripProjection.TOP|GripProjection.BOTTOM,
                    projection.update(m.w,(int)m.h,m.scaleX(),m.scale,title.width(),title.row(),550,80,false));
            float gripCenter=(projection.topX+title.width()*.5f*projection.topScale)*m.scaleX();
            assertEquals(m.w*m.scaleX()*.5f,gripCenter,.001f);
            assertEquals(gripCenter,title.center(),.5f);
            assertEquals(190,title.width()*projection.topScale*m.scaleX(),.001f);
            float hitBottom=title.row()*projection.vertical*m.scale;
            var plan=CaptionPlan.fit(m.w*m.scaleX(),m.h*m.scale,m.density,null,null,title);
            var reveal=new CaptionReveal(plan,m.density,m.fit.zoom);
            reveal.set(1);
            assertEquals(5,reveal.y*m.scale-hitBottom,.001f);
            if (!wide) {
                assertEquals(361,m.x,0);
                assertEquals(575,m.y,0);
            }
        }
    }

    @Test public void phoneTitleNeverScalesItsTouchTargetTwice() {
        for (int span:new int[]{550,558,778,1080}) for (int h=300;h<=1100;h++) {
            float zoom=h/1100f;
            var t=HostProfile.PhoneTitle.fit(span,106,2.5f,zoom);
            assertEquals(Math.min(190,Math.round(span*zoom)),t.width());
            assertEquals(span*zoom*.5f,t.center(),.76f);
            assertTrue(t.row()>=60);
            assertEquals(Math.max(60,Math.round(105*zoom)),t.row());
            var plan=CaptionPlan.fit(span*zoom,h,2.5f,null,null,t);
            if (plan!=null) assertTrue(plan.top>=t.row()+5);
        }
        for (float z:new float[]{Float.NaN,Float.POSITIVE_INFINITY,0,-1,.1f,1.01f})
            assertNull(HostProfile.PhoneTitle.fit(550,106,2.5f,z));
    }

    @Test public void phoneMenuExpandsFromDotsAndClearsStockBar() {
        var t=HostProfile.PhoneTitle.fit(558,106,2.5f);
        var p=CaptionPlan.fit(558,1080,2.5f,null,null,t);
        assertEquals(110,p.top);
        var reveal=new CaptionReveal(p,2.5f,1);
        reveal.set(.5f);
        assertEquals((279+p.left)*.5f,reveal.x,0);
        assertEquals((52.5f+p.top)*.5f,reveal.y,0);
        reveal.set(1);
        assertEquals(15,reveal.x,0);
        assertEquals(110,reveal.y,0);
        assertNull(CaptionPlan.fit(558,280,2.5f,null,null,t));
        assertEquals(65,CaptionPlan.fit(558,1080,2.5f).top);
    }

    @Test public void unknownPhoneCaptionSizesCannotShrinkTheGripArbitrarily() {
        assertNull(HostProfile.PhoneTitle.fit(423,106,2.5f));
        assertNull(HostProfile.PhoneTitle.fit(778,0,2.5f));
        assertNull(HostProfile.PhoneTitle.fit(778,Integer.MAX_VALUE,2.5f));
        assertNull(HostProfile.PhoneTitle.fit(778,106,Float.NaN));
    }

    @Test public void onlyValidatedGesturesHaveABoundedHomeSpring() {
        assertEquals(-1,HostProfile.homeSpringMs(-1));
        assertEquals(-1,HostProfile.homeSpringMs(651));
        assertEquals(121,HostProfile.homeSpringMs(122));
        assertEquals(167,HostProfile.homeSpringMs(215));
        int previous=120;
        for (int ms=0;ms<=650;ms++) {
            int delay=HostProfile.homeSpringMs(ms);
            assertTrue(delay>=previous && delay<=230);
            previous=delay;
        }
    }

    @Test public void cascadeLeavesAnExposedHandleAndKeepsNavigationClear() {
        assertEquals(493,HostProfile.cascade(2160,1475,343,1818,2.5f,778).top());
        assertEquals(725,HostProfile.cascade(2160,1475,575,1655,2.5f,778).top());
        assertEquals(343,HostProfile.cascade(2160,1475,-1,1818,2.5f,778).top());
        for (int y=0;y<=685;y++) {
            int pos=HostProfile.cascade(2160,1475,y,y+1475,2.5f,778).top();
            assertTrue(pos>=80 && pos<=605 && Math.abs(pos-y)>=150);
        }
    }

    @Test public void phoneResizeStripDoesNotCoverTheNeighbourAtEightDp() {
        assertEquals(15,HostProfile.phoneEdge(38,400));
        assertEquals(38,HostProfile.phoneEdge(38,0));
        assertEquals(0,HostProfile.phoneEdge(0,400));
        for (int dpi=120;dpi<=640;dpi++) {
            int edge=HostProfile.phoneEdge(100,dpi);
            assertTrue(edge>0 && edge<8f*dpi/160);
            assertEquals(3,HostProfile.phoneEdge(3,dpi));
        }
    }

    @Test public void straightCorrectionOnlyOnEarlyReturnToUprightHome() {
        for (int home=0;home<4;home++) {
            assertEquals(home==0,HostProfile.straightHome(true,"RECENTS",home));
            assertFalse(HostProfile.straightHome(false,"RECENTS",home));
            assertEquals(home==0,HostProfile.straightHome(true,"LAST_TASK",home));
            assertFalse(HostProfile.straightHome(false,"LAST_TASK",home));
            assertEquals(home==0,HostProfile.straightHome(true,"NEW_TASK",home));
            assertFalse(HostProfile.straightHome(false,"NEW_TASK",home));
            for (String target:new String[]{"HOME","ALL_APPS",null})
                assertFalse(HostProfile.straightHome(true,target,home));
        }
    }

    @Test public void straightPathRejectsRetractionAndSidewaysDetours() {
        var path=new HostProfile.TurnPath();
        path.move(0,2105,2153,64);
        path.move(0,470,2153,117);
        assertTrue(path.forward(491,2.5f));
        path.move(0,512,2153,119);
        assertFalse(path.forward(491,2.5f));
        path.clear();
        path.move(100,160,2153,64);
        assertFalse(path.forward(491,2.5f));
        path.clear();
        path.move(65,140,2153,62);
        assertFalse(path.forward(360,2.5f));
        path.clear();
        assertTrue(path.forward(491,2.5f));
        path.move(0,2105,2153,101);
        assertFalse(path.forward(491,2.5f));
    }

    @Test public void onlyCorrectAQuickStraightReturnFromReversePortrait() {
        for (int rotation=0;rotation<4;rotation++)
            assertEquals(rotation==2,HostProfile.straightAfterTurn(rotation,540,7,0,491,1080,2160,2.5f,128));
        for (int dx:new int[]{-294,-90,90,294})
            assertFalse(HostProfile.straightAfterTurn(2,540,7,dx,491,1080,2160,2.5f,128));
        for (int dy:new int[]{-40,180,300,900,2105})
            assertFalse(HostProfile.straightAfterTurn(2,540,7,0,dy,1080,2160,2.5f,128));
        for (int ms:new int[]{0,181,460})
            assertFalse(HostProfile.straightAfterTurn(2,540,7,0,491,1080,2160,2.5f,ms));
        assertFalse(HostProfile.straightAfterTurn(2,12,7,0,491,1080,2160,2.5f,128));
        assertFalse(HostProfile.straightAfterTurn(2,540,90,0,491,1080,2160,2.5f,128));
    }

    @Test public void fastTurnRequiresAnUprightHomeAndAShortDiagonal() {
        for (String target:new String[]{"HOME","RECENTS","NEW_TASK","LAST_TASK","ALL_APPS",null}) {
            for (int ms:new int[]{-1,0,1,123,180,181,460,650}) {
                for (int from=0;from<4;from++) for (int home=0;home<4;home++) {
                    assertEquals(("RECENTS".equals(target) || "NEW_TASK".equals(target)) &&
                                    ms>0 && ms<=180 && from==2 && home==0,
                            HostProfile.fastTurn(true,target,ms,from,home));
                    assertFalse(HostProfile.fastTurn(false,target,ms,from,home));
                }
            }
        }
    }

    @Test public void ordinaryReleaseBeforeControllerOnlyObservesNativeHome() {
        for (boolean early:new boolean[]{true,false}) {
            assertTrue(HostProfile.phoneTarget(early,"HOME"));
            assertEquals(!early,HostProfile.phoneTarget(early,"RECENTS"));
            assertEquals(!early,HostProfile.phoneTarget(early,"NEW_TASK"));
            assertFalse(HostProfile.phoneTarget(early,"LAST_TASK"));
            assertFalse(HostProfile.phoneTarget(early,"ALL_APPS"));
            assertFalse(HostProfile.phoneTarget(early,null));
        }
    }

    @Test public void allowOnlyOriginalRotationOrUprightPhoneHome() {
        for (int from=-1;from<=4;from++) for (int home=-1;home<=4;home++)
            assertEquals(from>=0 && from<=3 && (from==home || home==0),
                    HostProfile.returnRotation(from,home));
    }

    @Test public void halfTurnOnlyUsesTheUprightBufferAfterHomeHasRotated() {
        for (int from=-1;from<=4;from++) for (int home=-1;home<=4;home++) {
            int expected=-1;
            if (from==2 && home==0) expected=0;
            if ((from==0 || from==1 || from==3) && (home==0 || home==from)) expected=from;
            assertEquals(expected,HostProfile.landingRotation(from,home));
        }
    }

    @Test public void shortDiagonalsLeaveOrdinaryNavigationAlone() {
        for (int sign:new int[]{-1,1}) {
            assertTrue(HostProfile.diagonal(540,7,sign*294,491,1080,2.5f,122));
            assertFalse(HostProfile.diagonal(540,7,sign*491,294,1080,2.5f,122));
            assertFalse(HostProfile.diagonal(540,7,0,491,1080,2.5f,122));
            assertTrue(HostProfile.diagonal(540,8,sign*283,460,1080,2.5f,190));
            assertTrue(HostProfile.diagonal(1080,8,sign*180,302,2160,2.5f,120));
            assertFalse(HostProfile.diagonal(540,8,sign*283,460,1080,2.5f,700));
            assertFalse(HostProfile.diagonal(540,8,sign*283,800,1080,2.5f,220));
            assertFalse(HostProfile.diagonal(540,8,sign*480,320,1080,2.5f,220));
            assertFalse(HostProfile.diagonal(540,88,sign*283,460,1080,2.5f,220));
            assertFalse(HostProfile.diagonal(12,8,sign*283,460,1080,2.5f,220));
            assertFalse(HostProfile.diagonal(540,8,sign*156,247,1080,2.5f,100));
        }
    }

    @Test public void onlyTheSameInvisibleRetiredPickerMaySkipTeardown() {
        for (int i=0;i<32;i++) {
            assertEquals(i==3,HostProfile.retiredPicker((i&1)!=0,(i&2)!=0,(i&4)!=0,
                    (i&8)!=0,(i&16)!=0));
        }
    }

    @Test public void onlyTheObservedPhoneOptsInToTheLegacyShell() {
        assertTrue(HostProfile.supported(35,"chiron"));
        assertFalse(HostProfile.supported(35,"clover"));
        assertFalse(HostProfile.supported(35,null));
        assertFalse(HostProfile.supported(36,"chiron"));
        assertTrue(HostProfile.supported(37,"clover"));
        assertFalse(HostProfile.chiron(37,"chiron"));
    }

    @Test public void landscapeImeCanLeaveLessThanOneResultBelowSearch() {
        assertTrue(HostProfile.beside(false,2160,1080,836,70,145));
        assertFalse(HostProfile.beside(true,2160,1080,836,70,145));
        assertFalse(HostProfile.beside(false,2160,1080,0,70,145));
        assertFalse(HostProfile.beside(false,1080,2160,836,70,145));
        assertFalse(HostProfile.beside(false,2160,1080,575,70,145));
    }

    @Test public void onlyKeepCurvesOnTheSameVisiblePhoneSurface() {
        Object token=new Object();
        for (float applied:new float[]{45,206.95f,70}) {
            assertFalse(HostProfile.ownsPhoneCurve(token,token,0,applied,true,false,false,true));
            for (boolean ack:new boolean[]{true,false}) {
                assertTrue(HostProfile.ownsPhoneCurve(token,token,0,applied,true,!ack,ack,true));
                assertFalse(HostProfile.ownsPhoneCurve(null,null,0,applied,true,!ack,ack,true));
                assertFalse(HostProfile.ownsPhoneCurve(token,new Object(),0,applied,true,!ack,ack,true));
                assertFalse(HostProfile.ownsPhoneCurve(token,token,10,applied,true,!ack,ack,true));
                assertFalse(HostProfile.ownsPhoneCurve(token,token,0,applied,false,!ack,ack,true));
                assertFalse(HostProfile.ownsPhoneCurve(token,token,0,applied,true,!ack,ack,false));
            }
        }
        for (float invalid:new float[]{-1,0,Float.NaN,Float.POSITIVE_INFINITY})
            assertFalse(HostProfile.ownsPhoneCurve(token,token,0,invalid,true,true,true,true));
    }

    @Test public void onlyFreshRootOpenAtTheSameRotationOwnsTheFinishCurve() {
        for (int rotation=0;rotation<4;rotation++) {
            assertTrue(HostProfile.phoneOpen(1,false,rotation,rotation,rotation));
            assertFalse(HostProfile.phoneOpen(1,true,rotation,rotation,rotation));
            assertFalse(HostProfile.phoneOpen(1,false,rotation^1,rotation,rotation));
            assertFalse(HostProfile.phoneOpen(1,false,rotation,rotation,rotation^1));
            for (int mode:new int[]{0,2,3,4,5,6})
                assertFalse(HostProfile.phoneOpen(mode,false,rotation,rotation,rotation));
        }
        assertFalse(HostProfile.phoneOpen(1,false,-1,-1,-1));
    }

    @Test public void phoneOpenAndFirstNeutralDragUseTheSameBufferRadius() {
        Motion m=new Motion(2.5f,new EdgeSlots());
        m.sync(0,70,1080,2100,558,1080,261,575,1080,2160);
        assertTrue(m.atHome());
        assertEquals(45,m.bufferRadius(false),0);
        assertEquals(45,m.bufferRadius(false,1),0);
    }

    @Test public void landscapePickerReturnsToPortraitHomeWithReachableGrip() {
        Motion m=new Motion(2.5f,new EdgeSlots());
        m.sync(0,70,1080,2100,1025,799,568,141,1080,2160);
        assertTrue(ReopenPlacement.outside(m));
        assertTrue(m.fitRestored());
        assertEquals(55,m.x,0);
        assertEquals(141,m.y,0);
        assertFalse(m.fitRestored());
    }

    @Test public void nativeAndPickerLaunchSizesFitBothPhoneRotations() {
        assertEquals(778,DockCrop.taskWidth(1080,2.5f));
        assertEquals(1475,DockCrop.taskHeight(2160,2.5f));
        assertEquals(1025,DockCrop.taskWidth(2160,2.5f));
        assertEquals(799,DockCrop.taskHeight(1080,2.5f));
        assertTrue(BarPolicy.fits(1080,70,540,2.5f,false));
        assertNotNull(CaptionPlan.fit(550,650,2.5f));
    }
}
