package dev.e7g.padflow;

import org.junit.Test;
import static org.junit.Assert.*;
import static dev.e7g.padflow.MotionTest.*;
import static dev.e7g.padflow.Motion.Grip.MOVE;

public class CornerTicketTest {
    private final CornerTicket hints=new CornerTicket();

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
