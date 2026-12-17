package com.patram.pdf;

import com.tom_roush.pdfbox.pdmodel.*;

import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class EditorStressTest {
    @Rule public TemporaryFolder tmp=new TemporaryFolder();

    @Test public void gesturesSnapWithoutChangingPreciseAnglesOutsideThreshold() {
        assertEquals(45,OverlayGesture.snapAngle(43));
        assertEquals(-90,OverlayGesture.snapAngle(-93));
        assertEquals(40,OverlayGesture.snapAngle(40));
        assertEquals(180,OverlayGesture.snapAngle(178));
        float[] s={0,0,.2f,.1f,0};
        var g=new OverlayGesture(s,true);
        g.begin();
        g.move(.511f,.741f);
        assertEquals(.4f,s[0],.0001f);
        assertEquals(.7f,s[1],.0001f);
        g.move(.52f,.72f);
        assertEquals(.42f,s[0],.0001f);
    }

    @Test public void imageHistoryBoundedAfterRepeatedEdits() {
        var h=new MarkLayout.History();
        float[] state={0,0,1,1,0};
        for(int i=0;i<10000;i++) {
            state[4]=i%4;
            h.record(state);
            h.record(state);
        }
        int steps=0;
        while(h.canUndo()) { h.step(-1,state); steps++; }
        assertEquals(50,steps);
        assertTrue(h.canRedo());
        state[0]=.1f;
        h.record(state);
        assertFalse(h.canRedo());
    }

    @Test public void hundredThousandPagesMeasureOnlyTheAnchor() {
        int[] calls={0};
        double[] ratios=ReaderLayout.initial(100000,99990,i->{
            assertEquals(99990,i); calls[0]++; return 1.5;
        });
        assertEquals(1,calls[0]);
        double[] tops=new double[ratios.length];
        for(int i=0;i<tops.length;i++) tops[i]=1500d*i;
        double position=tops[99990]+20;
        double updated=ReaderLayout.correct(tops,ratios,0,2,99990,position,1000);
        assertEquals(position+500,updated,0);
        assertEquals(20,updated-tops[99990],0);
    }

    @Test public void gridUndoPreservesExtractionOrderAndGroupsDrag() {
        var grid=new PageBoard(PageBoard.Mode.EXTRACT,10,"5,2,8");
        grid.toggle(1);
        assertEquals("5,8",grid.range());
        grid.step(true);
        assertEquals("5,2,8",grid.range());
        grid.step(false);
        assertEquals("5,8",grid.range());
        var merge=new PageBoard(PageBoard.Mode.MERGE,10,"");
        merge.drag(0,1); merge.drag(1,3); merge.finishDrag();
        merge.step(true);
        assertFalse(merge.canUndo());
        assertEquals(0,(int)merge.order.get(0));
        merge.step(false);
        assertEquals(0,(int)merge.order.get(3));
    }

    @Test(timeout=90000) public void rotateLargeMixedSizeDocument() throws Exception {
        var input=tmp.newFile();
        var output=tmp.newFile();
        var memory=Runtime.getRuntime();
        long start=System.nanoTime();
        try(var pdf=new PDDocument()) {
            for(int i=0;i<3000;i++) {
                var page=new PDPage(new com.tom_roush.pdfbox.pdmodel.common.PDRectangle(600,700+i%300));
                page.setRotation(i%4*90);
                pdf.addPage(page);
            }
            pdf.save(input);
        }
        long before=memory.totalMemory()-memory.freeMemory();
        PdfBatch.rotate(input,output,90,()->false);
        long after=memory.totalMemory()-memory.freeMemory();
        try(var pdf=PdfInput.open(output)) {
            assertEquals(3000,pdf.getNumberOfPages());
            assertEquals(0,pdf.getPage(2999).getRotation());
            assertEquals(999,pdf.getPage(2999).getMediaBox().getHeight(),0);
        }
        System.out.printf("3000 pages: %d ms, JVM heap samples %d and %d MiB%n",
                (System.nanoTime()-start)/1000000,before>>20,after>>20);
    }
}
