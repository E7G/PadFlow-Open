package dev.e7g.padflow;

import org.junit.Test;
import static org.junit.Assert.*;
import static dev.e7g.padflow.Motion.Action.*;
import static dev.e7g.padflow.Motion.Grip.*;
import static dev.e7g.padflow.MotionTest.*;

public class CornerDropTest {
    @Test public void onlyReleaseLabelsStayAboveResizeCover() {
        assertFalse(CornerDrop.hasLabel(Motion.FREE));
        assertFalse(CornerDrop.hasLabel(7)); // tab preview
        assertFalse(CornerDrop.hasLabel(TitleDrop.LEFT));
        assertTrue(CornerDrop.hasLabel(CornerDrop.FULL));
        assertTrue(CornerDrop.hasLabel(CornerDrop.SWITCH));
        assertTrue(CornerDrop.hasLabel(RatioLevels.PHONE));
        assertTrue(CornerDrop.hasLabel(RatioLevels.PORTRAIT));
        assertTrue(CornerDrop.hasLabel(RatioLevels.LANDSCAPE));
    }

    private Motion landscape() {
        Motion m=new Motion(1.75f);
        m.sync(0,49,1920,1102,718,888,601,156,1920,1200);
        m.begin();
        return m;
    }

    @Test public void matchesSixPercentQuarterCirclesOnlyOnOriginalSide() {
        for (boolean left:new boolean[]{false,true}) {
            int sign=left ? -1 : 1;
            for (int x=1;x<100;x++) for (int y=1;y<100;y++) {
                float px=left?x:1920-x;
                assertEquals(x*x+y*y<=72*72,CornerDrop.fullscreen(left,1920,1200,
                        px,1200-y,sign*480,130,718,888,1.75f));
                assertFalse(CornerDrop.fullscreen(!left,1920,1200,px,1200-y,-sign*480,130,718,888,1.75f));
            }
        }
    }
    @Test public void fullUsesTheFinalTouchOnEitherCornerWithoutChangingHome() {
        for (Motion.Grip g:new Motion.Grip[]{LEFT,RIGHT}) {
            Motion m=landscape();
            float dx=g==LEFT?-595:595,fx=g==LEFT?34:1886;
            m.drag(g,dx,145);
            assertEquals(CornerDrop.FULL,m.resizeHint(g,fx,1168,dx,145));
            assertEquals(FULL,m.end(g,fx,1168,dx,145,0,0,false,0));
            assertEquals(601,m.homeX,0);
            m.cancel(); at(m,601,156,1);
        }
    }
    @Test public void retreatDoesNotPromoteOrLeavePendingMode() {
        Motion m=landscape();
        m.drag(LEFT,-590,147);
        assertEquals(CornerDrop.FULL,m.resizeHint(LEFT,39,1170,-590,147));
        m.drag(LEFT,-26,12);
        assertEquals(Motion.FREE,m.resizeHint(LEFT,603,1035,-26,12));
        assertEquals(COMMIT,m.end(LEFT,603,1035,-26,12,0,0,false,0));
        settle(m);
        assertEquals(744,m.scale*m.w,.01);
    }
    @Test public void areaTargetUsesBothAxesWithoutOverscrollOrTap() {
        assertTrue(CornerDrop.fullscreen(false,1000,1000,903,906,100,150,800,800,1));
        assertFalse(CornerDrop.fullscreen(false,1000,1000,903,906,100,140,800,800,1));
        assertFalse(CornerDrop.fullscreen(false,1000,1000,972,976,0,0,800,800,1));
        assertFalse(CornerDrop.fullscreen(true,1000,1000,2,999,120,-93,800,800,1));
        assertFalse(CornerDrop.fullscreen(true,1000,1000,2,999,-9000,90,800,800,1));
        assertFalse(CornerDrop.fullscreen(true,1000,1000,Float.NaN,999,-12,60,800,800,1));
    }
    @Test public void miniRetainsItsSlotUntilActualPromotion() {
        Motion m=landscape();
        assertTrue(m.reserveCorner(1)); m.followSlot();
        float x=m.x,y=m.y,s=m.scale;
        m.begin(); m.drag(LEFT,-1660,850);
        assertEquals(FULL,m.end(LEFT,35,1170,-1660,850,0,0,false,0));
        m.cancel(); at(m,x,y,s);
        assertEquals(Motion.Mode.MINI,m.mode);
    }
    @Test public void outerMiniResizeNeverSlidesOutsideAndCenterIsMovable() {
        for (int i=0;i<2;i++) {
            Motion m=landscape(); assertTrue(m.reserveCorner(i)); m.followSlot();
            assertEquals(LEFT,m.compactGrip(.1f,.9f));
            assertEquals(RIGHT,m.compactGrip(.9f,.9f));
            assertEquals(MOVE,m.compactGrip(.5f,.95f));
            assertEquals(MOVE,m.compactGrip(.1f,.74f));
            m.begin(); m.drag(i==0?LEFT:RIGHT,0,320);
            assertTrue(m.x>=m.left && m.x+m.w*m.scale<=m.right+.001);
        }
    }
    @Test public void targetChangesTickOnceInEitherDirection() {
        assertFalse(CornerDrop.tick(-1,-1));
        assertTrue(CornerDrop.tick(-1,6));
        assertFalse(CornerDrop.tick(6,6));
        assertTrue(CornerDrop.tick(6,-1));
        assertTrue(CornerDrop.tick(8,-1));
    }
    @Test public void radiusIsInScreenSpaceAndUsesPreviewMode() {
        Motion m=landscape();
        assertEquals(32,m.bufferRadius(false),0);
        m.drag(LEFT,250,0);
        assertEquals(32,m.bufferRadius(true)*m.scale,.001);
        m.drag(LEFT,500,0);
        assertEquals(21,m.bufferRadius(true)*m.scale,.001);
        assertEquals(40,CornerDrop.widthDp(686));
        assertEquals(32,CornerDrop.heightDp(686));
        assertEquals(44,CornerDrop.widthDp(711));
        assertEquals(40,CornerDrop.heightDp(711));
    }
}
