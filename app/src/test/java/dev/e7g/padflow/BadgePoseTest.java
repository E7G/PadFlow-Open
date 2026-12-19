package dev.e7g.padflow;

import java.util.Random;
import org.junit.Test;
import static org.junit.Assert.*;
import static dev.e7g.padflow.BadgePose.*;

public class BadgePoseTest {
    private final BadgePose icon=new BadgePose();

    private void check(float w,float h,float sx,float sy,int side,float pixels) {
        assertTrue(icon.visible());
        assertEquals(pixels,side*icon.scaleX*sx,.001f);
        assertEquals(pixels,side*icon.scaleY*sy,.001f);
        assertEquals(w*sx,(2*icon.x+side*icon.scaleX)*sx,.001f);
        assertEquals(h*sy,(2*icon.y+side*icon.scaleY)*sy,.001f);
        assertTrue(icon.x>=0 && icon.y>=0);
    }

    @Test public void settledIconHasSevenPixelInsetOnClover() {
        for (int[] task:new int[][]{{718,888},{631,1053},{1200,580}}) {
            float sx=112f/task[0],sy=112f/task[1];
            icon.update(task[0],task[1],sx,sy,112,1);
            check(task[0],task[1],sx,sy,112,98);
            assertEquals(7,icon.x*sx,.001f);
            assertEquals(7,icon.y*sy,.001f);
        }
    }

    @Test public void translationNeedsNoIconWritesAndFadeIsIndependent() {
        assertEquals(SHOW|PLACE|FADE,icon.update(800,1000,.14f,.112f,112,1));
        for (int i=0;i<100;i++)
            assertEquals(0,icon.update(800,1000,.14f,.112f,112,1));
        assertEquals(FADE,icon.update(800,1000,.14f,.112f,112,.3f));
        assertEquals(PLACE,icon.update(800,1000,.16f,.12f,112,.3f));
        assertEquals(HIDE,icon.update(800,1000,.17f,.14f,112,0));
        assertEquals(0,icon.clear());
        assertEquals(SHOW|PLACE|FADE,icon.update(800,1000,.16f,.12f,112,.3f));
    }

    @Test public void malformedGeometryAndReuseNeverLeaveAGlyphBehind() {
        for (float bad:new float[]{Float.NaN,Float.POSITIVE_INFINITY,0,-1}) {
            icon.update(800,1000,.14f,.112f,112,1);
            assertEquals(HIDE,icon.update(800,1000,bad,.112f,112,1));
            assertFalse(icon.visible());
            assertEquals(0,icon.update(800,1000,.14f,.112f,112,bad));
        }
    }

    @Test public void crowdedStackAndNonUniformMotionPreserveShape() {
        Random random=new Random(43);
        for (int i=0;i<20000;i++) {
            float w=240+random.nextInt(1400),h=240+random.nextInt(1400);
            float sx=.01f+random.nextFloat(),sy=.01f+random.nextFloat();
            int side=64+random.nextInt(148);
            icon.update(w,h,sx,sy,side,.8f);
            check(w,h,sx,sy,side,Math.min(side,Math.min(w*sx,h*sy))*56/64);
        }
    }

    @Test public void radiusDoesNotReplaceTheAppCurveBeforeOpaque() {
        PinBubble tab=new PinBubble(1.75f);
        tab.begin();
        for (int i=0;i<=100;i++) {
            tab.step(true,i*.01f);
            float sx=tab.scaleX(718,888,.14f);
            float radius=tab.radius(73,718,888,sx,.14f);
            if (i<=84) assertEquals(73,radius,0);
            assertTrue(radius>0 && radius<=718*.4f);
        }
        tab.snap(true);
        for (int side:new int[]{40,80,112}) {
            float sx=side/718f,sy=side/888f;
            float radius=tab.radius(73,718,888,sx,sy);
            assertEquals(side*18/64f,radius*(sx+sy)/2,.001);
        }
    }

    @Test public void revealingThePreviewPreservesTheOriginalMovingCentre() {
        for (int[] task:new int[][]{{718,888},{631,1053},{1200,580}}) {
            Motion m=new Motion(1.75f);
            m.sync(0,49,1920,1102,task[0],task[1],601,156,1920,1200);
            m.begin();
            m.end(Motion.Grip.MOVE,10,600,0,0,0,0,false,0);
            m.step(300_000_000L);
            m.begin();
            for (int i=257;i<=282;i++) {
                m.drag(Motion.Grip.MOVE,i-10,0);
                float cx=m.x+56,cy=m.y+56;
                assertTrue(m.previewTab(i,600,false));
                assertEquals(cx,m.x+m.w*m.scaleX()/2,.001);
                assertEquals(cy,m.y+m.h*m.scale/2,.001);
                assertEquals(1,m.tabOpacity(),.001);
            }
        }
    }

    @Test public void bothSidesKeepSquareIconUntilReleaseOrReversal() {
        for (boolean right:new boolean[]{true,false}) {
            Motion m=new Motion(1.75f);
            m.sync(0,49,1920,1102,718,888,601,156,1920,1200);
            m.begin();
            float edge=right ? 1910 : 10;
            m.end(Motion.Grip.MOVE,edge,600,0,0,0,0,false,0);
            m.step(300_000_000L);
            assertEquals(Motion.Mode.TAB,m.mode);
            m.begin();
            for (int i=0;i<=100;i++) {
                float dx=(right?-1:1)*9*(50-Math.abs(50-i));
                m.drag(Motion.Grip.MOVE,dx,0);
                m.previewTab(edge+dx,600,false);
                icon.update(m.w,m.h,m.scaleX(),m.scale,m.bubble.size,m.tabOpacity());
                if (icon.visible()) check(m.w,m.h,m.scaleX(),m.scale,m.bubble.size,98);
                if (i==50) assertFalse(icon.visible());
            }
            assertTrue(icon.visible());
        }
    }
}
