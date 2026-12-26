package com.patram.pdf;

import android.graphics.Matrix;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.widget.ImageView;

final class ComparisonZoom {
    private final ImageView[] panes;
    private float zoom=1,x,y;

    ComparisonZoom(ImageView... panes) {
        this.panes=panes;
        for (ImageView pane:panes) attach(pane);
    }

    void reset() {
        zoom=1;
        x=y=0;
        for(var pane:panes) pane.setScaleType(ImageView.ScaleType.FIT_CENTER);
    }

    private void apply(ImageView source,float factor,float focusX,float focusY,float dx,float dy) {
        if (source.getDrawable()==null) return;
        int w=source.getWidth(),h=source.getHeight();
        float next=Math.max(1,Math.min(8,zoom*factor));
        if(next==1){reset();return;}
        float ratio=next/zoom;
        x=(x-focusX+w/2f)*ratio+focusX-w/2f-dx;
        y=(y-focusY+h/2f)*ratio+focusY-h/2f-dy;
        zoom=next;
        int iw=source.getDrawable().getIntrinsicWidth(),ih=source.getDrawable().getIntrinsicHeight();
        float scale=zoom*Math.min((float)w/iw,(float)h/ih);
        float mx=Math.max(0,(iw*scale-w)/2),my=Math.max(0,(ih*scale-h)/2);
        x=Math.max(-mx,Math.min(mx,x));
        y=Math.max(-my,Math.min(my,y));
        for(var pane:panes) {
            if(pane.getDrawable()==null) continue;
            Matrix matrix=new Matrix();
            matrix.setScale(scale,scale);
            matrix.postTranslate((w-iw*scale)/2+x,(h-ih*scale)/2+y);
            pane.setScaleType(ImageView.ScaleType.MATRIX);
            pane.setImageMatrix(matrix);
        }
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private void attach(ImageView pane) {
        var pinch=new ScaleGestureDetector(pane.getContext(),new ScaleGestureDetector.SimpleOnScaleGestureListener(){
            @Override public boolean onScale(ScaleGestureDetector d){
                apply(pane,d.getScaleFactor(),d.getFocusX(),d.getFocusY(),0,0);
                return true;
            }
        });
        pinch.setQuickScaleEnabled(false);
        var drag=new GestureDetector(pane.getContext(),new GestureDetector.SimpleOnGestureListener(){
            @Override public boolean onDown(MotionEvent e){return true;}
            @Override public boolean onScroll(MotionEvent a,MotionEvent b,float dx,float dy){
                if(!pinch.isInProgress() && zoom>1) apply(pane,1,0,0,dx,dy);
                return true;
            }
            @Override public boolean onDoubleTap(MotionEvent e){
                if(zoom>1) reset(); else apply(pane,3,e.getX(),e.getY(),0,0);
                return true;
            }
        });
        pane.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            if(r-l!=or-ol || b-t!=ob-ot) reset();
        });
        pane.setOnTouchListener((v,event)->{
            int action=event.getActionMasked();
            pinch.onTouchEvent(event);
            drag.onTouchEvent(event);
            v.getParent().requestDisallowInterceptTouchEvent(action!=MotionEvent.ACTION_UP &&
                    action!=MotionEvent.ACTION_CANCEL && (zoom>1 || event.getPointerCount()>1));
            return true;
        });
    }
}
