package com.patram.pdf;

import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.PDPage;
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle;
import java.io.File;
import java.util.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class PageBoardTest {
    @Rule public TemporaryFolder temp=new TemporaryFolder();

    @Test public void mergeMovesWholeDocumentsAndRejectsInvalidPosition() {
        var board=new PageBoard(PageBoard.Mode.MERGE,4,"");
        board.move(0,3);
        board.move(1,0);
        assertEquals(List.of(2,1,3,0),board.order);
        assertThrows(IllegalArgumentException.class,()->board.move(1,4));
        assertEquals(4,board.count());
    }

    @Test public void splitAfterTapAndJoinOnSecondTap() {
        var board=new PageBoard(PageBoard.Mode.SPLIT,8,"1-8");
        board.toggle(4);
        board.toggle(1);
        board.toggle(7);
        assertEquals("1-2,3-5,6-8",board.range());
        assertEquals(3,board.count());
        board.toggle(1);
        assertEquals("1-5,6-8",board.range());
        assertEquals(board.range(),new PageBoard(PageBoard.Mode.SPLIT,8,board.range()).range());
        assertThrows(IllegalArgumentException.class,()->new PageBoard(PageBoard.Mode.SPLIT,8,"1,5-8"));
    }

    @Test public void organizingKeepsOriginalPageIdsAfterMovesAndOmissions() {
        var board=new PageBoard(PageBoard.Mode.ORGANIZE,5,"3,1,4-5");
        assertEquals("3,1,4-5",board.range());
        board.move(3,0);
        board.toggle(2);
        assertEquals("5,1,4",board.range());
        board.toggle(1);
        assertEquals(List.of(4,0,3,1),PagePlan.parse(board.range(),5,false,false).output());
    }

    @Test public void extractRespectsTapOrderAndRemovalKeepsOnePage() {
        var extract=new PageBoard(PageBoard.Mode.EXTRACT,5,"");
        assertFalse(extract.valid());
        extract.toggle(4);
        extract.toggle(1);
        extract.toggle(2);
        assertEquals(2,extract.rank(1));
        assertEquals("5,2-3",extract.range());
        extract.toggle(1);
        assertEquals("5,3",extract.range());
        var remove=new PageBoard(PageBoard.Mode.REMOVE,3,"");
        remove.toggle(2);
        remove.toggle(0);
        assertEquals(List.of(1),PagePlan.parse(remove.range(),3,true,false).output());
        remove.toggle(1);
        assertFalse(remove.valid());
    }

    @Test public void cropOverridesSurviveDraftAndLeaveUntouchedPagesUnchanged() throws Exception {
        File in=temp.newFile("source.pdf"),out=temp.newFile("out.pdf");
        try (var pdf=new PDDocument()) {
            for(int rotation:new int[]{0,90,180,270}) {
                var page=new PDPage(new PDRectangle(300,600));
                page.setRotation(rotation);
                pdf.addPage(page);
            }
            pdf.save(in);
        }
        var plan=new CropPlan();
        plan.separate=true;
        plan.set(0,new CropPlan.Crop(new float[]{0,0,.5f,.5f},0));
        plan.set(1,new CropPlan.Crop(new float[]{0,0,1,1},2));
        plan.set(3,new CropPlan.Crop(new float[]{0,0,1,1},1));
        var draft=new Workspace(temp.getRoot());
        plan.save(draft);
        var copy=CropPlan.restore(draft);
        var choices=copy.selected(List.of(0,1,2));
        assertEquals(Set.of(0,1),choices.keySet());
        PdfEdits.cropPages(in,choices,out,()->false,n->{});
        try(var pdf=PdfInput.open(out)) {
            assertEquals(4,pdf.getNumberOfPages());
            assertEquals(150,pdf.getPage(0).getCropBox().getWidth(),.001);
            assertEquals(300,pdf.getPage(0).getCropBox().getLowerLeftY(),.001);
            var rotated=pdf.getPage(1).getCropBox();
            assertEquals(4f/3,rotated.getHeight()/rotated.getWidth(),.001);
            assertEquals(600,pdf.getPage(2).getCropBox().getHeight(),.001);
            assertEquals(600,pdf.getPage(3).getCropBox().getHeight(),.001);
        }
    }

    @Test public void aspectPresetsFitPortraitAndLandscapePages() {
        for(int i=1;i<CropPlan.RATIOS.length;i++) for(float w:new float[]{300,900}) {
            float[] b=new CropPlan.Crop(new float[]{0,0,1,1},i).fit(w,600);
            assertTrue(b[0]>=0 && b[1]>=0 && b[2]<=1 && b[3]<=1);
            assertEquals(CropPlan.RATIOS[i],w*(b[2]-b[0])/(600*(b[3]-b[1])),.001);
        }
    }
}
