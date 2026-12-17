package com.patram.pdf;

import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.PDPage;
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream;
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle;
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font;
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject;
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState;
import com.tom_roush.pdfbox.util.Matrix;

import java.io.File;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;

final class PdfMarks {
    enum Position { TOP_LEFT, TOP_CENTER, TOP_RIGHT, CENTER, BOTTOM_LEFT, BOTTOM_CENTER, BOTTOM_RIGHT }
    private static final PDType1Font FONT = PDType1Font.HELVETICA;

    private PdfMarks() {}

    static float units(String text) {
        try { return FONT.getStringWidth(text)/1000f; }
        catch (IOException | IllegalArgumentException invalid) { return 0; }
    }

    static float ascent() { return FONT.getFontDescriptor().getAscent()/1000f; }
    static float descent() { return FONT.getFontDescriptor().getDescent()/1000f; }

    static boolean supportsText(String text) {
        return MarkText.valid(text) && (standard(text) || ShapedMark.available(text));
    }

    static boolean standard(String text) {
        try {
            FONT.getStringWidth(text);
            return true;
        } catch (IOException | IllegalArgumentException exception) {
            return false;
        }
    }

    static void write(File input, List<Integer> pages, String watermark, int start, Position position,
                      float opacity, File output, BooleanSupplier canceled, IntConsumer progress) throws IOException {
        write(input, pages, watermark, start, position, opacity, watermark == null ? 12 : 42, output, canceled, progress);
    }

    static void write(File input, List<Integer> pages, String watermark, int start, Position position,
                      float opacity, float size, File output, BooleanSupplier canceled, IntConsumer progress) throws IOException {
        if (watermark != null && !supportsText(watermark)) throw new IOException("Unsupported watermark");
        int count;
        try (PDDocument pdf = PdfInput.open(input)) {
            if (!pdf.getSignatureDictionaries().isEmpty()) throw new IOException("Digitally signed PDF");
            count = pdf.getNumberOfPages();
            PDExtendedGraphicsState graphics = new PDExtendedGraphicsState();
            Overlay overlay = Overlay.create(pdf, watermark, opacity);
            graphics.setNonStrokingAlphaConstant(overlay == null ? opacity : 1f);
            int index = 0;
            for (int pageNumber : pages) {
                if (canceled.getAsBoolean()) throw new InterruptedIOException("Canceled");
                String text = watermark == null ? Long.toString((long) start + index) : watermark;
                stamp(pdf, pdf.getPage(pageNumber), text, position, size, graphics, null, overlay);
                progress.accept(++index);
            }
            if (canceled.getAsBoolean()) throw new InterruptedIOException("Canceled");
            pdf.save(output);
        }
        try (PDDocument pdf = PdfInput.open(output)) {
            if (pdf.getNumberOfPages() != count) throw new IOException("Unexpected page count");
        }
    }

    private record Overlay(ShapedMark line, PDFormXObject form) {
        static Overlay create(PDDocument pdf, String label, float opacity) throws IOException {
            if (label == null || standard(label)) return null;
            ShapedMark line = new ShapedMark(label);
            return new Overlay(line, line.embed(pdf, opacity));
        }
    }

    // PDF y increases upward, opposite Android Canvas.
    static Matrix rotation(float degrees,float x,float y) {
        double radians = Math.toRadians(-degrees);
        float c = (float)Math.cos(radians), s = (float)Math.sin(radians);
        return new Matrix(c,s,-s,c,x-c*x+s*y,y-s*x-c*y);
    }

    static void writeAt(File input, List<Integer> pages, String text, float centerX, float centerY,
                        float size, float opacity, File output, BooleanSupplier canceled,
                        IntConsumer progress) throws IOException {
        writeAt(input,pages,text,centerX,centerY,size,opacity,0,output,canceled,progress);
    }

    static void writeAt(File input, List<Integer> pages, String text, float centerX, float centerY,
                        float size, float opacity, float angle, File output, BooleanSupplier canceled,
                        IntConsumer progress) throws IOException {
        if (!Float.isFinite(angle) || !Float.isFinite(centerX) || !Float.isFinite(centerY) || centerX < 0 || centerX > 1
                || centerY < 0 || centerY > 1 || !Float.isFinite(size) || size < 6 || size > 120
                || !Float.isFinite(opacity) || opacity <= 0 || opacity > 1 || !supportsText(text))
            throw new IOException("Invalid text placement");
        try (PDDocument pdf = PdfInput.open(input)) {
            if (!pdf.getSignatureDictionaries().isEmpty()) throw new IOException("Digitally signed PDF");
            PDExtendedGraphicsState graphics = new PDExtendedGraphicsState();
            Overlay overlay = Overlay.create(pdf, text, opacity);
            graphics.setNonStrokingAlphaConstant(overlay == null ? opacity : 1f);
            int finished = 0;
            for (int index : pages) {
                if (canceled.getAsBoolean()) throw new InterruptedIOException("Canceled");
                stamp(pdf, pdf.getPage(index), text, Position.CENTER, size, graphics, new float[]{centerX,centerY,angle}, overlay);
                progress.accept(++finished);
            }
            if (canceled.getAsBoolean()) throw new InterruptedIOException("Canceled");
            pdf.save(output);
        }
    }

    private static void stamp(PDDocument pdf, PDPage page, String text, Position position,
                              float preferredSize, PDExtendedGraphicsState graphics, float[] center, Overlay overlay) throws IOException {
        PDRectangle crop = page.getCropBox();
        int rotation = Math.floorMod(page.getRotation(), 360);
        float left = crop.getLowerLeftX(), bottom = crop.getLowerLeftY();
        float right = crop.getUpperRightX(), top = crop.getUpperRightY();
        boolean sideways = rotation == 90 || rotation == 270;
        float width = sideways ? crop.getHeight() : crop.getWidth();
        float height = sideways ? crop.getWidth() : crop.getHeight();
        Matrix coordinates;
        switch (rotation) {
            case 90: coordinates = new Matrix(0, 1, -1, 0, right, bottom); break;
            case 180: coordinates = new Matrix(-1, 0, 0, -1, right, top); break;
            case 270: coordinates = new Matrix(0, -1, 1, 0, left, top); break;
            default: coordinates = new Matrix(1, 0, 0, 1, left, bottom); break;
        }
        float margin = Math.min(24, Math.min(width, height) / 8);
        float units = overlay == null ? FONT.getStringWidth(text) / 1000f : overlay.line().units();
        float size = Math.min(preferredSize, Math.min((width - 2 * margin) / Math.max(units, 1), height / 3));
        float textWidth = units * size;
        float x;
        switch (position) {
            case TOP_LEFT: case BOTTOM_LEFT: x = margin; break;
            case TOP_RIGHT: case BOTTOM_RIGHT: x = width - margin - textWidth; break;
            default: x = (width - textWidth) / 2; break;
        }
        float y;
        switch (position) {
            case TOP_LEFT: case TOP_CENTER: case TOP_RIGHT: y = height - margin - size; break;
            case CENTER: y = (height - size) / 2; break;
            default: y = margin; break;
        }
        float above = overlay == null ? ascent() : overlay.line().ascent();
        float below = overlay == null ? descent() : overlay.line().descent();
        if (overlay != null) {
            y = switch (position) {
                case TOP_LEFT, TOP_CENTER, TOP_RIGHT -> height - margin - above * size;
                case CENTER -> (height - (above + below) * size) / 2;
                default -> margin - below * size;
            };
        }
        if (center != null) {
            MarkLayout layout = MarkLayout.fit(width,height,units,above,below,
                    center[0],center[1],preferredSize,center[2]);
            x=layout.x();
            y=layout.baseline();
            size=layout.size();
        }
        try (PDPageContentStream content = new PDPageContentStream(pdf, page,
                PDPageContentStream.AppendMode.APPEND, true, true)) {
            content.saveGraphicsState();
            content.transform(coordinates);
            if (center != null && center[2] != 0)
                content.transform(rotation(center[2],x+units*size/2,y+(above+below)*size/2));
            content.setGraphicsStateParameters(graphics);
            content.setNonStrokingColor(0.15f, 0.15f, 0.15f);
            if (overlay == null) {
                content.beginText();
                content.setFont(FONT, size);
                content.newLineAtOffset(x, y);
                content.showText(text);
                content.endText();
            } else {
                float scale = overlay.line().scale(size);
                content.transform(new Matrix(scale, 0, 0, scale, x, y + below * size));
                content.drawForm(overlay.form());
            }
            content.restoreGraphicsState();
        }
    }
}
