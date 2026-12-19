package dev.e7g.padflow;

import org.junit.Test;
import static org.junit.Assert.*;

public class SideArrivalTest {
    private final SideArrival gate=new SideArrival(10,1,0,100);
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
