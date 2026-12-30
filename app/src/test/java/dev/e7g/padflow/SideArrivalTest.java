package dev.e7g.padflow;

import org.junit.Test;
import static org.junit.Assert.*;

public class SideArrivalTest {
    @Test public void parkedDisplayRequiresCurrentShellLayoutAndSlotAfterRotation() {
        for (int turn=0;turn<4;turn++) {
            int w=turn%2==0?1200:1920,h=3120-w;
            assertTrue(SideArrival.parkedDisplay(turn,turn,turn,turn,w,h,w,h));
            for (int i=0;i<4;i++) {
                int other=turn^2; // same dimensions do not prove the correct edge
                assertFalse(SideArrival.parkedDisplay(i==0?other:turn,i==1?other:turn,
                        i==2?other:turn,i==3?other:turn,w,h,w,h));
            }
            assertFalse(SideArrival.parkedDisplay(turn,turn,turn,turn,w,h,h,w));
        }
        assertFalse(SideArrival.parkedDisplay(-1,-1,-1,-1,1200,1920,1200,1920));
        assertFalse(SideArrival.parkedDisplay(1,1,1,1,0,0,0,0));
    }

    @Test public void onlyLauncherFullscreenOpensUseParkedTaskBounds() {
        for (int type:new int[]{1,3}) for (int mode:new int[]{1,3})
            for (int turn=0;turn<4;turn++)
                assertTrue(SideArrival.launcherOpen("QuickstepLaunch",type,mode,1,1,0,true,turn,turn));
        for (String runner:new String[]{null,"","QuickstepLaunchOther","DesktopWindowLimitUnminimize"})
            assertFalse(SideArrival.launcherOpen(runner,1,1,1,1,0,true,0,0));
    }

    @Test public void rejectChangingDisplaySplitAndUnrelatedTransitions() {
        for (int i=0;i<8;i++) {
            int turn=i==6 ? -1 : i==7 ? 4 : 1;
            assertFalse(SideArrival.launcherOpen("QuickstepLaunch",i==0?2:1,i==1?6:1,i==2?2:1,
                    i==3?5:1,i==4?1:0,i!=5,turn,turn));
        }
        assertFalse(SideArrival.launcherOpen("QuickstepLaunch",1,1,1,1,0,true,0,1));
    }

    @Test public void fullscreenConversionOnlyAcknowledgesAnExactSidebarLaunch() {
        var gate=new SideArrival(32,1,0,100);
        assertFalse(conversion(gate,200));
        assertTrue(gate.arm(32,1,150));
        for (int i=0;i<11;i++)
            assertFalse(gate.conversion(i==0?6:1,i==1?1:0,i==2?1:6,i!=3,i!=4,i!=5,
                    i==6?2:1,i==7?0:1,i==8?0:1,i==9?1:0,i!=10,200));
        assertFalse(conversion(gate,149));
        assertFalse(conversion(gate,391));
        assertFalse(gate.commit(1,200));
        assertTrue(conversion(gate,200));
        assertFalse(gate.needsReady());
        assertFalse(conversion(gate,201));
        assertFalse(gate.match(1,0,1,true,201));
        assertFalse(gate.commit(0,220));
        assertFalse(gate.commit(1,391));
        assertTrue(gate.commit(1,390));
        assertFalse(gate.commit(1,390));
    }

    private boolean conversion(SideArrival gate,long now) {
        return gate.conversion(1,0,6,true,true,true,1,1,1,0,true,now);
    }

    @Test public void conversionNeverSubstitutesForAPairOrNotification() {
        var gate=new SideArrival(32,1,0,100);
        assertTrue(gate.arm(32,1,150));
        gate.pair(140);
        assertFalse(conversion(gate,200));
        assertTrue(gate.match(1,0,1,true,201));
        var pull=new SideArrival.Target(1,0,98,156,718,888).observe(1,150,160,null);
        assertFalse(conversion(pull,200));
        assertTrue(pull.match(1,0,1,true,201));
    }

    @Test public void currentCheckIsSingleUseAndDoesNotConsumeNormalLaunch() {
        SideArrival a=new SideArrival(32,1,0,100);
        assertFalse(a.checkCurrent(11,1,100,101));
        assertFalse(a.checkCurrent(32,0,100,101));
        assertFalse(a.checkCurrent(32,1,99,101));
        assertFalse(a.checkCurrent(32,1,105,104));
        assertFalse(a.checkCurrent(32,1,101,142));
        assertTrue(a.checkCurrent(32,1,102,142));
        assertFalse(a.checkCurrent(32,1,142,142));
        assertTrue(a.arm(32,1,143));
        SideArrival b=new SideArrival(32,1,0,100);
        assertFalse(b.checkCurrent(32,1,90200,90200));
        assertTrue(b.arm(32,1,144));
        assertFalse(b.checkCurrent(32,1,145,145));
    }

    @Test public void dismissalRequiresTheOriginalWindowAndSameRootAndTop() {
        Object key=new String("window");
        assertTrue(SideArrival.sameWindow(key,key,"a","a","a",0,0));
        assertFalse(SideArrival.sameWindow(key,new String("window"),"a","a","a",0,0));
        assertFalse(SideArrival.sameWindow(null,null,"a","a","a",0,0));
        assertFalse(SideArrival.sameWindow(key,key,"a","a","b",0,0));
        assertFalse(SideArrival.sameWindow(key,key,"a","b","a",0,0));
        assertFalse(SideArrival.sameWindow(key,key,"a","a","a",0,1));
    }

    @Test public void convertedPullMustOwnBothIdentitiesAndBeAnExactOpen() {
        Object id=new Object(),root=new Object();
        var target=new SideArrival.Target(1,0,1159,156,718,888,plan,true);
        assertTrue(target.guardedPair());
        assertEquals(640,target.observationMs());
        var gate=target.observe(1,150,167,plan);
        assertFalse(gate.match(3,0,1,true,205,true));
        gate.placed(id,root);
        gate.placed(new Object(),new Object());
        for (int i=0;i<10;i++)
            assertFalse(gate.placedChange(i==0?new Object():id,i==1?null:root,i==2?3:1,
                    i==3?4:0,i==4?6:3,i!=5,i!=6,i==7?0:1,i==8?2:1,i!=9));
        assertTrue(gate.placedChange(id,root,1,0,3,true,true,1,1,true));
        assertFalse(gate.match(3,0,1,true,600));
        assertFalse(gate.match(3,1,1,true,600,true));
        assertFalse(gate.match(3,0,1,false,600,true));
        assertTrue(gate.match(3,0,1,true,600,true));
        assertFalse(gate.commit(1,791));
        assertTrue(gate.commit(1,790));
        assertFalse(gate.commit(1,790));
    }

    @Test public void onlyPlacedReturnCanCatchTheCommittedRootWhileMounting() {
        for (int mode:new int[]{1,3}) {
            Object id=new Object(),root=new Object(),other=new Object();
            var gate=SideArrival.pull(plan,1,1159,156,718,888,150,167);
            gate.placed(id,root);
            assertTrue(gate.placedChange(id,root,1,0,mode,true,true,1,1,true));
            assertTrue(gate.match(mode,0,1,true,610,true));
            assertFalse(gate.progress(1,root,root,0,1,611));
            assertEquals(-1,gate.beforeGrips(root,root,0,1,612));
            gate.confirm(1000);
            assertFalse(gate.progress(2,other,other,0,1,613));
            assertEquals(-1,gate.beforeGrips(other,other,0,1,613));
            assertFalse(gate.progress(2,root,other,0,1,613));
            assertFalse(gate.progress(2,root,root,1,1,613));
            assertFalse(gate.progress(2,root,root,0,2,613));
            assertEquals(mode==3,gate.progress(2,root,root,0,1,613));
            assertEquals(mode==3 ? 1000 : -1,gate.beforeGrips(root,root,0,1,613));
            assertTrue(gate.commit(1,614));
            assertEquals(-1,gate.beforeGrips(root,root,0,1,615));
        }
    }

    @Test public void pullPoseNeedsTheGuardedGeometryAndExpires() {
        assertTrue(SideArrival.pullPose(3,true,true,1,1,1,110,750));
        assertFalse(SideArrival.pullPose(3,true,true,1,1,1,110,751));
        assertFalse(SideArrival.pullPose(3,true,true,1,1,1,110,109));
        assertFalse(SideArrival.pullPose(3,false,true,1,1,1,110,176));
        assertFalse(SideArrival.pullPose(3,true,false,1,1,1,110,176));
        assertFalse(SideArrival.pullPose(3,true,true,1,1,0,110,176));
        assertFalse(SideArrival.pullPose(3,true,true,1,0,0,110,176));
        assertFalse(SideArrival.pullPose(6,true,true,1,1,1,110,176));
        var standard=new SideArrival.Target(1,0,1159,156,718,888,plan,false);
        assertFalse(standard.guardedPair());
        assertEquals(360,standard.observationMs());
        assertFalse(standard.observe(1,110,120,plan).match(3,0,1,true,124,true));
    }

    @Test public void heldCoverDoesNotRewindOrFadeBeforeLateCommit() {
        for (float delay:new float[]{0,16.4f,50,64,66.7f,83.3f,96}) {
            var r=EntryPolicy.Reveal.admitted(delay,true);
            assertNotNull(r);
            assertEquals(1,r.travel(300),0);
            assertEquals(.4f,r.phase(400,false,false),0);
            assertEquals(.4f,r.sample(455),0);
            assertEquals(.4f,r.phase(462,true,true),0);
            assertTrue(r.joined);
            assertEquals(1,r.travel(462),0);
            assertEquals(.7f,r.sample(518),.001f);
            assertEquals(1,r.phase(574,true,true),0);
            var timeout=EntryPolicy.Reveal.admitted(delay,true);
            assertEquals(1,timeout.phase(EntryPolicy.Reveal.PLACED_DEADLINE-delay,false,false),0);
            assertFalse(timeout.joined);
        }
        assertNull(EntryPolicy.Reveal.admitted(96.1f,true));
        assertNull(EntryPolicy.Reveal.admitted(65,false));
        assertTrue(96<.4f*EntryPolicy.Reveal.TRAVEL);
    }

    @Test public void latePairUsesOriginalClickClockAndOneCommit() {
        for (int mode:new int[]{1,3}) {
            var gate=new SideArrival(34,1,0,50);
            assertTrue(gate.arm(34,1,110));
            assertEquals(410,gate.pair(100));
            assertEquals(410,gate.pair(110));
            assertFalse(gate.match(mode,0,1,true,385));
            assertFalse(gate.advise(mode,0,1,false,390));
            assertFalse(gate.advise(mode,1,1,true,390));
            assertFalse(gate.advise(mode,0,2,true,390));
            assertTrue(gate.advise(mode,0,1,true,400));
            assertFalse(gate.match(mode,0,1,false,410));
            assertTrue(gate.match(mode,0,1,true,410));
            assertFalse(gate.commit(2,420));
            assertTrue(gate.commit(1,520));
            assertFalse(gate.commit(1,520));
        }
    }

    @Test public void pairCannotRenewAnExpiredOfferOrAcceptDelayedCommit() {
        for (int sent:new int[]{-1,9,59,301}) {
            var gate=new SideArrival(34,1,0,10);
            assertTrue(gate.arm(34,1,300));
            assertEquals(240,gate.pair(sent));
            assertFalse(gate.paired());
            assertFalse(gate.advise(3,0,1,true,310));
            assertFalse(gate.match(1,0,1,true,541));
        }
        var gate=new SideArrival(34,1,0,50);
        assertTrue(gate.arm(34,1,120));
        assertEquals(400,gate.pair(100));
        assertTrue(gate.advise(1,0,1,true,400));
        assertTrue(gate.match(1,0,1,true,515));
        assertFalse(gate.commit(1,521));
        assertFalse(SideArrival.acceptRetire(34,34,100,341));
    }

    @Test public void exactOpenCanContainBringingThePreviousTaskForward() {
        for (int mode:new int[]{1,3}) {
            assertTrue(SideArrival.pairedRoot(1,0,mode,true,true,1,1,1,true));
            for (int i=0;i<8;i++)
                assertFalse(SideArrival.pairedRoot(i==0?3:1,i==1?2:0,i==2?6:mode,i!=3,
                        i!=4,1,i==5?0:1,i==6?0:1,i!=7));
        }
    }

    @Test public void existingTaskRequiresAnActiveSidebarPreviewOfThatToken() {
        Object token=new Object();
        assertTrue(SideArrival.finishPair(3,true,token,token));
        assertFalse(SideArrival.finishPair(3,false,token,token));
        assertFalse(SideArrival.finishPair(3,true,token,new Object()));
        assertFalse(SideArrival.finishPair(3,true,null,null));
        assertFalse(SideArrival.finishPair(6,true,token,token));
        assertTrue(SideArrival.finishPair(1,false,token,token));
        assertFalse(SideArrival.finishPair(1,true,token,null));
    }

    @Test public void stationaryLateHandoffCannotReplaceANormalClickOrDrag() {
        assertFalse(SideArrival.stationary(true,1,true,1,1,100,340));
        assertTrue(SideArrival.stationary(true,1,true,1,1,100,341));
        assertTrue(SideArrival.stationary(true,3,true,1,1,100,520));
        assertFalse(SideArrival.stationary(true,3,true,1,1,100,521));
        assertFalse(SideArrival.stationary(false,3,true,1,1,100,390));
        assertFalse(SideArrival.stationary(true,1,false,1,1,100,390));
        assertFalse(SideArrival.stationary(true,1,true,1,2,100,390));
        assertFalse(SideArrival.stationary(true,1,true,1,1,100,99));
        assertFalse(SideArrival.stationary(true,6,true,1,1,100,390));
    }

    @Test public void requestOnlySuppliesAnEmptyTransactionForThisExactLaunch() {
        Object id=new Object(),owner=new Object();
        var r=new SideArrival.Request(200);
        assertFalse(r.take(id,owner,210,true));
        assertTrue(r.arm(id,owner,214,true,1,0,true,false,true,false,1));
        assertFalse(r.arm(id,owner,215,true,1,0,true,false,true,false,1));
        assertFalse(r.take(owner,id,216,true));
        assertFalse(r.take(id,id,217,true));
        assertTrue(r.take(id,owner,218,true));
        assertFalse(r.take(id,owner,219,true));
    }

    @Test public void expiredOrOccupiedIsTerminalAndNeverReplacesAnOrder() {
        Object id=new Object(),owner=new Object();
        for (boolean occupied:new boolean[]{true,false}) {
            var r=new SideArrival.Request(200);
            assertTrue(r.arm(id,owner,220,true,1,0,true,false,true,false,1));
            assertFalse(r.take(id,owner,occupied ? 230 : 321,!occupied));
            assertFalse(r.take(id,owner,231,true));
        }
    }

    @Test public void rejectExistingMixedOrUnidentifiedRoots() {
        Object id=new Object(),owner=new Object();
        var r=new SideArrival.Request(200);
        for (int i=0;i<12;i++)
            assertFalse(r.arm(i==0 ? null : id,i==1 ? null : owner,i==2 ? 199 : i==3 ? 321 : 200,
                    i!=4,i==5 ? 3 : 1,i==6 ? 1 : 0,i!=7,i==8,i!=9,i==10,i==11 ? 2 : 1));
        assertFalse(r.take(id,owner,211,true));
    }

    @Test public void lateFlightPreservesTheOriginalWatchdog() {
        for (float delay:new float[]{0,16,32,48,48.49f,63.1f,64}) {
            var reveal=EntryPolicy.Reveal.admitted(delay);
            assertNotNull(reveal);
            assertEquals(0,reveal.travel(0),0);
            assertEquals(0,reveal.phase(0,false,false),0);
            float max=EntryPolicy.Reveal.DEADLINE-delay;
            assertEquals(1,reveal.phase(max,true,true),0);
            assertEquals(1,reveal.travel(max),0);
            assertEquals(1,reveal.sample(max),0);
        }
        assertNull(EntryPolicy.Reveal.admitted(65));
        assertNull(EntryPolicy.Reveal.admitted(-1));
        assertNull(EntryPolicy.Reveal.admitted(Float.NaN));
    }

    private static SideArrival opening(boolean paired,int mode) {
        SideArrival gate=new SideArrival(42,1,0,1000);
        assertTrue(gate.arm(42,1,1100));
        if (paired) gate.pair(1090);
        assertTrue(gate.advise(mode,0,1,true,1110));
        assertTrue(gate.match(mode,0,1,true,1120));
        return gate;
    }

    @Test public void traversalMayOnlyUseTheRealOpenReceiptOnce() {
        Object root=new Object();
        SideArrival gate=opening(true,1);
        assertEquals(-1,gate.afterTraversal(1,root,root,1,1122));
        gate.confirm(12345);
        assertEquals(12345,gate.afterTraversal(1,root,root,1,1123));
        assertTrue(gate.commit(1,1123));
        assertTrue(gate.focusInTransit(1,root,root,12345));
        assertEquals(-1,gate.afterTraversal(1,root,root,1,1124));
        assertFalse(gate.commit(1,1125));
    }

    @Test public void traversalCannotChangeRootRotationOrDeadline() {
        Object root=new Object();
        SideArrival gate=opening(true,1);
        gate.confirm(12345);
        assertEquals(-1,gate.afterTraversal(1,root,new Object(),1,1121));
        assertEquals(-1,gate.afterTraversal(1,null,null,1,1121));
        assertEquals(-1,gate.afterTraversal(3,root,root,1,1121));
        assertEquals(-1,gate.afterTraversal(1,root,root,3,1121));
        assertEquals(-1,gate.afterTraversal(1,root,root,1,1119));
        assertEquals(-1,gate.afterTraversal(1,root,root,1,1091+SideArrival.PAIR_MS));
        assertFalse(gate.commit(1,1091+SideArrival.PAIR_MS));
    }

    @Test public void traversalLeavesUnpairedAndReturningTasksOnQueue() {
        Object root=new Object();
        for (SideArrival gate:new SideArrival[]{opening(false,1),opening(true,3)}) {
            gate.confirm(12345);
            assertEquals(-1,gate.afterTraversal(1,root,root,1,1121));
            assertTrue(gate.commit(1,1122));
        }
    }

    @Test public void queueOrMountWinningMakesFrameHarmless() {
        Object root=new Object();
        SideArrival gate=opening(true,1);
        gate.confirm(12345);
        assertTrue(gate.commit(1,1121));
        assertEquals(-1,gate.afterTraversal(1,root,root,1,1122));
    }

    @Test public void confirmedAtAnyHostBoundaryCommitsOnlyOnce() {
        for (int stage=SideArrival.BEGIN;stage<=SideArrival.BOTH_LAYOUTS;stage++) {
            SideArrival gate=new SideArrival(42,1,0,1000);
            Object token=new Object();
            assertTrue(gate.arm(42,1,1100));
            assertTrue(gate.match(1,0,1,true,1110));
            for (int i=1;i<=5;i++) {
                if (i==stage) gate.confirm(100);
                assertEquals(i==stage,gate.progress(i,token,token,0,1,1110+i));
                if (i==stage) {
                    assertEquals(100,gate.beforeGrips(token,token,0,1,1110+i));
                    assertTrue(gate.commit(1,1110+i));
                }
            }
            assertFalse(gate.commit(1,1120));
        }
    }

    @Test public void skippedOrMismatchedHostCannotUseTheCommit() {
        SideArrival gate=new SideArrival(42,1,0,1000);
        Object token=new Object();
        assertTrue(gate.arm(42,1,1100));
        assertTrue(gate.match(1,0,1,true,1110));
        assertFalse(gate.progress(1,token,token,0,1,1111));
        gate.confirm(99);
        assertFalse(gate.progress(1,token,token,0,1,1120));
        assertFalse(gate.progress(2,token,new Object(),0,1,1120));
        assertFalse(gate.progress(2,token,token,10,1,1120));
        assertFalse(gate.progress(2,token,token,0,3,1120));
        assertFalse(gate.progress(3,token,token,0,1,1120));
        assertTrue(gate.commit(1,1121));
        assertFalse(gate.progress(2,token,token,0,1,1122));
    }

    @Test public void installNeverExtendsTheTimeoutOrAdvancesNotifications() {
        SideArrival gate=new SideArrival(42,1,0,1000);
        Object token=new Object();
        assertTrue(gate.arm(42,1,1100));
        assertTrue(gate.match(1,0,1,true,1110));
        for (int i=1;i<=5;i++) assertFalse(gate.progress(i,token,token,0,1,1110+i));
        gate.confirm(99);
        assertFalse(gate.progress(6,token,token,0,1,1130));
        assertFalse(gate.commit(1,1341));
        SideArrival pull=new SideArrival.Target(1,0,12,20,300,400,null).observe(1,1000,1050,null);
        assertTrue(pull.match(1,0,1,true,1100));
        pull.confirm(5);
        assertFalse(pull.progress(1,token,token,0,1,1101));
        assertTrue(pull.commit(1,1101));
    }

    @Test public void adviceCanOnlyCloseOnceAndCannotStartThePeer() {
        SideArrival gate=new SideArrival(42,1,0,1000);
        Object token=new Object();
        assertFalse(gate.advise(1,0,1,true,1001));
        assertTrue(gate.arm(42,1,1100));
        assertTrue(gate.advise(1,0,1,true,1110));
        assertFalse(gate.advise(1,0,1,true,1111));
        assertFalse(gate.commit(1,1112));
        assertTrue(gate.match(1,0,1,true,1113));
        assertFalse(gate.needsReady());
        assertEquals(-1,gate.beforeGrips(token,token,0,1,1114));
        gate.confirm(100);
        assertEquals(100,gate.beforeGrips(token,token,0,1,1115));
        assertTrue(gate.commit(1,1116));
    }

    @Test public void rejectStaleOrUnrelatedAdviceWithoutStealingTheNormalReply() {
        SideArrival gate=new SideArrival(42,1,0,1000);
        assertTrue(gate.arm(42,1,1100));
        assertFalse(gate.advise(3,0,1,true,1100));
        assertFalse(gate.advise(1,0,1,false,1101));
        assertFalse(gate.advise(1,1,1,true,1101));
        assertFalse(gate.advise(1,0,2,true,1101));
        assertFalse(gate.advise(1,0,1,true,1099));
        assertFalse(gate.advise(1,0,1,true,1341));
        assertTrue(gate.match(1,0,1,true,1120));
        assertTrue(gate.needsReady());
        assertFalse(gate.advise(1,0,1,true,1121));
        assertTrue(gate.commit(1,1122));
        assertFalse(gate.needsReady());
    }

    @Test public void adviceDoesNotExtendCommitDeadlineAndNeverTargetsANotification() {
        SideArrival gate=new SideArrival(42,1,0,1000);
        assertTrue(gate.arm(42,1,1100));
        assertTrue(gate.advise(1,0,1,true,1340));
        assertFalse(gate.match(1,0,1,true,1341));
        SideArrival pull=new SideArrival.Target(1,0,12,20,300,400,null).observe(1,1000,1050,null);
        assertFalse(pull.advise(1,0,1,true,1100));
        assertTrue(pull.match(1,0,1,true,1100));
        assertFalse(pull.needsReady());
    }

    @Test public void focusedPeerRequiresTheActualPairedOpenCommit() {
        Object front=new Object();
        SideArrival gate=new SideArrival(42,1,0,1000);
        assertTrue(gate.arm(42,1,1100));
        gate.pair(1090);
        assertTrue(gate.advise(1,0,1,true,1110));
        assertTrue(gate.match(1,0,1,true,1120));
        assertFalse(gate.focusInTransit(1,front,front,-1));
        gate.confirm(450000);
        assertFalse(gate.focusInTransit(1,front,front,450000));
        assertTrue(gate.commit(1,1122));
        assertTrue(gate.focusInTransit(1,front,front,450000));
        assertFalse(gate.focusInTransit(1,front,front,450001));
        assertFalse(gate.focusInTransit(1,front,new Object(),450000));
        assertFalse(gate.focusInTransit(1,null,null,450000));
        assertFalse(gate.focusInTransit(3,front,front,450000));
        assertFalse(gate.commit(1,1123));
    }

    @Test public void staleUnpairedAndReturningLaunchesCannotBorrowFocus() {
        Object front=new Object();
        for (int variant=0;variant<4;variant++) {
            SideArrival gate=new SideArrival(42,1,0,1000);
            assertTrue(gate.arm(42,1,1100));
            if (variant!=0) gate.pair(1090);
            if (variant!=1) assertTrue(gate.advise(1,0,1,true,1110));
            assertTrue(gate.match(variant==2 ? 3 : 1,0,1,true,1120));
            gate.confirm(450000);
            assertEquals(variant!=3,gate.commit(1,variant==3 ? 1511 : 1122));
            assertFalse(gate.focusInTransit(1,front,front,450000));
        }
    }

    @Test public void onlyTheConfirmedIncomingRootCanStartDuringRegistration() {
        Object front=new Object();
        SideArrival watcher=new SideArrival(42,1,0,1000);
        assertTrue(watcher.arm(42,1,1100));
        assertTrue(watcher.match(1,0,1,true,1120));
        assertEquals(-1,watcher.beforeGrips(front,front,0,1,1122));
        watcher.confirm(450000);
        assertEquals(-1,watcher.beforeGrips(front,new Object(),0,1,1122));
        assertEquals(-1,watcher.beforeGrips(null,null,0,1,1122));
        assertEquals(-1,watcher.beforeGrips(front,front,2,1,1122));
        assertEquals(-1,watcher.beforeGrips(front,front,0,2,1122));
        assertEquals(-1,watcher.beforeGrips(front,front,0,1,1119));
        assertEquals(450000,watcher.beforeGrips(front,front,0,1,1122));
        assertTrue(watcher.commit(1,1122));
        assertEquals(-1,watcher.beforeGrips(front,front,0,1,1123));
        assertFalse(watcher.commit(1,1123));
    }

    @Test public void earlyCheckCannotReviveOrStealAnArrival() {
        Object front=new Object();
        SideArrival watcher=new SideArrival(42,1,0,1000);
        assertTrue(watcher.arm(42,1,1100));
        watcher.confirm(1);
        assertEquals(-1,watcher.beforeGrips(front,front,0,1,1110));
        assertTrue(watcher.match(1,0,1,true,1120));
        assertEquals(-1,watcher.beforeGrips(front,front,0,1,1341));
        assertFalse(watcher.commit(1,1341));
        SideArrival pull=new SideArrival.Target(1,0,12,20,300,400,null).observe(1,1000,1050,null);
        assertTrue(pull.match(1,0,1,true,1100));
        pull.confirm(5);
        assertEquals(-1,pull.beforeGrips(front,front,0,1,1101));
        assertTrue(pull.commit(1,1101));
    }

    @Test public void lateRefreshCannotReviveAnExpiredWatch() {
        SideArrival gate=new SideArrival(42,1,0,1000);
        assertFalse(gate.requestReplacement(42,1,999));
        assertFalse(gate.requestReplacement(42,1,80999));
        assertTrue(gate.refresh(42,1,80999));
        assertTrue(gate.needsReplacement(81000));
        assertFalse(gate.requestReplacement(42,1,81000));
        assertTrue(gate.requestReplacement(42,1,81499));
        assertFalse(gate.refresh(42,1,81500));
        assertFalse(gate.refresh(42,1,92000));
        assertTrue(gate.requestReplacement(42,1,92000));
        assertFalse(gate.arm(42,1,92001));
        assertFalse(gate.requestReplacement(42,1,92499));
    }

    @Test public void soloObserverCanBeReplacedButNeverRevived() {
        var old=new SideArrival(42,1,0,100);
        assertFalse(SideArrival.due(-1,100000));
        assertFalse(SideArrival.due(100,99));
        assertFalse(SideArrival.due(100,80099));
        assertTrue(SideArrival.due(100,80100));
        assertFalse(old.replaceSolo(42,1,80099,80100,true,true,12));
        assertTrue(old.replaceSolo(42,1,92000,92002,true,true,12));
        assertFalse(old.arm(42,1,92004));
        assertFalse(old.replaceSolo(42,1,92004,92005,true,true,12));
        var fresh=new SideArrival(42,1,0,92002);
        assertTrue(fresh.arm(42,1,92010));
        assertFalse(fresh.arm(42,1,92011));
        assertTrue(conversion(fresh,92020));
    }

    @Test public void soloObserverRequiresTimelyOriginalUnpairedOpening() {
        for (int i=0;i<8;i++) {
            var gate=new SideArrival(42,1,0,100);
            if (i==7) assertTrue(gate.arm(42,1,500));
            assertFalse(gate.replaceSolo(i==0?41:42,i==1?0:1,92000,i==2?91999:i==3?92241:92001,
                    i!=4,i!=5,i==6?-1:12));
        }
    }

    @Test public void replacementRequiresOriginalUnselectedPicker() {
        SideArrival gate=new SideArrival(42,1,0,0);
        assertFalse(gate.requestReplacement(24,1,89000));
        assertFalse(gate.requestReplacement(42,0,89000));
        assertFalse(new SideArrival(42,1,-1,0).requestReplacement(42,1,89000));
        assertFalse(new SideArrival(42,1,0,-1).requestReplacement(42,1,89000));
        assertTrue(gate.requestReplacement(42,1,89000));
        assertTrue(gate.arm(42,1,89001));
        assertFalse(gate.requestReplacement(42,1,91000));
    }

    @Test public void centeredPortraitCoverRequiresExactOpeningAndNoPeer() {
        SideArrival.Target t=new SideArrival.Target(0,0,241,444,718,1033);
        assertFalse(t.committed);
        assertNull(t.observe(1,200,206,null));
        assertNull(t.observe(0,200,561,null));
        SideArrival gate=t.observe(0,200,206,null);
        assertNotNull(gate);
        assertFalse(gate.match(3,0,0,true,210));
        assertFalse(gate.match(1,1,0,true,210));
        assertFalse(gate.match(1,0,0,false,210));
        assertTrue(gate.match(1,0,0,true,220));
        assertTrue(t.exact(0,0,241,444,718,1033));
        assertFalse(t.exact(1,0,241,444,718,1033));
        assertFalse(t.exact(0,1,241,444,718,1033));
        assertFalse(t.exact(0,0,241,443,718,1033));
        assertFalse(t.exact(0,0,241,444,718,1032));
        assertTrue(gate.commit(0,275));
    }

    @Test public void peerPlanMustStillBelongToThisUserAndThisTarget() {
        assertNull(new SideArrival.Target(1,1,1159,156,718,888).observe(1,200,201,plan));
        assertNull(new SideArrival.Target(1,0,601,156,718,888).observe(1,200,201,plan));
        assertNotNull(new SideArrival.Target(1,0,1159,156,718,888).observe(1,200,201,plan));
    }

    private final SideArrival gate=new SideArrival(10,1,0,100);
    private final SideLanding.Plan plan=new SideLanding.Plan(100,1,1920,1200,718,888,1159,
            new Object(),0,601,156,718,888);

    @Test public void deferredOpenInAnEmptySlotCannotStartASlide() {
        SideLanding.Plan free=new SideLanding.Plan(100,1,1920,1200,718,888,1159,
                new Object(),0,406,156,718,888);
        var target=new SideArrival.Target(1,0,1159,156,718,888,free,true);
        assertTrue(target.deferred);
        assertFalse(target.paired);
        assertFalse(new SideArrival.Target(1,0,1159,156,718,888,free).deferred);
        assertFalse(new SideArrival.Target(1,1,1159,156,718,888,free,true).deferred);
        assertFalse(new SideArrival.Target(1,0,1158,156,718,888,free,true).deferred);
        assertFalse(new SideArrival.Target(0,0,1159,156,718,888,free,true).deferred);
        assertFalse(new SideArrival.Target(1,0,1159,156,718,888,null,true).deferred);
        var overlap=new SideArrival.Target(1,0,1159,156,718,888,plan,true);
        assertTrue(overlap.deferred);
        assertTrue(overlap.paired);
    }

    @Test public void onlyAnExactOverlappingPeerSharesTheCardClock() {
        assertTrue(new SideArrival.Target(1,0,1159,156,718,888,plan).paired);
        assertFalse(new SideArrival.Target(1,0,1159,156,718,888).paired);
        assertFalse(new SideArrival.Target(1,1,1159,156,718,888,plan).paired);
        assertFalse(new SideArrival.Target(0,0,1159,156,718,888,plan).paired);
        assertFalse(new SideArrival.Target(1,0,1160,156,718,888,plan).paired);
        SideLanding.Plan adjacent=new SideLanding.Plan(100,1,1920,1200,718,888,1159,
                new Object(),0,441,156,718,888);
        assertFalse(new SideArrival.Target(1,0,1159,156,718,888,adjacent).paired);
    }

    @Test public void isolatedLaunchExcludesMergedReorderedAndRotatingPeers() {
        assertTrue(SideArrival.isolatedOpen(1,0,1,1,true,1,1));
        assertFalse(SideArrival.isolatedOpen(3,0,1,1,true,1,1));
        assertFalse(SideArrival.isolatedOpen(1,1,1,1,true,1,1));
        assertFalse(SideArrival.isolatedOpen(1,0,2,1,true,1,1));
        assertFalse(SideArrival.isolatedOpen(1,0,1,2,true,1,1));
        assertFalse(SideArrival.isolatedOpen(1,0,1,1,false,1,1));
        assertFalse(SideArrival.isolatedOpen(1,0,1,1,true,0,1));
        assertFalse(SideArrival.isolatedOpen(1,0,1,1,true,-1,-1));
    }

    @Test public void linkedActivityMayLeaveOnceWithoutClearingThePreview() {
        SideArrival.Exit exit=new SideArrival.Exit();
        assertTrue(exit.link());
        assertFalse(exit.link());
        assertFalse(exit.faded());
        assertFalse(exit.link());
        assertTrue(exit.release());
        assertFalse(exit.link());
    }

    @Test public void lateLinkCannotCloseAnAlreadyFadedOrUnrelatedPicker() {
        SideArrival.Exit plain=new SideArrival.Exit();
        assertTrue(plain.faded());
        assertFalse(plain.link());
        SideArrival.Exit reordered=new SideArrival.Exit();
        assertFalse(reordered.release());
        assertTrue(reordered.link());
        assertFalse(reordered.link());
        assertTrue(reordered.faded());
    }

    @Test public void linkedExitJoinsBothOrdersOnlyOnce() {
        SideArrival.Exit slow=new SideArrival.Exit();
        slow.link();
        assertFalse(slow.faded());
        assertTrue(slow.release());
        assertFalse(slow.release());
        assertFalse(slow.faded());
        SideArrival.Exit fast=new SideArrival.Exit();
        fast.link();
        assertFalse(fast.release());
        assertTrue(fast.faded());
        assertFalse(fast.release());
    }

    @Test public void plainFadeDoesNotWaitForAnUnrelatedReply() {
        SideArrival.Exit plain=new SideArrival.Exit();
        assertTrue(plain.faded());
        plain.link();
        assertFalse(plain.release());
        assertFalse(plain.faded());
    }

    @Test public void pullsOnlyObserveTheExactFreshOpenOnce() {
        SideArrival pull=SideArrival.pull(plan,1,1159,156,718,888,300,312);
        assertNotNull(pull);
        assertFalse(pull.arm(10,1,312));
        assertFalse(pull.match(3,0,1,true,320));
        assertFalse(pull.match(1,0,3,true,320));
        assertFalse(pull.match(1,1,1,true,320));
        assertFalse(pull.match(1,0,1,false,320));
        assertTrue(pull.match(1,0,1,true,320));
        assertTrue(pull.commit(1,345));
        assertFalse(pull.commit(1,346));
    }

    @Test public void pullCannotUseChangedRectOrLateShellPrediction() {
        assertNull(SideArrival.pull(plan,1,601,156,718,888,300,310));
        assertNull(SideArrival.pull(plan,1,1159,156,719,888,300,310));
        assertNull(SideArrival.pull(plan,3,1159,156,718,888,300,310));
        assertNull(SideArrival.pull(plan,1,1159,156,718,888,300,299));
        assertNull(SideArrival.pull(plan,1,1159,156,718,888,300,661));
        assertNull(SideArrival.pull(plan,1,1159,156,718,888,99,320));
        assertNull(SideArrival.pull(plan,1,1159,156,718,888,8100,8101));
        SideArrival pull=SideArrival.pull(plan,1,1159,156,718,888,300,530);
        assertTrue(pull.match(1,0,1,true,536));
        assertFalse(pull.commit(1,661));
    }
    @Test public void slowPullHasItsOwnBoundedWindow() {
        SideArrival pull=SideArrival.pull(plan,1,1159,156,718,888,300,590);
        assertTrue(pull.match(1,0,1,true,630));
        assertTrue(pull.commit(1,660));
        assertTrue(gate.arm(10,1,300));
        assertFalse(gate.match(1,0,1,true,590));
    }
    @Test public void oneSelectionPerOpening() {
        assertFalse(gate.arm(11,1,100));
        assertFalse(gate.arm(10,3,100));
        assertFalse(gate.arm(10,1,99));
        assertFalse(gate.arm(10,1,90101));
        assertTrue(gate.arm(10,1,90100));
        assertFalse(gate.arm(10,1,90100));
    }
    @Test public void exactOpeningOnly() {
        assertFalse(gate.match(1,0,1,true,100));
        assertTrue(gate.arm(10,1,110));
        assertFalse(gate.match(1,0,1,false,120));
        assertFalse(gate.match(1,10,1,true,120));
        assertFalse(gate.match(1,0,2,true,120));
        assertFalse(gate.match(6,0,1,true,120));
        assertFalse(gate.commit(1,120));
        assertTrue(gate.match(1,0,1,true,121));
        assertFalse(gate.match(3,0,1,true,122));
        assertTrue(gate.commit(1,210));
        assertFalse(gate.commit(1,211));
    }
    @Test public void reorderedOrLateCallbackCannotSignal() {
        assertTrue(gate.arm(10,1,120));
        assertFalse(gate.match(3,0,1,true,119));
        assertTrue(gate.match(3,0,1,true,125));
        assertFalse(gate.commit(1,124));
        assertFalse(gate.commit(3,126));
        assertFalse(gate.commit(1,120+SideArrival.WAIT_MS+1));
    }
    @Test public void onlyExactFreshDragMaySuppressSecondaryMotion() {
        assertFalse(SideArrival.anchor(1,true,true,1,1,130,129));
        assertFalse(SideArrival.anchor(1,true,true,1,2,130,140));
        assertFalse(SideArrival.anchor(1,false,true,1,1,130,140));
        assertFalse(SideArrival.anchor(1,true,false,1,1,130,140));
        assertFalse(SideArrival.anchor(3,true,true,1,1,130,140));
        assertFalse(SideArrival.anchor(1,true,true,1,1,130,371));
        assertTrue(SideArrival.anchor(1,true,true,1,1,130,140));
    }
    @Test public void landedBoundsStayAtFullScaleThroughHostFade() {
        DockLaunch pose=new DockLaunch(10,1,201,171,718,888,130);
        assertEquals(201,pose.fromX,0); assertEquals(171,pose.fromY,0);
        assertEquals(pose.fromX,pose.toX,0); assertEquals(pose.fromY,pose.toY,0);
        assertEquals(1,pose.fromScale,0); assertEquals(1,pose.toScale,0);
        assertEquals(100,pose.boundsDuration(300,100));
        assertEquals(300,pose.boundsDuration(300,150));
    }
}
