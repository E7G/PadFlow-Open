package dev.e7g.padflow;

import org.junit.Test;
import static org.junit.Assert.*;

public class TargetPoseTest {
    private final TargetPose p=new TargetPose();

    private void sample(boolean full,int ms,float left,float top,float width,float height) {
        p.update(full,1,ms*1_000_000L,left,top,width,height,1920,1200);
    }
    private void edges(int x,int y,int w,int h) {
        assertEquals(x,p.x); assertEquals(y,p.y);
        assertEquals(w,p.w); assertEquals(h,p.h);
    }

    @Test public void expansionDoesNotDragItsStartRectangleWithTheTask() {
        sample(true,0,600,60,600,1000);
        sample(true,100,750,0,710,1200);
        edges(300,30,1260,1100);
        sample(true,200,800,100,520,800);
        edges(0,0,1920,1200);
    }

    @Test public void reversalStartsAtPaintedEdgesEvenWhenFingerJumps() {
        sample(true,0,600,60,600,1000);
        sample(true,100,600,60,600,1000);
        float held=p.releaseAmount();
        assertEquals(.5f,held,0);
        sample(false,108,0,0,100,100);
        edges(300,30,1260,1100);
        assertEquals(held,p.amount,0);
        assertEquals(0,p.releaseAmount(),0);
        sample(false,208,500,130,600,800);
        edges(400,80,930,950);
        sample(true,216,800,10,400,700);
        edges(400,80,930,950);
        assertEquals(.25f,p.releaseAmount(),0);
    }

    @Test public void newExpansionAfterFullyHiddenUsesFreshBounds() {
        sample(true,0,530,68,614,1030);
        sample(true,210,500,90,630,1022);
        sample(false,230,515,68,630,1014);
        sample(false,440,583,85,580,985);
        edges(583,85,580,985);
        sample(true,445,411,44,830,1050);
        edges(411,44,830,1050);
        assertEquals(0,p.releaseAmount(),0);
    }

    @Test public void fadeUsesThePartialAmountAndFreezesTheEdges() {
        sample(true,0,600,60,600,1000);
        sample(true,50,700,150,600,1040);
        float start=p.releaseAmount();
        assertEquals(.1464466f,start,.000001f);
        int x=p.x,y=p.y,w=p.w,h=p.h;
        float previous=start;
        for(int i=0;i<=200;i++) {
            float alpha=start*(1-TargetPose.fraction(i*1_000_000L,TargetPose.duration(1)));
            assertTrue(alpha<=previous && alpha>=0);
            if (i==100) assertEquals(start/2,alpha,0);
            previous=alpha;
        }
        assertEquals(0,previous,0);
        edges(x,y,w,h);
        p.reset();
        assertEquals(0,p.releaseAmount(),0);
        assertTrue(p.settled(false));
    }

    @Test public void respectsDurationScaleWithoutOvershooting() {
        for(float scale:new float[]{.5f,1,1.5f,2,10}) {
            p.reset();
            long d=TargetPose.duration(scale);
            assertEquals(Math.round(200_000_000d*scale),d);
            p.update(true,scale,0,550,30,620,1050,1920,1200);
            p.update(true,scale,d/2,550,30,620,1050,1920,1200);
            assertEquals(.5f,p.amount,0);
            assertEquals(0,TargetPose.fraction(-1,d),0);
            assertEquals(1,TargetPose.fraction(d+1,d),0);
            p.update(true,scale,d,550,30,620,1050,1920,1200);
            assertTrue(p.settled(true));
        }
    }

    @Test public void disabledMidFlightDoesNotLeaveAHalfExpandedLayer() {
        sample(true,0,630,60,630,1050);
        sample(true,75,630,60,630,1050);
        p.update(true,0,76_000_000,630,60,630,1050,1920,1200);
        assertTrue(p.settled(true));
        edges(0,0,1920,1200);
        for(float scale:new float[]{0,-1,Float.NaN,Float.POSITIVE_INFINITY}) {
            assertEquals(0,TargetPose.duration(scale));
            assertEquals(1,TargetPose.fraction(0,TargetPose.duration(scale)),0);
        }
    }
}
