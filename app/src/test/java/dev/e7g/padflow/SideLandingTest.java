package dev.e7g.padflow;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import org.junit.Test;
import static org.junit.Assert.*;

public class SideLandingTest {
    private final Object key=new Object();
    private final SideLanding.Plan plan=new SideLanding.Plan(200,1,1920,1200,718,888,1159,
            key,0,601,156,718,888);

    @Test public void searchOnlyUsesAnEmptyStripAndDoesNotPushAPeer() {
        assertEquals(98,SideLanding.searchColumn(98,718,1920,851,718));
        assertEquals(1103,SideLanding.searchColumn(1103,718,1920,350,718));
        assertEquals(-1,SideLanding.searchColumn(1159,718,1920,601,718));
        assertEquals(-1,SideLanding.searchColumn(134,718,1920,851,718));
        assertEquals(-1,SideLanding.searchColumn(-1,718,1920,851,718));
        assertEquals(-1,SideLanding.searchColumn(1203,718,1920,126,718));
        assertEquals(-1,SideLanding.searchColumn(0,718,1920,Integer.MAX_VALUE,718));
        assertEquals(-1,SideLanding.searchColumn(0,718,1920,858,0));
    }

    @Test public void firstNotificationRequiresObserverAndEmptyWorkspace() {
        Object shell=new Object(),ui=new Object();
        assertTrue(SideLanding.firstPullQueue(shell,shell,ui,true,true,false));
        assertFalse(SideLanding.firstPullQueue(shell,shell,ui,false,true,false));
        assertFalse(SideLanding.firstPullQueue(shell,shell,ui,true,false,false));
        assertFalse(SideLanding.firstPullQueue(shell,shell,ui,true,true,true));
    }

    @Test public void provisionalQueueNeverBindsUiOrForeignLooper() {
        Object shell=new Object(),ui=new Object();
        assertFalse(SideLanding.firstPullQueue(null,null,ui,true,true,false));
        assertFalse(SideLanding.firstPullQueue(shell,null,ui,true,true,false));
        assertFalse(SideLanding.firstPullQueue(null,shell,ui,true,true,false));
        assertFalse(SideLanding.firstPullQueue(ui,ui,ui,true,true,false));
        assertFalse(SideLanding.firstPullQueue(shell,new Object(),ui,true,true,false));
    }

    @Test public void lateCoverNeedsFreshPortraitGeometryAndAnUnexpiredRelease() {
        var r=new SideLanding.Reuse(984,0,1200,1920,0,71,654,718,1033);
        assertTrue(r.freshForCover(1064,1000,0,1200,1920,0,false));
        assertFalse(r.freshForCover(1065,1000,0,1200,1920,0,false));
        assertFalse(r.freshForCover(1065,1001,0,1200,1920,0,false));
        assertFalse(r.freshForCover(1000,1001,0,1200,1920,0,false));
        assertFalse(r.freshForCover(983,980,0,1200,1920,0,false));
    }

    @Test public void lateCoverRejectsChangedDisplayOwnerOrIme() {
        var r=new SideLanding.Reuse(1010,0,1200,1920,0,71,654,718,1033);
        assertTrue(r.freshForCover(1020,1000,0,1200,1920,0,false));
        assertFalse(r.freshForCover(1020,1000,2,1200,1920,0,false));
        assertFalse(r.freshForCover(1020,1000,0,1200,1800,0,false));
        assertFalse(r.freshForCover(1020,1000,0,1200,1920,1,false));
        assertFalse(r.freshForCover(1020,1000,0,1200,1920,0,true));
    }

    @Test public void ambiguousSingleOrMultipleWindowsMustNotForceBounds() {
        var guarded=SideLanding.Placement.GUARDED;
        assertTrue(SideLanding.systemPlacement(guarded,false,false));
        assertTrue(SideLanding.systemPlacement(guarded,true,false));
        assertFalse(SideLanding.systemPlacement(guarded,false,true));
    }

    @Test public void twoPointReleaseCannotAssumeAnEmptyDesktopWhileWaitingForShell() {
        assertTrue(SideLanding.systemPlacement(null,false,false));
        assertFalse(SideLanding.systemPlacement(SideLanding.Placement.EMPTY,false,false));
    }

    @Test public void pairedLaunchNeedsPositiveEvidenceAndCurrentGeometry() {
        assertTrue(SideLanding.systemPlacement(SideLanding.Placement.PEER,false,false));
        assertFalse(SideLanding.systemPlacement(SideLanding.Placement.PEER,true,false));
        assertTrue(SideLanding.differentApp("b","a","a",0,0));
        assertFalse(SideLanding.differentApp("b","a","b",0,0));
        assertFalse(SideLanding.differentApp("b","b","a",0,0));
        assertFalse(SideLanding.differentApp("b","a",null,0,0));
        assertFalse(SideLanding.differentApp("b",null,"a",0,0));
        assertFalse(SideLanding.differentApp("b","a","a",10,0));
        assertFalse(SideLanding.differentApp("b","a","a",-1,-1));
    }

    @Test public void existingWindowRequiresTheSameRootTopAndUser() {
        Object target=new Object(),other=new Object();
        assertTrue(SideLanding.Reuse.matches(target,target,target,0,0));
        assertFalse(SideLanding.Reuse.matches(target,other,target,0,0));
        assertFalse(SideLanding.Reuse.matches(target,target,other,0,0));
        assertFalse(SideLanding.Reuse.matches(null,null,null,0,0));
        assertFalse(SideLanding.Reuse.matches(target,target,target,0,10));
        assertFalse(SideLanding.Reuse.matches(target,target,target,-1,-1));
    }

    @Test public void reuseHintIsLocalToTheCurrentShortPullAndDisplay() {
        var r=new SideLanding.Reuse(200,1,1920,1200,0,1159,156,718,888);
        assertTrue(r.valid(700,1,1920,1200,0,false));
        assertFalse(r.valid(701,1,1920,1200,0,false));
        assertFalse(r.valid(199,1,1920,1200,0,false));
        assertFalse(r.valid(220,1,1920,1200,0,true));
        assertFalse(r.valid(220,3,1920,1200,0,false));
        assertFalse(r.valid(220,1,1920,1199,0,false));
        assertFalse(r.valid(220,1,1920,1200,10,false));
    }

    @Test public void rejectOffScreenAndInvalidReuseGeometry() {
        for (int x:new int[]{-1,1203,Integer.MAX_VALUE})
            assertFalse(new SideLanding.Reuse(1,1,1920,1200,0,x,156,718,888)
                    .valid(2,1,1920,1200,0,false));
        for (int h:new int[]{0,1045,Integer.MAX_VALUE})
            assertFalse(new SideLanding.Reuse(1,1,1920,1200,0,1159,156,718,h)
                    .valid(2,1,1920,1200,0,false));
    }

    @Test public void onlyLivePairedTargetCanCloseWithTheLaunch() {
        long[] hint=plan.hint();
        assertTrue(SideLanding.finishWithLaunch(hint,8200,1,1920,1200,718,888,1159,false));
        assertFalse(SideLanding.finishWithLaunch(hint,8201,1,1920,1200,718,888,1159,false));
        assertFalse(SideLanding.finishWithLaunch(hint,201,1,1920,1200,718,888,1159,true));
        assertFalse(SideLanding.finishWithLaunch(hint,201,3,1920,1200,718,888,1159,false));
        assertFalse(SideLanding.finishWithLaunch(hint,201,1,1920,1200,718,888,1158,false));
        assertFalse(SideLanding.finishWithLaunch(null,201,1,1920,1200,718,888,-1,false));
        hint[6]=601;
        assertFalse(SideLanding.finishWithLaunch(hint,201,1,1920,1200,718,888,601,false));
    }

    @Test public void reclaimBeforeFocusStaysOnSubmittedPointAndCannotMoveAgain() {
        int eligible=0,overlap=0;
        for (int n=1;n<=7;n++) {
            Motion m=slide(60);
            Motion.Linked writer=m.horizontal();
            float[] pos={601};
            for (int i=0;i<n;i++) writer.submit(1+i*16_666_667L,x->pos[0]=x);
            m.reclaim(writer);
            assertEquals(pos[0],m.x,0);
            assertTrue(m.animating());
            boolean clear=m.x+m.w<=plan.x();
            assertEquals(clear,OpenFocus.catching(key,key,plan,0,1920,35,
                    m.x,m.y,m.w,m.h,m.finalX(),m.finalY()));
            if (clear) eligible++; else overlap++;
            assertFalse(writer.submit(160_000_000L,x->fail("late animator write")));
            m.beginMove(true);
            m.drag(Motion.Grip.MOVE,-10,12);
            assertEquals(pos[0]-10,m.x,.01);
            assertEquals(168,m.y,.01);
        }
        assertTrue(eligible>0 && overlap>0);
    }

    @Test public void closeAndFocusMayCorrectOnlyTheSameFreshLayout() {
        for (long now:new long[]{450,501,1200})
            assertTrue(plan.repair(key,0,1,450,now,601,156,406,156,718,888,0,1920,35));
        assertFalse(plan.repair(key,0,1,450,1201,601,156,406,156,718,888,0,1920,35));
        assertFalse(plan.repair(key,0,1,450,502,601,156,407,156,718,888,0,1920,35));
        assertFalse(plan.repair(key,0,1,450,502,602,156,406,156,718,888,0,1920,35));
        assertFalse(plan.repair(key,0,1,450,502,601,156,406,156,718,888,0,1920,34));
        assertFalse(plan.repair(key,0,2,450,502,601,156,406,156,718,888,0,1920,35));
        assertFalse(plan.repair(new Object(),0,1,450,502,601,156,406,156,718,888,0,1920,35));
    }

    @Test public void aLateSidebarGripNeedsTheActualHorizontalLanding() {
        assertTrue(plan.landed(key,0,1,450,620,601,156,406,156,718,888));
        assertFalse(plan.landed(key,0,1,450,620,601,156,601,156,718,888));
        assertFalse(plan.landed(key,0,1,450,620,601,156,406,157,718,888));
        assertFalse(plan.landed(key,0,1,450,620,601,156,406,156,717,888));
        assertFalse(plan.landed(key,0,1,450,620,600,156,406,156,718,888));
    }

    @Test public void aConfirmedSlideDoesNotAuthorizeAnotherWindowOrRenewTheDeadline() {
        assertTrue(plan.landed(key,0,1,450,1200,601,156,406,156,718,888));
        assertFalse(plan.landed(key,0,1,450,1201,601,156,406,156,718,888));
        assertFalse(plan.landed(key,0,1,-1,620,601,156,406,156,718,888));
        assertFalse(plan.landed(key,0,1,630,620,601,156,406,156,718,888));
        assertFalse(plan.landed(new Object(),0,1,450,620,601,156,406,156,718,888));
        assertFalse(plan.landed(key,1,1,450,620,601,156,406,156,718,888));
        assertFalse(plan.landed(key,0,3,450,620,601,156,406,156,718,888));
    }

    private SideLanding.Press press() {
        return new SideLanding.Press(plan,3,765,177,403);
    }

    @Test public void realMovementCanCrossTheLayoutGapOnlyOnce() {
        SideLanding.Press contact=press();
        assertNull(contact.move(3,403,744,181,14));
        assertTrue(contact.acknowledge(plan));
        ResizePress held=contact.move(3,403,740,184,14);
        assertNotNull(held);
        assertEquals(765,held.x,0);
        assertEquals(177,held.y,0);
        assertFalse(held.tap());
        assertNull(contact.move(3,403,690,184,14));
        assertFalse(contact.acknowledge(plan));
    }

    @Test public void layoutAndJitterCannotInitiateADrag() {
        SideLanding.Press contact=press();
        assertTrue(contact.acknowledge(plan));
        assertNull(contact.move(3,403,751,177,14));
        assertNotNull(contact.move(3,403,751,178,14));
        contact=press();
        assertNull(contact.move(3,403,720,177,14));
        assertTrue(contact.acknowledge(plan));
        assertNotNull(contact.move(3,403,765,177,14));
    }

    @Test public void changedOrRepeatedLandingCannotResumeTheOldContact() {
        SideLanding.Press contact=press();
        SideLanding.Plan other=new SideLanding.Plan(200,1,1920,1200,718,888,1159,
                key,0,601,156,718,888);
        assertFalse(contact.acknowledge(other));
        assertFalse(contact.acknowledge(plan));
        contact=press();
        assertTrue(contact.acknowledge(plan));
        assertFalse(contact.acknowledge(plan));
        assertNull(contact.move(3,403,727,178,14));
    }

    @Test public void foreignOrInvalidSamplesPermanentlyDisarmThePress() {
        for (boolean acknowledged:new boolean[]{true,false}) for (int i=0;i<4;i++) {
            SideLanding.Press contact=press();
            if (acknowledged) assertTrue(contact.acknowledge(plan));
            assertNull(contact.move(i==0?2:3,i==1?407:403,i==2?Float.NaN:710,
                    i==3?Float.POSITIVE_INFINITY:183,14));
            if (!acknowledged) assertFalse(contact.acknowledge(plan));
            assertNull(contact.move(3,403,730,180,14));
        }
    }

    private Motion slide(float rate) {
        Motion m=new Motion(1.75f);
        m.sync(0,49,1920,1130,718,888,601,156,1920,1200);
        assertTrue(m.slideLinked(406,156,0,rate));
        return m;
    }

    @Test public void notificationCommitGetsOneRealStepBeforeTheNextPulse() {
        for (int offset=0;offset<=16;offset++) {
            Motion a=slide(60);
            Motion.Linked track=a.horizontal();
            int[] count={0};
            float[] last={601};
            Motion.Linked.Writer writer=x->{
                assertTrue(x<last[0] && last[0]-x<=56);
                last[0]=x;
                count[0]++;
            };
            assertTrue(track.prime(1,writer));
            assertEquals(569,last[0],1);
            assertFalse(track.prime(2,writer));
            assertTrue(track.submit(1+offset*1_000_000L,writer));
            assertEquals(offset<8 ? 1 : 2,count[0]);
            for (int i=1;i<=10;i++) track.submit(1+offset*1_000_000L+i*16_666_667L,writer);
            a.reclaim(track);
            assertEquals(406,a.x,0);
            assertFalse(a.animating());
        }
    }

    @Test public void prematureRegrabKeepsOnlyTheSubmittedLead() {
        Motion a=slide(60);
        Motion.Linked track=a.horizontal();
        float[] last={601};
        assertTrue(track.prime(1,x->last[0]=x));
        a.reclaim(track);
        assertEquals(last[0],a.x,0);
        assertFalse(track.submit(20_000_000,x->fail("stale pulse")));
        assertFalse(track.prime(30_000_000,x->fail("stale lead")));
        assertFalse(slide(120).horizontal().prime(1,x->fail("high refresh")));
        assertFalse(slide(60).horizontal().prime(201_000_000,x->fail("timeout")));
        Motion.Linked cancelled=slide(60).horizontal();
        cancelled.revoke();
        assertFalse(cancelled.prime(1,x->fail("already revoked")));
    }

    @Test public void contentReturnCanProtectOnlyTheSubmittedClearTail() {
        Motion m=slide(60);
        Motion.Linked track=m.horizontal();
        float[] sent={601};
        for (int i=0;i<6;i++) track.submit(1+i*16_666_667L,x->sent[0]=x);
        assertFalse(m.clearTail(key,key,plan,0,1920,35));
        m.reclaim(track);
        assertTrue(m.clearTail(key,key,plan,0,1920,35));
        assertEquals(sent[0],m.x,0);
        assertFalse(OpenFocus.returned(key,key,plan,0,1920,35,m.x,m.y,m.w,m.h));
        assertFalse(m.clearTail(key,new Object(),plan,0,1920,35));
        assertFalse(m.clearTail(key,key,plan,0,1920,26));
        assertFalse(track.submit(102_000_000L,x->fail("late position")));
        m.stepLinked(202_000_000L);
        assertFalse(m.clearTail(key,key,plan,0,1920,35));
        assertTrue(OpenFocus.returned(key,key,plan,0,1920,35,m.x,m.y,m.w,m.h));
    }

    @Test public void contentReturnDoesNotPredictClearance() {
        Motion m=slide(60);
        Motion.Linked track=m.horizontal();
        assertTrue(track.prime(1,x->{}));
        m.reclaim(track);
        assertFalse(m.clearTail(key,key,plan,0,1920,35));
        assertTrue(m.x>441 && m.animating());
    }

    @Test public void sidebarFirstStepRepaysOnlyActualWaitUpToCruise() {
        for (long wait:new long[]{-1,0,250_000,2_000_000,4_500_000,10_000_000,42_000_000}) {
            Motion a=slide(60);
            Motion.Linked track=a.horizontal();
            long now=50_000_000;
            float[] sent={601};
            assertTrue(track.primeSidebar(now,now-wait,x->sent[0]=x));
            double seconds=(16_666_667L+Math.min(4_500_000,Math.max(0,wait)))*1e-9;
            assertEquals(601-195*DockPose.linkedPosition(seconds),sent[0],.001);
            assertTrue(sent[0]>555 && sent[0]<570);
            assertFalse(track.primeSidebar(now+1,1,x->fail("repeat")));
            a.reclaim(track);
            assertEquals(sent[0],a.x,0);
            assertFalse(track.submit(now+20_000_000,x->fail("revoked")));
        }
        assertFalse(slide(90).horizontal().primeSidebar(5,1,x->fail("not 60 Hz")));
    }

    @Test public void deliberatelySkippedPulseIsNotAlsoAMiss() {
        for (int kind=0;kind<5;kind++) {
            Motion a=slide(60);
            Motion.Linked track=a.horizontal();
            float[] sent={601};
            Motion.Linked.Writer writer=x->sent[0]=x;
            long start=10_000_000;
            if (kind==0) assertTrue(track.prime(start,writer));
            else assertTrue(track.primeSidebar(start,start,writer));
            float first=sent[0];
            if (kind!=1) assertTrue(track.submit(start+(kind==2 ? -1 : 7_500_000),x->fail("bunched")));
            assertTrue(track.submit(start+(kind==3 ? 25_000_001 : 24_166_667),writer));
            assertEquals(kind==4,track.spaced());
            assertEquals(kind==4 ? 48 : 28,first-sent[0],1);
            a.reclaim(track);
            assertEquals(sent[0],a.x,0);
        }
    }

    @Test public void correctedLeadSurvivesPressureAndQueueReturn() {
        for (int ms=0;ms<17;ms++) {
            Motion a=slide(60);
            Motion.Linked track=a.horizontal();
            float[] sent={601};
            Motion.Linked.Writer writer=x->{
                assertTrue(x>=406 && x<sent[0] && sent[0]-x<=56);
                sent[0]=x;
            };
            assertTrue(track.primeSidebar(6_000_000,1,writer));
            for (int i=0;i<=2;i++) track.submit(6_000_000L+ms*1_000_000L+i*16_666_667L,writer,i==2);
            a.reclaim(track);
            assertEquals(sent[0],a.x,0);
            for (int i=3;i<12;i++) {
                a.stepLinked(6_000_000L+ms*1_000_000L+i*16_666_667L);
                assertTrue(a.x<=sent[0] && sent[0]-a.x<=56);
                sent[0]=a.x;
            }
            assertEquals(406,a.x,0);
        }
    }

    @Test public void failedSidebarPrimeDoesNotLeakCompensation() {
        Motion a=slide(60);
        Motion.Linked track=a.horizontal();
        assertThrows(IllegalStateException.class,()->track.primeSidebar(8_000_000,0,
                x->{throw new IllegalStateException("gone");}));
        a.reclaim(track);
        a.stepLinked(12_000_000);
        assertEquals(569,a.x,1);
    }

    @Test public void immediateHandbackStillSpacesTheFirstTwoPositions() {
        Motion a=slide(60);
        Motion.Linked track=a.horizontal();
        float[] pos={601};
        assertTrue(track.prime(10_000_000L,x->pos[0]=x));
        a.reclaim(track);
        assertEquals(pos[0],a.x,0);
        for (long tick:new long[]{8_000_000L,10_000_000L,17_999_999L}) {
            a.stepLinked(tick);
            assertEquals(pos[0],a.x,0);
        }
        a.stepLinked(18_000_000L);
        assertTrue(a.x<pos[0] && a.x>406);
        assertFalse(track.submit(25_000_000L,x->fail("stale pulse")));
        a.stepLinked(210_000_000L);
        assertEquals(406,a.x,0);
    }

    @Test public void delayedAnimationQueueDoesNotReplayTheFirstCommit() {
        for (int lag:new int[]{1,8,17,28,39,51}) {
            Motion a=slide(60);
            Motion.Linked track=a.horizontal();
            float[] pos={601};
            Motion.Linked.Writer writer=x->{
                assertTrue(x>=406 && x<pos[0] && pos[0]-x<56);
                pos[0]=x;
            };
            assertTrue(track.prime(1,writer));
            assertFalse(track.prime(lag*1_000_000L,x->fail("duplicate")));
            for (int i=0;i<14;i++) {
                long tick=lag*1_000_000L+i*16_666_667L;
                if (!track.submit(tick,writer)) break;
            }
            a.reclaim(track);
            assertEquals(406,a.x,0);
            assertFalse(a.animating());
        }
    }

    @Test public void failedFirstTransactionDoesNotGrantMovementToALateWriter() {
        Motion a=slide(60);
        Motion.Linked track=a.horizontal();
        try {
            track.prime(1,x->{ throw new IllegalStateException("closed"); });
            fail("missing failure");
        } catch (IllegalStateException expected) {
            a.reclaim(track);
        }
        assertEquals(601,a.x,0);
        assertFalse(track.prime(2,x->fail("late")));
        a.stepLinked(4);
        assertEquals(569,a.x,1);
    }

    @Test public void delegatedStepsResumeFromEverySubmittedPosition() {
        for (int release=0;release<=8;release++) {
            Motion a=slide(60),direct=slide(60);
            Motion.Linked track=a.horizontal();
            float[] submitted={601};
            for(int step=0;step<8;step++) {
                long tick=step*16666667L;
                direct.stepLinked(tick);
                if(step<release) {
                    track.submit(tick,x->submitted[0]=x);
                    assertEquals(601,a.x,0);
                    assertEquals(direct.x,submitted[0],0);
                } else {
                    if (step==release) {
                        a.reclaim(track);
                        assertEquals(submitted[0],a.x,0);
                    }
                    a.stepLinked(tick);
                    assertEquals(direct.x,a.x,0);
                }
            }
            if (release==8) a.reclaim(track);
            assertFalse(track.submit(200000000,x->fail("stale driver")));
            assertFalse(a.animating());
            assertEquals(406,a.x,0);
        }
    }

    @Test public void earlySidebarPulseSharesItsGapWithTheNextTick() {
        for (long gap:new long[]{0,5_025_000,6_784_000,7_999_999}) {
            Motion a=slide(60);
            Motion.Linked track=a.horizontal();
            Motion.Linked.Receipt r=new Motion.Linked.Receipt();
            float[] x={601};
            long lead=12_000_000,t=lead+gap;
            assertTrue(track.primeSidebar(lead,1,v->x[0]=v));
            float first=x[0];
            r.sent(lead+500_000);
            assertTrue(track.submit(t,v->fail("bunched")));
            assertEquals(9,r.schedule(37,lead,t,t+1_000_000,t+20_000_000,t+47_600_000));
            r.confirm();
            long middle=r.take(37,1,t+10_000_000);
            assertEquals(lead+(16_666_667+gap)/2,middle);
            assertEquals(-1,r.take(37,1,t+11_000_000));
            assertTrue(track.submit(middle,v->x[0]=v));
            float second=x[0];
            assertTrue(track.submit(t+16_666_667,v->x[0]=v));
            assertTrue(first>second && second>x[0]);
            assertEquals(first-second,second-x[0],2f);
            a.reclaim(track);
            assertEquals(x[0],a.x,0);
        }
    }

    @Test public void leadCheckCanFillTheGapBeforeTheFirstPulse() {
        for (long offset:new long[]{17_707_000,19_891_000}) {
            Motion a=slide(60);
            Motion.Linked track=a.horizontal();
            Motion.Linked.Receipt r=new Motion.Linked.Receipt();
            long lead=10_000_000,sent=lead+3_520_000;
            float[] x={601};
            Motion.Linked.Writer write=v->x[0]=v;
            assertTrue(track.primeSidebar(lead,1,write));
            r.sent(sent);
            assertEquals(9,r.leadDelay(sent+215_000));
            r.confirm();
            long mid=r.early(lead,true,-1,1,sent+9_200_000);
            assertEquals(lead+8_333_333,mid);
            assertEquals(-1,r.early(lead,true,-1,1,sent+9_500_000));
            float first=x[0];
            assertTrue(track.beforeFirstPulse(lead,mid,write));
            assertFalse(track.beforeFirstPulse(lead,mid,v->fail("duplicate")));
            assertTrue(track.submit(lead+5_000_000,v->fail("stale")));
            assertTrue(track.submit(mid+7_999_999,v->fail("bunched")));
            float second=x[0];
            assertTrue(track.submit(lead+offset,write));
            assertTrue(first>second && second>x[0]);
            assertTrue(first-second<30 && second-x[0]<35);
            a.reclaim(track);
            assertEquals(x[0],a.x,0);
        }
    }

    @Test public void bunchedFirstFrameAfterHalfStepNeedsItsOwnReceipt() {
        for (int k=0;k<5;k++) {
            Motion a=slide(60);
            Motion.Linked track=a.horizontal();
            Motion.Linked.Receipt first=new Motion.Linked.Receipt();
            long lead=10_000_000,tick=lead+14_725_000;
            float[] x={601};
            assertTrue(track.primeSidebar(lead,1,v->x[0]=v));
            first.sent(lead+890_000);
            first.confirm();
            long half=first.early(lead,true,-1,1,lead+11_740_000);
            var second=first.follow();
            assertEquals(half,second.origin(lead));
            assertTrue(track.beforeFirstPulse(lead,half,v->x[0]=v));
            second.sent(lead+12_218_000);
            assertTrue(track.submit(tick,v->fail("too close")));
            assertEquals(9,second.schedule(11,half,tick,tick+800_000,tick+20_000_000,tick+47_600_000));
            first.confirm();
            if (k!=0) second.confirm();
            long mid=second.take(11,k==1 ? 1 : k==2 ? 3 : 2,tick+10_000_000);
            if (k<3) assertEquals(-1,mid);
            else {
                assertEquals(half+(16_666_667+tick-half)/2,mid);
                float prev=x[0];
                if (k==3) {
                    a.reclaim(track);
                    assertFalse(track.submit(mid,v->fail("withdrawn")));
                } else {
                    assertTrue(track.submit(mid,v->x[0]=v));
                    float third=x[0];
                    assertTrue(track.submit(tick+16_666_667,v->x[0]=v));
                    assertTrue(prev>third && third>x[0]);
                    assertEquals(prev-third,third-x[0],2f);
                }
            }
            assertEquals(-1,second.take(11,2,tick+11_000_000));
        }
    }

    @Test public void earlierCheckCannotTakeAwayTheRegularFrameOpportunity() {
        long lead=10_000_000,sent=lead+496_000;
        for (long gap:new long[]{0,2_696_000,5_025_000,7_999_999}) {
            for (boolean ready:new boolean[]{false,true}) {
                long tick=lead+gap;
                Motion.Linked.Receipt r=new Motion.Linked.Receipt();
                r.sent(sent);
                assertEquals(9,r.schedule(7,lead,tick,tick+900_000,tick+20_000_000,tick+47_600_000));
                if (ready) r.confirm();
                long mid=lead+(16_666_667+gap)/2;
                long now=sent+9_500_000;
                long sample=r.early(lead,false,7,1,now);
                assertEquals(ready && mid<=now ? mid : -1,sample);
                r.confirm();
                assertEquals(sample<0 ? mid : -1,r.take(7,1,tick+10_000_000));
                assertEquals(-1,r.take(7,1,tick+11_000_000));
            }
        }
    }

    @Test public void noLeadWithoutReceiptSpacingAndOwnership() {
        long lead=10_000_000,sent=lead+500_000;
        for (int k=0;k<8;k++) {
            Motion.Linked.Receipt r=new Motion.Linked.Receipt();
            assertEquals(-1,r.leadDelay(lead));
            if (k!=0) r.sent(sent);
            if (k!=1) r.confirm();
            long now=sent+(k==2 ? 7_999_999 : k==3 ? 12_000_000 : 9_000_000);
            assertEquals(-1,r.early(k==4 ? 1 : lead,k!=5,k==6 ? 7 : -1,k==7 ? 2 : 1,now));
            assertEquals(-1,r.leadDelay(sent+12_000_000));
        }
        Motion a=slide(60);
        Motion.Linked track=a.horizontal();
        assertTrue(track.primeSidebar(lead,1,v->{}));
        a.reclaim(track);
        assertFalse(track.beforeFirstPulse(lead,lead+8_333_333,v->fail("withdrawn")));
    }

    @Test public void bridgeNeverWritesAfterTakeoverOrWithoutFirstReceipt() {
        for (int test=0;test<6;test++) {
            Motion a=slide(60);
            Motion.Linked track=a.horizontal();
            Motion.Linked.Receipt r=new Motion.Linked.Receipt();
            float[] x={601};
            assertTrue(track.primeSidebar(10_000_000,1,v->x[0]=v));
            r.sent(11_000_000);
            assertTrue(track.submit(15_000_000,v->fail("early")));
            assertEquals(0,r.schedule(4,10_000_000,15_000_000,25_000_000,35_000_000,62_000_000));
            if (test!=0) r.confirm();
            long mid=r.take(test==1 ? 5 : 4,test==2 ? 2 : 1,
                    test==3 ? 27_000_000 : test==4 ? 19_000_000 : 25_000_000);
            if (test<5) assertEquals(-1,mid);
            else {
                assertTrue(mid>0);
                a.reclaim(track);
                assertFalse(track.submit(mid,v->fail("revoked")));
                assertEquals(x[0],a.x,0);
            }
            r.confirm();
            assertEquals(-1,r.take(4,1,25_000_000));
        }
    }

    @Test public void bridgeRejectsStaleOrRegularTimelines() {
        Motion.Linked.Receipt r=new Motion.Linked.Receipt();
        assertEquals(-1,r.schedule(4,1,6,10,20_000_006,47_000_006));
        r.sent(2);
        assertEquals(-1,r.schedule(4,1,8_000_001,9_000_000,28_000_001,55_000_001));
        assertEquals(-1,r.schedule(4,1,6,10,12_000_000,47_000_006));
        assertEquals(-1,r.schedule(4,1,6,10,20_000_006,25_000_006));
        assertEquals(-1,r.schedule(4,1,6,12_000_006,20_000_006,47_000_006));
        assertEquals(-1,r.schedule(4,2,1,10,20_000_006,47_000_006));
        assertEquals(-1,r.schedule(-1,1,6,10,20_000_006,47_000_006));
    }

    @Test public void onlyAnOutstandingFirstCommitCanSoftenTheThirdWrite() {
        Motion.Linked.Receipt receipt=new Motion.Linked.Receipt();
        assertFalse(receipt.pending(2,50_000_000));
        receipt.sent(1);
        assertFalse(receipt.pending(1,50_000_000));
        assertFalse(receipt.pending(2,28_000_000));
        assertTrue(receipt.pending(2,28_000_001));
        assertFalse(receipt.pending(3,50_000_000));
        receipt.confirm();
        assertFalse(receipt.pending(2,50_000_000));
        receipt=new Motion.Linked.Receipt();
        receipt.confirm();
        receipt.sent(1);
        assertFalse(receipt.pending(2,50_000_000));
    }

    @Test public void pressurePreservesEveryPulseAndTheHandoffPosition() {
        for (int stop=3;stop<=10;stop++) {
            Motion a=slide(60);
            Motion.Linked track=a.horizontal();
            float[] last={601};
            int[] count={0};
            for (int i=0;i<stop;i++) {
                boolean more=track.submit(i*16_666_667L,x->{
                    assertTrue(x<last[0] && last[0]-x<=56);
                    last[0]=x; count[0]++;
                },i==2);
                if (i==2) assertTrue(601-last[0]<=94 && 601-last[0]>=90);
                if (!more) break;
            }
            a.reclaim(track);
            assertEquals(last[0],a.x,0);
            assertTrue(count[0]>=3);
            if (stop==10) assertEquals(406,a.x,0);
            assertFalse(track.submit(210_000_000,x->fail("revoked"),true));
        }
    }

    @Test public void pressureDoesNotRetimeHigherRefreshRates() {
        Motion a=slide(120),direct=slide(120);
        Motion.Linked track=a.horizontal();
        for (int i=0;i<14;i++) {
            long now=i*8_333_333L;
            direct.stepLinked(now);
            track.submit(now,x->assertEquals(direct.x,x,0),i==2);
        }
    }

    @Test public void failedApplyDoesNotPublishOrConsumeATick() {
        Motion a=slide(60),direct=slide(60);
        Motion.Linked track=a.horizontal();
        track.submit(1,x->{});
        direct.stepLinked(1);
        try {
            track.submit(16_666_668L,x->{ throw new IllegalStateException("vanished"); });
            fail();
        } catch (IllegalStateException expected) { assertEquals("vanished",expected.getMessage()); }
        a.reclaim(track);
        assertEquals(direct.x,a.x,0);
        a.stepLinked(33_333_335L);
        direct.stepLinked(33_333_335L);
        assertEquals(direct.x,a.x,0);
    }

    @Test public void staleCompletionCannotAffectNewLeaseOrRegrab() {
        Motion a=slide(60);
        Motion.Linked old=a.horizontal();
        float[] drawn={0};
        assertTrue(old.submit(0,x->drawn[0]=x));
        assertTrue(old.submit(0,x->fail("duplicate")));
        a.reclaim(old);
        a.beginMove(true);
        assertFalse(old.submit(16_666_667,x->fail("after touch")));
        assertEquals(drawn[0],a.x,0);
        a.cancel();
        assertTrue(a.slideLinked(740,156,100000000,60));
        Motion.Linked next=a.horizontal();
        assertNotSame(old,next);
        next.submit(100000001,x->drawn[0]=x);
        a.reclaim(old);
        assertEquals(601,a.x,0);
        a.reclaim(next);
        assertTrue(a.x>601);
        assertEquals(drawn[0],a.x,0);
    }

    @Test public void revocationPublishesTheInFlightWriteAndRejectsQueuedWork() throws Exception {
        Motion a=slide(60);
        Motion.Linked track=a.horizontal();
        CountDownLatch writing=new CountDownLatch(1), stopping=new CountDownLatch(1);
        float[] applied={0};
        FutureTask<Boolean> animator=new FutureTask<>(()->track.submit(1,x->{
            writing.countDown();
            try { assertTrue(stopping.await(3,TimeUnit.SECONDS)); }
            catch (InterruptedException e) { throw new AssertionError(e); }
            applied[0]=x;
        }));
        new Thread(animator).start();
        assertTrue(writing.await(3,TimeUnit.SECONDS));
        stopping.countDown();
        a.reclaim(track);
        assertTrue(animator.get(3,TimeUnit.SECONDS));
        assertEquals(569,applied[0],1);
        assertEquals(applied[0],a.x,0);
        assertFalse(track.submit(16_666_667,x->fail("stale submission")));
    }

    @Test public void verticalAndOrdinaryMovesDoNotQualifyForTheQueue() {
        Motion a=slide(60);
        a.cancel();
        assertTrue(a.slideLinked(406,176,0,60));
        assertNull(a.horizontal());
        a.cancel();
        assertTrue(a.slideTo(406,156,0));
        assertNull(a.horizontal());
    }

    private SideLanding.Beat firstBeat() {
        SideLanding.Beat b=new SideLanding.Beat();
        b.begin(98000000);
        b.applied(100_000_000L);
        return b;
    }

    @Test public void twoUnconfirmedRegularStepsDoNotQueueTheThirdAtPeakSpeed() {
        SideLanding.Beat b=firstBeat();
        b.begin(115000000);
        b.applied(116000000);
        assertEquals(7,b.plan(7,131000000,133000000,148000000,179000000));
        assertEquals(-1,b.take(140000000));
        assertEquals(1,b.pressure);
        assertEquals(1,b.skipped);
        assertEquals(0,b.plan(8,148000000,149000000,165000000,195000000));
    }

    @Test public void olderCommitOnlyRelievesPressureAtTimerNeverReleasesDirectly() {
        SideLanding.Beat b=firstBeat();
        b.begin(115000000);
        b.applied(116000000);
        assertEquals(7,b.plan(7,131000000,133000000,148000000,179000000));
        assertFalse(b.acknowledge(1,137000000));
        assertTrue(b.held());
        assertEquals(7,b.take(140000000));
        assertEquals(0,b.skipped);
        assertEquals(-1,b.take(140000001));
    }

    @Test public void normalSecondCommitDoesNotThrottleTheThirdStep() {
        SideLanding.Beat b=firstBeat();
        b.begin(115000000);
        b.applied(116000000);
        assertFalse(b.acknowledge(2,130000000));
        assertEquals(0,b.plan(7,131000000,133000000,148000000,179000000));
        assertEquals(0,b.pressure);
    }

    @Test public void regularAndConfirmedPulsesNeverWait() {
        SideLanding.Beat b=firstBeat();
        assertEquals(0,b.plan(1,115000000,116000000,132000000,160000000));
        b=firstBeat();
        assertFalse(b.acknowledge(1,103000000));
        assertEquals(0,b.plan(1,105000000,106000000,122000000,150000000));
        assertEquals(0,b.holds);
    }

    @Test public void bunchedPulseResumesAtMostOnceOnMatchingCommit() {
        SideLanding.Beat b=firstBeat();
        assertEquals(8,b.plan(7,105000000,106000000,122000000,150000000));
        assertEquals(0,b.plan(8,105000000,107000000,122000000,150000000));
        assertFalse(b.acknowledge(2,108000000));
        assertTrue(b.acknowledge(1,109000000));
        assertEquals(7,b.take(109000000));
        assertEquals(-1,b.take(110000000));
        assertEquals(0,b.timeout);
        assertFalse(b.acknowledge(1,111000000));
    }

    @Test public void timeoutCancellationAndMissedBudgetDoNotReplay() {
        SideLanding.Beat b=firstBeat();
        assertEquals(3,b.plan(7,105000000,106000000,113000000,150000000));
        assertEquals(7,b.take(109000000));
        assertEquals(1,b.timeout);
        assertEquals(2,b.begin(105000000));
        b.applied(110000000);
        assertTrue(b.plan(8,114000000,115000000,133000000,161000000)>0);
        assertFalse(b.acknowledge(1,116000000));
        assertEquals(16000,b.ackUs);
        assertTrue(b.held());
        b.cancel();
        assertEquals(-1,b.take(117000000));
        assertEquals(3,b.begin(114000000));
        assertFalse(b.watch());
        b.applied(120000000);
        assertTrue(b.plan(9,126000000,127000000,144000000,170000000)>0);
        assertEquals(-1,b.take(145000000));
        assertEquals(1,b.stale);
        assertEquals(0,firstBeat().plan(10,105000000,106000000,109000000,150000000));
        assertEquals(0,firstBeat().plan(-1,105000000,106000000,122000000,150000000));
    }

    private SideLanding.Beat atClearance(long firstAck) {
        SideLanding.Beat b=firstBeat();
        b.begin(115_000_000);
        b.applied(118_000_000);
        if (firstAck>0) b.acknowledge(1,firstAck);
        b.begin(132_000_000);
        b.applied(142_000_000);
        return b;
    }

    @Test public void stableFourthPulseDoesNotWaitForAnotherTimer() {
        SideLanding.Beat b=atClearance(120_410_000);
        assertEquals(0,b.plan(8,149_000_000,150_000_000,166_000_000,196_000_000));
        assertEquals(1,b.direct);
        assertFalse(b.held());
        assertEquals(-1,b.take(155_000_000));
        assertFalse(b.acknowledge(3,156_000_000));
    }

    @Test public void fourthPulseStillProtectsAgainstPressureAndBunching() {
        for (long ack:new long[]{0,124_000_000,136_000_000}) {
            SideLanding.Beat b=atClearance(ack);
            assertTrue(b.plan(8,149_000_000,150_000_000,166_000_000,196_000_000)>0);
            assertEquals(0,b.direct);
        }
        SideLanding.Beat b=atClearance(120_000_000);
        assertTrue(b.plan(8,144_000_000,145_000_000,161_000_000,191_000_000)>0);
        assertEquals(0,b.direct);
        b=atClearance(120_000_000);
        b.stale=1;
        assertTrue(b.plan(8,149_000_000,150_000_000,166_000_000,196_000_000)>0);
        assertEquals(0,b.direct);
    }

    @Test public void missedVsyncAndNormalSubmissionGapCanStillMerge() {
        SideLanding.Beat b=firstBeat();
        b.begin(84000000);
        b.applied(100000000);
        assertEquals(8,b.plan(7,117000000,118000000,135000000,164000000));
        assertEquals(1,b.misses);
        assertEquals(-1,b.take(126000000));
        assertEquals(1,b.skipped);
        assertEquals(0,b.plan(8,133000000,134000000,151000000,181000000));
        assertFalse(b.acknowledge(2,135000000));
    }

    @Test public void aLatePulseCanStillUseItsOwnFrameAfterConfirmation() {
        SideLanding.Beat b=firstBeat();
        assertEquals(7,b.plan(7,131000000,133000000,147000000,179000000));
        assertTrue(b.acknowledge(1,135000000));
        assertEquals(7,b.take(135000000));
        assertEquals(0,b.skipped);
        assertEquals(0,firstBeat().plan(9,98000000,101000000,117000000,147000000));
    }

    @Test public void firstPulseIsIndependentOfBinderPhase() {
        for (int ms=-2;ms<=21;ms++) {
            Motion a=slide(60);
            for (int i=0;i<4;i++) {
                a.stepLinked(ms*1_000_000L+i*16_666_667L);
                if (i==0) assertEquals(569,a.x,1);
            }
            assertTrue(a.x+718<=1159);
            assertEquals(156,a.y,0);
            assertEquals(1,a.scale,0);
        }
    }

    @Test public void noOvershootOrGiantCatchupAndNoEarlyFinish() {
        for (int rate:new int[]{60,90,120,144}) {
            Motion a=slide(rate);
            float previous=a.x;
            long period=Math.round(1e9/rate);
            for (long t=0;t<=SideArrival.FADE_MS*1_000_000L;t+=period) {
                a.stepLinked(t);
                assertTrue(a.x>=406 && a.x<=previous && previous-a.x<56);
                if (t<90_000_000L) assertTrue(a.animating());
                previous=a.x;
            }
            assertEquals(406,a.x,0);
            assertFalse(a.animating());
        }
        Motion a=slide(Float.NaN);
        a.stepLinked(1);
        float first=a.x;
        a.stepLinked(1);
        a.stepLinked(0);
        assertEquals(first,a.x,0);
        a.stepLinked(60_000_000L);
        assertTrue(first-a.x<60);
        a.stepLinked(200_000_000L);
        assertEquals(406,a.x,0);
        assertFalse(a.animating());
    }

    @Test public void missedPeakDoesNotPayTwoFullStepsAtOnce() {
        Motion a=slide(60);
        a.cancel();
        assertTrue(a.slideLinked(406,156,124700000,60));
        a.stepLinked(124700000);
        float first=a.x;
        a.stepLinked(141300000);
        a.stepLinked(175100000);
        assertTrue(first-a.x<=72 && first-a.x>=66);
        a.stepLinked(192000000);
        assertTrue(a.x<first-105 && a.animating());
        a.stepLinked(208900000);
        assertTrue(a.x+718<=1159);
        for(long tick=225900000;tick<310000000;tick+=16666667) a.stepLinked(tick);
        assertEquals(406,a.x,0);
    }

    @Test public void oneMissedPeakClearsTheNewWindowByFourthSample() {
        Motion a=slide(60);
        a.stepLinked(0);
        a.stepLinked(16_666_667);
        float before=a.x;
        a.stepLinked(50_000_001);
        assertTrue(before-a.x<=28);
        float recovered=a.x;
        a.stepLinked(66_666_668);
        assertTrue(recovered-a.x<56);
        assertTrue(a.x+718<=1159);
        float fourth=a.x;
        a.stepLinked(83_333_335);
        assertTrue(fourth-a.x<21);
    }

    @Test public void recoveryStaysOnTheSixtyHzPath() {
        for(float rate:new float[]{30,50,90,120,144,Float.NaN}) {
            Motion a=slide(rate);
            a.stepLinked(0);
            a.stepLinked(33_333_333);
            a.stepLinked(49_333_333);
            double start=rate>60 ? Math.round(1e9/rate)*1e-9 : .016666667;
            assertEquals(601-195*DockPose.linkedPosition(start+.026),a.x,.001);
        }
    }

    @Test public void noRecoveryOnBunchedRepeatedOrUnrelatedPulses() {
        Motion a=slide(60);
        a.stepLinked(0);
        a.stepLinked(33_333_333);
        float prev=a.x;
        a.stepLinked(38_333_333);
        assertTrue(prev-a.x<15);
        prev=a.x;
        a.stepLinked(55_000_000);
        assertTrue(prev-a.x<46);
        a.stepLinked(88_333_333);
        a.cancel();
        assertTrue(a.slideLinked(406,156,100_000_000,60));
        a.stepLinked(100_000_000);
        a.stepLinked(116_666_667);
        assertEquals(524,a.x,1);
    }

    @Test public void peakTravelIsSpreadWithoutDelayingClearance() {
        for (int rate:new int[]{60,90,120,144}) {
            Motion a=slide(rate);
            long period=Math.round(1e9/rate);
            float x=a.x;
            for (int i=1;i<=rate/6;i++) {
                a.stepLinked((i-1)*period);
                assertTrue(x-a.x<=195*14*period*1e-9+.001);
                if (i*period>=66_666_666L) assertTrue(a.x+718<=1159);
                x=a.x;
            }
        }
        for (int i=0;i<=1400;i++) {
            double s=i/10000d;
            float before=DockPose.linkedPosition(s);
            float after=DockPose.linkedPosition(s+1d/30);
            assertTrue(after>=before && after<=1);
            assertTrue((after-before)*195<90);
            if (s>=.070) assertEquals(DockPose.approach(s),before,0);
        }
    }

    @Test public void delayedPulsesDoNotChangeTheHardDeadline() {
        for(int missing=1;missing<=3;missing++) {
            Motion a=slide(60);
            long tick=0;
            float prev=a.x;
            for(int i=0;i<=8;i++) {
                a.stepLinked(tick);
                assertTrue(a.x<=prev && a.x>=406);
                if(i==missing) assertTrue(prev-a.x<=28);
                if(i==4) assertTrue(a.x+718<=1159);
                prev=a.x;
                tick+=i+1==missing ? 33333333 : 16666667;
            }
            a.stepLinked(200000000);
            assertEquals(406,a.x,0);
            assertFalse(a.animating());
        }
    }

    @Test public void joinsAreContinuousInSpeedInEitherDirection() {
        for (double s:new double[]{.009,.060,.070}) {
            double dt=.00001;
            float center=DockPose.linkedPosition(s);
            double incoming=(center-DockPose.linkedPosition(s-dt))/dt;
            double outgoing=(DockPose.linkedPosition(s+dt)-center)/dt;
            assertEquals(incoming,outgoing,.03);
        }
        Motion left=slide(60);
        Motion right=new Motion(1.75f);
        right.sync(0,49,1920,1130,718,888,406,156,1920,1200);
        assertTrue(right.slideLinked(601,156,0,60));
        for (long ns=0;ns<=150_000_000L;ns+=16_666_667L) {
            left.stepLinked(ns);
            right.stepLinked(ns);
            assertEquals(1007,left.x+right.x,.001);
        }
    }

    @Test public void regularLayoutStillUsesFullDurationAndNewLinkResetsClock() {
        Motion a=slide(60);
        a.stepLinked(10);
        a.cancel();
        assertTrue(a.slideTo(406,156,0));
        a.step(140_000_000L);
        assertTrue(a.animating());
        a.step(200_000_000L);
        assertFalse(a.animating());
        assertTrue(a.slideLinked(601,156,300_000_000L,60));
        a.stepLinked(301_000_000L);
        assertEquals(438,a.x,1);
    }

    @Test public void abortRestoresOriginalAndRegrabKeepsTheVisibleOrigin() {
        Motion a=slide(60);
        for (int i=0;i<6;i++) a.stepLinked(i*16_666_667L);
        assertTrue(a.x<601 && a.x>406);
        a.cancel();
        assertEquals(601,a.x,0);
        assertFalse(a.animating());
        Motion b=slide(60);
        for (int i=0;i<7;i++) b.stepLinked(i*16_666_667L);
        float grab=b.x;
        b.beginMove(true);
        assertEquals(grab,b.x,0);
        b.drag(Motion.Grip.MOVE,15,0);
        assertEquals(grab+15,b.x,.001);
    }

    @Test public void oldPredictionCanOnlyBeReplacedByTheSameLivePeer() {
        assertFalse(SideLanding.needsRefresh(plan.hint(),1,7199));
        assertTrue(SideLanding.needsRefresh(plan.hint(),1,7200));
        assertTrue(SideLanding.needsRefresh(plan.hint(),1,38000));
        assertFalse(SideLanding.needsRefresh(plan.hint(),3,38000));
        assertFalse(SideLanding.needsRefresh(null,1,38000));
        assertFalse(SideLanding.needsRefresh(new long[5],1,38000));
        SideLanding.Plan fresh=new SideLanding.Plan(38000,1,1920,1200,718,888,1159,
                key,0,601,156,718,888);
        assertFalse(plan.valid(1,38000));
        assertTrue(SideLanding.samePeer(plan,fresh,1,38010));
        assertEquals(1159,SideLanding.select(fresh.hint(),38010,1,1920,1200,718,888,601,false));
        assertFalse(SideLanding.samePeer(plan,fresh,1,46001));
        assertFalse(SideLanding.samePeer(plan,fresh,3,38010));
        assertFalse(SideLanding.samePeer(plan,null,1,38010));
        assertFalse(SideLanding.samePeer(plan,new SideLanding.Plan(38000,1,1920,1200,
                718,888,1159,new Object(),0,601,156,718,888),1,38010));
        assertFalse(SideLanding.samePeer(plan,new SideLanding.Plan(38000,1,1920,1200,
                718,888,1159,key,10,601,156,718,888),1,38010));
    }

    @Test public void refreshDoesNotArmOrExtendTheSession() {
        SideArrival g=new SideArrival(123,1,0,100);
        assertFalse(g.refresh(321,1,8000));
        assertFalse(g.refresh(123,0,8000));
        assertTrue(g.refresh(123,1,8000));
        assertFalse(g.match(1,0,1,true,8001));
        assertFalse(g.refresh(123,1,8499));
        assertTrue(g.refresh(123,1,8500));
        assertTrue(g.arm(123,1,8501));
        assertFalse(g.refresh(123,1,9100));
        assertFalse(g.arm(123,1,8502));
        SideArrival idle=new SideArrival(123,1,0,100);
        assertTrue(idle.refresh(123,1,90000));
        assertFalse(idle.refresh(123,1,92000));
        assertFalse(idle.arm(123,1,92001));
    }

    @Test public void shellLifetimeAndExactGeometryOnly() {
        assertTrue(plan.current(key,0,1,400,601,156,718,888));
        assertFalse(plan.current(new Object(),0,1,400,601,156,718,888));
        assertFalse(plan.current(key,1,1,400,601,156,718,888));
        assertFalse(plan.current(key,0,3,400,601,156,718,888));
        assertFalse(plan.current(key,0,1,400,600,156,718,888));
        assertFalse(plan.current(key,0,1,8201,601,156,718,888));
        assertTrue(plan.target(1159,156,718,888));
        assertFalse(plan.target(1160,156,718,888));
        assertFalse(plan.target(1159,156,718,889));
        assertArrayEquals(new long[]{200,1,1920,1200,718,888,1159},plan.hint());
    }

    @Test public void peerHasRoomOnEitherSideOrStaysStill() {
        assertEquals(406,plan.destination(0,1920,35));
        assertEquals(601,plan.destination(445,1920,35));
        assertEquals(753,new SideLanding.Plan(200,1,1920,1200,718,888,0,key,0,601,156,718,888)
                .destination(0,1920,35));
        assertEquals(737,new SideLanding.Plan(200,1,1920,1200,718,888,0,key,0,737,260,446,680)
                .destination(0,1920,35));
    }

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
