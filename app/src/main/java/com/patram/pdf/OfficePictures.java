package com.patram.pdf;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;
import com.tom_roush.pdfbox.contentstream.PDFStreamEngine;
import com.tom_roush.pdfbox.contentstream.operator.Operator;
import com.tom_roush.pdfbox.contentstream.operator.state.*;
import com.tom_roush.pdfbox.cos.*;
import com.tom_roush.pdfbox.pdmodel.PDPage;
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject;
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject;
import java.io.*;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.zip.*;

/** Locate painted image objects, then render only their visible page regions, including rotation and masks. */
final class OfficePictures extends PDFStreamEngine {
    record Box(float x,float y,float width,float height) {}
    private final List<Box> regions=new ArrayList<>();
    private final Set<COSDictionary> visiting=new HashSet<>();
    private final PDPage page;
    private final BooleanSupplier canceled;

    OfficePictures(PDPage page,BooleanSupplier canceled) {
        this.page=page;
        this.canceled=canceled;
        addOperator(new Concatenate());
        addOperator(new Save());
        addOperator(new Restore());
    }

    @Override protected void processOperator(Operator op,List<COSBase> args) throws IOException {
        if (canceled.getAsBoolean()) throw new InterruptedIOException();
        if ("Do".equals(op.getName()) && !args.isEmpty() && args.get(0) instanceof COSName name && getResources()!=null) {
            var object=getResources().getXObject(name);
            if (object instanceof PDFormXObject form && visiting.size()<32 && visiting.add(form.getCOSObject())) {
                try { showForm(form); } finally {visiting.remove(form.getCOSObject());}
            } else if (object instanceof PDImageXObject) locate();
        } else if ("BI".equals(op.getName())) locate();
        else super.processOperator(op,args);
    }

    private void locate() {
        var m=getGraphicsState().getCurrentTransformationMatrix();
        var crop=page.getCropBox();
        float w=crop.getWidth(),h=crop.getHeight();
        float left=Float.MAX_VALUE,top=Float.MAX_VALUE,right=0,bottom=0;
        int rotation=Math.floorMod(page.getRotation(),360);
        for(int i=0;i<4;i++) {
            float u=i%2,v=i/2;
            float x=m.getTranslateX()+u*m.getScaleX()+v*m.getShearX()-crop.getLowerLeftX();
            float y=m.getTranslateY()+u*m.getShearY()+v*m.getScaleY()-crop.getLowerLeftY();
            float a=switch(rotation) { case 90 -> y; case 180 -> w-x; case 270 -> h-y; default -> x; };
            float b=switch(rotation) { case 90 -> x; case 180 -> y; case 270 -> w-x; default -> h-y; };
            left=Math.min(left,a); right=Math.max(right,a); top=Math.min(top,b); bottom=Math.max(bottom,b);
        }
        left=Math.max(0,left); top=Math.max(0,top);
        right=Math.min(right,rotation%180==0?w:h); bottom=Math.min(bottom,rotation%180==0?h:w);
        if (right-left<2 || bottom-top<2) return;
        Box region=new Box(left,top,right-left,bottom-top);
        if (!regions.contains(region)) regions.add(region);
    }

    List<Box> find() throws IOException {
        processPage(page);
        regions.sort(Comparator.comparingDouble(Box::y));
        return regions;
    }

    static void embed(File input,int index,List<Box> regions,int previous,ZipOutputStream zip,
                      BooleanSupplier canceled) throws IOException {
        if (regions.isEmpty()) return;
        try (var fd=ParcelFileDescriptor.open(input,ParcelFileDescriptor.MODE_READ_ONLY);
             var renderer=new PdfRenderer(fd); var source=renderer.openPage(index)) {
            for (Box box:regions) {
                if (canceled.getAsBoolean()) throw new InterruptedIOException();
                float scale=(float)Math.min(2,Math.sqrt((double)DocumentLimits.PREVIEW_PIXELS/box.width()/box.height()));
                int width=Math.max(1,Math.round(box.width()*scale)),height=Math.max(1,Math.round(box.height()*scale));
                Bitmap bitmap=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);
                try {
                    bitmap.eraseColor(Color.WHITE);
                    Matrix transform=new Matrix();
                    transform.setScale(scale,scale);
                    transform.postTranslate(-box.x()*scale,-box.y()*scale);
                    source.render(bitmap,null,transform,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                    zip.putNextEntry(new ZipEntry("word/media/image"+(++previous)+".png"));
                    if (!bitmap.compress(Bitmap.CompressFormat.PNG,100,zip)) throw new IOException("Image encoding failed");
                    zip.closeEntry();
                } finally {bitmap.recycle();}
            }
        }
    }
}
