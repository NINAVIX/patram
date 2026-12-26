package com.patram.pdf;

import android.content.Intent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.*;
import static org.junit.Assert.*;
import java.io.*;
import com.tom_roush.pdfbox.pdmodel.*;

public class FeatureTest {
 final android.app.Instrumentation ins=InstrumentationRegistry.getInstrumentation();
 MergeActivity host;
 @Before public void open(){
    var context=ins.getTargetContext();
    assertEquals("com.patram.pdf.qa24",context.getPackageName());
    host=(MergeActivity)ins.startActivitySync(new Intent(context,MergeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK));
    ins.waitForIdleSync();
 }
 @After public void finish(){ins.runOnMainSync(()->host.finish());}
 <T> T find(View view,Class<T> type){
    if(type.isInstance(view))return type.cast(view);
    if(view instanceof ViewGroup g)for(int i=0;i<g.getChildCount();i++){
        T val=find(g.getChildAt(i),type);
        if(val!=null)return val;
    }
    return null;
 }
 @Test public void undoRedoAndBranch()throws Exception{
    var edit=MergeActivity.class.getDeclaredMethod("editHistory",LinearLayout.class,android.view.View[].class);
    edit.setAccessible(true);
    ins.runOnMainSync(()->{
        var panel=new LinearLayout(host);
        var a=new EditText(host);var b=new EditText(host);
        var box=new CheckBox(host);
        try {edit.invoke(host,panel,new android.view.View[]{a,b,box});}catch(Exception e){throw new AssertionError(e);}
        var bar=(LinearLayout)panel.getChildAt(0);
        var undo=bar.getChildAt(0);var redo=bar.getChildAt(1);
        a.setText("QA");b.setText("title");
        undo.performClick();assertEquals("",b.getText().toString());
        undo.performClick();assertEquals("",a.getText().toString());
        redo.performClick();assertEquals("QA",a.getText().toString());
        b.setText("other");assertFalse(redo.isEnabled());
        box.setChecked(true);
        undo.performClick();assertFalse(box.isChecked());
        redo.performClick();assertTrue(box.isChecked());
    });
 }
 @Test public void pairAndSwitch()throws Exception{
    var worker=new ActivityWorker();
    var f=File.createTempFile("sample",".pdf",host.getCacheDir());
    try(var pdf=new PDDocument()){pdf.addPage(new PDPage());pdf.save(f);}
    var source=new MergeActivity.Source("qa.pdf",f,(int)f.length(),1,null);
    ins.runOnMainSync(()->{
        var ui=new ToolViews(host,new PatramStyle(false),worker);
        var pc=new PageComparison(ui,source,f,0,"Result","QA");
        pc.before=PdfPreview.render(f);
        pc.after=PdfPreview.render(f);
        pc.display();
        var both=find(pc.scroll,CheckBox.class);
        assertNotNull(both);
        both.performClick();
        assertEquals(View.VISIBLE,pc.second.getVisibility());
        assertNotNull(pc.second.getDrawable());
        assertEquals(View.GONE,pc.toggle.getVisibility());
        both.performClick();
        assertEquals(View.GONE,pc.second.getVisibility());
        pc.release();
        var controls=new CompressionPanel(ui,source,host.getCacheDir(),null);
        try{
            var fields=CompressionPanel.class.getDeclaredField("fields");fields.setAccessible(true);
            var root=(View)fields.get(controls);
            var slider=find(root,SeekBar.class);assertNotNull(slider);
            assertEquals(10,slider.getMin());assertEquals(95,slider.getMax());
            assertEquals(7,find(root,Spinner.class).getCount());
            var dialog=CompressionPanel.class.getDeclaredField("dialog");dialog.setAccessible(true);
            ((android.app.Dialog)dialog.get(controls)).dismiss();
        }catch(Exception e){throw new AssertionError(e);}
    });
    worker.finish(null);
 }
}
