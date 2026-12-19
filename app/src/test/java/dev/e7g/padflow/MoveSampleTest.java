package dev.e7g.padflow;

import java.util.Random;
import org.junit.Test;
import static org.junit.Assert.*;

public class MoveSampleTest {
    private static final long MS=1_000_000L,T=91000*MS;
    private final MoveSample s=new MoveSample();

    private void line() {
        s.add(T,90,25);
        s.add(T+8*MS,95,22.5f);
        s.add(T+16*MS,100,20);
    }

    @Test public void samplesBothAxesWithOneFractionThenCatchesUp() {
        line();
        assertEquals(4*MS,s.sample(T+12*MS,100,20,1));
        assertEquals(97.5f,s.x,0);
        assertEquals(21.25f,s.y,0);
        assertEquals(0,s.sample(T+12*MS,100,20,1));
        assertEquals(100,s.x,0);
        assertEquals(20,s.y,0);
    }

    @Test public void snapsOnReversalStopAndTurn() {
        for (int[] delta:new int[][]{{-1,2},{0,0},{2,4},{0,-2}}) {
            line();
            s.add(T+24*MS,100+delta[0],20+delta[1]);
            assertEquals(0,s.sample(T+20*MS,100+delta[0],20+delta[1],2));
            assertEquals(100+delta[0],s.x,0);
            assertEquals(20+delta[1],s.y,0);
        }
    }

    @Test public void rejectsGapsRepeatedTimesAndBrokenClocks() {
        for (long t:new long[]{40,16,13,0}) {
            line();
            s.add(T+t*MS,105,18);
            assertEquals(0,s.sample(T+(t-3)*MS,105,18,2));
        }
    }

    @Test public void changedGeometryOrNewGestureCannotReplayOldInput() {
        line();
        assertEquals(0,s.sample(T+11*MS,123,20,2));
        assertEquals(123,s.x,0);
        s.reset();
        s.add(T+17*MS,101,19);
        assertEquals(0,s.sample(T+14*MS,101,19,2));
        assertEquals(101,s.x,0);
    }

    @Test public void noPredictionOrExcessiveDistance() {
        line();
        assertEquals(0,s.sample(T+17*MS,100,20,2));
        assertEquals(100,s.x,0);
        assertEquals(0,s.sample(T+8*MS,100,20,1));
        assertEquals(100,s.x,0);
        line();
        assertEquals(7*MS,s.sample(T,100,20,2));
    }

    @Test public void randomMovesAreBoundedByActualSegmentAndDistance() {
        Random random=new Random(29);
        long t=T;
        float x=900,y=300;
        int changed=0;
        for (int i=0;i<30000;i++) {
            long dt=(1+random.nextInt(19))*MS;
            t+=dt;
            float u=x+random.nextInt(15)-7,v=y+random.nextInt(15)-7;
            s.add(t,u,v);
            long back=s.sample(t+(random.nextInt(15)-11)*MS,u,v,1.75f);
            if (back>0) changed++;
            assertTrue(back>=0 && back<=Math.min(dt,7*MS));
            assertEquals(u+(x-u)*back/dt,s.x,.001f);
            assertEquals(v+(y-v)*back/dt,s.y,.001f);
            assertTrue(Math.hypot(s.x-u,s.y-v)<=7.001);
            x=u; y=v;
        }
        assertTrue(changed>1000);
    }

    @Test public void steadySwipeHasUniformStepsDespiteUnevenDispatch() {
        // Alternating 10 and 22 ms between newest samples across 16 ms pulses.
        long timestamp=T;
        float before=0;
        for (int i=0;i<60;i++) {
            long target=T+(16*i+16)*MS;
            long end=target+((i&1)==0?7:1)*MS;
            while (timestamp<end) {
                timestamp=timestamp<end-8*MS ? Math.min(timestamp+8*MS,end-8*MS) : end;
                s.add(timestamp,(timestamp-T)/MS*.5f,50);
            }
            s.sample(target,(timestamp-T)/MS*.5f,50,2);
            assertEquals(8,s.x-before,.001);
            before=s.x;
        }
    }
}
