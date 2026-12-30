package dev.e7g.padflow;

import org.junit.Test;
import static dev.e7g.padflow.InsetPass.Action.*;
import static org.junit.Assert.*;

public class InsetPassTest {
    private final InsetPass pass=new InsetPass();
    private final Object call=new Object(),owner=new Object();

    @Test public void onlyACompletedPairCanMoveItsRebuild() {
        pass.begin(call);
        assertEquals(HOLD,pass.offer(owner,true));
        assertEquals(0,pass.defer(owner,0,true,10,false));
        assertEquals(MERGE,pass.offer(owner,true));
        assertEquals(24,pass.defer(owner,0,true,10,false));
        assertTrue(pass.waitingFor(owner));
        assertFalse(pass.waitingFor(new Object()));
        assertEquals(0,pass.defer(new Object(),0,true,11,false));
        assertSame(owner,pass.drain());
        assertFalse(pass.waiting());
        assertNull(pass.drain());
    }

    @Test public void staleUnconfirmedAndReverseRotationsStaySynchronous() {
        assertEquals(0,pass.defer(owner,2,true,9,false));
        assertEquals(0,pass.defer(owner,0,false,9,false));
        assertEquals(0,pass.defer(owner,0,true,-1,false));
        assertEquals(0,pass.defer(owner,0,true,25,false));
        assertEquals(0,pass.defer(null,0,true,12,false));
        assertFalse(pass.waiting());
        assertEquals(24,pass.defer(owner,0,true,24,false));
        assertSame(owner,pass.drain());
    }

    @Test public void landscapeUsesOnlyTheRegularCommitWindowEvenOnColdStart() {
        for (boolean cold:new boolean[]{false,true}) {
            assertEquals(0,pass.defer(owner,1,false,8,cold));
            assertEquals(0,pass.defer(owner,3,true,8,cold));
            assertEquals(0,pass.defer(owner,1,true,25,cold));
            pass.begin(call);
            assertEquals(HOLD,pass.offer(owner,true));
            assertEquals(0,pass.defer(owner,1,true,8,cold));
            assertEquals(MERGE,pass.offer(owner,true));
            assertEquals(24,pass.defer(owner,1,true,24,cold));
            assertEquals(0,pass.defer(new Object(),1,true,24,cold));
            assertSame(owner,pass.drain());
            assertNull(pass.drain());
        }
    }

    @Test public void onlyColdPendingDrawCanSpendPartOfTheTimeoutOnAdmission() {
        for (int age=0;age<=40;age++) for (boolean pending:new boolean[]{true,false}) {
            pass.begin(call);
            assertEquals(HOLD,pass.offer(owner,true));
            assertEquals(MERGE,pass.offer(owner,true));
            int delay=pass.defer(owner,0,true,age,pending);
            if (age>24 && (!pending || age>32)) {
                assertEquals(0,delay);
                assertFalse(pass.waiting());
            } else {
                assertTrue(delay>=16 && delay<=24);
                assertEquals(Math.min(age+24,48),age+delay);
                assertEquals(0,pass.defer(new Object(),0,true,age,true));
                assertSame(owner,pass.drain());
                assertNull(pass.drain());
            }
        }
    }

    @Test public void coldBudgetDoesNotRelaxControllerOrGestureChecks() {
        assertEquals(0,pass.defer(null,0,true,28,true));
        assertEquals(0,pass.defer(owner,2,true,28,true));
        assertEquals(0,pass.defer(owner,0,false,28,true));
        assertEquals(0,pass.defer(owner,0,true,-1,true));
        assertEquals(0,pass.defer(owner,0,true,Long.MAX_VALUE,true));
        pass.begin(call);
        assertEquals(HOLD,pass.offer(owner,true));
        assertEquals(0,pass.defer(owner,0,true,28,true));
        assertSame(owner,pass.finish());
        assertFalse(pass.waiting());
    }

    @Test public void onlySecondRebuildForSameControllerReplacesFirst() {
        assertEquals(PASS,pass.offer(owner,true));
        pass.begin(call);
        assertEquals(HOLD,pass.offer(owner,true));
        assertEquals(MERGE,pass.offer(owner,true));
        assertEquals(PASS,pass.offer(owner,true));
        assertNull(pass.finish());
    }

    @Test public void singleCallReplayedExactlyOnceBeforeReturnOrCancellation() {
        pass.begin(call);
        assertEquals(HOLD,pass.offer(owner,true));
        assertTrue(pass.owns(call));
        assertSame(owner,pass.finish());
        assertFalse(pass.active());
        assertEquals(PASS,pass.offer(owner,true));
        assertNull(pass.finish());
    }

    @Test public void differentOwnerOrLostEligibilityMustDrainBeforePassing() {
        for (Object next:new Object[]{new Object(),null,owner}) {
            pass.begin(call);
            assertEquals(HOLD,pass.offer(owner,true));
            assertEquals(FLUSH,pass.offer(next,next!=owner));
            assertSame(owner,pass.finish());
            assertEquals(PASS,pass.offer(next,true));
        }
    }

    @Test public void nestedOrUnmatchedExitCannotStealPendingCall() {
        pass.begin(null);
        assertFalse(pass.active());
        pass.begin(call);
        assertEquals(HOLD,pass.offer(owner,true));
        Object other=new Object();
        pass.begin(other);
        assertFalse(pass.owns(other));
        assertTrue(pass.owns(call));
        assertSame(owner,pass.finish());
        pass.begin(other);
        assertEquals(FLUSH,pass.offer(owner,false));
        assertNull(pass.finish());
    }
}
