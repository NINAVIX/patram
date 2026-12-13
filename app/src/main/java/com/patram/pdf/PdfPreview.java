package com.patram.pdf;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;
import java.io.File;
import java.io.IOException;

final class PdfPreview {
    private PdfPreview() {}

    static Bitmap render(File sourceFile) {
        return render(sourceFile, 0, 144, 192);
    }

    static Bitmap render(File file, int index, int width, int height) {
        return render(file,index,width,height,null);
    }

    static Bitmap render(File file, int index, int width, int height, int[] dimensions) {
        Bitmap bitmap = null;
        try (ParcelFileDescriptor descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
             PdfRenderer renderer = new PdfRenderer(descriptor);
             PdfRenderer.Page page = renderer.openPage(index)) {
            if (dimensions!=null) {
                dimensions[0]=page.getWidth();
                dimensions[1]=page.getHeight();
            }
            float scale = Math.min((float) width / page.getWidth(), (float) height / page.getHeight());
            bitmap = Bitmap.createBitmap(Math.max(1, Math.round(page.getWidth() * scale)),
                    Math.max(1, Math.round(page.getHeight() * scale)), Bitmap.Config.ARGB_8888);
            bitmap.eraseColor(Color.WHITE);
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
            return bitmap;
        } catch (IOException | RuntimeException | OutOfMemoryError failure) {
            if (bitmap != null) bitmap.recycle();
            return null;
        }
    }
}
