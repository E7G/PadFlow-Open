package dev.e7g.padflow;

import java.util.ArrayList;
import java.util.Random;
import org.junit.Test;
import static org.junit.Assert.*;
import static dev.e7g.padflow.MotionTest.*;

public class VacantSpaceTest {
    private final EdgeSlots slots=new EdgeSlots();
    private Motion task(int x) {
        Motion m=new Motion(1.75f,slots);
        m.sync(0,49,1920,1102,631,1053,x,49,1920,1200);
        return m;
    }

    @Test public void restoreThirdDoesNotCoverSecond() {
        Motion middle=task(644),left=task(0),last=task(120);
        tap(last); tap(last);
        at(last,1275,49,1);
        at(middle,644,49,1);
        at(left,0,49,1);
    }

    @Test public void restoreChecksOtherWindowsEvenWhenFrontIsClear() {
        Motion middle=task(644),left=task(0),last=task(666);
        tap(last); tap(last);
        at(last,1275,49,1);
        at(middle,644,49,1);
        at(left,0,49,1);
    }

    @Test public void launchAvoidsThirdWindowWhenTwoAreAlreadyVisible() {
        Motion middle=task(644),left=task(0);
        InstanceTarget.Bounds launch=InstanceTarget.beside(middle);
        assertEquals(1275,launch.x());
        assertEquals(49,launch.y());
        at(left,0,49,1);
    }

    @Test public void launchDoesNotReuseCompactHome() {
        Motion middle=task(644),left=task(0);
        assertTrue(left.reserveCorner(1));
        InstanceTarget.Bounds launch=InstanceTarget.beside(middle);
        assertEquals(8,launch.x());
        assertTrue(launch.x()+launch.width()<=middle.x);
        assertEquals(Motion.Mode.MINI,left.mode);
        assertEquals(0,left.homeX,0);
    }

    @Test public void otherProfilesAndStaleTransformsAreNotObstacles() {
        Motion middle=task(644),left=task(0);
        left.slotUser=10;
        assertEquals(0,InstanceTarget.beside(middle).x());
        left.slotUser=0; left.slotRotation=2;
        assertEquals(0,InstanceTarget.beside(middle).x());
        left.slotRotation=0; left.suspend();
        assertEquals(0,InstanceTarget.beside(middle).x());
    }

    @Test public void suspendedSearchWhileImeIsMoving() {
        Motion middle=task(644);
        task(0);
        slots.keyboard(500);
        assertEquals(0,InstanceTarget.beside(middle).x());
        slots.keyboard(Integer.MAX_VALUE);
        assertEquals(1275,InstanceTarget.beside(middle).x());
    }

    @Test public void nearestGapMatchesExhaustiveGridIncludingDiagonalAndNoSpace() {
        Random rand=new Random(3201);
        VacantSpace vacant=new VacantSpace();
        RestoreSpace p=new RestoreSpace();
        ArrayList<Motion> visible=new ArrayList<>();
        Motion source=new Motion(1);
        source.right=26; source.bottom=21;
        for (int trial=0;trial<2000;trial++) {
            visible.clear();
            int w=1+rand.nextInt(14),h=1+rand.nextInt(13);
            int n=2+rand.nextInt(4);
            for (int i=0;i<n;i++) {
                Motion m=new Motion(1);
                m.right=26; m.bottom=21;
                m.w=1+rand.nextInt(16); m.h=1+rand.nextInt(12);
                m.x=rand.nextInt(27-(int)m.w); m.y=rand.nextInt(22-(int)m.h);
                visible.add(m);
            }
            int x=p.x=rand.nextInt(27-w),y=p.y=rand.nextInt(22-h);
            int best=Integer.MAX_VALUE;
            for (int a=0;a+w<=26;a++) for (int b=0;b+h<=21;b++) {
                if (clear(visible,a,b,w,h))
                    best=Math.min(best,(a-x)*(a-x)+(b-y)*(b-y));
            }
            boolean changed=vacant.refine(visible,source,p,w,h,false);
            assertEquals(best!=0 && best<Integer.MAX_VALUE,changed);
            if (changed) {
                assertTrue(clear(visible,p.x,p.y,w,h));
                assertEquals(best,(p.x-x)*(p.x-x)+(p.y-y)*(p.y-y));
            } else { assertEquals(x,p.x); assertEquals(y,p.y); }
        }
    }

    private static boolean clear(ArrayList<Motion> visible,int x,int y,int w,int h) {
        for (Motion m:visible)
            if (x<m.x+m.w && y<m.y+m.h && x+w>m.x && y+h>m.y) return false;
        return true;
    }
}
