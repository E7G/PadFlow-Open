package dev.e7g.padflow;

import org.junit.Test;
import static org.junit.Assert.*;
import static dev.e7g.padflow.Motion.Action.*;
import static dev.e7g.padflow.Motion.Mode.*;
import static dev.e7g.padflow.Motion.Grip.*;
import static dev.e7g.padflow.MotionTest.*;

public class Os4Test {
    private Motion window(EdgeSlots slots) {
        Motion m=new Motion(1.75f,slots);
        m.sync(0,48,1200,1840,600,900,250,270);
        m.begin(); return m;
    }
    @Test public void fastPullDownNeedsBothDistanceAndVelocity() {
        assertEquals(NONE,pad().end(BAR,500,1050,0,80,0,1500,false,0));
        assertEquals(NONE,pad().end(BAR,500,1050,0,81,0,1000,false,0));
        assertEquals(FULL,pad().end(BAR,500,1050,0,81,0,1001,false,0));
        assertEquals(NONE,pad().end(BAR,500,1050,0,300,0,0,false,0));
        assertEquals(FULL,pad().end(BAR,500,1050,0,301,0,0,false,0));
    }

    @Test public void upwardReleaseHasThreeOutcomes() {
        Motion m=pad();
        m.drag(BAR,0,-95);
        assertFalse(m.nearMini(0,-95));
        assertEquals(NONE,m.end(BAR,500,950,0,-95,0,-480,false,0));
        settle(m); assertEquals(NORMAL,m.mode);
        m.begin();
        m.drag(BAR,0,-520);
        assertTrue(m.nearMini(0,-520));
        assertEquals(NONE,m.end(BAR,500,530,0,-520,0,-480,false,0));
        settle(m); assertEquals(MINI,m.mode);
        m=pad(); m.drag(BAR,0,-350);
        assertEquals(CLOSE,m.end(BAR,500,700,0,-350,0,-1600,false,0));
    }

    @Test public void miniSnapPreservesProjectedHeightOnRotation() {
        Motion m=pad(); tap(m); m.begin();
        float before=m.y;
        m.drag(MOVE,770,584);
        m.end(MOVE,900,710,770,584,0,1000,false,0); settle(m);
        assertEquals(MINI,m.mode);
        assertEquals(1179,m.x+m.scale*m.w,.01);
        assertEquals(before+584+198,m.y,.001);
        float fraction=(m.y+m.h*m.scale/2-48)/1792;
        m.sync(0,48,1920,1130,800,600,400,100);
        assertEquals(fraction,(m.y+m.h*m.scale/2-48)/1082,.001f);
    }

    @Test public void destinationsReservedBeforeAnimationCompletes() {
        EdgeSlots slots=new EdgeSlots();
        Motion a=window(slots),b=window(slots);
        a.end(MOVE,20,62,0,0,0,0,false,0);
        b.end(MOVE,20,62,0,0,0,0,false,0);
        settle(b); settle(a);
        assertEquals(MINI,a.mode); assertEquals(MINI,b.mode);
        assertEquals(a.x,b.x,.001);
        assertTrue(b.y>=a.y+a.scale*a.h+10);
        a.hide();
        Motion c=window(slots); tap(c);
        assertEquals(69,c.y,.001);
    }

    @Test public void stackedSideTabsFreeSlotOnRestore() {
        EdgeSlots slots=new EdgeSlots();
        Motion a=window(slots),b=window(slots),c=window(slots);
        for (Motion m:new Motion[]{a,b}) {
            m.end(MOVE,1190,850,0,0,0,0,false,0); settle(m); assertEquals(TAB,m.mode);
        }
        assertTrue(Math.abs(a.y-b.y)>=a.h*a.scale+10);
        float y=a.y; tap(a);
        c.end(MOVE,1190,850,0,0,0,0,false,0); settle(c); assertEquals(y,c.y,.01);
    }

    @Test public void pinBadgeFadesOnlyNearDestination() {
        Motion m=pad();
        m.end(MOVE,1190,700,0,0,0,0,false,0);
        assertEquals(0,m.tabOpacity(),0);
        float prev=0;
        for (int i=0;i<280;i++) {
            m.step(i*1_000_000L);
            assertTrue(m.tabOpacity()>=prev && m.tabOpacity()<=1);
            prev=m.tabOpacity();
        }
        assertEquals(1,m.tabOpacity(),0);
        m.begin(); m.drag(MOVE,0,80); assertEquals(1,m.tabOpacity(),0);
    }

    @Test public void bothEdgesFullFallsBackToOriginalTask() {
        EdgeSlots slots=new EdgeSlots();
        int count=0;
        for (int i=0;i<16;i++) {
            Motion m=window(slots); tap(m);
            if (m.mode==MINI) count++; else at(m,250,270,1);
        }
        assertEquals(12,count);
    }

    @Test public void miniDoubleTapAndCancellation() {
        MiniTap taps=new MiniTap(new MiniTap.Group(),50);
        taps.down(0,0,50,60);
        assertFalse(taps.up(80,50,60));
        assertTrue(taps.pending());
        taps.down(199,199,62,57);
        assertTrue(taps.up(245,62,57));
        assertFalse(taps.pending());
        taps.down(300,300,50,60); taps.up(360,50,60);
        taps.down(400,400,55,55); taps.clear();
        assertFalse(taps.up(455,55,55));
        assertFalse(taps.pending());
    }

    @Test public void distantOrLateTapDoesNotMaximize() {
        MiniTap taps=new MiniTap(new MiniTap.Group(),50);
        taps.down(0,0,0,0); taps.up(70,0,0);
        taps.down(150,150,99,0);
        assertFalse(taps.up(260,99,0));
        taps.down(700,700,99,0);
        assertFalse(taps.up(760,99,0));
    }
}
