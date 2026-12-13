package com.patram.pdf;

import java.io.File;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class ExportQueueTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();

    @Test public void resumesOlderPickerTargetEvenWithIdenticalNames() throws Exception {
        ExportQueue queue = new ExportQueue();
        File first = temp.newFile(), second = temp.newFile();
        queue.add(first, "report.pdf");
        Workspace.Item older = queue.pending();
        queue.add(second, "report.pdf");
        queue.select(older);
        Workspace saved = new Workspace(temp.getRoot());
        queue.save(saved);
        ExportQueue restored = new ExportQueue();
        restored.restore(saved);
        assertEquals(first, restored.pending().file());
        assertEquals(second, restored.snapshot().get(0).file());
        restored.remove(second);
        assertEquals(first, restored.pending().file());
        restored.remove(first);
        assertNull(restored.pending());
        assertTrue(restored.isEmpty());
    }

    @Test public void missingTargetDoesNotRedirectSave() throws Exception {
        Workspace old = new Workspace(temp.getRoot());
        File other = temp.newFile();
        old.add("result", "missing.pdf", new File(temp.getRoot(),"missing.tmp"), 100, 1);
        old.add("result", "other.pdf", other, 0, 1);
        old.put("pending", "missing.tmp");
        ExportQueue queue = new ExportQueue();
        queue.restore(old);
        assertTrue(old.incomplete);
        assertNull(queue.pending());
        assertEquals(1, queue.size());
        assertEquals(other, queue.snapshot().get(0).file());
    }

    @Test public void snapshotsSurviveClearAndRepeatedFilesAreUnique() throws Exception {
        ExportQueue queue = new ExportQueue();
        File file = temp.newFile();
        queue.add(file, "first.pdf");
        queue.add(file, "second.pdf");
        var items = queue.snapshot();
        queue.clear();
        assertTrue(queue.isEmpty());
        assertNull(queue.pending());
        assertEquals(1, items.size());
        assertEquals("second.pdf", items.get(0).name());
        assertTrue(file.isFile());
    }
}
