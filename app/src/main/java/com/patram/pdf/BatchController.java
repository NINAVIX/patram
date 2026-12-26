package com.patram.pdf;

import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.function.*;

final class BatchController {
    static List<PdfBatch.Entry> run(InputFiles files,boolean fresh,List<PdfBatch.Input> inputs,
            List<Integer> indices,PdfBatch.Operation operation,File directory,BooleanSupplier canceled,
            IntConsumer progress) throws IOException {
        if(fresh) {
            List<File> pins=new ArrayList<>();
            for(var input:inputs) pins.add(input.sourceFile());
            files.pinBatch(pins);
        }
        return PdfBatch.process(inputs,indices,operation,directory,canceled,progress);
    }

    static void preview(ToolViews ui,PdfBatch.Entry entry) {
        var host=ui.host;
        var body=new LinearLayout(host);
        body.setOrientation(LinearLayout.VERTICAL);
        var image=new ImageView(host);
        body.addView(image,new LinearLayout.LayoutParams(-1,0,1));
        var label=ui.text("",14,ui.style.ink);
        body.addView(label);
        var row=new LinearLayout(host);
        body.addView(row);
        var dialog=PatramDialog.preview(host,ui.style).setTitle(entry.name()).setView(body)
                .setNegativeButton(R.string.ui_close,null).create();
        class Pager {
            int page,count;
            volatile int generation;
            void show(int target) {
                int ticket=++generation;
                page=target;
                image.setImageDrawable(null);
                label.setText(R.string.photo_loading);
                row.getChildAt(0).setEnabled(target>0);
                row.getChildAt(1).setEnabled(target+1<count);
                ui.worker.execute(()->{
                    if(ticket!=generation)return;
                    int pages;
                    try { pages=PdfInput.pageCount(entry.output()); }
                    catch(IOException|RuntimeException e){pages=0;}
                    int total=pages;
                    var bitmap=total>target?PdfPreview.render(entry.output(),target,1200,1600):null;
                    host.runOnUiThread(()->{
                        if(ticket!=generation || !dialog.isShowing() || host.isDestroyed()){
                            if(bitmap!=null)bitmap.recycle();
                            return;
                        }
                        count=total;
                        image.setImageBitmap(bitmap);
                        label.setText(host.getString(bitmap==null?R.string.page_preview_missing:R.string.page_ready,target+1,total));
                        row.getChildAt(1).setEnabled(target+1<count);
                    });
                });
            }
        }
        var pager=new Pager();
        row.addView(ui.button(host.getString(R.string.compare_prev),false,()->pager.show(pager.page-1)),new LinearLayout.LayoutParams(0,-2,1));
        row.addView(ui.button(host.getString(R.string.compare_next),false,()->pager.show(pager.page+1)),new LinearLayout.LayoutParams(0,-2,1));
        dialog.setOnDismissListener(d->{pager.generation++;image.setImageDrawable(null);});
        dialog.show();
        pager.show(0);
    }
}
