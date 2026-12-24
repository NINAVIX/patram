package com.patram.pdf;

import java.util.List;
import java.util.ArrayList;
import org.junit.Test;
import static org.junit.Assert.*;

public class ReaderNavigationTest {
    @Test public void offCenterZoomPreservesHorizontalAnchor() {
        float zoomed = ReaderLayout.zoomPan(0, 200, 320, 1, 2.5f);
        assertEquals(-180, zoomed, .001);
        assertEquals(0, ReaderLayout.zoomPan(zoomed, 200, 320, 2.5f, 1), .001);
        assertEquals(30, ReaderLayout.zoomPan(30, 200, 230, 2, 4), .001);
    }

    @Test public void restoredBookmarksAreSortedUniqueAndInBounds() {
        assertEquals(List.of(0, 2, 8),
                new ArrayList<>(ReaderLayout.bookmarks("8,2,2,-1,9,bad,0",9)));
        assertTrue(ReaderLayout.bookmarks("", 10).isEmpty());
    }

    @Test public void searchHandlesLineBreaksAndEquivalentUnicode() {
        assertEquals("café report", SearchText.normalize("  CAFE\u0301\n  Report "));
        assertEquals("मराठी भाषा", SearchText.normalize("मराठी\u00a0भाषा"));
        assertEquals("", SearchText.normalize("  \n "));
    }

    @Test public void zoomedJumpKeepsScreenGapAndClampsAtLastPage() {
        assertEquals(496,ReaderLayout.jumpPosition(500,12,3,900),.001);
        assertEquals(300,ReaderLayout.jumpPosition(500,12,3,300),.001);
        assertEquals(0,ReaderLayout.jumpPosition(12,12,1,900),.001);
    }

    @Test public void mixedSizeCorrectionAndResizePreserveTheAnchor() {
        double[] tops = {12,324,636};
        double[] ratios = {1,1,1};
        double pos=ReaderLayout.correct(tops,ratios,0,2,1,324+75,300);
        // Only the paper grows by 300. The 12 px gap stays fixed.
        assertEquals(324+300+75,pos,.001);
        assertEquals(324+300-6,ReaderLayout.jumpPosition(tops[1],12,2,2000),.001);
        assertEquals(1224+153,ReaderLayout.resizePosition(new double[]{12,1224,1836},1,.25,600,1,12),.001);
    }
}
