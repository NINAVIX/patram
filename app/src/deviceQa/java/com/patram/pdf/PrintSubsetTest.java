package com.patram.pdf;

import com.tom_roush.pdfbox.pdmodel.*;
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle;
import java.util.List;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class PrintSubsetTest { @org.junit.BeforeClass public static void initPhone(){ com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().getTargetContext()); }
    @Rule public TemporaryFolder files=new TemporaryFolder(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().getTargetContext().getCacheDir());
    @Test public void nonConsecutivePrintPreservesSizesRotationAndSource() throws Exception {
        var input=files.newFile();
        var output=files.newFile();
        try(var doc=new PDDocument()) {
            for(int i=0;i<4;i++) {
                var page=new PDPage(new PDRectangle(200+i,500));
                page.setRotation(90*i);
                doc.addPage(page);
            }
            doc.save(input);
        }
        PdfPages.printSubset(input,List.of(1,3),output);
        try(var pdf=PdfInput.open(output);var source=PdfInput.open(input)) {
            assertEquals(4,source.getNumberOfPages());
            assertEquals(2,pdf.getNumberOfPages());
            assertEquals(201,pdf.getPage(0).getMediaBox().getWidth(),0);
            assertEquals(270,pdf.getPage(1).getRotation());
        }
    }
}

