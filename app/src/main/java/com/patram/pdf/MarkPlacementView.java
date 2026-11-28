package com.patram.pdf;
import android.content.Context;
import android.graphics.*;
import android.view.*;

/** Displays the actual rendered export; touch coordinates are relative to the visible page. */
final class MarkPlacementView extends View {
 interface Move { void moved(float x,float y); }
 private Bitmap bitmap;
 private final RectF page=new RectF();
 private final Paint paint=new Paint(3);
 private final Move listener;
 private boolean dragging;
 private float x=.5f,y=.5f;
 MarkPlacementView(Context context,Move listener){super(context);this.listener=listener;setContentDescription("Text placement preview. Touch or drag on the PDF to reposition text.");}
 void setPage(Bitmap value){if(bitmap!=null)bitmap.recycle();bitmap=value;invalidate();}
 void release(){if(bitmap!=null)bitmap.recycle();bitmap=null;}
 void setAnchor(float x,float y){this.x=x;this.y=y;invalidate();}
 @Override protected void onDraw(Canvas canvas){
  canvas.drawColor(0xff24242a);if(bitmap==null)return;
  float scale=Math.min((getWidth()-24f)/bitmap.getWidth(),(getHeight()-24f)/bitmap.getHeight());
  float w=bitmap.getWidth()*scale,h=bitmap.getHeight()*scale;
  page.set((getWidth()-w)/2,(getHeight()-h)/2,(getWidth()+w)/2,(getHeight()+h)/2);
  canvas.drawBitmap(bitmap,null,page,paint);
  if(dragging){paint.setColor(0xff14bfa5);paint.setStrokeWidth(3);float cx=page.left+x*w,cy=page.top+y*h;canvas.drawLine(cx-20,cy,cx+20,cy,paint);canvas.drawLine(cx,cy-20,cx,cy+20,paint);}
 }
 @Override public boolean onTouchEvent(MotionEvent event){
  if(bitmap==null||!isEnabled())return false;
  if(event.getActionMasked()==MotionEvent.ACTION_DOWN){if(!page.contains(event.getX(),event.getY()))return false;dragging=true;getParent().requestDisallowInterceptTouchEvent(true);}
  if(dragging){x=Math.max(0,Math.min(1,(event.getX()-page.left)/page.width()));y=Math.max(0,Math.min(1,(event.getY()-page.top)/page.height()));invalidate();}
  if(event.getActionMasked()==MotionEvent.ACTION_UP&&dragging){dragging=false;getParent().requestDisallowInterceptTouchEvent(false);performClick();listener.moved(x,y);return true;}
  if(event.getActionMasked()==MotionEvent.ACTION_CANCEL){dragging=false;getParent().requestDisallowInterceptTouchEvent(false);invalidate();}
  return true;
 }
 @Override public boolean performClick(){super.performClick();return true;}
}
