package dev.e7g.padflow;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.Test;
import static org.junit.Assert.*;

public class PickerIndexTest {
    @Test public void coldSpellingDoesNotBlockIconsOrRepeatPerKeystroke() throws Exception {
        CountDownLatch started=new CountDownLatch(1),release=new CountDownLatch(1);
        CountDownLatch first=new CountDownLatch(1),next=new CountDownLatch(1);
        try (var panel=new PickerIndex.Loader()) {
            assertTrue(panel.spell(()->{
                started.countDown();
                try { release.await(); } catch (InterruptedException stopped) { Thread.currentThread().interrupt(); }
            }));
            assertTrue(started.await(3,TimeUnit.SECONDS));
            assertFalse(panel.spell(()->{}));
            panel.execute(first::countDown);
            panel.execute(()->{ if (first.getCount()==0) next.countDown(); });
            assertTrue(next.await(3,TimeUnit.SECONDS));
        } finally { release.countDown(); }
    }

    @Test public void closingPanelInterruptsItsJobAndDropsOnlyItsQueuedLookup() throws Exception {
        CountDownLatch started=new CountDownLatch(1),stopped=new CountDownLatch(1);
        CountDownLatch release=new CountDownLatch(1),done=new CountDownLatch(1);
        AtomicBoolean stale=new AtomicBoolean();
        try (var active=new PickerIndex.Loader(); var pending=new PickerIndex.Loader();
             var fresh=new PickerIndex.Loader()) {
            assertTrue(active.spell(()->{
                started.countDown();
                try { release.await(); } catch (InterruptedException expected) { stopped.countDown(); }
            }));
            assertTrue(started.await(3,TimeUnit.SECONDS));
            assertTrue(pending.spell(()->stale.set(true)));
            pending.close();
            assertTrue(pending.isShutdown());
            assertFalse(pending.spell(()->stale.set(true)));
            assertTrue(fresh.spell(done::countDown));
            active.close();
            assertTrue(stopped.await(3,TimeUnit.SECONDS));
            assertTrue(done.await(3,TimeUnit.SECONDS));
            assertFalse(stale.get());
        } finally { release.countDown(); }
    }

    private static PickerIndex index(String... names) {
        return new PickerIndex(names.length,i->names[i]);
    }

    private static void rows(PickerIndex panel,int... expected) {
        assertEquals(expected.length,panel.size());
        for (int i=0;i<expected.length;i++) assertEquals(expected[i],panel.id(i));
        assertEquals(-1,panel.id(-1));
        assertEquals(-1,panel.id(expected.length));
    }

    @Test public void literalSearchDoesNotStartRomanizationForHanOrDigits() {
        var panel=index("应用 12","应用","测试");
        rows(panel,0,1,2);
        assertTrue(panel.filter(" 应用 "));
        assertFalse(panel.wantsSpelling());
        rows(panel,0,1);
        assertFalse(panel.filter("应用"));
        panel.filter("12");
        assertFalse(panel.wantsSpelling());
        rows(panel,0);
        panel.filter(" ");
        rows(panel,0,1,2);
    }

    @Test public void acceptUsesCurrentTextNotWorkerStartText() {
        var panel=index("计算器","相机");
        panel.filter("jsq");
        assertTrue(panel.wantsSpelling());
        var keys=panel.build(x->x.equals("计算器")?"jì suàn qì":"xiāng jī");
        panel.filter(" XJ ");
        assertTrue(panel.accept(keys));
        assertFalse(panel.wantsSpelling());
        rows(panel,1);
        panel.filter("Ji Suan Qi");
        rows(panel,0);
        panel.filter("SUAN");
        rows(panel,0);
        panel.filter("jsq");
        rows(panel,0);
        panel.filter("计算");
        rows(panel,0);
    }

    @Test public void clearedQueryCannotBeRestoredByDelayedWorker() {
        var panel=index("计算器","测试");
        panel.filter("jsq");
        var keys=panel.build(x->"ji suan qi");
        panel.filter("");
        assertFalse(panel.accept(keys));
        rows(panel,0,1);
        assertFalse(panel.accept(keys));
        rows(panel,0,1);
    }

    @Test public void existingHitsDoNotMoveWhenAliasesArrive() {
        var panel=index("计算器","JSQ","JSQ 工具","计算器");
        panel.rank(Set.of("3"),Integer::toString);
        panel.filter("jsq");
        rows(panel,1,2);
        var keys=panel.build(x->x.startsWith("jsq")?"jsq gōng jù":"jì suàn qì");
        assertTrue(panel.accept(keys));
        rows(panel,1,2,3,0);
        panel.rank(Set.of("0","2"),Integer::toString);
        rows(panel,2,1,0,3);
        panel.filter("");
        rows(panel,0,2,1,3);
    }

    @Test public void staleIdsAreRejectedAfterAPinOrSearch() {
        var panel=index("A","AB","B");
        int first=panel.id(0);
        assertTrue(panel.bound(0,first));
        panel.rank(Set.of("2"),Integer::toString);
        assertFalse(panel.bound(0,first));
        assertTrue(panel.bound(1,first));
        panel.filter("B");
        assertFalse(panel.bound(1,first));
        assertFalse(panel.bound(-1,-1));
        assertFalse(panel.bound(2,1));
        assertFalse(panel.bound(0,2L+(1L<<32)));
        rows(panel,2,1);
    }

    @Test public void noTransformStillKeepsLabelSelection() {
        var panel=index("Camera","相机");
        panel.filter("cam");
        assertFalse(panel.accept(null));
        assertFalse(panel.accept(new PickerIndex.Spelling[1]));
        rows(panel,0);
        panel.filter("相机");
        rows(panel,1);
    }

    @Test public void romanizesOnlyHanAndNeverRecomputesWhenTyping() {
        var panel=index("A","😀","中文 2","123","PFCount");
        int[] calls={0};
        panel.accept(panel.build(x->{ calls[0]++; return "zhōng wén 2"; }));
        for (String key:new String[]{"z","zw","zw2","zhongwen2","wen 2"}) {
            panel.filter(key);
            rows(panel,2);
        }
        panel.filter("pfcount");
        rows(panel,4);
        assertEquals(1,calls[0]);
    }

    @Test public void canceledWorkerCannotPublishPartialMatches() {
        var panel=index("甲","乙");
        try {
            assertNull(panel.build(x->{Thread.currentThread().interrupt(); return "jiǎ";}));
        } finally {
            Thread.interrupted();
        }
        rows(panel,0,1);
    }

    @Test public void pinAndUnpinKeepLocaleOrderWithOnePassOverKeys() {
        Random random=new Random(3241);
        for (int n:new int[]{0,1,2,29,512}) {
            var panel=new PickerIndex(n,i->i%2==0?"alpha":"beta");
            var pins=new HashSet<String>();
            for (int round=0;round<50;round++) {
                if (n>0) {
                    String pin="app"+random.nextInt(n);
                    if (!pins.remove(pin)) pins.add(pin);
                }
                boolean filtered=(round&1)!=0;
                panel.filter(filtered?"be":"");
                int[] hits={0};
                panel.rank(pins,i->{hits[0]++;return "app"+i;});
                assertEquals(n,hits[0]);
                var expected=new ArrayList<Integer>();
                for (boolean pinned:new boolean[]{true,false})
                    for (int i=0;i<n;i++)
                        if (pins.contains("app"+i)==pinned && (!filtered || i%2==1)) expected.add(i);
                rows(panel,expected.stream().mapToInt(i->i).toArray());
            }
        }
    }
}
