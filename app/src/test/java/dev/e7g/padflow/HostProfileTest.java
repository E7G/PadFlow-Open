package dev.e7g.padflow;

import org.junit.Test;
import static org.junit.Assert.*;

public class HostProfileTest {
    @Test public void phoneBarUsesLiveStageOrderAndKeepsBothWindowActions() {
        Object token=new Object();
        for (boolean wide:new boolean[]{false,true}) {
            SplitTarget t=SplitTarget.phone(17,token,wide,1,false,false,true);
            CaptionPlan p=CaptionPlan.fromBar(wide ? 2160 : 1080,wide ? 1080 : 2160,2.5f,70,t);
            assertSame(t,p.split);
            assertEquals(720,p.width);
            assertEquals(wide ? "左分屏" : "上分屏",t.label(true));
            assertEquals(wide ? "右分屏" : "下分屏",t.label(false));
            assertTrue(t.matches(SplitTarget.phone(17,token,wide,1,false,false,true)));
            assertFalse(t.matches(SplitTarget.phone(17,token,!wide,1,false,false,true)));
            assertFalse(t.matches(SplitTarget.phone(18,token,wide,1,false,false,true)));
            assertFalse(t.matches(SplitTarget.phone(17,new Object(),wide,1,false,false,true)));
        }
    }

    @Test public void phoneBarNeedsASingleListenerAndAnUnsplitFocusedTask() {
        Object t=new Object();
        assertNull(SplitTarget.phone(1,t,false,0,false,false,true));
        assertNull(SplitTarget.phone(1,t,false,2,false,false,true));
        assertNull(SplitTarget.phone(1,t,false,1,true,false,true));
        assertNull(SplitTarget.phone(1,t,false,1,false,true,true));
        assertNull(SplitTarget.phone(1,t,false,1,false,false,false));
        assertNull(SplitTarget.phone(1,null,false,1,false,false,true));
    }

    @Test public void minusIsOnlyForOurPinnedTaskAndTheExactLiveButton() {
        Object token=new Object(), button=new Object();
        assertTrue(HostProfile.phoneMinus(true,true,token,token,button,button));
        assertFalse(HostProfile.phoneMinus(false,true,token,token,button,button));
        assertFalse(HostProfile.phoneMinus(true,false,token,token,button,button));
        assertFalse(HostProfile.phoneMinus(true,true,token,new Object(),button,button));
        assertFalse(HostProfile.phoneMinus(true,true,token,token,button,new Object()));
        assertFalse(HostProfile.phoneMinus(true,true,null,null,button,button));
        assertFalse(HostProfile.phoneMinus(true,true,token,token,null,null));
    }

    @Test public void reserveAllFourPhoneButtonsBeforePositioningTheGrip() {
        var small=HostProfile.PhoneTitle.fit(558,106,2.5f);
        assertEquals(106,small.left());
        assertEquals(134,small.width());
        assertEquals(173f,small.center(),0);
        var wide=HostProfile.PhoneTitle.fit(778,106,2.5f);
        assertEquals(270,wide.left());
        assertEquals(190,wide.width());
        assertEquals(540f,HostProfile.PhoneTitle.fit(1080,106,2.5f).center(),0);
        for (int span=550;span<=1080;span++) {
            var t=HostProfile.PhoneTitle.fit(span,106,2.5f);
            assertTrue(t.width()>=120 && t.left()>=106 && t.left()+t.width()<=span-318);
            assertEquals(t.left(),t.x((span-t.width())*.5f,1),0);
            assertEquals(0,t.x(0,(float)span/t.width()),0);
        }
    }

    @Test public void phoneMenuExpandsFromDotsAndClearsStockBar() {
        var t=HostProfile.PhoneTitle.fit(558,106,2.5f);
        var p=CaptionPlan.fit(558,1080,2.5f,null,null,t);
        assertEquals(111,p.top);
        var reveal=new CaptionReveal(p,2.5f,1);
        reveal.set(.5f);
        assertEquals((173+p.left)*.5f,reveal.x,0);
        reveal.set(1);
        assertEquals(15,reveal.x,0);
        assertEquals(111,reveal.y,0);
        assertNull(CaptionPlan.fit(558,280,2.5f,null,null,t));
        assertEquals(65,CaptionPlan.fit(558,1080,2.5f).top);
    }

    @Test public void unknownPhoneCaptionSizesCannotShrinkTheGripArbitrarily() {
        assertNull(HostProfile.PhoneTitle.fit(543,106,2.5f));
        assertNull(HostProfile.PhoneTitle.fit(778,0,2.5f));
        assertNull(HostProfile.PhoneTitle.fit(778,Integer.MAX_VALUE,2.5f));
        assertNull(HostProfile.PhoneTitle.fit(778,106,Float.NaN));
    }

    @Test public void onlyValidatedGesturesHaveABoundedHomeSpring() {
        assertEquals(-1,HostProfile.homeSpringMs(-1));
        assertEquals(-1,HostProfile.homeSpringMs(651));
        assertEquals(121,HostProfile.homeSpringMs(122));
        assertEquals(167,HostProfile.homeSpringMs(215));
        int previous=120;
        for (int ms=0;ms<=650;ms++) {
            int delay=HostProfile.homeSpringMs(ms);
            assertTrue(delay>=previous && delay<=230);
            previous=delay;
        }
    }

    @Test public void cascadeLeavesAnExposedHandleAndKeepsNavigationClear() {
        assertEquals(493,HostProfile.cascade(2160,1475,343,1818,2.5f));
        assertEquals(80,HostProfile.cascade(2160,1475,575,1655,2.5f));
        assertEquals(342,HostProfile.cascade(2160,1475,-1,1818,2.5f));
        for (int y=0;y<=685;y++) {
            int pos=HostProfile.cascade(2160,1475,y,y+1475,2.5f);
            assertTrue(pos>=80 && pos<=605 && Math.abs(pos-y)>=150);
        }
    }

    @Test public void phoneResizeStripDoesNotCoverTheNeighbourAtEightDp() {
        assertEquals(15,HostProfile.phoneEdge(38,400));
        assertEquals(38,HostProfile.phoneEdge(38,0));
        assertEquals(0,HostProfile.phoneEdge(0,400));
        for (int dpi=120;dpi<=640;dpi++) {
            int edge=HostProfile.phoneEdge(100,dpi);
            assertTrue(edge>0 && edge<8f*dpi/160);
            assertEquals(3,HostProfile.phoneEdge(3,dpi));
        }
    }

    @Test public void allowPortraitHomeAfterLandscapeTaskButNotAnArbitraryRotation() {
        for (int from=-1;from<=4;from++) for (int home=0;home<4;home++)
            assertEquals(from==home || (home==0 && (from==1 || from==3)),
                    HostProfile.returnRotation(from,home));
    }

    @Test public void shortDiagonalsLeaveOrdinaryNavigationAlone() {
        for (int sign:new int[]{-1,1}) {
            assertTrue(HostProfile.diagonal(540,8,sign*283,460,1080,2.5f,190));
            assertTrue(HostProfile.diagonal(1080,8,sign*180,302,2160,2.5f,120));
            assertFalse(HostProfile.diagonal(540,8,sign*283,460,1080,2.5f,700));
            assertFalse(HostProfile.diagonal(540,8,sign*283,800,1080,2.5f,220));
            assertFalse(HostProfile.diagonal(540,8,sign*480,320,1080,2.5f,220));
            assertFalse(HostProfile.diagonal(540,88,sign*283,460,1080,2.5f,220));
            assertFalse(HostProfile.diagonal(12,8,sign*283,460,1080,2.5f,220));
            assertFalse(HostProfile.diagonal(540,8,sign*156,247,1080,2.5f,100));
        }
    }

    @Test public void onlyTheSameInvisibleRetiredPickerMaySkipTeardown() {
        for (int i=0;i<32;i++) {
            assertEquals(i==3,HostProfile.retiredPicker((i&1)!=0,(i&2)!=0,(i&4)!=0,
                    (i&8)!=0,(i&16)!=0));
        }
    }

    @Test public void onlyTheObservedPhoneOptsInToTheLegacyShell() {
        assertTrue(HostProfile.supported(35,"chiron"));
        assertFalse(HostProfile.supported(35,"clover"));
        assertFalse(HostProfile.supported(35,null));
        assertFalse(HostProfile.supported(36,"chiron"));
        assertTrue(HostProfile.supported(37,"clover"));
        assertFalse(HostProfile.chiron(37,"chiron"));
    }

    @Test public void landscapeImeCanLeaveLessThanOneResultBelowSearch() {
        assertTrue(HostProfile.beside(false,2160,1080,836,70,145));
        assertFalse(HostProfile.beside(true,2160,1080,836,70,145));
        assertFalse(HostProfile.beside(false,2160,1080,0,70,145));
        assertFalse(HostProfile.beside(false,1080,2160,836,70,145));
        assertFalse(HostProfile.beside(false,2160,1080,575,70,145));
    }

    @Test public void onlyKeepCurvesOnTheSameVisiblePhoneSurface() {
        Object token=new Object();
        for (float applied:new float[]{45,206.95f,70}) {
            assertFalse(HostProfile.ownsPhoneCurve(token,token,0,applied,true,false,false,true));
            for (boolean ack:new boolean[]{true,false}) {
                assertTrue(HostProfile.ownsPhoneCurve(token,token,0,applied,true,!ack,ack,true));
                assertFalse(HostProfile.ownsPhoneCurve(null,null,0,applied,true,!ack,ack,true));
                assertFalse(HostProfile.ownsPhoneCurve(token,new Object(),0,applied,true,!ack,ack,true));
                assertFalse(HostProfile.ownsPhoneCurve(token,token,10,applied,true,!ack,ack,true));
                assertFalse(HostProfile.ownsPhoneCurve(token,token,0,applied,false,!ack,ack,true));
                assertFalse(HostProfile.ownsPhoneCurve(token,token,0,applied,true,!ack,ack,false));
            }
        }
        for (float invalid:new float[]{-1,0,Float.NaN,Float.POSITIVE_INFINITY})
            assertFalse(HostProfile.ownsPhoneCurve(token,token,0,invalid,true,true,true,true));
    }

    @Test public void onlyFreshRootOpenAtTheSameRotationOwnsTheFinishCurve() {
        for (int rotation=0;rotation<4;rotation++) {
            assertTrue(HostProfile.phoneOpen(1,false,rotation,rotation,rotation));
            assertFalse(HostProfile.phoneOpen(1,true,rotation,rotation,rotation));
            assertFalse(HostProfile.phoneOpen(1,false,rotation^1,rotation,rotation));
            assertFalse(HostProfile.phoneOpen(1,false,rotation,rotation,rotation^1));
            for (int mode:new int[]{0,2,3,4,5,6})
                assertFalse(HostProfile.phoneOpen(mode,false,rotation,rotation,rotation));
        }
        assertFalse(HostProfile.phoneOpen(1,false,-1,-1,-1));
    }

    @Test public void phoneOpenAndFirstNeutralDragUseTheSameBufferRadius() {
        Motion m=new Motion(2.5f,new EdgeSlots());
        m.sync(0,70,1080,2100,558,1080,261,575,1080,2160);
        assertTrue(m.atHome());
        assertEquals(45,m.bufferRadius(false),0);
        assertEquals(45,m.bufferRadius(false,1),0);
    }

    @Test public void landscapePickerReturnsToPortraitHomeWithReachableGrip() {
        Motion m=new Motion(2.5f,new EdgeSlots());
        m.sync(0,70,1080,2100,1025,799,568,141,1080,2160);
        assertTrue(ReopenPlacement.outside(m));
        assertTrue(m.fitRestored());
        assertEquals(55,m.x,0);
        assertEquals(141,m.y,0);
        assertFalse(m.fitRestored());
    }

    @Test public void nativeAndPickerLaunchSizesFitBothPhoneRotations() {
        assertEquals(778,DockCrop.taskWidth(1080,2.5f));
        assertEquals(1475,DockCrop.taskHeight(2160,2.5f));
        assertEquals(1025,DockCrop.taskWidth(2160,2.5f));
        assertEquals(799,DockCrop.taskHeight(1080,2.5f));
        assertTrue(BarPolicy.fits(1080,70,540,2.5f,false));
        assertNotNull(CaptionPlan.fit(550,650,2.5f));
    }
}
