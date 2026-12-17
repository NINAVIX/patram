package com.patram.pdf;

import com.tom_roush.pdfbox.io.MemoryUsageSetting;
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility;
import com.tom_roush.pdfbox.pdmodel.PDDocument;

import java.io.File;
import java.io.IOException;
import java.util.List;

final class PdfMerge {
    private PdfMerge() {}

    static void write(List<File> documents, int expectedPages, File output) throws IOException {
        MemoryUsageSetting memory = MemoryUsageSetting.setupMixed(16L * 1024 * 1024)
                .setTempDir(output.getParentFile());
        PDFMergerUtility merger = new PDFMergerUtility();
        merger.setDestinationFileName(output.getAbsolutePath());
        for (File sourceFile : documents) {
            PdfInput.requireUnsigned(sourceFile);
            merger.addSource(sourceFile);
        }
        merger.mergeDocuments(memory);
        try (PDDocument result = PDDocument.load(output, memory)) {
            if (result.getNumberOfPages() != expectedPages) throw new IOException("Unexpected page count");
        }
    }
}
