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
