package dev.e7g.padflow;

import org.junit.Test;
import static org.junit.Assert.*;

public class ImeJoinTest {
    private final ImeJoin<Object> join=new ImeJoin<>();
    private final Object pool=new Object(),lock=new Object(),tx=new Object();

    @Test public void exactScopeAndProcessorLockOnlyOnce() {
        join.enter(pool,lock);
        join.acquire(pool,tx);
        assertNull(join.take());
        synchronized (lock) {
            assertSame(tx,join.take());
            join.acquire(pool,new Object());
            assertNull(join.take());
        }
        join.exit();
    }

    @Test public void rejectAmbiguousPoolOrExpiredFrame() {
        synchronized (lock) {
            for (int i=0;i<6;i++) {
                join.enter(pool,lock);
                join.acquire(i==0 ? new Object() : pool,i==1 ? null : tx);
                if (i==2) join.acquire(pool,new Object());
                if (i==3) join.release(pool,tx);
                if (i==4) join.exit();
                if (i==5) { join.enter(pool,lock); join.acquire(pool,tx); join.exit(); }
                assertNull(join.take());
                if (i!=4) join.exit();
            }
            join.enter(pool,lock);
            join.acquire(pool,tx);
            assertSame(tx,join.take());
            join.exit();
        }
    }
}
