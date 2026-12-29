package com.patram.pdf;

import com.tom_roush.pdfbox.cos.COSName;
import com.tom_roush.pdfbox.pdmodel.*;
import com.tom_roush.pdfbox.pdmodel.common.*;
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceRGB;
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject;
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject;
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink;
import com.tom_roush.pdfbox.pdmodel.interactive.action.PDActionURI;
import java.io.*;
import java.nio.file.Files;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;
import static java.nio.charset.StandardCharsets.US_ASCII;

public class GrayscaleTest { @org.junit.BeforeClass public static void initPhone(){ com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().getTargetContext()); }
    @Rule public TemporaryFolder tmp=new TemporaryFolder(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().getTargetContext().getCacheDir());
    private File input, output;

    private static void write(PDStream stream,String value) throws IOException {
        try(var out=stream.createOutputStream()){ out.write(value.getBytes(US_ASCII)); }
    }

    @Before public void createFiles() throws IOException {
        input=tmp.newFile("input.pdf");
        output=tmp.newFile("result.pdf");
    }

    @Test public void preservesTextGeometryLinksAndSharedImages() throws Exception {
        COSName photo=COSName.getPDFName("Photo"), formName=COSName.getPDFName("Fm");
        try(var doc=new PDDocument()){
            PDResources resources=new PDResources();
            PDFormXObject form=new PDFormXObject(doc);
            form.setBBox(new PDRectangle(50,50));
            write(form.getContentStream(),"0 1 0 rg 0 0 40 40 re f\n");
            resources.put(formName,form);
            byte[] pixels={-1,0,0,0,-1,0,0,0,-1};
            resources.put(photo,new PDImageXObject(doc,new ByteArrayInputStream(pixels),null,3,1,8,PDDeviceRGB.INSTANCE));
            var font=new com.tom_roush.pdfbox.cos.COSDictionary();
            font.setName(COSName.TYPE,"Font");
            font.setName(COSName.SUBTYPE,"Type1");
            font.setName(COSName.BASE_FONT,"Helvetica");
            var fonts=new com.tom_roush.pdfbox.cos.COSDictionary();
            fonts.setItem(COSName.getPDFName("F1"),font);
            resources.getCOSObject().setItem(COSName.FONT,fonts);
            for(int i=0;i<2;i++){
                var page=new PDPage(new PDRectangle(360,540));
                doc.addPage(page);
                page.setRotation(90*i);
                page.setResources(resources);
                PDStream content=new PDStream(doc);
                write(content,"1 0 0 rg BT /F1 12 Tf (Selectable) Tj ET 0 1 0 RG 1 1 m 50 48 l S /Fm Do /Photo Do 0 0 0 1 k\n");
                page.setContents(content);
                var link=new PDAnnotationLink();
                link.setRectangle(new PDRectangle(10,10,30,40));
                var action=new PDActionURI();
                action.setURI("https://example.org");
                link.setAction(action);
                page.getAnnotations().add(link);
            }
            doc.save(input);
        }
        byte[] original=Files.readAllBytes(input.toPath());
        PdfGrayscale.write(input,output,()->false,n->{});
        assertArrayEquals(original,Files.readAllBytes(input.toPath()));
        try(var doc=PdfInput.open(output)){
            assertEquals(2,doc.getNumberOfPages());
            for(int i=0;i<2;i++){
                var page=doc.getPage(i);
                assertEquals(90*i,page.getRotation());
                assertEquals(360,page.getMediaBox().getWidth(),0);
                try(var in=page.getContents()){
                    String s=new String(QaSupport.bytes(in),US_ASCII);
                    assertTrue(s.contains("(Selectable) Tj"));
                    assertTrue(s.contains("0.2126 g"));
                    assertTrue(s.contains("0.7152 G"));
                    assertTrue(s.contains("50 48 l"));
                    assertFalse(s.contains(" rg"));
                }
                var link=(PDAnnotationLink)page.getAnnotations().get(0);
                assertEquals("https://example.org",((PDActionURI)link.getAction()).getURI());
                var resources=page.getResources();
                try(var in=((PDFormXObject)resources.getXObject(formName)).getContents()){
                    assertTrue(new String(QaSupport.bytes(in),US_ASCII).contains("0.7152 g"));
                }
                var image=(PDImageXObject)resources.getXObject(photo);
                assertEquals(3,image.getWidth());
                assertEquals(1,image.getHeight());
                try(var in=image.createInputStream()){
                    assertArrayEquals(new byte[]{54,(byte)182,18},QaSupport.bytes(in));
                }
            }
        }
    }

    @Test public void patternRequiresExplicitFallbackAndCancellationStopsConversion() throws Exception {
        try(var doc=new PDDocument()){
            var page=new PDPage();
            doc.addPage(page);
            var stream=new PDStream(doc);
            write(stream,"/Pattern cs /P scn\n");
            page.setContents(stream);
            doc.save(input);
        }
        assertThrows(InterruptedIOException.class,()->PdfGrayscale.write(input,output,()->true,n->{}));
        assertThrows(PdfGrayscale.Unsupported.class,()->PdfGrayscale.write(input,output,()->false,n->{}));
        assertEquals(0,output.length());
    }
}

