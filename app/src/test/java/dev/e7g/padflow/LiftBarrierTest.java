package dev.e7g.padflow;

import org.junit.Test;
import static dev.e7g.padflow.LiftBarrier.State.*;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class LiftBarrierTest {
    @Test public void coldReturnRequiresBothReceiptsAndTheSameOwner() {
        Object owner=new Object(),card=new Object(),entry=new Object();
        for (int age:new int[]{-1,0,19,40,41}) for (int i=0;i<10;i++) {
            LiftBarrier.Dispatch receipt=new LiftBarrier.Dispatch(i==1?-1:45,7,100,
                    i==2?null:owner,i==3?null:card,i==4?null:entry);
            Object accepted=receipt.take(i==5?46:45,i==6?8:7,100+age,
                    i==7?card:owner,i==8?owner:card,i!=9,true);
            assertTrue((i==0 && age>=0 && age<=40) ? accepted==entry : accepted==null);
            assertTrue(receipt.take(45,7,102,owner,card,true,true)==null);
        }
        LiftBarrier.Dispatch missing=new LiftBarrier.Dispatch(45,7,100,owner,card,entry);
        assertTrue(missing.take(45,7,101,owner,card,true,false)==null);
        assertTrue(missing.take(45,7,102,owner,card,true,true)==null);
    }

    @Test public void hostReceiptOrFallbackNeverBoth() {
        for (int age:new int[]{0,20,LiftBarrier.Transfer.WAIT,150}) {
            LiftBarrier.Transfer job=new LiftBarrier.Transfer(45,7,100);
            assertTrue(job.take(45,7,100+age));
            assertFalse(job.take(45,7,100+age));
            assertFalse(job.take(45,7,101+age));
        }
    }

    @Test public void releasedOrReboundOwnerCannotPublishAnOldResult() {
        for (int i=0;i<5;i++) {
            LiftBarrier.Transfer job=new LiftBarrier.Transfer(i==0?-1:45,7,90);
            assertFalse(job.take(i==1?46:45,i==2?8:7,i==3?241:i==4?89:125));
            assertFalse(job.take(45,7,130));
        }
    }

    @Test public void captureRequiresTheSameSoleRunningTask() {
        assertTrue(LiftBarrier.Transfer.single(73,new int[]{73},false));
        assertFalse(LiftBarrier.Transfer.single(73,new int[]{73},true));
        assertFalse(LiftBarrier.Transfer.single(73,new int[]{74},false));
        assertFalse(LiftBarrier.Transfer.single(-1,new int[]{-1},false));
        assertFalse(LiftBarrier.Transfer.single(73,null,false));
        assertFalse(LiftBarrier.Transfer.single(73,new int[0],false));
        assertFalse(LiftBarrier.Transfer.single(73,new int[]{73,74},false));
        assertFalse(LiftBarrier.Transfer.single(73,new int[]{73,73},false));
    }

    @Test public void onlyWaitForAnOutstandingSingleCapture() {
        for (int mask=0;mask<8;mask++) assertEquals(mask==1,
                LiftBarrier.Transfer.waiting((mask&1)!=0,(mask&2)!=0,(mask&4)!=0));
    }

    @Test public void onlySecondHostDrawMayUseTheCommitOnce() {
        Object frame=new Object();
        for (boolean early:new boolean[]{true,false}) {
            LiftBarrier.Draw proof=new LiftBarrier.Draw(100);
            if (early) proof.run();
            assertFalse(proof.credit(frame,2,130));
            if (!early) proof.run();
            assertTrue(proof.credit(frame,1,150));
            assertFalse(proof.credit(frame,1,155));
        }
    }

    @Test public void rejectLostLateOrReplacedDraw() {
        Object frame=new Object();
        for (int i=0;i<8;i++) {
            LiftBarrier.Draw proof=new LiftBarrier.Draw(100);
            assertFalse(proof.credit(frame,i==0?1:2,i==1?99:120));
            if (i!=2) proof.run();
            assertFalse(proof.credit(i==3?new Object():frame,i==4?0:i==5?2:1,
                    i==6?251:i==7?99:150));
            proof.run();
            assertFalse(proof.credit(frame,1,170));
        }
    }

    @Test public void staleCommitCannotConfirmNewCover() {
        LiftBarrier.Draw first=new LiftBarrier.Draw(50),next=new LiftBarrier.Draw(100);
        Object frame=new Object();
        assertFalse(next.credit(frame,2,115));
        first.run();
        assertFalse(next.credit(frame,1,129));
    }

    private DockLaunch coldLaunch() {
        return new DockLaunch(42,0,1200,1920,1.75f,241,443,718,1033,0,330);
    }

    @Test public void coldLayoutCanChangeOnceMoreOnlyAfterCoveredSubmission() {
        LiftBarrier.SerialLayout s=new LiftBarrier.SerialLayout(42,158,7);
        assertTrue(s.take(42,7,272,false,false));
        DockLaunch launch=coldLaunch();
        s.submit(launch);
        assertTrue(s.submitted()==launch);
        assertTrue(s.take(42,7,338,false,true));
        s.submit(coldLaunch());
        assertTrue(s.submitted()==launch);
        assertFalse(s.take(42,7,339,false,true));
    }

    @Test public void coldLayoutCannotBorrowASecondPassFromAnotherSelectionOrExtendItsDeadline() {
        for (int i=0;i<7;i++) {
            LiftBarrier.SerialLayout s=new LiftBarrier.SerialLayout(42,158,7);
            assertTrue(s.take(42,7,272,false,false));
            if (i==5) s.submit(new DockLaunch(43,0,1200,1920,1.75f,241,443,718,1033,0,330));
            else if (i!=6) s.submit(coldLaunch());
            assertFalse(s.take(i==0?43:42,i==1?8:7,i==2?399:338,i==3,i!=4));
            assertFalse(s.take(42,7,338,false,true));
        }
    }

    @Test public void coldSecondPreRequestReflowKeepsThePreparedPhaseSeparate() {
        LiftBarrier.SerialLayout s=new LiftBarrier.SerialLayout(42,151,7);
        assertTrue(s.take(42,7,253,false,false));
        assertTrue(s.takePrepared(42,7,320,false));
        assertFalse(s.takePrepared(42,7,321,false));
        assertFalse(s.take(42,7,322,false,false));
        s.submit(coldLaunch());
        assertFalse(s.takePrepared(42,7,340,false));
        assertTrue(s.take(42,7,341,false,true));
        assertFalse(s.take(42,7,342,false,true));
    }

    @Test public void inputPreparationCannotExtendTheSerialDeadlineOrReplaceOwnership() {
        for (int i=0;i<5;i++) {
            LiftBarrier.SerialLayout s=new LiftBarrier.SerialLayout(42,151,7);
            assertFalse(s.takePrepared(i==0?43:42,i==1?8:7,i==2?392:i==3?150:320,i==4));
            assertFalse(s.takePrepared(42,7,320,false));
            assertFalse(s.take(42,7,320,false,false));
        }
        LiftBarrier.SerialLayout atLimit=new LiftBarrier.SerialLayout(42,151,7);
        assertTrue(atLimit.takePrepared(42,7,391,false));
        assertFalse(atLimit.take(42,7,391,false,false));
        atLimit.submit(coldLaunch());
        assertFalse(atLimit.take(42,7,392,false,true));
    }

    @Test public void serialGapRequiresOriginalControllerTaskAndUnexpiredAttempt() {
        Object owner=new Object();
        assertTrue(LiftBarrier.serialGap(120,360,3,3,owner,owner,8,8));
        assertFalse(LiftBarrier.serialGap(120,361,3,3,owner,owner,8,8));
        assertFalse(LiftBarrier.serialGap(120,119,3,3,owner,owner,8,8));
        assertFalse(LiftBarrier.serialGap(-1,100,3,3,owner,owner,8,8));
        assertFalse(LiftBarrier.serialGap(120,230,3,4,owner,owner,8,8));
        assertFalse(LiftBarrier.serialGap(120,230,3,3,owner,new Object(),8,8));
        assertFalse(LiftBarrier.serialGap(120,230,3,3,null,null,8,8));
        assertFalse(LiftBarrier.serialGap(120,230,3,3,owner,owner,8,9));
    }

    @Test public void serialRecheckCannotRefreshTheLeaseOrReplaceAnOwner() {
        assertEquals(550,LiftBarrier.remaining(72,72,100,100,false));
        assertEquals(469,LiftBarrier.remaining(72,72,100,181,false));
        assertEquals(310,LiftBarrier.remaining(72,72,100,340,false));
        assertEquals(0,LiftBarrier.remaining(72,72,100,341,false));
        assertEquals(0,LiftBarrier.remaining(72,72,100,99,false));
        assertEquals(0,LiftBarrier.remaining(72,72,100,181,true));
        assertEquals(0,LiftBarrier.remaining(71,72,100,181,false));
        assertEquals(0,LiftBarrier.remaining(-1,-1,100,181,false));
        assertEquals(0,LiftBarrier.remaining(72,72,0,181,false));
    }

    private final LiftBarrier receipt=new LiftBarrier(31,1,5,100);

    @Test public void coldFrameCannotAuthorizeSpeculativeCapture() {
        LiftBarrier.Startup startup=new LiftBarrier.Startup();
        for (boolean ready:new boolean[]{false,true})
            for (boolean attempted:new boolean[]{false,true}) {
                assertFalse(startup.canPrepare(true,ready,attempted));
                assertEquals(!ready && !attempted,startup.canPrepare(false,ready,attempted));
            }
    }

    @Test public void warmGestureRetainsOnePreparationUntilLoss() {
        LiftBarrier.Startup startup=new LiftBarrier.Startup();
        for (int pass=0;pass<2;pass++) {
            startup.submitted();
            assertTrue(startup.canPrepare(true,false,false));
            assertFalse(startup.canPrepare(true,true,false));
            assertFalse(startup.canPrepare(true,false,true));
            startup.lostCover();
            assertFalse(startup.canPrepare(true,false,false));
        }
    }

    @Test public void onlyFirstCloverHandoffAndNextAfterLossAreSerial() {
        LiftBarrier.Startup startup=new LiftBarrier.Startup();
        assertFalse(startup.serial(false));
        assertTrue(startup.serial(true));
        assertTrue(startup.serial(true));
        startup.submitted();
        assertFalse(startup.serial(true));
        startup.lostCover();
        assertTrue(startup.serial(true));
        assertFalse(startup.serial(false));
        startup.submitted();
        assertFalse(startup.serial(true));
    }

    @Test public void serialWaitRejectsReplacementOrNewInteraction() {
        Object controller=new Object();
        assertTrue(LiftBarrier.Startup.current(4,4,controller,controller));
        assertFalse(LiftBarrier.Startup.current(4,5,controller,controller));
        assertFalse(LiftBarrier.Startup.current(4,4,controller,null));
        assertFalse(LiftBarrier.Startup.current(4,4,controller,new Object()));
        assertFalse(LiftBarrier.Startup.current(4,4,null,controller));
    }

    @Test public void finalProjectionNeedsTheSameLiveControllerAndGesture() {
        Object owner=new Object();
        assertTrue(LiftBarrier.liveTail(0,4,4,owner,owner));
        assertTrue(LiftBarrier.liveTail(160,4,4,owner,owner));
        assertFalse(LiftBarrier.liveTail(-1,4,4,owner,owner));
        assertFalse(LiftBarrier.liveTail(161,4,4,owner,owner));
        assertFalse(LiftBarrier.liveTail(12,4,5,owner,owner));
        assertFalse(LiftBarrier.liveTail(12,4,4,null,null));
        assertFalse(LiftBarrier.liveTail(12,4,4,owner,null));
        assertFalse(LiftBarrier.liveTail(12,4,4,owner,new Object()));
    }

    private static boolean unexpected() {
        throw new AssertionError("View check before its prerequisite");
    }

    @Test public void skipViewReadsUntilTheHostDrawsAndTheCardAligns() {
        for (int time=100;time<180;time+=16)
            assertEquals(WAIT,receipt.poll(31,1,5,time,true,
                    LiftBarrierTest::unexpected,LiftBarrierTest::unexpected));
        receipt.run();
        assertEquals(WATCH_ALIGNMENT,receipt.poll(31,1,5,180,true,()->false,LiftBarrierTest::unexpected));
        assertEquals(WAIT,receipt.poll(31,1,5,196,true,()->false,LiftBarrierTest::unexpected));
        assertEquals(7,receipt.waits());
        int[] reads={0};
        assertEquals(ACCEPT,receipt.poll(31,1,5,212,true,()->true,()->++reads[0]==1));
        assertEquals(1,reads[0]);
    }

    @Test public void wakeRequiresAWatchAndOnlyRunsOnce() {
        assertFalse(receipt.wake(receipt));
        receipt.run();
        assertFalse(receipt.wake(receipt));
        assertEquals(WATCH_ALIGNMENT,receipt.poll(31,1,5,110,true,()->false,LiftBarrierTest::unexpected));
        assertFalse(receipt.wake(null));
        assertFalse(receipt.wake(new LiftBarrier(31,1,5,100)));
        assertTrue(receipt.wake(receipt));
        assertFalse(receipt.wake(receipt));
        assertTrue(receipt.woken());
    }

    @Test public void wakeDoesNotReplaceAlignmentOrInteraction() {
        receipt.run();
        assertEquals(WATCH_ALIGNMENT,receipt.poll(31,1,5,110,true,()->false,LiftBarrierTest::unexpected));
        assertTrue(receipt.wake(receipt));
        assertEquals(WAIT,receipt.poll(31,1,5,120,true,()->false,LiftBarrierTest::unexpected));
        assertEquals(WAIT,receipt.poll(31,1,5,130,true,()->true,()->false));
        assertEquals(ACCEPT,receipt.poll(31,1,5,140,true,()->true,()->true));
        assertEquals(DROP,receipt.poll(31,1,5,144,true,
                LiftBarrierTest::unexpected,LiftBarrierTest::unexpected));
    }

    @Test public void noCommitCallbackStillAllowsNormalFrame() {
        receipt.run();
        assertEquals(WATCH_ALIGNMENT,receipt.poll(31,1,5,110,true,()->false,LiftBarrierTest::unexpected));
        assertEquals(ACCEPT,receipt.poll(31,1,5,127,true,()->true,()->true));
        assertFalse(receipt.wake(receipt));
        assertFalse(receipt.woken());
    }

    @Test public void timeoutAfterWakeCannotReadViews() {
        receipt.run();
        assertEquals(WATCH_ALIGNMENT,receipt.poll(31,1,5,650,true,()->false,LiftBarrierTest::unexpected));
        assertTrue(receipt.wake(receipt));
        assertEquals(DROP,receipt.poll(31,1,5,651,true,
                LiftBarrierTest::unexpected,LiftBarrierTest::unexpected));
    }

    @Test public void losingControllerStopsWatchEvenBeforeCommit() {
        receipt.run();
        assertEquals(WATCH_ALIGNMENT,receipt.poll(31,1,5,110,true,()->false,LiftBarrierTest::unexpected));
        assertEquals(DROP,receipt.poll(31,1,5,112,false,
                LiftBarrierTest::unexpected,LiftBarrierTest::unexpected));
        assertFalse(receipt.wake(receipt));
    }

    @Test public void generationChangeAfterCommitCannotBorrowAnotherGesture() {
        receipt.run();
        assertEquals(WATCH_ALIGNMENT,receipt.poll(31,1,5,110,true,()->false,LiftBarrierTest::unexpected));
        assertTrue(receipt.wake(receipt));
        assertEquals(DROP,receipt.poll(31,1,6,120,true,
                LiftBarrierTest::unexpected,LiftBarrierTest::unexpected));
        assertEquals(DROP,receipt.poll(31,1,5,121,true,()->true,()->true));
    }

    @Test public void drawBeforeGestureEndStillWaits() {
        receipt.run();
        assertEquals(WAIT,receipt.poll(31,1,5,110,true,()->true,()->false));
        assertEquals(ACCEPT,receipt.poll(31,1,5,125,true,()->true,()->true));
    }

    @Test public void gestureEndBeforeDrawStillWaits() {
        assertEquals(WAIT,receipt.poll(31,1,5,115,true,()->true,()->true));
        receipt.run();
        assertEquals(ACCEPT,receipt.poll(31,1,5,120,true,()->true,()->true));
    }

    @Test public void duplicatesNeverReopen() {
        receipt.run();
        receipt.run();
        assertEquals(ACCEPT,receipt.poll(31,1,5,100,true,()->true,()->true));
        receipt.run();
        assertEquals(DROP,receipt.poll(31,1,5,120,true,()->true,()->true));
    }

    @Test public void losingOwnerCancelsEvenWhenRebound() {
        assertEquals(DROP,receipt.poll(31,1,5,120,false,()->true,()->false));
        receipt.run();
        assertEquals(DROP,receipt.poll(31,1,5,130,true,()->true,()->true));
    }

    @Test public void sameTaskNewGestureDoesNotReuseDraw() {
        LiftBarrier next=new LiftBarrier(31,1,6,114);
        receipt.run();
        assertEquals(DROP,receipt.poll(31,1,6,120,true,()->true,()->true));
        assertEquals(WAIT,next.poll(31,1,6,120,true,()->true,()->true));
        next.run();
        assertEquals(ACCEPT,next.poll(31,1,6,135,true,()->true,()->true));
    }

    @Test public void timeoutAndClockReversalAreTerminal() {
        for (int time:new int[]{99,651}) {
            LiftBarrier late=new LiftBarrier(31,1,5,100);
            late.run();
            assertEquals(DROP,late.poll(31,1,5,time,true,()->true,()->true));
            assertEquals(DROP,late.poll(31,1,5,650,true,()->true,()->true));
        }
        receipt.run();
        assertEquals(ACCEPT,receipt.poll(31,1,5,650,true,()->true,()->true));
    }

    @Test public void staleOrInvalidTaskAndCornerDoNotLaunch() {
        for (int[] pair:new int[][]{{31,0},{32,1},{31,-1},{31,2},{-1,1}}) {
            LiftBarrier other=new LiftBarrier(pair[0],pair[1],5,100);
            other.run();
            assertEquals(DROP,other.poll(31,1,5,150,true,()->true,()->true));
            assertEquals(DROP,other.poll(pair[0],pair[1],5,160,true,()->true,()->true));
        }
    }
}
