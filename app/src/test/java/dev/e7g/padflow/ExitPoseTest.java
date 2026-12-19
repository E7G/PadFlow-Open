package dev.e7g.padflow;
import org.junit.Test;
import static org.junit.Assert.*;
import static dev.e7g.padflow.MotionTest.*;
import static dev.e7g.padflow.Motion.Grip.*;

public class ExitPoseTest {
    private final Object token=new Object();

    @Test public void unchangedAfterListenerDisappears() {
        Motion m=pad();
        m.drag(LEFT,-120,60);
        ExitPose a=new ExitPose(18,0,token,100,m);
        m.cancel(); m.hide();
        assertEquals(130,a.left); assertEquals(850,a.right);
        assertEquals(270,a.top); assertEquals(1350,a.bottom);
        assertTrue(a.matches(18,0,token,1200,1840,420));
    }
    @Test public void staleOrMismatchedFullscreenUsesOriginalAnimator() {
        ExitPose a=new ExitPose(5,0,token,100,pad());
        assertFalse(a.matches(5,0,token,1200,1840,851));
        assertFalse(a.matches(5,0,token,1200,1840,99));
        assertFalse(a.matches(5,0,new Object(),1200,1840,420));
        assertFalse(a.matches(6,0,token,1200,1840,420));
        assertFalse(a.matches(5,1,token,1200,1840,420));
        assertFalse(a.matches(5,0,token,1840,1200,420));
    }
    @Test public void miniAndCaptionTransferVisualBoundsNotHome() {
        Motion m=pad(); tap(m);
        ExitPose a=new ExitPose(18,0,token,100,m);
        assertEquals(277,a.bottom-a.top,1);
        m.cancel(); tap(m); m.begin(); m.drag(BAR,0,400);
        assertEquals(Motion.Action.FULL,m.end(BAR,500,1500,0,400,0,0,false,1));
        a=new ExitPose(18,0,token,100,m);
        assertTrue(a.right-a.left>600);
    }
}
