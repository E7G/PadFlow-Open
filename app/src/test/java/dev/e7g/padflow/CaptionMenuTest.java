package dev.e7g.padflow;

import org.junit.Test;
import static org.junit.Assert.*;

public class CaptionMenuTest {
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
