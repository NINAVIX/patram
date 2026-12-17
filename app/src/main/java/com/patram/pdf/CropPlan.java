package com.patram.pdf;

import java.util.HashMap;
import java.util.Map;

/** One normalized crop or independent per-page crops, including the displayed aspect lock. */
final class CropPlan {
    static final float[] RATIOS={0,1,4f/3,3f/4,16f/9,9f/16,(float)Math.sqrt(2),1f/(float)Math.sqrt(2)};
    static final String[] LABELS={"","1:1","4:3","3:4","16:9","9:16","A4 ↔","A4 ↕"};
    record Crop(float[] bounds,int preset) {
        Crop {
            bounds=bounds.clone();
            if (preset<0 || preset>=RATIOS.length || bounds.length!=4) throw new IllegalArgumentException();
        }
        float[] fit(float width,float height) {
            if (preset==0) return bounds.clone();
            float ratio=RATIOS[preset]*height/width;
            float w=bounds[2]-bounds[0],h=bounds[3]-bounds[1];
            float cx=bounds[0]+w/2,cy=bounds[1]+h/2;
            w=Math.min(w,ratio*h);
            h=w/ratio;
            return new float[]{Math.max(0,cx-w/2),Math.max(0,cy-h/2),
                    Math.min(1,cx+w/2),Math.min(1,cy+h/2)};
        }
    }
    private static final Crop FULL=new Crop(new float[]{0,0,1,1},0);
    private Crop shared=new Crop(new float[]{.08f,.08f,.92f,.92f},0);
    private final Map<Integer,Crop> individual=new HashMap<>();
    boolean separate;
    Crop get(int page) { return separate ? individual.getOrDefault(page,FULL) : shared; }
    void set(int page,Crop crop) {
        if (!separate) shared=crop;
        else if (crop.preset()==0 && java.util.Arrays.equals(crop.bounds(),FULL.bounds())) individual.remove(page);
        else individual.put(page,crop);
    }
    void save(Workspace w) {
        w.put("cropSeparate",separate);
        w.floats(shared.bounds());
        w.put("cropPreset",shared.preset());
        for (var e:individual.entrySet()) {
            float[] b=e.getValue().bounds();
            w.put("cropPage."+e.getKey(),e.getValue().preset()+","+b[0]+","+b[1]+","+b[2]+","+b[3]);
        }
    }
    static CropPlan restore(Workspace w) {
        CropPlan plan=new CropPlan();
        if (w==null) return plan;
        plan.shared=new Crop(w.floats(),w.number("cropPreset",0));
        plan.separate=Boolean.parseBoolean(w.get("cropSeparate"));
        for (String key:w.state.keySet()) if (key.startsWith("cropPage.")) {
            String[] parts=w.get(key).split(",");
            if (parts.length!=5) throw new IllegalArgumentException();
            float[] b=new float[4];
            for(int i=0;i<4;i++) b[i]=Float.parseFloat(parts[i+1]);
            plan.individual.put(Integer.parseInt(key.substring(9)),new Crop(b,Integer.parseInt(parts[0])));
        }
        return plan;
    }
    Map<Integer,Crop> selected(Iterable<Integer> pages) {
        Map<Integer,Crop> result=new java.util.LinkedHashMap<>();
        for(int page:pages) if (!separate || individual.containsKey(page)) result.put(page,get(page));
        return result;
    }
}
