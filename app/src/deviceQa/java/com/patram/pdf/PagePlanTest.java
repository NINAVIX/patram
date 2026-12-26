package com.patram.pdf;

import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class PagePlanTest { @org.junit.BeforeClass public static void initPhone(){ com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().getTargetContext()); }
    @Test public void presetsUsePrintedPageNumbers() {
        assertEquals(List.of(0,2,4), PagePlan.parse(" Odd ",5,false,false).output());
        assertEquals(List.of(1,3), PagePlan.parse("even",5,false,false).output());
        assertEquals(List.of(2,1,0), PagePlan.parse("reverse",3,false,false).output());
        assertTrue(PagePlan.parse("all",3,true,false).output().isEmpty());
        assertThrows(IllegalArgumentException.class, () -> PdfPages.ranges("even",1));
    }

    @Test public void togglePreservesCustomOrder() {
        assertEquals("1-2,4-5", PagePlan.toggle("all",5,2));
        assertEquals("3,1-2", PagePlan.toggle("3,1",3,1));
        assertEquals("", PagePlan.toggle("1",1,0));
        assertEquals("2", PagePlan.toggle("",3,1));
    }

    @Test public void overlappingGroupsOnlyAllowedForSeparateFiles() {
        assertEquals(2, PagePlan.parse("1-3,3-4",4,false,true).groups().size());
        assertThrows(IllegalArgumentException.class, () -> PagePlan.parse("1-3,3-4",4,false,false));
    }

    @Test public void intervalBoundaries() {
        assertEquals("1-3,4-6,7", PagePlan.blocks(7,3));
        assertEquals("1,2,3", PagePlan.blocks(3,1));
        assertEquals("1-4", PagePlan.blocks(4,4));
        assertThrows(IllegalArgumentException.class, () -> PagePlan.blocks(4,0));
        assertThrows(IllegalArgumentException.class, () -> PagePlan.blocks(4,5));
    }
}

