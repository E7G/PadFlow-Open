package dev.e7g.padflow;

import org.junit.Test;
import static org.junit.Assert.*;
import static dev.e7g.padflow.CompactOrder.*;

public class CompactOrderTest {
    private final Node front=new Node(0,1,5,false,true);
    private final Node mini=new Node(0,1,4,true,false);

    @Test public void burstCoalescesAndChangesDuringReadDiscardResult() {
        Gate gate=new Gate();
        assertTrue(gate.change());
        assertFalse(gate.change());
        gate.begin();
        assertTrue(gate.complete());
        assertFalse(gate.pending());
        assertTrue(gate.change());
        gate.begin();
        for (int i=0;i<100;i++) assertFalse(gate.change());
        assertFalse(gate.complete());
        assertTrue(gate.change());
        gate.begin();
        assertTrue(gate.complete());
    }

    @Test public void homeAndPinnedAreSeparateFromRootTraversalOrder() {
        int[] roots={NORMAL,PINNED,NORMAL,NORMAL,HOME};
        assertEquals(0,layer(roots,4));
        assertEquals(1,layer(roots,0));
        assertEquals(2,layer(roots,2));
        assertEquals(3,layer(roots,3));
        assertEquals(4,layer(roots,1));
        assertEquals(-1,layer(roots,5));
        assertEquals(-1,layer(new int[]{NORMAL,0,HOME},0));
    }

    private static CompactLayers.Root root(int id,int pos,int rank,int user,boolean raised,boolean focus) {
        return new CompactLayers.Root(id,user,new Object(),pos,rank,false,focus,raised);
    }

    @Test public void previewUsesHighestPhysicalRankNotLastIdOrHomePosition() {
        var high=root(7,0,2,0,true,false);
        var low=root(99,1,1,0,false,false);
        var home=root(123,2,0,0,false,true);
        assertSame(high,CompactLayers.Root.top(new CompactLayers.Root[]{high,low,home},0));
        assertSame(high,CompactLayers.Root.top(new CompactLayers.Root[]{low,home,high},0));
    }

    @Test public void ambiguousOrForeignTopNeverFallsThroughToOurLowerWindow() {
        var lower=root(8,0,0,0,true,false);
        for (var top:new CompactLayers.Root[]{null,root(4,1,1,1,true,false),
                root(4,1,1,0,true,true),root(4,1,1,0,false,false),root(4,1,0,0,true,false),
                root(4,1,2,0,true,false)}) {
            assertNull(CompactLayers.Root.top(new CompactLayers.Root[]{lower,top},0));
        }
        var high=root(7,1,1,0,true,false);
        assertNull(CompactLayers.Root.top(new CompactLayers.Root[]{high,high},0));
        assertNull(CompactLayers.Root.top(null,0));
    }

    @Test public void phoneReturnNeedsTheExactTopPairInTheSameUser() {
        var home=root(6,0,0,0,false,false);
        var old=root(42,1,1,0,true,false);
        var front=root(9,2,2,0,true,true);
        var rows=new CompactLayers.Root[]{home,front,old};
        assertArrayEquals(new CompactLayers.Root[]{front,old},CompactLayers.Root.phoneOrder(rows,9,42));
        assertNull(CompactLayers.Root.phoneOrder(rows,42,9));
        assertNull(CompactLayers.Root.phoneOrder(rows,9,9));
        assertNull(CompactLayers.Root.phoneOrder(rows,9,43));
        rows[2]=root(42,1,1,1,true,false);
        assertNull(CompactLayers.Root.phoneOrder(rows,9,42));
        rows[2]=root(42,1,1,0,false,false);
        assertNull(CompactLayers.Root.phoneOrder(rows,9,42));
    }

    @Test public void thirdReturnRequiresTheEntireVerifiedBlock() {
        var a=root(13,0,1,0,true,false);
        var b=root(91,1,0,0,true,false);
        var c=root(22,2,2,0,true,true);
        var rows=new CompactLayers.Root[]{a,b,c};
        assertArrayEquals(new CompactLayers.Root[]{c,a,b},CompactLayers.Root.phoneOrder(rows,22,91,13));
        assertNull(CompactLayers.Root.phoneOrder(rows,22,13));
        assertNull(CompactLayers.Root.phoneOrder(rows,22,13,90));
        assertNull(CompactLayers.Root.phoneOrder(rows,13,22,91));
        rows[1]=new CompactLayers.Root(91,0,a.token(),1,0,false,false,true);
        assertNull(CompactLayers.Root.phoneOrder(rows,22,13,91));
    }

    @Test public void committedLandingRequiresContiguousBlockAndRealFocus() {
        var home=root(6,0,0,0,false,false);
        var old=root(42,1,1,0,true,false);
        var mini=root(9,2,2,0,true,true);
        var rows=new CompactLayers.Root[]{home,mini,old};
        assertSame(mini,CompactLayers.Root.landing(rows,2));
        assertNull(CompactLayers.Root.landing(rows,1));
        assertNull(CompactLayers.Root.landing(rows,3));
        for (var invalid:new CompactLayers.Root[]{null,home,mini,root(42,1,1,0,true,true),
                root(42,1,1,0,false,false),root(42,1,1,-1,true,false)})
            assertNull(CompactLayers.Root.landing(new CompactLayers.Root[]{home,invalid,mini},2));
        assertNull(CompactLayers.Root.landing(new CompactLayers.Root[]{
                home,old,root(9,2,2,0,true,false)},2));
    }

    @Test public void stablePartitionMatchesReference() {
        java.util.Random random=new java.util.Random(801);
        for (int trial=0;trial<1000;trial++) {
            int[] groups=new int[1+random.nextInt(32)];
            for (int i=0;i<groups.length;i++) groups[i]=1+random.nextInt(3);
            int rank=0;
            for (int group=HOME;group<=PINNED;group++)
                for (int i=0;i<groups.length;i++)
                    if (groups[i]==group) assertEquals(rank++,layer(groups,i));
        }
    }

    @Test public void onlyOrdinaryFocusedAnchor() {
        assertEquals(5,above(mini,front,6));
        assertEquals(0,above(front,mini,6));
        assertEquals(0,above(mini,new Node(0,1,5,true,true),6));
        assertEquals(0,above(mini,new Node(0,1,5,false,false),6));
        assertEquals(0,above(mini,front,7));
        assertEquals(0,above(mini,null,6));
    }

    @Test public void noCrossUserStaleRotationOrStaleRank() {
        for (Node n:new Node[]{new Node(10,1,4,true,false),new Node(0,0,4,true,false),
                new Node(0,1,5,true,false),new Node(0,1,-1,true,false),
                new Node(0,1,4,true,true),new Node(0,1,4,false,false)})
            assertEquals(0,above(n,front,6));
    }

    @Test public void compactOrderSurvivesMultipleOverlaps() {
        for (int z=0;z<5;z++) {
            Node peer=new Node(0,1,z,true,false);
            assertEquals(z+1,above(peer,front,6));
            assertEquals(0,above(mini,peer,6));
        }
    }
}
