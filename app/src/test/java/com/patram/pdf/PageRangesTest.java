package com.patram.pdf;

import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class PageRangesTest {
    @Test public void preservesGroupOrderAndConvertsOneBasedNumbers() {
        assertEquals(List.of(List.of(3),List.of(0,1,2)), PdfPages.ranges("4, 1 - 3",4));
    }

    @Test public void rejectsMalformedOrOutOfBoundsRanges() {
        for (String input : List.of("", "0","5","2-1","1-2-3","1,","-1","1,,3","2-5","x")) {
            assertThrows(input, IllegalArgumentException.class, () -> PdfPages.ranges(input,4));
        }
    }
}
