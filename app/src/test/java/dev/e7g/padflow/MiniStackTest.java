package dev.e7g.padflow;

import org.junit.Test;
import static org.junit.Assert.*;

public class MiniStackTest {
    private final EdgeSlots slots=new EdgeSlots();
    private static final float TOP=70,GAP=10.5f;
    private int frames;

    private void layout(Motion m,boolean portrait) {
        m.sync(0,49,portrait?1200:1920,portrait?1822:1102,
                (int)m.w,(int)m.h,241,120,portrait?1200:1920,portrait?1920:1200);
    }

    private Motion create() {
        Motion m=new Motion(1.75f,slots);
        m.w=718; m.h=888;
        layout(m,false);
        m.canShift=()->true;
        m.slotShifted=()->{ frames++; m.resumeMini(0); };
        return m;
    }

    private Motion mini(int side) {
        Motion m=create();
        assertTrue(m.reserveCorner(side));
        return m;
    }

    private void settle(Motion m) {
        m.followSlot();
        m.step(Long.MAX_VALUE);
        assertEquals(m.slotTop,m.y,.01);
    }

    private void moveRight(Motion m,float top) {
        float dx=1770-m.x-m.w*m.scale/2,dy=top-m.y;
        m.begin();
        m.drag(Motion.Grip.MOVE,dx,dy);
        m.end(Motion.Grip.MOVE,1770,top+m.h*m.scale/2,dx,dy,0,0,false,0);
        settle(m);
    }

    @Test public void occupiedCornerYieldsWithoutMovingAppBounds() {
        Motion old=mini(1);
        float home=old.homeY;
        Motion fresh=mini(1);
        assertEquals(TOP,fresh.y,.01);
        assertEquals(TOP,old.y,.01);
        assertTrue(old.animating());
        old.followSlot();
        old.step(50_000_000L);
        assertTrue(old.y>TOP && old.y<old.slotTop);
        settle(old);
        assertEquals(fresh.slotBottom+GAP,old.y,.01);
        assertEquals(home,old.homeY,0);
        assertEquals(1,frames);
    }

    @Test public void chainIsAtomicAndFourthFallsBackAcrossDisplay() {
        Motion first=mini(1),second=mini(1);
        settle(first);
        Motion third=mini(1);
        assertEquals(3,frames);
        settle(first); settle(second);
        assertEquals(third.slotBottom+GAP,second.y,.01);
        assertEquals(second.slotBottom+GAP,first.y,.01);
        Motion fourth=mini(1);
        assertFalse(fourth.slotRightEdge);
        assertEquals(3,frames);
        assertEquals(TOP,third.y,.01);
    }

    @Test public void busyTailPreventsPartialChain() {
        Motion first=mini(1),second=mini(1);
        settle(first);
        first.canShift=()->false;
        Motion third=mini(1);
        assertEquals(TOP,second.y,.01);
        assertEquals(first.slotBottom+GAP,third.y,.01);
        assertEquals(1,frames);
    }

    @Test public void grabMidShiftAndCancelUsesNewReservation() {
        Motion old=mini(1),fresh=mini(1);
        old.step(70_000_000L);
        float rendered=old.y;
        old.begin();
        old.drag(Motion.Grip.MOVE,0,7);
        assertEquals(rendered+7,old.y,.05);
        old.cancel();
        assertEquals(fresh.slotBottom+GAP,old.y,.01);
        assertEquals(TOP,fresh.y,.01);
        assertEquals(1,frames);
    }

    @Test public void middleDropChoosesShorterUpOrDownPath() {
        Motion old=mini(1);
        moveRight(old,410);
        Motion incoming=mini(0);
        moveRight(incoming,470);
        settle(old);
        assertEquals(incoming.slotTop-GAP,old.slotBottom,.01);
        moveRight(incoming,100);
        settle(old);
        assertEquals(incoming.slotBottom+GAP,old.slotTop,.01);
        assertEquals(2,frames);
    }

    @Test public void simultaneousHitsCanSplitAroundDrop() {
        Motion upper=mini(1);
        moveRight(upper,215);
        Motion lower=mini(0);
        moveRight(lower,615);
        Motion incoming=mini(0);
        moveRight(incoming,410);
        settle(upper); settle(lower);
        assertEquals(410,incoming.y,.01);
        assertEquals(incoming.slotTop-GAP,upper.slotBottom,.01);
        assertEquals(incoming.slotBottom+GAP,lower.y,.01);
        assertEquals(2,frames);
    }

    @Test public void keyboardAndCrossProfileOrStalePeersDoNotShift() {
        for (int scenario=0;scenario<4;scenario++) {
            Motion old=mini(1);
            if (scenario==0) slots.keyboard(600);
            if (scenario==1) old.slotUser=1;
            if (scenario==2) old.slotRotation=3;
            if (scenario==3) old.canShift=()->false;
            Motion fresh=mini(1);
            assertEquals(TOP,old.slotTop,.01);
            assertTrue(fresh.slotTop>old.slotBottom);
            slots.keyboard(Integer.MAX_VALUE);
            old.hide(); fresh.hide();
        }
        assertEquals(0,frames);
    }

    @Test public void pinnedBubbleIsNeverDisplaced() {
        Motion tab=create();
        tab.begin();
        tab.end(Motion.Grip.MOVE,1919,460,0,0,0,0,false,0);
        settle(tab);
        assertEquals(Motion.Mode.TAB,tab.mode);
        float y=tab.y;
        Motion old=mini(1);
        mini(1);
        assertEquals(TOP,old.y,.01);
        assertEquals(y,tab.slotTop,.01);
        assertEquals(0,frames);
    }

    @Test public void activeAnimationIsNotRetargetedByNextRelease() {
        Motion old=mini(1),middle=mini(1),fresh=mini(1);
        assertTrue(old.animating());
        assertEquals(TOP,middle.slotTop,.01);
        assertEquals(old.slotBottom+GAP,fresh.slotTop,.01);
        assertEquals(1,frames);
    }

    @Test public void rotationAndImeRoundTripRetainYieldedCornerPitch() {
        Motion old=mini(1),fresh=mini(1),left=mini(0);
        settle(old);
        float y=old.y;
        for (boolean portrait:new boolean[]{true,false}) {
            layout(old,portrait); layout(fresh,portrait); layout(left,portrait);
            slots.keyboard(420);
            assertTrue(old.projectedY<old.slotTop);
            slots.keyboard(Integer.MAX_VALUE);
            assertEquals(fresh.slotBottom+GAP,old.projectedY,.05);
            assertEquals(TOP,left.y,.01);
        }
        assertEquals(y,old.y,.05);
        assertEquals(1,frames);
    }
}
