package dev.e7g.padflow;

import java.util.Random;
import org.junit.Test;
import static org.junit.Assert.*;

public class OpenPackTest {
    private final EdgeSlots slots=new EdgeSlots();

    private Motion task(int x,int y,int w,int h) {
        Motion m=new Motion(1.75f,slots);
        m.sync(0,49,1920,1102,w,h,x,y,1920,1200);
        return m;
    }

    private void verify(int gap,Motion... windows) {
        for (int i=0;i<windows.length;i++) {
            Motion a=windows[i];
            float x=a.finalX(),y=a.finalY();
            assertTrue(x>=0 && y>=49 && x+a.finalWidth()<=1920 && y+a.finalHeight()<=1102);
            for (int j=0;j<i;j++) {
                Motion b=windows[j];
                assertTrue(x+a.finalWidth()+gap<=b.finalX() || b.finalX()+b.finalWidth()+gap<=x ||
                        y+a.finalHeight()+gap<=b.finalY() || b.finalY()+b.finalHeight()+gap<=y);
            }
        }
    }

    @Test public void twoNativeCentredPanesMoveOnlyAsFarAsNeeded() {
        Motion old=task(601,156,718,888),front=task(611,156,718,888);
        assertTrue(slots.avoidNewWindow(front,old,0));
        assertEquals(0,old.finalX(),0);
        assertEquals(753,front.finalX(),0);
        verify(35,old,front);
        assertFalse(slots.avoidNewWindow(front,old,1));
        for (Motion m:new Motion[]{old,front}) {
            m.step(70_000_000);
            assertEquals(156,m.y,0);
            assertEquals(718,m.finalWidth(),0);
            assertEquals(888,m.finalHeight(),0);
            m.step(Long.MAX_VALUE);
        }
        verify(35,old,front);
    }

    @Test public void keepFrontWhenAFullMarginWouldNeedlesslyShiftIt() {
        Motion old=task(601,156,718,888),front=task(725,156,718,888);
        assertTrue(slots.avoidNewWindow(front,old,0));
        assertFalse(front.animating());
        verify(0,old,front);
    }

    @Test public void fourCrowdedPanesUseAvailableWidthBeforeHidingAnyHandle() {
        Motion a=task(266,260,446,680),b=task(747,260,446,680),
                c=task(1193,260,446,680),d=task(767,260,446,680);
        assertTrue(slots.avoidGroup(d,4,0));
        verify(35,a,b,c,d);
        assertTrue(a.finalX()<b.finalX() && b.finalX()<d.finalX() && d.finalX()<c.finalX());
        for (Motion m:new Motion[]{a,b,c,d}) {
            m.step(Long.MAX_VALUE);
            assertEquals(260,m.y,0);
        }
        verify(35,a,b,c,d);
    }

    @Test public void mixedAxesCanMakeRoomForTheFourthWithoutChangingSize() {
        Motion a=task(180,110,730,440),b=task(990,110,730,440),
                c=task(585,610,730,440),d=task(880,580,730,440);
        assertTrue(slots.avoidGroup(d,4,0));
        verify(35,a,b,c,d);
    }

    @Test public void respectManualOverlapAndSessionBarriers() {
        Motion a=task(100,150,500,800),b=task(120,150,500,800),
                c=task(1100,150,500,800),d=task(140,150,500,800);
        assertFalse(slots.avoidGroup(c,4,0));
        slots.keyboard(650);
        assertFalse(slots.avoidGroup(d,4,0));
        slots.keyboard(Integer.MAX_VALUE);
        a.slotUser=1;
        assertFalse(slots.avoidGroup(d,4,0));
        a.slotUser=0;
        b.slotRotation=1;
        assertFalse(slots.avoidGroup(d,4,0));
        b.slotRotation=0;
        slots.avoidGroup(d,4,0);
        assertTrue(a.atHome() && b.atHome() && c.atHome());
    }

    @Test public void groupFocusRequiresSamePeersAndCanOnlyResumeOnce() {
        OpenFocus g=new OpenFocus();
        Object a=new Object(),b=new Object(),c=new Object(),d=new Object();
        g.await(a,b,c,d,20,100,false,true);
        assertFalse(g.take(a,b,c,d,130,false,false));
        assertTrue(g.take(a,b,c,d,150,true,false));
        assertFalse(g.take(a,b,c,d,151,true,false));
        g.await(a,b,c,d,20,100,true,true);
        assertFalse(g.take(a,b,c,null,120,true,false));
        assertFalse(g.waiting());
        g.await(a,b,c,null,20,100,false,false);
        assertFalse(g.take(a,b,new Object(),null,130,true,false));
        g.await(a,b,c,null,20,100,false,false);
        assertFalse(g.take(a,b,c,null,601,true,false));
        g.await(a,b,c,c,20,100,false,false);
        assertFalse(g.waiting());
    }

    @Test public void irregularCorridorsNeverLoseSpaceOrResize() {
        Random r=new Random(750);
        for (int i=0;i<1500;i++) {
            Motion a=task(32,70,360+r.nextInt(105),790);
            Motion b=task(515,70,360+r.nextInt(105),790);
            Motion c=task(1000,70,360+r.nextInt(105),790);
            Motion d=task(525+r.nextInt(250),70,440+r.nextInt(39),790);
            assertTrue(slots.avoidGroup(d,4,0));
            verify(0,a,b,c,d);
            for (Motion m:new Motion[]{a,b,c,d}) {
                assertEquals(m.w,m.finalWidth(),0);
                assertEquals(m.h,m.finalHeight(),0);
                m.hide();
            }
        }
    }
}
