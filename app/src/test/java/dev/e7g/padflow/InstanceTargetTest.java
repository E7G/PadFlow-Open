package dev.e7g.padflow;

import java.util.Random;
import org.junit.Test;
import static org.junit.Assert.*;

public class InstanceTargetTest {
    private static final InstanceTarget TARGET=new InstanceTarget(12,10123,"app","Main");
    private static final SplitTarget SPLIT=SplitTarget.replace(12,0,true,1,0,"a",2,0,"b");

    @Test public void requireMultiInstancePublicStandardEntry() {
        for (int mask=0;mask<16;mask++) {
            InstanceTarget t=InstanceTarget.select(12,10123,0,0,0,"app","app","app","Main",
                    (mask&1)>0,(mask&2)>0,(mask&4)>0,(mask&8)>0);
            assertEquals(mask==7 ? TARGET : null,t);
        }
    }

    @Test public void rejectCrossProfileAndCrossPackage() {
        for (int mask=1;mask<32;mask++)
            assertNull(InstanceTarget.select(12,10123,mask&1,mask&2,mask&4,"app",
                    (mask&8)==0?"app":"other",(mask&16)==0?"app":"other","Main",true,true,true,false));
    }

    @Test public void identityDoesNotSurviveTaskOrAppReplacement() {
        assertNotEquals(TARGET,new InstanceTarget(13,10123,"app","Main"));
        assertNotEquals(TARGET,new InstanceTarget(12,10456,"app","Main"));
        assertNotEquals(TARGET,new InstanceTarget(12,10123,"app","Other"));
        assertNotEquals(TARGET,new InstanceTarget(12,10123,"other","Main"));
    }

    @Test public void splitAndInstanceFitCloverPicker() {
        CaptionPlan p=CaptionPlan.fit(631,1053,1.75f,SPLIT,TARGET);
        assertSame(SPLIT,p.split);
        assertSame(TARGET,p.instance);
        assertEquals(609,p.width);
        assertEquals(11,p.left,0);
        assertEquals(119,p.height);
    }

    @Test public void noShrinkingButtonsToInsertAnExtraChoice() {
        for(int w=273;w<=720;w++) {
            CaptionPlan p=CaptionPlan.fit(w,888,1.75f,SPLIT,TARGET);
            if (w<274) { assertNull(p); continue; }
            assertEquals(w>=442,p.split!=null);
            assertEquals(w>=526 || (w>=358 && w<442),p.instance!=null);
            int n=3+(p.split!=null?2:0)+(p.instance!=null?1:0);
            assertTrue(p.width/n>=84);
        }
    }

    @Test public void unsupportedEntryDoesNotChangeExistingLayout() {
        CaptionPlan p=CaptionPlan.fit(631,1053,1.75f,SPLIT,null);
        assertSame(SPLIT,p.split);
        assertNull(p.instance);
        assertEquals(560,p.width);
        assertEquals(378,CaptionPlan.fit(631,1053,1.75f,null,null).width);
    }

    @Test public void crossingFromNewToCloseNeverCommits() {
        CaptionPlan.Press p=new CaptionPlan.Press();
        p.down(4,506,44);
        assertFalse(p.within(5,509,44,14));
        assertFalse(p.within(4,506,44,14));
    }

    @Test public void twoPickerWindowsFitSideBySide() {
        Motion m=new Motion(1.75f);
        m.sync(0,49,1920,1102,631,1053,644,49,1920,1200);
        InstanceTarget.Bounds b=InstanceTarget.beside(m);
        assertEquals(631,b.width());
        assertEquals(1053,b.height());
        assertEquals(49,b.y());
        assertTrue(b.x()+b.width()<=644 || b.x()>=1275);
        assertEquals(644,m.x,0);
        assertEquals(49,m.y,0);
    }

    @Test public void projectedTaskAlwaysUsesDisplayCoordinates() {
        Motion m=new Motion(1.75f);
        assertNull(InstanceTarget.beside(m));
        Random r=new Random(32);
        for (int i=0;i<10000;i++) {
            boolean wide=r.nextBoolean();
            m.sync(0,49,wide?1920:1200,wide?1102:1822,301+r.nextInt(1800),
                    306+r.nextInt(1860),r.nextInt(1000),r.nextInt(1100),wide?1920:1200,wide?1200:1920);
            InstanceTarget.Bounds b=InstanceTarget.beside(m);
            assertTrue(b.width()>0 && b.height()>0);
            assertTrue(b.x()>=m.left && b.x()+b.width()<=m.right);
            assertTrue(b.y()>=m.top && b.y()+b.height()<=m.bottom);
        }
    }
}
