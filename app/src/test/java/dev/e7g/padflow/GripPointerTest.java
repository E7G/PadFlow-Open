package dev.e7g.padflow;

import static android.view.PointerIcon.*;
import static dev.e7g.padflow.Motion.Grip.*;
import static dev.e7g.padflow.Motion.Mode.*;
import static org.junit.Assert.*;
import java.util.Random;
import org.junit.Test;

public class GripPointerTest {
    private Motion.Grip footer(float x,float y) {
        return GripPointer.hit(null,NORMAL,true,631,56,70,67,42,x,y);
    }

    @Test public void eachInnerBoundaryMatchesTheInputRegion() {
        assertEquals(LEFT,footer(69.9f,0));
        assertNull(footer(70,0));
        assertNull(footer(560.99f,55));
        assertEquals(RIGHT,footer(561,0));
        assertEquals(RIGHT,footer(630.99f,55));
        assertNull(footer(631,55));
        assertNull(footer(22,56));
        assertNull(footer(315,13.99f));
        assertNull(footer(247,14));
        assertEquals(BAR,footer(248,14));
        assertEquals(BAR,footer(381,55));
        assertNull(footer(382,55));
    }

    @Test public void measuredPickerMapsToOppositeDiagonals() {
        assertEquals(TYPE_TOP_RIGHT_DIAGONAL_DOUBLE_ARROW,GripPointer.icon(footer(30,29),NORMAL));
        assertEquals(TYPE_TOP_LEFT_DIAGONAL_DOUBLE_ARROW,GripPointer.icon(footer(601,29),NORMAL));
        assertEquals(TYPE_VERTICAL_DOUBLE_ARROW,GripPointer.icon(footer(316,29),NORMAL));
        assertEquals(TYPE_DEFAULT,GripPointer.icon(footer(160,29),NORMAL));
    }

    @Test public void mouseNoLongerOverCornerAfterSnap() {
        Motion m=new Motion(1.75f,new EdgeSlots());
        m.sync(0,49,1920,1102,631,1053,644,49,1920,1200);
        m.limits(-1,-1,220,true);
        m.begin();
        m.drag(RIGHT,93,-186);
        assertEquals(RIGHT,GripPointer.landing(m,70,67,42,56,1339,889));
        m.end(RIGHT,1339,889,93,-186,0,0,false,1);
        assertTrue(m.animating());
        assertNull(GripPointer.landing(m,70,67,42,56,1339,889));
        assertEquals(RIGHT,GripPointer.landing(m,70,67,42,56,1275,889));
        m.step(Long.MAX_VALUE);
        assertNull(GripPointer.landing(m,70,67,42,56,1339,889));
        m.mode=MINI;
        assertNull(GripPointer.landing(m,70,67,42,56,1275,889));
    }

    @Test public void compactHostUsesTaskPixelsAndSideTabCannotResize() {
        Motion m=new Motion(1.75f,new EdgeSlots());
        m.sync(0,49,1920,1102,631,1053,644,49,1920,1200);
        m.mode=MINI;
        m.scale=277f/1053;
        for(int y=0;y<456;y+=4) for(int x=0;x<273;x+=2) {
            Motion.Grip g=GripPointer.hit(m,MINI,false,273,456,70,67,42,x,y);
            assertEquals(m.compactGrip(x/273f,y/456f),g);
            assertEquals(MOVE,GripPointer.hit(m,TAB,false,273,456,70,67,42,x,y));
        }
        assertEquals(LEFT,GripPointer.hit(m,MINI,false,273,456,70,67,42,10,446));
        assertEquals(RIGHT,GripPointer.hit(m,MINI,false,273,456,70,67,42,263,446));
        assertNull(GripPointer.hit(m,MINI,true,273,456,70,67,42,10,446));
    }

    @Test public void normalGripAndRestoreAreDistinct() {
        assertEquals(TYPE_GRAB,GripPointer.icon(MOVE,NORMAL));
        assertEquals(TYPE_HAND,GripPointer.icon(MOVE,TAB));
        assertEquals(TYPE_HAND,GripPointer.icon(MOVE,MINI));
        assertEquals(MOVE,GripPointer.hit(null,NORMAL,false,133,42,70,67,42,66,21));
    }

    @Test public void invalidCoordinatesDoNotStartActions() {
        for(float value:new float[]{-1,Float.NaN,Float.POSITIVE_INFINITY,Float.NEGATIVE_INFINITY}) {
            assertNull(footer(value,20));
            assertNull(footer(5,value));
        }
        assertNull(GripPointer.hit(null,null,false,133,42,70,67,42,10,10));
    }

    @Test public void noRightClickOrChordActions() {
        assertTrue(GripPointer.primary(true,0));
        assertTrue(GripPointer.primary(true,1));
        for(int state=2;state<32;state++) {
            assertFalse(GripPointer.primary(true,state));
            assertTrue(GripPointer.primary(false,state));
        }
    }

    @Test public void menuFeedbackIsCenteredAndBounded() {
        assertEquals(-2,GripPointer.hoverOffset(0,119,2),0);
        assertEquals(0,GripPointer.hoverOffset(59.5f,119,2),0);
        assertEquals(2,GripPointer.hoverOffset(120,119,2),0);
        assertEquals(0,GripPointer.hoverOffset(40,0,2),0);
        assertEquals(0,GripPointer.hoverOffset(Float.NaN,119,2),0);
    }

    @Test public void footerHasNoDeadPixelsOrFalseCursorAtFractionalScales() {
        Random r=new Random(36);
        for(int i=0;i<20000;i++) {
            int w=315+r.nextInt(1606);
            float x=r.nextFloat()*w,y=r.nextFloat()*56;
            Motion.Grip g=GripPointer.hit(null,NORMAL,true,w,56,70,67,42,x,y);
            boolean corner=x<70 || x>=w-70;
            boolean bar=x>=w/2-67 && x<w/2+67 && y>=14;
            assertEquals(corner || bar,g!=null);
            assertEquals(bar,g==BAR);
        }
    }
}
