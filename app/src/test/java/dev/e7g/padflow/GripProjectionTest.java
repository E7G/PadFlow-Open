package dev.e7g.padflow;

import java.util.Random;
import org.junit.Test;
import static dev.e7g.padflow.GripProjection.*;
import static dev.e7g.padflow.Motion.Grip.*;
import static org.junit.Assert.*;

public class GripProjectionTest {
    private final GripProjection p=new GripProjection();

    private int pose(float sx,float sy,int bottom,boolean reset) {
        return p.update(631,bottom,sx,sy,133,42,631,56,reset);
    }

    private void check(float sx,float sy,int bottom) {
        assertEquals(133,133*p.topScale*sx,.001);
        assertEquals(42,42*p.vertical*sy,.001);
        assertEquals(56,56*p.vertical*sy,.001);
        assertEquals(631*sx/2,(p.topX+133*p.topScale/2)*sx,.001);
        assertEquals(631*sx,631*p.bottomScale*sx,.001);
        assertEquals(bottom*sy,(p.bottomY+56*p.vertical)*sy,.001);
    }

    @Test public void absentFooterNeverPublishesOrConsumesTheFirstNormalProjection() {
        for (int i=0;i<20;i++) {
            assertEquals(0,p.update(718,888,.312f,.312f,273,338,0,0,true));
            assertFalse(p.nativeAt(718,888));
        }
        assertEquals(TOP|BOTTOM,p.update(718,888,1,1,133,42,718,56,true));
        assertTrue(p.nativeAt(718,888));
        assertEquals(292.5f,p.topX,.001);
        assertEquals(832,p.bottomY,.001);
    }

    @Test public void aDetachedFooterDoesNotOverwriteTheCachedPair() {
        assertEquals(TOP|BOTTOM,pose(.65f,.52f,553,true));
        assertEquals(0,p.update(718,888,1,1,133,42,0,0,true));
        check(.65f,.52f,553);
        assertEquals(TOP|BOTTOM,p.update(718,888,1,1,133,42,718,56,true));
        assertEquals(0,p.update(718,888,1,1,133,42,718,56,false));
    }

    @Test public void onlyAConfirmedNativePairMayReuseBothBuffers() {
        assertFalse(p.nativeAt(0,0));
        assertFalse(p.nativeAt(631,888));
        pose(1,1,888,true);
        assertTrue(p.nativeAt(631,888));
        assertFalse(p.nativeAt(630,888));
        assertFalse(p.nativeAt(631,887));
        pose(.99f,1,888,false);
        assertFalse(p.nativeAt(631,888));
        pose(1,1.01f,888,false);
        assertFalse(p.nativeAt(631,888));
        pose(1,1,602,false);
        assertFalse(p.nativeAt(631,888));
        pose(1,1,888,false);
        assertTrue(p.nativeAt(631,888));
        assertEquals(0,pose(1,1,888,false));
    }

    @Test public void measuredWideAndNarrowPickerFrames() {
        for(float[] step:new float[][]{{994,658},{398,736},{631,1053}}) {
            float sx=step[0]/631,sy=step[1]/1053;
            assertEquals(TOP|BOTTOM,pose(sx,sy,1053,false));
            check(sx,sy,1053);
        }
    }

    @Test public void translationAndDuplicateSamplesNeedNoChildWrites() {
        assertEquals(TOP|BOTTOM,pose(1,1,1053,true));
        for(int i=0;i<200;i++) assertEquals(0,pose(1,1,1053,false));
        assertEquals(TOP,pose(.73f,1,1053,false));
        assertEquals(BOTTOM,pose(.73f,1,712,false));
        assertEquals(TOP|BOTTOM,pose(.73f,.85f,712,false));
        check(.73f,.85f,712);
    }

    @Test public void restoringNormalAfterHiddenOrCompactMustRepublish() {
        pose(1,1,1053,true);
        assertEquals(TOP|BOTTOM,pose(1,1,1053,true));
        assertEquals(0,pose(1,1,1053,false));
    }

    @Test public void visibleImeBottomAndHeldResizeShareTheSameScale() {
        Motion m=new Motion(1.75f);
        m.sync(0,49,1920,1102,631,1053,644,49,1920,1200);
        m.limits(-1,-1,0,true);
        ImeViewport view=new ImeViewport();
        view.resolve(m,622,true,false,false);
        assertEquals(553,view.height);
        view.grab(m,RIGHT);
        m.begin();
        m.drag(RIGHT,135,-45);
        view.resolve(m,622,true,true,false);
        assertTrue(view.resizing());
        assertNotEquals(m.scale,view.sy,.05);
        pose(m.scaleX(),view.sy,view.height,false);
        check(m.scaleX(),view.sy,553);
        view.clearGrab();
        m.cancel();
        view.resolve(m,Integer.MAX_VALUE,true,false,false);
        pose(m.scaleX(),view.sy,view.height,false);
        check(1,1,1053);
    }

    @Test public void oppositeCornerRegrabStartsAtTheRenderedShape() {
        Motion m=new Motion(1.75f);
        m.sync(0,49,1920,1102,631,1053,644,49,1920,1200);
        m.limits(-1,-1,0,true);
        m.begin(); m.drag(RIGHT,361,-393);
        assertEquals(Motion.Action.COMMIT,m.end(RIGHT,1606,686,361,-393,0,0,false,0));
        m.step(66_000_000L);
        assertTrue(m.animating());
        pose(m.scaleX(),m.scale,1053,false);
        check(m.scaleX(),m.scale,1053);
        m.begin(); m.drag(LEFT,0,0);
        assertEquals(0,pose(m.scaleX(),m.scale,1053,false));
        m.drag(LEFT,64,27);
        pose(m.scaleX(),m.scale,1053,false);
        check(m.scaleX(),m.scale,1053);
    }

    @Test public void tooSmallToFitCapsBothControlsWithoutOverlap() {
        pose(.14f,.28f,200,false);
        assertEquals(0,p.topX,.001);
        assertEquals(631,133*p.topScale,.001);
        assertEquals(42*p.vertical,p.bottomY,.001);
        assertEquals(200,p.bottomY+56*p.vertical,.001);
    }

    @Test public void ignoreInvalidParentAndKeepLastValidTransform() {
        pose(.65f,.52f,553,false);
        for(float v:new float[]{0,-1,Float.NaN,Float.POSITIVE_INFINITY}) {
            assertEquals(0,pose(v,1,553,false));
            assertEquals(0,pose(1,v,553,false));
        }
        assertEquals(0,pose(1,1,0,false));
        check(.65f,.52f,553);
    }

    @Test public void fittedParentWithFractionalWidthHasNoEdgeDrift() {
        Random r=new Random(3400);
        for(int i=0;i<20000;i++) {
            float sx=.12f+r.nextFloat()*2.5f,sy=.12f+r.nextFloat()*2.5f;
            int width=320+r.nextInt(1820),bottom=145+r.nextInt(1900);
            int fw=Math.round(width*(.41f+r.nextFloat()*.59f));
            p.update(width,bottom,sx,sy,133,42,fw,56,false);
            assertEquals(width*sx,fw*p.bottomScale*sx,.002);
            assertEquals(width*sx/2,(p.topX+133*p.topScale/2)*sx,.002);
            assertEquals(Math.min(width*sx,133),133*p.topScale*sx,.002);
            assertEquals(bottom*sy,(p.bottomY+56*p.vertical)*sy,.002);
            assertTrue(p.topX>=0 && p.bottomY+.001f>=42*p.vertical);
        }
    }
}
