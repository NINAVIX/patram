package com.patram.pdf;
import android.graphics.*;
import androidx.test.platform.app.InstrumentationRegistry;
import com.tom_roush.pdfbox.pdmodel.*;
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle;
import java.io.*;
import java.util.*;
import org.junit.*;
import static org.junit.Assert.*;
public class RoundTripTest {
 @Rule public org.junit.rules.TemporaryFolder tmp=new org.junit.rules.TemporaryFolder(InstrumentationRegistry.getInstrumentation().getTargetContext().getCacheDir());
 @Test public void photoExtractCompareMetadataTextPages() throws Exception {
 com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(InstrumentationRegistry.getInstrumentation().getTargetContext());
 File photo=tmp.newFile("image.png"),pdf=tmp.newFile("photo.pdf"),other=tmp.newFile("other.pdf"),zip=tmp.newFile("photos.zip");
 Bitmap b=Bitmap.createBitmap(240,320,Bitmap.Config.ARGB_8888);
 b.eraseColor(Color.RED);
 try(var out=new FileOutputStream(photo)){assertTrue(b.compress(Bitmap.CompressFormat.PNG,100,out));}
 PdfImages.toPdf(List.of(photo),List.of(ImageEdit.ORIGINAL),PDRectangle.A4,false,12,pdf,()->false,n->{});
 assertEquals(1,PdfInput.pageCount(pdf));
 PdfUtilities.extractImages(pdf,zip,()->false);
 try(var z=new java.util.zip.ZipFile(zip)){assertTrue(z.size()>0);assertNotNull(BitmapFactory.decodeStream(z.getInputStream(z.entries().nextElement())));}
 Bitmap rendered=PdfPreview.render(pdf,0,240,320);
 assertNotNull(rendered);
 assertTrue(PageDifference.between(rendered,rendered).changed.isEmpty());
 b.eraseColor(Color.BLUE);
 assertFalse(PageDifference.between(rendered,b).changed.isEmpty());
 PdfUtilities.write(pdf,HomeTool.METADATA,"QA title","QA author",other);
 try(var doc=PDDocument.load(other)){assertEquals("QA title",doc.getDocumentInformation().getTitle());assertEquals("QA author",doc.getDocumentInformation().getAuthor());}
 try(var doc=new PDDocument()){
 doc.addPage(new PDPage());doc.addPage(new PDPage());
 try(var s=new PDPageContentStream(doc,doc.getPage(1))){s.beginText();s.setFont(com.tom_roush.pdfbox.pdmodel.font.PDType1Font.HELVETICA,12);s.newLineAtOffset(40,400);s.showText("sample content");s.endText();}
 doc.save(pdf);}
 PdfPages.write(pdf,List.of(1),Set.of(),0,other);
 assertEquals(1,PdfInput.pageCount(other));
 File text=tmp.newFile("export.txt");
 PdfUtilities.write(other,HomeTool.EXPORTTEXT,"","",text);
 assertTrue(new String(java.nio.file.Files.readAllBytes(text.toPath())).contains("sample content"));
 }
}
