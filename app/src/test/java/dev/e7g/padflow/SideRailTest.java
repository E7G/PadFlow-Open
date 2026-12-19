package dev.e7g.padflow;

import org.junit.Test;
import static org.junit.Assert.*;

public class SideRailTest {
    private final EdgeSlots slots=new EdgeSlots();
    private Motion task(int x,int y,int w,int h) {
        Motion m=new Motion(1.75f,slots);
        m.slotRotation=1;
        m.sync(0,49,1920,1102,w,h,x,y,1920,1200);
        return m;
    }
    private int rail() { return slots.railY(1920,1200,0,1,1.75f); }

    private Motion bottomMini() {
        Motion m=task(1020,156,718,888);
        m.mode=Motion.Mode.MINI;
        m.scale=277f/888;
        assertTrue(slots.place(m,true,804,70,804,21,false));
        return m;
    }

    private void clearOf(Motion m) {
        int y=slots.railForKeyboard();
        if (y>=0) assertTrue(y+130+11<=m.y+.01f || y+.01f>=m.y+888*m.scale+11);
    }

    @Test public void hideDoesNotSendRailOneTickAheadOfMini() {
        Motion m=bottomMini();
        assertEquals(367,rail());
        slots.keyboard(622);
        assertEquals(367,slots.railForKeyboard());
        assertTrue(m.followSlot());
        assertEquals(171,slots.railForKeyboard());
        assertFalse(m.followSlot());
        for (int top:new int[]{625,636,658,695,754,829,901,969,1020,1063,1097,1120,Integer.MAX_VALUE}) {
            slots.keyboard(top);
            clearOf(m);
            m.followSlot();
            clearOf(m);
        }
        assertEquals(804,m.y,0);
        assertEquals(367,rail());
    }

    @Test public void reversalAndCoalescingDoNotConsumeAStaleProjection() {
        Motion m=bottomMini();
        rail();
        ImeTrack controller=new ImeTrack(slots);
        controller.start(1200,622,true,false);
        controller.position(881);
        controller.position(714);
        controller.position(629);
        assertTrue(m.followSlot());
        assertEquals(319,m.y,.01);
        assertTrue(controller.end(true));
        controller.start(1200,622,false,false);
        controller.run();
        controller.position(695);
        controller.position(754);
        clearOf(m);
        assertTrue(m.followSlot());
        assertEquals(444,m.y,.01);
        clearOf(m);
        controller.reset();
        clearOf(m);
        assertTrue(m.followSlot());
        assertEquals(804,m.y,0);
        clearOf(m);
    }

    @Test public void twoPanesMayConsumePositionUpdatesInEitherOrder() {
        Motion a=bottomMini();
        Motion b=bottomMini();
        rail();
        java.util.Random random=new java.util.Random(780);
        for (int i=0;i<1000;i++) {
            slots.keyboard(400+random.nextInt(800));
            clearOf(a); clearOf(b);
            boolean lower=random.nextBoolean();
            (lower?a:b).followSlot();
            clearOf(a); clearOf(b);
            (lower?b:a).followSlot();
            clearOf(a); clearOf(b);
        }
        slots.keyboard(Integer.MAX_VALUE);
        a.followSlot(); b.followSlot();
        assertEquals(a.slotTop,a.y,0);
        assertEquals(b.slotTop,b.y,0);
    }

    @Test public void freshRightMiniAvoidsTouchStripNotOnlyPaint() {
        Motion m=task(601,156,718,888);
        assertEquals(367,rail());
        m.mode=Motion.Mode.MINI;
        m.scale=.3125f;
        assertTrue(slots.place(m,true,280,70,800,21,true));
        assertTrue(m.slotRightEdge);
        assertTrue(m.slotBottom<=356 || m.slotTop>=508);
        assertEquals(367,rail());
    }

    @Test public void squarePinUsesOnlyVisibleSideAndReleasesGap() {
        Motion m=task(601,156,718,888);
        m.mode=Motion.Mode.TAB;
        m.scale=112f/m.h;
        assertTrue(slots.place(m,true,380,61,990,0,false));
        assertEquals(239,rail()); // 128 px up vs 136 px down
        assertEquals(380,m.slotTop,0);
        m.suspend();
        assertEquals(367,rail());
    }

    @Test public void rightDockOnlyAndSameLogicalScreen() {
        Motion m=task(601,156,718,888);
        rail();
        m.mode=Motion.Mode.TAB;
        m.scale=112f/m.h;
        assertTrue(slots.place(m,true,380,61,990,0,false));
        assertEquals(508,m.slotTop,0);
        assertTrue(slots.place(m,false,380,61,990,0,false));
        assertEquals(380,m.slotTop,0);
        m.slotRotation=3;
        assertTrue(slots.place(m,true,380,61,990,0,false));
        assertEquals(380,m.slotTop,0);
        assertEquals(367,rail());
        m.slotRotation=1;
        m.slotUser=10;
        assertEquals(367,rail());
    }

    @Test public void movingNormalUsesDestinationThenRestoresDefault() {
        Motion m=task(601,156,718,888);
        assertEquals(367,rail());
        assertTrue(m.slideTo(1202,156,1));
        assertEquals(-1,rail());
        m.hide();
        assertEquals(367,rail());
    }

    @Test public void closestOfTwoGapsAndImeFallback() {
        Motion a=task(1520,305,400,200);
        Motion b=task(1520,550,400,390);
        assertEquals(164,rail());
        slots.keyboard(230);
        assertEquals(-1,rail());
        slots.keyboard(Integer.MAX_VALUE);
        assertEquals(164,rail());
        a.hide();
        assertEquals(367,rail());
        b.hide();
        assertEquals(367,rail());
    }

    @Test public void hiddenRailDoesNotDisplaceNewDock() {
        Motion m=task(601,156,718,888);
        rail();
        slots.rail.clear();
        m.mode=Motion.Mode.MINI;
        m.scale=.3f;
        assertTrue(slots.place(m,true,280,70,800,21,true));
        assertEquals(280,m.slotTop,0);
        int y=rail();
        assertTrue(y+130<=269 || y>=m.slotBottom+11);
    }
}
