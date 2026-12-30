package dev.e7g.padflow;

import org.junit.Test;
import static org.junit.Assert.*;

public class EntryPolicyTest {
    @Test public void headerPassIsBoundedOrderedAndContextLocal() {
        String ctx=new String("shade");
        var pass=new EntryPolicy.HeaderPass<String,Integer>(ctx);
        assertFalse(pass.offer(new String("shade"),99));
        for(int i=0;i<8;i++) assertTrue(pass.offer(ctx,i));
        assertFalse(pass.offer(ctx,8));
        int[] reads={0};
        assertEquals(8,pass.size());
        for(int i=0;i<8;i++) {
            assertEquals(i,pass.row(i).intValue());
            assertTrue(pass.display(ctx,c->++reads[0]==1));
        }
        assertFalse(pass.display(new String("shade"),c->true));
        assertEquals(1,reads[0]);
    }

    @Test public void lockDecisionsDoNotCrossDispatchesOrAuthorizeOtherRows() {
        Object ctx=new Object();
        var first=new EntryPolicy.HeaderPass<Object,Integer>(ctx);
        assertTrue(first.offer(ctx,1));
        boolean shown=first.display(ctx,c->true);
        assertTrue(shown);
        assertFalse(first.offer(ctx,2));
        assertFalse(EntryPolicy.notification(true,10101,10102,true,false,false,ctx,first,c->shown));
        assertFalse(EntryPolicy.notification(true,10101,10101,true,false,true,ctx,first,c->shown));
        var locked=new EntryPolicy.HeaderPass<Object,Integer>(ctx);
        assertFalse(locked.display(ctx,c->false));
        assertFalse(locked.display(ctx,c->{throw new AssertionError();}));
        assertTrue(new EntryPolicy.HeaderPass<Object,Integer>(ctx).display(ctx,c->true));
    }

    @Test public void notificationKeyAloneCannotAuthorizeAnotherIntent() {
        Object a=new Object();
        assertTrue(EntryPolicy.RowTap.matches("a",5,a,new String("a"),5,a));
        assertFalse(EntryPolicy.RowTap.matches("a",5,a,"a",5,new Object()));
        assertFalse(EntryPolicy.RowTap.matches("a",5,a,"a",5,null));
        assertFalse(EntryPolicy.RowTap.matches("a",5,null,"a",5,null));
    }

    @Test public void sameKeyAndActionDoNotCarryOverToARepost() {
        Object a=new Object();
        long post=1L<<40;
        assertFalse(EntryPolicy.RowTap.matches("a",post,a,"a",post+1,a));
        assertFalse(EntryPolicy.RowTap.matches("a",post,a,"a",0,a));
        assertTrue(EntryPolicy.RowTap.matches("a",post,a,"a",post,a));
    }

    @Test public void invalidRowsSkipLockChecksAndClickNeverInheritsDisplayDecision() {
        Object ctx=new Object();
        var pass=new EntryPolicy.HeaderPass<Object,Integer>(ctx);
        int[] reads={0};
        java.util.function.Predicate<Object> check=c->++reads[0]==1;
        assertFalse(EntryPolicy.notification(true,1,2,true,false,false,ctx,pass,check));
        assertFalse(EntryPolicy.notification(true,1,1,false,false,false,ctx,null,check));
        assertFalse(EntryPolicy.notification(true,1,1,true,false,true,ctx,pass,check));
        assertEquals(0,reads[0]);
        assertTrue(EntryPolicy.notification(true,1,1,true,false,false,ctx,pass,check));
        assertTrue(EntryPolicy.notification(true,1,1,true,false,false,ctx,pass,check));
        assertFalse(EntryPolicy.notification(true,1,1,true,false,false,ctx,null,check));
        assertEquals(2,reads[0]);
    }

    @Test public void sharedActionCannotAuthorizeAnotherRow() {
        Object a=new Object();
        assertFalse(EntryPolicy.RowTap.matches("a",5,a,"b",5,a));
        assertFalse(EntryPolicy.RowTap.matches("a",5,a,null,5,a));
        assertFalse(EntryPolicy.RowTap.matches(null,5,a,null,5,a));
    }

    @Test public void debounceStaysLocalAndNeverDisablesRetainedItem() {
        EntryPolicy.RowTap first=new EntryPolicy.RowTap(),second=new EntryPolicy.RowTap();
        assertTrue(first.take(0));
        assertTrue(second.take(1));
        assertFalse(first.take(499));
        assertTrue(first.take(500));
        assertFalse(first.take(500));
        assertTrue(first.take(1600));
    }

    @Test public void caughtPromptContinuesEvenAfterThePlateHasFaded() {
        float limit=EntryPolicy.pullLimit(true,1.75f);
        for (int ms=0;ms<EntryPolicy.Rebound.DURATION;ms++) {
            float last=EntryPolicy.promptAlpha(68,limit)*EntryPolicy.Rebound.opacity(ms);
            assertEquals(last,EntryPolicy.Rebound.prompt(last,0,limit,14),0);
            assertEquals(0,EntryPolicy.Rebound.prompt(last,-14,limit,14),0);
            assertEquals(last*.5f,EntryPolicy.Rebound.prompt(last,-7,limit,14),.00001f);
        }
        assertEquals(.65f,EntryPolicy.promptAlpha(0,limit),0);
        assertTrue(EntryPolicy.Rebound.prompt(0,1,limit,14)<.02f);
        assertEquals(EntryPolicy.promptAlpha(42,limit),EntryPolicy.Rebound.prompt(0,42,limit,14),.00001f);
    }

    @Test public void resumedPromptIsBoundedAndDoesNotDimAsTravelIncreases() {
        for (float limit:new float[]{30,50,87.5f,105,180})
            for (float start:new float[]{0,.02f,.64f,.65f,.9f,1}) {
                float previous=0;
                for (int i=-56;i<=4*limit+1;i++) {
                    float next=EntryPolicy.Rebound.prompt(start,i*.25f,limit,14);
                    assertTrue(next>=previous && next<=1);
                    previous=next;
                }
                assertEquals(1,previous,0);
            }
    }

    @Test public void missingPromptHistoryUsesTheUsualTreatment() {
        for (float last:new float[]{-1,1.01f,Float.NaN,Float.POSITIVE_INFINITY})
            assertEquals(EntryPolicy.promptAlpha(7,105),EntryPolicy.Rebound.prompt(last,7,105,14),0);
        assertEquals(EntryPolicy.promptAlpha(7,105),EntryPolicy.Rebound.prompt(0,7,105,0),0);
    }

    @Test public void catchingAReboundStartsAtTheCurrentDrawing() {
        for (int ms:new int[]{0,16,48,100,159,250,282}) {
            float shift=30*EntryPolicy.Rebound.position(ms);
            float fade=.7f*EntryPolicy.Rebound.opacity(ms);
            assertEquals(shift,EntryPolicy.Rebound.caught(0,shift,42,0,14),0);
            assertEquals(fade,EntryPolicy.Rebound.caught(0,fade,1,0,14),0);
        }
    }

    @Test public void caughtVisualJoinsTheNormalCurveWithoutCrossingItsLimit() {
        for (boolean wide:new boolean[]{true,false}) {
            float limit=EntryPolicy.pullLimit(wide,1.75f);
            int w=wide ? 1920 : 1200,h=wide ? 1200 : 1920;
            float cap=EntryPolicy.bannerShift(limit,limit,w,h);
            for (float start:new float[]{.25f,cap/2,cap-.1f,cap}) {
                float prev=0;
                for (int px=-14;px<=limit+1;px++) {
                    float base=EntryPolicy.bannerShift(px,limit,w,h);
                    float next=EntryPolicy.Rebound.caught(base,start,cap,px,14);
                    assertTrue(next>=base && next>=prev-.00001f && next<=cap);
                    if (px>=limit) assertEquals(base,next,0);
                    prev=next;
                }
            }
        }
    }

    @Test public void reversingTheNewPullErasesBothResiduals() {
        assertEquals(9,EntryPolicy.Rebound.caught(0,18,42,-7,14),0);
        assertEquals(.2f,EntryPolicy.Rebound.caught(0,.4f,1,-7,14),0);
        for (int px:new int[]{-14,-20}) {
            assertEquals(0,EntryPolicy.Rebound.caught(0,18,42,px,14),0);
            assertEquals(0,EntryPolicy.Rebound.caught(0,.4f,1,px,14),0);
        }
    }

    @Test public void catchingCannotBorrowTravelToQualifyAFling() {
        float cap=EntryPolicy.bannerShift(88,88,1920,1200);
        float small=EntryPolicy.bannerShift(5,88,1920,1200);
        assertTrue(EntryPolicy.bannerGrowth(EntryPolicy.Rebound.caught(small,30,cap,5,14))>15*1.75f);
        assertFalse(EntryPolicy.pullLaunch(5,2000,1.75f,true,1920,1200));
        assertFalse(EntryPolicy.pullLaunch(70,0,1.75f,true,1920,1200));
        assertTrue(EntryPolicy.pullLaunch(88,0,1.75f,true,1920,1200));
    }

    @Test public void ordinaryPullDoesNotChangeWhenCarryIsMissing() {
        for (float bad:new float[]{0,-2,Float.NaN,Float.POSITIVE_INFINITY})
            assertEquals(11,EntryPolicy.Rebound.caught(11,bad,42,23,14),0);
        assertEquals(11,EntryPolicy.Rebound.caught(11,23,42,23,0),0);
    }

    @Test public void cancellingBannerRestoresContentBeforeGeometryFinishes() {
        assertEquals(1,EntryPolicy.Rebound.position(0),0);
        assertEquals(1,EntryPolicy.Rebound.opacity(0),0);
        assertEquals(.799946,EntryPolicy.Rebound.position(50),.00001);
        assertEquals(.5,EntryPolicy.Rebound.opacity(50),.00001);
        assertEquals(.480938,EntryPolicy.Rebound.position(100),.00001);
        assertEquals(.133975,EntryPolicy.Rebound.opacity(100),.00001);
        assertEquals(.234334,EntryPolicy.Rebound.position(150),.00001);
        assertEquals(0,EntryPolicy.Rebound.opacity(150),0);
    }

    @Test public void cancellingBannerNeverCrossesAboveSource() {
        for (int hz:new int[]{30,60,90,120,144}) {
            float last=1,alpha=1;
            for (int frame=1;frame<=hz;frame++) {
                float ms=frame*1000f/hz;
                float next=EntryPolicy.Rebound.position(ms);
                float fade=EntryPolicy.Rebound.opacity(ms);
                assertTrue(next>=0 && next<=last);
                assertTrue(fade>=0 && fade<=alpha);
                last=next; alpha=fade;
            }
            assertEquals(0,last,0);
            assertEquals(0,alpha,0);
        }
        assertTrue(EntryPolicy.Rebound.position(281)>0);
        assertEquals(0,EntryPolicy.Rebound.position(282),0);
        assertEquals(0,EntryPolicy.Rebound.position(Float.NaN),0);
        assertEquals(0,EntryPolicy.Rebound.opacity(Float.NaN),0);
    }

    @Test public void cancellationHonorsSystemSpeedAndDoesNotRepeatZero() {
        assertEquals(16,EntryPolicy.Rebound.elapsed(0,16,true),0);
        assertEquals(0,EntryPolicy.Rebound.elapsed(0,16,false),0);
        assertEquals(141,EntryPolicy.Rebound.elapsed(.5f,225,false),0);
        assertEquals(141,EntryPolicy.Rebound.elapsed(.5f,120,true),0);
        assertEquals(282,EntryPolicy.Rebound.elapsed(.8f,350,true),0);
    }

    @Test public void missingMoveCanAbsorbASingleLatePulseOnlyForStraightPulls() {
        assertTrue(EntryPolicy.twoPoint(0,71,14,1.75f,85,true));
        assertTrue(EntryPolicy.twoPoint(17,71,14,1.75f,88,true));
        assertFalse(EntryPolicy.twoPoint(18,71,14,1.75f,85,true));
        assertFalse(EntryPolicy.twoPoint(-18,71,14,1.75f,85,true));
        assertFalse(EntryPolicy.twoPoint(0,71,14,1.75f,89,true));
        assertFalse(EntryPolicy.twoPoint(0,70,14,1.75f,85,true));
        assertFalse(EntryPolicy.twoPoint(0,71,14,1.75f,85,false));
        assertFalse(EntryPolicy.twoPoint(0,200,14,1.75f,97,true));
        assertFalse(EntryPolicy.twoPoint(0,Float.NaN,14,1.75f,85,true));
        for(int ms=0;ms<500;ms++) {
            assertFalse(EntryPolicy.twoPoint(1,14,14,1.75f,ms,true));
            assertFalse(EntryPolicy.twoPoint(0,-150,14,1.75f,ms,true));
            assertEquals(EntryPolicy.releaseOnly(5,71,14,1.75f,ms),
                    EntryPolicy.twoPoint(5,71,14,1.75f,ms,false));
        }
    }

    @Test public void acceleratingOneMoveCanUseTheWholeStrokeClock() {
        for (float tracked:new float[]{0,765,1000}) {
            assertTrue(EntryPolicy.lateAcceleration(tracked,88,0,88,14,1.75f,64,0,26,34));
            assertTrue(EntryPolicy.pullLaunch(74,1000f*88/64,1.75f,true,1920,1200));
        }
        for (float tracked:new float[]{-1,1001,Float.NaN,Float.POSITIVE_INFINITY})
            assertFalse(EntryPolicy.lateAcceleration(tracked,88,0,88,14,1.75f,64,0,26,34));
        assertFalse(EntryPolicy.lateAcceleration(0,89,0,88,14,1.75f,64,0,26,34));
        assertFalse(EntryPolicy.lateAcceleration(0,88,0,88,14,1.75f,64,0,89,34));
    }

    @Test public void oneMoveRejectsTurnsSlopAndCoasting() {
        assertFalse(EntryPolicy.lateAcceleration(765,88,0,88,14,1.75f,64,13,26,34));
        assertFalse(EntryPolicy.lateAcceleration(765,88,31,88,14,1.75f,64,0,26,34));
        for (float y:new float[]{Float.NaN,14,48,58,74})
            assertFalse(EntryPolicy.lateAcceleration(765,88,0,88,14,1.75f,64,0,y,34));
        assertFalse(EntryPolicy.lateAcceleration(0,65,0,65,14,1.75f,190,0,63,34));
        assertFalse(EntryPolicy.lateAcceleration(0,71,0,71,14,1.75f,71,0,26,34));
    }

    @Test public void oneMoveRequiresTwoDistinctRecentIntervals() {
        for (int at=-1;at<=65;at++)
            assertEquals(at>=24 && at<=56,
                    EntryPolicy.lateAcceleration(0,88,0,88,14,1.75f,64,0,26,at));
        assertFalse(EntryPolicy.lateAcceleration(0,88,0,88,14,1.75f,32,0,15,7));
        assertTrue(EntryPolicy.lateAcceleration(0,88,0,88,14,1.75f,32,0,15,8));
    }

    @Test public void staleDownwardSpeedCannotLaunchAfterPullback() {
        float release=EntryPolicy.releaseVelocity(1540,88,65,14);
        assertEquals(0,release,0);
        assertFalse(EntryPolicy.pullLaunch(51,release,1.75f,true,1920,1200));
        float jitter=EntryPolicy.releaseVelocity(1540,79,65,14);
        assertTrue(EntryPolicy.pullLaunch(51,jitter,1.75f,true,1920,1200));
        assertEquals(0,EntryPolicy.releaseVelocity(1540,Float.NaN,65,14),0);
        assertEquals(0,EntryPolicy.releaseVelocity(1540,65,65,0),0);
        assertTrue(EntryPolicy.pullLaunch(88,release,1.75f,true,1920,1200));
    }

    @Test public void preparingAnIconNeverQualifiesAsLaunching() {
        assertFalse(EntryPolicy.stageIcon(.59f,true,false));
        assertTrue(EntryPolicy.stageIcon(.6f,true,false));
        assertFalse(EntryPolicy.pullLaunch(.6f*EntryPolicy.pullLimit(true,1.75f),0,1.75f,true,1920,1200));
        assertFalse(EntryPolicy.stageIcon(.9f,false,false));
        assertFalse(EntryPolicy.stageIcon(1,true,true));
        assertFalse(EntryPolicy.stageIcon(Float.NaN,true,false));
    }

    @Test public void preparedIconCanJoinOnFirstAdvancingPulseWithoutGrowing() {
        assertFalse(EntryPolicy.transfer(0,1,1,true));
        for (int hz:new int[]{60,90,120,144}) {
            float phase=1000f/(hz*EntryPolicy.Reveal.TRAVEL);
            assertTrue(EntryPolicy.transfer(phase,1,1,true));
            assertFalse(EntryPolicy.transfer(phase,1,.99f,true));
        }
        assertFalse(EntryPolicy.iconFits(640,119,84));
        assertFalse(EntryPolicy.iconFits(119,640,84));
        assertTrue(EntryPolicy.iconFits(640,120,84));
        assertFalse(EntryPolicy.iconFits(Float.NaN,120,84));
        assertFalse(EntryPolicy.iconFits(640,120,0));
    }

    @Test public void takeoverNeedsASolidIconAndAnEarlyMatchingClock() {
        assertTrue(EntryPolicy.transfer(.1f,.67f,1,true));
        assertFalse(EntryPolicy.transfer(.1f,.67f,.99f,true));
        assertFalse(EntryPolicy.transfer(.1f,.67f,1,false));
        assertFalse(EntryPolicy.transfer(.56f,1,1,true));
        assertFalse(EntryPolicy.transfer(.15f,.1f,1,true));
        assertFalse(EntryPolicy.transfer(Float.NaN,1,1,true));
        assertEquals(40,EntryPolicy.surfaceTime(40,50000000,49000000),0);
        assertEquals(56.5,EntryPolicy.surfaceTime(40,50000000,66500000),.001);
    }

    @Test public void compositorSamplesDoNotStartOrShortenTheFade() {
        EntryPolicy.Reveal reveal=new EntryPolicy.Reveal();
        assertEquals(1,reveal.sample(320),0);
        assertFalse(reveal.joined);
        reveal.phase(120,true);
        assertTrue(reveal.joined);
        for(int ms=120;ms<=316;ms++)
            assertEquals(reveal.phase(ms,true),reveal.sample(ms),0);
        assertEquals(.7f,reveal.sample(194),.0001f);
        assertEquals(1,reveal.sample(244),0);
    }

    @Test public void coverStepPreservesNormalFramesAndLanding() {
        for (int hz:new int[]{60,90,120,144}) {
            float p=0;
            for (int i=0;i<=hz;i++) {
                float phase=Math.min(1,i*1000f/hz/EntryPolicy.Reveal.TRAVEL);
                p=EntryPolicy.coverStep(p,phase);
                assertEquals(1-EntryPolicy.pullReturn(phase),p,.00001f);
            }
            assertEquals(1,p,0);
        }
    }
    @Test public void coverStepLimitsEarlyHitchAndRepaysBeforeFade() {
        for (int gap:new int[]{33,50,85,139}) {
            float shown=0;
            for (int ms=gap;ms<265;ms+=16) {
                float phase=Math.min(1,ms/244f),ideal=1-EntryPolicy.pullReturn(phase);
                float next=EntryPolicy.coverStep(shown,phase);
                assertTrue(next>=shown && next<=ideal && ideal-next<=.16001f);
                if (ms==gap && gap==33) assertEquals(.235f,next,.00001f);
                if (ms>=144) assertEquals(ideal,next,.00001f);
                shown=next;
            }
            assertEquals(1,shown,0);
        }
    }

    @Test public void promptFitsWithoutEnlargingSmallFonts() {
        for (float d:new float[]{1,1.75f,2,3}) {
            assertEquals(13*d,EntryPolicy.promptSize(13*d,78*d,90*d),.001);
            assertEquals(15*d,EntryPolicy.promptSize(26*d,156*d,90*d),.001);
        }
        assertEquals(0,EntryPolicy.promptSize(26,0,90),0);
        assertEquals(0,EntryPolicy.promptSize(26,Float.NaN,90),0);
    }

    @Test public void promptTracksBothDirectionsAndFadesWithTheBottomEdge() {
        for (float limit:new float[]{87.5f,105}) {
            assertEquals(.65f,EntryPolicy.promptAlpha(-1,limit),0);
            assertEquals(.825f,EntryPolicy.promptAlpha(limit/2,limit),.001);
            assertEquals(1,EntryPolicy.promptAlpha(limit+1,limit),0);
            float alpha=EntryPolicy.promptAlpha(55,limit);
            float shift=EntryPolicy.bannerShift(55,limit,1920,1200);
            for (int i=0;i<=30;i++) {
                float remaining=EntryPolicy.pullReturn(i/30f);
                assertEquals(EntryPolicy.bannerBottom(shift)*remaining,
                        EntryPolicy.bannerBottom(shift*remaining),.001);
                assertTrue(alpha*remaining>=0 && alpha*remaining<=alpha);
                if (i==30) assertEquals(0,alpha*remaining,0);
            }
        }
    }

    @Test public void travelAndIconNeverWaitForTheOpacityHandoff() {
        for (int ack=0;ack<=330;ack++) {
            EntryPolicy.Reveal clock=new EntryPolicy.Reveal();
            float previous=0;
            int fade=Math.max(144,Math.min(216,ack));
            for (int ms=0;ms<=320;ms++) {
                float t=clock.phase(ms,ms>=ack);
                assertTrue(t>=previous && t<=1);
                if (ms<=97) assertEquals(ms/244f,t,.0001f);
                if (ms>=98 && ms<=fade) assertEquals(1,EntryPolicy.coverAlpha(.1f,t),.0001f);
                if (ms==fade+50) assertEquals(.5f,EntryPolicy.coverAlpha(.1f,t),.0001f);
                assertEquals(ms>=fade+100,t==1);
                previous=t;
            }
            assertEquals(ack<=216,clock.joined);
        }
    }

    @Test public void missingAndLateTransactionsCannotRestartTheFade() {
        EntryPolicy.Reveal r=new EntryPolicy.Reveal();
        assertEquals(.4f,r.phase(160,false),0);
        assertEquals(.46f,r.phase(226,false),.0001f);
        assertEquals(.7f,r.phase(266,true),.0001f);
        assertEquals(1,r.phase(316,true),0);
        assertFalse(r.joined);
    }

    @Test public void coverKeepsItsHostThroughExpansionAfterEarlyDelivery() {
        EntryPolicy.Exit exit=new EntryPolicy.Exit();
        exit.confirm();
        assertFalse(exit.take(Float.NaN));
        assertFalse(exit.take(0));
        assertFalse(exit.take(.78f));
        assertFalse(exit.take(.88f));
        assertTrue(exit.take(.89f));
        assertTrue(EntryPolicy.coverAlpha(1,.89f)<.1f);
        exit.confirm();
        assertFalse(exit.take(1));
    }

    @Test public void onlyAnActualPeerMoveCanAdvanceTheCoverExit() {
        for (int ack:new int[]{0,85,100,114,143,144,180,217,321}) {
            EntryPolicy.Reveal normal=new EntryPolicy.Reveal(),pair=new EntryPolicy.Reveal();
            float last=0;
            int start=Math.max(100,Math.min(ack,216));
            int end=start+(ack<=216 ? 112 : 100);
            for (int ms=0;ms<=330;ms++) {
                float old=normal.phase(ms,ms>=ack);
                float phase=pair.phase(ms,ms>=ack,true);
                assertEquals(phase,pair.sample(ms),0);
                float travel=pair.travel(ms);
                if (ms<=start || ack>216) {
                    assertEquals(old,phase,0);
                    assertEquals(normal.travel(ms),travel,0);
                }
                assertTrue(travel>=last && travel-last<.0091f);
                // Position, not the warped clock, controls the visual step.
                assertTrue(EntryPolicy.pullReturn(last)-EntryPolicy.pullReturn(travel)<.013f);
                assertEquals(ms>=end,phase==1);
                if (ms>=end) assertEquals(1,travel,0);
                last=travel;
            }
        }
    }

    @Test public void earlyFadeCannotJumpAtTheJoinOrRestartOnDuplicateSignals() {
        EntryPolicy.Reveal pair=new EntryPolicy.Reveal();
        assertEquals(.4f,pair.phase(98,false,true),0);
        assertEquals(.4f,pair.phase(100,true,true),0);
        float before=pair.travel(100)-pair.travel(99.99f);
        assertEquals(before,pair.travel(100.01f)-pair.travel(100),.000001f);
        assertEquals(.7f,pair.phase(156,true,false),.0001f);
        assertEquals(1,pair.phase(212,false,false),0);
        assertEquals(1,pair.travel(212),0);
    }

    @Test public void linkedExitStillRequiresDeliveryAndKeepsTheLastVisibleStepSmall() {
        for (int hz:new int[]{60,90,120,144}) {
            EntryPolicy.Reveal pair=new EntryPolicy.Reveal();
            EntryPolicy.Exit exit=new EntryPolicy.Exit(),missing=new EntryPolicy.Exit();
            exit.confirm();
            boolean done=false;
            for (int i=0;i<hz;i++) {
                float ms=i*1000f/hz;
                float phase=pair.phase(ms,ms>=80,true);
                assertFalse(missing.take(phase));
                if (exit.take(phase)) {
                    assertFalse(done);
                    assertTrue(ms>=191 && ms<=208);
                    assertTrue(EntryPolicy.pullReturn(pair.travel(ms))<.001f);
                    assertTrue(EntryPolicy.coverAlpha(1,phase,pair)<.02f);
                    done=true;
                }
            }
            assertTrue(done);
        }
    }

    @Test public void committedCoverIsFaintTwoFramesBeforeRemoval() {
        for (int commit:new int[]{0,144,166,199,216}) {
            EntryPolicy.Reveal clock=new EntryPolicy.Reveal();
            int start=Math.max(144,commit);
            float last=1;
            for (int ms=0;ms<=start+100;ms++) {
                float phase=clock.phase(ms,ms>=commit);
                float a=EntryPolicy.coverAlpha(1,phase,clock);
                assertEquals(a,EntryPolicy.coverAlpha(1,clock.sample(ms),clock),0);
                assertTrue(a>=0 && a<=last && last-a<.021f);
                if (ms<=start) assertEquals(1,a,0);
                if (ms>=start+66) assertTrue(a<.1f);
                last=a;
            }
            assertEquals(0,last,0);
        }
    }

    @Test public void lateOrMissingCommitKeepsTheFullOriginalFade() {
        EntryPolicy.Reveal clock=new EntryPolicy.Reveal();
        for (int ms=0;ms<=320;ms++) {
            float f=clock.phase(ms,ms>=217);
            assertEquals(EntryPolicy.coverAlpha(.32f,f),EntryPolicy.coverAlpha(.32f,f,clock),0);
        }
        assertEquals(.5f,EntryPolicy.coverAlpha(1,.7f,clock),.0001f);
    }

    @Test public void ordinaryDeliveryWaitsForTheLastTenthOfOpacity() {
        for (int hz:new int[]{60,90,120,144}) {
            EntryPolicy.Exit exit=new EntryPolicy.Exit();
            exit.confirm();
            EntryPolicy.Reveal reveal=new EntryPolicy.Reveal();
            boolean ended=false;
            for (int i=0;i<hz;i++) {
                float ms=1000f*i/hz;
                float phase=reveal.phase(ms,ms>=90);
                if (exit.take(phase)) {
                    assertFalse(ended);
                    assertTrue(EntryPolicy.coverAlpha(1,phase)<.1f);
                    assertTrue(ms<=EntryPolicy.Reveal.TRAVEL+1000f/hz);
                    ended=true;
                }
            }
            assertTrue(ended);
        }
    }

    @Test public void coverCannotEndTheBannerWithoutDelivery() {
        EntryPolicy.Exit exit=new EntryPolicy.Exit();
        assertFalse(exit.take(.85f));
        assertFalse(exit.take(1));
        exit.confirm();
        assertFalse(exit.take(1.01f));
        assertTrue(exit.take(1));
    }

    @Test public void movingPeerStillCoversTheFirstFiveDisplayIntervalsAfterCommit() {
        for (int ack=100;ack<=216;ack++) {
            EntryPolicy.Reveal r=new EntryPolicy.Reveal();
            r.phase(ack,true,true);
            EntryPolicy.Exit exit=new EntryPolicy.Exit();
            exit.confirm();
            assertFalse(exit.take(r.sample(ack+50)));
            assertTrue(EntryPolicy.coverAlpha(1,r.sample(ack+50),r)>.1f);
            assertFalse(exit.take(r.sample(ack+67)));
            assertFalse(exit.take(r.sample(ack+84)));
            assertTrue(exit.take(r.sample(ack+92)));
            assertTrue(EntryPolicy.coverAlpha(1,r.sample(ack+92),r)<.02f);
        }
    }

    @Test public void onlyConfirmedPairCanUseTheExtraInterval() {
        for (int f=0;f<8;f++) {
            EntryPolicy.Reveal r=new EntryPolicy.Reveal();
            r.phase((f&4)==0 ? 216 : 217,(f&1)!=0,(f&2)!=0);
            assertEquals("flags="+f,f!=3,r.phase(316,true,true)==1);
            assertEquals(1,r.phase(EntryPolicy.Reveal.DEADLINE,true,true),0);
        }
    }

    @Test public void listenerCleanupOnlyOnFreshHiddenRootLayout() {
        for (long age:new long[]{-1,0,16,119,120,250})
            for (int mask=0;mask<32;mask++)
                assertEquals(age>=0 && age<120 && mask==15,EntryPolicy.lastLayout(age,
                        (mask&1)!=0,(mask&2)!=0,(mask&4)!=0,(mask&8)!=0,(mask&16)!=0));
    }

    @Test public void onlyACollapsedLastUnpinCanNeedAFreshHostRead() {
        for (int flags=0;flags<16;flags++)
            assertEquals("flags="+flags,flags==10,EntryPolicy.staleUnpin(
                    (flags&1)!=0,(flags&2)!=0,(flags&4)!=0,(flags&8)!=0));
    }

    @Test public void onlyTheCoveredSynchronousExitCanSkipItsSecondAnimation() {
        for (int f=0;f<128;f++)
            assertEquals("flags="+f,f==94,EntryPolicy.coverOwnsExit(
                    (f&1)!=0,(f&2)!=0,(f&4)!=0,(f&8)!=0,(f&16)!=0,(f&32)!=0,(f&64)!=0));
    }

    @Test public void upAsFirstDisplacedSampleNeedsAnUnambiguousFling() {
        assertTrue(EntryPolicy.releaseOnly(0,71,14,1.75f,42));
        assertTrue(EntryPolicy.releaseOnly(35,71,14,1.75f,56));
        assertFalse(EntryPolicy.releaseOnly(36,71,14,1.75f,42));
        assertFalse(EntryPolicy.releaseOnly(-36,71,14,1.75f,42));
        assertFalse(EntryPolicy.releaseOnly(0,71,14,1.75f,71));
        assertFalse(EntryPolicy.releaseOnly(0,66,14,1.75f,42));
        assertFalse(EntryPolicy.releaseOnly(0,-71,14,1.75f,42));
    }

    @Test public void firstFlingMeasuresTheWholeDownToUpInterval() {
        // No MOVE outside slop: 71 px in 68 ms. The 14 px dead zone
        // must not turn 1044 px/s into 838 px/s.
        for (int ms=16;ms<=80;ms++)
            assertEquals(ms<71,EntryPolicy.releaseOnly(0,71,14,1.75f,ms));
        assertFalse(EntryPolicy.releaseOnly(0,71,19,1.75f,68));
        assertFalse(EntryPolicy.releaseOnly(36,71,14,1.75f,68));
    }

    @Test public void cardGrowsFromTheTranslatedTopAndReturnsWithoutDrifting() {
        for(int h:new int[]{1200,1920}) {
            float prev=Float.MAX_VALUE;
            for (int i=105;i>=0;i--) {
                float shift=EntryPolicy.bannerShift(i,105,1920,h);
                float bottom=EntryPolicy.bannerBottom(shift);
                assertEquals(EntryPolicy.pullOffset(i,h),bottom-shift,.001f);
                assertEquals(EntryPolicy.bannerGrowth(shift),bottom-shift,.001f);
                assertTrue(bottom<=prev && bottom<=1.5f*i+.001f);
                prev=bottom;
            }
            assertEquals(0,prev,0);
        }
    }

    @Test public void flingThresholdUsesResistedHeightRatherThanFingerTravel() {
        assertFalse(EntryPolicy.pullLaunch(26.6f,1100,1.75f,true,1920,1200));
        assertTrue(EntryPolicy.pullLaunch(27,1100,1.75f,true,1920,1200));
        assertFalse(EntryPolicy.pullLaunch(27,1000,1.75f,true,1920,1200));
        assertFalse(EntryPolicy.pullLaunch(88,0,1.75f,true,1920,0));
        assertTrue(EntryPolicy.pullLaunch(88,0,1.75f,true,1920,1200));
    }

    @Test public void releaseFallbackCannotPromoteTapsStaleOrInvalidSamples() {
        for(int ms=0;ms<500;ms++)
            assertFalse(EntryPolicy.releaseOnly(1,14,14,1.75f,ms));
        for(int ms:new int[]{-1,0,15,81,500})
            assertFalse(EntryPolicy.releaseOnly(0,200,14,1.75f,ms));
        assertFalse(EntryPolicy.releaseOnly(0,100,0,1.75f,42));
        assertFalse(EntryPolicy.releaseOnly(0,100,14,0,42));
        assertFalse(EntryPolicy.releaseOnly(Float.NaN,100,14,1.75f,42));
        assertFalse(EntryPolicy.releaseOnly(0,Float.POSITIVE_INFINITY,14,1.75f,42));
    }

    @Test public void noPlaceholderNeedsNoBlend() {
        var f=new EntryPolicy.IconFade();
        f.arrive(false);
        assertFalse(f.blending());
        assertEquals(1,f.mix(),0);
    }

    @Test public void dragBlendCarriesOnlyVisibleTimeAcrossReboundAndRelease() {
        var f=new EntryPolicy.IconFade();
        f.arrive(true);
        f.drag(100,1);
        assertEquals(0,f.mix(),0);
        f.drag(124,1);
        float shown=f.mix();
        assertTrue(shown>.48f && shown<.51f);
        f.pause();
        f.drag(900,1);
        f.advance(0);
        assertEquals(shown,f.mix(),0);
        f.advance(25);
        assertEquals(1,f.mix(),0);
    }

    @Test public void artworkNeverRewindsOrReadmitsWhenPlacementArrives() {
        for (int delay:new int[]{64,96}) {
            var f=new EntryPolicy.IconFade();
            f.advance(delay-24);
            assertTrue(f.accepts());
            f.arrive(true);
            f.advance(delay);
            float shown=f.mix();
            assertTrue(shown>0 && shown<1);
            f.advance(0);
            assertEquals(shown,f.mix(),0);
            f.advance(delay+25);
            assertEquals(1,f.mix(),0);
            f.advance(100);
            f.advance(Float.NaN);
            f.advance(0);
            assertFalse(f.accepts());
            assertEquals(1,f.mix(),0);
        }
    }

    @Test public void heldIconHonorsAnimationScaleAndStopsDrawing() {
        for (float scale:new float[]{.5f,1,2}) {
            var f=new EntryPolicy.IconFade();
            f.arrive(true);
            f.drag(10,scale);
            f.drag(10+(long)(48*scale),scale);
            assertTrue(f.mix()<1);
            f.drag(10+(long)(50*scale),scale);
            assertEquals(1,f.mix(),0);
        }
        var off=new EntryPolicy.IconFade();
        off.arrive(true);
        off.drag(10,0);
        assertEquals(1,off.mix(),0);
    }

    @Test public void lateIconIsRejectedAfterTheSolidPartOfTheFlight() {
        assertTrue(EntryPolicy.acceptIcon(0));
        assertTrue(EntryPolicy.acceptIcon(.4f));
        for (float invalid:new float[]{-.01f,.401f,1,Float.NaN,Float.POSITIVE_INFINITY}) {
            assertFalse(EntryPolicy.acceptIcon(invalid));
            assertEquals(0,EntryPolicy.iconMix(invalid,.6f),0);
        }
        assertEquals(0,EntryPolicy.iconMix(.2f,Float.NaN),0);
    }

    @Test public void lateIconFadesInOnceBeforeTheCoverDisappears() {
        for (float arrival:new float[]{0,.125f,.25f,.4f}) {
            assertEquals(0,EntryPolicy.iconMix(arrival,arrival),0);
            assertEquals(.5f,EntryPolicy.iconMix(arrival,arrival+.1f),.00001f);
            assertEquals(1,EntryPolicy.iconMix(arrival,.6f),.00001f);
            float last=0;
            for(int i=0;i<=244;i++) {
                float f=EntryPolicy.iconMix(arrival,i/244f);
                assertTrue(f>=last && f-last<.032f && f<=1);
                last=f;
            }
        }
    }

    @Test public void sidebarGrowsBeforeDropButCannotLaunchEarly() {
        for (int threshold:new int[]{64,112,176}) {
            float prev=0;
            for(int i=0;i<=threshold;i++) {
                float f=EntryPolicy.sideReveal(i,threshold);
                assertTrue(f>=prev && f<=1);
                if (i<=threshold/4) assertEquals(0,f,0);
                assertEquals(i==threshold,EntryPolicy.drop(i,threshold,400,420));
                prev=f;
            }
            assertEquals(1,prev,0);
            assertEquals(.5f,EntryPolicy.sideReveal(threshold*.625f,threshold),0);
            assertEquals(1,EntryPolicy.sideReveal(2*threshold,threshold),0);
        }
    }

    @Test public void sidebarReversesToZeroAndRejectsInvalidSamples() {
        float prev=1;
        for (int i=150;i>=0;i--) {
            float f=EntryPolicy.sideReveal(i,112);
            assertTrue(f<=prev && f>=0);
            prev=f;
        }
        assertEquals(0,prev,0);
        assertEquals(0,EntryPolicy.sideReveal(3,0),0);
        assertEquals(0,EntryPolicy.sideReveal(Float.NaN,2),0);
        assertEquals(0,EntryPolicy.sideReveal(Float.POSITIVE_INFINITY,2),0);
    }

    @Test public void newBannerTouchCancelsOnlyTheUnsentFallback() {
        var owner=new EntryPolicy.BannerSend();
        var superseded=owner.begin(10);
        var second=owner.begin(12);
        assertFalse(superseded.take(13));
        assertFalse(owner.finish(superseded,true,14));
        assertTrue(second.take(18));
        owner.cancel();
        assertFalse(owner.finish(second,true,19));
        var third=owner.begin(20);
        owner.cancel();
        assertFalse(third.take(21));
    }

    @Test public void bareBannerExitNeedsCurrentTimelyDeliveryAndRunsOnce() {
        var owner=new EntryPolicy.BannerSend();
        assertFalse(owner.finish(null,true,10));
        var first=owner.begin(40);
        assertTrue(first.take(45));
        var second=owner.begin(50);
        assertFalse(owner.finish(first,true,51));
        assertTrue(second.take(52));
        assertTrue(owner.finish(second,true,53));
        assertFalse(owner.finish(second,true,54));
        var failed=owner.begin(60);
        assertTrue(failed.take(65));
        assertFalse(owner.finish(failed,false,66));
        assertFalse(owner.finish(failed,true,67));
        var overdue=owner.begin(80);
        assertTrue(overdue.take(87));
        assertFalse(owner.finish(overdue,true,81+EntryPolicy.Reveal.DEADLINE));
    }

    @Test public void handoffCannotReplayOrOutliveConfirmation() {
        EntryPolicy.Dispatch approved=new EntryPolicy.Dispatch(5);
        assertTrue(approved.take(85));
        assertFalse(approved.take(85));
        EntryPolicy.Dispatch canceled=new EntryPolicy.Dispatch(5);
        canceled.cancel();
        assertFalse(canceled.take(6));
        EntryPolicy.Dispatch late=new EntryPolicy.Dispatch(5);
        assertFalse(late.take(86));
        assertFalse(late.take(6));
        assertFalse(new EntryPolicy.Dispatch(10).take(9));
    }
    @Test public void bannerEdgesUseHalfScreenFrictionNotHalfThresholdFriction() {
        float previous=-1;
        for (int i=0;i<=88;i++) {
            float shift=EntryPolicy.bannerShift(i,87.5f,1920,1200);
            assertTrue(shift>=previous);
            float r=Math.min(i,87.5f)/1200;
            assertEquals(600*(r-r*r+r*r*r/3),shift,.001f);
            previous=shift;
        }
        assertEquals(previous,EntryPolicy.bannerShift(120,87.5f,1920,1200),0);
        assertTrue(EntryPolicy.bannerShift(85,105,1200,1920)>EntryPolicy.bannerShift(85,105,1920,1200));
        assertEquals(0,EntryPolicy.bannerShift(-10,90,1920,1200),0);
        assertEquals(0,EntryPolicy.bannerShift(25,90,0,1200),0);
        assertEquals(0,EntryPolicy.bannerShift(Float.NaN,90,1920,1200),0);
    }

    @Test public void iconAppearsAfterFifthAndFlingRemainsContinuous() {
        assertEquals(0,EntryPolicy.bannerIcon(EntryPolicy.bannerProgress(19,100)),0);
        assertEquals(.2f,EntryPolicy.bannerIcon(EntryPolicy.bannerProgress(20,100)),0);
        assertEquals(1,EntryPolicy.bannerIcon(EntryPolicy.bannerProgress(121,100)),0);
        assertEquals(0,EntryPolicy.bannerProgress(Float.NaN,90),0);
        for (float start:new float[]{.26f,.5f,1}) {
            assertEquals(start,EntryPolicy.coverAlpha(start,0),.0001f);
            assertEquals(1,EntryPolicy.coverAlpha(start,.4f),0);
            assertEquals(0,EntryPolicy.coverAlpha(start,1),.0001f);
            float last=start;
            for (int i=1;i<=100;i++) {
                float a=EntryPolicy.coverAlpha(start,i/100f);
                assertTrue(a>=0 && a<=1);
                assertTrue(i<=40 ? a>=last-.00001f : a<=last);
                last=a;
            }
        }
    }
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
            assertFalse(EntryPolicy.pullLaunch(50*d,0,d,true,1920,1200));
            assertTrue(EntryPolicy.pullLaunch(51*d,0,d,true,1920,1200));
            assertFalse(EntryPolicy.pullLaunch(51*d,0,d,false,1200,1920));
            assertTrue(EntryPolicy.pullLaunch(61*d,0,d,false,1200,1920));
            assertFalse(EntryPolicy.pullLaunch(15*d,1800,d,false,1200,1920));
            assertFalse(EntryPolicy.pullLaunch(16*d,1000,d,true,1920,1200));
            assertFalse(EntryPolicy.pullLaunch(16*d,-1700,d,true,1920,1200));
            assertTrue(EntryPolicy.pullLaunch(16*d,1001,d,false,1200,1920));
            assertFalse(EntryPolicy.pullLaunch(Float.NaN,1001,d,true,1920,1200));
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
                    (flags&4)!=0,(flags&8)==0,(flags&16)==0,(flags&32)!=0,null,Boolean::booleanValue));
        assertFalse(EntryPolicy.notification(true,-1,-1,true,false,false,true,null,Boolean::booleanValue));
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
