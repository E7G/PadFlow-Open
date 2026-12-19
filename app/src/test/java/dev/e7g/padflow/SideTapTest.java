package dev.e7g.padflow;

import org.junit.Test;
import static org.junit.Assert.*;

public class SideTapTest {
    @Test public void rapidRowReuseQueuesOnlyTheLatestIcon() {
        SideTap.Load<Integer> load=new SideTap.Load<>();
        for (int i=0;i<1000;i++) assertEquals(i==0,load.bind(i));
        assertEquals(Integer.valueOf(999),load.take());
        assertTrue(load.bind(1000));
        assertEquals(Integer.valueOf(1000),load.take());
    }

    @Test public void cachedRowCancelsTheOldMissWithoutDroppingLaterRequests() {
        SideTap.Load<String> a=new SideTap.Load<>(),b=new SideTap.Load<>();
        assertFalse(a.bind(null));
        assertTrue(a.bind("first"));
        assertTrue(b.bind("second"));
        assertFalse(a.bind(null));
        assertFalse(b.bind(null));
        assertFalse(b.bind("third"));
        assertNull(a.take());
        assertEquals("third",b.take());
        assertTrue(a.bind("new"));
    }

    @Test public void noWarmupOrTimeoutMayAuthorizeAnApp() {
        SideTap.Gate gate=new SideTap.Gate();
        assertFalse(gate.frame());
        assertFalse(gate.frame());
        assertFalse(gate.confirmed());
        gate.cancel();
        assertFalse(gate.click());
    }
    @Test public void eitherCallbackOrderLaunchesExactlyOnce() {
        for (boolean early:new boolean[]{false,true}) {
            SideTap.Gate gate=new SideTap.Gate();
            assertFalse(early ? gate.frame() : gate.click());
            assertTrue(early ? gate.click() : gate.frame());
            assertFalse(gate.click());
            assertFalse(gate.frame());
        }
    }
    @Test public void pauseBeforeFirstFrameCancelsConfirmedTap() {
        SideTap.Gate gate=new SideTap.Gate();
        assertFalse(gate.click());
        gate.cancel();
        assertFalse(gate.frame());
    }
    @Test public void tapStartsAtTheRealIconAndEndsAtRequestedBounds() {
        for (int height:new int[]{888,1033}) {
            boolean portrait=height==1033;
            int sw=portrait ? 1200 : 1920, sh=portrait ? 1920 : 1200;
            int x=sw-443,y=sh/2-146;
            SideTap tap=SideTap.from(x,y,60,718,height,sw,sh,100,100,1);
            DockLaunch a=new DockLaunch(1,1,sw/2-359,sh/2-height/2,718,height,110,tap);
            assertSame(tap,a.tap);
            assertEquals(x,a.fromX+a.width*a.fromScale/2,.001f);
            assertEquals(y,a.fromY+a.height*a.fromScale/2,.001f);
            assertEquals(1,a.toScale,0);
            assertEquals(sw/2-359,a.toX,0);
            assertEquals(sh/2-height/2,a.toY,0);
            assertEquals(300,a.boundsDuration(300,100));
        }
    }
    @Test public void launcherJoinsCurrentFrameNotTheBeginning() {
        for (float speed:new float[]{.5f,1,2}) {
            SideTap first=SideTap.from(1477,454,60,718,888,1920,1200,100,100,speed);
            SideTap second=SideTap.from(1477,454,60,718,888,1920,1200,100,210,speed);
            assertEquals(0,first.progress(90),0);
            assertTrue(second.progress(210)>0);
            for(int ms=210;ms<=700;ms++) {
                assertEquals(first.progress(ms),second.progress(ms),0);
                assertTrue(first.progress(ms)>=first.progress(ms-1));
                assertTrue(second.remaining(ms)>=100);
            }
            assertEquals(1,second.progress(700),0);
        }
    }
    @Test public void invalidGeometryStaleTimeAndDisabledMotionAreRejected() {
        assertNull(SideTap.from(15,454,60,718,888,1920,1200,100,200,1));
        assertNull(SideTap.from(1477,1180,60,718,888,1920,1200,100,200,1));
        assertNull(SideTap.from(1477,454,0,718,888,1920,1200,100,200,1));
        assertNull(SideTap.from(1477,454,60,718,888,1920,1200,100,341,1));
        assertNull(SideTap.from(1477,454,60,718,888,1920,1200,100,99,1));
        assertNull(SideTap.from(1477,454,60,718,888,1920,1200,100,200,0));
        assertNull(SideTap.from(1477,454,60,718,888,1920,1200,100,200,Float.NaN));
    }
}
