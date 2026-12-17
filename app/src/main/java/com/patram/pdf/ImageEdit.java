package com.patram.pdf;

/** Crop fractions are relative to the displayed image, after EXIF and manual rotation. */
record ImageEdit(int turns,float left,float top,float right,float bottom) {
    static final ImageEdit ORIGINAL=new ImageEdit(0,0,0,1,1);
    ImageEdit {
        if (turns<0 || turns>3 || !(left>=0 && top>=0 && right<=1 && bottom<=1 && left<right && top<bottom))
            throw new IllegalArgumentException("Invalid image bounds");
    }
    boolean cropped() { return left!=0 || top!=0 || right!=1 || bottom!=1; }
    float[] bounds() { return new float[]{left,top,right,bottom}; }
    ImageEdit clockwise() { return new ImageEdit((turns+1)%4,1-bottom,left,1-top,right); }
    int orientation(int exif) {
        int result=exif<1 || exif>8 ? 1 : exif;
        int[] next={0,6,7,8,5,2,3,4,1};
        for (int i=0;i<turns;i++) result=next[result];
        return result;
    }
    int[] region(int exif,int width,int height) {
        float x=left,y=top,r=right,b=bottom;
        float[] raw=switch(orientation(exif)) {
            case 2 -> new float[]{1-r,y,1-x,b};
            case 3 -> new float[]{1-r,1-b,1-x,1-y};
            case 4 -> new float[]{x,1-b,r,1-y};
            case 5 -> new float[]{y,x,b,r};
            case 6 -> new float[]{y,1-r,b,1-x};
            case 7 -> new float[]{1-b,1-r,1-y,1-x};
            case 8 -> new float[]{1-b,x,1-y,r};
            default -> bounds();
        };
        int x0=Math.min(width-1,Math.round(width*raw[0])),y0=Math.min(height-1,Math.round(height*raw[1]));
        return new int[]{x0,y0,Math.max(x0+1,Math.round(width*raw[2])),Math.max(y0+1,Math.round(height*raw[3]))};
    }
    void save(Workspace w,int i) {
        w.put("draftPhoto"+i,turns+","+left+","+top+","+right+","+bottom);
    }
    static ImageEdit load(Workspace w,int i) {
        if (w==null || w.get("draftPhoto"+i).isEmpty()) return ORIGINAL;
        String[] parts=w.get("draftPhoto"+i).split(",");
        return new ImageEdit(Integer.parseInt(parts[0]),Float.parseFloat(parts[1]),Float.parseFloat(parts[2]),
                Float.parseFloat(parts[3]),Float.parseFloat(parts[4]));
    }
}
