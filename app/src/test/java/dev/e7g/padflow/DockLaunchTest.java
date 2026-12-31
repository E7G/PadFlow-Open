package dev.e7g.padflow;

import org.junit.Test;
import static org.junit.Assert.*;

public class DockLaunchTest {
    private final DockLaunch right=new DockLaunch(73,1,1920,1200,1.75f,601,156,718,888,1,1000);

    @Test public void stagedFaceRequiresEveryEdgeOfTheMeasuredCorner() {
        for (int turn=0;turn<=1;turn++) for (int side=0;side<=1;side++) {
            int sw=turn==0 ? 1200 : 1920, sh=3120-sw, w=turn==0 ? 192 : 224;
            int l=side==0 ? 21 : sw-21-w;
            assertTrue(DockLaunch.stageBounds(side,turn,sw,sh,280,l-2,72,l+w+2,345));
            assertFalse(DockLaunch.stageBounds(1-side,turn,sw,sh,280,l,70,l+w,347));
            assertFalse(DockLaunch.stageBounds(side,turn,sw,sh,280,l,70,l+w+3,347));
            assertFalse(DockLaunch.stageBounds(side,turn,sw,sh,280,l,70,l+w,350));
            assertFalse(DockLaunch.stageBounds(side,turn,sw,sh,280,Float.NaN,70,l+w,347));
            assertFalse(DockLaunch.stageBounds(side,turn,sw,sh,300,l,70,l+w,347));
            assertFalse(DockLaunch.stageBounds(side,turn+2,sw,sh,280,l,70,l+w,347));
            assertFalse(DockLaunch.stageBounds(-1,turn,sw,sh,280,l,70,l+w,347));
        }
    }

    @Test public void fixedCoverRequiresTheExactLandscapeChild() {
        assertTrue(DockLaunch.fixedCover(1,1920,1200,280,224,277));
        assertFalse(DockLaunch.fixedCover(1,1920,1200,280,223,277));
        assertFalse(DockLaunch.fixedCover(1,1920,1200,280,224,278));
        assertFalse(DockLaunch.fixedCover(1,1920,1200,300,224,277));
        assertFalse(DockLaunch.fixedCover(1,1920,1199,280,0,277));
        assertFalse(DockLaunch.fixedCover(3,1920,1200,280,224,277));
        assertFalse(DockLaunch.fixedCover(0,1200,1920,280,224,277));
    }

    @Test public void fixedCoverRequiresTheMeasuredUprightChild() {
        assertTrue(DockLaunch.fixedCover(0,1200,1920,280,192,277));
        assertFalse(DockLaunch.fixedCover(2,1200,1920,280,192,277));
        assertFalse(DockLaunch.fixedCover(0,1200,1920,279,192,277));
        assertFalse(DockLaunch.fixedCover(0,1200,1920,280,191,277));
        assertFalse(DockLaunch.fixedCover(0,1200,1920,280,192,278));
        assertFalse(DockLaunch.fixedCover(0,1201,1920,280,192,277));
        assertFalse(DockLaunch.fixedCover(0,1200,1919,280,192,277));
        assertFalse(DockLaunch.fixedCover(0,1920,1200,280,192,277));
    }

    @Test public void onlyFreshMatchedLandingsReplaceTheStartingWindow() {
        DockLaunch portrait=new DockLaunch(73,1,1200,1920,1.75f,241,443,718,1033,0,1000);
        assertTrue(portrait.replaceSplash(73,0,1200,1920,1,1080,true));
        assertTrue(right.replaceSplash(73,1,1920,1200,1,1000,true));
        assertFalse(right.replaceSplash(73,1,1920,1200,1,1081,true));
        assertFalse(right.replaceSplash(73,1,1920,1200,1,1000,false));
        assertFalse(right.replaceSplash(73,0,1200,1920,1,1000,true));
        assertFalse(right.replaceSplash(74,1,1920,1200,1,1000,true));
        assertFalse(right.replaceSplash(73,1,1920,1200,0,1000,true));
        assertFalse(new DockLaunch(73,1,601,156,718,888,1000)
                .replaceSplash(73,1,1920,1200,1,1000,true));
    }

    @Test public void clearedChildrenOnlyBridgeTheInvisibleHomeCut() {
        String state="com.android.quickstep.task.thumbnail.TaskThumbnailUiState$";
        assertTrue(DockLaunch.keepsTile(state+"SnapshotSplash",true));
        assertTrue(DockLaunch.keepsTile(state+"Uninitialized",false));
        assertFalse(DockLaunch.keepsTile(state+"Uninitialized",true));
        for (String other:new String[]{null,state+"AppLocked",state+"BackgroundOnly",
                state+"LiveTile","other.Uninitialized","other.SnapshotSplash"})
            assertFalse(DockLaunch.keepsTile(other,false));
    }

    @Test public void leftTileMustMatchBothGeometryAndOriginalSide() {
        DockLaunch wide=new DockLaunch(73,0,1920,1200,1.75f,601,156,718,888,1,1000);
        DockLaunch tall=new DockLaunch(73,0,1200,1920,1.75f,241,443,718,1033,0,1000);
        assertTrue(wide.replaceSplash(73,1,1920,1200,0,1030,true));
        assertTrue(tall.coverSlot(73,0,1200,1920,0,1280));
        assertFalse(tall.coverSlot(73,0,1200,1920,1,1080));
        assertFalse(tall.coverSlot(73,0,1200,1920,0,1281));
        assertFalse(wide.coverSlot(73,1,1920,1200,-1,1080));
        assertFalse(wide.coverSlot(73,1,1920,1200,1,1080));
        assertFalse(DockLaunch.coverBounds(0,0,1200,1920,22,70,192,277));
        assertFalse(DockLaunch.coverBounds(0,0,1200,1920,987,70,192,277));
        assertFalse(DockLaunch.coverBounds(2,0,1200,1920,987,70,192,277));
    }

    @Test public void temporaryTargetIsBoundToOneLiveLandscapeSlot() {
        assertTrue(right.coverSlot(73,1,1920,1200,1,1000));
        assertTrue(right.coverSlot(73,1,1920,1200,1,1280));
        assertFalse(right.coverSlot(73,1,1920,1200,1,999));
        assertFalse(right.coverSlot(73,1,1920,1200,1,1281));
        assertFalse(right.coverSlot(74,1,1920,1200,1,1050));
        assertFalse(right.coverSlot(73,3,1920,1200,1,1050));
        assertFalse(right.coverSlot(73,1,1200,1920,1,1050));
        assertFalse(right.coverSlot(73,1,1920,1200,0,1050));
    }

    @Test public void portraitContactRequiresTheCurrentTaskAndUprightRightSlot() {
        DockLaunch a=new DockLaunch(73,1,1200,1920,1.75f,241,443,718,1033,0,1000);
        assertTrue(a.coverSlot(73,0,1200,1920,1,1280));
        assertFalse(a.coverSlot(73,0,1200,1920,1,1281));
        assertFalse(a.coverSlot(74,0,1200,1920,1,1100));
        assertFalse(a.coverSlot(73,0,1200,1920,0,1100));
        assertFalse(a.coverSlot(73,2,1200,1920,1,1100));
        assertFalse(a.coverSlot(73,1,1920,1200,1,1100));
        assertFalse(new DockLaunch(73,1,1200,1920,2,241,443,718,1033,0,1000)
                .coverSlot(73,0,1200,1920,1,1100));
    }

    @Test public void bothOwnersMustStillMatchTheSameVisibleCrop() {
        assertTrue(DockLaunch.coverBounds(1,0,1200,1920,987,70,192,277));
        assertFalse(DockLaunch.coverBounds(1,0,1200,1920,987,70,224,277));
        assertFalse(DockLaunch.coverBounds(1,0,1200,1920,987,70,192,276));
        assertFalse(DockLaunch.coverBounds(1,0,1200,1920,21,70,192,277));
        assertFalse(DockLaunch.coverBounds(1,2,1200,1920,987,70,192,277));
        assertFalse(DockLaunch.coverBounds(1,0,1200,1921,987,70,192,277));
        assertFalse(DockLaunch.coverBounds(1,3,1920,1200,1675,70,224,277));
    }

    @Test public void neverReuseCoverForAnotherPathOrGeometry() {
        for (DockLaunch launch:new DockLaunch[]{
                new DockLaunch(73,0,1920,1200,1.75f,601,156,718,888,1,1000),
                new DockLaunch(73,1,1920,1200,1.75f,601,156,718,888,3,1000),
                new DockLaunch(73,1,1920,1200,2f,601,156,718,888,1,1000),
                new DockLaunch(73,1,601,156,718,888,1000),
                new DockLaunch(73,-1,1920,1200,1.75f,601,156,718,888,1,1000)})
            assertFalse(launch.coverSlot(73,1,1920,1200,1,1050));
    }

    @Test public void croppedCoverAcceptsOnlyItsOwnCornerAndOrientation() {
        for (int[] wh:new int[][]{{1920,1200},{1200,1920}}) {
            int w=DockCrop.taskWidth(wh[0],1.75f),h=DockCrop.taskHeight(wh[1],1.75f);
            for (int side=0;side<2;side++) {
                DockLaunch a=new DockLaunch(8,side,wh[0],wh[1],1.75f,0,0,w,h,1,10);
                float x=a.toX,y=a.toY,r=x+w*a.toScale,b=y+h*a.toScale;
                assertTrue(a.covers(8,1,250,x+1,y,r-1,b+2));
                assertFalse(a.covers(8,1,10,wh[0]-r,y,wh[0]-x,b));
                assertFalse(a.covers(8,3,10,x,y,r,b));
                assertFalse(a.covers(7,1,10,x,y,r,b));
                assertFalse(a.covers(8,1,9,x,y,r,b));
                assertFalse(a.covers(8,1,251,x,y,r,b));
                assertFalse(a.covers(8,1,10,x,y,r+3,b));
                assertFalse(a.covers(8,1,10,x,y,r,Float.NaN));
            }
        }
    }

    @Test public void coverCannotAttachToOtherEntryPaths() {
        CardOrigin drag=CardOrigin.capture(1920,1200,1,760,320,1110,830);
        for (DockLaunch a:new DockLaunch[]{new DockLaunch(73,1,601,156,718,888,1000),
                new DockLaunch(73,1,601,156,718,888,1000,null,true),
                DockLaunch.plan(73,1,1920,1200,1.75f,601,156,718,888,1,1000,drag),
                DockLaunch.plan(73,-1,1920,1200,1.75f,601,156,718,888,1,1000,drag)})
            assertFalse(a.covers(73,1,1010,a.toX,a.toY,a.toX+718*a.toScale,a.toY+888*a.toScale));
    }

    @Test public void coveredClockRequiresTheSameRecentSwipe() {
        for (int side=0;side<=1;side++) for (int turn=0;turn<=1;turn++) {
            int w=turn==0 ? 1200 : 1920,h=turn==0 ? 1920 : 1200;
            DockLaunch a=new DockLaunch(73,side,w,h,1.75f,0,0,718,888,turn,1000);
            DockLaunch b=new DockLaunch(73,side,w,h,1.75f,0,0,718,888,turn,1000);
            assertEquals(64,a.coveredDuration(a,300,100,59.94f,1,1320));
            assertEquals(100,a.coveredDuration(b,300,100,60,1,1200));
            assertEquals(100,a.coveredDuration(null,300,100,60,1,1200));
            assertEquals(100,a.coveredDuration(a,300,100,60,1,999));
            assertEquals(100,a.coveredDuration(a,300,100,60,1,1321));
        }
    }

    @Test public void preserveOtherAnimationsAndClocks() {
        for (float hz:new float[]{0,50,90,120,Float.NaN})
            assertEquals(100,right.coveredDuration(right,300,100,hz,1,1100));
        for (float scale:new float[]{0,.5f,1.5f,Float.NaN})
            assertEquals(100,right.coveredDuration(right,300,100,60,scale,1100));
        assertEquals(100,right.coveredDuration(right,200,100,60,1,1100));
        assertEquals(80,right.coveredDuration(right,300,80,60,1,1100));
        CardOrigin drag=CardOrigin.capture(1920,1200,1,760,320,1110,830);
        for (DockLaunch a:new DockLaunch[]{new DockLaunch(73,1,601,156,718,888,1000),
                new DockLaunch(73,1,601,156,718,888,1000,null,true),
                DockLaunch.plan(73,1,1920,1200,1.75f,601,156,718,888,1,1000,drag),
                DockLaunch.plan(73,-1,1920,1200,1.75f,601,156,718,888,1,1000,drag)})
            assertEquals(100,a.coveredDuration(a,300,100,60,1,1100));
    }

    @Test public void onlyExactPairedPullCanFinishAlphaBeforeTheCoverExits() {
        DockLaunch pull=new DockLaunch(73,1,601,156,718,888,1000,null,true);
        assertEquals(88,pull.fadeDuration(300,100,1));
        assertEquals(100,pull.boundsDuration(300,100));
        for (float scale:new float[]{0,.5f,1.5f,Float.NaN})
            assertEquals(100,pull.fadeDuration(300,100,scale));
        assertEquals(100,pull.fadeDuration(200,100,1));
        assertEquals(120,pull.fadeDuration(300,120,1));
        assertEquals(100,right.fadeDuration(300,100,1));
        assertEquals(100,new DockLaunch(73,1,601,156,718,888,1000).fadeDuration(300,100,1));
        EntryPolicy.Reveal reveal=new EntryPolicy.Reveal();
        reveal.phase(120,true,true);
        EntryPolicy.Exit exit=new EntryPolicy.Exit();
        exit.confirm();
        assertFalse(exit.take(reveal.sample(120+pull.fadeDuration(300,100,1))));
        assertTrue(exit.take(reveal.sample(212)));
        assertTrue(EntryPolicy.Reveal.DEADLINE+16<SideArrival.PULL_WAIT_MS);
    }

    @Test public void stationaryGeometryEndsWithItsOwnFadeOnly() {
        assertEquals(100,right.boundsDuration(300,100));
        assertEquals(300,right.boundsDuration(300,0));
        assertEquals(300,right.boundsDuration(300,120));
        assertEquals(200,right.boundsDuration(200,100));
        assertEquals(80,right.boundsDuration(80,100));
    }

    @Test public void aDraggedCardRetainsTheWholeSpringEvenForACorner() {
        CardOrigin source=CardOrigin.capture(1920,1200,1,760,320,1110,830);
        for(int side=-1;side<=1;side++){
            DockLaunch a=DockLaunch.plan(73,side,1920,1200,1.75f,601,156,718,888,1,1000,source);
            assertNotNull(a);
            assertTrue(a.fromCard);
            assertEquals(300,a.boundsDuration(300,100));
        }
    }

    @Test public void workerCannotStartLateButRemoteAnimationMayFollow() {
        assertFalse(right.fresh(999));
        assertTrue(right.fresh(1030));
        assertFalse(right.fresh(1090));
        assertTrue(right.matches(73,1,601,156,718,888,1090));
    }

    @Test public void rejectsStaleAndDifferentTargets() {
        assertTrue(right.matches(73,1,601,156,718,888,1450));
        assertFalse(right.matches(73,1,601,156,718,888,999));
        assertFalse(right.matches(73,1,601,156,718,888,1901));
        assertFalse(right.matches(77,1,601,156,718,888,1450));
        assertFalse(right.matches(73,3,601,156,718,888,1450));
        assertFalse(right.matches(73,1,602,156,718,888,1450));
        assertFalse(right.matches(73,1,601,156,717,888,1450));
    }
    @Test public void sameEdgeOnEveryRemoteFrame() {
        for (int i=0;i<=100;i++) {
            float t=i/100f;
            float x=right.fromX*(1-t)+right.toX*t;
            float s=right.fromScale*(1-t)+right.toScale*t;
            assertEquals(1899,x+s*718,.01);
            assertTrue(x>1650 && s<.33f);
        }
    }
    @Test public void landingAgreesWithShellSlotInBothOrientations() {
        for (int side=0;side<2;side++) for (boolean portrait:new boolean[]{false,true}) {
            int sw=portrait?1200:1920,sh=portrait?1920:1200,h=portrait?1033:888;
            int x=(sw-718)/2,y=(sh-h)/2;
            DockLaunch a=new DockLaunch(73,side,sw,sh,1.75f,x,y,718,h,portrait?0:1,1000);
            Motion m=new Motion(1.75f,new EdgeSlots());
            m.sync(0,49,sw,sh-98,718,h,x,y,sw,sh);
            assertTrue(m.reserveCorner(side));
            assertEquals(m.projectedX,a.toX,.01);
            assertEquals(m.projectedY,a.toY,.01);
            assertEquals(m.projectedScale,a.toScale,.0001);
        }
    }
}
