package dev.e7g.padflow;

import org.junit.Test;
import static org.junit.Assert.*;

public class MiniTapTest {
    private final MiniTap.Group group=new MiniTap.Group();
    private final MiniTap a=new MiniTap(group,100), b=new MiniTap(group,100);

    private void tap(MiniTap tap,long down,long up) {
        tap.down(down,down,100,90);
        assertFalse(tap.up(up,100,90));
    }
    @Test public void firstPressDurationCountsTowardTheDeadline() {
        for(int duration:new int[]{0,1,45,120,199,200,260,1200}) {
            a.clear();
            tap(a,1000,1000+duration);
            assertEquals(1200,a.deadline());
            assertEquals(Math.max(0,200-duration),Math.max(0,a.deadline()-(1000+duration)));
        }
    }
    @Test public void exactBoundaryIsNotDoubleEvenWithLateHandler() {
        tap(a,30,205);
        tap(a,230,245);
        assertEquals(430,a.deadline());
    }
    @Test public void secondPressCancelsPendingEvenIfItsUpIsLate() {
        tap(a,1,81);
        a.down(200,200,100,90);
        assertEquals(-1,a.deadline());
        assertTrue(a.up(320,100,90));
        assertFalse(a.pending());
    }
    @Test public void replayOfSamePhysicalGestureIsNotDouble() {
        tap(a,50,90);
        a.down(100,50,100,90);
        assertFalse(a.up(110,100,90));
    }
    @Test public void switchingTaskPreservesSinglesAndBreaksDouble() {
        tap(a,10,30);
        tap(b,45,65);
        assertEquals(210,a.deadline());
        assertTrue(b.pending());
        tap(a,100,130);
        assertEquals(245,b.deadline());
        assertEquals(300,a.deadline());
        b.clear();
        assertEquals(300,a.deadline());
    }
    @Test public void lostPointerCannotTakeOverANewerDown() {
        a.down(1,1,100,90);
        b.down(10,10,100,90);
        assertFalse(a.up(13,100,90));
        assertFalse(a.pending());
        assertFalse(b.up(22,100,90));
        assertTrue(b.pending());
        a.interrupt();
        assertTrue(b.pending());
        b.interrupt();
        assertFalse(b.pending());
    }
    @Test public void dragOrCancelDoesNotLeaveLateAction() {
        tap(a,20,45);
        a.down(80,80,100,90);
        a.clear();
        assertFalse(a.up(120,100,90));
        assertEquals(-1,a.deadline());
        tap(a,130,140);
    }
    @Test public void invalidTimeAndOrphanUpCannotSchedule() {
        assertFalse(a.up(900,100,90));
        a.down(1000,1000,100,90);
        assertFalse(a.up(901,100,90));
        assertFalse(a.pending());
    }
    private Motion docking(EdgeSlots slots) {
        Motion m=new Motion(1.75f,slots);
        m.sync(0,49,1920,1102,718,888,601,156,1920,1200);
        m.begin();
        m.end(Motion.Grip.MOVE,0,0,0,0,0,0,true,0);
        m.step(60_000_000L);
        assertEquals(Motion.Mode.MINI,m.mode);
        assertTrue(m.animating());
        return m;
    }
    @Test public void firstTapMidDockDoesNotTeleportToTheSlot() {
        Motion m=docking(new EdgeSlots());
        m.begin();
        float x=m.x,y=m.y,s=m.scale;
        m.resumeMini(100_000_000L);
        m.followSlot(); m.step(100_000_000L);
        assertTrue(m.animating());
        assertEquals(x,m.x,0); assertEquals(y,m.y,0); assertEquals(s,m.scale,0);
        m.step(141_000_000L);
        assertTrue(m.scale<s && m.scale>m.projectedScale);
        float pos=m.x;
        m.begin();
        m.drag(Motion.Grip.MOVE,-60,0);
        assertEquals(pos-60,m.x,.01f);
    }
    @Test public void resumedDockTracksKeyboardAndIdleTapNeedsNoAnimation() {
        EdgeSlots slots=new EdgeSlots();
        Motion m=docking(slots);
        m.begin(); m.resumeMini(90_000_000L);
        slots.keyboard(622); m.followSlot(); m.step(300_000_000L);
        assertEquals(m.projectedY,m.y,0);
        assertTrue(m.y+m.scale*m.h<=590);
        m.begin(); m.resumeMini(500_000_000L);
        assertFalse(m.animating());
    }
}
