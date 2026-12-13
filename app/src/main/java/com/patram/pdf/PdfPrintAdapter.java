package com.patram.pdf;

import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.concurrent.Executor;

final class PdfPrintAdapter extends android.print.PrintDocumentAdapter {
    private final File file, cache;
    private final int pageCount;
    private final Executor worker;

    PdfPrintAdapter(File file, int pageCount, File cache, Executor worker) {
        this.file = file;
        this.pageCount = pageCount;
        this.cache = cache;
        this.worker = worker;
    }

    @Override public void onLayout(android.print.PrintAttributes oldAttributes, android.print.PrintAttributes attributes,
            android.os.CancellationSignal signal, LayoutResultCallback callback, Bundle extras) {
        if (signal.isCanceled()) { callback.onLayoutCancelled(); return; }
        callback.onLayoutFinished(new android.print.PrintDocumentInfo.Builder("document.pdf")
                .setContentType(android.print.PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                .setPageCount(pageCount).build(), !attributes.equals(oldAttributes));
    }
    @Override public void onWrite(android.print.PageRange[] ranges, ParcelFileDescriptor destination,
            android.os.CancellationSignal signal, WriteResultCallback callback) {
        worker.execute(() -> {
            File copy = null;
            try (OutputStream stream = new ParcelFileDescriptor.AutoCloseOutputStream(destination)) {
                if (signal.isCanceled()) { callback.onWriteCancelled(); return; }
                var pages = new java.util.TreeSet<Integer>();
                for (var range : ranges) {
                    for (int i = range.getStart(); i < pageCount && i <= range.getEnd(); i++) pages.add(i);
                }
                if (pages.size() == pageCount) Files.copy(file.toPath(), stream);
                else {
                    copy = File.createTempFile("print-", ".pdf", cache);
                    PdfPages.write(file, new ArrayList<>(pages), java.util.Collections.emptySet(), 0, copy);
                    Files.copy(copy.toPath(), stream);
                }
            } catch (IOException | RuntimeException failure) {
                callback.onWriteFailed("Could not prepare the selected pages.");
                return;
            } finally {
                if (copy != null) copy.delete();
            }
            if (signal.isCanceled()) callback.onWriteCancelled();
            else callback.onWriteFinished(ranges);
        });
    }
}
