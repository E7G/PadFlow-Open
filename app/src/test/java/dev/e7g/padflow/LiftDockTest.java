package dev.e7g.padflow;

import java.util.Random;
import org.junit.Test;
import static org.junit.Assert.*;

public class LiftDockTest {
    private final SwipeLift lift=new SwipeLift();

    @Test public void stagedAndLiveMiniUseTheSameBufferAsTheCover() {
        for (int rotation=0;rotation<=1;rotation++) for (int side=0;side<=1;side++) {
            int sw=rotation==0 ? 1200 : 1920,sh=3120-sw;
            RecentLanding.Stage size=RecentLanding.geometry(0,rotation,sw,sh,1.75f,side,10);
            assertNotNull(size);
            int width=LiftDock.miniRaster(size,1.75f);
            assertEquals(rotation==0 ? 192 : 224,width);
            assertEquals(width,LiftDock.miniRaster(sw,sh,1.75f,size.width(),size.height()));
            float scale=LiftDock.scale(sw,sh,1.75f,size.width(),size.height());
            assertEquals(1,size.width()*scale/width,.002f);
            assertEquals(1,size.height()*scale/277,.002f);
            assertTrue(DockLaunch.coverBounds(side,rotation,sw,sh,
                    LiftDock.left(side,sw,1.75f,size.width()*scale),70,
                    size.width()*scale,size.height()*scale));
        }
    }

    @Test public void onlyALiveTaskCanKeepItsOldAspectAcrossRotation() {
        assertEquals(192,LiftDock.miniRaster(1920,1200,1.75f,718,1033));
        assertEquals(224,LiftDock.miniRaster(1200,1920,1.75f,718,888));
        for (int r=0;r<2;r++) {
            RecentLanding.Stage stale=new RecentLanding.Stage(0,r,718,r==0?888:1033,0,10);
            assertEquals(0,LiftDock.miniRaster(stale,1.75f));
        }
    }

    @Test public void otherDensitiesLayoutsAndResizedTasksKeepTheirOwnRaster() {
        assertEquals(0,LiftDock.miniRaster(1200,1920,2,718,1033));
        assertEquals(0,LiftDock.miniRaster(1200,1921,1.75f,718,1033));
        assertEquals(0,LiftDock.miniRaster(1200,1920,1.75f,717,1033));
        assertEquals(0,LiftDock.miniRaster(1920,1200,1.75f,718,889));
        assertEquals(0,LiftDock.miniRaster(new RecentLanding.Stage(0,2,718,1033,0,10),1.75f));
    }

    @Test public void surfaceResizeLeavesBothTouchCornersAndCenterInPlace() {
        for (int sw:new int[]{1200,1920}) {
            int sh=3120-sw,h=DockCrop.taskHeight(sh,1.75f);
            Motion m=new Motion(1.75f,new EdgeSlots());
            m.sync(0,49,sw,sh-98,718,h,(sw-718)/2,(sh-h)/2,sw,sh);
            assertTrue(m.reserveCorner(0));
            int w=LiftDock.miniRaster(sw,sh,1.75f,718,h);
            for (int y=0;y<277;y++) for (int x=0;x<w;x++) {
                float u=(x+.5f)/w,v=(y+.5f)/277;
                int oldH=Math.round(273f*h/718);
                assertEquals(GripPointer.hit(m,Motion.Mode.MINI,false,273,oldH,0,0,0,
                                u*273,v*oldH),
                        GripPointer.hit(m,Motion.Mode.MINI,false,w,277,0,0,0,x+.5f,y+.5f));
            }
            assertEquals(Motion.Grip.LEFT,m.compactGrip(.06f,.97f));
            assertEquals(Motion.Grip.RIGHT,m.compactGrip(.94f,.97f));
            assertEquals(Motion.Grip.MOVE,m.compactGrip(.5f,.5f));
        }
    }

    private void drop(boolean right) {
        assertTrue(lift.begin(14,1200,1920,1.75f,580,1280));
        lift.project(14,260,390,640,1024,0);
        lift.move(right?1170:30,90,220);
        assertTrue(lift.project(14,100,440,640,1024,230));
        lift.pause(true);
        lift.release(330);
        lift.destination(true);
    }

    @Test public void portraitContactWithCardAboveFinger() {
        // Screenshot geometry; the pause origin is synthetic, not a captured trace.
        assertTrue(lift.begin(14,1200,1920,1.75f,600,1460));
        lift.project(14,349,395,442,655,0);
        lift.move(945,1378,210);
        assertTrue(lift.project(14,349,395,442,655,210));
        assertEquals(1,lift.mix,0);
        assertEquals(945,349+lift.tx+251*lift.scale,.001);
        assertEquals(1378,395+lift.ty+.9f*655*lift.scale,.001);
    }
    @Test public void nearHorizontalPageDoesNotBecomeAWindow() {
        lift.begin(14,1200,1920,1.75f,600,1390);
        lift.project(14,349,395,442,655,0);
        lift.move(945,1378,210);
        assertFalse(lift.live());
        assertFalse(lift.project(14,349,395,442,655,211));
    }
    @Test public void centerCrossingDoesNotDropPickedUpTask() {
        lift.begin(14,1200,1920,1.75f,600,1500);
        lift.project(14,300,750,600,900,0);
        for (int x=890;x>=310;x-=5) {
            lift.move(x,800,900-x);
            assertTrue(lift.project(14,3*x-1200,360,600,900,900-x));
            assertEquals(1,lift.mix,0);
            assertEquals(x,3*x-1200+lift.tx+300*lift.scale,.001);
            assertEquals(800,360+lift.ty+750*lift.scale,.001);
        }
        lift.move(600,1500,600);
        assertFalse(lift.project(14,300,750,600,900,601));
        assertEquals(1,lift.scale,0);
        lift.move(600,500,700);
        assertEquals(0,lift.mix,0);
    }
    @Test public void settledTileDoesNotReinflateOrJumpWithPager() {
        for (boolean right:new boolean[]{true,false}) {
            drop(right);
            for (int i=0;i<25;i++) {
                float w=540+i*8,h=1.6f*w,left=200-i*30,top=400-i*3;
                assertTrue(lift.project(14,left,top,w,h,490+i));
                assertEquals(276.51,h*lift.scale*(1-lift.crop.trim),.001);
                assertEquals(718*276.51/1033,w*lift.scale,.001);
                assertEquals(70,top+lift.ty,.001);
                assertEquals(right?1179:21,left+lift.tx+(right?w*lift.scale:0),.001);
            }
            assertTrue(lift.settle(14,true,560));
            assertEquals(right?1:0,lift.take(14,true,565));
        }
    }
    @Test public void bufferRadiusUsesActualLiveScaleAndResets() {
        drop(true);
        lift.project(14,300,400,600,960,500);
        assertEquals(21,lift.radiusInBuffer(12,600,1200)*.5f*lift.scale,.001);
        assertEquals(12,lift.radiusInBuffer(12,0,1200),0);
        assertEquals(12,lift.radiusInBuffer(12,600,0),0);
        lift.clear();
        assertEquals(12,lift.radiusInBuffer(12,600,1200),0);
    }
    @Test public void changedDestinationNeverRearmsStaleDrop() {
        drop(false);
        lift.destination(false);
        assertFalse(lift.project(14,200,330,680,990,495));
        assertEquals(1,lift.scale,0);
        lift.destination(true);
        assertFalse(lift.settle(14,true,520));
        assertEquals(-1,lift.take(14,true,525));
    }
    @Test public void quickSwipeWithoutDwellRestoresOriginalGeometry() {
        lift.begin(14,1200,1920,1.75f,620,1100);
        lift.project(14,310,500,620,990,0);
        lift.move(32,44,100);
        lift.release(189);
        lift.destination(true);
        assertFalse(lift.project(14,300,400,700,1110,400));
        assertFalse(lift.settle(14,true,420));
    }
    @Test public void gestureCanFinishBeforeButtonButNotBeforeSystem() {
        OverviewGate gate=new OverviewGate();
        gate.bind(14); gate.support(true); gate.progress(.2f);
        assertFalse(gate.accept(14,true,false,520));
        assertFalse(gate.acceptSwipe(14,1,true,520));
        assertFalse(gate.acceptSwipe(15,1,false,520));
        assertFalse(gate.acceptSwipe(14,-1,false,520));
        assertTrue(gate.acceptSwipe(14,1,false,520));
        gate.progress(1);
        assertFalse(gate.accept(14,true,false,521));
        assertFalse(gate.acceptSwipe(14,0,false,530));
        gate.bind(22);
        assertFalse(gate.acceptSwipe(22,1,false,1200));
    }
    @Test public void atomicTicketCarriesOnlyMatchingSwipe() {
        CornerTicket ticket=new CornerTicket();
        RecentLanding landing=new RecentLanding();
        ticket.offer(14,1,100,110,true);
        assertFalse(ticket.deliver(15,120,130,landing));
        assertFalse(ticket.deliver(14,90,130,landing));
        assertFalse(landing.lifted());
        assertTrue(ticket.deliver(14,120,130,landing));
        assertTrue(landing.lifted());
        assertFalse(ticket.deliver(14,120,140,landing));
        landing.delay(140,true,true,true);
        assertEquals(1,landing.takeForShell(150,true,true));
        assertFalse(landing.lifted());
        ticket.offer(14,0,160,170);
        assertTrue(ticket.deliver(14,180,190,landing));
        assertFalse(landing.lifted());
    }
    @Test public void alternateShellTaskAspectPreservesTheDockedEdgeAndHeight() {
        for (int side=0;side<2;side++) {
            drop(side==1);
            lift.project(14,320,410,600,960,500);
            Motion m=new Motion(1.75f);
            m.sync(0,48,1200,1840,600,960,120,170,1200,1920);
            EnterPose pose=new EnterPose();
            assertTrue(pose.begin(this,m,side,0,true));
            for (int i=0;i<=30;i++) {
                float f=i/30f;
                int w=1200-20*i,h=1920-32*i;
                assertTrue(pose.sample(this,f,4*i,6*i,w,h));
                assertEquals(276.51,h*pose.scale,.001);
                assertEquals(320+lift.tx+side*600*lift.scale,pose.x+side*w*pose.scale,.51);
                assertEquals(276.51*600/960,w*pose.scale,.001);
                assertEquals(410+lift.ty-f,pose.y,.51);
            }
            assertTrue(pose.finish(this,1,100,130));
            assertEquals(m.x-20,pose.x,.51);
            assertEquals(m.y-40,pose.y,.51);
        }
    }
    @Test public void entryReusedForRegularCardHasNoSwipeOffset() {
        EnterPose pose=new EnterPose();
        Motion m=MotionTest.pad();
        assertTrue(pose.begin(this,m,1,.04f,true));
        assertFalse(pose.sample(this,.1f,0,0,100,0));
        assertFalse(pose.sample(new Object(),.1f,0,0,500,800));
        pose.cancel(this);
        assertFalse(pose.finish(this,1,0,0));
        m.hide(); m.cancel();
        assertTrue(pose.begin(this,m,0,0));
        assertTrue(pose.sample(this,0,7,21,1150,1820));
        assertEquals(7,pose.x); assertEquals(21,pose.y); assertEquals(1,pose.scale,0);
    }
    @Test public void randomizedSnapshotPivotsAndParentScales() {
        Random r=new Random(902);
        for (int i=0;i<20000;i++) {
            float pivot=r.nextFloat()*2400-400;
            float left=r.nextFloat()*2000-500;
            float parentScale=.4f+r.nextFloat()*1.5f;
            float zoom=.12f+r.nextFloat()*.87f;
            float desired=r.nextFloat()*1170;
            float localShift=LiftDock.shift(left,pivot,desired,zoom)/parentScale;
            assertEquals(desired,pivot+(left-pivot)*zoom+localShift*parentScale,.001);
        }
    }
    @Test public void landscapeFullToPortraitTaskAvoidsOversizedIntermediate() {
        Motion m=new Motion(1.75f);
        m.sync(0,40,1920,1140,600,900,400,100,1920,1200);
        EnterPose pose=new EnterPose();
        assertTrue(pose.begin(this,m,1,0,true));
        for(int i=0;i<=60;i++) {
            int w=1920-22*i,h=1200-5*i;
            assertTrue(pose.sample(this,i/60f,450,170,w,h));
            assertTrue(pose.scale>0 && w*pose.scale<=.46f*1920+.01);
            assertTrue(h*pose.scale<=276.52);
            assertTrue(pose.x>=0 && pose.x+w*pose.scale<=1920.51);
        }
        assertTrue(pose.finish(this,1,400,100));
        assertEquals(m.scale,pose.scale,.001);
    }
}
