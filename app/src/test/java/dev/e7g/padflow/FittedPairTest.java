package dev.e7g.padflow;

import java.util.Random;
import org.junit.Test;
import static org.junit.Assert.*;

public class FittedPairTest {
    private final EdgeSlots slots=new EdgeSlots();
    private Motion task(int x,int y,int w,int h) {
        Motion m=new Motion(1.75f,slots);
        m.sync(0,49,1920,1102,w,h,x,y,1920,1200);
        return m;
    }
    private Motion centered() { return task(644,96,633,1057); }

    private void portrait(Motion m,int x) {
        m.slotRotation=0;
        m.sync(0,49,1200,1822,633,1057,x,49,1200,1920);
        m.fitRestored();
    }

    @Test public void portraitClampExposesGripAndKeepsLandscapeAnchor() {
        Motion back=task(1190,49,633,1057),front=task(524,49,633,1057);
        front.stableFront=()->true;
        portrait(front,524);
        portrait(back,1190);
        assertEquals(567,back.x,0);
        assertTrue(slots.revealOnRotation(back));
        assertEquals(0,back.x,0);
        assertEquals(524,front.x,0);
        portrait(back,0);
        assertFalse(slots.revealOnRotation(back));
        back.sync(0,49,1920,1102,633,1057,0,49,1920,1200);
        assertEquals(1190,back.x,0);
        assertTrue(back.keepBuffer());
    }

    @Test public void doNotRearrangeWhileBusyOrIfGripAlreadyReachable() {
        Motion back=task(1190,49,633,1057),front=task(524,49,633,1057);
        portrait(back,1190);
        portrait(front,524);
        front.stableFront=()->false;
        assertFalse(slots.revealOnRotation(back));
        front.stableFront=()->true;
        slots.keyboard(872);
        assertFalse(slots.revealOnRotation(back));
        slots.keyboard(Integer.MAX_VALUE);
        front.slotUser=2;
        assertFalse(slots.revealOnRotation(back));
        front.slotUser=0;
        portrait(front,0);
        assertFalse(slots.revealOnRotation(back));
        assertEquals(567,back.x,0);
    }

    @Test public void newOriginDuringFirstRotationRetainsClampedSide() {
        Motion back=task(1190,49,633,1057),front=task(524,49,633,1057);
        front.stableFront=()->true;
        portrait(front,524);
        portrait(back,1189);
        assertFalse(back.fit.returningToNative());
        assertTrue(slots.revealOnRotation(back));
        assertEquals(0,back.x,0);
        portrait(back,0);
        back.sync(0,49,1920,1102,633,1057,0,49,1920,1200);
        assertEquals(1254,back.x,0);
    }

    @Test public void cloverRetainsBothBuffersOnPositionAck() {
        Motion old=centered(),front=centered();
        assertTrue(slots.avoidNewWindow(front,old,0));
        for (Motion m:new Motion[]{old,front}) {
            m.step(70_000_000);
            assertTrue(m.keepBuffer());
            m.step(Long.MAX_VALUE);
            assertEquals(m==old ? 1254 : 588,m.x,0);
            assertEquals(49,m.y,0);
            assertTrue(m.keepBuffer());
            m.sync(0,49,1920,1102,633,1057,(int)m.x,49,1920,1200);
            assertEquals(m==old ? 1254 : 588,m.x,0);
            assertEquals(631,Math.round(m.finalWidth()));
            assertTrue(m.atHome());
        }
        assertFalse(slots.avoidNewWindow(front,old,1));
    }

    @Test public void oneSidedMoveAndMidSlideInterrupt() {
        Motion old=centered(),front=task(252,100,595,940);
        assertTrue(slots.avoidNewWindow(front,old,0));
        assertFalse(front.animating());
        assertEquals(882,old.finalX(),0);
        old.step(40_000_000);
        float at=old.x;
        old.begin();
        old.drag(Motion.Grip.MOVE,-40,0);
        assertEquals(at-40,old.x,.01);
        assertTrue(old.keepBuffer());
        assertFalse(slots.avoidNewWindow(front,old,0));
    }

    @Test public void wideTasksSeparateVertically() {
        Motion old=task(0,375,2000,460),front=task(0,375,2000,460);
        assertTrue(slots.avoidNewWindow(front,old,0));
        assertEquals(35,old.finalX(),0);
        assertEquals(35,front.finalX(),0);
        assertEquals(49,old.finalY(),0);
        assertEquals(510,front.finalY(),0);
    }

    @Test public void neverMoveAnotherUserRotationOrThirdWindow() {
        Motion old=centered(),front=centered();
        old.slotUser=10;
        assertFalse(slots.avoidNewWindow(front,old,0));
        old.slotUser=0;
        front.slotRotation=1;
        assertFalse(slots.avoidNewWindow(front,old,0));
        front.slotRotation=0;
        slots.keyboard(654);
        assertFalse(slots.avoidNewWindow(front,old,0));
        slots.keyboard(Integer.MAX_VALUE);
        Motion third=centered();
        assertFalse(slots.avoidNewWindow(third,front,0));
        third.hide();
        assertTrue(slots.avoidNewWindow(front,old,0));
    }

    @Test public void randomPairsWithEnoughRoomSeparateOrStayApart() {
        Random rng=new Random(45);
        for (int i=0;i<3000;i++) {
            Motion a=task(rng.nextInt(1600),49,450+rng.nextInt(475),1054+rng.nextInt(500));
            Motion b=task(rng.nextInt(1600),49,450+rng.nextInt(475),1054+rng.nextInt(500));
            int w=Math.round(a.finalWidth()),v=Math.round(b.finalWidth());
            boolean touch=a.x<b.x+v && b.x<a.x+w;
            assertEquals(touch,slots.avoidNewWindow(b,a,0));
            assertTrue(a.finalX()>=35 && a.finalX()+w<=1885);
            assertTrue(i+" b="+b.finalX()+" "+b.finalWidth(),b.finalX()>=35 && b.finalX()+v<=1885);
            assertTrue(a.finalX()+w<=b.finalX() || b.finalX()+v<=a.finalX());
            a.hide(); b.hide();
        }
    }
}
