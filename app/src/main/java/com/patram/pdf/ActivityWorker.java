package com.patram.pdf;

import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Serializes document access. New requests stop at teardown, cleanup runs after accepted writes. */
final class ActivityWorker implements Executor {
    private final ExecutorService queue = Executors.newSingleThreadExecutor();
    private volatile boolean closed;

    @Override public synchronized void execute(Runnable task) {
        if (!closed) queue.execute(task);
    }

    boolean closed() { return closed; }

    synchronized void finish(Runnable cleanup) {
        if (closed) return;
        closed = true;
        if (cleanup != null) queue.execute(cleanup);
        queue.shutdown();
    }

    // Only for read-only, interruptible work such as search.
    synchronized void cancel() {
        if (closed) return;
        closed = true;
        queue.shutdownNow();
    }
}
