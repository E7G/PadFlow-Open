package dev.e7g.padflow;

/** Single-display, one-shot placement when a compact window returns to normal.
 * All coordinates are visual pixels, not the potentially much larger app buffer. */
final class RestoreSpace {
    int x,y;
    private long bestArea;
    private int bestTravel;

    private static long area(int l,int t,int r,int b,int x,int y,int w,int h) {
        long overlapX=Math.max(0,Math.min(x+w,r)-Math.max(x,l));
        return overlapX*Math.max(0,Math.min(y+h,b)-Math.max(y,t));
    }

    private void edge(int px,int py,int distance,int width,int height,int l,int t,int r,int b) {
        long overlap=area(l,t,r,b,px,py,width,height);
        if (overlap<bestArea || (overlap==bestArea && distance<bestTravel)) {
            bestArea=overlap;
            bestTravel=distance;
            x=px; y=py;
        }
    }

    boolean place(int left,int top,int right,int bottom,int homeX,int homeY,int width,int height,
                  int l,int t,int r,int b,int gap) {
        x=homeX; y=homeY;
        int lastX=right-width,lastY=bottom-height;
        if (width<=0 || height<=0 || homeX<left || homeX>lastX ||
                homeY<top || homeY>lastY || gap<0) return false;
        bestArea=area(l,t,r,b,x,y,width,height);
        if (bestArea==0) return false;

        // Rank directions by distance to contact, then add the pad margin
        // only as far as the available space permits. Preserve the other axis.
        int travel=Integer.MAX_VALUE;
        if (l>=left+width) {
            travel=homeX+width-l;
            x=Math.max(left,l-width-gap);
        }
        if (r<=lastX && r-homeX<travel) {
            travel=r-homeX;
            x=Math.min(lastX,r+gap);
        }
        if (t>=top+height && homeY+height-t<travel) {
            travel=homeY+height-t;
            x=homeX; y=Math.max(top,t-height-gap);
        }
        if (b<=lastY && b-homeY<travel) {
            x=homeX; y=Math.min(lastY,b+gap);
        }
        if (x!=homeX || y!=homeY) return true;

        // No clear strip: minimise the covered area first, distance second.
        // The original position is the fallback with a display-span cost.
        bestTravel=Math.max(right-left,bottom-top);
        edge(left,homeY,homeX-left,width,height,l,t,r,b);
        edge(lastX,homeY,lastX-homeX,width,height,l,t,r,b);
        edge(homeX,top,homeY-top,width,height,l,t,r,b);
        edge(homeX,lastY,lastY-homeY,width,height,l,t,r,b);
        return x!=homeX || y!=homeY;
    }
}
