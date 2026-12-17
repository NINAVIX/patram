package com.patram.pdf;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import java.util.BitSet;

/** Compare raster previews in small blocks. Leave the original bitmaps available for toggling. */
final class PageDifference {
    static final int BLOCK=12;
    final int width,height,columns;
    final BitSet changed=new BitSet();
    PageDifference(int w,int h) {
        width=w; height=h; columns=(width+BLOCK-1)/BLOCK;
    }
    void row(int y,int[] a,int[] b) {
        for (int x=0;x<width;x++) if (a[x]!=b[x]) changed.set(y/BLOCK*columns+x/BLOCK);
    }
    static PageDifference between(Bitmap a,Bitmap b) {
        var result=new PageDifference(Math.max(a.getWidth(),b.getWidth()),Math.max(a.getHeight(),b.getHeight()));
        int[] left=new int[result.width],right=new int[result.width];
        for (int y=0;y<result.height;y++) {
            read(a,y,left);
            read(b,y,right);
            result.row(y,left,right);
        }
        return result;
    }
    private static void read(Bitmap image,int y,int[] row) {
        java.util.Arrays.fill(row,0);
        if (y<image.getHeight()) image.getPixels(row,0,row.length,0,y,image.getWidth(),1);
    }
    Bitmap highlighted(Bitmap original,boolean first) {
        Bitmap copy=original.copy(Bitmap.Config.ARGB_8888,true);
        Canvas canvas=new Canvas(copy);
        Paint paint=new Paint();
        paint.setColor(first?0x65ff4b57:0x6700cd88);
        for(int i=changed.nextSetBit(0);i>=0;i=changed.nextSetBit(i+1)) {
            int x=i%columns*BLOCK,y=i/columns*BLOCK;
            canvas.drawRect(x,y,x+BLOCK,y+BLOCK,paint);
        }
        return copy;
    }
}
