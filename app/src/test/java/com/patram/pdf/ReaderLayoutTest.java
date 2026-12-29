package com.patram.pdf;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class ReaderLayoutTest {
    @Test public void turnsRespectBothSidesOfEverySpread() {
        for(int count=1;count<=19;count++) for(int page=0;page<count;page++) {
            int first=page/2*2;
            assertEquals(first==0?-1:first-2,ReaderLayout.adjacent(page,2,-1,count));
            assertEquals(first+2>=count?-1:first+2,ReaderLayout.adjacent(page,2,1,count));
            for(int mode : new int[]{0,1}) {
                assertEquals(page-1,ReaderLayout.adjacent(page,mode,-1,count));
                assertEquals(page+1==count?-1:page+1,ReaderLayout.adjacent(page,mode,1,count));
            }
        }
    }

    @Test public void progressRequiresReachingBottomAndRightOfFinalPage() {
        assertEquals(7.5,ReaderLayout.pageProgress(7,100,100,100,200),0);
        assertEquals(7.25,ReaderLayout.pageProgress(7,25,220,100,200),0);
        assertEquals(8,ReaderLayout.pageProgress(7,130,220,100,200),0);
        assertEquals(6,ReaderLayout.pageProgress(6,-1,150,100,200),0);
    }

    @Test public void panScalesWithSpreadAndRejectsBadCoordinates() {
        assertEquals(-120,ReaderLayout.restorePan(-.2f,600),.001);
        assertEquals(240,ReaderLayout.restorePan(.2f,1200),.001);
        assertEquals(0,ReaderLayout.restorePan(Float.NaN,800),0);
        assertEquals(400,ReaderLayout.restorePan(5,800),0);
    }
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

    @Test public void landscapeJumpAndScrollFollowTopEdge() {
        double[] tops = {12,213,414,615,816,1017};
        assertEquals(2, ReaderLayout.current(tops,402,582,12,2));
        assertEquals(2, ReaderLayout.current(tops,402,582,12,-1));
        assertEquals(5, ReaderLayout.current(tops,582,582,12,-1));
        assertEquals(4, ReaderLayout.current(tops,582,582,12,4));
        assertEquals(0, ReaderLayout.current(tops,0,0,12,-1));
    }

    @Test public void allShortPagesFitCache() {
        double[] tops = new double[30];
        for (int i=0;i<tops.length;i++) tops[i]=12+i*59;
        var visible=ReaderLayout.visible(tops,0,636);
        assertEquals(11,visible.size());
        assertEquals(Integer.valueOf(10),visible.get(10));
        int budget=4<<20;
        assertTrue(ReaderLayout.pixelBudget(budget,visible.size())*4L*(visible.size()+1)<=budget);
        assertTrue(ReaderLayout.visible(new double[0],0,100).isEmpty());
    }
}
