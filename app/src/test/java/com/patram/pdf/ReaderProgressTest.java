package com.patram.pdf;

import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class ReaderProgressTest {
    @Test public void spreadFitsBothPages() {
        assertEquals(300, ReaderLayout.fitWidth(800,600,1,2,true),0);
        assertEquals(400, ReaderLayout.fitWidth(800,900,1,2,true),0);
        assertEquals(800, ReaderLayout.fitWidth(800,900,1,1,false),0);
    }

    @Test public void partialPagesAndGaps() {
        assertEquals(2.5, ReaderLayout.readThrough(2,100,200),0);
        assertEquals(3, ReaderLayout.readThrough(2,212,200),0);
        assertEquals(2, ReaderLayout.readThrough(2,-12,200),0);
    }

    @Test public void longDocumentDoesNotFinishEarly() {
        assertEquals(62.5,ReaderLayout.percentage(5,8),0);
        assertEquals(99.99,ReaderLayout.percentage(99999,100000),0);
        assertEquals(100,ReaderLayout.percentage(100000,100000),0);
        assertEquals(0,ReaderLayout.percentage(0,0),0);
    }
}
