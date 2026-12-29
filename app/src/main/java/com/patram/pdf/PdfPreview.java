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
        try (Session session=new Session(file)) {
            return session.render(index,width,height,dimensions);
        } catch (IOException | RuntimeException | OutOfMemoryError failure) {
            return null;
        }
    }

    /** Owned by one serial worker. Only the current page stays open during rendering. */
    static final class Session implements AutoCloseable {
        private final PdfRenderer renderer;
        final int count;

        Session(File source) throws IOException {
            var descriptor=ParcelFileDescriptor.open(source,ParcelFileDescriptor.MODE_READ_ONLY);
            try {
                renderer=new PdfRenderer(descriptor);
                count=renderer.getPageCount();
            } catch(RuntimeException | IOException | Error failure) {
                descriptor.close();
                throw failure;
            }
        }

        @Override public void close() { renderer.close(); }

        Bitmap render(int index,int width,int height,int[] dimensions) {
            return renderPage(renderer,index,width,height,dimensions);
        }
    }

    private static Bitmap renderPage(PdfRenderer renderer,int index,int width,int height,int[] dimensions) {
        Bitmap bitmap = null;
        try (PdfRenderer.Page page = renderer.openPage(index)) {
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
        } catch (RuntimeException | OutOfMemoryError failure) {
            if (bitmap != null) bitmap.recycle();
            return null;
        }
    }
}
