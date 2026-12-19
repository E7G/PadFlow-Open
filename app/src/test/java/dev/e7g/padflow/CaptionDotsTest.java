package dev.e7g.padflow;

import org.junit.Test;
import static org.junit.Assert.*;

public class CaptionDotsTest {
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
