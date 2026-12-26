package com.patram.pdf;

import com.tom_roush.pdfbox.pdmodel.*;
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.*;
import java.io.*;
import java.nio.file.Files;
import java.util.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class MarksAndBookmarksTest { @org.junit.BeforeClass public static void initPhone(){ com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().getTargetContext()); }
    @Rule public TemporaryFolder tmp=new TemporaryFolder(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().getTargetContext().getCacheDir());
    File input,output;
    @Before public void setup() throws Exception {
        input=tmp.newFile("source.pdf");
        output=tmp.newFile("result.pdf");
        try (var doc=new PDDocument()) {
            for(int i=0;i<3;i++) {
                PDPage page=new PDPage();
                page.setRotation(i*90);
                doc.addPage(page);
            }
            doc.save(input);
        }
    }

    @Test public void pinchAndTwistPreserveCenterAndRatio() {
        float[] p={.4f,.4f,.2f,.1f,0};
        var g=new OverlayGesture(p,true);
        g.begin(); g.pair(); g.twist(60,0,12); g.twist(0,120,12);
        assertArrayEquals(new float[]{.3f,.35f,.4f,.2f,90},p,.0001f);
        g.cancel(0);
        assertArrayEquals(new float[]{.4f,.4f,.2f,.1f,0},p,.0001f);
    }

    @Test public void textPinchClampsAndUndoRestoresScale() {
        float[] p={.5f,.6f,20,.75f,0};
        var g=new OverlayGesture(p,false);
        var history=new MarkLayout.History();
        history.record(p);
        g.begin(); g.pair(); g.twist(80,0,12); g.twist(160,0,12);
        history.record(p);
        assertEquals(40,p[2],0);
        history.step(-1,p);
        assertEquals(20,p[2],0);
        history.step(1,p);
        assertEquals(40,p[2],0);
        g.begin();g.pair();g.twist(30,0,12);g.twist(600,0,12);
        assertEquals(120,p[2],0);
        assertEquals(.75f,p[3],0);
    }

    @Test public void formatAndMarginOnRotatedSubset() throws Exception {
        var style=new MarkDesign(1,3,0xffbc2538,false,null,"{page} - {n} of {total}",7,30);
        float[] p={0,1,14,1,0};
        var m=style.measure("2 - 7 of 2");
        var box=style.layouts(600,800,m,p).get(0);
        assertEquals(30,box.x(),.01);
        assertEquals(30,box.baseline()+m.below()*box.size(),.01);
        StyledStamp.write(input,List.of(1,2),"",style,p,output,()->false,n->{});
        try(var pdf=PdfInput.open(output)) {
            assertFalse(pdf.getPage(0).hasContents());
            assertTrue(contents(pdf.getPage(1)).contains("2 - 7 of 2"));
            assertTrue(contents(pdf.getPage(2)).contains("3 - 8 of 2"));
            var res=pdf.getPage(1).getResources();
            assertEquals("Times-BoldItalic",res.getFont(res.getFontNames().iterator().next()).getName());
        }
    }

    private String contents(PDPage page) throws Exception {
        try(var stream=page.getContents();var buffer=new ByteArrayOutputStream()) {
            byte[] bytes=new byte[4096];
            for(int n;(n=stream.read(bytes))!=-1;) buffer.write(bytes,0,n);
            return buffer.toString("ISO-8859-1");
        }
    }

    @Test public void repeatedTextIsSelectableAndOriginalUnchanged() throws Exception {
        byte[] before=Files.readAllBytes(input.toPath());
        var style=new MarkDesign(2,1,0xff164bc6,true,null,"",1,0);
        StyledStamp.write(input,List.of(0),"DRAFT",style,new float[]{.5f,.5f,24,.25f,-30},output,()->false,n->{});
        try(var pdf=PdfInput.open(output)) {
            String ops=contents(pdf.getPage(0));
            assertEquals(9,ops.split("DRAFT",-1).length-1);
            assertTrue(ops.contains(" rg"));
            assertFalse(pdf.getPage(1).hasContents());
        }
        assertArrayEquals(before,Files.readAllBytes(input.toPath()));
    }

    @Test public void renameMoveDeleteAndKeepChildren() throws Exception {
        var first=new PdfBookmarks.Entry(-1,"One",0);
        first.children.add(new PdfBookmarks.Entry(-1,"Nested",1));
        var second=new PdfBookmarks.Entry(-1,"Two",2);
        var third=new PdfBookmarks.Entry(-1,"Delete",1);
        File middle=tmp.newFile("middle.pdf");
        PdfBookmarks.write(input,List.of(first,second,third),middle);
        var entries=PdfBookmarks.load(middle);
        entries.remove(2);
        PdfBookmarks.move(entries,1,0);
        entries.get(1).title="Renamed";
        entries.get(0).page=1;
        PdfBookmarks.write(middle,entries,output);
        var reopened=PdfBookmarks.load(output);
        assertEquals(2,reopened.size());
        assertEquals("Two",reopened.get(0).title);
        assertEquals(1,reopened.get(0).page);
        assertEquals("Renamed",reopened.get(1).title);
        assertEquals(0,reopened.get(1).page);
        assertEquals("Nested",reopened.get(1).children.get(0).title);
        assertEquals(1,reopened.get(1).children.get(0).page);
        assertTrue(PdfBookmarks.load(input).isEmpty());
    }
}

