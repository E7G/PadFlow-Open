package dev.e7g.padflow;

import java.util.Random;
import org.junit.Test;
import static org.junit.Assert.*;
import static dev.e7g.padflow.Motion.Grip.*;
import static dev.e7g.padflow.RatioLevels.*;

public class RatioLevelsTest {
    private static Motion task() {
        Motion m=new Motion(1.75f);
        m.sync(0,49,1920,1102,718,888,601,156,1920,1200);
        m.limits(-1,-1,220,true);
        m.begin();
        return m;
    }

    private static int move(Motion m,Motion.Grip g,int dx,int dy) {
        m.drag(g,dx,dy);
        return m.resizeHint(g,(g==LEFT ? 630 : 1291)+dx,1023+dy,dx,dy);
    }

    private static void finish(Motion m,Motion.Grip g,int dx,int dy,float w,float h) {
        assertEquals(Motion.Action.COMMIT,m.end(g,(g==LEFT ? 630 : 1291)+dx,1023+dy,dx,dy,0,0,false,0));
        m.step(Long.MAX_VALUE);
        assertEquals(w,m.w*m.scaleX(),.001f);
        assertEquals(h,m.h*m.scale,.001f);
        assertEquals(g==LEFT ? 1319-w : 601,m.x,.001f);
        assertEquals(156,m.y,.001f);
    }

    @Test public void bothMidpointsChooseLowerLevel() {
        float a=(9f/16+3f/4)*.5f,b=(3f/4+4f/3)*.5f;
        assertEquals(PHONE,nearest(a));
        assertEquals(PORTRAIT,nearest(Math.nextUp(a)));
        assertEquals(PORTRAIT,nearest(b));
        assertEquals(LANDSCAPE,nearest(Math.nextUp(b)));
    }

    @Test public void matchesBothCornersAndAllThreeLevels() {
        for (Motion.Grip g:new Motion.Grip[]{LEFT,RIGHT}) {
            int sign=g==LEFT ? -1 : 1;
            Motion m=task();
            assertEquals(PHONE,move(m,g,-260*sign,-88));
            assertEquals(458,m.w*m.scaleX(),.001f);
            finish(m,g,-260*sign,-88,450,800);
            m=task();
            assertEquals(PORTRAIT,move(m,g,-111*sign,-88));
            finish(m,g,-111*sign,-88,600,800);
            m=task();
            assertEquals(LANDSCAPE,move(m,g,220*sign,-180));
            finish(m,g,220*sign,-180,944,708);
        }
    }

    @Test public void movingBetweenTargetsDoesNotWarpPreviewOrLatch() {
        Motion m=task();
        assertEquals(LANDSCAPE,move(m,RIGHT,220,-180));
        assertEquals(938,m.w*m.scaleX(),.001f);
        assertEquals(Motion.FREE,move(m,RIGHT,52,-118));
        finish(m,RIGHT,52,-118,770,770);
        m=task();
        assertEquals(PHONE,move(m,RIGHT,-260,-88));
        assertEquals(Motion.FREE,move(m,RIGHT,0,0));
        finish(m,RIGHT,0,0,718,888);
    }

    @Test public void onePulsePerGrabNotPerJitterSample() {
        Motion m=task();
        int a=move(m,RIGHT,-111,-88);
        assertFalse(m.resizeTick(Motion.FREE,a));
        int b=move(m,RIGHT,220,-180);
        assertTrue(m.resizeTick(a,b));
        for (int i=0;i<100;i++) {
            assertFalse(m.resizeTick(b,move(m,RIGHT,-111,-88)));
            assertFalse(m.resizeTick(a,move(m,RIGHT,220,-180)));
        }
        m.cancel(); m.begin();
        assertTrue(m.resizeTick(Motion.FREE,move(m,RIGHT,220,-180)));
    }

    @Test public void ratioCannotMaskFullscreenOrMiniOrRemainAfterCancel() {
        Motion m=task();
        assertEquals(PHONE,move(m,RIGHT,-260,-88));
        assertEquals(CornerDrop.FULL,move(m,RIGHT,598,144));
        assertEquals(CornerDrop.SWITCH,move(m,RIGHT,-520,-650));
        m.cancel(); m.begin();
        assertEquals(Motion.FREE,m.resizeHint(RIGHT,1291,1023,0,0));
        assertEquals(1,m.scaleX(),0);
    }

    @Test public void singleAxisAndJitterRetainGridEvenNearRatio() {
        Motion m=task();
        assertEquals(Motion.FREE,move(m,RIGHT,-220,2));
        finish(m,RIGHT,-220,2,490,888);
        m=task();
        assertEquals(Motion.FREE,move(m,RIGHT,0,-350));
        finish(m,RIGHT,0,-350,718,525);
    }

    @Test public void minHeightFromDisplayAndApplicationMayExcludeLevels() {
        RatioLevels r=new RatioLevels(1.75f);
        r.prepare(1200,300,310,1200,1050);
        assertTrue(r.resolve(420,550,-180,-120,false));
        assertEquals(575,r.height,0);
        assertTrue(r.resolve(562,420,-166,-125,false));
        assertEquals(426,r.height,0);
        r.prepare(1200,490,500,950,855);
        assertFalse(r.resolve(450,800,-260,-88,false));
        assertEquals(Motion.FREE,r.hint);
    }

    @Test public void regrabBeforeCommitKeepsBothPixelsAndOppositeTopCorner() {
        Motion m=task();
        move(m,LEFT,-220,-180);
        m.end(LEFT,410,843,-220,-180,0,0,false,0);
        m.step(42_000_000);
        float x=m.x,w=m.scaleX();
        m.begin(); m.drag(LEFT,0,0);
        assertEquals(x,m.x,.001f);
        assertEquals(w,m.scaleX(),.001f);
        m.drag(LEFT,280,120);
        assertEquals(1319,m.x+m.w*m.scaleX(),.001f);
        m.cancel();
        assertEquals(1,m.scaleX(),0);
    }

    @Test public void secondCornerTapDuringSpringDoesNotQuantizeTwice() {
        Motion m=task();
        move(m,RIGHT,220,-180);
        m.end(RIGHT,1511,843,220,-180,0,0,false,0);
        m.step(37_000_000);
        m.begin();
        assertEquals(Motion.Action.COMMIT,m.end(LEFT,630,844,0,0,0,0,true,38_000_000));
        m.step(Long.MAX_VALUE);
        assertEquals(944,m.w*m.scaleX(),.001f);
        assertEquals(708,m.h*m.scale,.001f);
        assertEquals(601,m.x,.001f);
    }

    @Test public void topDragDuringSpringRetainsPendingWidthAndHeightOnlyUntilSync() {
        Motion m=task();
        move(m,RIGHT,220,-180);
        m.end(RIGHT,1511,843,220,-180,0,0,false,0);
        m.step(37_000_000);
        m.begin(); m.drag(MOVE,-160,50);
        assertEquals(Motion.Action.COMMIT,m.end(MOVE,910,227,-160,50,0,0,false,38_000_000));
        m.step(Long.MAX_VALUE);
        assertEquals(944,m.w*m.scaleX(),.001f);
        assertEquals(708,m.h*m.scale,.001f);
        assertEquals(206,m.y,.001f);
        m.sync(0,49,1920,1102,944,708,440,206,1920,1200);
        m.begin(); m.drag(MOVE,45,35);
        m.end(MOVE,957,263,45,35,0,0,false,0);
        m.step(Long.MAX_VALUE);
        assertEquals(1,m.scaleX(),0);
        assertEquals(1,m.scale,0);
    }

    @Test public void mixedDisplaysNeverSelectAnImpossibleFrame() {
        RatioLevels r=new RatioLevels(1.75f);
        Random rand=new Random(160);
        int n=0;
        for (int i=0;i<20000;i++) {
            int mw=240+rand.nextInt(360),mh=310+rand.nextInt(330);
            int w=mw+rand.nextInt(950),h=mh+rand.nextInt(810);
            r.prepare(1200,mw,mh,w,h);
            float y=200+rand.nextInt(940),x=rand.nextFloat()*y*1.8f;
            if (!r.resolve(x,y,x-718,y-888,false)) continue;
            n++;
            assertTrue(r.width>=mw && r.width<=w && r.height>=mh && r.height<=h);
            float ratio=r.hint==PHONE ? 9f/16 : r.hint==PORTRAIT ? .75f : 4f/3;
            assertEquals(r.height*ratio,r.width,.501f);
        }
        assertTrue(n>500);
    }
}
