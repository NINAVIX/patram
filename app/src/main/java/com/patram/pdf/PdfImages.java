package com.patram.pdf;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.pdf.PdfRenderer;
import androidx.exifinterface.media.ExifInterface;
import android.os.ParcelFileDescriptor;

import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.PDPage;
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream;
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle;
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory;
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory;
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject;
import com.tom_roush.pdfbox.cos.COSName;
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceGray;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.file.Files;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

final class PdfImages {
    static final class PngSizeLimit extends IOException {}
    private static final float PRINT_SCALE = 300f / 72f;
    private static final int TILE_EDGE = 1024;

    private PdfImages() {}

    static Bitmap decode(File sourceFile, int edge) throws IOException {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(sourceFile.getPath(), options);
        if (options.outWidth <= 0 || options.outHeight <= 0
                || !("image/jpeg".equals(options.outMimeType) || "image/png".equals(options.outMimeType))) {
            throw new IOException("Expected JPG or PNG");
        }
        options.inSampleSize = 1;
        while (Math.max(options.outWidth, options.outHeight) / options.inSampleSize > edge * 2) {
            options.inSampleSize *= 2;
        }
        options.inJustDecodeBounds = false;
        options.inPreferredConfig = Bitmap.Config.ARGB_8888;
        Bitmap bitmap = BitmapFactory.decodeFile(sourceFile.getPath(), options);
        if (bitmap == null) throw new IOException("Could not decode image");
        int orientation = orientation(sourceFile);
        float scale = Math.min(1f, (float) edge / Math.max(bitmap.getWidth(), bitmap.getHeight()));
        Matrix transform = new Matrix();
        boolean mirror = orientation == 2 || orientation == 4 || orientation == 5 || orientation == 7;
        transform.setScale(mirror ? -scale : scale, scale);
        switch (orientation) {
            case 3: case 4: transform.postRotate(180); break;
            case 5: case 8: transform.postRotate(270); break;
            case 6: case 7: transform.postRotate(90); break;
            default: break;
        }
        Bitmap adjusted = Bitmap.createBitmap(bitmap, 0, 0, bitmap.getWidth(), bitmap.getHeight(), transform, true);
        if (adjusted != bitmap) bitmap.recycle();
        return adjusted;
    }

    private static int orientation(File sourceFile) {
        try {
            return new ExifInterface(sourceFile.getPath())
                    .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
        } catch (IOException ignored) {
            return ExifInterface.ORIENTATION_NORMAL;
        }
    }

    private static PDImageXObject originalImage(PDDocument pdf, File sourceFile) throws IOException {
        try (var stream = new java.io.BufferedInputStream(Files.newInputStream(sourceFile.toPath()))) {
            stream.mark(2);
            if (stream.read() == 255 && stream.read() == 216) {
                stream.reset();
                return JPEGFactory.createFromStream(pdf, stream);
            }
        }
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(sourceFile.getPath(), options);
        if (!"image/png".equals(options.outMimeType) || options.outWidth <= 0 || options.outHeight <= 0) {
            throw new IOException("Expected a valid PNG");
        }
        // Bound the memory needed by the bitmap and the lossless encoder.
        if ((long) options.outWidth * options.outHeight > DocumentLimits.IMAGE_PIXELS) {
            throw new PngSizeLimit();
        }
        options.inJustDecodeBounds = false;
        options.inPreferredConfig = Bitmap.Config.ARGB_8888;
        Bitmap bitmap = BitmapFactory.decodeFile(sourceFile.getPath(), options);
        if (bitmap == null) throw new IOException("Could not decode PNG");
        try {
            return LosslessFactory.createFromImage(pdf, bitmap);
        } finally {
            bitmap.recycle();
        }
    }

    static com.tom_roush.pdfbox.util.Matrix imagePlacement(int orientation, float x, float y, float w, float h) {
        return switch (orientation) {
            case 2 -> new com.tom_roush.pdfbox.util.Matrix(-w, 0, 0, h, x + w, y);
            case 3 -> new com.tom_roush.pdfbox.util.Matrix(-w, 0, 0, -h, x + w, y + h);
            case 4 -> new com.tom_roush.pdfbox.util.Matrix(w, 0, 0, -h, x, y + h);
            case 5 -> new com.tom_roush.pdfbox.util.Matrix(0, -h, -w, 0, x + w, y + h);
            case 6 -> new com.tom_roush.pdfbox.util.Matrix(0, -h, w, 0, x, y + h);
            case 7 -> new com.tom_roush.pdfbox.util.Matrix(0, h, w, 0, x, y);
            case 8 -> new com.tom_roush.pdfbox.util.Matrix(0, h, -w, 0, x + w, y);
            default -> new com.tom_roush.pdfbox.util.Matrix(w, 0, 0, h, x, y);
        };
    }

    static final class CropLimit extends IOException {}

    private static PDImageXObject cropped(PDDocument pdf,File input,ImageEdit edit,int exif) throws IOException {
        var decoder=android.graphics.BitmapRegionDecoder.newInstance(input.getPath(),false);
        if (decoder==null) throw new IOException("Invalid image");
        try {
            int[] b=edit.region(exif,decoder.getWidth(),decoder.getHeight());
            if ((long)(b[2]-b[0])*(b[3]-b[1])>DocumentLimits.IMAGE_PIXELS) throw new CropLimit();
            Bitmap region=decoder.decodeRegion(new android.graphics.Rect(b[0],b[1],b[2],b[3]),null);
            if (region==null) throw new IOException("Invalid crop");
            try {return LosslessFactory.createFromImage(pdf,region);}
            finally {region.recycle();}
        } finally { decoder.recycle(); }
    }

    static void toPdf(List<File> images,List<ImageEdit> edits, PDRectangle paper, boolean landscape, float margin,
                      File output, BooleanSupplier canceled, IntConsumer progress) throws IOException {
        float width = landscape ? paper.getHeight() : paper.getWidth();
        float height = landscape ? paper.getWidth() : paper.getHeight();
        toPdf(images,edits,new PhotoLayout(width,height,margin,PhotoLayout.Fit.CONTAIN),output,canceled,progress);
    }

    static void toPdf(List<File> images,List<ImageEdit> edits,PhotoLayout layout,
                      File output,BooleanSupplier canceled,IntConsumer progress) throws IOException {
        try (PDDocument pdf = new PDDocument(com.tom_roush.pdfbox.io.MemoryUsageSetting.setupTempFileOnly()
                .setTempDir(output.getParentFile()))) {
            int index = 0;
            for (File sourceFile : images) {
                checkCanceled(canceled);
                ImageEdit edit=edits.get(index);
                int exif=orientation(sourceFile);
                PDImageXObject image=edit.cropped()?cropped(pdf,sourceFile,edit,exif):originalImage(pdf,sourceFile);
                int orientation=edit.orientation(exif);
                boolean sideways = orientation >= 5 && orientation <= 8;
                int imageWidth = sideways ? image.getHeight() : image.getWidth();
                int imageHeight = sideways ? image.getWidth() : image.getHeight();
                var box=layout.place(imageWidth,imageHeight);
                PDPage page=new PDPage(new PDRectangle(box.width(),box.height()));
                pdf.addPage(page);
                try (PDPageContentStream content = new PDPageContentStream(pdf, page)) {
                    if(layout.margin()>0 && layout.fit()==PhotoLayout.Fit.COVER) {
                        float m=layout.margin();
                        content.addRect(m,m,box.width()-2*m,box.height()-2*m);
                        content.clip();
                    }
                    content.drawImage(image,imagePlacement(orientation,box.x(),box.y(),box.imageWidth(),box.imageHeight()));
                }
                progress.accept(++index);
            }
            checkCanceled(canceled);
            pdf.save(output);
        }
        try (PDDocument pdf = PdfInput.open(output)) {
            if (pdf.getNumberOfPages() != images.size()) throw new IOException("Unexpected page count");
        }
    }

    static void toJpg(File input, List<Integer> pages, JpgOptions options, File output, BooleanSupplier canceled,
                      IntConsumer progress) throws IOException {
        try (ParcelFileDescriptor descriptor = ParcelFileDescriptor.open(input, ParcelFileDescriptor.MODE_READ_ONLY);
             PdfRenderer renderer = new PdfRenderer(descriptor);
             var stream = Files.newOutputStream(output.toPath());
             ZipOutputStream zip = pages.size() > 1 ? new ZipOutputStream(stream) : null) {
            int index = 0;
            for (int pageNumber : pages) {
                checkCanceled(canceled);
                try (PdfRenderer.Page page = renderer.openPage(pageNumber)) {
                    int[] size=options.dimensions(page.getWidth(),page.getHeight());
                    Bitmap bitmap=Bitmap.createBitmap(size[0],size[1],Bitmap.Config.ARGB_8888);
                    try {
                        bitmap.eraseColor(Color.WHITE);
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                        if (zip != null) zip.putNextEntry(new ZipEntry("page-" + (pageNumber + 1) + ".jpg"));
                        if (!bitmap.compress(Bitmap.CompressFormat.JPEG, options.quality(), zip == null ? stream : zip)) {
                            throw new IOException("JPEG encoding failed");
                        }
                        if (zip != null) zip.closeEntry();
                    } finally {
                        bitmap.recycle();
                    }
                }
                progress.accept(++index);
            }
        }
    }

    private static void checkCanceled(BooleanSupplier canceled) throws InterruptedIOException {
        if (canceled.getAsBoolean()) throw new InterruptedIOException("Conversion canceled");
    }

    static int compactCopy(File input,File output,BooleanSupplier canceled,IntConsumer progress) throws IOException {
        PdfInput.requireUnsigned(input);
        int count;
        try(var descriptor=ParcelFileDescriptor.open(input,ParcelFileDescriptor.MODE_READ_ONLY);
            var renderer=new PdfRenderer(descriptor);
            var pdf=new PDDocument(com.tom_roush.pdfbox.io.MemoryUsageSetting.setupTempFileOnly()
                    .setTempDir(output.getParentFile()))) {
            count=renderer.getPageCount();
            for(int index=0;index<count;index++) {
                checkCanceled(canceled);
                try(var source=renderer.openPage(index)) {
                    int w=source.getWidth(),h=source.getHeight();
                    float scale=Math.min(1.5f,1500f/Math.max(w,h));
                    Bitmap image=Bitmap.createBitmap(Math.max(1,Math.round(w*scale)),
                            Math.max(1,Math.round(h*scale)),Bitmap.Config.ARGB_8888);
                    try {
                        image.eraseColor(Color.WHITE);
                        source.render(image,null,null,PdfRenderer.Page.RENDER_MODE_FOR_PRINT);
                        checkCanceled(canceled);
                        var data=new java.io.ByteArrayOutputStream();
                        if(!image.compress(Bitmap.CompressFormat.JPEG,55,data)) throw new IOException();
                        checkCanceled(canceled);
                        var page=new PDPage(new PDRectangle(w,h));
                        pdf.addPage(page);
                        try(var content=new PDPageContentStream(pdf,page)) {
                            content.drawImage(JPEGFactory.createFromByteArray(pdf,data.toByteArray()),0,0,w,h);
                        }
                    } finally { image.recycle(); }
                }
                progress.accept(index+1);
            }
            checkCanceled(canceled);
            PdfCompression.save(pdf,output,canceled);
        }
        if(output.length()>=input.length()) return -1;
        try(var check=PdfInput.open(output)) {
            if(check.getNumberOfPages()!=count) throw new IOException();
        }
        return 0;
    }

    static void grayscale(File input, File output, BooleanSupplier canceled, IntConsumer progress) throws IOException {
        try (ParcelFileDescriptor descriptor = ParcelFileDescriptor.open(input, ParcelFileDescriptor.MODE_READ_ONLY);
             PdfRenderer renderer = new PdfRenderer(descriptor);
             PDDocument pdf = new PDDocument(com.tom_roush.pdfbox.io.MemoryUsageSetting.setupTempFileOnly()
                     .setTempDir(output.getParentFile()))) {
            for (int index = 0; index < renderer.getPageCount(); index++) {
                checkCanceled(canceled);
                try (PdfRenderer.Page source = renderer.openPage(index)) {
                    PDPage page = new PDPage(new PDRectangle(source.getWidth(), source.getHeight()));
                    pdf.addPage(page);
                    try (PDPageContentStream content = new PDPageContentStream(pdf, page)) {
                        drawGrayscalePage(pdf, content, source, canceled);
                    }
                }
                progress.accept(index + 1);
            }
            checkCanceled(canceled);
            pdf.save(output);
        }
    }

    private static void drawGrayscalePage(PDDocument pdf, PDPageContentStream content, PdfRenderer.Page page,
                                          BooleanSupplier canceled) throws IOException {
        int width = Math.max(1, Math.round(page.getWidth() * PRINT_SCALE));
        int height = Math.max(1, Math.round(page.getHeight() * PRINT_SCALE));
        float pointsX = (float) page.getWidth() / width;
        float pointsY = (float) page.getHeight() / height;
        for (int top = 0; top < height; top += TILE_EDGE) {
            for (int left = 0; left < width; left += TILE_EDGE) {
                checkCanceled(canceled);
                int w = Math.min(TILE_EDGE, width - left);
                int h = Math.min(TILE_EDGE, height - top);
                Bitmap tile = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                try {
                    tile.eraseColor(Color.WHITE);
                    Matrix transform = new Matrix();
                    transform.setScale(1 / pointsX, 1 / pointsY);
                    transform.postTranslate(-left, -top);
                    page.render(tile, null, transform, PdfRenderer.Page.RENDER_MODE_FOR_PRINT);
                    PDImageXObject image = grayscaleTile(pdf, tile);
                    content.drawImage(image, left * pointsX, (height - top - h) * pointsY,
                            w * pointsX, h * pointsY);
                } finally {
                    tile.recycle();
                }
            }
        }
    }

    private static PDImageXObject grayscaleTile(PDDocument pdf, Bitmap tile) throws IOException {
        int width = tile.getWidth();
        int height = tile.getHeight();
        int[] colors = new int[width];
        byte[] gray = new byte[width];
        var bytes = new java.io.ByteArrayOutputStream();
        try (var compressed = new java.util.zip.DeflaterOutputStream(bytes)) {
            for (int row = 0; row < height; row++) {
                tile.getPixels(colors, 0, width, 0, row, width, 1);
                for (int col = 0; col < width; col++) gray[col] = (byte) graySample(colors[col]);
                compressed.write(gray);
            }
        }
        return new PDImageXObject(pdf, new ByteArrayInputStream(bytes.toByteArray()),
                COSName.FLATE_DECODE, width, height, 8, PDDeviceGray.INSTANCE);
    }

    static int graySample(int argb) {
        return (2126 * ((argb >>> 16) & 255) + 7152 * ((argb >>> 8) & 255)
                + 722 * (argb & 255) + 5000) / 10000;
    }
}
