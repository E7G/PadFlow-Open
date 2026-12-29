package dev.e7g.padflow;

import static dev.e7g.padflow.Motion.Grip.*;
import static org.junit.Assert.*;
import org.junit.Test;

public class FooterGeometryTest {
    private final FooterGeometry strip=new FooterGeometry(1920,1200);

    private Motion.Grip hit(float x,float y) {
        return GripPointer.hit(null,Motion.Mode.NORMAL,true,strip.buffer,56,
                strip.corner,strip.middle,42,x,y);
    }

    @Test public void onlyASeparateBadgeCanReuseTheMeasuredTitleRaster() {
        assertTrue(GripProjection.tabRaster(true,133,42,112));
        assertFalse(GripProjection.tabRaster(false,133,42,112));
        assertFalse(GripProjection.tabRaster(true,112,112,112));
        assertFalse(GripProjection.tabRaster(true,133,40,112));
        assertFalse(GripProjection.tabRaster(true,133,42,96));
        assertFalse(GripProjection.tabRaster(true,0,0,112));
    }

    @Test public void miniBackdropRequiresTheSameBoundedRasterAndASeparateGlyph() {
        assertFalse(GripProjection.miniBackdrop(false,273,456,273,456,112));
        assertFalse(GripProjection.miniBackdrop(true,273,455,273,456,112));
        assertFalse(GripProjection.miniBackdrop(true,224,277,223,277,112));
        assertFalse(GripProjection.miniBackdrop(true,273,640,273,640,112));
        assertFalse(GripProjection.miniBackdrop(true,0,0,0,0,112));
        assertFalse(GripProjection.miniBackdrop(true,273,456,273,456,96));
        for (int[] pair:new int[][]{{273,456},{224,277}}) {
            int w=pair[0],h=pair[1];
            assertTrue(GripProjection.miniBackdrop(true,w,h,w,h,112));
            for (int x:new int[]{0,41,70,111}) for (int y:new int[]{0,55,111})
                assertEquals(MOVE,GripPointer.hit(null,Motion.Mode.TAB,false,w,h,0,0,0,x*w/112f,y*h/112f));
            assertNull(GripPointer.hit(null,Motion.Mode.TAB,false,w,h,0,0,0,w,h-1));
        }
    }

    @Test public void parkedTitleCoversBothEdgesAndDoesNotLoseItsNativeReset() {
        int w=133,h=42;
        for (int[] task:new int[][]{{631,1053},{718,888},{721,1200}}) {
            float sx=task[0]/(float)w,sy=task[1]/(float)h;
            assertEquals(112,w*sx*(112f/task[0]),.001);
            assertEquals(112,h*sy*(112f/task[1]),.001);
            for (float x:new float[]{0,41,70,111})
                assertEquals(MOVE,GripPointer.hit(null,Motion.Mode.TAB,false,w,h,0,0,0,x*w/112,111*h/112f));
            assertNull(GripPointer.hit(null,Motion.Mode.TAB,false,w,h,0,0,0,w,h-1));
            GripProjection p=new GripProjection();
            p.update(task[0],task[1],1,1,w,h,strip.buffer,56,true);
            assertEquals(GripProjection.TOP|GripProjection.BOTTOM,
                    p.update(task[0],task[1],1,1,w,h,strip.buffer,56,true));
            assertEquals((task[0]-w)/2f,p.topX,.001);
            assertEquals(1,p.topScale,0);
        }
    }

    @Test public void sameFooterCoversTheOppositeDownThroughBoundsChange() {
        GripProjection p=new GripProjection();
        for (int[] pair:new int[][]{{631,875},{875,665},{665,631}}) {
            int before=pair[0],after=pair[1];
            strip.update(before,70,67);
            int old=strip.corner;
            for (int width:pair) {
                float sx=after/(float)width;
                p.update(width,1053,sx,1,133,42,strip.buffer,56,true);
                float scale=p.bottomScale*sx;
                assertEquals(after,strip.buffer*scale,.001);
                // A touch region update can arrive before or after the
                // parent matrix. Either region must include the test points.
                float right=(after-34)/scale;
                assertTrue(right>=strip.buffer-old && right<strip.buffer);
                strip.update(width,70,67);
                assertEquals(RIGHT,hit(right,34));
                assertEquals(LEFT,hit(33/scale,34));
                assertEquals(BAR,hit(after*.5f/scale,34));
                assertEquals(1046,49+p.bottomY,.001);
            }
        }
    }

    @Test public void projectedTargetsAndInkKeepPhysicalSizeAcrossTheWholeRange() {
        assertEquals(1200,strip.buffer);
        assertEquals(strip.buffer,new FooterGeometry(1200,1920).buffer);
        for (int width=315;width<=1920;width++) {
            strip.update(width,70,67);
            assertEquals(width,strip.visible);
            float scale=width/(float)strip.buffer;
            assertEquals(70,strip.corner*scale,.801);
            assertEquals(67,strip.middle*scale,.801);
            assertEquals(112,112*strip.canvasScale*scale,.001);
            assertEquals(width/2f,(strip.buffer/2)*scale,.001);
            assertEquals(LEFT,hit(strip.corner-.01f,0));
            assertNull(hit(strip.corner,0));
            assertEquals(RIGHT,hit(strip.buffer-strip.corner,55));
            assertNull(hit(strip.buffer-strip.corner-.01f,55));
            assertEquals(BAR,hit(strip.buffer/2-strip.middle,14));
            assertNull(hit(strip.buffer/2+strip.middle,14));
            assertNull(hit(strip.buffer/2,13));
            assertFalse(strip.update(width,70,67));
        }
    }

    @Test public void unchangedIntegerRegionsCanSkipBinderButStillRefreshTheDrawing() {
        assertTrue(strip.update(1200,70,67));
        assertFalse(strip.update(1201,70,67));
        assertEquals(1201,strip.visible);
        assertEquals(1200f/1201,strip.canvasScale,0);
        assertTrue(strip.update(631,70,67));
        assertEquals(133,strip.corner);
        assertEquals(127,strip.middle);
        assertFalse(strip.update(0,70,67));
        assertEquals(631,strip.visible);
    }
}
