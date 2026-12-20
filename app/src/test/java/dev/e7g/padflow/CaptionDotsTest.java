package dev.e7g.padflow;

import org.junit.Test;
import static org.junit.Assert.*;

public class CaptionDotsTest {
    @Test public void focusUsesFourUniquePulsesAndAlwaysLands() {
        CaptionDots.Fade f=new CaptionDots.Fade();
        f.reset(77);
        f.aim(166,100,1);
        f.step(99);
        for (int i=1;i<=3;i++) {
            f.step(i*25_000_000L+100);
            f.step(i*25_000_000L+100);
            assertEquals(77,f.value());
        }
        f.step(100_000_100L);
        assertEquals(140,f.value());
        f.aim(166,120_000_100L,1);
        f.step(200_000_100L);
        assertEquals(166,f.value());
        assertFalse(f.moving());
    }

    @Test public void reversalStartsAtTheLastPublishedAlpha() {
        CaptionDots.Fade f=new CaptionDots.Fade();
        f.reset(166);
        f.aim(77,0,1);
        for (int i=1;i<=5;i++) f.step(20_000_000L*i);
        int a=f.value();
        assertTrue(a>77 && a<166);
        f.aim(166,110_000_000L,1);
        f.step(130_000_000L);
        assertEquals(a,f.value());
        f.step(310_000_000L);
        assertEquals(166,f.value());
        assertFalse(f.moving());
    }

    @Test public void pressOverridesAnInFlightFadeAndVisibilityStillWins() {
        CaptionDots.Fade f=new CaptionDots.Fade();
        f.reset(166);
        f.aim(77,0,1);
        f.aim(255,30_000_000L,1);
        assertFalse(f.moving());
        assertEquals(255,f.value());
        assertEquals(0f,f.opacity(0),0f);
        assertEquals(.5f,f.opacity(.5f),0f);
        f.aim(77,100_000_000L,.5f);
        f.step(200_000_000L);
        assertEquals(77,f.value());
        assertEquals(77f/510,f.opacity(.5f),.000001f);
    }

    @Test public void resetAndDisabledAnimationsLeaveNoFade() {
        CaptionDots.Fade f=new CaptionDots.Fade();
        for (float scale:new float[]{0,-1,Float.NaN,Float.POSITIVE_INFINITY}) {
            f.reset(77);
            f.aim(166,0,scale);
            assertFalse(f.moving());
            assertEquals(166,f.value());
        }
        f.aim(77,0,1);
        f.reset(255);
        f.step(900_000_000L);
        assertEquals(255,f.value());
        assertFalse(f.moving());
    }

    @Test public void lowAndHighRefreshRatesCannotExtendTheTail() {
        for (int hz:new int[]{30,60,90,120,144}) {
            CaptionDots.Fade f=new CaptionDots.Fade();
            f.reset(77);
            f.aim(166,0,1);
            int changes=0;
            for (int i=1;i<=Math.ceil(.2*hz);i++) {
                int old=f.value();
                f.step(Math.round(i*1_000_000_000d/hz));
                assertTrue(f.value()>=old && f.value()<=166);
                if (f.value()!=old) changes++;
            }
            assertFalse(f.moving());
            assertTrue(changes>=2 && changes<=Math.ceil(.2*hz/4));
        }
    }

    @Test public void integerRadiusMatchesDimensionPixelSize() {
        assertEquals(1,CaptionDots.radius(.5f));
        assertEquals(2,CaptionDots.radius(1));
        assertEquals(4,CaptionDots.radius(1.75f));
        assertEquals(5,CaptionDots.radius(2.25f));
    }

    @Test public void onlyOpaqueBackgroundsWinOverNightPolicy() {
        assertEquals(0xff010203,CaptionDots.backdrop(0xff010203,0xffffffff,false));
        assertEquals(0xffaabbcc,CaptionDots.backdrop(0x40000000,0xffaabbcc,true));
        assertEquals(0xff000000,CaptionDots.backdrop(0x00ffffff,0,true));
        assertEquals(0xffffffff,CaptionDots.backdrop(0,0xfe000000,false));
    }

    @Test public void inactiveWindowStaysVisibleAndCanHighlight() {
        assertEquals(166,CaptionDots.alpha(true,false));
        assertEquals(77,CaptionDots.alpha(false,false));
        assertEquals(255,CaptionDots.alpha(false,true));
        assertEquals(255,CaptionDots.alpha(true,true));
    }
}
