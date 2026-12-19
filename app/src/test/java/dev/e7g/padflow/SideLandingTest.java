package dev.e7g.padflow;

import org.junit.Test;
import static org.junit.Assert.*;

public class SideLandingTest {
    @Test public void reserveRailAndPermitOnlyPeerToSlide() {
        assertEquals(1160,SideLanding.predict(0,1878,718,601,1319,35,1920));
        assertEquals(0,SideLanding.predict(0,1878,718,670,1388,35,1920));
        assertEquals(-1,SideLanding.predict(0,1400,718,370,1088,35,1920));
    }

    @Test public void keepThePeerStillWhenEitherStripFits() {
        assertEquals(0,SideLanding.predict(0,1878,718,737,1183,35,1920));
        assertEquals(1153,SideLanding.predict(0,1878,718,400,1118,35,1920));
        assertEquals(20,SideLanding.predict(20,1480,718,738,1456,35,1920));
        assertEquals(-1,SideLanding.predict(0,1878,718,1202,1920,35,1920));
    }

    @Test public void staleOrIncompatibleHintFallsBackToCenter() {
        long[] hint={200,1,1920,1200,718,888,1160};
        assertEquals(1160,SideLanding.select(hint,250,1,1920,1200,718,888,601,false));
        assertEquals(601,SideLanding.select(hint,199,1,1920,1200,718,888,601,false));
        assertEquals(601,SideLanding.select(hint,8201,1,1920,1200,718,888,601,false));
        assertEquals(601,SideLanding.select(hint,250,3,1920,1200,718,888,601,false));
        assertEquals(601,SideLanding.select(hint,250,1,1920,1200,718,888,601,true));
        assertEquals(601,SideLanding.select(hint,250,1,1920,1200,718,889,601,false));
        hint[6]=Long.MAX_VALUE;
        assertEquals(601,SideLanding.select(hint,250,1,1920,1200,718,888,601,false));
    }
}
