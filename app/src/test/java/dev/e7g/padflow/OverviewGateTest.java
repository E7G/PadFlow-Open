package dev.e7g.padflow;

import org.junit.Test;
import static org.junit.Assert.*;

public final class OverviewGateTest {
    @Test public void preserveOnlyHomeOrRecentsComingToFront() {
        Object a=new Object(),b=new Object();
        for (int type=0;type<=5;type++)
            assertEquals(type==2 || type==3,OverviewGate.recentsFront(3,a,a,0,0,0,type));
        assertFalse(OverviewGate.recentsFront(4,a,a,0,0,0,2));
        assertFalse(OverviewGate.recentsFront(3,a,b,0,0,0,2));
        assertFalse(OverviewGate.recentsFront(3,a,a,1,0,0,2));
        assertFalse(OverviewGate.recentsFront(3,a,a,0,0,1,2));
        assertFalse(OverviewGate.recentsFront(3,null,null,0,0,0,2));
    }

    @Test public void switchReceiptIsShortLivedAndSingleTaskOnly() {
        assertTrue(OverviewGate.retryCandidate(8,100,new int[]{8}));
        assertFalse(OverviewGate.retryCandidate(8,501,new int[]{8}));
        assertFalse(OverviewGate.retryCandidate(8,-1,new int[]{8}));
        assertFalse(OverviewGate.retryCandidate(8,100,new int[]{7}));
        assertFalse(OverviewGate.retryCandidate(8,100,new int[]{8,9}));
        assertFalse(OverviewGate.retryCandidate(8,100,null));
    }

    @Test public void releaseOnlyInsideLiveGestureWithFreshClock() {
        assertTrue(OverviewGate.releaseBeforeSwitch(13,100,700,715));
        assertFalse(OverviewGate.releaseBeforeSwitch(-1,100,700,715));
        assertFalse(OverviewGate.releaseBeforeSwitch(13,701,700,715));
        assertFalse(OverviewGate.releaseBeforeSwitch(13,100,700,699));
        assertFalse(OverviewGate.releaseBeforeSwitch(13,100,700,749));
        assertFalse(OverviewGate.releaseBeforeSwitch(13,100,2501,2502));
    }

    @Test public void onlyOrdinaryQuickSwitchTargetsAreFullscreen() {
        assertTrue(OverviewGate.fullscreenSwitch(true,0,0,0,5,0,false));
        assertTrue(OverviewGate.fullscreenSwitch(true,0,0,0,1,5,false));
        assertFalse(OverviewGate.fullscreenSwitch(false,0,0,0,5,0,false));
        assertFalse(OverviewGate.fullscreenSwitch(true,1,0,0,5,0,false));
        assertFalse(OverviewGate.fullscreenSwitch(true,0,0,1,5,0,false));
        assertFalse(OverviewGate.fullscreenSwitch(true,0,0,0,6,0,false));
        assertFalse(OverviewGate.fullscreenSwitch(true,0,0,0,5,2,false));
        assertFalse(OverviewGate.fullscreenSwitch(true,0,0,0,5,0,true));
    }

    @Test public void onlyCurrentUncontestedOverviewCanOwnAReceipt() {
        assertEquals(OverviewGate.Grid.LEAVE,OverviewGate.grid(4,4,220,true,true,false,false,false));
        assertEquals(OverviewGate.Grid.UNSETTLED,OverviewGate.grid(4,4,220,true,false,false,false,false));
        for (boolean stable:new boolean[]{true,false}) {
            assertEquals(OverviewGate.Grid.KEEP,OverviewGate.grid(4,5,220,true,stable,false,false,false));
            for (long age:new long[]{-1,901})
                assertEquals(OverviewGate.Grid.KEEP,OverviewGate.grid(4,4,age,true,stable,false,false,false));
            for (int i=0;i<4;i++)
                assertEquals(OverviewGate.Grid.KEEP,OverviewGate.grid(4,4,220,i!=0,stable,i==1,i==2,i==3));
        }
    }

    @Test public void earlyReceiptCanLeaveOnlyOnceAfterStableCompletion() {
        Object host=new Object();
        var wait=OverviewGate.GridWait.arm(1100,100,host,7,true,true,true);
        assertNotNull(wait);
        assertEquals(1260,wait.deadline);
        assertFalse(wait.accept(1101,host,7,true,false));
        assertTrue(wait.end(1150));
        assertFalse(wait.end(1151));
        assertTrue(wait.accept(1152,host,7,true,false));
        assertFalse(wait.accept(1153,host,7,true,false));
    }

    @Test public void unrelatedTransitionsCannotScheduleADeferredExit() {
        for (int i=0;i<4;i++)
            assertNull(OverviewGate.GridWait.arm(100,10,i==0 ? null:this,1,i!=1,i!=2,i!=3));
        for (long age:new long[]{-1,900,901})
            assertNull(OverviewGate.GridWait.arm(1200,age,this,1,true,true,true));
    }

    @Test public void cancellationRetargetingAndNewAnimationRetireTheReceipt() {
        for (int i=0;i<5;i++) {
            var wait=OverviewGate.GridWait.arm(1000,90,this,1,true,true,true);
            if (i==0) wait.cancel();
            assertEquals(i!=0,wait.end(1012));
            assertFalse(wait.accept(1013,i==1 ? new Object():this,i==2 ? 2:1,i!=3,i==4));
            assertFalse(wait.accept(1014,this,1,true,false));
        }
    }

    @Test public void callbackAndPostedReturnShareTheOriginalDeadline() {
        for (int age:new int[]{120,830,899}) {
            var wait=OverviewGate.GridWait.arm(1000,age,this,0,true,true,true);
            long due=1000+Math.min(160,900-age);
            assertEquals(due,wait.deadline);
            assertTrue(wait.end(due-1));
            assertFalse(wait.accept(due+1,this,0,true,false));
            wait=OverviewGate.GridWait.arm(1000,age,this,0,true,true,true);
            assertFalse(wait.end(due+1));
        }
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

    @Test public void hiddenButtonDoesNotAuthorizeClicksOrRejectTheConfirmedSwipe() {
        settled();
        assertTrue(card.hideButton(this,this,true,false));
        assertTrue(card.hidden());
        assertTrue(card.fading());
        assertEquals(0,card.alpha(),0);
        assertFalse(card.ready());
        assertFalse(card.accept(7,true,false,100));
        assertFalse(card.acceptSwipe(8,1,false,100));
        assertFalse(card.acceptSwipe(7,1,true,100));
        assertTrue(card.acceptSwipe(7,1,false,100));
        card.restoreButton();
        assertTrue(card.ready());
        assertFalse(card.accept(7,true,false,101));
        assertTrue(card.accept(7,true,false,701));
    }

    @Test public void doNotHideAnotherGridOrStealADrag() {
        assertFalse(card.hideButton(this,this,true,false));
        settled();
        assertFalse(card.hideButton(null,null,true,false));
        assertFalse(card.hideButton(this,new Object(),true,false));
        assertFalse(card.hideButton(this,this,false,false));
        assertFalse(card.hideButton(this,this,true,true));
        assertTrue(card.ready());
    }

    @Test public void unhideAtLatestProgressAndNeverReviveOldBinding() {
        settled();
        assertTrue(card.hideButton(this,this,true,false));
        assertFalse(card.hideButton(this,this,true,false));
        card.progress(.875f);
        assertEquals(0,card.alpha(),0);
        card.restoreButton();
        assertEquals(.5f,card.alpha(),0);
        assertTrue(card.hideButton(this,this,true,false));
        card.bind(12);
        assertFalse(card.hidden());
        assertFalse(card.acceptSwipe(7,1,false,100));
        card.support(true);
        card.progress(1);
        assertTrue(card.accept(12,true,false,100));
    }

    @Test public void unsupportedAndCancelledStatesStayInertOnReturn() {
        settled();
        assertTrue(card.hideButton(this,this,true,false));
        card.support(false);
        assertFalse(card.fading());
        card.restoreButton();
        assertFalse(card.ready());
        assertFalse(card.hideButton(this,this,true,false));
        card.support(true);
        assertTrue(card.hideButton(this,this,true,false));
        card.progress(Float.NaN);
        card.restoreButton();
        assertFalse(card.ready());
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
