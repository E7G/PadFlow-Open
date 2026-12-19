package dev.e7g.padflow;

import org.junit.Test;
import static org.junit.Assert.*;

public class IconRequestTest {
    private final IconRequest request=new IconRequest();
    private final Object host=new Object(),source=new Object(),item=new String("app");

    @Test public void consumeOriginalIdentityOnlyOnce() {
        assertFalse(request.take(host,source,item));
        assertTrue(request.begin(host,source,item));
        assertFalse(request.take(new Object(),source,item));
        assertFalse(request.take(host,new Object(),item));
        assertFalse(request.take(host,source,new String("app")));
        assertTrue(request.take(host,source,item));
        assertFalse(request.take(host,source,item));
        assertFalse(request.take(host,null,item));
        assertFalse(request.begin(host,source,item));
        request.end();
        assertTrue(request.begin(host,source,item));
    }

    @Test public void noLateOrNestedLaunch() {
        assertFalse(request.begin(host,null,item));
        assertTrue(request.begin(host,source,item));
        assertFalse(request.begin(host,source,new Object()));
        request.end();
        assertFalse(request.take(host,source,item));
    }

    @Test public void drawerRequiresSuccessfulMatchingConfiguredLaunch() {
        assertTrue(request.begin(host,source,item));
        request.configured();
        assertFalse(request.accepted(host,source,item,true));
        assertTrue(request.take(host,source,item));
        assertFalse(request.accepted(host,source,item,true));
        request.configured();
        assertFalse(request.accepted(host,source,new Object(),true));
        assertTrue(request.accepted(host,source,item,true));
        assertFalse(request.accepted(host,source,item,true));
        request.end();
        assertFalse(request.accepted(host,source,item,true));
    }

    @Test public void cancelledOrFailedLaunchDoesNotDismissDrawer() {
        for (boolean cancel:new boolean[]{true,false}) {
            assertTrue(request.begin(host,source,item));
            assertTrue(request.take(host,source,item));
            request.configured();
            if (cancel) request.end();
            else assertFalse(request.accepted(host,source,item,false));
            assertFalse(request.accepted(host,source,item,true));
            request.end();
        }
    }

    @Test public void workerCannotConsumePresentationRequest() throws InterruptedException {
        boolean[] captured={false};
        assertTrue(request.begin(host,source,item));
        Thread worker=new Thread(()->captured[0]=request.take(host,source,item));
        worker.start(); worker.join();
        assertFalse(captured[0]);
        assertTrue(request.take(host,source,item));
    }

    @Test public void onlyOrdinaryEnabledCurrentUserMainIcon() {
        for (int type:new int[]{-1,0,1,2,4,6,7,10}) for (int flags=0;flags<64;flags++) {
            assertEquals(type==0 && flags==0,IconRequest.eligible(type,(flags&1)==0,
                    (flags&2)!=0,(flags&4)!=0,(flags&8)==0,(flags&16)==0,(flags&32)==0));
        }
    }
}
