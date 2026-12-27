package dev.e7g.padflow;

import java.util.Random;
import org.junit.Test;
import static org.junit.Assert.*;

public class MoveLatchTest {
    static final long MS=1_000_000L,F=3000*MS;
    final MoveLatch latch=new MoveLatch();

    @Test public void miniBypassNeedsAFreshMoveFromThisGesture() {
        MoveLatch.Grab grab=new MoveLatch.Grab();
        assertFalse(grab.take(F,F));
        grab.begin(F,60);
        assertFalse(grab.take(F,F-1));
        assertFalse(grab.take(F,F+1));
        assertFalse(grab.take(F+17*MS,F));
        assertTrue(grab.take(F+17*MS,F+MS));
        assertFalse(grab.take(F+24*MS,F+24*MS));
        assertFalse(grab.take(F+25*MS,F+17*MS));
        assertTrue(grab.take(F+25*MS,F+25*MS));
        grab.clear();
        assertFalse(grab.take(F+50*MS,F+50*MS));
    }

    @Test public void miniGrabEndsEvenWithAContinuousStream() {
        MoveLatch.Grab grab=new MoveLatch.Grab();
        long end=F+EdgeSlots.Advance.HOLD*MS;
        grab.begin(F,60);
        for (long n=F;n<end;n+=10*MS) assertTrue(grab.take(n,n));
        assertFalse(grab.take(end,end));
        assertFalse(grab.active(F+MS));
        grab.begin(end,60);
        assertTrue(grab.take(end,end));
    }

    @Test public void unsupportedClockKeepsNormalSampling() {
        MoveLatch.Grab grab=new MoveLatch.Grab();
        for (float hz:new float[]{0,58,62,90,120,Float.NaN}) {
            grab.begin(F,hz);
            assertFalse(grab.take(F,F));
        }
        grab.begin(F,60);
        assertFalse(grab.take(F-1,F-1));
        assertFalse(grab.active(F));
    }

    private long plan(long id,long elapsed,long budget) {
        return latch.plan(id,F,F+elapsed,F+budget,F+48*MS,MoveLatch.MAX_WAIT_NS);
    }

    @Test public void earlyJoinConsumesOnlyTheHeldLiftAndKeepsItsDeadlineReserve() {
        assertFalse(latch.canJoin(F));
        assertTrue(plan(1,MS,18*MS)>0);
        assertFalse(latch.canJoin(F+4*MS));
        assertTrue(latch.planLift(2,F,F+MS,F+12*MS,F+48*MS)>0);
        assertFalse(latch.canJoin(F-1));
        assertTrue(latch.canJoin(F+7*MS));
        assertFalse(latch.canJoin(F+7*MS+1));
        assertEquals(2,latch.take(F+7*MS));
        assertFalse(latch.canJoin(F+7*MS));
        assertEquals(-1,latch.take(F+8*MS));
    }

    @Test public void pairedMoveCanJoinBeforeTheQueuedCloseWithoutUsingABridge() {
        var s=new OpenFocus.Start();
        long first=42_731_000L,next=50_476_000L;
        assertTrue(s.first(first,41*MS,60,392,162));
        s.firstApplied(43_111_000L);
        assertFalse(s.take(next,49*MS,true,true,389,163));
        assertTrue(s.joinFirstLift(next,49*MS,389,163));
        s.sent(next+500_000,389,163,true,47*MS);
        assertFalse(s.joinFirstLift(58*MS,57*MS,386,164));
        assertTrue(s.take(65*MS,64*MS,true,false,383,165));
        assertTrue(s.take(79*MS,78*MS,true,false,378,167));
        assertFalse(s.take(92*MS,91*MS,true,false,375,168));
    }

    @Test public void staleSmallOrUnrelatedMovesKeepTheOrdinarySamplingPath() {
        var s=new OpenFocus.Start();
        for (float rate:new float[]{59,60,61,90,120}) {
            s.first(40*MS,40*MS,rate,390,162);
            assertFalse(s.joinFirstLift(49*MS,48*MS,387,163));
            s.firstApplied(41*MS);
            assertFalse(s.joinFirstLift(47*MS-1,46*MS,387,163));
            assertFalse(s.joinFirstLift(49*MS,48*MS,389,163));
            assertFalse(s.joinFirstLift(49*MS,40*MS,387,163));
            assertFalse(s.joinFirstLift(49*MS,50*MS,387,163));
            assertEquals(rate<=61,s.joinFirstLift(49*MS,48*MS,388,162));
            assertFalse(s.joinFirstLift(60*MS,59*MS,387,163));
            s.clear();
            assertFalse(s.joinFirstLift(49*MS,48*MS,387,163));
        }
    }

    @Test public void sampleClockDoesNotReplaceTheOwningFrame() {
        assertEquals(-1,latch.frameTime());
        assertTrue(plan(1,MS,18*MS)>0);
        assertEquals(F,latch.frameTime());
        assertNotEquals(latch.frameTime(),latch.sampleTime());
        latch.input();
        assertEquals(1,latch.take(F+10*MS));
        assertEquals(-1,latch.frameTime());
        assertTrue(latch.planLift(2,F,F+MS,F+17*MS,F+48*MS)>0);
        assertEquals(F,latch.frameTime());
        assertEquals(0,latch.sampleTime());
        assertEquals(0,plan(3,10*MS,18*MS));
        assertEquals(-1,latch.frameTime());
        assertTrue(plan(4,MS,18*MS)>0);
        latch.reset();
        assertEquals(-1,latch.frameTime());
    }

    @Test public void liftConsumesOneTimelineEvenWithoutFurtherInput() {
        assertEquals(6,latch.planLift(1,F,F+2*MS,F+18*MS,F+48*MS));
        assertTrue(latch.lifting());
        assertTrue(latch.needsCatchUp());
        assertEquals(1,latch.take(F+8*MS));
        assertFalse(latch.lifting());
        assertFalse(latch.dirty());
        assertEquals(-1,latch.take(F+9*MS));
    }

    @Test public void joinedMoveDoesNotInterpolateBehindTheLastGrip() {
        MoveSample sample=new MoveSample();
        latch.input();
        assertEquals(7,latch.planLift(8,F,F+MS,F+18*MS,F+48*MS));
        sample.add(F-10*MS,10,0);
        sample.add(F-2*MS,14,0);
        sample.add(F+6*MS,18,0);
        latch.input();
        assertEquals(8,latch.take(F+8*MS));
        assertEquals(0,sample.sample(latch.sampleTime(),18,0,1));
        assertEquals(18,sample.x,0);
        plan(9,MS,18*MS);
        assertFalse(latch.lifting());
    }

    @Test public void liftPassesThroughTightFramesAndCannotLeakPastRelease() {
        assertEquals(0,latch.planLift(1,F,F+5*MS,F+30*MS,F+48*MS));
        assertEquals(0,latch.planLift(1,F,F+MS,F+9*MS,F+48*MS));
        assertFalse(latch.dirty());
        assertEquals(4,latch.planLift(2,F,F+MS,F+10*MS,F+48*MS));
        assertEquals(-1,latch.take(F+10*MS));
        assertTrue(latch.needsCatchUp());
        latch.reset();
        assertFalse(latch.needsCatchUp());
        assertTrue(latch.planLift(3,F,F+MS,F+18*MS,F+48*MS)>0);
        assertEquals(3,latch.takeRelease(F+3*MS));
        assertFalse(latch.lifting());
        assertEquals(-1,latch.take(F+8*MS));
        latch.planLift(4,F,F+MS,F+18*MS,F+48*MS);
        latch.reset();
        assertEquals(-1,latch.takeRelease(F+3*MS));
    }

    @Test public void releaseUsesTenMillisecondsFromFrameStartNotFromCallback() {
        assertEquals(8,latch.plan(21,F,F+2*MS,F+19*MS,F+48*MS,MoveLatch.WAIT_NS));
        assertEquals(F+MS,latch.sampleTime());
        assertEquals(0,latch.plan(22,F,F+7*MS,F+19*MS,F+48*MS,MoveLatch.WAIT_NS));
        assertFalse(latch.armed());
    }

    @Test public void stillFingerFlushesOneRemainderThenStops() {
        MoveSample sample=new MoveSample();
        sample.add(F-10*MS,10,0);
        sample.add(F-2*MS,14,0);
        sample.add(F+6*MS,18,0);
        latch.input();
        assertEquals(9,latch.plan(1,F,F+MS,F+20*MS,F+48*MS,MoveLatch.WAIT_NS));
        assertEquals(1,latch.take(F+10*MS));
        assertEquals(5*MS,sample.sample(latch.sampleTime(),18,0,1));
        assertEquals(15.5f,sample.x,0);
        latch.input();
        assertEquals(9,latch.plan(2,F+17*MS,F+18*MS,F+37*MS,F+65*MS,MoveLatch.WAIT_NS));
        assertEquals(2,latch.take(F+27*MS));
        assertEquals(0,sample.sample(latch.sampleTime(),18,0,1));
        assertEquals(18,sample.x,0);
        assertFalse(latch.dirty());
        assertFalse(latch.armed());
    }

    @Test public void keepOnePreferredFrameAndReserveTime() {
        assertEquals(10,plan(21,2*MS,19*MS));
        assertEquals(6,plan(22,2*MS,13*MS));
        assertEquals(0,plan(23,2*MS,10*MS));
        assertFalse(latch.armed());
    }

    @Test public void consumeOnceAfterMoreInput() {
        latch.input();
        plan(81,2*MS,18*MS);
        latch.input(); latch.input();
        assertTrue(latch.armed());
        assertEquals(81,latch.take(F+12*MS));
        assertFalse(latch.armed());
        assertFalse(latch.dirty());
        assertEquals(-1,latch.take(F+13*MS));
    }

    @Test public void stoppingDoesNotRepeatLastPosition() {
        latch.input();
        plan(81,MS,18*MS);
        assertEquals(81,latch.take(F+12*MS));
        plan(82,MS,18*MS);
        assertEquals(-1,latch.take(F+12*MS));
        assertFalse(latch.dirty());
    }

    @Test public void upCanFlushOnlyTheCurrentTicket() {
        latch.input();
        assertTrue(plan(71,MS,18*MS)>0);
        assertEquals(71,latch.takeRelease(F+7*MS));
        assertFalse(latch.armed());
        assertFalse(latch.dirty());
        assertEquals(-1,latch.take(F+8*MS));
        assertEquals(-1,latch.takeRelease(F+9*MS));
        // UP itself is the last sample even if MOVE has already drained.
        assertTrue(plan(72,MS,18*MS)>0);
        assertEquals(72,latch.takeRelease(F+16*MS));
    }

    @Test public void upDoesNotStealALateOrCancelledFrame() {
        latch.input();
        plan(44,MS,18*MS);
        assertEquals(-1,latch.takeRelease(F+16*MS+1));
        assertFalse(latch.armed());
        assertFalse(latch.dirty());
        latch.input();
        plan(45,MS,18*MS);
        latch.reset();
        assertEquals(-1,latch.takeRelease(F+4*MS));
        assertFalse(latch.dirty());
    }

    @Test public void stalePulseCannotDelayTheSameInputTwice() {
        latch.input();
        assertFalse(latch.needsCatchUp());
        assertTrue(plan(41,MS,18*MS)>0);
        assertTrue(latch.needsCatchUp());
        assertEquals(-1,latch.take(F+18*MS));
        assertFalse(latch.armed());
        latch.input();
        assertTrue(latch.needsCatchUp());
        latch.reset(); // the current pulse paints without deferring
        assertFalse(latch.needsCatchUp());
        assertEquals(-1,latch.takeRelease(F+22*MS));
        latch.input();
        assertFalse(latch.needsCatchUp());
    }

    @Test public void idleOrConsumedTimerDoesNotSuppressFreshSampling() {
        assertTrue(plan(1,MS,18*MS)>0);
        assertFalse(latch.needsCatchUp());
        assertEquals(-1,latch.take(F+20*MS));
        latch.input();
        assertFalse(latch.needsCatchUp());
        assertTrue(plan(2,MS,18*MS)>0);
        assertEquals(2,latch.take(F+13*MS));
        latch.input();
        assertFalse(latch.needsCatchUp());
        latch.reset();
        assertFalse(latch.needsCatchUp());
    }

    @Test public void expiredFrameKeepsLatestInputForFreshCallback() {
        latch.input();
        plan(81,MS,18*MS);
        assertEquals(-1,latch.take(F+18*MS));
        assertTrue(latch.dirty());
        assertFalse(latch.armed());
        latch.plan(88,F+17*MS,F+19*MS,F+36*MS,F+65*MS,MoveLatch.MAX_WAIT_NS);
        assertEquals(88,latch.take(F+29*MS));
    }

    @Test public void releaseAndReversalDoNotReuseOldTicket() {
        latch.input();
        plan(81,MS,18*MS);
        latch.reset();
        assertFalse(latch.dirty());
        latch.input();
        assertEquals(-1,latch.take(F+11*MS));
        plan(86,MS,18*MS);
        plan(87,MS,18*MS);
        assertEquals(87,latch.take(F+12*MS));
    }

    @Test public void invalidOrderAndShortBudgetFallBack() {
        assertEquals(0,plan(-1,MS,18*MS));
        assertEquals(0,plan(2,-1,18*MS));
        assertEquals(0,plan(2,8*MS,18*MS));
        assertEquals(0,plan(2,3*MS,3*MS));
        assertEquals(0,plan(2,MS,48*MS));
        assertEquals(0,latch.plan(1,F,F+MS,F+17*MS,F+25*MS,12*MS));
        assertEquals(0,latch.plan(1,F,F+MS,F+17*MS,F+79*MS,12*MS));
        assertEquals(0,latch.plan(1,F,F+MS,F+17*MS,F+44*MS,2*MS));
        assertFalse(latch.armed());
    }

    @Test public void delayNeverUsesUpTheBudget() {
        Random r=new Random(28);
        for (int i=0;i<20000;i++) {
            long elapsed=r.nextInt(12_000_000),budget=r.nextInt(50_000_000);
            long delay=plan(i,elapsed,budget);
            assertEquals(latch.armed(),delay>0);
            if (delay==0) continue;
            assertTrue(delay>=4);
            assertTrue(elapsed+delay*MS<=MoveLatch.MAX_WAIT_NS);
            assertTrue(elapsed+delay*MS+5*MS<=budget);
        }
    }
}
