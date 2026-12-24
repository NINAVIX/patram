package com.patram.pdf;

/** One process-local code. Never retain exception objects, messages, URIs or document data. */
final class Diagnostics {
    enum Task { IMPORT, RENDER, COMPRESS, EXPORT, SAVE, MERGE }
    private static volatile String last;
    private Diagnostics() {}

    static void record(Task task, Throwable error) {
        if (error instanceof java.io.InterruptedIOException ||
                error instanceof java.util.concurrent.CancellationException) return;
        String kind = error instanceof OutOfMemoryError ? "MEMORY"
                : error instanceof SecurityException ? "ACCESS"
                : error instanceof java.io.IOException ? "IO"
                : error instanceof IllegalArgumentException ? "INPUT" : "PROCESSING";
        last = task.name() + "-" + kind;
    }

    static String lastCode() { return last; }
}
