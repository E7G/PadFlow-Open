package dev.e7g.padflow;

import org.junit.Test;
import java.util.Random;
import static org.junit.Assert.*;
import static dev.e7g.padflow.MotionTest.*;

public class ShellHandoffTest {
    private final EnterPose pose=new EnterPose();
    private final Object animator=new Object();
    private final EdgeSlots slots=new EdgeSlots();
    private Motion task() {
        Motion m=new Motion(1.75f,slots);
        m.sync(0,48,1200,1840,600,900,250,270);
        return m;
    }

    @Test public void confirmedVisibleEntrySkipsLegacyDelay() {
        RecentLanding l=new RecentLanding();
        l.offer(1,100);
        assertEquals(420,l.delay(110,true,true,false));
        assertEquals(-1,l.takeForShell(115,true,false));
        assertEquals(1,l.takeForShell(120,true,true));
        assertEquals(-1,l.take(640,true,true));
    }
    @Test public void staleHiddenAndCancelledOffersAreNotRevived() {
        RecentLanding l=new RecentLanding();
        l.offer(1,0); l.delay(100,true,true,false);
        assertEquals(-1,l.takeForShell(2000,true,true));
        l.offer(1,2100); l.delay(2150,true,true,false);
        assertEquals(-1,l.takeForShell(2200,false,true));
        assertEquals(-1,l.takeForShell(2300,true,true));
        l.offer(0,2400); l.delay(2500,true,true,false); l.cancel();
        assertEquals(-1,l.takeForShell(2510,true,true));
    }
    @Test public void lateBroadcastMustPredateAppearance() {
        CornerTicket ticket=new CornerTicket();
        ticket.offer(7,0,200,300);
        assertEquals(-1,ticket.takeForAppearance(7,100,310));
        assertEquals(-1,ticket.takeForAppearance(9,220,310));
        assertEquals(0,ticket.takeForAppearance(7,220,310));
        assertEquals(-1,ticket.takeForAppearance(7,220,315));
    }
    @Test public void absoluteFramesAndRelativeFinishUseSameDisplacement() {
        for (int side=0;side<2;side++) {
            Motion m=task();
            assertTrue(pose.begin(animator,m,side,0));
            assertTrue(pose.sample(animator,0,7,31));
            assertEquals(7,pose.x); assertEquals(31,pose.y); assertEquals(1,pose.scale,0);
            assertTrue(pose.sample(animator,1,250,270));
            assertEquals(m.x,pose.x,.51f); assertEquals(m.y,pose.y,.51f);
            assertEquals(m.scale,pose.scale,.000001);
            assertTrue(pose.finish(animator,1,240,246));
            assertEquals(m.x-10,pose.x,.51f); assertEquals(m.y-24,pose.y,.51f);
            assertFalse(pose.active());
            tap(m); at(m,250,270,1);
            // The opposite corner is an independent single-window case.
            m.hide();
        }
    }
    @Test public void secondEntryAvoidsTheStillVisibleFirstNormalWindow() {
        Motion first=task(),second=task();
        assertTrue(pose.begin(animator,second,1,0));
        assertTrue(pose.finish(animator,1,250,270));
        tap(second);
        at(first,250,270,1);
        at(second,250,940,1);
    }
    @Test public void unrelatedAnimatorCannotStealOrCancel() {
        Motion m=task();
        assertTrue(pose.begin(animator,m,0,.03f));
        Object other=new Object();
        assertFalse(pose.begin(other,task(),1,0));
        assertFalse(pose.sample(other,.5f,22,30));
        pose.cancel(other);
        assertFalse(pose.finish(other,1,0,0));
        assertTrue(pose.owns(animator));
        assertTrue(pose.finish(animator,1,250,270));
    }
    @Test public void cancelledAndTruncatedAnimationsDoNotLand() {
        Motion m=task();
        assertTrue(pose.begin(animator,m,0,0));
        pose.cancel(animator);
        assertFalse(pose.finish(animator,1,250,270));
        m.hide(); m.cancel();
        assertTrue(pose.begin(animator,m,1,0));
        assertFalse(pose.finish(animator,.61f,250,270));
        assertFalse(pose.active());
    }
    @Test public void noTakeoverMidTransitionOrForInvalidCorners() {
        Motion m=task();
        assertFalse(pose.begin(animator,m,0,.4f));
        assertFalse(pose.begin(animator,m,-1,0));
        assertFalse(pose.begin(animator,m,0,Float.NaN));
        assertEquals(Motion.Mode.NORMAL,m.mode);
        assertTrue(m.reserveCorner(1));
        assertFalse(pose.begin(animator,m,0,0));
    }
    @Test public void hiddenMiniReleasesSpaceAndReappearsWithoutOverlap() {
        Motion a=task(),b=task();
        a.reserveCorner(1);
        a.suspend();
        b.reserveCorner(1);
        assertEquals(69,b.y,.001);
        a.sync(0,48,1200,1840,600,900,250,270);
        assertEquals(Motion.Mode.MINI,a.mode);
        assertTrue(a.y>=b.y+b.scale*b.h+10);
        a.hide(); a.sync(0,48,1200,1840,600,900,250,270);
        at(a,250,270,1);
    }
    @Test public void sideTabSurvivesHideAndRotation() {
        Motion a=task();
        a.begin(); a.drag(Motion.Grip.MOVE,560,670);
        a.end(Motion.Grip.MOVE,1190,940,560,670,0,0,false,0);
        settle(a);
        assertEquals(Motion.Mode.TAB,a.mode);
        float fraction=(a.y+a.h*a.scale/2-a.top)/(a.bottom-a.top);
        a.suspend();
        a.sync(0,48,1920,1130,800,600,400,100);
        assertEquals(Motion.Mode.TAB,a.mode);
        assertEquals(1920-42,a.x,.001f);
        assertEquals(112,a.w*a.scaleX(),.001f);
        assertEquals(fraction,(a.y+a.h*a.scale/2-a.top)/(a.bottom-a.top),.001f);
    }
    @Test public void stalePortraitSlotsCannotPushFirstRotatedWindowDown() {
        Motion a=task(),b=task();
        a.reserveCorner(0);
        b.sync(0,48,1920,1130,800,600,400,100);
        b.reserveCorner(0); // fresh reservation, no pre-existing stack order
        assertEquals(69,b.y,.01);
        a.sync(0,48,1920,1130,800,600,400,100);
        assertTrue(a.y>=b.y+b.h*b.scale+10);
    }
    @Test public void establishedStackDoesNotSwapWhenLowerWindowRotatesFirst() {
        Motion a=task(),b=task();
        a.reserveCorner(0); b.reserveCorner(0);
        float gap=b.y-a.y-a.h*a.scale;
        assertTrue(gap>=10);
        b.sync(0,48,1920,1130,800,600,400,100);
        a.sync(0,48,1920,1130,800,600,400,100);
        assertEquals(69,a.y,.01);
        assertEquals(gap,b.y-a.y-a.h*a.scale,.01);
    }
    @Test public void randomizedFramesDoNotAccumulateDrift() {
        Random rng=new Random(0x6c0);
        for (int i=0;i<20000;i++) {
            Motion m=task();
            int side=i&1;
            assertTrue(pose.begin(animator,m,side,0));
            float f=rng.nextFloat();
            int x=rng.nextInt(1200),y=rng.nextInt(1920);
            assertTrue(pose.sample(animator,f,x,y));
            assertEquals(x+(m.x-m.homeX)*f,pose.x,.501);
            assertEquals(y+(m.y-m.homeY)*f,pose.y,.501);
            assertEquals(1+(m.scale-1)*f,pose.scale,.000001);
            assertTrue(pose.finish(animator,1,250,270));
            assertEquals(m.x,pose.x,.501);
            assertEquals(m.y,pose.y,.501);
            m.hide();
        }
    }
}
