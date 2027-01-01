package dev.e7g.padflow;

import java.util.Random;
import dev.e7g.padflow.SwipeLift.Preview.Step;
import org.junit.Test;
import static org.junit.Assert.*;

public class SwipeLiftTest {
    // Match the real band crossing. Starting at the middle of the band
    // would hide the horizontal displacement already spent before attach.
    private SwipeLift portraitStroke(int start,int x,int y,boolean early) {
        return portraitStroke(start,x,y,early,180);
    }

    private SwipeLift portraitStroke(int start,int x,int y,boolean early,int arrival) {
        SwipeLift.Approach a=new SwipeLift.Approach();
        a.start(start,1915);
        if (early) a.sample(start+(x-start)*240f/(1915-y),1675,1200,1920,1.75f,74);
        assertTrue(a.sample(x,y,1200,1920,1.75f,arrival-4));
        SwipeLift s=new SwipeLift();
        assertTrue(s.begin(42,1200,1920,1.75f,a.x,a.y));
        s.reachable(start,0);
        s.project(42,0,0,1200,1920,arrival-4);
        s.move(x,y,arrival);
        return s;
    }

    @Test public void uprightPreviewOnlyBorrowsAnApproachingProjectedFrame() {
        for (int direction:new int[]{-1,1}) {
            SwipeLift s=portraitStroke(600,600+direction*245,1337,true,159);
            assertEquals(-1,s.corner);
            assertEquals(0,s.nearGridUntil(0,160));
            assertTrue(s.project(42,0,0,1200,1920,160));
            assertEquals(0,s.nearGridUntil(1,161));
            assertEquals(207,s.nearGridUntil(0,161));
            assertEquals(-1,s.pauseDue());
            assertFalse(s.ready(201));
            assertEquals(0,s.nearGridUntil(0,207));
            s.move(600+direction*269,1280,210);
            assertEquals(0,s.carryGridUntil(0,210));
        }
    }

    @Test public void uprightPreviewPromotesWithoutAOneFrameGridAtTheFractionalLatch() {
        for (int direction:new int[]{-1,1}) {
            int side=direction<0 ? 0 : 1;
            SwipeLift s=portraitStroke(600,600+direction*245,1337,true,159);
            assertTrue(s.project(42,0,0,1200,1920,160));
            assertEquals(207,s.nearGridUntil(0,161));
            s.move(600+direction*257,1308,168);
            assertEquals(-1,s.corner); // no earlier pickup or pause
            assertEquals(207,s.carryGridUntil(0,169));
            assertTrue(s.project(42,0,0,1200,1920,170));
            assertEquals(0,s.carryGridUntil(0,171));
            assertEquals(207,s.nearGridUntil(0,171));
            assertFalse(s.cutOverview(42,0,side,-1));
            assertFalse(s.ready(171));
            s.move(600+direction*269,1280,176);
            assertEquals(side,s.corner);
            assertTrue(s.project(42,0,0,1200,1920,177));
            assertTrue(s.cutOverview(42,0,side,-1));
            s.move(600+direction*240,1345,180);
            assertEquals(-1,s.corner);
            assertFalse(s.cutOverview(42,0,side,side));
            assertEquals(0,s.carryGridUntil(0,181));
        }
    }

    @Test public void uprightPreviewRelinquishesOnRetreatOrLostWrite() {
        for (int n=0;n<5;n++) {
            SwipeLift s=portraitStroke(600,845,1337,true,159);
            assertTrue(s.project(42,0,0,1200,1920,160));
            assertEquals(207,s.nearGridUntil(0,161));
            if (n==0) s.rejectWrite();
            if (n==1) s.move(825,1390,175);
            if (n==2) s.clear();
            if (n==3) s.move(331,1280,175);
            if (n==4) s.move(869,1280,175);
            assertEquals(0,s.nearGridUntil(0,179));
            assertEquals(n==4 ? 207 : 0,s.carryGridUntil(0,179));
            if (n==4) {
                assertTrue(s.project(42,0,0,1200,1920,180));
                assertEquals(0,s.carryGridUntil(0,181));
                assertTrue(s.cutOverview(42,0,1,-1));
            }
        }
        for (int[] p:new int[][]{{600,1280,180},{845,1440,159},{845,1337,360}}) {
            SwipeLift s=portraitStroke(600,p[0],p[1],true,p[2]);
            s.project(42,0,0,1200,1920,p[2]+1);
            assertEquals(0,s.nearGridUntil(0,p[2]+2));
        }
    }

    @Test public void directCutRequiresTheSameProjectedDiagonalEvenOnSlowEntry() {
        for (int x:new int[]{331,869}) for (int at:new int[]{180,390}) {
            SwipeLift s=portraitStroke(600,x,1280,true,at);
            int side=s.corner;
            assertFalse(s.cutOverview(42,0,side,-1));
            assertTrue(s.project(42,0,0,1200,1920,at+10));
            if (at>320) assertFalse(s.previewGrid(0));
            assertTrue(s.cutOverview(42,0,side,-1));
            assertFalse(s.cutOverview(42,0,1-side,-1));
            assertFalse(s.cutOverview(43,0,side,-1));
            assertFalse(s.cutOverview(42,1,side,-1));
            assertFalse(s.ready(at+90));
            s.move(600,1280,at+110);
            assertFalse(s.cutOverview(42,0,side,side));
        }
    }

    @Test public void directCutDoesNotExposeTheGridBetweenReleaseAndDestination() {
        for (boolean accepted:new boolean[]{false,true}) {
            SwipeLift s=portraitStroke(600,869,1280,false);
            s.pause(true);
            assertTrue(s.project(42,0,0,1200,1920,201));
            assertTrue(s.cutOverview(42,0,1,-1));
            s.releaseAt(869,1280,300,false,false);
            assertFalse(s.cutOverview(42,0,1,-1));
            assertTrue(s.cutOverview(42,0,1,1));
            s.destination(accepted);
            assertEquals(accepted,s.cutOverview(42,0,1,1));
            s.clear();
            assertFalse(s.cutOverview(42,0,1,1));
        }
    }

    @Test public void earlyUprightTileCanQuietPeersAtDrawWithoutAnotherMove() {
        for (int x:new int[]{331,869}) for (int arrival:new int[]{100,121,125,139}) {
            SwipeLift s=portraitStroke(600,x,1280,true,arrival);
            long due=s.pauseDue();
            assertFalse(s.previewGrid(0,-1,150));
            assertTrue(s.project(42,0,0,1200,1920,arrival));
            assertFalse(s.previewGrid(0,-1,139));
            assertTrue(s.previewGrid(0,-1,140));
            assertFalse(s.previewGrid(1,-1,150));
            assertFalse(s.previewGrid(0,-1,321));
            assertTrue(s.previewGrid(0,s.corner,321));
            assertEquals(due,s.pauseDue());
            assertFalse(s.ready(220));
            s.releaseAt(x,1280,260,false,false);
            assertEquals(-1,s.corner);
            assertFalse(s.previewGrid(0,-1,261));
        }
    }

    @Test public void earlyUprightPreviewStillNeedsALiveCompactGrip() {
        for (int x:new int[]{331,869}) {
            SwipeLift fast=portraitStroke(600,x,1280,true,99);
            assertTrue(fast.project(42,0,0,1200,1920,141));
            assertFalse(fast.previewGrid(0,-1,150));
            for (int i=0;i<4;i++) {
                SwipeLift s=portraitStroke(600,x,1280,true,121);
                int side=s.corner;
                assertTrue(s.project(42,0,0,1200,1920,132));
                assertTrue(s.previewGrid(0,-1,145));
                switch (i) {
                    case 0 -> s.move(600,1280,148);
                    case 1 -> s.rejectWrite();
                    case 2 -> { s.pause(true); s.pause(false); }
                    case 3 -> s.clear();
                }
                assertFalse(s.previewGrid(0,side,153));
            }
        }
    }

    @Test public void leftHostCreditNeedsTheRealSettleAndDoesNotEnableProjection() {
        for (int x:new int[]{331,869}) {
            SwipeLift s=portraitStroke(600,x,1280,true);
            s.pause(true);
            s.releaseAt(x,1280,292,false,false);
            s.destination(true);
            assertFalse(s.settledLeft(42,0));
            assertTrue(s.settle(42,true,420));
            assertFalse(s.settledLeft(43,0));
            assertFalse(s.settledLeft(42,2));
            assertEquals(x==331,s.settledLeft(42,0));
            assertFalse(s.reachClock());
            assertEquals(x==331?0:1,s.take(42,true,421));
            assertEquals(x==331,s.settledLeft(42,0));
            s.clear();
            assertFalse(s.settledLeft(42,0));
        }
    }

    @Test public void portraitDiagonalCreditsTravelBeforeTheBandInBothDirections() {
        for (int dx:new int[]{-269,269}) for (int y:new int[]{980,1280})
            for (boolean early:new boolean[]{true,false}) {
                int x=600+dx;
                SwipeLift s=portraitStroke(600,x,y,early);
                assertEquals(dx<0?0:1,s.corner);
                assertEquals(dx<0,s.leftTarget());
                assertTrue(s.waitForLanding());
                assertEquals(244,s.pauseDue());
                assertTrue(s.canAskPause(244));
                assertFalse(s.ready(270));
                s.pause(true);
                assertTrue(s.ready(270));
                s.releaseAt(x,y,292,false,false);
                assertEquals(118,s.landingMs());
                assertEquals(dx<0?0:1,s.corner);
                s.destination(true);
                assertTrue(s.canBridge(42));
                assertEquals(-1,s.take(42,true,300));
                assertTrue(s.settle(42,true,420));
                assertEquals(dx<0?0:1,s.take(42,true,421));
                assertEquals(-1,s.take(42,true,422));
            }
    }

    @Test public void uprightPreviewRequiresAPaintedColumnWithoutAdvancingPause() {
        for (boolean early:new boolean[]{false,true}) for (int x:new int[]{331,869}) {
            SwipeLift s=portraitStroke(600,x,1280,early);
            assertFalse(s.previewGrid(0));
            assertTrue(s.project(42,0,0,1200,1920,194));
            assertTrue(s.previewGrid(0));
            for (int turn:new int[]{-1,1,2,3}) assertFalse(s.previewGrid(turn));
            assertEquals(.06f,s.peerAlpha(false,0,false),.001f);
            assertFalse(s.quietChrome(false));
            assertEquals(244,s.pauseDue());
            assertEquals(244,s.promptDue(0));
            assertFalse(s.ready(285));
            s.releaseAt(x,1280,292,false,false);
            assertFalse(s.previewGrid(0));
            assertEquals(-1,s.corner);
        }
    }

    @Test public void uprightPreviewReleasesOnLostGripAndNeverReplacesConfirmation() {
        for (int x:new int[]{331,869}) for (int action=0;action<7;action++) {
            SwipeLift s=portraitStroke(600,x,1280,true);
            assertTrue(s.project(42,0,0,1200,1920,201));
            assertTrue(s.previewGrid(0));
            int side=s.corner;
            switch (action) {
                case 0 -> s.move(600,1280,215);
                case 1 -> s.move(x,1440,215);
                case 2 -> s.rejectWrite();
                case 3 -> { s.pause(true); s.pause(false); }
                case 4 -> assertFalse(s.project(43,0,0,1200,1920,215));
                case 5 -> s.clear();
                case 6 -> {
                    s.pause(true);
                    assertTrue(s.ready(265));
                    assertEquals(0,s.peerAlpha(true,0,false),0);
                    s.releaseAt(x,1280,292,false,false);
                    assertEquals(side,s.corner);
                }
            }
            assertFalse(s.previewGrid(0,side));
        }
    }

    @Test public void uprightPreviewStaysOutOfPagingAndLateOverview() {
        for (int x:new int[]{331,869}) {
            for (int[] point:new int[][]{{600,1280},{x,1440},{x,1370}}) {
                SwipeLift s=portraitStroke(600,point[0],point[1],false);
                s.project(42,0,0,1200,1920,201);
                assertFalse(s.previewGrid(0));
            }
            SwipeLift s=portraitStroke(600,x,1280,true);
            s.move(600,1280,205);
            s.move(x,1280,350);
            assertTrue(s.project(42,0,0,1200,1920,365));
            assertFalse(s.previewGrid(0));
        }
    }

    @Test public void portraitReachCannotReplacePauseOrCommitAfterRetreat() {
        for (int dx:new int[]{-269,269}) {
            SwipeLift s=portraitStroke(600,600+dx,1280,false);
            assertTrue(s.corner>=0);
            s.releaseAt(600+dx,1280,292,false,false);
            assertEquals(-1,s.corner);
            for (int y:new int[]{950,1280,1440}) {
                s=portraitStroke(600,600+dx,1280,false);
                s.pause(true);
                int x=y==1440?600+dx:600;
                s.move(x,y,291);
                assertEquals(-1,s.corner);
                assertFalse(s.fadePeers());
                s.releaseAt(x,y,320,false,false);
                assertEquals(-1,s.corner);
            }
        }
    }

    @Test public void portraitRequiresRiseAndAnOutwardStrokeNotJustSidePosition() {
        for (int[] a:new int[][]{{600,600,980},{600,869,1440},{600,815,1220},
                {600,385,1220},{810,869,980},{980,869,980},{350,330,1280}}) {
            SwipeLift s=portraitStroke(a[0],a[1],a[2],false);
            assertEquals(-1,s.corner);
            assertEquals(-1,s.pauseDue());
        }
    }

    @Test public void peersFadeBeforeConfirmationButNeverGrantTheDrop() {
        SwipeLift s=portraitStroke(600,869,1370,false);
        float near=s.peerAlpha(false);
        assertTrue(near<1 && near>.06f);
        s.move(869,1280,210);
        assertEquals(.06f,s.peerAlpha(false),.001f);
        assertFalse(s.ready(320));
        s.releaseAt(869,1280,320,false,false);
        assertEquals(-1,s.corner);
        assertEquals(1f,s.peerAlpha(true),0);
    }

    @Test public void peerDepthOnlyTracksApproachNotConfirmation() {
        float previous=1;
        for (int i=0;i<=100;i++) {
            float alpha=1-i/100f;
            float scale=SwipeLift.peerScale(alpha);
            assertTrue(scale<=previous && scale>=.86f);
            previous=scale;
        }
        assertEquals(.86f,SwipeLift.peerScale(.06f),.00001f);
        assertEquals(.86f,SwipeLift.peerScale(.015f),.00001f);
        for (float a:new float[]{1,1.1f,-.1f,Float.NaN,Float.NEGATIVE_INFINITY})
            assertEquals(1,SwipeLift.peerScale(a),0);
    }

    @Test public void fadeMovesEarlierWithoutSkippingConfirmation() {
        float last=1;
        for (int i=1;i<=200;i++) {
            float p=i/200f;
            float alpha=SwipeLift.approachAlpha(p);
            assertTrue(alpha<last && alpha>=.06f);
            assertTrue(alpha<1-.84f*p);
            last=alpha;
        }
        assertEquals(.4125f,SwipeLift.approachAlpha(.5f),.00001f);
        assertEquals(1,SwipeLift.approachAlpha(Float.NaN),0);
        assertEquals(1,SwipeLift.approachAlpha(-1),0);
    }

    @Test public void readyAndHiddenSkipRedundantMatrixWritesButRetreatDoesNot() {
        assertTrue(SwipeLift.changeDepth(1,.06f,false));
        assertFalse(SwipeLift.changeDepth(.06f,.015f,false));
        assertTrue(SwipeLift.changeDepth(.06f,.015f,true));
        assertFalse(SwipeLift.changeDepth(.015f,0,false));
        assertFalse(SwipeLift.changeDepth(.5f,0,true));
        assertTrue(SwipeLift.changeDepth(.015f,.35f,false));
    }

    @Test public void greenColumnClearsPeersBeforeUpAndKeepsThemOffThroughHandoff() {
        for (int x:new int[]{331,869}) {
            SwipeLift s=portraitStroke(600,x,1280,true);
            s.pause(true);
            assertTrue(s.ready(260));
            assertEquals(.015f,s.peerAlpha(true,0,false),0); // No painted pose yet.
            assertTrue(s.project(42,0,0,1200,1920,261));
            assertEquals(.06f,s.peerAlpha(false,0,false),0);
            for (int rotation:new int[]{-1,1,2,3})
                assertEquals(.015f,s.peerAlpha(true,rotation,false),0);
            assertEquals(0,s.peerAlpha(true,0,false),0);
            s.releaseAt(x+(x<600?16:-16),1292,290,false,false,true);
            assertEquals(0,s.peerAlpha(true,0,true),0);
            assertEquals(.015f,s.peerAlpha(true,0,false),0);
            s.destination(true);
            assertEquals(0,s.peerAlpha(true,0,true),0);
            s.destination(false);
            assertEquals(1,s.peerAlpha(true,0,true),0);
        }
    }

    @Test public void quietPeersReappearOnLossOfPauseWriteOrCorner() {
        for (int x:new int[]{331,869}) {
            SwipeLift s=portraitStroke(600,x,1280,true);
            assertTrue(s.project(42,0,0,1200,1920,241));
            assertTrue(s.peerAlpha(true,0,false)>0);
            s.pause(true);
            assertEquals(0,s.peerAlpha(true,0,false),0);
            s.rejectWrite();
            assertTrue(s.peerAlpha(true,0,true)>0);
            assertTrue(s.project(42,0,0,1200,1920,248));
            s.pause(false);
            assertTrue(s.peerAlpha(false,0,true)>0);
            s.pause(true);
            assertEquals(0,s.peerAlpha(true,0,false),0);
            s.move(1200-x,1280,264);
            assertTrue(s.peerAlpha(true,0,true)>0);
            s.move(600,1280,285);
            assertEquals(1,s.peerAlpha(false,0,true),0);
            s.clear();
            assertEquals(1,s.peerAlpha(true,0,true),0);
        }
    }

    @Test public void landscapeGridCutsOnTheConfirmedProjectionNotOnUp() {
        for (int x:new int[]{590,1330}) {
            SwipeLift s=new SwipeLift();
            assertTrue(s.begin(23,1920,1200,1.75f,960,960));
            s.reachable(960,0);
            assertFalse(s.project(23,0,0,1920,1200,0)); // Anchor without coverage.
            s.move(x,600,180);
            s.pause(true);
            assertTrue(s.ready(270));
            assertTrue(s.peerAlpha(true,1,false)>0);
            assertTrue(s.project(23,0,0,1920,1200,271));
            assertTrue(s.peerAlpha(false,1,false)>0);
            assertTrue(s.peerAlpha(true,0,false)>0);
            assertTrue(s.peerAlpha(true,-1,false)>0);
            assertEquals(0,s.peerAlpha(true,1,false),0);
            assertEquals(0,s.peerAlpha(true,3,false),0);
            s.rejectWrite();
            assertTrue(s.peerAlpha(true,1,true)>0);
            assertTrue(s.project(23,0,0,1920,1200,276));
            s.pause(false);
            assertTrue(s.peerAlpha(true,1,true)>0);
            s.pause(true);
            assertEquals(0,s.peerAlpha(true,1,false),0);
            s.releaseAt(x,600,290,false,false);
            assertEquals(0,s.peerAlpha(true,1,true),0);
            assertTrue(s.peerAlpha(true,1,false)>0);
            s.destination(false);
            assertEquals(1,s.peerAlpha(true,1,true),0);
        }
    }

    @Test public void onlyConfirmedCornerLandingCanHideTheGridPeers() {
        for (boolean paused:new boolean[]{false,true})
            for (int x:new int[]{590,960,1330}) {
                SwipeLift s=new SwipeLift();
                assertTrue(s.begin(23,1920,1200,1.75f,960,960));
                s.reachable(960,0);
                s.project(23,0,0,1920,1200,0);
                s.move(x,600,180);
                s.pause(paused);
                assertTrue(s.peerAlpha(true)>0);
                s.releaseAt(x,600,290,false,false);
                assertTrue(s.peerAlpha(true)>0);
                s.destination(true);
                assertEquals(paused && x!=960 ? 0 : 1,s.peerAlpha(true),0);
                s.destination(false);
                assertEquals(1,s.peerAlpha(true),0);
            }
    }

    @Test public void retreatReturnsToFullSizeBeforeRelease() {
        SwipeLift s=portraitStroke(600,869,1280,false);
        s.pause(true);
        assertEquals(.86f,SwipeLift.peerScale(s.peerAlpha(true)),.00001f);
        s.move(869,1370,275);
        float near=SwipeLift.peerScale(s.peerAlpha(false));
        assertTrue(near>.86f && near<1);
        s.move(600,1280,310);
        assertEquals(1,SwipeLift.peerScale(s.peerAlpha(false)),0);
    }

    @Test public void independentChromeIsScopedToReadyOrAcceptedCorner() {
        for (boolean accepted:new boolean[]{true,false}) {
            SwipeLift s=portraitStroke(600,869,1280,false);
            s.pause(true);
            assertFalse(s.quietChrome(false));
            assertTrue(s.quietChrome(s.ready(260)));
            s.move(600,1200,280);
            assertFalse(s.quietChrome(true));
            s.move(331,1200,310);
            assertTrue(s.quietChrome(true));
            s.releaseAt(331,1200,500,false,false);
            assertFalse(s.quietChrome(true));
            s.destination(accepted);
            assertEquals(accepted,s.quietChrome(false));
            s.clear();
            assertFalse(s.quietChrome(true));
        }
    }

    @Test public void peersRecoverOnRetreatLeftAndSystemVeto() {
        SwipeLift s=portraitStroke(600,869,1280,false);
        s.pause(true);
        assertTrue(s.ready(260));
        assertEquals(.015f,s.peerAlpha(true),0);
        s.move(600,1200,280);
        assertEquals(1f,s.peerAlpha(false),0);
        s.move(331,1200,310);
        assertTrue(s.leftTarget());
        assertEquals(.015f,s.peerAlpha(true),0);
        s.move(869,1200,380);
        s.releaseAt(869,1200,500,false,false);
        assertEquals(.015f,s.peerAlpha(false),0);
        s.destination(false);
        assertEquals(1f,s.peerAlpha(true),0);
        s.clear();
        assertEquals(1f,s.peerAlpha(true),0);
    }

    @Test public void portraitRemoteReadyUsesTheHostTimeOnlyAfterRealTravel() {
        for (int x:new int[]{331,869}) for (int lag:new int[]{24,43,65,96}) {
            SwipeLift.Approach a=new SwipeLift.Approach();
            a.start(600,1915);
            assertTrue(a.sample(x,1280,1200,1920,1.75f,141));
            assertTrue(a.remoteLane(x,1280,1200,1920,1.75f,0));
            Object state=new Object(),host=new Object();
            SwipeLift.Preview p=new SwipeLift.Preview();
            assertTrue(p.arm(state,23,host,1141));
            assertEquals(Step.ATTACH,p.attempt(1165,state,23,host,true));
            long now=1141+lag;
            assertFalse(p.wake(1000,now,state,23,host,true,1280,1920));
            long due=p.due(now);
            assertTrue(p.wakeDiagonal(1000,now,state,23,host,true));
            assertFalse(p.wakeDiagonal(1000,now,state,23,host,true));
            assertEquals(due,p.due(now));
            assertEquals(1141,p.lastMove());
            SwipeLift s=new SwipeLift();
            assertTrue(s.begin(23,1200,1920,1.75f,a.x,a.y));
            s.reachable(600,1000);
            assertTrue(s.move(x,1280,now,p.lastMove()));
            assertEquals(x==331?0:1,s.corner);
            assertTrue(s.project(23,0,0,1200,1920,now));
            assertTrue(s.previewGrid(0,-1,now));
            assertEquals(now+52,s.pauseDue());
            assertFalse(s.canAskPause(now+51));
            assertFalse(s.ready(now+70));
            s.pause(true);
            assertTrue(s.ready(now+70));
            s.move(600,1280,now+80);
            s.releaseAt(600,1280,now+90,false,false);
            assertEquals(-1,s.corner);
        }
    }

    @Test public void portraitRemoteReadyExcludesPagingRetreatAndWrongDisplay() {
        SwipeLift.Approach a=new SwipeLift.Approach();
        a.start(600,1915);
        for (int x:new int[]{331,869}) {
            for (int y:new int[]{960,1310,1370,1440,1900})
                assertFalse(a.remoteLane(x,y,1200,1920,1.75f,0));
            for (int r:new int[]{-1,1,2,3})
                assertFalse(a.remoteLane(x,1280,1200,1920,1.75f,r));
            assertFalse(a.remoteLane(x,1280,1200,1920,2,0));
            assertFalse(a.remoteLane(x,1280,1200,1900,1.75f,0));
        }
        for (float x:new float[]{-1,0,410,600,790,1200,Float.NaN})
            assertFalse(a.remoteLane(x,1280,1200,1920,1.75f,0));
        a.start(480,1915);
        assertFalse(a.remoteLane(869,1280,1200,1920,1.75f,0));
        a.start(600,1180);
        assertTrue(a.sample(960,600,1920,1200,1.75f,160));
        assertFalse(a.remoteLane(869,1280,1200,1920,1.75f,0));
        a.start(960,1195);
        assertTrue(a.remoteLane(1330,600,1920,1200,1.75f,1));
    }

    @Test public void portraitRemoteReadyMissDoesNotPostponeTheOriginalPoll() {
        Object state=new Object(),host=new Object();
        SwipeLift.Preview p=new SwipeLift.Preview();
        assertTrue(p.arm(state,23,host,1141));
        assertEquals(Step.ATTACH,p.attempt(1165,state,23,host,true));
        assertTrue(p.wakeDiagonal(1000,1176,state,23,host,true));
        // If no running card was available in the callback, polling is
        // still bounded by the same gesture, deadline and attempt count.
        assertEquals(1189,p.due(1176));
        assertEquals(Step.ATTACH,p.attempt(1189,state,23,host,true));
        assertEquals(Step.ATTACH,p.attempt(1213,state,23,host,true));
        assertEquals(Step.ATTACH,p.attempt(1237,state,23,host,true));
        assertEquals(-1,p.due(1238));
        assertFalse(p.wakeDiagonal(1000,1238,state,23,host,true));
    }

    @Test public void remoteReadyCanBindQuietDiagonalBeforeNextPoll() {
        for (int sign:new int[]{-1,1}) {
            SwipeLift.Approach a=new SwipeLift.Approach();
            a.start(960,1190);
            int x=960+370*sign;
            assertTrue(a.shortLane(x,600,1920,1200,1.75f));
            assertTrue(a.sample(x,600,1920,1200,1.75f,220));
            Object host=new Object(),state=new Object();
            SwipeLift.Preview preview=new SwipeLift.Preview();
            assertTrue(preview.arm(state,23,host,1190));
            assertEquals(Step.ATTACH,preview.attempt(1214,state,23,host,true));
            assertEquals(1238,preview.due(1220));
            assertTrue(preview.wakeDiagonal(1000,1220,state,23,host,true));
            assertFalse(preview.wakeDiagonal(1000,1221,state,23,host,true));
            SwipeLift s=new SwipeLift();
            assertTrue(s.begin(23,1920,1200,1.75f,a.x,a.y));
            s.reachable(960,1000);
            assertTrue(s.move(x,600,1220,preview.lastMove()));
            assertTrue(s.project(23,0,0,1920,1200,1230));
            assertEquals(1272,s.pauseDue());
            assertFalse(s.canAskPause(1271));
            assertTrue(s.canAskPause(1272));
            assertFalse(s.ready(1301));
            s.pause(true);
            assertFalse(s.ready(1271));
            assertTrue(s.ready(1301));
            s.move(960,600,1302);
            s.releaseAt(960,600,1310,false,false);
            assertEquals(-1,s.corner);
        }
    }

    @Test public void compactThumbStrokeRequiresRealPauseAndPreservesDirection() {
        for (int sign:new int[]{-1,1}) {
            int x=960+sign*288;
            SwipeLift.Approach path=new SwipeLift.Approach();
            path.start(960,1195);
            assertTrue(path.sample(x,748,1920,1200,1.75f,175));
            assertTrue(path.shortLane(x,748,1920,1200,1.75f));
            SwipeLift s=new SwipeLift();
            assertTrue(s.begin(23,1920,1200,1.75f,path.x,path.y));
            s.reachable(960,0);
            assertTrue(s.move(x,748,175));
            assertTrue(s.project(23,0,0,1920,1200,180));
            assertEquals(sign>0 ? 1 : 0,s.corner);
            assertEquals(sign<0,s.leftTarget());
            assertFalse(s.ready(284));
            s.pause(true);
            assertFalse(s.ready(226));
            assertTrue(s.ready(284));
            assertTrue(s.move(960,610,300));
            assertEquals(-1,s.corner);
            assertFalse(s.ready(365));
            assertEquals(1,s.peerAlpha(true),0);
        }
    }

    private static SwipeLift rolling(int sign) {
        SwipeLift s=new SwipeLift();
        assertTrue(s.begin(23,1920,1200,1.75f,960,960));
        s.reachable(960,0);
        assertTrue(s.move(960+sign*288,748,178));
        assertTrue(s.project(23,0,0,1920,1200,200));
        s.pause(true);
        assertTrue(s.ready(247));
        assertFalse(s.move(960+sign*304,736,265));
        assertTrue(s.project(23,0,0,1920,1200,275));
        return s;
    }

    @Test public void risingPastTheThumbSlopeKeepsTheEarnedSideNotANewHit() {
        for (int sign:new int[]{-1,1}) {
            SwipeLift s=rolling(sign);
            int end=960+sign*318;
            assertFalse(s.releaseAt(end,726,295,false,false));
            assertEquals(sign>0?1:0,s.corner);
            s.destination(true);
            assertEquals(sign<0,s.leftTarget());
            s.destination(false);
            assertEquals(-1,s.corner);

            s.clear();
            assertTrue(s.begin(23,1920,1200,1.75f,960,960));
            s.reachable(960,0);
            s.move(end,726,178);
            assertEquals(-1,s.corner);
        }
    }

    @Test public void acceptedSlopeSeamStillOwnsTheLastCompactFrame() {
        SwipeLift s=new SwipeLift();
        assertTrue(s.begin(23,1920,1200,1.75f,960,960));
        s.reachable(960,0);
        assertTrue(s.move(1248,748,178));
        assertTrue(s.project(23,0,0,1920,1200,200));
        s.pause(true);
        assertTrue(s.ready(247));
        // Rise 460, slope target 462: acquired but smoothstep is below 1.
        assertFalse(s.move(1268,740,265));
        assertEquals(1,s.corner);
        assertTrue(s.project(23,0,0,1920,1200,275));
        float x=s.tx+s.crop.pad,y=s.ty;
        s.releaseAt(1282,730,295,false,false);
        s.paceReach(1,60,1);
        s.tuneReach(300,true);
        s.destination(true);
        assertTrue(s.reachClock());
        assertTrue(s.project(23,100,50,1600,1000,295));
        assertEquals(x,100+s.tx+s.crop.pad,.01);
        assertEquals(y,50+s.ty,.01);
    }

    @Test public void leftRollStartsFromTheSubmittedTileEvenAtTheSlopeSeam() {
        for (int dx:new int[]{16,20}) {
            SwipeLift s=rolling(-1);
            if (dx==20) {
                s.move(652,740,270);
                assertTrue(s.project(23,0,0,1920,1200,275));
            }
            float x=s.tx+s.crop.pad,y=s.ty;
            s.releaseAt(672-dx-14,dx==20?730:726,295,false,false,true);
            s.paceLeft(1,60,1,true);
            s.tuneLeft(300);
            s.destination(true);
            assertTrue(s.leftClock());
            assertFalse(s.reachClock());
            assertTrue(s.landingMs()<118);
            assertTrue(s.carryPermille()>0);
            s.alignPage(23,300,301,1,false);
            s.alignSettle(23,300,302,1);
            assertTrue(s.project(23,100,50,1600,1000,295));
            assertEquals(x,100+s.tx+s.crop.pad,.01);
            assertEquals(y,50+s.ty,.01);
            assertFalse(s.canCommitReach(23,295+s.landingMs()));
            s.destination(false);
            assertFalse(s.canBridge(23));
            assertFalse(s.leftClock());
        }
    }

    @Test public void leftRollCarriesOnlyBoundedSpeedWithoutSkippingSettle() {
        int last=501;
        for (int dt=1;dt<=64;dt++) {
            SwipeLift s=rolling(-1);
            int up=265+dt;
            s.releaseAt(642,726,up,false,false,true);
            s.paceLeft(1,60,1,true);
            s.tuneLeft(up+4);
            s.destination(true);
            assertTrue(s.carryPermille()>0 && s.carryPermille()<=last);
            last=s.carryPermille();
            s.alignPage(23,300,up+6,1,false);
            s.alignSettle(23,300,up+7,1);
            float start=s.ty,prev=start;
            int end=up+s.landingMs();
            for (int i=up;i<=end;i++) {
                assertTrue(s.project(23,0,0,1920,1200,i));
                if (i==up) assertEquals(start,s.ty,.01);
                if (i==up+1) assertTrue(start-s.ty>.1f);
                assertTrue(s.ty<=prev && prev-s.ty<=(start-70)/96+.01f);
                prev=s.ty;
                assertFalse(s.canStageLeft(23,i,1,true));
            }
            assertEquals(70,s.ty,.01);
            assertTrue(s.settle(23,true,end));
            assertTrue(s.canStageLeft(23,end,1,true));
            assertFalse(s.coldLeft(23,end,1));
            s.noteLeftDock(23,end,1,true);
            assertFalse(s.returnedLane(23,1,true));
            s.clear();
            assertEquals(0,s.carryPermille());
        }
    }

    @Test public void leftRollNeverBorrowsSpeedAcrossInvalidMovesOrTiming() {
        for (int i=0;i<9;i++) {
            SwipeLift s=rolling(-1);
            if (i==0) s.rejectWrite();
            if (i==1) s.move(642,726,280);
            int up=i==2?265:i==3?330:295;
            s.releaseAt(i==4?960:642,i==5?739:726,up,false,false,i!=6);
            s.paceLeft(1,i==7?90:60,1,true);
            s.tuneLeft(up+(i==8?17:4));
            s.destination(true);
            assertEquals(0,s.carryPermille());
            boolean canceled=i==4 || i==5;
            assertEquals("case "+i,canceled?SwipeLift.LANDING_MS:SwipeLift.SHORT_MS,s.landingMs());
            assertEquals("case "+i,!canceled,s.canBridge(23));
        }
    }

    @Test public void continuedDiagonalKeepsItsLastProjectedGripAcrossRelease() {
        SwipeLift s=rolling(1);
        float x=s.tx+s.crop.pad,y=s.ty;
        s.releaseAt(1278,726,295,false,false);
        s.paceReach(1,60,1);
        s.tuneReach(300,true);
        s.destination(true);
        assertTrue(s.reachClock());
        assertTrue(s.landingMs()<118);
        assertTrue(s.project(23,100,50,1600,1000,295));
        assertEquals(x,100+s.tx+s.crop.pad,.01);
        assertEquals(y,50+s.ty,.01);
        assertTrue(s.project(23,100,50,1600,1000,325));
        assertTrue(100+s.tx+s.crop.pad>x);
        assertTrue(50+s.ty<y);
    }

    @Test public void onePixelReturnWithinTheRollingSeamKeepsTheEarnedDwell() {
        SwipeLift s=rolling(1);
        assertFalse(s.move(1275,732,277));
        // Both samples are below full progress. The second is still
        // outward and higher than the last unassisted hit (1264,736).
        assertFalse(s.move(1274,733,288));
        assertTrue(s.ready(289));
        s.releaseAt(1282,730,330,false,false);
        assertEquals(1,s.corner);
    }

    @Test public void greenLeftKeepsItsDwellAcrossOnePixelReturnAtUp() {
        SwipeLift s=rolling(-1);
        assertFalse(s.move(641,727,280));
        assertTrue(s.ready(384));
        s.releaseAt(642,728,384,false,false,true);
        assertTrue(s.leftTarget());
        s.destination(true);
        assertTrue(s.leftTarget());
        assertTrue(s.fadePeers());
        assertFalse(s.reachClock());
        s.destination(false);
        assertEquals(-1,s.corner);
    }

    @Test public void leftJitterCannotWalkOrSurviveRetreatOnEitherAxis() {
        for (int axis=0;axis<2;axis++) {
            SwipeLift s=rolling(-1);
            // Keep all four samples outside the ordinary acquisition lane.
            assertFalse(s.move(640,731,280));
            for (int i=1;i<=4;i++) {
                int x=640+(axis==0?i:0), y=731+(axis==1?i:0);
                assertEquals(i==4,s.move(x,y,280+i,280+i,true));
                assertEquals(i==4?-1:0,s.corner);
            }
        }
        SwipeLift s=rolling(-1);
        assertFalse(s.move(641,727,280));
        assertFalse(s.move(642,728,290,290,true));
        s.releaseAt(960,600,350,false,false,true);
        assertEquals(-1,s.corner);
    }

    @Test public void leftJitterRequiresCurrentPaintAndHostPause() {
        for (int mode=0;mode<3;mode++) {
            SwipeLift s=rolling(-1);
            assertFalse(s.move(641,727,280));
            if (mode==1) s.pause(false);
            if (mode==2) {
                assertTrue(s.move(960,600,290,290,true));
                assertTrue(s.move(656,736,300,300,true));
                assertFalse(s.move(641,727,310,310,true));
            }
            s.releaseAt(642,728,320,false,false,mode!=0);
            assertEquals(-1,s.corner);
        }
    }

    @Test public void correctionsCannotWalkFromThePeakOrCarryOverToLeft() {
        SwipeLift s=rolling(1);
        assertFalse(s.move(1279,727,280));
        assertFalse(s.move(1278,728,283));
        assertFalse(s.move(1277,729,286));
        assertFalse(s.move(1276,730,289));
        assertTrue(s.move(1275,731,292));
        assertEquals(-1,s.corner);
        s=rolling(-1);
        assertFalse(s.move(641,727,280));
        assertTrue(s.move(642,728,283));
        assertEquals(-1,s.corner);
    }

    @Test public void slopeMarginCannotWalkDownTheScreenOrReplacePause() {
        SwipeLift s=rolling(1);
        assertFalse(s.move(1278,726,288));
        assertFalse(s.move(1283,721,300));
        assertTrue(s.move(1290,714,312)); // outside the original radius
        assertEquals(-1,s.corner);
        s=rolling(1);
        assertTrue(s.move(1278,738,288));
        s=rolling(1);
        s.pause(false);
        s.releaseAt(1278,726,295,false,false);
        assertEquals(-1,s.corner);
        s=rolling(1);
        s.move(1278,726,288);
        s.releaseAt(960,600,312,false,false);
        assertEquals(-1,s.corner);
    }

    @Test public void centralShortcutDoesNotConvertPagingStraightOrSideStarts() {
        SwipeLift.Approach a=new SwipeLift.Approach();
        for (int sign:new int[]{-1,1}) {
            a.start(960,1195);
            for (int[] delta:new int[][]{{0,748},{218,748},{264,748},{288,820},{375,748},{500,900}})
                assertFalse(a.shortLane(960+sign*delta[0],delta[1],1920,1200,1.75f));
            assertFalse(a.shortLane(960+sign*288,748,1920,1200,2f));
            a.start(960-sign*124,1195);
            assertFalse(a.shortLane(960+sign*288,748,1920,1200,1.75f));
        }
    }

    @Test public void diagonalWakeRejectsStraightPagingEdgesAndShortTravel() {
        SwipeLift.Approach a=new SwipeLift.Approach();
        a.start(960,1190);
        for (int[] xy:new int[][]{{960,600},{1330,1180},{1330,700},{1150,600},{1830,125},{-1,600}})
            assertFalse(a.shortLane(xy[0],xy[1],1920,1200,1.75f));
        assertFalse(a.shortLane(1330,600,1920,1200,Float.NaN));
        assertFalse(a.shortLane(869,980,1200,1920,1.75f));
        a.start(960,840);
        assertFalse(a.shortLane(1330,600,1920,1200,1.75f));
    }

    @Test public void diagonalWakeNeverClaimsReboundOrExpiredGestures() {
        Object host=new Object(),state=new Object();
        SwipeLift.Preview p=new SwipeLift.Preview();
        assertTrue(p.arm(state,23,host,1140));
        assertFalse(p.wakeDiagonal(1000,1163,state,23,host,true));
        assertFalse(p.wakeDiagonal(1000,1170,state,23,host,false));
        assertFalse(p.wakeDiagonal(1000,1170,state,22,host,true));
        assertFalse(p.wakeDiagonal(1000,1170,new Object(),23,host,true));
        assertFalse(p.wakeDiagonal(1000,1170,state,23,new Object(),true));
        assertFalse(p.wakeDiagonal(1000,1237,state,23,host,true));
        p.moved(1200);
        assertFalse(p.wakeDiagonal(1000,1241,state,23,host,true));
        p.clear();
        assertFalse(p.wakeDiagonal(1000,1230,state,23,host,true));
    }

    private static SwipeLift straight(int x,int y,int time) {
        SwipeLift s=new SwipeLift();
        assertTrue(s.begin(23,1920,1200,1.75f,960,960));
        s.reachable(960,0);
        s.move(x,y,time);
        return s;
    }

    @Test public void deepShortLiftCanOnlyRevealDirections() {
        SwipeLift s=straight(960,748,189);
        assertEquals(261,s.guideDue());
        assertEquals(221,s.guideDue(1));
        assertEquals(261,s.guideDue(3));
        assertFalse(s.revealGuide(220,1));
        assertTrue(s.revealGuide(221,1));
        assertEquals(1,s.paintedGuide(),0);
        assertEquals(-1,s.guideDue(1));
        assertEquals(-1,s.promptDue(1));
        assertEquals(0,s.mix,0);
        assertFalse(s.ready(245));
        s.releaseAt(960,748,245,false,false);
        assertEquals(-1,s.corner);
    }

    @Test public void straightHintTracksTheLastStopAndRespectsTheExistingLane() {
        long old=261;
        for (int y=840;y>=744;y--) {
            SwipeLift s=straight(960,y,189);
            long due=s.guideDue(1);
            assertTrue(due<=old && old-due<=1 && due>=221);
            old=due;
        }
        for (SwipeLift s:new SwipeLift[]{straight(960,748,164),straight(960,748,281),
                straight(960,599,189),straight(972,748,189),straight(960,867,189)})
            assertEquals(s.guideDue(),s.guideDue(1));
        SwipeLift s=straight(960,748,189);
        s.move(960,792,214);
        assertEquals(266,s.guideDue(1));
        assertFalse(s.revealGuide(221,1));
        s.move(1248,748,230);
        assertEquals(-1,s.guideDue(1));
        assertFalse(s.revealGuide(300,1));
        assertFalse(s.ready(300));
    }

    private static SwipeLift tick(int sign,long time) {
        SwipeLift s=new SwipeLift();
        assertTrue(s.begin(23,1920,1200,1.75f,960,960));
        s.reachable(960,0);
        assertTrue(s.move(960+sign*288,748,time));
        return s;
    }

    private static SwipeLift near(int sign,int dx,int y,long time) {
        SwipeLift s=new SwipeLift();
        SwipeLift.Approach a=new SwipeLift.Approach();
        a.start(960,1195);
        assertTrue(a.sample(960+sign*151,960,1920,1200,1.75f,100));
        assertTrue(s.begin(23,1920,1200,1.75f,a.x,a.y));
        s.reachable(960,0);
        s.move(960+sign*dx,y,time);
        return s;
    }

    @Test public void approachingTileCutsOnlyAfterProjectionAndCannotDrop() {
        for (int sign:new int[]{-1,1}) {
            SwipeLift s=near(sign,264,781,159);
            assertEquals(-1,s.corner);
            assertEquals(0,s.nearGridUntil(1,160));
            assertTrue(s.project(23,0,0,1650,1031,162));
            assertTrue(s.mix>.95f && s.mix<1);
            assertFalse(s.previewGrid(1));
            assertEquals(0,s.nearGridUntil(3,163));
            assertEquals(207,s.nearGridUntil(1,163));
            assertEquals(-1,s.promptDue(1));
            assertFalse(s.ready(206));
            assertEquals(0,s.nearGridUntil(1,207));
            s.pause(true);
            s.releaseAt(960+sign*264,781,390,false,false);
            assertEquals(-1,s.corner);
            assertEquals(1,s.peerAlpha(false,1,true),0);
        }
    }

    @Test public void landscapeApproachKeepsItsOwnDeadlineAcrossTheFractionalLatch() {
        for (int sign:new int[]{-1,1}) {
            SwipeLift s=near(sign,264,781,159);
            assertTrue(s.project(23,0,0,1650,1031,162));
            assertEquals(207,s.nearGridUntil(1,163));
            int side=sign>0 ? 1 : 0;
            s.move(960+sign*279,770,169);
            assertEquals(-1,s.corner);
            assertEquals(207,s.carryGridUntil(1,170));
            assertTrue(s.project(23,0,0,1650,1031,171));
            assertEquals(207,s.nearGridUntil(1,172));
            assertFalse(s.cutOverview(23,1,side,-1));
            assertFalse(s.ready(172));
            assertTrue(s.move(960+sign*288,748,181));
            assertEquals(207,s.carryGridUntil(1,182));
            assertTrue(s.project(23,0,0,1650,1031,190));
            assertTrue(s.cutOverview(23,1,side,-1));
            assertEquals(tick(sign,181).promptDue(1),s.promptDue(1));
        }
    }

    @Test public void landscapeFractionalLatchDoesNotAcquireRenewOrSurviveRetreat() {
        for (int sign:new int[]{-1,1}) {
            SwipeLift fresh=near(sign,279,770,169);
            assertTrue(fresh.project(23,0,0,1650,1031,171));
            assertEquals(0,fresh.nearGridUntil(1,172));
            for (int mode=0;mode<4;mode++) {
                SwipeLift s=near(sign,264,781,159);
                assertTrue(s.project(23,0,0,1650,1031,162));
                assertEquals(207,s.nearGridUntil(1,163));
                s.move(960+sign*279,770,169);
                assertTrue(s.project(23,0,0,1650,1031,171));
                assertEquals(0,s.nearGridUntil(3,172));
                assertEquals(207,s.nearGridUntil(1,172));
                if (mode==0) s.move(960+sign*270,780,176);
                if (mode==1) s.rejectWrite();
                if (mode==2) s.pause(true);
                if (mode==3) assertEquals(207,s.nearGridUntil(1,206));
                int now=mode==3 ? 207 : 180;
                assertEquals(0,s.nearGridUntil(1,now));
                assertEquals(0,s.carryGridUntil(1,now));
                assertFalse(s.ready(now));
            }
        }
    }

    @Test public void approachCanGiveWayToARegularPreviewWithoutLendingTime() {
        for (int sign:new int[]{-1,1}) {
            SwipeLift s=near(sign,264,781,159);
            assertTrue(s.project(23,0,0,1650,1031,162));
            assertEquals(207,s.nearGridUntil(1,163));
            assertTrue(s.move(960+sign*288,748,181));
            assertTrue(s.project(23,0,0,1650,1031,190));
            assertEquals(0,s.nearGridUntil(1,190));
            assertTrue(s.previewGrid(1));
            assertEquals(tick(sign,181).promptDue(1),s.promptDue(1));
            s.pause(true);
            assertFalse(s.ready(224));
            assertTrue(s.ready(233));
        }
    }

    @Test public void approachNeverRearmsOnReversalPauseOrFailedWrite() {
        for (int mode=0;mode<7;mode++) {
            SwipeLift s=near(-1,264,781,159);
            assertTrue(s.project(23,0,0,1650,1031,162));
            assertEquals(207,s.nearGridUntil(1,163));
            switch (mode) {
                case 0 -> s.rejectWrite();
                case 1 -> s.pause(true);
                case 2 -> s.move(704,786,169);
                case 3 -> s.move(1224,781,169);
                case 4 -> s.project(24,0,0,1650,1031,169);
                case 5 -> s.clear();
                case 6 -> s.releaseAt(696,781,169,false,false);
            }
            assertEquals(0,s.nearGridUntil(1,170));
            s.pause(false);
            s.move(689,770,177);
            s.project(23,0,0,1650,1031,180);
            assertEquals(0,s.nearGridUntil(1,181));
        }
    }

    @Test public void predrawBetweenMoveAndProjectionKeepsOnlyTheExistingCut() {
        for (int sign:new int[]{-1,1}) {
            SwipeLift s=near(sign,264,781,159);
            assertTrue(s.project(23,0,0,1650,1031,162));
            assertEquals(207,s.nearGridUntil(1,163));
            assertTrue(s.move(960+sign*288,748,181));
            assertFalse(s.previewGrid(1));
            assertEquals(0,s.nearGridUntil(1,182));
            assertEquals(207,s.carryGridUntil(1,182));
            assertFalse(s.ready(182));
            assertTrue(s.project(23,0,0,1650,1031,190));
            assertEquals(0,s.carryGridUntil(1,190));
            assertTrue(s.previewGrid(1));
            assertEquals(tick(sign,181).promptDue(1),s.promptDue(1));
        }
    }

    private static final class TestWake extends SwipeLift.GridExpiry {
        long due=-1;
        int posts,removes,draws;
        boolean accept=true;
        @Override boolean post(long time) { posts++; due=time; return accept; }
        @Override void remove() { removes++; }
        @Override void redraw() { draws++; }
    }

    @Test public void approachPromotionRetractsOnlyTheOldGridWake() {
        for (int sign:new int[]{-1,1}) {
            TestWake wake=new TestWake();
            SwipeLift s=near(sign,264,781,159);
            assertTrue(s.project(23,0,0,1650,1031,162));
            assertTrue(wake.arm(s.nearGridUntil(1,163)));
            assertEquals(207,wake.due);
            assertTrue(s.move(960+sign*288,748,181));
            assertEquals(207,s.carryGridUntil(1,182));
            assertTrue(s.project(23,0,0,1650,1031,190));
            assertTrue(s.previewGrid(1));
            wake.cancel();
            wake.cancel();
            wake.run();
            assertEquals(1,wake.posts);
            assertEquals(1,wake.removes);
            assertEquals(0,wake.draws);
            assertEquals(tick(sign,181).promptDue(1),s.promptDue(1));
        }
    }

    @Test public void heldApproachExpiresOnceEvenBetweenMoveAndProjection() {
        TestWake wake=new TestWake();
        SwipeLift s=near(1,264,781,159);
        assertTrue(s.project(23,0,0,1650,1031,162));
        assertTrue(wake.arm(s.nearGridUntil(1,163)));
        s.move(1231,770,199);
        assertEquals(207,s.carryGridUntil(1,206));
        assertTrue(wake.arm(247));
        assertEquals(207,wake.due);
        assertEquals(1,wake.posts);
        assertEquals(0,s.carryGridUntil(1,wake.due));
        wake.run();
        wake.run();
        wake.cancel();
        assertEquals(1,wake.draws);
        assertEquals(0,wake.removes);
        assertFalse(s.ready(207));
    }

    @Test public void rejectedWakeAndRetiredGestureCannotConsumeTheNextDeadline() {
        TestWake wake=new TestWake();
        wake.accept=false;
        assertFalse(wake.arm(207));
        wake.run();
        assertEquals(0,wake.draws);
        wake.accept=true;
        assertTrue(wake.arm(307));
        wake.cancel();
        assertTrue(wake.arm(507));
        assertEquals(507,wake.due);
        wake.run();
        assertEquals(1,wake.draws);
        assertEquals(1,wake.removes);
    }

    @Test public void intermediateMovesCannotBuyMoreTimeOrOpenAWindow() {
        SwipeLift s=near(1,264,781,159);
        assertTrue(s.project(23,0,0,1650,1031,162));
        assertEquals(207,s.nearGridUntil(1,163));
        s.move(1231,770,170);
        assertEquals(207,s.carryGridUntil(1,171));
        s.move(1248,748,181);
        s.move(1250,744,189);
        assertEquals(0,s.carryGridUntil(1,188));
        assertEquals(0,s.carryGridUntil(3,190));
        assertEquals(207,s.carryGridUntil(1,206));
        assertEquals(0,s.carryGridUntil(1,207));
        assertFalse(s.ready(207));
    }

    @Test public void interruptedOrUnpaintedApproachCannotCarry() {
        for (int mode=0;mode<10;mode++) {
            SwipeLift s=near(-1,250,795,159);
            assertTrue(s.project(23,0,0,1650,1031,162));
            if (mode!=0) assertEquals(207,s.nearGridUntil(1,163));
            s.move(705,790,170);
            assertEquals(mode==0 ? 0 : 207,s.carryGridUntil(1,171));
            switch (mode) {
                case 1 -> s.pause(true);
                case 2 -> s.move(709,786,174);
                case 3 -> s.move(1248,748,174);
                case 4 -> s.rejectWrite();
                case 5 -> s.project(24,0,0,1650,1031,174);
                case 6 -> s.clear();
                case 7 -> s.releaseAt(705,790,174,false,false);
                case 8 -> s.move(700,795,174);
                case 9 -> {
                    assertTrue(s.project(23,0,0,6000,3750,174));
                    assertTrue("expected oversized crop, got "+s.crop.width,s.crop.width>448);
                }
            }
            assertEquals("after interruption "+mode,0,s.carryGridUntil(1,175));
            s.move(672,748,181);
            assertEquals("after next move "+mode,0,s.carryGridUntil(1,182));
        }
    }

    @Test public void moreSamplesCannotRenewAProvisionalCut() {
        SwipeLift s=near(1,264,781,159);
        assertTrue(s.project(23,0,0,1650,1031,162));
        assertEquals(207,s.nearGridUntil(1,163));
        s.move(1231,770,199);
        assertEquals(0,s.nearGridUntil(1,199));
        assertTrue(s.project(23,0,0,1650,1031,200));
        assertEquals(207,s.nearGridUntil(1,201));
        assertEquals(0,s.nearGridUntil(1,207));
        s.clear();
        assertTrue(s.begin(24,1920,1200,1.75f,960,960));
        s.reachable(960,300);
        s.move(1224,781,459);
        assertTrue(s.project(24,0,0,1650,1031,460));
        assertEquals(507,s.nearGridUntil(1,461));
    }

    @Test public void approachNeedsFastTravelAndSmallActualCrop() {
        for (int[] p:new int[][]{{264,781,139},{264,781,221},{0,745,162},
                {270,915,160},{220,786,164},{288,748,170}}) {
            SwipeLift s=near(1,p[0],p[1],p[2]);
            s.project(23,0,0,1650,1031,p[2]+1);
            assertEquals(0,s.nearGridUntil(1,p[2]+2));
        }
        SwipeLift s=near(1,255,795,160);
        assertTrue(s.project(23,0,0,6000,3750,162));
        assertTrue(s.crop.width>448);
        assertEquals(0,s.nearGridUntil(1,163));
    }

    @Test public void approachFollowsTheRealWorkingBandNotTheOriginOfTheSwipe() {
        for (int sign:new int[]{-1,1}) {
            SwipeLift s=near(sign,250,795,158);
            assertTrue(s.project(23,0,0,1650,1031,160));
            assertTrue(s.crop.width>336 && s.crop.width<=448);
            assertTrue(s.mix<1);
            assertEquals(-1,s.corner);
            assertEquals(206,s.nearGridUntil(1,163));
            SwipeLift large=near(sign,242,803,158);
            assertTrue(large.project(23,0,0,1650,1031,160));
            assertEquals(0,large.nearGridUntil(1,163));
        }
    }

    private static SwipeLift polledApproach(int r,int sign,long move,int attempts) {
        int w=r==0 ? 1200 : 1920,h=r==0 ? 1920 : 1200;
        int x=w/2+sign*(r==0 ? 220 : 250),y=r==0 ? 1365 : 805;
        SwipeLift.Approach a=new SwipeLift.Approach();
        a.start(w/2,h-5);
        Object state=new Object(),host=new Object();
        SwipeLift.Preview p=new SwipeLift.Preview();
        assertTrue(p.arm(state,23,host,move));
        long now=move;
        for (int i=1;i<=attempts;i++) {
            now=p.due(now);
            assertEquals(move+i*24,now);
            assertEquals(i==attempts ? Step.ATTACH : Step.WAIT,
                    p.attempt(now,state,23,host,i==attempts));
        }
        assertEquals(move,p.lastMove());
        assertTrue(a.sample(x,y,w,h,1.75f,now));
        SwipeLift s=new SwipeLift();
        assertTrue(s.begin(23,w,h,1.75f,a.x,a.y));
        s.reachable(w/2,0);
        s.move(x,y,now,p.lastMove(),false);
        assertTrue(s.project(23,0,0,r==0 ? w : 1650,r==0 ? h : 1031,now+1));
        assertEquals(-1,s.corner);
        assertEquals(-1,s.pauseDue());
        return s;
    }

    @Test public void firstIdlePollConsumesPartOfTheExistingApproachBudget() {
        for (int r=0;r<=1;r++) for (int sign:new int[]{-1,1}) {
            SwipeLift s=polledApproach(r,sign,159,1);
            assertTrue(s.joinApproach(23,r,-1,184));
            assertEquals(207,s.nearGridUntil(r,185));
            assertEquals(207,s.nearGridUntil(r,206));
            assertEquals(0,s.nearGridUntil(r,207));
        }
    }

    @Test public void secondPollCannotReviveAStationaryApproach() {
        for (int r=0;r<=1;r++) for (int sign:new int[]{-1,1}) {
            SwipeLift s=polledApproach(r,sign,159,2);
            assertFalse(s.joinApproach(23,r,-1,208));
            assertEquals(0,s.nearGridUntil(r,209));
            assertFalse(s.ready(300));
        }
    }

    @Test public void pollingDoesNotAgeAnEarlyMoveIntoTheApproachBand() {
        for (int r=0;r<=1;r++) {
            SwipeLift s=polledApproach(r,1,139,1);
            assertFalse(s.joinApproach(23,r,-1,164));
            assertEquals(0,s.nearGridUntil(r,165));
            assertEquals(188,polledApproach(r,1,140,1).nearGridUntil(r,166));
        }
    }

    @Test public void approachBandUsesEventTimeAcrossAllFourIdleChecks() {
        for (int r=0;r<=1;r++) for (int sign:new int[]{-1,1})
            for (int move=85;move<=221;move++) for (int n=0;n<=4;n++) {
                SwipeLift s=polledApproach(r,sign,move,n);
                long draw=move+24L*n+2;
                boolean allowed=move>=140 && move<=220 && draw<move+48;
                assertEquals(allowed,s.joinApproach(23,r,-1,draw-1));
                assertEquals(allowed ? move+48 : 0,s.nearGridUntil(r,draw));
                if (allowed) assertEquals(24L*n,s.nearAttachDelay());
                assertEquals(0,s.nearGridUntil(r,Math.max(draw,move+48)));
            }
    }

    @Test public void aRealMoveAfterPollingCanStillEarnAnOrdinaryCorner() {
        for (int sign:new int[]{-1,1}) for (int n=1;n<=2;n++) {
            SwipeLift s=polledApproach(1,sign,159,n);
            long t=159+24L*n+7;
            long deadline=n==1 ? 207 : 0;
            assertEquals(deadline,s.nearGridUntil(1,t-1));
            assertTrue(s.move(960+sign*288,748,t));
            assertEquals(deadline,s.carryGridUntil(1,t+1));
            assertTrue(s.project(23,0,0,1650,1031,t+2));
            assertTrue(s.joinProjection(23,1,sign==1 ? 1 : 0));
            assertEquals(t+64,s.pauseDue());
            assertFalse(s.ready(t+63));
        }
    }

    private static SwipeLift firstApproach(int r,int sign) {
        int w=r==0 ? 1200 : 1920,h=r==0 ? 1920 : 1200;
        int x=w/2+sign*(r==0 ? 220 : 250),y=r==0 ? 1365 : 805;
        SwipeLift.Approach a=new SwipeLift.Approach();
        a.start(w/2,h-5);
        assertTrue(a.sample(x,y,w,h,1.75f,159));
        SwipeLift s=new SwipeLift();
        assertTrue(s.begin(23,w,h,1.75f,a.x,a.y));
        s.reachable(w/2,0);
        s.move(x,y,159);
        assertEquals(1,s.peerAlpha(false,r,false),0);
        assertFalse(s.joinApproach(23,r,-1,160));
        assertTrue(s.project(23,0,0,r==0 ? w : 1650,r==0 ? h : 1031,162));
        assertEquals(-1,s.corner);
        assertFalse(s.joinProjection(23,r,-1));
        return s;
    }

    @Test public void firstProjectedApproachCanRequestTheMissingDrawOnBothAxes() {
        for (int r=0;r<=1;r++) for (int sign:new int[]{-1,1}) {
            SwipeLift s=firstApproach(r,sign);
            assertTrue(s.joinApproach(23,r,-1,162));
            assertTrue(s.peerAlpha(false,r,false)<1);
            assertFalse(s.cutOverview(23,r,-1,-1));
            assertEquals(-1,s.pauseDue());
            assertFalse(s.ready(206));
            assertEquals(207,s.nearGridUntil(r,170));
            assertFalse(s.joinApproach(23,r,-1,171));
            assertEquals(207,s.nearGridUntil(r,206));
            assertEquals(0,s.nearGridUntil(r,207));
        }
    }

    @Test public void requestAloneCannotLendAnUndrawnApproachToAnotherMove() {
        for (int sign:new int[]{-1,1}) {
            SwipeLift s=near(sign,264,781,159);
            assertTrue(s.project(23,0,0,1650,1031,162));
            assertTrue(s.joinApproach(23,1,-1,162));
            assertTrue(s.move(960+sign*288,748,181));
            assertEquals(0,s.carryGridUntil(1,182));
            assertFalse(s.joinApproach(23,1,-1,182));
            assertTrue(s.project(23,0,0,1650,1031,190));
            assertTrue(s.joinProjection(23,1,sign==1 ? 1 : 0));
        }
    }

    @Test public void missingDrawCannotBeRequestedForAStaleOrRejectedProjection() {
        for (int r=0;r<=1;r++) for (int action=0;action<5;action++) {
            SwipeLift s=firstApproach(r,1);
            assertFalse(s.joinApproach(24,r,-1,162));
            assertFalse(s.joinApproach(23,1-r,-1,162));
            assertFalse(s.joinApproach(23,r,0,162));
            assertFalse(s.joinApproach(23,r,1,162));
            assertFalse(s.joinApproach(23,r,-1,158));
            assertFalse(s.joinApproach(23,r,-1,207));
            switch (action) {
                case 0 -> s.rejectWrite();
                case 1 -> s.pause(true);
                case 2 -> s.clear();
                case 3 -> s.releaseAt(r==0 ? 820 : 1210,r==0 ? 1365 : 805,169,false,false);
                case 4 -> s.move(s.width/2f,s.height*.89f,168);
            }
            assertFalse(s.joinApproach(23,r,-1,170));
            assertEquals(0,s.nearGridUntil(r,170));
        }
        SwipeLift large=near(1,242,803,158);
        assertTrue(large.project(23,0,0,1650,1031,160));
        assertFalse(large.joinApproach(23,1,-1,163));
    }

    @Test public void lastMoveCanAttachBeforeTheFirstRealCrop() {
        for (int sign:new int[]{-1,1}) for (int delay:new int[]{0,5,32,48}) {
            int x=960+sign*288,side=sign>0 ? 1 : 0;
            SwipeLift.Approach a=new SwipeLift.Approach();
            a.start(960,1195);
            assertTrue(a.sample(x,748,1920,1200,1.75f,175));
            SwipeLift s=new SwipeLift();
            assertTrue(s.begin(23,1920,1200,1.75f,a.x,a.y));
            s.reachable(960,0);
            assertTrue(s.move(x,748,175));
            assertEquals(1,s.peerAlpha(false),0);
            assertFalse(s.joinProjection(23,1,side));
            assertTrue(s.project(23,0,0,1920,1200,175+delay));
            assertTrue(s.joinProjection(23,1,side));
            assertTrue(s.peerAlpha(false)<1);
            assertFalse(s.ready(300));
            assertFalse(s.joinProjection(23,0,side));
            assertFalse(s.joinProjection(24,1,side));
            assertFalse(s.joinProjection(23,1,1-side));
            assertFalse(s.joinProjection(23,1,-1));
        }
    }

    @Test public void projectionJoinRequiresCurrentLiveWrite() {
        for (int step=0;step<4;step++) {
            SwipeLift s=tick(1,175);
            assertTrue(s.project(23,0,0,1920,1200,180));
            assertTrue(s.joinProjection(23,1,1));
            switch (step) {
                case 0 -> s.rejectWrite();
                case 1 -> { s.pause(true); s.pause(false); }
                case 2 -> s.move(960,1060,200);
                case 3 -> { s.pause(true); s.releaseAt(1248,748,275,false,false); }
            }
            assertFalse(s.joinProjection(23,1,1));
        }
    }

    @Test public void landscapeContainerCutNeverGrantsAPauseOrSurvivesAVeto() {
        for (int sign:new int[]{-1,1}) {
            SwipeLift s=tick(sign,181);
            int side=sign>0 ? 1 : 0;
            assertFalse(s.cutOverview(23,1,side,-1));
            assertTrue(s.project(23,0,0,1920,1200,190));
            assertFalse(s.cutOverview(23,1,-1,-1));
            assertTrue(s.cutOverview(23,1,side,-1));
            assertFalse(s.cutOverview(23,0,side,-1));
            assertFalse(s.ready(280));
            s.pause(true);
            s.pause(false);
            assertFalse(s.cutOverview(23,1,side,side));
        }
    }

    @Test public void previewOnlyHidesAfterARealCompactProjectionAndCannotGrantDrop() {
        for (int sign:new int[]{-1,1}) {
            SwipeLift s=tick(sign,181);
            assertFalse(s.previewGrid(1));
            assertTrue(s.project(23,0,0,1920,1200,190));
            assertTrue(s.previewGrid(1));
            assertFalse(s.previewGrid(0));
            assertFalse(s.previewGrid(3));
            assertTrue(s.peerAlpha(false,1,false)>0);
            assertEquals(215,s.stillCheck(1));
            assertFalse(s.ready(280));
            s.releaseAt(960+sign*288,748,280,false,false);
            assertFalse(s.previewGrid(1));
            assertEquals(-1,s.corner);
            s.destination(true);
            assertFalse(s.quietChrome(true));
        }
    }

    @Test public void previewStopsOnRetreatInvalidWriteOrRevokedPause() {
        for (int mode=0;mode<6;mode++) {
            SwipeLift s=tick(-1,181);
            assertTrue(s.project(23,0,0,1920,1200,190));
            assertTrue(s.previewGrid(1));
            switch (mode) {
                case 0 -> s.move(960,748,212);
                case 1 -> s.rejectWrite();
                case 2 -> { s.pause(true); s.pause(false); }
                case 3 -> s.clear();
                case 4 -> s.move(1248,748,215);
                case 5 -> s.project(24,0,0,1920,1200,215);
            }
            assertFalse(s.previewGrid(1));
        }
    }

    @Test public void previewDoesNotAffectTheClockOrOverrideHostVeto() {
        SwipeLift s=tick(1,181);
        assertTrue(s.project(23,0,0,1920,1200,190));
        assertTrue(s.previewGrid(1));
        assertTrue(s.canLead(1,215,true,60));
        s.promptRequested(215);
        s.pause(true);
        s.releaseAt(1248,748,226,false,false);
        assertEquals(1,s.corner);
        assertFalse(s.previewGrid(1));
        assertFalse(s.quietChrome(true));
        s.destination(false);
        assertEquals(1,s.peerAlpha(true,1,false),0);
        assertFalse(s.previewGrid(1));
        for (long at:new long[]{139,321,365}) {
            SwipeLift late=tick(1,at);
            assertTrue(late.project(23,0,0,1920,1200,at+1));
            assertFalse(late.previewGrid(1));
        }
    }

    @Test public void laterCompactProjectionCutsOnlyTheGridNotThePauseClock() {
        for (int sign:new int[]{-1,1}) for (long at:new long[]{280,307,320}) {
            SwipeLift s=tick(sign,at);
            assertFalse(s.previewGrid(1));
            assertTrue(s.project(23,0,0,1920,1200,at+1));
            assertTrue(s.previewGrid(1));
            assertFalse(s.previewGrid(3));
            assertEquals(s.pauseDue(),s.promptDue(1));
            assertEquals(s.pauseDue(),s.stillCheck(1));
            assertFalse(s.canLead(1,at+33,true,60));
            assertFalse(s.ready(at+168));
            s.releaseAt(960+sign*288,748,at+168,false,false);
            assertFalse(s.previewGrid(1));
            assertEquals(-1,s.corner);
        }
    }

    @Test public void latePreviewRevokesOnRetreatOrFailedProjectionAndNeverOwnsTheDestination() {
        for (int mode=0;mode<5;mode++) {
            SwipeLift s=tick(-1,307);
            assertTrue(s.project(23,0,0,1920,1200,310));
            assertTrue(s.previewGrid(1));
            switch (mode) {
                case 0 -> s.move(960,748,343);
                case 1 -> s.rejectWrite();
                case 2 -> { s.pause(true); s.pause(false); }
                case 3 -> s.move(1248,748,343);
                case 4 -> {
                    s.pause(true);
                    s.releaseAt(672,748,475,false,false);
                    assertEquals(0,s.corner);
                    s.destination(false);
                    assertEquals(1,s.peerAlpha(true,1,true),0);
                }
            }
            assertFalse(s.previewGrid(1,0));
        }
    }

    @Test public void aLongerDiagonalKeepsTheCompactPreviewButNotTheShortPauseClock() {
        for (int sign:new int[]{-1,1}) {
            SwipeLift s=tick(sign,221);
            assertTrue(s.project(23,0,0,1920,1200,224));
            assertTrue(s.previewGrid(1));
            int side=s.corner;
            for (int y:new int[]{600,570}) {
                long time=y==600 ? 282 : 310;
                assertFalse(s.move(960+sign*370,y,time));
                assertTrue(s.project(23,0,0,1920,1200,time+3));
                assertEquals(s.pauseDue(),s.promptDue(1));
                assertFalse(s.previewGrid(1));
                assertTrue(s.previewGrid(1,side));
                assertFalse(s.previewGrid(1,1-side));
                assertFalse(s.previewGrid(3,side));
                assertFalse(s.canLead(1,time+34,true,60));
                assertFalse(s.ready(time+100));
            }
            s.releaseAt(960+sign*370,570,440,false,false);
            assertFalse(s.previewGrid(1,side));
            assertEquals(-1,s.corner);
        }
    }

    @Test public void continuedPreviewStillRequiresAValidLiveProjection() {
        for (int mode=0;mode<5;mode++) {
            SwipeLift s=tick(-1,221);
            assertTrue(s.project(23,0,0,1920,1200,224));
            assertTrue(s.previewGrid(1));
            s.move(590,600,283);
            assertTrue(s.project(23,0,0,1920,1200,288));
            assertTrue(s.previewGrid(1,0));
            switch (mode) {
                case 0 -> s.move(960,820,302);
                case 1 -> s.rejectWrite();
                case 2 -> { s.pause(true); s.pause(false); }
                case 3 -> s.clear();
                case 4 -> s.move(1330,600,302);
            }
            assertFalse(s.previewGrid(1,0));
        }
    }

    @Test public void shortStopNeedsTheDrawnDirectionCurrentPoseAndDetector() {
        for (int sign:new int[]{-1,1}) {
            SwipeLift s=tick(sign,181);
            assertEquals(245,s.pauseDue());
            assertEquals(221,s.promptDue(1));
            assertEquals(245,s.promptDue(3));
            assertFalse(s.canPrompt(1,221,true));
            assertTrue(s.project(23,0,0,1920,1200,190));
            assertFalse(s.canPrompt(1,220,true));
            assertFalse(s.canPrompt(1,221,false));
            assertFalse(s.canPrompt(3,221,true));
            assertTrue(s.canPrompt(1,221,true));
            assertFalse(s.canPrompt(1,245,true));
            s.promptRequested(221);
            assertFalse(s.ready(231));
            s.pause(true);
            assertFalse(s.ready(220));
            assertTrue(s.ready(221));
            s.releaseAt(960+sign*288,748,228,false,false);
            assertEquals(sign>0?1:0,s.corner);
            s.destination(false);
            assertEquals(-1,s.corner);
        }
    }

    @Test public void quickStopCreditGoesAwayOnPauseLossMotionOrRejectedWrite() {
        for (int mode=0;mode<4;mode++) {
            SwipeLift s=tick(1,181);
            assertTrue(s.project(23,0,0,1920,1200,190));
            if (mode==0) {
                s.rejectWrite();
                assertFalse(s.canPrompt(1,221,true));
                continue;
            }
            s.promptRequested(221);
            s.pause(true);
            if (mode==1) {
                s.pause(false);
                s.pause(true);
            } else if (mode==2) s.move(1250,726,223);
            else s.move(672,748,223);
            assertFalse(s.ready(228));
        }
    }

    @Test public void promptDoesNotShortenLongOrUnsettledStrokes() {
        long prev=0;
        for (long at=150;at<=310;at++) {
            SwipeLift s=tick(-1,at);
            long quiet=s.promptDue(1)-at;
            assertTrue(quiet>=40 && quiet<=64 && quiet>=prev);
            if (at>=280) assertEquals(64,quiet);
            prev=quiet;
        }
        SwipeLift s=tick(1,186);
        s.move(1286,698,202);
        assertTrue(s.promptDue(1)>=242);
        s.move(960,680,207);
        assertEquals(-1,s.promptDue(1));
        s=portraitStroke(600,869,1280,false);
        assertEquals(s.pauseDue(),s.promptDue(0));
        assertEquals(s.pauseDue(),s.promptDue(1));
    }

    @Test public void stillCheckIsOnlyAnOpportunityForARealPaintedStop() {
        for (int side:new int[]{-1,1}) {
            SwipeLift s=tick(side,181);
            assertEquals(215,s.stillCheck(1));
            assertFalse(s.canLead(1,215,true,60));
            assertTrue(s.project(23,0,0,1920,1200,190));
            for (float hz:new float[]{0,58,62,90,Float.NaN})
                assertFalse(s.canLead(1,215,true,hz));
            assertFalse(s.canLead(1,215,false,60));
            assertFalse(s.canLead(3,215,true,60));
            assertFalse(s.canLead(1,214,true,60));
            assertTrue(s.canLead(1,215,true,60));
            assertFalse(s.canLead(1,221,true,60));
            assertTrue(s.canPrompt(1,221,true));
            s.promptRequested(215);
            assertFalse(s.ready(222));
            s.pause(true);
            assertFalse(s.ready(214));
            assertTrue(s.ready(215));
            s.pause(false);
            assertFalse(s.ready(222));
            s.move(960,748,223);
            assertEquals(-1,s.stillCheck(1));
            assertFalse(s.canLead(1,224,true,60));
        }
    }

    @Test public void aSingleNewMoveOrRejectedProjectionDisablesTheExtraCheck() {
        SwipeLift s=tick(1,181);
        assertTrue(s.project(23,0,0,1920,1200,190));
        s.move(1249,748,207);
        assertEquals(221,s.stillCheck(1));
        assertFalse(s.canLead(1,215,true,60));
        assertTrue(s.canPrompt(1,221,true));
        s=tick(1,181);
        assertTrue(s.project(23,0,0,1920,1200,190));
        s.rejectWrite();
        assertFalse(s.canLead(1,215,true,60));
        s.releaseAt(1248,748,222,false,false);
        assertEquals(-1,s.corner);
        assertEquals(-1,s.stillCheck(1));
    }

    @Test public void extraCheckTapersOutWithoutShorteningTheOrdinaryDeadline() {
        long previous=0;
        for (long at=140;at<=320;at++) {
            SwipeLift s=tick(-1,at);
            long wait=s.stillCheck(1)-at;
            assertTrue(wait>=34 && wait>=previous && wait<=64);
            assertTrue(s.promptDue(1)-s.stillCheck(1)<=6);
            assertTrue(s.stillCheck(1)<=s.promptDue(1));
            assertEquals(at+64,s.pauseDue());
            if (at>=280) assertEquals(64,wait);
            previous=wait;
        }
        SwipeLift upright=portraitStroke(600,869,1280,false);
        assertEquals(upright.pauseDue(),upright.stillCheck(0));
        assertEquals(upright.pauseDue(),upright.stillCheck(1));
    }

    @Test public void earlyDetectorCannotAuthorizeAnAlreadyQueuedUpOrRetreat() {
        for (int mode=0;mode<4;mode++) {
            SwipeLift s=tick(1,181);
            assertTrue(s.project(23,0,0,1920,1200,191));
            assertTrue(s.canLead(1,215,true,60));
            s.promptRequested(215);
            s.pause(true);
            s.releaseAt(mode==1?960:1248,748,mode==0?214:226,false,false);
            assertEquals(mode<2?-1:1,s.corner);
            s.destination(mode==3);
            assertEquals(mode==3?1:-1,s.corner);
        }
    }

    @Test public void measuredThumbStopStartsAtTheLastRealSampleNotThePrediction() {
        for (int sign:new int[]{-1,1}) for (int lag=1;lag<=12;lag++) {
            SwipeLift s=tick(sign,190);
            s.original(960+sign*288,748,190-lag,190);
            long due=224-Math.min(6,lag);
            assertEquals(due,s.stillCheck(1));
            assertTrue(due-(190-lag)>=34);
            assertEquals(230,s.promptDue(1));
            assertEquals(254,s.pauseDue());
            assertFalse(s.canLead(1,due,true,60));
            assertTrue(s.project(23,0,0,1920,1200,201));
            assertFalse(s.canLead(1,due-1,true,60));
            assertFalse(s.canLead(1,due,false,60));
            assertFalse(s.canLead(1,due,true,90));
            assertTrue(s.canLead(1,due,true,60));
            s.promptRequested(due);
            assertFalse(s.ready(235));
            s.pause(true);
            s.releaseAt(960+sign*288,748,due-1,false,false);
            assertEquals(-1,s.corner);
        }
    }

    @Test public void latePaintOnlyOpensTheAlreadyDueCheckNotTheDrop() {
        for (int sign:new int[]{-1,1}) {
            SwipeLift s=tick(sign,190);
            s.original(960+sign*288,748,185,190);
            long due=s.stillCheck(1);
            assertEquals(219,due);
            assertFalse(s.dueOnPaint(1,due,220));
            assertTrue(s.project(23,0,0,1920,1200,214));
            assertFalse(s.dueOnPaint(1,due,due-1));
            assertTrue(s.dueOnPaint(1,due,due));
            assertTrue(s.dueOnPaint(1,due,220));
            assertTrue(s.dueOnPaint(1,due,229));
            assertFalse(s.dueOnPaint(1,due,230));
            assertFalse(s.dueOnPaint(1,230,230));
            assertFalse(s.dueOnPaint(1,due-1,220));
            assertFalse(s.dueOnPaint(1,-1,220));
            assertFalse(s.dueOnPaint(3,due,220));
            assertFalse(s.canLead(1,220,false,60));
            assertFalse(s.canLead(1,220,true,90));
            assertEquals(254,s.pauseDue());
            s.promptRequested(220);
            assertFalse(s.ready(235));
            s.releaseAt(960+sign*288,748,235,false,false);
            assertEquals(-1,s.corner);
            assertFalse(s.dueOnPaint(1,due,236));
        }
    }

    @Test public void delayedDrawCannotRescueAnInvalidOrReplacedSample() {
        for (int v=0;v<7;v++) {
            SwipeLift s=tick(1,190);
            if (v!=0) s.original(1248,748,185,190);
            assertTrue(s.project(23,0,0,1920,1200,196));
            long due=s.stillCheck(1);
            switch (v) {
                case 1 -> s.rejectWrite();
                case 2 -> s.pause(true);
                case 3 -> { s.pause(true); s.pause(false); }
                case 4 -> s.move(1248,748,203);
                case 5 -> s.move(960,800,207);
                case 6 -> s.clear();
            }
            assertFalse(s.dueOnPaint(1,due,225));
        }
    }

    @Test public void physicalClockCreditCannotOutliveItsBatchOrCrossLanes() {
        for (int i=0;i<9;i++) {
            SwipeLift s=tick(1,190);
            s.original(1248,748,185,190);
            assertEquals(219,s.stillCheck(1));
            assertEquals(0,s.sampleLead(3));
            switch (i) {
                case 0 -> s.original(1248,748,177,190);
                case 1 -> s.original(1248,748,191,190);
                case 2 -> s.original(1248,748,185,191);
                case 3 -> s.original(672,748,185,190);
                case 4 -> s.original(1249,748,185,190);
                case 5 -> s.original(1248,747,185,190);
                case 6 -> s.move(1248,748,191);
                case 7 -> s.clear();
                case 8 -> { s.pause(true); s.pause(false); }
            }
            assertEquals(0,s.sampleLead(1));
        }
        for (int at:new int[]{142,201,252}) {
            SwipeLift s=tick(1,at);
            s.original(1248,748,at-5,at);
            assertEquals(tick(1,at).stillCheck(1),s.stillCheck(1));
        }
    }

    private SwipeLift predictedThumb(int sign,int variant) {
        SwipeLift s=tick(sign,181);
        s.move(960+sign*296,735,190);
        if (variant!=1) s.original(960+sign*288,748,variant==2 ? 176 : 185,190);
        assertTrue(s.project(23,0,0,1920,1200,201));
        assertTrue(s.canLead(1,224,true,60));
        if (variant!=3) s.promptRequested(224);
        if (variant!=4) s.pause(true);
        return s;
    }

    @Test public void physicalStopPreservesOnlyAnAlreadyEarnedPrompt() {
        for (int sign:new int[]{-1,1}) {
            SwipeLift s=predictedThumb(sign,0);
            assertTrue(s.ready(227));
            s.releaseAt(960+sign*288,748,227,false,false);
            assertEquals(31,s.releaseProof());
            assertEquals(0,s.releaseBlocks());
            assertEquals(sign<0?0:1,s.corner);
            s.destination(false);
            assertEquals(-1,s.corner);
            s.clear();
            assertEquals(0,s.releaseProof());
        }
    }

    @Test public void missingEvidenceRetreatAndQueuedUpCannotKeepPrompt() {
        for (int v=1;v<=11;v++) {
            SwipeLift s=predictedThumb(-1,v);
            if (v==5) s.move(664,735,225);
            if (v==6) s.rejectWrite();
            if (v==7) { s.pause(false); s.pause(true); }
            s.releaseAt(v==8 ? 960 : v==9 ? 1248 : 672,v==10 ? 760 : 748,
                    v==11 ? 223 : 227,false,false);
            assertEquals("case "+v,-1,s.corner);
            assertNotEquals(0,s.releaseBlocks());
            assertEquals(0,s.releaseProof()&16);
        }
    }

    @Test public void shortDiagonalArmsBothDirectionsAndCancelsAtCentre() {
        for (int dir:new int[]{-1,1}) {
            SwipeLift s=new SwipeLift();
            assertTrue(s.begin(23,1920,1200,1.75f,960,960));
            s.reachable(960,0);
            s.project(23,0,0,1920,1200,0);
            s.move(960+dir*370,600,205);
            assertEquals(dir<0?0:1,s.corner);
            assertEquals(dir<0,s.leftTarget());
            assertTrue(s.quickReach());
            assertTrue(s.waitForLanding());
            assertTrue(s.fadePeers());
            assertEquals(dir>0,s.rightReach());
            assertEquals(269,s.pauseDue());
            assertFalse(s.ready(290));
            s.pause(true);
            assertTrue(s.ready(290));
            s.move(960,600,303);
            assertFalse(s.fadePeers());
            assertFalse(s.quickReach());
            s.releaseAt(960,600,310,false,false);
            assertEquals(-1,s.corner);
        }
    }

    @Test public void shortQuickDiagonalUsesFasterSettleOnlyWithPause() {
        for (boolean pause:new boolean[]{false,true}) {
            SwipeLift s=new SwipeLift();
            assertTrue(s.begin(23,1920,1200,1.75f,960,960));
            s.reachable(960,0);
            s.project(23,0,0,1920,1200,0);
            s.move(1330,600,180);
            s.pause(pause);
            s.releaseAt(1330,600,290,false,false);
            assertEquals(pause?1:-1,s.corner);
            assertEquals(pause?118:160,s.landingMs());
            assertEquals(pause,s.waitForLanding());
        }
    }

    private static SwipeLift releasedReach() { return releasedReach(290); }

    private static SwipeLift releasedReach(int up) {
        SwipeLift s=new SwipeLift();
        assertTrue(s.begin(23,1920,1200,1.75f,960,960));
        s.reachable(960,0);
        s.project(23,0,0,1920,1200,0);
        s.move(1330,600,180);
        s.pause(true);
        assertTrue(s.project(23,40,50,1600,1000,264));
        s.releaseAt(1330,600,up,false,false);
        return s;
    }

    @Test public void compactReachSpreadsTheMiddleWithoutExtendingTheDeadline() {
        for (boolean portrait:new boolean[]{false,true}) {
            int id=portrait ? 42 : 23;
            SwipeLift s=portrait ? portraitStroke(600,869,1280,true) : releasedReach();
            if (portrait) {
                s.pause(true);
                s.project(42,0,0,1200,1920,246);
                s.releaseAt(869,1280,290,false,false);
            }
            s.paceReach(portrait ? 0 : 1,60,1);
            assertFalse(s.reachClock());
            s.destination(true);
            assertTrue(s.reachClock());
            assertFalse(s.paced());
            assertEquals(118,s.landingMs());
            float previous=0,travel=0;
            for (int dt=0;dt<=118;dt++) {
                assertTrue(s.project(id,0,0,s.width,s.height,290+dt));
                if (dt==0) travel=s.ty-70;
                else {
                    assertTrue(previous>=s.ty);
                    assertTrue(previous-s.ty<=travel/96+.01);
                }
                previous=s.ty;
            }
            assertEquals(70,previous,.01);
            s.destination(false);
            assertFalse(s.reachClock());
        }
    }

    private static SwipeLift pacedPocket() {
        SwipeLift s=pocket(false);
        assertEquals(118,s.landingMs());
        return s;
    }

    private static SwipeLift pocket(boolean green) {
        SwipeLift s=new SwipeLift();
        assertTrue(s.begin(23,1920,1200,1.75f,960,960));
        s.reachable(960,0);
        s.project(23,0,0,1920,1200,0);
        s.move(1248,748,180);
        s.pause(true);
        s.project(23,0,0,1920,1200,265);
        s.releaseAt(1248,748,290,false,false);
        s.paceReach(1,60,1);
        s.tuneReach(294,green);
        s.destination(true);
        assertTrue(s.reachClock());
        return s;
    }

    private static float fraction(SwipeLift s,int age,float origin) {
        assertTrue(s.project(23,0,0,1920,1200,290+age));
        return (origin-s.ty)/(origin-70);
    }

    @Test public void releaseSavingFadesAcrossTheOldCutoffAndBackToTheHostClock() {
        for (int i=0;i<=100;i++) {
            float speed=i/100f;
            int last=SwipeLift.releaseDuration(619,speed,189);
            for (int px=620;px<=815;px++) {
                int ms=SwipeLift.releaseDuration(px,speed,189);
                assertTrue(ms>=last && ms<=last+1);
                assertTrue(ms>=102 && ms<=118);
                if (i>0) assertTrue(ms<=SwipeLift.releaseDuration(px,(i-1)/100f,189));
                if (px>=809 || i==0) assertEquals(118,ms);
                last=ms;
            }
        }
        assertEquals(102,SwipeLift.releaseDuration(621,1,189));
        assertEquals(118,SwipeLift.releaseDuration(621,1,0));
        assertEquals(118,SwipeLift.releaseDuration(Float.NaN,1,189));
        assertEquals(118,SwipeLift.releaseDuration(690,Float.NaN,189));
    }

    @Test public void quickPocketKeepsTheOldPeakAndWaitsForAnActualEndPose() {
        SwipeLift s=pocket(true);
        int ms=s.landingMs();
        assertTrue(ms>102 && ms<118);
        int page=ms-Math.max(0,108-ms);
        assertEquals(page,s.alignPage(23,350,306,1,false));
        assertEquals(page,s.alignSettle(23,350,307,1));
        float origin=s.ty,prev=0;
        for (int age=0;age<ms;age++) {
            float v=fraction(s,age,origin);
            assertTrue(v>=prev && v-prev<=1f/96+.00001f);
            assertFalse(s.canCommitReach(23,290+age));
            prev=v;
        }
        assertEquals(1,fraction(s,ms,origin),0);
        assertTrue(s.canCommitReach(23,290+ms));
        assertFalse(s.canStageReach(23,290+ms));
        assertTrue(s.settle(23,true,290+ms));
        assertTrue(s.canStageReach(23,290+ms));
    }

    @Test public void longerTripsLeaveTheLastProjectionTimeToReachTheCompositor() {
        int last=0;
        for (int y=570;y<=748;y++) {
            SwipeLift s=new SwipeLift();
            assertTrue(s.begin(23,1920,1200,1.75f,960,960));
            s.reachable(960,0);
            assertFalse(s.project(23,0,0,1920,1200,0)); // anchor only, no travel yet
            s.move(1248,y,180);
            s.pause(true);
            assertTrue(s.project(23,0,0,1920,1200,265));
            s.releaseAt(1248,y,290,false,false);
            s.paceReach(1,60,1);
            s.tuneReach(294,true);
            s.destination(true);
            int ms=s.landingMs();
            int page=s.alignPage(23,350,306,1,false);
            assertTrue(page>=last && (last==0 || page-last<=2));
            assertTrue(page>=ms-6 && page<=ms);
            if (ms>=108) assertEquals(ms,page);
            assertEquals(page,s.alignSettle(23,350,308,1));
            last=page;
        }
        assertTrue(last>=108 && last<118);
    }

    @Test public void acceleratedPocketStillSpreadsLateStepsAndHonorsCancellation() {
        SwipeLift s=pocket(true);
        s.alignPage(23,350,294,1,false);
        s.alignSettle(23,350,295,1);
        float origin=s.ty;
        float a=fraction(s,17,origin),b=fraction(s,43,origin);
        assertEquals(.20f,b-a,.00001f);
        assertEquals(b,fraction(s,43,origin),0);
        assertTrue(s.reachCorrection()>0);
        s.destination(false);
        assertFalse(s.canCommitReach(23,408));
        assertFalse(s.reachClock());
        assertEquals(160,s.pageDuration());
    }

    @Test public void spreadALateSecondTickAcrossTheRestOfTheTrip() {
        SwipeLift s=pacedPocket(),reference=pacedPocket();
        s.alignPage(23,350,294,1,false);
        s.alignSettle(23,350,295,1);
        float origin=s.ty;
        float a=fraction(s,17,origin),b=fraction(s,43,origin);
        assertEquals(a,fraction(reference,17,origin),.00001f);
        assertTrue(fraction(reference,43,origin)-a>.26f);
        assertEquals(.20f,b-a,.00001f);
        assertEquals(b,fraction(s,42,origin),0);
        assertEquals(b,fraction(s,43,origin),0);
        float last=b;
        for (int age:new int[]{60,77,94,111,118}) {
            float v=fraction(s,age,origin);
            assertTrue(v>last && v-last<=.2001f);
            assertTrue(v<=fraction(reference,age,origin)+.00001f);
            last=v;
        }
        assertEquals(1,last,0);
        assertTrue(s.reachCorrection()>0);
        assertTrue(s.canCommitReach(23,408));
        s.clear();
        assertEquals(0,s.reachCorrection());
    }

    @Test public void normalCadenceAndLateTailRetainTheirCurve() {
        for (int step=15;step<=18;step++) {
            SwipeLift s=pacedPocket(),ref=pacedPocket();
            s.alignPage(23,350,294,1,false);
            s.alignSettle(23,350,295,1);
            float origin=s.ty;
            for (int age=0;age<=60;age+=step)
                assertEquals(fraction(ref,age,origin),fraction(s,age,origin),0);
            assertEquals(fraction(ref,96,origin),fraction(s,96,origin),0);
            assertEquals(1,fraction(s,118,origin),0);
            assertEquals(0,s.reachCorrection());
        }
    }

    @Test public void missingTickNeverBorrowsFromAnotherGestureOrExtendsLanding() {
        for (int start=0;start<=56;start+=4) for (int gap=19;gap<=56;gap++) {
            SwipeLift s=pacedPocket(),ref=pacedPocket();
            s.alignPage(23,350,294,1,false);
            s.alignSettle(23,350,295,1);
            float origin=s.ty,prev=fraction(s,start,origin);
            for (int age=start+gap;age<118;age+=17) {
                float v=fraction(s,age,origin);
                assertTrue(v>=prev && v<=fraction(ref,age,origin)+.00001f);
                assertTrue(s.reachCorrection()<=140);
                assertFalse(s.canCommitReach(23,290+age));
                prev=v;
            }
            assertEquals(1,fraction(s,118,origin),0);
            s.destination(false);
            assertFalse(s.canCommitReach(23,408));
        }
    }

    @Test public void olderFrameOrSecondSimulatorCannotReverseTheReach() {
        SwipeLift s=releasedReach();
        s.paceReach(1,59.94f,1);
        s.destination(true);
        assertTrue(s.project(23,200,100,1200,750,356));
        float y=s.ty+100;
        for (long time:new long[]{356,344,351,356}) {
            assertTrue(s.project(23,50,60,1600,1000,time));
            assertEquals(y,s.ty+60,.01);
        }
        s.clear();
        assertFalse(s.reachClock());
    }

    @Test public void unsupportedReachAndLeftRetainOriginalTiming() {
        for (int[] params:new int[][]{{1,90,1},{1,58,1},{3,60,1},{1,60,0},{1,60,2}}) {
            SwipeLift s=releasedReach();
            s.paceReach(params[0],params[1],params[2]);
            s.destination(true);
            assertFalse(s.reachClock());
        }
        SwipeLift s=portraitStroke(600,331,1280,true);
        s.pause(true);
        s.project(42,0,0,1200,1920,244);
        s.releaseAt(331,1280,290,false,false);
        s.paceReach(0,60,1);
        s.destination(true);
        assertTrue(s.leftTarget());
        assertFalse(s.reachClock());
    }

    @Test public void fastReachAlignsBothClocksWithoutRaisingPeakSpeed() {
        int previous=92,previousHost=86;
        for (int up=290;up<=360;up++) {
            SwipeLift s=releasedReach(up);
            s.paceReach(1,60,1);
            s.tuneReach(up+6,true);
            s.destination(true);
            int ms=s.landingMs();
            assertTrue(ms>=previous && ms<=118);
            if (up<=305) assertEquals(92,ms);
            if (up>=350) assertEquals(118,ms);
            previous=ms;
            int host=ms-Math.min(6,Math.max(0,108-ms));
            assertTrue(host>=previousHost && host-previousHost<=2);
            previousHost=host;
            assertEquals(host,s.alignPage(23,350,up+14,1,false));
            assertEquals(host,s.alignSettle(23,350,up+20,1));
            assertEquals(ms,s.landingMs());
            float x=0,y=0;
            for (int dt=0;dt<=ms;dt++) {
                assertTrue(s.project(23,0,0,1920,1200,up+dt));
                if (dt!=0) {
                    assertTrue(y>=s.ty && x<=s.tx);
                    assertTrue(Math.hypot(s.tx-x,y-s.ty)<=620.0/96+.001);
                }
                x=s.tx; y=s.ty;
            }
            assertEquals(70,y,.01f);
            assertFalse(s.canStageReach(23,up+ms));
            assertTrue(s.settle(23,true,up+ms+10));
            assertTrue(s.canStageReach(23,up+ms+11));
            assertFalse(s.canStageReach(24,up+ms+11));
        }
    }

    @Test public void aNinetySixMsReachIsNotThePhysicalEdgeShortcut() {
        boolean found=false;
        for (int up=305;up<350;up++) {
            SwipeLift s=releasedReach(up);
            s.paceReach(1,60,1);
            s.tuneReach(up+4,true);
            s.destination(true);
            if (s.landingMs()!=96) continue;
            found=true;
            assertFalse(s.paced());
            assertTrue(s.reachClock());
            assertEquals(90,s.alignPage(23,350,up+12,1,false));
            assertEquals(90,s.alignSettle(23,350,up+12,1));
            assertTrue(s.project(23,0,0,1920,1200,up+96));
            assertFalse(s.canStartCover(23,up+96,0));
            assertFalse(s.canStageReach(23,up+96));
            assertTrue(s.settle(23,true,up+97));
            assertTrue(s.canStageReach(23,up+98));
        }
        assertTrue(found);
    }

    @Test public void tripClockIsBoundedByDistanceAndReleaseSpeed() {
        for (int speed=0;speed<=100;speed++) {
            int last=88;
            for (int px=0;px<=620;px++) {
                int ms=SwipeLift.tripDuration(px,speed*.01f);
                assertTrue(ms>=last && ms<=118);
                assertTrue(px/(double)Math.min(96,ms-6)<=620.0/96);
                if (speed==0) assertEquals(118,ms);
                if (speed>0) assertTrue(ms<=SwipeLift.tripDuration(px,(speed-1)*.01f));
                last=ms;
            }
        }
        assertEquals(118,SwipeLift.tripDuration(Float.NaN,1));
        assertEquals(118,SwipeLift.tripDuration(621,1));
        assertEquals(118,SwipeLift.tripDuration(530,-1));
        assertEquals(102,SwipeLift.tripDuration(620,1));
    }

    @Test public void adaptiveReachRequiresCurrentGreenProjectionAndPromptDelivery() {
        for (int i=0;i<6;i++) {
            SwipeLift s=releasedReach();
            s.paceReach(1,i==3?90:60,i==4?2:1);
            if (i==5) s.rejectWrite();
            s.tuneReach(i==0?289:i==1?307:290,i!=2);
            assertEquals(118,s.landingMs());
        }
        SwipeLift s=releasedReach();
        s.paceReach(1,60,1);
        s.tuneReach(306,true);
        assertEquals(92,s.landingMs());
        s.destination(false);
        assertEquals(160,s.landingMs());
        assertFalse(s.reachClock());
        assertFalse(s.canBridge(23));
    }

    private static SwipeLift rapid() {
        SwipeLift s=releasedReach();
        s.paceReach(1,60,1);
        s.tuneReach(293,true);
        s.destination(true);
        return s;
    }

    @Test public void pagerAndAnimatorShareOnlyActualReleaseCredit() {
        for (int age=0;age<=20;age++) {
            SwipeLift s=rapid();
            int expected=92-(age<=16 ? Math.min(age,6) : 0);
            assertEquals(expected,s.alignPage(23,350,290+age,1,false));
            assertEquals(expected,s.alignSettle(23,320,313,1));
            assertEquals(expected,s.pageDuration());
            assertEquals(92,s.landingMs());
            assertFalse(s.paced()); // not the edge-drop profile
            s.clear();
            assertEquals(160,s.pageDuration());
        }
    }

    private static SwipeLift rollEnd(int at,boolean green,int x,int y) {
        SwipeLift s=rolling(1);
        s.releaseAt(x,y,at,false,false);
        s.paceReach(1,60,1);
        s.tuneReach(at+4,green);
        s.destination(true);
        return s;
    }

    @Test public void rollingVelocityCarriesAcrossTheSeamWithoutMovingTheDeadline() {
        int last=501;
        for (int dt=1;dt<=64;dt++) {
            SwipeLift s=rollEnd(265+dt,true,1278,726);
            assertTrue(s.carryPermille()>0 && s.carryPermille()<=last);
            last=s.carryPermille();
            int end=s.landingMs();
            float start=s.ty,prev=start;
            s.alignPage(23,350,270+dt,1,false);
            s.alignSettle(23,350,271+dt,1);
            for (int i=0;i<=end;i++) {
                assertTrue(s.project(23,0,0,1920,1200,265+dt+i));
                if (i==0) assertEquals(start,s.ty,.01);
                if (i==1) assertTrue(start-s.ty>.1f);
                assertTrue(s.ty<=prev && prev-s.ty<=(start-70)/96+.01f);
                prev=s.ty;
                assertEquals(i==end,s.canCommitReach(23,265+dt+i));
            }
            assertEquals(70,s.ty,.01);
            assertTrue(s.settle(23,true,265+dt+end));
            s.clear();
            assertEquals(0,s.carryPermille());
        }
    }

    @Test public void velocityCannotReplaceARealConfirmedShortRoll() {
        assertEquals(0,rollEnd(265,true,1278,726).carryPermille());
        assertEquals(0,rollEnd(330,true,1278,726).carryPermille());
        assertEquals(0,rollEnd(295,false,1278,726).carryPermille());
        assertEquals(0,rollEnd(295,true,1264,736).carryPermille());
        assertEquals(0,rollEnd(295,true,1278,738).carryPermille());
        SwipeLift s=rollEnd(295,true,1278,726);
        assertTrue(s.carryPermille()>0);
        s.destination(false);
        assertFalse(s.canBridge(23));
        assertFalse(s.reachClock());
    }

    @Test public void gridPeerTypesMustBelongToTheSameTaskViewFamily() {
        class Task {}
        class Group extends Task {}
        class Desktop extends Task {}
        class Child extends Group {}
        class Other extends Task {}
        for (Class<?> peer:new Class<?>[]{Task.class,Group.class,Desktop.class})
            assertTrue(SwipeLift.peerType(Task.class,peer,Group.class,Desktop.class));
        for (Class<?> peer:new Class<?>[]{null,Child.class,Other.class,Object.class})
            assertFalse(SwipeLift.peerType(Task.class,peer,Group.class,Desktop.class));
        assertFalse(SwipeLift.peerType(Task.class,Group.class,null,null));
        assertFalse(SwipeLift.peerType(Task.class,Child.class,Child.class,null));
    }

    private static SwipeLift openingPocket(int age) {
        SwipeLift s=pocket(true);
        s.alignPage(23,350,294,1,false);
        s.alignSettle(23,350,295,1);
        assertTrue(s.project(23,0,0,1920,1200,290+age));
        return s;
    }

    private static SwipeLift firstLandStep(int age,int delay) {
        SwipeLift s=pocket(true);
        s.alignPage(23,350,294,1,false);
        s.alignSettle(23,350,295,1);
        assertEquals(0,s.landStep(23,290+age,290+age+delay));
        assertTrue(s.project(23,0,0,1920,1200,290+age));
        return s;
    }

    @Test public void landscapeFirstAdvancingTickCanUseElapsedTimeButNotStealTheNextStep() {
        for (int[] pulse:new int[][]{{9,11,18},{10,15,19},{7,12,15}}) {
            int frame=290+pulse[1],receipt=290+pulse[2];
            SwipeLift s=firstLandStep(pulse[0],0);
            float origin=pocket(true).ty;
            SwipeLift old=openingPocket(pulse[0]);
            assertTrue(old.project(23,0,0,1920,1200,frame));
            int ms=s.landStep(23,frame,receipt);
            assertTrue(ms>0 && ms<=4 && frame+ms<=receipt);
            assertTrue(s.project(23,0,0,1920,1200,frame));
            float first=s.ty;
            assertTrue(first<old.ty);
            assertEquals(0,s.landStep(23,frame,receipt+1));
            assertEquals(0,s.openingCredit(23,frame,receipt+2));
            assertTrue(s.project(23,0,0,1920,1200,frame));
            assertEquals(first,s.ty,0);
            assertTrue(s.project(23,0,0,1920,1200,frame+16));
            assertTrue((origin-first)*2<=origin-s.ty+.01f);
            assertTrue(old.project(23,0,0,1920,1200,frame+16));
            assertEquals(old.ty,s.ty,.001f);
        }
    }

    @Test public void landscapeStepRejectsRevokedUnpairedAndStaleWrites() {
        for (int i=0;i<11;i++) {
            SwipeLift s=firstLandStep(9,i==0 ? 3 : 0);
            switch (i) {
                case 1 -> s.rejectWrite();
                case 2 -> s.destination(false);
                case 3 -> s.settle(23,true,300);
                case 4 -> s.clear();
                case 5 -> assertTrue(s.openingCredit(23,299,308)>0);
            }
            int frame=i==6 ? 299 : i==7 ? 306 : 301;
            int now=i==8 ? 303 : i==9 ? 312 : 308;
            assertEquals("case "+i,0,s.landStep(i==10 ? 24 : 23,frame,now));
        }
        assertEquals(0,openingPocket(9).landStep(23,301,308));
    }

    @Test public void landscapeStepPreservesTheReleaseDeadlineAcrossShortPulses() {
        int hits=0;
        for (int age=6;age<=12;age++) for (int gap=1;gap<=6;gap++) for (int lag=3;lag<=10;lag++) {
            SwipeLift s=firstLandStep(age,0);
            int t=290+age+gap;
            int ms=s.landStep(23,t,t+lag);
            assertTrue(ms<=lag/2 && ms<=4);
            assertTrue(s.project(23,0,0,1920,1200,t));
            if (ms>0) hits++;
            assertEquals(0,s.landStep(23,t+2,t+lag+3));
            float before=s.ty;
            for (int next=t+1;next<=290+s.landingMs();next++) {
                assertTrue(s.project(23,0,0,1920,1200,next));
                assertTrue(s.ty<=before);
                before=s.ty;
                assertEquals(next==290+s.landingMs(),s.canCommitReach(23,next));
            }
            assertEquals(70,s.ty,.01f);
        }
        assertTrue(hits>100);
    }

    @Test public void firstVsyncMaySpendAlreadyElapsedTimeOnce() {
        for (int age=5;age<=20;age++) {
            SwipeLift s=openingPocket(age);
            float before=s.ty;
            int ms=s.openingCredit(23,290+age-3,300+age);
            assertTrue(ms>=0 && ms<=5);
            if (age<=7) assertTrue(ms>0);
            if (age>=19) assertEquals(0,ms);
            assertEquals(before,s.ty,0);
            assertTrue(s.project(23,0,0,1920,1200,290+age-3));
            if (ms>0) assertTrue(s.ty<before);
            else assertEquals(before,s.ty,0);
            float step=s.ty;
            if (ms>0) assertEquals(0,s.openingCredit(23,290+age,301+age));
            assertTrue(s.project(23,0,0,1920,1200,290+age));
            assertEquals(step,s.ty,0);
            for (int i=age+1;i<=s.landingMs();i++) {
                assertTrue(s.project(23,0,0,1920,1200,290+i));
                assertTrue(s.ty<=step);
                step=s.ty;
                assertEquals(i==s.landingMs(),s.canCommitReach(23,290+i));
            }
            assertEquals(70,s.ty,.01);
        }
    }

    @Test public void openingCannotBorrowTheSecondStepsDistance() {
        int hits=0;
        for (int age=1;age<=20;age++) for (int lag=0;lag<=Math.min(8,age);lag++) {
            SwipeLift s=openingPocket(age);
            long stamp=290+age-lag;
            int ms=s.openingCredit(23,stamp,290+age+12);
            if (ms==0) continue;
            hits++;
            float origin=pocket(true).ty;
            assertTrue(s.project(23,0,0,1920,1200,stamp));
            float first=origin-s.ty;
            assertTrue(s.project(23,0,0,1920,1200,stamp+16));
            assertTrue(first>0 && first*2<=origin-s.ty+.01f);
        }
        assertTrue(hits>30);
        assertEquals(0,openingPocket(17).openingCredit(23,298,314));
    }

    @Test public void openingCreditCannotForceAnUnconfirmedOrLateFrame() {
        assertEquals(0,openingPocket(12).openingCredit(24,302,311));
        assertEquals(0,openingPocket(12).openingCredit(23,303,311));
        assertEquals(0,openingPocket(12).openingCredit(23,302,307));
        assertEquals(0,openingPocket(12).openingCredit(23,293,311));
        assertEquals(0,openingPocket(12).openingCredit(23,302,323));
        assertEquals(0,openingPocket(0).openingCredit(23,290,312));
        for (int i=0;i<4;i++) {
            SwipeLift s=openingPocket(12);
            if (i==0) s.clear();
            if (i==1) s.rejectWrite();
            if (i==2) s.destination(false);
            if (i==3) s.settle(23,true,303);
            assertEquals(0,s.openingCredit(23,302,312));
        }
        SwipeLift s=pocket(false);
        assertEquals(0,s.openingCredit(23,302,312));
    }

    @Test public void earlyFrameCannotDuplicateAWriteOrBypassSettle() {
        SwipeLift s=rapid();
        s.alignPage(23,350,294,1,false);
        assertFalse(s.needsOpeningFrame(23,300));
        s.alignSettle(23,350,295,1);
        assertFalse(s.needsOpeningFrame(24,300));
        assertFalse(s.needsOpeningFrame(23,290));
        assertTrue(s.needsOpeningFrame(23,302));
        assertFalse(s.needsOpeningFrame(23,315));
        assertTrue(s.project(23,200,150,1152,720,302));
        assertFalse(s.needsOpeningFrame(23,304));
        assertFalse(s.canStageReach(23,304));
        assertEquals(-1,s.take(23,true,304));
    }

    @Test public void interruptedReleaseCannotLeadAnotherTask() {
        for (int scenario=0;scenario<5;scenario++) {
            SwipeLift s=rapid();
            s.alignPage(23,350,294,1,scenario==0);
            s.alignSettle(23,350,295,1);
            if (scenario==1) s.destination(false);
            if (scenario==2) s.rejectWrite();
            if (scenario==3) s.settle(23,true,300);
            if (scenario==4) s.clear();
            assertFalse(s.needsOpeningFrame(23,306));
        }
    }

    @Test public void pacedFinalPoseIsNotPermissionToSwitch() {
        SwipeLift s=releasedReach();
        s.paceReach(1,60,1);
        s.destination(true);
        s.alignPage(23,350,304,1,false);
        s.alignSettle(23,350,310,1);
        assertTrue(s.project(23,200,150,1152,720,407));
        assertFalse(s.canStageReach(23,409));
        assertTrue(s.project(23,200,150,1152,720,408));
        assertFalse(s.canStageReach(24,409));
        assertFalse(s.canStageReach(23,409));
        assertTrue(s.settle(23,true,427));
        assertTrue(s.canStageReach(23,428));
        assertFalse(s.canStageReach(23,449));
        s.rejectWrite();
        assertFalse(s.canStageReach(23,445));
    }

    private SwipeLift projectedReach() {
        SwipeLift s=new SwipeLift();
        assertTrue(s.begin(23,1920,1200,1.75f,960,960));
        s.reachable(960,0);
        s.project(23,0,0,1920,1200,0);
        s.move(1334,586,180);
        s.pause(true);
        assertTrue(s.project(23,40,50,1600,1000,244));
        return s;
    }

    @Test public void smallCompactCorrectionPreservesForwardMotionOnEachAxis() {
        SwipeLift s=projectedReach();
        float x=40+s.tx+s.crop.pad,y=50+s.ty;
        assertFalse(s.move(1339,592,260));
        assertTrue(s.project(23,100,50,1600,1000,261));
        assertEquals(x+5,100+s.tx+s.crop.pad,.01);
        assertEquals(y,50+s.ty,.01);
        // Both simulators use the same bounds; no accumulating allowance.
        assertTrue(s.project(23,150,80,1600,1000,261));
        assertEquals(y,80+s.ty,.01);
        assertFalse(s.move(1337,582,272));
        assertTrue(s.project(23,0,0,1920,1200,274));
        assertEquals(x+5,s.tx+s.crop.pad,.01);
        assertEquals(y-4,s.ty,.01);
        s.releaseAt(1337,582,290,false,false);
        assertTrue(s.project(23,0,0,1920,1200,290));
        assertEquals(x+5,s.tx+s.crop.pad,.01);
    }

    private SwipeLift firstPrediction(boolean sample) {
        SwipeLift s=new SwipeLift();
        s.begin(23,1920,1200,1.75f,960,960);
        s.reachable(960,0);
        s.project(23,0,0,1920,1200,0);
        s.move(1259.6f,730.5f,173);
        if (sample) s.original(1245,753,166,173);
        assertTrue(s.project(23,0,0,1920,1200,175));
        return s;
    }

    @Test public void shorterPredictionDoesNotReverseAnAdvancingThumb() {
        SwipeLift s=firstPrediction(true);
        float x=s.tx+s.crop.pad,y=s.ty;
        s.move(1253.6f,739.5f,190);
        s.original(1248,748,185,190);
        for (int inset:new int[]{0,40}) {
            assertTrue(s.project(23,inset,inset,1920,1200,194));
            assertTrue(s.heldPrediction());
            assertEquals(x,inset+s.tx+s.crop.pad,.01);
            assertEquals(y,inset+s.ty,.01);
        }
        assertEquals(219,s.stillCheck(1));
        assertTrue(s.canLead(1,219,true,60));
        s.promptRequested(219);
        s.pause(true);
        s.releaseAt(1248,748,235,false,false);
        s.paceReach(1,60,1);
        s.tuneReach(238,true);
        s.destination(true);
        assertEquals(7,s.releaseProof());
        assertEquals(109,s.landingMs());
        assertTrue(s.project(23,0,0,1920,1200,235));
        assertFalse(s.heldPrediction());
        assertEquals(x,s.tx+s.crop.pad,.01);
        assertEquals(y,s.ty,.01);
    }

    @Test public void predictionRequiresTwoFreshPhysicalSamplesAndASubmittedGrip() {
        for (int v=0;v<8;v++) {
            SwipeLift s=firstPrediction(v!=0);
            float y=s.ty;
            if (v==1) s.rejectWrite();
            if (v==2) s.move(1258,731,180);
            int time=v==3 ? 202 : v==7 ? 196 : 190;
            s.move(1253.6f,739.5f,time);
            if (v!=4) s.original(v==5 ? 1244 : 1248,v==6 ? 754 : 748,time-5,time);
            assertTrue(s.project(23,0,0,1920,1200,time+4));
            assertFalse(s.heldPrediction());
            assertEquals(y+9,s.ty,.01);
        }
    }

    @Test public void predictionCannotRenewOrHideALargerRetreat() {
        for (int step:new int[]{9,11}) {
            SwipeLift s=firstPrediction(true);
            float y=s.ty;
            s.move(1253.6f,730.5f+step,190);
            s.original(1248,748,185,190);
            assertTrue(s.project(23,0,0,1920,1200,194));
            assertEquals(step==9,s.heldPrediction());
            if (step==11) assertEquals(y+step,s.ty,.01);
            s.move(1249,742,207);
            s.original(1249,746,202,207);
            assertTrue(s.project(23,0,0,1920,1200,210));
            assertFalse(s.heldPrediction());
            assertTrue(s.ty>y+10);
            s.move(960,600,240);
            assertEquals(-1,s.corner);
        }
    }

    private SwipeLift widePrediction(int variant) {
        SwipeLift s=new SwipeLift();
        s.begin(23,1920,1200,1.75f,960,960);
        s.reachable(960,0);
        s.project(23,0,0,1920,1200,0);
        s.move(1260,729,176);
        if (variant!=1) s.original(variant==6 ? 1240 : 1246,751,169,176);
        s.project(23,0,0,1920,1200,177);
        return s;
    }

    @Test public void aCollapsingPredictionCanExceedStillSlopButNotChangeRelease() {
        SwipeLift s=widePrediction(0);
        float x=s.tx+s.crop.pad,y=s.ty;
        s.move(1250,744,193);
        s.original(1248,748,188,193);
        for (int inset:new int[]{0,40}) {
            assertTrue(s.project(23,inset,inset,1920,1200,194));
            assertEquals(3,s.holdKind());
            assertEquals(x,inset+s.tx+s.crop.pad,.01);
            assertEquals(y,inset+s.ty,.01);
        }
        assertEquals(222,s.stillCheck(1));
        assertTrue(s.canLead(1,222,true,60));
        s.promptRequested(222);
        s.pause(true);
        s.releaseAt(1248,748,242,false,false);
        s.paceReach(1,60,1);
        s.tuneReach(244,false);
        s.destination(true);
        assertEquals(7,s.releaseProof());
        assertEquals(118,s.landingMs());
        assertTrue(s.project(23,0,0,1920,1200,242));
        assertEquals(0,s.holdKind());
        assertEquals(x,s.tx+s.crop.pad,.01);
        assertEquals(y,s.ty,.01);
    }

    @Test public void realRetreatMissingProofAndExcessMotionStayVisible() {
        int[] reason={0,-4,-5,-7,-7,-9,-8};
        for (int v=1;v<=6;v++) {
            SwipeLift s=widePrediction(v);
            float x=s.tx+s.crop.pad,y=s.ty;
            s.move(1250,744,193);
            if (v==6) s.original(1250,744,188,193);
            else if (v!=2) s.original(v==3 ? 1245 : 1248,v==4 ? 752 : v==5 ? 751 : 748,188,193);
            assertTrue(s.project(23,0,0,1920,1200,194));
            assertEquals(reason[v],s.holdKind());
            assertEquals(x-10,s.tx+s.crop.pad,.01);
            assertEquals(y+15,s.ty,.01);
        }
    }

    @Test public void largerCorrectionCannotRenewOrGrantAPause() {
        SwipeLift s=widePrediction(0);
        s.move(1250,744,193);
        s.original(1248,748,188,193);
        s.project(23,0,0,1920,1200,194);
        assertEquals(3,s.holdKind());
        float y=s.ty;
        s.move(1249,746,199);
        assertTrue(s.project(23,0,0,1920,1200,201));
        assertEquals(-1,s.holdKind());
        assertEquals(y+17,s.ty,.01);
        s.move(960,800,222);
        s.releaseAt(960,800,242,false,false);
        assertEquals(-1,s.corner);
        assertFalse(s.canBridge(23));
    }

    @Test public void firstQuietDiagonalCorrectionOnlyHoldsTheImage() {
        SwipeLift s=new SwipeLift();
        s.begin(23,1920,1200,1.75f,960,960);
        s.reachable(960,0);
        s.project(23,0,0,1920,1200,0);
        s.move(1260,729,185);
        assertTrue(s.project(23,0,0,1920,1200,187));
        float x=s.tx+s.crop.pad,y=s.ty;
        s.move(1255,737,201);
        assertTrue(s.project(23,0,0,1920,1200,205));
        assertTrue(s.heldPrediction());
        assertEquals(2,s.holdKind());
        assertEquals(x,s.tx+s.crop.pad,.01);
        assertEquals(y,s.ty,.01);
        assertEquals(225,s.stillCheck(1));
        s.promptRequested(225);
        s.pause(true);
        s.releaseAt(1248,748,239,false,false);
        s.paceReach(1,60,1);
        s.tuneReach(242,false);
        s.destination(true);
        assertEquals(14,s.releaseProof());
        assertEquals(118,s.landingMs());
        assertTrue(s.project(23,0,0,1920,1200,239));
        assertEquals(x,s.tx+s.crop.pad,.01);
        assertEquals(y,s.ty,.01);
    }

    @Test public void quietCorrectionDoesNotHideAnAxisOrASecondStep() {
        for (int v=0;v<4;v++) {
            SwipeLift s=firstPrediction(false);
            float y=s.ty;
            int tick=v==1 ? 203 : 190;
            s.move(v==0 ? 1259.6f : 1254.6f,738.5f,tick);
            if (v==2) s.rejectWrite();
            assertTrue(s.project(23,0,0,1920,1200,tick+2));
            assertEquals(v==3,s.heldPrediction());
            if (v==3) {
                s.move(1254.6f,739.5f,206);
                assertTrue(s.project(23,0,0,1920,1200,208));
                assertFalse(s.heldPrediction());
            }
            assertEquals(y+(v==3 ? 9 : 8),s.ty,.01);
        }
    }

    @Test public void smallCorrectionCannotWalkOrLockTheGesture() {
        SwipeLift s=projectedReach();
        float y=50+s.ty;
        for (int step:new int[]{4,8}) {
            assertFalse(s.move(1334,586+step,250+step));
            assertTrue(s.project(23,0,0,1920,1200,260+step));
            assertEquals(y+(step==4 ? 0 : step),s.ty,.01);
        }
        assertTrue(s.move(960,600,280));
        assertEquals(-1,s.corner);
        s.releaseAt(960,600,292,false,false);
        assertFalse(s.canBridge(23));
        s=projectedReach();
        assertFalse(s.move(1334,592,420));
        assertTrue(s.project(23,0,0,1920,1200,425));
        assertEquals(y+6,s.ty,.01);
    }

    @Test public void slowDriftStartsFromTheLastGripAcrossBothSimulators() {
        SwipeLift s=projectedReach();
        float x=40+s.tx+s.crop.pad,y=50+s.ty;
        s.releaseAt(1316,600,451,false,false);
        s.paceHeldReach(1,59.94f,1,459,true);
        assertEquals(135,s.landingMs());
        assertFalse(s.reachClock());
        assertTrue(s.project(23,200,150,1152,720,468));
        assertEquals(x,200+s.tx+s.crop.pad,.01);
        assertEquals(y,150+s.ty,.01);
        s.destination(true);
        assertTrue(s.reachClock());
        assertEquals(135,s.alignPage(23,350,465,1,false));
        assertEquals(135,s.alignSettle(23,350,470,1));
        for (int tick:new int[]{473,489,485,510,543,542,570,586}) {
            assertTrue(s.project(23,0,0,1920,1200,tick));
            assertTrue(s.tx+s.crop.pad>=x-.01f && s.ty<=y+.01f);
            x=s.tx+s.crop.pad;
            y=s.ty;
        }
        assertEquals(70,y,.01);
        assertFalse(s.canStageReach(23,587));
        assertTrue(s.settle(23,true,595));
        assertTrue(s.canStageReach(23,596));
        s.rejectWrite();
        assertFalse(s.canStageReach(23,597));
    }

    private SwipeLift uprightHold(int x,int y) {
        SwipeLift s=portraitStroke(600,x,y,true);
        s.pause(true);
        assertTrue(s.project(42,0,0,1200,1920,246));
        return s;
    }

    @Test public void previewOrderIsForMovingDiagonalOnly() {
        for (int x:new int[]{331,600,869}) {
            SwipeLift s=portraitStroke(600,x,1280,true);
            s.pause(true);
            s.project(42,0,0,1200,1920,235);
            assertEquals(x!=600,s.stackedPreview(0));
            assertFalse(s.stackedPreview(1));
            assertFalse(s.stackedPreview(2));
            s.releaseAt(x,1280,300,false,false);
            assertFalse(s.stackedPreview(0));
            s.clear();
            assertFalse(s.stackedPreview(0));
        }
        SwipeLift s=uprightHold(869,1280);
        assertTrue(s.stackedPreview(0));
        assertFalse(s.compactRetreat());
        // Retreat past the 0.999 selection tolerance, while still compact.
        s.move(851,1320,265);
        s.project(42,0,0,1200,1920,267);
        assertTrue(s.compactRetreat());
        s.move(600,950,295);
        s.project(42,0,0,1200,1920,296);
        assertTrue(s.crop.width>=1200*.42f);
        assertTrue(s.compactRetreat());
        assertFalse(s.stackedPreview(0));
        s.move(640,1510,372);
        s.project(42,0,0,1200,1920,375);
        assertFalse(s.compactRetreat());
    }

    @Test public void centerRetreatStaysAboveUntilTheGridHasTakenOver() {
        for (boolean recents:new boolean[]{true,false}) {
            SwipeLift s=uprightHold(869,1280);
            s.move(600,950,650);
            assertTrue(s.project(42,0,0,700,1120,665));
            s.releaseAt(600,950,950,false,false);
            assertFalse(s.returnedToGrid());
            s.destination(recents);
            assertEquals(-1,s.corner);
            for (int dt:new int[]{0,30,65,90,140,160}) {
                s.project(42,0,0,700,1120,950+dt);
                assertEquals(recents && dt>=140,s.returnedToGrid());
                assertFalse(s.canBridge(42));
            }
            s.clear();
            assertFalse(s.returnedToGrid());
        }
    }

    @Test public void cancelBlendsTheSubmittedBoundsNotTheResetDisplacement() {
        for (boolean wide:new boolean[]{false,true}) {
            float w=wide ? 224 : 192,h=277;
            float width=wide ? 1890 : 1168,height=wide ? 1140 : 1867;
            var p=new SwipeLift.CancelPose(100,760,1037,w,h);
            float previous=h;
            for (int i=0;i<160;i++) {
                float x=212-i,y=19-i*.1f;
                assertTrue(p.sample(100+i,x,y,width,height));
                float visible=height*p.scale*(1-p.crop.trim);
                assertEquals(w+(width-w)*p.phase,width*p.scale*(1-2*p.crop.inset),.002);
                assertEquals(760+(x-760)*p.phase,x+p.dx+width*p.scale*p.crop.inset,.002);
                assertEquals(1037+(y-1037)*p.phase,y+p.dy,.002);
                assertTrue(visible>=previous-.001 && visible-previous<16);
                if (i==0) assertEquals(h,visible,.001);
                previous=visible;
            }
            assertEquals(height,previous,1);
            assertFalse(p.sample(260,0,0,width,height));
        }
    }

    @Test public void cancelDoesNotRestartOnRepeatedFrameOrBadGeometry() {
        var p=new SwipeLift.CancelPose(100,760,1037,192,277);
        assertTrue(p.sample(97,0,0,1200,1920));
        assertEquals(0,p.phase,0);
        assertTrue(p.sample(180,0,0,1200,1920));
        assertTrue(p.sample(176,0,0,1200,1920));
        assertEquals(.5f,p.phase,0);
        assertFalse(p.sample(190,0,0,0,1920));
        assertFalse(p.sample(190,Float.NaN,0,1200,1920));
        assertFalse(p.sample(75,0,0,1200,1920));
    }

    @Test public void uprightInsetsOnlyInsideConfirmedRightReachSettle() {
        for (int i=0;i<7;i++) {
            SwipeLift s=uprightHold(869,1280);
            s.releaseAt(869,1280,448,false,false);
            s.paceHeldReach(0,60,1,451,i!=1);
            s.destination(i!=2);
            assertFalse(s.mergeReleaseInsets(42,0));
            s.alignPage(42,330,454,1,i==3);
            assertFalse(s.mergeReleaseInsets(42,0));
            s.alignSettle(42,330,458,i==4 ? 0 : 1);
            if (i==5) s.destination(false);
            if (i==6) s.settle(42,true,660);
            assertEquals("case "+i,i==0,s.mergeReleaseInsets(42,0));
            assertFalse(s.mergeReleaseInsets(41,0));
            for (int rotation=1;rotation<=3;rotation++)
                assertFalse(s.mergeReleaseInsets(42,rotation));
            s.clear();
            assertFalse(s.mergeReleaseInsets(42,0));
        }
    }

    @Test public void uprightHoldStartsFromSubmittedGripAndUsesOneClock() {
        int last=118;
        for (int up=366;up<=580;up++) {
            SwipeLift s=uprightHold(869,1280);
            float x=s.tx+s.crop.pad,y=s.ty;
            s.releaseAt(879,1272,up,false,false);
            s.paceHeldReach(0,60,1,up+3,true);
            assertFalse(s.watchOpening());
            s.destination(true);
            int ms=s.landingMs();
            assertTrue(ms>=last && ms<=last+1 && ms<=160);
            if (up>=565) assertEquals(160,ms);
            last=ms;
            assertTrue(s.watchOpening());
            assertEquals(ms,s.alignPage(42,330,up+7,1,false));
            assertFalse(s.needsOpeningFrame(42,up+12));
            assertEquals(ms,s.alignSettle(42,330,up+10,1));
            assertFalse(s.needsOpeningFrame(41,up+12));
            assertFalse(s.needsOpeningFrame(42,up+25));
            assertTrue(s.needsOpeningFrame(42,up+12));
            for (int dt:new int[]{0,14,13,31,48,82,82,96,113,117,ms}) {
                assertTrue(s.project(42,60,100,900,1440,up+dt));
                float nx=60+s.tx+s.crop.pad,ny=100+s.ty;
                if (dt==0 || dt==13) {
                    assertEquals(x,nx,.01);
                    assertEquals(y,ny,.01);
                }
                assertTrue(nx>=x-.01 && ny<=y+.01);
                if (dt>0) assertFalse(s.needsOpeningFrame(42,up+18));
                x=nx; y=ny;
            }
            assertEquals(70,y,.01);
            assertFalse(s.canCommitReach(42,up+ms));
        }
    }

    @Test public void uprightHoldRequiresCurrentVisibleStillRightGrip() {
        for (int i=0;i<12;i++) {
            int x=i==0 ? 331 : 869, y=i==1 ? 1370 : 1280;
            SwipeLift s=uprightHold(x,y);
            if (i==2) s.rejectWrite();
            if (i==3) s.move(x,y,431);
            s.releaseAt(i==4 ? x-55 : x,y,448,false,false);
            s.paceHeldReach(i==5?2:0,i==6?90:60,i==7?0:1,i==8?465:451,i!=9);
            if (i==11) s.rejectWrite();
            s.destination(i!=10);
            if (i!=11) {
                assertFalse("guard "+i,s.reachClock());
                assertEquals(160,s.landingMs());
            }
            s.alignPage(42,330,454,1,false);
            s.alignSettle(42,330,458,1);
            assertFalse(s.needsOpeningFrame(42,462));
        }
    }

    @Test public void uprightLateOpeningBoundsTheFirstStepAndDoesNotExtendTheTail() {
        SwipeLift s=uprightHold(869,1280);
        float y=s.ty;
        s.releaseAt(869,1280,448,false,false);
        s.paceHeldReach(0,60,1,450,true);
        s.destination(true);
        assertEquals(134,s.alignPage(42,330,454,1,false));
        assertEquals(134,s.alignSettle(42,330,458,1));
        assertTrue(s.project(42,0,0,1200,1920,489));
        assertEquals(.20,(y-s.ty)/(y-70),.001);
        assertTrue(s.reachCorrection()>0);
        assertTrue(s.project(42,0,0,1200,1920,582));
        assertEquals(70,s.ty,.01);
    }

    @Test public void heldTravelDoesNotJumpFrom118To160AtTheQuickBoundary() {
        int previous=118;
        for (int up=365;up<=590;up++) {
            SwipeLift s=releasedReach(up);
            if (up==365) s.paceReach(1,60,1);
            else s.paceHeldReach(1,60,1,up,true);
            s.destination(true);
            int ms=s.landingMs();
            assertTrue(ms>=previous && ms<=previous+1 && ms<=160);
            if (up>=565) assertEquals(160,ms);
            previous=ms;
            assertTrue(s.project(23,0,0,1920,1200,up));
            float y=s.ty,span=y-70;
            for (int dt=1;dt<=ms;dt++) {
                assertTrue(s.project(23,0,0,1920,1200,up+dt));
                assertTrue(s.ty<=y && y-s.ty<=span/96+.01f);
                y=s.ty;
            }
            assertEquals(70,y,.01f);
        }
    }

    @Test public void slowerClockRequiresAPaintedAndStillProjectionOnTheMeasuredDisplay() {
        for (int i=0;i<10;i++) {
            SwipeLift s=projectedReach();
            if (i==0) s.rejectWrite();
            if (i==1) s.move(1334,586,401);
            s.releaseAt(i==2?1270:1330,600,450,false,false);
            s.paceHeldReach(i==3?3:1,i==4?90:60,i==5?2:i==6?0:1,
                    i==7?449:i==8?467:450,i!=9);
            s.destination(true);
            assertFalse(s.reachClock());
            assertEquals(160,s.landingMs());
        }
    }

    @Test public void fallbackClockStillStartsFromTheHeldProjection() {
        for (int i=0;i<3;i++) {
            SwipeLift s=projectedReach();
            float x=40+s.tx+s.crop.pad,y=50+s.ty;
            // Delayed UP, missing green proof, and two small retreating
            // components whose combined length exceeds the speed cutoff.
            s.releaseAt(i==2?1310:1316,i==2?612:600,450,false,false);
            s.paceHeldReach(1,60,1,i==0?470:453,i!=1);
            assertTrue(s.heldProjection());
            assertEquals(160,s.landingMs());
            assertTrue(s.project(23,200,150,1152,720,473));
            assertEquals(x,200+s.tx+s.crop.pad,.01);
            assertEquals(y,150+s.ty,.01);
            s.destination(true);
            assertFalse(s.reachClock());
            assertTrue(s.project(23,0,0,1920,1200,489));
            assertTrue(s.tx+s.crop.pad>=x && s.ty<=y);
            s.rejectWrite();
            assertFalse(s.heldProjection());
        }
    }

    @Test public void heldProjectionNeverMasksAnActiveMoveOrWideRetreat() {
        for (int i=0;i<4;i++) {
            SwipeLift s=projectedReach();
            if (i==0) s.move(1334,586,400);
            s.releaseAt(i==1?1300:i==2?1360:1310,i==3?620:610,450,false,false);
            assertFalse(s.heldProjection());
        }
    }

    @Test public void aRealRetreatOrHostVetoCancelsTheHeldTrip() {
        for (boolean retreat:new boolean[]{false,true}) {
            SwipeLift s=projectedReach();
            s.releaseAt(retreat?960:1316,600,450,false,false);
            s.paceHeldReach(1,60,1,452,true);
            s.destination(retreat);
            assertFalse(s.reachClock());
            assertFalse(s.canBridge(23));
            assertEquals(-1,s.corner);
            assertEquals(160,s.landingMs());
        }
    }

    @Test public void smallUpCorrectionMustNotReverseTheLastCompactFrame() {
        SwipeLift s=projectedReach();
        float x=40+s.tx+s.crop.pad,y=50+s.ty;
        s.releaseAt(1330,600,290,false,false);
        assertTrue(s.project(23,200,150,1152,720,305));
        assertEquals(x,200+s.tx+s.crop.pad,.01);
        assertEquals(y,150+s.ty,.01);
        s.destination(true);
        for (int tick:new int[]{306,322,344,375,408}) {
            assertTrue(s.project(23,200,150,1152,720,tick));
            assertTrue(200+s.tx+s.crop.pad>=x && 150+s.ty<=y);
            x=200+s.tx+s.crop.pad;
            y=150+s.ty;
        }
        assertEquals(70,y,.01);
    }

    @Test public void outwardSampleUsesItsOwnGripAndLargeRetreatIsReal() {
        for (int y:new int[]{570,630}) {
            SwipeLift s=projectedReach();
            float previous=50+s.ty;
            s.releaseAt(1330,y,290,false,false);
            assertTrue(s.project(23,200,150,1152,720,305));
            assertEquals(previous+y-586,150+s.ty,.01);
        }
        SwipeLift s=projectedReach();
        s.releaseAt(960,600,290,false,false);
        assertEquals(-1,s.corner);
        assertFalse(s.canBridge(23));
    }

    @Test public void projectedGripCorrectionDoesNotAffectLeftOrVeto() {
        for (int x:new int[]{331,869}) {
            SwipeLift s=portraitStroke(600,x,1266,true);
            s.pause(true);
            assertTrue(s.project(42,0,0,1200,1920,244));
            float previous=s.ty;
            s.releaseAt(x,1280,292,false,false);
            if (x==331) s.destination(true);
            assertTrue(s.project(42,0,0,1200,1920,x==331?292:306));
            assertEquals(previous+(x==331 ? 14 : 0),s.ty,.01);
            if (x==331) assertTrue(s.leftTarget());
            s.destination(false);
            assertFalse(s.canBridge(42));
            assertFalse(s.project(42,0,0,1200,1920,460));
        }
    }

    private SwipeLift stagedReach(boolean page,boolean animation) {
        SwipeLift s=releasedReach();
        s.destination(true);
        if (page) assertEquals(118,s.alignPage(23,350,310,1,false));
        if (animation) assertEquals(118,s.alignSettle(23,350,315,1));
        return s;
    }

    @Test public void greenReachCommitIsFreshOnlyBetweenFinalProjectionAndSettle() {
        SwipeLift s=releasedReach();
        s.paceReach(1,60,1);
        s.destination(true);
        assertEquals(118,s.alignPage(23,350,310,1,false));
        assertEquals(118,s.alignSettle(23,350,315,1));
        assertFalse(s.canCommitReach(23,418));
        assertTrue(s.project(23,200,150,1152,720,407));
        assertFalse(s.canCommitReach(23,418));
        assertTrue(s.project(23,200,150,1152,720,408));
        assertFalse(s.canCommitReach(23,407));
        assertTrue(s.canCommitReach(23,408));
        assertFalse(s.canCommitReach(24,420));
        assertTrue(s.canCommitReach(23,432));
        assertFalse(s.canCommitReach(23,433));
        assertEquals(-1,s.take(23,true,433));
        assertTrue(s.project(23,200,150,1152,720,437));
        assertTrue(s.canCommitReach(23,448));
        assertFalse(s.canCommitReach(23,449));
        assertTrue(s.settle(23,true,450));
        assertFalse(s.canCommitReach(23,450));
        assertTrue(s.canStageReach(23,450));
        s.rejectWrite();
        assertFalse(s.canStageReach(23,451));
    }

    @Test public void interveningWriteFailureCancelsTheCommitEvenAfterANewProjection() {
        SwipeLift s=releasedReach();
        s.paceReach(1,60,1);
        s.destination(true);
        s.alignPage(23,350,310,1,false);
        s.alignSettle(23,350,315,1);
        assertTrue(s.project(23,200,150,1152,720,409));
        assertTrue(s.canCommitReach(23,410));
        s.rejectWrite();
        assertFalse(s.canCommitReach(23,411));
        assertTrue(s.project(23,200,150,1152,720,426));
        assertFalse(s.canCommitReach(23,427));
        assertTrue(s.settle(23,true,428));
        assertTrue(s.canStageReach(23,429));
    }

    @Test public void missingPacingOrClockOrRevokedDropCannotOverlap() {
        for (int i=0;i<4;i++) {
            SwipeLift s=releasedReach();
            if (i!=0) s.paceReach(1,60,1);
            s.destination(true);
            if (i!=1) s.alignPage(23,350,310,1,false);
            if (i!=2) s.alignSettle(23,350,315,1);
            assertTrue(s.project(23,200,150,1152,720,410));
            if (i==3) s.destination(false);
            assertFalse(s.canCommitReach(23,411));
        }
    }

    @Test public void postSettlePreparationNeedsTheActualFinalWriteAndBothClocks() {
        for (boolean page:new boolean[]{true,false}) for (boolean animation:new boolean[]{true,false}) {
            SwipeLift s=stagedReach(page,animation);
            assertTrue(s.project(23,200,150,1152,720,407));
            assertTrue(s.settle(23,true,423));
            assertFalse(s.canStageReach(23,424));
            assertTrue(s.project(23,200,150,1152,720,429));
            assertEquals(page && animation,s.canStageReach(23,430));
            s.rejectWrite();
            assertFalse(s.canStageReach(23,431));
        }
    }

    @Test public void staleOrReplacedWriteAndAlreadyConsumedDropCannotPrepare() {
        SwipeLift s=stagedReach(true,true);
        assertTrue(s.project(23,200,150,1152,720,410));
        assertFalse(s.canStageReach(23,417));
        assertTrue(s.settle(23,true,420));
        assertFalse(s.canStageReach(22,421));
        assertFalse(s.canStageReach(23,409));
        assertTrue(s.canStageReach(23,426));
        assertFalse(s.canStageReach(23,451));
        assertTrue(s.project(23,200,150,1152,720,452));
        assertTrue(s.canStageReach(23,453));
        assertEquals(-1,s.take(23,false,454));
        assertEquals(1,s.take(23,true,455));
        assertFalse(s.canStageReach(23,455));
        s.clear();
        assertFalse(s.canStageReach(23,456));
    }

    @Test public void onlySettledRightDockRedrawCanKeepTheExistingLayer() {
        for (int x:new int[]{331,869}) {
            SwipeLift s=portraitStroke(600,x,1280,true);
            s.pause(true);
            assertTrue(s.project(42,0,0,1200,1920,246));
            s.releaseAt(x,1280,292,false,false);
            s.paceReach(0,60,1);
            s.destination(true);
            s.alignPage(42,350,306,1,false);
            s.alignSettle(42,350,310,1);
            assertTrue(s.project(42,0,0,1200,1920,422));
            assertFalse(s.keepDockLayer(42,0,422,426));
            assertTrue(s.settle(42,true,430));
            assertTrue(s.project(42,0,0,1200,1920,440));
            assertEquals(x==869,s.keepDockLayer(42,0,440,442));
            assertFalse(s.keepDockLayer(42,1,440,442));
            assertFalse(s.keepDockLayer(41,0,440,442));
            assertFalse(s.keepDockLayer(42,0,439,442));
            assertFalse(s.keepDockLayer(42,0,440,439));
            assertFalse(s.keepDockLayer(42,0,440,489));
            s.rejectWrite();
            assertFalse(s.keepDockLayer(42,0,440,442));
            assertTrue(s.project(42,0,0,1200,1920,655));
            assertFalse(s.keepDockLayer(42,0,655,656));
        }
    }

    @Test public void coldPortraitWaitsForActualSettleAndCurrentRightPose() {
        for (int x:new int[]{331,869}) {
            SwipeLift s=portraitStroke(600,x,1280,true);
            s.pause(true);
            assertTrue(s.project(42,0,0,1200,1920,246));
            s.releaseAt(x,1280,292,false,false);
            s.paceReach(0,60,1);
            s.destination(true);
            s.alignPage(42,350,306,1,false);
            s.alignSettle(42,350,310,1);
            assertTrue(s.project(42,0,0,1200,1920,422));
            assertFalse(s.canCommitReach(42,423));
            assertFalse(s.coldReach(42,423,0,true));
            assertTrue(s.settle(42,true,430));
            assertEquals(x==869,s.coldReach(42,436,0,true));
            assertFalse(s.coldReach(42,436,0,false));
            assertFalse(s.coldReach(41,436,0,true));
            assertFalse(s.coldReach(42,436,2,true));
            assertFalse(s.coldReach(42,436,1,true));
            assertFalse(s.coldReach(42,463,0,true));
            s.rejectWrite();
            assertFalse(s.coldReach(42,440,0,true));
        }
    }

    @Test public void coldLaneCannotAuthorizeAnUnpacedOrConsumedLaunch() {
        for (int hz:new int[]{60,90}) {
            SwipeLift s=releasedReach();
            s.paceReach(1,hz,1);
            s.destination(true);
            s.alignPage(23,350,306,1,false);
            s.alignSettle(23,350,310,1);
            assertTrue(s.project(23,200,150,1152,720,422));
            assertTrue(s.settle(23,true,430));
            assertTrue(s.canStageReach(23,436));
            assertEquals(hz==60,s.coldReach(23,436,1,true));
            assertEquals(hz==60,s.returnedLane(23,1,true));
            assertFalse(s.returnedLane(23,3,true));
            assertFalse(s.returnedLane(23,1,false));
            assertFalse(s.returnedLane(24,1,true));
            assertFalse(s.coldReach(23,436,3,true));
            assertFalse(s.coldReach(23,436,0,true));
            assertEquals(1,s.take(23,true,437));
            assertFalse(s.coldReach(23,438,1,true));
            assertFalse(s.returnedLane(23,1,true));
        }
    }

    @Test public void portraitStagingUsesOnlyTheAuthorizedSideAndClearsOnVeto() {
        for (int x:new int[]{331,869}) {
            SwipeLift s=portraitStroke(600,x,1280,true);
            s.pause(true);
            s.releaseAt(x,1280,292,false,false);
            s.destination(true);
            s.alignPage(42,350,306,1,false);
            s.alignSettle(42,350,310,1);
            assertTrue(s.project(42,0,0,1200,1920,422));
            assertTrue(s.settle(42,true,430));
            assertEquals(x==869,s.canStageReach(42,436));
            assertEquals(x==331,s.canStageLeft(42,436,0,true));
            assertFalse(s.coldLeft(42,436,0));
            assertFalse(s.canStageLeft(42,436,0,false));
            assertFalse(s.canStageLeft(42,436,2,true));
            assertFalse(s.canStageLeft(43,436,0,true));
            s.destination(false);
            assertFalse(s.canStageReach(42,437));
            assertFalse(s.canStageLeft(42,437,0,true));
        }
    }

    private static SwipeLift leftRelease() {
        SwipeLift s=new SwipeLift();
        assertTrue(s.begin(23,1920,1200,1.75f,960,960));
        s.reachable(960,0);
        s.project(23,0,0,1920,1200,0);
        s.move(590,600,180);
        s.pause(true);
        assertTrue(s.project(23,40,50,1600,1000,264));
        s.releaseAt(590,600,290,false,false);
        return s;
    }

    @Test public void leftSpeedUsesOnlyTheConfirmedLandscapeGrip() {
        for (int i=0;i<7;i++) {
            SwipeLift s=leftRelease();
            if (i==0) s.rejectWrite();
            s.paceLeft(i==1?0:1,i==2?90:60,i==3?.5f:1,i!=4);
            s.tuneLeft(i==5?289:i==6?307:300);
            assertEquals(118,s.landingMs());
        }
        SwipeLift s=leftRelease();
        s.paceLeft(1,60,1,true);
        s.tuneLeft(294);
        assertEquals(102,s.landingMs());
        s.destination(true);
        assertFalse(s.paced());
        assertEquals(96,s.alignPage(23,300,299,1,false));
        assertEquals(96,s.alignSettle(23,300,300,1));
        assertFalse(s.canOverlap(23,390));
        assertTrue(s.project(23,0,0,1920,1200,391));
        assertFalse(s.canStageLeft(23,391,1,true));
        assertTrue(s.settle(23,true,391));
        assertFalse(s.canStageLeft(23,391,1,true));
        assertTrue(s.project(23,0,0,1920,1200,392));
        assertTrue(s.canStageLeft(23,393,1,true));
        assertTrue(s.coldLeft(23,393,1));
        assertFalse(s.coldLeft(24,393,1));
        assertFalse(s.canStageLeft(23,393,1,false));
        s.rejectWrite();
        assertFalse(s.canStageLeft(23,393,1,true));
    }

    @Test public void leftShortStrokeKeepsVelocityBoundAndDoesNotRewind() {
        SwipeLift s=leftRelease();
        s.paceLeft(1,60,1,true);
        s.tuneLeft(306);
        s.destination(true);
        s.alignPage(23,300,307,1,false);
        assertEquals(102,s.pageDuration());
        s.alignSettle(23,300,307,1);
        assertTrue(s.project(23,0,0,1920,1200,290));
        float start=s.tx,prev=start;
        for (int i=1;i<=102;i++) {
            assertTrue(s.project(23,0,0,1920,1200,290+i));
            float x=s.tx;
            assertTrue(x<=prev);
            assertTrue(prev-x<=(start+s.crop.pad-21)/96+.001f);
            assertTrue(s.project(23,0,0,1920,1200,289+i));
            assertEquals(x,s.tx,0);
            prev=x;
        }
        assertEquals(21,prev+s.crop.pad,1);
        s.destination(false);
        assertFalse(s.leftClock());
        assertEquals(SwipeLift.LANDING_MS,s.pageDuration());
        assertFalse(s.canBridge(23));
    }

    @Test public void leftQuietUpOnlyNudgeKeepsTheSubmittedGripNotTheUpCoordinates() {
        for (int i=0;i<6;i++) {
            SwipeLift s=new SwipeLift();
            assertTrue(s.begin(23,1920,1200,1.75f,960,1080));
            s.reachable(960,0);
            s.project(23,0,0,1920,1200,0);
            s.move(662,732,175);
            s.pause(true);
            assertTrue(s.project(23,0,0,1920,1200,226));
            float x=s.tx,y=s.ty;
            if (i==1) s.rejectWrite();
            if (i==2) s.move(672,748,271);
            long up=i==3?236:298;
            s.releaseAt(i==4?960:672,748,up,false,false,i!=5);
            s.paceLeft(1,60,1,true);
            s.tuneLeft(up+5);
            s.destination(true);
            assertEquals(i==0,s.leftClock());
            if (i==0) {
                assertTrue(s.project(23,0,0,1920,1200,up));
                assertEquals(x,s.tx,.001f);
                assertEquals(y,s.ty,.001f);
                assertTrue(s.landingMs()<118);
                s.destination(false);
                assertFalse(s.canBridge(23));
            }
            if (i==4) assertFalse(s.canBridge(23));
        }
    }

    @Test public void leftLongerTripTapersAndBoundsALateFirstStep() {
        SwipeLift s=new SwipeLift();
        assertTrue(s.begin(23,1920,1200,1.75f,960,1080));
        s.reachable(960,0);
        s.project(23,0,0,1920,1200,0);
        s.move(672,748,175);
        s.pause(true);
        assertTrue(s.project(23,0,0,1920,1200,263));
        float start=s.tx;
        s.releaseAt(672,748,298,false,false);
        s.paceLeft(1,60,1,true);
        s.tuneLeft(304);
        assertTrue(s.landingMs()>102 && s.landingMs()<118);
        s.destination(true);
        s.alignPage(23,300,307,1,false);
        s.alignSettle(23,300,308,1);
        assertTrue(s.pageDuration()>=96 && s.pageDuration()<=s.landingMs());
        assertTrue(s.project(23,0,0,1920,1200,330));
        assertEquals(.20f,(start-s.tx)/(start+s.crop.pad-21),.001f);
        assertTrue(s.project(23,0,0,1920,1200,298+s.landingMs()));
        assertEquals(21,s.tx+s.crop.pad,1);
        assertFalse(s.canCommitReach(23,417));
    }

    private static SwipeLift lateWideStop() {
        SwipeLift s=tick(-1,181);
        assertTrue(s.project(23,0,0,1920,1200,190));
        assertTrue(s.canLead(1,215,true,60));
        s.promptRequested(215);
        s.pause(true);
        s.releaseAt(672,748,226,false,false,false);
        assertEquals(6,s.releaseProof());
        assertEquals(0,s.releaseBlocks());
        s.paceLeft(1,60,1,false);
        s.destination(true);
        return s;
    }

    @Test public void lateLeftStopSpreadsALongOpeningStepWithoutChangingTheDeadline() {
        SwipeLift s=lateWideStop();
        s.alignPage(23,330,230,1,false);
        s.alignSettle(23,330,234,1);
        float start=s.ty;
        assertTrue(s.project(23,0,0,1920,1200,235));
        float first=s.ty;
        assertTrue(s.project(23,0,0,1920,1200,282));
        float next=s.ty;
        assertEquals(140,s.reachCorrection());
        assertTrue((first-next)/(start-70)<.38f && next<first);
        for (int age:new int[]{56,55,56}) {
            assertTrue(s.project(23,0,0,1920,1200,226+age));
            assertEquals(next,s.ty,0);
        }
        for (int age=57;age<=118;age++) {
            assertTrue(s.project(23,0,0,1920,1200,226+age));
            assertTrue(s.ty<=next && (next-s.ty)/(start-70)<.015f);
            next=s.ty;
        }
        assertEquals(70,s.ty,.001f);
        assertFalse(s.leftClock());
        assertFalse(s.watchOpening());
        s.clear();
        assertEquals(0,s.reachCorrection());
    }

    @Test public void lateLeftStopKeepsSmoothstepForRegularFramesAndMissingReceipts() {
        for (int skip=0;skip<3;skip++) {
            SwipeLift s=lateWideStop();
            if (skip!=1) s.alignPage(23,330,230,1,false);
            if (skip!=2) s.alignSettle(23,330,234,1);
            float start=s.ty;
            for (int age:skip==0 ? new int[]{3,20,37,55,72,89,106,118} : new int[]{9,56,73,118}) {
                assertTrue(s.project(23,0,0,1920,1200,226+age));
                float x=age/118f;
                assertEquals(x*x*(3-2*x),(start-s.ty)/(start-70),.0001f);
                assertEquals(0,s.reachCorrection());
            }
        }
    }

    @Test public void lateLeftPauseCanMergeInsetsButCannotAdvanceTheClock() {
        SwipeLift s=lateWideStop();
        assertEquals(118,s.alignPage(23,330,229,1,false));
        assertFalse(s.mergeReleaseInsets(23,1));
        assertEquals(118,s.alignSettle(23,330,231,1));
        assertTrue(s.mergeReleaseInsets(23,1));
        assertFalse(s.leftClock());
        assertFalse(s.watchOpening());
        assertFalse(s.deferReleaseInsets(23,1,false));
        assertFalse(s.deferReleaseInsets(23,1,true));
        assertEquals(118,s.pageDuration());
        assertTrue(s.settle(23,true,350));
        assertFalse(s.mergeReleaseInsets(23,1));
    }

    @Test public void lateLeftInsetsRequireBothReceiptsAndTheOriginalLiveProjection() {
        for (int i=0;i<5;i++) {
            SwipeLift s=lateWideStop();
            if (i!=0) s.alignPage(23,330,229,1,false);
            if (i!=1) s.alignSettle(23,330,231,1);
            if (i==2) s.rejectWrite();
            if (i==3) s.destination(false);
            if (i==4) s.clear();
            assertFalse(s.mergeReleaseInsets(23,1));
        }
        SwipeLift s=lateWideStop();
        s.alignPage(23,330,229,1,false);
        s.alignSettle(23,330,231,1);
        assertFalse(s.mergeReleaseInsets(24,1));
        for (int rotation:new int[]{0,2,3}) assertFalse(s.mergeReleaseInsets(23,rotation));
    }

    @Test public void landscapeInsetsNeedTheSameShortGreenTripAndBothHostClocks() {
        for (boolean left:new boolean[]{false,true}) {
            SwipeLift s=left ? leftRelease() : pocket(true);
            if (left) {
                s.paceLeft(1,60,1,true);
                s.destination(true);
            }
            assertFalse(s.deferReleaseInsets(23,1,true));
            s.alignPage(23,330,296,1,false);
            assertFalse(s.deferReleaseInsets(23,1,true));
            s.alignSettle(23,330,300,1);
            assertTrue(s.mergeReleaseInsets(23,1));
            assertTrue(s.deferReleaseInsets(23,1,true));
            assertFalse(s.deferReleaseInsets(23,1,false));
            assertFalse(s.deferReleaseInsets(24,1,true));
            for (int rotation:new int[]{0,2,3})
                assertFalse(s.deferReleaseInsets(23,rotation,true));
            assertTrue(s.settle(23,true,420));
            assertFalse(s.deferReleaseInsets(23,1,true));
        }
    }

    @Test public void landscapeInsetsDoNotBorrowMissingPagerOrMotionReceipts() {
        SwipeLift right=pocket(true);
        right.alignSettle(23,330,300,1);
        assertTrue(right.mergeReleaseInsets(23,1));
        assertFalse(right.deferReleaseInsets(23,1,true));
        SwipeLift left=leftRelease();
        left.paceLeft(1,90,1,true);
        left.destination(true);
        left.alignPage(23,330,296,1,false);
        left.alignSettle(23,330,300,1);
        assertFalse(left.deferReleaseInsets(23,1,true));
    }

    @Test public void pacedLeftKeepsOneClockAndTheOriginalLandingDeadline() {
        SwipeLift s=leftRelease();
        s.paceLeft(1,60,1,true);
        assertFalse(s.leftClock());
        s.destination(true);
        assertTrue(s.leftClock());
        assertFalse(s.reachClock());
        assertEquals(118,s.alignPage(23,330,296,1,false));
        assertEquals(118,s.alignSettle(23,330,300,1));
        assertTrue(s.watchOpening());
        assertTrue(s.mergeReleaseInsets(23,1));
        assertFalse(s.mergeReleaseInsets(23,0));
        assertFalse(s.mergeReleaseInsets(24,1));
        assertTrue(s.needsOpeningFrame(23,302));
        assertFalse(s.needsOpeningFrame(23,315));
        float prev=0;
        for (int i=0;i<=118;i++) {
            assertTrue(s.project(23,0,0,1920,1200,290+i));
            float v=s.tx;
            if (i>0) {
                assertTrue(v<=prev);
                assertFalse(s.needsOpeningFrame(23,305));
                assertTrue(s.project(23,0,0,1920,1200,289+i));
                assertEquals(v,s.tx,0);
            }
            prev=v;
            assertFalse(s.canCommitReach(23,290+i));
        }
        assertEquals(21,prev+s.crop.pad,1);
        assertTrue(s.settle(23,true,409));
        assertTrue(s.canStageLeft(23,410,1,true));
        assertFalse(s.mergeReleaseInsets(23,1));
        s.clear();
        assertFalse(s.leftClock());
    }

    @Test public void leftClockRejectsUnconfirmedOrIncompatibleGestures() {
        for (int n=0;n<8;n++) {
            SwipeLift s=n==6 ? releasedReach() : leftRelease();
            if (n==4) s.rejectWrite();
            s.paceLeft(n==1?3:1,n==2?90:60,n==3?0:1,n!=0);
            s.destination(n!=5);
            s.alignPage(23,330,296,1,n==7);
            s.alignSettle(23,330,300,1);
            assertEquals(n==7,s.leftClock());
            assertFalse(s.needsOpeningFrame(23,305));
            assertFalse(s.mergeReleaseInsets(23,1));
            s.destination(false);
            assertFalse(s.leftClock());
        }
    }

    private SwipeLift uprightColumn(int side) {
        int x=side==0 ? 331 : 869;
        SwipeLift s=portraitStroke(600,x,1280,true);
        s.pause(true);
        assertTrue(s.project(42,0,0,1200,1920,244));
        s.releaseAt(x,1280,290,false,false);
        if (side==0) s.paceLeft(0,60,1,true);
        else s.paceReach(0,60,1);
        s.destination(true);
        return s;
    }

    private static SwipeLift wideGridRelease(int side) {
        if (side==1) return pocket(true);
        SwipeLift s=leftRelease();
        s.paceLeft(1,60,1,true);
        s.tuneLeft(294);
        s.destination(true);
        return s;
    }

    @Test public void bothLandscapeCornersCanJoinAnAlreadyPendingHiddenDraw() {
        for (int side:new int[]{0,1}) {
            SwipeLift s=wideGridRelease(side);
            int duration=s.landingMs();
            assertEquals(0,s.peerAlpha(true),0);
            assertTrue(s.cutOverview(23,1,side,side));
            assertTrue(s.shareGridDraw(23,1,0,0,true,true));
            assertEquals(duration,s.landingMs());
            assertFalse(s.shareGridDraw(24,1,0,0,true,true));
            assertFalse(s.shareGridDraw(23,1,0,0,true,false));
            assertFalse(s.shareGridDraw(23,1,0,0,false,true));
            assertFalse(s.shareGridDraw(23,1,.015f,0,true,true));
            assertFalse(s.shareGridDraw(23,1,0,.015f,true,true));
            for (int rotation:new int[]{0,2,3})
                assertFalse(s.shareGridDraw(23,rotation,0,0,true,true));
            assertTrue(s.settle(23,true,420));
            assertFalse(s.shareGridDraw(23,1,0,0,true,true));
        }
    }

    @Test public void revokedLandscapeProjectionOrClockCannotJoin() {
        for (int side:new int[]{0,1}) {
            SwipeLift s=wideGridRelease(side);
            s.rejectWrite();
            assertFalse(s.shareGridDraw(23,1,0,0,true,true));
            s=wideGridRelease(side);
            s.destination(false);
            assertFalse(s.shareGridDraw(23,1,0,0,true,true));
        }
        SwipeLift unpaced=leftRelease();
        unpaced.destination(true);
        assertTrue(unpaced.canBridge(23));
        assertFalse(unpaced.shareGridDraw(23,1,0,0,true,true));
    }

    @Test public void redrawCanJoinOnlyTheSameHiddenPortraitLanding() {
        for (int side:new int[]{0,1}) {
            SwipeLift s=uprightColumn(side);
            assertTrue(s.shareGridDraw(42,0,0,0,true,true));
            assertFalse(s.shareGridDraw(41,0,0,0,true,true));
            assertFalse(s.shareGridDraw(42,0,.015f,0,true,true));
            assertFalse(s.shareGridDraw(42,0,0,.015f,true,true));
            assertFalse(s.shareGridDraw(42,0,0,0,true,false));
            assertFalse(s.shareGridDraw(42,0,0,0,false,true));
            for (int rotation:new int[]{1,2,3})
                assertFalse(s.shareGridDraw(42,rotation,0,0,true,true));
            s.destination(false);
            assertFalse(s.shareGridDraw(42,0,0,0,true,true));
        }
    }

    @Test public void confirmedHoldsShareTheLandingDrawButNotEarlyHandoff() {
        for (boolean left:new boolean[]{true,false}) for (int up:new int[]{445,580}) {
            SwipeLift s=pacedHold(left,up);
            int duration=s.landingMs();
            assertTrue(duration>SwipeLift.SHORT_MS);
            assertTrue(s.shareGridDraw(42,0,0,0,true,true));
            assertFalse(s.shareGridDraw(42,1,0,0,true,true));
            assertFalse(s.shareGridDraw(41,0,0,0,true,true));
            assertFalse(s.shareGridDraw(42,0,0,0,true,false));
            assertFalse(s.shareGridDraw(42,0,0,0,false,true));
            assertFalse(s.shareGridDraw(42,0,.015f,0,true,true));
            assertFalse(s.shareGridDraw(42,0,0,.015f,true,true));
            assertFalse(s.canCommitReach(42,up+12));
            assertEquals(duration,s.landingMs());
            assertTrue(s.settle(42,true,up+duration));
            assertFalse(s.shareGridDraw(42,0,0,0,true,true));
        }
    }

    @Test public void aLongReleaseAloneCannotBorrowTheLandingDraw() {
        for (boolean left:new boolean[]{true,false}) {
            int x=left ? 331 : 869;
            SwipeLift s=uprightHold(x,1280);
            s.releaseAt(x,1280,445,false,false,left);
            s.destination(true);
            assertTrue(s.canBridge(42));
            assertFalse(s.shareGridDraw(42,0,0,0,true,true));
            s=pacedHold(left,445);
            s.destination(false);
            assertFalse(s.shareGridDraw(42,0,0,0,true,true));
        }
    }

    @Test public void previewAndReturnNeverBorrowLandingInvalidation() {
        SwipeLift s=portraitStroke(600,331,1280,true);
        s.pause(true);
        assertTrue(s.project(42,0,0,1200,1920,244));
        assertFalse(s.shareGridDraw(42,0,0,0,true,true));
        s.move(600,1280,280);
        s.releaseAt(600,1280,290,false,false);
        s.destination(true);
        assertFalse(s.shareGridDraw(42,0,0,0,true,true));
    }

    @Test public void directPortraitFinishesTheTinyTailWithoutEarlyHandoff() {
        for (int side:new int[]{0,1}) {
            SwipeLift s=uprightColumn(side);
            float start=s.ty;
            assertEquals(118,s.alignPage(42,330,294,1,false));
            assertEquals(118,s.alignSettle(42,330,296,1));
            for (int elapsed:new int[]{16,30,47,64,80,97,113}) {
                assertTrue(s.project(42,0,0,1200,1920,290+elapsed));
                if (elapsed==97) assertEquals(88f/96,(start-s.ty)/(start-70),.00001f);
            }
            assertEquals(70,s.ty,.001f);
            assertEquals(side==0?21:987,Math.round(s.tx+s.crop.pad));
            assertEquals(113,s.directAge());
            assertTrue(s.settle(42,true,404));
            // Even after the deadline a fresh host write is required.
            assertFalse(s.canStageReach(42,410));
            assertFalse(s.canStageLeft(42,410,0,true));
            assertTrue(s.project(42,0,0,1200,1920,410));
            assertEquals(70,s.ty,.001f);
            if (side==0) assertTrue(s.canStageLeft(42,410,0,true));
            else assertTrue(s.canStageReach(42,410));
        }
    }

    @Test public void lateFirstPortraitProjectionStillUsesTheOriginalBrake() {
        for (int side:new int[]{0,1}) {
            SwipeLift s=uprightColumn(side);
            s.alignPage(42,330,294,1,false);
            s.alignSettle(42,330,296,1);
            for (int ms:new int[]{26,42,58,75,92,109,113}) {
                assertTrue(s.project(42,0,0,1200,1920,290+ms));
                assertEquals(-1,s.directAge());
                assertTrue(s.ty>70);
            }
            assertTrue(s.project(42,0,0,1200,1920,408));
            assertEquals(70,s.ty,.001f);
        }
    }

    @Test public void directPortraitUsesTheFirstFrameAndBrakesWithoutIncreasingCruise() {
        for (int side:new int[]{0,1}) {
            SwipeLift s=uprightColumn(side);
            float start=s.ty;
            s.alignPage(42,330,294,1,false);
            s.alignSettle(42,330,296,1);
            assertEquals(118,s.pageDuration());
            float last=0;
            for (int ms=0;ms<=118;ms++) {
                assertTrue(s.project(42,0,0,1200,1920,290+ms));
                float y=s.ty,done=(start-y)/(start-70);
                assertTrue(done>=last && done-last<=1f/96+.00001f);
                if (ms==7) assertTrue("first="+done,done>=.02f && done<=.03f);
                if (ms==24) assertTrue(done>.159f && done<=.160f);
                if (ms==109) assertTrue(y>70 && 1-done<.013f);
                if (ms<118) assertFalse(s.canCommitReach(42,290+ms));
                if (ms>0) {
                    assertTrue(s.project(42,0,0,1200,1920,289+ms));
                    assertEquals(y,s.ty,.001f);
                }
                last=done;
            }
            assertEquals(1,last,.00001f);
            assertTrue(s.settle(42,true,409));
        }
    }

    @Test public void mergedPortraitOpeningKeepsTheImmediateResponseWithoutACruiseJump() {
        for (int side:new int[]{0,1}) for (int first=1;first<=24;first++) {
            SwipeLift s=uprightColumn(side);
            float start=s.ty;
            s.alignPage(42,330,294,1,false);
            s.alignSettle(42,330,296,1);
            assertEquals(-1,s.directAge());
            assertTrue(s.project(42,0,0,1200,1920,290+first));
            float a=(start-s.ty)/(start-70);
            float old=first<10 ? first*first/1920f : (first-5)/96f;
            if (first<=6) assertEquals(old,a,.00001);
            else assertTrue(a>=.02f && a<old && a<=.160f);
            assertTrue(s.project(42,0,0,1200,1920,314));
            assertEquals(.159375f,(start-s.ty)/(start-70),.00001);
            assertEquals(24,s.directAge());
            assertTrue(s.project(42,0,0,1200,1920,302));
            assertEquals(24,s.directAge());
            assertTrue(s.project(42,0,0,1200,1920,311));
            assertEquals(.159375f,(start-s.ty)/(start-70),.00001);
            assertEquals(118,s.pageDuration());
        }
    }

    private SwipeLift timedColumn(int side) {
        SwipeLift s=uprightColumn(side);
        s.alignPage(42,330,294,1,false);
        s.alignSettle(42,330,296,1);
        return s;
    }

    @Test public void shortSecondClockTickDoesNotBrakeThenJumpOnTheNextDisplay() {
        for (int side:new int[]{0,1}) {
            SwipeLift s=timedColumn(side),plain=timedColumn(side);
            float start=s.ty,prior=start;
            float[] travel=new float[3];
            int[] frames={15,21,38},received={15,35,51};
            for (int i=0;i<3;i++) {
                long t=290+frames[i];
                int credit=s.secondStep(42,t,290+received[i]);
                assertTrue(s.project(42,0,0,1200,1920,t+credit));
                assertTrue(plain.project(42,0,0,1200,1920,t));
                if (i!=1) assertEquals(plain.ty,s.ty,.001f);
                travel[i]=(prior-s.ty)/(start-70);
                prior=s.ty;
                // A duplicate simulator and an older pager write share the pose.
                for (long repeat:new long[]{t,t-1}) {
                    assertEquals(0,s.secondStep(42,repeat,290+received[i]+4));
                    assertTrue(s.project(42,0,0,1200,1920,repeat));
                    assertEquals(prior,s.ty,.001f);
                }
            }
            assertTrue(travel[1]>=travel[0]);
            assertTrue(travel[2]>travel[1] && travel[2]-travel[1]<.04f);
            assertEquals(118,s.pageDuration());
            for (int age:new int[]{55,72,89,106,118}) {
                assertTrue(s.project(42,0,0,1200,1920,290+age));
                assertTrue(s.ty<prior);
                prior=s.ty;
            }
            assertEquals(70,s.ty,.01f);
        }
    }

    @Test public void openingCorrectionRequiresDistinctSubmissionsAndAnUnchangedOwner() {
        for (int side:new int[]{0,1}) for (int i=0;i<=7;i++) {
            SwipeLift s=timedColumn(side);
            assertEquals(0,s.secondStep(42,302,i==1 ? 310 : 302));
            assertTrue(s.project(42,0,0,1200,1920,302));
            if (i==2) s.destination(false);
            if (i==3) s.clear();
            int task=i==4 ? 43 : 42;
            long frame=i==5 ? 319 : 311;
            long now=i==6 ? 313 : i==7 ? 340 : 320;
            int amount=s.secondStep(task,frame,now);
            assertEquals(i==0 ? 3 : 0,amount);
            if (i==0) {
                assertTrue(s.project(42,0,0,1200,1920,frame+amount));
                assertEquals(0,s.secondStep(42,315,335));
            }
        }
    }

    @Test public void secondStepOnlyBorrowsTimeThatHasAlreadyElapsed() {
        for (int side:new int[]{0,1}) for (int age=8;age<=21;age++)
            for (int gap=1;gap<=11;gap++) {
                SwipeLift s=timedColumn(side);
                long a=290+age,b=a+gap,now=a+17;
                assertEquals(0,s.secondStep(42,a,a));
                assertTrue(s.project(42,0,0,1200,1920,a));
                int delta=s.secondStep(42,b,now);
                if (age<9 || age>20 || gap>10) assertEquals(0,delta);
                else assertTrue(delta>0 && delta<=6 && b+delta<now);
                assertTrue(s.project(42,0,0,1200,1920,b+delta));
                float y=s.ty;
                assertTrue(s.project(42,0,0,1200,1920,b));
                assertEquals(y,s.ty,0);
                assertTrue(s.project(42,0,0,1200,1920,b+16));
                assertTrue(s.ty<y);
            }
    }

    @Test public void lateStraightPortraitSampleSharesTheJumpWithoutDelayingTheDock() {
        for (int side:new int[]{0,1}) {
            SwipeLift s=uprightColumn(side);
            float start=s.ty;
            s.alignPage(42,330,294,1,false);
            s.alignSettle(42,330,296,1);
            assertTrue(s.project(42,0,0,1200,1920,301));
            float first=s.ty;
            assertEquals(0,s.reachCorrection());
            assertTrue(s.project(42,0,0,1200,1920,326));
            float second=s.ty;
            assertEquals(.20f,(first-second)/(start-70),.00001);
            assertTrue(s.reachCorrection()>0 && s.reachCorrection()<=140);
            for (int t:new int[]{326,318,325}) {
                assertTrue(s.project(42,0,0,1200,1920,t));
                assertEquals(second,s.ty,0);
            }
            float prev=second;
            for (int t:new int[]{343,359,376,393,408}) {
                assertTrue(s.project(42,0,0,1200,1920,t));
                assertTrue(s.ty<prev && (prev-s.ty)/(start-70)<.20f);
                prev=s.ty;
            }
            assertEquals(70,s.ty,.01);
            assertEquals(118,s.pageDuration());
            assertTrue(s.settle(42,true,409));
            s.clear();
            assertEquals(0,s.reachCorrection());
        }
    }

    @Test public void normalPortraitIntervalsDoNotBuyAnyCorrection() {
        for (int side:new int[]{0,1}) for (int dt=15;dt<=18;dt++) {
            SwipeLift s=uprightColumn(side);
            s.alignPage(42,330,294,1,false);
            s.alignSettle(42,330,296,1);
            for (int ms=9;ms<118;ms+=dt) {
                assertTrue(s.project(42,0,0,1200,1920,290+ms));
                assertEquals(0,s.reachCorrection());
            }
        }
    }

    @Test public void portraitCruiseAndBrakeJoinWithoutASecondImpulse() {
        for (int side:new int[]{0,1}) {
            SwipeLift s=uprightColumn(side);
            float start=s.ty,prev=0,velocity=0;
            s.alignPage(42,330,294,1,false);
            s.alignSettle(42,330,296,1);
            for (int i=1;i<=118;i++) {
                assertTrue(s.project(42,0,0,1200,1920,290+i));
                float x=96*(start-s.ty)/(start-70);
                float speed=x-prev;
                if (i<=30) assertTrue(speed>=velocity-.0001f);
                else if (i<=97) assertEquals(1,speed,.0001);
                else if (i<=113) assertTrue(speed<=velocity+.0001f && speed>0);
                else {
                    assertEquals(96,x,.0001);
                    assertEquals(0,speed,0);
                    assertEquals(118,s.pageDuration());
                }
                assertTrue(Math.abs(speed-velocity)<=.1001f);
                if (i==21) assertEquals(12.675f,x,.0001);
                if (i==30) assertEquals(21,x,.0001);
                if (i==96) assertEquals(87,x,.0001);
                prev=x;
                velocity=speed;
            }
            assertEquals(96,prev,.0001);
            assertTrue(velocity<.012f);
        }
    }

    @Test public void directPortraitDoesNotAccelerateALateOrUnconfirmedOpening() {
        for (int side:new int[]{0,1}) for (int first:new int[]{7,25}) {
            SwipeLift s=uprightColumn(side);
            float start=s.ty;
            if (first==25) {
                s.alignPage(42,330,294,1,false);
                s.alignSettle(42,330,296,1);
            }
            assertTrue(s.project(42,0,0,1200,1920,290+first));
            assertEquals(-1,s.directAge());
            assertEquals(first==7 ? 49f/(44*96) : 14f/96,(start-s.ty)/(start-70),.0001);
            if (first==7) {
                s.alignPage(42,330,299,1,false);
                s.alignSettle(42,330,300,1);
            }
            assertTrue(s.project(42,0,0,1200,1920,331));
            assertEquals(30f/96,(start-s.ty)/(start-70),.0001);
        }
    }

    @Test public void portraitColumnRoundsTheTurnWithoutCrossingTheLowerNeighbour() {
        for (int side:new int[]{0,1}) {
            SwipeLift s=uprightColumn(side);
            float x=s.tx+s.crop.pad,y=s.ty;
            assertEquals(SwipeLift.Route.TURN,s.routeColumn(42,0,side));
            assertNotEquals(SwipeLift.Route.TURN,s.routeColumn(42,0,side));
            assertEquals(SwipeLift.SHORT_MS,s.landingMs());
            for (int dt=0;dt<=s.landingMs();dt++) {
                assertTrue(s.project(42,0,0,1200,1920,290+dt));
                float px=s.tx+s.crop.pad,py=s.ty;
                assertTrue(side==0 ? px<=x+.001f : px>=x-.001f);
                assertTrue(py<=y+.001f);
                assertTrue(Math.hypot(px-x,py-y)<11.5);
                if (dt==0) { assertEquals(x,px,.01); assertEquals(y,py,.01); }
                float clear=side==0 ? px-21 : 1200-21-s.crop.width-px;
                if (py>357) assertTrue(clear>=s.crop.width-.01f);
                // Measure the bottom, not just the origin. Reserve half
                // the gutter while the old top task finishes braking.
                if (clear<s.crop.width-.01f)
                    assertTrue("bottom="+(py+s.crop.height),py<=70+5.25f+.01f);
                assertTrue(s.project(42,32,41,1050,1680,290+dt));
                assertEquals(px,s.tx+s.crop.pad+32,.01);
                assertEquals(py,s.ty+41,.01);
                x=px; y=py;
            }
            assertEquals(LiftDock.left(side,1200,1.75f,s.crop.width),x,.01);
            assertEquals(70,y,.01);
        }
    }

    @Test public void columnRouteRequiresOwnSideTaskAndAnUnmovedLanding() {
        for (int side:new int[]{0,1}) {
            SwipeLift s=uprightColumn(side);
            assertNotEquals(SwipeLift.Route.TURN,s.routeColumn(43,0,side));
            assertNotEquals(SwipeLift.Route.TURN,s.routeColumn(42,1,side));
            assertNotEquals(SwipeLift.Route.TURN,s.routeColumn(42,0,-1));
            assertEquals(SwipeLift.Route.SIDE,s.routeColumn(42,0,1-side));
            assertTrue(s.project(42,0,0,1200,1920,345));
            assertNotEquals(SwipeLift.Route.TURN,s.routeColumn(42,0,side));
            assertTrue(s.ty>400);
            assertTrue(side==0 ? s.tx<213 : s.tx+s.crop.width>987);
            s=uprightColumn(side);
            assertEquals(SwipeLift.Route.TURN,s.routeColumn(42,0,side));
            s.destination(false);
            assertNotEquals(SwipeLift.Route.TURN,s.routeColumn(42,0,side));
            assertFalse(s.canBridge(42));
        }
    }

    @Test public void realCompactGripCanTurnWithoutAnEarlyStagingClock() {
        SwipeLift s=portraitStroke(600,331,1280,true);
        s.pause(true);
        assertTrue(s.project(42,0,0,1200,1920,244));
        float x=s.tx;
        s.releaseAt(331,1280,290,false,false);
        s.destination(true);
        assertFalse(s.leftClock());
        assertEquals(SwipeLift.Route.TURN,s.routeColumn(42,0,0));
        assertTrue(s.project(42,0,0,1200,1920,352));
        assertEquals(x,s.tx,.01);
        assertFalse(s.leftClock());
        assertFalse(s.mergeReleaseInsets(42,0));
        assertFalse(s.canStageLeft(42,352,0,true));
        s.destination(false);
        assertFalse(s.turning());
    }

    @Test public void columnDoesNotInventAGripOrFollowAnUpOnlyJump() {
        for (int n=0;n<3;n++) {
            SwipeLift s=portraitStroke(600,331,1280,true);
            s.pause(true);
            if (n!=0) assertTrue(s.project(42,0,0,1200,1920,244));
            if (n==1) s.rejectWrite();
            s.releaseAt(n==2 ? 299 : 331,1280,290,false,false);
            s.destination(true);
            assertTrue(s.canBridge(42));
            assertEquals(n==2 ? SwipeLift.Route.GRIP : SwipeLift.Route.POSE,s.routeColumn(42,0,0));
        }
    }

    @Test public void compactColumnUsesLastFrameWithinRadialSlopOnEitherSide() {
        for (int side:new int[]{0,1}) for (int dy:new int[]{4,24}) {
            int x=side==0 ? 331 : 869;
            SwipeLift s=portraitStroke(600,x,1280,true);
            s.pause(true);
            assertTrue(s.project(42,0,0,1200,1920,244));
            float left=s.tx,top=s.ty;
            s.releaseAt(x+(side==0 ? -24 : 24),1280-dy,290,false,false);
            s.destination(true);
            assertEquals(dy==4 ? SwipeLift.Route.TURN : SwipeLift.Route.GRIP,
                    s.routeColumn(42,0,side));
            if (dy==4) {
                assertTrue(s.project(42,0,0,1200,1920,290));
                assertEquals(left,s.tx,.01);
                assertEquals(top,s.ty,.01);
                assertTrue(s.project(42,0,0,1200,1920,330));
                assertEquals(left,s.tx,.01);
                assertTrue(s.ty<top);
            }
        }
    }

    @Test public void columnBrakeLeavesOnlyAFineAdjustmentForTheLastDisplay() {
        for (int side:new int[]{0,1}) {
            SwipeLift s=uprightColumn(side);
            assertEquals(SwipeLift.Route.TURN,s.routeColumn(42,0,side));
            s.alignPage(42,330,298,1,false);
            s.alignSettle(42,330,300,1);
            float end=LiftDock.left(side,1200,1.75f,s.crop.width);
            // Replay the paired simulator writes seen on the tablet.
            for (int age:new int[]{10,25,41,58,75,91,109,112,117,118}) {
                assertTrue(s.project(42,0,0,1200,1920,290+age));
                float left=s.tx+s.crop.pad,top=s.ty;
                assertTrue(s.project(42,18,35,1600,1400,290+age));
                assertEquals(left,s.tx+s.crop.pad+18,.001);
                assertEquals(top,s.ty+35,.001);
                if (age>=109) {
                    assertEquals(70,top,.001);
                    float distance=Math.abs(left-end);
                    assertTrue("age="+age+" residual="+distance,
                            distance<=(age==109 ? 11 : age==112 ? 2 : .01));
                    if (age<118) {
                        assertTrue(distance>0);
                        assertFalse(s.canCommitReach(42,290+age));
                    } else assertEquals(0,distance,.001);
                }
            }
            assertTrue(s.settle(42,true,409));
            assertEquals(side==0,s.canStageLeft(42,409,0,true));
            assertEquals(side==1,s.canStageReach(42,409));
        }
    }

    @Test public void missedColumnFrameCanSpendItsProgressOnlyOnce() {
        for (int side:new int[]{0,1}) {
            SwipeLift s=uprightColumn(side);
            assertEquals(SwipeLift.Route.TURN,s.routeColumn(42,0,side));
            s.alignPage(42,330,298,1,false);
            s.alignSettle(42,330,300,1);
            assertTrue(s.project(42,0,0,1200,1920,325));
            float y=s.ty;
            assertTrue(s.reachCorrection()>0);
            assertTrue(s.project(42,0,0,1200,1920,323));
            assertEquals(y,s.ty,0);
            assertTrue(s.project(42,0,0,1200,1920,408));
            assertEquals(70,s.ty,.01);
        }
    }

    @Test public void repeatedTurnWritesRefitEvenWhenTheBufferAspectFlips() {
        for (int side:new int[]{0,1}) {
            SwipeLift s=uprightColumn(side);
            assertEquals(SwipeLift.Route.TURN,s.routeColumn(42,0,side));
            float w=s.crop.width,h=s.crop.height;
            for (int tick:new int[]{290,351,379,386,390,408,425}) {
                assertTrue(s.project(42,0,0,1200,1920,tick));
                float left=s.tx+s.crop.pad,top=s.ty;
                for (int width:new int[]{1700,440,1200}) {
                    assertTrue(s.project(42,17,91,width,1420,tick));
                    assertEquals(left,17+s.tx+s.crop.pad,.001);
                    assertEquals(top,91+s.ty,.001);
                    assertEquals(w,width*s.scale*(1-2*s.crop.inset),.001);
                    assertEquals(h,1420*s.scale*(1-s.crop.trim),.001);
                    assertEquals(w,s.crop.width,0);
                    assertEquals(h,s.crop.height,0);
                }
            }
            s.clear();
            assertFalse(s.turning());
        }
    }

    @Test public void delayedColumnOpeningSharesTheExcessWithLaterFrames() {
        for (int side:new int[]{0,1}) {
            SwipeLift s=uprightColumn(side);
            assertEquals(SwipeLift.Route.TURN,s.routeColumn(42,0,side));
            s.alignPage(42,330,298,1,false);
            s.alignSettle(42,330,300,1);
            float y=s.ty;
            assertTrue(s.project(42,0,0,1200,1920,317));
            assertTrue(s.reachCorrection()>0);
            assertTrue(y-s.ty<190);
            float first=s.ty;
            assertTrue(s.project(42,0,0,1200,1920,316));
            assertEquals(first,s.ty,0);
            assertTrue(s.project(42,0,0,1200,1920,408));
            assertEquals(70,s.ty,.01);
            assertTrue(s.settle(42,true,409));
            assertTrue(s.project(42,0,0,1200,1920,444));
            assertEquals(side==0,s.canStageLeft(42,445,0,true));
            assertEquals(side==1,s.canStageReach(42,445));
        }
    }

    private SwipeLift pacedHold(boolean left,int up) {
        int x=left ? 331 : 869;
        SwipeLift s=uprightHold(x,1280);
        s.releaseAt(x,1280,up,false,false,left);
        if (left) s.paceHeldLeft(0,60,1,up+3,true);
        else s.paceHeldReach(0,60,1,up+3,true);
        assertTrue(s.heldUpright());
        s.destination(true);
        assertEquals(left,s.leftClock());
        assertEquals(!left,s.reachClock());
        int ms=s.landingMs();
        assertEquals(ms,s.alignPage(42,330,up+5,1,false));
        assertEquals(ms,s.alignSettle(42,330,up+7,1));
        return s;
    }

    @Test public void heldDecisionSeparatesLateUpFromStaleProjectionAndRealMotion() {
        for (int i=0;i<7;i++) {
            SwipeLift s=uprightHold(331,1280);
            if (i==1) s.rejectWrite();
            if (i==2) s.move(331,1280,400);
            s.releaseAt(i==3 ? 375 : i==4 ? 346 : 331,1280,448,false,false,true);
            int gate=s.paceHeldLeft(0,i==5 ? 90 : 60,1,i==6 ? 465 : 451,true);
            assertEquals("gate "+i,new int[]{0,2,4,6,9,11,12}[i],gate);
            assertEquals(i==0,s.heldUpright());
            assertEquals(i==0 ? 134 : 160,s.landingMs());
        }
    }

    @Test public void mergedPortraitHoldsMoveOnlyTheInsetPassUntilHostSettle() {
        for (boolean left:new boolean[]{true,false}) for (int up:new int[]{366,445,580}) {
            SwipeLift s=pacedHold(left,up);
            int duration=s.landingMs();
            assertTrue(s.mergeReleaseInsets(42,0));
            assertTrue(s.deferReleaseInsets(42,0,false));
            assertFalse(s.deferReleaseInsets(41,0,false));
            for (int rotation:new int[]{1,2,3})
                assertFalse(s.deferReleaseInsets(42,rotation,false));
            assertFalse(s.canCommitReach(42,up+12));
            assertEquals(duration,s.landingMs());
            assertTrue(s.settle(42,true,up+duration));
            assertFalse(s.deferReleaseInsets(42,0,false));
        }
    }

    @Test public void missingPagerSettleOrHeldClockKeepsSynchronousRebuild() {
        for (int n=0;n<4;n++) {
            SwipeLift s=uprightHold(331,1280);
            s.releaseAt(331,1280,448,false,false,true);
            if (n!=2) s.paceHeldLeft(0,60,1,451,true);
            s.destination(true);
            if (n!=0) s.alignPage(42,330,453,1,false);
            if (n!=1) s.alignSettle(42,330,455,1);
            if (n==2) assertTrue(s.mergeReleaseInsets(42,0,true));
            if (n==3) s.destination(false);
            assertFalse(s.deferReleaseInsets(42,0,false));
        }
    }

    @Test public void quickPortraitRetainsItsSeparateGreenReceipt() {
        SwipeLift s=uprightHold(331,1280);
        s.releaseAt(331,1280,300,false,false,true);
        s.paceLeft(0,60,1,true);
        s.destination(true);
        s.alignPage(42,330,305,1,false);
        s.alignSettle(42,330,307,1);
        assertTrue(s.mergeReleaseInsets(42,0));
        assertFalse(s.deferReleaseInsets(42,0,false));
        assertTrue(s.deferReleaseInsets(42,0,true));
        s.destination(false);
        assertFalse(s.deferReleaseInsets(42,0,true));
    }

    @Test public void heldBrakeKeepsCruiseAndLeavesLessMotionForTheLastFrame() {
        for (boolean left:new boolean[]{true,false}) for (int up=366;up<=580;up++) {
            SwipeLift s=pacedHold(left,up);
            int duration=s.landingMs(),ramp=Math.min(32,duration-96),span=duration-ramp;
            float start=s.ty,previous=0;
            for (int dt=1;dt<=duration;dt++) {
                assertTrue(s.project(42,0,0,1200,1920,up+dt));
                float fraction=(start-s.ty)/(start-70);
                int tail=duration-dt;
                assertEquals(tail,s.heldRemaining());
                float old=dt<ramp ? dt*dt/(2f*ramp*span) :
                        tail<ramp ? 1-tail*tail/(2f*ramp*span) : (dt-ramp*.5f)/span;
                assertTrue(fraction>=previous-.000001f);
                assertTrue(fraction-previous<=1f/span+.000001f);
                if (tail>=ramp || tail==0) assertEquals(old,fraction,.000001f);
                else {
                    assertTrue(fraction>=old-.000001f);
                    assertTrue(fraction<1);
                    if (tail==ramp/4) assertTrue(1-fraction<.46f*(1-old));
                }
                previous=fraction;
            }
            assertEquals(duration,s.landingMs());
            assertEquals(70,s.ty,.001);
        }
    }

    @Test public void deliberatePortraitHoldsShareTheCurveAndOneClock() {
        for (int up=366;up<=580;up++) {
            SwipeLift left=pacedHold(true,up),right=pacedHold(false,up);
            assertEquals(left.landingMs(),right.landingMs());
            assertTrue(left.needsOpeningFrame(42,up+11));
            float y=left.ty;
            int prev=0;
            for (int dt:new int[]{0,10,9,23,23,41,57,73,90,108,117,left.landingMs()}) {
                assertTrue(left.project(42,20,71,900,1440,up+dt));
                assertTrue(right.project(42,40,91,900,1440,up+dt));
                assertEquals(left.heldRise(71),right.heldRise(91));
                assertEquals(Math.round(y-71-left.ty),left.heldRise(71));
                assertTrue(left.heldRise(71)>=prev);
                if (dt==0 || dt==9) assertEquals(prev,left.heldRise(71));
                assertEquals(-1,left.directAge());
                prev=left.heldRise(71);
            }
            assertEquals(70,71+left.ty,.01);
            assertEquals(21,20+left.tx+left.crop.pad,.01);
        }
    }

    @Test public void uprightRightHoldOnlyReusesFreshAlreadyEligibleSettledCover() {
        for (int up:new int[]{366,448,565}) {
            SwipeLift s=pacedHold(false,up);
            long end=up+s.landingMs();
            assertTrue(s.project(42,0,0,1200,1920,end-1));
            assertFalse(s.canReuseHeldRight(42,end,0,true));
            assertTrue(s.settle(42,true,end));
            assertFalse(s.canReuseHeldRight(42,end,0,true));
            assertTrue(s.project(42,0,0,1200,1920,end));
            assertTrue(s.canStageReach(42,end));
            assertFalse(s.canReuseHeldRight(42,end,0,false));
            assertFalse(s.canReuseHeldRight(42,end,1,true));
            assertFalse(s.canReuseHeldRight(43,end,0,true));
            assertFalse(s.canReuseHeldRight(42,end-1,0,true));
            assertTrue(s.canReuseHeldRight(42,end,0,true));
            assertTrue(s.canReuseHeldRight(42,end+40,0,true));
            assertFalse(s.canReuseHeldRight(42,end+41,0,true));
            s.rejectWrite();
            assertFalse(s.canReuseHeldRight(42,end,0,true));
        }
    }

    @Test public void heldReuseCannotFollowACanceledTakenOrWrongCornerTask() {
        for (int n=0;n<5;n++) {
            SwipeLift s=pacedHold(n==0,448);
            assertTrue(s.project(42,0,0,1200,1920,582));
            if (n!=1) assertTrue(s.settle(42,true,583));
            if (n==2) s.destination(false);
            if (n==3) assertEquals(1,s.take(42,true,584));
            if (n==4) assertTrue(s.project(42,0,0,1200,1920,664));
            assertFalse("case "+n,s.canReuseHeldRight(42,n==4 ? 665 : 585,0,true));
        }
    }

    @Test public void deliberateLeftDurationDoesNotGrantShortOrEarlyCapture() {
        for (int up:new int[]{366,448,565}) {
            SwipeLift s=pacedHold(true,up);
            long end=up+s.landingMs();
            assertEquals(SwipeLift.Route.OWNER,s.routeColumn(42,0,0));
            assertTrue(s.project(42,0,0,1200,1920,end-1));
            assertFalse(s.canStageHeldLeft(42,end,0,true));
            assertFalse(s.canCommitReach(42,end));
            assertTrue(s.settle(42,true,end));
            assertFalse(s.canStageHeldLeft(42,end,0,true));
            assertTrue(s.project(42,0,0,1200,1920,end));
            assertFalse(s.settledLeft(42,0));
            assertFalse(s.canStageLeft(42,end,0,true));
            assertFalse(s.canStageHeldLeft(42,end,0,false));
            assertTrue(s.canStageHeldLeft(42,end,0,true));
            assertFalse(s.canStageHeldLeft(42,end+41,0,true));
            s.rejectWrite();
            assertFalse(s.canStageHeldLeft(42,end,0,true));
        }
    }

    @Test public void heldLeftRequiresCurrentQuietGreenCompactMoveOnClover() {
        for (int i=0;i<12;i++) {
            SwipeLift s=uprightHold(331,1280);
            if (i==0) s.rejectWrite();
            if (i==1) s.pause(false);
            if (i==2) s.move(331,1280,410);
            s.releaseAt(i==3 ? 370 : 331,1280,448,i==4,false,i!=5);
            if (i==6) s.destination(false);
            s.paceHeldLeft(i==7 ? 2 : 0,i==8 ? 90 : 60,i==9 ? 2 : 1,i==10 ? 465 : 451,i!=11);
            assertFalse("case "+i,s.heldUpright());
            // The existing near-dock release already has the short clock.
            assertEquals("case "+i,i==4 ? SwipeLift.SHORT_MS : 160,s.landingMs());
        }
    }

    @Test public void resampledHeldLeftPreservesLastPaintedGripButNotDwell() {
        SwipeLift s=portraitStroke(600,323,1262,true);
        s.pause(true);
        s.original(331,1280,175,180);
        assertTrue(s.project(42,0,0,1200,1920,244));
        float x=s.tx+s.crop.pad,y=s.ty;
        s.releaseAt(331,1280,448,false,false,true);
        s.paceHeldLeft(0,60,1,451,true);
        assertTrue(s.retainedHeldPoint());
        s.destination(true);
        assertEquals(134,s.alignPage(42,330,453,1,false));
        assertEquals(134,s.alignSettle(42,330,455,1));
        assertTrue(s.project(42,30,20,1000,1440,448));
        assertEquals(x,30+s.tx+s.crop.pad,.01);
        assertEquals(y,20+s.ty,.01);
        assertTrue(s.project(42,0,0,1200,1920,582));
        assertTrue(s.settle(42,true,583));
        assertFalse(s.canStageHeldLeft(42,584,0,true));
        s.clear();
        assertFalse(s.retainedHeldPoint());
    }

    @Test public void realRetreatOrMissingPhysicalSampleCannotRescueAHeldLeftClock() {
        for (int n=0;n<8;n++) {
            SwipeLift s=portraitStroke(600,323,1262,true);
            s.pause(true);
            if (n!=0) s.original(331,1280,n==1 ? 167:175,180);
            if (n==2) s.move(323,1262,181);
            assertTrue(s.project(42,0,0,1200,1920,244));
            if (n==3) s.rejectWrite();
            s.releaseAt(n==4 ? 342:331,n==5 ? 1292:1280,448,false,false,n!=6);
            s.paceHeldLeft(0,60,1,451,n!=7);
            assertFalse("case "+n,s.heldUpright());
            assertFalse(s.retainedHeldPoint());
        }
    }

    @Test public void confirmedLeftHoldDoesNotAdvanceOnDuplicateOrReversedTicks() {
        SwipeLift s=pacedHold(true,448);
        assertEquals(134,s.landingMs());
        float y=s.ty;
        assertTrue(s.project(42,0,0,1200,1920,494));
        assertEquals(.2f,(y-s.ty)/(y-70),.001);
        int rise=s.heldRise(0);
        for (int t:new int[]{494,490,487}) {
            assertTrue(s.project(42,60,100,900,1440,t));
            assertEquals(rise,s.heldRise(100));
        }
        s.destination(false);
        assertFalse(s.leftClock());
        assertFalse(s.needsOpeningFrame(42,460));
        s.clear();
        assertFalse(s.heldUpright());
    }

    private SwipeLift wideHold(int sign,int skip) {
        SwipeLift s=wideRelease(sign,446,skip);
        s.destination(true);
        if (skip!=3) s.alignPage(23,330,450,1,false);
        if (skip!=4) s.alignSettle(23,330,452,1);
        return s;
    }

    private SwipeLift wideRelease(int sign,int up,int skip) {
        SwipeLift s=new SwipeLift();
        assertTrue(s.begin(23,1920,1200,1.75f,960,960));
        s.reachable(960,0);
        s.project(23,0,0,1920,1200,0); // acquisition anchor only
        int x=960+370*sign;
        assertTrue(s.move(x,600,221));
        s.pause(true);
        if (skip!=1) assertTrue(s.project(23,0,0,1920,1200,262));
        if (skip==2) s.move(x,600,411);
        s.releaseAt(x,600,up,false,false,true);
        return s;
    }

    @Test public void bothWideHoldsShareTheReleaseClockWithoutBorrowingShortCapture() {
        for (int up:new int[]{366,385,410,446,495,560,580}) {
            SwipeLift left=wideRelease(-1,up,0),right=wideRelease(1,up,0);
            assertEquals(0,left.paceHeldLeft(1,60,1,up+4,true));
            right.paceHeldReach(1,60,1,up+4,true);
            left.destination(true);
            right.destination(true);
            assertTrue(left.leftClock());
            assertTrue(right.reachClock());
            assertFalse(left.heldUpright());
            int ms=right.landingMs();
            assertEquals(ms,left.landingMs());
            assertEquals(ms,left.alignPage(23,330,up+6,1,false));
            assertEquals(ms,left.alignSettle(23,330,up+8,1));
            float prev=Float.MAX_VALUE;
            for (int dt=0;dt<=ms;dt++) {
                assertTrue(left.project(23,0,0,1920,1200,up+dt));
                assertTrue(right.project(23,0,0,1920,1200,up+dt));
                assertEquals(right.ty,left.ty,.01);
                assertTrue(left.ty<=prev);
                prev=left.ty;
                assertTrue(left.project(23,0,0,1920,1200,up+dt-1));
                assertEquals(prev,left.ty,.01);
            }
            assertEquals(70,left.ty,.01);
            assertTrue(left.settle(23,true,up+ms));
            assertFalse(left.canStageLeft(23,up+ms,1,true));
            assertFalse(left.coldLeft(23,up+ms,1));
            assertTrue(left.canStageHeldWide(23,up+ms,1,true));
        }
    }

    @Test public void wideLeftKeepsTheSubmittedGripAndHonorsAVeto() {
        for (boolean accept:new boolean[]{false,true}) {
            SwipeLift s=new SwipeLift();
            assertTrue(s.begin(23,1920,1200,1.75f,960,960));
            s.reachable(960,0);
            s.project(23,0,0,1920,1200,0);
            assertTrue(s.move(590,600,221));
            s.pause(true);
            assertTrue(s.project(23,0,0,1920,1200,262));
            float x=s.tx,y=s.ty;
            s.releaseAt(596,605,446,false,false,true);
            assertEquals(0,s.paceHeldLeft(1,60,1,450,true));
            s.destination(accept);
            if (accept) {
                assertTrue(s.project(23,0,0,1920,1200,446));
                assertEquals(x,s.tx,.01);
                assertEquals(y,s.ty,.01);
            } else {
                assertFalse(s.leftClock());
                assertFalse(s.watchOpening());
                assertFalse(s.canBridge(23));
                assertEquals(160,s.landingMs());
            }
        }
    }

    @Test public void aWideUpCorrectionOnlyPreservesMotionNotCaptureOrSelection() {
        for (int n=0;n<5;n++) {
            SwipeLift s=new SwipeLift();
            assertTrue(s.begin(23,1920,1200,1.75f,960,960));
            s.reachable(960,0);
            s.project(23,0,0,1920,1200,0);
            assertTrue(s.move(576,590,221));
            s.pause(true);
            assertTrue(s.project(23,0,0,1920,1200,262));
            float x=s.tx,y=s.ty;
            if (n==1) s.move(590,600,422);
            if (n==2) s.rejectWrite();
            s.releaseAt(n==3 ? 610 : n==4 ? 960 : 590,600,446,false,false,true);
            int gate=s.paceHeldLeft(1,60,1,450,true);
            if (n==4) assertEquals(-1,s.corner);
            if (n!=0) { assertNotEquals(0,gate); continue; }
            assertEquals(0,gate);
            s.destination(true);
            int ms=s.landingMs();
            assertEquals(ms,s.alignPage(23,330,450,1,false));
            assertEquals(ms,s.alignSettle(23,330,452,1));
            assertTrue(s.project(23,0,0,1920,1200,446));
            assertEquals(x,s.tx,.01);
            assertEquals(y,s.ty,.01);
            assertTrue(s.project(23,0,0,1920,1200,446+ms));
            assertTrue(s.settle(23,true,447+ms));
            assertFalse(s.canStageHeldWide(23,448+ms,1,true));
            assertFalse(s.canStageLeft(23,448+ms,1,true));
        }
    }

    @Test public void wideLeftRequiresTheHeldProjectionGreenAndFreshDisplay() {
        for (int n=0;n<9;n++) {
            SwipeLift s=wideRelease(-1,446,n);
            if (n==3) s.rejectWrite();
            if (n==4) s.destination(true);
            assertNotEquals(0,s.paceHeldLeft(n==5 ? 3 : 1,n==6 ? 90 : 60,
                    n==7 ? 0 : 1,n==8 ? 463 : 450,n!=0));
            s.destination(true);
            assertFalse(s.leftClock());
            assertEquals(160,s.landingMs());
        }
    }

    @Test public void warmWideHoldNeedsBothSettleAndAnAcceptedDockWrite() {
        for (int sign:new int[]{-1,1}) {
            for (boolean first:new boolean[]{false,true}) {
                SwipeLift s=wideHold(sign,0);
                assertTrue(s.project(23,0,0,1920,1200,605));
                if (first) assertTrue(s.settle(23,true,606));
                assertFalse(s.canStageHeldWide(23,607,1,true));
                assertTrue(s.project(23,0,0,1920,1200,608));
                assertEquals(first,s.canStageHeldWide(23,609,1,true));
                if (!first) assertTrue(s.settle(23,true,610));
                assertTrue(s.canStageHeldWide(23,648,1,true));
                assertFalse(s.canStageHeldWide(23,649,1,true));
                assertFalse(s.canStageHeldWide(23,611,1,false));
                assertFalse(s.canStageHeldWide(23,611,3,true));
                assertFalse(s.canStageHeldWide(22,611,1,true));
                assertFalse(s.canStageHeldWide(23,607,1,true));
                s.rejectWrite();
                assertFalse(s.canStageHeldWide(23,612,1,true));
            }
        }
    }

    @Test public void wideHoldExcludesNewMotionWrongLaneOrAnUnconfirmedOwner() {
        for (int sign:new int[]{-1,1}) {
            for (int skip=1;skip<=7;skip++) {
                SwipeLift s=wideHold(sign,skip);
                assertTrue(s.settle(23,true,607));
                long time=skip==7 ? 689 : 610;
                assertTrue(s.project(23,0,0,1920,1200,time));
                if (skip==5) s.destination(false);
                if (skip==6) s.take(23,true,612);
                assertFalse("skip "+skip,s.canStageHeldWide(23,time+3,1,true));
            }
        }
    }

    private SwipeLift heldLeft(int x,boolean grip,boolean pager,boolean timed) {
        SwipeLift s=portraitStroke(600,x,1280,true);
        s.pause(true);
        if (grip) assertTrue(s.project(42,0,0,1200,1920,244));
        s.releaseAt(x,1280,434,false,false);
        s.destination(true);
        if (pager) s.alignPage(42,330,443,1,false);
        if (timed) s.alignSettle(42,330,447,1);
        return s;
    }

    @Test public void heldLeftRequiresHostSettleAndActualFinalPoseInEitherOrder() {
        for (boolean first:new boolean[]{false,true}) {
            SwipeLift s=heldLeft(331,true,true,true);
            assertTrue(s.project(42,0,0,1200,1920,593));
            if (first) assertTrue(s.settle(42,true,594));
            assertFalse(s.canStageHeldLeft(42,595,0,true));
            assertTrue(s.project(42,0,0,1200,1920,596));
            assertEquals(first,s.canStageHeldLeft(42,597,0,true));
            if (!first) assertTrue(s.settle(42,true,598));
            assertTrue(s.canStageHeldLeft(42,636,0,true));
            assertFalse(s.canStageHeldLeft(42,637,0,true));
            assertFalse(s.canStageHeldLeft(42,598,0,false));
            assertFalse(s.canStageHeldLeft(43,598,0,true));
            assertFalse(s.canStageHeldLeft(42,598,1,true));
            assertFalse(s.canStageHeldLeft(42,595,0,true));
            assertFalse(s.canStageLeft(42,598,0,true));
            assertFalse(s.coldLeft(42,598,0));
            assertFalse(s.watchOpening());
            s.rejectWrite();
            assertFalse(s.canStageHeldLeft(42,600,0,true));
        }
    }

    @Test public void heldLeftExcludesOtherLanesMissingReceiptsAndRevocation() {
        for (int n=0;n<7;n++) {
            SwipeLift s=heldLeft(n==0 ? 869 : 331,n!=1,n!=2,n!=3);
            assertTrue(s.settle(42,true,596));
            assertTrue(s.project(42,0,0,1200,1920,608));
            if (n==4) s.destination(false);
            if (n==5) assertEquals(0,s.take(42,true,611));
            if (n==6) assertTrue(s.project(42,0,0,1200,1920,672));
            assertFalse("case "+n,s.canStageHeldLeft(42,n==6 ? 675 : 612,0,true));
        }
    }

    @Test public void slowUprightLeftMergesWithoutStartingAFastClock() {
        SwipeLift s=portraitStroke(600,331,1280,true);
        s.pause(true);
        assertTrue(s.project(42,0,0,1200,1920,244));
        s.releaseAt(331,1280,434,false,false);
        s.destination(true);
        assertEquals(SwipeLift.LANDING_MS,s.alignPage(42,330,443,1,false));
        assertFalse(s.mergeReleaseInsets(42,0,true));
        assertEquals(SwipeLift.LANDING_MS,s.alignSettle(42,330,447,1));
        assertTrue(s.mergeReleaseInsets(42,0,true));
        assertFalse(s.mergeReleaseInsets(42,0,false));
        assertFalse(s.mergeReleaseInsets(41,0,true));
        for (int r:new int[]{1,2,3}) assertFalse(s.mergeReleaseInsets(42,r,true));
        assertFalse(s.watchOpening());
        assertFalse(s.leftClock());
        assertEquals(SwipeLift.LANDING_MS,s.pageDuration());
        assertTrue(s.settle(42,true,604));
        assertFalse(s.mergeReleaseInsets(42,0,true));
    }

    @Test public void greenHintCannotReplaceAHostReceiptOrSwitchTheSide() {
        for (int n=0;n<5;n++) {
            int x=n==0 ? 869 : 331;
            SwipeLift s=portraitStroke(600,x,1280,true);
            s.pause(true);
            assertTrue(s.project(42,0,0,1200,1920,244));
            s.releaseAt(x,1280,434,false,false);
            s.destination(true);
            s.alignPage(42,330,443,1,n==1);
            s.alignSettle(42,330,447,n==2 ? .5f : 1);
            if (n==3) s.destination(false);
            if (n==4) s.clear();
            assertFalse(s.mergeReleaseInsets(42,0,true));
        }
    }

    @Test public void uprightLeftQuietReleaseStartsAtThePaintedGripInBothSimulators() {
        for (int[] delta:new int[][]{{16,12},{0,15},{28,9},{-14,-12}}) {
            SwipeLift s=portraitStroke(600,331,1280,true);
            s.pause(true);
            assertTrue(s.project(42,0,0,1200,1920,244));
            float x=s.tx+s.crop.pad,y=s.ty;
            s.releaseAt(331+delta[0],1280+delta[1],290,false,false,true);
            s.paceLeft(0,60,1,true);
            s.destination(true);
            assertTrue(s.leftClock());
            assertFalse(s.reachClock());
            assertEquals(118,s.alignPage(42,330,294,1,false));
            assertEquals(118,s.alignSettle(42,330,296,1));
            assertTrue(s.project(42,0,0,1200,1920,290));
            assertEquals(x,s.tx+s.crop.pad,.001f);
            assertEquals(y,s.ty,.001f);
            for (int tick:new int[]{298,314,312,331,348,365,382,399,408}) {
                assertTrue(s.project(42,0,0,1200,1920,tick));
                assertTrue(s.tx+s.crop.pad<=x+.001f && s.ty<=y+.001f);
                x=s.tx+s.crop.pad;
                y=s.ty;
                assertTrue(s.project(42,30,40,1000,1440,tick));
                assertEquals(x,30+s.tx+s.crop.pad,.001f);
                assertEquals(y,40+s.ty,.001f);
                assertFalse(s.canStageLeft(42,tick,0,true));
            }
            assertEquals(21,x,.01);
            assertEquals(70,y,.01);
            assertTrue(s.settle(42,true,409));
        }
    }

    @Test public void uprightLeftMeasuresQuietUpFromThePhysicalPointNotExtrapolation() {
        SwipeLift s=portraitStroke(600,323,1262,true);
        s.pause(true);
        s.original(331,1280,175,180);
        assertTrue(s.hasColumnSample());
        assertFalse(s.hasOriginal()); // Not a pinned rim sample.
        assertTrue(s.project(42,0,0,1200,1920,244));
        float x=s.tx+s.crop.pad,y=s.ty;
        s.releaseAt(347,1292,290,false,false,true);
        assertFalse(s.hasColumnSample());
        s.paceLeft(0,60,1,true);
        s.destination(true);
        assertTrue(s.leftClock());
        assertTrue(s.project(42,30,20,1000,1440,290));
        assertEquals(x,30+s.tx+s.crop.pad,.001f);
        assertEquals(y,20+s.ty,.001f);
        assertTrue(s.project(42,0,0,1200,1920,305));
        assertTrue(s.tx+s.crop.pad<x && s.ty<y);
    }

    @Test public void uprightLeftRejectsStaleExtrapolationAndPhysicalRetreat() {
        for (int n=0;n<11;n++) {
            SwipeLift s=portraitStroke(600,323,1262,true);
            s.pause(true);
            if (n!=0) s.original(n==4 ? 321:331,n==5 ? 1295:1280,
                    n==1 ? 167:175,n==2 ? 179:180);
            if (n==3) s.move(323,1262,181);
            assertTrue(s.project(42,0,0,1200,1920,244));
            if (n==6) s.rejectWrite();
            s.releaseAt(n==7 ? 364:n==10 ? 307:347,n==10 ? 1248:1292,
                    n==8 ? 243:290,false,false,n!=9);
            s.paceLeft(0,60,1,true);
            s.destination(true);
            assertFalse("case "+n,s.leftClock());
        }
    }

    @Test public void uprightLeftDoesNotSaveAnUnconfirmedShiftOrRealRetreat() {
        for (int n=0;n<10;n++) {
            SwipeLift s=portraitStroke(600,331,1280,true);
            s.pause(true);
            if (n!=0) assertTrue(s.project(42,0,0,1200,1920,244));
            if (n==1) s.rejectWrite();
            if (n==2) s.move(345,1292,279);
            s.releaseAt(n==3 ? 364 : n==4 ? 600 : 347,1292,n==5 ? 243 : 290,
                    false,false,n!=6);
            s.paceLeft(n==7 ? 2 : 0,n==8 ? 90 : 60,1,true);
            s.destination(n!=9);
            assertFalse("case "+n,s.leftClock());
            if (n==4 || n==9) assertFalse(s.canBridge(42));
        }
    }

    @Test public void compactReleaseStaysContinuousAcrossTheRetreatRadius() {
        for (int sign:new int[]{-1,1}) for (int gap:new int[]{55,56,57,80,132,146,165,190,271}) {
            int end=600+269*sign;
            int dx=Math.round(.4f*gap),dy=Math.round(.9165f*gap);
            SwipeLift s=portraitStroke(600,end+sign*dx,1280-dy,true,116);
            s.pause(true);
            assertTrue(s.project(42,0,0,1200,1920,250));
            float x=s.tx+s.crop.pad,y=s.ty;
            s.releaseAt(end,1280,289,false,false,sign<0);
            if (sign<0) s.paceLeft(0,60,1,true);
            else { s.paceReach(0,60,1); s.tuneReach(291,true); }
            s.destination(true);
            assertEquals(sign<0?0:1,s.corner);
            assertFalse(s.leftClock());
            assertEquals(SwipeLift.SHORT_MS,s.landingMs());
            for (int i=0;i<=SwipeLift.SHORT_MS;i++) {
                assertTrue(s.project(42,30,20,1000,1440,289+i));
                float u=30+s.tx+s.crop.pad,v=20+s.ty;
                if (i==0) {
                    assertEquals("side "+sign+" gap "+gap,x,u,.001f);
                    assertEquals(y,v,.001f);
                }
                assertTrue(sign*(u-x)>=-.001f && v<=y+.001f);
                x=u; y=v;
            }
            assertEquals(sign<0?21:987,Math.round(x));
            assertEquals(70,y,.01f);
        }
    }

    @Test public void diagonalToleranceUsesDistanceToTheStrokeNotToItsEnd() {
        for (int sign:new int[]{-1,1}) for (int endY:new int[]{1299,1305}) {
            int end=600+sign*269;
            SwipeLift s=portraitStroke(600,end+sign*52,1158,true,116);
            s.pause(true);
            assertTrue(s.project(42,0,0,1200,1920,250));
            s.releaseAt(end,endY,289,false,false,sign<0);
            if (sign<0) s.paceLeft(0,60,1,true);
            else { s.paceReach(0,60,1); s.tuneReach(291,true); }
            s.destination(true);
            assertEquals(sign<0?0:1,s.corner);
            // Both releases are in the full lane. Only the second
            // misses the 10.5 px perpendicular tolerance.
            assertEquals(endY==1299,s.columnSeam() || s.rightSeam());
        }
    }

    @Test public void alignedCorrectionDoesNotReachIntoTheSideOrUpperBands() {
        for (int sign:new int[]{-1,1}) for (boolean side:new boolean[]{true,false}) {
            int end=600+sign*(side ? 370 : 269);
            int gap=side ? 90 : 150;
            SwipeLift s=portraitStroke(600,end+sign*gap,side ? 1124 : 924,true,116);
            s.pause(true);
            assertTrue(s.project(42,0,0,1200,1920,250));
            s.releaseAt(end,1280,289,false,false,sign<0);
            if (sign<0) s.paceLeft(0,60,1,true);
            else { s.paceReach(0,60,1); s.tuneReach(291,true); }
            s.destination(true);
            assertFalse(s.columnSeam() || s.rightSeam());
        }
    }

    @Test public void longReleaseCorrectionNeedsOneQuietProjectedDiagonal() {
        for (int sign:new int[]{-1,1}) for (int n=0;n<13;n++) {
            int end=600+269*sign;
            SwipeLift s=portraitStroke(600,end+sign*52,1158,true,116);
            s.pause(true);
            if (n!=0) assertTrue(s.project(42,0,0,1200,1920,213));
            if (n==1) s.rejectWrite();
            if (n==2) s.move(end+sign*44,1182,241);
            int x=n==3 ? 600 : n==4 ? end+sign*40 : end;
            s.releaseAt(x,n==5 ? 1130 : n==6 ? 1305 : 1280,n==7 ? 218 : 289,
                    false,false,sign<0 && n!=8);
            int rotation=n==9 ? 2 : 0;
            if (sign<0) s.paceLeft(rotation,60,1,n!=10);
            else { s.paceReach(rotation,60,1); s.tuneReach(291,n!=8 && n!=10); }
            if (n==11) s.rejectWrite();
            s.destination(n!=12);
            assertFalse("side "+sign+" case "+n,s.columnSeam() || s.rightSeam());
            if (n==3 || n==12) assertFalse(s.canBridge(42));
        }
    }

    @Test public void uprightSeamCannotReplaceADropVoteOrReviveAnOldPose() {
        for (int n=0;n<12;n++) {
            SwipeLift s=portraitStroke(600,323,1262,true);
            s.pause(true);
            if (n!=0) assertTrue(s.project(42,0,0,1200,1920,250));
            if (n==1) s.rejectWrite();
            if (n==2) s.move(350,1288,279);
            s.releaseAt(n==3 ? 395 : 364,n==4 ? 1240 : 1292,290,false,false,n!=5);
            s.paceLeft(n==6 ? 2 : 0,n==7 ? 90 : 60,n==8 ? 0 : 1,n!=9);
            if (n==10) s.rejectWrite();
            s.destination(n!=11);
            assertFalse("case "+n,s.columnSeam());
            if (n==11) assertFalse(s.canBridge(42));
        }
    }

    @Test public void smallUprightReleaseRetreatUsesThePaintedOriginButNotTheFastClock() {
        for (boolean sample:new boolean[]{true,false}) {
            SwipeLift s=portraitStroke(600,323,1262,true);
            s.pause(true);
            if (sample) s.original(331,1280,175,180);
            assertTrue(s.project(42,0,0,1200,1920,250));
            float x=s.tx+s.crop.pad,y=s.ty;
            s.releaseAt(364,1292,290,false,false,true);
            assertEquals(0,s.corner);
            assertTrue(s.withinTile(364,1292,364,1292,365,1293));
            s.paceLeft(0,60,1,true);
            s.destination(true);
            assertFalse(s.leftClock());
            assertEquals(SwipeLift.SHORT_MS,s.landingMs());
            assertTrue(s.columnSeam());
            assertTrue(s.project(42,30,20,1000,1440,290));
            assertEquals(x,30+s.tx+s.crop.pad,.001f);
            assertEquals(y,20+s.ty,.001f);
            for (int i=1;i<=118;i++) {
                assertTrue(s.project(42,30,20,1000,1440,290+i));
                float u=30+s.tx+s.crop.pad,v=20+s.ty;
                assertTrue(u<=x+.001f && v<=y+.001f);
                x=u; y=v;
            }
            assertEquals(21,x,.01f);
            assertEquals(70,y,.01f);
        }
    }

    @Test public void rightUprightRetreatLandsFromTheLastDrawnGrip() {
        for (int dx:new int[]{33,41}) {
            SwipeLift s=portraitStroke(600,877,1262,true);
            s.pause(true);
            assertTrue(s.project(42,0,0,1200,1920,250));
            float x=s.tx+s.crop.pad,y=s.ty;
            s.releaseAt(877-dx,1274,290,false,false);
            assertEquals(1,s.corner);
            assertTrue(s.withinTile(877-dx,1274,877-dx,1274,878-dx,1275));
            s.paceReach(0,60,1);
            s.tuneReach(296,true);
            s.destination(true);
            assertTrue(s.reachClock());
            assertFalse(s.leftClock());
            assertEquals(118,s.alignPage(42,300,298,1,false));
            assertEquals(118,s.alignSettle(42,300,301,1));
            assertFalse(s.watchOpening());
            for (int i=0;i<=118;i++) {
                assertTrue(s.project(42,30,20,1000,1440,290+i));
                float u=30+s.tx+s.crop.pad,v=20+s.ty;
                if (i==0) {
                    assertEquals(x,u,.001f);
                    assertEquals(y,v,.001f);
                }
                assertTrue(u>=x-.001f && v<=y+.001f);
                x=u; y=v;
            }
            assertTrue(s.rightSeam());
            assertEquals(1179,x+s.crop.width,.001f);
            assertEquals(987,Math.round(x));
            assertEquals(70,y,.01f);
        }
    }

    @Test public void rightUprightRetreatNeedsAQuietLiveSameSideProjection() {
        for (int n=0;n<14;n++) {
            SwipeLift s=portraitStroke(600,877,1262,true);
            s.pause(true);
            if (n!=0) assertTrue(s.project(42,0,0,1200,1920,240));
            if (n==1) s.rejectWrite();
            if (n==2) s.move(851,1282,278);
            int x=n==3 ? 810 : n==4 ? 920 : n==5 ? 600 : 844;
            s.releaseAt(x,n==6 ? 1250 : 1274,n==7 ? 243 : 290,false,n==8);
            s.paceReach(n==9 ? 2 : 0,n==10 ? 90 : 60,n==11 ? 0 : 1);
            s.tuneReach(296,n!=12);
            s.destination(n!=13);
            assertFalse("case "+n,s.rightSeam());
            if (n==5 || n==13) assertFalse(s.canBridge(42));
        }
    }

    private SwipeLift uprightRetreat() {
        SwipeLift s=portraitStroke(600,323,1262,true);
        s.pause(true);
        s.original(331,1280,175,180);
        assertTrue(s.project(42,0,0,1200,1920,250));
        s.releaseAt(364,1292,290,false,false,true);
        s.paceLeft(0,60,1,true);
        s.destination(true);
        assertTrue(s.columnSeam());
        return s;
    }

    @Test public void seamOpeningUsesOneHostFrameWithoutEarlierHandoff() {
        SwipeLift s=uprightRetreat();
        assertFalse(s.watchOpening());
        assertEquals(118,s.alignPage(42,330,298,1,false));
        assertFalse(s.watchOpening());
        assertEquals(118,s.alignSettle(42,330,300,1));
        assertTrue(s.watchOpening());
        assertFalse(s.needsOpeningFrame(41,302));
        assertFalse(s.needsOpeningFrame(42,290));
        assertFalse(s.needsOpeningFrame(42,315));
        assertTrue(s.needsOpeningFrame(42,302));
        float start=s.ty;
        assertTrue(s.project(42,0,0,1200,1920,302));
        float y=s.ty;
        assertTrue(start-y>46 && start-y<66);
        assertFalse(s.needsOpeningFrame(42,305));
        for (int dt:new int[]{12,9,12}) {
            assertTrue(s.project(42,0,20,1200,1920,290+dt));
            assertEquals(y,20+s.ty,.001f);
        }
        for (int dt=13;dt<=118;dt++) {
            assertTrue(s.project(42,0,0,1200,1920,290+dt));
            assertTrue(s.ty<=y+.001f);
            y=s.ty;
        }
        assertEquals(70,y,.001f);
        assertFalse(s.leftClock());
        assertFalse(s.canCommitReach(42,408));
        assertFalse(s.canStageLeft(42,408,0,true));
        assertTrue(s.settle(42,true,410));
        assertTrue(s.canStageLeft(42,410,0,true));
    }

    @Test public void seamOpeningRequiresBothEarlyHostReceiptsBeforeMotion() {
        for (int n=0;n<9;n++) {
            SwipeLift s=uprightRetreat();
            if (n!=0) s.alignPage(42,330,298,1,n==1);
            if (n==2) assertTrue(s.project(42,0,0,1200,1920,299));
            if (n!=3) s.alignSettle(n==4 ? 41 : 42,330,n==5 ? 315 : 300,n==6 ? .5f : 1);
            if (n==7) s.rejectWrite();
            if (n==8) s.destination(false);
            assertFalse("case "+n,s.watchOpening());
            assertFalse("case "+n,s.needsOpeningFrame(42,302));
            assertFalse(s.leftClock());
        }
    }

    @Test public void lateSeamSpreadsAnOversizedFirstStepWithoutChangingTheDeadline() {
        for (int dt:new int[]{32,38,41,49,60}) {
            SwipeLift s=uprightRetreat();
            s.alignPage(42,330,313,1,false);
            s.alignSettle(42,330,318,1);
            assertFalse(s.watchOpening());
            float start=s.ty;
            assertTrue(s.project(42,0,0,1200,1920,290+dt));
            float first=(start-s.ty)/(start-70);
            float t=dt/118f,base=t*t*(3-2*t);
            assertEquals(dt<=59 ? Math.min(base,Math.max(.2f,base-.14f*(1-base))) : base,first,.0001f);
            float prev=s.ty;
            for (int age=dt;age<=118;age++) {
                assertTrue(s.project(42,30,40,1050,1600,290+age));
                float y=40+s.ty;
                assertTrue(y<=prev+.001f);
                if (age==dt) assertEquals(prev,y,.001f);
                prev=y;
            }
            assertEquals(70,prev,.001f);
            assertEquals(118,s.pageDuration());
            assertFalse(s.leftClock());
            assertFalse(s.canStageLeft(42,408,0,true));
        }
    }

    @Test public void lateSeamNeverChargesProgressBeforeBothReceipts() {
        for (int n=0;n<3;n++) {
            SwipeLift s=uprightRetreat();
            if (n!=0) s.alignPage(42,330,313,1,false);
            if (n!=1) s.alignSettle(42,330,318,1);
            if (n==2) s.rejectWrite();
            assertTrue(s.project(42,0,0,1200,1920,328));
            assertEquals(0,s.reachCorrection());
        }
    }

    @Test public void portraitLeftClockNeverReusesARightProjection() {
        SwipeLift s=portraitStroke(600,331,1280,true);
        s.pause(true);
        assertTrue(s.project(42,0,0,1200,1920,244));
        s.releaseAt(331,1280,290,false,false);
        s.paceLeft(0,60,1,true);
        s.destination(true);
        s.alignPage(42,330,298,1,false);
        s.alignSettle(42,330,300,1);
        assertTrue(s.leftClock());
        assertTrue(s.mergeReleaseInsets(42,0));
        assertFalse(s.mergeReleaseInsets(42,1));
        assertFalse(s.needsOpeningFrame(41,302));
        assertFalse(s.mergeReleaseInsets(42,2));
        assertFalse(s.reachClock());
        s.destination(false);
        assertFalse(s.needsOpeningFrame(42,305));
        assertFalse(s.mergeReleaseInsets(42,0));
    }

    @Test public void coldLeftReturnCannotBorrowALaterDockOrAnotherTask() {
        for (int i=0;i<9;i++) {
            SwipeLift s=leftRelease();
            s.paceLeft(1,60,1,true);
            s.tuneLeft(294);
            s.destination(true);
            if (i!=1) s.alignPage(23,300,299,1,false);
            if (i!=2) s.alignSettle(23,300,300,1);
            assertTrue(s.project(23,0,0,1920,1200,i==3?391:392));
            assertTrue(s.settle(23,true,393));
            assertFalse(s.returnedLane(23,1,true));
            s.noteLeftDock(23,i==4?433:393,i==5?0:1,i!=6);
            if (i==7) s.rejectWrite();
            assertTrue(s.project(23,0,0,1920,1200,416));
            if (i==8) assertEquals(0,s.take(23,true,417));
            assertEquals(i==0,s.returnedLane(23,1,true));
            assertFalse(s.returnedLane(23,0,true));
            assertFalse(s.returnedLane(23,1,false));
            assertFalse(s.returnedLane(24,1,true));
            s.clear();
            assertFalse(s.returnedLane(23,1,true));
        }
    }

    @Test public void leftPreparationNeedsBothClocksAndALiveEndPose() {
        for (boolean page:new boolean[]{false,true}) for (boolean settle:new boolean[]{false,true}) {
            SwipeLift s=leftRelease();
            s.destination(true);
            if (page) s.alignPage(23,350,300,1,false);
            if (settle) s.alignSettle(23,350,301,1);
            assertTrue(s.project(23,0,0,1920,1200,407));
            assertFalse(s.canStageLeft(23,408,1,true));
            assertTrue(s.settle(23,true,409));
            assertFalse(s.canStageLeft(23,410,1,true));
            assertTrue(s.project(23,0,0,1920,1200,412));
            assertFalse(s.canStageLeft(23,411,1,true));
            assertEquals(page && settle,s.canStageLeft(23,452,1,true));
            assertFalse(s.canStageLeft(23,453,1,true));
            assertFalse(s.canCommitReach(23,420));
            s.rejectWrite();
            assertFalse(s.canStageLeft(23,454,1,true));
        }
    }

    @Test public void leftStageEndsOnTakeEvenIfStillAligned() {
        SwipeLift s=leftRelease();
        s.destination(true);
        s.alignPage(23,350,300,1,false);
        s.alignSettle(23,350,301,1);
        assertTrue(s.project(23,0,0,1920,1200,412));
        assertFalse(s.canStageLeft(23,412,1,true));
        assertTrue(s.settle(23,true,413));
        assertTrue(s.canStageLeft(23,414,1,true));
        assertEquals(0,s.take(23,true,415));
        assertFalse(s.canStageLeft(23,416,1,true));
    }

    @Test public void leftGripSurvivesHostWriteWhileTargetIsPending() {
        SwipeLift s=leftRelease();
        float x=40+s.tx+1600*s.scale*s.crop.inset,y=50+s.ty;
        assertTrue(s.project(23,200,150,1152,720,322));
        assertEquals(x,200+s.tx+1152*s.scale*s.crop.inset,.01);
        assertEquals(y,150+s.ty,.01);
        s.destination(false);
        assertFalse(s.canBridge(23));
        assertFalse(s.canStageLeft(23,330,1,true));
    }

    @Test public void lastPagerWriteBeforeDestinationCannotPullTheTileBack() {
        SwipeLift s=releasedReach();
        float x=40+s.tx+1600*s.scale*s.crop.inset,y=50+s.ty;
        for (int dt:new int[]{0,8,16,24,32}) {
            assertTrue(s.project(23,200,150,1152,720,290+dt));
            assertEquals(x,200+s.tx+1152*s.scale*s.crop.inset,.01);
            assertEquals(y,150+s.ty,.01);
            assertFalse(s.canBridge(23));
        }
        s.destination(true);
        assertTrue(s.project(23,200,150,1152,720,323));
        assertTrue(200+s.tx+1152*s.scale*s.crop.inset>x);
        assertTrue(150+s.ty<y);
        assertTrue(s.project(23,200,150,1152,720,408));
        assertEquals(70,150+s.ty,.01);
    }

    @Test public void unconfirmedReachCannotExtendTheReleaseOrIgnoreVeto() {
        SwipeLift s=releasedReach();
        assertTrue(s.project(23,40,50,1600,1000,322));
        float y=50+s.ty;
        assertTrue(s.project(23,40,50,1600,1000,323));
        assertEquals(y,50+s.ty,.2);
        assertFalse(s.project(23,40,50,1600,1000,408));
        assertFalse(s.canBridge(23));
        s=releasedReach();
        s.destination(false);
        assertTrue(s.project(23,40,50,1600,1000,306));
        assertTrue(50+s.ty<y);
        assertFalse(s.canBridge(23));
        assertFalse(s.settle(23,true,411));
    }

    @Test public void shortDiagonalNeverSelectsOnStraightOrLowGesture() {
        for (int[] a:new int[][]{{960,350},{1580,847},{1380,715},{1230,510}}) {
            SwipeLift s=new SwipeLift();
            assertTrue(s.begin(23,1920,1200,1.75f,960,960));
            s.reachable(960,0);
            s.move(a[0],a[1],190);
            assertEquals(-1,s.corner);
        }
    }

    private static float near(SwipeLift lift,boolean right) {
        float left=lift.tx+lift.crop.pad;
        return right ? 1920-left-lift.crop.width : left;
    }

    private static SwipeLift docked(int side) {
        SwipeLift s=new SwipeLift();
        assertTrue(s.begin(23,1920,1200,1.75f,960,845));
        s.project(23,0,0,1920,1200,0);
        s.move(side==0 ? 82:1838,86,100);
        assertTrue(s.project(23,0,0,1920,1200,130));
        s.pause(true);
        return s;
    }

    private static SwipeLift releasedEdge(int side, boolean page, boolean settle) {
        SwipeLift s=docked(side);
        s.releaseAt(side==0?82:1838,86,220,true,true);
        s.paceEdge(1,60,236);
        s.destination(true);
        if (page) assertEquals(96,s.alignPage(23,350,237,1,false));
        if (settle) assertEquals(96,s.alignSettle(23,350,238,1));
        return s;
    }

    @Test public void overlappingTheStaticSwitchCannotCommitOrMoveTheLiveTask() {
        for (int side=0;side<2;side++) {
            SwipeLift s=releasedEdge(side,true,true);
            assertFalse(s.canOverlap(23,280)); // no projected frame
            for (int i=0;i<=114;i++) {
                assertTrue(s.project(23,0,0,1920,1200,220+i));
                float y=s.ty;
                assertEquals(i>=80 && i<=112,s.canOverlap(23,220+i));
                if (s.canOverlap(23,220+i)) assertTrue(70-y<=7.001f);
                assertFalse(s.canOverlap(24,220+i));
                assertEquals(-1,s.take(23,true,220+i));
                assertEquals(y,s.ty,0);
            }
            assertTrue(s.settle(23,true,335));
            assertEquals(side,s.take(23,true,336));
            assertEquals(-1,s.take(23,true,337));
        }
    }

    @Test public void firstAndExpensiveCoversWaitForAnActualEndPose() {
        for (int side=0;side<2;side++) for (long cost:new long[]{-1,9,36,Long.MAX_VALUE}) {
            SwipeLift s=releasedEdge(side,true,true);
            assertTrue(s.project(23,0,0,1920,1200,315));
            assertTrue(s.canOverlap(23,315));
            assertFalse(s.canStartCover(23,315,cost));
            assertFalse(s.canStartCover(23,320,cost));
            assertTrue(s.project(23,0,0,1920,1200,316));
            assertEquals(70,s.ty,.001f);
            assertTrue(s.canStartCover(23,320,cost));
            assertFalse(s.canStartCover(24,320,cost));
            assertFalse(s.canStartCover(23,333,cost));
            assertEquals(-1,s.take(23,true,320));
            assertTrue(s.settle(23,true,325));
            assertFalse(s.canStartCover(23,325,cost));
        }
    }

    @Test public void recheckHeadroomWhenPostedCoverRuns() {
        SwipeLift s=releasedEdge(0,true,true);
        assertTrue(s.project(23,0,0,1920,1200,300));
        for (int cost=0;cost<=8;cost++) {
            assertTrue(s.canStartCover(23,312-cost,cost));
            assertFalse(s.canStartCover(23,313-cost,cost));
        }
        assertTrue(s.project(23,0,0,1920,1200,317));
        assertTrue(s.canStartCover(23,331,8));
        s.destination(false);
        assertFalse(s.canStartCover(23,331,0));
    }

    @Test public void expensiveWideCoverUsesOnlyTheCommittedEndOpportunity() {
        for (int side=0;side<2;side++) for (long cost:new long[]{-1,0,8,9,41}) {
            SwipeLift s=releasedEdge(side,true,true);
            assertTrue(s.project(23,0,0,1920,1200,315));
            assertFalse(s.waitForFrame(cost));
            assertTrue(s.project(23,0,0,1920,1200,316));
            assertEquals(cost<0 || cost>8,s.waitForFrame(cost));
            assertTrue(s.canStartCover(23,332,cost));
            assertFalse(s.canStartCover(23,333,cost));
            assertTrue(s.settle(23,true,336));
            assertFalse(s.waitForFrame(cost));
            assertFalse(s.canStartCover(23,336,cost));
            assertEquals(side,s.take(23,true,340));
        }
    }

    @Test public void unalignedOrRevokedCoverNeverArmsACommit() {
        for (int i=0;i<3;i++) {
            SwipeLift s=releasedEdge(0,i!=0,i!=1);
            assertTrue(s.project(23,0,0,1920,1200,316));
            if (i==2) s.destination(false);
            assertFalse(s.waitForFrame(-1));
            s.clear();
            assertFalse(s.waitForFrame(65));
        }
    }

    @Test public void receiptMeasuresSubmissionNotDrawDelay() {
        LiftBarrier b=new LiftBarrier(23,0,9,100);
        assertEquals(-1,b.costMs());
        b.submitted(99);
        assertEquals(-1,b.costMs());
        b.submitted(105);
        assertEquals(LiftBarrier.State.WAIT,b.poll(23,0,9,180,true,()->true,()->true));
        b.run();
        assertEquals(LiftBarrier.State.ACCEPT,b.poll(23,0,9,220,true,()->true,()->true));
        b.submitted(230);
        assertEquals(5,b.costMs());
    }

    @Test public void earlyCoverRejectsStaleFramesAndEitherUnalignedClock() {
        for (int i=0;i<4;i++) {
            SwipeLift s=releasedEdge(0,(i&1)!=0,(i&2)!=0);
            assertTrue(s.project(23,0,0,1920,1200,300));
            assertFalse(s.canOverlap(23,299));
            assertEquals(i==3,s.canOverlap(23,324));
            assertFalse(s.canOverlap(23,325));
            assertTrue(s.project(23,0,0,1920,1200,322));
            assertFalse(s.canOverlap(23,333));
        }
    }

    @Test public void earlyCoverExpiresOnSettleRevocationOrCancellation() {
        for (int i=0;i<3;i++) {
            SwipeLift s=releasedEdge(1,true,true);
            assertTrue(s.project(23,0,0,1920,1200,300));
            assertTrue(s.canOverlap(23,301));
            if (i==0) assertTrue(s.settle(23,true,302));
            else if (i==1) { s.destination(false); s.destination(true); }
            else s.clear();
            assertFalse(s.canOverlap(23,303));
            assertEquals(i==0?1:-1,s.take(23,true,304));
        }
    }

    @Test public void flushReleaseKeepsTheSamePeakSpeedAndExactDestination() {
        for (int side=0;side<=1;side++) {
            SwipeLift s=docked(side);
            s.releaseAt(side==0?82:1838,86,220,true,true);
            s.paceEdge(1,60,236);
            assertTrue(s.paced());
            s.destination(true);
            assertEquals(96,s.alignPage(23,350,237,1,false));
            assertEquals(96,s.alignSettle(23,350,238,1));
            float last=0;
            for (int i=0;i<=96;i++) {
                assertTrue(s.project(23,0,0,1920,1200,220+i));
                assertTrue(s.ty>=last && s.ty-last<=70/80f+.001f);
                if (i==16 || i==48 || i==80 || i==96)
                    assertEquals(i==16?7:i==48?35:i==80?63:70,s.ty,.01f);
                last=s.ty;
                assertTrue(s.project(23,0,0,1920,1200,219+i));
                assertEquals(last,s.ty,.001f);
            }
            assertEquals(21,near(s,side==1),.01f);
            assertEquals(-1,s.take(23,true,320));
            assertTrue(s.settle(23,true,330));
            assertEquals(side,s.take(23,true,360));
        }
    }

    @Test public void pacingCannotChangeEligibilityOrLeakIntoNextSwipe() {
        for (int i=0;i<9;i++) {
            SwipeLift s=docked(0);
            if (i==6) s.pause(false);
            if (i==7) s.move(960,400,210);
            s.release(220,true);
            s.paceEdge(i==0?3:1,i==1?90:i==2?Float.NaN:i==3?58:60,i==4?237:i==5?219:220);
            assertEquals(i==8,s.paced());
            if (i==8) {
                s.destination(false);
                assertFalse(s.paced());
                assertEquals(-1,s.corner);
            }
            assertEquals(i<6?118:160,s.landingMs());
            s.clear();
            assertFalse(s.paced());
        }
    }

    @Test public void closeButNotFlushRetainsShortTrip() {
        SwipeLift s=docked(0);
        s.move(144,80,150);
        assertTrue(s.project(23,0,0,1920,1200,180));
        assertTrue(near(s,false)>0);
        s.release(280,true);
        s.paceEdge(1,60,280);
        assertEquals(118,s.landingMs());
    }

    @Test public void shortTripNeedsTheActualCropOnTheSelectedSide() {
        for (int side=0;side<2;side++) {
            SwipeLift s=docked(side);
            int l=side==0 ? 0:1696;
            assertTrue(s.nearDock(side,l,0,l+224,277));
            assertFalse(s.nearDock(1-side,l,0,l+224,277));
            assertFalse(s.nearDock(side,l,0,l+230,277));
            assertFalse(s.nearDock(side,l,0,l+224,272));
            assertFalse(s.nearDock(side,l,160,l+224,437));
            s.move(960,400,240);
            assertFalse(s.nearDock(side,l,0,l+224,277));
        }
    }

    @Test public void closeReleaseUsesOneClockForTilePagerAndReturn() {
        for (int side=0;side<2;side++) {
            SwipeLift s=docked(side);
            s.release(206,true);
            assertEquals(118,s.landingMs());
            assertEquals(350,s.alignSettle(23,350,207,1));
            s.destination(true);
            assertEquals(350,s.alignPage(23,350,208,.5f,false));
            assertEquals(350,s.alignPage(23,350,208,1,true));
            assertEquals(118,s.alignPage(23,350,209,1,false));
            assertEquals(118,s.alignSettle(23,350,210,1));
            assertEquals(side,s.absorbedEdge(23,324,side==0,side==1));
            assertEquals(-1,s.absorbedEdge(23,325,side==0,side==1));
            assertTrue(s.project(23,0,0,1920,1200,265));
            assertEquals(35,s.ty,.01f);
            assertTrue(s.project(23,0,0,1920,1200,324));
            assertEquals(70,s.ty,.01f);
            assertEquals(side==0 ? 21:1675,s.tx+s.crop.pad,1);
            assertEquals(-1,s.take(23,true,325));
            assertTrue(s.settle(23,true,336));
            assertEquals(-1,s.take(23,false,350));
            assertEquals(side,s.take(23,true,369));
        }
    }

    @Test public void shortTripDoesNotPromoteAnUnsettledFingerOrMiss() {
        for (int i=0;i<6;i++) {
            SwipeLift s=docked(0);
            if (i==0) s.pause(false);
            if (i==1) s.move(65,50,194);
            s.release(i==2 ? 205:220,i!=3);
            if (i>=4) {
                assertEquals(118,s.landingMs());
                if (i==4) s.destination(false);
                else s.clear();
            }
            assertEquals(160,s.landingMs());
            if (i==0 || i>=4) assertEquals(-1,s.corner);
        }
    }

    @Test public void stationaryRecoilUsesShortTripButNotTheNextGesture() {
        SwipeLift s=docked(0);
        assertEquals(1,s.takeRecoil(23,210,0,.1f));
        s.release(220,true);
        s.destination(true);
        assertEquals(118,s.alignPage(23,350,222,1,false));
        assertEquals(118,s.alignSettle(23,350,223,1));
        assertEquals(1,s.recoilWeight(23,279,-96,.05f,1920),0);
        assertEquals(0,s.recoilWeight(23,338,-96,.05f,1920),0);
        assertEquals(-1,s.recoilWeight(23,457,-96,.05f,1920),0);
        assertTrue(s.begin(24,1920,1200,1.75f,960,820));
        assertEquals(160,s.landingMs());
    }

    @Test public void leadingEdgeDoesNotRecedeAsWideThumbnailNarrows() {
        for (boolean right:new boolean[]{true,false}) for (int step:new int[]{12,24,41,67}) {
            SwipeLift lift=new SwipeLift();
            assertTrue(lift.begin(4,1920,1200,1.75f,right?1152:768,960));
            lift.project(4,0,0,1920,1200,0);
            float previous=Float.MAX_VALUE;
            for (int edge=350;edge>60;edge-=step) {
                float y=86+(edge-82)*1109f/878;
                float x=right?1920-edge:edge;
                lift.move(x,y,400-edge);
                assertTrue(lift.project(4,0,0,960,600,400-edge));
                float gap=near(lift,right);
                assertTrue("reversed "+previous+" -> "+gap,gap<=previous+.01f);
                assertTrue(gap>=-.01f && gap<=edge && gap+lift.crop.width>=edge-.01f);
                assertTrue(lift.project(4,0,0,960,600,402-edge));
                assertEquals(gap,near(lift,right),.001f);
                previous=gap;
            }
        }
    }

    @Test public void cornerCorrectionReleasesOnRetreatAndDoesNotFollowAcrossTheScreen() {
        SwipeLift lift=new SwipeLift();
        assertTrue(lift.begin(4,1920,1200,1.75f,768,960));
        lift.project(4,0,0,1920,1200,0);
        lift.move(235,279,200);
        assertTrue(lift.project(4,0,0,960,600,200));
        float start=near(lift,false);
        lift.move(150,171,290);
        assertTrue(lift.project(4,0,0,960,600,290));
        float held=near(lift,false);
        assertTrue(held<=start);
        lift.move(152,172,295);
        assertTrue(lift.project(4,0,0,960,600,295));
        assertTrue(near(lift,false)<=held+4);
        lift.move(960,200,510);
        assertTrue(lift.project(4,0,0,960,600,510));
        assertEquals(960,near(lift,false)+lift.crop.width*.4f,.001f);
        lift.move(1838,86,720);
        assertTrue(lift.project(4,0,0,960,600,720));
        assertEquals(0,near(lift,true),.001f);
        assertEquals(1,lift.corner);
    }

    @Test public void constrainedCornerLandsWithoutResettingOnUpOrLeakingIntoAnotherDrag() {
        SwipeLift lift=new SwipeLift();
        for (int i=0;i<3;i++) {
            assertTrue(lift.begin(4,1920,1200,1.75f,768,960));
            lift.project(4,0,0,1920,1200,0);
            lift.move(228,270,180);
            assertTrue(lift.project(4,0,0,960,600,180));
            if (i==0) {
                float gap=near(lift,false);
                lift.move(162,93,240);
                lift.pause(true);
                assertTrue(lift.project(4,0,0,960,600,240));
                float held=near(lift,false);
                assertTrue(held<=gap && held<162-.4f*lift.crop.width);
                lift.release(350);
                lift.destination(true);
                for(int ms=0;ms<=160;ms+=8) {
                    float u=ms/160f;
                    assertTrue(lift.project(4,0,0,960,600,350+ms));
                    assertEquals(held+(21-held)*u*u*(3-2*u),near(lift,false),.001f);
                }
            } else {
                assertEquals(228-.4f*lift.crop.width,near(lift,false),.001f);
            }
        }
    }

    @Test public void variedCropsAlwaysContainTheFingerOnBothSides() {
        Random random=new Random(712);
        SwipeLift lift=new SwipeLift();
        for(int side=0;side<2;side++) for(int i=0;i<100;i++) {
            assertTrue(lift.begin(4,1920,1200,1.75f,200+1520*random.nextFloat(),960));
            lift.project(4,0,0,1920,1200,0);
            // Only the fully acquired grip owns the surface, not the
            // initial blend with Quickstep during selection.
            lift.move(side==0 ? 82 : 1838,86,188);
            assertEquals(1,lift.mix,0);
            for(int step=0;step<80;step++) {
                float gap=380*random.nextFloat();
                float x=side==0 ? gap : 1920-gap;
                lift.move(x,205*random.nextFloat(),200+step);
                float w=540+690*random.nextFloat();
                assertTrue(lift.project(4,0,0,w,w/1.6f,200+step));
                float left=lift.tx+lift.crop.pad,right=left+lift.crop.width;
                assertTrue(left>=-.001f && right<=1920.001f);
                assertTrue(left<=x+.001f && x<=right+.001f);
            }
        }
    }

    @Test public void uninterruptedDiagonalCrossesBeforeThePause() {
        for (int w:new int[]{1200,1920}) for (boolean right:new boolean[]{false,true}) {
            int h=3120-w;
            var path=new SwipeLift.Approach();
            path.start(w/2f,h-5);
            float end=right ? w-82 : 82;
            assertFalse(path.sample(w/2f,h-30,w,h,1.75f,45));
            assertTrue(path.sample((end+w/2f)*.5f,h*.54f,w,h,1.75f,237));
            assertTrue(path.y>h*.7f);
            var lift=new SwipeLift();
            assertTrue(lift.begin(4,w,h,1.75f,path.x,path.y));
            lift.move(end,86,490);
            assertTrue(lift.project(4,0,0,w,h,498));
            assertFalse(lift.ready(620));
            lift.pause(true);
            assertTrue(lift.ready(620));
            lift.release(640);
            assertTrue(lift.settle(4,true,890));
            assertEquals(right?1:0,lift.take(4,true,900));
        }
    }

    @Test public void landscapeThumbCanReachTheOppositeCornerBeforePause() {
        for(int start:new int[]{96,192,288,352,1568,1632,1728,1824}) {
            int end=start<960?1838:82;
            var path=new SwipeLift.Approach();
            path.start(start,1195);
            float x=start+(end-start)*.375f, y=1195+(86-1195)*.375f;
            assertTrue(path.sample(x,y,1920,1200,1.75f,133));
            float reach=path.x;
            assertEquals(960,path.y,0);
            assertTrue(path.sample(end,86,1920,1200,1.75f,355));
            assertEquals(reach,path.x,0);
            assertTrue(path.upward(end,86));
            var lift=new SwipeLift();
            assertTrue(lift.begin(9,1920,1200,1.75f,path.x,path.y));
            lift.move(x,y,133);
            assertTrue(lift.project(9,0,0,1500,960,141));
            assertTrue(lift.move(end,86,355));
            assertFalse(lift.ready(462));
            lift.pause(true);
            assertFalse(lift.ready(444));
            assertTrue(lift.ready(445));
            lift.release(510);
            lift.destination(true);
            assertTrue(lift.settle(9,true,700));
            assertEquals(start<960?1:0,lift.take(9,true,701));
        }
    }

    @Test public void farCornerCanAppearAfterTheLastMoveButCannotForceAWindow() {
        var path=new SwipeLift.Approach();
        path.start(288,1195);
        assertTrue(path.upward(1838,86));
        assertTrue(path.sample(1838,86,1920,1200,1.75f,379));
        assertFalse(path.sample(1838,86,1920,1120,1.75f,403));
        var lift=new SwipeLift();
        assertTrue(lift.begin(7,1920,1200,1.75f,path.x,path.y));
        lift.move(1838,86,379,355);
        lift.project(7,0,0,1920,1200,395);
        lift.pause(true);
        lift.release(510);
        lift.destination(false);
        assertFalse(lift.settle(7,true,701));
        path.start(600,1915);
        assertFalse(path.sample(1150,1525,1200,1920,1.75f,250));
        assertFalse(path.crossed);
    }

    @Test public void diagonalExceptionIsNotALooserAngleForPaging() {
        for(int sign:new int[]{-1,1}) {
            var path=new SwipeLift.Approach();
            int start=960-672*sign;
            path.start(start,1195);
            // Not high enough, despite aiming at the far corner.
            assertFalse(path.sample(start+420*sign,895,1920,1200,1.75f,225));
            // Tall but heading for the side well below the destination.
            assertFalse(path.sample(start+1280*sign,475,1920,1200,1.75f,400));
            assertFalse(path.sample(start+1550*sign,280,1920,1200,1.75f,525));
            assertFalse(path.crossed);
            path.start(960,1195);
            assertFalse(path.sample(960+810*sign,655,1920,1200,1.75f,285));
            assertFalse(path.crossed);
        }
    }

    @Test public void lateBindingAtTheDestinationStillHasAnUpwardOrigin() {
        var path=new SwipeLift.Approach();
        path.start(960,1195);
        assertTrue(path.sample(1838,86,1920,1200,1.75f,385));
        assertEquals(960,path.y,0);
        assertTrue(path.x>960 && path.x<1200);
        assertFalse(path.sample(88,80,1200,1920,1.75f,480));
        path.start(960,1195);
        assertFalse(path.crossed);
    }

    @Test public void oneFastMoveCanLandBetweenTheFirstPollAndItsRetry() {
        for (int side:new int[]{-1,1}) for (int age=85;age<96;age++) {
            var path=new SwipeLift.Approach();
            path.start(960,1195);
            assertFalse(path.sample(960+side*249,876,1920,1200,1.75f,72));
            int x=960+side*320;
            assertFalse(path.firstDiagonal(84,x,784,false));
            assertTrue(path.firstDiagonal(age,x,784,false));
            assertTrue(path.sample(x,784,1920,1200,1.75f,age));
            assertFalse(path.firstDiagonal(age,x,784,false));
            assertFalse(path.firstDiagonal(96,x,784,true));
        }
    }

    @Test public void readyCallbackCanUseOneFreshSampleWithoutBorrowingDwellOrRetries() {
        var p=new SwipeLift.Preview();
        Object state=new Object(),owner=new Object();
        assertTrue(p.arm(state,42,null,1073));
        assertFalse(p.wake(1000,1090,state,42,owner,true,704,1200));
        p.moved(1090);
        assertTrue(p.wake(1000,1102,state,42,owner,true,704,1200));
        assertFalse(p.wake(1000,1103,state,42,owner,true,704,1200));
        assertEquals(1090,p.lastMove());
        assertEquals(1114,p.due(1103));
        assertEquals(0,p.fadeWait(1103));
        assertEquals(Step.STOP,p.attempt(1114,state,42,new Object(),true));
        for (int i=0;i<4;i++)
            assertEquals(Step.ATTACH,p.attempt(1114+24*i,state,42,owner,true));
        p.clear();
        assertFalse(p.wake(1000,1103,state,42,owner,true,704,1200));
        assertTrue(p.arm(state,42,owner,1091));
        assertTrue(p.wake(1000,1103,state,42,owner,true,704,1200));
    }

    @Test public void lateWrongOrCornerCallbacksCannotClaimTheGuideBand() {
        Object state=new Object(),owner=new Object();
        for (int h:new int[]{1200,1920}) {
            var p=new SwipeLift.Preview();
            assertTrue(p.arm(state,7,owner,1100));
            float y=h*.5f;
            assertFalse(p.wake(1000,1099,state,7,owner,true,y,h));
            assertFalse(p.wake(1000,1124,state,7,owner,true,y,h));
            assertFalse(p.wake(1000,1110,state,7,null,true,y,h));
            assertFalse(p.wake(1000,1110,state,7,new Object(),true,y,h));
            assertFalse(p.wake(1000,1110,new Object(),7,owner,true,y,h));
            assertFalse(p.wake(1000,1110,state,8,owner,true,y,h));
            assertFalse(p.wake(1000,1110,state,7,owner,false,y,h));
            for (float bad:new float[]{Float.NaN,86,h*.31f,h*.77f})
                assertFalse(p.wake(1000,1110,state,7,owner,true,bad,h));
            assertEquals(Step.ATTACH,p.attempt(1124,state,7,owner,true));
            assertFalse(p.wake(1000,1125,state,7,owner,true,y,h));
            p.moved(1130);
            assertTrue(p.wake(1000,1153,state,7,owner,true,y,h));
        }
    }

    @Test public void callbackWithOldInputCanOnlyAdvanceOneMatchingFreshMove() {
        Object state=new Object(),owner=new Object();
        for (int i=0;i<7;i++) {
            var p=new SwipeLift.Preview();
            assertTrue(p.arm(state,42,null,1090));
            assertFalse(p.wake(1000,1130,state,42,owner,true,731,1200));
            assertFalse(p.fresh(1000,1129,1131,state,42,owner));
            assertTrue(p.awaitingMove());
            assertEquals(i==0,p.fresh(1000,1134,i==1?1154:i==2?1133:1138,
                    i==3?null:state,i==6?43:42,i==4?null:i==5?new Object():owner));
            assertFalse(p.fresh(1000,1135,1139,state,42,owner));
            p.clear();
            assertFalse(p.awaitingMove());
        }
    }

    @Test public void extraPollNeverReplacesARegularTryOrAHostDecision() {
        var path=new SwipeLift.Approach();
        path.start(960,1195);
        assertFalse(path.firstDiagonal(85,960,790,false));
        assertFalse(path.firstDiagonal(86,1420,1070,false));
        assertFalse(path.firstDiagonal(87,Float.NaN,785,false));
        assertFalse(path.firstDiagonal(88,1240,780,true));
        assertFalse(path.firstDiagonal(89,1250,770,false));
        path.start(960,1195);
        assertFalse(path.firstDiagonal(96,1280,780,false));
        path.start(960,1195);
        assertTrue(path.firstDiagonal(86,1240,790,false));
        assertFalse(path.sample(1240,790,1200,1920,1.75f,86));
        assertFalse(path.crossed);
        assertFalse(path.firstDiagonal(90,1250,760,false));
    }

    @Test public void horizontalSwitchAndShortCentralFlingAreNotEarlyPreviews() {
        var path=new SwipeLift.Approach();
        path.start(960,1195);
        assertFalse(path.sample(1530,942,1920,1200,1.75f,200));
        assertFalse(path.crossed);
        assertFalse(path.sample(958,789,1920,1200,1.75f,102));
        assertTrue(path.sample(960,765,1920,1200,1.75f,202));
        path.start(970,600);
        assertFalse(path.sample(975,150,1920,1200,1.75f,242));
    }

    private static SwipeLift lip(int dx) {
        var path=new SwipeLift.Approach();
        path.start(960,1195);
        assertTrue(path.fastRise(960+dx,906));
        var pending=new SwipeLift.Preview();
        var owner=new Object();
        var state=new Object();
        assertTrue(pending.arm(state,8,owner,53,72));
        long now=96;
        while (true) {
            assertEquals(Step.ATTACH,pending.attempt(now,state,8,owner,true));
            if (path.sample(960+dx,906,1920,1200,1.75f,now)) break;
            now+=24;
        }
        var lift=new SwipeLift();
        assertTrue(lift.begin(8,1920,1200,1.75f,path.x,path.y));
        lift.move(960+dx,906,now,pending.lastMove());
        assertEquals(125,lift.guideDue());
        assertEquals(0,lift.paintedGuide(),0);
        assertTrue(lift.revealGuide(Math.max(125,now)));
        assertEquals(1,lift.paintedGuide(),0);
        return lift;
    }

    @Test public void quietNearQuarterRiseCanDrawButNotOpen() {
        for (int dx:new int[]{-220,0,220}) {
            var lift=lip(dx);
            assertEquals(0,lift.mix,0);
            assertFalse(lift.ready(350));
            assertEquals(-1,lift.pauseDue());
            lift.release(350);
            assertEquals(0,lift.paintedGuide(),0);
            assertEquals(-1,lift.corner);
        }
    }

    @Test public void directionSurvivesTheGapUntilDiagonalTrackingTakesOver() {
        for (int sign:new int[]{-1,1}) {
            var lift=lip(sign*220);
            for (int i=1;i<=14;i++) {
                lift.move(960+sign*(220+i*11),906-i*16,230+i*8);
                assertEquals(1,lift.paintedGuide(),0);
                if (i==1) assertTrue(lift.mix<.1f);
                assertFalse(lift.ready(600));
            }
            assertEquals(1,lift.mix,0);
            assertEquals(-1,lift.corner);
        }
    }

    @Test public void taskPauseCanHandBackTheLabelWithoutGrantingADrop() {
        var lift=new SwipeLift();
        assertTrue(lift.begin(8,1920,1200,1.75f,960,960));
        lift.move(960,836,120);
        lift.pause(true);
        assertEquals(1,lift.paintedGuide(),0);
        lift.pause(false);
        assertEquals(0,lift.guide(),0);
        assertEquals(1,lift.paintedGuide(),0);
        lift.move(990,796,240);
        assertEquals(1,lift.paintedGuide(),0);
        lift.move(1010,804,250);
        assertEquals(1,lift.paintedGuide(),0);
        lift.move(1010,808,254);
        assertEquals(lift.mix,lift.paintedGuide(),0);
        assertFalse(lift.ready(600));
    }

    @Test public void guideCannotCarryThroughPagingOrIntoTheNextTask() {
        var lift=lip(220);
        lift.move(1340,906,239);
        assertEquals(lift.mix,lift.paintedGuide(),0);
        lift.move(1180,906,250);
        assertEquals(0,lift.paintedGuide(),0);
        lift=lip(-220);
        assertTrue(lift.begin(12,1920,1200,1.75f,960,960));
        lift.move(960,906,300);
        assertEquals(0,lift.paintedGuide(),0);
        assertFalse(lift.revealGuide(350));
    }

    @Test public void jitterBudgetDoesNotAdmitLowOrHorizontalSwipes() {
        var path=new SwipeLift.Approach();
        path.start(960,1195);
        assertFalse(path.fastRise(960,910));
        assertFalse(path.fastRise(1540,906));
        assertFalse(path.fastRise(920,990));
        assertFalse(path.sample(1540,906,1920,1200,1.75f,180));
        assertFalse(path.crossed);
    }

    @Test public void fastStraightHoldBeforeFirstPollKeepsRealInputTime() {
        for (int height:new int[]{1200,1920}) {
            int width=3120-height;
            float x=width*.5f,y=height*.69f;
            var path=new SwipeLift.Approach();
            var preview=new SwipeLift.Preview();
            Object state=new Object(),owner=new Object();
            path.start(x,height-5);
            assertTrue(path.fastRise(x,y));
            assertTrue(preview.arm(state,7,null,1042,1072));
            preview.moved(1052);
            assertEquals(1052,preview.lastMove());
            assertEquals(1096,preview.due(1053));
            for (long at:new long[]{1096,1120,1144,1168}) {
                assertEquals(Step.ATTACH,preview.attempt(at,state,7,owner,true));
                assertEquals(at>=1165,path.sample(x,y,width,height,1.75f,at-1000));
            }
            var lift=new SwipeLift();
            assertTrue(lift.begin(7,width,height,1.75f,path.x,path.y));
            lift.move(x,y,1168,preview.lastMove());
            assertTrue(lift.revealGuide(1168));
            assertEquals(1,lift.guide(),0);
            assertEquals(0,lift.mix,0);
            assertEquals(-1,lift.pauseDue());
            assertFalse(lift.ready(1300));
            lift.release(1300);
            assertEquals(-1,lift.corner);
            assertEquals(0,lift.guide(),0);
        }
    }

    @Test public void earlyQueueIsBoundedAndDoesNotAdmitLowPaging() {
        var path=new SwipeLift.Approach();
        path.start(960,1195);
        assertFalse(path.fastRise(960,915));
        assertFalse(path.fastRise(1760,887));
        assertFalse(path.fastRise(Float.NaN,800));
        assertTrue(path.fastRise(740,810));
        Object state=new Object();
        var preview=new SwipeLift.Preview();
        assertFalse(preview.arm(state,7,null,40,113));
        assertTrue(preview.arm(state,7,null,40,72));
        assertEquals(-1,preview.due(193));
        preview.clear();
        assertTrue(preview.arm(state,7,null,41,72));
        preview.moved(93);
        assertEquals(117,preview.due(94));
        assertEquals(Step.STOP,preview.attempt(117,state,8,new Object(),true));
        preview.clear();
        assertEquals(-1,preview.due(120));
    }

    private static SwipeLift shortRise(int w,int offset) {
        int h=3120-w;
        float x=w/2f+offset, y=h==1200 ? 892 : 1428;
        var path=new SwipeLift.Approach();
        path.start(w/2f,h-5);
        assertTrue(path.sample(x,y,w,h,1.75f,174));
        var lift=new SwipeLift();
        assertTrue(lift.begin(8,w,h,1.75f,path.x,path.y));
        lift.move(x,y,174,126);
        return lift;
    }

    private static SwipeLift thumbRise(int w,int x,int dx) {
        int h=3120-w, y=h==1200 ? 892 : 1428;
        var path=new SwipeLift.Approach();
        path.start(x,h-5);
        assertTrue(path.sample(x+dx,y,w,h,1.75f,184));
        var lift=new SwipeLift();
        assertTrue(lift.begin(8,w,h,1.75f,path.x,path.y));
        lift.move(x+dx,y,184,130);
        return lift;
    }

    @Test public void bothThumbLanesRevealOnlyAfterARealHold() {
        for (int w:new int[]{1920,1200}) for (int side:new int[]{-1,1}) {
            int x=w*(side<0 ? 7 : 25)/32;
            var lift=thumbRise(w,x,0);
            float mix=lift.mix;
            if (w==1920) assertEquals(0,mix,0);
            assertEquals(202,lift.guideDue());
            assertFalse(lift.revealGuide(201));
            assertTrue(lift.revealGuide(202));
            assertEquals(1,lift.paintedGuide(),0);
            assertEquals(mix,lift.mix,0);
            assertEquals(-1,lift.pauseDue());
            assertFalse(lift.ready(305));
            lift.release(305);
            assertEquals(-1,lift.corner);
        }
    }

    @Test public void thumbGuideCanContinueDiagonallyButCannotGrantPause() {
        for (int x:new int[]{420,1500}) {
            int sign=x<960?-1:1;
            var lift=thumbRise(1920,x,0);
            assertTrue(lift.revealGuide(202));
            assertEquals(1,lift.paintedGuide(),0);
            for (int i=1;i<=12;i++) {
                lift.move(x+sign*i*13,892-i*31,210+i*16);
                assertEquals(1,lift.paintedGuide(),0);
                assertFalse(lift.ready(210+i*16));
            }
            lift.move(sign<0?82:1838,86,620);
            assertTrue(lift.project(8,0,0,1920,1200,630));
            assertFalse(lift.ready(800));
            lift.pause(true);
            assertTrue(lift.ready(800));
            lift.release(801);
            assertEquals(sign<0?0:1,lift.corner);
        }
    }

    @Test public void thumbBandExcludesPagingRetreatAndExtremeEdges() {
        for (int x:new int[]{420,1500}) {
            var lift=thumbRise(1920,x,0);
            lift.move(x+(x<960?-110:110),892,190);
            assertFalse(lift.revealGuide(300));
            lift=thumbRise(1920,x,0);
            lift.move(x,927,190);
            assertFalse(lift.revealGuide(300));
            lift=thumbRise(1920,x,0);
            lift.move(x+14,892,198);
            assertFalse(lift.revealGuide(212));
            assertTrue(lift.revealGuide(270));
            lift.clear();
            assertFalse(lift.revealGuide(500));
        }
        for (int x:new int[]{188,1732})
            assertEquals(-1,thumbRise(1920,x,0).guideDue());
    }

    @Test public void shortUprightHoldGetsDirectionsButNotACorner() {
        var lift=shortRise(1920,0);
        assertEquals(198,lift.guideDue());
        assertFalse(lift.revealGuide(197));
        assertTrue(lift.revealGuide(198));
        assertEquals(1,lift.guide(),0);
        assertEquals(0,lift.mix,0);
        assertEquals(-1,lift.pauseDue());
        assertFalse(lift.ready(350));
        lift.release(350);
        assertEquals(-1,lift.corner);
        assertEquals(0,lift.guide(),0);
    }

    @Test public void faintDiagonalCueIsPromotedWithoutMovingTheTile() {
        for (int w:new int[]{1920,1200}) for (int sign:new int[]{-1,1}) {
            var lift=shortRise(w,sign*(w==1920?250:288));
            float mix=lift.mix;
            assertTrue(mix>0 && mix<1);
            if (w==1920) assertTrue(Math.round(255*mix)==2);
            assertEquals(mix,lift.guide(),0);
            assertTrue(lift.project(8,0,0,w,3120-w,184));
            float x=lift.tx,y=lift.ty,scale=lift.scale;
            assertTrue(lift.revealGuide(198));
            assertEquals(1,lift.guide(),0);
            assertEquals(mix,lift.mix,0);
            assertEquals(x,lift.tx,0);
            assertEquals(y,lift.ty,0);
            assertEquals(scale,lift.scale,0);
            assertFalse(lift.ready(360));
            lift.release(360);
            assertEquals(-1,lift.corner);
        }
    }

    @Test public void guideNeverFollowsAPageSwitchOrRetreat() {
        var lift=shortRise(1920,-250);
        lift.move(712,891,185);
        assertEquals(198,lift.guideDue());
        lift.move(570,892,190);
        assertEquals(-1,lift.guideDue());
        assertFalse(lift.revealGuide(400));
        lift=shortRise(1920,0);
        lift.move(960,914,185);
        assertFalse(lift.revealGuide(400));
        lift=shortRise(1920,250);
        assertTrue(lift.revealGuide(198));
        lift.move(1210,934,200);
        assertEquals(-1,lift.guideDue());
        assertTrue(lift.mix<.01f);
        assertEquals(lift.mix,lift.guide(),0);
        lift.move(1210,940,210);
        assertEquals(0,lift.guide(),0);
        lift.clear();
        assertFalse(lift.revealGuide(500));
    }

    @Test public void hostPauseAndCornerTakeOverFromShortDiagonalHint() {
        var lift=shortRise(1920,250);
        lift.pause(true);
        assertEquals(1,lift.guide(),0);
        assertEquals(-1,lift.guideDue());
        lift.pause(false);
        assertEquals(lift.mix,lift.guide(),0);
        lift.move(1838,86,400);
        assertTrue(lift.project(8,0,0,1920,1200,401));
        assertFalse(lift.revealGuide(510));
        assertFalse(lift.ready(510));
        lift.pause(true);
        assertTrue(lift.ready(510));
        lift.release(520);
        assertEquals(1,lift.corner);
    }

    @Test public void centralCueWaitsForStillnessAndCannotAuthorizeADrop() {
        var lift=new SwipeLift();
        assertTrue(lift.begin(7,1920,1200,1.75f,960,960));
        lift.move(960,850,180);
        lift.move(963,846,195);
        assertEquals(252,lift.guideDue());
        lift.move(960,810,225);
        assertFalse(lift.revealGuide(296));
        assertTrue(lift.revealGuide(297));
        assertFalse(lift.revealGuide(298));
        assertEquals(1,lift.guide(),0);
        lift.move(960,786,301);
        assertEquals(0,lift.guide(),0);
        lift.move(82,86,355);
        assertEquals(-1,lift.guideDue());
        assertTrue(lift.project(7,0,0,1920,1200,370));
        assertFalse(lift.ready(500));
        lift.release(500);
        assertEquals(-1,lift.corner);
    }

    @Test public void unconfirmedHintRetiresOnReversalPauseAndClear() {
        var lift=new SwipeLift();
        assertTrue(lift.begin(7,1920,1200,1.75f,960,960));
        lift.move(960,836,171);
        assertTrue(lift.revealGuide(244));
        lift.move(960,914,260);
        assertEquals(0,lift.guide(),0);
        assertEquals(-1,lift.guideDue());
        lift.move(960,836,280);
        lift.pause(true);
        lift.pause(false);
        assertFalse(lift.revealGuide(405));
        lift.move(960,820,411);
        lift.clear();
        assertFalse(lift.revealGuide(600));
    }

    @Test public void straightLiftCanRevealAfterLastMoveWithoutAGrantedPause() {
        var path=new SwipeLift.Approach();
        var pending=new SwipeLift.Preview();
        var state=new Object();
        var owner=new Object();
        path.start(960,1195);
        assertFalse(path.sample(962,744,1920,1200,1.75f,121));
        assertTrue(pending.arm(state,8,owner,121));
        assertEquals(Step.ATTACH,pending.attempt(145,state,8,owner,true));
        assertFalse(path.sample(962,744,1920,1200,1.75f,145));
        assertEquals(Step.ATTACH,pending.attempt(169,state,8,owner,true));
        assertTrue(path.sample(962,744,1920,1200,1.75f,169));
        var lift=new SwipeLift();
        assertTrue(lift.begin(8,1920,1200,1.75f,path.x,path.y));
        lift.move(962,744,169);
        assertEquals(-1,lift.pauseDue());
        assertFalse(lift.ready(300));
        assertEquals(0,lift.mix,0);
    }

    @Test public void taskHandlesArrivingAfterFinalDiagonalMoveCanStillAttach() {
        for (int w:new int[]{1200,1920}) for (boolean right:new boolean[]{false,true}) {
            int h=3120-w;
            float x=right?w-82:82;
            var path=new SwipeLift.Approach();
            var pending=new SwipeLift.Preview();
            var state=new Object();
            var owner=new Object();
            path.start(w/2f,h-5);
            assertTrue(path.upward(x,86));
            assertTrue(pending.arm(state,7,null,355));
            assertEquals(Step.ATTACH,pending.attempt(379,state,7,owner,true));
            assertTrue(path.sample(x,86,w,h,1.75f,379));
            assertEquals(Step.ATTACH,pending.attempt(403,state,7,owner,true));
            assertTrue(path.sample(x,86,w,h,1.75f,403));
            var lift=new SwipeLift();
            assertTrue(lift.begin(7,w,h,1.75f,path.x,path.y));
            assertTrue(lift.move(x,86,403,pending.lastMove()));
            pending.clear();
            assertTrue(lift.project(7,0,0,w,h,420));
            assertEquals(right?1:0,lift.corner);
            assertEquals(493,lift.pauseDue());
            assertFalse(lift.canAskPause(492));
            assertTrue(lift.canAskPause(493));
            assertFalse(lift.ready(509));
            assertEquals(-1,pending.due(510));
            lift.release(510);
            assertEquals(-1,lift.corner);
        }
    }

    @Test public void attachmentDelayNeverShortensVisibleDwellOrEnablesEarlyRelease() {
        for (int delay:new int[]{0,8,24,48,72,96,120,121,500}) {
            var lift=new SwipeLift();
            assertTrue(lift.begin(7,1920,1200,1.75f,960,900));
            long attach=355+delay;
            assertTrue(lift.move(82,86,attach,355));
            assertTrue(lift.project(7,0,0,1920,1200,attach+8));
            long expected=delay>120 ? attach+106 : Math.max(461,attach+90);
            assertEquals(expected,lift.pauseDue());
            assertTrue(lift.canAskPause(expected));
            lift.pause(true);
            assertFalse(lift.ready(attach+89));
            assertTrue(lift.ready(expected));
            lift.release(expected+8);
            assertEquals(0,lift.corner);
        }
    }

    @Test public void previewRetriesAreIdleOnlyAndCannotCatchUpInABurst() {
        var preview=new SwipeLift.Preview();
        var state=new Object();
        var owner=new Object();
        assertTrue(preview.arm(state,8,owner,120));
        for (long now=124;now<=420;now+=4) {
            preview.moved(now);
            assertEquals(now+24,preview.due(now));
            assertEquals(Step.STOP,preview.attempt(now,state,8,owner,true));
        }
        preview.moved(400);
        assertEquals(444,preview.due(440));
        assertEquals(Step.ATTACH,preview.attempt(460,state,8,owner,true));
        assertEquals(484,preview.due(460));
        assertEquals(Step.STOP,preview.attempt(461,state,8,owner,true));
        assertEquals(-1,preview.due(541));
    }

    @Test public void stillStraightStrokeSurvivesLateHandlerWithoutAnotherMove() {
        Object state=new Object(),owner=new Object();
        for (int h:new int[]{1200,1920}) {
            var preview=new SwipeLift.Preview();
            var path=new SwipeLift.Approach();
            int w=3120-h;
            float x=w*.5f,y=h*.69f;
            path.start(x,h-5);
            assertTrue(path.fastRise(x,y));
            assertTrue(preview.arm(state,8,null,1052,1072));
            assertEquals(Step.WAIT,preview.attempt(1096,state,8,null,false));
            assertEquals(Step.WAIT,preview.attempt(1120,state,8,owner,false));
            assertEquals(Step.ATTACH,preview.attempt(1144,state,8,owner,true));
            assertFalse(path.sample(x,y,w,h,1.75f,144));
            assertEquals(Step.ATTACH,preview.attempt(1168,state,8,owner,true));
            assertTrue(path.sample(x,y,w,h,1.75f,168));
            var lift=new SwipeLift();
            assertTrue(lift.begin(8,w,h,1.75f,path.x,path.y));
            lift.move(x,y,1168,preview.lastMove());
            assertTrue(lift.revealGuide(1168));
            assertEquals(1,lift.paintedGuide(),0);
            assertEquals(0,lift.mix,0);
            assertEquals(-1,lift.corner);
            assertFalse(lift.ready(1300));
        }
    }

    @Test public void lateHandlerCanShowADiagonalButNeverConfirmItAlone() {
        for (int h:new int[]{1200,1920}) for (boolean left:new boolean[]{true,false}) {
            int w=3120-h;
            float x=left?82:w-82;
            Object state=new Object(),owner=new Object();
            var preview=new SwipeLift.Preview();
            var path=new SwipeLift.Approach();
            path.start(w*.5f,h-5);
            assertTrue(preview.arm(state,8,null,207));
            assertEquals(Step.WAIT,preview.attempt(231,state,8,null,false));
            assertEquals(Step.ATTACH,preview.attempt(255,state,8,owner,true));
            assertTrue(path.sample(x,86,w,h,1.75f,255));
            var lift=new SwipeLift();
            assertTrue(lift.begin(8,w,h,1.75f,path.x,path.y));
            lift.move(x,86,255,preview.lastMove());
            assertEquals(left?0:1,lift.corner);
            assertEquals(1,lift.paintedGuide(),0);
            assertFalse(lift.ready(255));
            lift.release(255);
            assertEquals(-1,lift.corner);
        }
    }

    @Test public void aPendingHandlerCannotChangeOrDisappear() {
        Object state=new Object(),owner=new Object();
        for (Object other:new Object[]{null,new Object()}) {
            var preview=new SwipeLift.Preview();
            assertTrue(preview.arm(state,8,null,120));
            assertEquals(Step.WAIT,preview.attempt(144,state,8,owner,false));
            assertEquals(Step.STOP,preview.attempt(168,state,8,other,other!=null));
        }
    }

    private static SwipeLift.Preview beforeColdHost(Object state,Object owner) {
        var p=new SwipeLift.Preview();
        assertTrue(p.arm(state,42,owner,1052,1072));
        for (long time:new long[]{1096,1120,1144,1168})
            assertEquals(Step.ATTACH,p.attempt(time,state,42,owner,true));
        assertEquals(-1,p.due(1168));
        return p;
    }

    @Test public void lateHostUsesTheSameFingerWithoutAnotherPollOrAReadyCorner() {
        for (int age=168;age<=240;age++) for (int w:new int[]{1920,1200}) {
            Object state=new Object(),owner=new Object();
            var p=beforeColdHost(state,owner);
            assertTrue(p.awaitHost(1000,1168));
            long now=1000+age;
            assertEquals(-1,p.due(now));
            assertEquals(Step.STOP,p.attempt(now,state,42,owner,true));
            assertTrue(p.wakeQuiet(1000,now,state,42,owner,true));
            assertFalse(p.wakeQuiet(1000,now,state,42,owner,true));
            assertEquals(age-52,p.fadeWait(now));
            assertEquals(0,p.fadeWait(now+1));
            int h=3120-w,y=h==1200?906:1428;
            var a=new SwipeLift.Approach();
            a.start(w/2f,h-5);
            assertTrue(a.quietLane(w/2f,y,w,h,1.75f));
            assertTrue(a.sample(w/2f,y,w,h,1.75f,age));
            var lift=new SwipeLift();
            assertTrue(lift.begin(42,w,h,1.75f,a.x,a.y));
            lift.move(w/2f,y,now,p.lastMove());
            assertEquals(1124,lift.guideDue());
            assertTrue(lift.revealGuide(now));
            assertEquals(0,lift.mix,0);
            assertEquals(-1,lift.pauseDue());
            assertFalse(lift.ready(now));
            lift.release(now+40);
            assertEquals(-1,lift.corner);
        }
    }

    @Test public void parkedCallbackLosesItsAuthorityOnEveryNewInputOrMismatch() {
        Object state=new Object(),owner=new Object();
        for (int i=0;i<8;i++) {
            var p=beforeColdHost(state,owner);
            assertTrue(p.awaitHost(1000,1168));
            if (i==0) p.clear();
            if (i==1) p.moved(1169);
            if (i==2) p.moved(1052);
            assertFalse(p.wakeQuiet(1000,i==3?1241:1212,i==4?new Object():state,
                    i==5?41:42,i==6?new Object():owner,i!=7));
            assertEquals(0,p.fadeWait(1212));
            assertEquals(-1,p.due(1212));
        }
    }

    @Test public void anIdleCallbackNeverClaimsMovingInputOrAnUnseenOwner() {
        var p=new SwipeLift.Preview();
        Object state=new Object(),owner=new Object();
        assertTrue(p.arm(state,42,null,1095));
        assertFalse(p.wakeQuiet(1000,1167,state,42,owner,true));
        assertEquals(Step.ATTACH,p.attempt(1119,state,42,owner,true));
        assertFalse(p.awaitHost(1000,1167));
        assertFalse(p.wakeQuiet(1000,1166,state,42,owner,true));
        assertTrue(p.wakeQuiet(1000,1167,state,42,owner,true));
        assertFalse(p.wake(1000,1167,state,42,owner,true,836,1200));
        var path=new SwipeLift.Approach();
        path.start(960,1195);
        assertTrue(path.quietLane(970,836,1920,1200,1.75f));
        assertFalse(path.quietLane(971,836,1920,1200,1.75f));
        assertFalse(path.quietLane(960,599,1920,1200,1.75f));
        assertFalse(path.quietLane(960,913,1920,1200,1.75f));
        assertFalse(path.quietLane(82,86,1920,1200,1.75f));
        assertFalse(path.quietLane(Float.NaN,836,1920,1200,1.75f));
        path.start(308,1195);
        assertFalse(path.quietLane(308,836,1920,1200,1.75f));
        path.start(960,1195);
        assertTrue(path.sample(1200,888,1920,1200,1.75f,110));
        assertFalse(path.quietLane(960,836,1920,1200,1.75f));
    }

    @Test public void noHandlerNeverExtendsTheFourChecksOrDeadline() {
        Object state=new Object();
        for (Object current:new Object[]{null,new Object()}) {
            var preview=new SwipeLift.Preview();
            assertTrue(preview.arm(state,8,null,120));
            for (long time:new long[]{144,168,192})
                assertEquals(Step.WAIT,preview.attempt(time,state,8,current,false));
            assertEquals(Step.STOP,preview.attempt(216,state,8,current,false));
            assertEquals(-1,preview.due(216));
            preview.clear();
            assertTrue(preview.arm(state,8,null,120));
            assertEquals(Step.STOP,preview.attempt(217,state,8,current,false));
        }
    }

    @Test public void missingHandlerCannotCarryPreviewAcrossPauseOrAnotherTask() {
        Object state=new Object();
        var preview=new SwipeLift.Preview();
        assertTrue(preview.arm(state,8,null,120));
        assertEquals(Step.WAIT,preview.attempt(144,state,8,null,false));
        assertEquals(Step.STOP,preview.attempt(168,state,9,null,false));
        assertEquals(Step.STOP,preview.attempt(168,new Object(),8,null,false));
        preview.clear();
        assertEquals(Step.STOP,preview.attempt(168,state,8,new Object(),true));
    }

    @Test public void previewChecksBoundedAndRevocableOnUpCancelOrNativePause() {
        var preview=new SwipeLift.Preview();
        var state=new Object();
        var owner=new Object();
        for (int end=0;end<=4;end++) {
            assertTrue(preview.arm(state,8,owner,120));
            for (int n=1;n<=end;n++) assertEquals(Step.ATTACH,preview.attempt(120+24*n,state,8,owner,true));
            if (end==4) assertEquals(Step.STOP,preview.attempt(240,state,8,owner,true));
            preview.clear();
            assertEquals(Step.STOP,preview.attempt(240,state,8,owner,true));
            assertFalse(preview.pending());
        }
    }

    @Test public void noDeferredPreviewOnDifferentTaskHandlerGestureOrHorizontalTravel() {
        var preview=new SwipeLift.Preview();
        var state=new Object();
        var owner=new Object();
        assertFalse(preview.arm(null,8,owner,120));
        assertFalse(preview.arm(state,-1,owner,120));
        assertTrue(preview.arm(state,8,owner,120));
        assertFalse(preview.arm(state,9,owner,120));
        assertEquals(Step.STOP,preview.attempt(144,state,9,owner,true));
        assertEquals(Step.STOP,preview.attempt(144,state,8,new Object(),true));
        assertEquals(Step.STOP,preview.attempt(144,new Object(),8,owner,true));
        assertEquals(Step.STOP,preview.attempt(144,state,8,null,false));
        var path=new SwipeLift.Approach();
        path.start(960,1195);
        assertFalse(path.upward(1700,1020));
        assertFalse(path.upward(960,1196));
        assertFalse(path.upward(Float.NaN,720));
        assertFalse(path.upward(960,-1));
    }

    private static SwipeLift approaching(int w,int h,int side) {
        var g=new SwipeLift();
        assertTrue(g.begin(42,w,h,1.75f,w/2f,h*.78f));
        g.move(side==0 ? 82 : w-82,86,355);
        assertTrue(g.project(42,100,100,w*.8f,h*.8f,366));
        return g;
    }

    @Test public void revokedCornerRechecksOnlyAfterANewQuietInterval() {
        for (int w:new int[]{1200,1920}) for (int side:new int[]{0,1}) {
            var s=approaching(w,3120-w,side);
            s.pause(true);
            assertTrue(s.ready(461));
            s.move(side==0 ? 82:w-82,86,510);
            assertEquals(-1,s.pauseDue());
            assertTrue(s.pauseChanged(false,true,515));
            assertTrue(s.renewed());
            assertFalse(s.ready(615));
            assertEquals(616,s.pauseDue());
            assertFalse(s.canAskPause(615));
            assertTrue(s.canAskPause(616));
            assertFalse(s.ready(616));
            assertFalse(s.pauseChanged(true,false,620));
            assertTrue(s.ready(620));
            s.release(670);
            assertEquals(side,s.corner);
        }
    }

    @Test public void renewalCannotGrantAWindowWithoutTheHost() {
        for (int delay:new int[]{55,160,350}) {
            var s=approaching(1200,1920,0);
            s.pause(true);
            s.move(107,86,747);
            assertTrue(s.pauseChanged(false,true,750));
            assertEquals(853,s.pauseDue());
            s.releaseAt(107,86,747+delay,true,true);
            assertEquals(-1,s.corner);
            assertFalse(s.settle(42,true,1200));
            assertEquals(-1,s.pauseDue());
        }
    }

    @Test public void renewalIsOncePerVisitNotOncePerCallback() {
        var s=approaching(1200,1920,0);
        s.pause(true);
        s.move(82,86,510);
        assertTrue(s.pauseChanged(false,true,510));
        assertFalse(s.pauseChanged(false,true,520));
        s.pause(true);
        s.move(82,86,710);
        assertFalse(s.pauseChanged(false,true,711));
        assertFalse(s.canAskPause(711));
        s.move(600,820,810);
        assertFalse(s.renewed());
        assertEquals(-1,s.pauseDue());
        s.move(1118,86,950);
        s.pause(true);
        s.move(1118,86,1110);
        assertTrue(s.pauseChanged(false,true,1112));
        s.clear();
        assertFalse(s.renewed());
        assertEquals(-1,s.pauseDue());
    }

    @Test public void freshMotionAndOldOrMissingSignalsCannotRestartTheClock() {
        for (int i=0;i<7;i++) {
            var s=approaching(1200,1920,0);
            if (i!=0) s.pause(true);
            s.move(i==1 ? 136:i==2 ? 1118:82,86,i==3 ? 450:510);
            assertFalse(s.pauseChanged(false,i!=4,i==5 ? 559:i==6 ? 509:510));
            assertFalse(s.renewed());
            assertFalse(s.ready(750));
        }
    }

    @Test public void newMovementReplacesOrCancelsTheRenewedCheck() {
        var s=approaching(1920,1200,0);
        s.pause(true);
        s.move(82,86,510);
        assertTrue(s.pauseChanged(false,true,511));
        s.move(105,86,550);
        assertEquals(656,s.pauseDue());
        assertFalse(s.canAskPause(616));
        s.move(510,610,580);
        assertFalse(s.canAskPause(656));
        assertFalse(s.renewed());
        assertFalse(s.pauseChanged(false,true,658));
    }

    @Test public void ordinaryQuietHoldOrReleasedTileNeverStartsRecovery() {
        var s=approaching(1920,1200,0);
        s.pause(true);
        s.move(82,86,510);
        assertFalse(s.pauseChanged(true,true,511));
        assertTrue(s.ready(512));
        s.release(560);
        assertFalse(s.pauseChanged(false,true,561));
        assertFalse(s.renewed());
        assertEquals(0,s.corner);
        assertEquals(-1,s.pauseDue());
    }

    @Test public void bothRotationsAndSidesAllowAStillCornerBefore155ms() {
        for (int w:new int[]{1200,1920}) for (int side:new int[]{0,1}) {
            SwipeLift lift=approaching(w,3120-w,side);
            assertEquals(side,lift.corner);
            assertFalse(lift.canAskPause(460));
            assertTrue(lift.canAskPause(461));
            assertFalse(lift.ready(461)); // only the real host callback confirms
            lift.pause(true);
            assertFalse(lift.canAskPause(462));
            assertTrue(lift.ready(462));
            lift.release(510);
            lift.destination(true);
            assertTrue(lift.settle(42,true,680));
            assertEquals(side,lift.take(42,true,686));
            assertEquals(-1,lift.take(42,true,687));
        }
    }

    @Test public void noPauseWithoutHostOrIfTargetIsNotRecents() {
        var lift=approaching(1920,1200,1);
        assertTrue(lift.canAskPause(461));
        lift.release(510);
        assertEquals(-1,lift.corner);
        assertFalse(lift.settle(42,true,600));
        lift=approaching(1920,1200,1);
        lift.pause(true);
        lift.release(510);
        lift.destination(false);
        assertFalse(lift.settle(42,false,680));
    }

    @Test public void jitterUsesFixedAnchorNotAnAccumulatingAllowance() {
        var lift=approaching(1920,1200,0);
        lift.move(86,87,400);
        lift.move(91,87,423);
        assertEquals(461,lift.pauseDue());
        lift.move(95,87,452);
        assertEquals(558,lift.pauseDue());
        assertFalse(lift.canAskPause(461));
        assertTrue(lift.canAskPause(558));
        assertFalse(lift.canAskPause(607));
    }

    @Test public void cornerExitOrChangingSidesRevokesTheOldDeadline() {
        var lift=approaching(1920,1200,0);
        lift.move(960,510,430);
        assertEquals(-1,lift.pauseDue());
        lift.move(1838,86,450);
        assertFalse(lift.canAskPause(461));
        assertTrue(lift.canAskPause(556));
        lift.move(82,86,558);
        assertFalse(lift.canAskPause(560));
        lift.clear();
        assertEquals(-1,lift.pauseDue());
    }

    @Test public void movingMissingLiveTileOrEarlyUpCannotQualify() {
        var lift=new SwipeLift();
        assertTrue(lift.begin(11,1920,1200,1.75f,960,820));
        lift.move(82,86,100);
        assertFalse(lift.canAskPause(206));
        lift.project(11,60,60,1000,650,212);
        for (int i=0;i<18;i++) {
            long at=222+i*15;
            lift.move(i%2==0 ? 106 : 82,86,at);
            assertFalse(lift.canAskPause(at));
        }
        lift.release(480);
        assertFalse(lift.canAskPause(583));
    }

    @Test public void onlyShortenTheActiveStandardTimer() {
        assertTrue(SwipeLift.ordinaryAlarm(106,300,300,true));
        for (long duration:new long[]{0,100,299,301,400,2000})
            assertFalse(SwipeLift.ordinaryAlarm(106,300,duration,true));
        assertFalse(SwipeLift.ordinaryAlarm(106,300,300,false));
        for (long alarm:new long[]{0,106,122,407,Long.MAX_VALUE})
            assertFalse(SwipeLift.ordinaryAlarm(106,alarm,300,true));
    }

    private final SwipeLift g=new SwipeLift();

    @Test public void secondSimulatorOnlyAfterRecentsDecisionForOriginalTask() {
        drop();
        assertFalse(g.canBridge(23));
        g.destination(true);
        assertTrue(g.canBridge(23));
        assertFalse(g.canBridge(17));
        g.destination(false);
        assertFalse(g.canBridge(23));
        g.destination(true);
        assertFalse(g.canBridge(23));
    }

    @Test public void launchConsumesOnceButKeepsLivePoseUntilCover() {
        drop();
        assertTrue(g.settle(23,true,600));
        assertEquals(1,g.take(23,true,610));
        assertTrue(g.handingOff());
        assertEquals(-1,g.take(23,true,620));
        assertTrue(g.project(23,300,470,640,900,633));
        assertEquals(1179,300+g.tx+640*g.scale*(1-g.crop.inset),.01);
        assertEquals(70,470+g.ty,.01);
        g.clear();
        assertFalse(g.handingOff());
        assertFalse(g.project(23,300,470,640,900,666));
    }

    private void begin() {
        assertTrue(g.begin(23,1200,1920,1.75f,600,1140));
        g.pause(true);
        assertFalse(g.project(23,280,520,640,900,0));
    }
    @Test public void previousPauseCannotConfirmQuickSwitch() {
        begin();
        g.pause(false);
        g.move(1130,80,180);
        assertFalse(g.ready(360));
        g.release(360);
        g.pause(true);
        assertFalse(g.settle(23,true,640));
    }

    @Test public void secondPauseCanConfirmWhileFingerIsStill() {
        begin();
        g.pause(false);
        g.move(1130,80,180);
        assertFalse(g.ready(300));
        g.pause(true);
        assertTrue(g.ready(301));
        g.pause(false);
        assertFalse(g.ready(302));
    }

    private void drop() {
        begin();
        assertTrue(g.move(1150,50,100));
        assertTrue(g.project(23,280,520,640,900,110));
        g.release(200);
    }

    @Test public void diagonalHoldReleasesOnlyTheStretchedPagerEdge() {
        for(int side=0;side<2;side++){
            begin();
            g.move(side==0?65:1135,64,100);
            float left=side==0?0:.45f,right=side==0?.45f:0;
            assertEquals(-1,g.takeRecoil(23,189,left,right));
            assertEquals(-1,g.takeRecoil(24,190,left,right));
            assertEquals(-1,g.takeRecoil(23,190,right,left));
            assertEquals(1-side,g.takeRecoil(23,190,left,right));
            assertEquals(-1,g.takeRecoil(23,192,left,right));
            assertFalse(g.canBridge(23));
            assertTrue(g.ready(220));
            g.release(235); g.destination(true);
            assertTrue(g.settle(23,true,420));
            assertEquals(side,g.take(23,true,421));
        }
    }

    @Test public void recoilCannotActivateBeforePauseOrAfterUp() {
        begin(); g.move(1150,70,100);
        g.pause(false);
        assertEquals(-1,g.takeRecoil(23,200,.2f,0));
        g.pause(true);
        g.release(210);
        assertEquals(-1,g.takeRecoil(23,215,.2f,0));
        g.clear();
        assertEquals(-1,g.takeRecoil(23,220,.2f,0));
    }

    @Test public void stationaryFingerAtTheEdgeDoesNotClaimAHorizontalStretch() {
        assertTrue(g.begin(23,1200,1920,1.75f,1120,1140));
        g.pause(true); g.project(23,280,520,640,900,0);
        g.move(1130,70,100);
        assertTrue(g.ready(280));
        assertEquals(-1,g.takeRecoil(23,280,.5f,0));
    }

    @Test public void neitherDualNorMalformedDistancesConsumeTheHold() {
        begin(); g.move(1130,70,100);
        for(float d:new float[]{0,-.1f,1.01f,Float.NaN,Float.POSITIVE_INFINITY})
            assertEquals(-1,g.takeRecoil(23,200,d,0));
        assertEquals(-1,g.takeRecoil(23,200,.5f,.01f));
        assertEquals(0,g.takeRecoil(23,201,.48f,0));
    }

    @Test public void switchSidesRequiresANewHoldAndWithdrawalStillCancels() {
        begin(); g.move(1130,70,100);
        assertEquals(0,g.takeRecoil(23,200,.4f,0));
        g.move(80,65,370);
        assertEquals(-1,g.takeRecoil(23,455,0,.2f));
        assertEquals(1,g.takeRecoil(23,465,0,.2f));
        g.move(580,820,690);
        assertEquals(-1,g.takeRecoil(23,900,.2f,0));
        g.release(901); g.destination(true);
        assertFalse(g.settle(23,true,1120));
    }

    @Test public void backgroundElasticMotionDoesNotShiftTheLiveTask() {
        begin();g.move(1130,70,100);
        assertTrue(g.project(23,280,520,640,900,190));
        float x=280+g.tx+g.crop.pad,y=520+g.ty;
        assertEquals(0,g.takeRecoil(23,200,.4f,0));
        for(int i=0;i<24;i++){
            float offset=120*(float)Math.exp(-i*.25);
            assertTrue(g.project(23,280+offset,520,640,900,210+16*i));
            assertEquals(x,280+offset+g.tx+g.crop.pad,.01);
            assertEquals(y,520+g.ty,.01);
        }
    }

    private void stretch(int side) {
        begin();
        g.move(side==0?65:1135,64,100);
        assertEquals(1-side,g.takeRecoil(23,190,side==0?0:.5f,side==0?.5f:0));
        g.release(200);
        g.destination(true);
    }

    @Test public void movingSnapAbsorbsOnlyTheReleasedEdgeAtItsNewLimit() {
        for (int side=0;side<2;side++) {
            SwipeLift s=docked(side);
            int edge=1-side;
            assertEquals(edge,s.takeRecoil(23,210,side==1?.03f:0,side==0?.03f:0));
            s.release(220,true);
            s.destination(true);
            int x=edge==0 ? 21 : 979,goal=edge==0 ? 0 : 1000;
            assertEquals(118,s.alignPage(23,327,222,1,false));
            assertEquals(-1,s.clampedRecoil(23,270,edge,goal,x,21,979));
            assertEquals(118,s.alignSettle(23,327,223,1));
            assertEquals(edge,s.clampedRecoil(23,270,edge,goal,x,21,979));
            assertEquals(-1,s.clampedRecoil(23,270,side,goal,x,21,979));
            assertEquals(-1,s.clampedRecoil(23,270,edge,goal,x+1,21,979));
            assertEquals(-1,s.clampedRecoil(23,270,edge,x,x,21,979));
            assertEquals(-1,s.clampedRecoil(23,270,edge,500,x,21,979));
            assertEquals(-1,s.clampedRecoil(24,270,edge,goal,x,21,979));
            assertEquals(-1,s.clampedRecoil(23,339,edge,goal,x,21,979));
            s.destination(false);
            assertEquals(-1,s.clampedRecoil(23,280,edge,goal,x,21,979));
        }
    }

    @Test public void movingSnapWithoutOurReleaseCannotFinishAnEdge() {
        SwipeLift s=docked(1);
        s.release(220,true);
        s.destination(true);
        assertEquals(118,s.alignPage(23,327,222,1,false));
        assertEquals(118,s.alignSettle(23,327,223,1));
        assertEquals(-1,s.clampedRecoil(23,270,0,0,21,21,979));
    }

    @Test public void zeroTravelStretchFadesOnlyDuringSecondHalf() {
        for(int side=0;side<2;side++) {
            stretch(side);
            assertEquals(160,g.alignPage(23,350,201,1,false));
            assertEquals(160,g.alignSettle(23,350,202,1));
            for(int step:new int[]{7,11,17,33}) {
                float previous=Float.POSITIVE_INFINITY;
                for(int ms=0;ms<=230;ms+=step) {
                    float distance=.54f*(float)Math.exp(-.019*ms);
                    float raw=(side==0?-1200:1200)*distance;
                    float weight=g.recoilWeight(23,200+ms,raw,distance,1200);
                    assertTrue(weight>=0 && weight<=1);
                    if(ms<=80) assertEquals(1,weight,0);
                    if(ms>=160) assertEquals(0,weight,0);
                    assertTrue(Math.abs(raw)*weight<=previous);
                    previous=Math.abs(raw)*weight;
                }
            }
            assertEquals(.5f,g.recoilWeight(23,320,side==0?-60:60,.05f,1200),.00001f);
            assertEquals(-1,g.take(23,true,370));
            assertTrue(g.settle(23,true,390));
            assertEquals(-1,g.recoilWeight(23,390,side==0?-60:60,.05f,1200),0);
            assertEquals(side,g.take(23,true,400));
        }
    }

    @Test public void staleOrUnrelatedStretchNeverGetsShortened() {
        stretch(0);
        assertEquals(-1,g.recoilWeight(23,330,-60,.05f,1200),0);
        g.alignPage(23,350,201,1,false);
        assertEquals(-1,g.recoilWeight(23,330,-60,.05f,1200),0);
        g.alignSettle(23,350,202,1);
        for(float raw:new float[]{0,60,-65,Float.NaN,Float.NEGATIVE_INFINITY})
            assertEquals(-1,g.recoilWeight(23,330,raw,.05f,1200),0);
        for(float distance:new float[]{-.01f,0,1.1f,Float.NaN,Float.POSITIVE_INFINITY})
            assertEquals(-1,g.recoilWeight(23,330,-60,distance,1200),0);
        assertEquals(-1,g.recoilWeight(23,330,-96,.05f,1920),0);
        assertEquals(-1,g.recoilWeight(24,330,-60,.05f,1200),0);
        assertEquals(-1,g.recoilWeight(23,199,-60,.05f,1200),0);
        assertEquals(-1,g.recoilWeight(23,521,-60,.05f,1200),0);
        g.destination(false);
        assertEquals(-1,g.recoilWeight(23,330,-60,.05f,1200),0);
        drop(); g.destination(true);
        g.alignPage(23,350,201,1,false);
        g.alignSettle(23,350,202,1);
        assertEquals(-1,g.recoilWeight(23,330,60,.05f,1200),0);
    }

    @Test public void onlyTheMatchingRecentsSettleUsesLandingTimeOnce() {
        drop();
        assertEquals(350,g.alignSettle(23,350,201,1));
        g.destination(true);
        assertEquals(350,g.alignSettle(24,350,201,1));
        assertEquals(160,g.alignSettle(23,350,202,1));
        assertEquals(350,g.alignSettle(23,350,203,1));
        assertEquals(-1,g.take(23,true,361));
        assertTrue(g.settle(23,true,398));
        assertEquals(1,g.take(23,true,400));
    }

    @Test public void pagerAndAnimatorHaveIndependentOneShotDurations() {
        drop();
        assertEquals(350,g.alignPage(23,350,201,1,false));
        g.destination(true);
        assertEquals(350,g.alignPage(24,350,202,1,false));
        assertEquals(350,g.alignPage(23,350,202,1,true));
        assertEquals(350,g.alignPage(23,350,202,.5f,false));
        assertEquals(120,g.alignPage(23,120,202,1,false));
        assertEquals(160,g.alignPage(23,350,203,1,false));
        assertEquals(350,g.alignPage(23,350,204,1,false));
        assertEquals(160,g.alignSettle(23,350,205,1));
        assertTrue(g.settle(23,true,422));
        assertEquals(350,g.alignPage(23,350,423,1,false));
    }

    @Test public void absorbNeedsBothTimingsAndSameCommittedDrop() {
        drop(); g.destination(true);
        assertEquals(-1,g.absorbedEdge(23,204,false,true));
        assertEquals(160,g.alignPage(23,350,205,1,false));
        assertEquals(-1,g.absorbedEdge(23,206,false,true));
        assertEquals(160,g.alignSettle(23,350,207,1));
        assertEquals(-1,g.absorbedEdge(24,280,false,true));
        assertEquals(-1,g.absorbedEdge(23,280,true,true));
        assertEquals(-1,g.absorbedEdge(23,280,false,false));
        assertEquals(-1,g.absorbedEdge(23,280,true,false));
        assertEquals(-1,g.absorbedEdge(23,199,false,true));
        assertEquals(1,g.absorbedEdge(23,280,false,true));
        assertEquals(-1,g.absorbedEdge(23,361,false,true));
        g.destination(false);
        assertEquals(-1,g.absorbedEdge(23,281,false,true));
    }

    @Test public void settledResetAndUnshortenedPageLeaveEdgesAlone() {
        for (int side=0;side<=1;side++) {
            var l=approaching(1920,1200,side);
            l.pause(true); l.release(510); l.destination(true);
            l.alignPage(42,350,512,1,false);
            l.alignSettle(42,350,514,1);
            assertEquals(side,l.absorbedEdge(42,585,side==0,side==1));
            assertTrue(l.settle(42,true,590));
            assertEquals(-1,l.absorbedEdge(42,596,side==0,side==1));
            l.clear();
            assertEquals(-1,l.absorbedEdge(42,599,side==0,side==1));
        }
        drop(); g.destination(true);
        g.alignPage(23,350,205,1,true);
        g.alignSettle(23,350,207,1);
        assertEquals(-1,g.absorbedEdge(23,280,false,true));
    }

    @Test public void pageCannotRaceASupersedingGesture() {
        drop(); g.destination(true);
        assertEquals(160,g.alignSettle(23,350,203,1));
        assertEquals(350,g.alignPage(23,350,204,1,false));
        drop(); g.destination(true);
        assertEquals(160,g.alignPage(23,350,203,1,false));
        g.destination(false);
        assertEquals(350,g.alignSettle(23,350,205,1));
        assertFalse(g.settle(23,true,450));
    }

    @Test public void unknownPolicyReducedMotionAndStaleCallbacksDoNotChangeTiming() {
        drop(); g.destination(true);
        for(long ms:new long[]{-1,0,90,160,351,Long.MAX_VALUE})
            assertEquals(ms,g.alignSettle(23,ms,205,1));
        for(float scale:new float[]{0,.5f,1.5f,Float.NaN})
            assertEquals(350,g.alignSettle(23,350,205,scale));
        assertEquals(350,g.alignSettle(23,350,199,1));
        assertEquals(350,g.alignSettle(23,350,281,1));
        assertTrue(g.settle(23,true,420));
        assertEquals(350,g.alignSettle(23,350,220,1));
    }

    @Test public void invalidatedOrEarlyReleaseNeverShortensThePager() {
        drop(); g.destination(true); g.destination(false); g.destination(true);
        assertEquals(350,g.alignSettle(23,350,208,1));
        begin(); g.move(1150,50,100); g.release(180); g.destination(true);
        assertEquals(350,g.alignSettle(23,350,185,1));
        drop(); g.destination(true); g.clear();
        assertEquals(350,g.alignSettle(23,350,205,1));
    }

    @Test public void settleProjectionDoesNotDependOnTheMovingPagerOrigin() {
        drop();
        g.destination(true);
        assertEquals(160,g.alignSettle(23,350,204,1));
        assertTrue(g.project(23,280,520,640,900,255));
        float x=280+g.tx+g.crop.pad,y=520+g.ty;
        assertTrue(g.project(23,450,490,640,900,255));
        assertEquals(x,450+g.tx+g.crop.pad,.01);
        assertEquals(y,490+g.ty,.01);
        g.destination(false);
        assertFalse(g.project(23,310,520,640,900,360));
    }

    @Test public void bothSidesConvergeByTheShortenedEndEvenAsTheHostScrolls() {
        for(int side=0;side<2;side++) {
            begin();
            g.move(side==0?50:1150,50,100);
            g.release(200);
            g.destination(true);
            assertEquals(160,g.alignSettle(23,300,210,1));
            assertTrue(g.project(23,415,400,620,910,360));
            float edge=415+g.tx+g.crop.pad+(side==0?0:g.crop.width);
            assertEquals(side==0?21:1179,edge,.01);
            assertEquals(70,400+g.ty,.01);
        }
    }
    @Test public void realisticPortraitSwipeWithScrollingCard() {
        begin();
        assertFalse(g.move(610,1110,20));
        assertFalse(g.project(23,280,520,640,900,20));
        assertTrue(g.move(1160,70,300));
        assertTrue(g.project(23,170,480,560,880,300));
        assertEquals(1200,170+560*g.scale+g.tx,.001);
        assertEquals(0,480+g.ty,.001);
        assertTrue(1160>=170+g.tx && 70<=480+g.crop.height+g.ty);
        assertEquals(1,g.corner);
        assertFalse(g.ready(389)); assertTrue(g.ready(390));
        g.release(390);
        assertTrue(g.settle(23,true,720));
        assertEquals(-1,g.take(23,false,720));
        assertEquals(1,g.take(23,true,760));
        assertEquals(-1,g.take(23,true,765));
    }
    @Test public void horizontalOrDownwardMovementKeepsStockBehavior() {
        begin();
        g.move(610,320,150);
        assertFalse(g.project(23,280,520,640,900,150));
        assertEquals(-1,g.corner);
        begin();
        assertFalse(g.move(940,1130,20)); assertFalse(g.live());
        begin();
        assertFalse(g.move(540,1260,20)); assertFalse(g.live());
    }
    @Test public void landscapeTopLeftAndOutside() {
        assertTrue(g.begin(55,1920,1200,1.75f,820,760));
        g.pause(true);
        g.project(55,420,230,1080,690,0);
        g.move(189,0,110); assertEquals(0,g.corner);
        g.move(190,0,221); assertEquals(-1,g.corner);
        g.move(35,60,300); assertEquals(0,g.corner);
        g.release(390);
        assertTrue(g.settle(55,true,640)); assertEquals(0,g.take(55,true,643));
    }
    @Test public void doNotLaunchWithoutVerifiedLiveSurface() {
        assertTrue(g.begin(23,1200,1920,1.75f,610,1060));
        assertFalse(g.project(24,180,240,710,900,0));
        assertFalse(g.project(23,180,240,0,900,10));
        g.move(40,40,100); g.release(250);
        assertFalse(g.settle(23,true,400));
    }
    @Test public void neverLaunchAfterQuickSwitchHomeCancellationOrRebind() {
        drop(); assertFalse(g.settle(23,false,450));
        drop(); assertFalse(g.settle(22,true,450));
        drop(); assertTrue(g.settle(23,true,450));
        assertEquals(-1,g.take(51,true,460));
        assertEquals(-1,g.take(23,true,465));
        drop(); g.clear(); assertFalse(g.settle(23,true,430));
    }
    @Test public void staleCallbacksCannotTriggerOnAnotherOverview() {
        drop(); assertFalse(g.settle(23,true,1501));
        drop(); assertTrue(g.settle(23,true,1400));
        assertEquals(-1,g.take(23,true,1701)); assertFalse(g.live());
        drop(); begin(); assertFalse(g.settle(23,true,560));
    }
    @Test public void returningToCornerRestartsDwell() {
        begin();
        g.move(1150,90,200); assertTrue(g.ready(290));
        g.move(720,70,310); assertFalse(g.ready(350));
        g.move(1150,90,400); g.release(489);
        assertFalse(g.settle(23,true,610));
        begin(); g.move(45,45,300); g.move(1170,40,620);
        g.release(690); assertFalse(g.settle(23,true,850));
    }
    @Test public void surfaceDeviationFadesWithoutAccumulation() {
        drop();
        assertTrue(g.project(23,260,540,650,910,200));
        float dx=g.tx,dy=g.ty;
        assertTrue(g.project(23,260,540,650,910,280));
        assertEquals(dx*.5f,g.tx,.001); assertEquals(dy*.5f,g.ty,.001);
        assertFalse(g.project(23,260,540,650,910,360));
    }
    @Test public void malformedSamplesAndInvalidOrigins() {
        assertFalse(g.begin(-1,1200,1920,1.75f,600,1140));
        assertFalse(g.begin(23,1200,1920,1.75f,600,50));
        assertFalse(g.begin(23,1200,1920,1.75f,600,1890));
        assertFalse(g.begin(23,1200,1920,1.75f,Float.NaN,1140));
        begin(); g.move(Float.NaN,570,20); assertFalse(g.live());
        begin(); g.move(1201,20,20); assertFalse(g.live());
    }
    @Test public void anchorSurvivesRandomPagerAndWindowScaleChanges() {
        Random r=new Random(42);
        for (int i=0;i<20000;i++) {
            boolean wide=r.nextBoolean();
            int width=wide?1920:1200,height=wide?1200:1920;
            float anchor=.15f+r.nextFloat()*.7f;
            float ox=width*.5f,oy=height*.68f;
            assertTrue(g.begin(7,width,height,1.75f,ox,oy));
            g.project(7,ox-700*anchor,oy-810*anchor,700,810,0);
            float x=r.nextFloat()*175,y=r.nextFloat()*.21f*height;
            if (r.nextBoolean()) x=width-x;
            g.move(x,y,50);
            float w=200+r.nextFloat()*1200,h=200+r.nextFloat()*1450;
            float left=r.nextFloat()*1500-640,top=r.nextFloat()*530;
            assertTrue(g.project(7,left,top,w,h,60));
            float actualX=left+g.tx+w*g.scale*g.crop.inset,actualY=top+g.ty;
            float visibleW=w*g.scale*(1-2*g.crop.inset),visibleH=h*g.scale*(1-g.crop.trim);
            assertTrue(x>=actualX-.001 && x<=actualX+visibleW+.001);
            assertTrue(y>=actualY-.001 && y<=actualY+visibleH+.001);
            float startX=Math.max(0,Math.min(width-visibleW,x-anchor*visibleW));
            float startY=Math.max(0,Math.min(height-visibleH,y-anchor*visibleH));
            assertEquals(startX,actualX,.001);
            assertEquals(startY,actualY,.001);
        }
    }
}
