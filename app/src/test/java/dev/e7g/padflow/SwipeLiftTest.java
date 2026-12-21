package dev.e7g.padflow;

import java.util.Random;
import org.junit.Test;
import static org.junit.Assert.*;

public class SwipeLiftTest {
    @Test public void uninterruptedDiagonalCrossesBeforeThePause() {
        for (int w:new int[]{1200,1920}) for (boolean right:new boolean[]{false,true}) {
            int h=3120-w;
            var path=new SwipeLift.Approach();
            path.start(w/2f,h-5);
            float end=right ? w-82 : 82;
            assertFalse(path.sample(w/2f,h-30,w,h,1.75f,45));
            assertTrue(path.sample((end+w/2f)*.5f,h*.54f,w,h,1.75f,237));
            assertTrue(path.y>h*.7f);
            var lift=new SwipeLift();
            assertTrue(lift.begin(4,w,h,1.75f,path.x,path.y));
            lift.move(end,86,490);
            assertTrue(lift.project(4,0,0,w,h,498));
            assertFalse(lift.ready(620));
            lift.pause(true);
            assertTrue(lift.ready(620));
            lift.release(640);
            assertTrue(lift.settle(4,true,890));
            assertEquals(right?1:0,lift.take(4,true,900));
        }
    }

    @Test public void lateBindingAtTheDestinationStillHasAnUpwardOrigin() {
        var path=new SwipeLift.Approach();
        path.start(960,1195);
        assertTrue(path.sample(1838,86,1920,1200,1.75f,385));
        assertEquals(960,path.y,0);
        assertTrue(path.x>960 && path.x<1200);
        assertFalse(path.sample(88,80,1200,1920,1.75f,480));
        path.start(960,1195);
        assertFalse(path.crossed);
    }

    @Test public void horizontalSwitchAndShortCentralFlingAreNotEarlyPreviews() {
        var path=new SwipeLift.Approach();
        path.start(960,1195);
        assertFalse(path.sample(1530,942,1920,1200,1.75f,200));
        assertFalse(path.crossed);
        assertFalse(path.sample(958,789,1920,1200,1.75f,102));
        assertTrue(path.sample(960,765,1920,1200,1.75f,202));
        path.start(970,600);
        assertFalse(path.sample(975,150,1920,1200,1.75f,242));
    }

    private final SwipeLift g=new SwipeLift();

    @Test public void secondSimulatorOnlyAfterRecentsDecisionForOriginalTask() {
        drop();
        assertFalse(g.canBridge(23));
        g.destination(true);
        assertTrue(g.canBridge(23));
        assertFalse(g.canBridge(17));
        g.destination(false);
        assertFalse(g.canBridge(23));
        g.destination(true);
        assertFalse(g.canBridge(23));
    }

    @Test public void launchConsumesOnceButKeepsLivePoseUntilCover() {
        drop();
        assertTrue(g.settle(23,true,600));
        assertEquals(1,g.take(23,true,610));
        assertTrue(g.handingOff());
        assertEquals(-1,g.take(23,true,620));
        assertTrue(g.project(23,300,470,640,900,633));
        assertEquals(1179,300+g.tx+640*g.scale*(1-g.crop.inset),.01);
        assertEquals(70,470+g.ty,.01);
        g.clear();
        assertFalse(g.handingOff());
        assertFalse(g.project(23,300,470,640,900,666));
    }

    private void begin() {
        assertTrue(g.begin(23,1200,1920,1.75f,600,1140));
        g.pause(true);
        assertFalse(g.project(23,280,520,640,900,0));
    }
    @Test public void previousPauseCannotConfirmQuickSwitch() {
        begin();
        g.pause(false);
        g.move(1130,80,180);
        assertFalse(g.ready(360));
        g.release(360);
        g.pause(true);
        assertFalse(g.settle(23,true,640));
    }

    @Test public void secondPauseCanConfirmWhileFingerIsStill() {
        begin();
        g.pause(false);
        g.move(1130,80,180);
        assertFalse(g.ready(300));
        g.pause(true);
        assertTrue(g.ready(301));
        g.pause(false);
        assertFalse(g.ready(302));
    }

    private void drop() {
        begin();
        assertTrue(g.move(1150,50,100));
        assertTrue(g.project(23,280,520,640,900,110));
        g.release(200);
    }

    @Test public void diagonalHoldReleasesOnlyTheStretchedPagerEdge() {
        for(int side=0;side<2;side++){
            begin();
            g.move(side==0?65:1135,64,100);
            float left=side==0?0:.45f,right=side==0?.45f:0;
            assertEquals(-1,g.takeRecoil(23,189,left,right));
            assertEquals(-1,g.takeRecoil(24,190,left,right));
            assertEquals(-1,g.takeRecoil(23,190,right,left));
            assertEquals(1-side,g.takeRecoil(23,190,left,right));
            assertEquals(-1,g.takeRecoil(23,192,left,right));
            assertFalse(g.canBridge(23));
            assertTrue(g.ready(220));
            g.release(235); g.destination(true);
            assertTrue(g.settle(23,true,420));
            assertEquals(side,g.take(23,true,421));
        }
    }

    @Test public void recoilCannotActivateBeforePauseOrAfterUp() {
        begin(); g.move(1150,70,100);
        g.pause(false);
        assertEquals(-1,g.takeRecoil(23,200,.2f,0));
        g.pause(true);
        g.release(210);
        assertEquals(-1,g.takeRecoil(23,215,.2f,0));
        g.clear();
        assertEquals(-1,g.takeRecoil(23,220,.2f,0));
    }

    @Test public void stationaryFingerAtTheEdgeDoesNotClaimAHorizontalStretch() {
        assertTrue(g.begin(23,1200,1920,1.75f,1120,1140));
        g.pause(true); g.project(23,280,520,640,900,0);
        g.move(1130,70,100);
        assertTrue(g.ready(280));
        assertEquals(-1,g.takeRecoil(23,280,.5f,0));
    }

    @Test public void neitherDualNorMalformedDistancesConsumeTheHold() {
        begin(); g.move(1130,70,100);
        for(float d:new float[]{0,-.1f,1.01f,Float.NaN,Float.POSITIVE_INFINITY})
            assertEquals(-1,g.takeRecoil(23,200,d,0));
        assertEquals(-1,g.takeRecoil(23,200,.5f,.01f));
        assertEquals(0,g.takeRecoil(23,201,.48f,0));
    }

    @Test public void switchSidesRequiresANewHoldAndWithdrawalStillCancels() {
        begin(); g.move(1130,70,100);
        assertEquals(0,g.takeRecoil(23,200,.4f,0));
        g.move(80,65,370);
        assertEquals(-1,g.takeRecoil(23,455,0,.2f));
        assertEquals(1,g.takeRecoil(23,465,0,.2f));
        g.move(580,820,690);
        assertEquals(-1,g.takeRecoil(23,900,.2f,0));
        g.release(901); g.destination(true);
        assertFalse(g.settle(23,true,1120));
    }

    @Test public void backgroundElasticMotionDoesNotShiftTheLiveTask() {
        begin();g.move(1130,70,100);
        assertTrue(g.project(23,280,520,640,900,190));
        float x=280+g.tx+g.crop.pad,y=520+g.ty;
        assertEquals(0,g.takeRecoil(23,200,.4f,0));
        for(int i=0;i<24;i++){
            float offset=120*(float)Math.exp(-i*.25);
            assertTrue(g.project(23,280+offset,520,640,900,210+16*i));
            assertEquals(x,280+offset+g.tx+g.crop.pad,.01);
            assertEquals(y,520+g.ty,.01);
        }
    }

    @Test public void onlyTheMatchingRecentsSettleUsesLandingTimeOnce() {
        drop();
        assertEquals(350,g.alignSettle(23,350,201,1));
        g.destination(true);
        assertEquals(350,g.alignSettle(24,350,201,1));
        assertEquals(160,g.alignSettle(23,350,202,1));
        assertEquals(350,g.alignSettle(23,350,203,1));
        assertEquals(-1,g.take(23,true,361));
        assertTrue(g.settle(23,true,398));
        assertEquals(1,g.take(23,true,400));
    }

    @Test public void pagerAndAnimatorHaveIndependentOneShotDurations() {
        drop();
        assertEquals(350,g.alignPage(23,350,201,1,false));
        g.destination(true);
        assertEquals(350,g.alignPage(24,350,202,1,false));
        assertEquals(350,g.alignPage(23,350,202,1,true));
        assertEquals(350,g.alignPage(23,350,202,.5f,false));
        assertEquals(120,g.alignPage(23,120,202,1,false));
        assertEquals(160,g.alignPage(23,350,203,1,false));
        assertEquals(350,g.alignPage(23,350,204,1,false));
        assertEquals(160,g.alignSettle(23,350,205,1));
        assertTrue(g.settle(23,true,422));
        assertEquals(350,g.alignPage(23,350,423,1,false));
    }

    @Test public void pageCannotRaceASupersedingGesture() {
        drop(); g.destination(true);
        assertEquals(160,g.alignSettle(23,350,203,1));
        assertEquals(350,g.alignPage(23,350,204,1,false));
        drop(); g.destination(true);
        assertEquals(160,g.alignPage(23,350,203,1,false));
        g.destination(false);
        assertEquals(350,g.alignSettle(23,350,205,1));
        assertFalse(g.settle(23,true,450));
    }

    @Test public void unknownPolicyReducedMotionAndStaleCallbacksDoNotChangeTiming() {
        drop(); g.destination(true);
        for(long ms:new long[]{-1,0,90,160,351,Long.MAX_VALUE})
            assertEquals(ms,g.alignSettle(23,ms,205,1));
        for(float scale:new float[]{0,.5f,1.5f,Float.NaN})
            assertEquals(350,g.alignSettle(23,350,205,scale));
        assertEquals(350,g.alignSettle(23,350,199,1));
        assertEquals(350,g.alignSettle(23,350,281,1));
        assertTrue(g.settle(23,true,420));
        assertEquals(350,g.alignSettle(23,350,220,1));
    }

    @Test public void invalidatedOrEarlyReleaseNeverShortensThePager() {
        drop(); g.destination(true); g.destination(false); g.destination(true);
        assertEquals(350,g.alignSettle(23,350,208,1));
        begin(); g.move(1150,50,100); g.release(180); g.destination(true);
        assertEquals(350,g.alignSettle(23,350,185,1));
        drop(); g.destination(true); g.clear();
        assertEquals(350,g.alignSettle(23,350,205,1));
    }

    @Test public void settleProjectionDoesNotDependOnTheMovingPagerOrigin() {
        drop();
        g.destination(true);
        assertEquals(160,g.alignSettle(23,350,204,1));
        assertTrue(g.project(23,280,520,640,900,255));
        float x=280+g.tx+g.crop.pad,y=520+g.ty;
        assertTrue(g.project(23,450,490,640,900,255));
        assertEquals(x,450+g.tx+g.crop.pad,.01);
        assertEquals(y,490+g.ty,.01);
        g.destination(false);
        assertFalse(g.project(23,310,520,640,900,360));
    }

    @Test public void bothSidesConvergeByTheShortenedEndEvenAsTheHostScrolls() {
        for(int side=0;side<2;side++) {
            begin();
            g.move(side==0?50:1150,50,100);
            g.release(200);
            g.destination(true);
            assertEquals(160,g.alignSettle(23,300,210,1));
            assertTrue(g.project(23,415,400,620,910,360));
            float edge=415+g.tx+g.crop.pad+(side==0?0:g.crop.width);
            assertEquals(side==0?21:1179,edge,.01);
            assertEquals(70,400+g.ty,.01);
        }
    }
    @Test public void realisticPortraitSwipeWithScrollingCard() {
        begin();
        assertFalse(g.move(610,1110,20));
        assertFalse(g.project(23,280,520,640,900,20));
        assertTrue(g.move(1160,70,300));
        assertTrue(g.project(23,170,480,560,880,300));
        assertEquals(1200,170+560*g.scale+g.tx,.001);
        assertEquals(0,480+g.ty,.001);
        assertTrue(1160>=170+g.tx && 70<=480+g.crop.height+g.ty);
        assertEquals(1,g.corner);
        assertFalse(g.ready(389)); assertTrue(g.ready(390));
        g.release(390);
        assertTrue(g.settle(23,true,720));
        assertEquals(-1,g.take(23,false,720));
        assertEquals(1,g.take(23,true,760));
        assertEquals(-1,g.take(23,true,765));
    }
    @Test public void horizontalOrDownwardMovementKeepsStockBehavior() {
        begin();
        g.move(610,320,150);
        assertFalse(g.project(23,280,520,640,900,150));
        assertEquals(-1,g.corner);
        begin();
        assertFalse(g.move(940,1130,20)); assertFalse(g.live());
        begin();
        assertFalse(g.move(540,1260,20)); assertFalse(g.live());
    }
    @Test public void landscapeTopLeftAndOutside() {
        assertTrue(g.begin(55,1920,1200,1.75f,820,760));
        g.pause(true);
        g.project(55,420,230,1080,690,0);
        g.move(189,0,110); assertEquals(0,g.corner);
        g.move(190,0,221); assertEquals(-1,g.corner);
        g.move(35,60,300); assertEquals(0,g.corner);
        g.release(390);
        assertTrue(g.settle(55,true,640)); assertEquals(0,g.take(55,true,643));
    }
    @Test public void doNotLaunchWithoutVerifiedLiveSurface() {
        assertTrue(g.begin(23,1200,1920,1.75f,610,1060));
        assertFalse(g.project(24,180,240,710,900,0));
        assertFalse(g.project(23,180,240,0,900,10));
        g.move(40,40,100); g.release(250);
        assertFalse(g.settle(23,true,400));
    }
    @Test public void neverLaunchAfterQuickSwitchHomeCancellationOrRebind() {
        drop(); assertFalse(g.settle(23,false,450));
        drop(); assertFalse(g.settle(22,true,450));
        drop(); assertTrue(g.settle(23,true,450));
        assertEquals(-1,g.take(51,true,460));
        assertEquals(-1,g.take(23,true,465));
        drop(); g.clear(); assertFalse(g.settle(23,true,430));
    }
    @Test public void staleCallbacksCannotTriggerOnAnotherOverview() {
        drop(); assertFalse(g.settle(23,true,1501));
        drop(); assertTrue(g.settle(23,true,1400));
        assertEquals(-1,g.take(23,true,1701)); assertFalse(g.live());
        drop(); begin(); assertFalse(g.settle(23,true,560));
    }
    @Test public void returningToCornerRestartsDwell() {
        begin();
        g.move(1150,90,200); assertTrue(g.ready(290));
        g.move(720,70,310); assertFalse(g.ready(350));
        g.move(1150,90,400); g.release(489);
        assertFalse(g.settle(23,true,610));
        begin(); g.move(45,45,300); g.move(1170,40,620);
        g.release(690); assertFalse(g.settle(23,true,850));
    }
    @Test public void surfaceDeviationFadesWithoutAccumulation() {
        drop();
        assertTrue(g.project(23,260,540,650,910,200));
        float dx=g.tx,dy=g.ty;
        assertTrue(g.project(23,260,540,650,910,280));
        assertEquals(dx*.5f,g.tx,.001); assertEquals(dy*.5f,g.ty,.001);
        assertFalse(g.project(23,260,540,650,910,360));
    }
    @Test public void malformedSamplesAndInvalidOrigins() {
        assertFalse(g.begin(-1,1200,1920,1.75f,600,1140));
        assertFalse(g.begin(23,1200,1920,1.75f,600,50));
        assertFalse(g.begin(23,1200,1920,1.75f,600,1890));
        assertFalse(g.begin(23,1200,1920,1.75f,Float.NaN,1140));
        begin(); g.move(Float.NaN,570,20); assertFalse(g.live());
        begin(); g.move(1201,20,20); assertFalse(g.live());
    }
    @Test public void anchorSurvivesRandomPagerAndWindowScaleChanges() {
        Random r=new Random(42);
        for (int i=0;i<20000;i++) {
            boolean wide=r.nextBoolean();
            int width=wide?1920:1200,height=wide?1200:1920;
            float anchor=.15f+r.nextFloat()*.7f;
            float ox=width*.5f,oy=height*.68f;
            assertTrue(g.begin(7,width,height,1.75f,ox,oy));
            g.project(7,ox-700*anchor,oy-810*anchor,700,810,0);
            float x=r.nextFloat()*175,y=r.nextFloat()*.21f*height;
            if (r.nextBoolean()) x=width-x;
            g.move(x,y,50);
            float w=200+r.nextFloat()*1200,h=200+r.nextFloat()*1450;
            float left=r.nextFloat()*1500-640,top=r.nextFloat()*530;
            assertTrue(g.project(7,left,top,w,h,60));
            float actualX=left+g.tx+w*g.scale*g.crop.inset,actualY=top+g.ty;
            float visibleW=w*g.scale*(1-2*g.crop.inset),visibleH=h*g.scale*(1-g.crop.trim);
            assertTrue(x>=actualX-.001 && x<=actualX+visibleW+.001);
            assertTrue(y>=actualY-.001 && y<=actualY+visibleH+.001);
            float startX=Math.max(0,Math.min(width-visibleW,x-anchor*visibleW));
            float startY=Math.max(0,Math.min(height-visibleH,y-anchor*visibleH));
            assertEquals(startX,actualX,.001);
            assertEquals(startY,actualY,.001);
        }
    }
}
