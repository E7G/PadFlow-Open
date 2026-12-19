package dev.e7g.padflow;

import java.util.Random;
import org.junit.Test;
import static org.junit.Assert.*;
import static dev.e7g.padflow.Motion.Action.*;
import static dev.e7g.padflow.Motion.Mode.*;
import static dev.e7g.padflow.Motion.Grip.MOVE;
import static dev.e7g.padflow.MotionTest.*;

public class RestoreSpaceTest {
    private final RestoreSpace space=new RestoreSpace();
    private final EdgeSlots slots=new EdgeSlots();

    private Motion task(int x,int y,int w,int h) {
        Motion m=new Motion(1.75f,slots);
        m.sync(0,49,1920,1102,w,h,x,y,1920,1200);
        return m;
    }

    private Motion.Action click(Motion m) {
        m.begin();
        return m.end(MOVE,0,0,0,0,0,0,true,0);
    }

    private void pin(Motion m) {
        m.begin();
        m.end(MOVE,10,600,0,0,0,0,false,0);
        settle(m);
        assertEquals(TAB,m.mode);
    }

    @Test public void landscapeReproductionMovesOnlyTheRestoredTask() {
        Motion m=task(601,156,718,888);
        tap(m);
        Motion picker=task(100,49,631,1053);
        assertEquals(COMMIT,click(m));
        assertTrue(m.animating());
        settle(m);
        at(m,766,156,1);
        at(picker,100,49,1);
        assertEquals(35,m.x-(picker.x+picker.w),0);
        m.sync(0,49,1920,1102,718,888,766,156,1920,1200);
        tap(m);
        assertEquals(NONE,click(m));
        settle(m);
        at(m,766,156,1);
    }

    @Test public void portraitReproductionChoosesLeastOverlap() {
        assertTrue(space.place(0,49,1200,1822,241,443,718,1033,240,384,961,1584,35));
        assertEquals(0,space.x);
        assertEquals(443,space.y);
    }

    @Test public void croppedMarginNeverMovesTheOtherAxis() {
        assertTrue(space.place(10,30,1010,730,390,150,400,500,115,70,600,678,35));
        assertEquals(610,space.x);
        assertEquals(150,space.y);
        assertTrue(space.place(10,30,1010,1730,390,290,400,500,150,751,900,1650,35));
        assertEquals(390,space.x);
        assertEquals(216,space.y);
    }

    @Test public void clearanceHasPriorityOverShorterPartialShift() {
        assertTrue(space.place(0,0,1200,1400,280,300,610,500,300,100,900,820,35));
        assertEquals(280,space.x);
        assertEquals(855,space.y);
        assertTrue(space.place(0,0,1400,1000,450,100,500,800,560,0,840,1000,20));
        assertEquals(40,space.x); // equal distances prefer left
    }

    @Test public void noIntersectionNoDrift() {
        assertFalse(space.place(0,0,1200,1400,600,500,600,500,0,200,600,900,35));
        assertEquals(600,space.x);
        assertEquals(500,space.y);
        assertFalse(space.place(0,0,1200,1400,0,0,1200,1400,100,100,600,900,35));
    }

    @Test public void hiddenAndCompactTasksDoNotBlockRestoration() {
        Motion m=task(601,156,718,888);
        Motion other=task(100,49,631,1053);
        tap(m);
        other.suspend();
        assertEquals(NONE,click(m));
        settle(m);
        at(m,601,156,1);
        other.sync(0,49,1920,1102,631,1053,100,49,1920,1200);
        tap(m); tap(other);
        assertEquals(NONE,click(m));
        settle(m);
        at(m,601,156,1);
    }

    @Test public void usePeerDestinationDuringSimultaneousRestores() {
        Motion m=task(601,156,718,888),a=task(100,49,631,1053);
        tap(m); tap(a);
        assertEquals(NONE,click(a));
        assertTrue(a.animating());
        assertEquals(COMMIT,click(m));
        settle(m); settle(a);
        at(m,766,156,1);
        at(a,100,49,1);
    }

    @Test public void pinnedNormalAvoidsButPinnedMiniReturnsToItsSlot() {
        Motion m=task(601,156,718,888);
        pin(m);
        task(100,49,631,1053);
        assertEquals(COMMIT,click(m));
        settle(m); at(m,766,156,1);
        tap(m); pin(m);
        assertEquals(NONE,click(m)); settle(m);
        assertEquals(MINI,m.mode);
        assertEquals(COMMIT,click(m)); settle(m);
        at(m,766,156,1);
    }

    @Test public void explicitDragAndCancellationKeepUserControl() {
        Motion m=task(601,156,718,888);
        tap(m);
        task(100,49,631,1053);
        assertEquals(COMMIT,click(m));
        m.step(40_000_000);
        m.cancel(); at(m,601,156,1);
        m.begin(); m.drag(MOVE,-120,0);
        assertEquals(COMMIT,m.end(MOVE,840,180,-120,0,0,0,false,0));
        settle(m); at(m,481,156,1);
    }

    @Test public void skipStaleOrientationAndUseLastFocusedPeer() {
        Motion m=task(601,156,718,888);
        Motion a=task(100,49,631,1053);
        Motion b=task(1190,49,610,1053);
        task(100,49,631,1053).sync(0,49,1200,1822,700,1053,408,49,1200,1920);
        tap(m); tap(m);
        at(m,437,156,1);
        slots.show(a,true);
        tap(m); tap(m);
        at(m,766,156,1);
        at(b,1190,49,1);
    }

    @Test public void temporaryKeyboardDoesNotChangePermanentDestination() {
        Motion m=task(601,156,718,888);
        task(100,49,631,1053);
        tap(m); slots.keyboard(622);
        assertEquals(COMMIT,click(m));
        settle(m); at(m,766,156,1);
        slots.keyboard(Integer.MAX_VALUE); at(m,766,156,1);
    }

    @Test public void enteringNormalTaskMovesOnlyThePreviousWindow() {
        Motion old=task(601,156,718,888),front=task(100,49,631,1053);
        assertTrue(slots.avoidNewWindow(front,old,0));
        at(old,601,156,1);
        assertFalse(slots.avoidNewWindow(front,old,0));
        old.step(40_000_000);
        assertTrue(old.x>601 && old.x<766);
        settle(old);
        at(old,766,156,1);
        at(front,100,49,1);
    }

    @Test public void interruptedSlideContinuesFromFingerNotOldDestination() {
        Motion old=task(601,156,718,888),front=task(100,49,631,1053);
        assertTrue(slots.avoidNewWindow(front,old,0));
        old.step(40_000_000);
        float interrupted=old.x;
        old.begin();
        old.drag(MOVE,-55,0);
        assertEquals(COMMIT,old.end(MOVE,915,180,-55,0,0,0,false,60_000_000));
        old.step(400_000_000);
        at(old,interrupted-55,156,1);
        at(front,100,49,1);
    }

    @Test public void newWindowSkipImeMiniAndReplacedPeer() {
        Motion old=task(601,156,718,888),front=task(100,49,631,1053);
        slots.keyboard(622);
        assertFalse(slots.avoidNewWindow(front,old,0));
        slots.keyboard(Integer.MAX_VALUE);
        tap(front);
        assertFalse(slots.avoidNewWindow(front,old,0));
        front.hide();
        front=task(100,49,631,1053);
        Motion replacement=task(30,200,600,770);
        assertFalse(slots.avoidNewWindow(front,old,0));
        replacement.suspend();
        assertTrue(slots.avoidNewWindow(front,old,0));
        old.cancel();
        at(old,601,156,1);
    }

    private int overlap(int x,int y,int w,int h,int l,int t,int r,int b) {
        return Math.max(0,Math.min(x+w,r)-Math.max(x,l))*
                Math.max(0,Math.min(y+h,b)-Math.max(y,t));
    }

    @Test public void randomPlacementsStayInsideAndNeverIncreaseOverlap() {
        Random random=new Random(240);
        for (int i=0;i<20000;i++) {
            int sw=600+random.nextInt(2400),sh=700+random.nextInt(2300);
            int w=100+random.nextInt(sw-99),h=100+random.nextInt(sh-99);
            int x=random.nextInt(sw-w+1),y=random.nextInt(sh-h+1);
            int l=random.nextInt(sw),t=random.nextInt(sh);
            int r=l+1+random.nextInt(sw-l),b=t+1+random.nextInt(sh-t);
            int before=overlap(x,y,w,h,l,t,r,b);
            boolean changed=space.place(0,0,sw,sh,x,y,w,h,l,t,r,b,random.nextInt(80));
            assertEquals(changed,x!=space.x || y!=space.y);
            assertTrue(x==space.x || y==space.y);
            assertTrue(space.x>=0 && space.y>=0 && space.x+w<=sw && space.y+h<=sh);
            int after=overlap(space.x,space.y,w,h,l,t,r,b);
            assertTrue(after<=before);
            if (before==0) assertFalse(changed);
            if (l>=w || sw-r>=w || t>=h || sh-b>=h) assertEquals(0,after);
        }
    }
}
