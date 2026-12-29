package dev.e7g.padflow;

import org.junit.Test;
import static dev.e7g.padflow.Motion.Grip.BAR;
import static dev.e7g.padflow.MotionTest.pad;
import static org.junit.Assert.*;

public class ClosePoseTest {
    private final Object token=new Object();

    private ClosePose release(Motion m) {
        m.drag(BAR,60,-300);
        assertEquals(Motion.Action.CLOSE,m.end(BAR,610,870,60,-300,0,-1800,false,1));
        return new ClosePose(8,0,token,100,250,270,m);
    }

    @Test public void onlyParkedSiblingChangeBelongsToThisClose() {
        ClosePose a=release(pad());
        assertTrue(a.peer(12,0,6,true,false));
        assertFalse(a.peer(8,0,6,true,false));
        assertFalse(a.peer(12,10,6,true,false));
        assertFalse(a.peer(12,0,2,true,false));
        assertFalse(a.peer(12,0,6,false,false));
        assertFalse(a.peer(12,0,6,true,true));
    }

    @Test public void startsAtReleaseNotOriginalBounds() {
        Motion m=pad();
        ClosePose a=release(m);
        assertTrue(a.valid());
        assertTrue(a.scale<1);
        assertEquals(m.x,a.x(0),0); assertEquals(m.y,a.y(0),0);
        assertEquals(m.scale,a.scale(0),0);
        m.cancel(); m.hide();
        assertTrue(a.scale(0)<1);
    }

    @Test public void verticalInsetUsesWidthNotHeightAndDoesNotFollowLateralDrift() {
        ClosePose a=release(pad());
        assertEquals(.2f,a.scale(1),.00001f);
        assertEquals(490,a.x(1),.001f);
        assertEquals(510,a.y(1),.001f);
        assertEquals(550,a.x(1)+300*a.scale(1),.001f);
    }

    @Test public void regrabUsesDownCenterAndScale() {
        Motion m=pad();
        m.x=300; m.scale=.75f; m.begin();
        ClosePose a=release(m);
        assertEquals(.15f,a.endScale,.00001f);
        assertEquals(480,a.endX);
        assertEquals(525,a.endY);
    }

    @Test public void neverGrowsAcrossCloseFrames() {
        ClosePose a=release(pad());
        float last=a.scale;
        for(int i=0;i<=200;i++) {
            float f=1-(1-i/200f)*(1-i/200f);
            assertTrue(a.scale(f)<=last);
            assertTrue(a.scale(f)>=a.endScale-.00001f);
            last=a.scale(f);
        }
    }

    @Test public void requiresExactTaskAndOwner() {
        ClosePose a=release(pad());
        assertTrue(a.matches(8,0,token,250,270,600,900,850));
        assertFalse(a.matches(9,0,token,250,270,600,900,110));
        assertFalse(a.matches(8,1,token,250,270,600,900,110));
        assertFalse(a.matches(8,0,new Object(),250,270,600,900,110));
    }

    @Test public void staleRotatedOrMovedDoesNotMatch() {
        ClosePose a=release(pad());
        assertFalse(a.matches(8,0,token,250,270,600,900,851));
        assertFalse(a.matches(8,0,token,250,270,600,900,99));
        assertFalse(a.matches(8,0,token,250,270,900,600,101));
        assertFalse(a.matches(8,0,token,250,269,600,900,101));
        assertFalse(a.matches(8,0,token,251,270,600,900,101));
    }

    @Test public void invalidReleaseFallsBack() {
        Motion m=pad();
        m.x=Float.NaN;
        assertFalse(new ClosePose(8,0,token,100,250,270,m).valid());
        m.x=250; m.scale=.1f;
        assertFalse(new ClosePose(8,0,token,100,250,270,m).valid());
    }
}
