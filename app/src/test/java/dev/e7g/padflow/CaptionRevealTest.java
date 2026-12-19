package dev.e7g.padflow;

import java.util.Random;
import org.junit.Test;
import static org.junit.Assert.*;

public class CaptionRevealTest {
    @Test public void gripNeverMovesWhileOpeningOrClosingEvenOnFittedTasks() {
        Random r=new Random(440);
        for (int i=0;i<20000;i++) {
            float d=1+r.nextFloat()*2,zoom=.2f+.8f*r.nextFloat();
            float span=d*(160+r.nextFloat()*600);
            CaptionPlan p=CaptionPlan.fit(span,500*d,d);
            assertNotNull(p);
            CaptionReveal a=new CaptionReveal(p,d,zoom);
            float grip=Math.round(24*d)*.5f;
            a.set(r.nextFloat());
            assertEquals(span/2,(a.x+a.scale*p.width/2)*zoom,.001);
            assertEquals(grip,(a.y+a.scale*(grip-p.top))*zoom,.001);
            assertTrue(a.scale>0 && a.y>0);
            a.set(1);
            assertEquals(p.left,a.x*zoom,.001);
            assertEquals(p.top,a.y*zoom,.001);
            assertEquals(1,a.scale*zoom,.001);
        }
    }

    @Test public void openingAndReversingUseTheSamePoseAndNeverCollapseTheMatrix() {
        CaptionPlan p=CaptionPlan.fit(631,1053,1.75f);
        CaptionReveal a=new CaptionReveal(p,1.75f,1);
        a.set(.47f);
        float x=a.x,y=a.y;
        a.set(.93f); a.set(.47f);
        assertEquals(x,a.x,0); assertEquals(y,a.y,0);
        a.set(-1);
        assertTrue(a.scale>0); assertEquals(0,a.amount,0);
        a.set(2);
        assertEquals(1,a.scale,0); assertEquals(1,a.amount,0);
    }

    @Test public void slopCancelsClickButNotTheIndependentSwipe() {
        CaptionPlan.Press p=new CaptionPlan.Press();
        p.begin(1,155,55,150);
        assertTrue(p.within(1,155,68,14));
        assertFalse(p.within(1,155,72,14));
        assertTrue(p.tracking());
        assertFalse(p.swipe(184,1.75f));
        assertFalse(p.within(1,155,55,14));
        assertFalse(p.swipe(202,1.75f));
        assertTrue(p.swipe(202.25f,1.75f));
        p.cancel();
        assertFalse(p.tracking());
        assertFalse(p.swipe(210,1.75f));
    }

    @Test public void noRetargetAfterMovingAcrossAdjacentChoices() {
        CaptionPlan.Press p=new CaptionPlan.Press();
        p.begin(4,109,40,135);
        assertFalse(p.within(5,111,41,14));
        assertFalse(p.clickable());
        assertTrue(p.tracking());
        assertFalse(p.swipe(40,1.75f));
        assertFalse(p.swipe(Float.NaN,1.75f));
        p.cancel();
        p.begin(5,150,45,140);
        assertTrue(p.within(5,150,45,14));
    }
}
