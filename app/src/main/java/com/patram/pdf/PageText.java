package com.patram.pdf;

import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.text.PDFTextStripper;
import java.io.IOException;
import java.io.Writer;

/** Bound the selectable text and clipboard payload, even for malformed text layers. */
final class PageText extends Writer {
    static final int LIMIT = 100_000;
    static final class TooLong extends IOException {}
    private final StringBuilder text = new StringBuilder();

    static String extract(PDDocument pdf, int page) throws IOException {
        if (!pdf.getCurrentAccessPermission().canExtractContent()) throw new SecurityException();
        if (page < 0 || page >= pdf.getNumberOfPages()) throw new IOException();
        PDFTextStripper stripper = new PDFTextStripper();
        stripper.setStartPage(page + 1);
        stripper.setEndPage(page + 1);
        stripper.setSortByPosition(true);
        PageText output = new PageText();
        stripper.writeText(pdf, output);
        return output.text.toString().trim();
    }

    static TextMap positions(PDDocument pdf, int page) throws IOException {
        if (!pdf.getCurrentAccessPermission().canExtractContent()) throw new SecurityException();
        if (page < 0 || page >= pdf.getNumberOfPages()) throw new IOException();
        TextMap map = new TextMap();
        PDFTextStripper stripper = new PDFTextStripper() {
            @Override protected void writeWordSeparator() throws IOException { map.separator(" "); }
            @Override protected void writeLineSeparator() throws IOException { map.separator("\n"); }
            @Override protected void writeString(String value,
                    java.util.List<com.tom_roush.pdfbox.text.TextPosition> positions) throws IOException {
                for (var p : positions) {
                    boolean sideways = p.getRotation() % 180 != 0;
                    float height = Math.max(p.getHeightDir(), p.getYScale() * .72f);
                    map.add(p.getUnicode(), p.getX(), p.getY(), Math.max(p.getWidthDirAdj(), height * .1f),
                            height, p.getRotation() - Math.round(p.getDir()),
                            sideways ? p.getPageHeight() : p.getPageWidth(),
                            sideways ? p.getPageWidth() : p.getPageHeight());
                }
            }
        };
        stripper.setStartPage(page + 1);
        stripper.setEndPage(page + 1);
        stripper.setSortByPosition(true);
        stripper.writeText(pdf, new PageText());
        return map;
    }

    @Override public void write(char[] chars, int start, int count) throws IOException {
        if (count > LIMIT - text.length()) throw new TooLong();
        text.append(chars, start, count);
    }
    @Override public void flush() {}
    @Override public void close() {}
}
