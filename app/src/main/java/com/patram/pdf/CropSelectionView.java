package com.patram.pdf;

import android.content.Context;
import android.graphics.*;
import android.view.MotionEvent;
import android.view.View;

/** Selection coordinates use the displayed, rotated page, normalized to 0..1. */
final class CropSelectionView extends View {
    private Bitmap page;
    private final RectF r = new RectF();
    private final RectF paper = new RectF(), selection = new RectF(.08f,.08f,.92f,.92f);
    private final Paint paint = new Paint(3);
    private int handle = -1;
    private float lastX, lastY;
    private int preset;
    private float width,height;
    private Runnable changed=()->{};
    private Runnable committed=()->{};
    private float[] before;
    void onCommit(Runnable callback) { committed=callback; }
    void onChange(Runnable callback) { changed=callback; }
    CropPlan.Crop crop() { return new CropPlan.Crop(bounds(),preset); }
    void show(CropPlan.Crop crop,float w,float h) {
        width=w; height=h; preset=crop.preset();
        restore(crop.fit(w,h));
    }
    void preset(int index) {
        if (!isEnabled() || page==null) return;
        float[] base=index==0 ? bounds() : new float[]{0,0,1,1};
        show(new CropPlan.Crop(base,index),width,height);
        changed.run(); committed.run();
    }
    CropSelectionView(Context context) { super(context); setContentDescription("PDF crop preview. Drag corners to resize or drag inside to move selection."); }
    void setPage(Bitmap bitmap) { if(page != null) page.recycle(); page=bitmap; invalidate(); }
    void release() { if(page != null) page.recycle(); page=null; }
    float[] bounds() { return new float[]{selection.left,selection.top,selection.right,selection.bottom}; }
    void restore(float[] bounds) {
        selection.set(bounds[0], bounds[1], bounds[2], bounds[3]);
        invalidate();
    }
    void manual(float[] bounds) {
        preset=0;
        restore(bounds);
        changed.run();
        committed.run();
    }
    boolean loaded() { return page!=null && isEnabled(); }
    void reset() { preset=0; selection.set(0,0,1,1); invalidate(); changed.run(); committed.run(); }
    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        canvas.drawColor(Color.rgb(35,35,40));
        if(page==null) return;
        float scale=Math.min((getWidth()-24f)/page.getWidth(),(getHeight()-24f)/page.getHeight());
        float w=page.getWidth()*scale,h=page.getHeight()*scale;
        paper.set((getWidth()-w)/2,(getHeight()-h)/2,(getWidth()+w)/2,(getHeight()+h)/2);
        canvas.drawBitmap(page,null,paper,paint);
        r.set(paper.left+selection.left*w,paper.top+selection.top*h,paper.left+selection.right*w,paper.top+selection.bottom*h);
        paint.setColor(0x99000000); paint.setStyle(Paint.Style.FILL);
        canvas.drawRect(paper.left,paper.top,paper.right,r.top,paint);
        canvas.drawRect(paper.left,r.bottom,paper.right,paper.bottom,paint);
        canvas.drawRect(paper.left,r.top,r.left,r.bottom,paint);
        canvas.drawRect(r.right,r.top,paper.right,r.bottom,paint);
        paint.setColor(0xff4de0bd); paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(3);
        canvas.drawRect(r,paint);paint.setStyle(Paint.Style.FILL);
        canvas.drawCircle(r.left,r.top,9,paint);
        canvas.drawCircle(r.left,r.bottom,9,paint);
        canvas.drawCircle(r.right,r.top,9,paint);
        canvas.drawCircle(r.right,r.bottom,9,paint);
    }
    @Override public boolean onTouchEvent(MotionEvent e) {
        if(!isEnabled() || page==null || paper.width()<=0)return false;
        float x=Math.max(0,Math.min(1,(e.getX()-paper.left)/paper.width()));
        float y=Math.max(0,Math.min(1,(e.getY()-paper.top)/paper.height()));
        if(e.getActionMasked()==MotionEvent.ACTION_DOWN){
            getParent().requestDisallowInterceptTouchEvent(true);
            before=bounds();
            float tolerance=28*getResources().getDisplayMetrics().density;
            handle=-1;
            float[][] corners={{selection.left,selection.top},{selection.right,selection.top},{selection.left,selection.bottom},{selection.right,selection.bottom}};
            float closest=tolerance;
            for(int i=0;i<4;i++){float d=(float)Math.hypot((x-corners[i][0])*paper.width(),(y-corners[i][1])*paper.height());if(d<closest){closest=d;handle=i;}}
            if(handle<0){ if(selection.contains(x,y))handle=4;else return true; }
            lastX=x;lastY=y;return true;
        }
        if(e.getActionMasked()==MotionEvent.ACTION_MOVE && handle>=0){
            if(handle==4){float dx=Math.max(-selection.left,Math.min(1-selection.right,x-lastX));float dy=Math.max(-selection.top,Math.min(1-selection.bottom,y-lastY));selection.offset(dx,dy);}
            else if(preset!=0) {
                boolean left=handle==0||handle==2, top=handle<2;
                float ax=left?selection.right:selection.left, ay=top?selection.bottom:selection.top;
                float ratio=CropPlan.RATIOS[preset]*height/width;
                float max=Math.min(left?ax:1-ax,(top?ay:1-ay)*ratio);
                float proposed=((left?ax-x:x-ax)+(top?ay-y:y-ay)*ratio)/2;
                float w=Math.min(max,Math.max(Math.max(.04f,.04f*ratio),proposed));
                float h=w/ratio;
                selection.set(left?Math.max(0,ax-w):ax,top?Math.max(0,ay-h):ay,
                        left?ax:Math.min(1,ax+w),top?ay:Math.min(1,ay+h));
            }
            else {if(handle==0||handle==2)selection.left=Math.min(x,selection.right-.04f);else selection.right=Math.max(x,selection.left+.04f);
                if(handle<2)selection.top=Math.min(y,selection.bottom-.04f);else selection.bottom=Math.max(y,selection.top+.04f);}
            lastX=x;lastY=y;changed.run();invalidate();return true;
        }
        if(e.getActionMasked()==MotionEvent.ACTION_UP || e.getActionMasked()==MotionEvent.ACTION_CANCEL){
            handle=-1;
            getParent().requestDisallowInterceptTouchEvent(false);
            if(e.getActionMasked()==MotionEvent.ACTION_CANCEL) {
                if(before!=null) { restore(before); changed.run(); }
            } else { committed.run(); performClick(); }
            before=null;
            return true;
        }
        return true;
    }
    @Override public boolean performClick(){super.performClick();return true;}
}
