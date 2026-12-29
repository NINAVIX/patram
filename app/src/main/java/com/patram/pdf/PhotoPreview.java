package com.patram.pdf;

import android.graphics.Bitmap;
import android.view.View;
import android.widget.*;
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle;
import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.function.Consumer;

final class PhotoPreview extends ToolViews {
    final LinearLayout body=new LinearLayout(host);
    private final ImageView page=new ImageView(host);
    private final TextView status=text("",13,style.ink), counter=text("",14,style.ink);
    private final LinearLayout fixed=toolFields(), dimensions=new LinearLayout(host), direction=toolFields();
    private final Spinner paper,orientation,margin,fit;
    private final EditText width,height;
    private final Button prev,next;
    private final List<MergeActivity.Source> sources;
    private final List<ImageEdit> edits;
    private Button create;
    private int index;
    private volatile int generation;
    private boolean closed;
    private Runnable pending;
    private Bitmap rendered;
    private PhotoLayout ready;
    private final PhotoEstimate estimate=new PhotoEstimate();
    private static final float MM=72f/25.4f;

    PhotoPreview(ToolViews ui,LinearLayout fields,List<MergeActivity.Source> sources,List<ImageEdit> edits,Workspace draft){
        super(ui.host,ui.style,ui.worker);
        this.sources=sources;
        this.edits=edits;
        body.setOrientation(LinearLayout.VERTICAL);
        var preview=new LinearLayout(host);
        preview.setOrientation(LinearLayout.VERTICAL);
        page.setBackground(background(style.dark?0xff202525:0xffd7dfdc,14));
        page.setPadding(dp(8),dp(8),dp(8),dp(8));
        page.setScaleType(ImageView.ScaleType.FIT_CENTER);
        preview.addView(page,new LinearLayout.LayoutParams(-1,0,1));
        var nav=new LinearLayout(host);
        nav.setGravity(android.view.Gravity.CENTER_VERTICAL);
        prev=button(getString(R.string.compare_prev),false,()->showPage(index-1));
        next=button(getString(R.string.compare_next),false,()->showPage(index+1));
        var center=new LinearLayout(host);
        center.setOrientation(LinearLayout.VERTICAL);
        counter.setGravity(android.view.Gravity.CENTER);
        status.setGravity(android.view.Gravity.CENTER);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        center.addView(counter);
        center.addView(status);
        nav.addView(prev);
        nav.addView(center,new LinearLayout.LayoutParams(0,-2,1));
        nav.addView(next);
        nav.setPadding(0,dp(6),0,dp(6));
        preview.addView(nav);
        var scroll=new ScrollView(host);
        scroll.addView(fields);
        body.addView(preview,new LinearLayout.LayoutParams(-1,0,1));
        body.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        body.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            boolean wide=r-l>b-t && r-l>dp(520);
            int axis=wide?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL;
            if(body.getOrientation()==axis)return;
            body.post(()->{
                body.setOrientation(axis);
                for(View part:List.of(preview,scroll))
                    part.setLayoutParams(new LinearLayout.LayoutParams(wide?0:-1,wide?-1:0,1));
            });
        });
        paper=host.toolChoice(fields,getString(R.string.ui_paper_size),getString(R.string.photo_match),"A4","US Letter",getString(R.string.photo_custom));
        fixed.setPadding(0,0,0,0);
        direction.setPadding(0,0,0,0);
        fields.addView(fixed);
        fixed.addView(direction);
        orientation=host.toolChoice(direction,getString(R.string.ui_orientation),getString(R.string.ui_portrait),getString(R.string.ui_landscape));
        fixed.addView(dimensions);
        width=measureField(R.string.photo_width,"210");
        height=measureField(R.string.photo_height,"297");
        fit=host.toolChoice(fixed,getString(R.string.photo_fit),getString(R.string.photo_contain),getString(R.string.photo_cover),getString(R.string.photo_stretch));
        margin=host.toolChoice(fields,getString(R.string.ui_margins),getString(R.string.ui_none),getString(R.string.ui_standard));
        fields.addView(text(getString(R.string.photo_no_bars),13,style.muted));
        if(draft!=null){
            // Older drafts used A4/Letter and placed the standard margin first.
            paper.setSelection(draft.number("draftSheet",draft.number("draftPaper",0)+1));
            orientation.setSelection(draft.number("draftOrientation",0));
            margin.setSelection(draft.number("draftInset",1-draft.number("draftMargin",0)));
            fit.setSelection(draft.number("draftFit",0));
            if(draft.state.containsKey("draftWidth"))width.setText(draft.get("draftWidth"));
            if(draft.state.containsKey("draftHeight"))height.setText(draft.get("draftHeight"));
            index=Math.max(0,Math.min(sources.size()-1,draft.number("draftPhotoIndex",0)));
        }
    }

    private EditText measureField(int label,String initial){
        var column=toolFields();
        column.setPadding(dp(3),0,dp(3),0);
        dimensions.addView(column,new LinearLayout.LayoutParams(0,-2,1));
        var input=host.toolInput(column,getString(label),initial);
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
        return input;
    }

    void save(Workspace w){
        w.put("draftSheet",paper.getSelectedItemPosition());
        w.put("draftOrientation",orientation.getSelectedItemPosition());
        w.put("draftInset",margin.getSelectedItemPosition());
        w.put("draftFit",fit.getSelectedItemPosition());
        w.put("draftWidth",width.getText());
        w.put("draftHeight",height.getText());
        w.put("draftPhotoIndex",index);
    }

    void start(Button create,Consumer<PhotoLayout> export){
        this.create=create;
        create.setOnClickListener(v->{if(ready!=null)export.accept(ready);});
        var listener=new AdapterView.OnItemSelectedListener(){
            public void onNothingSelected(AdapterView<?> p){}
            public void onItemSelected(AdapterView<?> p,View v,int i,long id){refresh();}
        };
        for(var s:List.of(paper,margin,fit,orientation))s.setOnItemSelectedListener(listener);
        var watcher=new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){}
            public void afterTextChanged(android.text.Editable s){refresh();}
        };
        width.addTextChangedListener(watcher);
        height.addTextChangedListener(watcher);
        showPage(index);
    }

    void showPage(int i){
        if(i<0 || i>=sources.size() || closed)return;
        index=i;
        prev.setEnabled(i>0);
        next.setEnabled(i+1<sources.size());
        counter.setText(getString(R.string.photo_page,i+1,sources.size()));
        page.setContentDescription(counter.getText()+" · "+sources.get(i).name());
        refresh();
    }

    private float mm(EditText input){
        float value=Float.parseFloat(input.getText().toString().replace(',','.'));
        if(!(value>=20 && value<=1000))throw new IllegalArgumentException();
        return value*MM;
    }

    private PhotoLayout settings(){
        int type=paper.getSelectedItemPosition();
        float inset=margin.getSelectedItemPosition()==1?24:0;
        if(type==0)return new PhotoLayout(0,0,inset,PhotoLayout.Fit.CONTAIN);
        var sizing=switch(fit.getSelectedItemPosition()){
            case 1 -> PhotoLayout.Fit.COVER;
            case 2 -> PhotoLayout.Fit.STRETCH;
            default -> PhotoLayout.Fit.CONTAIN;
        };
        if(type==3)return new PhotoLayout(mm(width),mm(height),inset,sizing);
        PDRectangle sheet=type==1?PDRectangle.A4:PDRectangle.LETTER;
        boolean turn=orientation.getSelectedItemPosition()==1;
        return new PhotoLayout(turn?sheet.getHeight():sheet.getWidth(),turn?sheet.getWidth():sheet.getHeight(),inset,sizing);
    }

    void close(){
        closed=true;
        clear();
    }

    private void clear(){
        generation++;
        if(pending!=null)body.removeCallbacks(pending);
        ready=null;
        page.setImageDrawable(null);
        if(rendered!=null)rendered.recycle();
        rendered=null;
    }

    private void refresh(){
        if(closed)return;
        clear();
        create.setEnabled(false);
        int type=paper.getSelectedItemPosition();
        fixed.setVisibility(type==0?View.GONE:View.VISIBLE);
        dimensions.setVisibility(type==3?View.VISIBLE:View.GONE);
        direction.setVisibility(type==3?View.GONE:View.VISIBLE);
        PhotoLayout layout;
        try {layout=settings();}
        catch(IllegalArgumentException invalid){status.setText(R.string.photo_bounds);return;}
        int ticket=generation;
        var pages=new java.util.ArrayList<PhotoEstimate.Page>();
        for(int i=0;i<sources.size();i++)
            pages.add(new PhotoEstimate.Page(sources.get(i).file(),edits.get(i),layout));
        int selected=index;
        status.setText(R.string.photo_loading);
        pending=()->worker.execute(()->render(ticket,pages,selected));
        body.postDelayed(pending,180);
    }

    private void render(int ticket,List<PhotoEstimate.Page> pages,int selected){
        if(ticket!=generation || worker.closed())return;
        var current=pages.get(selected);
        PhotoLayout layout=current.layout();
        File tmp=null;
        Bitmap bitmap=null;
        int message=R.string.photo_failed;
        int[] size=new int[2];
        try {
            tmp=TemporaryFiles.create(TemporaryFiles.Kind.PREVIEW, ".pdf",host.getCacheDir());
            writePreview(current,tmp,()->ticket!=generation || worker.closed());
            if(ticket!=generation || worker.closed())return;
            estimate.remember(current,tmp.length());
            bitmap=PdfPreview.render(tmp,0,1200,1600,size);
        } catch(PdfImages.CropLimit large){message=R.string.photo_limit;}
        catch(IOException | RuntimeException | OutOfMemoryError error){
            if(ticket==generation)Diagnostics.record(Diagnostics.Task.RENDER,error);
        } finally {if(tmp!=null)tmp.delete();}
        Bitmap result=bitmap;
        int error=message;
        host.runOnUiThread(()->{
            if(ticket!=generation || host.isDestroyed() || host.isFinishing()){
                if(result!=null)result.recycle();
                return;
            }
            if(result==null){status.setText(error);return;}
            rendered=result;
            page.setImageBitmap(result);
            status.setText(getString(R.string.photo_dimensions,
                    (layout.width()==0?size[0]:layout.width())/MM,(layout.height()==0?size[1]:layout.height())/MM));
            String dimensions=status.getText().toString();
            status.append(getString(R.string.photo_estimating));
            ready=layout;
            create.setEnabled(true);
            worker.execute(()->estimateTotal(ticket,pages,dimensions));
        });
    }

    static void writePreview(PhotoEstimate.Page page,File output,java.util.function.BooleanSupplier stop) throws IOException {
        PdfImages.toPdf(List.of(page.input()),List.of(page.edit()),page.layout(),output,stop,n->{});
    }

    private void estimateTotal(int ticket,List<PhotoEstimate.Page> pages,String dimensions) {
        java.util.function.BooleanSupplier stop=()->ticket!=generation || worker.closed();
        if(stop.getAsBoolean()) return;
        long total;
        try {
            total=estimate.total(pages,item->{
                File tmp=TemporaryFiles.create(TemporaryFiles.Kind.PREVIEW,".pdf",host.getCacheDir());
                try {
                    writePreview(item,tmp,stop);
                    return tmp.length();
                } finally { tmp.delete(); }
            },stop);
        } catch(IOException | RuntimeException | OutOfMemoryError failure) {
            if(stop.getAsBoolean()) return;
            total=0;
        }
        long bytes=total;
        host.runOnUiThread(()->{
            if(stop.getAsBoolean() || host.isDestroyed() || host.isFinishing()) return;
            status.setText(dimensions);
            status.append(bytes==0 ? getString(R.string.photo_estimate_missing) :
                    getString(R.string.photo_estimated,android.text.format.Formatter.formatFileSize(host,bytes)));
        });
    }
}
