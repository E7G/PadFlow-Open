package dev.e7g.padflow;

import org.junit.Test;
import static org.junit.Assert.*;

public class LiftCueTest {
    private final LiftCue cue=new LiftCue();

    @Test public void motionWithoutDiagonalIntentStaysIdle() {
        cue.begin(0,1);
        assertFalse(cue.update(20,30,1920,189,0,-1,false));
        assertFalse(cue.update(960,20,1920,189,1,-1,false));
        assertEquals(LiftCue.NONE,cue.phase);
        assertEquals(-1,cue.side);
    }

    @Test public void bothSidesUseTheSameCropFalloffAndNoStableInvalidation() {
        cue.begin(0,1);
        assertTrue(cue.update(300,45,1920,189,1,-1,false));
        assertEquals(DockCrop.approach(300,45,189),cue.left,0);
        assertEquals(LiftCue.NEAR,cue.phase);
        assertEquals(0,cue.side);
        assertFalse(cue.update(300,45,1920,189,1,-1,false));
        float a=cue.left;
        assertTrue(cue.update(1620,45,1920,189,1,-1,false));
        assertEquals(0,cue.left,0);
        assertEquals(a,cue.right,0);
        assertEquals(1,cue.side);
    }

    @Test public void pauseRevocationAndWithdrawalAreImmediate() {
        cue.begin(0,1);
        cue.update(50,20,1200,189,1,0,false);
        assertEquals(LiftCue.HOLD,cue.phase);
        assertTrue(cue.update(50,20,1200,189,1,0,true));
        assertEquals(LiftCue.READY,cue.phase);
        assertTrue(cue.update(50,20,1200,189,1,0,false));
        assertEquals(LiftCue.HOLD,cue.phase);
        assertTrue(cue.update(480,200,1200,189,1,-1,true));
        assertEquals(LiftCue.NONE,cue.phase);
    }

    @Test public void actualPauseAndMotionDriveTheSameCueAsRelease() {
        SwipeLift lift=new SwipeLift();
        assertTrue(lift.begin(8,1920,1200,1.75f,960,836));
        lift.project(8,200,130,1400,875,0);
        cue.begin(0,1);
        lift.move(1842,83,300);
        lift.pause(true);
        cue.update(1842,83,1920,lift.radius,lift.mix,lift.corner,lift.ready(389));
        assertEquals(LiftCue.HOLD,cue.phase);
        assertEquals(1,cue.side);
        cue.update(1842,83,1920,lift.radius,lift.mix,lift.corner,lift.ready(390));
        assertEquals(LiftCue.READY,cue.phase);
        assertFalse(cue.frame(390));
        lift.release(390);
        cue.end(390,lift.corner>=0);
        assertTrue(cue.landing());
        assertEquals(160,cue.delay(390));
        assertTrue(cue.frame(550));
        assertEquals(1,cue.alpha,0);
        assertTrue(cue.frame(625));
        assertEquals(.5f,cue.alpha,.001f);
        assertFalse(cue.frame(700));
        assertTrue(cue.done());
    }

    @Test public void quickstepCanRevokeButNeverRefreshTheDeadline() {
        cue.begin(0,1);
        cue.frame(200);
        cue.update(50,40,1200,189,1,0,true);
        cue.end(300,true);
        cue.end(333,false);
        assertFalse(cue.landing());
        assertEquals(0,cue.delay(333));
        cue.end(400,true);
        cue.end(410,false);
        assertFalse(cue.update(1180,40,1200,189,1,1,true));
        assertFalse(cue.frame(483));
        assertTrue(cue.done());
    }

    @Test public void cancelMidEntryDoesNotFlashAtFullStrength() {
        cue.begin(100,1);
        assertTrue(cue.frame(200));
        assertEquals(.5f,cue.alpha,.001f);
        cue.end(200,false);
        assertTrue(cue.frame(200));
        assertEquals(.5f,cue.alpha,.001f);
        assertTrue(cue.frame(275));
        assertEquals(.25f,cue.alpha,.001f);
        assertFalse(cue.frame(350));
        assertTrue(cue.done());
    }

    @Test public void reducedMotionAndReuse() {
        for(float scale:new float[]{0,-1,Float.NaN}) {
            cue.begin(0,scale);
            cue.update(50,20,1200,189,1,0,true);
            assertFalse(cue.frame(0));
            assertEquals(1,cue.alpha,0);
            cue.end(20,true);
            assertFalse(cue.frame(20));
            assertTrue(cue.done());
        }
        cue.begin(30,2);
        assertFalse(cue.done());
        assertFalse(cue.landing());
        assertEquals(LiftCue.NONE,cue.phase);
        assertTrue(cue.frame(230));
        assertEquals(.5f,cue.alpha,.001f);
    }
}
