package dev.e7g.padflow;

import org.junit.Test;
import static org.junit.Assert.*;

public class OpenFocusTest {
    private final OpenFocus gate=new OpenFocus();
    private final Object a=new Object(),b=new Object();

    private SideLanding.Plan plan() {
        return new SideLanding.Plan(100,1,1920,1200,718,888,1159,b,0,601,156,718,888);
    }

    @Test public void focusPairRequiresDistinctRootsInOneVisibleLayout() {
        for (int rotation=0;rotation<4;rotation++)
            assertTrue(OpenFocus.directPair(2,3,4,10,10,rotation,rotation,rotation,false,false));
        for (int n:new int[]{0,1,3,4})
            assertFalse(OpenFocus.directPair(n,3,4,10,10,1,1,1,false,false));
        assertFalse(OpenFocus.directPair(2,3,3,10,10,1,1,1,false,false));
        assertFalse(OpenFocus.directPair(2,-1,4,10,10,1,1,1,false,false));
        assertFalse(OpenFocus.directPair(2,3,-1,10,10,1,1,1,false,false));
        assertFalse(OpenFocus.directPair(2,3,4,10,0,1,1,1,false,false));
        assertFalse(OpenFocus.directPair(2,3,4,-1,-1,1,1,1,false,false));
    }

    @Test public void changingOrientationAndManagedTasksKeepDesktopRouting() {
        assertFalse(OpenFocus.directPair(2,3,4,0,0,1,0,1,false,false));
        assertFalse(OpenFocus.directPair(2,3,4,0,0,1,1,0,false,false));
        assertFalse(OpenFocus.directPair(2,3,4,0,0,-1,-1,-1,false,false));
        assertFalse(OpenFocus.directPair(2,3,4,0,0,4,4,4,false,false));
        assertFalse(OpenFocus.directPair(2,3,4,0,0,1,1,1,true,false));
        assertFalse(OpenFocus.directPair(2,3,4,0,0,1,1,1,false,true));
    }

    @Test public void onlyOneOverdueUnlatchedMoveCanBridgeTheLift() {
        OpenFocus.Start start=new OpenFocus.Start();
        assertFalse(start.take(20_000_000,true,false,5,7));
        start.begin(0,1,2);
        assertFalse(start.take(17_999_999,true,false,3,2));
        start.sent(17_000_000,3,2);
        assertFalse(start.take(34_999_999,true,false,6,2));
        assertFalse(start.take(35_000_000,false,false,6,2));
        assertFalse(start.take(35_000_001,true,true,6,2));
        assertTrue(start.take(35_000_002,true,false,6,2));
        start.sent(36_000_000,7,2);
        assertFalse(start.take(60_000_000,true,false,9,2));
    }

    @Test public void sizeOnlyPaintDoesNotResetTranslationClock() {
        OpenFocus.Start start=new OpenFocus.Start();
        start.begin(0,400,156);
        start.sent(13_000_000,400,156);
        assertFalse(start.take(18_000_000,true,false,400,156));
        assertFalse(start.take(18_000_001,true,false,400.5f,156.5f));
        assertTrue(start.take(18_000_002,true,false,400,157));
        assertFalse(start.active());
    }

    @Test public void lateCancelledOrReversedClockCannotRestartLift() {
        OpenFocus.Start start=new OpenFocus.Start();
        start.begin(0,1,1);
        start.sent(70_000_000,2,2);
        assertFalse(start.take(100_000_000,true,false,8,8));
        start.begin(40,1,1);
        assertFalse(start.take(39,true,false,8,8));
        assertFalse(start.active());
        start.begin(60,1,1);
        start.clear();
        assertFalse(start.take(20_000_000,true,false,8,8));
        start.begin(0,1,1);
        assertFalse(start.take(20_000_000,true,false,Float.NaN,1));
        assertFalse(start.active());
    }

    @Test public void firstStepRequiresChangedFiniteUnscaledPoseAndFreshGrab() {
        for (Object token:new Object[]{null,a}) {
            OpenFocus.Grab g=new OpenFocus.Grab(token,plan(),200,420,156);
            assertFalse(g.canTranslate(199,400,160));
            assertFalse(g.canTranslate(200,420,156));
            assertFalse(g.canTranslate(201,Float.NaN,160));
            assertFalse(g.canTranslate(201,400,Float.POSITIVE_INFINITY));
            assertTrue(g.canTranslate(202,420,157));
            assertTrue(g.canTranslate(739,400,156));
            assertFalse(g.canTranslate(740,400,156));
            g.submitted(400,156,1,1);
            assertFalse(g.canTranslate(210,400,156));
            g.submitted(400,156,1.01f,1);
            assertFalse(g.canTranslate(211,399,158));
            g.submitted(400,156,1,1.01f);
            assertFalse(g.canTranslate(212,399,158));
        }
    }

    @Test public void pendingNotificationCanCompleteItsFocusRequestOnlyOnce() {
        OpenFocus.Grab g=new OpenFocus.Grab(a,plan(),200,420,156);
        assertFalse(g.takeFront(210));
        assertTrue(g.deferFront(250));
        assertTrue(g.takeFront(310));
        assertFalse(g.takeFront(311));
        assertFalse(g.deferFront(320));
        assertFalse(new OpenFocus.Grab(null,plan(),200,420,156).deferFront(201));
    }

    @Test public void lateTransfersAndStationaryHoldsDoNotReorder() {
        OpenFocus.Grab g=new OpenFocus.Grab(a,plan(),200,420,156);
        assertFalse(g.deferFront(199));
        assertFalse(g.deferFront(441));
        assertFalse(g.takeFront(450));
        g=new OpenFocus.Grab(a,plan(),200,420,156);
        assertTrue(g.deferFront(440));
        assertFalse(g.takeFront(521));
        assertFalse(g.takeFront(522));
    }

    @Test public void openingFocusRequiresSameTaskUserDisplayPoseAndBounds() {
        OpenFocus.Grab g=new OpenFocus.Grab(a,plan(),200,420,156);
        assertTrue(g.accepts(a,0,1,1159,156,718,888));
        assertFalse(g.accepts(b,0,1,1159,156,718,888));
        assertFalse(g.accepts(a,1,1,1159,156,718,888));
        assertFalse(g.accepts(a,0,0,1159,156,718,888));
        assertFalse(g.accepts(a,0,1,1158,156,718,888));
    }

    @Test public void grabbedPoseTracksOnlySubmittedFramesForMatchingOpen() {
        SideLanding.Plan pending=plan();
        OpenFocus.Grab g=new OpenFocus.Grab(a,pending,200,420,156);
        assertFalse(g.matches(b));
        assertTrue(g.matches(a));
        assertSame(pending,g.plan);
        assertEquals(420,g.x,0);
        assertEquals(1,g.sx,0);
        g.submitted(399,162,1.02f,1.03f);
        assertEquals(399,g.x,0);
        assertEquals(162,g.y,0);
        assertEquals(1.02f,g.sx,0);
        assertEquals(1.03f,g.sy,0);
    }

    @Test public void confirmedSlideKeepsGeometryButNoOpenIdentity() {
        SideLanding.Plan pending=plan();
        OpenFocus.Grab g=new OpenFocus.Grab(null,pending,320,407,156);
        assertFalse(g.matches(null));
        assertFalse(g.matches(a));
        assertSame(pending,g.plan);
        assertTrue(g.plan.current(b,0,1,350,601,156,718,888));
        assertFalse(g.plan.current(b,0,1,350,406,156,718,888));
        assertEquals(407,g.x,0);
    }

    @Test public void submittingFramesDoesNotRenewTheGrabDeadline() {
        OpenFocus.Grab g=new OpenFocus.Grab(a,plan(),200,420,156);
        assertFalse(g.fresh(199));
        assertTrue(g.fresh(200));
        assertTrue(g.fresh(739));
        g.submitted(400,160,1,1);
        assertFalse(g.fresh(740));
    }

    @Test public void aLateFocusClaimBelongsToTheExactOpenOnly() {
        SideLanding.Plan pending=plan();
        assertTrue(gate.awaitPreview(a,b,100,310,false,true,pending));
        assertFalse(gate.take(a,b,322,false,false));
        gate.retire(plan());
        assertSame(pending,gate.preview());
        assertTrue(gate.take(a,b,355,true,false));
        assertNull(gate.preview());
        assertFalse(gate.take(a,b,356,true,false));
    }

    @Test public void regrabOrExpiryCannotReplayADeferredSlide() {
        SideLanding.Plan pending=plan();
        assertTrue(gate.awaitPreview(a,b,100,310,true,true,pending));
        gate.retire(pending);
        assertNull(gate.preview());
        assertFalse(gate.take(a,b,344,true,false));
        assertTrue(gate.awaitPreview(a,b,100,310,false,true,pending));
        assertFalse(gate.take(a,b,811,true,false));
        assertNull(gate.preview());
        assertFalse(gate.awaitPreview(a,b,100,310,true,false,pending));
        assertFalse(gate.awaitPreview(a,a,100,310,false,true,pending));
    }

    @Test public void normalFocusRequestNeverInheritsAnOldPreview() {
        assertTrue(gate.awaitPreview(a,b,100,310,false,true,plan()));
        gate.await(a,b,200,400,false,true);
        assertNull(gate.preview());
        assertTrue(gate.take(a,b,420,true,false));
    }

    @Test public void coldPickerFirstLosesOldFocusThenAcquiresNewFocus() {
        gate.await(a,b,0,390,false,true);
        assertTrue(gate.isFront(a));
        assertFalse(gate.take(a,b,400,false,false));
        assertTrue(gate.take(a,b,554,true,false));
        assertFalse(gate.take(a,b,555,true,false));
    }

    @Test public void eitherOrderButNeverReverseFocusOnATap() {
        gate.await(a,b,10,330,false,true);
        assertFalse(gate.take(a,b,400,true,true));
        assertTrue(gate.take(a,b,420,true,false));
        gate.await(a,b,10,330,true,true);
        assertFalse(gate.take(a,b,340,false,false));
        assertFalse(gate.take(a,b,350,true,false));
        gate.await(a,b,10,330,false,false);
        assertFalse(gate.take(a,b,340,false,true));
        assertFalse(gate.take(a,b,350,true,false));
    }

    @Test public void duplicatesNeverExtendEitherDeadline() {
        gate.await(a,b,100,300,false,true);
        assertFalse(gate.take(a,b,790,false,true));
        assertFalse(gate.take(a,b,801,true,false));
        assertFalse(gate.waiting());
        gate.await(a,b,100,1160,false,true);
        assertFalse(gate.take(a,b,1301,true,false));
        gate.await(a,b,100,800,false,true);
        assertTrue(gate.take(a,b,1300,true,false));
    }

    @Test public void expiredOrWarmOpenIsNeverArmed() {
        gate.await(a,b,0,1200,false,true);
        assertFalse(gate.waiting());
        gate.await(a,b,0,300,true,false);
        assertFalse(gate.waiting());
        gate.await(a,a,0,300,false,false);
        assertFalse(gate.waiting());
    }

    @Test public void windowReplacementAndCancellationInvalidateBothSides() {
        gate.await(a,b,0,200,false,true);
        assertFalse(gate.take(a,new Object(),250,true,false));
        assertFalse(gate.take(a,b,260,true,false));
        gate.await(a,b,0,200,false,true);
        assertFalse(gate.take(new Object(),b,250,true,false));
        assertFalse(gate.waiting());
        gate.await(a,b,0,200,false,true);
        gate.cancel();
        assertFalse(gate.take(a,b,230,true,false));
    }

    @Test public void delayedFocusCanPlaceTheRealProjectedPairExactlyOnce() {
        EdgeSlots slots=new EdgeSlots();
        Motion front=new Motion(1.75f,slots),peer=new Motion(1.75f,slots);
        peer.sync(0,49,1920,1102,718,888,601,156,1920,1200);
        front.sync(0,49,1920,1102,633,1057,644,96,1920,1200);
        slots.show(peer,true);
        slots.show(front,false);
        slots.openFocus.await(a,b,10,390,false,true);
        assertFalse(slots.openFocus.take(a,b,402,false,false));
        assertFalse(front.animating() || peer.animating());
        slots.show(front,true);
        assertTrue(slots.openFocus.take(a,b,555,true,false));
        assertTrue(slots.avoidNewWindow(front,peer,555000000L));
        front.step(Long.MAX_VALUE); peer.step(Long.MAX_VALUE);
        assertEquals(536,front.x,.01);
        assertEquals(1202,peer.x,.01);
        assertEquals(35,peer.x-front.x-Math.round(front.finalWidth()),.01);
        assertFalse(slots.openFocus.take(a,b,600,true,false));
    }
}
