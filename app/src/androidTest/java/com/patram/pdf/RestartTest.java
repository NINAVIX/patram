package com.patram.pdf;

import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import static org.junit.Assert.*;
import java.util.List;

/** Two independent instrumentation invocations, separated by an external force-stop. */
public class RestartTest {
    @Test public void checkpointAcrossProcesses() throws Exception {
        var context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        var args=InstrumentationRegistry.getArguments();
        String phase=args.getString("phase");
        org.junit.Assume.assumeTrue(phase!=null);
        assertEquals("com.patram.pdf.qa24",context.getPackageName());
        String kind=args.getString("kind");
        var store=new WorkspaceStore(context);
        if("seed".equals(phase)) {
            var file=TemporaryFiles.create(TemporaryFiles.Kind.PATRAM_INPUT,".tmp",store.directory);
            try(var pdf=new com.tom_roush.pdfbox.pdmodel.PDDocument()){
                pdf.addPage(new com.tom_roush.pdfbox.pdmodel.PDPage());
                pdf.save(file);
            }
            var w=new Workspace(store.directory);
            w.add("pdf","restart.pdf",file,file.length(),1);
            w.put("editing",file.getName());
            if("form".equals(kind)){
                w.put("draft",HomeTool.FORM.name);
                w.put("draftField0","Pune");
                w.put("draftField1",true);
            } else if("metadata".equals(kind)){
                w.put("draft",HomeTool.METADATA.name);
                w.put("draftTitle","Test title");
                w.put("draftAuthor","Test author");
            } else {
                w.compression(PdfCompression.Preset.LIGHT,false,6,83);
                w.put("draftAmount","1.75");
            }
            store.save(w);
            assertTrue(context.getSharedPreferences("editor_workspace_v1",0).edit().commit());
            return;
        }
        var loaded=store.load();
        var file=loaded.read("pdf",1).get(0).file();
        var draft=loaded.recoverDraft();
        assertTrue(draft.matchesDraft(false,List.of(file)));
        if("form".equals(kind)){
            assertEquals(HomeTool.FORM.name,draft.get("draft"));
            assertEquals("Pune",draft.get("draftField0"));
            assertEquals("true",draft.get("draftField1"));
        } else if("metadata".equals(kind)){
            assertEquals(HomeTool.METADATA.name,draft.get("draft"));
            assertEquals("Test title",draft.get("draftTitle"));
            assertEquals("Test author",draft.get("draftAuthor"));
        } else {
            assertEquals(6,draft.compressionMode());
            assertEquals(83,draft.compressionQuality());
            assertEquals("1.75",draft.get("draftAmount"));
        }
        store.save(new Workspace(store.directory));
        assertTrue(file.delete());
    }
}
