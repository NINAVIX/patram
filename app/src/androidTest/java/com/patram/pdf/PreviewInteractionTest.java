package com.patram.pdf;

import android.app.Instrumentation;
import android.content.DialogInterface;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.FileProvider;
import androidx.test.platform.app.InstrumentationRegistry;
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.PDPage;
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle;
import java.io.File;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.*;
import static org.junit.Assert.*;

public class PreviewInteractionTest {
    private final Instrumentation test=InstrumentationRegistry.getInstrumentation();
    private ReaderActivity reader;
    private File pdf;

    @Before public void openMixedPages() throws Exception {
        var context=test.getTargetContext();
        PDFBoxResourceLoader.init(context);
        File dir=new File(context.getFilesDir(),"reader");
        assertTrue(dir.isDirectory() || dir.mkdirs());
        pdf=File.createTempFile("selected-",".pdf",dir);
        try (var doc=new PDDocument()) {
            for(int i=0;i<8;i++) doc.addPage(new PDPage(i%2==0 ? new PDRectangle(640,200) : PDRectangle.A4));
            doc.save(pdf);
        }
        var uri=FileProvider.getUriForFile(context,context.getPackageName()+".files",pdf);
        reader=(ReaderActivity)test.startActivitySync(new Intent(context,ReaderActivity.class)
                .setDataAndType(uri,"application/pdf").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        await(()->slider()!=null && slider().getMax()==7);
    }

    @After public void close() {
        if(reader!=null) test.runOnMainSync(reader::finish);
        test.waitForIdleSync();
        if(pdf!=null) pdf.delete();
    }

    private void await(java.util.function.BooleanSupplier predicate) throws Exception {
        AtomicBoolean ready=new AtomicBoolean();
        for(int i=0;i<100;i++) {
            test.runOnMainSync(()->ready.set(predicate.getAsBoolean()));
            if(ready.get()) return;
            Thread.sleep(50);
        }
        fail("Expected UI state did not appear");
    }

    private SeekBar slider() { return find(reader.getWindow().getDecorView()); }
    private SeekBar find(View view) {
        if(view instanceof SeekBar bar) return bar;
        if(view instanceof ViewGroup group) for(int i=0;i<group.getChildCount();i++) {
            SeekBar found=find(group.getChildAt(i));
            if(found!=null) return found;
        }
        return null;
    }

    private boolean hasCounter(View view) {
        if(view instanceof TextView text && reader.getString(R.string.reader_progress,5,8,62).contentEquals(text.getText())) return true;
        if(view instanceof ViewGroup group) for(int i=0;i<group.getChildCount();i++)
            if(hasCounter(group.getChildAt(i))) return true;
        return false;
    }

    @Test public void sliderNavigatesToLandscapePage() throws Exception {
        test.runOnMainSync(()->{
            Bundle args=new Bundle();
            args.putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE,4f);
            assertTrue(slider().performAccessibilityAction(
                    AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.getId(),args));
        });
        await(()->slider().getProgress()==4 && hasCounter(reader.getWindow().getDecorView()));
        test.waitForIdleSync();
        test.runOnMainSync(()->assertEquals(4,slider().getProgress()));
    }

    private android.widget.GridView gridIn(View v) {
        if(v instanceof android.widget.GridView g)return g;
        if(v instanceof ViewGroup group)for(int i=0;i<group.getChildCount();i++){
            var grid=gridIn(group.getChildAt(i));
            if(grid!=null)return grid;
        }
        return null;
    }

    @Test public void readerDrawersRenderAndNavigate() throws Exception {
        Assume.assumeTrue(android.os.Build.VERSION.SDK_INT>=29);
        var open=ReaderActivity.class.getDeclaredMethod("browse",boolean.class);
        open.setAccessible(true);
        for(boolean spread:new boolean[]{false,true}){
            test.runOnMainSync(()->{
                try {open.invoke(reader,spread);}
                catch(Exception e){throw new AssertionError(e);}
            });
            var current=new java.util.concurrent.atomic.AtomicReference<android.widget.GridView>();
            await(()->{
                for(View root:android.view.inspector.WindowInspector.getGlobalWindowViews()){
                    var grid=gridIn(root);
                    if(grid==null || grid.getChildCount()<2)continue;
                    var cell=(ViewGroup)grid.getChildAt(1);
                    if(((android.widget.ImageView)cell.getChildAt(0)).getDrawable()==null)continue;
                    current.set(grid);
                    return true;
                }
                return false;
            });
            test.runOnMainSync(()->{
                var grid=current.get();
                assertEquals(spread?2:1,grid.getNumColumns());
                assertTrue(grid.getChildAt(spread?0:1).performClick());
            });
            await(()->slider().getProgress()==(spread?0:1));
        }
    }

    @Test public void previewPreservesValidationAndDismissActions() throws Exception {
        AlertDialog[] dialog=new AlertDialog[1];
        AtomicBoolean accepted=new AtomicBoolean();
        test.runOnMainSync(()->{
            var scroll=new ScrollView(reader);
            scroll.addView(new TextView(reader));
            var preview=PatramDialog.preview(reader,new PatramStyle(false))
                    .setTitle(R.string.compression_preview).setView(scroll)
                    .setNegativeButton(android.R.string.cancel,null)
                    .setNeutralButton(R.string.export_options,null)
                    .setPositiveButton(R.string.compression_save,(d,b)->accepted.set(true)).create();
            dialog[0]=preview;
            preview.show();
            preview.getButton(DialogInterface.BUTTON_POSITIVE).setEnabled(false);
        });
        await(()->dialog[0].getButton(-1).isShown() && dialog[0].getButton(-1).getWidth()>0);
        test.runOnMainSync(()->{
            var preview=dialog[0];
            var save=preview.getButton(-1);
            assertFalse(save.isEnabled());
            assertTrue(preview.getButton(-2).isShown());
            assertTrue(preview.getButton(-3).isShown());
            save.setEnabled(true);
            save.performClick();
        });
        await(()->accepted.get() && !dialog[0].isShowing());
    }
}
