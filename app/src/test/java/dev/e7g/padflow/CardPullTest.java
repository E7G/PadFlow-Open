package dev.e7g.padflow;

import org.junit.Test;
import java.util.Random;
import static org.junit.Assert.*;

public final class CardPullTest {
    private final CardPull model=new CardPull();

    @Test public void portraitOffCenterAnchorFollowsRawFinger() {
        model.begin(1200,1920,1.75f,570,722,-237,306);
        model.move(945,1378,375,656);
        assertTrue(model.inside);
        assertEquals(.62f,model.scale,.00001f);
        assertEquals(945,570+237+model.tx-237*model.scale,.001);
        assertEquals(1378,722-306+model.ty+306*model.scale,.001);
    }

    @Test public void exactEntryAndExitForTabletFreeformBand() {
        model.begin(1200,1920,1.75f,600,960,0,0);
        assertEquals(53,model.edge); assertEquals(180,model.top);
        model.move(53,180,-547,-780); assertTrue(model.inside);
        model.move(52,180,-548,-780); assertFalse(model.inside);
        model.move(1146,1919,546,959); assertTrue(model.inside);
        model.move(1147,1919,547,959); assertFalse(model.inside);
        model.move(600,179,0,-781); assertFalse(model.inside);
        model.move(600,1920,0,960); assertFalse(model.inside);
    }

    @Test public void miniHintsStayAboveTheNormalBand() {
        model.begin(1920,1200,1.75f,880,680,300,60);
        model.move(20,70,-860,-610);
        assertTrue(model.inside); assertEquals(0,model.corner);
        model.move(1880,55,1000,-625);
        assertTrue(model.inside); assertEquals(1,model.corner);
        model.move(1880,113,1000,-567);
        assertFalse(model.inside); assertEquals(-1,model.corner);
        model.move(950,52,70,-628);
        assertFalse(model.inside); assertEquals(-1,model.corner);
        model.move(130,120,-750,-560);
        assertTrue(model.inside); assertEquals(-1,model.corner);
    }

    @Test public void noLaunchOnHoldOrDriftingBack() {
        model.begin(1920,1200,1.75f,410,366,100,-160);
        model.move(410,366,0,0); assertFalse(model.inside);
        model.move(493,366,83,0); assertFalse(model.inside);
        model.move(494,366,84,0); assertTrue(model.inside);
        model.move(410,366,0,0);
        assertFalse(model.inside);
        assertEquals(1,model.scale,0); assertEquals(0,model.tx,0); assertEquals(0,model.ty,0);
    }

    @Test public void invalidSampleCannotCommitOrCorruptPose() {
        model.begin(1200,1920,1.75f,100,475,32,85);
        model.move(600,960,500,485);
        assertTrue(model.inside);
        float tx=model.tx;
        model.move(600,960,Float.NaN,485);
        assertFalse(model.inside); assertEquals(tx,model.tx,0);
        model.move(600,Float.POSITIVE_INFINITY,0,0);
        assertFalse(model.inside); assertEquals(tx,model.tx,0);
    }

    @Test public void reboundCardClearsOldDropAndGeometry() {
        model.begin(1200,1920,1.75f,100,475,32,85);
        model.move(600,960,500,485);
        model.begin(1920,1200,1.75f,1200,810,-82,-240);
        assertFalse(model.inside);
        assertEquals(84,model.edge); assertEquals(113,model.top);
        assertEquals(1,model.scale,0);
        assertEquals(0,model.tx,0); assertEquals(0,model.ty,0);
    }

    @Test public void anchorInvariantAcrossScaledAndRotatedParents() {
        Random r=new Random(124);
        for (int i=0;i<30000;i++) {
            float ax=r.nextFloat()*1500-750,ay=r.nextFloat()*1500-750;
            float dx=r.nextFloat()*2100-1050,dy=r.nextFloat()*2100-1050;
            float zoom=.4f+r.nextFloat()*1.1f;
            // Invert the parent transform on the raw delta, not the original tap.
            boolean rotated=(i&1)==0;
            float px=(rotated?dy:dx)/zoom,py=(rotated?-dx:dy)/zoom;
            model.begin(1920,1200,1.75f,960,600,ax,ay);
            model.move(960+dx,600+dy,px,py);
            float ux=(model.tx+model.scale*ax-ax)*zoom;
            float uy=(model.ty+model.scale*ay-ay)*zoom;
            assertEquals(dx,rotated?-uy:ux,.001);
            assertEquals(dy,rotated?ux:uy,.001);
            assertTrue(model.scale>=.62f && model.scale<=1);
        }
    }
}
