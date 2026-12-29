package com.patram.pdf;
import android.app.*;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.content.*;
import android.graphics.*;
import android.view.accessibility.*;
import androidx.test.platform.app.InstrumentationRegistry;
import com.tom_roush.pdfbox.pdmodel.*;
import com.tom_roush.pdfbox.pdmodel.interactive.form.*;
import java.io.*;
import java.util.*;
import org.junit.*;
import static org.junit.Assert.*;
public class MenuTest {
 final Instrumentation ins=InstrumentationRegistry.getInstrumentation();
 final Context c=ins.getTargetContext();
 private boolean matches(HomeTool tool,AccessibilityNodeInfo root,String name) {
     if(root==null)return false;
     String pkg=String.valueOf(root.getPackageName());
     if(tool==HomeTool.REPAIR || tool==HomeTool.UNLOCK || tool==HomeTool.IMAGES)
         return pkg.contains("documentsui") || (tool==HomeTool.IMAGES && (pkg.contains("photopicker") || pkg.contains("providers.media")));
     if(tool==HomeTool.PRINT) return QaSupport.printPreview(root,2);
     if(!c.getPackageName().equals(pkg))return false;
     if(tool==HomeTool.VIEWER) return QaSupport.has(root,name) && QaSupport.has(root,c.getString(R.string.reader_ui_position));
     return QaSupport.has(root,c.getString(titleFor(tool))) && !QaSupport.has(root,"Search PDF tools");
 }
 private int titleFor(HomeTool tool) {
     return switch(tool) {
         case MERGE -> R.string.grid_merge;
         case WATERMARK -> R.string.mark_type;
         case BOOKMARKS -> R.string.book_title;
         case GRAYSCALE -> R.string.ui_grayscale_copy;
         case ZIP -> R.string.archive_title;
         case EXTRACTIMAGES, EXPORTTEXT -> R.string.export_ready;
         case BATCH -> R.string.batch_menu;
         default -> tool.titleRes;
     };
 }

 // Before API 29 there is no public WindowInspector. Inspect only this QA process.
 @SuppressWarnings("unchecked")
 private List<View> roots() {
     if(android.os.Build.VERSION.SDK_INT>=29)
         return android.view.inspector.WindowInspector.getGlobalWindowViews();
     try {
         var cls=Class.forName("android.view.WindowManagerGlobal");
         var instance=cls.getMethod("getInstance").invoke(null);
         var views=cls.getDeclaredField("mViews");
         views.setAccessible(true);
         return new ArrayList<>((List<View>)views.get(instance));
     } catch(ReflectiveOperationException e) { throw new AssertionError(e); }
 }

 private TextView visibleText(View v,String text){
     if(!v.isShown())return null;
     if(v instanceof TextView label && text.equalsIgnoreCase(label.getText().toString()))return label;
     if(v instanceof ViewGroup group)for(int i=0;i<group.getChildCount();i++){
         var found=visibleText(group.getChildAt(i),text);
         if(found!=null)return found;
     }
     return null;
 }

 private boolean dialogVisible(Activity act,int title,boolean confirm){
     boolean[] found={false};
     ins.runOnMainSync(()->{
         for(View root:roots()){
             if(root==act.getWindow().getDecorView() || !root.isAttachedToWindow()
                     || (!confirm && !root.hasWindowFocus())
                     || visibleText(root,c.getString(title))==null)continue;
             if(!confirm){found[0]=true;return;}
             TextView ok=root.findViewById(android.R.id.button1);
             if(ok!=null && ok.isShown() && ok.isEnabled() && ok.isClickable()
                     && c.getString(android.R.string.ok).equalsIgnoreCase(ok.getText().toString())){
                 found[0]=ok.performClick();return;
             }
         }
     });
     return found[0];
 }

 @Test public void offlineWebPageReachesSystemPdfPreview() throws Exception {
     assertEquals("com.patram.pdf.qa24",c.getPackageName());
     new WorkspaceStore(c).save(new Workspace(new WorkspaceStore(c).directory));
     var auto=ins.getUiAutomation();
     var act=(MergeActivity)ins.startActivitySync(new Intent(c,MergeActivity.class)
             .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK));
     try {
         var preview=MergeActivity.class.getDeclaredMethod("previewWebPage",String.class);
         preview.setAccessible(true);
         android.widget.Button[] save=new android.widget.Button[1];
         ins.runOnMainSync(()->{
             try { save[0]=(android.widget.Button)preview.invoke(act,"data:text/html,%3Ch1%3EPatram%20QA%3C%2Fh1%3E"); }
             catch(ReflectiveOperationException error) {throw new AssertionError(error);}
         });
         assertNotNull(save[0]);
         QaSupport.await("enabled web print button",()->{
             boolean[] clicked={false};
             ins.runOnMainSync(()->{
                 var button=save[0];
                 if(button.isShown() && button.isEnabled() && button.hasWindowFocus()
                         && c.getString(R.string.ui_print_save_as_pdf).contentEquals(button.getText()))
                     clicked[0]=button.performClick();
             });
             return clicked[0];
         });
         QaSupport.await("page setup",()->dialogVisible(act,R.string.web_layout,true));
         QaSupport.await("one rendered web page",()->QaSupport.printPreview(auto.getRootInActiveWindow(),1));
     } catch(AssertionError e) {
         var active=auto.getRootInActiveWindow();
         throw new AssertionError(e.getMessage()+" active="+(active==null?"none":active.getPackageName())+" window="+windowSummary(),e);
     } finally {
         var root=auto.getRootInActiveWindow();
         if(root!=null && "com.android.printspooler".equals(String.valueOf(root.getPackageName())))
             auto.performGlobalAction(1);
         ins.runOnMainSync(act::finish);
         // On Oreo the external print activity can defer onDestroy until it exits.
         // Don't mask a preview assertion with a second timeout in cleanup.
         ins.waitForIdleSync();
     }
 }

 private String windowSummary(){
     StringBuilder out=new StringBuilder();
     ins.runOnMainSync(()->{
         for(View root:roots()) {
             out.append(root.hasWindowFocus()?" focused ":" background ");
             describe(root,out);
         }
     });
     return out.toString();
 }
 private void describe(View view,StringBuilder out){
     if(!view.isShown() || out.length()>650)return;
     if(view instanceof TextView text)out.append(text.getText()).append('|');
     if(view instanceof ViewGroup group)
         for(int i=0;i<group.getChildCount();i++)describe(group.getChildAt(i),out);
 }
 @SuppressWarnings("unchecked")
 @Test public void launchAll() throws Exception{
 assertEquals("com.patram.pdf.qa24",c.getPackageName());
 var auto=ins.getUiAutomation();
 var field=MergeActivity.class.getDeclaredField("sources");field.setAccessible(true);
 var home=MergeActivity.class.getDeclaredField("home");home.setAccessible(true);
 var render=MergeActivity.class.getDeclaredMethod("render");render.setAccessible(true);
 var failures=new ArrayList<String>();
 com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(c);
 for(HomeTool tool:HomeTool.values()){
 File f=File.createTempFile("sample",".pdf",c.getCacheDir());
 try(var doc=new PDDocument()){
 doc.addPage(new PDPage());doc.addPage(new PDPage());
 try(var s=new PDPageContentStream(doc,doc.getPage(0))){
 s.beginText();s.setFont(com.tom_roush.pdfbox.pdmodel.font.PDType1Font.HELVETICA,14);s.newLineAtOffset(45,550);s.showText("QA sample data");s.endText();
 Bitmap b=Bitmap.createBitmap(128,128,Bitmap.Config.ARGB_8888);b.eraseColor(Color.RED);
 s.drawImage(com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory.createFromImage(doc,b),50,230);}
 if(tool==HomeTool.FORM){var form=new PDAcroForm(doc);doc.getDocumentCatalog().setAcroForm(form);form.setNeedAppearances(true);var t=new PDTextField(form);t.setPartialName("City");form.getFields().add(t);}
 doc.save(f);}
 File g=File.createTempFile("second",".pdf",c.getCacheDir());java.nio.file.Files.copy(f.toPath(),g.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
 new WorkspaceStore(c).save(new Workspace(new WorkspaceStore(c).directory));
 var act=(MergeActivity)ins.startActivitySync(new Intent(c,MergeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK));
 ins.waitForIdleSync();
 ins.runOnMainSync(()->{try{
 var sources=(List<MergeActivity.Source>)field.get(act);sources.clear();
 int count=tool.available(0)?0:tool.available(1)?1:2;
 for(int i=0;i<count;i++){File file=i==0?f:g;sources.add(new MergeActivity.Source(file.getName(),file,(int)file.length(),2,null));}
 render.invoke(act);
 ((HomePanel)home.get(act)).run(tool);
 }catch(Exception ex){throw new RuntimeException(ex);}});
 try {
     QaSupport.await(tool.name(),()->{
         switch(tool){
             case VIEWER, REPAIR, UNLOCK, IMAGES, PRINT -> {}
             default -> { if(dialogVisible(act,titleFor(tool),false))return true; }
         }
         var root=auto.getRootInActiveWindow();
         return matches(tool,root,f.getName());
     });
     android.util.Log.i("PatramMenuQA",tool.name()+" verified");
 } catch(AssertionError e) { failures.add(tool.name()+windowSummary()); }
 finally {
     var window=auto.getRootInActiveWindow();
     if(matches(tool,window,f.getName()) &&
             (!c.getPackageName().contentEquals(window.getPackageName()) || tool==HomeTool.VIEWER)){
         auto.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK);
         QaSupport.await("return to editor",()->act.hasWindowFocus() || act.isDestroyed());
     }
     ins.runOnMainSync(act::finish);
     QaSupport.await("editor closed",act::isDestroyed);
     f.delete();
     g.delete();
 }
 }
 assertTrue(failures.toString(),failures.isEmpty());
 }
}
