package com.patram.pdf;

import android.graphics.Bitmap;
import android.view.View;
import android.widget.*;
import androidx.appcompat.app.AlertDialog;
import java.io.File;
import com.patram.pdf.MergeActivity.Source;

final class PageComparison extends ToolViews {
    final ScrollView scroll = new ScrollView(host);
    final ImageView image = new ImageView(host);
    final TextView label = text("",14,style.ink);
    final Source source;
    final File output;
    final String mode;
    final Button previous, next, toggle;
    Bitmap before, after;
    boolean original, paired;
    final ComparisonZoom zoom;
    final ImageView second=new ImageView(host);
    int index;
    volatile int request;

    PageComparison(ToolViews ui, Source source, File output, int index, String mode, String summary) {
        super(ui.host, ui.style, ui.worker);
        this.source=source;
        this.output=output;
        this.mode=mode;
        this.index=index;
        var fields = toolFields();
        fields.addView(text(summary,14,style.ink));
        label.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        fields.addView(label);
        var pair=new LinearLayout(host);
        pair.addView(image,new LinearLayout.LayoutParams(0,-1,1));
        pair.addView(second,new LinearLayout.LayoutParams(0,-1,1));
        second.setVisibility(View.GONE);
        zoom=new ComparisonZoom(image,second);
        fields.addView(text(getString(R.string.compare_gestures),13,style.muted));
        previewArea(fields,pair);
        var nav=new LinearLayout(host);
        previous=button(getString(R.string.compare_prev),false,()->load(this.index-1));
        next=button(getString(R.string.compare_next),false,()->load(this.index+1));
        toggle=button(getString(R.string.comparison_switch),false,()->{
            original=!original;
            display();
        });
        var controls = new LinearLayout(host);
        controls.setOrientation(LinearLayout.VERTICAL);
        if (source.pages()>1) {
            nav.addView(previous,new LinearLayout.LayoutParams(0,-2,1));
            nav.addView(next,new LinearLayout.LayoutParams(0,-2,1));
            nav.setPadding(0,0,0,dp(PatramStyle.GAP));
            var right = (LinearLayout.LayoutParams)next.getLayoutParams();
            right.setMarginStart(dp(PatramStyle.GAP));
            controls.addView(nav);
        }
        var together=markCheck(controls,R.string.side_by_side);
        together.setOnCheckedChangeListener((v,checked)->{
            zoom.reset();
            paired=checked;
            second.setVisibility(paired?View.VISIBLE:View.GONE);
            toggle.setVisibility(paired?View.GONE:View.VISIBLE);
            display();
        });
        controls.addView(toggle);
        fields.addView(controls);
        scroll.addView(fields);
    }

    void open(AlertDialog review) {
        review.setOnDismissListener(d -> {
            request++;
            release();
        });
        review.show();
        load(index);
    }

    void release() {
        image.setImageDrawable(null);
        second.setImageDrawable(null);
        second.setContentDescription(null);
        if (before!=null) before.recycle();
        if (after!=null) after.recycle();
        before=after=null;
    }

    void load(int target) {
        zoom.reset();
        if (target<0 || target>=source.pages()) return;
        int ticket=++request;
        index=target;
        release();
        previous.setEnabled(index>0);
        next.setEnabled(index+1<source.pages());
        toggle.setEnabled(false);
        label.setText(getString(R.string.comparison_loading,index+1,source.pages()));
        image.setContentDescription(null);
        worker.execute(()->{
            if (ticket!=request || worker.closed()) return;
            Bitmap a=PdfPreview.render(source.file(),target,1100,1500);
            Bitmap b=ticket==request && !worker.closed() && a!=null ? PdfPreview.render(output,target,1100,1500) : null;
            host.runOnUiThread(()->{
                if (ticket!=request || host.isDestroyed() || host.isFinishing() || !scroll.isAttachedToWindow()
                        || a==null || b==null) {
                    if (a!=null) a.recycle();
                    if (b!=null) b.recycle();
                    if (ticket==request) label.setText(getString(R.string.comparison_failed,target+1));
                    return;
                }
                before=a;
                after=b;
                toggle.setEnabled(true);
                display();
            });
        });
    }

    void display() {
        if (before==null || after==null) return;
        if(paired){
            image.setImageBitmap(before);
            second.setImageBitmap(after);
            image.setContentDescription(getString(R.string.preview_original));
            second.setContentDescription(mode);
            label.setText(getString(R.string.comparison_position,getString(R.string.preview_original)+"  |  "+mode,index+1,source.pages()));
            return;
        }
        second.setImageDrawable(null);
        image.setImageBitmap(original ? before : after);
        label.setText(getString(R.string.comparison_position,
                original ? getString(R.string.preview_original) : mode,index+1,source.pages()));
        image.setContentDescription(label.getText());
    }
}
