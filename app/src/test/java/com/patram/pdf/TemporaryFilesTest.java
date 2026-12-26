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

    @Test public void generatedFilesMatchCleanupRules() throws Exception {
        for(var kind:TemporaryFiles.Kind.values()){
            boolean reader=kind==TemporaryFiles.Kind.READ || kind==TemporaryFiles.Kind.SELECTED;
            String suffix=kind==TemporaryFiles.Kind.EXPORT || kind==TemporaryFiles.Kind.PATRAM_INPUT?".tmp":".pdf";
            File generated=TemporaryFiles.create(kind,suffix,temp.getRoot());
            new TemporaryFiles().scan(temp.getRoot(),reader,new HashSet<>(),Long.MAX_VALUE,true);
            assertFalse(kind.name(),generated.exists());
        }
    }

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

    @Test public void trialCleanupChecksAgeOwnershipAndFilename() throws Exception {
        File old=sample("compressed-trial-123.pdf");
        File active=sample("compressed-trial-124.pdf");
        File recent=sample("compressed-trial-125.pdf");
        File other=sample("compressed-trial-report.pdf");
        long cutoff=System.currentTimeMillis()-TemporaryFiles.DAY;
        for(File f:java.util.List.of(old,active,other))assertTrue(f.setLastModified(cutoff-10000));
        var stats=new TemporaryFiles();
        stats.scan(temp.getRoot(),false,java.util.Set.of(active),cutoff,true);
        assertEquals(31,stats.freed);
        assertFalse(old.exists());
        assertTrue(active.exists() && recent.exists() && other.exists());
    }
}
