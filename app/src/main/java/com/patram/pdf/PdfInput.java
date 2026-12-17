package com.patram.pdf;

import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.io.MemoryUsageSetting;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

final class PdfInput {
    private PdfInput() {}

    static PDDocument open(File file) throws IOException {
        return open(file, "");
    }

    static PDDocument open(File file, String password) throws IOException {
        // Limit PDFBox scratch buffers, not the fidelity of the source document.
        return PDDocument.load(file, password, MemoryUsageSetting.setupMixed(4L * 1024 * 1024)
                .setTempDir(file.getParentFile()));
    }

    static final class SignedDocument extends IOException {}

    static void requireUnsigned(PDDocument pdf) throws IOException {
        if (!pdf.getSignatureDictionaries().isEmpty()) throw new SignedDocument();
    }

    static void requireUnsigned(File file) throws IOException {
        try (PDDocument pdf = open(file)) {
            requireUnsigned(pdf);
        }
    }

    static int pageCount(File file) throws IOException {
        byte[] header = new byte[1024];
        int length = 0;
        try (InputStream input = Files.newInputStream(file.toPath())) {
            while (length < header.length) {
                int count = input.read(header, length, header.length - length);
                if (count < 0) break;
                length += count;
            }
        }
        if (!new String(header, 0, length, StandardCharsets.US_ASCII).contains("%PDF-")) {
            throw new UnsupportedFile();
        }
        try (PDDocument pdf = open(file)) {
            if (pdf.isEncrypted()) throw new EncryptedFile();
            int pages = pdf.getNumberOfPages();
            if (pages < 1) throw new IOException("Empty PDF");
            return pages;
        }
    }

    static final class UnsupportedFile extends IOException {}
    static final class EncryptedFile extends IOException {}
}
