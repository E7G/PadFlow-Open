package dev.e7g.padflow;

import java.util.Random;
import org.junit.Test;
import static org.junit.Assert.*;
import static dev.e7g.padflow.Motion.Action.*;
import static dev.e7g.padflow.Motion.Grip.*;
import static dev.e7g.padflow.Motion.Mode.*;
import static dev.e7g.padflow.MotionTest.*;

public class ResizeTest {
    private static Motion.Action release(Motion m, Motion.Grip g, float dx) {
        m.drag(g,dx,0);
        return m.end(g,0,0,dx,0,0,0,false,0);
    }

    @Test public void fullShortSideKeepsMiniHeightAfterRotation() {
        Motion m=pad();
        tap(m);
        assertEquals(276.51f,m.h*m.scale,.001f);
        m.sync(24,55,1896,1110,800,600,460,105,1200);
        assertEquals(276.51f,m.h*m.scale,.001f);
        assertEquals(45,m.x,.001f);
    }

    @Test public void compareAgainstTruncatedWidthAndKeepHome() {
        // 600 * (276.51 / 900 + .1) = 244.34 pixels.
        Motion m=pad();
        m.drag(RIGHT,-355.9f,0);
        assertFalse(m.resizeToMini());
        m.drag(RIGHT,-356.1f,0);
        assertTrue(m.resizeToMini());
        m.drag(RIGHT,-355,0);
        assertFalse(m.resizeToMini());
        assertEquals(NONE,release(m,RIGHT,-5000));
        settle(m);
        assertEquals(MINI,m.mode);
        assertEquals(270,m.y,.002f);
        tap(m); at(m,250,270,1);
    }

    @Test public void bothLowerCornersDockThenExpandInward() {
        for (Motion.Grip g:new Motion.Grip[]{LEFT,RIGHT}) {
            Motion m=pad();
            float sign=g==LEFT ? -1 : 1;
            assertEquals(NONE,release(m,g,-sign*420));
            settle(m);
            assertEquals(g==LEFT,m.dockedRight());
            assertEquals(g,m.compactGrip(g==LEFT?.02f:.98f,.98f));
            assertEquals(g==LEFT?RIGHT:LEFT,m.compactGrip(g==LEFT?.98f:.02f,.98f));
            assertEquals(MOVE,m.compactGrip(.5f,.98f));
            assertEquals(MOVE,m.compactGrip(.5f,.5f));
            m.begin();
            assertEquals(COMMIT,release(m,g,sign*290));
            settle(m);
            assertEquals(NORMAL,m.mode);
            assertEquals(g==LEFT ? 1179 : 21,g==LEFT ? m.x+m.scale*m.w : m.x,.002f);
            assertEquals(276.51f+435,m.h*m.scale,.002f);
        }
    }

    @Test public void underThresholdAndCancelKeepMini() {
        Motion m=pad();
        tap(m);
        float x=m.x,y=m.y,s=m.scale;
        m.begin();
        assertEquals(NONE,release(m,RIGHT,48));
        settle(m); at(m,x,y,s);
        m.begin(); m.drag(RIGHT,240,0);
        assertFalse(m.resizeToMini());
        m.cancel(); at(m,x,y,s);
        assertEquals(MINI,m.mode);
    }

    @Test public void bottomDockDoesNotGrowBehindNavigation() {
        Motion m=pad();
        m.end(MOVE,1190,1830,0,0,0,0,false,0);
        settle(m); m.begin();
        m.drag(LEFT,-130,0);
        assertEquals(m.bottom,m.y+m.h*m.scale,.002);
        assertEquals(COMMIT,release(m,LEFT,-130));
        settle(m);
        assertEquals(385,m.w*m.scale,.002);
        assertEquals(1179,m.x+m.w*m.scale,.002);
        assertEquals(m.bottom,m.y+m.h*m.scale,.002);
    }

    @Test public void miniExpansionReleasesReservationBeforeCommit() {
        EdgeSlots slots=new EdgeSlots();
        Motion a=new Motion(1.75f,slots), b=new Motion(1.75f,slots);
        for (Motion m:new Motion[]{a,b}) m.sync(0,48,1200,1840,600,900,250,270);
        tap(a); a.begin();
        assertEquals(COMMIT,release(a,RIGHT,90));
        assertTrue(a.animating());
        tap(b); at(b,21,69,276.51f/900);
    }

    @Test public void takeOverWhileShrinkingDoesNotSnapToAnchor() {
        for (int frame=0;frame<13;frame++) {
            Motion m=pad();
            assertEquals(NONE,release(m,LEFT,540));
            m.step(frame*16_666_667L);
            float x=m.x,y=m.y,s=m.scale;
            assertTrue(m.canRegrab(LEFT));
            m.begin(); m.drag(LEFT,0,0);
            at(m,x,y,s);
            assertEquals(COMMIT,release(m,LEFT,-300));
            settle(m);
            assertEquals(NORMAL,m.mode);
        }
    }

    @Test public void slowBarAndCornerUseDifferentBoundaries() {
        Motion m=pad();
        assertFalse(m.nearMini(0,-460));
        assertTrue(m.nearMini(0,-480));
        assertFalse(m.nearMini(420,-480));
        assertEquals(COMMIT,release(m,RIGHT,-280));
    }

    @Test public void repeatedRegrabsCannotAccumulateOverpull() {
        Motion m=pad();
        for (int i=0;i<50;i++) {
            m.begin();
            assertEquals(COMMIT,release(m,RIGHT,1000));
            assertTrue(m.h*(m.scale-950f/600)<=56.001f);
            m.step(4_000_000);
        }
        settle(m);
        assertEquals(1200,m.x+m.w*m.scale,.002);
    }

    @Test public void wideAppClampsMiniAndPreservesAspectWhenExpanded() {
        Motion m=pad();
        m.sync(0,48,1920,1130,1600,390,140,60,1200);
        tap(m);
        assertEquals(883.2f,m.w*m.scale,.002);
        m.begin();
        assertEquals(COMMIT,release(m,RIGHT,285));
        settle(m);
        assertEquals(390,m.h*m.scale,.002);
        assertEquals(1600,m.w*m.scale,.002);
        assertEquals(21,m.x,.002);
    }

    @Test public void stressResizeCommittedBoundsAndCancelledGestures() {
        Random random=new Random(421);
        for (int i=0;i<20000;i++) {
            Motion m=pad();
            if (i%2==0) {
                m.end(MOVE,i%4==0?10:1190,i%8<4?65:1830,0,0,0,0,false,0);
                settle(m); m.begin();
            }
            Motion.Grip g=m.mode==MINI ? (m.dockedRight()?LEFT:RIGHT) :
                    (random.nextBoolean()?LEFT:RIGHT);
            float dx=random.nextInt(4001)-2000,dy=random.nextInt(4001)-2000;
            m.drag(g,dx,dy);
            if (i%13==0) { m.cancel(); assertFalse(m.animating()); }
            else {
                Motion.Action action=m.end(g,0,0,dx,dy,0,0,false,0);
                settle(m);
                assertEquals(m.mode==MINI?NONE:COMMIT,action);
            }
            if (m.mode==NORMAL) assertTrue(m.w*m.scale>=384.99 && m.h*m.scale>=437.49);
            assertTrue(m.x>=0 && m.y>=48 && m.x+m.w*m.scale<=1200.01 && m.y+m.h*m.scale<=1840.01);
        }
    }
}
