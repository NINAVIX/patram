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
    private final String label;
    private final ShapedMark shaped;
    private final float[] settings;
    private final Runnable changed;
    private final float units, ascent, descent;
    private Bitmap bitmap;
    private float width, height, oldX, oldY;
    private boolean dragging;
    private MarkLayout layout;

    MarkPlacementView(Context context,String label,float[] settings,Runnable changed) {
        super(context);
        this.label=label;
        this.settings=settings;
        this.changed=changed;
        shaped = PdfMarks.standard(label) ? null : new ShapedMark(label);
        units = shaped == null ? PdfMarks.units(label) : shaped.units();
        ascent = shaped == null ? PdfMarks.ascent() : shaped.ascent();
        descent = shaped == null ? PdfMarks.descent() : shaped.descent();
        ink.setColor(0xff262626);
        outline.setColor(0xff14bfa5);
        outline.setStyle(Paint.Style.STROKE);
        outline.setStrokeWidth(getResources().getDisplayMetrics().density);
        setContentDescription("Text placement preview. Touch or drag on the PDF to reposition text.");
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
            layout=MarkLayout.fit(width,height,units,ascent,descent,settings[0],settings[1],settings[2]);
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
        float x=page.left+layout.x()*scale, y=page.bottom-layout.baseline()*scale;
        ink.setTextSize(layout.size()*scale);
        ink.setTextScaleX(1);
        float measured=ink.measureText(label);
        if (measured>0) ink.setTextScaleX(layout.width()*scale/measured);
        canvas.save();
        canvas.clipRect(page);
        if (shaped == null) canvas.drawText(label,x,y,ink);
        else shaped.draw(canvas, x, y, layout.size()*scale, settings[3]);
        if (dragging) canvas.drawRect(x-3,y-ascent*ink.getTextSize()-3,
                x+layout.width()*scale+3,y-descent*ink.getTextSize()+3,outline);
        canvas.restore();
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        if (bitmap==null || !isEnabled()) return false;
        int action=event.getActionMasked();
        if (action==MotionEvent.ACTION_DOWN) {
            if (!page.contains(event.getX(),event.getY())) return false;
            oldX=settings[0]; oldY=settings[1];
            dragging=true;
            getParent().requestDisallowInterceptTouchEvent(true);
        }
        if (!dragging) return false;
        if (action==MotionEvent.ACTION_CANCEL) {
            settings[0]=oldX; settings[1]=oldY;
        } else {
            settings[0]=Math.max(0,Math.min(1,(event.getX()-page.left)/page.width()));
            settings[1]=Math.max(0,Math.min(1,(event.getY()-page.top)/page.height()));
        }
        if (action==MotionEvent.ACTION_UP || action==MotionEvent.ACTION_CANCEL) {
            dragging=false;
            getParent().requestDisallowInterceptTouchEvent(false);
            if (action==MotionEvent.ACTION_UP) { performClick(); changed.run(); }
        }
        update();
        return true;
    }

    @Override public boolean performClick() { super.performClick(); return true; }
}

