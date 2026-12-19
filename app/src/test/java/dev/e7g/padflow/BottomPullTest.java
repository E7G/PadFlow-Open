package dev.e7g.padflow;

import org.junit.Test;
import java.util.Random;
import static dev.e7g.padflow.Motion.Grip.BAR;
import static dev.e7g.padflow.MotionTest.*;
import static org.junit.Assert.*;

public class BottomPullTest {
    private Motion picker() {
        Motion m=new Motion(1.75f);
        m.sync(0,49,1920,1102,631,1053,644,49,1920,1200);
        m.begin();
        return m;
    }

    @Test public void followsBothAxesRatherThanShrinkingAroundAFixedCenter() {
        Motion m=picker();
        m.drag(BAR,60,-300);
        at(m,792.6277f,97.7552f,.6145833f);
        assertEquals(Motion.FREE,m.barHint(60,-300,1075));
        m.drag(BAR,-98,-620);
        at(m,774.6556f,123.8111f,.408608f);
        assertEquals(CornerDrop.SWITCH,m.barHint(-98,-620,1075));
        m.cancel();
        at(m,644,49,1);
    }

    @Test public void thresholdIsRelativeToDisplayAndCanBeUndone() {
        Motion m=picker();
        m.drag(BAR,0,80);
        at(m,638.6797f,49.8263f,1.016863f);
        assertEquals(CornerDrop.FULL,m.barHint(0,80,1075));
        assertEquals(CornerDrop.FULL,m.barHint(0,25.5f,1075));
        assertEquals(Motion.FREE,m.barHint(0,25.49f,1075));
        assertEquals(Motion.FREE,m.barHint(100,80,1075));
        m.drag(BAR,0,10);
        assertEquals(Motion.Action.NONE,m.end(BAR,960,1085,0,10,0,0,false,0));
        settle(m);
        at(m,644,49,1);
    }

    @Test public void miniReturnsToOriginalTopNotPreviewCenter() {
        for (int direction:new int[]{-1,1}) {
            Motion m=picker();
            int dx=direction*98;
            m.drag(BAR,dx,-620);
            assertEquals(Motion.Action.NONE,m.end(BAR,960+dx,455,dx,-620,0,0,false,0));
            settle(m);
            assertEquals(Motion.Mode.MINI,m.mode);
            assertEquals(70,m.y,.01);
            assertEquals(direction>0,m.dockedRight());
            tap(m); at(m,644,49,1);
        }
    }

    @Test public void mediumDragNoLongerPrematurelyEntersMini() {
        Motion m=pad();
        for(int dy:new int[]{-300,-350}) {
            m.begin(); m.drag(BAR,0,dy);
            assertFalse(m.nearMini(0,dy));
            assertEquals(Motion.Action.NONE,m.end(BAR,500,1100+dy,0,dy,0,-480,false,0));
            settle(m);
            at(m,250,270,1);
        }
    }

    @Test public void releaseSpeedWinsWhenPreviewShowsMini() {
        Motion m=picker();
        m.drag(BAR,-98,-620);
        assertEquals(CornerDrop.SWITCH,m.barHint(-98,-620,1075));
        assertEquals(Motion.Action.CLOSE,m.end(BAR,862,455,-98,-620,0,-1400,false,0));
    }

    @Test public void distanceCurveIsOddSaturatingAndMonotone() {
        float previous=0;
        for(int i=0;i<=2000;i++) {
            float d=BottomPull.damp(i,1200);
            assertEquals(-d,BottomPull.damp(-i,1200),.001);
            assertTrue(d>=previous-.0001 && d<=400.001);
            previous=d;
        }
        assertEquals(400,previous,.001);
        assertEquals(0,BottomPull.damp(7,0),0);
    }

    @Test public void previewUsesBothVisibleBoundsAndReversesWithoutJump() {
        TargetPose p=new TargetPose();
        p.update(true,1,0,644,49,631,1053,1920,1200);
        assertTrue(p.moving);
        assertEquals(644,p.x); assertEquals(1053,p.h);
        p.update(true,1,100000000,644,49,631,1053,1920,1200);
        assertEquals(.5,p.amount,0);
        int x=p.x,w=p.w;
        p.update(false,1,110000000,644,49,631,1053,1920,1200);
        assertEquals(x,p.x); assertEquals(w,p.w);
        p.update(false,1,210000000,644,49,631,1053,1920,1200);
        assertEquals(.25,p.amount,0);
        p.update(true,1,220000000,644,49,631,1053,1920,1200);
        assertEquals(.25,p.amount,0);
        p.update(true,1,420000000,644,49,631,1053,1920,1200);
        assertEquals(1920,p.w); assertEquals(1200,p.h);
        assertFalse(p.moving);
        p.reset();
        assertEquals(0,p.amount,0);
    }

    @Test public void cloverBorderFitsAndStableEndpointsDoNotNeedWrites() {
        TargetPose p=new TargetPose();
        assertTrue(p.settled(false));
        p.update(true,1,0,644,49,631,1053,1920,1200);
        assertFalse(p.settled(true));
        assertFalse(p.settled(false));
        p.update(true,1,200000000,644,49,631,1053,1920,1200);
        assertTrue(p.settled(true));
        assertEquals(11,p.inset(1.75f));
        assertEquals(1898,p.w-2*p.inset(1.75f));
        p.update(false,0,202000000,50,40,4,3,1920,1200);
        assertEquals(1,p.inset(1.75f));
        assertTrue(p.settled(false));
    }

    @Test public void noAnimatorMeansImmediateFullOrHidden() {
        TargetPose p=new TargetPose();
        p.update(true,0,5,-14,88,410,500,1200,1920);
        assertFalse(p.moving); assertEquals(1,p.amount,0);
        assertEquals(1200,p.w); assertEquals(1920,p.h);
        p.update(false,0,5,-14,88,410,500,1200,1920);
        assertFalse(p.moving); assertEquals(0,p.amount,0);
        assertEquals(0,p.x); assertEquals(396,p.w);
    }

    @Test public void previewStaysFiniteAcrossScaleAndDirectionChanges() {
        BottomPull p=new BottomPull();
        Random r=new Random(37);
        for(int i=0;i<20000;i++) {
            float zoom=.4f+r.nextFloat()*.6f;
            p.resolve(300,49,600,1053,zoom,.26f,1920,1200,
                    r.nextInt(3840)-1920,r.nextInt(2400)-1200);
            assertTrue(Float.isFinite(p.x+p.y));
            assertTrue(p.scale>=.26f && p.scale<=1.084f*zoom);
        }
    }
}
