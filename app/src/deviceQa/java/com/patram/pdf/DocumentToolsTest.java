package com.patram.pdf;

import com.tom_roush.pdfbox.cos.COSName;
import com.tom_roush.pdfbox.pdmodel.*;
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceRGB;
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject;
import java.io.*;
import java.nio.file.Files;
import java.util.List;
import java.util.zip.ZipFile;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class DocumentToolsTest { @org.junit.BeforeClass public static void initPhone(){ com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().getTargetContext()); }
    @Rule public TemporaryFolder tmp=new TemporaryFolder(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().getTargetContext().getCacheDir());

    private File document() throws IOException {
        File f=tmp.newFile();
        try(var doc=new PDDocument()) {
            doc.addPage(new PDPage());
            var page=new PDPage();
            page.setRotation(270);
            doc.addPage(page);
            doc.save(f);
        }
        return f;
    }

    @Test public void batchDistinguishesSkippedFilesAndContinues() throws Exception {
        var input=new PdfBatch.Input("sample.pdf",document());
        int[] current={0};
        var result=PdfBatch.process(List.of(input,input,input,input),List.of(0,1,2,3),(file,out)->{
            switch(current[0]++) {
                case 0: throw new PdfCompression.SignedPdfException();
                case 1: throw new PdfGrayscale.Unsupported();
                case 2: return false;
                default: Files.copy(file.toPath(),out.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    return true;
            }
        },tmp.getRoot(),()->false,n->{});
        assertTrue(result.get(0).issue().contains("Signed PDF"));
        assertTrue(result.get(1).issue().contains("grayscale"));
        assertTrue(result.get(2).issue().contains("No smaller"));
        assertTrue(result.get(3).output().length()>0);
    }

    @Test public void batchKeepsPageRotationsAndOriginals() throws Exception {
        File input=document(), out=tmp.newFile();
        PdfBatch.rotate(input,out,90,()->false);
        try(var doc=PdfInput.open(out);var original=PdfInput.open(input)) {
            assertEquals(90,doc.getPage(0).getRotation());
            assertEquals(0,doc.getPage(1).getRotation());
            assertEquals(270,original.getPage(1).getRotation());
        }
        assertThrows(InterruptedIOException.class,()->PdfBatch.rotate(input,out,90,()->true));
    }

    @Test public void bookmarksFollowContentAndNestedOutline() throws Exception {
        File input=document(), copy=tmp.newFile(), changed=tmp.newFile();
        Files.write(copy.toPath(),Files.readAllBytes(input.toPath()));
        assertEquals(PdfBookmarks.key(input),PdfBookmarks.key(copy));
        var section=new PdfBookmarks.Entry(-1,"Section",0);
        section.children.add(new PdfBookmarks.Entry(-1,"Details",1));
        PdfBookmarks.write(input,List.of(section),changed);
        assertNotEquals(PdfBookmarks.key(input),PdfBookmarks.key(changed));
        assertEquals(1,PdfBookmarks.outline(changed).get(0).children.get(0).page);
    }

    @Test public void marginUnitsAndLimits() {
        assertEquals(394,WebLayout.margin("10"));
        assertEquals(0,WebLayout.margin("0"));
        assertThrows(IllegalArgumentException.class,()->WebLayout.margin("-1"));
        assertThrows(IllegalArgumentException.class,()->WebLayout.margin("51"));
    }

    @Test public void namedDeviceSpacePreservesVectorPaths() throws Exception {
        File input=tmp.newFile(),output=tmp.newFile();
        try(var doc=new PDDocument()) {
            var page=new PDPage();
            doc.addPage(page);
            var resources=new PDResources();
            page.setResources(resources);
            var spaces=new com.tom_roush.pdfbox.cos.COSDictionary();
            spaces.setItem(COSName.getPDFName("Ink"),COSName.DEVICERGB);
            resources.getCOSObject().setItem(COSName.COLORSPACE,spaces);
            var stream=new com.tom_roush.pdfbox.pdmodel.common.PDStream(doc);
            try(var out=stream.createOutputStream()) {
                out.write("/Ink cs 1 0 0 sc 0 0 10 10 re f\n".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            }
            page.setContents(stream);
            doc.save(input);
        }
        PdfGrayscale.write(input,output,()->false,n->{});
        try(var doc=PdfInput.open(output);var stream=doc.getPage(0).getContents()) {
            var content=new String(QaSupport.bytes(stream),java.nio.charset.StandardCharsets.US_ASCII);
            assertTrue(content.contains("0.2126 g"));
            assertTrue(content.contains("re"));
            assertFalse(content.contains("/Ink"));
        }
    }

    @Test public void cmykSamplesAreGrayWithoutFlattening() throws Exception {
        File input=tmp.newFile(), output=tmp.newFile();
        COSName name=COSName.getPDFName("Photo");
        try(var doc=new PDDocument()) {
            var page=new PDPage();
            doc.addPage(page);
            var resources=new PDResources();
            page.setResources(resources);
            byte[] pixels={0,0,0,0, 0,0,0,-1, 0,-1,-1,0};
            var photo=new PDImageXObject(doc,new ByteArrayInputStream(pixels),null,3,1,8,PDDeviceRGB.INSTANCE);
            photo.getCOSObject().setItem(COSName.COLORSPACE,COSName.DEVICECMYK);
            resources.put(name,photo);
            doc.save(input);
        }
        PdfGrayscale.write(input,output,()->false,n->{});
        try(var pdf=PdfInput.open(output)) {
            var image=(PDImageXObject)pdf.getPage(0).getResources().getXObject(name);
            try(var stream=image.createInputStream()) {
                assertArrayEquals(new byte[]{-1,0,54},QaSupport.bytes(stream));
            }
        }
    }

    @Test public void namedZipHandlesDuplicateNamesAndInvalidInput() throws Exception {
        assertEquals("Project.zip",PdfBatch.archiveName(" Project.ZIP.zip "));
        for(String invalid:List.of("../bad","  ",".zip","a:b","x/y"))
            assertThrows(IllegalArgumentException.class,()->PdfBatch.archiveName(invalid));
        File input=document(),out=tmp.newFile();
        var entries=List.of(new PdfBatch.Entry(0,"same.pdf",input,null),
                new PdfBatch.Entry(1,"same.pdf",input,null));
        PdfBatch.zip(entries,out,()->false);
        try(var zip=new ZipFile(out)) {
            assertEquals(2,zip.size());
            for(int i=1;i<=2;i++) try(var stream=zip.getInputStream(zip.getEntry(i+"-same.pdf"))) {
                assertArrayEquals(Files.readAllBytes(input.toPath()),QaSupport.bytes(stream));
            }
        }
    }
}

