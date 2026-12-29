package com.patram.pdf;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;
import androidx.test.platform.app.InstrumentationRegistry;
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;
import com.tom_roush.pdfbox.pdmodel.*;
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle;
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory;
import java.io.File;
import java.util.Collections;
import java.util.Random;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class RenderTest {
    // Encode opaque fixtures directly without PDFBox allocating a full ARGB alpha copy.
    private static com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
            opaqueJpeg(PDDocument pdf, Bitmap bitmap) throws Exception {
        var bytes=new java.io.ByteArrayOutputStream();
        assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG,99,bytes));
        return JPEGFactory.createFromStream(pdf,new java.io.ByteArrayInputStream(bytes.toByteArray()));
    }
    @Test public void previewSessionRendersBackAndForthAfterInvalidRequest() throws Exception {
        File file=tmp.newFile("batch.pdf");
        try(var pdf=new PDDocument()) {
            pdf.addPage(new PDPage(new PDRectangle(100,200)));
            pdf.addPage(new PDPage(new PDRectangle(200,100)));
            pdf.save(file);
        }
        try(var preview=new PdfPreview.Session(file)) {
            assertEquals(2,preview.count);
            assertNull(preview.render(2,120,120,null));
            for(int page:new int[]{0,1,0}) {
                Bitmap b=preview.render(page,120,120,null);
                assertNotNull(b);
                assertEquals(page==0?60:120,b.getWidth());
                b.recycle();
            }
        }
    }
    @Rule public TemporaryFolder tmp = new TemporaryFolder(
            InstrumentationRegistry.getInstrumentation().getTargetContext().getCacheDir());

    @Before public void init() {
        PDFBoxResourceLoader.init(InstrumentationRegistry.getInstrumentation().getTargetContext());
    }

    @Test public void copyReadsOnlyRequestedPageAndHonorsPermissions() throws Exception {
        try (PDDocument pdf = new PDDocument()) {
            pdf.addPage(new PDPage());
            PDPage page = new PDPage();
            pdf.addPage(page);
            try (PDPageContentStream stream = new PDPageContentStream(pdf, page)) {
                stream.beginText();
                stream.setFont(com.tom_roush.pdfbox.pdmodel.font.PDType1Font.HELVETICA, 12);
                stream.newLineAtOffset(40, 400);
                stream.showText("Copy this page");
                stream.endText();
            }
            assertEquals("", PageText.extract(pdf, 0));
            assertEquals("Copy this page", PageText.extract(pdf, 1));
            TextMap map = PageText.positions(pdf, 1);
            int hit = map.nearest(76f/612, 388f/792, 612, 792, 5);
            assertTrue(hit >= 0);
            map.selectWord(hit);
            assertEquals("this", map.selected());
            assertTrue(PageText.positions(pdf, 0).glyphs.isEmpty());
            pdf.getCurrentAccessPermission().setCanExtractContent(false);
            assertThrows(SecurityException.class, () -> PageText.positions(pdf, 1));
            assertThrows(SecurityException.class, () -> PageText.extract(pdf, 1));
        }
    }

    private Bitmap render(File file) throws Exception {
        try (ParcelFileDescriptor fd=ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY);
             PdfRenderer renderer=new PdfRenderer(fd);
             PdfRenderer.Page page=renderer.openPage(0)) {
            Bitmap result=Bitmap.createBitmap(page.getWidth(),page.getHeight(),Bitmap.Config.ARGB_8888);
            result.eraseColor(Color.WHITE);
            page.render(result,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
            return result;
        }
    }

    @Test public void tiledImageAndTwoSignaturesRenderAtTheirOwnCenters() throws Exception {
        File input=tmp.newFile("plain.pdf"),signed=tmp.newFile("signed.pdf"),tiled=tmp.newFile("tiles.pdf");
        try(var pdf=new PDDocument()) {
            pdf.addPage(new PDPage(new PDRectangle(300,300)));
            pdf.save(input);
        }
        Bitmap ink=Bitmap.createBitmap(60,30,Bitmap.Config.ARGB_8888);
        ink.eraseColor(Color.BLUE);
        try {
            PdfUtilities.sign(input,java.util.List.of(
                    new PdfUtilities.Ink(0,ink,new float[]{.1f,.15f,.2f,.1f,30}),
                    new PdfUtilities.Ink(0,ink,new float[]{.7f,.75f,.2f,.1f,-45})),
                    signed,()->false,n->{});
            Bitmap marks=render(signed);
            try {
                assertTrue(Color.red(marks.getPixel(60,60))<50);
                assertTrue(Color.red(marks.getPixel(240,240))<50);
                assertEquals(Color.WHITE,marks.getPixel(150,150));
            } finally {marks.recycle();}
            MarkDesign style=new MarkDesign(0,0,Color.BLACK,true,ink,"",1,0);
            StyledStamp.write(input,Collections.singletonList(0),"",style,new float[]{.5f,.5f,16,.5f,30},
                    tiled,()->false,n->{});
            Bitmap tiles=render(tiled);
            try {
                for(int x=50;x<300;x+=100) for(int y=50;y<300;y+=100) {
                    int color=tiles.getPixel(x,y);
                    assertTrue(Color.blue(color)>230);
                    assertTrue(Color.red(color)>90 && Color.red(color)<165);
                }
            } finally {tiles.recycle();}
        } finally {ink.recycle();}
    }

    @Test public void watermarkAppearsAtRequestedPositionOnRotatedPage() throws Exception {
        File input=tmp.newFile("blank.pdf"), output=tmp.newFile("marked.pdf");
        try(PDDocument pdf=new PDDocument()){
            PDPage page=new PDPage(new PDRectangle(300,400));
            page.setRotation(90);
            pdf.addPage(page);
            pdf.save(input);
        }
        PdfMarks.writeAt(input,Collections.singletonList(0),"TEST",.25f,.75f,20,.5f,output,()->false,n->{});
        Bitmap result=render(output);
        try {
            int count=0;
            long sx=0,sy=0;
            for(int y=0;y<result.getHeight();y++) for(int x=0;x<result.getWidth();x++) {
                if(Color.red(result.getPixel(x,y))<230) { count++; sx+=x; sy+=y; }
            }
            assertTrue(count>30);
            assertEquals(.25,(double)sx/count/result.getWidth(),.05);
            assertEquals(.75,(double)sy/count/result.getHeight(),.05);
        } finally { result.recycle(); }
    }

    @Test public void devanagariMarkRendersOnRotatedPageAndSurvivesReopening() throws Exception {
        File input = tmp.newFile("original.pdf"), output = tmp.newFile("shaped.pdf");
        try (PDDocument pdf = new PDDocument()) {
            PDPage page = new PDPage(new PDRectangle(300,400));
            page.setRotation(90);
            pdf.addPage(page);
            pdf.addPage(new PDPage(new PDRectangle(300,400)));
            pdf.save(input);
        }
        String label = "मराठी • नमस्ते १२३";
        assertTrue(PdfMarks.supportsText(label));
        assertFalse(PdfMarks.standard(label));
        PdfMarks.writeAt(input,java.util.List.of(0,1),label,.5f,.5f,22,.5f,output,()->false,n->{});
        assertEquals(2,PdfInput.pageCount(output));
        Bitmap result = render(output);
        try {
            int ink = 0;
            for (int y=0; y<result.getHeight(); y++) for (int x=0; x<result.getWidth(); x++) {
                int red = Color.red(result.getPixel(x,y));
                if (red < 230) {
                    assertTrue(red > 85);
                    assertTrue(Math.abs(y-result.getHeight()/2) < 45);
                    ink++;
                }
            }
            assertTrue(ink > 100);
        } finally { result.recycle(); }
        PdfMarks.write(input,java.util.List.of(0,1),label,1,PdfMarks.Position.CENTER,.25f,output,()->false,n->{});
        assertEquals(2,PdfInput.pageCount(output));
    }

    @Test public void readerSearchKeepsBlankPageOffsetsAndAllowsCancellation() throws Exception {
        try (PDDocument pdf = new PDDocument()) {
            for (int i = 0; i < 5; i++) {
                PDPage page = new PDPage(new PDRectangle(300,400));
                pdf.addPage(page);
                if (i == 0 || i == 3) continue;
                try (var stream = new PDPageContentStream(pdf, page)) {
                    stream.beginText();
                    stream.setFont(com.tom_roush.pdfbox.pdmodel.font.PDType1Font.HELVETICA, 12);
                    stream.newLineAtOffset(10,100);
                    stream.showText(i == 2 ? "Other" : "Reader test");
                    stream.endText();
                }
            }
            assertEquals(java.util.List.of(1,4), new ReaderSearch("READER test", () -> false).scan(pdf));
            assertTrue(new ReaderSearch("reader", () -> true).scan(pdf).isEmpty());
        }
    }

    @Test public void compressionShrinksLargePhotoAndKeepsRenderedColors() throws Exception {
        File input=tmp.newFile("photo.pdf"),output=tmp.newFile("compressed.pdf");
        Bitmap photo=Bitmap.createBitmap(2000,1000,Bitmap.Config.ARGB_8888);
        Random noise=new Random(123);
        int[] row=new int[2000];
        try(PDDocument pdf=new PDDocument()) {
            for(int y=0;y<1000;y++){
                for(int x=0;x<row.length;x++){
                    int v=16+noise.nextInt(32);
                    row[x]=x<1000 ? Color.rgb(220,v,v) : Color.rgb(v,v,220);
                }
                photo.setPixels(row,0,2000,0,y,2000,1);
            }
            PDPage page=new PDPage(new PDRectangle(400,200));
            pdf.addPage(page);
            try(PDPageContentStream stream=new PDPageContentStream(pdf,page)){
                stream.drawImage(opaqueJpeg(pdf,photo),0,0,400,200);
            }
            pdf.save(input);
        } finally { photo.recycle(); }
        for (var choice : CompressionChoice.values()) {
            assertEquals(0,PdfCompression.write(input,choice.preset,output,()->false,n->{}));
            assertTrue(output.length()<input.length());
            assertEquals(1,PdfInput.pageCount(output));
            Bitmap before=render(input), after=render(output);
            try {
                assertEquals(before.getWidth(),after.getWidth());
                assertEquals(before.getHeight(),after.getHeight());
                double error=0;
                for(int y=0;y<200;y++) for(int x=0;x<400;x++){
                    int a=before.getPixel(x,y), b=after.getPixel(x,y);
                    error+=Math.abs(Color.red(a)-Color.red(b))+Math.abs(Color.green(a)-Color.green(b))
                            +Math.abs(Color.blue(a)-Color.blue(b));
                }
                assertTrue(error/(400*200*3)<12);
                assertTrue(Color.red(after.getPixel(100,100))>180);
                assertTrue(Color.blue(after.getPixel(300,100))>180);
            } finally { before.recycle(); after.recycle(); }
        }
        long original=input.length();
        assertEquals(0,PdfCompression.custom(input,75,0,output,()->false,n->{}));
        assertEquals(1,PdfInput.pageCount(output));
        assertTrue(output.length()<original);
        for(long target:new long[]{100000,200000,1000000}) {
            if(original<=target){
                assertEquals(-1,PdfCompression.custom(input,90,target,output,()->false,n->fail()));
                continue;
            }
            assertEquals(0,PdfCompression.custom(input,90,target,output,()->false,n->{}));
            assertTrue(output.length()<=target);
            assertEquals(1,PdfInput.pageCount(output));
        }
        assertEquals(0,PdfCompression.custom(input,90,1,output,()->false,n->{}));
        assertTrue(output.length()>1 && output.length()<original);
        assertEquals(original,input.length());
        assertThrows(java.io.IOException.class,()->PdfCompression.custom(input,90,100000,output,()->true,n->{}));
    }

    @Test public void rotatedCropJpgScaleAndWordPicture() throws Exception {
        File source=tmp.newFile("halves.jpg"), pdf=tmp.newFile("crop.pdf");
        Bitmap photo=Bitmap.createBitmap(200,100,Bitmap.Config.ARGB_8888);
        photo.eraseColor(Color.BLUE);
        android.graphics.Paint red=new android.graphics.Paint();
        red.setColor(Color.RED);
        new android.graphics.Canvas(photo).drawRect(0,0,100,100,red);
        try(var out=new java.io.FileOutputStream(source)) {
            assertTrue(photo.compress(Bitmap.CompressFormat.JPEG,100,out));
        } finally { photo.recycle(); }
        PdfImages.toPdf(Collections.singletonList(source),
                Collections.singletonList(new ImageEdit(1,0,0,1,.5f)),
                new PDRectangle(100,100),false,0,pdf,()->false,n->{});
        File jpg=tmp.newFile("page.jpg");
        PdfImages.toJpg(pdf,Collections.singletonList(0),new JpgOptions(144,95),jpg,()->false,n->{});
        Bitmap page=android.graphics.BitmapFactory.decodeFile(jpg.getPath());
        try {
            assertEquals(200,page.getWidth());
            assertEquals(200,page.getHeight());
            for(int y:new int[]{30,170}) assertTrue(Color.red(page.getPixel(100,y))>220 &&
                    Color.blue(page.getPixel(100,y))<30);
        } finally { page.recycle(); }
        File word=tmp.newFile("photo.docx");
        OfficeExports.convert(pdf,false,word,()->false,n->{});
        try(var zip=new java.util.zip.ZipFile(word)) {
            assertNotNull(zip.getEntry("word/media/image1.png"));
            assertNotNull(zip.getEntry("word/_rels/document.xml.rels"));
        }
    }

    @Test public void scannedAndMixedPagesKeepContrastTextAndPageOrder() throws Exception {
        File input=tmp.newFile("scan.pdf"),out=tmp.newFile("smaller.pdf");
        Bitmap scan=Bitmap.createBitmap(1200,1600,Bitmap.Config.ARGB_8888);
        try(var doc=new PDDocument()) {
            Random noise=new Random(42);
            int[] line=new int[1200];
            for(int y=0;y<1600;y++) {
                for(int x=0;x<1200;x++) {
                    int gray=(y%160<32 && x>120 && x<1000?10:225)+noise.nextInt(25);
                    line[x]=Color.rgb(gray,gray,gray);
                }
                scan.setPixels(line,0,line.length,0,y,line.length,1);
            }
            var layer=opaqueJpeg(doc,scan);
            for(int i=0;i<2;i++) {
                var page=new PDPage(new PDRectangle(300,400));
                doc.addPage(page);
                try(var stream=new PDPageContentStream(doc,page)) {
                    stream.drawImage(layer,0,0,300,400);
                    if(i==1) {
                        stream.beginText();
                        stream.setFont(com.tom_roush.pdfbox.pdmodel.font.PDType1Font.HELVETICA,14);
                        stream.newLineAtOffset(30,20);
                        stream.showText("Searchable invoice 314");
                        stream.endText();
                    }
                }
            }
            doc.save(input);
        } finally {scan.recycle();}
        byte[] original=java.nio.file.Files.readAllBytes(input.toPath());
        for(var preset:PdfCompression.Preset.values()) {
            assertEquals(0,PdfCompression.write(input,preset,out,()->false,n->{}));
            assertTrue(out.length()<input.length());
            try(var doc=PdfInput.open(out)) {
                assertEquals(2,doc.getNumberOfPages());
                assertEquals("",PageText.extract(doc,0));
                assertEquals("Searchable invoice 314",PageText.extract(doc,1));
            }
            for(int i=0;i<2;i++) {
                Bitmap result=PdfPreview.render(out,i,300,400);
                assertNotNull(result);
                try {
                    assertTrue(Color.red(result.getPixel(140,44))<90);
                    assertTrue(Color.red(result.getPixel(140,60))>180);
                } finally {result.recycle();}
            }
            assertArrayEquals(original,java.nio.file.Files.readAllBytes(input.toPath()));
        }
    }

    @Test public void editedPhotoPreviewsMatchExportAndEstimate() throws Exception {
        File png=tmp.newFile("a.png"), jpg=tmp.newFile("b.jpg");
        File preview=tmp.newFile("preview.pdf"), output=tmp.newFile("export.pdf");
        Bitmap image=Bitmap.createBitmap(640,420,Bitmap.Config.ARGB_8888);
        Random random=new Random(7);
        try {
            int[] line=new int[640];
            for(int y=0;y<420;y++) {
                for(int x=0;x<line.length;x++) line[x]=Color.rgb(x%256,y%256,random.nextInt(255));
                image.setPixels(line,0,640,0,y,640,1);
            }
            try(var p=new java.io.FileOutputStream(png);var j=new java.io.FileOutputStream(jpg)) {
                assertTrue(image.compress(Bitmap.CompressFormat.PNG,100,p));
                assertTrue(image.compress(Bitmap.CompressFormat.JPEG,88,j));
            }
        } finally {image.recycle();}
        var files=java.util.List.of(png,jpg);
        var edits=java.util.List.of(new ImageEdit(1,.2f,.3f,.55f,.7f),ImageEdit.ORIGINAL.clockwise());
        var cache=new PhotoEstimate();
        for(var layout:java.util.List.of(new PhotoLayout(0,0,0,PhotoLayout.Fit.CONTAIN),
                new PhotoLayout(300,480,24,PhotoLayout.Fit.COVER),
                new PhotoLayout(420,280,0,PhotoLayout.Fit.STRETCH),
                new PhotoLayout(480,300,24,PhotoLayout.Fit.CONTAIN))) {
            PdfImages.toPdf(files,edits,layout,output,()->false,n->{});
            var pages=java.util.List.of(new PhotoEstimate.Page(png,edits.get(0),layout),
                    new PhotoEstimate.Page(jpg,edits.get(1),layout));
            long previous=0;
            for(int i=0;i<2;i++) {
                PhotoPreview.writePreview(pages.get(i),preview,()->false);
                cache.remember(pages.get(i),preview.length());
                Bitmap expected=PdfPreview.render(preview,0,600,800);
                Bitmap actual=PdfPreview.render(output,i,600,800);
                assertNotNull(expected);
                assertNotNull(actual);
                try { assertTrue(expected.sameAs(actual)); }
                finally {expected.recycle();actual.recycle();}
                long current=cache.total(pages,item->{
                    PhotoPreview.writePreview(item,preview,()->false);
                    return preview.length();
                },()->false);
                assertEquals(output.length(),current,output.length()*.02);
                if(i==1) assertEquals(previous,current);
                previous=current;
            }
        }
    }

    @Test public void borderlessMixedPagesAndCustomPaper() throws Exception {
        File input=tmp.newFile("wide.png"),out=tmp.newFile("sheet.pdf");
        Bitmap source=Bitmap.createBitmap(400,200,Bitmap.Config.ARGB_8888);
        source.eraseColor(Color.BLUE);
        try(var stream=new java.io.FileOutputStream(input)){
            assertTrue(source.compress(Bitmap.CompressFormat.PNG,100,stream));
        } finally {source.recycle();}
        var files=java.util.List.of(input,input);
        var edits=java.util.List.of(ImageEdit.ORIGINAL,ImageEdit.ORIGINAL.clockwise());
        for(var layout:java.util.List.of(new PhotoLayout(0,0,0,PhotoLayout.Fit.CONTAIN),
                new PhotoLayout(300,300,0,PhotoLayout.Fit.COVER),new PhotoLayout(300,300,0,PhotoLayout.Fit.STRETCH),
                new PhotoLayout(300,300,0,PhotoLayout.Fit.CONTAIN))){
            PdfImages.toPdf(files,edits,layout,out,()->false,n->{});
            assertEquals(2,PdfInput.pageCount(out));
            for(int page=0;page<2;page++){
                Bitmap image=PdfPreview.render(out,page,600,600);
                assertNotNull(image);
                try {
                    assertEquals(layout.width()==0?(page==0?2f:0.5f):1f,(float)image.getWidth()/image.getHeight(),0.01f);
                    boolean bars=layout.width()>0 && layout.fit()==PhotoLayout.Fit.CONTAIN;
                    assertEquals(bars,Color.red(image.getPixel(5,5))>200);
                    assertTrue(Color.red(image.getPixel(image.getWidth()/2,image.getHeight()/2))<30);
                } finally {image.recycle();}
            }
        }
    }
}
