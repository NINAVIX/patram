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
        LIGHT(2400, 0.85f), STRONG(1600, 0.65f), EXTREME(1100, 0.45f);

        final int longEdge;
        final float quality;

        Preset(int longEdge, float quality) {
            this.longEdge = longEdge;
            this.quality = quality;
        }
    }

    private PdfCompression() {}

    // Returns the first optimized page, or -1 when there are no savings.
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
                boolean changed=false;
                var streams=page.getContentStreams();
                while(streams.hasNext()) changed |= pack(streams.next().getCOSObject(),changedResources,canceled);
                if (resources != null) changed |= optimizeResources(document, resources, preset, replacements,
                        changedResources, canceled,0);
                if (changed && firstChanged < 0) {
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

    // Repack content losslessly. Bound decoded data and never rewrite a partially read stream.
    private static boolean pack(com.tom_roush.pdfbox.cos.COSStream stream,Map<Object,Boolean> seen,
                                BooleanSupplier canceled) throws IOException {
        if(seen.putIfAbsent(stream,false)!=null || stream.getLength()<128 || stream.getLength()>4194304
                || stream.containsKey(COSName.DECODE_PARMS) || stream.containsKey(COSName.F)) return false;
        var filter=stream.getDictionaryObject(COSName.FILTER);
        if(filter!=null && !COSName.FLATE_DECODE.equals(filter)) return false;
        var encoded=new java.io.ByteArrayOutputStream();
        var deflater=new java.util.zip.Deflater(9);
        try(var input=stream.createInputStream();
            var out=new java.util.zip.DeflaterOutputStream(encoded,deflater)) {
            byte[] buf=new byte[32768];
            int total=0;
            for(int n;(n=input.read(buf))!=-1;) {
                checkCanceled(canceled);
                total+=n;
                if(total>16777216 || encoded.size()>=stream.getLength()) return false;
                out.write(buf,0,n);
            }
        } finally { deflater.end(); }
        if(encoded.size()+32>=stream.getLength()) return false;
        try(var raw=stream.createRawOutputStream()) { encoded.writeTo(raw); }
        stream.setItem(COSName.FILTER,COSName.FLATE_DECODE);
        return true;
    }

    private static boolean optimizeResources(PDDocument document, PDResources resources, Preset preset,
                                             Map<Object, PDImageXObject> replacements,
                                             Map<Object, Boolean> changedResources, BooleanSupplier canceled,int depth)
            throws IOException {
        if(depth>32) return false;
        Object key = resources.getCOSObject();
        if (changedResources.containsKey(key)) return changedResources.get(key);
        changedResources.put(key,false);
        var names = new ArrayList<COSName>();
        resources.getXObjectNames().forEach(names::add);
        boolean changed = false;
        for (COSName name : names) {
            checkCanceled(canceled);
            if (!resources.isImageXObject(name)) {
                if(resources.getXObject(name) instanceof com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject form) {
                    changed |= pack(form.getCOSObject(),changedResources,canceled);
                    if(form.getResources()!=null) changed |= optimizeResources(document,form.getResources(),preset,
                            replacements,changedResources,canceled,depth+1);
                }
                continue;
            }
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

    // A fully opaque soft mask is redundant. Skip partial or unfamiliar masks.
    private static boolean opaqueMask(com.tom_roush.pdfbox.cos.COSStream image, int width, int height) {
        if (!image.containsKey(COSName.SMASK)) return true;
        try {
            if (!(image.getDictionaryObject(COSName.SMASK) instanceof com.tom_roush.pdfbox.cos.COSStream mask)
                    || mask.getInt(COSName.WIDTH) != width || mask.getInt(COSName.HEIGHT) != height
                    || mask.getInt(COSName.BITS_PER_COMPONENT) != 8
                    || !COSName.DEVICEGRAY.equals(mask.getDictionaryObject(COSName.COLORSPACE))
                    || mask.containsKey(COSName.DECODE) || mask.containsKey(COSName.MASK)
                    || mask.containsKey(COSName.SMASK) || mask.containsKey(COSName.getPDFName("Matte"))) return false;
            try (var data = mask.createInputStream()) {
                byte[] buf = new byte[8192];
                int remaining = width * height;
                while (remaining > 0) {
                    int n = data.read(buf, 0, Math.min(buf.length, remaining));
                    if (n <= 0) return false;
                    for (int i = 0; i < n; i++) if (buf[i] != (byte) 0xff) return false;
                    remaining -= n;
                }
                return data.read() == -1;
            }
        } catch (IOException | RuntimeException unsupported) {
            return false;
        }
    }

    private static PDImageXObject recompress(PDDocument document, PDImageXObject image, Preset preset)
            throws IOException {
        var stream = image.getCOSObject();
        int width = image.getWidth();
        int height = image.getHeight();
        if (width <= 0 || height <= 0 || (long) width * height > 16_000_000L
                || stream.getLength() < (preset == Preset.LIGHT ? 8192 : 2048) || image.isStencil()
                || stream.containsKey(COSName.MASK) || !opaqueMask(stream, width, height)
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
            var bytes=new java.io.ByteArrayOutputStream();
            if(!resized.compress(Bitmap.CompressFormat.JPEG,Math.round(preset.quality*100),bytes)
                    || bytes.size()>=stream.getLength()) return null;
            PDImageXObject smaller=JPEGFactory.createFromByteArray(document,bytes.toByteArray());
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
