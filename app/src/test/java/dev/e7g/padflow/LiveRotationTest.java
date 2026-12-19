package dev.e7g.padflow;

import org.junit.Test;
import static org.junit.Assert.*;

public class LiveRotationTest {
    private static final LiveRotation.Layout P=new LiveRotation.Layout(0,1200,1920,0,49,1200,1822);
    private static final LiveRotation.Layout L=new LiveRotation.Layout(1,1920,1200,0,49,1920,1102);
    private final LiveRotation turn=new LiveRotation();
    private final Motion m=new Motion(1.75f);

    private void sync(LiveRotation.Layout a,int x,int y,int w,int h) {
        m.slotRotation=a.rotation();
        m.sync(a.left(),a.top(),a.right(),a.bottom(),w,h,x,y,a.width(),a.height());
    }

    @Test public void keyboardCropDoesNotReplaceTheRotationAnchor() {
        ImeViewport view=new ImeViewport();
        for (int first:new int[]{622,1100,Integer.MAX_VALUE})
            for (int second:new int[]{1230,1555,Integer.MAX_VALUE}) {
                turn.reset();
                sync(L,95,156,718,888);
                view.resolve(m,first,true,false,false);
                if (first==622) { assertEquals(49,view.y,0); assertEquals(553,view.height); }
                assertTrue(view.rotationReady(m));
                LiveRotation.Home portrait=turn.plan(m,1,P);
                assertEquals(new LiveRotation.Home(P,57,623,718,888),portrait);
                sync(P,portrait.x(),portrait.y(),718,888);
                view.resolve(m,second,true,false,false);
                assertTrue(view.rotationReady(m));
                assertEquals(new LiveRotation.Home(L,95,156,718,888),turn.plan(m,0,L));
            }
    }

    @Test public void keyboardGrabEvenAtHomeMustNotJoinRotation() {
        ImeViewport view=new ImeViewport();
        for (Motion.Grip grip:new Motion.Grip[]{Motion.Grip.MOVE,Motion.Grip.LEFT,Motion.Grip.RIGHT}) {
            sync(L,95,49,718,888);
            view.resolve(m,622,true,false,false);
            assertTrue(view.rotationReady(m));
            view.grab(m,grip);
            assertFalse(view.rotationReady(m));
            view.clearGrab();
        }
    }

    @Test public void rotationWithKeyboardKeepsProjectedPairEligibleButNotAnActiveSlide() {
        ImeViewport view=new ImeViewport();
        sync(L,240,180,1130,1400);
        view.resolve(m,622,true,false,false);
        assertTrue(view.adjusted && m.fit.active() && view.rotationReady(m));
        assertNotNull(turn.preview(m,1,P,true));
        assertTrue(m.slideTo(200,60,10));
        assertFalse(view.rotationReady(m));
    }

    @Test public void finishOnlyReusesCurrentPassiveCropForMatchingQuarterTurn() {
        ImeViewport v=new ImeViewport();
        sync(L,95,156,718,888);
        v.resolve(m,622,true,false,false);
        assertTrue(v.finishRotation(m,0,1,622));
        assertFalse(v.finishRotation(m,1,0,622));
        assertFalse(v.finishRotation(m,3,1,622));
        assertFalse(v.finishRotation(m,-1,1,622));
        assertFalse(v.finishRotation(m,0,1,Integer.MAX_VALUE));
        assertFalse(v.finishRotation(m,0,1,550));
        v.grab(m,Motion.Grip.MOVE);
        assertFalse(v.finishRotation(m,0,1,622));
        v.clearGrab();
        v.resolve(m,622,false,false,false);
        assertFalse(v.finishRotation(m,0,1,622));
    }

    @Test public void tallPortraitGoesToSameTravelNotOffscreen() {
        sync(P,241,443,718,1033);
        assertEquals(new LiveRotation.Home(L,601,60,718,1033),turn.plan(m,0,L));
        assertTrue(m.atHome());
        assertEquals(443,m.y,0);
        sync(L,601,60,718,1033);
        assertEquals(new LiveRotation.Home(P,241,443,718,1033),turn.plan(m,1,P));
    }

    @Test public void exactRoundTripsAcrossSevereQuantization() {
        for (int h:new int[]{888,1033,1052,1053}) for (int y=49;y<=1822-h;y+=13) {
            int x=(y*17)%483;
            sync(P,x,y,718,h);
            LiveRotation.Home a=turn.plan(m,0,L);
            assertTrue(a.x()>=35 && a.x()+a.w()<=1885 && a.y()>=49 && a.y()+h<=1102);
            sync(L,a.x(),a.y(),a.w(),h);
            assertEquals(new LiveRotation.Home(P,x,y,718,h),turn.plan(m,1,P));
        }
    }

    @Test public void newOriginOrInterruptedMoveDoesNotRestoreTheOldPoint() {
        sync(P,241,443,718,1033);
        turn.plan(m,0,L);
        sync(L,601,49,718,1033);
        assertEquals(49,turn.plan(m,1,P).y());
        turn.reset();
        sync(P,241,443,718,1033);
        turn.plan(m,0,L);
        turn.reset();
        sync(L,601,60,718,1033);
        assertEquals(456,turn.plan(m,1,P).y());
    }

    @Test public void changedInsetsCannotReviveStaleAnchor() {
        sync(P,241,443,718,1033);
        turn.plan(m,0,L);
        sync(L,601,60,718,1033);
        LiveRotation.Layout next=new LiveRotation.Layout(0,1200,1920,27,140,1200,1813);
        assertEquals(new LiveRotation.Home(next,255,492,718,1033),turn.plan(m,1,next));
    }

    @Test public void rejectsStaleDisplayChangedSizeAndHalfTurns() {
        sync(P,241,443,718,1033);
        assertNull(turn.plan(m,2,L));
        assertNull(turn.plan(m,0,P));
        assertNull(turn.plan(m,0,new LiveRotation.Layout(2,1200,1920,0,49,1200,1822)));
        assertNull(turn.plan(m,0,new LiveRotation.Layout(1,1921,1200,0,49,1921,1102)));
        assertNull(turn.plan(m,0,new LiveRotation.Layout(3,1920,1200,0,49,1920,1201)));
        assertNull(turn.plan(m,0,new LiveRotation.Layout(3,1920,1200,0,49,1920,1061)));
    }

    @Test public void neverCommitsCompactMovingOrOversizedTasks() {
        sync(P,241,443,718,1033);
        m.mode=Motion.Mode.MINI;
        assertNull(turn.plan(m,0,L));
        m.mode=Motion.Mode.TAB;
        assertNull(turn.plan(m,0,L));
        m.mode=Motion.Mode.NORMAL;
        m.slideTo(120,300,100);
        assertNull(turn.plan(m,0,L));
        sync(P,35,60,1300,870);
        assertNull(turn.plan(m,0,L));
        sync(P,0,49,940,1400);
        assertNull(turn.plan(m,0,L));
        sync(P,520,443,718,1033);
        assertNull(turn.plan(m,0,L));
    }
}
