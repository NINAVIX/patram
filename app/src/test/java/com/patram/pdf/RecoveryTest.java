package com.patram.pdf;

import java.io.*;
import java.nio.file.Files;
import java.util.List;
import java.util.Properties;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class RecoveryTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();
    private File dir;
    private InputFiles files;

    @Before public void setup() throws IOException {
        dir=tmp.newFolder("private");
        files=new InputFiles();
    }
    @After public void close() { files.close(); }

    @Test public void watermarkSurvivesRestartButDiscardDeletesOnlyTheStagedCopy() throws Exception {
        File original=tmp.newFile("logo.png");
        Files.write(original.toPath(),new byte[]{1,2,3});
        File staged=files.stage(dir,Files.newInputStream(original.toPath()),10,()->false);
        Workspace w=new Workspace(dir);
        w.put("draft","Adjust watermark");
        w.put("draftImage",staged.getName());
        files.retain(staged);
        files.close();
        File restored=w.recoverDraft().watermarkInput(java.util.Set.of());
        assertEquals(staged,restored);
        files.adopt(restored);
        files.release(restored);
        assertFalse(staged.exists());
        assertArrayEquals(new byte[]{1,2,3},Files.readAllBytes(original.toPath()));
    }

    @Test public void invalidWatermarkCannotClaimSelectedDocumentsOrOtherFiles() throws Exception {
        File pdf=files.stage(dir,new ByteArrayInputStream(new byte[]{1}),10,()->false);
        Workspace w=new Workspace(dir);
        w.put("draft","Watermark PDF");
        w.put("draftImage",pdf.getName());
        assertNull(w.watermarkInput(java.util.Set.of(pdf)));
        w.put("draftImage","../"+pdf.getName());
        assertNull(w.watermarkInput(java.util.Set.of()));
        w.put("draftImage",pdf.getName());
        w.put("draft","Edit metadata");
        assertNull(w.watermarkInput(java.util.Set.of()));
        assertTrue(pdf.exists());
    }

    @Test public void failedCanceledAndOversizeImportsRemovePartialCopies() {
        assertThrows(InputFiles.SizeLimitExceeded.class, () ->
                files.stage(dir,new ByteArrayInputStream(new byte[10]),9,()->false));
        int[] checks={0};
        assertThrows(InputFiles.ReadCanceled.class, () ->
                files.stage(dir,new ByteArrayInputStream(new byte[65536]),65536,()->++checks[0]>1));
        assertThrows(IOException.class, () -> files.stage(dir,new InputStream(){
            public int read() throws IOException { throw new IOException("Disconnected provider"); }
        },100,()->false));
        assertEquals(0,dir.list().length);
    }

    @Test public void largeInputIsReadInBoundedChunks() throws Exception {
        int size=50*1024*1024;
        File staged=files.stage(dir,new InputStream(){
            int left=size;
            public int read(){throw new AssertionError("Expected bulk read");}
            public int read(byte[] buffer,int offset,int count){
                assertTrue(count<=32768);
                if(left==0) return -1;
                int n=Math.min(count,left);
                left-=n;
                return n;
            }
        },size,()->false);
        assertEquals(size,staged.length());
        files.pinBatch(List.of(staged));
        files.release(staged);
        assertTrue(staged.exists());
        files.pinBatch(List.of());
        assertFalse(staged.exists());
    }

    @Test public void restorePreservesOrderDraftAndPendingExport() throws Exception {
        Workspace w=new Workspace(dir);
        File a=files.stage(dir,new ByteArrayInputStream(new byte[]{1}),1,()->false);
        File b=files.stage(dir,new ByteArrayInputStream(new byte[]{2}),1,()->false);
        w.add("image","second.jpg",b,1,1);
        w.add("image","first.jpg",a,1,1);
        w.put("editing",b.getName());
        w.put("draft","Images to PDF");
        w.put("draftImages",2);
        w.put("draftOrientation",1);
        w.put("filename","A & B.pdf");
        File export=File.createTempFile("export-", ".pdf",dir);
        Files.write(export.toPath(),"result".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        w.add("result","output.pdf",export,export.length(),1);
        w.put("pending",export.getName());
        files.retain(a);
        files.retain(b);
        files.close();

        Properties props=new Properties();
        props.putAll(w.state);
        File checkpoint=tmp.newFile("checkpoint.xml");
        try(var out=Files.newOutputStream(checkpoint.toPath())){props.storeToXML(out,"test");}
        props.clear();
        try(var in=Files.newInputStream(checkpoint.toPath())){props.loadFromXML(in);}
        Workspace restored=new Workspace(dir);
        props.forEach((key,value)->restored.put((String)key,value));
        assertEquals(List.of(b,a), restored.read("image",10).stream().map(Workspace.Item::file).collect(java.util.stream.Collectors.toList()));
        assertTrue(restored.matchesDraft(true,List.of(b,a)));
        assertFalse(restored.matchesDraft(true,List.of(a,b)));
        assertFalse(restored.matchesDraft(true,List.of(b)));
        assertEquals("A & B.pdf",restored.get("filename"));
        assertEquals(1,restored.number("draftOrientation",0));
        assertEquals(restored.get("pending"),restored.read("result",10).get(0).file().getName());
        assertFalse(restored.incomplete);
    }

    @Test public void badFilesDoNotHideOtherExportsOrExposeOriginals() throws Exception {
        Workspace w=new Workspace(dir);
        File outside=tmp.newFile("original.pdf");
        File valid=File.createTempFile("export-", ".pdf",dir);
        w.add("result","outside",outside,0,1);
        w.put("result0","../original.pdf");
        w.add("result","truncated",valid,999,1);
        w.add("result","missing",new File(dir,"gone.pdf"),1,1);
        w.add("result","valid",valid,0,1);
        var results=w.read("result",4);
        assertEquals(1,results.size());
        assertEquals("valid",results.get(0).name());
        assertTrue(w.incomplete);
        files.release(outside);
        assertTrue(outside.exists());
    }

    @Test public void watermarkPreservesPlacementAndRejectsWrongDocument() {
        Workspace w=new Workspace(dir);
        w.put("draft","Adjust watermark");
        w.put("editing","original.tmp");
        float[] placement={.12f,.34f,18,.75f};
        w.floats(placement);
        assertArrayEquals(placement,w.floats(),0f);
        assertTrue(w.matchesDraft(false,List.of(new File(dir,"original.tmp"))));
        assertFalse(w.matchesDraft(false,List.of(new File(dir,"other.tmp"))));
        w.put("value0","NaN");
        assertThrows(IllegalArgumentException.class,w::floats);
    }
}
