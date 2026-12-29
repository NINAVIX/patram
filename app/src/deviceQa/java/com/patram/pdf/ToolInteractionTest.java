package com.patram.pdf;

import android.app.Instrumentation;
import android.content.Intent;
import android.view.*;
import android.widget.*;
import android.graphics.*;
import androidx.test.platform.app.InstrumentationRegistry;
import com.tom_roush.pdfbox.pdmodel.*;
import java.io.File;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.*;
import static org.junit.Assert.*;

/** Exercises the preview dialogs with generated files in the isolated QA package. */
@android.annotation.TargetApi(29)
public class ToolInteractionTest {
    final Instrumentation ins=InstrumentationRegistry.getInstrumentation();
    MergeActivity host;
    File pdf;
    ToolViews ui;
    MergeActivity.Source source;
    final ActivityWorker worker=new ActivityWorker();

    @Before public void open() throws Exception {
        Assume.assumeTrue(android.os.Build.VERSION.SDK_INT>=29);
        var context=ins.getTargetContext();
        assertEquals("com.patram.pdf.qa24",context.getPackageName());
        host=(MergeActivity)ins.startActivitySync(new Intent(context,MergeActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK));
        ins.waitForIdleSync();
        ui=new ToolViews(host,new PatramStyle(false),worker);
        pdf=File.createTempFile("sample",".pdf",host.getCacheDir());
        try(var doc=new PDDocument()){
            doc.addPage(new PDPage());
            doc.addPage(new PDPage(com.tom_roush.pdfbox.pdmodel.common.PDRectangle.A5));
            doc.save(pdf);
        }
        source=new MergeActivity.Source("test.pdf",pdf,(int)pdf.length(),2,null);
    }

    @After public void close() {
        worker.cancel();
        if(host!=null) ins.runOnMainSync(host::finish);
        ins.waitForIdleSync();
        if(pdf!=null) pdf.delete();
    }

    View find(View v,String name){
        if(v instanceof TextView tv && name.contentEquals(tv.getText()))return v;
        if(name.equals(v.getContentDescription()))return v;
        if(v instanceof ViewGroup group) for(int i=0;i<group.getChildCount();i++){
            var match=find(group.getChildAt(i),name);
            if(match!=null)return match;
        }
        return null;
    }

    View await(int id,Object...args) throws Exception {
        String name=host.getString(id,args);
        var result=new AtomicReference<View>();
        for(int i=0;i<80;i++){
            ins.runOnMainSync(()->{
                for(View root:android.view.inspector.WindowInspector.getGlobalWindowViews()){
                    View v=find(root,name);
                    if(v!=null && v.isShown() && v.getWidth()>0)result.set(v);
                }
            });
            if(result.get()!=null)return result.get();
            Thread.sleep(60);
        }
        throw new AssertionError(name);
    }

    @Test public void previewBothBatchPages() throws Exception {
        ins.runOnMainSync(()->BatchController.preview(ui,new PdfBatch.Entry(0,"result.pdf",pdf,null)));
        await(R.string.page_ready,1,2);
        View next=await(R.string.compare_next);
        ins.runOnMainSync(()->assertTrue(next.performClick()));
        await(R.string.page_ready,2,2);
        ins.runOnMainSync(()->assertFalse(next.isEnabled()));
    }

    @Test public void customGoalSurvivesReopen() throws Exception {
        var w=new Workspace(host.getCacheDir());
        w.compression(PdfCompression.Preset.LIGHT,false,6,83);
        w.put("draftAmount","1.75");
        ins.runOnMainSync(()->new CompressionPanel(ui,source,host.getCacheDir(),w.recoverDraft()));
        await(R.string.goal_mb);
        await(R.string.target_already_met);
    }

    @Test public void linkedComparisonZoom() throws Exception {
        ins.runOnMainSync(()->{
            var left=new ImageView(host);
            var right=new ImageView(host);
            for(var image:List.of(left,right)){
                image.setImageBitmap(Bitmap.createBitmap(300,400,Bitmap.Config.ARGB_8888));
                image.layout(0,0,300,400);
            }
            var parent=new FrameLayout(host);
            parent.addView(left);parent.addView(right);
            var zoom=new ComparisonZoom(left,right);
            long t=android.os.SystemClock.uptimeMillis();
            for(int i=0;i<2;i++){
                touch(right,t+i*100,0,MotionEvent.ACTION_DOWN,150,200);
                touch(right,t+i*100,30,MotionEvent.ACTION_UP,150,200);
            }
            assertFalse(left.getImageMatrix().isIdentity());
            Matrix before=new Matrix(left.getImageMatrix());
            touch(left,t+500,0,MotionEvent.ACTION_DOWN,150,200);
            touch(left,t+500,60,MotionEvent.ACTION_MOVE,55,100);
            touch(left,t+500,100,MotionEvent.ACTION_UP,55,100);
            assertNotEquals(before,left.getImageMatrix());
            assertEquals(left.getImageMatrix(),right.getImageMatrix());
            zoom.reset();
            assertEquals(ImageView.ScaleType.FIT_CENTER,right.getScaleType());
        });
    }

    private static void touch(View view,long start,long delay,int action,float x,float y) {
        MotionEvent event=MotionEvent.obtain(start,start+delay,action,x,y,0);
        try { assertTrue(view.dispatchTouchEvent(event)); } finally { event.recycle(); }
    }

    @Test public void optInSignature() throws Exception {
        var library=new SignatureLibrary(host);
        var before=library.keys();
        Assume.assumeTrue(before.size()<10);
        try {
            ins.runOnMainSync(()->new SignaturePanel(ui,source,List.of(),null));
            View pad=await(R.string.ui_signature_drawing_area);
            var remember=(CheckBox)await(R.string.signature_keep);
            View place=await(R.string.ui_place_signature);
            ins.runOnMainSync(()->{
                assertFalse(remember.isChecked());
                long t=android.os.SystemClock.uptimeMillis();
                for(int i=0;i<3;i++){
                    var e=MotionEvent.obtain(t,t+30*i,new int[]{0,2,1}[i],30+i*60,30+i*20,0);
                    pad.dispatchTouchEvent(e);
                    e.recycle();
                }
                remember.performClick();
                place.performClick();
            });
            QaSupport.await("saved signature",()->library.keys().size()==before.size()+1);
            var added=library.keys();
            added.removeAll(before);
            assertEquals(1,added.size());
            byte[] png=library.read(added.get(0));
            Bitmap signature=BitmapFactory.decodeByteArray(png,0,png.length);
            assertNotNull(signature);
            assertTrue(signature.getWidth()>100);
            signature.recycle();
        } finally {
            for(String key:library.keys())if(!before.contains(key))library.delete(key);
        }
    }
}

