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

    @Test public void miniatureUsesTheWholeSteadyIntervalAndThenCatchesUp() {
        s.add(T,21,70);
        s.add(T+10*MS,31,74);
        s.add(T+20*MS,41,78);
        assertEquals(9*MS,s.sample(T+11*MS,41,78,1.75f,true));
        assertEquals(32,s.x,.001);
        assertEquals(74.4,s.y,.001);
        assertEquals(0,s.sample(T+11*MS,41,78,1.75f,true));
        assertEquals(41,s.x,0);
        assertEquals(78,s.y,0);
    }

    @Test public void miniCapPreservesDirectionAndNeverSmoothsAReversal() {
        s.add(T,100,100);
        s.add(T+10*MS,112,116);
        s.add(T+20*MS,124,132);
        assertEquals(4*MS,s.sample(T+10*MS,124,132,1,true),1);
        assertEquals(119.2,s.x,.001);
        assertEquals(125.6,s.y,.001);
        s.add(T+30*MS,112,116);
        assertEquals(0,s.sample(T+21*MS,112,116,1,true));
        assertEquals(112,s.x,0);
        s.add(T+40*MS,100,100);
        assertEquals(0,s.sample(T+45*MS,100,100,1,true));
        assertEquals(100,s.x,0);
    }

    @Test public void miniCanUsePriorSegmentButNotAcrossReversalOrGap() {
        s.add(T,100,100);
        s.add(T+10*MS,110,102);
        s.add(T+18*MS,118,106);
        assertEquals(14*MS,s.sample(T,118,106,2,true));
        assertEquals(104,s.x,.001);
        assertEquals(100.8,s.y,.001);
        s.add(T+26*MS,110,102);
        assertEquals(0,s.sample(T+15*MS,110,102,2,true));
        s.add(T+60*MS,90,92);
        s.add(T+68*MS,82,88);
        assertEquals(0,s.sample(T+56*MS,82,88,2,true));
    }

    @Test public void steadyMiniCoversUnevenInputPhaseAtSixtyHz() {
        long sent=T;
        for (int i=1;i<=120;i++) {
            long frame=T+i*16_666_667L;
            while (sent+10*MS<=frame+((i%4)+7)*MS) {
                sent+=10*MS;
                s.add(sent,(sent-T)/MS,(sent-T)/MS*.4f);
            }
            if (i<2) continue;
            long target=frame-3*MS;
            s.sample(target,(sent-T)/MS,(sent-T)/MS*.4f,1.75f,true);
            float x=(float)(target-T)/MS;
            assertEquals(x,s.x,.01);
            assertEquals(.4f*x,s.y,.01);
        }
    }

    @Test public void miniatureTranslationCannotCarryAnUnsettledTransform() {
        Motion m=new Motion(1.75f,new EdgeSlots());
        for (int side=0;side<=1;side++) {
            m.hide();
            m.sync(0,49,1920,1102,718,888,601,156,1920,1200);
            assertFalse(m.miniTranslationOnly());
            assertTrue(m.reserveCorner(side));
            m.beginMove();
            m.drag(Motion.Grip.MOVE,side==0?1040:-1040,416);
            assertTrue(m.miniTranslationOnly());
            assertFalse(m.translationOnly());
            m.projectionPending=true;
            assertFalse(m.miniTranslationOnly());
            m.projectionPending=false;
            m.lift.start(1);
            assertFalse(m.miniTranslationOnly());
            m.lift.hold(1);
            assertTrue(m.miniTranslationOnly());
            m.scale+=.02f;
            assertFalse(m.miniTranslationOnly());
        }
    }

    @Test public void miniatureSamplesNeverAlterTheReleasePosition() {
        Motion m=new Motion(1.75f,new EdgeSlots());
        m.sync(0,49,1920,1102,718,888,601,156,1920,1200);
        assertTrue(m.reserveCorner(0));
        m.beginMove();
        for (int i=0;i<=3;i++) {
            m.drag(Motion.Grip.MOVE,i*10,i*4);
            s.add(T+i*10*MS,m.x,m.y);
        }
        float x=m.x,y=m.y;
        assertTrue(s.sample(T+22*MS,m.x,m.y,1.75f,true)>0);
        assertTrue(s.x<x && s.y<y);
        assertEquals(x,m.x,0);
        assertEquals(y,m.y,0);
        assertEquals(Motion.Action.NONE,m.end(Motion.Grip.MOVE,162,221,30,12,0,0,false,T+35*MS));
        assertFalse(m.miniTranslationOnly());
        m.step(Long.MAX_VALUE);
        assertEquals(21,m.x,.001);
        assertEquals(y,m.y,.01);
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
