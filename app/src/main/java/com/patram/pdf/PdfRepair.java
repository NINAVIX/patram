package com.patram.pdf;

import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.PDPage;
import java.io.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Rebuild with PDFBox's tolerant parser. Compare the readable page content before offering a copy. */
final class PdfRepair {
    private PdfRepair() {}
    static final class InvalidPages extends IOException {}
    static final class VerificationFailed extends IOException {}
    private record Page(float left,float bottom,float right,float top,int rotation,byte[] content) {}

    private static List<Page> inspect(PDDocument pdf, BooleanSupplier canceled) throws IOException {
        List<Page> pages = new ArrayList<>();
        byte[] buffer = new byte[32768];
        for (PDPage page : pdf.getPages()) {
            if (canceled.getAsBoolean()) throw new InterruptedIOException();
            var box = page.getCropBox();
            if (box == null || !Float.isFinite(box.getWidth()) || !Float.isFinite(box.getHeight())
                    || box.getWidth() <= 0 || box.getHeight() <= 0) throw new InvalidPages();
            MessageDigest digest;
            try { digest = MessageDigest.getInstance("SHA-256"); }
            catch (java.security.NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
            try (InputStream stream = page.getContents()) {
                for (int n; (n=stream.read(buffer))!=-1;) {
                    if (canceled.getAsBoolean()) throw new InterruptedIOException();
                    digest.update(buffer,0,n);
                }
            }
            pages.add(new Page(box.getLowerLeftX(),box.getLowerLeftY(),box.getUpperRightX(),
                    box.getUpperRightY(),page.getRotation(),digest.digest()));
        }
        if (pages.isEmpty() || pages.size()!=pdf.getNumberOfPages()) throw new InvalidPages();
        return pages;
    }

    static int rebuild(File input,File output,BooleanSupplier canceled) throws IOException {
        List<Page> before;
        try (var doc=PdfInput.open(input)) {
            if (doc.isEncrypted()) throw new PdfInput.EncryptedFile();
            PdfInput.requireUnsigned(doc);
            before=inspect(doc,canceled);
            if (canceled.getAsBoolean()) throw new InterruptedIOException();
            doc.save(output);
        }
        try (var copy=PdfInput.open(output)) {
            var after=inspect(copy,canceled);
            if (after.size()!=before.size()) throw new VerificationFailed();
            for (int i=0;i<before.size();i++) {
                Page a=before.get(i), b=after.get(i);
                if (a.left()!=b.left() || a.bottom()!=b.bottom() || a.right()!=b.right() || a.top()!=b.top()
                        || a.rotation()!=b.rotation() || !Arrays.equals(a.content(),b.content()))
                    throw new VerificationFailed();
            }
        } catch (InterruptedIOException cancel) { throw cancel; }
        catch (IOException | RuntimeException failed) { throw new VerificationFailed(); }
        return before.size();
    }
}
