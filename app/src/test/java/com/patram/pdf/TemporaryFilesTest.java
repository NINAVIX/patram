package com.patram.pdf;

import java.io.File;
import java.nio.file.Files;
import java.util.HashSet;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class TemporaryFilesTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();

    private File sample(String name) throws Exception {
        File file = temp.newFile(name);
        Files.write(file.toPath(), new byte[31]);
        return file;
    }

    @Test public void countsThenClearsOnlyAbandonedWork() throws Exception {
        File draft = sample("patram-input-12.tmp"), pending = sample("merged-123.pdf");
        File abandoned = sample("export-99.tmp"), other = sample("contract.pdf");
        File folder = temp.newFolder("batch-1.pdf");
        HashSet<File> keep = new HashSet<>();
        keep.add(draft);
        keep.add(pending);
        TemporaryFiles stats = new TemporaryFiles();
        stats.scan(temp.getRoot(), false, keep, Long.MAX_VALUE, false);
        assertEquals(93, stats.total);
        assertEquals(31, stats.available);
        assertTrue(abandoned.exists());
        stats = new TemporaryFiles();
        stats.scan(temp.getRoot(), false, keep, Long.MAX_VALUE, true);
        assertEquals(31, stats.freed);
        assertEquals(62, stats.total);
        assertFalse(abandoned.exists());
        assertTrue(draft.exists() && pending.exists() && other.exists() && folder.exists());
    }

    @Test public void readerHonorsAgeSessionAndDirectory() throws Exception {
        File active = sample("selected-1.pdf"), old = sample("read-2.pdf");
        File recent = sample("read-3.pdf"), unrelated = sample("print-4.pdf");
        long cutoff = recent.lastModified() - TemporaryFiles.DAY;
        assertTrue(active.setLastModified(cutoff - 5000));
        assertTrue(old.setLastModified(cutoff - 5000));
        HashSet<File> keep = new HashSet<>();
        keep.add(active);
        new TemporaryFiles().scan(temp.getRoot(), true, keep, cutoff, true);
        assertFalse(old.exists());
        assertTrue(active.exists() && recent.exists() && unrelated.exists());
    }
}
