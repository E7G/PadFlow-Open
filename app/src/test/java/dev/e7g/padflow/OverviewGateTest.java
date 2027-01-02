package dev.e7g.padflow;

import org.junit.Test;
import static org.junit.Assert.*;

public final class OverviewGateTest {
    private static final class Phase {
        boolean mCallbacksRunning=true;
        long mLastFrameTimeNanos=92000000;
    }
    private static final class Writer { int mLastSequenceNumber; }
    private static final class Transform {
        Writer mSyncTransactionApplier=new Writer();
        Object mTargetSet=new Object();
    }
    private static final class Runner {
        Object mTargetTaskView;
        final Transform mLocalTransformParams=new Transform();
    }
    private static final class PassTest {
        final Runner runner=new Runner();
        final Phase clock=new Phase();
        final Transform local=runner.mLocalTransformParams;
        final OverviewGate.SpringPass gate=OverviewGate.SpringPass.bind(Phase.class,Runner.class,
                Transform.class,Writer.class,Object.class,Object.class);
        boolean repeat(long ms,float progress) {
            Object call=new Object();
            if (gate.duplicate(call,clock,runner,ms,progress)) return true;
            local.mSyncTransactionApplier.mLastSequenceNumber++;
            gate.finish(call,true);
            return false;
        }
    }

    @Test public void springOnlyMergesIdenticalProgressAndPoseInOneActiveFrame() {
        var t=new PassTest();
        assertFalse(t.repeat(16,.3f));
        assertTrue(t.repeat(16,.3f));
        assertFalse(t.repeat(16,Math.nextUp(.3f)));
        assertFalse(t.repeat(17,Math.nextUp(.3f)));
        t.clock.mLastFrameTimeNanos++;
        assertFalse(t.repeat(17,Math.nextUp(.3f)));
        t.clock.mCallbacksRunning=false;
        assertFalse(t.repeat(17,Math.nextUp(.3f)));
        t.clock.mCallbacksRunning=true;
        assertFalse(t.repeat(17,Math.nextUp(.3f)));
    }

    @Test public void interveningWriterTargetOrTaskCardInvalidatesSpringSubmission() {
        var t=new PassTest();
        assertFalse(t.repeat(12,.2f));
        t.local.mSyncTransactionApplier.mLastSequenceNumber++;
        assertFalse(t.repeat(12,.2f));
        Writer next=new Writer();
        next.mLastSequenceNumber=t.local.mSyncTransactionApplier.mLastSequenceNumber;
        t.local.mSyncTransactionApplier=next;
        assertFalse(t.repeat(12,.2f));
        t.local.mTargetSet=new Object();
        assertFalse(t.repeat(12,.2f));
        t.runner.mTargetTaskView=new Object();
        assertFalse(t.repeat(12,.2f));
        t.runner.mTargetTaskView=null;
        assertFalse(t.repeat(12,.2f));
        t.gate.clear();
        assertFalse(t.repeat(12,.2f));
    }

    @Test public void unfinishedFailedOrDirectSpringUpdatesDoNotSuppressRetries() {
        var t=new PassTest();
        for (int advance:new int[]{0,1,2}) {
            Object call=new Object();
            assertFalse(t.gate.duplicate(call,t.clock,t.runner,15,.25f));
            t.local.mSyncTransactionApplier.mLastSequenceNumber+=advance;
            assertFalse(t.gate.finish(call,advance!=1));
        }
        Object outer=new Object();
        assertFalse(t.gate.duplicate(outer,t.clock,t.runner,15,.25f));
        assertFalse(t.repeat(15,.25f));
        assertFalse(t.gate.finish(outer,true));
        assertFalse(t.repeat(15,.25f));
    }

    @Test public void terminalOrUnsupportedSpringPathsAlwaysPassThrough() {
        var t=new PassTest();
        for (float value:new float[]{-1,Float.NaN,1,1.05f}) {
            assertFalse(t.repeat(25,value));
            assertFalse(t.repeat(25,value));
        }
        t.local.mSyncTransactionApplier=null;
        assertFalse(t.gate.duplicate(new Object(),t.clock,t.runner,1,.5f));
        assertNull(OverviewGate.SpringPass.bind(Phase.class,Runner.class,Transform.class,
                Object.class,Object.class,Object.class));
    }

    private static class InputHost {
        private HandlerBase mInteractionHandler;
        private boolean mPassedPilferInputSlop,mPassedWindowMoveSlop,mPassedSlopOnThisGesture;
    }
    private static class HandlerBase { private Object mContainer; }
    private static class LauncherHandler extends HandlerBase {}
    private static class ShadowHandler extends HandlerBase { private Object mContainer; }
    private static class StaticHost {
        private HandlerBase mInteractionHandler;
        private static boolean mPassedPilferInputSlop;
        private boolean mPassedWindowMoveSlop,mPassedSlopOnThisGesture;
    }
    private static OverviewGate.InputAccess access() {
        return OverviewGate.InputAccess.bind(InputHost.class,LauncherHandler.class,HandlerBase.class,Object.class);
    }

    @Test public void phoneSlopAlwaysChecksTheThreeLiveBits() throws Exception {
        var input=access();
        var host=new InputHost();
        for (int i=7;i>=0;i--) {
            host.mPassedPilferInputSlop=(i&1)!=0;
            host.mPassedWindowMoveSlop=(i&2)!=0;
            host.mPassedSlopOnThisGesture=(i&4)!=0;
            assertEquals(i==7,input.passed(host));
        }
    }

    @Test public void phoneInputNeverRetainsHandlerOrOwnerBetweenEvents() throws Exception {
        var input=access();
        var host=new InputHost();
        assertTrue(input.matches(host));
        assertNull(input.current(host));
        host.mInteractionHandler=new LauncherHandler();
        assertTrue(input.handles(input.current(host)));
        Object previous=input.current(host);
        for (int i=0;i<2;i++) {
            Object owner=new Object();
            host.mInteractionHandler.mContainer=owner;
            assertSame(owner,input.owner(input.current(host)));
        }
        host.mInteractionHandler=new LauncherHandler();
        assertNotSame(previous,input.current(host));
        assertNull(input.owner(input.current(host)));
    }

    @Test public void phoneInputFallsBackForDifferentHostLayouts() {
        var input=access();
        assertFalse(input.matches(new InputHost(){}));
        assertFalse(input.handles(new LauncherHandler(){}));
        assertFalse(input.handles(null));
        assertNull(OverviewGate.InputAccess.bind(InputHost.class,ShadowHandler.class,HandlerBase.class,Object.class));
        assertNull(OverviewGate.InputAccess.bind(InputHost.class,LauncherHandler.class,HandlerBase.class,String.class));
        assertNull(OverviewGate.InputAccess.bind(StaticHost.class,LauncherHandler.class,HandlerBase.class,Object.class));
        assertNull(OverviewGate.InputAccess.bind(Object.class,LauncherHandler.class,HandlerBase.class,Object.class));
    }

    @Test public void gridTailKeepsNormalFrameAndRejectsUnownedOrRecycledPin() {
        OverviewGate.GridTail tail=new OverviewGate.GridTail();
        Object pin=new Object();
        tail.checked(null,null,17,101);
        tail.checked(pin,new Object(),17,101);
        assertFalse(tail.ready(17,119,true));
        tail.checked(pin,pin,17,120);
        assertFalse(tail.ready(17,120,true));
        assertTrue(tail.ready(17,136,true));
        tail.reset();
        assertFalse(tail.ready(17,153,true));
    }

    @Test public void gridTailAbandonsInterruptedNormalWithoutLateRelease() {
        Object pin=new Object();
        OverviewGate.GridTail tail=new OverviewGate.GridTail();
        tail.checked(pin,pin,1,120);
        assertFalse(tail.ready(2,137,true));
        assertFalse(tail.ready(1,155,true));
        tail.checked(pin,pin,2,160);
        assertFalse(tail.ready(2,160,false));
        assertFalse(tail.ready(2,180,true));
        tail.checked(pin,pin,2,190);
        assertFalse(tail.ready(2,185,true));
        assertFalse(tail.ready(2,199,true));
    }

    @Test public void tailGuardOnlyRunsAfterStableNormalWithoutAnimation() {
        assertTrue(OverviewGate.tailGuard(true,true,false));
        assertFalse(OverviewGate.tailGuard(false,true,false));
        assertFalse(OverviewGate.tailGuard(true,false,false));
        assertFalse(OverviewGate.tailGuard(true,true,true));
    }

    @Test public void gestureSeesThroughFreeformsToOneOpaqueFullscreenRoot() {
        assertEquals(0,OverviewGate.gestureLayer(0,0,0,5,1,true,false,false));
        assertEquals(1,OverviewGate.gestureLayer(0,0,0,1,1,true,false,false));
        for (int mode:new int[]{0,2,3,4,6})
            assertEquals(-1,OverviewGate.gestureLayer(0,0,0,mode,1,true,false,false));
        assertEquals(-1,OverviewGate.gestureLayer(0,0,0,1,2,true,false,false));
        assertEquals(-1,OverviewGate.gestureLayer(0,0,0,1,1,true,false,true));
        assertEquals(-1,OverviewGate.gestureLayer(0,0,0,5,1,false,false,false));
        assertEquals(-1,OverviewGate.gestureLayer(0,0,0,1,1,true,true,false));
        assertEquals(-1,OverviewGate.gestureLayer(0,10,0,1,1,true,false,false));
        assertEquals(-1,OverviewGate.gestureLayer(0,0,1,5,1,true,false,false));
    }

    private static class Live {
        Object value;
        int calls;
        private boolean active() { return value!=null; }
        Object running() { calls++; return value; }
        static Object wrong() { return null; }
        Object wrong(int index) { return index; }
    }

    @Test public void boundQueriesObserveRebindingAndVirtualOverrides() throws Exception {
        OverviewGate.Query running=OverviewGate.Query.bind(Live.class,"running",Object.class);
        OverviewGate.Query active=OverviewGate.Query.bind(Live.class,"active",boolean.class);
        Live live=new Live();
        assertTrue(running.supports(live));
        assertFalse(active.supports(null));
        assertFalse(active.supports(new Object()));
        assertNull(running.read(live));
        assertEquals(false,active.read(live));
        live.value=new Object();
        assertSame(live.value,running.read(live));
        assertEquals(true,active.read(live));
        live.value=null;
        assertNull(running.read(live));
        assertEquals(3,live.calls);
        Live alternate=new Live() {
            @Override Object running() { return this; }
        };
        assertSame(alternate,running.read(alternate));
    }

    @Test public void incompatibleQueriesDeclineIndependently() {
        assertNull(OverviewGate.Query.bind(null,"active",boolean.class));
        assertNull(OverviewGate.Query.bind(Live.class,"unknown",Object.class));
        assertNull(OverviewGate.Query.bind(Live.class,"wrong",Object.class));
        assertNull(OverviewGate.Query.bind(Live.class,"running",String.class));
        assertNull(OverviewGate.Query.bind(Live.class,"active",Boolean.class));
        assertNotNull(OverviewGate.Query.bind(Live.class,"active",boolean.class));
    }

    @Test public void throwingQueryRunsOnlyOnce() throws Exception {
        Live host=new Live() {
            @Override Object running() { calls++; throw new IllegalArgumentException("host"); }
        };
        OverviewGate.Query running=OverviewGate.Query.bind(Live.class,"running",Object.class);
        try { running.read(host); fail(); }
        catch (IllegalStateException e) { assertEquals("host",e.getCause().getMessage()); }
        assertEquals(1,host.calls);
    }

    private static class Gesture {
        int current=7,reads;
        int getTopRunningTaskId() { reads++;return current; }
    }
    private static final class Replacement extends Gesture {
        @Override int getTopRunningTaskId() { return 101; }
    }
    private static final class Handle {
        Object current;
        Object getTaskViewSimulator() { return current; }
    }
    private static final class Grid {
        Handle[] live;
        Handle[] getRemoteTargetHandles() { return live; }
    }
    private static final class Target {
        int taskId;
        Object leash;
    }
    private static OverviewGate.SwipeAccess swipeAccess() throws ReflectiveOperationException {
        return new OverviewGate.SwipeAccess(Gesture.class,Grid.class,Handle.class,
                Object.class,Target.class,Object.class);
    }

    @Test public void swipeStillReadsTheHostEveryTimeAndHonorsOverrides() throws Exception {
        OverviewGate.SwipeAccess reader=swipeAccess();
        Gesture first=new Gesture();
        assertEquals(7,reader.top(first));
        first.current=-1;
        assertEquals(-1,reader.top(first));
        assertEquals(2,first.reads);
        assertEquals(101,reader.top(new Replacement()));
        assertEquals(7,reader.top(new Gesture()));
    }

    @Test public void swipeOwnsOnlyTheCurrentSingleSimulator() throws Exception {
        OverviewGate.SwipeAccess reader=swipeAccess();
        Grid grid=new Grid();
        Handle a=new Handle(),b=new Handle();
        Object original=a.current=new Object(),other=b.current=new Object();
        assertFalse(reader.owns(grid,original));
        grid.live=new Handle[]{a};
        assertTrue(reader.owns(grid,original));
        grid.live[0]=b;
        assertFalse(reader.owns(grid,original));
        assertTrue(reader.owns(grid,other));
        b.current=null;
        assertFalse(reader.owns(grid,other));
        assertFalse(reader.owns(grid,null));
        for (Handle[] group:new Handle[][]{{},{null},{a,b},{a,a}}) {
            grid.live=group;
            assertFalse(reader.owns(grid,original));
        }
    }

    @Test public void swipeNeverRetainsATargetOrItsSurface() throws Exception {
        OverviewGate.SwipeAccess reader=swipeAccess();
        Target app=new Target();
        app.taskId=2;
        Object first=app.leash=new Object();
        assertEquals(2,reader.taskId(app));
        assertSame(first,reader.surface(app));
        app.taskId=9;
        app.leash=null;
        assertEquals(9,reader.taskId(app));
        assertNull(reader.surface(app));
        Target next=new Target();
        next.leash=new Object();
        assertSame(next.leash,reader.surface(next));
    }

    @Test(expected=ClassNotFoundException.class)
    public void missingOptionalHandleLeavesDynamicLookupAvailable() throws Exception {
        new OverviewGate.SwipeAccess(Gesture.class,Grid.class,null,Object.class,Target.class,Object.class);
    }

    @Test public void swipeRejectsWrongFieldAndMethodShapes() throws Exception {
        for (int mismatch=0;mismatch<2;mismatch++) {
            try {
                new OverviewGate.SwipeAccess(Gesture.class,Grid.class,Handle.class,
                        mismatch==0 ? String.class : Object.class,Target.class,
                        mismatch==1 ? String.class : Object.class);
                fail("incompatible shape");
            } catch (NoSuchMethodException expected) { /* dynamic fallback */ }
        }
    }

    private static class Card {
        java.util.List<?> rows;
        public java.util.List<?> getTaskContainers() { return rows; }
    }
    private static class Container {
        Item item=new Item();
        public Item getTask() { return item; }
    }
    private static class Item { Token key=new Token(); }
    private static class Token { int id; }

    @Test public void cardIdFollowsEachLevelOfARecycledCard() throws Exception {
        OverviewGate.CardId reader=new OverviewGate.CardId(Card.class,Container.class);
        Card card=new Card();
        Container row=new Container();
        card.rows=java.util.List.of(row);
        row.item.key.id=2048;
        assertEquals(2048,reader.read(card));
        row.item.key=new Token();
        assertEquals(0,reader.read(card));
        row.item=new Item();
        row.item.key.id=203;
        assertEquals(203,reader.read(card));
        Container next=new Container();
        next.item.key.id=17;
        card.rows=java.util.List.of(next);
        assertEquals(17,reader.read(card));
    }

    @Test public void cardIdExcludesGroupsSubclassesAndUnboundCards() throws Exception {
        OverviewGate.CardId reader=new OverviewGate.CardId(Card.class,Container.class);
        Card card=new Card();
        assertEquals(-1,reader.read(card));
        Container row=new Container();
        card.rows=java.util.List.of(row,row);
        assertEquals(-1,reader.read(card));
        card.rows=java.util.List.of();
        assertEquals(-1,reader.read(card));
        card.rows=java.util.List.of(new Object());
        assertEquals(-1,reader.read(card));
        card.rows=java.util.List.of(row);
        row.item.key=null;
        assertEquals(-1,reader.read(card));
        row.item=null;
        assertEquals(-1,reader.read(card));
        Card group=new Card(){};
        group.rows=java.util.List.of(new Container());
        assertFalse(reader.owns(group));
        assertEquals(-1,reader.read(group));
    }

    @Test(expected=NoSuchMethodException.class)
    public void incompatibleContainerDoesNotEnableCardId() throws Exception {
        new OverviewGate.CardId(Card.class,Object.class);
    }

    @Test public void barRefreshHasOneFixedDeadlineForTheBurst() {
        OverviewGate.BarRefresh gate=new OverviewGate.BarRefresh();
        assertFalse(gate.accepts(0,0));
        gate.arm(4,200);
        assertEquals(313,gate.reserve(4,217));
        assertTrue(gate.accepts(4,312));
        assertEquals(-1,gate.reserve(4,312));
        assertFalse(gate.accepts(4,313));
        assertFalse(gate.accepts(4,350));
    }

    @Test public void lateTaskbarRequestCannotExtendTheLandingWindow() {
        OverviewGate.BarRefresh gate=new OverviewGate.BarRefresh();
        gate.arm(6,1000);
        assertFalse(gate.accepts(6,999));
        assertEquals(1160,gate.reserve(6,1144));
        assertFalse(gate.accepts(6,1160));
        gate.reset();
        assertFalse(gate.accepts(6,1145));
    }

    @Test public void nextSelectionNeverInheritsAPendingCallback() {
        OverviewGate.BarRefresh gate=new OverviewGate.BarRefresh();
        gate.arm(8,20);
        assertEquals(-1,gate.reserve(9,25));
        assertEquals(126,gate.reserve(8,30));
        gate.arm(9,40);
        assertFalse(gate.accepts(9,41));
        assertFalse(gate.accepts(8,126));
        gate.reset();
        gate.arm(9,140);
        assertEquals(243,gate.reserve(9,147));
    }

    @Test public void previewRankOnlyForClosingFullscreenRoot() {
        assertEquals(8,OverviewGate.previewRank(3,1,4,1,1,0,0,0,false));
        assertEquals(6,OverviewGate.previewRank(2,0,4,1,1,10,10,0,false));
        for (int i=0;i<10;i++) {
            assertEquals(-1,OverviewGate.previewRank(i==0?1:i==1?9:3,i==2?-1:i==3?3:1,
                    i==4?2:4,i==5?2:1,i==6?5:1,i==7?10:0,0,i==8?1:0,i==9));
        }
    }

    @Test public void onlyOneFreshTargetBetweenPreviewAndRelease() {
        OverviewGate.PreviewOrder o=new OverviewGate.PreviewOrder();
        assertFalse(o.target(100,110,120));
        assertTrue(o.change(100,110,120,true));
        assertFalse(o.target(100,109,120));
        assertFalse(o.target(100,135,130));
        assertFalse(o.target(100,120,64_000_121));
        assertTrue(o.target(100,64_000_130,64_000_140));
        assertFalse(o.target(100,64_000_150,64_000_160));
        assertFalse(o.change(100,64_000_129,64_000_170,false));
        assertTrue(o.change(100,64_000_180,64_000_190,false));
        assertFalse(o.target(100,64_000_200,64_000_210));
    }

    @Test public void pendingOrderReadCannotResurrectCancelledOrExpiredPreview() {
        OverviewGate.PreviewOrder o=new OverviewGate.PreviewOrder();
        assertFalse(o.ready(100,110));
        assertTrue(o.change(100,110,120,true));
        assertTrue(o.ready(100,96_000_110));
        assertFalse(o.ready(100,96_000_111));
        assertTrue(o.change(100,96_000_120,96_000_130,false));
        assertFalse(o.ready(100,96_000_140));
        assertTrue(o.change(100,1_500_000_000,1_500_000_020,true));
        assertFalse(o.ready(100,1_500_000_101));
    }

    @Test public void delayedLiftCannotOutliveAReleaseOrReplaceItsTransition() {
        OverviewGate.PreviewOrder o=new OverviewGate.PreviewOrder();
        assertFalse(o.change(100,99,104,true));
        assertFalse(o.change(100,105,104,true));
        assertFalse(o.change(100,110,120,false));
        assertFalse(o.change(100,105,125,true));
        assertFalse(o.change(100,120,96_000_121,true));
        assertTrue(o.change(100,97_000_000,100_000_000,true));
        assertFalse(o.change(100,100_000_000,110_000_000,true));
        assertFalse(o.change(100,99_000_000,125_000_000,false));
        assertTrue(o.change(100,110_000_000,300_000_000,false));
        assertFalse(o.change(100,1_500_000_101,1_500_000_101,true));
    }

    @Test public void pauseHandsOffToRealOverviewWithoutAnUncoveredFrame() {
        OverviewGate.GridHold h=new OverviewGate.GridHold();
        Object owner=new Object();
        assertFalse(h.state(false));
        assertTrue(h.pause(owner));
        assertTrue(h.state(false));
        assertTrue(h.state(true));
        assertTrue(h.finish(owner));
        assertFalse(h.state(false));
    }

    @Test public void cancelledOrReplacedPauseReleasesOnlyTheMatchingOwner() {
        OverviewGate.GridHold h=new OverviewGate.GridHold();
        Object a=new Object(),b=new Object();
        assertTrue(h.pause(a));
        assertTrue(h.pause(b));
        assertTrue(h.finish(a));
        assertTrue(h.owns(b));
        assertFalse(h.finish(b));
        assertTrue(h.state(true));
        assertTrue(h.pause(a));
        h.reset();
        assertFalse(h.owns(a));
        assertFalse(h.finish(a));
    }

    @Test public void onlyFreeformOnDefaultOrUnassignedDisplay() {
        for (int mode=0;mode<=6;mode++) {
            assertEquals(mode==5,OverviewGate.omitCard(mode,0));
            assertEquals(mode==5,OverviewGate.omitCard(mode,-1));
            assertFalse(OverviewGate.omitCard(mode,2));
        }
    }

    @Test public void phoneOnlyConsidersPrimaryUserFreeformKeys() {
        assertEquals(12,OverviewGate.phoneCandidate(12,0,5,0));
        assertEquals(12,OverviewGate.phoneCandidate(12,0,5,-1));
        assertEquals(-1,OverviewGate.phoneCandidate(12,10,5,0));
        assertEquals(-1,OverviewGate.phoneCandidate(12,0,5,1));
        assertEquals(-1,OverviewGate.phoneCandidate(12,0,1,0));
        assertEquals(-1,OverviewGate.phoneCandidate(0,0,5,0));
    }

    @Test public void phoneDoesNotScanRootsForNormalOrGroupedCards() {
        var plan=java.util.List.of(-1,-1,0);
        assertSame(plan,OverviewGate.phoneCards(plan,x->x,()->{throw new AssertionError();}));
    }

    @Test public void phoneUsesOneSnapshotAndKeepsHistoryAndOrder() {
        var plan=java.util.List.of(-1,12,13,-1,15,0);
        int[] calls={0};
        var result=OverviewGate.phoneCards(plan,x->x,()->{
            calls[0]++;
            return java.util.Set.of(12,15);
        });
        assertEquals(1,calls[0]);
        assertEquals(java.util.List.of(-1,13,-1,0),result);
        assertEquals(java.util.List.of(-1,12,13,-1,15,0),plan);
    }

    @Test public void phonePreservesUnmatchedPlanAndAllowsLastCardToLeave() {
        var plan=java.util.List.of(12);
        assertSame(plan,OverviewGate.phoneCards(plan,x->x,()->null));
        assertSame(plan,OverviewGate.phoneCards(plan,x->x,()->java.util.Set.of(13)));
        assertTrue(OverviewGate.phoneCards(plan,x->x,()->java.util.Set.of(12)).isEmpty());
    }

    @Test public void chooserNotArbitrarySystemWindows() {
        assertTrue(OverviewGate.shareSheet("com.android.intentresolver","a.ChooserActivityLauncher"));
        assertTrue(OverviewGate.shareSheet("android","a.ChooserActivity"));
        assertFalse(OverviewGate.shareSheet("com.example","a.ChooserActivity"));
        assertFalse(OverviewGate.shareSheet("com.android.systemui","a.OtherActivity"));
        assertFalse(OverviewGate.shareSheet(null,null));
    }

    @Test public void overlappingCoversRestoreOnlyOnLastExit() {
        OverviewGate.Cover c=new OverviewGate.Cover();
        assertFalse(c.update(1,false));
        assertTrue(c.update(4,true));
        assertFalse(c.update(4,true));
        assertFalse(c.update(1,true));
        assertFalse(c.update(4,false));
        assertFalse(c.update(2,true));
        assertFalse(c.update(1,false));
        assertTrue(c.active());
        assertTrue(c.update(2,false));
        assertFalse(c.active());
    }

    @Test public void oldCleanupOnlyYieldsToADifferentLiveSwitchOwner() {
        Object a=new Object(),b=new Object(),live=new Object(),old=new Object();
        assertTrue(OverviewGate.staleSwitch(a,a,b,old,live,live,false,8,8));
        assertTrue(OverviewGate.staleSwitch(a,a,b,null,live,live,false,8,8));
        for (int i=0;i<10;i++)
            assertFalse(OverviewGate.staleSwitch(i==0?null:a,i==1?b:a,i==2?null:i==3?a:b,
                    i==4?live:old,i==5?null:live,i==6?old:live,i==7,i==8?-1:8,i==9?9:8));
    }

    @Test public void preserveOnlyHomeOrRecentsComingToFront() {
        Object a=new Object(),b=new Object();
        for (int type=0;type<=5;type++)
            assertEquals(type==2 || type==3,OverviewGate.recentsFront(3,a,a,0,0,0,type));
        assertFalse(OverviewGate.recentsFront(4,a,a,0,0,0,2));
        assertFalse(OverviewGate.recentsFront(3,a,b,0,0,0,2));
        assertFalse(OverviewGate.recentsFront(3,a,a,1,0,0,2));
        assertFalse(OverviewGate.recentsFront(3,a,a,0,0,1,2));
        assertFalse(OverviewGate.recentsFront(3,null,null,0,0,0,2));
    }

    @Test public void switchOnlyPacesAnAdjacentPageWithBoundedTravel() {
        for (int sign:new int[]{-1,1}) {
            int fast=OverviewGate.switchTime(1,1+sign,1920,sign*480,4,435,100,1,60,320,1.75f,180);
            assertEquals(192,fast);
            assertTrue(OverviewGate.switchTime(1,1+sign,1920,sign*480,2,435,100,1,60,320,1.75f,180)>fast);
            assertTrue(OverviewGate.switchTime(1,1+sign,1920,sign*1600,4,435,100,1,60,320,1.75f,180)>fast);
        }
        for (int page:new int[]{-1,2,4})
            assertEquals(435,OverviewGate.switchTime(2,page,1200,450,3,435,0,1,60,320,1.75f,180));
        for (int delta:new int[]{0,1201,-1201,Integer.MIN_VALUE})
            assertEquals(435,OverviewGate.switchTime(1,0,1200,delta,3,435,0,1,60,320,1.75f,180));
    }

    @Test public void switchNeverExtendsOrOverridesNonstandardTiming() {
        for (int original:new int[]{0,120,239,240,350,700,701}) {
            int ms=OverviewGate.switchTime(0,1,1920,1920,1.5f,original,350,1,60,320,1.75f,180);
            assertTrue(ms<=original);
            if (original<240 || original>700) assertEquals(original,ms);
        }
        for (float v:new float[]{1.49f,0,-1,Float.NaN,Float.POSITIVE_INFINITY})
            assertEquals(435,OverviewGate.switchTime(0,1,1920,800,v,435,250,1,60,320,1.75f,180));
        assertEquals(435,OverviewGate.switchTime(0,1,1920,800,3,435,351,1,60,320,1.75f,180));
        assertEquals(435,OverviewGate.switchTime(0,1,1920,800,3,435,250,.5f,60,320,1.75f,180));
        assertEquals(435,OverviewGate.switchTime(0,1,1920,800,3,435,250,1,120,320,1.75f,180));
    }

    @Test public void steadyDragBudgetDependsOnBothVelocitiesAndRemainingTravel() {
        for (int sign:new int[]{-1,1}) {
            int last=435;
            for (int i=0;i<=200;i++) {
                int ms=OverviewGate.switchTime(1,1+sign,1920,sign*400,i/100f,435,0,1,60,
                        sign*1310,1.75f,725);
                assertTrue(ms<=last && ms>=214);
                if (i<=65) assertEquals(435,ms);
                if (i==100) assertTrue(ms>250 && ms<300);
                if (i>104) assertEquals(last,ms);
                last=ms;
            }
            assertTrue(last>240);
            assertTrue(last<OverviewGate.switchTime(1,1+sign,1920,sign*1500,2,435,0,1,60,
                    sign*1310,1.75f,725));
        }
    }

    @Test public void steadyDragKeepsShortStoppedAndInterruptedScrolls() {
        for (float distance:new float[]{800,1921,Float.NaN})
            assertEquals(435,OverviewGate.switchTime(1,0,1920,400,2,435,0,1,60,distance,1.75f,725));
        for (float density:new float[]{0,Float.NaN,5})
            assertEquals(435,OverviewGate.switchTime(1,0,1920,400,2,435,0,1,60,1310,density,725));
        for (int time:new int[]{47,901})
            assertEquals(435,OverviewGate.switchTime(1,0,1920,400,2,435,0,1,60,1310,1.75f,time));
        // Narrow viewport: covering half the page alone is not enough.
        assertEquals(435,OverviewGate.switchTime(1,0,960,400,1,435,0,1,60,550,1.75f,400));
        assertEquals(435,OverviewGate.switchTime(1,0,1920,400,2,435,0,1,60,900,1.75f,850));
        assertEquals(435,OverviewGate.switchTime(1,0,1920,400,.65f,435,0,1,60,1310,1.75f,725));
        assertEquals(435,OverviewGate.switchTime(1,3,1920,400,2,435,0,1,60,1310,1.75f,725));
        assertEquals(435,OverviewGate.switchTime(1,0,1920,0,2,435,0,1,60,1310,1.75f,725));
        assertEquals(435,OverviewGate.switchTime(1,0,1920,400,2,435,351,1,60,1310,1.75f,725));
        assertEquals(435,OverviewGate.switchTime(1,0,1920,400,2,435,0,0,60,1310,1.75f,725));
        assertEquals(435,OverviewGate.switchTime(1,0,1920,400,2,435,0,1,120,1310,1.75f,725));
        assertEquals(240,OverviewGate.switchTime(1,0,1920,400,1,240,0,1,60,1310,1.75f,725));
    }

    @Test public void steadyDragMatchesFlingAtSharedSpeedThreshold() {
        int a=OverviewGate.switchTime(0,1,1920,800,1.5f,435,0,1,60,1310,1.75f,480);
        int b=OverviewGate.switchTime(0,1,1920,800,1.5f,435,0,1,60,1310,1.75f,481);
        assertEquals(a,b);
        assertEquals(435,OverviewGate.switchTime(0,1,1920,800,1.5f,435,0,1,60,320,1.75f,481));
    }

    @Test public void longFastSwitchUsesBothClocksInEitherDirection() {
        for (int sign:new int[]{-1,1}) {
            float dx=sign*1310;
            int ms=OverviewGate.sustainedTime(209,572,dx,1.75f,295,2.6f);
            assertTrue(ms>=159 && ms<=170);
            assertEquals(209,OverviewGate.sustainedTime(209,572,dx,1.75f,295,1.7f));
            assertEquals(209,OverviewGate.sustainedTime(209,572,dx,1.75f,440,4));
            assertEquals(209,OverviewGate.sustainedTime(209,572,sign*300,1.75f,50,4));
            assertEquals(150,OverviewGate.sustainedTime(192,572,dx,1.75f,240,4));
        }
    }

    @Test public void switchCreditCannotBypassTheOriginalTimingGate() {
        for (int duration:new int[]{180,202,240,400,700})
            assertEquals(duration,OverviewGate.sustainedTime(duration,duration,1310,1.75f,228,5));
        for (float f:new float[]{Float.NaN,Float.POSITIVE_INFINITY,0,-1}) {
            assertEquals(209,OverviewGate.sustainedTime(209,572,1310,f,220,4));
            assertEquals(209,OverviewGate.sustainedTime(209,572,1310,1.75f,220,f));
            assertEquals(209,OverviewGate.sustainedTime(209,572,f,1.75f,220,4));
        }
        for (long elapsed:new long[]{-1,0,47,481})
            assertEquals(209,OverviewGate.sustainedTime(209,572,1310,1.75f,elapsed,4));
    }

    @Test public void fasterSwitchIsMonotonicAndLimitedToThreeFrames() {
        int last=225;
        for (int i=0;i<=500;i++) {
            int ms=OverviewGate.sustainedTime(225,650,1440,1.75f,175,i/100f);
            assertTrue(ms<=last && ms>=175);
            last=ms;
        }
        assertEquals(175,last);
    }

    @Test public void switchRejectsUpwardPullsAndLateRelease() {
        for (int dx:new int[]{-800,800}) {
            assertTrue(OverviewGate.switchStroke(dx,60,300,8));
            assertFalse(OverviewGate.switchStroke(dx,-510,300,8));
            assertFalse(OverviewGate.switchStroke(dx,0,300,49));
            assertTrue(OverviewGate.switchStroke(dx,0,725,0));
            assertFalse(OverviewGate.switchStroke(dx,0,901,0));
            assertFalse(OverviewGate.switchStroke(dx,0,300,-1));
        }
        assertFalse(OverviewGate.switchStroke(Float.NaN,0,300,0));
        assertFalse(OverviewGate.switchStroke(100,0,300,0));
    }

    @Test public void switchReceiptIsShortLivedAndSingleTaskOnly() {
        assertTrue(OverviewGate.retryCandidate(8,100,new int[]{8}));
        assertFalse(OverviewGate.retryCandidate(8,501,new int[]{8}));
        assertFalse(OverviewGate.retryCandidate(8,-1,new int[]{8}));
        assertFalse(OverviewGate.retryCandidate(8,100,new int[]{7}));
        assertFalse(OverviewGate.retryCandidate(8,100,new int[]{8,9}));
        assertFalse(OverviewGate.retryCandidate(8,100,null));
    }

    @Test public void onlyCenteredLandscapeTasksMayStageTheOrigin() {
        assertNotNull(OverviewGate.SwitchHome.centered(601,156,718,888,1,1920,1200,1.75f,49,100));
        assertNull(OverviewGate.SwitchHome.centered(601,156,718,888,1,1920,1200,1.75f,0,100));
        for (int i=0;i<7;i++)
            assertNull(OverviewGate.SwitchHome.centered(i==0?600:601,i==1?157:156,
                    i==2?717:718,i==3?889:888,i==4?3:1,i==5?1921:1920,1200,i==6?2:1.75f,49,100));
    }

    @Test public void stagedOriginNeverOwnsDifferentGeometryOrLateAck() {
        var home=OverviewGate.SwitchHome.centered(601,156,718,888,1,1920,1200,1.75f,49,100);
        assertTrue(home.staged(0,49,718,888,1,100));
        assertTrue(home.staged(0,49,718,888,1,750));
        assertFalse(home.staged(0,49,718,888,1,99));
        assertFalse(home.staged(0,49,718,888,1,1001));
        assertFalse(home.staged(0,49,718,888,0,750));
        assertFalse(home.staged(601,156,718,888,1,750));
        assertFalse(home.staged(0,0,1920,1200,1,750));
        assertFalse(home.staged(0,0,718,888,1,750));
    }

    @Test public void oldHomeIsNotAStagedOrReboundTask() {
        var home=OverviewGate.SwitchHome.centered(601,156,718,888,1,1920,1200,1.75f,49,100);
        assertTrue(home.original(601,156,718,888,1));
        assertFalse(home.original(0,49,718,888,1));
        assertFalse(home.original(601,156,718,888,3));
        assertFalse(home.original(601,156,720,889,1));
        assertFalse(home.original(605,156,718,888,1));
    }

    @Test public void switchDrawRequiresTheSameEmptyHostSubmissionOnce() {
        Object id=new Object(),owner=new Object();
        var root=new OverviewGate.SwitchRoot(3,0,new Object(),1920,1200);
        for (boolean empty:new boolean[]{false,true}) {
            var draw=new OverviewGate.SwitchDraw(root,100);
            assertFalse(draw.take(id,owner,true,101));
            assertTrue(draw.request(id,owner,3,0,1,601,156,718,888,102));
            assertFalse(draw.request(id,owner,3,0,1,601,156,718,888,103));
            assertFalse(draw.take(new Object(),owner,true,105));
            assertFalse(draw.take(id,new Object(),true,105));
            assertEquals(empty,draw.take(id,owner,empty,260));
            assertFalse(draw.take(id,owner,true,260));
        }
    }

    @Test public void switchDrawRejectsSpecialOrChangedRequestsAndTimeout() {
        Object id=new Object(),owner=new Object();
        var root=new OverviewGate.SwitchRoot(3,0,new Object(),1920,1200);
        var draw=new OverviewGate.SwitchDraw(root,100);
        for (int i=0;i<11;i++)
            assertFalse(draw.request(i==0?null:id,i==1?null:owner,i==2?1:3,i==3?1:0,
                    i==4?3:1,i==5?0:601,i==6?0:156,i==7?719:718,i==8?887:888,
                    i==9?99:i==10?261:154));
        assertTrue(draw.request(id,owner,3,0,1,601,156,718,888,259));
        assertFalse(draw.take(id,owner,true,261));
    }

    @Test public void directSwitchOnlyForSubmittedCenteredResize() {
        Object id=new Object(),owner=new Object();
        var root=new OverviewGate.SwitchRoot(3,0,new Object(),1920,1200);
        for (boolean empty:new boolean[]{false,true}) {
            var d=new OverviewGate.SwitchDraw(root,100);
            assertTrue(d.request(id,owner,3,0,1,601,156,718,888,120));
            assertFalse(d.direct(6,1,1,601,156,718,888,1920,1200,121));
            assertEquals(empty,d.take(id,owner,empty,122));
            assertEquals(empty,d.direct(6,1,1,601,156,718,888,1920,1200,420));
            for (int i=0;i<11;i++)
                assertFalse(d.direct(i==0?3:6,i==1?0:1,i==2?3:1,i==3?0:601,i==4?0:156,
                        i==5?720:718,i==6?889:888,i==7?1919:1920,i==8?1199:1200,i==9?99:421));
        }
    }

    @Test public void fullscreenRestoreNeverFollowsTaskReuseOrAChild() {
        Object key=new Object();
        var root=new OverviewGate.SwitchRoot(9,0,key,1920,1200);
        assertTrue(root.matches(9,0,key,1,0,false));
        assertFalse(root.matches(9,0,new Object(),1,0,false));
        assertFalse(root.matches(9,0,key,5,0,false));
        assertFalse(root.matches(8,0,key,1,0,false));
        assertFalse(root.matches(9,1,key,1,0,false));
        assertFalse(root.matches(9,0,key,1,1,false));
        assertFalse(root.matches(9,0,key,1,0,true));
    }

    @Test public void onlyJoinAnImmediateFullSizeUnrotatedSwitch() {
        var root=new OverviewGate.SwitchRoot(9,0,new Object(),1920,1200);
        for (int mode=0;mode<=7;mode++)
            assertEquals(mode==3 || mode==6,root.ready(mode,12,1,1,1920,1200));
        assertFalse(root.ready(6,20,1,0,1920,1200));
        assertFalse(root.ready(6,20,1,1,1200,1920));
        assertFalse(root.ready(6,97,1,1,1920,1200));
        assertFalse(root.ready(6,-1,1,1,1920,1200));
    }

    @Test public void releaseOnlyInsideLiveGestureWithFreshClock() {
        assertTrue(OverviewGate.releaseBeforeSwitch(13,100,700,715));
        assertFalse(OverviewGate.releaseBeforeSwitch(-1,100,700,715));
        assertFalse(OverviewGate.releaseBeforeSwitch(13,701,700,715));
        assertFalse(OverviewGate.releaseBeforeSwitch(13,100,700,699));
        assertFalse(OverviewGate.releaseBeforeSwitch(13,100,700,749));
        assertFalse(OverviewGate.releaseBeforeSwitch(13,100,2501,2502));
    }

    @Test public void onlyOrdinaryQuickSwitchTargetsAreFullscreen() {
        assertTrue(OverviewGate.fullscreenSwitch(true,0,0,0,5,0,false));
        assertTrue(OverviewGate.fullscreenSwitch(true,0,0,0,1,5,false));
        assertFalse(OverviewGate.fullscreenSwitch(false,0,0,0,5,0,false));
        assertFalse(OverviewGate.fullscreenSwitch(true,1,0,0,5,0,false));
        assertFalse(OverviewGate.fullscreenSwitch(true,0,0,1,5,0,false));
        assertFalse(OverviewGate.fullscreenSwitch(true,0,0,0,6,0,false));
        assertFalse(OverviewGate.fullscreenSwitch(true,0,0,0,5,2,false));
        assertFalse(OverviewGate.fullscreenSwitch(true,0,0,0,5,0,true));
    }

    @Test public void onlyCurrentUncontestedOverviewCanOwnAReceipt() {
        assertEquals(OverviewGate.Grid.LEAVE,OverviewGate.grid(4,4,220,true,true,false,false,false));
        assertEquals(OverviewGate.Grid.UNSETTLED,OverviewGate.grid(4,4,220,true,false,false,false,false));
        for (boolean stable:new boolean[]{true,false}) {
            assertEquals(OverviewGate.Grid.KEEP,OverviewGate.grid(4,5,220,true,stable,false,false,false));
            for (long age:new long[]{-1,901})
                assertEquals(OverviewGate.Grid.KEEP,OverviewGate.grid(4,4,age,true,stable,false,false,false));
            for (int i=0;i<4;i++)
                assertEquals(OverviewGate.Grid.KEEP,OverviewGate.grid(4,4,220,i!=0,stable,i==1,i==2,i==3));
        }
    }

    @Test public void earlyReceiptCanLeaveOnlyOnceAfterStableCompletion() {
        Object host=new Object();
        var wait=OverviewGate.GridWait.arm(1100,100,host,7,true,true,true);
        assertNotNull(wait);
        assertEquals(1260,wait.deadline);
        assertFalse(wait.accept(1101,host,7,true,false));
        assertTrue(wait.end(1150));
        assertFalse(wait.end(1151));
        assertTrue(wait.accept(1152,host,7,true,false));
        assertFalse(wait.accept(1153,host,7,true,false));
    }

    @Test public void unrelatedTransitionsCannotScheduleADeferredExit() {
        for (int i=0;i<4;i++)
            assertNull(OverviewGate.GridWait.arm(100,10,i==0 ? null:this,1,i!=1,i!=2,i!=3));
        for (long age:new long[]{-1,900,901})
            assertNull(OverviewGate.GridWait.arm(1200,age,this,1,true,true,true));
    }

    @Test public void cancellationRetargetingAndNewAnimationRetireTheReceipt() {
        for (int i=0;i<5;i++) {
            var wait=OverviewGate.GridWait.arm(1000,90,this,1,true,true,true);
            if (i==0) wait.cancel();
            assertEquals(i!=0,wait.end(1012));
            assertFalse(wait.accept(1013,i==1 ? new Object():this,i==2 ? 2:1,i!=3,i==4));
            assertFalse(wait.accept(1014,this,1,true,false));
        }
    }

    @Test public void callbackAndPostedReturnShareTheOriginalDeadline() {
        for (int age:new int[]{120,830,899}) {
            var wait=OverviewGate.GridWait.arm(1000,age,this,0,true,true,true);
            long due=1000+Math.min(160,900-age);
            assertEquals(due,wait.deadline);
            assertTrue(wait.end(due-1));
            assertFalse(wait.accept(due+1,this,0,true,false));
            wait=OverviewGate.GridWait.arm(1000,age,this,0,true,true,true);
            assertFalse(wait.end(due+1));
        }
    }

    private final OverviewGate card=new OverviewGate();

    @Test public void animationConsumerCanForwardOnlyToResumedGrid() {
        assertTrue(OverviewGate.forwarded(true,true,true,true,false));
        assertFalse(OverviewGate.forwarded(true,true,true,false,false));
        assertTrue(OverviewGate.forwarded(true,true,true,false,true));
    }

    @Test public void missingOverviewCannotContinueDuringFocusHandoff() {
        for (boolean finishing:new boolean[]{false,true}) {
            assertFalse(OverviewGate.forwarded(false,true,true,true,finishing));
            assertFalse(OverviewGate.forwarded(true,false,true,true,finishing));
            assertFalse(OverviewGate.forwarded(true,true,false,true,finishing));
        }
    }

    private void settled() {
        card.bind(7);
        card.progress(1);
        card.support(true);
    }

    @Test public void hiddenButtonDoesNotAuthorizeClicksOrRejectTheConfirmedSwipe() {
        settled();
        assertTrue(card.hideButton(this,this,true,false));
        assertTrue(card.hidden());
        assertTrue(card.fading());
        assertEquals(0,card.alpha(),0);
        assertFalse(card.ready());
        assertFalse(card.accept(7,true,false,100));
        assertFalse(card.acceptSwipe(8,1,false,100));
        assertFalse(card.acceptSwipe(7,1,true,100));
        assertTrue(card.acceptSwipe(7,1,false,100));
        card.restoreButton();
        assertTrue(card.ready());
        assertFalse(card.accept(7,true,false,101));
        assertTrue(card.accept(7,true,false,701));
    }

    @Test public void doNotHideAnotherGridOrStealADrag() {
        assertFalse(card.hideButton(this,this,true,false));
        settled();
        assertFalse(card.hideButton(null,null,true,false));
        assertFalse(card.hideButton(this,new Object(),true,false));
        assertFalse(card.hideButton(this,this,false,false));
        assertFalse(card.hideButton(this,this,true,true));
        assertTrue(card.ready());
    }

    @Test public void unhideAtLatestProgressAndNeverReviveOldBinding() {
        settled();
        assertTrue(card.hideButton(this,this,true,false));
        assertFalse(card.hideButton(this,this,true,false));
        card.progress(.875f);
        assertEquals(0,card.alpha(),0);
        card.restoreButton();
        assertEquals(.5f,card.alpha(),0);
        assertTrue(card.hideButton(this,this,true,false));
        card.bind(12);
        assertFalse(card.hidden());
        assertFalse(card.acceptSwipe(7,1,false,100));
        card.support(true);
        card.progress(1);
        assertTrue(card.accept(12,true,false,100));
    }

    @Test public void unsupportedAndCancelledStatesStayInertOnReturn() {
        settled();
        assertTrue(card.hideButton(this,this,true,false));
        card.support(false);
        assertFalse(card.fading());
        card.restoreButton();
        assertFalse(card.ready());
        assertFalse(card.hideButton(this,this,true,false));
        card.support(true);
        assertTrue(card.hideButton(this,this,true,false));
        card.progress(Float.NaN);
        card.restoreButton();
        assertFalse(card.ready());
    }

    @Test public void settledCardCanWaitForHoldWithoutGrantingLaunch() {
        card.bind(7);
        card.progress(.99f);
        assertFalse(card.holdCandidate());
        card.progress(1);
        assertTrue(card.holdCandidate());
        assertFalse(card.ready());
        assertFalse(card.accept(7,true,false,1));
        assertFalse(card.acceptSwipe(7,0,false,1));
        assertTrue(card.resolveFor(7,()->true));
        assertTrue(card.matches(7));
        assertTrue(card.hideButton(this,this,true,false));
        assertFalse(card.holdCandidate());
        assertFalse(card.ready());
    }

    @Test public void actionRequiresLiveLookupEvenOnPreviouslySupportedTask() {
        settled();
        int[] calls={0};
        assertFalse(card.resolveFor(-1,()->{calls[0]++; return true;}));
        assertFalse(card.resolveFor(8,()->{calls[0]++; return true;}));
        assertEquals(0,calls[0]);
        assertFalse(card.resolveFor(7,()->{calls[0]++; return false;}));
        assertEquals(1,calls[0]);
        assertFalse(card.boundTo(7));
        assertFalse(card.accept(7,true,false,20));
        assertTrue(card.resolveFor(7,()->{calls[0]++; return true;}));
        assertEquals(2,calls[0]);
        assertTrue(card.accept(7,true,false,20));
    }

    @Test public void actionCannotSurviveReentrantCardRecyclingEvenForSameTask() {
        for (int next:new int[]{7,8,-1}) {
            card.bind(7);
            assertFalse(card.resolveFor(7,()->{card.bind(next);return true;}));
            card.progress(1);
            assertFalse(card.ready());
            assertFalse(card.boundTo(next));
        }
    }

    @Test public void resolvingEarlyForCornerDoesNotAllowAnUnsettledMenuClick() {
        card.bind(8);
        card.progress(.5f);
        assertTrue(card.resolveFor(8,()->true));
        assertFalse(card.holdCandidate());
        assertFalse(card.accept(8,true,false,50));
        assertTrue(card.acceptSwipe(8,1,false,50));
        card.progress(1);
        assertTrue(card.resolveFor(8,()->true));
        assertFalse(card.accept(8,true,false,51));
    }

    @Test public void rejectsUntilCardIsSettled() {
        card.bind(7);
        card.support(true);
        for (float p : new float[]{Float.NaN,0,.4f,.88f,.99f}) {
            card.progress(p);
            assertFalse(card.accept(7,true,false,1000));
        }
        card.progress(1);
        assertTrue(card.accept(7,true,false,1000));
    }

    @Test public void noShortcutsOnUnavailableTasks() {
        settled();
        card.support(false);
        assertEquals(0,card.alpha(),0);
        assertFalse(card.accept(7,true,false,1000));
        card.bind(-1);
        card.support(true);
        card.progress(1);
        assertFalse(card.accept(-1,true,false,1000));
    }

    @Test public void cannotLaunchRecycledTask() {
        settled();
        assertFalse(card.accept(8,true,false,1000));
        card.bind(8);
        assertFalse(card.ready());
        card.support(true);
        card.progress(1);
        assertFalse(card.accept(7,true,false,1100));
        assertTrue(card.accept(8,true,false,1100));
    }

    @Test public void rejectsGroupsAndActiveGestures() {
        settled();
        assertFalse(card.accept(7,false,false,1));
        assertFalse(card.accept(7,true,true,2));
        assertTrue(card.accept(7,true,false,3));
    }

    @Test public void doubleTapOnlyLaunchesOnce() {
        settled();
        assertTrue(card.accept(7,true,false,10));
        assertFalse(card.accept(7,true,false,609));
        assertTrue(card.accept(7,true,false,610));
    }
}
