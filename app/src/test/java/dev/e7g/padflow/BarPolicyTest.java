package dev.e7g.padflow;

import org.junit.Test;
import static org.junit.Assert.*;

public class BarPolicyTest {
    private final Object first=new Object();
    private final BarPolicy tap=new BarPolicy();

    private BarPolicy.Pull drag() {
        return new BarPolicy.Pull(1,1920,1200,1.75f,0,49,1920,1102,960,24,14,100);
    }

    private BarPolicy.Pull routed(boolean horizontal) {
        var p=horizontal ? drag() : new BarPolicy.Pull(0,1200,1920,1.75f,0,49,1200,1822,600,24,14,100);
        p.route(SplitTarget.fullscreen(3,first,horizontal));
        assertTrue(p.sample(410,horizontal ? 960 : 600,180));
        assertEquals(Motion.FREE,p.zone);
        p.submitted();
        return p;
    }

    @Test public void horizontalEnterExitBandsAndVisibleSideAreIndependent() {
        var p=routed(true);
        assertTrue(p.sample(600,84,250));
        assertEquals(Motion.FREE,p.zone);
        assertTrue(p.sample(630,83,250));
        assertEquals(TitleDrop.LEFT,p.zone);
        assertFalse(p.finish());
        p.submitted();
        assertTrue(p.sample(840,268,250));
        assertEquals(TitleDrop.LEFT,p.zone);
        assertTrue(p.sample(900,269,250));
        assertEquals(Motion.FREE,p.zone);
        assertFalse(p.finish());
        p.submitted();
        assertTrue(p.sample(1140,1836,250));
        assertEquals(TitleDrop.RIGHT,p.zone);
        assertFalse(p.finish());
        p.submitted();
        assertTrue(p.sample(1150,1838,250));
        assertTrue(p.finish());
    }

    @Test public void flingNeedsAQuietEdgeAndACommittedFrame() {
        var p=routed(true);
        assertTrue(p.sample(450,30,225));
        assertEquals(Motion.FREE,p.zone);
        assertEquals(546,p.due);
        assertFalse(p.settle(545));
        assertTrue(p.settle(546));
        assertEquals(TitleDrop.LEFT,p.zone);
        assertFalse(p.settle(547));
        assertFalse(p.finish());
        p.submitted();
        assertTrue(p.sample(590,30,225));
        assertTrue(p.finish());
    }

    @Test public void leavingBeforeTheTimerCancelsEvenAtTheSameClampedWindowPosition() {
        var p=routed(true);
        assertTrue(p.sample(450,30,225));
        int x=p.x;
        assertTrue(p.sample(472,120,225));
        assertEquals(x,p.x);
        assertFalse(p.settle(550));
        assertEquals(Motion.FREE,p.zone);
        assertTrue(p.sample(490,1880,240));
        assertFalse(p.sample(500,1920,230));
        assertFalse(p.settle(650));
        assertFalse(p.finish());
    }

    @Test public void stackedTopRequiresDepartureAndReturnAndNeverOverridesRetreat() {
        var p=routed(false);
        assertTrue(p.sample(650,600,175));
        assertEquals(Motion.FREE,p.zone);
        assertTrue(p.sample(860,600,500));
        assertTrue(p.sample(1070,600,180));
        assertEquals(TitleDrop.TOP,p.zone);
        p.submitted();
        assertTrue(p.sample(1150,600,80));
        assertEquals(Motion.FREE,p.zone);
        assertFalse(p.finish());
        assertTrue(p.sample(1460,600,1670));
        assertEquals(TitleDrop.BOTTOM,p.zone);
        assertFalse(p.finish());
        p.submitted();
        assertTrue(p.finish());
    }

    @Test public void bottomContinuationKeepsStableBoundsAndCanWithdraw() {
        var p=routed(false);
        assertTrue(p.sample(670,600,1640));
        assertEquals(TitleDrop.BOTTOM,p.zone);
        p.submitted();
        assertTrue(p.sample(760,600,1919));
        assertEquals(1822,p.y+p.height);
        assertTrue(p.finish());
        p=routed(false);
        assertTrue(p.sample(620,600,1670));
        p.submitted();
        assertTrue(p.sample(750,600,1890));
        assertTrue(p.sample(830,600,680));
        assertEquals(Motion.FREE,p.zone);
        assertFalse(p.finish());
        assertTrue(p.sample(925,600,24));
        assertFalse(p.finish());
    }

    @Test public void navigationInsetAloneCannotStartSplitOrEscapeDisplay() {
        assertFalse(routed(false).sample(630,600,1822));
        assertFalse(routed(true).sample(630,1800,1110));
        var p=routed(false);
        assertTrue(p.sample(650,600,1610));
        p.submitted();
        assertFalse(p.sample(765,600,1920));
        assertFalse(p.finish());
        p=routed(false);
        assertTrue(p.sample(440,600,1670));
        assertTrue(p.sample(448,600,1900));
        assertFalse(p.finish());
        assertTrue(p.settle(550));
        assertFalse(p.finish());
        p.submitted();
        assertTrue(p.finish());
    }

    @Test public void fullRetreatResetsTheTopGateButNotTheGesture() {
        var p=routed(false);
        assertTrue(p.sample(620,600,580));
        assertTrue(p.sample(860,600,180));
        assertEquals(TitleDrop.TOP,p.zone);
        p.submitted();
        assertTrue(p.sample(1010,600,24));
        assertTrue(p.sample(1300,600,180));
        assertEquals(Motion.FREE,p.zone);
        p.submitted();
        assertTrue(p.finish());
    }

    @Test public void onlyAnOffscreenPortraitPlaceholderForALowerLivePullCanFlip() {
        assertTrue(BarPolicy.mirrorBottom(1200,1920,1.75f,241,789,718,1033,28,-768,1172,147));
        assertFalse(BarPolicy.mirrorBottom(1200,1920,1.75f,241,159,718,1033,28,-768,1172,147));
        assertFalse(BarPolicy.mirrorBottom(1200,1920,1.75f,0,0,1200,1920,28,-768,1172,147));
        assertFalse(BarPolicy.mirrorBottom(1200,1920,1.75f,241,789,718,1033,28,1773,1172,2688));
        assertFalse(BarPolicy.mirrorBottom(1200,1920,1.75f,241,789,718,1033,28,-768,1100,147));
        assertFalse(BarPolicy.mirrorBottom(1920,1200,1.75f,241,300,718,888,28,-768,1892,147));
    }

    @Test public void noSelectionRouteOrNewTokenNeverAuthorizesSplit() {
        var p=drag();
        p.route(SplitTarget.replace(4,0,true,5,0,first,6,0,new Object()));
        assertTrue(p.sample(425,960,240));
        p.route(SplitTarget.fullscreen(5,first,true));
        assertTrue(p.sample(875,20,400));
        assertEquals(Motion.FREE,p.zone);
        assertNull(p.split);
        assertFalse(routed(true).split.matches(SplitTarget.fullscreen(3,new Object(),true)));
        assertFalse(routed(true).split.matches(SplitTarget.fullscreen(3,first,false)));
    }

    @Test public void holdDoesNotClaimDirectShadeSwipeOrTurnStationaryTapIntoDrop() {
        var p=drag();
        assertFalse(p.arm(369));
        assertTrue(p.arm(370));
        assertFalse(p.arm(601));
        assertTrue(p.sample(390,964,29));
        assertFalse(p.moved);
        assertFalse(p.ready);
        p=drag();
        assertFalse(p.sample(280,960,155));
        assertFalse(p.arm(383));
        assertFalse(p.sample(412,960,270));
    }

    @Test public void downPullTracksTitleAndRetreatRevokesDrop() {
        var p=drag();
        assertTrue(p.sample(381,970,63));
        assertTrue(p.moved);
        assertFalse(p.ready);
        assertTrue(p.sample(434,1100,187));
        assertTrue(p.ready);
        assertEquals(741,p.x);
        assertEquals(166,p.y);
        assertTrue(p.sample(461,1100,130));
        assertTrue(p.ready);
        assertTrue(p.sample(484,1100,118));
        assertFalse(p.ready);
        assertTrue(p.sample(490,960,30));
        assertTrue(p.moved);
        assertFalse(p.ready);
    }

    @Test public void pullNeverMovesBeyondDesktopOrRearmsAfterAbort() {
        var p=drag();
        assertTrue(p.sample(400,960,170));
        assertTrue(p.sample(470,1900,910));
        assertEquals(1920,p.x+p.width);
        assertEquals(1102,p.y+p.height);
        assertTrue(p.sample(500,20,192));
        assertEquals(0,p.x);
        assertFalse(p.sample(499,30,187));
        assertFalse(p.ready);
        assertFalse(p.sample(601,960,230));
        assertFalse(drag().sample(5200,960,250));
        assertFalse(drag().sample(400,Float.NaN,220));
        assertFalse(drag().sample(400,1300,32));
    }

    @Test public void matchLastSubmittedGripWithoutDiscardingRealLastTravel() {
        var p=drag();
        assertTrue(p.sample(394,1101,191));
        assertFalse(p.finish());
        p.submitted();
        assertTrue(p.sample(410,1100,187));
        assertTrue(p.finish());
        assertEquals(742,p.x);
        assertEquals(170,p.y);
        assertFalse(p.finish());
        p=drag();
        assertTrue(p.sample(394,1100,190));
        p.submitted();
        assertTrue(p.sample(410,1160,190));
        assertTrue(p.finish());
        assertEquals(801,p.x);
    }

    @Test public void returningFromCancelNeedsAnotherVisibleReadyFrame() {
        var p=drag();
        assertTrue(p.sample(394,1101,191));
        p.submitted();
        assertTrue(p.sample(412,1101,65));
        assertTrue(p.sample(435,1101,191));
        assertFalse(p.finish());
        p.submitted();
        assertTrue(p.finish());
    }

    @Test public void portraitAndUnavailableWorkspace() {
        var p=new BarPolicy.Pull(0,1200,1920,1.75f,0,49,1200,1822,600,24,14,10);
        assertTrue(p.sample(365,600,465));
        assertEquals(241,p.x); assertEquals(444,p.y);
        assertEquals(1033,p.height);
        assertFalse(new BarPolicy.Pull(0,1200,1920,1.75f,0,49,1200,900,600,24,14,10).arm(320));
    }

    @Test public void unrelatedAppearanceCannotTakeTheHold() {
        BarLaunch bar=new BarLaunch();
        Object transition=new Object();
        bar.sent(41,0,first,transition,true,100);
        assertNull(bar.take(3,0,new Object(),110));
        BarLaunch.Request req=bar.take(41,0,first,126);
        assertTrue(req.mini());
        assertSame(transition,req.transition());
        assertNull(bar.take(41,0,first,127));
    }

    @Test public void recycledTaskOrChangedProfileDropsPendingEntry() {
        BarLaunch bar=new BarLaunch();
        bar.sent(41,0,first,new Object(),true,100);
        assertNull(bar.take(41,0,new Object(),101));
        assertNull(bar.take(41,0,first,102));
        bar.sent(41,0,first,new Object(),false,120);
        assertNull(bar.take(41,10,first,121));
    }

    @Test public void noHoldOnMissingOrStaleTransition() {
        BarLaunch bar=new BarLaunch();
        bar.sent(41,0,first,null,true,100);
        assertNull(bar.take(41,0,first,105));
        for (int at:new int[]{99,1301}) {
            bar.sent(41,0,first,new Object(),true,100);
            assertNull(bar.take(41,0,first,at));
        }
        bar.sent(41,0,first,new Object(),false,100);
        assertFalse(bar.take(41,0,first,1300).mini());
    }

    @Test public void anchoredWithinStatusBarOnly() {
        assertTrue(BarPolicy.fits(1920,49,960,1.75f,false));
        assertTrue(BarPolicy.fits(1200,49,600,1.75f,false));
        assertFalse(BarPolicy.fits(1920,49,960,1.75f,true));
        assertFalse(BarPolicy.fits(1920,49,925,1.75f,false));
        assertFalse(BarPolicy.fits(1920,1200,960,1.75f,false));
        assertFalse(BarPolicy.fits(1920,0,960,1.75f,false));
        assertFalse(BarPolicy.fits(1920,49,960,Float.NaN,false));
    }

    @Test public void slopTimeAndAborting() {
        tap.begin(first,50,82,33);
        assertTrue(tap.accepts(first,550,85,37,5));
        assertFalse(tap.accepts(first,551,85,37,5));
        tap.begin(first,600,80,30);
        tap.cancel();
        assertFalse(tap.accepts(first,605,80,30,9));
        tap.begin(first,700,80,30);
        assertFalse(tap.accepts(first,699,80,30,9));
    }

    @Test public void slideDownAndBackIsNeverATap() {
        tap.begin(first,0,0,0);
        assertFalse(tap.accepts(first,16,0,21,20));
        assertFalse(tap.accepts(first,32,0,0,20));
        tap.begin(first,200,0,0);
        assertFalse(tap.accepts(first,220,Float.NaN,0,20));
    }

    @Test public void differentFocusedSessionCancelsThePress() {
        tap.begin(first,0,0,0);
        assertFalse(tap.accepts(new Object(),16,0,0,20));
        assertFalse(tap.accepts(first,32,0,0,20));
    }

    @Test public void splitSelectorTargetsAreBoundToTheFullscreenSource() {
        SplitTarget a=SplitTarget.fullscreen(42,first,true);
        assertFalse(a.matches(SplitTarget.fullscreen(42,new Object(),true)));
        assertFalse(a.matches(SplitTarget.fullscreen(42,first,false)));
        assertFalse(a.matches(SplitTarget.fullscreen(43,first,true)));
        assertTrue(a.matches(SplitTarget.fullscreen(42,first,true)));
        assertNull(SplitTarget.fullscreen(42,null,true));
        assertEquals(SplitTarget.Route.SELECT,a.route);
    }

    @Test public void transientMenuUnderTheBarAndNoCloseSlot() {
        SplitTarget a=SplitTarget.fullscreen(42,first,true);
        CaptionPlan p=CaptionPlan.fromBar(1920,1200,1.75f,49,a);
        assertTrue(p.fullscreen);
        assertEquals(60,p.top);
        assertEquals(504,p.width);
        assertEquals(708,p.left,0);
        assertEquals(119,p.height);
        assertSame(a,p.split);
        assertNull(p.instance);
        p=CaptionPlan.fromBar(1200,1920,1.75f,49,null);
        assertEquals(266,p.width);
        assertNull(p.split);
        assertFalse(CaptionPlan.fit(1920,1200,1.75f,a).fullscreen);
    }

    @Test public void limitedRoomMustNotShrinkOrMislabelActions() {
        SplitTarget a=SplitTarget.fullscreen(42,first,true);
        assertNull(CaptionPlan.fromBar(90,1200,1.75f,49,a));
        assertNull(CaptionPlan.fromBar(1200,100,1.75f,49,a));
        assertNull(CaptionPlan.fromBar(1200,1200,1.75f,0,a));
        assertNull(CaptionPlan.fromBar(1200,1200,Float.NaN,49,a));
        assertNull(CaptionPlan.fromBar(260,1200,1.75f,49,a).split);
    }
}
