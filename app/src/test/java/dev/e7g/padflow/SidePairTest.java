package dev.e7g.padflow;

import org.junit.Test;
import static org.junit.Assert.*;
import static dev.e7g.padflow.SidePair.Step.*;

public class SidePairTest {
    private final Object token=new Object();
    private final SplitTarget original=SplitTarget.fullscreen(7,token,true);
    private SidePair offer() { return new SidePair(10,1,original,100); }
    private SidePair selected() {
        SidePair p=offer();
        assertTrue(p.select(10,10,SidePair.LAST,110));
        return p;
    }
    @Test public void noReplayOrMismatchedSender() {
        SidePair p=offer();
        assertFalse(p.select(11,10,1,105));
        assertFalse(p.select(10,11,1,105));
        assertFalse(p.select(10,10,0,105));
        assertFalse(p.select(10,10,3,105));
        assertTrue(p.select(10,10,1,105));
        assertFalse(p.select(10,10,2,106));
        assertEquals(0,p.position());
    }
    @Test public void waitForExactTaskThenEnterOnce() {
        SidePair p=selected();
        assertEquals(1,p.position());
        assertEquals(WAIT,p.advance(112,1,true,null));
        assertEquals(LAUNCH,p.advance(140,1,false,SplitTarget.fullscreen(7,token,true)));
        assertEquals(ABORT,p.advance(150,1,false,original));
    }
    @Test public void focusSwitchOrRotationCannotRetarget() {
        assertEquals(ABORT,selected().advance(125,1,false,SplitTarget.fullscreen(7,new Object(),true)));
        assertEquals(ABORT,selected().advance(125,1,false,SplitTarget.fullscreen(8,token,true)));
        assertEquals(ABORT,selected().advance(125,1,false,SplitTarget.fullscreen(7,token,false)));
        assertEquals(ABORT,selected().advance(125,3,false,original));
        SidePair lost=selected();
        assertEquals(ABORT,lost.advance(125,1,false,null));
        assertEquals(ABORT,lost.advance(129,1,false,original));
    }
    @Test public void currentRequiresOriginalForegroundAndOneUse() {
        SidePair p=new SidePair(10,1,null,100);
        assertFalse(p.chooseCurrent(11,120));
        assertFalse(offer().chooseCurrent(10,120));
        assertTrue(p.chooseCurrent(10,120));
        assertFalse(p.chooseCurrent(10,121));
        assertEquals(ABORT,p.advance(122,1,false,original));
        assertEquals(WAIT,p.returnToCurrent(123,1,true,false));
        assertEquals(LAUNCH,p.returnToCurrent(150,1,false,true));
        assertEquals(ABORT,p.returnToCurrent(155,1,false,true));
    }

    @Test public void currentNeverFollowsReplacementRotationOrTimeout() {
        for (int i=0;i<3;i++) {
            SidePair p=new SidePair(10,1,null,100);
            assertTrue(p.chooseCurrent(10,120));
            assertEquals(ABORT,p.returnToCurrent(i==0 ? 1321 : 130,i==1 ? 0 : 1,false,i!=2));
            assertEquals(ABORT,p.returnToCurrent(150,1,false,true));
        }
    }

    @Test public void flagsAreIndependent() {
        for (int i=-1;i<6;i++) assertEquals(i>=0 && i<=3,SideRail.validFlags(i));
    }

    @Test public void clocksAreBounded() {
        assertFalse(offer().select(10,10,1,99));
        assertFalse(offer().select(10,10,1,90101));
        assertEquals(ABORT,selected().advance(109,1,false,original));
        assertEquals(ABORT,selected().advance(1311,1,true,null));
        assertEquals(LAUNCH,selected().advance(1310,1,false,original));
    }
}
