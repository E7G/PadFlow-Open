package dev.e7g.padflow;

import android.graphics.Matrix;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.View;

/** Only take an unowned clip and never clear a replacement from Quickstep. */
final class TileClip {
    private final Rect out=new Rect(),check=new Rect();
    private View owner;

    boolean owns(View tile) { return owner!=null && owner==tile && intact(); }

    boolean intact() {
        return owner==null || (owner.getClipBounds(check) && out.equals(check));
    }

    boolean apply(View tile,DockCrop crop,float fraction) {
        if (owner!=null && (owner!=tile || !intact())) return false;
        int width=tile.getWidth(),height=tile.getHeight();
        int pad=Math.round(width*crop.inset*fraction);
        int bottom=height-Math.round(height*crop.trim*fraction);
        if (pad==0 && bottom==height) { reset(); return true; }
        if (pad*2>=width || bottom<=0 || (owner==null && tile.getClipBounds(check))) return false;
        owner=tile;
        out.set(pad,0,width-pad,bottom);
        tile.setClipBounds(out);
        return true;
    }

    boolean hide(View tile) {
        if (owner!=null) return owner==tile && out.isEmpty() && intact();
        if (tile.getClipBounds(check)) return false;
        owner=tile;
        out.setEmpty();
        tile.setClipBounds(out);
        return true;
    }

    boolean enclose(View tile,View thumb,Matrix toTile,RectF box) {
        if (owner!=null || tile.getClipBounds(check) || !toTile.isAffine()) return false;
        if (thumb.getClipBounds(check)) box.set(check);
        else box.set(0,0,thumb.getWidth(),thumb.getHeight());
        if (!toTile.mapRect(box) || !box.intersect(0,0,tile.getWidth(),tile.getHeight())) return false;
        box.round(out);
        if (out.isEmpty()) return false;
        owner=tile;
        tile.setClipBounds(out);
        return true;
    }

    void reset() {
        if (owner!=null && intact()) owner.setClipBounds(null);
        owner=null;
    }
}
