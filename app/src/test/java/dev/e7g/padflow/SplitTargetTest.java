package dev.e7g.padflow;

import org.junit.Test;
import static org.junit.Assert.*;

public class SplitTargetTest {
    private final Object token=new Object();
    private final Object stage=new Object();
    private SplitTarget.Roots root() { return new SplitTarget.Roots(0,10,true,stage); }
    private SplitTarget target(boolean horizontal,int id,Object binder,int type) {
        SplitTarget.Roots roots=new SplitTarget.Roots(0,10,horizontal,stage);
        roots.offer(id,0,binder,type,true);
        return roots.resolve(true);
    }

    @Test public void desktopAndOverviewRequireAListener() {
        for (int type:new int[]{2,3}) {
            SplitTarget.Roots r=root();
            r.offer(7,0,token,type,false);
            assertNull(r.resolve(false));
            assertEquals(SplitTarget.Route.SELECT,r.resolve(true).route);
        }
    }

    @Test public void pairDoesNotNeedLauncher() {
        SplitTarget.Roots r=root();
        r.offer(11,0,token,1,true);
        SplitTarget pair=r.resolve(false);
        assertEquals(SplitTarget.Route.PAIR,pair.route);
        assertEquals(11,pair.task);
        assertEquals(SplitTarget.Axis.HORIZONTAL,pair.axis);
    }

    @Test public void refuseUnsupportedAndMissing() {
        assertNull(root().resolve(true));
        for (int type:new int[]{0,1,4,5}) {
            SplitTarget.Roots r=root();
            r.offer(11,0,token,type,false);
            assertNull(r.resolve(true));
        }
    }

    @Test public void neverLaunchAcrossUsersOrWithInvalidId() {
        SplitTarget.Roots r=root();
        r.offer(11,10,token,1,true);
        assertNull(r.resolve(true));
        assertNull(target(true,-1,token,1));
        assertNull(target(true,10,token,1));
        assertNull(target(true,11,null,1));
    }

    @Test public void ambiguityDoesNotGuessZOrder() {
        for (int a:new int[]{1,2,3,4}) {
            SplitTarget.Roots r=root();
            r.offer(7,0,token,a,true);
            r.offer(8,0,new Object(),1,true);
            assertNull(r.resolve(true));
        }
    }

    @Test public void recheckAfterTaskReplacementOrRotation() {
        SplitTarget p=target(true,7,token,1);
        assertTrue(p.matches(target(true,7,token,1)));
        assertFalse(p.matches(null));
        assertFalse(p.matches(target(false,7,token,1)));
        assertFalse(p.matches(target(true,8,token,1)));
        assertFalse(p.matches(target(true,7,new Object(),1)));
        assertFalse(p.matches(target(true,7,token,2)));
    }

    @Test public void emptyStageIsNotAnApplication() {
        SplitTarget.Roots r=root();
        r.offer(4,0,stage,0,false);
        assertNull(r.resolve(true));
        r.offer(11,0,token,1,true);
        assertEquals(11,r.resolve(false).task);
        r.offer(4,0,new Object(),0,false);
        assertNull(r.resolve(true));
    }

    @Test public void ignoreOnlyTheExactSystemContainerAfterExit() {
        SplitTarget.Roots r=root();
        r.offer(11,0,token,2,false);
        r.offer(4,0,stage,0,false);
        assertEquals(SplitTarget.Route.SELECT,r.resolve(true).route);
        SplitTarget.Roots noStage=new SplitTarget.Roots(0,10,true,null);
        noStage.offer(4,0,null,0,false);
        noStage.offer(11,0,token,2,false);
        assertNull(noStage.resolve(true));
    }

    @Test public void wideMenuFitsFiveControls() {
        SplitTarget p=target(true,7,token,1);
        CaptionPlan plan=CaptionPlan.fit(718,888,1.75f,p);
        assertSame(p,plan.split);
        assertEquals(560,plan.width);
        assertEquals(79,plan.left,0);
        assertNull(CaptionPlan.fit(440,888,1.75f,p).split);
        assertSame(p,CaptionPlan.fit(442,888,1.75f,p).split);
        assertNull(CaptionPlan.fit(718,130,1.75f,p));
    }

    @Test public void neverCompressTheCloseButton() {
        SplitTarget p=target(false,7,token,2);
        for (int step=12;step<=60;step++) {
            float d=step/16f;
            for (int w=240;w<=1200;w+=3) {
                CaptionPlan plan=CaptionPlan.fit(w,900,d,p);
                if (plan==null || plan.split==null) continue;
                assertTrue(plan.width/5>=Math.ceil(48*d));
                assertEquals(SplitTarget.Axis.VERTICAL,plan.split.axis);
                assertTrue(plan.left>=Math.round(6*d));
            }
        }
    }
}
