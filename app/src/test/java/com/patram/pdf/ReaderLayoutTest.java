package com.patram.pdf;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class ReaderLayoutTest {
    @Test public void oneMeasurementEvenForTenThousandPages() {
        for (int start : List.of(0, 8732, 9999)) {
            List<Integer> opened = new ArrayList<>();
            double[] ratios = ReaderLayout.initial(10000,start,index -> {
                opened.add(index);
                return 1.25;
            });
            assertEquals(List.of(start), opened);
            assertEquals(1.25, ratios[9999], 0);
        }
    }

    @Test public void clampsSavedPageAndRejectsInvalidDocuments() {
        ReaderLayout.initial(3,45,index -> { assertEquals(2,index); return 1; });
        assertThrows(IllegalArgumentException.class, () -> ReaderLayout.initial(0,0,i -> 1));
        assertThrows(IllegalArgumentException.class, () -> ReaderLayout.initial(1,0,i -> Double.NaN));
    }

    @Test public void mixedPageSizesKeepTheSameReadingPoint() {
        double[] ratios={1,1,1,1};
        double[] tops={12,124,236,348};
        // Reading halfway down page three. An earlier page is taller than predicted.
        double position=ReaderLayout.correct(tops,ratios,0,2,2,286,100);
        assertEquals(386,position,0);
        assertEquals(50,position-tops[2],0);
        // Current page turns out to be landscape. Keep the midpoint.
        position=ReaderLayout.correct(tops,ratios,2,.5,2,position,100);
        assertEquals(25,position-tops[2],0);
        assertArrayEquals(new double[]{12,224,336,398},tops,0);
        // Measuring the next page must not move the current page.
        assertEquals(position,ReaderLayout.correct(tops,ratios,3,2,2,position,100),0);
    }

    @Test public void correctionPreservesPageGapAndTopMargin() {
        double[] ratios={1,1};
        double[] tops={12,124};
        assertEquals(0,ReaderLayout.correct(tops,ratios,0,2,0,0,100),0);
        assertEquals(118,ReaderLayout.correct(tops,ratios,0,1,0,218,100),0);
    }
}
