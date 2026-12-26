package com.patram.pdf;

import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.PDPage;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import java.nio.file.Files;

final class PdfPages {
    private PdfPages() {}

    static List<List<Integer>> ranges(String value, int count) {
        String preset = value.trim().toLowerCase(java.util.Locale.ROOT);
        if (count < 1) throw new IllegalArgumentException();
        if (preset.equals("all")) value = "1-" + count;
        if (preset.equals("odd") || preset.equals("even") || preset.equals("reverse")) {
            List<Integer> pages = new ArrayList<>();
            if (preset.equals("reverse")) {
                for (int i = count - 1; i >= 0; i--) pages.add(i);
            } else {
                for (int i = preset.equals("even") ? 1 : 0; i < count; i += 2) pages.add(i);
            }
            if (pages.isEmpty()) throw new IllegalArgumentException();
            return List.of(pages);
        }
        List<List<Integer>> groups = new ArrayList<>();
        for (String group : value.split(",", -1)) {
            String[] ends = group.trim().split("-", -1);
            if (ends.length > 2) throw new IllegalArgumentException();
            int first = Integer.parseInt(ends[0].trim());
            int last = ends.length == 1 ? first : Integer.parseInt(ends[1].trim());
            if (first < 1 || last < first || last > count) throw new IllegalArgumentException();
            List<Integer> pages = new ArrayList<>();
            for (int index = first - 1; index < last; index++) pages.add(index);
            groups.add(pages);
        }
        return groups;
    }

    static void write(File sourceFile, List<Integer> order, Set<Integer> rotations, int degrees, File output)
            throws IOException {
        writePages(sourceFile, order, rotations, degrees, output, true);
    }

    // Printing a subset creates a temporary print stream, never an editable export.
    static void printSubset(File sourceFile, List<Integer> order, File output) throws IOException {
        writePages(sourceFile, order, java.util.Collections.emptySet(), 0, output, false);
    }

    private static void writePages(File sourceFile, List<Integer> order, Set<Integer> rotations,
                                   int degrees, File output, boolean editing) throws IOException {
        try (PDDocument pdf = PdfInput.open(sourceFile)) {
            if (editing) PdfInput.requireUnsigned(pdf);
            int count = pdf.getNumberOfPages();
            Set<Integer> kept = new HashSet<>(order);
            if (order.isEmpty() || kept.size() != order.size()) throw new IOException("Invalid page order");
            boolean originalOrder = order.size() == count;
            for (int i = 0; i < order.size() && originalOrder; i++) originalOrder = order.get(i) == i;
            if (!originalOrder) {
                List<PDPage> pages = new ArrayList<>();
                for (int index : order) {
                    PDPage page = pdf.getPage(index);
                    page.setMediaBox(page.getMediaBox());
                    page.setCropBox(page.getCropBox());
                    page.setRotation(page.getRotation());
                    page.setResources(page.getResources());
                    pages.add(page);
                }
                while (pdf.getNumberOfPages() > 0) pdf.removePage(pdf.getNumberOfPages() - 1);
                for (PDPage page : pages) pdf.addPage(page);
            }
            for (int index = 0; index < order.size(); index++) {
                if (rotations.contains(order.get(index))) {
                    PDPage page = pdf.getPage(index);
                    page.setRotation(Math.floorMod(page.getRotation() + degrees, 360));
                }
            }
            pdf.save(output);
        }
        try (PDDocument check = PdfInput.open(output)) {
            if (check.getNumberOfPages() != order.size()) throw new IOException("Unexpected page count");
        }
    }

    static void split(File sourceFile, List<List<Integer>> groups, File output, BooleanSupplier canceled)
            throws IOException {
        PdfInput.requireUnsigned(sourceFile);
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(output.toPath()))) {
            int part = 0;
            for (List<Integer> group : groups) {
                if (canceled.getAsBoolean()) throw new IOException("Canceled");
                File pdf = TemporaryFiles.create(TemporaryFiles.Kind.PART, ".pdf", output.getParentFile());
                try {
                    writePages(sourceFile, group, java.util.Collections.emptySet(), 0, pdf, false);
                    zip.putNextEntry(new ZipEntry("part-" + (++part) + ".pdf"));
                    Files.copy(pdf.toPath(), zip);
                    zip.closeEntry();
                } finally {
                    pdf.delete();
                }
            }
        }
    }
}
