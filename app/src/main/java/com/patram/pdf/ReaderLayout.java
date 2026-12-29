package com.patram.pdf;

import java.util.Arrays;
import java.util.function.IntToDoubleFunction;

final class ReaderLayout {
    private ReaderLayout() {}

    static int adjacent(int page,int columns,int direction,int count) {
        int step=columns==2 ? 2 : 1;
        int target=page-page%step+direction*step;
        return target>=0 && target<count ? target : -1;
    }

    // A page is complete only when both its right and bottom edges have been reached.
    static double pageProgress(int index,float across,float down,float width,float height) {
        return Math.min(readThrough(index,across,width),readThrough(index,down,height));
    }

    static float restorePan(float fraction,float extent) {
        return Float.isFinite(fraction) ? Math.max(-.5f,Math.min(.5f,fraction))*extent : 0;
    }

    static float fitWidth(float width,float height,double left,double right,boolean pair) {
        return (float)Math.max(1,Math.min(width/(pair?2:1),height/Math.max(left,right)));
    }

    static double readThrough(int page,double offset,double height) {
        return page+Math.max(0,Math.min(1,offset/Math.max(1,height)));
    }

    static double percentage(double read,int count) {
        if (count<=0 || read<=0) return 0;
        if (read>=count) return 100;
        return Math.min(99.99,Math.round(read*10000/count)/100.0);
    }

    static int pageAt(double[] tops, double offset) {
        int index = Arrays.binarySearch(tops, offset);
        return Math.max(0, Math.min(tops.length - 1, index >= 0 ? index : -index - 2));
    }

    static double jumpPosition(double top, double gap, float zoom, double maxScroll) {
        return Math.max(0,Math.min(maxScroll, top-gap/zoom));
    }

    static double resizePosition(double[] tops, int anchor, double offset, double width,
                                 double ratio, double gap) {
        return tops[anchor] + offset * (width * ratio + gap);
    }

    static int current(double[] tops, double position, double end, double gap, int requested) {
        if (requested >= 0 && requested < tops.length) return requested;
        if (position <= 0) return 0;
        if (position >= end - 0.5) return tops.length - 1;
        return pageAt(tops, position + gap);
    }

    static java.util.List<Integer> visible(double[] tops, double position, double bottom) {
        var result = new java.util.ArrayList<Integer>();
        for (int i = pageAt(tops, position); i < tops.length && tops[i] < bottom; i++) result.add(i);
        return result;
    }

    static int pixelBudget(int bytes, int count) {
        // Reserve space for a page in transit and never exceed the single-page limit.
        return Math.max(1, Math.min(DocumentLimits.PREVIEW_PIXELS, bytes / 4 / Math.max(2, count + 1)));
    }

    static float zoomPan(float pan, float center, float focus, float before, float after) {
        return focus - center - (focus - center - pan) * after / before;
    }

    static java.util.SortedSet<Integer> bookmarks(String saved, int count) {
        var result = new java.util.TreeSet<Integer>();
        for (String entry : saved.split(",")) {
            try {
                int index = Integer.parseInt(entry);
                if (index >= 0 && index < count) result.add(index);
            } catch (NumberFormatException ignored) { }
        }
        return result;
    }

    // Use the first visible page as the estimate, including when resuming far into a book.
    static double[] initial(int count, int start, IntToDoubleFunction measure) {
        if (count <= 0) throw new IllegalArgumentException("Empty PDF");
        double ratio = measure.applyAsDouble(Math.max(0,Math.min(count-1,start)));
        if (!Double.isFinite(ratio) || ratio <= 0) throw new IllegalArgumentException("Invalid page");
        double[] ratios = new double[count];
        Arrays.fill(ratios,ratio);
        return ratios;
    }

    // Keep the same point on screen when a mixed-size page replaces its estimate.
    static double correct(double[] tops, double[] ratios, int index, double measured,
                          int anchor, double position, double width) {
        double delta = (measured - ratios[index]) * width;
        if (index < anchor) position += delta;
        else if (index == anchor && position > tops[index]) {
            double offset = position - tops[index];
            double height = ratios[index]*width;
            position += delta * Math.min(1, offset/height);
        }
        ratios[index] = measured;
        for (int i=index+1;i<tops.length;i++) tops[i] += delta;
        return position;
    }
}
