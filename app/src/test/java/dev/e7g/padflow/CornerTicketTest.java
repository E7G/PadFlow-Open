package dev.e7g.padflow;

import org.junit.Test;
import static org.junit.Assert.*;
import static dev.e7g.padflow.MotionTest.*;
import static dev.e7g.padflow.Motion.Grip.MOVE;

public class CornerTicketTest {
    @Test public void idleRetryOnlyAfterExpiryForSameLandscapeColumn() {
        for (int side=0;side<=1;side++) {
            var r=new RecentLanding.Reserve(new RecentLanding.Stage(0,1,718,888,side,100));
            for (long now:new long[]{99,100,10099,10100,60099,60100,90000}) {
                assertEquals(now>=10100 && now<60100,r.retry(now,0,1,side,718,888));
                assertFalse(r.retry(now,10,1,side,718,888));
                assertFalse(r.retry(now,0,1,1-side,718,888));
                assertFalse(r.retry(now,0,1,side,719,888));
                assertFalse(r.retry(now,0,1,side,718,887));
                assertFalse(r.retry(now,0,0,side,718,888));
            }
            assertFalse(r.accepts(new RecentLanding.Stage(0,1,718,888,side,10100),10100));
        }
        var portrait=new RecentLanding.Reserve(new RecentLanding.Stage(0,0,718,888,1,100));
        assertFalse(portrait.retry(10100,0,0,1,718,888));
    }

    @Test public void spareGripOnlyServesItsOwnValidColumn() {
        for (int source=-1;source<=2;source++) {
            var r=new RecentLanding.Reserve(new RecentLanding.Stage(0,1,718,888,source,100));
            for (int side=-1;side<=2;side++) {
                var target=new RecentLanding.Stage(0,1,718,888,side,200);
                assertEquals(source==side && (side==0 || side==1),r.accepts(target,240));
            }
        }
    }

    @Test public void reserveDoesNotRenewTheIncomingStage() {
        RecentLanding.Reserve r=new RecentLanding.Reserve(new RecentLanding.Stage(0,1,718,888,1,100));
        RecentLanding.Stage incoming=new RecentLanding.Stage(0,1,718,888,1,9800);
        assertTrue(r.accepts(incoming,10040));
        assertFalse(r.accepts(incoming,10041));
        assertFalse(r.accepts(incoming,9799));
        assertFalse(r.accepts(new RecentLanding.Stage(0,1,718,888,1,99),200));
        assertFalse(r.accepts(new RecentLanding.Stage(0,1,718,888,1,10080),10100));
    }

    @Test public void reserveCannotCrossUserSideRotationOrBounds() {
        RecentLanding.Reserve r=new RecentLanding.Reserve(new RecentLanding.Stage(0,1,718,888,1,100));
        assertFalse(r.accepts(null,201));
        assertFalse(r.accepts(new RecentLanding.Stage(10,1,718,888,1,200),201));
        assertFalse(r.accepts(new RecentLanding.Stage(0,0,718,888,1,200),201));
        assertFalse(r.accepts(new RecentLanding.Stage(0,1,719,888,1,200),201));
        assertFalse(r.accepts(new RecentLanding.Stage(0,1,718,889,1,200),201));
        assertFalse(r.accepts(new RecentLanding.Stage(0,1,718,888,0,200),201));
    }

    private final CornerTicket hints=new CornerTicket();

    @Test public void centralReleaseIsOptionalValidatedAndSingleUse() {
        for (long end:new long[]{-1,119,160,171}) {
            CornerTicket ticket=new CornerTicket();
            RecentLanding landing=new RecentLanding();
            ticket.offer(7,1,100,110,true);
            assertTrue(ticket.deliver(7,110,115,landing));
            assertTrue(ticket.pressedAt(1,7,100,120,170,170,end,-1));
            var first=ticket.claimPress(7,landing,180,180);
            assertEquals(120,first.down());
            assertEquals(end==160?160:-1,first.centerUp());
            assertSame(CornerTicket.Press.NONE,ticket.claimPress(7,landing,180,180));
        }
    }

    @Test public void tileOnlyAcceptsOneCompletePress() {
        DockLaunch.Contact c=new DockLaunch.Contact();
        assertFalse(c.receive(0,50,50,0,100,100,224,277,12));
        assertTrue(c.active());
        assertFalse(c.receive(2,50,54,0,103,103,224,277,12));
        assertTrue(c.receive(1,50,80,0,105,100,224,277,12));
        assertFalse(c.active());
        assertFalse(c.receive(1,50,81,0,105,100,224,277,12));
        assertFalse(c.receive(0,82,82,0,105,100,224,277,12));
        assertFalse(c.active());
    }

    @Test public void interruptedTilePressCannotReviveOnUp() {
        for (int i=0;i<12;i++) {
            DockLaunch.Contact c=new DockLaunch.Contact();
            c.receive(0,50,50,0,219,100,224,277,12);
            int action=i==0?3:i==1?5:i==2?0:2;
            assertFalse(c.receive(action,i==3?51:50,i==4?49:i==5?231:60,i==6?1:0,
                    i==7?224:i==8?Float.NaN:i==9?200:219,i==10?-1:i==11?277:100,224,277,12));
            assertFalse(c.active());
            assertFalse(c.receive(1,50,70,0,219,100,224,277,12));
        }
    }

    @Test public void onlyTheOriginalLiftCanClaimOnePress() {
        for (boolean early:new boolean[]{true,false}) {
            CornerTicket ticket=new CornerTicket();
            RecentLanding window=new RecentLanding();
            ticket.offer(7,1,1100,1105,true);
            if (early) assertTrue(ticket.pressedAt(1,7,1100,123,1150,150,-1,-1));
            assertTrue(ticket.deliver(7,1170,1171,window));
            if (!early) assertTrue(ticket.pressedAt(1,7,1100,190,1200,200,-1,-1));
            assertFalse(ticket.pressedAt(1,7,1100,195,1200,200,-1,-1));
            assertEquals(-1,ticket.claimPress(7,new RecentLanding(),1300,300).down());
            assertEquals(early?123:190,ticket.claimPress(7,window,1300,300).down());
            assertEquals(-1,ticket.claimPress(7,window,1301,301).down());
            assertFalse(ticket.pressedAt(1,7,1100,302,1303,303,-1,-1));
        }
    }

    @Test public void wrongCornerCannotConsumeOrRedirectPendingContact() {
        for (int side=0;side<=1;side++) {
            CornerTicket ticket=new CornerTicket();
            RecentLanding owner=new RecentLanding();
            ticket.offer(7,side,100,100,true);
            assertTrue(ticket.deliver(7,110,110,owner));
            Runnable notify=()->{};
            assertTrue(ticket.awaitPress(7,owner,190,190,notify));
            assertFalse(ticket.pressedAt(1-side,7,100,160,220,220,210,210));
            assertFalse(ticket.pressedAt(-1,7,100,160,220,220,210,210));
            assertTrue(ticket.pressedAt(side,7,100,160,220,220,210,210));
            assertEquals(new CornerTicket.Press(160,210,side),ticket.claimPress(7,owner,230,230,notify));
            assertFalse(ticket.pressedAt(side,7,100,160,233,233,210,210));
        }
    }

    @Test public void tileReceiptsAreBoundedAndCannotCrossLaunches() {
        RecentLanding window=new RecentLanding();
        hints.offer(7,1,100,100,false);
        assertFalse(hints.pressedAt(1,7,100,150,170,170,-1,-1));
        hints.offer(7,0,200,200,true);
        assertFalse(hints.pressedAt(1,7,200,250,270,270,-1,-1));
        hints.offer(7,1,300,300,true);
        assertFalse(hints.pressedAt(1,8,300,310,340,340,-1,-1));
        assertFalse(hints.pressedAt(1,7,299,310,340,340,-1,-1));
        assertFalse(hints.pressedAt(1,7,300,350,340,340,-1,-1));
        assertFalse(hints.pressedAt(1,7,300,299,340,340,-1,-1));
        assertFalse(hints.pressedAt(1,7,300,500,621,621,-1,-1));
        assertTrue(hints.pressedAt(1,7,300,310,340,340,-1,-1));
        assertTrue(hints.deliver(7,341,341,window));
        hints.offer(7,1,350,350,true);
        assertTrue(hints.deliver(7,353,355,new RecentLanding()));
        assertEquals(-1,hints.claimPress(7,window,400,400).down());
        hints.offer(8,1,500,500,true);
        assertTrue(hints.deliver(8,503,505,window));
        assertTrue(hints.pressedAt(1,8,500,530,540,540,-1,-1));
        assertEquals(-1,hints.claimPress(8,window,851,851).down());
    }

    @Test public void fadeOnlyDrainsAnExistingPressOnce() {
        DockLaunch.Contact c=new DockLaunch.Contact();
        assertEquals(0,c.drain(100,248));
        c.receive(0,120,120,0,60,50,224,277,12);
        assertEquals(0,c.drain(119,248));
        assertEquals(32,c.drain(190,248));
        assertEquals(0,c.drain(195,248));
        assertTrue(c.receive(1,120,222,0,60,50,224,277,12));
        assertEquals(0,c.drain(224,248));
    }

    @Test public void fadeCannotExtendTheTapOrAcquireAnotherStream() {
        for (int action:new int[]{0,1,2,3,5}) {
            DockLaunch.Contact c=new DockLaunch.Contact();
            c.receive(0,120,120,0,60,50,224,277,12);
            assertEquals(32,c.drain(190,248));
            assertFalse(c.receive(action,120,action==1 ? 223 : 202,0,
                    action==2 ? 98 : 60,50,224,277,12));
            assertFalse(c.active());
            assertFalse(c.receive(1,120,220,0,60,50,224,277,12));
        }
        DockLaunch.Contact old=new DockLaunch.Contact();
        old.receive(0,120,120,0,60,50,224,277,12);
        assertEquals(11,old.drain(289,248));
        assertFalse(old.receive(1,120,301,0,60,50,224,277,12));
    }

    @Test public void heldAcrossFadeKeepsItsOwnDeadlineAndCannotRenew() {
        DockLaunch.Contact c=new DockLaunch.Contact();
        c.receive(0,382,382,0,100,110,224,277,12);
        assertEquals(92,c.drain(455,188));
        assertTrue(c.draining());
        assertFalse(c.receive(2,382,510,0,101,110,224,277,12));
        assertEquals(0,c.drain(511,211));
        assertTrue(c.receive(1,382,512,0,101,110,224,277,12));
        assertFalse(c.receive(0,515,515,0,101,110,224,277,12));
    }

    @Test public void drainIsBoundedByPressAndLaunchEvenAtTheBoundary() {
        for (int age:new int[]{-1,80,260,280,281}) {
            DockLaunch.Contact c=new DockLaunch.Contact();
            c.receive(0,200,200,0,60,50,224,277,12);
            assertEquals(age==80 ? 105 : age==260 ? 20 : 0,c.drain(275,age));
            assertEquals(age==80 || age==260,c.draining());
        }
    }

    @Test public void onlyFreshCompletedDrainCanBridgeLongerThanOrdinaryGrace() {
        RecentLanding owner=crossed();
        Runnable post=()->{};
        assertTrue(hints.awaitPress(7,owner,1175,442,post));
        assertFalse(hints.pressedAt(1,7,1000,382,1250,517,512,-1));
        assertFalse(hints.pressedAt(1,7,1000,382,1250,517,512,511));
        assertFalse(hints.pressedAt(1,7,1000,382,1250,517,-1,518));
        assertFalse(hints.pressedAt(1,7,1000,382,1250,517,-1,484));
        assertFalse(hints.pressedAt(1,7,1000,443,1250,517,-1,512));
        assertFalse(hints.pressedAt(1,7,1000,330,1250,517,-1,512));
        assertTrue(hints.pressedAt(1,7,1000,382,1250,517,-1,512));
        assertEquals(new CornerTicket.Press(382,-1,1),hints.claimPress(7,owner,1251,518,post));
        assertEquals(CornerTicket.Press.NONE,hints.claimPress(7,owner,1252,519,post));
    }

    @Test public void heldReceiptBoundsApplyAtClaimToo() {
        for (int lag:new int[]{0,1,32,33}) {
            CornerTicket h=new CornerTicket();
            RecentLanding owner=new RecentLanding();
            h.offer(7,1,1000,1005,true);
            assertTrue(h.deliver(7,1070,1075,owner));
            Runnable post=()->{};
            assertTrue(h.awaitPress(7,owner,1150,450,post));
            assertFalse(h.pressedAt(1,7,1000,415,1279,579,574,574));
            assertFalse(h.pressedAt(1,7,1000,415,1278,579,574,574));
            assertFalse(h.pressedAt(1,7,1000,415,1279,578,574,574));
            assertTrue(h.pressedAt(1,7,1000,415,1246,546,546,546));
            assertEquals(lag<=32 ? 415 : -1,
                    h.claimPress(7,owner,1246+lag,546+lag,post).down());
        }
    }

    private RecentLanding crossed() {
        RecentLanding owner=new RecentLanding();
        hints.offer(7,1,1000,1005,true);
        assertTrue(hints.deliver(7,1070,1075,owner));
        return owner;
    }

    @Test public void completeTapCanCrossFinishOnceOnTheSameWindow() {
        RecentLanding owner=crossed();
        int[] calls={0};
        Runnable post=()->calls[0]++;
        assertTrue(hints.awaitPress(7,owner,1180,780,post));
        assertFalse(hints.awaitPress(7,owner,1181,781,post));
        assertFalse(hints.pressedAt(1,7,1000,781,1190,790,-1,-1)); // a new DOWN
        assertFalse(hints.pressedAt(1,7,1000,735,1179,790,-1,-1));
        assertFalse(hints.pressedAt(1,7,1000,735,1190,779,-1,-1));
        assertEquals(0,calls[0]);
        assertTrue(hints.pressedAt(1,7,1000,735,1190,790,-1,-1));
        assertFalse(hints.pressedAt(1,7,1000,735,1192,792,-1,-1));
        assertEquals(1,calls[0]);
        assertEquals(-1,hints.claimPress(7,owner,1195,795).down());
        assertEquals(-1,hints.claimPress(7,owner,1195,795,()->{}).down());
        assertEquals(-1,hints.claimPress(7,new RecentLanding(),1195,795,post).down());
        assertEquals(735,hints.claimPress(7,owner,1244,844,post).down());
        assertEquals(-1,hints.claimPress(7,owner,1244,844,post).down());
    }

    @Test public void slowDispatchCannotExtendEitherClockOrTheOriginalTicket() {
        RecentLanding owner=crossed();
        Runnable post=()->{};
        assertTrue(hints.awaitPress(7,owner,1180,780,post));
        assertFalse(hints.pressedAt(1,7,1000,730,1245,840,-1,-1));
        assertFalse(hints.pressedAt(1,7,1000,730,1240,845,-1,-1));
        assertTrue(hints.pressedAt(1,7,1000,730,1240,840,-1,-1));
        assertEquals(-1,hints.claimPress(7,owner,1245,845,post).down());
        hints.offer(8,1,1500,1505,true);
        assertTrue(hints.deliver(8,1520,1530,owner));
        assertTrue(hints.awaitPress(8,owner,1790,1390,post));
        assertFalse(hints.pressedAt(1,8,1500,1362,1821,1421,-1,-1));
    }

    @Test public void aNewTaskOrNativePressWinsEvenAfterPosting() {
        RecentLanding owner=crossed();
        Runnable post=()->{};
        assertFalse(hints.awaitPress(8,owner,1180,780,post));
        assertFalse(hints.awaitPress(7,new RecentLanding(),1180,780,post));
        assertTrue(hints.awaitPress(7,owner,1180,780,post));
        hints.cancelWait(()->{});
        assertTrue(hints.pressedAt(1,7,1000,730,1190,790,-1,-1));
        hints.cancelWait(post);
        assertEquals(-1,hints.claimPress(7,owner,1191,791,post).down());
        assertFalse(hints.pressedAt(1,7,1000,730,1192,792,-1,-1));
        hints.offer(7,1,1300,1305,true);
        assertTrue(hints.deliver(7,1310,1320,owner));
        assertTrue(hints.awaitPress(7,owner,1390,990,post));
        hints.offer(7,1,1400,1402,true);
        assertTrue(hints.deliver(7,1410,1420,owner));
        assertFalse(hints.pressedAt(1,7,1300,975,1421,1021,-1,-1));
        assertTrue(hints.pressedAt(1,7,1400,1018,1422,1022,-1,-1));
        assertFalse(hints.awaitPress(7,owner,1423,1023,post));
        assertEquals(-1,hints.claimPress(7,owner,1423,1023,post).down());
        assertEquals(1018,hints.claimPress(7,owner,1424,1024).down());
    }

    @Test public void firstWindowOffersOnceForAnEmptyFocusedShell() {
        RecentLanding.FirstWindow first=new RecentLanding.FirstWindow();
        assertFalse(first.due(500));
        assertFalse(first.offer(-1,true,true,true));
        assertFalse(first.offer(0,false,true,true));
        assertFalse(first.offer(0,true,false,true));
        assertFalse(first.offer(0,true,true,false));
        assertTrue(first.offer(100,true,true,true));
        assertFalse(first.offer(200,true,true,true));
        assertFalse(first.begin(579));
        assertTrue(first.begin(580));
        assertFalse(first.begin(581));
        assertFalse(first.more(579));
        assertTrue(first.more(659));
        assertFalse(first.more(660));
    }

    @Test public void aRealWindowCancelsPendingAndRunningWork() {
        for (int phase=0;phase<3;phase++) {
            RecentLanding.FirstWindow first=new RecentLanding.FirstWindow();
            if (phase>0) assertTrue(first.offer(10,true,true,true));
            if (phase>1) assertTrue(first.begin(500));
            first.appeared();
            assertFalse(first.offer(503,true,true,true));
            assertFalse(first.due(503));
            assertFalse(first.begin(503));
            assertFalse(first.more(503));
        }
    }

    @Test public void lateWorkerNeverRestartsTheColdBudget() {
        RecentLanding.FirstWindow first=new RecentLanding.FirstWindow();
        assertTrue(first.offer(10,true,true,true));
        assertTrue(first.due(810));
        assertFalse(first.begin(811));
        assertFalse(first.more(812));
        assertFalse(first.offer(820,true,true,true));
    }

    @Test public void stageOnlyBeforeFirstVisibleAuthorizedSwipe() {
        RecentLanding l=new RecentLanding();
        assertNull(l.stage(0,1,1920,1200,1.75f,100));
        l.offer(1,100);
        assertNull(l.stage(0,1,1920,1200,1.75f,100));
        l.offer(1,100,true);
        assertNull(l.stage(0,1,1920,1200,1.75f,99));
        assertNotNull(l.stage(0,1,1920,1200,1.75f,220));
        assertNull(l.stage(0,1,1920,1200,1.75f,221));
        assertEquals(420,l.delay(230,true,true,true));
        assertNull(l.stage(0,1,1920,1200,1.75f,210));
        l.cancel();
        assertNull(l.stage(0,1,1920,1200,1.75f,210));
    }

    @Test public void preparedHeaderRequiresSameUserRotationSizeAndSide() {
        RecentLanding l=new RecentLanding();
        l.offer(0,100,true);
        RecentLanding.Stage s=l.stage(10,1,1920,1200,1.75f,120);
        assertTrue(s.matches(10,1,718,888,0,360));
        assertFalse(s.matches(10,1,718,888,0,361));
        assertFalse(s.matches(10,1,718,888,0,119));
        assertFalse(s.matches(0,1,718,888,0,150));
        assertFalse(s.matches(10,0,718,888,0,150));
        assertFalse(s.matches(10,1,718,888,-1,150));
        assertFalse(s.matches(10,1,718,888,1,150));
        assertFalse(s.matches(10,1,717,888,0,150));
        assertFalse(s.matches(10,1,718,887,0,150));
        assertTrue(l.pending());
    }

    @Test public void noHiddenHostForUnknownDisplayGeometry() {
        RecentLanding l=new RecentLanding();
        l.offer(1,500,true);
        assertNull(l.stage(-1,0,1200,1920,1.75f,510));
        assertNull(l.stage(0,2,1200,1920,1.75f,510));
        assertNull(l.stage(0,1,1200,1920,1.75f,510));
        assertNull(l.stage(0,1,1920,1200,2,510));
        assertNull(l.stage(0,0,1200,1921,1.75f,510));
        assertTrue(l.stage(0,0,1200,1920,1.75f,510).matches(0,0,718,1033,1,530));
    }

    @Test public void invisibleLaunchWaitsForVisibleGeometryAndFocus() {
        RecentLanding l=new RecentLanding();
        l.offer(1,100);
        assertEquals(-1,l.delay(101,false,false,false));
        assertEquals(-1,l.delay(200,true,false,true));
        assertEquals(220,l.delay(400,true,true,false));
        assertEquals(80,l.delay(615,true,true,true));
        assertEquals(-1,l.take(694,true,true));
        assertEquals(1,l.take(695,true,true));
        assertEquals(-1,l.take(700,true,true));
    }

    @Test public void hiddenOrCancelledLaunchDoesNotStealLaterFocus() {
        RecentLanding l=new RecentLanding();
        l.offer(0,50); l.delay(51,true,true,false);
        assertEquals(-1,l.delay(90,false,false,false));
        assertFalse(l.pending());
        assertEquals(-1,l.take(800,true,true));
        l.offer(1,900); l.delay(903,true,true,false);
        l.cancel();
        assertEquals(-1,l.take(1600,true,true));
    }

    @Test public void lackOfFocusCannotExtendDeadline() {
        RecentLanding l=new RecentLanding();
        l.offer(0,30);
        assertEquals(-1,l.delay(31,true,false,false));
        assertEquals(-1,l.take(500,true,false));
        assertEquals(-1,l.take(1631,true,true));
        assertFalse(l.pending());
    }

    @Test public void bindOnlyOnceAndRejectReplay() {
        hints.offer(8,0,100,101);
        assertEquals(-1,hints.take(7,102));
        assertEquals(0,hints.take(8,103));
        assertEquals(-1,hints.take(8,104));
        hints.offer(8,0,100,110);
        assertEquals(-1,hints.take(8,112));
    }

    @Test public void invalidLateAndOutOfOrderHints() {
        hints.offer(88,2,120,121);
        hints.offer(88,1,140,139);
        hints.offer(88,0,120,1921);
        assertEquals(-1,hints.take(88,1922));
        hints.offer(8,1,2000,2010);
        hints.offer(7,0,1999,2020);
        assertEquals(-1,hints.take(7,2021));
        assertEquals(1,hints.take(8,2021));
        hints.offer(9,1,3000,3010);
        assertEquals(-1,hints.take(9,4801));
    }

    @Test public void latestDropSupersedesPreviousTask() {
        hints.offer(9,0,300,301);
        hints.offer(10,1,303,304);
        assertEquals(-1,hints.take(9,305));
        assertEquals(1,hints.take(10,305));
    }

    @Test public void cornerDropLeadsToMiniNotASecondLaunch() {
        for (int side=0;side<=1;side++) {
            Motion m=pad();
            CardPull drag=new CardPull();
            drag.begin(1200,1920,1.75f,450,750,-31,105);
            drag.move(side==0?50:1150,60,side==0?-400:700,-690);
            hints.offer(12,drag.corner,100+side,120);
            int target=hints.take(12,130);
            assertEquals(side,target);
            assertEquals(Motion.Action.NONE,m.end(MOVE,target==0?m.left:m.right,m.top,0,0,0,0,false,0));
            settle(m);
            assertEquals(Motion.Mode.MINI,m.mode);
            assertEquals(side==1,m.dockedRight());
            assertEquals(69,m.y,.002f);
            tap(m); at(m,250,270,1);
        }
    }
}
