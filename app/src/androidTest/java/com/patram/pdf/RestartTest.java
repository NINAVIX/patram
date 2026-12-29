package com.patram.pdf;

import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import static org.junit.Assert.*;
import java.util.List;
import android.content.Intent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import androidx.appcompat.app.AlertDialog;
import com.tom_roush.pdfbox.pdmodel.interactive.form.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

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
        com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(context);
        boolean editor="form".equals(kind) || "metadata".equals(kind);
        if("seed".equals(phase)) {
            var file=TemporaryFiles.create(TemporaryFiles.Kind.PATRAM_INPUT,".tmp",store.directory);
            try(var pdf=new com.tom_roush.pdfbox.pdmodel.PDDocument()){
                pdf.addPage(new com.tom_roush.pdfbox.pdmodel.PDPage());
                if ("form".equals(kind)) {
                    var form=new PDAcroForm(pdf);
                    pdf.getDocumentCatalog().setAcroForm(form);
                    form.setNeedAppearances(true);
                    var city=new PDTextField(form);
                    city.setPartialName("City");
                    var check=new PDCheckBox(form);
                    check.setPartialName("Approved");
                    var secret=new PDTextField(form);
                    secret.setPartialName("Password");
                    secret.setPassword(true);
                    form.getFields().addAll(List.of(city,check,secret));
                }
                pdf.save(file);
            }
            var w=new Workspace(store.directory);
            w.add("pdf","restart.pdf",file,file.length(),1);
            if(!editor){
                w.put("editing",file.getName());
                w.compression(PdfCompression.Preset.LIGHT,false,6,83);
                w.put("draftAmount","1.75");
            }
            store.save(w);
            if (editor) interruptExport(file,"form".equals(kind),store);
            assertTrue(context.getSharedPreferences("editor_workspace_v1",0).edit().commit());
            return;
        }
        var loaded=store.load();
        var file=loaded.read("pdf",1).get(0).file();
        var draft=loaded.recoverDraft();
        assertTrue(draft.matchesDraft(false,List.of(file)));
        if (editor) verifyReopened("form".equals(kind));
        if("form".equals(kind)){
            assertEquals(DraftKind.FORM,draft.kind());
            assertEquals("Pune",draft.get("draftField0"));
            assertEquals("true",draft.get("draftField1"));
            assertFalse(draft.state.containsKey("draftField2"));
        } else if("metadata".equals(kind)){
            assertEquals(DraftKind.METADATA,draft.kind());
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

    private final android.app.Instrumentation test=InstrumentationRegistry.getInstrumentation();

    private MergeActivity launch() {
        return (MergeActivity)test.startActivitySync(new Intent(test.getTargetContext(),MergeActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK));
    }

    private static Object field(MergeActivity activity,String name) {
        try {
            Object owner=name.equals("trackedEditor")?activity.drafts:activity;
            var f=owner.getClass().getDeclaredField(name);
            f.setAccessible(true);
            return f.get(owner);
        } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
    }

    private void await(java.util.function.BooleanSupplier ready) throws Exception {
        long end=android.os.SystemClock.elapsedRealtime()+15000;
        while(android.os.SystemClock.elapsedRealtime()<end) {
            boolean[] done={false};
            test.runOnMainSync(()->done[0]=ready.getAsBoolean());
            if(done[0]) return;
            Thread.sleep(40);
        }
        fail("Timed out waiting for editor state");
    }

    private static <T> void collect(View v,Class<T> type,List<T> results) {
        if(type.isInstance(v)) results.add(type.cast(v));
        if(v instanceof ViewGroup g) for(int i=0;i<g.getChildCount();i++) collect(g.getChildAt(i),type,results);
    }

    private void checkEditor(MergeActivity activity,boolean form,boolean write) throws Exception {
        await(()->field(activity,"trackedEditor") instanceof AlertDialog dialog && dialog.isShowing());
        test.runOnMainSync(()->{
            var dialog=(AlertDialog)field(activity,"trackedEditor");
            var root=dialog.getWindow().getDecorView();
            var inputs=new java.util.ArrayList<EditText>();
            collect(root,EditText.class,inputs);
            assertEquals(2,inputs.size());
            if(write) {
                inputs.get(0).setText(form?"Pune":"Test title");
                inputs.get(1).setText(form?"private-value":"Test author");
            } else {
                assertEquals(form?"Pune":"Test title",inputs.get(0).getText().toString());
                assertEquals(form?"":"Test author",inputs.get(1).getText().toString());
            }
            if(form) {
                var boxes=new java.util.ArrayList<android.widget.CheckBox>();
                collect(root,android.widget.CheckBox.class,boxes);
                if(write) boxes.get(0).setChecked(true);
                assertTrue(boxes.get(0).isChecked());
            }
            if(!write) dialog.dismiss();
        });
    }

    private void interruptExport(java.io.File file,boolean form,WorkspaceStore store) throws Exception {
        var activity=launch();
        var open=form?MergeActivity.class.getDeclaredMethod("chooseForm"):
                MergeActivity.class.getDeclaredMethod("readMetadata",java.io.File.class);
        open.setAccessible(true);
        test.runOnMainSync(()->{
            try { open.invoke(activity,form?new Object[0]:new Object[]{file}); }
            catch(ReflectiveOperationException e) { throw new AssertionError(e); }
        });
        checkEditor(activity,form,true);
        // Stop the serial worker before the export can race the cancellation or failure.
        var gate=new CountDownLatch(1);
        var hidden=new java.io.File(file.getParentFile(),file.getName()+".hidden");
        ((ActivityWorker)field(activity,"worker")).execute(()->{
            try { gate.await(15,TimeUnit.SECONDS); }
            catch(InterruptedException e) { Thread.currentThread().interrupt(); }
        });
        try {
            test.runOnMainSync(()->{
                var dialog=(AlertDialog)field(activity,"trackedEditor");
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
                if(form) ((AlertDialog)field(activity,"workDialog")).getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
            });
            assertEquals(form?"Pune":"Test title",store.load().get(form?"draftField0":"draftTitle"));
            assertFalse(store.load().state.containsValue("private-value"));
            if(!form) assertTrue(file.renameTo(hidden));
        } finally { gate.countDown(); }
        try { await(()->activity.drafts.pending()!=null); }
        finally { if(hidden.exists()) assertTrue(hidden.renameTo(file)); }
        test.runOnMainSync(activity::checkpoint);
    }

    private void verifyReopened(boolean form) throws Exception {
        var activity=launch();
        var automation=test.getUiAutomation();
        String label=activity.getString(R.string.ui_continue_editing_label);
        var gate=new CountDownLatch(1);
        if(form) ((ActivityWorker)field(activity,"worker")).execute(()->{
            try { gate.await(20,TimeUnit.SECONDS); }
            catch(InterruptedException e) { Thread.currentThread().interrupt(); }
        });
        long end=android.os.SystemClock.elapsedRealtime()+10000;
        while(android.os.SystemClock.elapsedRealtime()<end) {
            var root=automation.getRootInActiveWindow();
            if(root!=null && root.findAccessibilityNodeInfosByText(label).stream().anyMatch(
                    n->n.isClickable() && n.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK))) break;
            Thread.sleep(60);
        }
        if(form) {
            try {
                await(()->Boolean.TRUE.equals(field(activity,"busy")));
                test.runOnMainSync(activity::checkpoint);
                assertEquals("Pune",new WorkspaceStore(activity).load().get("draftField0"));
            } finally { gate.countDown(); }
        }
        checkEditor(activity,form,false);
        test.runOnMainSync(activity::finish);
        test.waitForIdleSync();
    }
}
