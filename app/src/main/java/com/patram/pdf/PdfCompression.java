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

    static void save(PDDocument document, File file, BooleanSupplier canceled) throws IOException {
        checkCanceled(canceled);
        try (var output = new java.io.BufferedOutputStream(new java.io.FileOutputStream(file), 65536) {
            @Override public void write(byte[] bytes, int offset, int length) throws IOException {
                while (length > 0) {
                    checkCanceled(canceled);
                    int count = Math.min(length, 65536);
                    super.write(bytes, offset, count);
                    offset += count;
                    length -= count;
                }
            }
            @Override public void write(int value) throws IOException {
                if (count == 0) checkCanceled(canceled);
                super.write(value);
            }
        }) {
            document.save(output);
        }
        checkCanceled(canceled);
    }

    // Returns the first optimized page, or -1 when there are no savings.
    static int write(File sourceFile, Preset preset, File output, BooleanSupplier canceled,
                     IntConsumer progress) throws IOException {
        return write(sourceFile,preset,output,canceled,progress,new Report());
    }

    static final class Report {
        int skipped;
        int attempt;
        static final int[] EDGES={2400,1800,1300,950,680};
    }

    static int write(File sourceFile,Preset preset,File output,BooleanSupplier canceled,IntConsumer progress,Report report) throws IOException {
        return write(sourceFile,new Settings(preset.longEdge,preset.quality,preset==Preset.LIGHT,report),output,canceled,progress);
    }

    private record Settings(int longEdge,float quality,boolean light,Report report) {}

    static boolean alreadyFits(long bytes,long target) {
        return target>0 && bytes>0 && bytes<=target;
    }

    static int custom(File input,int quality,long target,File output,BooleanSupplier stop,IntConsumer progress) throws IOException {
        return custom(input,quality,target,output,stop,progress,new Report());
    }

    static int custom(File input,int quality,long target,File output,BooleanSupplier stop,IntConsumer progress,Report report) throws IOException {
        if (quality<10 || quality>95 || target<0) throw new IllegalArgumentException();
        checkCanceled(stop);
        if(alreadyFits(input.length(),target)) return -1;
        if(target==0) return write(input,new Settings(2400,quality/100f,false,report),output,stop,progress);
        int best=-1;
        File trial=TemporaryFiles.create(TemporaryFiles.Kind.COMPRESSED_TRIAL, ".pdf",output.getParentFile());
        try {
            int bestSkipped=0;
            for(int edge:Report.EDGES) {
                report.attempt++;
                report.skipped=0;
                progress.accept(0);
                checkCanceled(stop);
                int changed=write(input,new Settings(edge,quality/100f,false,report),trial,stop,progress);
                if(changed>=0 && (best<0 || trial.length()<output.length())) {
                    java.nio.file.Files.copy(trial.toPath(),output.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    best=changed;
                    bestSkipped=report.skipped;
                    if(output.length()<=target) break;
                }
                quality=Math.max(10,quality-17);
            }
            if(best>=0) report.skipped=bestSkipped;
            return best;
        } finally { trial.delete(); }
    }

    private static int write(File sourceFile,Settings preset,File output,BooleanSupplier canceled,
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
            save(document,output,canceled);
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

    private static boolean optimizeResources(PDDocument document, PDResources resources, Settings preset,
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
                try {
                    replacements.put(imageKey, recompress(document, image, preset, canceled));
                } catch (InterruptedIOException stop) { throw stop; }
                catch (IOException | RuntimeException unsupported) {
                    checkCanceled(canceled);
                    preset.report.skipped++;
                    replacements.put(imageKey,null);
                }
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
    private static boolean opaqueMask(com.tom_roush.pdfbox.cos.COSStream image, int width, int height, BooleanSupplier canceled) throws IOException {
        if (!image.containsKey(COSName.SMASK)) return true;
        try {
            if (!(image.getDictionaryObject(COSName.SMASK) instanceof com.tom_roush.pdfbox.cos.COSStream mask)
                    || !replaceable(mask) || mask.getInt(COSName.WIDTH) != width || mask.getInt(COSName.HEIGHT) != height
                    || mask.getInt(COSName.BITS_PER_COMPONENT) != 8
                    || !COSName.DEVICEGRAY.equals(mask.getDictionaryObject(COSName.COLORSPACE))
                    || mask.containsKey(COSName.DECODE) || mask.containsKey(COSName.MASK)
                    || mask.containsKey(COSName.SMASK) || mask.containsKey(COSName.getPDFName("Matte"))) return false;
            try (var data = mask.createInputStream()) {
                byte[] buf = new byte[8192];
                int remaining = width * height;
                while (remaining > 0) {
                    checkCanceled(canceled);
                    int n = data.read(buf, 0, Math.min(buf.length, remaining));
                    if (n <= 0) return false;
                    for (int i = 0; i < n; i++) if (buf[i] != (byte) 0xff) return false;
                    remaining -= n;
                }
                return data.read() == -1;
            }
        } catch (InterruptedIOException stop) { throw stop;
        } catch (IOException | RuntimeException unsupported) {
            return false;
        }
    }

    // Replacement JPEGs cannot carry arbitrary PDF dictionary entries (OC, StructParent,
    // Metadata, rendering intents, custom extensions). Leave those images intact.
    static boolean replaceable(com.tom_roush.pdfbox.cos.COSDictionary image) {
        for (COSName key : image.keySet()) {
            switch (key.getName()) {
                case "Type", "Subtype", "Width", "Height", "BitsPerComponent", "ColorSpace",
                     "Length", "Filter", "DecodeParms", "Interpolate", "SMask", "ImageMask" -> {}
                default -> { return false; }
            }
        }
        return true;
    }

    static int sampleSize(int width, int height, int edge) {
        int sample = 1;
        while (Math.max(width,height) / sample >= 2L * edge) sample *= 2;
        return sample;
    }

    static boolean fitsMemory(long pixels, long targetPixels, long available, boolean jpeg) {
        // Include decoder scratch, scaling, JPEG buffers and headroom for the rest of the app.
        long estimate = pixels * (jpeg ? 6L : 16L) + targetPixels * 10L;
        return estimate <= Math.min(96L << 20, Math.max(0, available / 2));
    }

    private static Bitmap decode(PDImageXObject image, int w, int h, int edge) throws IOException {
        var stream = image.getCOSObject();
        boolean jpeg = COSName.DCT_DECODE.equals(stream.getDictionaryObject(COSName.FILTER))
                && !stream.containsKey(COSName.DECODE_PARMS);
        int sample = jpeg ? sampleSize(w,h,edge) : 1;
        long pixels = ((w+sample-1L)/sample) * ((h+sample-1L)/sample);
        double ratio = Math.min(1d, (double)edge / Math.max(w,h));
        long target = (long)Math.ceil(w*ratio) * (long)Math.ceil(h*ratio);
        Runtime vm = Runtime.getRuntime();
        long available = vm.maxMemory() - (vm.totalMemory() - vm.freeMemory());
        if (!fitsMemory(pixels,target,available,jpeg)) return null;
        if (!jpeg) return image.getImage();

        // Validate actual JPEG dimensions before allocating. Sample directly from the stream.
        var options = new android.graphics.BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        try (var in = stream.createRawInputStream()) {
            android.graphics.BitmapFactory.decodeStream(in,null,options);
        }
        if (options.outWidth != w || options.outHeight != h || !"image/jpeg".equals(options.outMimeType)) return null;
        options.inJustDecodeBounds = false;
        options.inSampleSize = sample;
        try (var in = stream.createRawInputStream()) {
            return android.graphics.BitmapFactory.decodeStream(in,null,options);
        }
    }

    private static PDImageXObject recompress(PDDocument document, PDImageXObject image, Settings preset, BooleanSupplier canceled)
            throws IOException {
        var stream = image.getCOSObject();
        int width = image.getWidth();
        int height = image.getHeight();
        if (width <= 0 || height <= 0 || (long) width * height > DocumentLimits.IMAGE_PIXELS
                || !replaceable(stream)
                || image.isStencil()
                || stream.containsKey(COSName.MASK) || !opaqueMask(stream, width, height, canceled)
                || stream.containsKey(COSName.getPDFName("SMaskInData"))
                || stream.containsKey(COSName.getPDFName("Alternates"))
                || image.getBitsPerComponent() != 8 || !(image.getColorSpace() instanceof PDDeviceRGB)) {
            preset.report.skipped++;
            return null;
        }
        checkCanceled(canceled);
        if(stream.getLength() < (preset.light ? 8192 : 2048)) return null;
        Bitmap original = decode(image, width, height, preset.longEdge);
        if (original == null) { preset.report.skipped++; return null; }
        double scale = Math.min(1d, (double) preset.longEdge / Math.max(width, height));
        Bitmap resized = original;
        try {
            checkCanceled(canceled);
            resized = Bitmap.createScaledBitmap(original, Math.max(1, (int) Math.round(width * scale)),
                    Math.max(1, (int) Math.round(height * scale)), true);
            checkCanceled(canceled);
            var bytes=new java.io.ByteArrayOutputStream();
            if(!resized.compress(Bitmap.CompressFormat.JPEG,Math.round(preset.quality*100),bytes)
                    || bytes.size()>=stream.getLength()) return null;
            checkCanceled(canceled);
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
