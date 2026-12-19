package dev.e7g.padflow;

import android.graphics.*;
import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

/** Draws our own hint into a static buffer, or a translated overlay if the
 * window doesn't support attaching a child layer. */
@android.annotation.SuppressLint("ViewConstructor")
final class DockPreview extends View {
    private final DockZone zone;
    private final float d;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    DockPreview(Context context,DockZone zone) {
        super(context);
        this.zone=zone; d=getResources().getDisplayMetrics().density;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        paint.setTextSize(14*d);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setStrokeWidth(2*d);
        paint.setStrokeCap(Paint.Cap.ROUND);
    }

    void show(ViewGroup parent) {
        int w=zone.previewWidth,h=zone.previewHeight;
        measure(MeasureSpec.makeMeasureSpec(w,MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(h,MeasureSpec.EXACTLY));
        layout(0,0,w,h);
        setPivotX(0);
        setPivotY(0);
        setVisibility(INVISIBLE);
        parent.getOverlay().add(this);
    }

    void follow(DockPose pose) {
        setTranslationX(pose.x);
        setTranslationY(pose.y);
        setScaleX(pose.sx);
        setScaleY(pose.sy);
        setVisibility(VISIBLE);
    }

    void hide(ViewGroup parent) {
        parent.getOverlay().remove(this);
    }

    @Override protected void onDraw(Canvas canvas) {
        render(canvas);
    }

    void render(Canvas canvas) {
        float x=0,y=0,r=zone.previewWidth,b=zone.previewHeight,cx=r*.5f;
        float corner=20*d*zone.zoom;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x70233957);
        canvas.drawRoundRect(x,y,r,b,corner,corner,paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setColor(0xdde9f3ff);
        canvas.drawRoundRect(x+d,y+d,r-d,b-d,corner,corner,paint);
        paint.setStyle(Paint.Style.FILL);
        for (int i=-1;i<=1;i++) canvas.drawCircle(cx+i*6*d,y+12*d,1.7f*d,paint);
        paint.setColor(0xe9202b3a);
        canvas.drawRoundRect(cx-62*d,y+26*d,cx+62*d,y+60*d,17*d,17*d,paint);
        paint.setColor(Color.WHITE);
        canvas.drawText("松手打开小窗",cx,y+43*d-(paint.ascent()+paint.descent())*.5f,paint);
    }
}
