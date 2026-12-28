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
        assertFalse(pass.defer(owner,true,true,10));
        assertEquals(MERGE,pass.offer(owner,true));
        assertTrue(pass.defer(owner,true,true,10));
        assertTrue(pass.waitingFor(owner));
        assertFalse(pass.waitingFor(new Object()));
        assertFalse(pass.defer(new Object(),true,true,11));
        assertSame(owner,pass.drain());
        assertFalse(pass.waiting());
        assertNull(pass.drain());
    }

    @Test public void staleUnconfirmedAndLandscapeStaySynchronous() {
        assertFalse(pass.defer(owner,false,true,9));
        assertFalse(pass.defer(owner,true,false,9));
        assertFalse(pass.defer(owner,true,true,-1));
        assertFalse(pass.defer(owner,true,true,25));
        assertFalse(pass.defer(null,true,true,12));
        assertFalse(pass.waiting());
        assertTrue(pass.defer(owner,true,true,24));
        assertSame(owner,pass.drain());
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
