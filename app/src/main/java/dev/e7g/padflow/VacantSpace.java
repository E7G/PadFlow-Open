package dev.e7g.padflow;

import java.util.ArrayList;

/** A second pass only when the first choice covers another task. Never
 * reorder the neighbours. Retain the original candidate if no clear slot
 * exists. All scratch space belongs to one display, not to the frame loop. */
final class VacantSpace {
    private static final int MAX=12;
    private final int[] l=new int[MAX],t=new int[MAX],r=new int[MAX],b=new int[MAX];
    private final int[] xs=new int[3+2*MAX],ys=new int[3+2*MAX];
    private int count;

    // Open intervals of forbidden top-left coordinates. Touching is fine.
    private boolean clear(int x,int y) {
        for (int i=0;i<count;i++)
            if (x<r[i] && y<b[i] && x>l[i] && y>t[i]) return false;
        return true;
    }

    boolean refine(ArrayList<Motion> visible,Motion source,RestoreSpace result,
                   int w,int h,boolean launch) {
        int left=Math.round(source.left),right=Math.round(source.right)-w;
        int top=Math.round(source.top),bottom=Math.round(source.bottom)-h;
        if (w<=0 || h<=0 || right<left || bottom<top ||
                result.x<left || result.x>right || result.y<top || result.y>bottom) return false;
        count=0;
        for (int i=0;i<visible.size();i++) {
            Motion m=visible.get(i);
            if ((m==source && !launch) || !EdgeSlots.sameLayout(m,source) ||
                    source.slotUser!=m.slotUser || source.slotRotation!=m.slotRotation ||
                    source.displayWidth!=m.displayWidth || source.displayHeight!=m.displayHeight) continue;
            if (m.mode!=Motion.Mode.NORMAL && !launch) continue;
            if (count==MAX) return false;
            float x=m.finalX(),y=m.finalY();
            l[count]=Math.round(x)-w; t[count]=Math.round(y)-h;
            r[count]=Math.round(x+m.finalWidth()); b[count]=Math.round(y+m.finalHeight());
            count++;
            if (m.mode!=Motion.Mode.NORMAL) {
                // WM sees the underlying task, not our scaled surface. Avoid
                // requesting its exact origin: clover may cascade by 120 px.
                if (count==MAX) return false;
                int hx=Math.round(m.homeX),hy=Math.round(m.homeY);
                l[count]=hx-8; r[count]=hx+8;
                t[count]=hy-8; b[count]=hy+8;
                count++;
            }
        }
        return nearest(result,left,top,right,bottom);
    }

    private final OpenPack pack=new OpenPack();

    // First move only the new task. Try coordinated translation only if it
    // would eliminate all overlap. In a crowded layout protect old grips.
    boolean openGroup(ArrayList<Motion> visible,Motion front,RestoreSpace result,long now) {
        int w=Math.round(front.finalWidth()),h=Math.round(front.finalHeight());
        int left=Math.round(front.left+front.fit.inset),right=Math.round(front.right-front.fit.inset)-w;
        int top=Math.round(front.top),bottom=Math.round(front.bottom)-h;
        result.x=Math.round(front.x); result.y=Math.round(front.y);
        if (w<=0 || h<=0 || result.x<left || result.x>right || result.y<top || result.y>bottom)
            return false;
        count=visible.size()-1;
        for (int i=0;i<count;i++) block(i,visible.get(i),w,h,-1);
        if (clear(result.x,result.y)) return false;
        if (nearest(result,left,top,right,bottom)) return front.slideTo(result.x,result.y,now);
        if (pack.fit(visible,now)) return true;
        for (int i=0;i<count;i++) block(i,visible.get(i),w,h,0);
        if (clear(result.x,result.y)) return false;
        int gap=Math.round(20*front.density);
        for (int i=0;i<count;i++) block(i,visible.get(i),w,h,gap);
        if (nearest(result,left,top,right,bottom)) return front.slideTo(result.x,result.y,now);
        for (int i=0;i<count;i++) block(i,visible.get(i),w,h,0);
        return nearest(result,left,top,right,bottom) && front.slideTo(result.x,result.y,now);
    }

    private void block(int i,Motion m,int w,int h,int gap) {
        int width=Math.round(m.finalWidth()),height=Math.round(m.finalHeight());
        boolean body=gap<0;
        int side=body ? 0 : Math.max(0,(width-Math.round(76*m.density))/2-1);
        int padding=Math.max(0,gap);
        l[i]=Math.round(m.x)+side-w-padding;
        r[i]=Math.round(m.x)+width-side+padding;
        t[i]=Math.round(m.y)-h-padding;
        b[i]=Math.round(m.y)+(body ? height : Math.min(height,Math.round(24*m.density)))+padding;
    }

    private boolean nearest(RestoreSpace result,int left,int top,int right,int bottom) {
        if (count<2 || clear(result.x,result.y)) return false;

        // A nearest free rectangle touches an obstacle or display edge
        // on each displaced axis. Include combinations for diagonal gaps.
        xs[0]=result.x; xs[1]=left; xs[2]=right;
        ys[0]=result.y; ys[1]=top; ys[2]=bottom;
        int n=3;
        for (int i=0;i<count;i++) {
            xs[n]=l[i]; ys[n++]=t[i];
            xs[n]=r[i]; ys[n++]=b[i];
        }
        long best=Long.MAX_VALUE;
        int bx=result.x,by=result.y;
        for (int i=0;i<n;i++) {
            int x=xs[i];
            if (x<left || x>right) continue;
            long dx=x-result.x;
            for (int j=0;j<n;j++) {
                int y=ys[j];
                if (y<top || y>bottom) continue;
                long dy=y-result.y,d=dx*dx+dy*dy;
                if (d>=best || !clear(x,y)) continue;
                best=d; bx=x; by=y;
            }
        }
        if (best==Long.MAX_VALUE) return false;
        result.x=bx; result.y=by;
        return true;
    }
}
