package dev.e7g.padflow;

import org.junit.Test;
import static org.junit.Assert.*;

public class EntryPolicyTest {
    @Test public void sidebarPullCanWithdrawAndNeverLandsBeyondInsets() {
        assertTrue(EntryPolicy.drop(112,112,480,610));
        assertFalse(EntryPolicy.drop(111,112,480,610));
        assertFalse(EntryPolicy.drop(440,112,Float.NaN,610));
        assertEquals(121,EntryPolicy.position(480,718,0,1920));
        assertEquals(49,EntryPolicy.position(1,888,49,1102));
        assertEquals(214,EntryPolicy.position(1150,888,49,1102));
    }
    @Test public void onlyLocalSameCreatorActivityWithExplicitUserAction() {
        for (int flags=0;flags<64;flags++)
            assertEquals(flags==63,EntryPolicy.notification((flags&1)!=0,42,(flags&2)!=0?42:99,
                    (flags&4)!=0,(flags&8)==0,(flags&16)==0,(flags&32)!=0));
        assertFalse(EntryPolicy.notification(true,-1,-1,true,false,false,true));
    }
    @Test public void tapsAndInwardPullsButNotBackwardsOrVerticalDrags() {
        assertTrue(EntryPolicy.openEdge(3,2,1.75f,14,93));
        assertTrue(EntryPolicy.openEdge(-80,20,1.75f,14,450));
        assertFalse(EntryPolicy.openEdge(-80,70,1.75f,14,450));
        assertFalse(EntryPolicy.openEdge(70,0,1.75f,14,300));
        assertFalse(EntryPolicy.openEdge(0,0,1.75f,14,510));
        assertFalse(EntryPolicy.openEdge(Float.NaN,0,1.75f,14,30));
    }
    @Test public void handleFitsBothOrientations() {
        for (int h:new int[]{1200,1920}) {
            int y=EntryPolicy.edgeY(h,130);
            assertEquals(h*.36,y+65,.51);
            assertTrue(y>0 && y+130<h);
        }
    }
}
