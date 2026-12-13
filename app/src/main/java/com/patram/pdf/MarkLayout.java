package com.patram.pdf;

import java.util.ArrayList;
import java.util.Arrays;

/** Coordinates in displayed PDF points, with a bottom-left origin. */
record MarkLayout(float x, float baseline, float size, float width) {
    static MarkLayout fit(float w, float h, float units, float ascent, float descent,
                          float cx, float cy, float requested) {
        float margin = Math.min(24, Math.min(w,h)/8);
        float size = Math.min(requested, Math.min((w-2*margin)/Math.max(units,1),h/3));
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
