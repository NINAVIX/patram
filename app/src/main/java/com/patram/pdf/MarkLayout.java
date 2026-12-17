package com.patram.pdf;

import java.util.ArrayList;
import java.util.Arrays;

/** Coordinates in displayed PDF points, with a bottom-left origin. */
record MarkLayout(float x, float baseline, float size, float width) {
    static MarkLayout fit(float w, float h, float units, float ascent, float descent,
                          float cx, float cy, float requested) {
        return fit(w,h,units,ascent,descent,cx,cy,requested,0);
    }

    // Center and scale the unrotated object so every rotated corner stays on the page.
    record Box(float x, float y, float scale) {}
    static Box contain(float w,float h,float cx,float cy,float width,float height,float degrees) {
        double radians = Math.toRadians(degrees);
        float c = (float)Math.abs(Math.cos(radians)), s = (float)Math.abs(Math.sin(radians));
        float rw = c*width+s*height, rh = s*width+c*height;
        float scale = Math.min(1f, Math.min(w/rw,h/rh));
        float dx = rw*scale/2, dy = rh*scale/2;
        return new Box(Math.max(dx,Math.min(w-dx,cx)),Math.max(dy,Math.min(h-dy,cy)),scale);
    }

    static MarkLayout fit(float w,float h,float units,float ascent,float descent,
                          float cx,float cy,float requested,float degrees) {
        float margin = Math.min(24, Math.min(w,h)/8);
        float size = Math.min(requested, Math.min((w-2*margin)/Math.max(units,1),h/3));
        if (degrees != 0) {
            Box box = contain(w,h,cx*w,(1-cy)*h,size*units,(ascent-descent)*size,degrees);
            size *= box.scale();
            return new MarkLayout(box.x()-size*units/2,box.y()-(ascent+descent)*size/2,size,size*units);
        }
        float width = size*units;
        float x = Math.max(0, Math.min(w-width, cx*w-width/2));
        float y = Math.max(-descent*size, Math.min(h-ascent*size,
                (1-cy)*h-(ascent+descent)*size/2));
        return new MarkLayout(x,y,size,width);
    }

    static final class History {
        private final ArrayList<float[]> states = new ArrayList<>();
        private int cursor = -1;

        void record(float[] current) {
            if (cursor >= 0 && Arrays.equals(states.get(cursor),current)) return;
            states.subList(cursor+1,states.size()).clear();
            states.add(current.clone());
            if (states.size()>51) states.remove(0);
            cursor=states.size()-1;
        }
        boolean canUndo() { return cursor>0; }
        boolean canRedo() { return cursor+1<states.size(); }
        void step(int direction,float[] current) {
            int target=cursor+direction;
            if (target<0 || target>=states.size()) return;
            cursor=target;
            System.arraycopy(states.get(cursor),0,current,0,current.length);
        }
    }
}
