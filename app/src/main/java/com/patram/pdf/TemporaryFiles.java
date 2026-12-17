package com.patram.pdf;

import java.io.File;
import java.nio.file.Files;
import java.util.Set;
import java.util.regex.Pattern;

/** Only generated leaf files in Patram's private directories are eligible. */
final class TemporaryFiles {
    static final long DAY = 86_400_000L;
    private static final Pattern WORK = Pattern.compile(
            "(preview-[0-9]+[.](pdf|jpg|txt|zip|docx|xlsx|tmp)|(patram-input-|export-|PDFBox)[0-9]+[.]tmp|"
            + "(grayscale|pages|batch|part|placement|compressed|merged|print|preview|mark-preview|render|gray-source)-[0-9]+[.](pdf|zip))");
    private static final Pattern READ = Pattern.compile("(selected|read)-[0-9]+[.]pdf");
    long total, available, freed;
    int failures;

    void scan(File directory, boolean reader, Set<File> keep, long cutoff, boolean remove) {
        if (Files.isSymbolicLink(directory.toPath())) return;
        File[] files = directory.listFiles();
        if (files == null) return;
        for (File file : files) {
            if (!(reader ? READ : WORK).matcher(file.getName()).matches()
                    || Files.isSymbolicLink(file.toPath()) || !file.isFile()) continue;
            long size = file.length();
            total += size;
            if (keep.contains(file) || file.lastModified() >= cutoff) continue;
            if (!remove) available += size;
            else if (file.delete()) {
                freed += size;
                total -= size;
            } else {
                failures++;
                available += size;
            }
        }
    }
}
