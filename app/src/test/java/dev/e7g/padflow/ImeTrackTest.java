package dev.e7g.padflow;

import java.util.Random;
import org.junit.Test;
import static org.junit.Assert.*;
import static dev.e7g.padflow.Motion.Grip.MOVE;
import static dev.e7g.padflow.Motion.Mode.*;
import static dev.e7g.padflow.MotionTest.*;

public class ImeTrackTest {
    private final EdgeSlots slots=new EdgeSlots();
    private final ImeTrack ime=new ImeTrack(slots);

    private Motion task() {
        Motion m=new Motion(1.75f,slots);
        m.sync(0,48,1200,1840,600,900,250,270);
        return m;
    }
    private Motion dock(int x,int y) {
        Motion m=task();
        m.begin();
        m.end(MOVE,x,y,0,0,0,0,false,0);
        settle(m);
        assertNotEquals(NORMAL,m.mode);
        return m;
    }
    private void show(int top) {
        ime.start(1920,top,true,false);
        ime.end(false);
    }
    private static void restored(Motion m) {
        m.followSlot();
        at(m,m.slotLeft,m.slotTop,m.slotScale);
    }
    private static float bottom(Motion m) { return m.y+m.h*m.scale; }

    @Test public void keyboardTopIsAlreadyInDisplaySpace() {
        Motion m=dock(1200,1840);
        float y=m.y;
        ime.start(1920,1100,true,false);
        ime.position(1510);
        assertEquals(y,m.y,0); // no drawing in the processor
        m.followSlot();
        assertEquals(1510-20-13,bottom(m),.002);
        ime.end(false);
        m.followSlot();
        assertEquals(1067,bottom(m),.002);
        assertEquals(y,m.slotTop,0);
        assertEquals(m.slotScale,m.scale,0);
        assertEquals(270,m.homeY,0);
    }
    @Test public void idleNormalAndUnobstructedMiniStayPut() {
        Motion normal=task(), upper=dock(0,48);
        upper.projectionChanged=()->fail("unnecessary frame");
        show(1180);
        normal.followSlot(); at(normal,250,270,1);
        restored(upper);
        ime.reset(); restored(upper);
    }
    @Test public void topUpdatesCoalesceAndNeverAccumulate() {
        Motion m=dock(0,1840);
        float y=m.y;
        int[] dirty={0};
        m.projectionChanged=()->dirty[0]++;
        for (int i=0;i<500;i++) {
            show(900);
            show(900);
            m.followSlot();
            assertEquals(867,bottom(m),.002);
            ime.hidden(); ime.run();
            restored(m); assertEquals(y,m.y,0);
        }
        assertEquals(1000,dirty[0]);
    }
    @Test public void hideNotificationDoesNotSnapBeforeAnimation() {
        Motion m=dock(0,1840);
        show(1150);
        ime.hidden();
        ime.start(1920,1150,false,false);
        ime.run();
        m.followSlot();
        assertEquals(1117,bottom(m),.002);
        ime.hidden(); ime.run();
        ime.position(1333); m.followSlot();
        assertEquals(1300,bottom(m),.002);
        ime.end(false);
        restored(m);
    }
    @Test public void cancelledReversalKeepsLastPositionUntilNewSamples() {
        Motion m=dock(1200,1840);
        ime.start(1920,950,true,false);
        ime.position(1500);
        assertTrue(ime.end(true));
        ime.start(1920,950,false,false);
        ime.run();
        m.followSlot(); assertEquals(1467,bottom(m),.002);
        ime.position(1670);
        ime.end(false);
        restored(m);
    }
    @Test public void cancellationAloneRevertsToLastSettledEndpoint() {
        Motion m=dock(1200,1840);
        show(900);
        ime.start(1920,900,false,false);
        ime.position(1500); ime.end(true); ime.run();
        m.followSlot(); assertEquals(867,bottom(m),.002);
        ime.reset();
        ime.position(950); ime.end(false);
        restored(m);
    }
    @Test public void floatingAndInvalidGeometryClearStaleOffset() {
        Motion m=dock(0,1840);
        show(800);
        ime.start(1920,900,true,true);
        ime.position(1111); ime.end(false);
        restored(m);
        show(800);
        ime.start(900,960,true,false);
        ime.position(1100); ime.end(false);
        restored(m);
    }
    @Test public void draggingOwnsPoseAndNewDockOwnsRestorePoint() {
        Motion m=dock(0,1840);
        show(950); m.followSlot();
        m.begin(); m.drag(MOVE,740,-400);
        float oldY=m.y,oldX=m.x;
        show(820);
        at(m,oldX,oldY,m.slotScale);
        m.end(MOVE,810,400,740,-400,0,0,false,0);
        settle(m);
        ime.reset(); restored(m);
        assertTrue(m.dockedRight());
        assertEquals(oldY,m.y,.002);
    }
    @Test public void landingRetargetsWithoutStartingAnotherSpring() {
        Motion m=task();
        m.begin(); m.end(MOVE,0,1840,0,0,0,0,false,0);
        m.step(100_000_000L);
        float y=m.y;
        show(1090); m.followSlot();
        assertEquals(y,m.y,0);
        m.step(265_000_000L);
        assertFalse(m.animating());
        assertEquals(1057,bottom(m),.002);
        ime.reset(); restored(m);
    }
    @Test public void concurrentEntryUsesLatestProjectionInFinishTransaction() {
        Motion m=task();
        EnterPose pose=new EnterPose();
        assertTrue(pose.begin(this,m,1,0));
        show(240);
        assertTrue(pose.sample(this,.5f,50,60));
        assertEquals(60+(m.projectedY-270)*.5f,pose.y,.501);
        assertTrue(pose.finish(this,1,250,270));
        assertEquals(m.y,pose.y,.501);
        assertEquals(m.scale,pose.scale,.000001);
        assertTrue(bottom(m)<=207.01f);
        ime.reset(); restored(m);
    }
    @Test public void highDensityStackReflowsOnSuspendAndReturn() {
        Motion a=dock(1200,1840), b=dock(1200,1840), c=dock(1200,1190);
        assertEquals(TAB,c.mode);
        show(630);
        a.followSlot(); b.followSlot(); c.followSlot();
        assertTrue(a.scale<a.slotScale);
        assertEquals(a.slotRight,a.x+a.w*a.scale,.002);
        assertTrue(bottom(c)<b.y && bottom(b)<a.y && bottom(a)<=597.01f);
        float y=b.y;
        a.suspend(); b.followSlot(); c.followSlot();
        assertTrue(b.y>y);
        assertEquals(b.slotScale,b.scale,0);
        a.sync(0,48,1200,1840,600,900,250,270);
        b.followSlot();
        assertEquals(y,b.y,.002);
        ime.reset();
        restored(a); restored(b); restored(c);
    }
    @Test public void rotationForgetsOldHeightAndLateSamples() {
        Motion m=dock(0,1840);
        ime.start(1920,800,true,false); ime.position(800);
        ime.reset();
        m.sync(0,48,1920,1120,600,900,250,270);
        ime.position(800); ime.end(false);
        restored(m);
        assertEquals(1099,bottom(m),.01);
        ime.start(1200,680,true,false); ime.end(false); m.followSlot();
        assertEquals(647,bottom(m),.01);
    }
    @Test public void explicitNormalDropClampsButPassiveMovementIsShellOwned() {
        Motion m=task();
        show(1250);
        m.begin(); m.drag(MOVE,0,330);
        at(m,250,600,1);
        assertEquals(Motion.Action.COMMIT,m.end(MOVE,550,630,0,330,0,0,false,0));
        settle(m);
        assertEquals(1217,bottom(m),.002);
        ime.reset(); m.followSlot();
        assertEquals(1217,bottom(m),.002);
    }
    @Test public void bothCornersUseUpdatedKeyboardWithoutViolatingAppMinimum() {
        for (Motion.Grip grip:new Motion.Grip[]{Motion.Grip.LEFT,Motion.Grip.RIGHT}) {
            Motion m=task();
            m.limits(480,720,0);
            m.begin(); m.drag(grip,0,-260);
            show(850);
            assertEquals(Motion.Action.COMMIT,m.end(grip,0,0,0,-260,0,0,false,0));
            settle(m);
            assertEquals(.8f,m.scale,.001);
            assertEquals(817,bottom(m),.002);
            ime.reset();
            m=task();
            m.begin(); m.drag(grip,0,40);
            show(450);
            m.end(grip,0,0,0,40,0,0,false,0);
            settle(m);
            assertEquals(m.top,m.y,0);
            assertTrue(m.scale>=1);
        }
    }
    @Test public void mixedEdgesAlwaysFitAndKeepOrder() {
        Random r=new Random(4017);
        Motion[] stack={dock(0,1840),dock(0,1840),dock(0,1440),dock(0,48),
                dock(1200,48),dock(1200,1840),dock(1200,900)};
        ime.start(1920,110,true,false);
        for (int i=0;i<20000;i++) {
            int top=r.nextInt(1811)+110;
            ime.position(top);
            for (Motion m:stack) m.followSlot();
            for (Motion m:stack) {
                assertTrue(m.scale>0 && m.scale<=m.slotScale);
                assertTrue(m.y>=48 && bottom(m)<=top+.01f);
                if (m.mode==TAB) {
                    float shown=m.dockedRight() ? 1200-m.x : m.x+m.w*m.scaleX();
                    assertEquals(24f/64*m.h*m.scale,shown,.002f);
                } else assertTrue(m.x>=0 && m.x+m.w*m.scale<=1200.01f);
                for (Motion o:stack) {
                    if (m.dockedRight()==o.dockedRight() && m.slotTop<o.slotTop)
                        assertTrue(bottom(m)<=o.y+.01f);
                }
            }
        }
        ime.reset();
        for (Motion m:stack) restored(m);
    }
}
