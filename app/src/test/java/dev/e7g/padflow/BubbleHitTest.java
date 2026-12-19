package dev.e7g.padflow;
import org.junit.Test;
import static org.junit.Assert.*;
import static dev.e7g.padflow.Motion.Grip.MOVE;
import static dev.e7g.padflow.MotionTest.*;

public class BubbleHitTest {
    @Test public void visibleOnlyAndNoCallbacksOnIdleFrames() {
        BubbleHit hit=new BubbleHit();
        for(boolean right:new boolean[]{false,true}) {
            Motion m=pad();
            assertFalse(hit.update(m,true));
            m.end(MOVE,right?1190:10,800,0,0,0,0,false,0);
            m.step(220_000_000);
            assertFalse(hit.update(m,true));
            settle(m);
            assertTrue(hit.update(m,true));
            assertEquals(right?1158:0,hit.l);
            assertEquals(42,hit.r-hit.l);
            assertEquals(112,hit.b-hit.t);
            assertFalse(hit.update(m,true));
            assertTrue(hit.update(m,false));
            assertTrue(hit.empty());
            assertFalse(hit.clear());
            hit.update(m,true);
            tap(m); assertTrue(hit.update(m,true)); assertTrue(hit.empty());
        }
    }
    @Test public void rejectOversizedOffAxisAndNonFinite() {
        Motion m=pad(); BubbleHit hit=new BubbleHit();
        m.end(MOVE,0,800,0,0,0,0,false,0); settle(m);
        hit.update(m,true);
        m.x+=3;
        assertTrue(hit.update(m,true)); assertTrue(hit.empty());
        m.x-=3; m.scale*=2;
        assertFalse(hit.update(m,true));
        m.scale=Float.NaN;
        assertFalse(hit.update(m,true));
    }
    @Test public void keyboardAndRotationReplaceRatherThanExpand() {
        EdgeSlots slots=new EdgeSlots();
        Motion m=new Motion(1.75f,slots);
        BubbleHit hit=new BubbleHit();
        m.sync(0,48,1200,1840,600,900,250,270);
        m.begin(); m.end(MOVE,1190,800,0,0,0,0,false,0); settle(m);
        hit.update(m,true); slots.keyboard(180); m.followSlot();
        assertTrue(hit.update(m,true)); assertTrue(hit.b<=147);
        assertTrue(hit.r-hit.l<=42);
        slots.keyboard(Integer.MAX_VALUE);
        m.sync(0,60,1920,1100,720,640,200,150);
        assertTrue(hit.update(m,true));
        assertEquals(1920,hit.r);assertEquals(1878,hit.l);
    }
}
