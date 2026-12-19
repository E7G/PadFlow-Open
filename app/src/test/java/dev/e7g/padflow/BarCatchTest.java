package dev.e7g.padflow;

import org.junit.Test;
import static dev.e7g.padflow.Motion.Action.*;
import static dev.e7g.padflow.Motion.Grip.*;
import static org.junit.Assert.*;

public class BarCatchTest {
    private static final long T=130_000_000L;

    private static Motion slide(int offset) {
        Motion m=new Motion(1.75f);
        m.sync(0,49,1920,1102,633,1057,644,49,1920,1200);
        m.beginMove();
        m.lift.start(0);
        m.drag(MOVE,offset,0);
        m.lift.step(T);
        assertEquals(COMMIT,m.end(MOVE,959+offset,70,offset,0,0,0,false,T));
        return m;
    }

    private static void grab(Motion m,boolean commit) {
        float x=m.x,y=m.y,scale=m.scale,sx=m.scaleX();
        assertTrue(m.canRegrab(BAR));
        m.beginBar(commit);
        assertFalse(m.animating());
        m.drag(BAR,0,0);
        assertEquals(x,m.x,.001);
        assertEquals(y,m.y,.001);
        assertEquals(sx,m.scaleX(),.0001);
        assertEquals(scale,m.scale,.0001);
    }

    private static Motion.Action release(Motion m,float dy,float vy,long now) {
        m.drag(BAR,0,dy);
        return m.end(BAR,m.downCenterX(),1090+dy,0,dy,0,vy,dy==0,now);
    }

    @Test public void catchingAtAnyFrameKeepsProjectedMoveAndIgnoresOldBuffer() {
        for (int i=0;i<160;i++) for (int offset:new int[]{320,-320}) {
            Motion m=slide(offset);
            long now=T+i*1_000_000L;
            m.step(now);
            grab(m,true);
            assertEquals(COMMIT,release(m,i%2==0?0:-60,0,now));
            assertEquals(644+offset,m.finalX(),.001);
            m.step(Long.MAX_VALUE);
            assertTrue(m.keepBuffer());
            assertEquals(644+offset,m.x,.001);
            assertEquals(49,m.y,.001);
        }
    }

    @Test public void rapidBarRegrabsKeepOriginalDestination() {
        Motion m=slide(320);
        for (int i=0;i<24;i++) {
            long now=T+(i+1)*21_000_000L;
            m.step(now);
            grab(m,true);
            assertEquals(COMMIT,release(m,-35,0,now));
            assertEquals(964,m.finalX(),.001);
        }
        m.step(Long.MAX_VALUE);
        assertEquals(964,m.x,.001);
        assertTrue(m.keepBuffer());
    }

    @Test public void ordinaryBarPullRegrabDoesNotRequestUnnecessaryCommit() {
        Motion m=new Motion(1.75f);
        m.sync(0,49,1920,1102,718,888,601,156,1920,1200);
        m.beginBar(false);
        assertEquals(NONE,release(m,-90,0,0));
        m.step(25_000_000);
        grab(m,false);
        assertEquals(NONE,release(m,0,0,T));
        m.step(Long.MAX_VALUE);
        assertTrue(m.atHome());
    }

    @Test public void takeoverPreservesNonUniformGridDestination() {
        Motion m=new Motion(1.75f);
        m.sync(0,45,1920,1102,718,888,601,156,1920,1200);
        m.limits(-1,-1,220,true);
        m.begin();
        m.drag(RIGHT,259,0);
        assertEquals(COMMIT,m.end(RIGHT,1550,1023,259,0,0,0,false,0));
        m.step(29_000_000);
        grab(m,true);
        assertEquals(1091,m.downCenterX(),.001);
        assertEquals(COMMIT,release(m,-38,0,T));
        m.step(Long.MAX_VALUE);
        assertEquals(980,m.w*m.scaleX(),.001);
        assertEquals(888,m.h*m.scale,.001);
    }

    @Test public void realExitSupersedesMoveAndRetainsDownCenter() {
        for (int sign:new int[]{-1,1}) {
            Motion m=slide(-320);
            m.step(T+20_000_000L);
            grab(m,true);
            assertEquals(sign<0?CLOSE:FULL,release(m,sign*100,sign*1500,T*2));
            assertEquals(324+m.w*m.fit.zoom*.5f,m.downCenterX(),.001);
            assertFalse(m.animating());
        }
    }

    @Test public void miniDockAndRelayoutDoNotLeakCapture() {
        Motion m=slide(320);
        grab(m,true);
        assertEquals(NONE,release(m,-560,0,T*2));
        assertEquals(Motion.Mode.MINI,m.mode);
        assertFalse(m.canRegrab(BAR));
        m.hide();
        m.sync(0,49,1920,1102,718,888,601,156,1920,1200);
        m.beginBar(false);
        assertEquals(NONE,release(m,0,0,T*3));
        assertTrue(m.atHome());
    }

    @Test public void reversalNeverReintroducesThePreviousVisualOffset() {
        BarCatch b=new BarCatch();
        b.hold(true,0,0,0,0);
        assertEquals(1,b.weight(0,0,1.75f),0);
        assertEquals(.5,b.weight(-56,12,1.75f),.0001);
        assertEquals(.5,b.weight(0,0,1.75f),.0001);
        assertEquals(0,b.weight(0,112,1.75f),0);
        assertEquals(0,b.weight(1,-1,1.75f),0);
        b.clear();
        assertFalse(b.active || b.commit);
    }

    @Test public void cancelDropsCatchAndDoesNotPublishAnyOldTarget() {
        Motion m=slide(-320);
        grab(m,true);
        m.drag(BAR,0,-40);
        m.cancel();
        assertTrue(m.atHome());
        m.beginBar(false);
        assertEquals(NONE,release(m,0,0,T*2));
        assertTrue(m.atHome());
    }
}
