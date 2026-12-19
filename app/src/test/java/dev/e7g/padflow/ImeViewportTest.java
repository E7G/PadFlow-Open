package dev.e7g.padflow;

import java.util.Random;
import org.junit.Test;
import static org.junit.Assert.*;
import static dev.e7g.padflow.Motion.Grip.*;

public class ImeViewportTest {
    private final EdgeSlots slots=new EdgeSlots();
    private final Motion m=new Motion(1.75f,slots);
    private final ImeViewport view=new ImeViewport();
    private void layout(int w,int h,int x,int y) {
        m.sync(0,49,1920,1102,w,h,x,y,1920,1200);
    }
    private void show(int y) {
        slots.keyboard(y);
        view.resolve(m,slots.keyboardTop(),true,false,false);
    }
    private float bottom() { return view.y+view.height*view.sy; }

    @Test public void tallWindowClipsWithoutChangingAppOrHome() {
        layout(631,1053,644,49);
        show(622);
        assertEquals(553,view.height);
        assertEquals(602,bottom(),0);
        assertTrue(view.adjusted);
        assertEquals(1053,m.h,0);
        show(Integer.MAX_VALUE);
        assertFalse(view.adjusted);
        assertEquals(1102,bottom(),0);
        assertEquals(49,m.homeY,0);
    }

    @Test public void shortWindowMovesBeforeClippingAndRecoversOnFocusLoss() {
        layout(630,455,255,490);
        show(622);
        assertEquals(147,view.y,0);
        assertEquals(455,view.height);
        assertEquals(490,m.y,0);
        view.resolve(m,622,false,false,false);
        assertFalse(view.adjusted);
        assertEquals(490,view.y,0);
        show(622);
        assertEquals(602,bottom(),0);
    }

    @Test public void keyboardNeverRepositionsAnUnobstructedTask() {
        layout(480,440,255,130);
        for (int pos:new int[]{622,710,1100,1200,0,-1,Integer.MAX_VALUE}) {
            show(pos);
            assertFalse(view.adjusted);
            assertEquals(130,view.y,0);
        }
    }

    @Test public void keyboardCanReverseAndDoesNotCompoundOffsets() {
        layout(680,800,111,200);
        for (int i=0;i<30;i++) {
            for (int y=1110;y>=430;y-=10) {
                show(y);
                assertEquals(Math.min(1000,y-20),bottom(),.01f);
            }
            show(935); assertEquals(115,view.y,0);
            show(785); assertEquals(765,bottom(),0);
            show(Integer.MAX_VALUE); assertEquals(1000,bottom(),0);
        }
    }

    @Test public void coalescesDuplicateTopsAndCancelsToSettledPosition() {
        layout(631,1053,644,49);
        int[] changes={0};
        slots.keyboardChanged=()->{
            changes[0]++;
            view.resolve(m,slots.keyboardTop(),true,false,false);
        };
        ImeTrack ime=new ImeTrack(slots);
        ime.start(1200,622,true,false);
        ime.position(804); ime.position(804); ime.end(false);
        assertEquals(2,changes[0]); assertEquals(602,bottom(),0);
        ime.start(1200,622,false,false);
        ime.position(940); assertTrue(ime.end(true));
        ime.run(); assertEquals(602,bottom(),0);
        ime.reset(); assertEquals(1102,bottom(),0);
    }

    @Test public void fittedTaskUsesBufferCoordinates() {
        layout(1130,1400,35,256);
        show(622);
        assertTrue(m.fit.active());
        assertEquals(602,bottom(),.51f);
        assertEquals(m.scale,view.sy,0);
        assertTrue(view.height>553);
        show(Integer.MAX_VALUE);
        assertEquals(1102,bottom(),.01f);
    }

    @Test public void shortWindowFollowsFingerWhenKeyboardMoves() {
        layout(630,455,255,490);
        show(622);
        view.grab(m,MOVE); m.begin();
        m.drag(MOVE,30,-44);
        view.resolve(m,700,true,true,false);
        assertEquals(103,view.y,0);
        assertEquals(490,m.homeY,0);
        m.cancel(); view.clearGrab(); show(Integer.MAX_VALUE);
        assertEquals(490,view.y,0);
    }

    @Test public void resizeStartsAtVisibleBottomNotOffscreenCorner() {
        for (Motion.Grip grip:new Motion.Grip[]{LEFT,RIGHT}) {
            layout(631,1053,644,49);
            m.limits(-1,-1,220,true);
            show(622);
            view.grab(m,grip); m.begin();
            assertTrue(view.resizing());
            m.drag(grip,0,0);
            view.resolve(m,622,true,true,false);
            assertEquals(602,bottom(),.001f);
            assertEquals(1,view.sy,.001f);
            assertEquals(631,m.w*m.scaleX(),.001f);
            m.drag(grip,0,-62);
            view.resolve(m,Integer.MAX_VALUE,true,true,false);
            assertEquals(540,bottom(),.001f);
            assertEquals(Motion.Action.COMMIT,m.end(grip,700,512,0,-62,0,0,false,0));
            m.step(Long.MAX_VALUE);
            view.resolve(m,622,true,false,true);
            assertEquals(490,m.h*m.scale,.01f);
            assertEquals(539,bottom(),.01f);
            m.cancel(); view.clearGrab();
        }
    }

    @Test public void miniAndTabUseTheirOwnSlotPolicy() {
        layout(631,1053,644,49);
        show(622);
        assertTrue(m.reserveCorner(1));
        show(570);
        assertFalse(view.adjusted);
        assertEquals((int)m.h,view.height);
        assertEquals(m.y,view.y,0);
        m.begin(); m.drag(MOVE,10,100);
        m.end(MOVE,1912,585,10,100,0,0,false,0);
        m.step(Long.MAX_VALUE);
        assertEquals(Motion.Mode.TAB,m.mode);
        show(540); assertFalse(view.adjusted);
    }

    @Test public void randomBoundsDoNotOverdrawHiddenContentOrDriftHome() {
        Random r=new Random(18);
        for (int i=0;i<10000;i++) {
            int height=380+r.nextInt(1250),top=49+r.nextInt(Math.max(1,1054-height));
            layout(715,height,630,top);
            float original=m.y;
            int keyboard=410+r.nextInt(690);
            show(keyboard);
            assertTrue(view.height>0 && view.height<=m.h);
            assertTrue(view.y>=49 && bottom()<=keyboard-20+.51f);
            show(Integer.MAX_VALUE);
            assertEquals(original,view.y,0);
        }
    }
}
