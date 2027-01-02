package dev.e7g.padflow;

import android.os.Handler;
import android.os.Looper;
import android.util.SparseArray;
import android.util.SparseIntArray;
import android.view.SurfaceControl;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import static de.robv.android.xposed.XposedHelpers.*;

/** Only the snapshot read leaves Shell. No WM pinning or focus changes. */
final class CompactLayers implements Runnable {
    private static final ThreadPoolExecutor reader=new ThreadPoolExecutor(0,1,15,TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(1),r->new Thread(r,"PadFlow-order"));
    record Root(int id,int user,Object token,int position,int rank,boolean eligible,boolean focused,
                boolean raised) {
        // Z is WM's partitioned rank, not task ID, focus history or traversal position.
        // Never step over an unknown root (including a system-owned pinned task).
        static Root top(Root[] roots,int user) {
            if (roots==null || user<0) return null;
            Root result=null;
            for (Root r:roots) {
                if (r==null || r.rank<0 || r.rank>=roots.length) return null;
                if (r.rank!=roots.length-1) continue;
                if (result!=null || !r.raised || r.focused || r.user!=user || r.token==null) return null;
                result=r;
            }
            return result;
        }

        // Only repair an entire contiguous block of our visible raised roots.
        // Never move a window past a hidden or foreign owner.
        static Root landing(Root[] roots,int count) {
            if (roots==null || count<2 || count>4 || roots.length<count) return null;
            int mask=0;
            Root top=null;
            for (Root r:roots) {
                if (r==null || r.rank<0 || r.rank>=roots.length) return null;
                int depth=roots.length-1-r.rank;
                if (depth>=count) {
                    if (r.focused || r.raised) return null;
                    continue;
                }
                if (!r.raised || r.token==null || r.user<0 || r.focused!=(depth==0) ||
                        (mask & (1<<depth))!=0) return null;
                mask|=1<<depth;
                if (depth==0) top=r;
            }
            return mask==(1<<count)-1 ? top : null;
        }

        static Root[] phoneOrder(Root[] roots,int arriving,int... peers) {
            int count=1+peers.length;
            if (count!=2 && count!=3) return null;
            Root front=landing(roots,count);
            if (front==null || front.id!=arriving) return null;
            Root[] order=new Root[count];
            for (Root r:roots) {
                int depth=front.rank-r.rank;
                if (depth>=count) continue;
                if (r.user!=0) return null;
                if (depth!=0 && r.id!=peers[0] && (count!=3 || r.id!=peers[1])) return null;
                for (Root old:order) if (old!=null && (r.id==old.id || r.token.equals(old.token))) return null;
                order[depth]=r;
            }
            return order;
        }
    }
    private final SparseArray<TaskWindow> windows;
    private final SparseArray<Lease> active=new SparseArray<>();
    private record Lease(TaskWindow window,int rank) {}
    private Handler handler;
    private final CompactOrder.Gate gate=new CompactOrder.Gate();
    private int samples;

    CompactLayers(SparseArray<TaskWindow> windows) { this.windows=windows; }

    void schedule() {
        if (!gate.pending() && active.size()==0 && windows.size()<2) return;
        if (!gate.change()) return;
        if (handler==null) handler=new Handler(Looper.myLooper());
        if (!handler.post(this)) gate.complete();
    }

    @Override public void run() {
        gate.begin();
        boolean compact=false,front=false;
        for (int i=0;i<windows.size();i++) {
            TaskWindow w=windows.valueAt(i);
            compact|=w.compactCandidate();
            front|=w.frontCandidate();
        }
        if (active.size()==0 && landed==null && !(compact && front)) { gate.complete(); return; }
        long start=System.nanoTime();
        try {
            reader.execute(()->{
                Root[] result=read();
                handler.post(()->accept(result,start));
            });
        } catch (RuntimeException failure) {
            ShellEntry.report(failure);
            accept(null,start);
        }
    }

    static boolean preview(Handler shell,java.util.function.Consumer<Root[]> accept) {
        try {
            reader.execute(()->{
                Root[] roots=read();
                shell.post(()->accept.accept(roots));
            });
            return true;
        } catch (java.util.concurrent.RejectedExecutionException busy) {
            return false; // Don't evict another pending order repair.
        }
    }

    private static Root[] read() {
        try {
            Object service=callStaticMethod(findClass("android.app.ActivityTaskManager",null),"getService");
            // ShellTaskOrganizer iterates by task ID, not by Z. Take one
            // snapshot on state changes, never on MOVE/IME ticks. Do not
            // inspect intents, labels or application identities.
            List<?> roots=(List<?>)callMethod(service,"getAllRootTaskInfosOnDisplay",0);
            int[] groups=new int[roots.size()];
            for (Object root:roots) {
                int z=getIntField(root,"position");
                if (z<0 || z>=groups.length || groups[z]!=0) return null;
                Object config=getObjectField(getObjectField(root,"configuration"),"windowConfiguration");
                groups[z]=(boolean)callMethod(config,"isAlwaysOnTop") ? CompactOrder.PINNED :
                        (int)callMethod(root,"getActivityType")==2 ? CompactOrder.HOME : CompactOrder.NORMAL;
            }
            Root[] result=new Root[groups.length];
            for (Object root:roots) {
                if (getIntField(root,"displayId")!=0) return null;
                int pos=getIntField(root,"position");
                boolean free=getBooleanField(root,"visible") &&
                        (boolean)callMethod(root,"isFreeform") && !(boolean)callMethod(root,"hasParentTask");
                result[pos]=new Root(getIntField(root,"taskId"),getIntField(root,"userId"),
                        getObjectField(root,"token"),pos,CompactOrder.layer(groups,pos),
                        free && groups[pos]==CompactOrder.NORMAL,getBooleanField(root,"isFocused"),
                        free && groups[pos]==CompactOrder.PINNED);
            }
            return result;
        } catch (Throwable failure) {
            ShellEntry.report(failure);
            return null;
        }
    }

    // A fullscreen CHANGE may submit the pre-raise layer in its finish
    // transaction. Reconcile only after that transaction has committed.
    private TaskWindow landed;
    void landed(TaskWindow window) {
        if (windows.size()<2 || !window.focusedMini()) return;
        landed=window;
        schedule();
    }

    private void reconcile(Root[] roots,TaskWindow mini) {
        Root top=Root.landing(roots,windows.size());
        if (top==null || windows.get(top.id())!=mini || !mini.focusedMini()) return;
        int seen=0;
        try (SurfaceControl.Transaction tx=new SurfaceControl.Transaction()) {
            for (Root root:roots) {
                if (!root.raised()) continue;
                int index=windows.indexOfKey(root.id());
                if (index<0 || (seen & (1<<index))!=0) return;
                TaskWindow w=windows.valueAt(index);
                if (!w.landingOwner(root,top.user())) return;
                seen|=1<<index;
                tx.setLayer(w.layerTask(),root.rank());
            }
            tx.apply();
            android.util.Log.d("PadFlowOrder","landed roots="+windows.size());
        }
    }

    private void accept(Root[] roots,long started) {
        long start=System.nanoTime();
        if (!gate.complete()) { schedule(); return; }
        TaskWindow mini=landed;
        landed=null;
        try {
            if (roots==null || start-started>250_000_000L) {
                apply(null,null,null,null,0);
                return;
            }
            if (mini!=null && mini.focusedMini() && active.size()==0) {
                reconcile(roots,mini);
                return;
            }
            SparseArray<CompactOrder.Node> nodes=new SparseArray<>();
            SparseIntArray ranks=new SparseIntArray();
            CompactOrder.Node anchor=null;
            TaskWindow target=null;
            boolean unique=true;
            for (Root root:roots) {
                int id=root.id();
                TaskWindow w=windows.get(id);
                Lease old=active.get(id);
                if (w==null && old==null) continue;
                if (old!=null && old.window.matchesRoot(root)) ranks.put(id,root.rank());
                if (w==null || !root.eligible()) continue;
                CompactOrder.Node node=w.orderNode(root);
                if (node==null) continue;
                nodes.put(id,node);
                if (node.focused()) {
                    if (anchor!=null || root.position()!=roots.length-1) unique=false;
                    anchor=node; target=w;
                }
            }
            apply(nodes,ranks,unique ? anchor : null,target,roots.length);
        } catch (Throwable failure) {
            ShellEntry.report(failure);
            try { apply(null,null,null,null,0); }
            catch (Throwable cleanup) { ShellEntry.report(cleanup); }
        } finally {
            if (samples<24) {
                long us=(System.nanoTime()-start)/1000;
                samples++;
                android.util.Log.d("PadFlowOrder","sync_us="+us+" lookup_us="+((start-started)/1000));
            }
        }
    }

    private void apply(SparseArray<CompactOrder.Node> nodes,SparseIntArray ranks,
                       CompactOrder.Node anchor,TaskWindow target,int count) {
        SparseArray<Lease> next=new SparseArray<>();
        try (SurfaceControl.Transaction tx=new SurfaceControl.Transaction()) {
            for (int i=active.size()-1;i>=0;i--) {
                Lease old=active.valueAt(i);
                int id=active.keyAt(i);
                if (anchor!=null && old.window==windows.get(id) &&
                        CompactOrder.above(nodes.get(id),anchor,count)>0) continue;
                int z=ranks==null ? old.rank : ranks.get(id,old.rank);
                if (old.window.layerTask().isValid())
                    tx.setLayer(old.window.layerTask(),z);
            }
            if (anchor!=null) for (int i=0;i<nodes.size();i++) {
                CompactOrder.Node node=nodes.valueAt(i);
                int relative=CompactOrder.above(node,anchor,count);
                if (relative==0) continue;
                int id=nodes.keyAt(i);
                TaskWindow w=windows.get(id);
                callMethod(tx,"setRelativeLayer",w.layerTask(),target.layerTask(),relative);
                next.put(id,new Lease(w,node.rank()));
            }
            if (active.size()!=0 || next.size()!=0) tx.apply();
            active.clear();
            for (int i=0;i<next.size();i++) active.append(next.keyAt(i),next.valueAt(i));
        }
    }
}
