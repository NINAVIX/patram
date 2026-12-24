package com.patram.pdf;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;
import static org.junit.Assert.*;

public class ActivityWorkerTest {
    @Test public void cleanupIsLastAndLateCallbacksAreIgnored() throws Exception {
        var worker = new ActivityWorker();
        var done = new CountDownLatch(1);
        var order = new AtomicInteger();
        worker.execute(() -> order.set(1));
        worker.finish(() -> {
            order.compareAndSet(1,2);
            done.countDown();
        });
        worker.execute(() -> order.set(3));
        worker.finish(() -> order.set(4));
        assertTrue(done.await(5,TimeUnit.SECONDS));
        assertTrue(worker.closed());
        assertEquals(2,order.get());
    }

    @Test public void readOnlyCancellationInterruptsRunningTask() throws Exception {
        var worker = new ActivityWorker();
        var started = new CountDownLatch(1);
        var interrupted = new CountDownLatch(1);
        worker.execute(() -> {
            started.countDown();
            try { new CountDownLatch(1).await(5,TimeUnit.SECONDS); }
            catch (InterruptedException expected) { interrupted.countDown(); }
        });
        try { assertTrue(started.await(5,TimeUnit.SECONDS)); }
        finally { worker.cancel(); }
        assertTrue(interrupted.await(5,TimeUnit.SECONDS));
    }

    @Test public void diagnosticCodeExcludesFileDataAndCancellation() {
        Diagnostics.record(Diagnostics.Task.SAVE,new IOException("content://test/private.pdf"));
        assertEquals("SAVE-IO", Diagnostics.lastCode());
        Diagnostics.record(Diagnostics.Task.RENDER,new InterruptedIOException());
        assertEquals("SAVE-IO", Diagnostics.lastCode());
        Diagnostics.record(Diagnostics.Task.COMPRESS,new OutOfMemoryError("private name"));
        assertEquals("COMPRESS-MEMORY", Diagnostics.lastCode());
    }
}
