package dev.e7g.padflow;

import org.junit.Test;
import static dev.e7g.padflow.InsetPass.Action.*;
import static org.junit.Assert.*;

public class InsetPassTest {
    private final InsetPass pass=new InsetPass();
    private final Object call=new Object(),owner=new Object();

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
