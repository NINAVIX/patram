package com.patram.pdf;

record JpgOptions(int dpi,int quality) {
    static final int[] DPI={72,150,200,300,600};
    static final int[] QUALITY={60,75,85,95,100};
    JpgOptions {
        if (dpi<72 || dpi>600 || quality<1 || quality>100) throw new IllegalArgumentException();
    }
    int[] dimensions(int width,int height) {
        double scale=Math.min(dpi/72d,Math.sqrt(12_000_000d/width/height));
        scale=Math.min(scale,65535d/Math.max(width,height));
        return new int[]{Math.max(1,(int)(width*scale)),Math.max(1,(int)(height*scale))};
    }
}
