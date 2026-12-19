package dev.e7g.padflow;

import org.junit.Test;
import static dev.e7g.padflow.LiftBarrier.State.*;
import static org.junit.Assert.assertEquals;

public class LiftBarrierTest {
    private final LiftBarrier receipt=new LiftBarrier(31,1,5,100);

    @Test public void drawBeforeGestureEndStillWaits() {
        receipt.run();
        assertEquals(WAIT,receipt.poll(31,1,5,110,true,false));
        assertEquals(ACCEPT,receipt.poll(31,1,5,125,true,true));
    }

    @Test public void gestureEndBeforeDrawStillWaits() {
        assertEquals(WAIT,receipt.poll(31,1,5,115,true,true));
        receipt.run();
        assertEquals(ACCEPT,receipt.poll(31,1,5,120,true,true));
    }

    @Test public void duplicatesNeverReopen() {
        receipt.run();
        receipt.run();
        assertEquals(ACCEPT,receipt.poll(31,1,5,100,true,true));
        receipt.run();
        assertEquals(DROP,receipt.poll(31,1,5,120,true,true));
    }

    @Test public void losingOwnerCancelsEvenWhenRebound() {
        assertEquals(DROP,receipt.poll(31,1,5,120,false,false));
        receipt.run();
        assertEquals(DROP,receipt.poll(31,1,5,130,true,true));
    }

    @Test public void sameTaskNewGestureDoesNotReuseDraw() {
        LiftBarrier next=new LiftBarrier(31,1,6,114);
        receipt.run();
        assertEquals(DROP,receipt.poll(31,1,6,120,true,true));
        assertEquals(WAIT,next.poll(31,1,6,120,true,true));
        next.run();
        assertEquals(ACCEPT,next.poll(31,1,6,135,true,true));
    }

    @Test public void timeoutAndClockReversalAreTerminal() {
        for (int time:new int[]{99,651}) {
            LiftBarrier late=new LiftBarrier(31,1,5,100);
            late.run();
            assertEquals(DROP,late.poll(31,1,5,time,true,true));
            assertEquals(DROP,late.poll(31,1,5,650,true,true));
        }
        receipt.run();
        assertEquals(ACCEPT,receipt.poll(31,1,5,650,true,true));
    }

    @Test public void staleOrInvalidTaskAndCornerDoNotLaunch() {
        for (int[] pair:new int[][]{{31,0},{32,1},{31,-1},{31,2},{-1,1}}) {
            LiftBarrier other=new LiftBarrier(pair[0],pair[1],5,100);
            other.run();
            assertEquals(DROP,other.poll(31,1,5,150,true,true));
            assertEquals(DROP,other.poll(pair[0],pair[1],5,160,true,true));
        }
    }
}
