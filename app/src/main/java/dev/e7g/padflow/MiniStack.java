package dev.e7g.padflow;

import java.util.ArrayList;
import java.util.Comparator;

/** Release-time planner. Keep the grabbed mini at the preview position if
 * an order-preserving shift of its idle neighbours can clear the whole gap. */
final class MiniStack {
    private static final Comparator<Motion> BOTTOM_FIRST=(a,b)->Float.compare(b.slotTop,a.slotTop);
    private final ArrayList<Motion> column=new ArrayList<>();
    private float[] trial=new float[4],best=new float[4];

    void makeRoom(ArrayList<Motion> slots,Motion drop,boolean right,float y,SideRail rail) {
        try {
            int first=-1,last=-1;
            float gap=6*drop.density,end=y+drop.h*drop.scale;
            for (int i=0;i<slots.size();i++) {
                Motion peer=slots.get(i);
                if (!EdgeSlots.sameLayout(drop,peer)) continue;
                // Do not move a column across a bubble or through a very
                // narrow viewport where opposite-edge slots could overlap.
                if (peer.slotRightEdge!=right) {
                    float width=.46f*(drop.right-drop.left)+12*drop.density;
                    if (right ? peer.slotRight>drop.right-width : peer.slotLeft<drop.left+width) return;
                    continue;
                }
                if (peer.mode!=Motion.Mode.MINI) return;
                if (peer.slotRotation!=drop.slotRotation || peer.slotUser!=drop.slotUser) return;
                if (end+gap>peer.slotTop+.01f && y<peer.slotBottom+gap-.01f) {
                    last=column.size();
                    if (first<0) first=last;
                }
                column.add(peer);
            }
            if (first<0) return;
            int n=column.size();
            if (trial.length<n) {
                trial=new float[n];
                best=new float[n];
            }
            float cost=Float.POSITIVE_INFINITY;
            // Bottom first: indices below split move down, the rest up.
            // Include a split between hits, not just the two extremes.
            for (int split=first;split<=last+1;split++) {
                float distance=push(split-1,-1,end,gap,rail)+push(split,1,y,gap,rail);
                if (distance>=cost) continue;
                cost=distance;
                System.arraycopy(trial,0,best,0,n);
            }
            if (!Float.isFinite(cost)) return;
            // Publish every reservation before scheduling any renderer.
            for (int i=0;i<n;i++) {
                Motion peer=column.get(i);
                if (peer.slotTop==best[i]) { best[i]=Float.NaN; continue; }
                peer.shiftMini(best[i]);
            }
            slots.sort(BOTTOM_FIRST);
            for (int i=0;i<n;i++)
                if (!Float.isNaN(best[i])) column.get(i).slotShifted.run();
        } finally {
            column.clear();
        }
    }

    private float push(int i,int step,float edge,float gap,SideRail rail) {
        float distance=0;
        for (;i>=0 && i<column.size();i+=step) {
            Motion peer=column.get(i);
            float h=peer.h*peer.slotScale;
            float y=step<0 ? Math.max(peer.slotTop,edge+gap) : Math.min(peer.slotTop,edge-gap-h);
            if (Math.abs(y-peer.slotTop)<=.01f) y=peer.slotTop;
            else {
                // Adjust the trial before costing it and propagating the
                // next edge. A blocked chain cannot partially move a peer.
                int padding=peer.bubble.space;
                if (rail.blocks(peer,peer.slotRightEdge,peer.slotLeft,peer.slotRight) &&
                        rail.overlaps(y,h,padding))
                    y=step<0 ? rail.bottom+padding : rail.top-padding-h;
                if (y<peer.top+12*peer.density || y+h>peer.bottom-12*peer.density ||
                        peer.animating() || peer.canShift==null || peer.slotShifted==null ||
                        !peer.canShift.getAsBoolean()) return Float.POSITIVE_INFINITY;
                distance+=Math.abs(y-peer.slotTop);
            }
            trial[i]=y;
            edge=step<0 ? y+h : y;
        }
        return distance;
    }
}
