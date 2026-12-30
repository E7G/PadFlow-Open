package dev.e7g.padflow;

import org.junit.Test;
import static org.junit.Assert.*;

public class OpenFocusTest {
    private final OpenFocus gate=new OpenFocus();
    private final Object a=new Object(),b=new Object();

    @Test public void tabOrderNeverSubstitutesForADeskOrAnotherDisplayTurn() {
        assertTrue(OpenFocus.tabOrder(1,21,0,0,1,1,false,false));
        assertFalse(OpenFocus.tabOrder(2,21,0,0,1,1,false,false));
        assertFalse(OpenFocus.tabOrder(1,-1,0,0,1,1,false,false));
        assertFalse(OpenFocus.tabOrder(1,21,0,10,1,1,false,false));
        assertFalse(OpenFocus.tabOrder(1,21,0,0,1,3,false,false));
        assertFalse(OpenFocus.tabOrder(1,21,0,0,1,1,false,true));
        assertFalse(OpenFocus.tabOrder(1,21,0,0,1,1,true,false));
    }

    private static OpenFocus.HomeTab parked() {
        var proof=new OpenFocus.HomeTab(7,0);
        proof.visible(7,0,0,1,5,false,false);
        return proof;
    }

    @Test public void visibleHomeIsNotNecessarilyFocused() {
        var proof=parked();
        assertFalse(proof.ready());
        proof.visible(1,0,0,2,1,false,true);
        assertFalse(proof.ready());
        proof.visible(27,0,0,2,1,true,true);
        assertTrue(proof.ready());
        proof.visible(8,0,0,1,1,false,false);
        assertFalse(proof.ready());
    }

    @Test public void homeOrderRequiresOneMatchingUnfocusedTab() {
        var proof=new OpenFocus.HomeTab(7,0);
        proof.visible(1,0,0,2,1,true,true);
        assertFalse(proof.ready());
        proof.visible(7,0,0,1,5,false,false);
        assertTrue(proof.ready());
        proof.visible(7,0,0,1,5,false,false);
        assertFalse(proof.ready());
        for (int i=0;i<3;i++) {
            var bad=new OpenFocus.HomeTab(7,0);
            bad.visible(7,0,0,i==0 ? 2 : 1,i==1 ? 1 : 5,i==2,false);
            bad.visible(1,0,0,2,1,true,true);
            assertFalse(bad.ready());
        }
    }

    @Test public void ambiguousOrForeignHomeCannotClaimATab() {
        for (int i=0;i<7;i++) {
            var proof=parked();
            proof.visible(1,i==0 ? 10 : 0,i==1 ? 1 : 0,i==2 ? 3 : 2,i==3 ? 5 : 1,true,i!=4);
            if (i==5) proof.visible(2,0,0,2,1,true,true);
            if (i==6) {
                proof.visible(2,0,0,2,1,false,true);
                proof.visible(3,0,0,2,1,false,true);
            }
            assertFalse(proof.ready());
        }
    }

    @Test public void restoreKeepsRadiusAndMatrixTogetherAcrossFocusFinish() {
        OpenFocus.Front f=new OpenFocus.Front(5,1,1878,244,112f/718,112f/888,223.31f);
        assertTrue(f.accept(a,false,20,1));
        f.submit(1410,169,.4f,.4f,0,80);
        assertEquals(32,f.radius*f.sx,.001f);
        f.submit(1159,156,1,1,0,32);
        assertTrue(f.accept(a,true,80,1));
        assertEquals(32,f.radius,0);
        for (float invalid:new float[]{-1,Float.NaN,Float.POSITIVE_INFINITY})
            assertFalse(new OpenFocus.Front(5,1,0,0,1,1,invalid).accept(a,false,30,1));
    }

    @Test public void frontTapPreservesBothAxesUntilItsOwnFinish() {
        OpenFocus.Front f=new OpenFocus.Front(5,1,1878,220,112f/633,112f/1057,223);
        assertFalse(f.accept(a,true,6,1));
        assertTrue(f.accept(a,false,7,1));
        assertNotEquals(f.sx,f.sy,0);
        assertFalse(f.accept(a,false,8,1));
        assertFalse(f.accept(b,true,9,1));
        f.submit(1732,200,148f/633,223f/1057,0,130);
        assertTrue(f.accept(a,true,10,1));
        assertEquals(1732,f.x,0);
        assertEquals(200,f.y,0);
        assertEquals(148f/633,f.sx,0);
        assertEquals(223f/1057,f.sy,0);
    }

    @Test public void focusChangeUsesOnlyTheLastSubmittedUniformTabClip() {
        OpenFocus.Front f=new OpenFocus.Front(5,1,1878,220,112f/718,112f/888,223);
        assertFalse(f.matchesReveal(740,888));
        f.submit(1874,215,.159f,.159f,740,200);
        assertTrue(f.matchesReveal(740,888));
        assertFalse(f.matchesReveal(739,888));
        assertFalse(f.matchesReveal(740,740));
        assertTrue(f.accept(a,false,35,1));
        f.submit(1863,203,.167f,.167f,790,187);
        assertFalse(f.matchesReveal(740,888));
        assertTrue(f.matchesReveal(790,888));
        assertTrue(f.accept(a,true,48,1));
        f.submit(1863,203,.167f,.15f,790,186);
        assertFalse(f.matchesReveal(790,888));
        f.submit(1833,174,.19f,.19f,0,165);
        assertFalse(f.matchesReveal(790,888));
        assertFalse(f.matchesReveal(0,888));
    }

    @Test public void onlyTheAcceptedChangeCanReplayTheSubmittedRevealHeight() {
        OpenFocus.Front f=new OpenFocus.Front(5,0,-70,429,112f/718,112f/888,223);
        float sx=114f/718;
        f.submit(-68,426,sx,sx,741,198);
        assertEquals(888,f.changeHeight(a,741,888));
        assertTrue(f.accept(a,false,35,0));
        assertEquals(888,f.changeHeight(b,741,888));
        assertEquals(888,f.changeHeight(null,741,888));
        assertEquals(888,f.changeHeight(a,0,888));
        assertEquals(888,f.changeHeight(a,790,888));
        assertEquals(741,f.changeHeight(a,741,888));
        assertEquals(118,Math.round(sx*f.changeHeight(a,741,888)));
        assertEquals(141,Math.round(sx*888));
        f.submit(-55,408,.18f,.18f,856,177);
        assertEquals(888,f.changeHeight(a,741,888));
        assertEquals(856,f.changeHeight(a,856,888));
        f.submit(21,347,.312f,.312f,0,103);
        assertEquals(888,f.changeHeight(a,856,888));
        assertTrue(f.accept(a,true,55,0));
    }

    @Test public void frontRejectsStaleOrRotatedPressAndBadTransform() {
        OpenFocus.Front f=new OpenFocus.Front(20,1,645,49,.88f,.88f,36);
        assertFalse(f.accept(null,false,21,1));
        assertFalse(f.accept(a,false,19,1));
        assertFalse(f.accept(a,false,21,0));
        assertFalse(f.accept(a,false,560,1));
        f.submit(0,0,0,1,0,32);
        assertFalse(f.accept(a,false,22,1));
        f.submit(0,Float.NaN,1,1,0,32);
        assertFalse(f.accept(a,false,23,1));
        f.submit(645,49,.88f,.88f,0,36);
        assertTrue(f.accept(a,false,24,1));
        assertFalse(f.accept(a,true,25,2));
        assertFalse(f.accept(a,true,560,1));
    }

    private SideLanding.Plan plan() {
        return new SideLanding.Plan(100,1,1920,1200,718,888,1159,b,0,601,156,718,888);
    }

    @Test public void recentPlacementRequiresTheSamePeerAndSameSidebarWrite() {
        var p=plan();
        assertTrue(OpenFocus.justPlaced(p,a,a,300,300,300,1159,156,718,888));
        assertTrue(OpenFocus.justPlaced(p,a,a,300,300,420,1159,156,718,888));
        assertFalse(OpenFocus.justPlaced(p,a,a,300,300,421,1159,156,718,888));
        assertFalse(OpenFocus.justPlaced(p,a,a,300,300,299,1159,156,718,888));
        assertFalse(OpenFocus.justPlaced(p,a,b,300,300,310,1159,156,718,888));
        assertFalse(OpenFocus.justPlaced(p,null,null,300,300,310,1159,156,718,888));
        assertFalse(OpenFocus.justPlaced(p,a,a,-1,-1,1,1159,156,718,888));
        assertFalse(OpenFocus.justPlaced(p,a,a,300,301,310,1159,156,718,888));
    }

    @Test public void noOrderHintIfTheIncomingRootMovedOrChangedSize() {
        assertFalse(OpenFocus.justPlaced(null,a,a,300,300,310,1159,156,718,888));
        assertFalse(OpenFocus.justPlaced(plan(),a,a,300,300,310,1158,156,718,888));
        assertFalse(OpenFocus.justPlaced(plan(),a,a,300,300,310,1159,157,718,888));
        assertFalse(OpenFocus.justPlaced(plan(),a,a,300,300,310,1159,156,717,888));
        assertFalse(OpenFocus.justPlaced(plan(),a,a,300,300,310,1159,156,718,889));
    }

    @Test public void snapshotBelongsToTheIncomingRootNotItsTaskNumber() {
        assertTrue(OpenFocus.confirmedRoot(plan(),a,7,a,7,0,0,true,true,true,1159,156,718,888));
        assertFalse(OpenFocus.confirmedRoot(plan(),a,7,b,7,0,0,true,true,true,1159,156,718,888));
        assertFalse(OpenFocus.confirmedRoot(plan(),a,7,a,8,0,0,true,true,true,1159,156,718,888));
        assertFalse(OpenFocus.confirmedRoot(plan(),null,7,null,7,0,0,true,true,true,1159,156,718,888));
        assertFalse(OpenFocus.confirmedRoot(null,a,7,a,7,0,0,true,true,true,1159,156,718,888));
    }

    @Test public void noSnapshotGrantForAnotherDisplayUserOrLayout() {
        assertFalse(OpenFocus.confirmedRoot(plan(),a,7,a,7,1,0,true,true,true,1159,156,718,888));
        assertFalse(OpenFocus.confirmedRoot(plan(),a,7,a,7,0,1,true,true,true,1159,156,718,888));
        assertFalse(OpenFocus.confirmedRoot(plan(),a,7,a,7,0,0,true,true,true,1158,156,718,888));
        assertFalse(OpenFocus.confirmedRoot(plan(),a,7,a,7,0,0,true,true,true,1159,156,718,887));
    }

    @Test public void incomingRootMustActuallyBeFocusedVisibleAndOrdinary() {
        assertFalse(OpenFocus.confirmedRoot(plan(),a,7,a,7,0,0,false,true,true,1159,156,718,888));
        assertFalse(OpenFocus.confirmedRoot(plan(),a,7,a,7,0,0,true,false,true,1159,156,718,888));
        assertFalse(OpenFocus.confirmedRoot(plan(),a,7,a,7,0,0,true,true,false,1159,156,718,888));
    }

    @Test public void coldOrderWriterNeverQueuesAHomeTapForLater() {
        var idle=new java.util.concurrent.SynchronousQueue<Runnable>();
        var calls=new java.util.ArrayList<Boolean>();
        OpenFocus.Dispatch job=new OpenFocus.Dispatch(calls::add);
        assertSame(job,job.offer(idle));
        assertEquals(java.util.List.of(false),calls);
        assertNull(idle.poll());
        job.run();
        job.finish();
        assertEquals(1,calls.size());
    }

    @Test public void acceptedHandoffStillBelongsToDownUntilClaimed() {
        var calls=new java.util.ArrayList<Boolean>();
        var receiver=new java.util.concurrent.atomic.AtomicReference<Runnable>();
        var idle=new java.util.concurrent.SynchronousQueue<Runnable>() {
            @Override public boolean offer(Runnable job) { return receiver.compareAndSet(null,job); }
        };
        var job=new OpenFocus.Dispatch(calls::add).offer(idle);
        assertTrue(calls.isEmpty());
        job.finish();
        receiver.get().run();
        assertEquals(java.util.List.of(false),calls);
        receiver.set(null);
        job=new OpenFocus.Dispatch(calls::add).offer(idle);
        receiver.get().run();
        job.finish();
        assertEquals(java.util.List.of(false,true),calls);
    }

    @Test public void shellRetakesOrderBeforeReturningDown() {
        var calls=new java.util.ArrayList<Boolean>();
        OpenFocus.Dispatch job=new OpenFocus.Dispatch(calls::add);
        job.finish();
        job.run();
        job.finish();
        assertEquals(java.util.List.of(false),calls);
    }

    @Test public void cancelDiscardsAnUnclaimedOrder() {
        OpenFocus.Dispatch job=new OpenFocus.Dispatch(worker->fail("stale order"));
        job.cancel();
        job.run();
        job.finish();
    }

    @Test public void failedOrderIsNotDispatchedTwice() {
        int[] calls={0};
        OpenFocus.Dispatch job=new OpenFocus.Dispatch(worker->{
            calls[0]++;
            throw new IllegalStateException("reply lost");
        });
        assertThrows(IllegalStateException.class,job::run);
        job.finish();
        job.run();
        assertEquals(1,calls[0]);
    }

    @Test public void finishingDownDoesNotWaitForAnInFlightOrder() throws Exception {
        var entered=new java.util.concurrent.CountDownLatch(1);
        var release=new java.util.concurrent.CountDownLatch(1);
        var calls=new java.util.concurrent.atomic.AtomicInteger();
        OpenFocus.Dispatch job=new OpenFocus.Dispatch(worker->{
            assertTrue(worker);
            calls.incrementAndGet();
            entered.countDown();
            try { assertTrue(release.await(3,java.util.concurrent.TimeUnit.SECONDS)); }
            catch (InterruptedException failure) { throw new AssertionError(failure); }
        });
        var work=new java.util.concurrent.FutureTask<Void>(job,null);
        new Thread(work).start();
        try {
            assertTrue(entered.await(2,java.util.concurrent.TimeUnit.SECONDS));
            job.finish();
            job.cancel();
            assertFalse(work.isDone());
        } finally { release.countDown(); }
        work.get(2,java.util.concurrent.TimeUnit.SECONDS);
        assertEquals(1,calls.get());
    }

    @Test public void aContentTapMayOnlyKeepTheSubmittedLandingOfThisPair() {
        assertTrue(OpenFocus.returned(a,a,plan(),0,1920,35,406,156,718,888));
        assertFalse(OpenFocus.returned(a,b,plan(),0,1920,35,406,156,718,888));
        assertFalse(OpenFocus.returned(a,a,null,0,1920,35,406,156,718,888));
        assertFalse(OpenFocus.returned(a,a,plan(),0,1920,35,411,156,718,888));
        assertFalse(OpenFocus.returned(a,a,plan(),0,1920,35,601,156,718,888));
        assertFalse(OpenFocus.returned(a,a,plan(),0,1920,35,406,156,720,888));
        assertFalse(OpenFocus.returned(a,a,plan(),0,1920,35,406,156,718,889));
    }

    @Test public void catchingRequiresTheOriginalPathAndARealClearance() {
        assertTrue(OpenFocus.catching(a,a,plan(),0,1920,35,441,156,718,888,406,156));
        assertFalse(OpenFocus.catching(a,b,plan(),0,1920,35,415,156,718,888,406,156));
        assertFalse(OpenFocus.catching(a,a,plan(),0,1920,35,441.1f,156,718,888,406,156));
        assertFalse(OpenFocus.catching(a,a,plan(),0,1920,35,405,156,718,888,406,156));
        assertFalse(OpenFocus.catching(a,a,plan(),0,1920,35,415,156,718,888,407,156));
        assertFalse(OpenFocus.catching(a,a,plan(),0,1920,35,415,156,718,888,406,157));
        var reverse=new SideLanding.Plan(100,1,1920,1200,718,888,43,b,0,601,156,718,888);
        assertTrue(OpenFocus.catching(a,a,reverse,0,1920,35,776,156,718,888,796,156));
        assertFalse(OpenFocus.catching(a,a,reverse,0,1920,35,760,156,718,888,796,156));
        assertFalse(OpenFocus.catching(a,a,reverse,0,1920,35,797,156,718,888,796,156));
    }

    @Test public void onlyClosingPickerCanUseOrderWithoutAnotherTransition() {
        assertTrue(OpenFocus.orderOnly(plan(),true,false,406,156,718,888));
        assertFalse(OpenFocus.orderOnly(plan(),false,false,406,156,718,888));
        assertFalse(OpenFocus.orderOnly(plan(),true,true,406,156,718,888));
        assertFalse(OpenFocus.orderOnly(null,true,false,406,156,718,888));
    }

    @Test public void neverUseOrderToResolveOverlapOrResize() {
        assertFalse(OpenFocus.orderOnly(plan(),true,false,601,156,718,888));
        assertFalse(OpenFocus.orderOnly(plan(),true,false,442,156,718,888));
        assertFalse(OpenFocus.orderOnly(plan(),true,false,406,157,718,888));
        assertFalse(OpenFocus.orderOnly(plan(),true,false,406,156,717,888));
        assertFalse(OpenFocus.orderOnly(plan(),true,false,406,156,718,889));
        assertFalse(OpenFocus.orderOnly(plan(),true,false,Float.NaN,156,718,888));
        var mirrored=new SideLanding.Plan(100,1,1920,1200,718,888,43,b,0,601,156,718,888);
        assertTrue(OpenFocus.orderOnly(mirrored,true,false,796,156,718,888));
        assertFalse(OpenFocus.orderOnly(mirrored,true,false,760,156,718,888));
        assertFalse(OpenFocus.orderOnly(mirrored,true,false,1203,156,718,888));
    }

    @Test public void resumedFocusIsSingleUseEvenAfterSubmission() {
        OpenFocus.Resume request=new OpenFocus.Resume(a,7,b);
        assertSame(b,request.take(a,7));
        assertNull(request.take(a,7));
    }

    @Test public void newRootCannotInheritOrReviveAResumedRequest() {
        OpenFocus.Resume request=new OpenFocus.Resume(a,7,b);
        assertNull(request.take(new Object(),7));
        assertNull(request.take(a,7));
        assertNull(new OpenFocus.Resume(a,7,b).take(a,8));
        assertNull(new OpenFocus.Resume(a,-1,b).take(a,-1));
        assertNull(new OpenFocus.Resume(null,7,b).take(null,7));
    }

    @Test public void shellFallbackNeverRequestsFocusAgain() {
        assertNull(new OpenFocus.Resume(a,7,null).take(a,7));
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

    @Test public void directFocusDuringOpenRequiresThePairedDestinationAndToken() {
        assertTrue(OpenFocus.parked(a,a,plan(),0,1920,35,406,156));
        assertFalse(OpenFocus.parked(a,b,plan(),0,1920,35,406,156));
        assertFalse(OpenFocus.parked(null,null,plan(),0,1920,35,406,156));
        assertFalse(OpenFocus.parked(a,a,null,0,1920,35,406,156));
        assertFalse(OpenFocus.parked(a,a,plan(),0,1920,35,406.5f,156));
        assertFalse(OpenFocus.parked(a,a,plan(),0,1920,35,406,157));
        assertFalse(OpenFocus.parked(a,a,plan(),0,1920,35,601,156));
        assertFalse(OpenFocus.parked(a,a,plan(),600,1920,35,406,156));
    }

    @Test public void queuedMovesPublishOnlyTheFreshestFirstContact() {
        var s=new OpenFocus.Start();
        assertFalse(s.first(30_000_000,3_000_000,60,400,160));
        assertFalse(s.take(31_000_000,12_000_000,true,false,396,162));
        assertFalse(s.take(32_000_000,32_000_001,true,false,395,162));
        assertFalse(s.take(32_000_000,29_000_000,true,true,395,162));
        assertTrue(s.take(32_000_000,29_000_000,true,false,394,163));
        assertFalse(s.take(34_000_000,33_000_000,true,false,392,164));
    }

    @Test public void pulseRetiresBacklogEvenAtIdenticalPosition() {
        var s=new OpenFocus.Start();
        assertFalse(s.first(20_000_000,0,59.94f,400,160));
        s.sent(26_000_000,400,160);
        assertFalse(s.take(33_000_000,32_000_000,true,false,396,161));
        assertTrue(s.take(38_000_000,37_000_000,true,false,394,163));
    }

    @Test public void movingPulsesDoNotLoseTheNextTranslationToAnEarlyBridge() {
        var s=new OpenFocus.Start();
        s.first(42_115_000,42_000_000,60,400,160);
        s.sent(80_753_000,392,162,true);
        s.sent(97_791_000,388,164,true);
        s.sent(113_726_000,384,166,true);
        assertFalse(s.take(130_170_000,129_596_000,true,false,380,168));
        assertTrue(s.yielded());
        assertTrue(s.due(131_000_000,380,168));
        // A scale-only paint cannot renew the hold or consume the budget.
        s.sent(131_000_000,384,166,true);
        assertTrue(s.take(133_726_000,true,false,379,168));
        assertFalse(s.yielded());
    }

    @Test public void compressedCallbacksCanStillBeConsecutiveFrames() {
        // Measured apply times with two regular 60 Hz ticks supplied.
        var s=new OpenFocus.Start();
        s.first(52_719_000,52_000_000,60,400,160);
        s.sent(81_625_000,392,164,true,74_000_000);
        s.sent(91_341_000,389,165,true,90_666_667);
        assertFalse(s.take(106_458_000,true,false,385,167));
        assertTrue(s.yieldedToFrame());
        assertTrue(s.due(107_000_000,385,167));
        // A scale-only paint must not postpone recovery.
        s.sent(108_000_000,389,165,true,107_333_334);
        assertTrue(s.take(110_666_667,true,false,384,168));
        assertFalse(s.yieldedToFrame());
        assertTrue(s.take(122_666_667,true,false,382,170));
    }

    @Test public void missingExpiredAndDuplicateFramesDoNotCreateCadence() {
        for (long[] ticks:new long[][]{{-1,30},{12,-1},{20,20},{20,19},{8,30},
                {13,31},{9,30},{4,20},{18,29},{18,40}}) {
            var s=new OpenFocus.Start();
            s.first(0,0,60,400,160);
            s.sent(21_000_000,397,162,true,ticks[0]*1_000_000);
            s.sent(30_000_000,394,164,true,ticks[1]*1_000_000);
            assertTrue(s.take(44_000_000,true,false,390,166));
            assertFalse(s.yielded());
        }
    }

    @Test public void compressedFramesDoNotSurviveCancelOrImmediateMotion() {
        for (boolean cancel:new boolean[]{true,false}) {
            var s=new OpenFocus.Start();
            s.first(0,0,60,400,160);
            s.sent(21_000_000,396,162,true,12_000_000);
            s.sent(30_000_000,393,163,true,28_000_000);
            assertFalse(s.take(44_000_000,true,false,390,164));
            assertTrue(s.yieldedToFrame());
            if (cancel) {
                s.clear();
                s.first(45_000_000,45_000_000,60,400,160);
            } else s.sent(45_000_000,390,164);
            assertFalse(s.yielded());
            assertTrue(s.take(58_000_000,true,false,387,165));
        }
    }

    @Test public void cadenceRequiresDistinctPairedFrameMovesAndResets() {
        for (long gap:new long[]{11_999_999,12_000_000,20_000_000,20_000_001}) {
            var s=new OpenFocus.Start();
            s.first(0,0,60,0,0);
            s.sent(10_000_000,2,0,true);
            s.sent(10_000_000+gap,4,0,true);
            boolean steady=gap>=12_000_000 && gap<=20_000_000;
            assertEquals(!steady,s.take(24_000_000+gap,true,false,6,0));
            assertEquals(steady,s.yielded());
            s.clear();
            assertFalse(s.yielded());
            s.first(0,0,60,0,0);
            s.sent(10_000_000,1,1,true);
            s.sent(26_000_000,1,1,true);
            assertTrue(s.take(29_000_000,true,false,2,2));
        }
    }

    @Test public void unscheduledOrStaleMovesNeverClaimTheFrame() {
        var s=new OpenFocus.Start();
        s.first(0,0,60,0,0);
        s.sent(8_000_000,2,0,true);
        s.sent(24_000_000,4,0,true);
        assertFalse(s.take(39_000_000,false,false,6,0));
        assertFalse(s.yielded());
        assertFalse(s.take(40_000_000,30_000_000,true,false,6,0));
        assertFalse(s.yielded());
        s.sent(41_000_000,7,0,false);
        assertTrue(s.take(54_000_000,true,false,9,0));
    }

    @Test public void oneFreshMoveCanFollowTheFirstTranslationDespiteScaleOnlyPaint() {
        var s=new OpenFocus.Start();
        assertTrue(s.first(41_485_000,41_000_000,60,400,160));
        s.firstApplied(41_816_000);
        s.sent(44_050_000,400,160);
        assertTrue(s.take(50_579_000,49_000_000,false,false,397,161));
        assertTrue(s.early());
        assertFalse(s.take(58_600_000,true,false,394,162));
        assertTrue(s.take(62_579_000,true,false,393,163));
        assertFalse(s.early());
        assertFalse(s.take(80_000_000,true,false,390,164));
    }

    @Test public void earlyMoveStillNeedsTimeDistanceAndAnUnclaimedPulse() {
        var s=new OpenFocus.Start();
        s.first(0,0,60,400,160);
        s.firstApplied(1_000_000);
        assertFalse(s.take(6_999_999,true,false,398,160));
        assertFalse(s.take(7_000_000,true,true,398,160));
        assertFalse(s.take(7_000_000,true,false,399,161));
        assertFalse(s.take(9_000_000,0,true,false,398,160));
        assertTrue(s.take(9_000_000,8_000_000,true,false,398,160));
        assertTrue(s.early());
    }

    @Test public void firstApplyCannotCrossGesturesOrARealTranslation() {
        var s=new OpenFocus.Start();
        s.first(0,0,60,400,160);
        s.firstApplied(300_000);
        s.clear();
        assertFalse(s.take(8_000_000,true,false,397,161));
        s.first(10_000_000,10_000_000,60,400,160);
        assertFalse(s.take(18_000_000,true,false,397,161));
        s.first(20_000_000,20_000_000,60,400,160);
        s.firstApplied(20_500_000);
        s.sent(21_000_000,396,161);
        assertFalse(s.take(28_000_000,true,false,392,163));
    }

    @Test public void onlyTheFreshSixtyHzStartMayFollowEarly() {
        var s=new OpenFocus.Start();
        assertFalse(s.first(10_000_000,0,60,0,0));
        s.firstApplied(11_000_000);
        assertTrue(s.take(12_000_000,true,false,10,1));
        assertFalse(s.take(19_000_000,true,false,14,2));
        s.first(0,0,120,0,0);
        s.firstApplied(1);
        assertFalse(s.take(8_000_000,true,false,4,2));
        s.first(0,0,60,0,0);
        s.firstApplied(1);
        assertFalse(s.take(12_000_000,false,false,4,2));
        assertTrue(s.take(12_000_000,true,false,4,2));
        assertFalse(s.early());
    }

    @Test public void pairedCorrectionsAreSpacedBoundedAndNeverStealALatch() {
        var s=new OpenFocus.Start();
        assertTrue(s.first(8_000_000,0,60,400,160));
        assertFalse(s.take(19_999_999,19_000_000,true,false,398,161));
        assertFalse(s.take(20_000_000,10_000_000,true,false,397,162));
        assertFalse(s.take(20_000_000,19_000_000,true,true,397,162));
        assertTrue(s.take(20_000_000,19_000_000,true,false,397,162));
        assertFalse(s.take(28_000_000,27_000_000,true,false,394,163));
        assertTrue(s.take(32_000_000,31_000_000,true,false,393,163));
        assertFalse(s.take(50_000_000,49_000_000,true,false,390,165));
    }

    @Test public void cancelledAndUnsupportedRefreshDoNotUsePairedTiming() {
        var s=new OpenFocus.Start();
        assertFalse(s.first(20_000_000,0,60,400,160));
        s.clear();
        assertFalse(s.take(22_000_000,21_000_000,true,false,395,161));
        for (float rate:new float[]{Float.NaN,0,50,90,120}) {
            assertTrue(s.first(20_000_000,0,rate,400,160));
            assertFalse(s.take(33_000_000,32_000_000,true,false,396,161));
            assertTrue(s.take(38_000_000,37_000_000,true,false,395,162));
            assertFalse(s.active());
        }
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

    @Test public void finalBridgePreservesVsyncClockWithoutGrantingMoreBridges() {
        var s=new OpenFocus.Start();
        assertTrue(s.first(0,0,60,20,20));
        assertTrue(s.take(12_000_000,true,false,16,20));
        assertTrue(s.take(24_000_000,true,false,12,20));
        assertFalse(s.take(36_000_000,true,false,8,20));
        assertTrue(s.liftOnly(36_000_000,12,20));
        assertTrue(s.due(36_000_000,8,20));
        s.sent(36_000_000,8,20);
        assertFalse(s.due(47_999_999,7,20));
        assertTrue(s.due(48_000_000,7,20));
        assertFalse(s.take(60_000_000,true,false,4,20));
        assertFalse(s.due(100_000_000,4,20));
        assertFalse(s.active());
    }

    @Test public void onlyPendingMotionCanSkipLateSampling() {
        var s=new OpenFocus.Start();
        for (float hz:new float[]{58,62,90,120,Float.NaN}) {
            s.first(0,0,hz,0,0);
            assertFalse(s.due(26_000_000,0,2));
        }
        assertFalse(s.first(10_000_000,0,60,0,0));
        assertFalse(s.due(24_000_000,0,2));
        s.sent(25_000_000,0,2);
        assertFalse(s.due(40_000_000,0,2));
        assertTrue(s.due(40_000_000,0,3));
        s.clear();
        assertFalse(s.due(41_000_000,0,4));
    }

    @Test public void invalidPoseOrReversedClockRetiresPairedSampling() {
        var s=new OpenFocus.Start();
        s.first(5,5,60,1,1);
        assertFalse(s.due(4,2,1));
        assertFalse(s.active());
        s.first(5,5,60,1,1);
        assertFalse(s.due(16_000_000,Float.NaN,1));
        assertFalse(s.active());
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

    @Test public void combineOnlyRecentlySubmittedStationaryPivotAtSixtyHz() {
        OpenFocus.Start start=new OpenFocus.Start();
        for (float hz:new float[]{30,58,62,90,120,Float.NaN}) {
            assertTrue(start.first(0,0,hz,10,20));
            assertFalse(start.liftOnly(1,10,20));
        }
        assertTrue(start.first(0,0,60,10,20));
        assertTrue(start.liftOnly(19_999_999,10,20));
        assertFalse(start.liftOnly(19_999_999,10.01f,20));
        assertFalse(start.liftOnly(19_999_999,10,20.01f));
        start.sent(19_999_999,10,20);
        assertFalse(start.liftOnly(20_000_000,10,20));
        assertTrue(start.changed(11,20));
        start.sent(21_000_000,11,20);
        assertFalse(start.changed(11,20));
        assertTrue(start.liftOnly(22_000_000,11,20));
        start.clear();
        assertFalse(start.liftOnly(23_000_000,11,20));
    }

    @Test public void noLiftWindowForQueuedSlopOrOutsideTheLaunch() {
        OpenFocus.Start start=new OpenFocus.Start();
        assertFalse(start.first(9_000_000,0,60,0,0));
        assertFalse(start.liftOnly(10_000_000,0,0));
        start.sent(13_000_000,0,0);
        assertTrue(start.liftOnly(14_000_000,0,0));
        start.sent(102_000_000,1,0);
        assertFalse(start.liftOnly(109_000_000,1,0));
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
