package dev.e7g.padflow;

import java.util.ArrayList;

/** One cold OPEN, three or four normal windows. Keep the current centre order
 * on each chosen axis. Only 2^6 separation graphs even with four tasks. */
final class OpenPack {
    private static final int MAX=4;
    private final int[] start=new int[8],end=new int[8],pos=new int[8],size=new int[8];
    private final int[] low=new int[8],high=new int[8],best=new int[8];
    private final int[] before=new int[6],after=new int[6];
    private int count,edges;

    boolean fit(ArrayList<Motion> windows,long now) {
        count=windows.size();
        if (count<3 || count>MAX) return false;
        for (int i=0;i<count;i++) {
            Motion m=windows.get(i);
            if (!axis(i,m.left+m.fit.inset,m.right-m.fit.inset,m.x,m.finalWidth()) ||
                    !axis(i+MAX,m.top,m.bottom,m.y,m.finalHeight())) return false;
        }
        // Deliberate stacks are not a licence to rearrange a desktop.
        boolean collision=false;
        for (int i=0;i<count;i++) for (int j=i+1;j<count;j++) {
            if (apart(i,j) || apart(i+MAX,j+MAX)) continue;
            if (j<count-1) return false;
            collision=true;
        }
        if (!collision) return false;
        int gap=(int)(20*windows.get(0).density);
        if (!solve(gap) && !solve(0)) return false;
        for (int i=0;i<count;i++) windows.get(i).slideTo(best[i],best[i+MAX],now);
        return true;
    }

    // Rotation has no incoming task. Index the foremost window last
    // for the existing focus-weighted solver. Only write the projection;
    // the caller still owns the single display transaction.
    boolean rotate(LiveRotation.Hop[] hops,LiveRotation.Home[] result,float d) {
        count=hops.length;
        if (count!=MAX || result.length!=MAX) return false;
        for (int i=0;i<count;i++) {
            var h=hops[count-1-i].end();
            var area=h.layout();
            int pad=area.pad(h.w(),d);
            if (!axis(i,area.left()+pad,area.right()-pad,h.x(),h.w()) ||
                    !axis(i+MAX,area.top(),area.bottom(),h.y(),h.h())) return false;
        }
        if (!solve(Math.round(20*d)) && !solve(0)) return false;
        for (int i=0;i<count;i++) {
            int j=count-1-i;
            result[j]=hops[j].end().offset(best[i]-pos[i],best[i+MAX]-pos[i+MAX]);
        }
        return true;
    }

    private boolean axis(int k,float a,float b,float x,float w) {
        start[k]=Math.round(a);
        size[k]=Math.round(w);
        end[k]=Math.round(b)-size[k];
        pos[k]=Math.round(x);
        return Float.isFinite(a+b+x+w) && size[k]>0 && start[k]<=pos[k] && pos[k]<=end[k];
    }

    private boolean apart(int i,int j) {
        return pos[i]+size[i]<=pos[j] || pos[j]+size[j]<=pos[i];
    }

    private boolean solve(int gap) {
        long bestScore=Long.MAX_VALUE;
        int graphs=1<<(count*(count-1)/2);
        for (int mask=0;mask<graphs;mask++) {
            edges=0;
            for (int i=0;i<count;i++) for (int j=i+1;j<count;j++) {
                int axis=(mask&(1<<edges))==0 ? 0 : MAX;
                int a=i+axis,b=j+axis;
                boolean first=2*pos[a]+size[a]<=2*pos[b]+size[b];
                before[edges]=first ? a : b;
                after[edges++]=first ? b : a;
            }
            System.arraycopy(start,0,low,0,8);
            System.arraycopy(end,0,high,0,8);
            if (!tighten(gap)) continue;
            long score=0;
            // Anchor the incoming window as close as possible to the launch
            // point. Then prefer minimal movement of the most recent peers.
            for (int i=count-1;i>=0;i--) {
                long dx=pin(i),dy=pin(i+MAX);
                score+=(dx*dx+dy*dy)*(i+1);
                if (score>=bestScore || !tighten(gap)) { score=Long.MAX_VALUE; break; }
            }
            if (score<bestScore) {
                bestScore=score;
                System.arraycopy(low,0,best,0,8);
            }
        }
        return bestScore!=Long.MAX_VALUE;
    }

    private int pin(int k) {
        low[k]=high[k]=Math.max(low[k],Math.min(high[k],pos[k]));
        return low[k]-pos[k];
    }

    private boolean tighten(int gap) {
        for (int pass=0;pass<count;pass++) {
            boolean changed=false;
            for (int k=0;k<edges;k++) {
                int a=before[k],b=after[k],distance=size[a]+gap;
                if (high[b]-low[a]<distance) return false;
                if (low[b]<low[a]+distance) { low[b]=low[a]+distance; changed=true; }
                if (high[a]>high[b]-distance) { high[a]=high[b]-distance; changed=true; }
            }
            if (!changed) return true;
        }
        return false;
    }
}
