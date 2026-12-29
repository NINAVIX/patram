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

    record Ink(int page,android.graphics.Bitmap bitmap,float[] placement,String draftPng) {
        Ink(int page,android.graphics.Bitmap bitmap,float[] placement) { this(page,bitmap,placement,""); }
        Ink { placement=placement.clone(); }
    }
    static void sign(File sourceFile,java.util.List<Ink> marks,File output,
                     java.util.function.BooleanSupplier canceled,java.util.function.IntConsumer progress) throws IOException {
        try (PDDocument pdf = PdfInput.open(sourceFile)) {
            PdfInput.requireUnsigned(pdf);
            int done=0;
            for (Ink ink:marks) {
                if (canceled.getAsBoolean()) throw new java.io.InterruptedIOException();
                drawSignature(pdf,ink);
                progress.accept(++done);
            }
            pdf.save(output);
        }
    }

    private static void drawSignature(PDDocument pdf,Ink ink) throws IOException {
            int index=ink.page();
            var signature=ink.bitmap();
            float[] p=ink.placement();
            float left=p[0],top=p[1],width=p[2],height=p[3],angle=p[4];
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
                float w = width*displayedWidth, h = height*displayedHeight;
                var box = MarkLayout.contain(displayedWidth,displayedHeight,(left+width/2)*displayedWidth,
                        (1-top-height/2)*displayedHeight,w,h,angle);
                w *= box.scale();
                h *= box.scale();
                if (angle != 0) content.transform(PdfMarks.rotation(angle,box.x(),box.y()));
                content.drawImage(image,box.x()-w/2,box.y()-h/2,w,h);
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

    static final class Images {
        int exported, oversized, masks, unreadable;
        int skipped() { return oversized + masks + unreadable; }
    }

    // Android 8 throws on close if a ZipOutputStream has no entries.
    private static final class ImageArchive implements java.io.Closeable {
        final File output;
        ZipOutputStream stream;
        ImageArchive(File output) { this.output = output; }
        ZipOutputStream open() throws IOException {
            if (stream == null) stream = new ZipOutputStream(Files.newOutputStream(output.toPath()));
            return stream;
        }
        public void close() throws IOException {
            if (stream != null) stream.close();
        }
    }

    static Images extractImages(File sourceFile, File output, java.util.function.BooleanSupplier canceled) throws IOException {
        Images result = new Images();
        try (PDDocument pdf = PdfInput.open(sourceFile);
             ImageArchive zip = new ImageArchive(output)) {
            if (!pdf.getCurrentAccessPermission().canExtractContent()) throw new IOException("Restricted PDF");
            var seen = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Object, Boolean>());
            for (var page : pdf.getPages()) {
                if (canceled.getAsBoolean()) throw new java.io.InterruptedIOException();
                collectImages(page.getResources(), seen, zip, result, canceled);
            }
        }
        return result;
    }

    private static void collectImages(PDResources resources, java.util.Set<Object> seen, ImageArchive archive,
                                     Images result, java.util.function.BooleanSupplier canceled) throws IOException {
        if (resources == null || !seen.add(resources.getCOSObject())) return;
        for (var name : resources.getXObjectNames()) {
            if (canceled.getAsBoolean()) throw new java.io.InterruptedIOException();
            com.tom_roush.pdfbox.pdmodel.graphics.PDXObject object;
            try { object = resources.getXObject(name); }
            catch (IOException | RuntimeException failure) { result.unreadable++; continue; }
            if (object instanceof PDFormXObject form) {
                collectImages(form.getResources(), seen, archive, result, canceled);
            } else if (object instanceof PDImageXObject image && seen.add(image.getCOSObject())) {
                if (image.isStencil()) { result.masks++; continue; }
                if ((long)image.getWidth()*image.getHeight()>DocumentLimits.IMAGE_PIXELS) { result.oversized++; continue; }
                android.graphics.Bitmap bitmap;
                try { bitmap=image.getImage(); }
                catch (IOException | RuntimeException failure) { result.unreadable++; continue; }
                if (bitmap==null) { result.unreadable++; continue; }
                var zip = archive.open();
                zip.putNextEntry(new ZipEntry("image-" + (++result.exported) + ".png"));
                if (!bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, zip))
                    throw new IOException("Could not export embedded image");
                zip.closeEntry();
            }
        }
    }

    static boolean hasVisibleText(String value) {
        return value.codePoints().anyMatch(c -> !Character.isWhitespace(c) && !Character.isSpaceChar(c)
                && !Character.isISOControl(c) && Character.getType(c)!=Character.FORMAT);
    }

    record Metadata(String title, String author) {}
    static Metadata metadata(File source) throws IOException {
        try (PDDocument pdf = PdfInput.open(source)) {
            PdfInput.requireUnsigned(pdf);
            var info = pdf.getDocumentInformation();
            return new Metadata(info.getTitle() == null ? "" : info.getTitle(),
                    info.getAuthor() == null ? "" : info.getAuthor());
        }
    }

    static final class NotEncrypted extends IOException {}
    static final class OwnerRequired extends IOException {}

    static void write(File sourceFile,HomeTool tool,String first,String second,File output) throws IOException {
        try (PDDocument pdf = PdfInput.open(sourceFile, (tool==HomeTool.UNLOCK) ? first : "")) {
            if (pdf.getNumberOfPages() < 1) throw new IOException("No readable pages");
            if ((tool==HomeTool.EXPORTTEXT)) {
                if (!pdf.getCurrentAccessPermission().canExtractContent()) throw new IOException("Restricted PDF");
                String text = new PDFTextStripper().getText(pdf);
                if (!hasVisibleText(text)) throw new OfficeExports.NoSelectableText();
                Files.write(output.toPath(), text.getBytes(StandardCharsets.UTF_8));
                return;
            }
            PdfInput.requireUnsigned(pdf);
            if ((tool==HomeTool.PROTECT)) {
                if (first.isEmpty()) throw new IOException("Password required");
                var policy = new StandardProtectionPolicy(first, first,
                        new AccessPermission());
                policy.setEncryptionKeyLength(256);
                policy.setPreferAES(true);
                pdf.protect(policy);
            } else if ((tool==HomeTool.UNLOCK)) {
                if (!pdf.isEncrypted()) throw new NotEncrypted();
                if (!pdf.getCurrentAccessPermission().isOwnerPermission()) throw new OwnerRequired();
                pdf.setAllSecurityToBeRemoved(true);
            } else if ((tool==HomeTool.METADATA)) {
                var info = pdf.getDocumentInformation();
                if (!first.equals(info.getTitle() == null ? "" : info.getTitle())) info.setTitle(first);
                if (!second.equals(info.getAuthor() == null ? "" : info.getAuthor())) info.setAuthor(second);
            } else if ((tool==HomeTool.BOOKMARKS)) {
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
            } else {
                throw new IOException("Unknown tool");
            }
            pdf.save(output);
        }
        try (PDDocument check = PdfInput.open(output, (tool==HomeTool.PROTECT) ? first : "")) {
            if (check.getNumberOfPages() < 1) throw new IOException("Output has no readable pages");
        }
    }
}
