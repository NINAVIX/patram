package com.patram.pdf;

import android.graphics.Bitmap;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import java.io.File;
import java.util.function.IntConsumer;

/** One adapter per open file. Never publish a late render into a recycled cell. */
final class ReaderStrip extends RecyclerView.Adapter<ReaderStrip.Cell> {
    private final File file;
    private final int count, accent, ink;
    private final IntConsumer jump;
    private final ActivityWorker worker = new ActivityWorker();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final LruCache<Integer,Bitmap> cache = new LruCache<>(2*1024*1024) {
        @Override protected int sizeOf(Integer key, Bitmap value) { return value.getAllocationByteCount(); }
    };
    private int selected = -1;

    ReaderStrip(File file, int count, int accent, int ink, IntConsumer jump) {
        this.file=file;
        this.count=count;
        this.accent=accent;
        this.ink=ink;
        this.jump=jump;
    }

    void select(RecyclerView list, int index) {
        if (index==selected) return;
        int old=selected;
        selected=index;
        if (old>=0) notifyItemChanged(old);
        notifyItemChanged(index);
        list.post(()->{
            if (worker.closed() || selected!=index) return;
            int width=Math.round(48*list.getResources().getDisplayMetrics().density);
            ((LinearLayoutManager)list.getLayoutManager()).scrollToPositionWithOffset(index,
                    Math.max(0,(list.getWidth()-width)/2));
        });
    }

    void close() {
        worker.cancel();
        cache.evictAll();
    }

    static final class Cell extends RecyclerView.ViewHolder {
        final ImageView preview;
        final TextView number;
        volatile int bound=-1;
        Cell(LinearLayout row) {
            super(row);
            row.setLayoutParams(new RecyclerView.LayoutParams(dp(48),ViewGroup.LayoutParams.MATCH_PARENT));
            row.setFocusable(true);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setGravity(Gravity.CENTER);
            row.setPadding(dp(4),dp(4),dp(4),dp(2));
            preview=new ImageView(row.getContext());
            row.addView(preview,new LinearLayout.LayoutParams(-1,0,1));
            number=new TextView(row.getContext());
            number.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            number.setTextSize(10);
            number.setSingleLine();
            number.setGravity(Gravity.CENTER);
            row.addView(number,new LinearLayout.LayoutParams(-1,-2));
        }
        int dp(int value) { return Math.round(value*itemView.getResources().getDisplayMetrics().density); }
    }

    @Override public int getItemCount() { return count; }
    @NonNull @Override public Cell onCreateViewHolder(@NonNull ViewGroup parent,int type) {
        return new Cell(new LinearLayout(parent.getContext()));
    }
    @Override public void onViewRecycled(@NonNull Cell cell) {
        cell.bound=-1;
        cell.preview.setImageDrawable(null);
    }
    @Override public void onBindViewHolder(@NonNull Cell cell,int index) {
        boolean active=index==selected;
        var shape=new GradientDrawable();
        shape.setCornerRadius(cell.dp(9));
        if (active) {
            shape.setColor((accent & 0xffffff)|0x18000000);
            shape.setStroke(cell.dp(2),accent);
        }
        cell.itemView.setBackground(shape);
        cell.itemView.setSelected(active);
        cell.itemView.setContentDescription(cell.itemView.getContext().getString(R.string.reader_page_open,index+1,count));
        cell.itemView.setOnClickListener(v->{
            int position=cell.getBindingAdapterPosition();
            if (position!=RecyclerView.NO_POSITION) jump.accept(position);
        });
        cell.number.setText(String.format(java.util.Locale.getDefault(),"%d",index+1));
        cell.number.setTextColor(active?accent:ink);
        loadPreview(cell,index);
    }

    private void loadPreview(Cell cell,int index) {
        cell.bound=index;
        Bitmap cached=cache.get(index);
        cell.preview.setImageBitmap(cached);
        if (cached!=null) return;
        worker.execute(()->{
            if (worker.closed() || cell.bound!=index) return;
            Bitmap result=PdfPreview.render(file,index,128,160);
            if (result==null) return;
            main.post(()->{
                if (worker.closed()) { result.recycle(); return; }
                cache.put(index,result);
                if (cell.bound==index) cell.preview.setImageBitmap(result);
            });
        });
    }
}
