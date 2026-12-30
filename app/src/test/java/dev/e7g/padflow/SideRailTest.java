package dev.e7g.padflow;

import org.junit.Test;
import static org.junit.Assert.*;

public class SideRailTest {
    @Test public void compactColumnCentresTheStartDrawableWithoutShrinkingTheRow() {
        for (int dpi=120;dpi<=640;dpi++) {
            float d=dpi/160f;
            int width=Math.round(72*d),icon=Math.round(48*d);
            int start=SideRail.columnStart(width,icon);
            int rtl=width-start-icon;
            assertTrue(Math.abs(start-rtl)<=1);
            assertTrue(start>=SideRail.Reveal.inset(Math.round(24*d)));
            assertTrue(start>Math.round(8*d)); // rebind when switching to labelled rows
        }
        assertEquals(21,SideRail.columnStart(126,84));
        assertEquals(0,SideRail.columnStart(40,48));
    }

    @Test public void rowArtworkIsNeverResampledOrUnbounded() {
        for (int edge=1;edge<=96;edge++) {
            assertTrue(SideRail.tileFits(edge,edge,edge));
            assertFalse(SideRail.tileFits(edge,edge-1,edge));
            assertFalse(SideRail.tileFits(edge,edge,edge+1));
        }
        for (int n:new int[]{Integer.MIN_VALUE,0,97,Integer.MAX_VALUE})
            assertFalse(SideRail.tileFits(n,n,n));
    }

    @Test public void previewMaskScalesToTheSameCornersAtHandoff() {
        for (int edge:new int[]{48,60,72,84,96,144}) {
            float unit=SideRail.iconUnit(edge,edge);
            int texture=Math.round(52*unit);
            float ratio=edge/(float)texture;
            float uploaded=SideRail.iconUnit(texture,texture);
            assertEquals(edge-2*unit,(texture-2*uploaded)*ratio,.001f);
            assertEquals(14*unit,14*uploaded*ratio,.001f);
        }
        assertEquals(0,SideRail.iconUnit(0,84),0);
        assertEquals(1.75f,SideRail.iconUnit(84,100),0);
    }

    @Test public void prepVisitsEachHiddenControlOnlyOnce() {
        SideRail.Prep prep=new SideRail.Prep();
        assertEquals(0,prep.take(100,true));
        assertEquals(1,prep.take(133,true));
        assertEquals(2,prep.take(167,true));
        assertFalse(prep.pending());
        assertEquals(-1,prep.take(180,true));
    }

    @Test public void interactionOrLostFocusNeverRestartsPreparation() {
        for (int i=0;i<5;i++) {
            SideRail.Prep prep=new SideRail.Prep();
            if (i==0) prep.stop();
            else assertEquals(0,prep.take(400,true));
            if (i==1) prep.stop();
            assertEquals(-1,prep.take(i==2?399:i==3?581:450,i!=4));
            assertFalse(prep.pending());
            assertEquals(-1,prep.take(470,true));
        }
    }

    @Test public void panelPrepRespectsBothInsetsAndFinalPadding() {
        assertEquals(487,SideRail.Prep.width(579,18,28,0,0));
        assertEquals(451,SideRail.Prep.width(579,18,28,25,11));
        assertEquals(0,SideRail.Prep.width(579,-1,28,25,11));
        assertEquals(0,SideRail.Prep.width(579,18,28,Integer.MAX_VALUE,11));
        assertEquals(0,SideRail.Prep.width(579,18,Integer.MAX_VALUE,0,0));
    }

    @Test public void movingScissorAlwaysFitsInsideTheCorners() {
        assertEquals(13,SideRail.Reveal.inset(42));
        assertEquals(0,SideRail.Reveal.inset(0));
        for (int r=1;r<=200;r++) {
            int d=SideRail.Reveal.inset(r);
            assertTrue(2*(r-d)*(r-d)<=r*r);
            assertTrue(2*(r-d+1)*(r-d+1)>r*r);
        }
    }

    @Test public void cloverClipLeavesControlsAndWholeIconsUntouched() {
        for (float density:new float[]{1,1.25f,1.5f,1.75f,2}) {
            int edge=SideRail.Reveal.inset(Math.round(24*density));
            assertTrue(edge<=Math.round(8*density));
            for (int span=0;span<=136;span++) {
                int w=SideRail.Reveal.span(Math.round(72*density),Math.round(310*density),span/136f);
                assertTrue(w-2*edge>=Math.round(48*density));
            }
        }
    }

    @Test public void reverseAtEveryFrameWithoutTouchingTheOldTarget() {
        for (int step:new int[]{8,11,16,17,33}) for (int age=0;age<115;age+=step) {
            var r=new SideRail.Reveal();
            r.start(126,700,543,880,136,100,12);
            r.advance(100+age);
            int w=r.width(),h=r.height();
            r.stop();
            assertFalse(r.running());
            r.start(w,h,126,700,72,100+age,4);
            assertTrue(r.targets(126,700));
            for (int i=0;i<120;i+=step) {
                r.advance(100+age+i);
                assertTrue(r.width()<=w && r.height()<=h);
                w=r.width(); h=r.height();
            }
            assertFalse(r.running());
            assertEquals(126,w);
            assertEquals(700,h);
        }
    }

    @Test public void retargetTwiceAndIgnoreDuplicateOrOlderFrame() {
        var r=new SideRail.Reveal();
        r.start(126,700,543,880,136,0,0);
        r.advance(38);
        r.start(r.width(),r.height(),126,700,72,38,0);
        r.advance(55);
        int w=r.width();
        r.start(w,r.height(),543,880,72,55,0);
        assertEquals(w,r.width());
        r.advance(72);
        int next=r.width();
        assertTrue(next>w);
        r.advance(72);
        r.advance(66);
        assertEquals(next,r.width());
        r.advance(150);
        assertFalse(r.running());
        assertEquals(543,r.width());
    }

    @Test public void sameSizeOrDisabledMotionNeedsNoFrame() {
        var r=new SideRail.Reveal();
        r.start(126,700,126,700,72,12,6);
        assertFalse(r.running());
        r.start(126,700,543,880,0,20,0);
        assertFalse(r.running());
        assertEquals(543,r.width());
        assertEquals(880,r.height());
    }

    @Test public void firstFrameCreditNeverJumpsPastTheFirstThird() {
        for (int ms:new int[]{72,104,136}) {
            assertEquals(0,SideRail.Reveal.credit(ms,-1));
            assertEquals(3,SideRail.Reveal.credit(ms,3));
            int credit=SideRail.Reveal.credit(ms,Long.MAX_VALUE);
            assertTrue(credit>0 && credit<=12);
            int w=SideRail.Reveal.span(126,543,credit/(float)ms);
            assertTrue(w>126 && w<=265);
        }
        assertEquals(0,SideRail.Reveal.credit(0,300));
    }

    @Test public void edgeStaysFixedBothWaysDuringReveal() {
        for (boolean left:new boolean[]{false,true}) for (boolean fold:new boolean[]{false,true}) {
            int from=fold?543:126,to=fold?126:543,prev=from;
            for (int i=0;i<=137;i++) {
                int span=SideRail.Reveal.span(from,to,i/136f);
                int x=SideRail.Reveal.left(left,579,18,span);
                assertEquals(18,left ? x : 579-x-span);
                assertTrue(span>=126 && span<=543);
                assertTrue(fold ? span<=prev : span>=prev);
                prev=span;
            }
            assertEquals(to,prev);
            assertEquals(to,SideRail.Reveal.span(from,to,Float.NaN));
            assertEquals(from,SideRail.Reveal.span(from,to,-.1f));
        }
    }

    @Test public void panelRespectsSpeedAndAnimationPreference() {
        assertTrue(SideRail.Reveal.duration(false,999,true,1)>SideRail.Reveal.duration(true,999,true,1));
        assertTrue(SideRail.Reveal.duration(true,100,true,1)<SideRail.Reveal.duration(true,999,true,1));
        assertEquals(0,SideRail.Reveal.duration(true,0,false,1));
        for (float scale:new float[]{0,.5f,1.5f,Float.NaN})
            assertEquals(0,SideRail.Reveal.duration(false,400,true,scale));
    }

    @Test public void headerSwipeFollowsHandleAndRejectsWrongDirection() {
        for (boolean left:new boolean[]{false,true}) {
            int sign=left ? -1 : 1;
            SideRail.Sweep swipe=new SideRail.Sweep();
            swipe.begin(1,100,20,500);
            assertFalse(swipe.sample(1,100+sign*20,25,555,false,left,14,1.75f));
            assertTrue(swipe.sample(1,100+sign*40,26,610,true,left,14,1.75f));
            assertFalse(swipe.sample(1,100+sign*80,25,640,true,left,14,1.75f));
            swipe.begin(1,100,20,500);
            assertFalse(swipe.sample(1,100+sign*40,26,800,true,left,14,1.75f));
            swipe.begin(1,100,20,500);
            assertTrue(swipe.sample(1,100+sign*80,26,800,true,left,14,1.75f));
            swipe.begin(1,100,20,500);
            assertFalse(swipe.sample(1,100-sign*80,26,610,true,left,14,1.75f));
        }
    }

    @Test public void headerDoesNotReviveAbortedOrVerticalTouches() {
        for (int i=0;i<8;i++) {
            SideRail.Sweep swipe=new SideRail.Sweep();
            swipe.begin(1,100,20,500);
            if (i==0) swipe.reset();
            else assertFalse(swipe.sample(i==1?0:1,i==2?Float.NaN:i==3?70:110,
                    i==4?65:20,i==5?499:i==6?1300:530,false,false,i==7?0:14,1.75f));
            assertFalse(swipe.sample(1,200,20,650,true,false,14,1.75f));
        }
    }

    @Test public void loadingMarkUsesOneWholeCodePoint() {
        assertEquals("文",SideRail.initial("　文档"));
        assertEquals("P",SideRail.initial(" \u200epfCount"));
        assertEquals("6",SideRail.initial("6 times"));
        String han=new String(Character.toChars(0x20000));
        assertEquals(han,SideRail.initial(han+"x"));
    }

    @Test public void loadingMarkFallsBackForControlsAndSymbols() {
        for (String name:new String[]{"","\u200e  ","\ud800a","\u0301a","\ud83d\udcbbEdit"})
            assertEquals("",SideRail.initial(name));
    }

    @Test public void pinStateDoesNotReplaceTheLabelOrSurviveUnpin() {
        for (boolean folded:new boolean[]{false,true}) {
            assertEquals("已置顶，测试",SideRail.description("测试",true,folded));
            assertEquals(folded ? "测试" : null,SideRail.description("测试",false,folded));
        }
    }

    private final EdgeSlots slots=new EdgeSlots();
    private Motion task(int x,int y,int w,int h) {
        Motion m=new Motion(1.75f,slots);
        m.slotRotation=1;
        m.sync(0,49,1920,1102,w,h,x,y,1920,1200);
        return m;
    }
    private int rail() { return slots.railY(1920,1200,0,1,1.75f); }

    @Test public void onePanelSurfaceFitsBothRotationsButRejectsLargeBuffers() {
        var host=new SideRail.Host(579,929,18);
        assertEquals(host,SideRail.Host.fit(1920,1200,543,893,18));
        assertEquals(host,SideRail.Host.fit(1200,1920,543,893,18));
        assertNull(SideRail.Host.fit(578,1200,543,893,18));
        assertNull(SideRail.Host.fit(1920,928,543,893,18));
        assertNull(SideRail.Host.fit(2560,1600,620,1020,20));
        assertNull(SideRail.Host.fit(1920,1200,Integer.MAX_VALUE,893,18));
    }

    @Test public void marginDismissesDownOnlyAndHonorsTheActivePage() {
        for (int start:new int[]{18,435}) {
            int end=start+126;
            assertFalse(SideRail.Host.outside(true,start,18,start,18,end,911));
            assertFalse(SideRail.Host.outside(true,end-.1f,910,start,18,end,911));
            assertTrue(SideRail.Host.outside(true,start-1,20,start,18,end,911));
            assertTrue(SideRail.Host.outside(true,end,20,start,18,end,911));
            assertTrue(SideRail.Host.outside(true,start,911,start,18,end,911));
            assertFalse(SideRail.Host.outside(false,start-1,20,start,18,end,911));
        }
        assertFalse(SideRail.Host.outside(true,100,500,18,18,561,911));
        assertFalse(SideRail.Host.outside(true,100,500,0,0,0,0));
    }

    @Test public void tapOnRetreatingTitleDoesNotDismissOrHitAnApp() {
        // Landscape clover: host starts at (1341,111), tap at (1740,241).
        for (boolean left:new boolean[]{false,true}) {
            int x=left ? 180 : 399;
            int page=SideRail.Reveal.left(left,579,18,126);
            boolean outside=SideRail.Host.outside(true,x,130,page,18,page+126,911);
            assertTrue(outside);
            for (int w:new int[]{543,497,338,233,172,139,128,126}) {
                int at=SideRail.Reveal.left(left,579,18,w);
                assertEquals(w>=172 ? SideRail.Host.Press.SETTLE : SideRail.Host.Press.DISMISS,
                        SideRail.Host.press(outside,false,w>126,x,130,at,18,at+w,911,42,13));
            }
        }
    }

    @Test public void transparentCornersAndRealMarginsStillDismiss() {
        for (int x:new int[]{223,560}) for (int y:new int[]{18,910}) {
            assertEquals(SideRail.Host.Press.DISMISS,
                    SideRail.Host.press(true,false,true,x,y,223,18,561,911,42,13));
            assertEquals(SideRail.Host.Press.SETTLE,
                    SideRail.Host.press(true,false,true,x,200,223,18,561,911,42,13));
        }
        assertEquals(SideRail.Host.Press.DISMISS,
                SideRail.Host.press(true,false,false,399,130,223,18,561,911,42,13));
    }

    @Test public void onlyRevealedAndLaidOutRowsCanReceiveANewPress() {
        for (boolean pending:new boolean[]{false,true}) for (boolean moving:new boolean[]{false,true}) {
            assertEquals(pending ? SideRail.Host.Press.SETTLE : SideRail.Host.Press.DELIVER,
                    SideRail.Host.press(false,pending,moving,300,200,223,18,561,911,42,13));
            assertEquals(pending || moving ? SideRail.Host.Press.SETTLE : SideRail.Host.Press.DELIVER,
                    SideRail.Host.press(false,pending,moving,175,200,223,18,561,911,42,13));
        }
    }

    @Test public void restoreOnlyTheOriginalStableRowAndCrop() {
        var anchor=new SideRail.Anchor(3,17,-61);
        assertTrue(anchor.matches(12,17));
        assertFalse(anchor.matches(3,17));
        assertFalse(anchor.matches(12,3));
        assertFalse(new SideRail.Anchor(0,-1,0).matches(1,-1));
        assertNotEquals(anchor,new SideRail.Anchor(3,17,-53));
    }

    @Test public void filteredReturnRepairsOnlyTheSamePartiallyVisibleRow() {
        var saved=new SideRail.Anchor(3,17,-59);
        var shifted=new SideRail.Anchor(3,17,-53);
        assertEquals(6,saved.correction(shifted,105));
        assertEquals(-6,shifted.correction(saved,105));
        assertEquals(0,saved.correction(new SideRail.Anchor(0,17,-53),105));
        assertEquals(0,saved.correction(new SideRail.Anchor(3,2,-53),105));
        assertEquals(0,saved.correction(shifted,59));
        assertEquals(0,saved.correction(saved,105));
    }

    @Test public void panelFitsWholeRowsAboveTheDivider() {
        assertEquals(new SideRail.Panel(893,21,21),SideRail.Panel.fit(893,21,84,7,105,4,11));
        assertEquals(new SideRail.Panel(893,14,14),SideRail.Panel.fit(893,21,84,0,105,4,11));
    }

    @Test public void constrainedPanelsNeverRoundUpOrLoseABottomHitTarget() {
        for (int gap:new int[]{0,7}) {
            int fixed=42+84+(gap==0 ? 0 : 84+gap)+4;
            for (int limit=fixed+1;limit<=893;limit++) {
                var plan=SideRail.Panel.fit(limit,21,84,gap,105,4,11);
                assertTrue(plan.height()<=limit);
                assertTrue(plan.before()>=0 && plan.after()-plan.before()<=1);
                int room=plan.height()-fixed-plan.before()-plan.after();
                if (limit<fixed+105) assertEquals(limit-fixed,room);
                else {
                    assertEquals(0,room%105);
                    assertEquals(Math.max(1,(limit-fixed-22)/105),room/105);
                }
            }
        }
    }

    @Test public void savedOptOutPrecedesFirstFrameAndChangesAreIndependent() {
        SideRail.Entries e=new SideRail.Entries();
        assertTrue(e.needsRead());
        Object request=e.begin(71);
        assertFalse(e.needsRead());
        assertTrue(e.hidden(SideRail.HIDE_HANDLE));
        assertTrue(e.hidden(SideRail.HIDE_DOTS));
        assertTrue(e.receive(request,71,0,-3600,3,slots.rail));
        assertFalse(e.expire(request));
        for (int f:new int[]{1,2,0,3,4,5,6,7,0}) {
            assertTrue(e.receive(request,71,SideRail.CHANGED,0,f,slots.rail));
            assertEquals((f&1)!=0,e.hidden(SideRail.HIDE_HANDLE));
            assertEquals((f&2)!=0,e.hidden(SideRail.HIDE_DOTS));
            assertEquals((f&4)!=0,e.hidden(SideRail.HIDE_IN_OVERVIEW));
            assertEquals(-3600,slots.rail.position());
        }
    }

    @Test public void oldMailboxAndLateReadsDoNotOverrideNewChoices() {
        SideRail.Entries e=new SideRail.Entries();
        Object old=e.begin(71),live=e.begin(72);
        assertFalse(e.expire(old));
        assertFalse(e.receive(old,71,0,3600,0,slots.rail));
        assertFalse(e.receive(live,71,0,3600,0,slots.rail));
        assertFalse(e.receive(live,72,SideRail.CHANGED,0,0,slots.rail));
        assertFalse(e.receive(live,72,0,10000,0,slots.rail));
        assertFalse(e.receive(live,72,0,3600,8,slots.rail));
        assertTrue(e.receive(live,72,0,-4200,1,slots.rail));
        assertFalse(e.receive(live,72,0,0,0,slots.rail));
        assertFalse(e.receive(live,72,SideRail.CHANGED,3600,0,slots.rail));
        assertFalse(e.receive(live,72,2,0,0,slots.rail));
        assertFalse(e.receive(live,71,SideRail.CHANGED,0,0,slots.rail));
        assertTrue(e.hidden(SideRail.HIDE_HANDLE));
        assertEquals(-4200,slots.rail.position());
    }

    @Test public void timeoutAllowsRetryWithoutFlashingHiddenEntries() {
        SideRail.Entries e=new SideRail.Entries();
        Object old=e.begin(71);
        assertTrue(e.expire(old));
        assertTrue(e.needsRead());
        assertFalse(e.receive(old,71,0,0,0,slots.rail));
        assertTrue(e.hidden(3));
        Object retry=e.begin(71);
        assertTrue(e.receive(retry,71,0,-2800,2,slots.rail));
        assertTrue(e.expire(e.begin(71)));
        assertTrue(e.hidden(SideRail.HIDE_DOTS));
        assertFalse(e.hidden(SideRail.HIDE_HANDLE));
    }

    @Test public void draggingWhileRefreshingWinsOnlyForPosition() {
        SideRail.Entries e=new SideRail.Entries();
        Object request=e.begin(71);
        slots.rail.restore(-5500);
        e.moved();
        assertTrue(e.receive(request,71,0,2300,1,slots.rail));
        assertEquals(-5500,slots.rail.position());
        assertTrue(e.hidden(SideRail.HIDE_HANDLE));
        assertTrue(e.receive(request,71,SideRail.CHANGED,0,0,slots.rail));
        assertFalse(e.hidden(SideRail.HIDE_HANDLE));
        assertEquals(-5500,slots.rail.position());
    }

    @Test public void parkedStripCannotReserveMoveOrReturnOnKeyboardTicks() {
        rail();
        assertTrue(slots.placeRail(1920,1200,1,true,700));
        int saved=slots.rail.position();
        Motion peer=task(0,156,718,888);
        assertTrue(slots.rail.blocks(peer,false,0,30));
        slots.rail.park();
        assertTrue(slots.rail.parked());
        assertFalse(slots.rail.blocks(peer,false,0,30));
        assertFalse(slots.placeRail(1920,1200,1,false,432));
        slots.keyboard(600);
        assertEquals(-1,slots.railForKeyboard());
        slots.keyboard(Integer.MAX_VALUE);
        assertEquals(-1,slots.railForKeyboard());
        assertEquals(-1,rail()); // the peer now occupies the entire usable side
        assertFalse(slots.rail.parked());
        slots.hide(peer);
        assertEquals(635,rail());
        assertEquals(saved,slots.rail.position());
    }

    @Test public void parkedStripRechecksSpaceAndCanBeDisposed() {
        rail();
        slots.rail.park();
        slots.rail.park();
        slots.keyboard(400);
        assertTrue(rail()<367);
        assertFalse(slots.rail.parked());
        slots.rail.park();
        slots.rail.clear();
        assertEquals(-1,slots.rail.top);
        assertFalse(slots.rail.parked());
    }

    @Test public void temporaryAvoidanceDoesNotMoveTheStoredHandle() {
        assertEquals(367,rail());
        assertTrue(slots.placeRail(1920,1200,1,true,700));
        assertEquals(635,rail());
        assertTrue(slots.rail.left());
        int anchor=slots.rail.position();
        assertEquals(-5833,anchor);
        slots.keyboard(622);
        assertTrue(slots.railForKeyboard()<500);
        slots.keyboard(Integer.MAX_VALUE);
        slots.rail.clear();
        assertEquals(635,rail());
        assertEquals(anchor,slots.rail.position());
        assertFalse(slots.placeRail(1920,1200,2,false,432));
        assertTrue(slots.rail.left());
        assertTrue(slots.placeRail(1920,1200,1,false,435));
        assertEquals(0,slots.rail.position());
        assertEquals(367,rail());
    }

    @Test public void blockedEdgeAndBadRestoreKeepHandleAvailable() {
        rail();
        slots.show(task(0,49,600,1053),true);
        assertFalse(slots.placeRail(1920,1200,1,true,430));
        assertEquals(367,rail());
        assertFalse(slots.rail.left());
        slots.rail.restore(-3600);
        slots.rail.restore(Integer.MIN_VALUE);
        slots.rail.restore(10000);
        assertTrue(slots.rail.left());
        assertEquals(-3600,slots.rail.position());
        assertEquals(-1,rail());
    }

    @Test public void onlyTheOccupiedEdgeReservesMiniSpace() {
        rail();
        Motion m=task(601,156,718,888);
        assertTrue(slots.placeRail(1920,1200,1,true,432));
        assertTrue(slots.rail.blocks(m,false,21,245));
        assertFalse(slots.rail.blocks(m,true,1675,1899));
        assertFalse(slots.rail.blocks(m,false,43,267));
        m.mode=Motion.Mode.MINI;
        m.scale=277f/888;
        assertTrue(slots.place(m,false,350,70,804,21,false));
        assertTrue(m.y>=497 || m.y+277<=367);
    }

    @Test public void launchPredictionReservesTheChosenSide() {
        assertEquals(43,SideLanding.predictRail(true,43,0,1920,718,601,1319,35,1920));
        assertEquals(1159,SideLanding.predictRail(false,43,0,1920,718,601,1319,35,1920));
        assertEquals(-1,SideLanding.predictRail(true,43,0,1920,718,0,718,35,1920));
    }

    @Test public void capsuleIsMirroredAndRemainsInsideItsOriginalTouchStrip() {
        for (float d:new float[]{1,1.5f,1.75f,2,2.625f,3,4}) {
            int strip=Math.round(18*d);
            SideRail.Capsule c=new SideRail.Capsule(d,strip);
            assertEquals(Math.round(3*d),c.width);
            assertEquals(Math.round(66*d),c.height);
            assertEquals(Math.round(6*d),c.inset);
            for (int i=0;i<=100;i++) {
                float pull=i/300f;
                float right=strip-c.inset-c.width+c.offset(false,pull);
                float left=strip-c.inset-c.width+c.offset(true,pull);
                assertEquals(strip,left+right+c.width,.001);
                assertTrue(right>=c.width*.075f*pull-.001f);
                if (i>0) assertTrue(c.offset(false,pull)<=c.offset(false,(i-1)/300f));
                assertTrue(c.height*(1+.15f*pull)<=Math.round(74*d));
            }
        }
    }

    @Test public void innerPullTracksAndRetracesWithoutCommittingThePanel() {
        for (boolean left:new boolean[]{true,false}) {
            checkPull(left);
        }
    }

    private void checkPull(boolean left) {
        SideRail.Drag g=new SideRail.Drag();
        int x=left ? 12 : 1188,sign=left ? 1 : -1;
        g.begin(x,500);
        g.update(x+sign*10,500,14,10);
        assertEquals(0,g.pull(left,1200,10),0);
        g.update(x+sign*24,500,14,24);
        assertTrue(g.pull(left,1200,24)>0);
        assertFalse(g.open(left,1.75f,14,24));
        g.update(x+sign*120,500,14,70);
        float first=g.pull(left,1200,70);
        assertEquals(.0903333f,first,.00001);
        assertEquals(0,g.pull(!left,1200,70),0);
        assertTrue(g.open(left,1.75f,14,70));
        assertFalse(g.hold());
        g.update(x+sign*600,500,14,110);
        assertEquals(7f/24,g.pull(left,1200,110),.00001);
        g.update(x+sign*120,500,14,160);
        assertEquals(first,g.pull(left,1200,160),0);
        g.update(x,500,14,200);
        assertFalse(g.open(left,1.75f,14,200));
        assertEquals(0,g.pull(left,1200,200),0);
    }

    @Test public void noElasticTravelOnHoldVerticalCancelOrStaleInput() {
        SideRail.Drag g=new SideRail.Drag();
        g.begin(1190,500);
        g.update(1110,601,14,50);
        assertEquals(0,g.pull(false,1200,50),0);
        g.update(1100,500,14,120);
        assertEquals(0,g.pull(false,0,120),0);
        assertEquals(0,g.pull(false,1200,1201),0);
        g.cancel();
        assertEquals(0,g.pull(false,1200,121),0);
        g.begin(1190,500);
        assertTrue(g.hold());
        g.update(890,500,14,480);
        assertTrue(g.moving);
        assertEquals(0,g.pull(false,1200,480),0);
        assertFalse(g.open(false,1.75f,14,480));
    }

    @Test public void inwardPullWinsOverHoldFromEitherSide() {
        SideRail.Drag g=new SideRail.Drag();
        for (boolean left:new boolean[]{false,true}) {
            int x=left ? 12 : 1908;
            g.begin(x,432);
            assertTrue(g.open(left,1.75f,14,120));
            g.update(x+(left ? 72 : -72),430,14,95);
            assertFalse(g.hold());
            assertTrue(g.open(left,1.75f,14,480));
            assertFalse(g.open(!left,1.75f,14,480));
            g.cancel();
            assertFalse(g.open(left,1.75f,14,490));
        }
    }

    @Test public void holdCanMoveWithoutOpeningOrStealingARejectedSwipe() {
        SideRail.Drag g=new SideRail.Drag();
        g.begin(1908,432);
        g.update(1908,432,14,299);
        assertFalse(g.held);
        g.update(1908,432,14,300);
        assertTrue(g.held);
        assertFalse(g.open(false,1.75f,14,301));
        g.update(960,700,14,500);
        assertTrue(g.moving);
        assertFalse(g.goesLeft(false,1920));
        g.update(16,700,14,650);
        assertTrue(g.goesLeft(false,1920));
        assertEquals(268,g.dy);
        g.cancel();
        assertFalse(g.moving);
        g.begin(12,432);
        g.update(12,512,14,150);
        g.update(12,432,14,360);
        assertFalse(g.held);
        assertFalse(g.open(true,1.75f,14,360));
    }

    private Motion bottomMini() {
        Motion m=task(1020,156,718,888);
        m.mode=Motion.Mode.MINI;
        m.scale=277f/888;
        assertTrue(slots.place(m,true,804,70,804,21,false));
        return m;
    }

    private void clearOf(Motion m) {
        int y=slots.railForKeyboard();
        if (y>=0) assertTrue(y+130+11<=m.y+.01f || y+.01f>=m.y+888*m.scale+11);
    }

    @Test public void projectedMiniJoinsTheHandleOnEitherEdge() {
        for (boolean right:new boolean[]{false,true}) {
            rail();
            assertTrue(slots.placeRail(1920,1200,1,!right,432));
            Motion m=task(601,156,718,888);
            m.mode=Motion.Mode.MINI;
            m.scale=277f/888;
            assertTrue(slots.place(m,right,804,70,804,21,false));
            slots.keyboard(622);
            assertEquals(367,slots.railForKeyboard());
            assertTrue(slots.followForRail(m));
            assertEquals(171,slots.railForKeyboard());
            assertFalse(slots.followForRail(m));
            slots.keyboard(Integer.MAX_VALUE);
            assertTrue(slots.followForRail(m));
            assertEquals(367,slots.railForKeyboard());
            m.hide();
        }
    }

    @Test public void oppositePaneStillConsumesItsProjectionAfterHandleCrosses() {
        Motion m=bottomMini();
        rail();
        slots.keyboard(622);
        assertTrue(m.projectionPending);
        assertTrue(slots.placeRail(1920,1200,1,true,432));
        assertFalse(slots.followForRail(m));
        assertFalse(m.projectionPending);
        assertEquals(m.projectedY,m.y,0);
        assertTrue(m.y<804);
        assertEquals(367,slots.railForKeyboard());
    }

    @Test public void hideDoesNotSendRailOneTickAheadOfMini() {
        Motion m=bottomMini();
        assertEquals(367,rail());
        slots.keyboard(622);
        assertEquals(367,slots.railForKeyboard());
        assertTrue(m.followSlot());
        assertEquals(171,slots.railForKeyboard());
        assertFalse(m.followSlot());
        for (int top:new int[]{625,636,658,695,754,829,901,969,1020,1063,1097,1120,Integer.MAX_VALUE}) {
            slots.keyboard(top);
            clearOf(m);
            m.followSlot();
            clearOf(m);
        }
        assertEquals(804,m.y,0);
        assertEquals(367,rail());
    }

    @Test public void reversalAndCoalescingDoNotConsumeAStaleProjection() {
        Motion m=bottomMini();
        rail();
        ImeTrack controller=new ImeTrack(slots);
        controller.start(1200,622,true,false);
        controller.position(881);
        controller.position(714);
        controller.position(629);
        assertTrue(m.followSlot());
        assertEquals(319,m.y,.01);
        assertTrue(controller.end(true));
        controller.start(1200,622,false,false);
        controller.run();
        controller.position(695);
        controller.position(754);
        clearOf(m);
        assertTrue(m.followSlot());
        assertEquals(444,m.y,.01);
        clearOf(m);
        controller.reset();
        clearOf(m);
        assertTrue(m.followSlot());
        assertEquals(804,m.y,0);
        clearOf(m);
    }

    @Test public void twoPanesMayConsumePositionUpdatesInEitherOrder() {
        Motion a=bottomMini();
        Motion b=bottomMini();
        rail();
        java.util.Random random=new java.util.Random(780);
        for (int i=0;i<1000;i++) {
            slots.keyboard(400+random.nextInt(800));
            clearOf(a); clearOf(b);
            boolean lower=random.nextBoolean();
            (lower?a:b).followSlot();
            clearOf(a); clearOf(b);
            (lower?b:a).followSlot();
            clearOf(a); clearOf(b);
        }
        slots.keyboard(Integer.MAX_VALUE);
        a.followSlot(); b.followSlot();
        assertEquals(a.slotTop,a.y,0);
        assertEquals(b.slotTop,b.y,0);
    }

    @Test public void freshRightMiniAvoidsTouchStripNotOnlyPaint() {
        Motion m=task(601,156,718,888);
        assertEquals(367,rail());
        m.mode=Motion.Mode.MINI;
        m.scale=.3125f;
        assertTrue(slots.place(m,true,280,70,800,21,true));
        assertTrue(m.slotRightEdge);
        assertTrue(m.slotBottom<=356 || m.slotTop>=508);
        assertEquals(367,rail());
    }

    @Test public void squarePinUsesOnlyVisibleSideAndReleasesGap() {
        Motion m=task(601,156,718,888);
        m.mode=Motion.Mode.TAB;
        m.scale=112f/m.h;
        assertTrue(slots.place(m,true,380,61,990,0,false));
        assertEquals(239,rail()); // 128 px up vs 136 px down
        assertEquals(380,m.slotTop,0);
        m.suspend();
        assertEquals(367,rail());
    }

    @Test public void rightDockOnlyAndSameLogicalScreen() {
        Motion m=task(601,156,718,888);
        rail();
        m.mode=Motion.Mode.TAB;
        m.scale=112f/m.h;
        assertTrue(slots.place(m,true,380,61,990,0,false));
        assertEquals(508,m.slotTop,0);
        assertTrue(slots.place(m,false,380,61,990,0,false));
        assertEquals(380,m.slotTop,0);
        m.slotRotation=3;
        assertTrue(slots.place(m,true,380,61,990,0,false));
        assertEquals(380,m.slotTop,0);
        assertEquals(367,rail());
        m.slotRotation=1;
        m.slotUser=10;
        assertEquals(367,rail());
    }

    @Test public void movingNormalUsesDestinationThenRestoresDefault() {
        Motion m=task(601,156,718,888);
        assertEquals(367,rail());
        assertTrue(m.slideTo(1202,156,1));
        assertEquals(-1,rail());
        m.hide();
        assertEquals(367,rail());
    }

    @Test public void closestOfTwoGapsAndImeFallback() {
        Motion a=task(1520,305,400,200);
        Motion b=task(1520,550,400,390);
        assertEquals(164,rail());
        slots.keyboard(230);
        assertEquals(-1,rail());
        slots.keyboard(Integer.MAX_VALUE);
        assertEquals(164,rail());
        a.hide();
        assertEquals(367,rail());
        b.hide();
        assertEquals(367,rail());
    }

    @Test public void hiddenRailDoesNotDisplaceNewDock() {
        Motion m=task(601,156,718,888);
        rail();
        slots.rail.clear();
        m.mode=Motion.Mode.MINI;
        m.scale=.3f;
        assertTrue(slots.place(m,true,280,70,800,21,true));
        assertEquals(280,m.slotTop,0);
        int y=rail();
        assertTrue(y+130<=269 || y>=m.slotBottom+11);
    }
}
