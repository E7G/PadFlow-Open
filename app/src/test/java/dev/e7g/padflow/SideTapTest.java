package dev.e7g.padflow;

import org.junit.Test;
import static org.junit.Assert.*;

public class SideTapTest {
    @Test public void clearanceOnlyForIntersectingPanesAndContainedIcons() {
        for (int dest:new int[]{43,1159}) {
            for (int x:new int[]{43,601,1159}) {
                var plan=new SideLanding.Plan(0,1,1920,1200,718,888,dest,new Object(),0,x,156,718,888);
                assertEquals(x==dest || x==601,plan.needsClearance());
                assertEquals(7,plan.hint().length);
            }
            var above=new SideLanding.Plan(0,1,1920,1200,718,888,dest,new Object(),0,601,0,718,156);
            assertFalse(above.needsClearance());
            int cx=dest==43 ? 483 : 1437;
            SideTap tap=SideTap.from(cx,590,60,718,888,1920,1200,0,0,1);
            assertTrue(tap.forPair(dest,718,1920).clearance);
            assertSame(tap,tap.forPair(601,718,1920));
            assertSame(tap,tap.forPair(1202-dest,718,1920));
            assertFalse(tap.clearance);
            for (float speed:new float[]{.5f,2})
                assertFalse(SideTap.from(cx,590,60,718,888,1920,1200,0,0,speed)
                        .forPair(dest,718,1920).clearance);
        }
    }

    @Test public void pairedPreviewAndLauncherShareOneContinuousScaleThroughLanding() {
        var plain=SideTap.from(1437,590,60,718,888,1920,1200,0,0,1);
        var tap=plain.forPair(1159,718,1920);
        for (int join=0;join<=163;join++) {
            var a=plain.landing(join,60,280-join,100);
            var b=tap.landing(join,60,280-join,100);
            assertEquals(a==null,b==null);
            if (a==null) continue;
            assertEquals(a.end(),b.end());
            assertEquals(a.end()-join,a.boundsDuration(join));
            long duration=b.boundsDuration(join);
            assertTrue(duration>=136 && duration<=a.boundsDuration(join)+20);
            float previous=0;
            for (int tick=0;tick<=join+duration;tick++) {
                float p=a.progress(tick),u=Math.max(0,tick-join)/(float)duration;
                assertEquals(p,b.progress(tick),0);
                assertEquals(p,plain.preview(p),0);
                assertEquals(p,plain.launch(p,u),0);
                float q=tap.launch(p,u);
                if (tick<=join) assertEquals(tap.preview(tap.progress(tick)),q,0);
                assertTrue(q>=previous && q<=1 && q-previous<.009f);
                previous=q;
            }
            assertEquals(1,previous,0);
        }
    }

    @Test public void lateHostDoesNotSpendTheReservedTravelBeforeItStarts() {
        var tap=SideTap.from(1437,590,60,718,888,1920,1200,0,0,1).forPair(1159,718,1920);
        var tail=tap.landing(157,60,123,100);
        assertEquals(273,tail.end());
        var handoff=new SideTap.Transfer(tail);
        assertEquals(tap.preview(tap.progress(147)),handoff.progress(0,157,157),0);
        int[] edges={1319,1319,1275,1227,1182};
        for (int i=0;i<edges.length;i++) {
            int ms=i*17;
            float p=handoff.progress(ms/(float)tail.boundsDuration(157),157+ms,157+ms);
            assertTrue(tap.x+(1159-tap.x)*p>=edges[i]);
        }
        assertEquals(1,handoff.progress(1,293,293),0);
        assertEquals(.20f,tap.preview(tap.progress(400)),0);
        assertEquals(.20f,tap.launch(1,0),0);
        assertEquals(1,tap.launch(1,1),0);
    }

    @Test public void delayedShellDispatchStillHasRoomForThreeStationaryFrames() {
        var tap=SideTap.from(1437,590,60,718,888,1920,1200,0,0,1).forPair(1159,718,1920);
        var tail=tap.landing(150,60,130,100);
        assertEquals(136,tail.boundsDuration(150));
        var handoff=new SideTap.Transfer(tail);
        int[] edges={1319,1319,1319,1275,1249,1224,1180,1147,1133};
        for (int i=0;i<edges.length;i++) {
            int ms=i*17;
            float p=handoff.progress(ms/136f,150+ms,150+ms);
            assertTrue(tap.x+(1159-tap.x)*p>=edges[i]);
        }
    }

    @Test public void slowPairKeepsTheSameTravelBudgetAcrossTheBrakeCutoff() {
        var source=SideTap.from(1437,590,60,718,888,1920,1200,50,50,1);
        var tap=source.forPair(1159,718,1920);
        int[] edges={1319,1319,1319,1275,1249,1224,1180,1147,1133};
        for (int age=163;age<=SideArrival.WAIT_MS;age++) {
            long now=50+age;
            long raw=tap.remaining(now);
            var tail=tap.landing(now,60,raw,100);
            assertEquals(age==163,tail!=null);
            long duration=tail!=null ? tail.boundsDuration(now) : tap.lateBoundsDuration(now,60,raw,100);
            assertEquals(136,duration);
            assertEquals(raw,source.lateBoundsDuration(now,60,raw,100));
            float previous=tap.x;
            for (int i=0;i<edges.length;i++) {
                int ms=i*17;
                float p=tail==null ? tap.progress(now+ms) : tail.progress(now+ms);
                float x=tap.x+(1159-tap.x)*tap.launch(p,ms/(float)duration);
                assertTrue(x>=edges[i] && x<=previous);
                if (i>0) assertTrue(previous-x<35);
                previous=x;
            }
            assertEquals(1159,previous,.001f);
        }
    }

    @Test public void lateFallbackDoesNotOverrideMismatchedOrExpiredClocks() {
        var tap=SideTap.from(1437,590,60,718,888,1920,1200,0,0,1).forPair(1159,718,1920);
        for (float hz:new float[]{0,58,62,90,Float.NaN})
            assertEquals(116,tap.lateBoundsDuration(164,hz,116,100));
        for (long duration:new long[]{-1,99,107,125,136,240,Long.MAX_VALUE})
            assertEquals(duration,tap.lateBoundsDuration(164,60,duration,100));
        assertEquals(136,tap.lateBoundsDuration(164,59,124,100));
        assertEquals(136,tap.lateBoundsDuration(164,61,116,100));
        assertEquals(117,tap.lateBoundsDuration(163,60,117,100));
        assertEquals(116,tap.lateBoundsDuration(164,60,116,101));
        assertEquals(100,tap.lateBoundsDuration(241,60,100,100));
        assertEquals(100,tap.lateBoundsDuration(-1,60,100,100));
    }

    @Test public void bothPreviewEdgesStayInsideTheOriginalHostWhileMakingRoom() {
        for (int dest:new int[]{43,1159}) {
            var source=SideTap.from(dest==43?483:1437,590,60,718,888,1920,1200,0,0,1);
            var tap=source.forPair(dest,718,1920);
            var box=tap.path(dest,156,718,888,1920,1200,91);
            assertEquals(source.path(dest,156,718,888,1920,1200,91),box);
            var paint=new SideTap.Paint();
            paint.init(718,888,91,box.left(),box.top());
            float l=tap.x,r=l+718*tap.scale;
            for (int i=0;i<=280;i++) {
                float p=tap.progress(i);
                paint.place(tap,dest,156,tap.launch(p,Math.max(0,i-180)/100f),0,0);
                float left=box.left()+paint.x,right=left+718*paint.scale;
                assertTrue(left<=l+.001f && right>=r-.001f);
                assertTrue(left>=dest-.001f && right<=dest+718+.001f);
                if (i<=180) assertTrue(dest==43 ? right<601 : left>1319);
                l=left; r=right;
            }
            assertEquals(dest,l,.001f);
            assertEquals(dest+718,r,.001f);
        }
    }

    @Test public void onlyIndependentLiveAnimationLoopCanCarryTheOffer() {
        Object animation=new Object(),shell=new Object(),main=new Object();
        assertTrue(SideArrival.offloadOffer(true,true,animation,shell,main,true));
        assertFalse(SideArrival.offloadOffer(true,true,animation,shell,main,false));
        assertFalse(SideArrival.offloadOffer(true,true,shell,shell,main,true));
        assertFalse(SideArrival.offloadOffer(true,true,main,shell,main,true));
        assertFalse(SideArrival.offloadOffer(true,true,null,shell,main,true));
        assertFalse(SideArrival.offloadOffer(true,true,animation,null,main,true));
        assertFalse(SideArrival.offloadOffer(true,true,animation,shell,null,true));
    }

    @Test public void leaveLegacyOfferAndFallbackPickerOnOriginalQueue() {
        Object animation=new Object(),shell=new Object(),main=new Object();
        assertFalse(SideArrival.offloadOffer(false,true,animation,shell,main,true));
        assertFalse(SideArrival.offloadOffer(true,false,animation,shell,main,true));
        assertFalse(SideArrival.offloadOffer(false,false,animation,shell,main,true));
    }

    @Test public void retireIsBoundToShellAndShortFlight() {
        assertTrue(SideArrival.acceptRetire(42,42,100,340));
        assertFalse(SideArrival.acceptRetire(42,42,100,341));
        assertFalse(SideArrival.acceptRetire(42,41,100,111));
        assertFalse(SideArrival.acceptRetire(-1,-1,100,111));
        assertFalse(SideArrival.acceptRetire(42,42,111,100));
        assertFalse(SideArrival.acceptRetire(42,42,-1,0));
    }

    @Test public void pairedFadeLearnsOneRealSampleAndKeepsTheFinalUpdate() {
        for (int duration=116;duration<=240;duration++) {
            var gate=new SideTap.Opacity();
            for (int ms:new int[]{0,0,14,31,48,65,82,99,116}) {
                float alpha=Math.min(1,ms/100f);
                boolean merge=ms>14 && ms<100;
                assertEquals(merge ? alpha : -1,gate.stage(ms/(float)duration,duration),0);
                assertEquals(merge,gate.redundant(alpha));
            }
        }
    }

    @Test public void childStartupZerosNeedNotAlternateBeforeTheFirstRealPulse() {
        var gate=new SideTap.Opacity();
        for (int i=0;i<2;i++) assertEquals(-1,gate.stage(0,140),0);
        for (int i=0;i<2;i++) assertFalse(gate.redundant(0));
        assertEquals(-1,gate.stage(0,140),0);
        assertFalse(gate.redundant(0));
        assertEquals(-1,gate.stage(17/140f,140),0);
        assertFalse(gate.redundant(.17f));
        assertEquals(.33f,gate.stage(33/140f,140),0);
        assertTrue(gate.redundant(.33f));
        assertEquals(-1,gate.stage(0,140),0);
        assertFalse(gate.redundant(0));
    }

    @Test public void fadeMismatchFallsBackWithoutDroppingTheCorrection() {
        var gate=new SideTap.Opacity();
        assertEquals(-1,gate.stage(12/120f,120),0);
        assertFalse(gate.redundant(.12f));
        assertEquals(.28f,gate.stage(28/120f,120),0);
        assertFalse(gate.redundant(Math.nextUp(.28f)));
        assertEquals(-1,gate.stage(45/120f,120),0);
        assertFalse(gate.redundant(.45f));
    }

    @Test public void missingOrReversedFadeAndSeeksNeverSuppressHostApply() {
        for (int kind=0;kind<7;kind++) {
            var gate=new SideTap.Opacity();
            gate.stage(25/125f,125);
            assertFalse(gate.redundant(.25f));
            switch (kind) {
                case 0 -> assertFalse(gate.redundant(.25f));
                case 1 -> gate.stage(26/125f,125); // missing opacity
                case 2 -> gate.stage(24/125f,125);
                case 3 -> gate.stage(Float.NaN,125);
                case 4 -> gate.stage(.533f,125);
                case 5 -> gate.stage(.5f,100);
                default -> gate.stop();
            }
            assertEquals(-1,gate.stage(50/125f,125),0);
            assertFalse(gate.redundant(.5f));
        }
    }

    @Test public void equalFirstVsyncDoesNotRepeatTheSynchronousLaunchPosition() {
        var tap=SideTap.from(1477,454,60,718,888,1920,1200,50,50,1);
        var tail=tap.landing(154,60,tap.remaining(154),100);
        var bridge=new SideTap.Transfer(tail);
        float local=tap.progress(127);
        float initial=bridge.progress(0,156,156);
        float middle=bridge.progress(0,156,156);
        assertEquals(tail.progress(151),middle,0);
        assertTrue(initial<middle && middle<tail.progress(156));
        float next=bridge.progress(0,156,172);
        assertTrue(local<initial && initial<next);
        assertEquals(tail.progress(156),next,0);
        assertTrue(Math.max(initial-local,next-initial)<next-local);
        assertEquals(tail.progress(173),bridge.progress(.1f,173,176),0);
        assertEquals(1,bridge.progress(1,tail.end()-3,tail.end()-3),0);
    }

    @Test public void reserveIsBoundedAndCanNeverReturnOnLaterFrames() {
        var tap=SideTap.from(1477,454,60,718,888,1920,1200,50,50,1);
        for (int age=64;age<164;age++) {
            long now=50+age;
            var tail=tap.landing(now,60,tap.remaining(now),100);
            assertNotNull(tail);
            var bridge=new SideTap.Transfer(tail);
            float previous=tap.progress(now-10);
            for (int i=0;i<=18;i++) {
                long t=now+i/3;
                float f=bridge.progress(0,t,now+i);
                assertTrue(f>=previous && f>=tail.progress(t-10) && f<=tail.progress(t));
                if (i>=2) assertEquals(tail.progress(t),f,0);
                previous=f;
            }
            assertEquals(1,bridge.progress(.9f,tail.end(),tail.end()),0);
        }
    }

    @Test public void onlyTheStartupPairCanHoldTravel() {
        var tap=SideTap.from(1477,454,60,718,888,1920,1200,50,50,1);
        var tail=tap.landing(150,60,180,100);
        for (int lag=0;lag<=8;lag++) {
            var bridge=new SideTap.Transfer(tail);
            assertEquals(tail.progress(140+lag),bridge.progress(0,150,150+lag),0);
            assertEquals(10-lag,bridge.reservedMs());
            int held=Math.min(10-lag,(11-lag)/2);
            assertEquals(tail.progress(151-held),bridge.progress(0,151,151+lag),0);
            assertEquals(tail.progress(151),bridge.progress(0,151,152+lag),0);
            assertEquals(0,bridge.reservedMs());
        }
    }

    @Test public void onlyConfirmedLinearFadeCanDeferTheFirstTwoZeroSeeds() {
        var tap=SideTap.from(1477,454,60,718,888,1920,1200,0,0,1);
        var tail=tap.landing(106,60,tap.remaining(106),100);
        for (float firstPulse:new float[]{0,.1f,1}) {
            var bridge=new SideTap.Transfer(tail);
            assertFalse(bridge.localSeed(true));
            for (int tick:new int[]{109,110}) {
                bridge.progress(0,tick,tick);
                assertTrue(bridge.localSeed(true));
                assertFalse(bridge.localSeed(false));
            }
            bridge.progress(firstPulse,124,125);
            assertFalse(bridge.localSeed(true));
            bridge.progress(0,125,125);
            assertFalse(bridge.localSeed(true));
        }
    }

    @Test public void nonzeroOrLateSampleCannotDelayTheHandoff() {
        var tap=SideTap.from(1477,454,60,718,888,1920,1200,0,0,1);
        var tail=tap.landing(106,60,tap.remaining(106),100);
        for (int delay:new int[]{0,13}) {
            var bridge=new SideTap.Transfer(tail);
            bridge.progress(0,110,110);
            bridge.progress(delay==0 ? .01f : 0,110+delay,110+delay);
            assertFalse(bridge.localSeed(true));
        }
    }

    @Test public void duplicateStartWritesMoveEvenWhenLatchedSeparately() {
        var tap=SideTap.from(1477,454,60,718,888,1920,1200,0,0,1);
        var tail=tap.landing(106,60,tap.remaining(106),100);
        var bridge=new SideTap.Transfer(tail);
        int previous=Integer.MAX_VALUE;
        for (int t:new int[]{100,105,110}) {
            float p=bridge.progress(0,110,110);
            assertEquals(tail.progress(t),p,0);
            int left=Math.round(tap.x+(1159-tap.x)*p);
            assertTrue(left<previous);
            previous=left;
        }
        assertEquals(tail.progress(126),bridge.progress(.1f,126,127),0);
    }

    @Test public void splitReserveStaysBehindTheClockForAllEligibleLags() {
        var tap=SideTap.from(1477,454,60,718,888,1920,1200,0,0,1);
        for (int age=64;age<164;age++) {
            var tail=tap.landing(age,60,tap.remaining(age),100);
            for (int lag=0;lag<=8;lag++) for (int next=0;next<=8;next++)
                for (int elapsed=0;elapsed<12;elapsed++) {
                    var bridge=new SideTap.Transfer(tail);
                    float a=bridge.progress(0,age,age+lag);
                    int now=age+lag+elapsed,tick=now-next;
                    float b=bridge.progress(0,tick,now);
                    float c=bridge.progress(0,tick,now);
                    assertTrue(a<b && b<c);
                    assertEquals(tail.progress(tick),c,0);
                    assertEquals(0,bridge.reservedMs());
                }
        }
    }

    @Test public void secondStartupSampleCannotOverwriteTheReserveBeforeDisplay() {
        var tap=SideTap.from(1477,454,60,718,888,1920,1200,0,0,1);
        var tail=tap.landing(100,60,180,100);
        for (int[] clocks:new int[][]{{109,115,115},{107,108,115},{119,130,137}}) {
            var bridge=new SideTap.Transfer(tail);
            float a=bridge.progress(0,clocks[0],clocks[0]);
            float b=bridge.progress(0,clocks[1],clocks[1]);
            float c=bridge.progress(0,clocks[2],clocks[2]+4);
            assertTrue(a<=b && b<c);
            assertEquals(tail.progress(clocks[2]),c,0);
        }
        for (int delay:new int[]{12,20,80}) {
            var bridge=new SideTap.Transfer(tail);
            bridge.progress(0,107,107);
            assertEquals(tail.progress(107+delay),bridge.progress(0,107+delay,107+delay),0);
        }
    }

    @Test public void noOffsetOnSeekStaleClockOrNearEnd() {
        var tap=SideTap.from(1477,454,60,718,888,1920,1200,50,50,1);
        var tail=tap.landing(150,60,180,100);
        for (long[] pair:new long[][]{{112,112},{150,149},{152,161},{tail.end()-99,tail.end()-99}})
            assertEquals(tail.progress(pair[0]),new SideTap.Transfer(tail).progress(0,pair[0],pair[1]),0);
        var bridge=new SideTap.Transfer(tail);
        assertEquals(tail.progress(150),bridge.progress(.1f,150,150),0);
        assertEquals(tail.progress(152),bridge.progress(0,152,152),0);
    }

    @Test public void aRefreshCanRevalidateButNotRelocateThePressHost() {
        var host=SideTap.Host.reserve(1,1920,1200,1159,718,888,false);
        long[] hint={500,1,1920,1200,718,888,1159};
        assertTrue(host.matches(hint,8500,1));
        assertFalse(host.matches(hint,8501,1));
        hint[0]=8500;
        assertTrue(host.matches(hint,8501,1));
        assertFalse(host.matches(hint,8501,3));
        assertFalse(host.matches(null,8501,1));
        for (int k=1;k<hint.length;k++) {
            hint[k]--;
            assertFalse(host.matches(hint,8501,1));
            hint[k]++;
        }
    }

    @Test public void freshPopupWaitsForDrawEvenWithBothBuffersReady() {
        for (boolean layer:new boolean[]{false,true})
            for (boolean ready:new boolean[]{false,true})
                assertEquals(SideTap.Start.HOST_FRAME,SideTap.Start.waitFor(false,layer,ready));
        var gate=new SideTap.Gate();
        assertFalse(gate.click());
        assertTrue(gate.frame());
        assertFalse(gate.frame());
    }

    @Test public void onlyDrawnHostCanTakeTheEarlyUploadPath() {
        assertEquals(SideTap.Start.READY,SideTap.Start.waitFor(true,true,true));
        assertEquals(SideTap.Start.BUFFERS,SideTap.Start.waitFor(true,true,false));
        assertEquals(SideTap.Start.HOST_FRAME,SideTap.Start.waitFor(true,false,true));
        assertEquals(SideTap.Start.HOST_FRAME,SideTap.Start.waitFor(true,false,false));
    }

    @Test public void localPressCannotMigrateToAReplacementListOrPopup() {
        Object row=new Object(),image=new Object(),list=new Object();
        var local=new SideTap.Press(3,row,image,list);
        local.release(3,row);
        assertFalse(local.take(67,row,image,new Object()));
        assertFalse(local.take(67,row,image,list));
        var next=new SideTap.Press(72,row,image,list);
        next.release(72,row);
        assertTrue(next.take(138,row,image,list));
        assertFalse(next.take(139,row,image,list));
    }

    @Test public void singleWindowBridgesStartWithoutApplyingAPairedClockOffset() {
        var tap=SideTap.from(1477,454,60,718,888,1920,1200,50,50,1);
        assertTrue(tap.canStart(59.94f));
        for (float hz:new float[]{0,58,62,90,Float.NaN}) assertFalse(tap.canStart(hz));
        for (long tick=48;tick<330;tick++) assertEquals(tick,tap.previewTime(tick,false,60));
        assertFalse(SideTap.from(1477,454,60,718,888,1920,1200,50,50,2).canStart(60));
    }

    @Test public void warmArtworkRequiresUpAndStillWaitsForClick() {
        Object row=new Object(),icon=new Object(),popup=new Object();
        var pending=new SideTap.Press(100,row,icon,popup);
        assertFalse(pending.take(150,row,icon,popup));
        pending.release(100,row);
        assertFalse(pending.take(155,row,icon,popup));
        var ready=new SideTap.Press(100,row,icon,popup);
        ready.release(100,row);
        assertTrue(ready.take(165,row,icon,popup));
        assertFalse(ready.take(165,row,icon,popup));
        var gate=new SideTap.Gate();
        assertFalse(gate.frame());
        assertFalse(gate.confirmed());
        assertTrue(gate.click());
        assertFalse(gate.click());
    }

    @Test public void warmArtworkCannotTravelAcrossBindingsOrHosts() {
        Object row=new Object(),icon=new Object(),popup=new Object();
        for (int i=0;i<6;i++) {
            var pending=new SideTap.Press(100,row,icon,popup);
            pending.release(i==0 ? 101 : 100,i==1 ? new Object() : row);
            if (i==2) pending.release(100,row);
            assertFalse(pending.take(165,i==3 ? new Object() : row,i==4 ? new Object() : icon,
                    i==5 ? new Object() : popup));
            assertFalse(pending.take(166,row,icon,popup));
        }
    }

    @Test public void onlyShortContiguousPressCanReuseUpload() {
        Object row=new Object(),icon=new Object(),popup=new Object();
        for (long age:new long[]{-1,65,179,180,600}) {
            var pending=new SideTap.Press(100,row,icon,popup);
            pending.release(100,row);
            assertEquals(age==65 || age==179,pending.take(100+age,row,icon,popup));
        }
        var gate=new SideTap.Gate();
        assertFalse(gate.frame());
        gate.cancel();
        assertFalse(gate.click());
    }

    @Test public void onlyTheSameActivePressCanWarmARefreshedHost() {
        var c=new SideTap.Contact();
        c.begin(1,10,10,200);
        assertFalse(c.mayWarm(200,199));
        assertFalse(c.mayWarm(200,211));
        assertTrue(c.mayWarm(200,212));
        assertTrue(c.mayWarm(200,240));
        assertFalse(c.mayWarm(200,241));
        c.begin(1,10,10,215);
        assertFalse(c.mayWarm(200,230));
        assertTrue(c.mayWarm(215,230));
        c.cancel();
        assertFalse(c.mayWarm(215,231));
    }

    @Test public void refreshAfterScrollMultiTouchOrCancelNeverPreparesATap() {
        for (int i=0;i<4;i++) {
            var c=new SideTap.Contact();
            c.begin(1,20,20,100);
            assertFalse(c.within(i==0 ? 2 : 1,i==1 ? 2 : 1,i==2 ? 38 : 20,i==3 ? Float.NaN : 20,8));
            assertFalse(c.within(1,1,20,20,8));
            assertFalse(c.mayWarm(100,125));
        }
        var c=new SideTap.Contact();
        c.begin(1,Float.NaN,10,200);
        assertFalse(c.mayWarm(200,212));
        c.begin(1,10,10);
        assertFalse(c.mayWarm(-1,12));
    }

    @Test public void pairedLandingMatchesCurrentSpringAndBrakesWithoutAnotherPeak() {
        var tap=SideTap.from(1477,454,60,718,888,1920,1200,50,50,1);
        for (int age=0;age<164;age++) {
            long now=50+age;
            var tail=tap.landing(now,60,tap.remaining(now),100);
            assertNotNull(tail);
            assertEquals(Math.max(240,age+116)+50L,tail.end());
            assertTrue(tail.end()-now>=116);
            for (long tick=50;tick<=tail.at();tick++)
                assertEquals(tap.progress(tick),tail.progress(tick),0);
            float previous=tap.progress(tail.at())-tap.progress(tail.at()-1);
            for (long tick=tail.at()+1;tick<=tail.end();tick++) {
                float delta=tail.progress(tick)-tail.progress(tick-1);
                if (tick==tail.at()+1) assertEquals(previous,delta,.00006);
                assertTrue(delta>=0 && delta<=previous+.0000002);
                previous=delta;
            }
            assertTrue(previous<.0001);
            assertEquals(1,tail.progress(tail.end()+17),0);
        }
    }

    @Test public void missedPulsesDoNotRestartTheLandingOrCutTheFade() {
        var tap=SideTap.from(1477,454,60,718,888,1920,1200,50,50,1);
        for (float hz:new float[]{59,60,61}) {
            var tail=tap.landing(170,hz,164,100);
            assertNotNull(tail);
            assertEquals(tap.progress(170),tail.progress(170),0);
            assertTrue(tail.progress(210)>tap.progress(210));
            assertTrue(tail.progress(250)>tail.progress(210));
            assertEquals(1,tail.progress(290),0);
            assertTrue(tap.progress(290)<1);
        }
    }

    @Test public void lateOrUnknownClocksAndOtherAnimatorsKeepTheirTiming() {
        var tap=SideTap.from(1477,454,60,718,888,1920,1200,50,50,1);
        for (float hz:new float[]{0,58,62,90,120,Float.NaN})
            assertNull(tap.landing(150,hz,180,100));
        for (float speed:new float[]{.5f,2})
            assertNull(SideTap.from(1477,454,60,718,888,1920,1200,50,50,speed)
                    .landing(150,60,180,100));
        assertNull(tap.landing(49,60,280,100));
        assertNull(tap.landing(214,60,116,100));
        assertNull(tap.landing(150,60,180,88));
        assertNull(tap.landing(150,60,189,100));
        assertNull(tap.landing(150,60,100,100));
        assertNull(tap.landing(150,60,300,100));
    }

    @Test public void fallbackRequiresBothClickAndFrameAndTheOriginalIcon() {
        Object icon=new Object();
        for (boolean frameFirst:new boolean[]{true,false}) {
            var gate=new SideTap.Gate();
            assertFalse(frameFirst ? gate.frame() : gate.click());
            assertFalse(gate.restore(icon,icon));
            assertTrue(frameFirst ? gate.click() : gate.frame());
            assertTrue(gate.restore(icon,icon));
            assertFalse(gate.frame());
            assertFalse(gate.restore(icon,icon));
        }
    }

    @Test public void noFallbackAfterRebindOrCancellation() {
        Object icon=new Object();
        for (int i=0;i<4;i++) {
            var gate=new SideTap.Gate();
            if (i==0) gate.cancel();
            gate.click();
            gate.frame();
            if (i==1) gate.cancel();
            if (i==2) assertFalse(gate.restore(icon,new Object()));
            if (i==3) assertFalse(gate.restore(null,null));
            assertFalse(gate.restore(icon,icon));
        }
    }

    @Test public void reserveIsLimitedToTheCurrentSidebarHalfAndBudget() {
        assertNull(SideTap.Host.reserve(1,1920,1200,1159,718,888,true));
        assertNull(SideTap.Host.reserve(3,1920,1200,601,718,888,false));
        assertNull(SideTap.Host.reserve(0,1200,1920,0,500,888,true));
        assertNull(SideTap.Host.reserve(1,2400,1600,24,1000,1100,true));
        assertNull(SideTap.Host.reserve(-1,1920,1200,43,718,888,true));
        assertNull(SideTap.Host.reserve(1,1920,1200,-1,718,888,true));
        assertNull(SideTap.Host.reserve(1,1920,1200,1203,718,888,false));
        assertNull(SideTap.Host.reserve(1,1920,1200,1159,718,0,false));
    }

    @Test public void warmHostOnlyCoversAnEntireMatchingIconPath() {
        for (boolean fromLeft:new boolean[]{false,true}) {
            int left=fromLeft ? 43 : 1159, cx=fromLeft ? 440 : 1480;
            var host=SideTap.Host.reserve(1,1920,1200,left,718,888,fromLeft);
            assertNotNull(host);
            assertEquals(new SideTap.Path(left-2,154,left+720,1046),host.box());
            for (int cy=70;cy<1150;cy+=10) {
                SideTap mark=SideTap.from(cx,cy,60,718,888,1920,1200,10,10,1);
                var path=mark.path(left,156,718,888,1920,1200,91);
                assertEquals(cy>=194 && cy<=1006,host.fits(1,1920,1200,left,156,718,888,path));
            }
        }
    }

    @Test public void staleOrClippedHostIsNeverResizedToAccommodateLaterLayout() {
        var host=SideTap.Host.reserve(1,1920,1200,1159,718,888,false);
        var path=host.box();
        assertFalse(host.fits(3,1920,1200,1159,156,718,888,path));
        assertFalse(host.fits(1,1920,1220,1159,156,718,888,path));
        assertFalse(host.fits(1,1920,1200,1158,156,718,888,path));
        assertFalse(host.fits(1,1920,1200,1159,156,718,880,path));
        assertFalse(host.fits(1,1920,1200,1159,156,718,888,null));
        assertFalse(host.fits(1,1920,1200,1159,156,718,888,new SideTap.Path(1156,154,1880,1046)));
        assertFalse(host.fits(1,1920,1200,1159,156,718,888,new SideTap.Path(1157,154,1800,1046)));
    }

    @Test public void outwardSwipeCannotClickEvenIfTheFingerReturnsToTheRow() {
        var c=new SideTap.Contact();
        for (int dir:new int[]{-1,1}) {
            c.begin(4,200,50);
            assertTrue(c.within(4,1,200+dir*12,50,12));
            assertFalse(c.within(4,1,200+dir*140,50,12));
            assertFalse(c.within(4,1,200,50,12));
        }
    }

    @Test public void batchedMotionScrollAndRecyclingDisarmTheClick() {
        var c=new SideTap.Contact();
        assertFalse(c.within(0,1,0,0,12));
        c.begin(0,10,10);
        assertTrue(c.within(0,1,17,18,12));
        assertFalse(c.within(0,1,19,19,12));
        assertFalse(c.within(0,1,10,10,12));
        c.begin(0,10,10);
        assertFalse(c.within(0,1,10,24,12));
        c.begin(0,10,10);
        c.cancel();
        assertFalse(c.within(0,1,10,10,12));
        c.begin(0,10,10);
        assertTrue(c.within(0,1,10,10,12));
    }

    @Test public void aSecondOrInvalidContactCannotConfirmTheFirstOne() {
        var c=new SideTap.Contact();
        c.begin(1,0,0);
        assertFalse(c.within(1,2,0,0,12));
        assertFalse(c.within(1,1,0,0,12));
        c.begin(1,0,0);
        assertFalse(c.within(2,1,0,0,12));
        c.begin(1,0,0);
        assertFalse(c.within(1,1,Float.NaN,0,12));
        c.begin(1,Float.POSITIVE_INFINITY,0);
        assertFalse(c.within(1,1,0,0,12));
    }

    @Test public void clippedIconFitsTheActualVisibleRowNotItsOldSlot() {
        // 102 px row with its first 53 px scrolled under the header.
        assertEquals(new SideTap.Path(1463,403,1491,431),
                SideTap.source(1447,371,60,1433,403,1864,452));
        assertEquals(new SideTap.Path(1463,1084,1491,1112),
                SideTap.source(1447,1084,60,1433,1010,1864,1112));
        assertEquals(new SideTap.Path(1447,424,1507,484),
                SideTap.source(1447,424,60,1433,403,1864,505));
        assertNull(SideTap.source(1447,356,60,1433,403,1864,437));
        assertNull(SideTap.source(1447,300,60,1433,403,1864,437));
        assertNull(SideTap.source(Integer.MAX_VALUE,0,60,0,0,100,100));
    }

    @Test public void clippedFlightBeginsInsideTheRowAndLandsOnBothSides() {
        for (int i=0;i<60;i++) for (int x:new int[]{90,1447}) {
            int y=424-i;
            var src=SideTap.source(x,y,60,x-12,403,x+100,505-i);
            if (src==null) continue;
            int size=src.right()-src.left();
            int cx=(src.left()+src.right())/2,cy=(src.top()+src.bottom())/2;
            assertEquals(size,src.bottom()-src.top());
            assertTrue(src.top()>=403 && src.bottom()<=505-i);
            assertTrue(src.left()>=x && src.right()<=x+60);
            var tap=SideTap.from(cx,cy,size,718,888,1920,1200,0,0,1);
            assertNotNull(tap);
            int dest=x==90 ? 43 : 1159;
            var path=tap.path(dest,156,718,888,1920,1200,91);
            var paint=new SideTap.Paint();
            paint.init(718,888,91,path.left(),path.top());
            paint.place(tap,dest,156,0,0,0);
            assertEquals(src.left(),path.left()+paint.x+paint.u*paint.scale,.001);
            assertEquals(src.top(),path.top()+paint.y+paint.v*paint.scale,.001);
            paint.place(tap,dest,156,1,0,0);
            assertEquals(dest,path.left()+paint.x,.001);
            assertEquals(156,path.top()+paint.y,.001);
        }
    }

    @Test public void clippedRowKeepsItsIconColumnWhenTheImageIsOutside() {
        assertEquals(new SideTap.Path(1469,403,1485,419),
                SideTap.rowSource(1447,345,60,1433,403,1864,426));
        assertEquals(new SideTap.Path(75,1096,91,1112),
                SideTap.rowSource(53,1110,60,36,1089,467,1112));
        assertNull(SideTap.rowSource(1447,336,60,1433,403,1864,417));
        assertNull(SideTap.rowSource(1447,345,60,1510,403,1864,426));
        assertNull(SideTap.rowSource(1447,345,60,1433,426,1864,403));
        assertNull(SideTap.rowSource(1447,345,60,1433,403,1864,403));
    }

    @Test public void bothListEdgesStayInsideTheVisibleRowUntilARealSliver() {
        for (int offset=-101;offset<=101;offset++) {
            int top=Math.max(403,403+offset),bottom=Math.min(505,505+offset);
            var mark=SideTap.rowSource(1447,424+offset,60,1433,top,1864,bottom);
            if (bottom-top<16) { assertNull(mark); continue; }
            assertNotNull(mark);
            assertTrue(mark.top()>=top && mark.bottom()<=bottom);
            assertEquals(2954,mark.left()+mark.right());
            assertEquals(Math.max(16,Math.min(60,81-Math.abs(offset)) & ~1),
                    mark.right()-mark.left());
            assertEquals(mark.bottom()-mark.top(),mark.right()-mark.left());
        }
    }

    @Test public void noUsableIconDoesNotInvalidateGeometryOrOverrideIme() {
        long[] hint={200,1,1920,1200,718,888,1159};
        assertNull(SideTap.rowSource(1447,334,60,1433,403,1864,415));
        assertEquals(1159,SideLanding.select(hint,250,1,1920,1200,718,888,601,false));
        assertEquals(601,SideLanding.select(hint,250,1,1920,1200,718,888,601,true));
        assertEquals(601,SideLanding.select(hint,8201,1,1920,1200,718,888,601,false));
    }

    @Test public void joinedBoundsFollowHostFractionNotLocalTime() {
        SideTap tap=SideTap.from(900,240,60,400,540,1200,800,0,50,1);
        SideTap.Path path=tap.path(100,110,400,540,1200,800,90);
        var paint=new SideTap.Paint();
        paint.init(400,540,90,path.left(),path.top());
        var join=new SideTap.Join();
        assertTrue(join.advance(.7f,50,180));
        join.place(paint,tap,100,110,.7f);
        assertEquals(tap.x+(100-tap.x)*.7f,paint.x+path.left(),.001);
        assertEquals(tap.y+(110-tap.y)*.7f,paint.y+path.top(),.001);
        assertEquals(tap.scale+(1-tap.scale)*.7f,paint.scale,.00001);
        assertEquals(1,paint.alpha,0);
    }

    @Test public void joinedFadeDoesNotRestartAfterTimeReversal() {
        var join=new SideTap.Join();
        assertTrue(join.advance(.5f,30,220));
        assertTrue(join.advance(.8f,141,220));
        assertFalse(join.advance(.9f,142,220));
        assertFalse(join.advance(.9f,40,220));
    }

    @Test public void invalidJoinDoesNotConsumeFade() {
        var join=new SideTap.Join();
        assertFalse(join.advance(Float.NaN,0,120));
        assertFalse(join.advance(0,-1,120));
        assertFalse(join.advance(.5f,10,99));
        assertTrue(join.advance(.9f,200,100));
        assertFalse(join.advance(1,300,100));
    }

    @Test public void backgroundIsConsumedOnceWithExactSizeAndStyle() {
        Object image=new Object();
        SideTap.Plate<Object> slot=new SideTap.Plate<>();
        assertFalse(slot.offer(718,888,4,39,null));
        assertTrue(slot.offer(718,888,4,39,image));
        assertFalse(slot.offer(718,888,4,39,new Object()));
        assertSame(image,slot.take(718,888,4,39));
        assertNull(slot.take(718,888,4,39));
        assertNull(slot.discard());
        assertFalse(slot.offer(718,888,4,39,image));
    }

    @Test public void staleGeometryAndLateOffersStayOffScreen() {
        Object image=new Object();
        for (int i=0;i<4;i++) {
            SideTap.Plate<Object> slot=new SideTap.Plate<>();
            assertTrue(slot.offer(718,888,4,39,image));
            int[] a={718,888,4,39};
            a[i]++;
            assertNull(slot.take(a[0],a[1],a[2],a[3]));
            assertNull(slot.take(718,888,4,39));
            assertSame(image,slot.discard());
            assertNull(slot.discard());
        }
        SideTap.Plate<Object> cold=new SideTap.Plate<>(),paused=new SideTap.Plate<>();
        assertNull(cold.take(718,888,4,39));
        assertNull(paused.discard());
        assertFalse(cold.offer(718,888,4,39,image));
        assertFalse(paused.offer(718,888,4,39,image));
    }

    @Test public void cancellationAndAttachmentHaveOneOwner() throws Exception {
        for (int i=0;i<24;i++) {
            Object image=new Object();
            SideTap.Plate<Object> slot=new SideTap.Plate<>();
            assertTrue(slot.offer(718,888,4,39,image));
            Object[] taken=new Object[1];
            Thread worker=new Thread(()->taken[0]=slot.take(718,888,4,39));
            worker.start();
            Object released=slot.discard();
            worker.join();
            assertTrue((taken[0]==image && released==null) || (released==image && taken[0]==null));
        }
    }

    @Test public void layerBudgetIsBoundedAndHonorsAnimationSettings() {
        assertTrue(SideTap.Paint.supported(718,888,91,1));
        assertTrue(SideTap.Paint.supported(718,1033,91,1));
        assertFalse(SideTap.Paint.supported(2048,2048,91,1));
        assertFalse(SideTap.Paint.supported(Integer.MAX_VALUE,2048,91,1));
        assertFalse(SideTap.Paint.supported(56,888,91,1));
        assertFalse(SideTap.Paint.supported(718,888,0,1));
        for (float rate:new float[]{0,.5f,1.5f,2,Float.NaN})
            assertFalse(SideTap.Paint.supported(718,888,91,rate));
    }

    @Test public void childCompensatesForParentZoomAndPopupOffset() {
        for (int left:new int[]{601,1159}) {
            SideTap tap=SideTap.from(1477,454,60,718,888,1920,1200,0,0,1);
            SideTap.Path path=tap.path(left,156,718,888,1920,1200,91);
            SideTap.Paint pose=new SideTap.Paint();
            pose.init(718,888,91,path.left(),path.top());
            for (int t=0;t<=SideTap.MS;t++) {
                float p=tap.progress(t);
                pose.place(tap,left,156,p,0,0);
                float diameter=pose.child*pose.scale*91;
                assertEquals(60+31*p,diameter,.0001);
                assertEquals(1477+(left+359-1477)*p,
                        path.left()+pose.x+pose.u*pose.scale+diameter/2,.001);
                assertEquals(454+146*p,path.top()+pose.y+pose.v*pose.scale+diameter/2,.001);
                assertTrue(pose.x>=0 && pose.y>=0 && pose.u>=-.001 && pose.v>=-.001);
                assertEquals(1,pose.alpha*pose.iconAlpha,0);
            }
        }
    }

    @Test public void linkedOutlineRecedesBeforeThePopupWithoutHidingTheIcon() {
        SideArrival.Exit exit=new SideArrival.Exit();
        assertEquals(140,exit.plateDuration(140));
        assertTrue(exit.link());
        assertEquals(120,exit.plateDuration(120));
        int duration=exit.plateDuration(SideArrival.FADE_MS);
        assertEquals(112,duration);
        SideTap.Paint pose=new SideTap.Paint();
        SideTap tap=SideTap.from(1477,454,60,718,888,1920,1200,0,0,1);
        pose.init(718,888,91,1157,154);
        pose.place(tap,1159,156,.8f,92,duration);
        assertTrue(pose.alpha>0 && pose.alpha<.08f);
        pose.place(tap,1159,156,.9f,100,duration);
        assertTrue(pose.alpha>0 && pose.alpha<.03f);
        assertEquals(0,pose.iconAlpha,0);
        assertFalse(exit.faded());
        assertTrue(exit.release());
    }

    @Test public void iconFadesOnceEvenWhenItsParentFadesLater() {
        SideTap.Paint pose=new SideTap.Paint();
        SideTap tap=SideTap.from(1477,454,60,718,888,1920,1200,0,0,1);
        pose.init(718,888,91,1157,154);
        for (int duration:new int[]{112,120,SideArrival.FADE_MS}) {
            float last=1;
            for (int age=-1;age<=duration+17;age++) {
                pose.place(tap,1159,156,.8f,age,duration);
                assertTrue(pose.alpha<=last && pose.alpha>=0);
                assertTrue(pose.iconAlpha>=0 && pose.iconAlpha<=1);
                double expected=.5+.5*Math.cos(Math.PI*Math.max(0,Math.min(100,age))/100);
                assertEquals(expected,pose.alpha*pose.iconAlpha,.00001);
                last=pose.alpha;
            }
            assertEquals(0,last,0);
        }
    }

    @Test public void shortReleaseReturnsToItsOwnRowWithoutJumpOrOvershoot() {
        for (int hz:new int[]{60,90,120,144}) {
            SideTap.Drag d=new SideTap.Drag();
            d.track(1532,475,78,112,14,74);
            float p=d.amount,s=d.shift;
            assertTrue(p>0 && p<1);
            d.release();
            d.retract(0,1610,454);
            assertEquals(1532,d.x,.001);
            assertEquals(475,d.y,.001);
            assertEquals(p,d.amount,.001);
            for (int i=1;i<=hz;i++) {
                d.retract(i*1000f/(hz*SideTap.Drag.RETURN_MS),1610,454);
                assertTrue(d.amount>=0 && d.amount<=p && d.shift>=0 && d.shift<=s);
                assertTrue(d.x>=1532 && d.x<=1610 && d.y>=454 && d.y<=475);
                p=d.amount; s=d.shift;
            }
            assertEquals(0,d.amount,0);
            assertEquals(0,d.shift,0);
            assertEquals(1610,d.x,0);
        }
    }

    @Test public void catchingRetreatKeepsPoseButNeverItsDropDistance() {
        SideTap.Drag d=new SideTap.Drag();
        d.track(1502,465,108,112,14,74);
        d.release();
        d.retract(.25f,1610,454);
        float x=d.x,y=d.y,p=d.amount;
        d.catchAt();
        d.track(1596,445,14,112,14,74);
        assertEquals(x,d.x,.001);
        assertEquals(y,d.y,.001);
        assertEquals(p,d.amount,.001);
        for (int i=15;i<112;i++) {
            d.track(1610-i,445,i,112,14,74);
            assertTrue(d.amount>=0 && d.amount<=1);
            assertFalse(EntryPolicy.drop(i,112,d.x,d.y));
        }
        d.track(1498,445,112,112,14,74);
        assertEquals(1,d.amount,0);
        assertEquals(1498,d.x,0);
        assertEquals(445,d.y,0);
        d.track(1630,450,-20,112,14,74);
        assertEquals(0,d.amount,0);
        assertEquals(0,d.shift,0);
    }

    @Test public void reversalOfCaughtReturnAlsoFadesInsideSlop() {
        SideTap.Drag d=new SideTap.Drag();
        d.track(1505,451,105,112,14,74);
        d.release();
        d.retract(.3f,1610,454);
        d.catchAt();
        float peak=d.amount;
        for (int i=14;i>=0;i--) {
            d.track(1610-i,454,i,112,14,74);
            assertEquals(peak*i/14,d.amount,.0001);
        }
        d.track(1595,454,15,112,14,74);
        assertEquals(0,d.amount,0);
    }

    @Test public void clampedPreviewEdgesKeepFingerAndExactDestination() {
        for (int center:new int[]{30,200,960,1500,1750,1919}) {
            int start=EntryPolicy.position(center,718,0,1920);
            for(int i=0;i<=112;i++) {
                float p=EntryPolicy.sideReveal(i,112);
                float l=SideTap.Drag.edge(center,start,718,p);
                assertTrue(l>=0 && l<=center && l+718*p>=center-.001 && l+718*p<=1920.001);
                assertEquals((center-start)*p,center-l,.001);
                if (i==112) assertEquals(start,l,0);
            }
        }
    }

    @Test public void rapidRowReuseQueuesOnlyTheLatestIcon() {
        SideTap.Load<Integer> load=new SideTap.Load<>();
        for (int i=0;i<1000;i++) assertEquals(i==0,load.bind(i));
        assertEquals(Integer.valueOf(999),load.take());
        assertTrue(load.bind(1000));
        assertEquals(Integer.valueOf(1000),load.take());
    }

    @Test public void cachedRowCancelsTheOldMissWithoutDroppingLaterRequests() {
        SideTap.Load<String> a=new SideTap.Load<>(),b=new SideTap.Load<>();
        assertFalse(a.bind(null));
        assertTrue(a.bind("first"));
        assertTrue(b.bind("second"));
        assertFalse(a.bind(null));
        assertFalse(b.bind(null));
        assertFalse(b.bind("third"));
        assertNull(a.take());
        assertEquals("third",b.take());
        assertTrue(a.bind("new"));
    }

    @Test public void noWarmupOrTimeoutMayAuthorizeAnApp() {
        SideTap.Gate gate=new SideTap.Gate();
        assertFalse(gate.frame());
        assertFalse(gate.frame());
        assertFalse(gate.confirmed());
        gate.cancel();
        assertFalse(gate.click());
    }
    @Test public void eitherCallbackOrderLaunchesExactlyOnce() {
        for (boolean early:new boolean[]{false,true}) {
            SideTap.Gate gate=new SideTap.Gate();
            assertFalse(early ? gate.frame() : gate.click());
            assertTrue(early ? gate.click() : gate.frame());
            assertFalse(gate.click());
            assertFalse(gate.frame());
        }
    }
    @Test public void pauseBeforeFirstFrameCancelsConfirmedTap() {
        SideTap.Gate gate=new SideTap.Gate();
        assertFalse(gate.click());
        gate.cancel();
        assertFalse(gate.frame());
    }
    @Test public void tapStartsAtTheRealIconAndEndsAtRequestedBounds() {
        for (int height:new int[]{888,1033}) {
            boolean portrait=height==1033;
            int sw=portrait ? 1200 : 1920, sh=portrait ? 1920 : 1200;
            int x=sw-443,y=sh/2-146;
            SideTap tap=SideTap.from(x,y,60,718,height,sw,sh,100,100,1);
            DockLaunch a=new DockLaunch(1,1,sw/2-359,sh/2-height/2,718,height,110,tap);
            assertSame(tap,a.tap);
            assertEquals(x,a.fromX+a.width*a.fromScale/2,.001f);
            assertEquals(y,a.fromY+a.height*a.fromScale/2,.001f);
            assertEquals(1,a.toScale,0);
            assertEquals(sw/2-359,a.toX,0);
            assertEquals(sh/2-height/2,a.toY,0);
            assertEquals(300,a.boundsDuration(300,100));
        }
    }
    @Test public void croppedPreviewContainsEveryEdgeAndEmblem() {
        for (int sw:new int[]{1920,1200}) {
            int sh=sw==1920 ? 1200 : 1920,w=718,h=sw==1920 ? 888 : 1033;
            for (int x:new int[]{31,sw-443,sw-31}) for (int y:new int[]{70,454,sh-70}) {
                for (int left:new int[]{0,(sw-w)/2,sw-w-43}) {
                    int top=(sh-h)/2;
                    SideTap tap=SideTap.from(x,y,60,w,h,sw,sh,0,0,1);
                    SideTap.Path b=tap.path(left,top,w,h,sw,sh,91);
                    assertTrue(b.left()>=0 && b.top()>=0 && b.right()<=sw && b.bottom()<=sh);
                    for (int ms=0;ms<=SideTap.MS;ms++) {
                        float p=tap.progress(ms),s=tap.scale+(1-tap.scale)*p;
                        float l=tap.x+(left-tap.x)*p,t=tap.y+(top-tap.y)*p;
                        assertTrue(l>=b.left() && t>=b.top());
                        assertTrue(l+w*s<=b.right() && t+h*s<=b.bottom());
                        assertTrue(60+31*p<=Math.min(w,h)*s+.001f);
                    }
                }
            }
        }
    }
    @Test public void pairedTapUsesSmallSurfaceButUncertainSizesFallBack() {
        SideTap tap=SideTap.from(1477,454,60,718,888,1920,1200,0,0,1);
        assertEquals(new SideTap.Path(1157,154,1879,1046),
                tap.path(1159,156,718,888,1920,1200,91));
        assertNull(tap.path(1159,156,718,888,1920,1200,800));
        assertNull(tap.path(-1,156,718,888,1920,1200,91));
    }

    @Test public void springStartsAtRestAndHandsOffWithoutASecondImpulse() {
        SideTap tap=SideTap.from(1477,454,60,718,888,1920,1200,0,0,1);
        assertTrue(tap.progress(1)<.0002f);
        assertEquals(.032f,tap.progress(17),.002f);
        assertEquals(.504f,tap.progress(100),.001f);
        double incoming=tap.progress(100)-tap.progress(99);
        double outgoing=tap.progress(101)-tap.progress(100);
        assertTrue(incoming>.005 && outgoing>.005);
        assertEquals(incoming,outgoing,.00005);
        assertTrue(1-tap.progress(279)<.0001f);
        assertEquals(1,tap.progress(280),0);
    }

    @Test public void onlyCurrentHomeCanRetireAClaimedCopyOnce() {
        var r=new SideArrival.Receipt(42,100);
        assertFalse(r.take(42,110,true));
        assertFalse(r.take(9,110,false));
        assertTrue(r.take(42,110,false));
        assertFalse(r.take(42,120,false));
        assertFalse(r.take(9,140,true));
        assertFalse(r.take(42,90,true));
        assertTrue(r.take(42,340,true));
        assertFalse(r.take(42,340,true));
    }

    @Test public void expiredOrUntrustedOffersCannotRetireAPreview() {
        var r=new SideArrival.Receipt(42,100);
        assertTrue(r.take(42,120,false));
        assertFalse(r.take(42,341,true));
        assertFalse(new SideArrival.Receipt(42,100).take(42,341,false));
        assertFalse(new SideArrival.Receipt(-1,100).take(-1,110,false));
    }

    @Test public void slowFirstCallbackNoLongerLeavesThePrimeAloneForTwoRefreshes() {
        var tap=SideTap.from(1477,454,60,718,888,1920,1200,100,100,1);
        var gap=new SideTap.PulseGap();
        assertTrue(tap.prime(110,false,false));
        assertEquals(27,gap.afterPrime(10));
        assertEquals(-1,gap.afterPrime(11));
        assertEquals(27,gap.wake(26));
        assertEquals(0,gap.wake(28));
        float x=tap.progress(128);
        assertTrue(x>tap.progress(110));
        assertTrue(x>tap.progress(tap.previewTime(116,true,60)));
        assertTrue(x<tap.progress(tap.previewTime(140,true,60)));
        assertEquals(-1,gap.book(40));
        assertEquals(-1,gap.wake(61));
        assertEquals(-1,gap.afterPrime(12));
    }

    @Test public void normalPulseMovesTheSameWakeInsteadOfFiringAtStartup() {
        for (int age=10;age<=16;age++) {
            var gap=new SideTap.PulseGap();
            assertEquals(age+17,gap.afterPrime(age));
            assertEquals(-1,gap.book(22));
            assertEquals(42,gap.wake(age+17));
            assertEquals(-1,gap.book(39));
            assertEquals(59,gap.wake(42));
            assertEquals(-1,gap.book(105));
            assertEquals(-1,gap.wake(59));
        }
    }

    @Test public void latePrimeNeverReplaysMissedSamples() {
        var tap=SideTap.from(1477,454,60,718,888,1920,1200,100,100,1);
        for (int age:new int[]{-1,0,9,17,20,21,27,32,33,50}) {
            var gap=new SideTap.PulseGap();
            assertEquals(age>=17 && age<=32 ? age+17 : -1,gap.afterPrime(age));
            assertEquals(age>=17 && age<=32,tap.prime(100+age,false,false));
            assertFalse(tap.prime(100+age,true,false));
            assertFalse(tap.prime(100+age,false,true));
        }
        var stale=new SideTap.PulseGap();
        assertEquals(27,stale.afterPrime(10));
        assertEquals(-1,stale.wake(34));
        assertEquals(61,stale.book(41));
    }

    @Test public void terminalCheckIsBoundedAndNormalAdvanceAlwaysWins() {
        for (int age=0;age<100;age++) {
            long wake=SideTap.PulseGap.lastWake(age,false);
            assertEquals(-1,SideTap.PulseGap.lastWake(age,true));
            assertEquals(age>=27 && age<=33 ? age+17 : -1,wake);
            for (int late=-1;late<=6;late++) {
                assertEquals(wake>0 && late>=0 && late<=4,
                        SideTap.PulseGap.lastDue(wake,wake+late,false));
                assertFalse(SideTap.PulseGap.lastDue(wake,wake+late,true));
            }
        }
    }

    @Test public void twoMissedPulsesCoverOnlyTheInitialSpring() {
        var tap=SideTap.from(1477,454,60,718,888,1920,1200,100,100,1);
        var gap=new SideTap.PulseGap();
        long first=gap.afterPrime(10);
        assertEquals(0,gap.wake(first));
        long last=SideTap.PulseGap.lastWake(first,false);
        assertEquals(44,last);
        assertTrue(tap.progress(110)<tap.progress(100+first));
        assertTrue(tap.progress(100+first)<tap.progress(100+last));
        assertTrue(tap.progress(100+last)<tap.progress(tap.previewTime(159,true,60)));
        assertEquals(-1,SideTap.PulseGap.lastWake(last,false));
        assertEquals(-1,gap.book(59));
    }

    @Test public void aSingleWakeFollowsRegularFramesWithoutExtraSamples() {
        var gap=new SideTap.PulseGap();
        assertEquals(34,gap.book(14));
        assertEquals(-1,gap.book(31));
        assertEquals(51,gap.wake(34));
        assertEquals(-1,gap.book(48));
        assertEquals(68,gap.wake(51));
        assertEquals(0,gap.wake(70));
        assertEquals(-1,gap.book(81));
        assertEquals(-1,gap.wake(99));
    }

    @Test public void noCatchUpBurstOrLateBridgeAtHandoff() {
        var gap=new SideTap.PulseGap();
        assertEquals(-1,gap.book(-1));
        assertEquals(36,gap.book(16));
        assertEquals(-1,gap.wake(42));
        assertEquals(98,gap.book(78));
        assertEquals(-1,gap.book(95));
        assertEquals(-1,gap.wake(98));
        assertEquals(-1,gap.book(111));
    }

    @Test public void primeIsBoundedToOneShortWindowAndUsesRealTime() {
        var tap=SideTap.from(1477,454,60,718,888,1920,1200,50,50,1);
        assertTrue(tap.canPrime(true,60));
        assertFalse(tap.canPrime(false,60));
        assertFalse(tap.canPrime(true,90));
        assertFalse(tap.canPrime(true,Float.NaN));
        assertFalse(SideTap.from(1477,454,60,718,888,1920,1200,50,50,2).canPrime(true,60));
        for (long t=45;t<=100;t++) {
            assertEquals(t>=60 && t<=82,tap.prime(t,false,false));
            assertFalse(tap.prime(t,true,false));
            assertFalse(tap.prime(t,false,true));
        }
        assertTrue(288*tap.progress(60)>=2 && tap.progress(70)<tap.progress(tap.previewTime(74,true,60)));
    }

    @Test public void firstPairedPulseCanMoveBeyondTheAlreadyPublishedIcon() {
        var tap=SideTap.from(1477,454,60,718,888,1920,1200,50,50,1);
        assertEquals(57,tap.previewTime(49,true,60));
        assertEquals(58,tap.previewTime(50,true,60));
        assertTrue(tap.progress(tap.previewTime(50,true,60))*658>=4);
        assertEquals(194,tap.previewTime(194,true,60));
        assertEquals(330,tap.previewTime(330,true,60));
    }

    @Test public void reservedTickCanOnlyUseThePostClickPartOfItsLead() {
        var tap=SideTap.from(1477,454,60,718,888,1920,1200,50,50,1);
        for (long t=32;t<50;t++) {
            long sample=tap.previewTime(t,true,60);
            assertTrue(sample<=t+8 && sample<58);
            assertEquals(t>42,tap.progress(sample)>0);
            assertTrue(tap.progress(sample)<tap.progress(t+17) || sample<=50);
        }
        assertEquals(-1,tap.previewTime(-1,true,60));
        assertEquals(49,tap.previewTime(49,true,90));
    }

    @Test public void localLeadDoesNotSurviveOrOvertakeAHostFrame() {
        var tap=SideTap.from(1477,454,60,718,888,1920,1200,50,50,1);
        for (float hz:new float[]{59,59.94f,60,61}) {
            float previous=0;
            for (long time=50;time<=340;time++) {
                long sample=tap.previewTime(time,true,hz);
                assertTrue(time<=sample && sample<=time+8);
                float p=tap.progress(sample);
                assertTrue(p>=previous && p<=tap.progress(time+16));
                if (time>=194) assertEquals(tap.progress(time),p,0);
                previous=p;
            }
        }
    }

    @Test public void localLeadDoesNotAffectOtherRatesOrUnpairedTaps() {
        var tap=SideTap.from(1477,454,60,718,888,1920,1200,50,50,1);
        for (float hz:new float[]{0,30,58,62,90,120,Float.NaN})
            assertEquals(81,tap.previewTime(81,true,hz));
        assertEquals(81,tap.previewTime(81,false,60));
        for (float speed:new float[]{.5f,2}) {
            var scaled=SideTap.from(1477,454,60,718,888,1920,1200,50,50,speed);
            assertEquals(81,scaled.previewTime(81,true,60));
        }
    }

    @Test public void bothHostsUseAbsoluteTimeEvenAcrossMissedPulses() {
        for (float scale:new float[]{.5f,1,1.5f,2,10}) {
            SideTap preview=SideTap.from(1477,454,60,718,888,1920,1200,50,50,scale);
            for (int join:new int[]{1,70,100,157,211,240}) {
                SideTap host=SideTap.from(1477,454,60,718,888,1920,1200,50,50+join,scale);
                float prev=preview.progress(50+join);
                for (int ms=join;ms<=300*scale+join;ms+=13) {
                    float p=host.progress(50+ms);
                    assertEquals(preview.progress(50+ms),p,0);
                    assertTrue(p>=prev && p<=1);
                    prev=p;
                }
                assertEquals(1,prev,0);
            }
        }
    }

    @Test public void normalizedStepHasOnePeakAndNoReversalAtDisplayRates() {
        SideTap tap=SideTap.from(1477,454,60,718,888,1920,1200,0,0,1);
        for (int period:new int[]{1,7,8,11,17}) {
            float previous=0;
            boolean braking=false;
            for (int ms=period;ms<=SideTap.MS+period;ms+=period) {
                float delta=tap.progress(ms)-tap.progress(ms-period);
                assertTrue(delta>=0 && delta<=period*.0064f);
                if (delta<previous) braking=true;
                if (braking) assertTrue(delta<=previous);
                previous=delta;
            }
            assertTrue(braking);
        }
    }

    @Test public void launcherJoinsCurrentFrameNotTheBeginning() {
        for (float speed:new float[]{.5f,1,2}) {
            SideTap first=SideTap.from(1477,454,60,718,888,1920,1200,100,100,speed);
            SideTap second=SideTap.from(1477,454,60,718,888,1920,1200,100,210,speed);
            assertEquals(0,first.progress(90),0);
            assertTrue(second.progress(210)>0);
            for(int ms=210;ms<=700;ms++) {
                assertEquals(first.progress(ms),second.progress(ms),0);
                assertTrue(first.progress(ms)>=first.progress(ms-1));
                assertTrue(second.remaining(ms)>=100);
            }
            assertEquals(1,second.progress(700),0);
        }
    }
    @Test public void invalidGeometryStaleTimeAndDisabledMotionAreRejected() {
        assertNull(SideTap.from(15,454,60,718,888,1920,1200,100,200,1));
        assertNull(SideTap.from(1477,1180,60,718,888,1920,1200,100,200,1));
        assertNull(SideTap.from(1477,454,0,718,888,1920,1200,100,200,1));
        assertNull(SideTap.from(1477,454,60,718,888,1920,1200,100,341,1));
        assertNull(SideTap.from(1477,454,60,718,888,1920,1200,100,99,1));
        assertNull(SideTap.from(1477,454,60,718,888,1920,1200,100,200,0));
        assertNull(SideTap.from(1477,454,60,718,888,1920,1200,100,200,Float.NaN));
    }
}
