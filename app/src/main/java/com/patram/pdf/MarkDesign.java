package com.patram.pdf;

import android.graphics.Bitmap;
import android.graphics.Typeface;
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** A single layout model for placement previews and exported pages. */
record MarkDesign(int family,int face,int color,boolean repeat,Bitmap image,String pattern,int start,int margin) {
    static final int[] COLORS={0xff262626,0xff164bc6,0xffbc2538,0xff08704a,0xff7332ad,0xffffffff};
    static final String[] FAMILIES={"sans-serif","serif","monospace"};
    static final MarkDesign DEFAULT=new MarkDesign(0,0,COLORS[0],false,null,"",1,0);
    boolean numbering() { return !pattern.isEmpty(); }
    String label(String text,int offset,int count,int page) {
        return numbering() ? pattern.replace("{n}",Long.toString((long)start+offset))
                .replace("{total}",Integer.toString(count)).replace("{page}",Integer.toString(page+1)) : text;
    }
    Typeface typeface() { return Typeface.create(FAMILIES[family],face); }
    PDType1Font font() {
        return switch(family) {
            case 1 -> switch(face) {
                case 1 -> PDType1Font.TIMES_BOLD;
                case 2 -> PDType1Font.TIMES_ITALIC;
                case 3 -> PDType1Font.TIMES_BOLD_ITALIC;
                default -> PDType1Font.TIMES_ROMAN;
            };
            case 2 -> switch(face) {
                case 1 -> PDType1Font.COURIER_BOLD;
                case 2 -> PDType1Font.COURIER_OBLIQUE;
                case 3 -> PDType1Font.COURIER_BOLD_OBLIQUE;
                default -> PDType1Font.COURIER;
            };
            default -> switch(face) {
                case 1 -> PDType1Font.HELVETICA_BOLD;
                case 2 -> PDType1Font.HELVETICA_OBLIQUE;
                case 3 -> PDType1Font.HELVETICA_BOLD_OBLIQUE;
                default -> PDType1Font.HELVETICA;
            };
        };
    }

    record Metrics(float units,float above,float below,ShapedMark shaped) {}
    Metrics measure(String label) {
        if (image!=null) return new Metrics(3,3f*image.getHeight()/image.getWidth(),0,null);
        var font=font();
        try {
            return new Metrics(font.getStringWidth(label)/1000f,font.getFontDescriptor().getAscent()/1000f,
                    font.getFontDescriptor().getDescent()/1000f,null);
        } catch (IOException | IllegalArgumentException unavailable) {
            var line=new ShapedMark(label,this);
            return new Metrics(line.units(),line.ascent(),line.descent(),line);
        }
    }

    List<MarkLayout> layouts(float width,float height,Metrics metrics,float[] settings) {
        int cells=repeat ? 3 : 1;
        float inset=Math.min(margin,Math.min(width,height)/3);
        float w=(width-2*inset)/cells,h=(height-2*inset)/cells;
        float size=Math.min(settings[2],h/Math.max(.01f,metrics.above()-metrics.below()));
        float x=settings[0],y=settings[1];
        if (numbering()) {
            x=Math.max(0,Math.min(1,(x*width-inset)/w));
            y=Math.max(0,Math.min(1,(y*height-inset)/h));
        }
        if (repeat) {
            x=.5f+(x-.5f)*.8f;
            y=.5f+(y-.5f)*.8f;
        }
        var local=MarkLayout.fit(w,h,metrics.units(),metrics.above(),metrics.below(),x,y,size,settings[4]);
        var result=new ArrayList<MarkLayout>(cells*cells);
        for(int row=0;row<cells;row++) for(int col=0;col<cells;col++)
            result.add(new MarkLayout(inset+col*w+local.x(),inset+row*h+local.baseline(),local.size(),local.width()));
        return result;
    }
}
