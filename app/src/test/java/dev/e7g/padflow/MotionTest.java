package dev.e7g.padflow;

import org.junit.Test;
import java.util.Random;
import static org.junit.Assert.*;
import static dev.e7g.padflow.Motion.Action.*;
import static dev.e7g.padflow.Motion.Mode.*;
import static dev.e7g.padflow.Motion.Grip.*;

public class MotionTest {
    static Motion pad() {
        Motion m=new Motion(1.75f);
        m.sync(0,48,1200,1840,600,900,250,270);
        m.begin(); return m;
    }
    static void settle(Motion m) {
        for(long ns=0;ns<300_000_000;ns+=16_666_667) m.step(ns);
        assertFalse(m.animating());
    }
    static void at(Motion m,float x,float y,float scale) {
        assertEquals(x,m.x,.002f); assertEquals(y,m.y,.002f); assertEquals(scale,m.scale,.002f);
    }
    static void tap(Motion m) {
        m.begin(); m.end(MOVE,0,0,0,0,0,0,true,0); settle(m);
    }
    @Test public void launcherOnlyProjectsAnIdleMiniAtItsOwnSlot() {
        Motion m=pad();
        assertFalse(m.launcherProjection(NORMAL,true));
        m.end(MOVE,0,0,0,0,0,0,true,0);
        assertFalse(m.launcherProjection(MINI,true));
        settle(m);
        assertTrue(m.launcherProjection(MINI,true));
        assertFalse(m.launcherProjection(NORMAL,true));
        assertFalse(m.launcherProjection(MINI,false));
        m.projectionPending=true;
        assertFalse(m.launcherProjection(MINI,true));
        m.projectionPending=false;
        m.begin(); m.drag(MOVE,40,20);
        assertFalse(m.launcherProjection(MINI,true));
    }

    @Test public void parkedGlyphAndGripShareLocalOriginAndIndependentAxes() {
        for (int x:new int[]{8,1192}) {
            Motion m=pad();
            m.end(MOVE,x,1250,0,0,0,0,false,0);
            assertFalse(m.launcherProjection(TAB,true));
            settle(m);
            assertTrue(m.launcherProjection(TAB,true));
            assertFalse(m.launcherProjection(TAB,false));
            assertFalse(m.launcherProjection(NORMAL,true));
            SideArrival.LaunchFrame p=new SideArrival.LaunchFrame(new Object(),0,
                    Math.round(m.x),Math.round(m.y),m.scaleX(),m.scale);
            assertEquals(0,p.localX(m.x),.001f);
            assertEquals(0,p.localY(m.y),.001f);
            assertEquals(112,m.w*p.sx,.001f);
            assertEquals(112,m.h*p.sy,.001f);
            m.projectionPending=true;
            assertFalse(m.launcherProjection(TAB,true));
            m.projectionPending=false;
            m.begin(); m.drag(MOVE,x<600 ? 200 : -200,0);
            assertFalse(m.launcherProjection(TAB,true));
        }
    }

    @Test public void onlyOneEmptyAbortedFocusMaySupplyTheLastPose() {
        assertTrue(SideArrival.LaunchFrame.emptyFront(1,true,3,0,0,0));
        assertFalse(SideArrival.LaunchFrame.emptyFront(2,true,3,0,0,0));
        assertFalse(SideArrival.LaunchFrame.emptyFront(1,false,3,0,0,0));
        assertFalse(SideArrival.LaunchFrame.emptyFront(1,true,1,0,0,0));
        assertFalse(SideArrival.LaunchFrame.emptyFront(1,true,3,4,0,0));
        assertFalse(SideArrival.LaunchFrame.emptyFront(1,true,3,0,1,0));
        assertFalse(SideArrival.LaunchFrame.emptyFront(1,true,3,0,0,1));
        Object parent=new Object(),start=new Object(),finish=new Object();
        assertSame(finish,SideArrival.LaunchFrame.last(parent,start,finish));
        assertSame(start,SideArrival.LaunchFrame.last(parent,start,null));
        assertSame(parent,SideArrival.LaunchFrame.last(parent,null,null));
        assertNull(SideArrival.LaunchFrame.last(null,null,null));
    }

    @Test public void rotatedParentIsNotAddedTwiceDuringFocusPaint() {
        Motion m=new Motion(1.75f);
        m.sync(0,49,1200,1822,721,1200,240,384,1200,1920);
        m.sync(0,49,1920,1102,721,1200,240,384,1920,1200);
        assertTrue(m.launcherProjection(NORMAL,true));
        Object owner=new Object();
        SideArrival.LaunchFrame p=new SideArrival.LaunchFrame(owner,1,645,49,m.scaleX(),m.scale);
        assertEquals(0,p.localX(645),0);
        assertEquals(0,p.localY(49),0);
        assertFalse(p.owns(null));
        assertFalse(p.owns(new Object()));
        assertTrue(p.owns(owner));
        p.submitted(653.5f,41,.9f,.91f);
        assertEquals(8.5f,p.localX(p.x),0);
        assertEquals(-8,p.localY(p.y),0);
        assertEquals(.91f,p.sy,0);
        m.begin(); m.drag(MOVE,52,0);
        assertFalse(m.launcherProjection(NORMAL,true));
    }

    @Test public void switchPoseRequiresAnExactRestingOrigin() {
        Motion m=pad();
        assertTrue(m.switchPose(NORMAL,false,250,270));
        assertFalse(m.switchPose(NORMAL,true,250,270));
        assertFalse(m.switchPose(MINI,false,250,270));
        assertFalse(m.switchPose(NORMAL,false,251,270));
        assertFalse(m.switchPose(NORMAL,false,250,271));
        m.projectionPending=true;
        assertFalse(m.switchPose(NORMAL,false,250,270));
        m.projectionPending=false;
        m.drag(MOVE,88,0);
        assertFalse(m.switchPose(NORMAL,false,338,270));
    }

    @Test public void switchPoseFollowsSettledMiniAndRestoredNormalOnly() {
        Motion m=pad();
        m.end(MOVE,0,0,0,0,0,0,true,0);
        assertFalse(m.switchPose(MINI,true,250,270));
        settle(m);
        assertTrue(m.switchPose(MINI,true,250,270));
        assertFalse(m.switchPose(MINI,false,250,270));
        assertFalse(m.switchPose(NORMAL,false,250,270));
        tap(m);
        assertTrue(m.switchPose(NORMAL,false,250,270));
    }

    @Test public void normalTracksGripAndRestores() {
        Motion m=pad(); m.drag(MOVE,176,342); at(m,426,612,1);
        m.cancel(); at(m,250,270,1);
    }
    @Test public void normalReleaseDoesNotAddMiniInertia() {
        Motion m=pad(); m.drag(MOVE,100,120);
        assertEquals(COMMIT,m.end(MOVE,460,550,100,120,1680,-1680,false,0));
        settle(m); at(m,350,390,1);
    }
    @Test public void stationaryReleaseNeedsNoAnimation() {
        Motion m=pad(); m.drag(MOVE,5,64);
        assertEquals(COMMIT,m.end(MOVE,505,334,5,64,0,0,false,0));
        assertFalse(m.animating()); at(m,255,334,1);
    }
    @Test public void allCorners() {
        for(int i=0;i<4;i++) {
            Motion m=pad();
            float x=(i&1)==0?10:1190, y=i<2?65:1830;
            assertEquals(i,m.zone(x,y));
            m.drag(MOVE,x-550,y-270);
            assertEquals(NONE,m.end(MOVE,x,y,0,0,0,0,false,0));
            settle(m); assertEquals(MINI,m.mode);
            assertEquals((i&1)==0?21:1179-m.w*m.scale,m.x,.002f);
            assertEquals(i<2?69:1819-m.h*m.scale,m.y,.002f);
            tap(m); at(m,250,270,1);
        }
    }
    @Test public void cornerSurvivesRotation() {
        Motion m=pad(); m.end(MOVE,1180,1800,0,0,0,0,false,0); settle(m);
        m.sync(0,48,1920,1130,800,600,400,100);
        assertEquals(1899,m.x+800*m.scale,.01);
        assertEquals(1109,m.y+600*m.scale,.01);
        tap(m); at(m,400,100,1);
    }
    @Test public void miniFlickSwitchesSide() {
        Motion m=pad(); tap(m); m.begin();
        float dx=570-m.x-m.w*m.scale/2;
        m.drag(MOVE,dx,120);
        m.end(MOVE,560,240,dx,120,1680,0,false,0);
        settle(m); assertTrue(m.x>600);
    }
    @Test public void tabKeepsReleaseHeightAndSwitchesEdge() {
        Motion m=pad(); m.end(MOVE,1192,1250,0,0,0,0,false,0); settle(m);
        assertEquals(TAB,m.mode); assertEquals(1250,m.y+m.h*m.scale/2,.01);
        assertEquals(1200-42,m.x,.01);
        assertEquals(112,m.w*m.scaleX(),.01);
        m.begin(); m.drag(MOVE,-1142,0);
        m.end(MOVE,50,1250,-1142,0,0,0,false,0); settle(m);
        assertEquals(-70,m.x,.01);
        tap(m); at(m,250,270,1);
    }
    @Test public void oppositeAnchorFixed() {
        Motion m=pad(); m.drag(LEFT,-120,60); at(m,130,270,1.2f);
        assertEquals(850,m.x+m.scale*m.w,.01);
        m.cancel(); m.begin(); m.drag(RIGHT,120,60); at(m,250,270,1.2f);
    }
    @Test public void dominantAxisUsesOriginalAspect() {
        Motion m=pad(); m.drag(LEFT,1,180); at(m,130,270,1.2f);
        m.drag(LEFT,50,90); m.drag(LEFT,1,180); at(m,130,270,1.2f);
        assertEquals(COMMIT,m.end(LEFT,0,0,0,0,0,0,false,0));
    }
    @Test public void sizeLimits() {
        Motion m=pad(); m.drag(RIGHT,5000,5000);
        assertTrue(m.w*m.scale+m.x>1200);
        assertEquals(COMMIT,m.end(RIGHT,0,0,5000,5000,0,0,false,0));
        settle(m);
        assertTrue(m.w*m.scale+m.x<=1200.01 && m.h*m.scale+m.y<=1840.01);
        m=pad();
        m.drag(RIGHT,-300,-300);
        assertTrue(m.w*m.scale<385);
        assertEquals(COMMIT,m.end(RIGHT,0,0,-300,-300,0,0,false,0));
        settle(m);
        assertTrue(m.w*m.scale>=384.99 && m.h*m.scale>=437.49);
    }
    @Test public void cubicResistanceHasDiminishingReturns() {
        float previous=0,delta=1;
        for (int i=0;i<=120;i++) {
            float next=Motion.resistance(i*.01f,1);
            if (i>0) {
                assertTrue(next>=previous);
                assertTrue(next-previous<=delta+.000001f);
                delta=next-previous;
            }
            previous=next;
        }
        assertEquals(13f/75f,previous,.000001f);
    }
    @Test public void leftSpringKeepsRightEdgeAndSettlesAtTaskMin() {
        Motion m=pad(); m.limits(510,500,220);
        m.drag(LEFT,300,0);
        assertTrue(m.scale<.85f);
        m.end(LEFT,0,0,300,0,0,0,false,0);
        float prev=m.scale;
        for (int i=0;i<=210;i++) {
            m.step(i*1_000_000L);
            assertEquals(850,m.x+m.w*m.scale,.001f);
            assertTrue(m.scale>=prev && m.scale<=.85001f);
            prev=m.scale;
        }
        at(m,340,270,.85f);
    }
    @Test public void systemMinDpAndMinPxAreNotInterchanged() {
        Motion m=pad(); m.limits(-1,-1,280);
        m.drag(RIGHT,-300,-300); m.end(RIGHT,0,0,-300,-300,0,0,false,0);
        settle(m); assertEquals(490,m.w*m.scale,.001f);
        m=pad(); m.limits(390,720,280);
        m.drag(RIGHT,-300,-300); m.end(RIGHT,0,0,-300,-300,0,0,false,0);
        settle(m); assertEquals(720,m.h*m.scale,.001f);
    }
    @Test public void regrabElasticEdgeDoesNotReapplyResistance() {
        for (var grip:new Motion.Grip[]{RIGHT,LEFT}) {
            for (int dx:new int[]{grip==RIGHT ? -300 : 300,grip==RIGHT ? 540 : -540}) {
                Motion m=pad(); m.drag(grip,dx,0); m.end(grip,0,0,dx,0,0,0,false,0);
                m.step(45_000_000);
                assertTrue(m.canRegrab(grip));
                float x=m.x, s=m.scale;
                m.begin(); m.drag(grip,0,0);
                at(m,x,270,s);
                assertFalse(m.animating());
                m.cancel(); at(m,250,270,1);
            }
        }
    }
    @Test public void diagonalOppositionDoesNotFlipScale() {
        Motion m=pad();
        m.drag(RIGHT,120,-179); float a=m.scale;
        m.drag(RIGHT,120,-181);
        assertTrue(Math.abs(m.scale-a)<.003f);
    }
    @Test public void slowSwipeDoesNotClose() {
        Motion m=pad(); m.drag(BAR,0,-520);
        assertEquals(NONE,m.end(BAR,500,580,0,-520,0,-999,false,0)); settle(m);
        assertEquals(MINI,m.mode);
        tap(m);
        at(m,250,270,1);
    }
    @Test public void quickCloseThreshold() {
        assertEquals(NONE,pad().end(BAR,500,900,0,-80,0,-1200,false,0));
        assertEquals(NONE,pad().end(BAR,500,900,0,-81,0,-1000,false,0));
        assertEquals(CLOSE,pad().end(BAR,500,900,0,-81,0,-1001,false,0));
        assertEquals(NONE,pad().end(BAR,500,900,110,-120,0,-2000,false,0));
    }
    @Test public void horizontalPassOnMiniBarKeepsTheCompactTask() {
        Motion m=pad();
        tap(m);
        assertEquals(MINI,m.mode);
        m.beginBar(false);
        m.drag(BAR,-260,0);
        assertEquals(NONE,m.end(BAR,m.downCenterX()-260,m.y+m.h*m.scale*.5f,-260,0,-2600,0,false,0));
        assertEquals(MINI,m.mode);
        assertFalse(m.departing());
    }
    @Test public void fullScreenPortrait() {
        assertEquals(FULL,pad().end(BAR,500,1500,0,301,0,0,false,0));
        assertEquals(NONE,pad().end(BAR,500,1200,0,100,0,1000,false,0));
        assertEquals(FULL,pad().end(BAR,500,1835,0,60,0,0,false,0));
    }
    @Test public void landscapeFling() {
        Motion m=pad(); m.sync(0,48,1920,1130,800,600,400,100); m.begin();
        assertEquals(NONE,m.end(BAR,500,900,0,25,0,401,false,0));
        assertEquals(FULL,m.end(BAR,500,900,0,26,0,0,false,0));
    }
    @Test public void interruptDoesNotJump() {
        Motion m=pad(); m.end(MOVE,1190,60,0,0,0,0,false,0); m.step(100_000_000);
        float x=m.x,y=m.y,s=m.scale;
        m.begin(); m.drag(MOVE,-15,10); m.step(600_000_000);
        at(m,x-15,y+10,s); m.cancel(); assertEquals(MINI,m.mode);
    }
    @Test public void twoTasksAreIndependent() {
        Motion a=pad(), b=pad(); tap(a); b.drag(LEFT,-80,0);
        assertEquals(MINI,a.mode); assertEquals(NORMAL,b.mode);
        tap(a); at(a,250,270,1); assertEquals(170,b.x,.01);
    }
    @Test public void deterministicStress() {
        Random rng=new Random(105);
        for(int i=0;i<20000;i++) {
            Motion m=pad(); float x=rng.nextInt(1201),y=48+rng.nextInt(1793);
            m.drag(MOVE,x-550,y-270);
            m.end(MOVE,x,y,0,0,rng.nextInt(24001)-12000,rng.nextInt(24001)-12000,false,0);
            m.step(300_000_000);
            if (m.mode==TAB) {
                assertEquals(m.dockedRight()?1158:-70,m.x,.01f);
                assertEquals(112,m.w*m.scaleX(),.01f);
            } else assertTrue(m.x>=0 && m.x+m.w*m.scale<=1200.01);
            assertTrue(m.y>=48 && m.y+m.h*m.scale<=1840.01);
        }
    }
}
