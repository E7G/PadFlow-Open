package dev.e7g.padflow;

import org.junit.Test;
import static org.junit.Assert.*;

public class ReplaceSplitTest {
    private final Object a=new Object(),b=new Object();

    private SplitTarget pair(boolean horizontal) {
        return SplitTarget.replace(10,0,horizontal,11,0,a,12,0,b);
    }

    @Test public void controlsFollowPhysicalAxis() {
        assertEquals(SplitTarget.Route.REPLACE,pair(true).route);
        assertEquals("替换左侧",pair(true).label(true));
        assertEquals("替换右侧",pair(true).label(false));
        assertEquals("替换上方",pair(false).label(true));
        assertEquals("替换下方",pair(false).label(false));
    }

    @Test public void rejectRouteChangeEvenWhenTheFirstTaskMatches() {
        SplitTarget.Roots r=new SplitTarget.Roots(0,10,true,null);
        r.offer(11,0,a,1,true);
        SplitTarget plain=r.resolve(true);
        assertEquals("左分屏",plain.label(true));
        assertEquals("右分屏",plain.label(false));
        assertFalse(pair(true).matches(plain));
        assertFalse(plain.matches(pair(true)));
        assertTrue(pair(true).matches(pair(true)));
        assertFalse(pair(true).matches(null));
    }

    @Test public void noCrossProfileReplacement() {
        assertNull(SplitTarget.replace(10,0,true,11,10,a,12,0,b));
        assertNull(SplitTarget.replace(10,0,true,11,0,a,12,10,b));
        assertNull(SplitTarget.replace(10,10,true,11,0,a,12,0,b));
        assertNotNull(SplitTarget.replace(10,10,true,11,10,a,12,10,b));
    }

    @Test public void swappingOrRotatingCancelsPendingTap() {
        assertFalse(pair(true).matches(pair(false)));
        assertFalse(pair(true).matches(SplitTarget.replace(10,0,true,12,0,b,11,0,a)));
    }

    @Test public void eitherTaskOrTokenChangingCancelsPendingTap() {
        SplitTarget before=pair(true);
        assertFalse(before.matches(SplitTarget.replace(10,0,true,13,0,a,12,0,b)));
        assertFalse(before.matches(SplitTarget.replace(10,0,true,11,0,a,14,0,b)));
        assertFalse(before.matches(SplitTarget.replace(10,0,true,11,0,new Object(),12,0,b)));
        assertFalse(before.matches(SplitTarget.replace(10,0,true,11,0,a,12,0,new Object())));
    }

    @Test public void noPartialOrDuplicateParticipants() {
        for (int i:new int[]{-1,10,12})
            assertNull(SplitTarget.replace(10,0,true,i,0,a,12,0,b));
        for (int i:new int[]{-1,10,11})
            assertNull(SplitTarget.replace(10,0,true,11,0,a,i,0,b));
        assertNull(SplitTarget.replace(10,0,true,11,0,a,12,0,null));
        assertNull(SplitTarget.replace(10,0,true,11,0,null,12,0,b));
        assertNull(SplitTarget.replace(10,0,true,11,0,a,12,0,a));
    }

    @Test public void preserveTouchTargetsWhenWidthIsLimited() {
        for (int w=320;w<=720;w++) {
            CaptionPlan plan=CaptionPlan.fit(w,720,1.75f,pair(true));
            if (w<442) assertNull(plan.split);
            else {
                assertTrue(plan.width>=420);
                assertEquals(SplitTarget.Route.REPLACE,plan.split.route);
            }
        }
    }
}
