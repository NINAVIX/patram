package com.patram.pdf;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.drawable.GradientDrawable;
import android.util.LruCache;
import android.view.*;
import android.widget.*;
import androidx.recyclerview.widget.*;
import java.util.concurrent.Executor;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;

/** Only bound cells render. No thumbnail is used as export content. */
// Constructed with the active document and worker. Never inflated from XML.
@android.annotation.SuppressLint("ViewConstructor")
final class ThumbnailGrid extends RecyclerView {
    private final PageBoard board;
    private final Executor worker;
    private final IntFunction<Bitmap> render;
    private final IntFunction<String> label;
    private final IntConsumer click;
    private final int ink,surface,accent,onAccent;
    private final LruCache<Integer,Bitmap> cache=new LruCache<>(24);
    private volatile boolean closed;
    private final Cells cells=new Cells();

    ThumbnailGrid(Context context,PageBoard board,Executor worker,IntFunction<Bitmap> render,
                  IntFunction<String> label,IntConsumer click,int ink,int surface,int accent,int onAccent) {
        super(context);
        this.board=board;
        this.worker=worker;
        this.render=render;
        this.label=label;
        this.click=click;
        this.ink=ink;
        this.surface=surface;
        this.accent=accent;
        this.onAccent=onAccent;
        int columns=Math.max(1,Math.min(5,(getResources().getConfiguration().screenWidthDp-48)/115));
        setLayoutManager(new GridLayoutManager(context,columns));
        setItemAnimator(null);
        setAdapter(cells);
        if (board.draggable()) {
            int directions=ItemTouchHelper.UP|ItemTouchHelper.DOWN|ItemTouchHelper.LEFT|ItemTouchHelper.RIGHT;
            new ItemTouchHelper(new ItemTouchHelper.SimpleCallback(directions,0) {
                @Override public boolean onMove(RecyclerView grid,ViewHolder from,ViewHolder to) {
                    int i=from.getBindingAdapterPosition(),j=to.getBindingAdapterPosition();
                    if (i==NO_POSITION || j==NO_POSITION) return false;
                    board.drag(i,j);
                    cells.notifyItemMoved(i,j);
                    return true;
                }
                @Override public void clearView(RecyclerView grid,ViewHolder holder) {
                    super.clearView(grid,holder);
                    board.finishDrag();
                    if (!closed) post(ThumbnailGrid.this::refresh);
                }
                @Override public void onSwiped(ViewHolder holder,int direction) {}
            }).attachToRecyclerView(this);
        }
    }

    void refresh() { if (!closed) cells.notifyItemRangeChanged(0,board.order.size(),Boolean.TRUE); }
    void closeGrid() { closed=true; cache.evictAll(); }
    private int dp(int n) { return Math.round(n*getResources().getDisplayMetrics().density); }

    private final class Cell extends ViewHolder {
        final ImageView image;
        final TextView caption;
        volatile int id=NO_POSITION;
        Cell(LinearLayout tile) {
            super(tile);
            tile.setOrientation(LinearLayout.VERTICAL);
            tile.setPadding(dp(6),dp(6),dp(6),dp(6));
            var params=new RecyclerView.LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.WRAP_CONTENT);
            params.setMargins(dp(4),dp(4),dp(4),dp(4));
            tile.setLayoutParams(params);
            image=new ImageView(getContext());
            image.setScaleType(ImageView.ScaleType.FIT_CENTER);
            tile.addView(image,new LinearLayout.LayoutParams(-1,dp(118)));
            caption=new TextView(getContext());
            caption.setTextSize(13);
            caption.setGravity(Gravity.CENTER);
            caption.setMinHeight(dp(40));
            caption.setMaxLines(3);
            caption.setEllipsize(android.text.TextUtils.TruncateAt.END);
            tile.addView(caption,new LinearLayout.LayoutParams(-1,-2));
            tile.setFocusable(true);
            tile.setOnClickListener(v->{ if (id!=NO_POSITION) click.accept(id); });
        }
        void decorate() {
            boolean selected=board.marked(id);
            boolean warning=board.mode==PageBoard.Mode.REMOVE && selected;
            var bg=new GradientDrawable();
            bg.setCornerRadius(dp(16));
            bg.setColor(warning ? 0xff922638 : selected ? accent : surface);
            itemView.setBackground(bg);
            itemView.setSelected(selected);
            String name=label.apply(id);
            caption.setText(name);
            caption.setTextColor(warning ? 0xffffffff : selected ? onAccent : ink);
            itemView.setContentDescription(name);
        }
        void display(Bitmap value) {
            image.setImageBitmap(value);
            if (value==null) image.setImageResource(android.R.drawable.ic_menu_report_image);
            image.setContentDescription(value==null ? getContext().getString(R.string.grid_no_preview) : null);
        }
    }

    private final class Cells extends RecyclerView.Adapter<Cell> {
        @Override public int getItemCount() { return board.order.size(); }
        @Override public Cell onCreateViewHolder(ViewGroup parent,int type) {
            return new Cell(new LinearLayout(parent.getContext()));
        }
        @Override public void onViewRecycled(Cell cell) {
            cell.id=NO_POSITION;
            cell.image.setImageDrawable(null);
        }
        @Override public void onBindViewHolder(Cell cell,int position,java.util.List<Object> payloads) {
            if (!payloads.isEmpty() && cell.id==board.order.get(position)) cell.decorate();
            else onBindViewHolder(cell,position);
        }
        @Override public void onBindViewHolder(Cell cell,int position) {
            int id=board.order.get(position);
            cell.id=id;
            cell.decorate();
            Bitmap cached=cache.get(id);
            cell.image.setImageBitmap(cached);
            cell.image.setContentDescription(null);
            if (cached!=null) return;
            worker.execute(()->{
                if (closed || cell.id!=id) return;
                Bitmap bitmap=render.apply(id);
                if (closed) return;
                post(()->{
                    if (closed) return;
                    if (bitmap!=null) cache.put(id,bitmap);
                    if (cell.id==id) cell.display(bitmap);
                });
            });
        }
    }
}
