package com.patram.pdf;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.HashSet;
import java.util.Set;
import java.util.function.BooleanSupplier;

/** Private input snapshots. All operations run on the editor's serial worker. */
final class InputFiles implements AutoCloseable {
    static final int PDF_BYTES = DocumentLimits.EDIT_BYTES;
    static final int IMAGE_BYTES = DocumentLimits.IMAGE_BYTES;
    private static final int REPAIR_BYTES = DocumentLimits.REPAIR_BYTES;

    static int utilityLimit(String tool) {
        return "Remove password".equals(tool) ? PDF_BYTES : REPAIR_BYTES;
    }

    static final class SizeLimitExceeded extends IOException {}
    static final class ReadCanceled extends IOException {}

    private final Set<File> owned = new HashSet<>();
    private final Set<File> pinned = new HashSet<>();
    private final Set<File> removed = new HashSet<>();

    void adopt(File file) { owned.add(file); }

    void retain(File file) { owned.remove(file); }

    File stage(File directory, InputStream source, long limit, BooleanSupplier canceled) throws IOException {
        if (source == null) throw new IOException("Provider returned no input");
        File file = null;
        boolean complete = false;
        try {
            try (InputStream input = source) {
                file = TemporaryFiles.create(TemporaryFiles.Kind.PATRAM_INPUT, ".tmp", directory);
                try (var out = Files.newOutputStream(file.toPath())) {
                    byte[] buffer = new byte[32768];
                    long remaining = limit;
                    while (true) {
                        if (canceled.getAsBoolean()) throw new ReadCanceled();
                        int read = input.read(buffer);
                        if (read < 0) break;
                        if (read > remaining) throw new SizeLimitExceeded();
                        out.write(buffer, 0, read);
                        remaining -= read;
                    }
                }
            }
            owned.add(file);
            complete = true;
            return file;
        } finally {
            if (!complete && file != null) file.delete();
        }
    }

    // Batch retries can still need a file removed from the main selection.
    void pinBatch(Iterable<File> files) {
        pinned.clear();
        for (File file : files) pinned.add(file);
        for (File file : new HashSet<>(removed)) release(file);
    }

    void release(File file) {
        if (!owned.contains(file)) return;
        if (pinned.contains(file)) {
            removed.add(file);
        } else {
            removed.remove(file);
            if (file.delete() || !file.exists()) owned.remove(file);
        }
    }

    @Override public void close() {
        for (File file : owned) file.delete();
        owned.clear();
        pinned.clear();
        removed.clear();
    }
}

