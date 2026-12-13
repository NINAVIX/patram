package com.patram.pdf;

import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.PDPage;
import com.tom_roush.pdfbox.text.PDFTextStripper;
import java.io.IOException;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

/** One pass through the page tree. Keep page numbers, never the whole document text. */
final class ReaderSearch extends PDFTextStripper {
    static final int LIMIT = 200;
    private final StringWriter buffer = new StringWriter();
    private final List<Integer> results = new ArrayList<>();
    private final String query;
    private final BooleanSupplier canceled;

    ReaderSearch(String query, BooleanSupplier canceled) throws IOException {
        this.query = SearchText.normalize(query);
        this.canceled = canceled;
    }

    List<Integer> scan(PDDocument pdf) throws IOException {
        if (!pdf.getCurrentAccessPermission().canExtractContent()) throw new IOException();
        try {
            writeText(pdf, buffer);
        } catch (Stop finished) {
            // Only our own early exit is expected here. Propagate provider and parsing errors.
        }
        return results;
    }

    private static final class Stop extends IOException {}

    @Override public void processPage(PDPage page) throws IOException {
        if (canceled.getAsBoolean()) throw new Stop();
        buffer.getBuffer().setLength(0);
        super.processPage(page);
        if (SearchText.normalize(buffer.toString()).contains(query)) results.add(getCurrentPageNo() - 1);
        if (results.size() >= LIMIT) throw new Stop();
    }
}
