package com.patram.pdf;

import android.graphics.Bitmap;
import com.tom_roush.pdfbox.cos.COSName;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.PDPage;
import com.tom_roush.pdfbox.pdmodel.PDResources;
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceRGB;
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory;
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject;
import java.io.File;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;

final class PdfCompression {
    static final class SignedPdfException extends IOException {}

    enum Preset {
        LIGHT(2400, 0.85f), STRONG(1600, 0.65f);

        final int longEdge;
        final float quality;

        Preset(int longEdge, float quality) {
            this.longEdge = longEdge;
            this.quality = quality;
        }
    }

    private PdfCompression() {}

    // Returns the first page with an image replacement, or -1 when there are no savings.
    static int write(File sourceFile, Preset preset, File output, BooleanSupplier canceled,
                     IntConsumer progress) throws IOException {
        checkCanceled(canceled);
        int count;
        int firstChanged = -1;
        try (PDDocument document = PdfInput.open(sourceFile)) {
            if (!document.getSignatureDictionaries().isEmpty()) {
                throw new SignedPdfException();
            }
            count = document.getNumberOfPages();
            Map<Object, PDImageXObject> replacements = new IdentityHashMap<>();
            Map<Object, Boolean> changedResources = new IdentityHashMap<>();
            int index = 0;
            for (PDPage page : document.getPages()) {
                checkCanceled(canceled);
                PDResources resources = page.getResources();
                if (resources != null && optimizeResources(document, resources, preset, replacements,
                        changedResources, canceled) && firstChanged < 0) {
                    firstChanged = index;
                }
                progress.accept(++index);
            }
            if (firstChanged < 0) return -1;
            checkCanceled(canceled);
            document.save(output);
        }
        checkCanceled(canceled);
        if (output.length() >= sourceFile.length()) return -1;
        try (PDDocument check = PdfInput.open(output)) {
            if (check.getNumberOfPages() != count) throw new IOException("Unexpected page count");
        }
        return firstChanged;
    }

    private static boolean optimizeResources(PDDocument document, PDResources resources, Preset preset,
                                             Map<Object, PDImageXObject> replacements,
                                             Map<Object, Boolean> changedResources, BooleanSupplier canceled)
            throws IOException {
        Object key = resources.getCOSObject();
        if (changedResources.containsKey(key)) return changedResources.get(key);
        var names = new ArrayList<COSName>();
        resources.getXObjectNames().forEach(names::add);
        boolean changed = false;
        for (COSName name : names) {
            checkCanceled(canceled);
            if (!resources.isImageXObject(name)) continue;
            if (!(resources.getXObject(name) instanceof PDImageXObject image)) continue;
            Object imageKey = image.getCOSObject();
            if (!replacements.containsKey(imageKey)) {
                replacements.put(imageKey, recompress(document, image, preset));
            }
            PDImageXObject smaller = replacements.get(imageKey);
            if (smaller != null) {
                resources.put(name, smaller);
                changed = true;
            }
        }
        changedResources.put(key, changed);
        return changed;
    }

    private static PDImageXObject recompress(PDDocument document, PDImageXObject image, Preset preset)
            throws IOException {
        var stream = image.getCOSObject();
        int width = image.getWidth();
        int height = image.getHeight();
        if (width <= 0 || height <= 0 || (long) width * height > 16_000_000L
                || stream.getLength() < 16_384 || image.isStencil()
                || stream.containsKey(COSName.MASK) || stream.containsKey(COSName.SMASK)
                || stream.containsKey(COSName.getPDFName("SMaskInData"))
                || stream.containsKey(COSName.getPDFName("Alternates"))
                || image.getBitsPerComponent() != 8 || !(image.getColorSpace() instanceof PDDeviceRGB)) {
            return null;
        }
        Bitmap original = image.getImage();
        if (original == null) return null;
        double scale = Math.min(1d, (double) preset.longEdge / Math.max(width, height));
        Bitmap resized = original;
        try {
            resized = Bitmap.createScaledBitmap(original, Math.max(1, (int) Math.round(width * scale)),
                    Math.max(1, (int) Math.round(height * scale)), true);
            PDImageXObject smaller = JPEGFactory.createFromImage(document, resized, preset.quality);
            smaller.setInterpolate(image.getInterpolate());
            return smaller.getCOSObject().getLength() < stream.getLength() ? smaller : null;
        } finally {
            if (resized != original) resized.recycle();
            original.recycle();
        }
    }

    private static void checkCanceled(BooleanSupplier canceled) throws InterruptedIOException {
        if (canceled.getAsBoolean()) throw new InterruptedIOException("Compression canceled");
    }
}
