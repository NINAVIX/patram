package com.patram.pdf;

import com.tom_roush.pdfbox.pdmodel.*;
import com.tom_roush.pdfbox.pdmodel.interactive.form.*;
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject;
import com.tom_roush.pdfbox.cos.COSName;
import java.io.*;
import java.util.*;
import java.nio.file.Files;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class ToolsSixToTenTest { @org.junit.BeforeClass public static void initPhone(){ com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().getTargetContext()); }
    @Rule public TemporaryFolder tmp = new TemporaryFolder(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().getTargetContext().getCacheDir());
    private File source, output;
    @Before public void setup() throws Exception {
        source=tmp.newFile("input.pdf");
        output=tmp.newFile("output.tmp");
        try (PDDocument doc=new PDDocument()) {
            doc.addPage(new PDPage());
            doc.addPage(new PDPage());
            doc.save(source);
        }
    }

    @Test public void editTwoFieldsInOneCopy() throws Exception {
        try (PDDocument doc=new PDDocument()) {
            doc.addPage(new PDPage());
            PDAcroForm form=new PDAcroForm(doc);
            doc.getDocumentCatalog().setAcroForm(form);
            form.setNeedAppearances(true);
            for (String name:List.of("City","Country","Other")) {
                var field=new PDTextField(form);
                field.setPartialName(name);
                field.getCOSObject().setString(COSName.V,"old");
                form.getFields().add(field);
            }
            doc.save(source);
        }
        var updates=List.of(new PdfEdits.Field("City","Pune",false),new PdfEdits.Field("Country","India",false));
        var progress=new ArrayList<Integer>();
        PdfEdits.fill(source,updates,output,()->false,progress::add);
        assertEquals(List.of(1,2),progress);
        assertTrue(PdfEdits.fields(output).containsAll(updates));
        assertEquals("old",PdfEdits.fields(output).get(2).value());
        assertEquals("old",PdfEdits.fields(source).get(0).value());
    }

    @Test public void skipOversizedImageBeforeDecoding() throws Exception {
        try (PDDocument doc=new PDDocument()) {
            var page=new PDPage();
            doc.addPage(page);
            var res=new PDResources();
            page.setResources(res);
            var image=new PDImageXObject(doc);
            image.setWidth(4100);
            image.setHeight(4000);
            res.add(image);
            doc.save(source);
        }
        var report=PdfUtilities.extractImages(source,output,()->false);
        assertEquals(0,report.exported);
        assertEquals(1,report.oversized);
        assertEquals(1,report.skipped());
    }

    @Test public void noEmptyTextFile() throws Exception {
        assertFalse(PdfUtilities.hasVisibleText(" \n\u00a0\u200b\ufeff"));
        assertTrue(PdfUtilities.hasVisibleText("प"));
        assertThrows(OfficeExports.NoSelectableText.class,
                ()->PdfUtilities.write(source,HomeTool.EXPORTTEXT,"","",output));
        assertEquals(0,output.length());
    }

    @Test public void rebuildReopensAndChecksContent() throws Exception {
        try (PDDocument doc=new PDDocument()) {
            PDPage page=new PDPage();
            page.setRotation(90);
            doc.addPage(page);
            try (var stream=new PDPageContentStream(doc,page)) {
                stream.addRect(5,6,10,15);
                stream.fill();
            }
            doc.addPage(new PDPage());
            doc.save(source);
        }
        byte[] before=Files.readAllBytes(source.toPath());
        assertEquals(2,PdfRepair.rebuild(source,output,()->false));
        assertArrayEquals(before,Files.readAllBytes(source.toPath()));
        assertEquals(2,PdfInput.pageCount(output));
    }

    @Test public void rebuildWithMissingEndMarker() throws Exception {
        byte[] pdf=Files.readAllBytes(source.toPath());
        String content=new String(pdf,java.nio.charset.StandardCharsets.ISO_8859_1);
        int end=content.lastIndexOf("%%EOF");
        assertTrue(end>0);
        Files.write(source.toPath(),Arrays.copyOf(pdf,end));
        assertEquals(2,PdfRepair.rebuild(source,output,()->false));
        assertEquals(2,PdfInput.pageCount(output));
    }

    @Test public void cleanupSkipsUnrelatedFilesAndRemovesExpiredExportCopies() throws Exception {
        File copy=tmp.newFile("preview-123.xlsx");
        File unrelated=tmp.newFile("preview-123.doc");
        new TemporaryFiles().scan(tmp.getRoot(),false,Set.of(),Long.MAX_VALUE,true);
        assertFalse(copy.exists());
        assertTrue(unrelated.exists());
    }

    @Test public void rejectUnreadableAndCanceledRepair() throws Exception {
        assertThrows(InterruptedIOException.class,()->PdfRepair.rebuild(source,output,()->true));
        Files.write(source.toPath(),"not a PDF".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertThrows(IOException.class,()->PdfRepair.rebuild(source,output,()->false));
        assertEquals(0,output.length());
    }

    @Test public void previewExtensionsNeverIncludePaths() {
        assertEquals(".pdf",ExportFile.extension("a.b.pdf"));
        assertEquals(".xlsx",ExportFile.extension("sheet.xlsx"));
        assertEquals(".tmp",ExportFile.extension("test./other"));
    }
}

