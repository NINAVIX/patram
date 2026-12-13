package com.patram.pdf;

import android.content.Context;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.widget.ImageView;

/** Apply the proposed rotation to the displayed page without creating a second bitmap. */
final class PagePreviewView extends androidx.appcompat.widget.AppCompatImageView {
    private int angle;

    PagePreviewView(Context context) {
        super(context);
        setScaleType(ImageView.ScaleType.MATRIX);
    }

    void angle(int degrees) {
        angle = degrees;
        fit();
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w, h, oldW, oldH);
        fit();
    }

    private void fit() {
        var drawable = getDrawable();
        if (drawable == null || getWidth() == 0 || getHeight() == 0) return;
        RectF bounds = new RectF(0, 0, drawable.getIntrinsicWidth(), drawable.getIntrinsicHeight());
        Matrix matrix = new Matrix();
        matrix.setRotate(angle);
        matrix.mapRect(bounds);
        float scale = Math.min(getWidth() / bounds.width(), getHeight() / bounds.height());
        matrix.postScale(scale, scale);
        matrix.postTranslate(getWidth() / 2f - scale * bounds.centerX(), getHeight() / 2f - scale * bounds.centerY());
        setImageMatrix(matrix);
    }
}
