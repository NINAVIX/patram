package com.patram.pdf;

import java.util.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class ConversionToolsTest {
    @Rule public TemporaryFolder temp=new TemporaryFolder();

    @Test public void compareMarksOnlyChangedBlocks() {
        var diff=new PageDifference(25,20);
        int[] a=new int[25],b=new int[25];
        diff.row(3,a,b);
        assertTrue(diff.changed.isEmpty());
        b[24]=1;
        diff.row(13,a,b);
        assertEquals(1,diff.changed.cardinality());
        assertTrue(diff.changed.get(5));
    }

    @Test public void jpgResolutionAndBound() {
        assertArrayEquals(new int[]{2550,3300},new JpgOptions(300,100).dimensions(612,792));
        assertArrayEquals(new int[]{612,792},new JpgOptions(72,60).dimensions(612,792));
        int[] size=new JpgOptions(600,90).dimensions(612,792);
        assertTrue((long)size[0]*size[1]<=12_000_000);
        assertThrows(IllegalArgumentException.class,()->new JpgOptions(300,101));
    }

    @Test public void rotationPreservesSelectedPixelsWithMirroredExif() {
        var crop=new ImageEdit(0,.125f,.25f,.625f,.75f);
        for(int exif=1;exif<=8;exif++) {
            ImageEdit rotated=crop;
            for(int n=0;n<4;n++) {
                rotated=rotated.clockwise();
                assertArrayEquals(crop.region(exif,640,320),rotated.region(exif,640,320));
            }
            assertEquals(crop,rotated);
        }
        assertArrayEquals(new int[]{80,80,400,240},crop.region(1,640,320));
        assertArrayEquals(new int[]{160,120,480,280},crop.region(6,640,320));
    }

    @Test public void imageDraftKeepsEditsSeparate() {
        var w=new Workspace(temp.getRoot());
        var edit=new ImageEdit(2,.1f,.2f,.9f,.95f);
        edit.save(w,1);
        assertEquals(edit,ImageEdit.load(w,1));
        assertEquals(ImageEdit.ORIGINAL,ImageEdit.load(w,0));
    }

    private static OfficeLayout.Cell cell(float x,String text) {
        return new OfficeLayout.Cell(x,x+30,text,12,false,false);
    }
    @Test public void emptyCellsNumbersAndLiteralFormulaText() throws Exception {
        var blocks=OfficeLayout.blocks(List.of(
                new OfficeLayout.Row(20,List.of(cell(20,"Code"),cell(120,"Name"),cell(230,"Total"))),
                new OfficeLayout.Row(40,List.of(cell(20,"007"),cell(230,"12.5"))),
                new OfficeLayout.Row(60,List.of(cell(20,"=2+2"),cell(120,"A & B"),cell(230,"-2")))));
        String sheet=OfficeExports.worksheet(blocks);
        assertTrue(sheet.contains("r=\"C2\"><v>12.5</v>"));
        assertFalse(sheet.contains("r=\"B2\""));
        assertTrue(sheet.contains(">007</t>"));
        assertTrue(sheet.contains(">=2+2</t>"));
        assertFalse(sheet.contains("<f>"));
        assertTrue(sheet.contains("A &amp; B"));
        assertEquals("XFD",OfficeExports.column(16383));
        assertTrue(OfficeExports.wordBlock(blocks.get(0),1).contains("<w:tc><w:p/></w:tc>"));
    }

    @Test public void differentMissingColumnsAcrossRows() {
        var block=OfficeLayout.blocks(List.of(
                new OfficeLayout.Row(20,List.of(cell(20,"A"),cell(230,"C"))),
                new OfficeLayout.Row(40,List.of(cell(120,"B"),cell(230,"C"))))).get(0);
        assertEquals(List.of(20f,120f,230f),block.columns());
        assertNull(block.aligned(block.rows().get(0)).get(1));
        assertNull(block.aligned(block.rows().get(1)).get(0));
    }
}
