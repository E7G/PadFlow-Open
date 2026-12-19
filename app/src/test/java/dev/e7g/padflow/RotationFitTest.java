package dev.e7g.padflow;

import java.util.Random;
import org.junit.Test;
import static org.junit.Assert.*;
import static dev.e7g.padflow.Motion.Grip.*;
import static dev.e7g.padflow.Motion.Action.*;

public class RotationFitTest {
    private static void wide(Motion m,boolean portrait) {
        m.sync(0,49,portrait ? 1200 : 1920,portrait ? 1822 : 1102,
                1295,888,601,156,portrait ? 1200 : 1920,portrait ? 1920 : 1200);
    }

    private static Motion projected() {
        Motion m=new Motion(1.75f);
        wide(m,false);
        wide(m,true);
        return m;
    }

    private static void tap(Motion m) {
        m.begin();
        m.end(MOVE,0,0,0,0,0,0,true,0);
        m.step(Long.MAX_VALUE);
    }

    private static void portrait(Motion m) {
        assertTrue(m.fit.active());
        assertEquals(35,m.x,0);
        assertEquals(1130,m.w*m.scaleX(),.001f);
        assertEquals(1130f/1295,m.scale,.0001f);
        assertEquals(Math.round(49+(1773-m.h*m.scale)*107/165),m.y,0);
        assertEquals(1295,m.w,0);
        assertTrue(m.keepBuffer());
    }

    @Test public void taskFitsByWidthRetainingAnchorAndNativeDimensions() {
        Motion m=projected();
        portrait(m);
        assertFalse(m.fitRestored());
        wide(m,false);
        assertEquals(601,m.x,0);
        assertEquals(156,m.y,0);
        assertEquals(1,m.scale,0);
        assertFalse(m.fit.active());
    }

    @Test public void portraitHeightFitsOnWideDisplayAndReverses() {
        Motion m=new Motion(1.75f);
        m.sync(0,49,1200,1822,800,1450,200,182,1200,1920);
        m.sync(0,49,1920,1102,800,1450,200,182,1920,1200);
        assertEquals(49,m.y,0);
        assertEquals(1102,m.y+m.h*m.scale,.001f);
        assertEquals(960,m.x+m.w*m.scale/2,.5f);
        assertTrue(m.keepBuffer());
        m.sync(0,49,1200,1822,800,1450,200,182,1200,1920);
        assertEquals(200,m.x,0);
        assertEquals(182,m.y,0);
        assertEquals(1,m.scale,0);
    }

    @Test public void repeatedConfigurationAndInsetsDoNotDrift() {
        Motion m=projected();
        for (int i=0;i<200;i++) {
            m.sync(0,70,1200,1710,1295,888,601,156,1200,1920);
            wide(m,true);
            portrait(m);
            wide(m,false);
            wide(m,true);
        }
        portrait(m);
    }

    @Test public void miniAndBubbleRestoreToProjectedHome() {
        Motion m=projected();
        tap(m);
        assertEquals(Motion.Mode.MINI,m.mode);
        tap(m);
        portrait(m);
        m.begin(); m.drag(MOVE,-588,0);
        m.end(MOVE,12,m.y+14,-588,0,0,0,false,0);
        m.step(Long.MAX_VALUE);
        assertEquals(Motion.Mode.TAB,m.mode);
        tap(m);
        portrait(m);
    }

    @Test public void compactBeforeRotationKeepsTheNewHomeAndBubbleSize() {
        Motion m=new Motion(1.75f);
        wide(m,false);
        assertTrue(m.reserveCorner(1));
        wide(m,true);
        assertEquals(1179,m.x+m.w*m.scaleX(),.001f);
        assertEquals(276.51f,m.h*m.scale,.001f);
        tap(m);
        portrait(m);
    }

    @Test public void movingDoesNotResizeTheBufferButBottomCornerDoes() {
        Motion m=projected();
        float y=m.y;
        m.begin(); m.drag(MOVE,0,-300);
        assertEquals(COMMIT,m.end(MOVE,600,y-280,0,-300,0,0,false,0));
        m.step(Long.MAX_VALUE);
        assertTrue(m.keepBuffer());
        assertEquals(y-300,m.y,.001f);
        m.sync(0,49,1200,1822,1295,888,35,Math.round(m.y),1200,1920);
        assertEquals(y-300,m.y,.001f);
        m.limits(-1,-1,220,true);
        m.begin(); m.drag(RIGHT,-248,0);
        assertEquals(COMMIT,m.end(RIGHT,886,1150,-248,0,0,0,false,0));
        m.step(Long.MAX_VALUE);
        assertFalse(m.keepBuffer());
        assertEquals(875,m.scaleX()*m.w,.001f);
        assertEquals(888*1130f/1295,m.scale*m.h,.001f);
        m.sync(0,49,1200,1822,875,775,35,Math.round(m.y),1200,1920);
        assertEquals(1,m.scale,0);
        assertFalse(m.fit.active());
    }

    @Test public void cancelledDragAndSlowBarRetreatKeepFit() {
        Motion m=projected();
        m.begin(); m.drag(LEFT,280,-170); m.cancel();
        portrait(m);
        m.begin(); m.drag(BAR,0,-35);
        assertEquals(NONE,m.end(BAR,600,1300,0,-35,0,0,false,0));
        m.step(Long.MAX_VALUE);
        portrait(m);
    }

    @Test public void defaultMarginUsesSmallestWidthAndNoInsetOnOrdinarySizes() {
        Motion m=new Motion(2.5f);
        m.sync(0,40,1200,1800,1400,900,200,100,1200,1920);
        assertEquals(15,m.x,0);
        assertEquals(1170,m.w*m.scale,.001f);
        m.sync(0,40,1200,1800,1190,900,10,100,1200,1920);
        assertEquals(10,m.x,0);
        assertEquals(1,m.scale,0);
    }

    @Test public void mixedTasksRetainIndependentProjectionsAcrossRotation() {
        EdgeSlots slots=new EdgeSlots();
        Motion a=new Motion(1.75f,slots),b=new Motion(1.75f,slots);
        wide(a,false);
        b.sync(0,49,1920,1102,750,600,220,280,1920,1200);
        assertTrue(b.reserveCorner(1));
        wide(a,true);
        b.sync(0,49,1200,1822,750,600,220,280,1200,1920);
        portrait(a);
        assertFalse(b.fit.active());
        assertEquals(1179,b.x+b.w*b.scaleX(),.001f);
        tap(b);
        assertEquals(1,b.scale,0);
        portrait(a);
    }

    @Test public void randomizedOversizeKeepsAllFourCornersVisible() {
        Motion m=new Motion(1.75f);
        Random r=new Random(170);
        for (int i=0;i<20000;i++) {
            int w=430+r.nextInt(1480),h=460+r.nextInt(1380);
            int sw=i%2==0 ? 1200 : 1920,sh=3120-sw;
            if (w<=sw && h<=sh-147) continue;
            m.sync(0,49,sw,sh-98,w,h,r.nextInt(1300),r.nextInt(1300),sw,sh);
            assertTrue(m.scale>0 && m.scale<1 && m.keepBuffer());
            assertTrue(m.x>=35 && m.y>=49);
            assertTrue(m.x+w*m.scale<=sw-35+.51f && m.y+h*m.scale<=sh-98+.51f);
        }
    }

    private static Motion movedTall() {
        Motion m=new Motion(1.75f);
        m.sync(0,49,1920,1102,1130,1400,135,49,1920,1200);
        return m;
    }

    @Test public void zeroTravelDuringCompactRoundTripDoesNotEraseManualOffset() {
        Motion m=movedTall();
        tap(m);
        m.sync(0,49,1200,1822,1130,1400,135,49,1200,1920);
        m.sync(0,49,1920,1102,1130,1400,135,49,1920,1200);
        tap(m);
        assertEquals(135,m.x,0);
        assertEquals(49,m.y,0);
        assertTrue(m.keepBuffer());
    }

    @Test public void acknowledgedClampKeepsAnchorButExplicitMoveReplacesIt() {
        Motion m=movedTall();
        m.sync(0,49,1200,1822,1130,1400,135,49,1200,1920);
        assertTrue(m.fitRestored());
        assertEquals(70,m.x,0);
        m.sync(0,49,1200,1822,1130,1400,70,49,1200,1920);
        m.sync(0,49,1920,1102,1130,1400,70,49,1920,1200);
        assertEquals(135,m.x,0);
        m.sync(0,49,1920,1102,1130,1400,445,49,1920,1200);
        assertEquals(445,m.x,0);
    }

    @Test public void cancelledClampAndResizingInvalidatePreviousOrigin() {
        Motion m=movedTall();
        m.sync(0,49,1200,1822,1130,1400,135,49,1200,1920);
        assertTrue(m.fitRestored());
        m.cancel();
        m.sync(0,49,1920,1102,1130,1400,70,49,1920,1200);
        assertEquals(70,m.x,0);
        m.sync(0,49,1920,1102,920,1290,240,49,1920,1200);
        assertEquals(240,m.x,0);
    }
}
