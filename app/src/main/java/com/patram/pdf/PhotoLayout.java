package com.patram.pdf;

/** All lengths are PDF points. A zero sheet size means match each oriented image. */
record PhotoLayout(float width, float height, float margin, Fit fit) {
    enum Fit { CONTAIN, COVER, STRETCH }
    record Placement(float width,float height,float x,float y,float imageWidth,float imageHeight) {}

    PhotoLayout {
        if (fit==null || !Float.isFinite(margin) || margin<0 ||
                !(width==0 && height==0 || width>2*margin && height>2*margin && width<=14400 && height<=14400))
            throw new IllegalArgumentException();
    }

    Placement place(int pixelsWide,int pixelsHigh) {
        if(pixelsWide<=0 || pixelsHigh<=0) throw new IllegalArgumentException();
        if(width==0) {
            float scale=842f/Math.max(pixelsWide,pixelsHigh);
            float w=Math.max(1,pixelsWide*scale),h=Math.max(1,pixelsHigh*scale);
            return new Placement(w+2*margin,h+2*margin,margin,margin,w,h);
        }
        float w=width-2*margin,h=height-2*margin;
        if(fit!=Fit.STRETCH) {
            float scale=fit==Fit.COVER? Math.max(w/pixelsWide,h/pixelsHigh)
                    : Math.min(w/pixelsWide,h/pixelsHigh);
            w=pixelsWide*scale;
            h=pixelsHigh*scale;
        }
        return new Placement(width,height,(width-w)/2,(height-h)/2,w,h);
    }
}
