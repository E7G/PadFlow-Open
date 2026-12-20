package dev.e7g.padflow;

import org.junit.Test;
import static org.junit.Assert.*;
import static dev.e7g.padflow.TitleDrop.*;

public class TitleDropTest {
    private final TitleDrop t=new TitleDrop();
    private static final int NONE=Motion.FREE,FULL=CornerDrop.FULL;

    @Test public void focusHandoffNeedsRealMoveThenPreviewBeforeRelease() {
        t.begin(1920,1200,1.75f,0,765,183);
        t.waitForFocus();
        assertFalse(t.resumeMove(false,true,40,774,163));
        assertFalse(t.needsRoute(895,14));
        t.route(SplitTarget.fullscreen(17,new Object(),true));
        assertNull(t.destination());
        assertEquals(NONE,t.update(895,14,60,NONE,true));
        assertTrue(t.resumeMove(true,true,80,789,141));
        assertFalse(t.waiting());
        assertFalse(t.resumeMove(true,true,90,789,135));
        assertEquals(NONE,t.update(789,141,80,NONE,false));
        assertEquals(FULL,t.update(895,14,710,NONE,false));
        assertEquals(FULL,t.update(895,14,716,NONE,true));
    }

    @Test public void noFocusOrLateReleaseCannotChooseAnotherTask() {
        t.begin(1920,1200,1.75f,0,765,183);
        t.waitForFocus();
        assertFalse(t.resumeMove(false,true,30,760,170));
        assertEquals(NONE,t.update(0,520,250,NONE,false));
        assertEquals(4,t.update(0,520,260,4,true));
        t.clear();
        assertFalse(t.resumeMove(true,true,300,0,520));
        assertEquals(NONE,t.update(895,14,710,NONE,false));
        t.begin(1920,1200,1.75f,800,765,183);
        t.waitForFocus();
        assertFalse(t.resumeMove(true,false,850,781,155));
        assertFalse(t.resumeMove(true,true,890,781,154));
        assertFalse(t.waiting());
    }

    @Test public void acquisitionRetainsOriginAndFastPassProtection() {
        t.begin(1920,1200,1.75f,0,960,36);
        t.waitForFocus();
        assertTrue(t.resumeMove(true,true,100,880,36));
        assertEquals(NONE,t.update(880,36,100,NONE,false));
        t.begin(1920,1200,1.75f,0,765,183);
        t.waitForFocus();
        assertFalse(t.resumeMove(false,true,120,820,100));
        assertTrue(t.resumeMove(true,true,140,895,14));
        assertEquals(NONE,t.update(895,14,140,NONE,false));
        assertEquals(NONE,t.update(895,14,142,NONE,true));
    }

    @Test public void focusedMoveCanChooseSplitButNotAfterCancel() {
        t.begin(1920,1200,1.75f,0,765,183);
        t.waitForFocus();
        assertTrue(t.resumeMove(true,true,100,709,209));
        assertTrue(t.needsRoute(45,530));
        t.route(SplitTarget.fullscreen(17,new Object(),true));
        assertEquals(LEFT,t.update(45,530,1200,NONE,false));
        t.clear();
        assertNull(t.destination());
        assertEquals(NONE,t.update(45,530,1210,NONE,true));
    }

    @Test public void lateOpenClearsTheOldSplitRouteAndRequiresAnotherMove() {
        t.begin(1920,1200,1.75f,0,765,183);
        t.route(SplitTarget.fullscreen(17,new Object(),true));
        assertEquals(LEFT,t.update(520,24,300,NONE,false));
        t.waitForFocus();
        assertNull(t.destination());
        assertEquals(NONE,t.update(520,24,310,NONE,true));
        assertTrue(t.resumeMove(true,true,350,530,24));
        assertTrue(t.needsRoute(530,24));
        assertEquals(NONE,t.update(530,24,352,NONE,true));
    }

    @Test public void padDynamicTopAndSideBoundaries() {
        t.begin(1920,1200,1.75f,0,960,175);
        assertEquals(LEFT,t.area(728,47,false,NONE));
        assertEquals(FULL,t.area(729,47,false,NONE));
        assertEquals(FULL,t.area(1189,47,false,NONE));
        assertEquals(RIGHT,t.area(1190,47,false,NONE));
        assertEquals(NONE,t.area(960,48,false,NONE));
        assertEquals(FULL,t.area(960,112,false,FULL));
        assertEquals(NONE,t.area(960,113,false,FULL));
        assertEquals(LEFT,t.area(83,360,false,NONE));
        assertEquals(NONE,t.area(84,360,false,NONE));
        assertEquals(LEFT,t.area(268,360,false,LEFT));
        assertEquals(NONE,t.area(269,360,false,LEFT));
        assertEquals(RIGHT,t.area(1836,360,false,NONE));
        assertEquals(NONE,t.area(1920,360,false,NONE));
        assertEquals(NONE,t.area(Float.NaN,1,false,NONE));
    }

    @Test public void verticalBranchesAndFullscreenCap() {
        t.begin(1200,1920,1.75f,0,600,464);
        assertEquals(FULL,t.area(600,55,true,NONE));
        assertEquals(TOP,t.area(600,56,true,NONE));
        assertEquals(TOP,t.area(200,191,true,NONE));
        assertEquals(NONE,t.area(200,192,true,NONE));
        assertEquals(NONE,t.area(600,1497,true,NONE));
        assertEquals(BOTTOM,t.area(600,1498,true,NONE));
        assertTrue(first(TOP)); assertFalse(first(BOTTOM));
    }

    @Test public void releaseMustKeepPreviewAndRespectExistingCorners() {
        t.begin(1920,1200,1.75f,0,960,175);
        assertFalse(t.needsRoute(960,175));
        assertTrue(t.needsRoute(525,30));
        t.route(SplitTarget.fullscreen(17,new Object(),true));
        assertFalse(t.needsRoute(525,30));
        assertEquals(LEFT,t.update(525,30,300,NONE,false));
        assertEquals(NONE,t.update(1520,30,340,NONE,true));
        assertEquals(RIGHT,t.update(1520,30,610,NONE,false));
        assertEquals(1,t.update(1880,30,620,1,true));
        assertEquals(4,t.update(10,500,990,4,false));
        assertEquals(LEFT,t.update(77,500,1200,NONE,false));
        assertEquals(LEFT,t.update(160,500,1250,NONE,true));
        t.clear();
        assertNull(t.destination());
        assertEquals(NONE,t.update(70,500,1300,NONE,true));
    }

    @Test public void portraitHighTitleCanMoveSidewaysWithoutEnteringSplit() {
        t.begin(1200,1920,1.75f,0,600,104);
        t.route(SplitTarget.fullscreen(17,new Object(),false));
        assertEquals(NONE,t.update(785,104,530,NONE,false));
        assertEquals(NONE,t.update(785,104,560,NONE,true));
    }

    @Test public void reentryAfterLeavingBeforeRouteCanSplit() {
        t.begin(1200,1920,1.75f,0,600,104);
        assertFalse(t.needsRoute(600,320));
        assertEquals(NONE,t.update(600,320,310,NONE,false));
        t.route(SplitTarget.fullscreen(17,new Object(),false));
        assertEquals(TOP,t.update(600,170,610,NONE,false));
        assertEquals(TOP,t.update(600,170,660,NONE,true));
    }

    @Test public void startingInTopStripDoesNotBlockFullscreen() {
        t.begin(1200,1920,1.75f,0,600,104);
        t.route(SplitTarget.fullscreen(17,new Object(),false));
        assertEquals(FULL,t.update(600,24,250,NONE,false));
        assertEquals(FULL,t.update(600,24,310,NONE,true));
    }

    @Test public void sideAndBottomStripsAlsoRequireEntry() {
        t.begin(1920,1200,1.75f,0,80,350);
        t.route(SplitTarget.fullscreen(17,new Object(),true));
        assertEquals(NONE,t.update(80,550,410,NONE,false));
        t.begin(1200,1920,1.75f,0,540,1675);
        t.route(SplitTarget.fullscreen(17,new Object(),false));
        assertEquals(NONE,t.update(630,1675,180,NONE,false));
        assertEquals(NONE,t.update(630,1450,520,NONE,false));
        assertEquals(BOTTOM,t.update(630,1650,840,NONE,false));
    }

    @Test public void fastPassCannotArmAndReturnRetracts() {
        t.begin(1920,1200,1.75f,0,960,175);
        assertEquals(NONE,t.update(960,25,50,NONE,false));
        assertEquals(FULL,t.update(960,25,192,NONE,false));
        assertEquals(FULL,t.update(960,105,285,NONE,false));
        assertEquals(NONE,t.update(960,170,400,NONE,false));
        assertEquals(NONE,t.update(960,25,550,NONE,true));
    }

    @Test public void missingSplitNeverTriggersAndShortDragIgnored() {
        t.begin(1920,1200,1.75f,0,960,70);
        t.route(null);
        assertEquals(NONE,t.update(960,20,300,NONE,false));
        assertEquals(NONE,t.update(530,20,700,NONE,false));
        assertEquals(FULL,t.update(960,2,1100,NONE,false));
    }

    @Test public void targetChangesDoNotJumpOrLeaveAFadeOnSplit() {
        TargetPose p=new TargetPose();
        p.update(LEFT,1,0,454,49,718,888,1920,1200);
        p.update(LEFT,1,200000000,410,49,718,888,1920,1200);
        assertEquals(960,p.w); assertEquals(0,p.x);
        p.update(RIGHT,1,220000000,920,49,718,888,1920,1200);
        assertEquals(0,p.x);
        p.update(RIGHT,1,420000000,950,49,718,888,1920,1200);
        assertEquals(960,p.x); assertEquals(960,p.w);
        assertEquals(0,p.releaseAmount(),0);
        p.update(TOP,0,430000000,66,160,718,1033,1200,1920);
        assertEquals(0,p.y); assertEquals(960,p.h);
        p.update(BOTTOM,0,440000000,66,800,718,1033,1200,1920);
        assertEquals(960,p.y); assertEquals(960,p.h);
        p.update(NONE,0,450000000,66,800,718,1033,1200,1920);
        assertTrue(p.settled(false)); assertEquals(0,p.amount,0);
    }

    @Test public void actualPinHasPriorityAndFullInheritsLift() {
        Motion m=new Motion(1.75f);
        m.sync(0,49,1920,1102,718,888,601,156,1920,1200);
        assertTrue(m.pinsOnRelease(78,470,-1800,200));
        assertFalse(m.pinsOnRelease(78,470,-115,0));
        m.lift.hold(1.02f);
        ExitPose p=new ExitPose(1,0,new Object(),0,m);
        assertEquals(594,p.left);
        assertEquals(1326,p.right);
        assertEquals(1062,p.bottom);
    }
}
