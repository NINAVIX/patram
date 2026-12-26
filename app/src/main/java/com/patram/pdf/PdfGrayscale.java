package com.patram.pdf;

import android.graphics.Bitmap;
import com.tom_roush.pdfbox.contentstream.PDContentStream;
import com.tom_roush.pdfbox.contentstream.operator.Operator;
import com.tom_roush.pdfbox.cos.*;
import com.tom_roush.pdfbox.pdfparser.PDFStreamParser;
import com.tom_roush.pdfbox.pdfwriter.ContentStreamWriter;
import com.tom_roush.pdfbox.pdmodel.*;
import com.tom_roush.pdfbox.pdmodel.common.PDStream;
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject;
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject;
import java.io.*;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;

/** Rewrite paint instructions without rendering the page or rebuilding its document tree. */
final class PdfGrayscale {
    static final class Unsupported extends IOException {}
    private final PDDocument document;
    private final BooleanSupplier canceled;
    private final Set<COSStream> converted = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Set<COSDictionary> visited = Collections.newSetFromMap(new IdentityHashMap<>());

    private PdfGrayscale(PDDocument document, BooleanSupplier canceled) {
        this.document = document;
        this.canceled = canceled;
    }

    static void write(File input, File output, BooleanSupplier canceled, IntConsumer progress) throws IOException {
        int count;
        try (PDDocument pdf = PdfInput.open(input)) {
            if (!pdf.getSignatureDictionaries().isEmpty()) throw new Unsupported();
            count = pdf.getNumberOfPages();
            PdfGrayscale job = new PdfGrayscale(pdf, canceled);
            int index = 0;
            for (PDPage page : pdf.getPages()) {
                job.check();
                if (page.hasContents()) page.setContents(job.rewrite(page));
                job.resources(page.getResources(), 0);
                for (var annotation : page.getAnnotations()) {
                    COSDictionary dict = annotation.getCOSObject();
                    for (String key : new String[]{"C","IC"}) job.annotationColor(dict,key);
                    if (dict.getDictionaryObject("MK") instanceof COSDictionary mk) {
                        job.annotationColor(mk,"BG");
                        job.annotationColor(mk,"BC");
                    }
                    job.appearances(dict.getDictionaryObject("AP"),0);
                }
                progress.accept(++index);
            }
            job.check();
            pdf.save(output);
        }
        try (PDDocument verify = PdfInput.open(output)) {
            if (count != verify.getNumberOfPages()) throw new IOException("Page count changed");
        }
    }

    private void check() throws InterruptedIOException {
        if (canceled.getAsBoolean()) throw new InterruptedIOException();
    }

    private static float component(Object operand) throws Unsupported {
        if (!(operand instanceof COSNumber n) || !Float.isFinite(n.floatValue())) throw new Unsupported();
        return Math.max(0, Math.min(1, n.floatValue()));
    }

    private static COSFloat gray(List<COSBase> values) throws Unsupported {
        if (values.size()==1) return new COSFloat(component(values.get(0)));
        if (values.size()!=3 && values.size()!=4) throw new Unsupported();
        float r=component(values.get(0)), g=component(values.get(1)), b=component(values.get(2));
        if (values.size()==4) {
            float white=1-component(values.get(3));
            r=(1-r)*white; g=(1-g)*white; b=(1-b)*white;
        }
        return new COSFloat(.2126f*r + .7152f*g + .0722f*b);
    }

    private void annotationColor(COSDictionary dict, String key) throws Unsupported {
        if (!(dict.getDictionaryObject(key) instanceof COSArray color) || color.size()<2) return;
        List<COSBase> parts = new ArrayList<>();
        for (int i=0;i<color.size();i++) parts.add(color.getObject(i));
        COSArray replacement = new COSArray();
        replacement.add(gray(parts));
        dict.setItem(COSName.getPDFName(key),replacement);
    }

    private PDStream rewrite(PDContentStream source) throws IOException {
        PDStream result = new PDStream(document);
        try (OutputStream stream = result.createOutputStream(COSName.FLATE_DECODE)) {
            ContentStreamWriter writer = new ContentStreamWriter(stream);
            PDFStreamParser parser = new PDFStreamParser(source);
            List<COSBase> operands = new ArrayList<>();
            Object token;
            while ((token=parser.parseNextToken())!=null) {
                check();
                if (!(token instanceof Operator op)) {
                    if (!(token instanceof COSBase value)) throw new Unsupported();
                    operands.add(value);
                    continue;
                }
                String code = op.getName();
                switch (code) {
                    case "BI", "ID", "sh" -> throw new Unsupported();
                    case "CS", "cs" -> {
                        if (operands.size()!=1 || !(operands.get(0) instanceof COSName name)) throw new Unsupported();
                        String space = name.getName();
                        if(source.getResources()!=null && source.getResources().getCOSObject()
                                .getDictionaryObject(COSName.COLORSPACE) instanceof COSDictionary spaces
                                && spaces.getDictionaryObject(name) instanceof COSName alias) space=alias.getName();
                        if (!space.equals("DeviceRGB") && !space.equals("DeviceGray") && !space.equals("DeviceCMYK"))
                            throw new Unsupported();
                        // Selecting a color space also resets the current paint.
                        writer.writeToken(COSInteger.ZERO);
                        writer.writeToken(Operator.getOperator(code.equals("CS") ? "G" : "g"));
                    }
                    case "rg","RG","k","K","sc","SC","scn","SCN" -> {
                        writer.writeToken(gray(operands));
                        writer.writeToken(Operator.getOperator(Character.isUpperCase(code.charAt(0)) ? "G" : "g"));
                    }
                    default -> {
                        for (COSBase operand : operands) writer.writeToken(operand);
                        writer.writeToken(op);
                    }
                }
                operands.clear();
            }
            if (!operands.isEmpty()) throw new Unsupported();
        }
        return result;
    }

    private void appearances(COSBase value, int depth) throws IOException {
        if (depth>32) throw new Unsupported();
        if (value instanceof COSStream stream) form(new PDFormXObject(stream),depth);
        else if (value instanceof COSDictionary states && visited.add(states))
            for (COSName name : states.keySet()) appearances(states.getDictionaryObject(name),depth+1);
    }

    private void resources(PDResources resources, int depth) throws IOException {
        if (resources==null || !visited.add(resources.getCOSObject())) return;
        if (depth>32) throw new Unsupported();
        for (COSName name : resources.getFontNames()) {
            if (resources.getCOSObject().getDictionaryObject("Font") instanceof COSDictionary fonts
                    && fonts.getDictionaryObject(name) instanceof COSDictionary font
                    && "Type3".equals(font.getNameAsString(COSName.SUBTYPE))) throw new Unsupported();
        }
        for (COSName name : resources.getXObjectNames()) {
            check();
            var x = resources.getXObject(name);
            if (x instanceof PDFormXObject form) form(form,depth+1);
            else if (x instanceof PDImageXObject image) image(image);
            else throw new Unsupported();
        }
    }

    private void form(PDFormXObject form,int depth) throws IOException {
        if (!converted.add(form.getCOSObject())) return;
        if (depth>32) throw new Unsupported();
        replace(form.getCOSObject(),rewrite(form));
        resources(form.getResources(),depth);
    }

    // Keep the same object so shared resources, transforms and soft masks survive.
    private void replace(COSStream target, PDStream encoded) throws IOException {
        target.removeItem(COSName.DECODE_PARMS);
        target.setItem(COSName.FILTER,COSName.FLATE_DECODE);
        try (InputStream in=encoded.getCOSObject().createRawInputStream();
             OutputStream out=target.createRawOutputStream()) {
            byte[] buf = new byte[32768];
            int n;
            while ((n=in.read(buf))!=-1) { check(); out.write(buf,0,n); }
        }
        encoded.getCOSObject().close();
    }

    private void image(PDImageXObject image) throws IOException {
        COSStream stream=image.getCOSObject();
        if (!converted.add(stream) || image.isStencil()) return;
        COSBase cs=stream.getDictionaryObject(COSName.COLORSPACE);
        if (COSName.DEVICEGRAY.equals(cs)) return;
        boolean cmyk=COSName.DEVICECMYK.equals(cs);
        if ((!cmyk && !COSName.DEVICERGB.equals(cs)) || image.getBitsPerComponent()!=8
                || image.getDecode()!=null || stream.containsKey(COSName.MASK)
                || stream.containsKey(COSName.getPDFName("SMaskInData"))) throw new Unsupported();
        int w=image.getWidth(), h=image.getHeight();
        if (w<=0 || h<=0 || w>100000 || (long)w*h>100_000_000L) throw new Unsupported();
        PDStream result = new PDStream(document);
        COSBase filter=stream.getDictionaryObject(COSName.FILTER);
        if (filter instanceof COSArray filters && filters.size()==1) filter=filters.getObject(0);
        try (OutputStream out=result.createOutputStream(COSName.FLATE_DECODE)) {
            byte[] row=new byte[w];
            if (filter==null || COSName.FLATE_DECODE.equals(filter)) {
                try (DataInputStream in=new DataInputStream(image.createInputStream())) {
                    int channels=cmyk?4:3;
                    byte[] rgb=new byte[w*channels];
                    for (int y=0;y<h;y++) {
                        check();
                        in.readFully(rgb);
                        for (int x=0,i=0;x<w;x++,i+=channels) {
                            int a=rgb[i]&255,b=rgb[i+1]&255,c=rgb[i+2]&255;
                            if(cmyk) {
                                int white=255-(rgb[i+3]&255);
                                a=((255-a)*white+127)/255;
                                b=((255-b)*white+127)/255;
                                c=((255-c)*white+127)/255;
                            }
                            row[x]=sample(a,b,c);
                        }
                        out.write(row);
                    }
                }
            } else if (!cmyk && COSName.DCT_DECODE.equals(filter) && (long)w*h<=DocumentLimits.IMAGE_PIXELS) {
                // Android PDFBox leaves DCT bytes compressed in createInputStream().
                Bitmap bitmap=image.getOpaqueImage();
                if (bitmap==null) throw new Unsupported();
                try {
                    if (bitmap.getWidth()!=w || bitmap.getHeight()!=h) throw new Unsupported();
                    int[] colors=new int[w];
                    for (int y=0;y<h;y++) {
                        check();
                        bitmap.getPixels(colors,0,w,0,y,w,1);
                        for (int x=0;x<w;x++) row[x]=sample((colors[x]>>>16)&255,(colors[x]>>>8)&255,colors[x]&255);
                        out.write(row);
                    }
                } finally { bitmap.recycle(); }
            } else throw new Unsupported();
        }
        replace(stream,result);
        stream.setItem(COSName.COLORSPACE,COSName.DEVICEGRAY);
    }

    private static byte sample(int r,int g,int b) {
        return (byte)((2126*r + 7152*g + 722*b + 5000)/10000);
    }
}

