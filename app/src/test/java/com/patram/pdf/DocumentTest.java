package com.patram.pdf;

import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.PDPage;
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle;
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException;
import java.io.*;
import java.nio.file.Files;
import java.util.*;
import java.util.zip.ZipFile;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class DocumentTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();
    private File input, output;
    private byte[] original;

    @Before public void createDocument() throws Exception {
        input = tmp.newFile("source.pdf");
        output = tmp.newFile("result.pdf");
        try (PDDocument doc = new PDDocument()) {
            for (int angle : List.of(0,90,180,270)) {
                PDPage page = new PDPage(new PDRectangle(300,600));
                page.setCropBox(new PDRectangle(10,20,200,400));
                page.setRotation(angle);
                doc.addPage(page);
            }
            doc.save(input);
        }
        original = Files.readAllBytes(input.toPath());
    }

    @After public void originalIsUnmodified() throws Exception {
        if (original != null) assertArrayEquals(original, Files.readAllBytes(input.toPath()));
    }

    @Test public void mergeKeepsPageOrder() throws Exception {
        PdfMerge.write(List.of(input,input),8,output);
        try (PDDocument doc = PdfInput.open(output)) {
            assertEquals(8,doc.getNumberOfPages());
            for(int i=0;i<8;i++) assertEquals(i%4*90,doc.getPage(i).getRotation());
        }
    }

    @Test public void splitZipContainsReadableParts() throws Exception {
        PdfPages.split(input,PdfPages.ranges("4,1-3",4),output,()->false);
        try (ZipFile zip = new ZipFile(output)) {
            assertEquals(2,zip.size());
            for (int i=1;i<=2;i++) {
                try (InputStream part=zip.getInputStream(zip.getEntry("part-"+i+".pdf"));
                     PDDocument doc=PDDocument.load(part)) {
                    assertEquals(i==1?1:3,doc.getNumberOfPages());
                    assertEquals(i==1?270:0,doc.getPage(0).getRotation());
                }
            }
        }
    }

    @Test public void rotateAfterReorderingUsesOriginalIndices() throws Exception {
        PdfPages.write(input,List.of(3,1),Set.of(3),90,output);
        try (PDDocument doc = PdfInput.open(output)) {
            assertEquals(0,doc.getPage(0).getRotation());
            assertEquals(90,doc.getPage(1).getRotation());
        }
    }

    @Test public void cropMatchesVisibleTopLeftQuarterForAllRotations() throws Exception {
        PdfEdits.cropSelection(input,List.of(0,1,2,3),new float[]{0,0,.5f,.5f},output,()->false,n->{});
        float[][] origins={{10,220},{10,20},{110,20},{110,220}};
        try(PDDocument doc=PdfInput.open(output)) {
            for(int i=0;i<4;i++) {
                PDRectangle box=doc.getPage(i).getCropBox();
                assertEquals(origins[i][0],box.getLowerLeftX(),.001);
                assertEquals(origins[i][1],box.getLowerLeftY(),.001);
                assertEquals(100,box.getWidth(),.001);
                assertEquals(200,box.getHeight(),.001);
            }
        }
    }

    @Test public void invalidCropIsRejected() {
        assertThrows(IOException.class,()->PdfEdits.cropSelection(input,List.of(0),
                new float[]{0,0,Float.NaN,1},output,()->false,n->{}));
        assertEquals(0,output.length());
    }

    @Test public void protectRejectsWrongPasswordThenUnlocks() throws Exception {
        PdfUtilities.write(input,"Protect PDF","temporary-test","",output);
        assertThrows(InvalidPasswordException.class,()->PdfInput.open(output,"wrong"));
        File unlocked=tmp.newFile("unlocked.pdf");
        PdfUtilities.write(output,"Remove password","temporary-test","",unlocked);
        assertEquals(4,PdfInput.pageCount(unlocked));
    }

    @Test public void unlockAboveOldLimitWithKnownOwnerPassword() throws Exception {
        File large=tmp.newFile("large.pdf");
        try(var pdf=new PDDocument(com.tom_roush.pdfbox.io.MemoryUsageSetting.setupTempFileOnly().setTempDir(tmp.getRoot()))){
            var page=new PDPage();
            pdf.addPage(page);
            var stream=new com.tom_roush.pdfbox.pdmodel.common.PDStream(pdf);
            byte[] block=new byte[32768];
            java.util.Arrays.fill(block,(byte)' ');
            try(var out=stream.createOutputStream()){
                for(int i=0;i<26*32;i++)out.write(block);
            }
            page.setContents(stream);
            pdf.save(large);
        }
        PdfUtilities.write(large,"Protect PDF","temporary-test","",output);
        assertTrue(output.length()>25L*1024*1024);
        try(var files=new InputFiles()){
            File selected=files.stage(tmp.getRoot(),Files.newInputStream(output.toPath()),
                    InputFiles.utilityLimit("Remove password"),()->false);
            File unlocked=tmp.newFile("large-unlocked.pdf");
            PdfUtilities.write(selected,"Remove password","temporary-test","",unlocked);
            assertEquals(1,PdfInput.pageCount(unlocked));
            try(var check=PdfInput.open(unlocked)){assertFalse(check.isEncrypted());}
        }
    }

    @Test public void corruptAndNonPdfFilesAreRejected() throws Exception {
        Files.write(output.toPath(),"plain text".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertThrows(PdfInput.UnsupportedFile.class,()->PdfInput.pageCount(output));
        Files.write(output.toPath(),"%PDF-1.7\ntruncated".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertThrows(IOException.class,()->PdfInput.pageCount(output));
    }

    @Test public void losslessCompressionPreservesVectorCommands() throws Exception {
        File vector=tmp.newFile();
        byte[] data=String.join("",java.util.Collections.nCopies(3000,"0 0 20 20 re S\n"))
                .getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        try(var pdf=new PDDocument()) {
            var page=new PDPage();
            pdf.addPage(page);
            var stream=new com.tom_roush.pdfbox.pdmodel.common.PDStream(pdf);
            try(var out=stream.createOutputStream()) {out.write(data);}
            page.setContents(stream);
            pdf.save(vector);
        }
        for(var preset:PdfCompression.Preset.values()) {
            assertEquals(0,PdfCompression.write(vector,preset,output,()->false,n->{}));
            assertTrue(output.length()<vector.length());
            try(var pdf=PdfInput.open(output);var in=pdf.getPage(0).getContents()) {
                assertArrayEquals(data,in.readAllBytes());
            }
        }
    }

    @Test public void noImagesMeansNoLossyRewrite() throws Exception {
        for (var preset : PdfCompression.Preset.values()) {
            List<Integer> pages = new ArrayList<>();
            assertEquals(-1,PdfCompression.write(input,preset,output,()->false,pages::add));
            assertEquals(List.of(1,2,3,4), pages);
            assertEquals(0,output.length());
        }
    }

    @Test public void compressionStopsAfterCancellation() {
        for (var preset : PdfCompression.Preset.values()) {
            List<Integer> pages = new ArrayList<>();
            assertThrows(InterruptedIOException.class, () ->
                    PdfCompression.write(input,preset,output,()->!pages.isEmpty(),pages::add));
            assertEquals(List.of(1), pages);
            assertEquals(0,output.length());
        }
    }

    @Test public void canceledSplitLeavesNoIntermediatePdfs() {
        assertThrows(IOException.class,()->PdfPages.split(input,List.of(List.of(0)),output,()->true));
        assertEquals(2,tmp.getRoot().list().length);
    }

    @Test public void removalAndReversePreserveOriginalPageGeometry() throws Exception {
        for (boolean remove : List.of(true, false)) {
            PagePlan plan = PagePlan.parse(remove ? "even" : "reverse", 4, remove, false);
            PdfPages.write(input, plan.output(), Set.of(), 0, output);
            try (PDDocument doc = PdfInput.open(output)) {
                assertEquals(remove ? 2 : 4, doc.getNumberOfPages());
                for (int i=0; i<doc.getNumberOfPages(); i++) {
                    assertEquals((remove ? i * 2 : 3 - i) * 90, doc.getPage(i).getRotation());
                    assertEquals(200, doc.getPage(i).getCropBox().getWidth(), .01);
                }
            }
        }
    }

    @Test public void intervalSplitPreservesShortLastPart() throws Exception {
        PagePlan plan = PagePlan.parse(PagePlan.blocks(4,3),4,false,true);
        PdfPages.split(input, plan.groups(), output, () -> false);
        try (ZipFile zip = new ZipFile(output)) {
            assertEquals(2, zip.size());
            for (int i=1; i<=2; i++) {
                try (InputStream part = zip.getInputStream(zip.getEntry("part-" + i + ".pdf"));
                     PDDocument doc = PDDocument.load(part)) {
                    assertEquals(i == 1 ? 3 : 1, doc.getNumberOfPages());
                    assertEquals(i == 1 ? 0 : 270, doc.getPage(0).getRotation());
                }
            }
        }
    }

    @Test public void importedMarkRemainsReadableAfterLayerCloses() throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (PDDocument layer = new PDDocument()) {
            PDPage page = new PDPage(new PDRectangle(120, 60));
            layer.addPage(page);
            try (var stream = new com.tom_roush.pdfbox.pdmodel.PDPageContentStream(layer, page)) {
                stream.addRect(10, 10, 40, 20);
                stream.fill();
            }
            layer.save(bytes);
        }
        try (PDDocument pdf = PdfInput.open(input)) {
            var form = ShapedMark.importLayer(pdf, bytes.toByteArray());
            for (PDPage page : pdf.getPages()) {
                try (var stream = new com.tom_roush.pdfbox.pdmodel.PDPageContentStream(pdf, page)) {
                    stream.drawForm(form);
                }
            }
            pdf.save(output);
        }
        try (PDDocument pdf = PdfInput.open(output)) {
            assertEquals(4, pdf.getNumberOfPages());
            for (PDPage page : pdf.getPages()) {
                var resources = page.getResources();
                var key = resources.getXObjectNames().iterator().next();
                var form = (com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject) resources.getXObject(key);
                assertEquals(120, form.getBBox().getWidth(), .01);
                try (InputStream data = form.getContents()) { assertTrue(data.read() >= 0); }
            }
        }
    }
}
