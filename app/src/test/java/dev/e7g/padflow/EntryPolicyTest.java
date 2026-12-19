package dev.e7g.padflow;

import org.junit.Test;
import static org.junit.Assert.*;

public class EntryPolicyTest {
    @Test public void reboundUsesTheVisibleStretchWithoutJumpOrOvershoot() {
        for (int frames:new int[]{11,16,22,26}) {
            float last=1;
            for(int i=0;i<=frames;i++) {
                float now=EntryPolicy.pullReturn((float)i/frames);
                assertTrue(now>=0 && now<=last);
                if (i==0) assertEquals(1,now,0);
                if (i==frames) assertTrue(last<.001f);
                last=now;
            }
            assertEquals(0,last,0);
        }
        assertEquals(0,EntryPolicy.pullReturn(Float.NaN),0);
        assertEquals(0,EntryPolicy.pullReturn(2),0);
    }
    @Test public void diagonalScrollWinsBeforeListCanRecycleThePressedRow() {
        assertEquals(0,EntryPolicy.sideDirection(13,14,14));
        assertEquals(-1,EntryPolicy.sideDirection(26,20,14));
        assertEquals(-1,EntryPolicy.sideDirection(28,-20,14));
        assertEquals(1,EntryPolicy.sideDirection(29,-20,14));
        assertEquals(-1,EntryPolicy.sideDirection(-15,0,14));
        assertEquals(-1,EntryPolicy.sideDirection(Float.NaN,0,14));
    }
    @Test public void pullDownDoesNotTakeOrdinaryTapsOrHorizontalDismissal() {
        assertEquals(0,EntryPolicy.pullDirection(10,14,14));
        assertEquals(-1,EntryPolicy.pullDirection(-18,16,14));
        assertEquals(-1,EntryPolicy.pullDirection(10,-21,14));
        assertEquals(-1,EntryPolicy.pullDirection(31,31,14));
        assertEquals(1,EntryPolicy.pullDirection(16,31,14));
        assertEquals(-1,EntryPolicy.pullDirection(Float.NaN,15,14));
    }
    @Test public void shortFlingAndLongPullHaveSeparateThresholds() {
        for(float d:new float[]{1,1.75f,2.75f}) {
            assertFalse(EntryPolicy.pullLaunch(50*d,0,d,true));
            assertTrue(EntryPolicy.pullLaunch(51*d,0,d,true));
            assertFalse(EntryPolicy.pullLaunch(51*d,0,d,false));
            assertTrue(EntryPolicy.pullLaunch(61*d,0,d,false));
            assertFalse(EntryPolicy.pullLaunch(15*d,1800,d,false));
            assertFalse(EntryPolicy.pullLaunch(16*d,1000,d,true));
            assertFalse(EntryPolicy.pullLaunch(16*d,-1700,d,true));
            assertTrue(EntryPolicy.pullLaunch(16*d,1001,d,false));
            assertFalse(EntryPolicy.pullLaunch(Float.NaN,1001,d,true));
        }
    }
    @Test public void pullFeedbackResistsThenStopsAtOneThird() {
        float previous=0,delta=1;
        for(int i=1;i<=160;i++){
            float now=EntryPolicy.pullOffset(i,90);
            assertTrue(now>=previous && now-previous<=delta+.0001f);
            delta=now-previous; previous=now;
        }
        assertEquals(30,previous,.001f);
        assertEquals(0,EntryPolicy.pullOffset(-10,90),0);
    }
    @Test public void bannerKeepsItsTopAndBoundsLiveStretch() {
        assertEquals(1,EntryPolicy.rowScale(-10,88,150),0);
        assertEquals(1,EntryPolicy.rowScale(Float.NaN,88,150),0);
        assertEquals(1,EntryPolicy.rowScale(100,88,0),0);
        assertEquals(1.12f,EntryPolicy.rowScale(120,88,80),.0001f);
        assertEquals(1.1f,EntryPolicy.rowScale(90,90,300),.0001f);
    }
    @Test public void previewAndLaunchShareSafeSpanAndPosition() {
        assertEquals(0,EntryPolicy.span(718,610,600));
        assertEquals(590,EntryPolicy.span(718,10,600));
        assertEquals(718,EntryPolicy.span(718,0,1920));
        for (int i=0;i<1920;i++) {
            int span=EntryPolicy.span(888,49,1102);
            int y=EntryPolicy.position(i,span,49,1102);
            assertTrue(y>=49 && y+span<=1102);
        }
        assertEquals(201,EntryPolicy.position(560,718,0,1920));
        assertEquals(171,EntryPolicy.position(615,888,49,1102));
    }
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
