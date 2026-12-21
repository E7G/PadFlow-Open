package dev.e7g.padflow;

import org.junit.Test;
import static org.junit.Assert.*;

public final class OverviewGateTest {
    @Test public void returnOnlyForCurrentStableOverviewAndRecentReceipt() {
        assertTrue(OverviewGate.leaveGrid(4,4,220,true,true,false,false,false));
        assertFalse(OverviewGate.leaveGrid(4,5,220,true,true,false,false,false));
        for (long age:new long[]{-1,901})
            assertFalse(OverviewGate.leaveGrid(4,4,age,true,true,false,false,false));
        for (int i=0;i<5;i++)
            assertFalse(OverviewGate.leaveGrid(4,4,220,i!=0,i!=1,i==2,i==3,i==4));
    }

    private final OverviewGate card=new OverviewGate();

    @Test public void animationConsumerCanForwardOnlyToResumedGrid() {
        assertTrue(OverviewGate.forwarded(true,true,true,true,false));
        assertFalse(OverviewGate.forwarded(true,true,true,false,false));
        assertTrue(OverviewGate.forwarded(true,true,true,false,true));
    }

    @Test public void missingOverviewCannotContinueDuringFocusHandoff() {
        for (boolean finishing:new boolean[]{false,true}) {
            assertFalse(OverviewGate.forwarded(false,true,true,true,finishing));
            assertFalse(OverviewGate.forwarded(true,false,true,true,finishing));
            assertFalse(OverviewGate.forwarded(true,true,false,true,finishing));
        }
    }

    private void settled() {
        card.bind(7);
        card.progress(1);
        card.support(true);
    }

    @Test public void rejectsUntilCardIsSettled() {
        card.bind(7);
        card.support(true);
        for (float p : new float[]{Float.NaN,0,.4f,.88f,.99f}) {
            card.progress(p);
            assertFalse(card.accept(7,true,false,1000));
        }
        card.progress(1);
        assertTrue(card.accept(7,true,false,1000));
    }

    @Test public void noShortcutsOnUnavailableTasks() {
        settled();
        card.support(false);
        assertEquals(0,card.alpha(),0);
        assertFalse(card.accept(7,true,false,1000));
        card.bind(-1);
        card.support(true);
        card.progress(1);
        assertFalse(card.accept(-1,true,false,1000));
    }

    @Test public void cannotLaunchRecycledTask() {
        settled();
        assertFalse(card.accept(8,true,false,1000));
        card.bind(8);
        assertFalse(card.ready());
        card.support(true);
        card.progress(1);
        assertFalse(card.accept(7,true,false,1100));
        assertTrue(card.accept(8,true,false,1100));
    }

    @Test public void rejectsGroupsAndActiveGestures() {
        settled();
        assertFalse(card.accept(7,false,false,1));
        assertFalse(card.accept(7,true,true,2));
        assertTrue(card.accept(7,true,false,3));
    }

    @Test public void doubleTapOnlyLaunchesOnce() {
        settled();
        assertTrue(card.accept(7,true,false,10));
        assertFalse(card.accept(7,true,false,609));
        assertTrue(card.accept(7,true,false,610));
    }
}
