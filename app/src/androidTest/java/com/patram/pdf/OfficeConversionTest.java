package com.patram.pdf;

import com.tom_roush.pdfbox.pdmodel.*;
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font;
import java.io.*;
import java.util.*;
import java.util.zip.ZipFile;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class OfficeConversionTest {
    @Rule public TemporaryFolder temp=new TemporaryFolder(
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().getTargetContext().getCacheDir());

    @Before public void init() {
        com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(
                androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().getTargetContext());
    }

    private void text(PDPageContentStream stream,String value,int x,int y,boolean bold) throws IOException {
        stream.beginText();
        stream.setFont(bold?PDType1Font.HELVETICA_BOLD:PDType1Font.HELVETICA,12);
        stream.newLineAtOffset(x,y);
        stream.showText(value);
        stream.endText();
    }

    @Test public void realPdfProducesEditableWordTableAndExcelColumns() throws Exception {
        File input=temp.newFile("table.pdf");
        try(var doc=new PDDocument()) {
            PDPage page=new PDPage();
            doc.addPage(page);
            try(var stream=new PDPageContentStream(doc,page)) {
                text(stream,"Sales & stock",40,740,true);
                text(stream,"ID",40,680,true);
                text(stream,"Name",200,680,true);
                text(stream,"Price",370,680,true);
                text(stream,"007",40,660,false);
                text(stream,"12.50",370,660,false);
                text(stream,"008",40,640,false);
                text(stream,"Rice",200,640,false);
                text(stream,"8",370,640,false);
            }
            doc.addPage(new PDPage());
            doc.save(input);
        }
        for(boolean excel: new boolean[]{true,false}) {
            File result=temp.newFile(excel?"table.xlsx":"table.docx");
            OfficeExports.convert(input,excel,result,()->false,n->{});
            try(ZipFile zip=new ZipFile(result)) {
                var entries=zip.entries();
                while(entries.hasMoreElements()) {
                    var entry=entries.nextElement();
                    try(var stream=zip.getInputStream(entry)) {
                        DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(stream);
                    }
                }
                String name=excel?"xl/worksheets/sheet1.xml":"word/document.xml";
                String xml;
                try (Scanner scanner=new Scanner(zip.getInputStream(zip.getEntry(name)),"UTF-8")) {
                    xml=scanner.useDelimiter("\\A").next();
                }
                assertTrue(xml,xml.contains("Sales &amp; stock"));
                if(excel) {
                    assertTrue(xml,xml.contains("r=\"C3\"><v>12.50</v>"));
                    assertFalse(xml.contains("r=\"B3\""));
                    assertNotNull(zip.getEntry("xl/worksheets/sheet2.xml"));
                } else {
                    assertTrue(xml,xml.contains("<w:tbl>"));
                    assertTrue(xml.contains("<w:b/>"));
                    assertTrue(xml.contains("w:type=\"page\""));
                }
            }
        }
    }
}
