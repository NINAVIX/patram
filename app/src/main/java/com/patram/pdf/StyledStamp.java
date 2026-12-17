package com.patram.pdf;

import com.tom_roush.pdfbox.pdmodel.*;
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory;
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState;
import com.tom_roush.pdfbox.util.Matrix;
import java.io.*;
import java.util.List;
import java.util.function.*;

final class StyledStamp {
    private StyledStamp() {}
    static void write(File input,List<Integer> pages,String text,MarkDesign style,float[] settings,
                      File output,BooleanSupplier canceled,IntConsumer progress) throws IOException {
        try (PDDocument pdf=PdfInput.open(input)) {
            PdfInput.requireUnsigned(pdf);
            var image=style.image()==null ? null : LosslessFactory.createFromImage(pdf,style.image());
            var metrics=style.numbering() ? null : style.measure(text);
            var shared=metrics!=null && metrics.shaped()!=null ? metrics.shaped().embed(pdf,settings[3]) : null;
            var alpha=new PDExtendedGraphicsState();
            alpha.setNonStrokingAlphaConstant(settings[3]);
            int offset=0;
            for(int index:pages) {
                if (canceled.getAsBoolean()) throw new InterruptedIOException();
                String label=style.label(text,offset,pages.size(),index);
                var m=metrics==null ? style.measure(label) : metrics;
                var form=metrics==null && m.shaped()!=null ? m.shaped().embed(pdf,settings[3]) : shared;
                var page=pdf.getPage(index);
                int angle=Math.floorMod(page.getRotation(),360);
                var crop=page.getCropBox();
                boolean side=angle==90 || angle==270;
                float w=side ? crop.getHeight():crop.getWidth(), h=side ? crop.getWidth():crop.getHeight();
                try (var content=new PDPageContentStream(pdf,page,PDPageContentStream.AppendMode.APPEND,true,true)) {
                    content.saveGraphicsState();
                    content.transform(PdfUtilities.signatureCoordinates(crop,angle));
                    if (form==null) content.setGraphicsStateParameters(alpha);
                    int rgb=style.color();
                    content.setNonStrokingColor(((rgb>>16)&255)/255f,((rgb>>8)&255)/255f,(rgb&255)/255f);
                    for (MarkLayout mark:style.layouts(w,h,m,settings)) {
                        float x=mark.x(), y=mark.baseline(), size=mark.size();
                        content.saveGraphicsState();
                        if (settings[4]!=0) content.transform(PdfMarks.rotation(settings[4],x+mark.width()/2,
                                y+(m.above()+m.below())*size/2));
                        if (image!=null) {
                            content.drawImage(image,x,y,mark.width(),size*m.above());
                        } else if (form!=null) {
                            float scale=m.shaped().scale(size);
                            content.transform(new Matrix(scale,0,0,scale,x,y+m.below()*size));
                            content.drawForm(form);
                        } else {
                            content.beginText();
                            content.setFont(style.font(),size);
                            content.newLineAtOffset(x,y);
                            content.showText(label);
                            content.endText();
                        }
                        content.restoreGraphicsState();
                    }
                    content.restoreGraphicsState();
                }
                progress.accept(++offset);
            }
            if (canceled.getAsBoolean()) throw new InterruptedIOException();
            pdf.save(output);
        }
    }
}
