package dev.e7g.padflow;

import java.util.ArrayDeque;
import org.junit.Test;
import static org.junit.Assert.*;

public class ImeProcessorTest {
    interface Host {
        int onImeStartPositioning(int display,int hidden,int shown,boolean showing,boolean floating);
        void onImePositionChanged(int display,int y);
        void onImeEndPositioning(int display,boolean cancelled);
        void onImeVisibilityChanged(int display,boolean visible);
        void onImeControlTargetChanged(int display,boolean control);
        default void onImeRequested(int display,boolean show) {}
    }
    interface Changed extends Host { long extraFlag(); }

    private boolean owner=true;
    private final EdgeSlots slots=new EdgeSlots();
    private final Motion m=MotionTest.pad();
    private final ArrayDeque<Runnable> queue=new ArrayDeque<>();
    private final ImeProcessor processor=new ImeProcessor(new ImeTrack(slots),()->owner,
            queue::add,e->{throw new AssertionError(e);});

    @Test public void doesNotConsumeFlagsOrConfuseProcessorIdentity() throws Exception {
        Host host=(Host)processor.create(Host.class);
        assertTrue(host.equals(host));
        assertFalse(host.equals(processor.create(Host.class)));
        assertEquals(System.identityHashCode(host),host.hashCode());
        assertNotNull(host.toString());
        assertEquals(0,host.onImeStartPositioning(0,1920,800,true,false));
        host.onImePositionChanged(0,1430);
        assertEquals(1397,slots.movableBottom(m),0);
        host.onImeEndPositioning(0,false);
        assertEquals(767,slots.movableBottom(m),0);
        host.onImeRequested(0,false);
        assertEquals(767,slots.movableBottom(m),0);
        host.onImeControlTargetChanged(0,false);
        assertEquals(m.bottom,slots.movableBottom(m),0);
    }
    @Test public void ignoresSecondaryDisplayAndOtherThread() throws Exception {
        Host host=(Host)processor.create(Host.class);
        host.onImeStartPositioning(0,1920,800,true,false);
        host.onImePositionChanged(1,800);
        host.onImeEndPositioning(1,false);
        owner=false;
        host.onImePositionChanged(0,800);
        host.onImeEndPositioning(0,false);
        assertEquals(m.bottom,slots.movableBottom(m),0);
        owner=true;
        host.onImeEndPositioning(0,false);
        assertEquals(767,slots.movableBottom(m),0);
    }
    @Test public void delayedCancellationCannotClearTheNextAnimation() throws Exception {
        Host host=(Host)processor.create(Host.class);
        host.onImeStartPositioning(0,1920,900,true,false);
        host.onImePositionChanged(0,1444);
        host.onImeEndPositioning(0,true);
        host.onImeVisibilityChanged(0,false);
        host.onImeStartPositioning(0,1920,900,false,false);
        assertEquals(2,queue.size());
        while (!queue.isEmpty()) queue.remove().run();
        assertEquals(1411,slots.movableBottom(m),0);
        host.onImeEndPositioning(0,false);
        assertEquals(m.bottom,slots.movableBottom(m),0);
    }
    @Test(expected=NoSuchMethodException.class)
    public void incompatibleContractsDeclinedBeforeRegistration() throws Exception {
        processor.create(Changed.class);
    }
}
