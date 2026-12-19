package dev.e7g.padflow;

import org.junit.Test;
import static org.junit.Assert.*;

public class BarPolicyTest {
    private final Object first=new Object();
    private final BarPolicy tap=new BarPolicy();

    @Test public void unrelatedAppearanceCannotTakeTheHold() {
        BarLaunch bar=new BarLaunch();
        Object transition=new Object();
        bar.sent(41,0,first,transition,true,100);
        assertNull(bar.take(3,0,new Object(),110));
        BarLaunch.Request req=bar.take(41,0,first,126);
        assertTrue(req.mini());
        assertSame(transition,req.transition());
        assertNull(bar.take(41,0,first,127));
    }

    @Test public void recycledTaskOrChangedProfileDropsPendingEntry() {
        BarLaunch bar=new BarLaunch();
        bar.sent(41,0,first,new Object(),true,100);
        assertNull(bar.take(41,0,new Object(),101));
        assertNull(bar.take(41,0,first,102));
        bar.sent(41,0,first,new Object(),false,120);
        assertNull(bar.take(41,10,first,121));
    }

    @Test public void noHoldOnMissingOrStaleTransition() {
        BarLaunch bar=new BarLaunch();
        bar.sent(41,0,first,null,true,100);
        assertNull(bar.take(41,0,first,105));
        for (int at:new int[]{99,1301}) {
            bar.sent(41,0,first,new Object(),true,100);
            assertNull(bar.take(41,0,first,at));
        }
        bar.sent(41,0,first,new Object(),false,100);
        assertFalse(bar.take(41,0,first,1300).mini());
    }

    @Test public void anchoredWithinStatusBarOnly() {
        assertTrue(BarPolicy.fits(1920,49,960,1.75f,false));
        assertTrue(BarPolicy.fits(1200,49,600,1.75f,false));
        assertFalse(BarPolicy.fits(1920,49,960,1.75f,true));
        assertFalse(BarPolicy.fits(1920,49,925,1.75f,false));
        assertFalse(BarPolicy.fits(1920,1200,960,1.75f,false));
        assertFalse(BarPolicy.fits(1920,0,960,1.75f,false));
        assertFalse(BarPolicy.fits(1920,49,960,Float.NaN,false));
    }

    @Test public void slopTimeAndAborting() {
        tap.begin(first,50,82,33);
        assertTrue(tap.accepts(first,550,85,37,5));
        assertFalse(tap.accepts(first,551,85,37,5));
        tap.begin(first,600,80,30);
        tap.cancel();
        assertFalse(tap.accepts(first,605,80,30,9));
        tap.begin(first,700,80,30);
        assertFalse(tap.accepts(first,699,80,30,9));
    }

    @Test public void slideDownAndBackIsNeverATap() {
        tap.begin(first,0,0,0);
        assertFalse(tap.accepts(first,16,0,21,20));
        assertFalse(tap.accepts(first,32,0,0,20));
        tap.begin(first,200,0,0);
        assertFalse(tap.accepts(first,220,Float.NaN,0,20));
    }

    @Test public void differentFocusedSessionCancelsThePress() {
        tap.begin(first,0,0,0);
        assertFalse(tap.accepts(new Object(),16,0,0,20));
        assertFalse(tap.accepts(first,32,0,0,20));
    }

    @Test public void splitSelectorTargetsAreBoundToTheFullscreenSource() {
        SplitTarget a=SplitTarget.fullscreen(42,first,true);
        assertFalse(a.matches(SplitTarget.fullscreen(42,new Object(),true)));
        assertFalse(a.matches(SplitTarget.fullscreen(42,first,false)));
        assertFalse(a.matches(SplitTarget.fullscreen(43,first,true)));
        assertTrue(a.matches(SplitTarget.fullscreen(42,first,true)));
        assertNull(SplitTarget.fullscreen(42,null,true));
        assertEquals(SplitTarget.Route.SELECT,a.route);
    }

    @Test public void transientMenuUnderTheBarAndNoCloseSlot() {
        SplitTarget a=SplitTarget.fullscreen(42,first,true);
        CaptionPlan p=CaptionPlan.fromBar(1920,1200,1.75f,49,a);
        assertTrue(p.fullscreen);
        assertEquals(60,p.top);
        assertEquals(504,p.width);
        assertEquals(708,p.left,0);
        assertEquals(119,p.height);
        assertSame(a,p.split);
        assertNull(p.instance);
        p=CaptionPlan.fromBar(1200,1920,1.75f,49,null);
        assertEquals(266,p.width);
        assertNull(p.split);
        assertFalse(CaptionPlan.fit(1920,1200,1.75f,a).fullscreen);
    }

    @Test public void limitedRoomMustNotShrinkOrMislabelActions() {
        SplitTarget a=SplitTarget.fullscreen(42,first,true);
        assertNull(CaptionPlan.fromBar(90,1200,1.75f,49,a));
        assertNull(CaptionPlan.fromBar(1200,100,1.75f,49,a));
        assertNull(CaptionPlan.fromBar(1200,1200,1.75f,0,a));
        assertNull(CaptionPlan.fromBar(1200,1200,Float.NaN,49,a));
        assertNull(CaptionPlan.fromBar(260,1200,1.75f,49,a).split);
    }
}
