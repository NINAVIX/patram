package com.patram.pdf;

import java.io.File;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

final class PdfBatch {
    interface Operation {
        boolean write(File input, File output) throws IOException;
    }
    record Input(String name, File sourceFile) {}
    record Entry(int index, String name, File output, String issue) {}

    static List<Entry> process(List<Input> inputs, List<Integer> indices, Operation operation,
                               File directory, BooleanSupplier canceled, IntConsumer progress) throws IOException {
        List<Entry> results = new ArrayList<>();
        try {
            for (int index : indices) {
                if (canceled.getAsBoolean()) throw new InterruptedIOException();
                Input input = inputs.get(index);
                File output = TemporaryFiles.create(TemporaryFiles.Kind.BATCH, ".pdf", directory);
                boolean keep = false;
                try {
                    keep = operation.write(input.sourceFile(), output);
                    results.add(new Entry(index, input.name(), keep ? output : null,
                            keep ? null : "No smaller copy. Text or optimized images may already be compact. Original unchanged."));
                } catch (IOException | RuntimeException failure) {
                    if (canceled.getAsBoolean()) throw new InterruptedIOException();
                    String reason = failure instanceof PdfCompression.SignedPdfException
                            || failure instanceof PdfInput.SignedDocument ? "Signed PDF. Use an unsigned copy."
                            : failure instanceof PdfGrayscale.Unsupported
                            ? "Detail-preserving grayscale unavailable. Review this file in Grayscale PDF."
                            : "Processing failed";
                    results.add(new Entry(index,input.name(),null,reason));
                } finally {
                    if (!keep) output.delete();
                }
                progress.accept(results.size());
            }
            if (canceled.getAsBoolean()) throw new InterruptedIOException();
            return results;
        } catch (IOException | RuntimeException failure) {
            delete(results);
            throw failure;
        }
    }

    static String archiveName(String raw) {
        String base=raw.trim().replaceFirst("(?i)([.]zip)+$", "").trim();
        if (base.isEmpty() || base.length()>80 || base.matches("[. ]+") || !ExportFile.name("",base+".zip").equals(base+".zip") ||
                base.chars().anyMatch(c->c<32 || "/\\:*?\"<>|".indexOf(c)>=0))
            throw new IllegalArgumentException();
        return base+".zip";
    }

    static void rotate(File input,File output,int degrees,BooleanSupplier canceled) throws IOException {
        try(var pdf=PdfInput.open(input)) {
            PdfInput.requireUnsigned(pdf);
            for(var page:pdf.getPages()) {
                if(canceled.getAsBoolean()) throw new InterruptedIOException();
                page.setRotation(Math.floorMod(page.getRotation()+degrees,360));
            }
            pdf.save(output);
        }
    }

    static void zip(List<Entry> results, File output, BooleanSupplier canceled) throws IOException {
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(output.toPath()))) {
            for (Entry entry : results) {
                if (canceled.getAsBoolean()) throw new InterruptedIOException();
                if (entry.output() == null) continue;
                String name = entry.name().replaceFirst("(?i)\\.pdf$", "").replaceAll("[^a-zA-Z0-9._ -]", "_");
                if (name.length() > 100) name = name.substring(0, 100);
                zip.putNextEntry(new ZipEntry((entry.index() + 1) + "-" + name + ".pdf"));
                try(var in=Files.newInputStream(entry.output().toPath())) {
                    byte[] buffer=new byte[65536];
                    int n;
                    while((n=in.read(buffer))!=-1) {
                        if(canceled.getAsBoolean()) throw new InterruptedIOException();
                        zip.write(buffer,0,n);
                    }
                }
                zip.closeEntry();
            }
        }
    }

    static void delete(List<Entry> results) {
        for (Entry entry : results) if (entry.output() != null) entry.output().delete();
    }
}
