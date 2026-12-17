package com.patram.pdf;

import android.content.Context;
import android.graphics.*;
import android.view.MotionEvent;
import android.view.View;

/** The original bitmap stays unchanged during gestures. Review renders the final PDF. */
// Created programmatically with document-specific layout data, never inflated from XML.
@android.annotation.SuppressLint("ViewConstructor")
final class MarkPlacementView extends View {
    private final RectF page = new RectF();
    private final Paint paper = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Paint outline = new Paint(Paint.ANTI_ALIAS_FLAG);
    private String label;
    private final MarkDesign design;
    private MarkDesign.Metrics metrics;
    private final float[] settings;
    private final Runnable changed;
    private float ascent,descent;
    private Bitmap bitmap;
    private float width, height;
    private final OverlayTouch touch;
    Runnable syncRotation = () -> {};
    private boolean dragging;
    private java.util.List<MarkLayout> placements;

    MarkPlacementView(Context context,String label,float[] settings,Runnable changed,MarkDesign design) {
        super(context);
        this.design=design;
        setLabel(label);
        touch = new OverlayTouch(settings,false);
        this.settings=settings;
        this.changed=changed;
        ink.setColor(design.color());
        ink.setTypeface(design.typeface());
        ink.setFilterBitmap(true);
        outline.setColor(0xff14bfa5);
        outline.setStyle(Paint.Style.STROKE);
        outline.setStrokeWidth(getResources().getDisplayMetrics().density);
        setContentDescription(getResources().getString(R.string.overlay_gesture));
    }

    void setLabel(String value) {
        label=value;
        metrics=design.measure(label);
        ascent=metrics.above();
        descent=metrics.below();
    }

    void setPage(Bitmap value,float w,float h) {
        release();
        bitmap=value;
        width=w;
        height=h;
        update();
    }

    void release() {
        if (bitmap!=null) bitmap.recycle();
        bitmap=null;
        page.setEmpty();
        dragging=false;
        invalidate();
    }

    void update() {
        if (bitmap!=null) {
            placements=design.layouts(width,height,metrics,settings);
            ink.setAlpha(Math.round(255*settings[3]));
        }
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        canvas.drawColor(0xff24242a);
        if (bitmap==null || getWidth()<=24 || getHeight()<=24) return;
        float scale=Math.min((getWidth()-24f)/width,(getHeight()-24f)/height);
        float w=width*scale,h=height*scale;
        page.set((getWidth()-w)/2,(getHeight()-h)/2,(getWidth()+w)/2,(getHeight()+h)/2);
        canvas.drawBitmap(bitmap,null,page,paper);
        touch.guides(canvas,page,false);
        for (MarkLayout layout:placements) drawMark(canvas,layout,scale);
    }

    private void drawMark(Canvas canvas,MarkLayout layout,float scale) {
        float x=page.left+layout.x()*scale, y=page.bottom-layout.baseline()*scale;
        ink.setTextSize(layout.size()*scale);
        ink.setTextScaleX(1);
        float measured=ink.measureText(label);
        if (measured>0) ink.setTextScaleX(layout.width()*scale/measured);
        canvas.save();
        canvas.clipRect(page);
        canvas.rotate(settings[4],x+layout.width()*scale/2,y-(ascent+descent)*ink.getTextSize()/2);
        if (design.image()!=null) {
            canvas.drawBitmap(design.image(),null,new RectF(x,y-ascent*layout.size()*scale,x+layout.width()*scale,y),ink);
        } else if (metrics.shaped()==null) canvas.drawText(label,x,y,ink);
        else metrics.shaped().draw(canvas, x, y, layout.size()*scale, settings[3]);
        if (dragging) canvas.drawRect(x-3,y-ascent*ink.getTextSize()-3,
                x+layout.width()*scale+3,y-descent*ink.getTextSize()+3,outline);
        canvas.restore();
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        if (bitmap==null || !isEnabled()) return false;
        dragging = event.getActionMasked()!=MotionEvent.ACTION_UP
                && event.getActionMasked()!=MotionEvent.ACTION_CANCEL;
        boolean handled = touch.handle(this,event,page,()->{
            syncRotation.run();
            update();
        },changed);
        if (handled && event.getActionMasked()==MotionEvent.ACTION_UP && touch.isTap()) performClick();
        return handled;
    }

    @Override public boolean performClick() { super.performClick(); return true; }
}
