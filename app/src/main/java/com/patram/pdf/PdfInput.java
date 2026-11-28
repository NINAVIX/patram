package com.patram.pdf;

import com.tom_roush.pdfbox.pdmodel.PDDocument;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.function.BooleanSupplier;

final class PdfInput {
    private PdfInput() {}

    static int pageCount(byte[] bytes) throws IOException {
        String header = new String(bytes, 0, Math.min(bytes.length, 1024), StandardCharsets.US_ASCII);
        if (!header.contains("%PDF-")) throw new UnsupportedFile();

        try (PDDocument pdf = PDDocument.load(bytes)) {
            if (pdf.isEncrypted()) throw new EncryptedFile();
            int pages = pdf.getNumberOfPages();
            if (pages < 1) throw new IOException("Empty PDF");
            return pages;
        }
    }

    static final class UnsupportedFile extends IOException {}
    static final class EncryptedFile extends IOException {}
    static final class SizeLimitExceeded extends IOException {}
    static final class ReadCanceled extends IOException {}

    static byte[] readLimited(InputStream input, int limit, BooleanSupplier canceled) throws IOException {
        if (input == null) throw new IOException("Provider returned no input");
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        while (true) {
            if (canceled.getAsBoolean()) throw new ReadCanceled();
            int read = input.read(buffer);
            if (read == -1) return output.toByteArray();
            if (read > limit - output.size()) throw new SizeLimitExceeded();
            output.write(buffer, 0, read);
        }
    }
}
