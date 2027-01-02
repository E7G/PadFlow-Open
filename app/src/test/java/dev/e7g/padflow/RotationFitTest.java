package dev.e7g.padflow;

import java.util.Random;
import org.junit.Test;
import static org.junit.Assert.*;
import static dev.e7g.padflow.Motion.Grip.*;
import static dev.e7g.padflow.Motion.Action.*;

public class RotationFitTest {
    private static Motion phoneLandscape() {
        Motion m=new Motion(2.5f);
        m.sync(0,70,1080,2080,650,1250,261,575,1080,2160);
        m.slotRotation=1;
        m.sync(0,70,2160,1020,650,1250,261,575,2160,1080);
        m.limits(-1,-1,220,true);
        assertEquals(494,m.w*m.scale,.01);
        return m;
    }

    private static void corner(Motion m,Motion.Grip grip,int dx) {
        m.phoneCorner();
        m.begin();
        m.drag(grip,dx,0);
        assertEquals(COMMIT,m.end(grip,1000,730,dx,0,0,0,false,0));
        m.step(Long.MAX_VALUE);
        assertTrue(m.placeLocal());
        m.cancel();
        assertTrue(m.atHome() && m.keepBuffer());
    }

    @Test public void phoneBothCornersChangeProjectionNotPortraitLayout() {
        for (Motion.Grip grip:new Motion.Grip[]{LEFT,RIGHT}) {
            Motion m=phoneLandscape();
            float x=m.x;
            corner(m,grip,grip==LEFT ? 96 : -96);
            assertEquals(398,m.w*m.scale,.01);
            assertEquals(x+(grip==LEFT ? 96 : 0),m.x,.01);
            assertEquals(650,m.w,0);
            assertEquals(1250,m.h,0);
            m.sync(0,70,2160,1020,650,1250,261,575,2160,1080);
            assertEquals(398,m.w*m.scale,.01);
            corner(m,grip,grip==LEFT ? -180 : 180);
            assertEquals(494,m.w*m.scale,.01);
            assertEquals(x,m.x,.01);
            m.slotRotation=0;
            m.sync(0,70,1080,2080,650,1250,261,575,1080,2160);
            assertFalse(m.fit.adjusted());
            assertEquals(1,m.scale,0);
            assertEquals(261,m.x,0);
            assertEquals(575,m.y,0);
        }
    }

    @Test public void phoneAdjustedTitleDragCancelAndChangedBounds() {
        Motion m=phoneLandscape();
        corner(m,RIGHT,-96);
        float x=m.x,y=m.y;
        m.beginMove();
        m.drag(MOVE,72,72);
        assertEquals(COMMIT,m.end(MOVE,x+172,y+85,72,72,0,0,false,0));
        m.step(Long.MAX_VALUE);
        assertTrue(m.placeLocal());
        m.begin();
        m.drag(LEFT,44,0);
        m.cancel();
        assertEquals(x+72,m.x,.01);
        assertEquals(y+72,m.y,.01);
        assertEquals(398,m.w*m.scale,.01);
        m.sync(0,70,2160,1020,650,1250,263,575,2160,1080);
        assertFalse(m.fit.adjusted());
        assertEquals(494,m.w*m.scale,.01);
    }

    @Test public void projectedPhonePreservesControlsThenAllowsMiniAndRestore() {
        Motion m=phoneLandscape();
        corner(m,RIGHT,-220);
        assertEquals(320,m.w*m.scale,.01);
        m.begin();
        m.drag(RIGHT,-200,0);
        m.end(RIGHT,800,440,-200,0,0,0,false,0);
        m.step(Long.MAX_VALUE);
        assertEquals(Motion.Mode.MINI,m.mode);
        tap(m);
        assertEquals(Motion.Mode.NORMAL,m.mode);
        assertEquals(320,m.w*m.scale,.01);
    }

    @Test public void noLocalResizeWithoutPhoneHostOrBelowMinimumFit() {
        Motion m=phoneLandscape();
        m.begin();
        m.drag(RIGHT,-96,0);
        m.end(RIGHT,800,640,-96,0,0,0,false,0);
        m.step(Long.MAX_VALUE);
        assertFalse(m.localDrop());
        assertEquals(494,m.w*m.scale,.01);
        m.sync(0,70,2160,1020,628,837,151,70,2160,1080);
        m.limits(-1,-1,220,true);
        m.phoneCorner();
        m.begin();
        m.drag(RIGHT,-50,-70);
        assertTrue(m.changingAspect());
        assertFalse(m.localDrop());
    }

    private static final HostProfile.Footprint A=new HostProfile.Footprint(9,261,575,819,1655);
    private static final HostProfile.Footprint B=new HostProfile.Footprint(3,151,725,929,2080);
    private static final HostProfile.Footprint C=new HostProfile.Footprint(1,287,875,1065,2080);

    private static Motion phone(HostProfile.Footprint h,HostProfile.Footprint... group) {
        Motion m=new Motion(2.5f);
        int w=h.right()-h.left(),height=h.bottom()-h.top();
        m.sync(0,70,1080,2100,w,height,h.left(),h.top(),1080,2160);
        m.sync(0,70,2160,1020,w,height,h.left(),h.top(),2160,1080);
        if (group.length>0) m.fit.spreadPhone(m,h.id(),group);
        return m;
    }

    @Test public void phonePairKeepsIndependentDropsAcrossBothTurnsAndPortrait() {
        Motion a=phone(A,A,B),b=phone(B,B,A);
        a.slotRotation=b.slotRotation=1;
        corner(a,RIGHT,-103);
        corner(b,LEFT,115);
        float ax=a.x,bx=b.x,az=a.scale,bz=b.scale;
        for (int turn:new int[]{3,1,0,3,0,1}) {
            for (Motion m:new Motion[]{b,a}) {
                var h=m==a ? A : B;
                int w=h.right()-h.left(),height=h.bottom()-h.top();
                m.slotRotation=turn;
                if (turn==0) {
                    m.sync(0,70,1080,2080,w,height,h.left(),h.top(),1080,2160);
                    assertFalse(m.fit.adjusted());
                    assertEquals(1,m.scale,0);
                    assertEquals(h.left(),m.x,0);
                    assertEquals(h.top(),m.y,0);
                } else {
                    m.sync(0,70,2160,1020,w,height,h.left(),h.top(),2160,1080);
                    m.fit.spreadPhone(m,h.id(),new HostProfile.Footprint[]{A,B});
                    assertTrue(m.fit.adjusted() && m.atHome());
                    assertEquals(m==a ? ax : bx,m.x,0);
                    assertEquals(m==a ? az : bz,m.scale,0);
                    assertEquals(950f/height,m.fit.ceiling,0);
                }
            }
            if (turn==0) assertTrue(b.fit.keepPhoneHomes(b,a));
            else assertTrue(a.x+a.w*a.scale<b.x);
        }
        corner(a,RIGHT,130);
        assertEquals(950,a.h*a.scale,.01);
    }

    @Test public void phoneDoesNotReuseLandscapeAfterChangingOwnerBoundsOrWorkArea() {
        for (int change=0;change<7;change++) {
            Motion m=phoneLandscape();
            corner(m,RIGHT,-95);
            m.slotRotation=0;
            m.sync(0,70,1080,2080,650,1250,261,575,1080,2160);
            assertTrue(m.fit.hasPlacement());
            if (change==0) m.slotUser++;
            if (change==1) m.suspend();
            if (change==2) m.fit.forgetPlacement();
            if (change==3) m.sync(0,70,1080,2080,650,1250,261,615,1080,2160);
            m.slotRotation=3;
            m.sync(0,70,2160,change==4 ? 990 : 1020,650,change==5 ? 1210 : 1250,
                    261,575,2160,change==6 ? 1160 : 1080);
            assertFalse(m.fit.hasPlacement());
            assertFalse(m.fit.adjusted());
            assertEquals(m.fit.ceiling,m.scale,0);
        }
    }

    @Test public void phoneLandscapePreservesNativePortraitHomes() {
        Motion a=phone(A),b=phone(B);
        assertTrue(a.x>=b.x && a.x+a.w*a.scale<=b.x+b.w*b.scale);
        float zoom=a.scale;
        a.fit.spreadPhone(a,9,new HostProfile.Footprint[]{B,A});
        b.fit.spreadPhone(b,3,new HostProfile.Footprint[]{A,B});
        assertEquals(537,a.x,0);
        assertEquals(1078,b.x,0);
        assertEquals(zoom,a.scale,0);
        assertTrue(a.atHome() && b.atHome());
        a.sync(0,70,1080,2100,558,1080,261,575,1080,2160);
        assertEquals(261,a.x,0);
        assertEquals(575,a.y,0);
        assertEquals(1,a.scale,0);
    }

    @Test public void threePhoneColumnsIndependentOfArrivalOrder() {
        Motion a=phone(A,B,C,A),b=phone(B,C,A,B),c=phone(C,A,B,C);
        assertTrue(a.x>0 && a.x+Math.round(a.w*a.scale)+50==b.x);
        assertEquals(b.x+Math.round(b.w*b.scale)+50,c.x,0);
        assertTrue(c.x+c.w*c.scale<2160);
        assertEquals(phone(A,C,A,B).x,a.x,0);
    }

    @Test public void focusSwitchInLandscapeDoesNotRewriteReachablePortraitHomes() {
        EdgeSlots slots=new EdgeSlots();
        Motion a=new Motion(2.5f,slots),b=new Motion(2.5f,slots);
        for (Motion m:new Motion[]{a,b}) {
            var h=m==a ? A : B;
            int w=h.right()-h.left(),height=h.bottom()-h.top();
            m.sync(0,70,1080,2100,w,height,h.left(),h.top(),1080,2160);
            m.sync(0,70,2160,1020,w,height,h.left(),h.top(),2160,1080);
            m.fit.spreadPhone(m,h.id(),new HostProfile.Footprint[]{A,B});
            m.sync(0,70,1080,2100,w,height,h.left(),h.top(),1080,2160);
        }
        a.stableFront=()->true;
        slots.show(a,true);
        assertTrue(b.fit.keepPhoneHomes(b,a));
        assertFalse(slots.revealOnRotation(b));
        assertEquals(725,b.y,0);
        a.sync(0,70,1080,2100,558,1080,261,725,1080,2160);
        assertFalse(b.fit.keepPhoneHomes(b,a));
        assertTrue(slots.revealOnRotation(b));
    }

    @Test public void incompatibleOrMovedPhoneGroupKeepsItsProjection() {
        float x=phone(A).x;
        assertEquals(x,phone(A,A,A).x,0);
        assertEquals(x,phone(A,A,new HostProfile.Footprint(2,80,100,880,900)).x,0);
        var wide=new HostProfile.Footprint(2,0,200,1080,1160);
        assertEquals(x,phone(A,A,wide,new HostProfile.Footprint(7,0,300,1080,1260)).x,0);
        Motion a=phone(A);
        a.x+=10;
        a.fit.spreadPhone(a,9,new HostProfile.Footprint[]{A,B});
        assertEquals(x+10,a.x,0);
    }

    private static void wide(Motion m,boolean portrait) {
        m.sync(0,49,portrait ? 1200 : 1920,portrait ? 1822 : 1102,
                1295,888,601,156,portrait ? 1200 : 1920,portrait ? 1920 : 1200);
    }

    private static Motion projected() {
        Motion m=new Motion(1.75f);
        wide(m,false);
        wide(m,true);
        return m;
    }

    private static void tap(Motion m) {
        m.begin();
        m.end(MOVE,0,0,0,0,0,0,true,0);
        m.step(Long.MAX_VALUE);
    }

    private static void portrait(Motion m) {
        assertTrue(m.fit.active());
        assertEquals(35,m.x,0);
        assertEquals(1130,m.w*m.scaleX(),.001f);
        assertEquals(1130f/1295,m.scale,.0001f);
        assertEquals(Math.round(49+(1773-m.h*m.scale)*107/165),m.y,0);
        assertEquals(1295,m.w,0);
        assertTrue(m.keepBuffer());
    }

    @Test public void taskFitsByWidthRetainingAnchorAndNativeDimensions() {
        Motion m=projected();
        portrait(m);
        assertFalse(m.fitRestored());
        wide(m,false);
        assertEquals(601,m.x,0);
        assertEquals(156,m.y,0);
        assertEquals(1,m.scale,0);
        assertFalse(m.fit.active());
    }

    @Test public void portraitHeightFitsOnWideDisplayAndReverses() {
        Motion m=new Motion(1.75f);
        m.sync(0,49,1200,1822,800,1450,200,182,1200,1920);
        m.sync(0,49,1920,1102,800,1450,200,182,1920,1200);
        assertEquals(49,m.y,0);
        assertEquals(1102,m.y+m.h*m.scale,.001f);
        assertEquals(960,m.x+m.w*m.scale/2,.5f);
        assertTrue(m.keepBuffer());
        m.sync(0,49,1200,1822,800,1450,200,182,1200,1920);
        assertEquals(200,m.x,0);
        assertEquals(182,m.y,0);
        assertEquals(1,m.scale,0);
    }

    @Test public void repeatedConfigurationAndInsetsDoNotDrift() {
        Motion m=projected();
        for (int i=0;i<200;i++) {
            m.sync(0,70,1200,1710,1295,888,601,156,1200,1920);
            wide(m,true);
            portrait(m);
            wide(m,false);
            wide(m,true);
        }
        portrait(m);
    }

    @Test public void miniAndBubbleRestoreToProjectedHome() {
        Motion m=projected();
        tap(m);
        assertEquals(Motion.Mode.MINI,m.mode);
        tap(m);
        portrait(m);
        m.begin(); m.drag(MOVE,-588,0);
        m.end(MOVE,12,m.y+14,-588,0,0,0,false,0);
        m.step(Long.MAX_VALUE);
        assertEquals(Motion.Mode.TAB,m.mode);
        tap(m);
        portrait(m);
    }

    @Test public void compactBeforeRotationKeepsTheNewHomeAndBubbleSize() {
        Motion m=new Motion(1.75f);
        wide(m,false);
        assertTrue(m.reserveCorner(1));
        wide(m,true);
        assertEquals(1179,m.x+m.w*m.scaleX(),.001f);
        assertEquals(276.51f,m.h*m.scale,.001f);
        tap(m);
        portrait(m);
    }

    @Test public void movingDoesNotResizeTheBufferButBottomCornerDoes() {
        Motion m=projected();
        float y=m.y;
        m.begin(); m.drag(MOVE,0,-300);
        assertEquals(COMMIT,m.end(MOVE,600,y-280,0,-300,0,0,false,0));
        m.step(Long.MAX_VALUE);
        assertTrue(m.keepBuffer());
        assertEquals(y-300,m.y,.001f);
        m.sync(0,49,1200,1822,1295,888,35,Math.round(m.y),1200,1920);
        assertEquals(y-300,m.y,.001f);
        m.limits(-1,-1,220,true);
        m.begin(); m.drag(RIGHT,-248,0);
        assertEquals(COMMIT,m.end(RIGHT,886,1150,-248,0,0,0,false,0));
        m.step(Long.MAX_VALUE);
        assertFalse(m.keepBuffer());
        assertEquals(875,m.scaleX()*m.w,.001f);
        assertEquals(888*1130f/1295,m.scale*m.h,.001f);
        m.sync(0,49,1200,1822,875,775,35,Math.round(m.y),1200,1920);
        assertEquals(1,m.scale,0);
        assertFalse(m.fit.active());
    }

    @Test public void cancelledDragAndSlowBarRetreatKeepFit() {
        Motion m=projected();
        m.begin(); m.drag(LEFT,280,-170); m.cancel();
        portrait(m);
        m.begin(); m.drag(BAR,0,-35);
        assertEquals(NONE,m.end(BAR,600,1300,0,-35,0,0,false,0));
        m.step(Long.MAX_VALUE);
        portrait(m);
    }

    @Test public void defaultMarginUsesSmallestWidthAndNoInsetOnOrdinarySizes() {
        Motion m=new Motion(2.5f);
        m.sync(0,40,1200,1800,1400,900,200,100,1200,1920);
        assertEquals(15,m.x,0);
        assertEquals(1170,m.w*m.scale,.001f);
        m.sync(0,40,1200,1800,1190,900,10,100,1200,1920);
        assertEquals(10,m.x,0);
        assertEquals(1,m.scale,0);
    }

    @Test public void mixedTasksRetainIndependentProjectionsAcrossRotation() {
        EdgeSlots slots=new EdgeSlots();
        Motion a=new Motion(1.75f,slots),b=new Motion(1.75f,slots);
        wide(a,false);
        b.sync(0,49,1920,1102,750,600,220,280,1920,1200);
        assertTrue(b.reserveCorner(1));
        wide(a,true);
        b.sync(0,49,1200,1822,750,600,220,280,1200,1920);
        portrait(a);
        assertFalse(b.fit.active());
        assertEquals(1179,b.x+b.w*b.scaleX(),.001f);
        tap(b);
        assertEquals(1,b.scale,0);
        portrait(a);
    }

    @Test public void randomizedOversizeKeepsAllFourCornersVisible() {
        Motion m=new Motion(1.75f);
        Random r=new Random(170);
        for (int i=0;i<20000;i++) {
            int w=430+r.nextInt(1480),h=460+r.nextInt(1380);
            int sw=i%2==0 ? 1200 : 1920,sh=3120-sw;
            if (w<=sw && h<=sh-147) continue;
            m.sync(0,49,sw,sh-98,w,h,r.nextInt(1300),r.nextInt(1300),sw,sh);
            assertTrue(m.scale>0 && m.scale<1 && m.keepBuffer());
            assertTrue(m.x>=35 && m.y>=49);
            assertTrue(m.x+w*m.scale<=sw-35+.51f && m.y+h*m.scale<=sh-98+.51f);
        }
    }

    private static Motion movedTall() {
        Motion m=new Motion(1.75f);
        m.sync(0,49,1920,1102,1130,1400,135,49,1920,1200);
        return m;
    }

    @Test public void zeroTravelDuringCompactRoundTripDoesNotEraseManualOffset() {
        Motion m=movedTall();
        tap(m);
        m.sync(0,49,1200,1822,1130,1400,135,49,1200,1920);
        m.sync(0,49,1920,1102,1130,1400,135,49,1920,1200);
        tap(m);
        assertEquals(135,m.x,0);
        assertEquals(49,m.y,0);
        assertTrue(m.keepBuffer());
    }

    @Test public void acknowledgedClampKeepsAnchorButExplicitMoveReplacesIt() {
        Motion m=movedTall();
        m.sync(0,49,1200,1822,1130,1400,135,49,1200,1920);
        assertTrue(m.fitRestored());
        assertEquals(70,m.x,0);
        m.sync(0,49,1200,1822,1130,1400,70,49,1200,1920);
        m.sync(0,49,1920,1102,1130,1400,70,49,1920,1200);
        assertEquals(135,m.x,0);
        m.sync(0,49,1920,1102,1130,1400,445,49,1920,1200);
        assertEquals(445,m.x,0);
    }

    @Test public void cancelledClampAndResizingInvalidatePreviousOrigin() {
        Motion m=movedTall();
        m.sync(0,49,1200,1822,1130,1400,135,49,1200,1920);
        assertTrue(m.fitRestored());
        m.cancel();
        m.sync(0,49,1920,1102,1130,1400,70,49,1920,1200);
        assertEquals(70,m.x,0);
        m.sync(0,49,1920,1102,920,1290,240,49,1920,1200);
        assertEquals(240,m.x,0);
    }
}
