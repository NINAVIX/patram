package com.patram.pdf;

import android.app.Instrumentation;
import android.content.DialogInterface;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.MotionEvent;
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
            try(var stream=new com.tom_roush.pdfbox.pdmodel.PDPageContentStream(doc,doc.getPage(0))) {
                stream.beginText();
                stream.setFont(com.tom_roush.pdfbox.pdmodel.font.PDType1Font.HELVETICA,32);
                stream.newLineAtOffset(160,90);
                stream.showText("Patram reader");
                stream.endText();
            }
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
        if(view instanceof TextView text && text.getText().toString().replace("\n"," · ").startsWith(reader.getString(R.string.reader_progress,5,8,"").split("%")[0])) return true;
        if(view instanceof ViewGroup group) for(int i=0;i<group.getChildCount();i++)
            if(hasCounter(group.getChildAt(i))) return true;
        return false;
    }

    @Test public void readerControlsFitAtConfiguredScale() {
        test.runOnMainSync(()->{
            String scale=InstrumentationRegistry.getArguments().getString("fontScale");
            if(scale!=null) assertEquals(Float.parseFloat(scale),reader.getResources().getConfiguration().fontScale,.01f);
            var bounds=new android.graphics.Rect();
            assertTrue(slider().getGlobalVisibleRect(bounds));
            assertEquals(slider().getWidth(),bounds.width());
            assertTrue(bounds.width()>slider().getPaddingLeft()+slider().getPaddingRight());
            var actions=new java.util.ArrayList<View>();
            reader.getWindow().getDecorView().findViewsWithText(actions,
                    reader.getString(R.string.strip_focus),View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
            assertFalse(actions.isEmpty());
            assertTrue(actions.get(0).getGlobalVisibleRect(bounds));
            assertEquals(actions.get(0).getHeight(),bounds.height());
        });
    }

    @Test public void readerExposesLabeledNavigationAndAccessiblePageActions() throws Exception {
        test.runOnMainSync(()->{
            View area=mode(2);
            var info=area.createAccessibilityNodeInfo();
            assertNotNull(info.getContentDescription());
            for(String key:java.util.List.of("previousPage","nextPage","indicator")) {
                View control=(View)field(reader,key);
                assertTrue(control.isShown());
                assertFalse(android.text.TextUtils.isEmpty(control.getContentDescription()));
                assertTrue(control.getWidth()>=Math.round(48*reader.getResources().getDisplayMetrics().density));
                assertTrue(control.getHeight()>=Math.round(48*reader.getResources().getDisplayMetrics().density));
            }
            assertFalse(((View)field(reader,"previousPage")).isEnabled());
            assertTrue(((View)field(reader,"nextPage")).isEnabled());
            for(int id:new int[]{R.string.strip_next,R.string.strip_previous}) {
                var action=area.createAccessibilityNodeInfo().getActionList().stream()
                        .filter(a->reader.getString(id).equals(String.valueOf(a.getLabel())))
                        .findFirst().orElseThrow(AssertionError::new);
                assertTrue(area.performAccessibilityAction(action.getId(),null));
                assertEquals(id==R.string.strip_next?2:0,slider().getProgress());
            }
            assertEquals(7,slider().getMax());
            assertNotNull(slider().createAccessibilityNodeInfo().getRangeInfo());
        });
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

    @Test public void stripNavigatesAndReturnsAfterFocus() throws Exception {
        var field=ReaderActivity.class.getDeclaredField("strip");
        field.setAccessible(true);
        var list=(androidx.recyclerview.widget.RecyclerView)field.get(reader);
        await(()->list.findViewHolderForAdapterPosition(1)!=null);
        test.runOnMainSync(()->{
            assertEquals(8,list.getAdapter().getItemCount());
            assertTrue(list.findViewHolderForAdapterPosition(1).itemView.performClick());
        });
        await(()->slider().getProgress()==1);
        test.runOnMainSync(()->{
            var matches=new java.util.ArrayList<View>();
            reader.getWindow().getDecorView().findViewsWithText(matches,
                    reader.getString(R.string.strip_focus),View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
            assertTrue(matches.get(0).performClick());
            assertFalse(list.isShown());
            reader.getOnBackPressedDispatcher().onBackPressed();
        });
        await(()->list.isShown() && list.findViewHolderForAdapterPosition(1)!=null &&
                list.findViewHolderForAdapterPosition(1).itemView.isSelected());
    }

    private static Object field(Object host,String name) {
        try {
            var f=host.getClass().getDeclaredField(name);
            f.setAccessible(true);
            return f.get(host);
        } catch(ReflectiveOperationException e) { throw new AssertionError(e); }
    }

    private View mode(int columns) {
        var prefs=reader.getPreferences(0);
        int old=prefs.getInt("reading_columns",0);
        try {
            var set=ReaderActivity.class.getDeclaredMethod("setReadingMode",int.class);
            set.setAccessible(true);
            set.invoke(reader,columns);
            return (View)field(reader,"image");
        } catch(ReflectiveOperationException e) { throw new AssertionError(e); }
        finally { prefs.edit().putInt("reading_columns",old).apply(); }
    }

    private static void touch(View v,long start,int ms,int action,float x,float y) {
        MotionEvent e=MotionEvent.obtain(start,start+ms,action,x*v.getWidth(),y*v.getHeight(),0);
        try { assertTrue(v.dispatchTouchEvent(e)); } finally { e.recycle(); }
    }

    @Test public void swipeAndButtonsUseTheSameSpreadBoundaries() {
        test.runOnMainSync(()->{
            View v=mode(2);
            View back=(View)field(reader,"previousPage"), next=(View)field(reader,"nextPage");
            assertFalse(back.isEnabled());
            long t=android.os.SystemClock.uptimeMillis();
            touch(v,t,0,MotionEvent.ACTION_DOWN,.8f,.5f);
            touch(v,t,50,MotionEvent.ACTION_MOVE,.5f,.5f);
            touch(v,t,100,MotionEvent.ACTION_UP,.2f,.5f);
            assertEquals(2,slider().getProgress());
            next.performClick();
            assertEquals(4,slider().getProgress());
            next.performClick();
            assertEquals(6,slider().getProgress());
            assertFalse(next.isEnabled());
            back.performClick();
            assertEquals(4,slider().getProgress());
        });
    }

    @Test public void doubleTapZoomAndDragPanSurviveViewportRestore() {
        test.runOnMainSync(()->{
            View v=mode(1);
            long t=android.os.SystemClock.uptimeMillis();
            for(int n=0;n<2;n++) {
                touch(v,t+n*100,0,MotionEvent.ACTION_DOWN,.5f,.5f);
                touch(v,t+n*100,30,MotionEvent.ACTION_UP,.5f,.5f);
            }
            assertTrue((float)field(v,"zoom")>1);
            touch(v,t+500,0,MotionEvent.ACTION_DOWN,.7f,.5f);
            touch(v,t+500,60,MotionEvent.ACTION_MOVE,.3f,.5f);
            touch(v,t+500,120,MotionEvent.ACTION_UP,.2f,.5f);
            float x=(float)field(v,"panX");
            assertTrue(x<0);
            assertEquals(0,slider().getProgress());
            try {
                var save=v.getClass().getDeclaredMethod("capture",Bundle.class);
                var restore=v.getClass().getDeclaredMethod("restore",Bundle.class);
                save.setAccessible(true);
                restore.setAccessible(true);
                Bundle b=new Bundle();
                save.invoke(v,b);
                mode(1);
                restore.invoke(v,b);
                assertEquals(x,(float)field(v,"panX"),.01);
                assertEquals(2.5f,(float)field(v,"zoom"),.01);
            } catch(ReflectiveOperationException e) { throw new AssertionError(e); }
        });
    }

    @Test public void changingProgressKeepsSliderAndViewportStable() throws Exception {
        test.runOnMainSync(()->mode(0));
        await(()->slider().getWidth()>0 && ((TextView)field(reader,"indicator")).getLineCount()>0);
        test.waitForIdleSync();
        var bounds=new android.graphics.Rect();
        int[] height={0};
        test.runOnMainSync(()->{
            slider().getHitRect(bounds);
            height[0]=((View)field(reader,"image")).getHeight();
        });
        for(String percent:new String[]{"9","9.99","10","99.99","100"}) {
            test.runOnMainSync(()->{
                TextView label=(TextView)field(reader,"indicator");
                boolean stacked=(boolean)field(reader,"stackedProgress");
                label.setText(reader.getString(stacked?R.string.reader_progress_stacked:R.string.reader_progress,3,8,percent));
            });
            test.waitForIdleSync();
            test.runOnMainSync(()->{
                var current=new android.graphics.Rect();
                slider().getHitRect(current);
                assertEquals(bounds,current);
                assertEquals(height[0],((View)field(reader,"image")).getHeight());
            });
        }
    }

    @Test public void dragScrollsContinuousReader() {
        test.runOnMainSync(()->{
            View v=mode(0);
            long t=android.os.SystemClock.uptimeMillis();
            touch(v,t,0,MotionEvent.ACTION_DOWN,.5f,.85f);
            touch(v,t,80,MotionEvent.ACTION_MOVE,.5f,.25f);
            touch(v,t,150,MotionEvent.ACTION_UP,.5f,.2f);
            assertTrue((double)field(v,"position")>0);
        });
    }

    @Test public void longPressSelectsOnlyTouchedWord() throws Exception {
        test.runOnMainSync(()->mode(1));
        await(()->((android.util.LruCache<?,?>)field(reader,"pages")).snapshot().containsKey(0));
        View v=(View)field(reader,"image");
        long t=android.os.SystemClock.uptimeMillis();
        test.runOnMainSync(()->touch(v,t,0,MotionEvent.ACTION_DOWN,.32f,.5f));
        try {
            await(()->field(v,"selected")!=null);
            test.runOnMainSync(()->assertEquals("Patram",((TextMap)field(v,"selected")).selected()));
        } finally {
            test.runOnMainSync(()->touch(v,t,(int)(android.os.SystemClock.uptimeMillis()-t),
                    MotionEvent.ACTION_UP,.32f,.5f));
        }
    }

    @Test public void readingModesKeepPageAndChangeVisiblePair() throws Exception {
        var mode=ReaderActivity.class.getDeclaredMethod("setReadingMode",int.class);
        mode.setAccessible(true);
        var go=ReaderActivity.class.getDeclaredMethod("go",int.class);
        go.setAccessible(true);
        var field=ReaderActivity.class.getDeclaredField("image");
        field.setAccessible(true);
        var visible=field.getType().getDeclaredMethod("visiblePages");
        visible.setAccessible(true);
        test.runOnMainSync(()->{
            var prefs=reader.getPreferences(0);
            int previous=prefs.getInt("reading_columns",0);
            try {
                go.invoke(reader,5);
                for(int columns:new int[]{2,1,0}) {
                    mode.invoke(reader,columns);
                    assertEquals(columns,prefs.getInt("reading_columns",-1));
                    assertEquals(5,slider().getProgress());
                    var pages=(java.util.List<?>)visible.invoke(field.get(reader));
                    assertTrue(pages.contains(5));
                    if(columns==2) assertEquals(java.util.Arrays.asList(4,5),pages);
                    if(columns==1) assertEquals(java.util.Collections.singletonList(5),pages);
                }
            } catch(ReflectiveOperationException e) { throw new AssertionError(e); }
            finally { prefs.edit().putInt("reading_columns",previous).apply(); }
        });
    }

    @Test public void readerDrawersRenderAndNavigate() throws Exception {
        Assume.assumeTrue(android.os.Build.VERSION.SDK_INT>=29);
        var open=ReaderActivity.class.getDeclaredMethod("browse");
        open.setAccessible(true);
        {
            test.runOnMainSync(()->{
                try {open.invoke(reader);}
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
                assertEquals(1,grid.getNumColumns());
                assertTrue(grid.getChildAt(1).performClick());
            });
            await(()->slider().getProgress()==(1));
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

    @Test public void closingReaderStopsBrowserWorker() throws Exception {
        var open=ReaderActivity.class.getDeclaredMethod("browse");
        var field=ReaderActivity.class.getDeclaredField("browserWorker");
        open.setAccessible(true);
        field.setAccessible(true);
        var queue=new java.util.concurrent.atomic.AtomicReference<ActivityWorker>();
        test.runOnMainSync(()->{
            try {
                open.invoke(reader);
                queue.set((ActivityWorker)field.get(reader));
                reader.finish();
            }catch(ReflectiveOperationException e){throw new AssertionError(e);}
        });
        await(()->reader.isDestroyed() && queue.get().closed());
    }

    @Test public void disabledAutomaticCleanupKeepsExpiredFiles() throws Exception {
        var prefs=PrivateStorage.maintenance(reader);
        boolean had=prefs.contains("cleanup"),old=PrivateStorage.automaticEnabled(reader);
        File sample=File.createTempFile("compressed-trial-",".pdf",reader.getCacheDir());
        try {
            java.nio.file.Files.write(sample.toPath(),new byte[]{1,2,3});
            assertTrue(sample.setLastModified(System.currentTimeMillis()-3*TemporaryFiles.DAY));
            prefs.edit().putBoolean("cleanup",false).apply();
            PrivateStorage.inspect(reader,true,true);
            assertTrue(sample.exists());
            assertTrue(PrivateStorage.inspect(reader,false,false).available>=3);
        } finally {
            sample.delete();
            if(had)prefs.edit().putBoolean("cleanup",old).apply();
            else prefs.edit().remove("cleanup").apply();
        }
    }
}
