package com.patram.pdf;
import android.app.*;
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
 String words(AccessibilityNodeInfo n){
 if(n==null)return "";
 String s=n.getText()==null?"":n.getText()+" ";
 for(int i=0;i<n.getChildCount()&&s.length()<180;i++)s+=words(n.getChild(i));
 return s;
 }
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
 var act=(MergeActivity)ins.startActivitySync(new Intent(c,MergeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK));
 ins.waitForIdleSync();Thread.sleep(230);
 ins.runOnMainSync(()->{try{
 var sources=(List<MergeActivity.Source>)field.get(act);sources.clear();
 int count=tool.available(0)?0:tool.available(1)?1:2;
 for(int i=0;i<count;i++){File file=i==0?f:g;sources.add(new MergeActivity.Source(file.getName(),file,(int)file.length(),2,null));}
 render.invoke(act);
 ((HomePanel)home.get(act)).run(tool);
 }catch(Exception ex){throw new RuntimeException(ex);}});
 Thread.sleep(850);
 var root=auto.getRootInActiveWindow();
 if(root==null){Thread.sleep(650);root=auto.getRootInActiveWindow();}
 String pkg=root==null?"none":String.valueOf(root.getPackageName());
 String summary=pkg.equals(c.getPackageName())||pkg.equals("com.android.printspooler")?words(root):"";
 android.util.Log.i("PatramMenuQA",tool.name()+" "+pkg+" "+summary.substring(0,Math.min(110,summary.length())).replace("\n"," "));
 if(root==null||summary.contains("Search PDF tools")||summary.contains("went wrong"))failures.add(tool.name());
 if(pkg.contains("documentsui")||pkg.contains("printspooler")||pkg.contains("photopicker")||tool==HomeTool.VIEWER)auto.performGlobalAction(1);
 Thread.sleep(170);ins.runOnMainSync(()->act.finish());Thread.sleep(180);
 }
 assertTrue(failures.toString(),failures.isEmpty());
 }
}
