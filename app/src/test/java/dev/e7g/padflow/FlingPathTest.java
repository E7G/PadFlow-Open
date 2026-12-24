package dev.e7g.padflow;

import java.util.Random;
import org.junit.Test;
import static org.junit.Assert.*;
import static dev.e7g.padflow.Motion.Action.*;
import static dev.e7g.padflow.Motion.Mode.*;
import static dev.e7g.padflow.Motion.Grip.*;
import static dev.e7g.padflow.MotionTest.*;

public class FlingPathTest {
    private final FlingPath path=new FlingPath(1.75f);
    private void resolve(float x,float y,float vx,float vy,boolean mini) {
        path.resolve(x,y,vx,vy,1200,1920,mini);
    }
    private Motion departing() {
        Motion m=pad(); tap(m); m.begin();
        m.drag(MOVE,0,-80);
        assertEquals(MINIMIZE,m.end(MOVE,100,110,0,-80,0,-2000,false,0));
        return m;
    }

    @Test public void normalUsesRoundedStopSpeedAndStrictSideMargin() {
        resolve(100,600,-635,0,false); assertFalse(path.pin);
        resolve(100,600,-636,0,false); assertTrue(path.pin);
        resolve(455,600,-1008,0,false); assertFalse(path.pin);
        resolve(454,600,-1008,0,false); assertTrue(path.pin);
        assertFalse(path.right);
    }
    @Test public void sideFirstAndOutOfScreenAreSeparateBranches() {
        resolve(300,120,-800,-800,false);
        assertFalse(path.pin); // predicted x in side band, but ray hits top first
        resolve(300,120,-800,-200,false);
        assertTrue(path.pin);
        resolve(285,500,0,-5000,false); assertTrue(path.pin);
        resolve(286,500,0,-5000,false); assertFalse(path.pin);
        resolve(300,500,-1000,-5000,false);
        assertTrue(path.pin); // crosses y=0 at x=200
        assertEquals(-1000,path.tabY,.01);
    }
    @Test public void miniRequiresHorizontalDominanceAndActualCrossing() {
        resolve(100,900,-504,0,true); assertFalse(path.pin);
        resolve(100,900,-510,-510,true); assertFalse(path.pin);
        resolve(100,900,-510,-300,true); assertTrue(path.pin);
        assertEquals(900,path.tabY,0); // stop-speed landing
        resolve(100,900,-1008,-504,true);
        assertTrue(path.pin); assertEquals(850,path.tabY,.01);
    }
    @Test public void sideSelectionUsesSecondFrictionPass() {
        resolve(610,900,3400,1700,false);
        assertTrue(path.pin); assertTrue(path.right);
        assertEquals(1195,path.tabY,.01);
        resolve(590,900,-3400,1700,false);
        assertTrue(path.pin); assertFalse(path.right);
        assertEquals(1195,path.tabY,.01);
        resolve(600,900,6000,0,true);
        assertTrue(path.pin); assertTrue(path.right);
    }
    @Test public void verticalExitDoesNotStealFastHorizontalPin() {
        resolve(500,400,0,-1500,true); assertFalse(path.exit);
        resolve(500,500,0,-2016,true); assertFalse(path.exit);
        resolve(500,499,0,-2016,true); assertTrue(path.exit);
        resolve(90,240,-3000,-2000,true);
        assertTrue(path.pin); assertFalse(path.exit);
        resolve(500,480,0,-2016,false); assertFalse(path.exit);
    }

    @Test public void diagonalHorizontalBarPassDoesNotDismissMini() {
        resolve(500,499,1900,-2016,true);
        assertFalse(path.exit);
        resolve(500,499,-1900,-2016,true);
        assertFalse(path.exit);
        resolve(500,499,0,-2016,true);
        assertTrue(path.exit);
    }
    @Test public void miniProjectsVerticalTravelButStopsWithoutVelocity() {
        Motion m=pad(); tap(m);
        m.begin(); m.drag(MOVE,0,400);
        m.end(MOVE,100,500,0,400,0,1008,false,0); settle(m);
        assertEquals(669,m.y,.001);
        m.begin(); m.drag(MOVE,0,25);
        m.end(MOVE,100,725,0,25,0,0,false,0); settle(m);
        assertEquals(694,m.y,.001);
    }
    @Test public void fullDisplayNotStableBoundsGatesPin() {
        Motion m=pad();
        m.sync(24,48,1140,1820,600,900,250,270,1200,1920);
        tap(m); m.begin();
        m.drag(MOVE,900,400);
        m.end(MOVE,1050,600,900,400,630,0,false,0); settle(m);
        assertEquals(MINI,m.mode); assertTrue(m.dockedRight());
    }
    @Test public void deliberateFlingNearEdgeStillStashes() {
        Motion m=pad();
        assertEquals(NONE,m.end(MOVE,1130,750,580,480,2016,1008,false,0));
        settle(m); assertEquals(TAB,m.mode);
        assertTrue(m.dockedRight()); assertEquals(785,m.y,.01);
        m.begin(); m.drag(MOVE,-200,0);
        assertTrue(m.pullingTab(940));
        assertEquals(COMMIT,m.end(MOVE,940,980,-200,0,0,0,false,0));
        settle(m); at(m,600,474,1);
    }
    @Test public void fastHorizontalSwipesAwayFromEdgeStayVisible() {
        for (int direction:new int[]{-1,1}) {
            Motion m=pad();
            float x=600+direction*245;
            m.drag(MOVE,direction*245,0);
            assertFalse(m.pinsOnRelease(x,500,direction*6000,0));
            assertEquals(COMMIT,m.end(MOVE,x,500,direction*245,0,direction*6000,0,false,0));
            settle(m);
            assertEquals(NORMAL,m.mode);
            assertTrue(m.x>=m.left && m.x+m.w*m.scale<=m.right);
            m.begin(); m.drag(BAR,direction*300,-60);
            assertEquals(NONE,m.end(BAR,x,600,direction*300,-60,direction*6000,-2100,false,0));
            settle(m);
            assertEquals(NORMAL,m.mode);
        }
    }

    @Test public void compactHorizontalPassDoesNotFlyIntoAnInvisibleTab() {
        Motion m=pad();
        tap(m);
        assertEquals(MINI,m.mode);
        // A fast pass across the compact title is not an edge stash.  The
        // compact task must remain on-screen and recoverable.
        m.begin();
        float releaseX=m.x+300;
        m.drag(MOVE,300,0);
        assertEquals(NONE,m.end(MOVE,releaseX,m.y,300,0,6000,0,false,0));
        settle(m);
        assertEquals(MINI,m.mode);
        assertTrue(m.x>=m.left && m.x+m.w*m.scale<=m.right);
        assertTrue(m.y>=m.top && m.y+m.h*m.scale<=m.bottom);
    }
    @Test public void pinRegrabDoesNotFlashOrResetTheBadge() {
        Motion m=pad();
        m.end(MOVE,1130,750,580,480,2016,1008,false,0);
        m.step(92_000_000L);
        float alpha=m.tabOpacity();
        assertTrue(alpha>0 && alpha<1);
        m.begin(); m.drag(MOVE,0,33);
        assertEquals(alpha,m.tabOpacity(),0);
        m.end(MOVE,1100,820,0,33,0,0,false,0);
        assertEquals(alpha,m.tabOpacity(),0);
        settle(m); assertEquals(1,m.tabOpacity(),0);
    }
    @Test public void miniTabRestoresToMiniAcrossRotationAndSwap() {
        Motion m=pad(); tap(m); m.begin();
        m.end(MOVE,160,750,40,460,-1600,0,false,0); settle(m);
        assertEquals(TAB,m.mode);
        m.sync(0,48,1920,1130,800,600,400,100);
        m.begin(); m.drag(MOVE,1830,50);
        m.end(MOVE,1870,600,1830,50,0,0,false,0); settle(m);
        assertEquals(TAB,m.mode); assertTrue(m.dockedRight());
        tap(m); assertEquals(MINI,m.mode); assertTrue(m.dockedRight());
        tap(m); at(m,400,100,1);
    }
    @Test public void fastInwardReturnDoesNotCaptureSlowDropStrip() {
        Motion m=pad();
        assertEquals(COMMIT,m.end(MOVE,25,700,-525,430,1500,0,false,0));
        assertEquals(NORMAL,m.mode);
        m=pad(); m.end(MOVE,25,700,-525,430,0,0,false,0);
        assertEquals(TAB,m.mode);
    }
    @Test public void minimizeAfterLastFrameOnlyAndNeverClose() {
        Motion m=departing();
        m.step(65_000_000L);
        assertFalse(m.canMinimize(true,true,true));
        m.followSlot(); m.step(180_000_000L);
        assertTrue(m.canMinimize(true,true,true));
        assertFalse(m.canMinimize(false,true,true));
        assertFalse(m.canMinimize(true,false,true));
        assertFalse(m.canMinimize(true,true,false));
        assertEquals(-100,m.y+m.h*m.scale,.01);
        m.cancel(); assertFalse(m.departing());
        assertEquals(MINI,m.mode); assertEquals(69,m.y,.01);
    }
    @Test public void exitCanBeRegrabbedOrInterrupted() {
        Motion m=departing();
        m.step(15_000_000L);
        float before=m.y;
        m.begin(); m.drag(MOVE,0,8);
        assertEquals(before+8,m.y,.002);
        assertFalse(m.departing());
        m.end(MOVE,120,220,0,8,0,0,false,0); settle(m);
        assertEquals(MINI,m.mode); assertTrue(m.y>=m.top);
        m=departing(); m.sync(0,48,1920,1130,800,600,400,100);
        assertFalse(m.departing()); assertEquals(MINI,m.mode);
        m=departing(); m.suspend(); assertFalse(m.departing());
    }
    @Test public void invalidVelocityDoesNotReusePreviousIntent() {
        resolve(50,800,-1500,0,false); assertTrue(path.pin);
        resolve(50,800,Float.NaN,0,false);
        assertFalse(path.pin); assertFalse(path.exit);
        assertEquals(0,path.dx,0); assertEquals(0,path.dy,0);
    }
    @Test public void releaseSymmetryAndBoundsStress() {
        Random r=new Random(804);
        FlingPath mirror=new FlingPath(1.75f);
        for(int i=0;i<20000;i++) {
            float x=r.nextInt(1200),y=r.nextInt(1920);
            float vx=r.nextInt(20000)-10000,vy=r.nextInt(20000)-10000;
            boolean mini=r.nextBoolean();
            resolve(x,y,vx,vy,mini);
            mirror.resolve(1200-x,y,-vx,vy,1200,1920,mini);
            assertEquals(path.pin,mirror.pin); assertEquals(path.exit,mirror.exit);
            assertFalse(path.pin && path.exit);
            if (path.pin) {
                assertTrue(Float.isFinite(path.tabY));
                assertEquals(path.tabY,mirror.tabY,.01f);
            }
        }
    }
}
