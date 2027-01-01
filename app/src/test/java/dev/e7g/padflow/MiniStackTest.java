package dev.e7g.padflow;

import org.junit.Test;
import static org.junit.Assert.*;

public class MiniStackTest {
    private final EdgeSlots slots=new EdgeSlots();
    private static final float TOP=70,GAP=10.5f;
    private int frames;

    private void layout(Motion m,boolean portrait) {
        m.sync(0,49,portrait?1200:1920,portrait?1822:1102,
                (int)m.w,(int)m.h,241,120,portrait?1200:1920,portrait?1920:1200);
    }

    private Motion create() {
        Motion m=new Motion(1.75f,slots);
        m.w=718; m.h=888;
        layout(m,false);
        m.canShift=()->true;
        m.slotShifted=()->{ frames++; m.resumeMini(0); };
        return m;
    }

    private Motion mini(int side) {
        Motion m=create();
        assertTrue(m.reserveCorner(side));
        return m;
    }

    private void settle(Motion m) {
        m.followSlot();
        m.step(Long.MAX_VALUE);
        assertEquals(m.slotTop,m.y,.01);
    }

    private void moveRight(Motion m,float top) {
        float dx=1770-m.x-m.w*m.scale/2,dy=top-m.y;
        m.begin();
        m.drag(Motion.Grip.MOVE,dx,dy);
        m.end(Motion.Grip.MOVE,1770,top+m.h*m.scale/2,dx,dy,0,0,false,0);
        settle(m);
    }

    private RecentLanding.Stage landing(int r,int side) {
        RecentLanding l=new RecentLanding();
        l.offer(side,120,true);
        return l.stage(0,r,r==1?1920:1200,r==1?1200:1920,1.75f,140);
    }

    private Motion parked(int r,int side) {
        Motion p=new Motion(1.75f,slots);
        RecentLanding.Stage spec=landing(r,side);
        p.slotRotation=r;
        p.w=spec.width(); p.h=spec.height();
        layout(p,r==0);
        p.canShift=()->true;
        p.slotShifted=()->{ frames++; p.resumeMini(0); };
        assertTrue(p.reserveCorner(side));
        return p;
    }

    private void arrive(Motion fresh,Motion first,int side) {
        fresh.w=first.w; fresh.h=first.h; fresh.slotRotation=first.slotRotation;
        layout(fresh,first.slotRotation==0);
        assertTrue(fresh.reserveCorner(side));
    }

    @Test public void leftColumnReservesBothNeighboursBeforeTheNewWindowArrives() {
        for (int r=0;r<=1;r++) {
            Motion a=parked(r,0),b=parked(r,0),c=new Motion(1.75f,slots);
            settle(a);
            float oldY=a.y;
            var hint=new EdgeSlots.Advance(42,new Object(),landing(r,0));
            assertTrue(slots.predictRoom(hint,0,false));
            assertTrue(a.projectedY>oldY);
            assertEquals(oldY,b.projectedY,.01);
            a.step(110_000_000L);
            b.step(110_000_000L);
            assertTrue(a.y>oldY && b.y>TOP);
            float ay=a.y,by=b.y;
            var accepted=slots.settleRoom(hint,0,270);
            assertNotNull(accepted);
            slots.expireRoom(hint);
            assertTrue(slots.adoptRoom(42,hint.token(),c,accepted.stage()));
            arrive(c,b,0);
            assertEquals(ay,a.y,0);
            assertEquals(by,b.y,0);
            assertEquals(TOP,c.y,0);
            settle(a); settle(b);
            assertTrue(a.y>b.y && b.y>c.y);
            assertFalse(a.slotRightEdge || b.slotRightEdge || c.slotRightEdge);
            c.hide(); b.hide(); a.hide();
        }
    }

    @Test public void predictedColumnClearsTheSlotBeforeSettleAtNormalCadence() {
        for (int side=0;side<=1;side++) for (boolean live:new boolean[]{false,true}) {
            Motion bottom=parked(1,side),top=parked(1,side);
            settle(bottom);
            if (live) assertEquals(955,liveStrip(1,side,8500));
            float pitch=bottom.y-TOP;
            var hint=new EdgeSlots.Advance(42,new Object(),landing(1,side));
            assertTrue(slots.predictRoom(hint,0,false));
            Motion.Linked a=bottom.roomTrack(),b=top.roomTrack();
            var pair=new Motion.Linked.Column(new Motion.Linked[]{a,b});
            float[] prior={TOP};
            for (int i=1;i<=7;i++) {
                assertEquals(i<7,pair.submit(i*16_666_667L,(mask,y)->{
                    assertEquals(3,mask);
                    assertEquals(pitch,y[0]-y[1],.01f);
                    if (live) assertTrue(Math.ceil(y[0]+bottom.slotScale*bottom.h)+11<=955);
                    assertTrue(y[1]>prior[0] && y[1]-prior[0]<=.22f*pitch);
                    prior[0]=y[1];
                }));
            }
            bottom.reclaim(a); top.reclaim(b);
            assertEquals(TOP,top.slotTop,0);
            assertEquals(TOP+pitch,top.y,.01f);
            assertFalse(top.animating());
            assertNotNull(slots.borrow(top,265));
            slots.expireRoom(hint);
            settle(bottom); settle(top);
            assertEquals(TOP,top.y,0);
            bottom.hide(); top.hide(); slots.rail.clear();
        }
    }

    @Test public void predictedRowClearsTheTopTileBeforeTheLastPulse() {
        for (int side=0;side<2;side++) {
            Motion p=parked(0,side);
            var hint=new EdgeSlots.Advance(42,new Object(),landing(0,side));
            assertTrue(slots.predictRoom(hint,0,false));
            var track=p.roomTrack();
            float destination=p.projectedY;
            float[] position={TOP};
            for (int ms:new int[]{7,24,41,58,75,92}) {
                assertTrue(track.submit(ms*1_000_000L,y->{
                    assertTrue(y>=position[0] && y-position[0]<=(destination-TOP)*.22f+.01f);
                    position[0]=y;
                }));
            }
            assertTrue("remaining="+(destination-position[0]),destination-position[0]<=GAP/2);
            p.reclaim(track);
            p.stepFrame(109_000_000L);
            assertEquals(destination,p.y,.01f);
            slots.expireRoom(hint);
            settle(p);
            assertEquals(TOP,p.y,.01f);
            p.hide();
        }
    }

    @Test public void portraitPairReservesHalfAGutterAsTheTurnEnters() {
        for (int side=0;side<2;side++) {
            Motion lower=parked(0,side),upper=parked(0,side);
            settle(lower);
            float pitch=lower.y-upper.y;
            var hint=new EdgeSlots.Advance(42,new Object(),landing(0,side));
            assertTrue(slots.predictRoom(hint,0,false));
            var a=lower.roomTrack();
            var b=upper.roomTrack();
            var pair=new Motion.Linked.Column(new Motion.Linked[]{a,b});
            float[] prior={TOP};
            for (int ms:new int[]{12,29,46,62,79}) {
                assertTrue(pair.submit(ms*1_000_000L,(mask,y)->{
                    assertEquals(3,mask);
                    assertEquals(pitch,y[0]-y[1],.01f);
                    assertTrue(y[1]>=prior[0] && y[1]-prior[0]<=.22f*pitch+.01f);
                    prior[0]=y[1];
                }));
            }
            assertTrue("remaining="+(upper.projectedY-prior[0]),upper.projectedY-prior[0]<=GAP/2);
            upper.reclaim(b);
            upper.stepFrame(96_000_000L);
            assertEquals(upper.projectedY,upper.y,.01f);
            lower.reclaim(a);
            slots.expireRoom(hint);
            settle(lower); settle(upper);
            assertEquals(TOP,upper.y,.01f);
            assertEquals(TOP+pitch,lower.y,.01f);
            lower.hide(); upper.hide();
        }
    }

    @Test public void latePredictedFrameCanRejoinShellWithoutAJump() {
        Motion p=parked(0,0);
        var hint=new EdgeSlots.Advance(42,new Object(),landing(0,0));
        assertTrue(slots.predictRoom(hint,0,false));
        float pitch=p.projectedY-TOP;
        var track=p.roomTrack();
        assertTrue(track.submit(65_000_000L,y->assertEquals(TOP+pitch*.22f,y,.01f)));
        p.reclaim(track);
        for (int i=1;i<=5;i++) {
            float last=p.y;
            p.stepFrame(65_000_000L+i*16_666_667L);
            assertTrue(p.y>=last && p.y-last<=.22f*pitch+.01f);
        }
        assertEquals(TOP+pitch,p.y,.01f);
        assertFalse(p.animating());
        assertNull(slots.settleRoom(hint,1,300));
        settle(p);
        assertEquals(TOP,p.y,0);
    }

    @Test public void mismatchedSettleRollsBackWithoutWaitingForExpiry() {
        for (int side=0;side<=1;side++) {
            Motion a=parked(1,side);
            var hint=new EdgeSlots.Advance(42,new Object(),landing(1,side));
            assertTrue(slots.predictRoom(hint,0,false));
            a.step(100_000_000L);
            assertTrue(a.y>TOP);
            assertNull(slots.settleRoom(hint,1-side,260));
            assertNull(slots.settleRoom(hint,side,261));
            assertEquals(TOP,a.projectedY,0);
            assertNull(slots.borrow(a,262));
            settle(a);
            a.hide();
        }
    }

    @Test public void leftReservationIgnoresWrongSideAndInvalidCodes() {
        Motion a=parked(0,0);
        for (int side:new int[]{-1,1,2}) {
            var stage=new RecentLanding.Stage(0,0,(int)a.w,(int)a.h,side,140);
            assertFalse(slots.predictRoom(new EdgeSlots.Advance(42,new Object(),stage),0,false));
            assertEquals(TOP,a.projectedY,0);
        }
        var hint=new EdgeSlots.Advance(42,new Object(),landing(0,0));
        assertTrue(slots.predictRoom(hint,0,false));
        assertNotNull(slots.borrow(a,220));
        a.beginMove(false);
        slots.revokeAdvance();
        assertFalse(a.animating());
        assertNull(slots.borrow(a,250));
    }

    @Test public void targetWithoutMatchingSettleReturnsToItsOriginalPosition() {
        for (int invalid=0;invalid<4;invalid++) {
            Motion p=parked(1,1);
            Motion fresh=new Motion(1.75f,slots);
            RecentLanding.Stage stage=landing(1,1);
            EdgeSlots.Advance hint=new EdgeSlots.Advance(42,new Object(),stage);
            assertTrue(slots.predictRoom(hint,0,false));
            p.step(130_000_000L);
            assertTrue(p.y>TOP);
            if (invalid==0) assertFalse(slots.adoptRoom(42,hint.token(),fresh,stage));
            if (invalid==1) assertNull(slots.settleRoom(hint,1,stage.at()+481));
            if (invalid==2) slots.expireRoom(hint);
            if (invalid==3) slots.revokeAdvance();
            assertNull(slots.settleRoom(hint,1,stage.at()+170));
            settle(p);
            assertEquals(TOP,p.y,0);
            p.hide();
        }
    }

    @Test public void targetCanSettleAfterTheLastFrameWithoutASecondSpring() {
        Motion p=parked(1,1),fresh=new Motion(1.75f,slots);
        EdgeSlots.Advance hint=new EdgeSlots.Advance(42,new Object(),landing(1,1));
        assertTrue(slots.predictRoom(hint,0,false));
        p.step(210_000_000L);
        float y=p.y;
        assertTrue(y>TOP);
        long at=hint.stage().at()+390;
        EdgeSlots.Advance next=slots.settleRoom(hint,1,at);
        assertNotNull(next);
        assertNull(slots.settleRoom(hint,1,at+10));
        slots.expireRoom(hint);
        assertTrue(slots.adoptRoom(42,hint.token(),fresh,
                RecentLanding.geometry(0,1,1920,1200,1.75f,1,at+185)));
        slots.expireRoom(next);
        arrive(fresh,p,1);
        assertEquals(1,frames);
        assertEquals(y,p.y,0);
        assertEquals(y,p.slotTop,0);
        assertEquals(TOP,fresh.y,0);
    }

    private int liveStrip(int rotation,int side,int center) {
        slots.rail.restore(side==1 ? center : -center);
        return slots.railY(rotation==1 ? 1920 : 1200,rotation==1 ? 1200 : 1920,
                0,rotation,1.75f);
    }

    @Test public void distantHandleDoesNotDelayTheSameEdgeCornerUntilOpen() {
        for (int rotation=0;rotation<=1;rotation++) for (int side=0;side<=1;side++) {
            Motion old=parked(rotation,side),next=new Motion(1.75f,slots);
            int y=liveStrip(rotation,side,8000);
            assertTrue(slots.rail.blocks(old,side==1,old.slotLeft,old.slotRight));
            var hint=new EdgeSlots.Advance(43,new Object(),landing(rotation,side));
            assertTrue(slots.predictRoom(hint,0,false));
            old.step(30_000_000L);
            float partial=old.y;
            assertTrue(partial>TOP && partial<old.projectedY);
            assertEquals(TOP,old.slotTop,0);
            var accepted=slots.settleRoom(hint,side,200);
            assertNotNull(accepted);
            assertTrue(slots.adoptRoom(43,hint.token(),next,accepted.stage()));
            arrive(next,old,side);
            assertEquals(partial,old.y,0);
            assertEquals(TOP,next.y,0);
            assertEquals(next.slotBottom+GAP,old.slotTop,.01);
            settle(old);
            assertEquals(y,liveStrip(rotation,side,8000));
            old.hide(); next.hide(); slots.rail.clear();
        }
        assertEquals(4,frames);
    }

    @Test public void returningHandleBelowTheColumnDoesNotReverseTheLoan() {
        Motion lower=parked(0,1),upper=parked(0,1),next=new Motion(1.75f,slots);
        settle(lower);
        float oldBottom=lower.slotBottom;
        var hint=new EdgeSlots.Advance(43,new Object(),landing(0,1));
        assertTrue(slots.advanceRoom(hint,0,true));
        lower.step(60_000_000L); upper.step(60_000_000L);
        int y=liveStrip(0,1,8000);
        assertTrue(slots.adoptRoom(43,hint.token(),next,hint.stage()));
        arrive(next,upper,1);
        assertEquals(TOP,next.y,0);
        assertEquals(next.slotBottom+GAP,upper.slotTop,.01);
        assertEquals(oldBottom+GAP,lower.slotTop,.01);
        assertEquals(3,frames);
        settle(lower); settle(upper);
        assertEquals(y,liveStrip(0,1,8000));
    }

    @Test public void aHandleThatOnlyBlocksTheLastPeerVetoesTheEntireLoan() {
        Motion lower=parked(0,1),upper=parked(0,1);
        settle(lower);
        float before=lower.y;
        assertEquals(799,liveStrip(0,1,4500));
        var hint=new EdgeSlots.Advance(43,new Object(),landing(0,1));
        assertFalse(slots.predictRoom(hint,0,false));
        assertEquals(1,frames);
        assertEquals(before,lower.projectedY,0);
        assertEquals(TOP,upper.projectedY,0);
        assertTrue(slots.advanceRoom(hint,0,true));
        upper.step(70_000_000L); lower.step(70_000_000L);
        Motion next=new Motion(1.75f,slots);
        assertTrue(slots.adoptRoom(43,hint.token(),next,hint.stage()));
        arrive(next,upper,1);
        settle(lower); settle(upper);
        assertEquals(before,lower.y,0);
        assertEquals(TOP,upper.y,0);
        assertFalse(next.slotRightEdge && next.y==TOP);
    }

    @Test public void portraitPreviewNeedsTheEntirePixelGutterAndCanBeCancelled() {
        Motion p=parked(0,1);
        var hint=new EdgeSlots.Advance(43,new Object(),landing(0,1));
        // Projected bottom 633.52 rounds out to 634. Keep all 11 px clear.
        assertEquals(644,liveStrip(0,1,3693));
        assertFalse(slots.predictRoom(hint,0,false));
        assertEquals(645,liveStrip(0,1,3698));
        assertTrue(slots.predictRoom(hint,0,false));
        p.step(50_000_000L);
        assertTrue(p.y>TOP);
        slots.expireRoom(hint);
        settle(p);
        assertEquals(TOP,p.y,0);
        assertEquals(TOP,p.slotTop,0);
        assertNull(slots.borrow(p,210));
    }

    @Test public void displayChangeWithUnchangedWorkAreaRevokesPreviewBeforeCommit() {
        Motion peer=parked(0,1),fresh=new Motion(1.75f,slots);
        var hint=new EdgeSlots.Advance(43,new Object(),landing(0,1));
        liveStrip(0,1,8000);
        assertTrue(slots.advanceRoom(hint,0,false));
        peer.step(70_000_000L);
        assertTrue(slots.adoptRoom(43,hint.token(),fresh,hint.stage()));
        fresh.sync(0,49,1200,1822,(int)peer.w,(int)peer.h,241,120,1200,1950);
        assertTrue(fresh.reserveCorner(1));
        settle(peer);
        assertEquals(TOP,peer.slotTop,0);
        assertEquals(TOP,peer.y,0);
        assertFalse(fresh.slotRightEdge && fresh.y==TOP);
    }

    @Test public void onlyDepartingHandleCanLendItsOldStripAndCannotOverrideCurrentRail() {
        for (int live=0;live<2;live++) {
            Motion p=parked(0,1),next=new Motion(1.75f,slots);
            Object token=new Object();
            RecentLanding.Stage stage=landing(0,1);
            EdgeSlots.Advance hint=new EdgeSlots.Advance(45,token,stage);
            assertTrue(slots.railY(1200,1920,0,0,1.75f)>=0);
            assertTrue(slots.rail.blocks(p,true,p.slotLeft,p.slotRight));
            assertFalse(slots.advanceRoom(hint,0,false));
            assertTrue(slots.advanceRoom(hint,0,true));
            p.step(90_000_000L);
            assertTrue(p.y>TOP);
            assertTrue(slots.adoptRoom(45,token,next,stage));
            if (live==0) slots.rail.clear();
            arrive(next,p,1);
            settle(p);
            if (live==0) {
                assertEquals(TOP,next.y,0);
                assertEquals(next.slotBottom+GAP,p.y,.01);
            } else {
                assertEquals(TOP,p.y,0);
                assertFalse(next.slotRightEdge && next.y==TOP);
            }
            p.hide(); next.hide();
            slots.rail.clear();
        }
    }

    @Test public void settledSwipeLendsTheColumnUntilOrganizerAdoptsItsOwnToken() {
        for (int rotation=0;rotation<=1;rotation++) {
            Motion lower=parked(rotation,1),upper=parked(rotation,1);
            settle(lower);
            Motion incoming=new Motion(1.75f,slots);
            Object token=new Object();
            RecentLanding.Stage spec=landing(rotation,1);
            EdgeSlots.Advance hint=new EdgeSlots.Advance(42,token,spec);
            frames=0;
            assertTrue(slots.advanceRoom(hint,0));
            assertFalse(slots.advanceRoom(hint,0));
            assertEquals(2,frames);
            upper.step(160_000_000L); lower.step(160_000_000L);
            float previous=upper.y;
            assertTrue(previous>TOP);
            assertEquals(TOP,upper.slotTop,0);
            RecentLanding.Stage next=RecentLanding.geometry(0,rotation,
                    rotation==0?1200:1920,rotation==0?1920:1200,1.75f,1,spec.at()+190);
            assertTrue(slots.adoptRoom(42,token,incoming,next));
            slots.expireRoom(hint);
            assertFalse(slots.adoptRoom(42,token,incoming,next));
            assertEquals(previous,upper.y,0);
            arrive(incoming,upper,1);
            settle(upper); settle(lower);
            assertEquals(2,frames);
            assertEquals(TOP,incoming.y,0);
            assertEquals(incoming.slotBottom+GAP,upper.y,.01);
            assertEquals(upper.slotBottom+GAP,lower.y,.01);
            lower.hide(); upper.hide(); incoming.hide();
        }
    }

    @Test public void mismatchedAndLateAppearanceCannotClaimAnEarlierGesture() {
        for (int invalid=0;invalid<8;invalid++) {
            Motion p=parked(0,1),incoming=new Motion(1.75f,slots);
            Object token=new Object();
            RecentLanding.Stage spec=landing(0,1);
            EdgeSlots.Advance hint=new EdgeSlots.Advance(42,token,spec);
            assertTrue(slots.advanceRoom(hint,0));
            p.step(80_000_000L);
            float y=p.y;
            RecentLanding.Stage next=new RecentLanding.Stage(invalid==2 ? 1 : 0,
                    invalid==3 ? 1 : 0,spec.width()+(invalid==4 ? 2 : 0),spec.height(),
                    invalid==5 ? 0 : 1,spec.at()+(invalid==6 ? 241 : invalid==7 ? -1 : 150));
            assertFalse(slots.adoptRoom(invalid==0 ? 7 : 42,invalid==1 ? new Object() : token,
                    incoming,next));
            assertEquals(y,p.y,0);
            assertEquals(TOP,p.projectedY,0);
            assertFalse(slots.adoptRoom(42,token,incoming,spec));
            settle(p);
            assertEquals(TOP,p.y,0);
            p.hide();
        }
    }

    @Test public void onlyTheMovingPeersCanBorrowADragBeforeAppearance() {
        Motion bottom=parked(0,1),top=parked(0,1),next=new Motion(1.75f,slots);
        settle(bottom);
        Object token=new Object();
        RecentLanding.Stage stage=landing(0,1);
        EdgeSlots.Advance hint=new EdgeSlots.Advance(42,token,stage);
        assertNull(slots.borrow(top,140));
        assertTrue(slots.predictRoom(hint,0,false));
        assertNull(slots.borrow(next,180));
        assertNull(slots.borrow(top,139));
        assertNotNull(slots.borrow(bottom,241));
        bottom.step(110_000_000L);
        bottom.beginMove(false);
        assertNull(slots.borrow(bottom,242));
        assertNotNull(slots.borrow(top,242));
        assertNotNull(slots.settleRoom(hint,1,268));
        assertNotNull(slots.borrow(top,268));
        assertNull(slots.borrow(top,269+EdgeSlots.Advance.HOLD));
        assertTrue(slots.adoptRoom(42,token,next,new RecentLanding.Stage(stage.user(),0,
                stage.width(),stage.height(),1,332)));
        assertNull(slots.borrow(top,333));
        arrive(next,top,1);
        assertEquals(TOP,next.slotTop,.01);
        assertTrue(top.slotTop>TOP);
    }

    @Test public void tapRejoinsTheProjectionButCannotCommitTheColumn() {
        for (int rot=0;rot<2;rot++) {
            Motion a=parked(rot,1),b=parked(rot,1),c=new Motion(1.75f,slots);
            settle(a);
            float before=a.slotTop;
            var hint=new EdgeSlots.Advance(42,new Object(),landing(rot,1));
            assertTrue(slots.predictRoom(hint,0,false));
            a.step(110_000_000L);
            float target=a.projectedY;
            var tap=slots.borrow(a,250);
            assertNotNull(tap);
            a.beginMove(false);
            assertEquals(before,a.projectedY,0);
            assertNotNull(slots.settleRoom(hint,1,282));
            tap.releaseTap();
            assertEquals(target,a.projectedY,0);
            assertEquals(before,a.slotTop,0);
            assertFalse(tap.finished);
            a.resumeMini(180_000_000L);
            a.step(220_000_000L);
            assertTrue(a.y>before);
            assertTrue(slots.adoptRoom(42,hint.token(),c,new RecentLanding.Stage(
                    0,rot,(int)b.w,(int)b.h,1,451)));
            assertFalse(tap.finished);
            arrive(c,b,1);
            assertTrue(tap.finished && tap.landed);
            assertEquals(target,a.slotTop,0);
            assertEquals(TOP,c.slotTop,0);
            assertTrue(b.slotTop>TOP && b.slotTop<a.slotTop);
            a.hide(); b.hide(); c.hide();
        }
    }

    @Test public void abortedTapCannotMoveAnotherPreviewOrClaimFocus() {
        Motion a=parked(0,1);
        var hint=new EdgeSlots.Advance(42,new Object(),landing(0,1));
        assertTrue(slots.predictRoom(hint,0,false));
        var tap=slots.borrow(a,200);
        a.beginMove(false);
        slots.expireRoom(hint);
        assertTrue(tap.finished);
        assertFalse(tap.landed);
        tap.releaseTap();
        assertEquals(TOP,a.projectedY,0);
        assertTrue(slots.predictRoom(hint,0,false));
        var fresh=slots.borrow(a,205);
        assertNotSame(fresh,tap);
        a.beginMove(false);
        tap.releaseTap();
        assertTrue(fresh.held);
        assertEquals(TOP,a.projectedY,0);
    }

    @Test public void wakeOnceOnlyOnRealResolutionOrRollback() {
        for (int step=0;step<3;step++) {
            Motion a=parked(0,1),c=new Motion(1.75f,slots);
            var hint=new EdgeSlots.Advance(42,new Object(),landing(0,1));
            assertTrue(slots.predictRoom(hint,0,false));
            var tap=slots.borrow(a,200);
            a.beginMove(false);
            tap.releaseTap();
            int[] signals={0};
            assertTrue(tap.observe(()->signals[0]++));
            assertFalse(tap.observe(()->fail("replaced")));
            assertNotNull(slots.settleRoom(hint,1,255));
            assertTrue(slots.adoptRoom(42,hint.token(),c,new RecentLanding.Stage(
                    0,0,(int)a.w,(int)a.h,1,341)));
            assertEquals(0,signals[0]);
            if (step==2) tap.detach();
            if (step==1) slots.cancelRoom(c);
            else arrive(c,a,1);
            slots.cancelRoom(c);
            assertEquals(step==2 ? 0 : 1,signals[0]);
            assertTrue(tap.finished);
            assertEquals(step!=1,tap.landed);
            assertFalse(tap.observe(()->fail("stale")));
            a.hide(); c.hide();
        }
    }

    @Test public void lostAdvanceCannotSuppressLaterFocus() {
        Motion p=parked(1,1);
        EdgeSlots.Advance hint=new EdgeSlots.Advance(42,new Object(),landing(1,1));
        assertTrue(slots.predictRoom(hint,0,false));
        assertNotNull(slots.borrow(p,220));
        slots.expireRoom(hint);
        assertNull(slots.borrow(p,221));
    }

    @Test public void expiredPreviewDoesNotPullAHeldPeerOrAReplacement() {
        Motion p=parked(0,1);
        Object token=new Object();
        EdgeSlots.Advance hint=new EdgeSlots.Advance(42,token,landing(0,1));
        assertFalse(slots.advanceRoom(new EdgeSlots.Advance(42,token,landing(0,0)),0));
        assertTrue(slots.advanceRoom(hint,0));
        p.step(Long.MAX_VALUE);
        assertTrue(p.y>TOP);
        slots.expireRoom(hint);
        settle(p);
        assertEquals(TOP,p.y,0);
        EdgeSlots.Advance second=new EdgeSlots.Advance(42,token,landing(0,1));
        assertTrue(slots.advanceRoom(second,0));
        slots.expireRoom(hint);
        assertTrue(p.projectedY>TOP);
        p.step(90_000_000L);
        float y=p.y;
        p.beginMove(false);
        slots.revokeAdvance();
        assertFalse(p.animating());
        assertEquals(y,p.y,0);
        assertEquals(TOP,p.slotTop,0);
        assertFalse(slots.adoptRoom(42,token,new Motion(1.75f,slots),landing(0,1)));
    }

    @Test public void thirdArrivalRunsBothPeersOnOneClockAndCommitsInOrder() {
        for (int r=0;r<=1;r++) for (int side=0;side<=1;side++) {
            Motion lower=parked(r,side),upper=parked(r,side),fresh=new Motion(1.75f,slots);
            settle(lower);
            float pitch=lower.slotTop-TOP;
            frames=0;
            assertTrue(slots.stageRoom(fresh,landing(r,side),13_000_000L));
            assertEquals(2,frames);
            assertEquals(TOP,upper.slotTop,0);
            assertEquals(TOP+pitch,lower.slotTop,.01);
            assertNotNull(upper.roomTrack());
            assertNotNull(lower.roomTrack());
            for (int i=1;i<=11;i++) {
                upper.step(13_000_000L+i*16_666_667L);
                lower.step(13_000_000L+i*16_666_667L);
                assertEquals(upper.y+pitch,lower.y,.01);
                if (i==5) {
                    assertTrue(upper.y>TOP && upper.y<TOP+pitch);
                    arrive(fresh,upper,side);
                    assertEquals(TOP,fresh.y,.01);
                    assertEquals(TOP+pitch,upper.slotTop,.01);
                    assertEquals(TOP+2*pitch,lower.slotTop,.01);
                }
            }
            slots.cancelRoom(fresh);
            assertEquals(2,frames);
            settle(lower); settle(upper);
            lower.hide(); upper.hide(); fresh.hide();
        }
    }

    @Test public void previewConsumesOnlyTheMissingPartOfTheGap() {
        Motion lower=parked(1,1),upper=parked(1,1),fresh=new Motion(1.75f,slots);
        settle(lower);
        float pitch=lower.slotTop-TOP;
        moveRight(lower,539);
        float before=lower.slotTop;
        assertEquals(539,Math.round(before));
        frames=0;
        assertTrue(slots.stageRoom(fresh,landing(1,1),0));
        assertEquals(before,lower.slotTop,0);
        assertEquals(TOP+2*pitch,lower.projectedY,.01);
        assertEquals(2,frames);
        upper.step(64_000_000L); lower.step(64_000_000L);
        assertTrue(lower.y>before && lower.y<lower.projectedY);
        slots.cancelRoom(fresh);
        assertEquals(4,frames);
        settle(upper); settle(lower);
        assertEquals(TOP,upper.y,0);
        assertEquals(before,lower.y,0);
        moveRight(lower,720);
        float far=lower.slotTop;
        assertEquals(720,Math.round(far));
        frames=0;
        assertTrue(slots.stageRoom(fresh,landing(1,1),0));
        assertEquals(1,frames);
        assertFalse(lower.animating());
        arrive(fresh,upper,1);
        assertEquals(far,lower.slotTop,0);
    }

    @Test public void thirdArrivalDoesNotStartHalfOfABlockedShift() {
        Motion lower=parked(1,1),upper=parked(1,1),fresh=new Motion(1.75f,slots);
        settle(lower);
        frames=0;
        lower.canShift=()->false;
        assertFalse(slots.stageRoom(fresh,landing(1,1),0));
        lower.canShift=()->true;
        lower.slotUser=10;
        assertFalse(slots.stageRoom(fresh,landing(1,1),0));
        lower.slotUser=0;
        lower.slotRotation=0;
        assertFalse(slots.stageRoom(fresh,landing(1,1),0));
        assertEquals(0,frames);
        assertEquals(TOP,upper.projectedY,0);
        assertFalse(upper.animating());
    }

    @Test public void holdingEitherPeerDoesNotStealTheCornerOrReplayItsMotionOnAbort() {
        for (int action=0;action<4;action++) {
            Motion lower=parked(0,1),upper=parked(0,1),fresh=new Motion(1.75f,slots);
            settle(lower);
            float pitch=lower.slotTop-TOP;
            assertTrue(slots.stageRoom(fresh,landing(0,1),0));
            upper.step(100_000_000L); lower.step(100_000_000L);
            Motion held=(action%2==0) ? lower : upper;
            Motion other=held==lower ? upper : lower;
            float touch=held.y;
            held.beginMove(false);
            held.canShift=()->false;
            if (action<2) {
                arrive(fresh,upper,1);
                assertEquals(TOP,fresh.y,0);
                assertEquals(TOP+pitch,upper.slotTop,.01);
                assertEquals(TOP+2*pitch,lower.slotTop,.01);
            } else {
                slots.cancelRoom(fresh);
                assertEquals(TOP,upper.slotTop,0);
                assertEquals(TOP+pitch,lower.slotTop,.01);
            }
            settle(other);
            assertFalse(held.animating());
            assertEquals(touch,held.y,0);
            held.drag(Motion.Grip.MOVE,0,55);
            assertEquals(touch+55,held.y,.01);
            lower.hide(); upper.hide(); fresh.hide();
        }
    }

    @Test public void lowerDragReleasedBeforeIncomingDockKeepsTheUpperPreview() {
        for (int side=0;side<=1;side++) for (boolean abort:new boolean[]{false,true}) {
            Motion low=parked(1,side),high=parked(1,side),fresh=new Motion(1.75f,slots);
            settle(low);
            float original=low.slotTop;
            var hint=new EdgeSlots.Advance(42,new Object(),landing(1,side));
            assertTrue(slots.predictRoom(hint,0,false));
            var loan=slots.borrow(low,220);
            assertNotNull(loan);
            low.step(90_000_000L);
            low.beginMove(false);
            low.canShift=()->false;
            high.step(500_000_000L);
            var accepted=slots.settleRoom(hint,side,270);
            assertTrue(slots.adoptRoom(42,hint.token(),fresh,accepted.stage()));
            float dy=792-low.y;
            low.drag(Motion.Grip.MOVE,0,dy);
            low.end(Motion.Grip.MOVE,side==1 ? 1787 : 133,890,0,dy,0,0,false,470_000_000L);
            assertEquals(792,low.slotTop,1);
            assertTrue(loan.independent);
            if (abort) slots.cancelRoom(fresh);
            else {
                arrive(fresh,high,side);
                assertEquals(TOP,fresh.slotTop,0);
            }
            settle(high); settle(low);
            assertEquals(abort ? TOP : original,high.slotTop,.01);
            assertEquals(792,low.slotTop,1);
            assertTrue(loan.finished);
            low.hide(); high.hide(); fresh.hide();
        }
    }

    @Test public void portraitLowerDragRechecksTheStripAtTheActualDrop() {
        for (int side=0;side<=1;side++) for (boolean blocked:new boolean[]{false,true}) {
            Motion low=parked(0,side),high=parked(0,side),fresh=new Motion(1.75f,slots);
            settle(low);
            assertEquals(1471,liveStrip(0,side,8000));
            var hint=new EdgeSlots.Advance(42,new Object(),landing(0,side));
            assertTrue(slots.predictRoom(hint,0,false));
            var loan=slots.borrow(low,220);
            assertNotNull(loan);
            low.step(90_000_000L);
            low.beginMove(false);
            low.canShift=()->false;
            high.step(500_000_000L);
            var accepted=slots.settleRoom(hint,side,270);
            assertTrue(slots.adoptRoom(42,hint.token(),fresh,accepted.stage()));
            float dy=(blocked ? 1280 : 1010)-low.y;
            low.drag(Motion.Grip.MOVE,0,dy);
            low.end(Motion.Grip.MOVE,side==1 ? 1067 : 133,low.y+100,0,dy,0,0,false,470_000_000L);
            assertTrue(loan.finished);
            assertEquals(!blocked,loan.independent);
            assertTrue(low.slotBottom+11<=1471 || low.slotTop>=1612);
            if (blocked) assertEquals(TOP,high.projectedY,0);
            else {
                assertEquals(1010,low.slotTop,1);
                arrive(fresh,high,side);
                assertEquals(TOP,fresh.slotTop,0);
                assertEquals(fresh.slotBottom+GAP,high.slotTop,.01);
            }
            low.hide(); high.hide(); fresh.hide(); slots.rail.clear();
        }
    }

    @Test public void overlappingOrCrossEdgeReleaseDoesNotKeepAnUnsafePreview() {
        for (int x:new int[]{133,1787}) {
            Motion low=parked(1,1),high=parked(1,1),fresh=new Motion(1.75f,slots);
            settle(low);
            var hint=new EdgeSlots.Advance(42,new Object(),landing(1,1));
            assertTrue(slots.predictRoom(hint,0,false));
            var loan=slots.borrow(low,220);
            low.step(90_000_000L);
            low.beginMove(false);
            var accepted=slots.settleRoom(hint,1,270);
            assertTrue(slots.adoptRoom(42,hint.token(),fresh,accepted.stage()));
            float dx=x-1787,dy=(x==133 ? 792 : 500)-low.y;
            low.drag(Motion.Grip.MOVE,dx,dy);
            low.end(Motion.Grip.MOVE,x,low.y+100,dx,dy,0,0,false,470_000_000L);
            assertTrue(loan.finished);
            assertFalse(loan.independent);
            assertEquals(TOP,high.projectedY,0);
            low.hide(); high.hide(); fresh.hide();
        }
    }

    @Test public void lostPeerOrDifferentLandingRevokesEveryPreview() {
        for (int action=0;action<3;action++) {
            Motion lower=parked(1,1),upper=parked(1,1),fresh=new Motion(1.75f,slots);
            settle(lower);
            float original=lower.slotTop;
            assertTrue(slots.stageRoom(fresh,landing(1,1),0));
            upper.step(75_000_000L); lower.step(75_000_000L);
            if (action==0) upper.hide();
            if (action==1) layout(upper,true);
            if (action==2) arrive(fresh,upper,0);
            slots.cancelRoom(fresh);
            settle(lower);
            assertEquals(original,lower.y,.01);
            if (action==2) { settle(upper); assertEquals(TOP,upper.y,.01); }
            lower.hide(); upper.hide(); fresh.hide();
        }
    }

    @Test public void fullColumnKeepsAllReservationsAndUsesOrdinaryPlacement() {
        Motion a=parked(1,1),b=parked(1,1);
        settle(a);
        Motion c=parked(1,1);
        settle(a); settle(b);
        Motion fresh=new Motion(1.75f,slots);
        frames=0;
        assertFalse(slots.stageRoom(fresh,landing(1,1),0));
        assertEquals(0,frames);
        arrive(fresh,c,1);
        assertFalse(fresh.slotRightEdge);
        assertEquals(TOP,c.y,0);
    }

    @Test public void appearedWindowAndMiniShareOneSpringUntilRealDock() {
        for (int r=0;r<=1;r++) for (int side=0;side<=1;side++) {
            Motion old=parked(r,side),fresh=new Motion(1.75f,slots);
            frames=0;
            assertTrue(slots.stageRoom(fresh,landing(r,side),0));
            assertFalse(slots.stageRoom(fresh,landing(r,side),0));
            assertEquals(TOP,old.slotTop,0);
            old.step(70_000_000L);
            assertTrue(old.y>TOP && old.y<old.projectedY);
            float mid=old.y;
            fresh.w=old.w; fresh.h=old.h; fresh.slotRotation=r;
            layout(fresh,r==0);
            assertTrue(fresh.reserveCorner(side));
            slots.cancelRoom(fresh);
            assertEquals(1,frames);
            assertEquals(mid,old.y,0);
            assertEquals(TOP,fresh.y,.01);
            old.step(130_000_000L);
            assertTrue(old.y>mid);
            settle(old);
            assertEquals(fresh.slotBottom+GAP,old.y,.01);
            fresh.hide(); old.hide();
        }
    }

    @Test public void abortedLaunchReversesFromSampleNotDestination() {
        Motion old=parked(1,1),fresh=new Motion(1.75f,slots);
        assertTrue(slots.stageRoom(fresh,landing(1,1),0));
        old.step(80_000_000L);
        float mid=old.y;
        slots.cancelRoom(old);
        assertEquals(1,frames);
        slots.cancelRoom(fresh);
        slots.cancelRoom(fresh);
        assertEquals(2,frames);
        assertEquals(mid,old.y,0);
        old.step(40_000_000L);
        assertTrue(old.y<mid && old.y>TOP);
        settle(old);
        assertEquals(TOP,old.y,0);
    }

    @Test public void lateAbortNeverPullsAGrabbedOrRotatedMini() {
        for(int action=0;action<3;action++) {
            Motion old=parked(1,1),fresh=new Motion(1.75f,slots);
            frames=0;
            assertTrue(slots.stageRoom(fresh,landing(1,1),0));
            old.step(65_000_000L);
            if (action==0) old.begin();
            if (action==1) layout(old,true);
            if (action==2) old.hide();
            float y=old.y;
            slots.cancelRoom(fresh);
            assertEquals(1,frames);
            assertFalse(old.animating());
            assertEquals(y,old.y,0);
            old.hide();
        }
    }

    @Test public void noAdvanceForBusyWrongSideUserRotationOrKeyboard() {
        Motion old=parked(1,1),fresh=new Motion(1.75f,slots);
        assertFalse(slots.stageRoom(fresh,landing(1,0),0));
        assertFalse(slots.stageRoom(fresh,landing(0,1),0));
        old.slotUser=10;
        assertFalse(slots.stageRoom(fresh,landing(1,1),0));
        old.slotUser=0;
        old.canShift=()->false;
        assertFalse(slots.stageRoom(fresh,landing(1,1),0));
        old.canShift=()->true;
        slots.keyboard(700);
        assertFalse(slots.stageRoom(fresh,landing(1,1),0));
        assertEquals(0,frames);
    }

    @Test public void keyboardRevokesStageBeforeReprojection() {
        Motion old=parked(1,1),fresh=new Motion(1.75f,slots);
        assertTrue(slots.stageRoom(fresh,landing(1,1),0));
        old.step(50_000_000L);
        slots.keyboard(600);
        slots.cancelRoom(fresh);
        slots.keyboard(Integer.MAX_VALUE);
        settle(old);
        assertEquals(TOP,old.y,0);
        assertEquals(2,frames);
    }

    @Test public void busyOpenDoesNotSpendTheEntireShiftOnTheNextFrame() {
        for(int r=0;r<=1;r++) {
            Motion p=parked(r,1),fresh=new Motion(1.75f,slots);
            assertTrue(slots.stageRoom(fresh,landing(r,1),0));
            float step=p.projectedY-p.y,prior=p.y;
            for(int time:new int[]{16,68,85,102,118,135,152,169,186,201}) {
                if (time==102) {
                    fresh.w=p.w; fresh.h=p.h; fresh.slotRotation=r;
                    layout(fresh,r==0);
                    assertTrue(fresh.reserveCorner(1));
                }
                p.stepFrame(time*1_000_000L);
                assertTrue(p.y>=prior && p.y-prior<.23f*step);
                prior=p.y;
            }
            assertFalse(p.animating());
            assertEquals(TOP+step,p.y,.01);
            p.hide(); fresh.hide();
        }
    }

    @Test public void lateRoomPulseStillEndsAtOriginalDeadline() {
        Motion p=parked(1,1),fresh=new Motion(1.75f,slots);
        assertTrue(slots.stageRoom(fresh,landing(1,1),0));
        p.stepFrame(145_000_000L);
        float first=p.y;
        assertTrue(first>TOP && first<p.projectedY);
        p.stepFrame(145_000_000L);
        assertEquals(first,p.y,0);
        p.stepFrame(200_000_000L);
        assertEquals(p.projectedY,p.y,0);
        assertFalse(p.animating());
        slots.cancelRoom(fresh);
        settle(p);
        assertEquals(TOP,p.y,0);
    }

    @Test public void pairPostsOnceAndLeaderCanLeaveBeforeTheLastPulse() {
        Motion low=parked(0,1),high=parked(0,1);
        settle(low);
        float pitch=low.y-high.y;
        frames=0;
        slots.driveColumn=chain->{
            assertSame(low,chain.peer);
            assertSame(high,chain.above.peer);
            assertNull(chain.above.above);
            return true;
        };
        assertTrue(slots.stageRoom(new Motion(1.75f,slots),landing(0,1),0));
        assertEquals(0,frames);
        Motion.Linked a=low.roomTrack(),b=high.roomTrack();
        Motion.Linked.Column pair=new Motion.Linked.Column(new Motion.Linked[]{a,b});
        float[] pose=new float[2];
        assertTrue(pair.submit(0,(mask,y)->fail()));
        assertTrue(pair.submit(33_000_000L,(mask,y)->{
            assertEquals(3,mask);
            assertEquals(pitch,y[0]-y[1],.01f);
            assertTrue(y[1]>TOP);
            System.arraycopy(y,0,pose,0,2);
        }));
        assertTrue(pair.submit(33_000_000L,(mask,y)->fail()));
        low.reclaim(a);
        assertEquals(pose[0],low.y,0);
        assertFalse(pair.submit(200_000_000L,(mask,y)->{
            assertEquals(2,mask);
            assertEquals(high.projectedY,y[1],0);
        }));
        high.reclaim(b);
        assertFalse(high.animating());
        assertEquals(pose[0],low.y,0);
        assertFalse(pair.submit(233_000_000L,(mask,y)->fail()));
    }

    @Test public void failedGroupWritePublishesNeitherPeer() {
        Motion low=parked(1,1),high=parked(1,1);
        settle(low);
        frames=0;
        slots.driveColumn=chain->false;
        assertTrue(slots.stageRoom(new Motion(1.75f,slots),landing(1,1),0));
        assertEquals(2,frames);
        Motion.Linked a=low.roomTrack(),b=high.roomTrack();
        Motion.Linked.Column pair=new Motion.Linked.Column(new Motion.Linked[]{a,b});
        float[] pose=new float[2];
        assertTrue(pair.submit(20_000_000L,(mask,y)->System.arraycopy(y,0,pose,0,2)));
        try {
            pair.submit(70_000_000L,(mask,y)->{throw new IllegalStateException();});
            fail();
        } catch (IllegalStateException expected) {}
        high.reclaim(b);
        low.reclaim(a);
        assertEquals(pose[0],low.y,0);
        assertEquals(pose[1],high.y,0);
        assertFalse(pair.submit(85_000_000L,(mask,y)->fail()));
    }

    @Test public void columnRejectsReusedOrUnrelatedTracks() {
        Motion p=parked(1,1);
        assertTrue(slots.stageRoom(new Motion(1.75f,slots),landing(1,1),0));
        Motion.Linked a=p.roomTrack(),b=p.roomTrack();
        Motion.Linked x=new Motion.Linked(0,200_000_000L,60,0,10);
        assertTrue(a.submit(16_000_000L,y->{}));
        for (Motion.Linked invalid:new Motion.Linked[]{b,x,a}) {
            try {
                new Motion.Linked.Column(new Motion.Linked[]{b,invalid});
                fail();
            } catch (IllegalArgumentException expected) {}
        }
    }

    @Test public void peerTrackReclaimsOnlySubmittedTranslation() {
        Motion p=parked(1,1),fresh=new Motion(1.75f,slots);
        assertNull(p.roomTrack());
        assertTrue(slots.stageRoom(fresh,landing(1,1),0));
        Motion.Linked track=p.roomTrack();
        assertNotNull(track);
        assertTrue(track.vertical);
        float[] y={TOP};
        assertFalse(track.prime(1,x->fail()));
        assertTrue(track.submit(16_000_000L,x->y[0]=x));
        assertTrue(track.submit(16_000_000L,x->fail()));
        assertTrue(track.submit(33_000_000L,x->y[0]=x));
        assertTrue(y[0]>TOP && y[0]<p.projectedY);
        assertEquals(TOP,p.y,0);
        try {
            track.submit(50_000_000L,x->{throw new IllegalStateException();});
            fail();
        } catch (IllegalStateException expected) {}
        p.reclaim(track);
        assertEquals(y[0],p.y,0);
        assertFalse(track.submit(66_000_000L,x->fail()));
        p.stepFrame(66_000_000L);
        assertTrue(p.y>y[0]);
        settleAfterAbort(p,fresh);
    }

    private void settleAfterAbort(Motion p,Motion incoming) {
        slots.cancelRoom(incoming);
        settle(p);
        assertEquals(TOP,p.y,0);
    }

    @Test public void cancelStopsWriterBeforeReversingAndNeverReplaysItsFrame() {
        Motion p=parked(1,1),fresh=new Motion(1.75f,slots);
        assertTrue(slots.stageRoom(fresh,landing(1,1),0));
        Motion.Linked track=p.roomTrack();
        float[] y={TOP};
        p.endRoom=()->p.reclaim(track);
        assertTrue(track.submit(25_000_000L,x->y[0]=x));
        slots.cancelRoom(fresh);
        assertEquals(y[0],p.y,0);
        assertFalse(track.submit(50_000_000L,x->fail()));
        assertNull(p.roomTrack());
        p.stepFrame(50_000_000L);
        assertTrue(p.y<y[0]);
        settle(p);
        assertEquals(TOP,p.y,0);
    }

    @Test public void matchingDockDoesNotInterruptOrRestartWorker() {
        Motion p=parked(1,1),fresh=new Motion(1.75f,slots);
        assertTrue(slots.stageRoom(fresh,landing(1,1),0));
        Motion.Linked track=p.roomTrack();
        float[] y={TOP};
        for(int i=1;i<=12;i++) {
            if (i==5) {
                fresh.w=p.w; fresh.h=p.h; fresh.slotRotation=1;
                layout(fresh,false);
                assertTrue(fresh.reserveCorner(1));
            }
            float prev=y[0];
            assertEquals(i<12,track.submit(i*16_666_667L,x->y[0]=x));
            assertTrue(y[0]>=prev && y[0]-prev<64);
        }
        p.reclaim(track);
        assertEquals(p.slotTop,p.y,0);
        assertEquals(y[0],p.y,0);
        assertFalse(p.animating());
        assertEquals(1,frames);
    }

    @Test public void fingerTakesPositionNotTheIncomingCorner() {
        for (int r=0;r<=1;r++) {
            Motion p=parked(r,1),fresh=new Motion(1.75f,slots);
            assertTrue(slots.stageRoom(fresh,landing(r,1),0));
            Motion.Linked lease=p.roomTrack();
            assertTrue(lease.submit(150_000_000L,x->{}));
            p.reclaim(lease);
            float y=p.y;
            p.beginMove(false);
            assertTrue(p.miniTranslationOnly());
            assertEquals(y,p.y,0);
            p.canShift=()->false;
            fresh.w=p.w; fresh.h=p.h; fresh.slotRotation=r;
            layout(fresh,r==0);
            assertTrue(fresh.reserveCorner(1));
            assertEquals(TOP,fresh.y,.01);
            assertEquals(fresh.slotBottom+GAP,p.slotTop,.01);
            assertEquals(y,p.y,0);
            assertFalse(p.animating());
            slots.cancelRoom(fresh);
            assertFalse(lease.submit(160_000_000L,x->fail()));
            p.drag(Motion.Grip.MOVE,0,190);
            assertEquals(y+190,p.y,.01);
            p.end(Motion.Grip.MOVE,1700,p.y+100,0,190,0,0,false,500_000_000L);
            settle(p);
            assertEquals(TOP,fresh.y,.01);
            fresh.hide(); p.hide();
        }
    }

    @Test public void replacementLayoutAfterPeerDownCannotClaimOldSlot() {
        Motion p=parked(1,1),fresh=new Motion(1.75f,slots);
        assertTrue(slots.stageRoom(fresh,landing(1,1),0));
        p.step(140_000_000L);
        p.begin();
        p.canShift=()->false;
        layout(p,false);
        fresh.w=p.w; fresh.h=p.h; fresh.slotRotation=1;
        layout(fresh,false);
        assertTrue(fresh.reserveCorner(1));
        assertEquals(TOP,p.y,.01);
        assertEquals(p.slotBottom+GAP,fresh.y,.01);
    }

    @Test public void occupiedCornerYieldsWithoutMovingAppBounds() {
        Motion old=mini(1);
        float home=old.homeY;
        Motion fresh=mini(1);
        assertEquals(TOP,fresh.y,.01);
        assertEquals(TOP,old.y,.01);
        assertTrue(old.animating());
        old.followSlot();
        old.step(50_000_000L);
        assertTrue(old.y>TOP && old.y<old.slotTop);
        settle(old);
        assertEquals(fresh.slotBottom+GAP,old.y,.01);
        assertEquals(home,old.homeY,0);
        assertEquals(1,frames);
    }

    @Test public void chainIsAtomicAndFourthFallsBackAcrossDisplay() {
        Motion first=mini(1),second=mini(1);
        settle(first);
        Motion third=mini(1);
        assertEquals(3,frames);
        settle(first); settle(second);
        assertEquals(third.slotBottom+GAP,second.y,.01);
        assertEquals(second.slotBottom+GAP,first.y,.01);
        Motion fourth=mini(1);
        assertFalse(fourth.slotRightEdge);
        assertEquals(3,frames);
        assertEquals(TOP,third.y,.01);
    }

    @Test public void busyTailPreventsPartialChain() {
        Motion first=mini(1),second=mini(1);
        settle(first);
        first.canShift=()->false;
        Motion third=mini(1);
        assertEquals(TOP,second.y,.01);
        assertEquals(first.slotBottom+GAP,third.y,.01);
        assertEquals(1,frames);
    }

    @Test public void grabMidShiftAndCancelUsesNewReservation() {
        Motion old=mini(1),fresh=mini(1);
        old.step(70_000_000L);
        float rendered=old.y;
        old.begin();
        old.drag(Motion.Grip.MOVE,0,7);
        assertEquals(rendered+7,old.y,.05);
        old.cancel();
        assertEquals(fresh.slotBottom+GAP,old.y,.01);
        assertEquals(TOP,fresh.y,.01);
        assertEquals(1,frames);
    }

    private Motion withRail(boolean right) {
        Motion m=create();
        m.slotRotation=1;
        slots.rail.restore(right ? 0 : -3600);
        assertEquals(367,slots.railY(1920,1200,0,1,1.75f));
        return m;
    }

    private Motion placed(boolean right,float y) {
        Motion m=create();
        m.slotRotation=1;
        m.mode=Motion.Mode.MINI;
        m.scale=LiftDock.height(1920,1200,m.density)/m.h;
        assertTrue(slots.place(m,right,y,TOP,1081-m.h*m.scale,21,true));
        return m;
    }

    @Test public void aDropOnTheStripCannotStartAnUnusableNeighbourShift() {
        for (boolean right:new boolean[]{false,true}) {
            Motion old=withRail(right);
            assertTrue(old.reserveCorner(right ? 1 : 0));
            Motion next=placed(right,180);
            assertEquals(TOP,old.slotTop,.01);
            assertEquals(0,frames);
            assertEquals(508,next.slotTop,.01);
            assertEquals(right,next.slotRightEdge);
            assertEquals(367,slots.railY(1920,1200,0,1,1.75f));
            next.hide(); old.hide();
        }
    }

    @Test public void cornerShiftClearsTheWholeHandleOnEitherEdge() {
        for (boolean right:new boolean[]{false,true}) {
            Motion old=withRail(right);
            assertTrue(old.reserveCorner(right ? 1 : 0));
            Motion next=create();
            next.slotRotation=1;
            assertTrue(next.reserveCorner(right ? 1 : 0));
            assertEquals(TOP,next.slotTop,.01);
            assertEquals(508,old.slotTop,.01);
            settle(old);
            assertEquals(367,slots.railY(1920,1200,0,1,1.75f));
            assertEquals(right,old.slotRightEdge);
            old.hide(); next.hide();
        }
        assertEquals(2,frames);
    }

    @Test public void upwardShiftStopsAboveTheExpandedStrip() {
        Motion incoming=withRail(true);
        Motion old=placed(true,736);
        incoming.mode=Motion.Mode.MINI;
        incoming.scale=LiftDock.height(1920,1200,incoming.density)/incoming.h;
        assertTrue(slots.place(incoming,true,760,TOP,1081-incoming.h*incoming.scale,21,true));
        assertEquals(760,incoming.slotTop,.01);
        assertEquals(356,old.slotBottom,.01);
        assertEquals(1,frames);
        settle(old);
        assertEquals(367,slots.railY(1920,1200,0,1,1.75f));
    }

    @Test public void aFullColumnFallsBackWithoutShiftingAnyOfItsThreeWindows() {
        Motion first=withRail(true);
        assertTrue(first.reserveCorner(1));
        Motion second=placed(true,TOP);
        settle(first);
        Motion third=placed(true,TOP);
        settle(first); settle(second);
        assertEquals(3,frames);
        assertEquals(508,second.slotTop,.01);
        assertEquals(second.slotBottom+GAP,first.slotTop,.01);
        assertEquals(TOP,third.slotTop,.01);
        Motion fourth=placed(true,TOP);
        assertFalse(fourth.slotRightEdge);
        assertEquals(TOP,fourth.slotTop,.01);
        assertEquals(3,frames);
        assertEquals(367,slots.railY(1920,1200,0,1,1.75f));
    }

    @Test public void anOccupiedTailCancelsTheWholeShiftButNotTheDrop() {
        Motion first=withRail(true);
        assertTrue(first.reserveCorner(1));
        Motion second=placed(true,TOP);
        settle(first);
        first.canShift=()->false;
        Motion third=placed(true,TOP);
        assertEquals(1,frames);
        assertEquals(TOP,second.slotTop,.01);
        assertEquals(508,first.slotTop,.01);
        assertTrue(third.slotRightEdge);
        assertEquals(first.slotBottom+GAP,third.slotTop,.01);
    }

    @Test public void directionCostIncludesTheDistanceAcrossTheStrip() {
        withRail(true).hide();
        Motion old=placed(true,508);
        Motion incoming=placed(true,514);
        assertEquals(514,incoming.slotTop,.01);
        assertEquals(incoming.slotBottom+GAP,old.slotTop,.01);
        assertEquals(1,frames);
    }

    private Motion phoneMini() {
        Motion m=new Motion(2.5f,slots);
        m.sync(0,70,1080,2100,558,1080,261,575,1080,2160);
        m.canShift=()->true;
        m.slotShifted=()->{ frames++; m.resumeMini(0); };
        assertTrue(m.reserveCorner(1));
        return m;
    }

    @Test public void portraitPhoneKeepsTheLiveStripInPlaceEvenDuringReflow() {
        assertEquals(685,slots.railY(1080,2160,0,0,2.5f));
        slots.railChanged=()->assertEquals(685,slots.railY(1080,2160,0,0,2.5f));
        Motion a=phoneMini(),b=phoneMini();
        settle(a);
        Motion c=phoneMini();
        settle(a); settle(b);
        assertEquals(100,c.y,.01);
        assertEquals(345.1,b.y,.01);
        assertEquals(885,a.y,.01);
        assertEquals(3,frames);
    }

    @Test public void portraitPhoneDoesNotReserveAnInvisibleHandle() {
        slots.railY(1080,2160,0,0,2.5f);
        slots.rail.park();
        Motion a=phoneMini(),b=phoneMini();
        settle(a);
        Motion c=phoneMini();
        settle(a); settle(b);
        assertEquals(100,c.y,.01);
        assertEquals(345.1,b.y,.01);
        assertEquals(590.2,a.y,.01);
        assertEquals(3,frames);
    }

    @Test public void middleDropChoosesShorterUpOrDownPath() {
        Motion old=mini(1);
        moveRight(old,410);
        Motion incoming=mini(0);
        moveRight(incoming,470);
        settle(old);
        assertEquals(incoming.slotTop-GAP,old.slotBottom,.01);
        moveRight(incoming,100);
        settle(old);
        assertEquals(incoming.slotBottom+GAP,old.slotTop,.01);
        assertEquals(2,frames);
    }

    @Test public void simultaneousHitsCanSplitAroundDrop() {
        Motion upper=mini(1);
        moveRight(upper,215);
        Motion lower=mini(0);
        moveRight(lower,615);
        Motion incoming=mini(0);
        moveRight(incoming,410);
        settle(upper); settle(lower);
        assertEquals(410,incoming.y,.01);
        assertEquals(incoming.slotTop-GAP,upper.slotBottom,.01);
        assertEquals(incoming.slotBottom+GAP,lower.y,.01);
        assertEquals(2,frames);
    }

    @Test public void keyboardAndCrossProfileOrStalePeersDoNotShift() {
        for (int scenario=0;scenario<4;scenario++) {
            Motion old=mini(1);
            if (scenario==0) slots.keyboard(600);
            if (scenario==1) old.slotUser=1;
            if (scenario==2) old.slotRotation=3;
            if (scenario==3) old.canShift=()->false;
            Motion fresh=mini(1);
            assertEquals(TOP,old.slotTop,.01);
            assertTrue(fresh.slotTop>old.slotBottom);
            slots.keyboard(Integer.MAX_VALUE);
            old.hide(); fresh.hide();
        }
        assertEquals(0,frames);
    }

    @Test public void pinnedBubbleIsNeverDisplaced() {
        Motion tab=create();
        tab.begin();
        tab.end(Motion.Grip.MOVE,1919,460,0,0,0,0,false,0);
        settle(tab);
        assertEquals(Motion.Mode.TAB,tab.mode);
        float y=tab.y;
        Motion old=mini(1);
        mini(1);
        assertEquals(TOP,old.y,.01);
        assertEquals(y,tab.slotTop,.01);
        assertEquals(0,frames);
    }

    @Test public void activeAnimationIsNotRetargetedByNextRelease() {
        Motion old=mini(1),middle=mini(1),fresh=mini(1);
        assertTrue(old.animating());
        assertEquals(TOP,middle.slotTop,.01);
        assertEquals(old.slotBottom+GAP,fresh.slotTop,.01);
        assertEquals(1,frames);
    }

    @Test public void rotationAndImeRoundTripRetainYieldedCornerPitch() {
        Motion old=mini(1),fresh=mini(1),left=mini(0);
        settle(old);
        float y=old.y;
        for (boolean portrait:new boolean[]{true,false}) {
            layout(old,portrait); layout(fresh,portrait); layout(left,portrait);
            slots.keyboard(420);
            assertTrue(old.projectedY<old.slotTop);
            slots.keyboard(Integer.MAX_VALUE);
            assertEquals(fresh.slotBottom+GAP,old.projectedY,.05);
            assertEquals(TOP,left.y,.01);
        }
        assertEquals(y,old.y,.05);
        assertEquals(1,frames);
    }
}
