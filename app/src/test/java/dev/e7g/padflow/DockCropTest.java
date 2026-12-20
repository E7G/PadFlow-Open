package dev.e7g.padflow;

import java.util.Random;
import org.junit.Test;
import static org.junit.Assert.*;

public class DockCropTest {
    private static final float D=1.75f;
    private static final int ID=17;

    @Test public void landscapeLiveSwitchSnapshotAndRemoteShareOneBox() {
        compare(1920,1200,718,888,0);
        compare(1920,1200,718,888,1);
    }

    @Test public void portraitClipsBottomRatherThanStretching() {
        compare(1200,1920,718,1033,0);
        compare(1200,1920,718,1033,1);
    }

    private static void compare(int sw,int sh,int w,int h,int side) {
        DockLaunch target=DockLaunch.plan(ID,side,sw,sh,D,(sw-w)/2,(sh-h)/2,w,h,0,0,null);
        assertEquals(target.fromX,target.toX,0);
        assertEquals(target.fromY,target.toY,0);
        assertEquals(target.fromScale,target.toScale,0);

        float x=side==0 ? 78 : sw-78;
        SwipeLift lift=new SwipeLift();
        assertTrue(lift.begin(ID,sw,sh,D,sw*.5f,sh*.68f));
        lift.pause(true);
        lift.project(ID,10,100,sw*.65f,sh*.65f,0);
        lift.move(x,82,500);
        lift.release(710);
        lift.destination(true);
        for (int i=0;i<=30;i++) {
            float left=sw*.1f+i*5,top=sh*.15f-i*3;
            float tw=sw*(.68f-i*.01f),th=sh*(.7f-i*.012f);
            assertTrue(lift.project(ID,left,top,tw,th,900+i));
            DockCrop c=lift.crop;
            assertEquals(target.toX,left+lift.tx+c.inset*tw*lift.scale,.002);
            assertEquals(target.toY,top+lift.ty,.002);
            assertEquals(w*target.toScale,tw*lift.scale*(1-2*c.inset),.002);
            assertEquals(h*target.toScale,th*lift.scale*(1-c.trim),.002);
            DockCrop snapshot=new DockCrop();
            snapshot.set(sw,sh,D,tw,th,1,1);
            assertEquals(snapshot.zoom,lift.scale,.001);
            assertEquals(snapshot.trim,c.trim,.001);
            assertEquals(snapshot.inset,c.inset,.001);
        }
    }

    @Test public void longPressStartsAtContactAndFinishesInActualMiniSlot() {
        for (int side=0;side<=1;side++) {
            CardPull pull=new CardPull();
            CardPreview p=new CardPreview();
            int end=side==0 ? 78 : 1842;
            pull.begin(1920,1200,D,1310,300,0,0);
            assertTrue(p.begin(pull,D,999,96,633,396,1310,300));
            pull.move(end,82,end-1310,82-300);
            Motion m=new Motion(D);
            m.sync(0,49,1920,1102,718,888,601,156,1920,1200);
            assertTrue(m.reserveCorner(side));
            p.project(pull,end,82);
            float left=p.x+p.crop.pad;
            CardOrigin src=CardOrigin.capture(1920,1200,1,left,p.y,
                    left+p.crop.width,p.y+p.crop.height);
            DockLaunch launch=DockLaunch.plan(ID,side,1920,1200,D,601,156,718,888,1,200,src);
            assertFalse(launch.expanding);
            CardFlight bridge=new CardFlight(launch,src);
            for (int i=0;i<=100;i++) {
                float u=i*.01f;
                bridge.project(u);
                float f=CardFlight.tail(u).at(0);
                assertEquals(left*(1-f)+m.projectedX*f,bridge.center-bridge.width/2,.002);
                assertEquals(p.y*(1-f)+m.projectedY*f,bridge.top,.002);
                assertEquals(m.projectedScale*718,bridge.width,.002);
                assertEquals(m.projectedScale*888,bridge.height,.002);
            }
        }
    }

    @Test public void canTurnAroundAndRevokeLandingWithoutLeakingClip() {
        SwipeLift g=new SwipeLift();
        assertTrue(g.begin(ID,1920,1200,D,960,820));
        g.pause(true);
        g.project(ID,999,96,633,396,0);
        g.move(1842,82,210);
        g.project(ID,999,96,633,396,210);
        assertTrue(g.crop.inset>.2f);
        g.move(960,82,310);
        g.project(ID,999,96,633,396,310);
        assertEquals(0,g.crop.inset,0);
        g.move(78,82,420);
        g.release(525);
        g.destination(false);
        assertTrue(g.project(ID,999,96,633,396,605));
        assertTrue(g.crop.inset>0 && g.crop.inset<.15f);
        assertFalse(g.project(ID,999,96,633,396,685));
        assertEquals(1,g.scale,0);
        assertFalse(g.canBridge(ID));
    }

    @Test public void approachDoesNotSnapAtTheHitBoundary() {
        float prev=1;
        for (int i=0;i<480;i++) {
            float u=DockCrop.approach(i,60,189);
            assertTrue(u<=prev && u>=0 && prev-u<.01);
            prev=u;
        }
        assertEquals(0,prev,0);
    }

    @Test public void normalDropNearCornerHandsBridgeTheSameVisibleBox() {
        CardPull pull=new CardPull();
        CardPreview p=new CardPreview();
        pull.begin(1920,1200,D,1310,300,0,0);
        assertTrue(p.begin(pull,D,999,96,633,396,1310,300));
        pull.move(1800,150,490,-150);
        assertTrue(pull.inside && pull.corner<0);
        p.project(pull,1800,150);
        float left=p.x+p.crop.pad,top=p.y,width=p.crop.width,height=p.crop.height;
        assertTrue(p.crop.inset>.1f);
        p.project(pull,1800,150);
        assertEquals(left,p.x+p.crop.pad,.001);
        assertEquals(width,p.crop.width,.001);
        CardOrigin src=CardOrigin.capture(1920,1200,1,p.x+p.crop.pad,p.y,
                p.x+p.crop.pad+p.crop.width,p.y+p.crop.height);
        DockLaunch launch=DockLaunch.plan(ID,-1,1920,1200,D,601,156,718,888,1,200,src);
        CardFlight bridge=new CardFlight(launch,src);
        bridge.project(0);
        assertEquals(left+width*.5f,bridge.center,.001);
        assertEquals(top,bridge.top,.001);
        assertEquals(width,bridge.width,.001);
        assertEquals(height,bridge.height,.001);
    }

    @Test public void parkedGripStartsMovingOnlyAfterLift() {
        for (int sw:new int[]{1200,1920}) for (int side=0;side<2;side++) {
            int sh=3120-sw;
            SwipeLift g=new SwipeLift();
            assertTrue(g.begin(ID,sw,sh,D,sw*.5f,sh*.68f));
            g.pause(true);
            g.project(ID,0,0,sw,sh,10);
            g.move(side==0 ? 78 : sw-78,82,100);
            for (int i=0;i<3;i++) {
                if (i==1) { g.release(230); g.destination(true); }
                assertTrue(g.project(ID,50,60,sw*.52f,sh*.52f,200+100*i));
                float f=i==0 ? 0 : i==2 ? 1 : 70/160f;
                f=f*f*(3-2*f);
                assertEquals(side==0 ? 21*f : sw-21*f,50+g.tx+g.crop.pad+side*g.crop.width,.001);
                assertEquals(70*f,60+g.ty,.001);
            }
        }
    }

    @Test public void heldAtExtremeEdgeKeepsFingerInsideUntilUp() {
        SwipeLift g=new SwipeLift();
        g.begin(ID,1920,1200,D,960,820);
        g.pause(true);
        g.project(ID,999,96,633,396,0);
        g.move(1918,3,290);
        assertTrue(g.project(ID,999,96,633,396,490));
        assertEquals(1920,999+g.tx+g.crop.pad+g.crop.width,.001);
        assertEquals(0,96+g.ty,.001);
        g.release(500);
        g.destination(true);
        assertTrue(g.project(ID,999,96,633,396,680));
        assertEquals(1899,999+g.tx+g.crop.pad+g.crop.width,.001);
        assertEquals(70,96+g.ty,.001);
    }

    @Test public void randomizedCropFitsAndKeepsOneUniformScale() {
        Random random=new Random(30);
        DockCrop c=new DockCrop();
        for (int i=0;i<20000;i++) {
            int sw=800+random.nextInt(1800),sh=960+random.nextInt(1800);
            float w=300+random.nextInt(1100),h=300+random.nextInt(1200);
            float d=1+random.nextFloat()*2,base=.3f+random.nextFloat()*.7f;
            float mix=random.nextFloat();
            c.set(sw,sh,d,w,h,base,mix);
            assertTrue(c.inset>=0 && c.inset<.5f && c.trim>=0 && c.trim<1);
            assertTrue(c.inset<.00001 || c.trim<.00001);
            assertEquals(c.width,w*c.zoom*(1-2*c.inset),.001);
            assertEquals(c.height,h*c.zoom*(1-c.trim),.001);
            assertEquals(c.pad,w*c.zoom*c.inset,.001);
            c.set(sw,sh,d,w,h,base,0);
            assertEquals(base,c.zoom,0);
            assertEquals(0,c.inset+c.trim+c.pad,0);
        }
    }
}
