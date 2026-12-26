package com.patram.pdf;

import com.tom_roush.pdfbox.cos.COSDictionary;
import com.tom_roush.pdfbox.cos.COSName;
import java.io.File;
import java.util.List;
import org.junit.Test;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.PDPage;
import com.tom_roush.pdfbox.pdmodel.PDResources;
import com.tom_roush.pdfbox.pdmodel.common.PDStream;
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject;
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceRGB;
import static org.junit.Assert.*;

public class CompressionSafetyTest {
    @Test public void preserveLayerAndStructureEntries() {
        var dictionary = new COSDictionary();
        dictionary.setInt(COSName.WIDTH, 2000);
        assertTrue(PdfCompression.replaceable(dictionary));
        for (String name : List.of("OC","Metadata","StructParent","Intent","Decode","CustomTag")) {
            var key = COSName.getPDFName(name);
            dictionary.setInt(key,1);
            assertFalse(name, PdfCompression.replaceable(dictionary));
            dictionary.removeItem(key);
        }
    }

    @org.junit.Rule public org.junit.rules.TemporaryFolder tmp = new org.junit.rules.TemporaryFolder();

    @Test public void taggedImageSurvivesCompressionOfOtherStreams() throws Exception {
        File source=tmp.newFile(), output=tmp.newFile();
        byte[] pixels=new byte[64*64*3];
        new java.util.Random(1).nextBytes(pixels);
        var key = COSName.getPDFName("Tagged");
        var structure = COSName.getPDFName("StructParent");
        try (var pdf=new PDDocument()) {
            var page=new PDPage();
            pdf.addPage(page);
            page.setResources(new PDResources());
            var image=new PDImageXObject(pdf);
            image.setWidth(64);
            image.setHeight(64);
            image.setColorSpace(PDDeviceRGB.INSTANCE);
            image.setBitsPerComponent(8);
            image.getCOSObject().setInt(structure, 17);
            try (var out=image.getCOSObject().createOutputStream()) { out.write(pixels); }
            page.getResources().put(key,image);
            var content=new PDStream(pdf);
            try (var out=content.createOutputStream()) {
                out.write(("/Tagged Do\n"+"q Q\n".repeat(4000)).getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            }
            page.setContents(content);
            pdf.save(source);
        }
        var report=new PdfCompression.Report();
        assertEquals(0,PdfCompression.write(source,PdfCompression.Preset.EXTREME,output,()->false,n->{},report));
        assertEquals(1,report.skipped);
        var attempts=new java.util.ArrayList<Integer>();
        var goal=new PdfCompression.Report();
        assertEquals(0,PdfCompression.custom(source,90,1,output,()->false,n->{
            if(n==0) attempts.add(goal.attempt);
        },goal));
        assertEquals(java.util.Arrays.asList(1,2,3,4,5),attempts);
        assertEquals(1,goal.skipped);
        try (var pdf=PdfInput.open(output)) {
            var image=pdf.getPage(0).getResources().getXObject(key).getCOSObject();
            assertEquals(17,image.getInt(structure));
            try (var input=image.createInputStream()) {assertArrayEquals(pixels,input.readAllBytes());}
        }
    }

    @Test public void decodingRespectsMemoryAndQuality() {
        assertEquals(1,PdfCompression.sampleSize(2000,1000,1600));
        assertEquals(2,PdfCompression.sampleSize(4000,3000,1600));
        assertEquals(4,PdfCompression.sampleSize(1500,4800,1100));
        assertFalse(PdfCompression.fitsMemory(16000000,4000000,128L<<20,false));
        assertTrue(PdfCompression.fitsMemory(3000000,1920000,128L<<20,true));
        assertFalse(PdfCompression.fitsMemory(3000000,1920000,32L<<20,true));
    }

    @Test public void restoreOnlyMatchingSourceAndExplicitImageChoice() {
        var source = new File("source.pdf");
        for (var preset : PdfCompression.Preset.values()) {
            for (boolean flatten : new boolean[]{false,true}) {
                Workspace saved = new Workspace(new File("."));
                saved.put("editing",source.getName());
                saved.compression(preset,flatten);
                Workspace restored = new Workspace(saved.directory);
                restored.state.putAll(saved.state);
                assertTrue(restored.matchesDraft(false,List.of(source)));
                assertFalse(restored.matchesDraft(false,List.of(new File("other.pdf"))));
                assertEquals(preset,restored.compressionPreset());
                assertEquals(flatten && preset==PdfCompression.Preset.EXTREME,restored.flattenCompression());
                restored.put("draftCompression","invalid");
                assertEquals(PdfCompression.Preset.STRONG,restored.compressionPreset());
                assertFalse(restored.flattenCompression());
            }
        }
    }

    @Test public void singleAndBatchUseTheSameLevels() {
        assertEquals(PdfCompression.Preset.LIGHT,CompressionChoice.BASIC.preset);
        assertEquals(PdfCompression.Preset.STRONG,CompressionChoice.RECOMMENDED.preset);
        assertEquals(PdfCompression.Preset.EXTREME,CompressionChoice.EXTREME.preset);
        for(var preset : PdfCompression.Preset.values())
            assertEquals(preset,CompressionChoice.restore(preset).preset);
    }

    @Test public void cancelDuringWriteStopsBeforeCompletingThePdf() throws Exception {
        var checks=new java.util.concurrent.atomic.AtomicInteger();
        File result=tmp.newFile();
        try (PDDocument document=new PDDocument()) {
            var page = new PDPage();
            document.addPage(page);
            var stream = new PDStream(document);
            try (var output=stream.createOutputStream()) { output.write(new byte[512*1024]); }
            page.setContents(stream);
            assertThrows(java.io.InterruptedIOException.class,
                    ()->PdfCompression.save(document,result,()->checks.incrementAndGet()>3));
            assertTrue(result.length()<512*1024);
        }
    }

    @Test public void restoreCompressionThroughRealDraftFilter(){
        for(int mode=0;mode<=4;mode++){
            Workspace w=new Workspace(new File("."));
            w.compression(PdfCompression.Preset.EXTREME,true,mode,37);
            w.put("filename","not part of a tool draft");
            Workspace recovered=w.recoverDraft();
            assertEquals(mode,recovered.compressionMode());
            assertEquals(37,recovered.compressionQuality());
            assertEquals(mode==0,recovered.flattenCompression());
            assertEquals("",recovered.get("filename"));
        }
    }

    @Test public void legacyCompressionModesAndInvalidValues(){
        Workspace w=new Workspace(new File("."));
        w.compression(PdfCompression.Preset.STRONG,false);
        w.put("sizeMode",4);
        w.put("jpegQuality",95);
        assertEquals(4,w.recoverDraft().compressionMode());
        assertEquals(95,w.recoverDraft().compressionQuality());
        w.put("sizeMode",-1);
        w.put("jpegQuality","invalid");
        assertEquals(0,w.recoverDraft().compressionMode());
        assertEquals(75,w.recoverDraft().compressionQuality());
    }

    @Test public void alreadySmallFilesSkipAllWork() throws Exception {
        File input=File.createTempFile("target-test-", ".pdf");
        File output=new File(input.getParentFile(),input.getName()+".output");
        try {
            java.nio.file.Files.write(input.toPath(),new byte[100000]);
            for(long target:new long[]{100000,200000,1000000}){
                assertEquals(-1,PdfCompression.custom(input,90,target,output,()->false,n->fail()));
                assertFalse(output.exists());
            }
            assertFalse(PdfCompression.alreadyFits(100001,100000));
            assertFalse(PdfCompression.alreadyFits(1,0));
        } finally {input.delete();output.delete();}
    }

    @Test public void unlockUsesEditorLimitWithoutRaisingRepairOrImageLimits(){
        assertEquals(50*1024*1024,InputFiles.PDF_BYTES);
        assertEquals(InputFiles.PDF_BYTES,InputFiles.utilityLimit("Remove password"));
        assertEquals(25*1024*1024,InputFiles.utilityLimit("Repair PDF"));
        assertEquals(25*1024*1024,InputFiles.IMAGE_BYTES);
    }
}
