package com.patram.pdf;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.pdf.PdfDocument;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextDirectionHeuristics;
import android.text.TextPaint;

import com.tom_roush.pdfbox.multipdf.LayerUtility;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;

/** Shape the whole line once. A transparent PDF form is shared by all marked pages. */
final class ShapedMark {
    private static final int EM = 64;
    private static final int PAD = 16;
    private final StaticLayout line;
    private final int width, height;
    private final float baseline;

    private static TextPaint paint() {
        TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        paint.setColor(0xff262626);
        paint.setTextSize(EM);
        return paint;
    }

    static boolean available(String text) {
        TextPaint paint = paint();
        for (int i = 0; i < text.length();) {
            int cp = text.codePointAt(i);
            int next = i + Character.charCount(cp);
            // Joiners and combining signs are rendered in context, not as standalone letters.
            if ((Character.isLetterOrDigit(cp) || Character.getType(cp) == Character.OTHER_SYMBOL)
                    && !paint.hasGlyph(text.substring(i, next))) return false;
            i = next;
        }
        return true;
    }

    ShapedMark(String text) { this(text,MarkDesign.DEFAULT); }

    ShapedMark(String string,MarkDesign style) {
        String text=string;
        TextPaint paint = paint();
        paint.setColor(style.color());
        paint.setTypeface(style.typeface());
        int measured = Math.max(1, (int) Math.ceil(Layout.getDesiredWidth(text, paint)) + 2);
        line = StaticLayout.Builder.obtain(text, 0, text.length(), paint, measured)
                .setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_LTR)
                .setIncludePad(true).build();
        width = measured + 2 * PAD;
        height = line.getHeight() + 2 * PAD;
        baseline = line.getLineBaseline(0) + PAD;
    }

    float units() { return (float) width / EM; }
    float ascent() { return baseline / EM; }
    float descent() { return (baseline - height) / EM; }

    void draw(Canvas canvas, float x, float y, float size, float alpha) {
        canvas.save();
        canvas.translate(x, y);
        canvas.scale(size / EM, size / EM);
        canvas.translate(PAD, PAD - baseline);
        line.getPaint().setAlpha(Math.round(alpha * 255));
        line.draw(canvas);
        canvas.restore();
    }

    PDFormXObject embed(PDDocument target, float alpha) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        PdfDocument layer = new PdfDocument();
        try {
            PdfDocument.Page page = layer.startPage(new PdfDocument.PageInfo.Builder(width, height, 1).create());
            try {
                draw(page.getCanvas(), 0, baseline, EM, alpha);
            } finally {
                layer.finishPage(page);
            }
            layer.writeTo(bytes);
        } finally {
            layer.close();
        }
        return importLayer(target, bytes.toByteArray());
    }

    static PDFormXObject importLayer(PDDocument target, byte[] bytes) throws IOException {
        try (PDDocument layer = PDDocument.load(bytes)) {
            return new LayerUtility(target).importPageAsForm(layer, 0);
        }
    }

    float scale(float size) { return size / EM; }
}
