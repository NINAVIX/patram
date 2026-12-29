package com.patram.pdf;

import java.io.*;
import java.nio.file.Files;
import java.util.List;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class EditorControllerTest {
    @Rule public TemporaryFolder tmp=new TemporaryFolder();

    @Test public void migratesEveryLegacyEditorWithoutChangingItsPayload() {
        String[][] examples={
                {"Fill PDF form","FORM"},{"Edit metadata","METADATA"},{"Compress PDF","COMPRESS"},
                {"Crop PDF","CROP"},{"Remove pages","REMOVE"},{"Extract pages","EXTRACT"},
                {"Images to PDF","IMAGES"},{"Add text","TEXT"},{"Watermark PDF","WATERMARK"},
                {"Add page numbers","NUMBERS"},{"PDF to JPG","JPG"},{"Split","SPLIT"},
                {"Rotate","ROTATE"},{"Organize","ORGANIZE"},{"Draw signature","DRAW_SIGNATURE"},
                {"Place signature","PLACE_SIGNATURE"},{"Adjust watermark","ADJUST_WATERMARK"},
                {"Adjust text","ADJUST_TEXT"},{"Adjust numbers","ADJUST_NUMBERS"}
        };
        assertEquals(DraftKind.values().length,examples.length);
        for(String[] pair:examples) {
            Workspace old=new Workspace(tmp.getRoot());
            old.put("draft",pair[0]);
            old.put("draftText","Keep this");
            old.put("editing","selected.tmp");
            old.put("draftImages",1);
            old.put("sizeMode",4);
            old.put("jpegQuality",82);
            old.put("filename","outside draft");
            Workspace migrated=old.recoverDraft();
            assertEquals(pair[1],migrated.get("draft"));
            assertEquals(2,migrated.number("draftVersion",0));
            assertEquals("Keep this",migrated.get("draftText"));
            assertEquals("",migrated.get("filename"));
            assertTrue(migrated.matchesDraft(pair[1].equals("IMAGES"),List.of(new File("selected.tmp"))));
            assertEquals(migrated.state,migrated.recoverDraft().state);
            if(migrated.kind()==DraftKind.COMPRESS) {
                assertEquals(4,migrated.compressionMode());
                assertEquals(82,migrated.compressionQuality());
            }
        }
    }

    @Test public void rejectsUnknownSchemasAndMismatchedIdentifiers() {
        Workspace w=new Workspace(tmp.getRoot());
        w.draft(DraftKind.FORM);
        w.put("editing","a");
        for(String version:List.of("1","3","bad")) {
            w.put("draftVersion",version);
            assertFalse(w.matchesDraft(false,List.of(new File("a"))));
        }
        w.put("draftVersion",2);
        w.put("draft","Fill PDF form");
        assertNull(w.kind());
        w.put("direct","Remove password");
        assertEquals(HomeTool.UNLOCK,w.directTool());
        w.put("direct","REPAIR");
        assertEquals(HomeTool.REPAIR,w.directTool());
        w.put("direct","MERGE");
        assertNull(w.directTool());
    }

    @Test public void failedWritesLeaveNoPartialOutputAndReportOnce() throws Exception {
        var failures=new java.util.ArrayList<Exception>();
        ExportController.run(Runnable::run,tmp.getRoot(),(file,progress)->{
            Files.write(file.toPath(),new byte[]{1});
            throw new InterruptedIOException();
        },()->true,n->fail(),file->fail(),failures::add);
        assertEquals(1,failures.size());
        assertTrue(failures.get(0) instanceof InterruptedIOException);
        assertEquals(0,tmp.getRoot().list().length);
    }

    @Test public void canceledShareRetainsOriginalAndRemovesPreview() throws Exception {
        File original=tmp.newFile();
        byte[] bytes=new byte[80000];
        Files.write(original.toPath(),bytes);
        var item=new Workspace.Item("result.pdf",original,bytes.length,1);
        int[] reads={0};
        assertThrows(InterruptedIOException.class,()->ExportController.preview(tmp.getRoot(),item,()->++reads[0]>1));
        assertEquals(0,new File(tmp.getRoot(),"exports").list().length);
        assertArrayEquals(bytes,Files.readAllBytes(original.toPath()));
        File copy=ExportController.preview(tmp.getRoot(),item,()->false);
        assertNotEquals(original,copy);
        assertArrayEquals(bytes,Files.readAllBytes(copy.toPath()));
    }
}
