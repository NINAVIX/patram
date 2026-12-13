package com.patram.pdf;

import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission;
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDDocumentOutline;
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem;
import com.tom_roush.pdfbox.text.PDFTextStripper;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject;
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject;
import com.tom_roush.pdfbox.pdmodel.PDResources;

final class PdfUtilities {
    private PdfUtilities() {}

    static void archive(File sourceFile, File output) throws IOException {
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(output.toPath()))) {
            zip.putNextEntry(new ZipEntry("document.pdf"));
            java.nio.file.Files.copy(sourceFile.toPath(), zip);
            zip.closeEntry();
        }
    }

    static int find(File sourceFile, String query, int from) throws IOException {
        try (PDDocument pdf = PdfInput.open(sourceFile)) {
            PDFTextStripper text = new PDFTextStripper();
            for (int offset = 0; offset < pdf.getNumberOfPages(); offset++) {
                int page = (from + offset) % pdf.getNumberOfPages();
                text.setStartPage(page + 1);
                text.setEndPage(page + 1);
                if (text.getText(pdf).toLowerCase(java.util.Locale.ROOT).contains(query.toLowerCase(java.util.Locale.ROOT))) return page;
            }
            return -1;
        }
    }

    static void sign(File sourceFile, int index, android.graphics.Bitmap signature,
                     float left, float top, float width, float height, File output) throws IOException {
        try (PDDocument pdf = PdfInput.open(sourceFile)) {
            if (!pdf.getSignatureDictionaries().isEmpty()) throw new IOException("Digitally signed PDF");
            var page = pdf.getPage(index);
            var crop = page.getCropBox();
            int rotation = Math.floorMod(page.getRotation(), 360);
            boolean sideways = rotation == 90 || rotation == 270;
            float displayedWidth = sideways ? crop.getHeight() : crop.getWidth();
            float displayedHeight = sideways ? crop.getWidth() : crop.getHeight();
            var image = com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory.createFromImage(pdf, signature);
            try (var content = new com.tom_roush.pdfbox.pdmodel.PDPageContentStream(pdf, page,
                    com.tom_roush.pdfbox.pdmodel.PDPageContentStream.AppendMode.APPEND, true, true)) {
                content.transform(signatureCoordinates(crop, rotation));
                content.drawImage(image, left * displayedWidth, (1 - top - height) * displayedHeight,
                        width * displayedWidth, height * displayedHeight);
            }
            pdf.save(output);
        }
    }

    static com.tom_roush.pdfbox.util.Matrix signatureCoordinates(
            com.tom_roush.pdfbox.pdmodel.common.PDRectangle crop, int rotation) {
        return switch (rotation) {
            case 90 -> new com.tom_roush.pdfbox.util.Matrix(0, 1, -1, 0, crop.getUpperRightX(), crop.getLowerLeftY());
            case 180 -> new com.tom_roush.pdfbox.util.Matrix(-1, 0, 0, -1, crop.getUpperRightX(), crop.getUpperRightY());
            case 270 -> new com.tom_roush.pdfbox.util.Matrix(0, -1, 1, 0, crop.getLowerLeftX(), crop.getUpperRightY());
            default -> new com.tom_roush.pdfbox.util.Matrix(1, 0, 0, 1, crop.getLowerLeftX(), crop.getLowerLeftY());
        };
    }

    static void extractImages(File sourceFile, File output, java.util.function.BooleanSupplier canceled) throws IOException {
        try (PDDocument pdf = PdfInput.open(sourceFile);
             ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(output.toPath()))) {
            var seen = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Object, Boolean>());
            int count = 0;
            for (var page : pdf.getPages()) count = collectImages(page.getResources(), seen, zip, count, canceled);
            if (count == 0) throw new IOException("No embedded images found");
        }
    }

    private static int collectImages(PDResources resources, java.util.Set<Object> seen, ZipOutputStream zip,
                                     int count, java.util.function.BooleanSupplier canceled) throws IOException {
        if (resources == null || !seen.add(resources.getCOSObject())) return count;
        for (var name : resources.getXObjectNames()) {
            if (canceled.getAsBoolean()) throw new java.io.InterruptedIOException();
            var object = resources.getXObject(name);
            if (object instanceof PDFormXObject form) {
                count = collectImages(form.getResources(), seen, zip, count, canceled);
            } else if (object instanceof PDImageXObject image && seen.add(image.getCOSObject())
                    && (long) image.getWidth() * image.getHeight() <= 16_000_000L && !image.isStencil()) {
                var bitmap = image.getImage();
                if (bitmap == null) continue;
                zip.putNextEntry(new ZipEntry("image-" + (++count) + ".png"));
                if (!bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, zip)) {
                    throw new IOException("Could not export embedded image");
                }
                zip.closeEntry();
            }
        }
        return count;
    }

    static void write(File sourceFile, String tool, String first, String second, File output) throws IOException {
        try (PDDocument pdf = PdfInput.open(sourceFile, tool.equals("Remove password") ? first : "")) {
            if (pdf.getNumberOfPages() < 1) throw new IOException("No readable pages");
            if (tool.equals("Export text")) {
                Files.write(output.toPath(), new PDFTextStripper().getText(pdf).getBytes(StandardCharsets.UTF_8));
                return;
            }
            if (!pdf.getSignatureDictionaries().isEmpty()) throw new IOException("Digitally signed PDF");
            if (tool.equals("Protect PDF")) {
                if (first.isEmpty()) throw new IOException("Password required");
                var policy = new StandardProtectionPolicy(first, first,
                        new AccessPermission());
                policy.setEncryptionKeyLength(256);
                policy.setPreferAES(true);
                pdf.protect(policy);
            } else if (tool.equals("Remove password")) {
                if (!pdf.isEncrypted() || !pdf.getCurrentAccessPermission().isOwnerPermission()) {
                    throw new IOException("The owner password is required");
                }
                pdf.setAllSecurityToBeRemoved(true);
            } else if (tool.equals("Edit metadata")) {
                pdf.getDocumentInformation().setTitle(first);
                pdf.getDocumentInformation().setAuthor(second);
            } else if (tool.equals("Add bookmark")) {
                int index = Integer.parseInt(second) - 1;
                if (index < 0 || index >= pdf.getNumberOfPages()) throw new IOException("Page outside document");
                var catalog = pdf.getDocumentCatalog();
                PDDocumentOutline outline = catalog.getDocumentOutline();
                if (outline == null) {
                    outline = new PDDocumentOutline();
                    catalog.setDocumentOutline(outline);
                }
                PDOutlineItem item = null;
                for (PDOutlineItem existing : outline.children()) {
                    if (first.equals(existing.getTitle())) { item = existing; break; }
                }
                if (item == null) {
                    item = new PDOutlineItem();
                    item.setTitle(first);
                    outline.addLast(item);
                }
                item.setDestination(pdf.getPage(index));
                outline.openNode();
            } else if (pdf.isEncrypted()) {
                throw new IOException("Use an unlocked copy");
            }
            pdf.save(output);
        }
        try (PDDocument check = PdfInput.open(output, tool.equals("Protect PDF") ? first : "")) {
            if (check.getNumberOfPages() < 1) throw new IOException("Output has no readable pages");
        }
    }
}
