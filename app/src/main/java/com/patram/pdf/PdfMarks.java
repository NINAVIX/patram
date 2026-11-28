package com.patram.pdf;

import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.PDPage;
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream;
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle;
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font;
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

    static boolean supportsText(String text) {
        try {
            FONT.getStringWidth(text);
            return true;
        } catch (IOException | IllegalArgumentException exception) {
            return false;
        }
    }

    static void write(byte[] input, List<Integer> pages, String watermark, int start, Position position,
                      float opacity, File output, BooleanSupplier canceled, IntConsumer progress) throws IOException {
        write(input, pages, watermark, start, position, opacity, watermark == null ? 12 : 42, output, canceled, progress);
    }

    static void write(byte[] input, List<Integer> pages, String watermark, int start, Position position,
                      float opacity, float size, File output, BooleanSupplier canceled, IntConsumer progress) throws IOException {
        int count;
        try (PDDocument pdf = PDDocument.load(input)) {
            if (!pdf.getSignatureDictionaries().isEmpty()) throw new IOException("Digitally signed PDF");
            count = pdf.getNumberOfPages();
            PDExtendedGraphicsState graphics = new PDExtendedGraphicsState();
            graphics.setNonStrokingAlphaConstant(opacity);
            int index = 0;
            for (int pageNumber : pages) {
                if (canceled.getAsBoolean()) throw new InterruptedIOException("Canceled");
                String text = watermark == null ? Long.toString((long) start + index) : watermark;
                stamp(pdf, pdf.getPage(pageNumber), text, position, size, graphics);
                progress.accept(++index);
            }
            if (canceled.getAsBoolean()) throw new InterruptedIOException("Canceled");
            pdf.save(output);
        }
        try (PDDocument pdf = PDDocument.load(output)) {
            if (pdf.getNumberOfPages() != count) throw new IOException("Unexpected page count");
        }
    }

    private static void stamp(PDDocument pdf, PDPage page, String text, Position position,
                              float preferredSize, PDExtendedGraphicsState graphics) throws IOException {
        stamp(pdf, page, text, position, preferredSize, graphics, null);
    }

    static void writeAt(byte[] input, List<Integer> pages, String text, float centerX, float centerY,
                        float size, float opacity, File output, BooleanSupplier canceled,
                        IntConsumer progress) throws IOException {
        if (!Float.isFinite(centerX) || !Float.isFinite(centerY) || centerX < 0 || centerX > 1
                || centerY < 0 || centerY > 1 || !Float.isFinite(size) || size < 6 || size > 120
                || !Float.isFinite(opacity) || opacity <= 0 || opacity > 1 || !supportsText(text))
            throw new IOException("Invalid text placement");
        try (PDDocument pdf = PDDocument.load(input)) {
            if (!pdf.getSignatureDictionaries().isEmpty()) throw new IOException("Digitally signed PDF");
            PDExtendedGraphicsState graphics = new PDExtendedGraphicsState();
            graphics.setNonStrokingAlphaConstant(opacity);
            int finished = 0;
            for (int index : pages) {
                if (canceled.getAsBoolean()) throw new InterruptedIOException("Canceled");
                stamp(pdf, pdf.getPage(index), text, Position.CENTER, size, graphics, new float[]{centerX,centerY});
                progress.accept(++finished);
            }
            if (canceled.getAsBoolean()) throw new InterruptedIOException("Canceled");
            pdf.save(output);
        }
    }

    private static void stamp(PDDocument pdf, PDPage page, String text, Position position,
                              float preferredSize, PDExtendedGraphicsState graphics, float[] center) throws IOException {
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
        float units = FONT.getStringWidth(text) / 1000f;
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
        if (center != null) {
            x = Math.max(0, Math.min(width-textWidth, center[0]*width-textWidth/2));
            // Use the same font bounds for preview and export, including descenders.
            float ascent = FONT.getFontDescriptor().getAscent()/1000f*size;
            float descent = FONT.getFontDescriptor().getDescent()/1000f*size;
            y = Math.max(-descent, Math.min(height-ascent,
                    (1-center[1])*height-(ascent+descent)/2));
        }
        try (PDPageContentStream content = new PDPageContentStream(pdf, page,
                PDPageContentStream.AppendMode.APPEND, true, true)) {
            content.saveGraphicsState();
            content.transform(coordinates);
            content.setGraphicsStateParameters(graphics);
            content.setNonStrokingColor(0.15f, 0.15f, 0.15f);
            content.beginText();
            content.setFont(FONT, size);
            content.newLineAtOffset(x, y);
            content.showText(text);
            content.endText();
            content.restoreGraphicsState();
        }
    }
}
