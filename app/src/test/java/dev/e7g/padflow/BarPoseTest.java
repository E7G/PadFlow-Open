package dev.e7g.padflow;

import org.junit.Test;
import static org.junit.Assert.*;

public class BarPoseTest {
    @Test public void realPullHasOneScaleAndTheSameCropAsTheLanding() {
        var p=new BarPose.Follow();
        for (var d:new BarPose.Drop[]{new BarPose.Drop(1,1920,1200,742,168,718,888),
                new BarPose.Drop(0,1200,1920,140,448,718,1033)}) {
            float last=1;
            for (int i=0;i<=200;i++) {
                float f=i/200f;
                p.set(d.sw(),d.sh(),d.left(),d.top(),d.width(),d.height(),f);
                assertTrue(p.zoom<=last && p.zoom>0);
                assertTrue(p.left>=0 && p.left+p.width<=d.sw() && p.height<=d.sh());
                assertEquals(d.left()*f,p.x+p.left*p.zoom,.001f);
                assertEquals(d.top()*f,p.y,.001f);
                assertEquals(d.sw()+(d.width()-d.sw())*f,p.width*p.zoom,.51f);
                assertEquals(d.sh()+(d.height()-d.sh())*f,p.height*p.zoom,.51f);
                last=p.zoom;
            }
            assertEquals(d.zoom(),p.zoom,.0001f);
            assertEquals(d.left()+d.offset(),p.x,.0001f);
            var pose=new BarPose(d);
            for (float f:new float[]{0,.1f,.4f,.9f,1}) {
                assertEquals(1,pose.sx(f),0);
                assertEquals(1,pose.sy(f),0);
                assertEquals(d.left(),pose.left(f),0);
                assertEquals(d.top(),pose.top(f),0);
            }
            p.set(d.sw(),d.sh(),d.left(),d.top(),d.width(),d.height(),0);
            assertEquals(1,p.zoom,0);
            assertEquals(0,p.x,0);
            assertEquals(0,p.y,0);
            assertEquals(0,p.curve,0);
        }
    }

    @Test public void oneShotLandingNeedsIdentityOrientationAndExactDestination() {
        var d=new BarPose.Drop(1,1920,1200,742,168,718,888);
        assertTrue(d.matches(1,1920,1200,742,168,718,888));
        assertFalse(d.matches(3,1920,1200,742,168,718,888));
        assertFalse(d.matches(1,1920,1200,743,168,718,888));
        assertFalse(d.matches(1,1920,1200,742,168,718,887));
        assertFalse(d.matches(1,1200,1920,742,168,718,888));
        var launch=new BarLaunch();
        Object token=new Object(),transition=new Object();
        launch.sent(4,0,token,transition,false,100,d);
        assertSame(d,launch.take(4,0,token,120).drop());
        assertNull(launch.take(4,0,token,125));
        launch.sent(4,0,token,transition,true,100,d);
        assertNull(launch.take(4,0,token,120).drop());
        launch.sent(4,0,token,transition,false,100,d);
        assertNull(launch.take(4,0,new Object(),120));
    }

    @Test public void gripRetreatRestoresTheUncroppedTask() {
        var p=new BarPolicy.Pull(1,1920,1200,1.75f,0,49,1920,1102,960,24,14,10);
        assertEquals(0,p.fraction(100),0);
        assertTrue(p.sample(400,960,40));
        float previous=0;
        for (int y=40;y<=200;y++) {
            assertTrue(p.fraction(y)>=previous);
            previous=p.fraction(y);
        }
        assertEquals(1,previous,0);
        assertTrue(p.sample(480,960,24));
        assertEquals(0,p.fraction(24),0);
        assertFalse(p.sample(5450,960,220));
        assertEquals(0,p.fraction(220),0);
    }

    @Test public void retreatInsideReleaseBandDoesNotReopenTheTask() {
        var p=new BarPolicy.Pull(1,1920,1200,1.75f,0,49,1920,1102,960,24,14,10);
        assertTrue(p.sample(400,960,130));
        float before=p.fraction(130);
        assertTrue(before>0 && before<1);
        assertTrue(p.sample(450,960,170));
        p.submitted();
        for (int y=160;y>=119;y--) {
            assertTrue(p.sample(620-y,960,y));
            assertTrue(p.ready);
            assertEquals(1,p.fraction(y),0);
        }
        assertTrue(p.sample(510,960,118));
        assertFalse(p.ready);
        assertTrue(p.fraction(118)>.99f && p.fraction(118)<1);
        assertFalse(p.finish());
        assertTrue(p.sample(550,960,38));
        assertEquals(0,p.fraction(38),0);
        assertTrue(p.sample(620,960,130));
        assertEquals(before,p.fraction(130),0);
    }

    @Test public void onlyDefaultLandedClockIsShortened() {
        var p=new BarPose(new BarPose.Drop(1,1920,1200,742,168,718,888));
        assertTrue(p.shorten(400,0,1,false));
        for (float speed:new float[]{0,.5f,2,Float.NaN,Float.POSITIVE_INFINITY})
            assertFalse(p.shorten(400,0,speed,false));
        assertFalse(p.shorten(400,1,1,false));
        assertFalse(p.shorten(350,0,1,false));
        assertFalse(p.shorten(400,0,1,true));
        assertFalse(BarPose.reserve(task(false),1).shorten(400,0,1,false));
        p.cancel();
        assertFalse(p.shorten(400,0,1,false));
    }

    private Motion task(boolean portrait) {
        Motion m=new Motion(1.75f);
        if (portrait) m.sync(0,49,1200,1822,718,1033,241,444,1200,1920);
        else m.sync(0,49,1920,1102,718,888,601,156,1920,1200);
        return m;
    }

    @Test public void continuousFullscreenToSlotInBothOrientations() {
        for (boolean portrait:new boolean[]{false,true}) {
            Motion m=task(portrait);
            BarPose p=BarPose.reserve(m,1);
            assertNotNull(p);
            assertFalse(m.animating());
            assertEquals(m.displayWidth,p.sx(0)*m.w,.001);
            assertEquals(m.displayHeight,p.sy(0)*m.h,.001);
            float lastX=0,lastY=0,lastW=m.displayWidth,lastH=m.displayHeight;
            for (int i=1;i<=400;i++) {
                float f=i/400f,x=p.x*f,y=p.y*f,w=p.sx(f)*m.w,h=p.sy(f)*m.h;
                assertTrue(p.accepts(f));
                assertTrue(x>=lastX && y>=lastY && w<=lastW && h<=lastH);
                assertTrue(x+w<=m.displayWidth+.001f && y+h<=m.displayHeight+.001f);
                lastX=x; lastY=y; lastW=w; lastH=h;
            }
            assertEquals(m.x,lastX,0); assertEquals(m.y,lastY,0);
            assertEquals(m.scale,p.sx(1),0); assertEquals(m.scale,p.sy(1),0);
        }
    }

    @Test public void rejectsInvalidFractionsAndStaleFrames() {
        Motion m=task(false);
        BarPose p=BarPose.reserve(m,1);
        assertFalse(p.accepts(Float.NaN));
        assertFalse(p.accepts(-.01f));
        assertFalse(p.accepts(1.01f));
        assertNull(BarPose.reserve(m,0));
        p.cancel();
        assertFalse(p.accepts(.5f)); assertFalse(p.accepts(1));
    }

    @Test public void slowSystemAnimationsKeepOwnershipUntilFinish() {
        assertEquals(1000,BarPose.watchdog(1));
        assertEquals(1000,BarPose.watchdog(Float.NaN));
        assertEquals(2600,BarPose.watchdog(5));
        assertEquals(4600,BarPose.watchdog(Float.POSITIVE_INFINITY));
    }

    @Test public void noSlotChangeOnBadGeometryOrMissingTicket() {
        Motion m=task(false);
        assertNull(BarPose.reserve(m,-1));
        m.displayWidth=360;
        assertNull(BarPose.reserve(m,1));
        assertEquals(Motion.Mode.NORMAL,m.mode);
    }
}
