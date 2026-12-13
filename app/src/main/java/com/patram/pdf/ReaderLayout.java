package com.patram.pdf;

import java.util.Arrays;
import java.util.function.IntToDoubleFunction;

final class ReaderLayout {
    private ReaderLayout() {}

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
