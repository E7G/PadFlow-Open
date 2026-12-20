package dev.e7g.padflow;

import java.util.Random;
import org.junit.Test;
import static org.junit.Assert.*;

public class CardFlightTest {
    @Test public void remoteFractionIsNotEasedTwice() {
        for (int ms=10;ms<900;ms+=13) {
            float phase=CardFlight.phase(ms,1);
            flight.project(phase);
            float x=flight.center,y=flight.top,w=flight.width,h=flight.height;
            flight.projectProgress(CardFlight.tail(phase).at(0));
            assertEquals(x,flight.center,.001); assertEquals(y,flight.top,.001);
            assertEquals(w,flight.width,.001); assertEquals(h,flight.height,.001);
        }
        flight.projectProgress(1);
        assertEquals(window.toX,flight.center-flight.width/2,.001);
        assertEquals(window.toY,flight.top,.001);
    }
    private final CardOrigin card=CardOrigin.capture(1920,1200,1,118,507,560,783);
    private final DockLaunch window=DockLaunch.plan(71,-1,1920,1200,1.75f,601,156,718,888,1,600,card);
    private final CardFlight flight=new CardFlight(window,card);

    @Test public void noFrameNeverAdvancesTheWindow() {
        flight.project(CardFlight.phase(260,1));
        assertEquals(0,flight.close(),0);
        flight.commit(.42f);
        assertEquals(0,flight.close(),0);
        assertEquals(300,CardFlight.remaining(flight.close()));
    }

    @Test public void ignoreStaleCallbacksAndLateCommits() {
        flight.commit(.20f); flight.commit(.41f); flight.commit(.30f);
        flight.commit(1); flight.commit(Float.NaN);
        assertEquals(.41f,flight.close(),0);
        flight.commit(.50f);
        assertEquals(.41f,flight.close(),0);
    }

    @Test public void firstDrawPreservesTheWholeThumbnail() {
        flight.project(0);
        assertEquals(339,flight.center,.001); assertEquals(507,flight.top,.001);
        assertEquals(442,flight.width,.001); assertEquals(276,flight.height,.001);
        flight.project(1);
        assertEquals(960,flight.center,.001); assertEquals(156,flight.top,.001);
        assertEquals(718,flight.width,.001); assertEquals(888,flight.height,.001);
    }

    @Test public void pendingCannotFinishTheRemoteAnimation() {
        float previous=0;
        for (int ms=0;ms<=900;ms++) {
            float u=CardFlight.phase(ms,1);
            assertTrue(u>=previous && u<.60f);
            assertTrue(CardFlight.remaining(u)>=125);
            previous=u;
        }
        assertTrue(CardFlight.phase(900,.1f)<.72f);
        assertEquals(0,CardFlight.phase(-1,1),0);
        assertEquals(0,CardFlight.phase(140,0),0);
        assertEquals(0,CardFlight.phase(140,Float.NaN),0);
        assertEquals(CardFlight.phase(250,1),CardFlight.phase(500,2),0);
    }

    @Test public void normalWaitAlignsBothEdgesWithTheFirstRemoteFrame() {
        for (int ms=230;ms<=900;ms++) {
            float u=CardFlight.phase(ms,1);
            flight.project(u);
            float p=CardFlight.tail(u).at(0),s=window.fromScale*(1-p)+p;
            assertEquals(718*s,flight.width,.001);
            assertEquals(888*s,flight.height,.001);
            assertEquals(window.fromX*(1-p)+window.toX*p,flight.center-flight.width*.5f,.001);
            assertEquals(window.fromY*(1-p)+window.toY*p,flight.top,.001);
        }
    }

    @Test public void launcherKeepsItsLeadWithoutAdvancingTheWindow() {
        flight.project(.38f);
        flight.commit(.38f);
        flight.project(.40f);
        float phase=flight.close();
        flight.commit(.40f);
        assertEquals(CardOrigin.progress(.38f),CardFlight.tail(phase).at(0),0);
        assertEquals(CardOrigin.progress(.40f),flight.previewFloor(),0);
        assertTrue(CardFlight.tail(phase).at(1)>flight.previewFloor());
    }

    @Test public void initialSpeedFollowsDelayedLauncherNotFullSpeedClock() {
        for (int ms=25;ms<900;ms+=13) {
            float phase=CardFlight.phase(ms,1);
            CardOrigin.Tail tail=CardFlight.tail(phase);
            float incoming=(CardOrigin.progress(CardFlight.phase(ms+1,1))
                    -CardOrigin.progress(CardFlight.phase(ms-1,1)))/2;
            float right=(tail.at(.5f/CardFlight.remaining(phase))-tail.at(0))*2;
            assertEquals(incoming,right,.00009);
        }
    }

    @Test public void normalHandoffsReduceFirstJumpAndRetainDeadline() {
        for (int ms=200;ms<500;ms+=5) {
            float phase=CardFlight.phase(ms,1);
            CardOrigin.Tail tail=CardFlight.tail(phase);
            long duration=CardFlight.remaining(phase);
            float initial=tail.at(0);
            float oldFirst=CardOrigin.progress(phase+(1-phase)*(16.67f/duration))-initial;
            float last=initial;
            for (int frame=1;last<1 && frame<=15;frame++) {
                float next=tail.at(16.67f*frame/duration);
                if (frame==1) assertTrue(next-initial<oldFirst*.55f);
                assertTrue(next>=last && next-last<oldFirst*.78f);
                last=next;
            }
            assertEquals(1,last,0);
        }
    }

    @Test public void noHandoffKeepsTheOriginalSpring() {
        CardOrigin.Tail tail=CardFlight.tail(0);
        for (int i=0;i<=100;i++)
            assertEquals(CardOrigin.progress(i*.01f),tail.at(i*.01f),.000001);
        assertEquals(0,tail.at(Float.NaN),0);
    }

    @Test public void continuationDoesNotRestartTheSpring() {
        for (int ms=0;ms<=900;ms+=10) {
            float u=CardFlight.phase(ms,1);
            CardOrigin.Tail tail=CardFlight.tail(u);
            float previous=CardOrigin.progress(u);
            assertEquals(previous,CardFlight.tail(u).at(0),0);
            for (int i=1;i<=100;i++) {
                float p=tail.at(i*.01f);
                assertTrue(p>=previous && p<=1);
                previous=p;
            }
            assertEquals(1,previous,.00001);
        }
    }

    @Test public void bothOrientationsStayOnScreenThroughoutTheCrop() {
        Random r=new Random(230);
        for (int i=0;i<20000;i++) {
            boolean portrait=r.nextBoolean();
            int sw=portrait?1200:1920,sh=portrait?1920:1200;
            int w=718,h=portrait?1033:888,rot=portrait?0:1;
            int cw=150+r.nextInt(650),ch=130+r.nextInt(800);
            int x=r.nextInt(sw-cw+1),y=r.nextInt(sh-ch+1);
            CardOrigin start=CardOrigin.capture(sw,sh,rot,x,y,x+cw,y+ch);
            DockLaunch a=DockLaunch.plan(5,-1,sw,sh,1.75f,(sw-w)/2,(sh-h)/2,w,h,rot,600,start);
            CardFlight f=new CardFlight(a,start);
            float u=CardFlight.phase(r.nextInt(900),1);
            f.project(u);
            float p=CardFlight.tail(u).at(0);
            assertTrue(f.width>0 && f.height>0);
            assertTrue(f.center-f.width*.5f>=-.001 && f.center+f.width*.5f<=sw+.001);
            assertTrue(f.top>=0 && f.top+f.height<=sh+.001);
            assertEquals(start.centerX*(1-p)+sw*.5f*p,f.center,.001);
            assertEquals(start.top*(1-p)+a.top*p,f.top,.001);
        }
    }
}
