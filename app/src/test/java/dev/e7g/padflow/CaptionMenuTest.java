package dev.e7g.padflow;

import org.junit.Test;
import static org.junit.Assert.*;

public class CaptionMenuTest {
    @Test public void tapsDuringCollapseCanReopenTheMenu() {
        assertEquals(-1L,CaptionMenu.consumedDown(true,12345678901L));
        assertEquals(-1L,CaptionMenu.consumedDown(true,-1));
    }

    @Test public void dismissingAnOpenMenuStillConsumesOnlyTheSameDown() {
        long down=12345678901L;
        assertEquals(down,CaptionMenu.consumedDown(false,down));
        assertNotEquals(down+1,CaptionMenu.consumedDown(false,down));
        assertEquals(-1L,CaptionMenu.consumedDown(false,-1));
    }

    @Test public void acceptsQuickSettlingTap() {
        assertTrue(CaptionMenu.inputReady(.10f));
        assertTrue(CaptionMenu.inputReady(.45f));
        assertTrue(CaptionMenu.inputReady(1f));
    }

    @Test public void rejectsInvalidOrTooEarlyReveal() {
        assertFalse(CaptionMenu.inputReady(Float.NaN));
        assertFalse(CaptionMenu.inputReady(Float.POSITIVE_INFINITY));
        assertFalse(CaptionMenu.inputReady(.09f));
        assertFalse(CaptionMenu.inputReady(0f));
    }
}
