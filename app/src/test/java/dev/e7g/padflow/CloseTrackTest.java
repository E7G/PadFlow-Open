package dev.e7g.padflow;

import org.junit.Test;
import static org.junit.Assert.*;

public class CloseTrackTest {
    private static final long START=170_000_000L;

    private static CloseTrack track(float scale) {
        Motion m=MotionTest.pad();
        m.drag(Motion.Grip.BAR,0,-300);
        ClosePose a=new ClosePose(22,0,new Object(),120,250,270,m);
        return new CloseTrack(a,START,scale);
    }

    @Test public void releaseAndEndMatchPose() {
        CloseTrack a=track(1);
        assertEquals(0,a.geometry(0),0);
        assertEquals(0,a.fade(0),0);
        assertEquals(1,a.geometry(1),0);
        assertEquals(1,a.fade(1),0);
        assertEquals(300,a.remaining());
    }

    @Test public void firstHalfOfSineOutIsNotLinear() {
        CloseTrack a=track(1);
        assertEquals(.70710678f,a.fade(.5f),.000001f);
        assertEquals(.5f,a.fade(1f/3),.000001f);
        assertEquals(.25f,1-a.fade((float)(Math.asin(.75)*2/Math.PI)),.000001f);
    }

    @Test public void taskKeepsMovingBeforeHandoff() {
        CloseTrack a=track(1);
        assertFalse(a.advance(START-1));
        assertTrue(a.advance(START+16_700_000L));
        assertEquals(283,a.remaining());
        float first=a.geometry(0);
        assertTrue(first>0);
        assertFalse(a.advance(START+16_800_000L));
        assertFalse(a.advance(START+8_000_000L));
        assertTrue(a.advance(START+33_300_000L));
        assertTrue(a.geometry(0)>first);
    }

    @Test public void handoffAtAnyFrameDoesNotRestartOrChangeTheCurve() {
        CloseTrack full=track(1);
        for(int ms=0;ms<=100;ms++) {
            CloseTrack a=track(1);
            a.advance(START+ms*1_000_000L);
            float first=a.geometry(0),fade=a.fade(0);
            a.seal();
            assertFalse(a.waiting());
            assertFalse(a.advance(START+200_000_000L));
            assertEquals(first,a.geometry(0),0);
            assertEquals(fade,a.fade(0),0);
            assertEquals(300-ms,a.remaining());
            for(int j=0;j<=a.remaining();j++) {
                float t=j/(float)a.remaining(),u=(ms+j)/300f;
                assertEquals(full.geometry(u),a.geometry(t),.000001f);
                assertEquals(full.fade(u),a.fade(t),.000001f);
            }
        }
    }

    @Test public void slowOrMissingShellNeverLeavesAnInvisibleWindow() {
        CloseTrack a=track(1);
        assertTrue(a.advance(START+600_000_000L));
        assertFalse(a.waiting());
        assertEquals(200,a.remaining());
        assertEquals(.5f,1-a.fade(0),.000001f);
        assertFalse(a.advance(START+700_000_000L));
    }

    @Test public void scalesClockNotTheAnimatorTwice() {
        for(float scale:new float[]{.5f,1f,2f,10f}) {
            CloseTrack a=track(scale);
            assertTrue(a.advance(START+(long)(50_000_000*scale)));
            assertEquals(250,a.remaining());
        }
    }

    @Test public void disabledOrBadScaleSkipsLead() {
        for(float scale:new float[]{0,-1,Float.NaN,Float.POSITIVE_INFINITY}) {
            CloseTrack a=track(scale);
            assertFalse(a.waiting());
            assertFalse(a.advance(START+1_000_000L));
            assertEquals(300,a.remaining());
        }
    }

    @Test public void springConvergesWithoutReEnlarging() {
        CloseTrack a=track(1);
        float last=0;
        for(int i=0;i<=300;i++) {
            float f=a.geometry(i/300f);
            assertTrue(f>=last && f<=1);
            last=f;
        }
        assertTrue(a.geometry(.1f)<.15f);
        assertTrue(a.geometry(.5f)>.75f);
    }
}
