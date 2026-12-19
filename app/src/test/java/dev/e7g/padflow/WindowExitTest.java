package dev.e7g.padflow;

import org.junit.Test;
import static org.junit.Assert.*;
import static dev.e7g.padflow.WindowExit.*;

public class WindowExitTest {
    @Test public void standaloneRootSeparatesMinimizeFromClose() {
        assertEquals(SEND_BACK,route(Motion.Action.MINIMIZE,true,true,true,false,false,false));
        assertEquals(CLOSE,route(Motion.Action.CLOSE,true,true,true,false,false,false));
    }

    @Test public void leaveDeskAndPinnedTasksToTheirController() {
        for (Motion.Action action:new Motion.Action[]{Motion.Action.MINIMIZE,Motion.Action.CLOSE}) {
            assertEquals(DESKTOP,route(action,true,true,true,true,true,false));
            assertEquals(DESKTOP,route(action,true,true,true,false,false,true));
            assertEquals(CANCEL,route(action,true,true,true,false,true,false));
        }
    }

    @Test public void onlyExplicitFocusedVisibleCloseMayRemove() {
        for (int i=0;i<64;i++) for (Motion.Action action:Motion.Action.values()) {
            boolean same=(i&1)!=0, focused=(i&2)!=0, visible=(i&4)!=0;
            boolean desk=(i&8)!=0, child=(i&16)!=0, pinned=(i&32)!=0;
            WindowExit out=route(action,same,focused,visible,desk,child,pinned);
            assertEquals(i==7 && action==Motion.Action.CLOSE,out==CLOSE);
            assertEquals(i==7 && action==Motion.Action.MINIMIZE,out==SEND_BACK);
            if (!same || !focused || !visible) assertEquals(CANCEL,out);
        }
    }
}
