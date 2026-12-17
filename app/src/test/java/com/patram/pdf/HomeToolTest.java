package com.patram.pdf;

import org.junit.Test;
import java.util.List;
import static org.junit.Assert.*;
import static com.patram.pdf.HomeTool.*;

public class HomeToolTest {
    @Test public void pinsSurviveRemovedTools() {
        assertEquals(List.of(SIGN, MERGE), favorites("SIGN,OLD,SIGN,MERGE"));
        assertTrue(favorites("").isEmpty());
        assertEquals(List.of(VIEWER, MERGE, SPLIT, COMPRESS, CROP, SIGN, TEXT, IMAGES), favorites(null));
        assertEquals(8, favorites("VIEWER,MERGE,SPLIT,COMPRESS,CROP,SIGN,TEXT,IMAGES,WEB").size());
    }
    @Test public void frequentUsesStableOrderingAndExcludesUnused() {
        assertEquals(List.of(TEXT, VIEWER, MERGE), frequent(t -> t == TEXT ? 3 : t == VIEWER || t == MERGE ? 1 : 0));
        assertTrue(frequent(t -> 0).isEmpty());
        assertEquals(8, frequent(t -> 1).size());
    }
    @Test public void requirementsFollowSelection() {
        for (HomeTool t : values()) {
            boolean standalone = List.of(REPAIR, UNLOCK, IMAGES, WEB).contains(t);
            assertEquals(t.name, standalone, t.available(0));
            assertEquals(t.name, !List.of(MERGE, BATCH, COMPARE).contains(t), t.available(1));
            assertEquals(t.name, standalone || t == ZIP || t == MERGE || t == BATCH || t == COMPARE, t.available(2));
            assertEquals(t.name, standalone || t == ZIP || t == MERGE || t == BATCH, t.available(3));
        }
    }
}
