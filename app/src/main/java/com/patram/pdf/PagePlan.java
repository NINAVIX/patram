package com.patram.pdf;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.StringJoiner;

/** Page numbers in the UI are one-based. The PDF engine uses zero-based indices. */
record PagePlan(List<List<Integer>> groups, List<Integer> output, Set<Integer> selected) {
    static PagePlan parse(String value, int count, boolean remove, boolean zip) {
        List<List<Integer>> groups = PdfPages.ranges(value, count);
        List<Integer> order = new ArrayList<>();
        Set<Integer> selected = new HashSet<>();
        for (var group : groups) {
            for (int index : group) {
                if (!selected.add(index) && !zip)
                    throw new IllegalArgumentException("List each page only once.");
                order.add(index);
            }
        }
        if (remove) {
            order.clear();
            for (int i = 0; i < count; i++) if (!selected.contains(i)) order.add(i);
        }
        return new PagePlan(groups, order, selected);
    }

    static String blocks(int count, int size) {
        if (size < 1 || size > count) throw new IllegalArgumentException();
        StringJoiner result = new StringJoiner(",");
        for (long first = 1; first <= count; first += size) {
            long end = Math.min(first + size - 1, count);
            result.add(first == end ? Long.toString(first) : first + "-" + end);
        }
        return result.toString();
    }

    static String toggle(String value, int count, int index) {
        if (value.trim().isEmpty()) return Integer.toString(index + 1);
        List<Integer> pages = parse(value, count, false, false).output();
        if (!pages.remove(Integer.valueOf(index))) pages.add(index);
        StringJoiner result = new StringJoiner(",");
        for (int i = 0; i < pages.size(); i++) {
            int start = pages.get(i);
            while (i + 1 < pages.size() && pages.get(i + 1) == pages.get(i) + 1) i++;
            int end = pages.get(i);
            result.add(start == end ? Integer.toString(start + 1) : (start + 1) + "-" + (end + 1));
        }
        return result.toString();
    }
}
