package com.patram.pdf;

import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

final class OverlayTouch {
    private final OverlayGesture gesture;
    private final float[] state;
    private float originalAngle;
    private int first, second;
    private boolean active, tap;
    private float downX, downY;
    boolean isTap() { return tap; }

    OverlayTouch(float[] state, boolean signature) {
        this.state = state;
        gesture = new OverlayGesture(state, signature);
    }

    private final android.graphics.Paint guide=new android.graphics.Paint(1);

    void guides(android.graphics.Canvas canvas,RectF page,boolean signature) {
        if(!active) return;
        float x=state[0]+(signature?state[2]/2:0);
        float y=state[1]+(signature?state[3]/2:0);
        for(int i=1;i<=3;i++) {
            float fraction=i*.25f;
            float px=page.left+fraction*page.width(),py=page.top+fraction*page.height();
            line(canvas,px,page.top,px,page.bottom,Math.abs(fraction-x)<.0001f);
            line(canvas,page.left,py,page.right,py,Math.abs(fraction-y)<.0001f);
        }
    }

    private void line(android.graphics.Canvas canvas,float x,float y,float x2,float y2,boolean aligned) {
        guide.setColor(aligned?0xff008577:0x66707085);
        guide.setStrokeWidth(aligned?4:2);
        canvas.drawLine(x,y,x2,y2,guide);
    }

    boolean handle(View view, MotionEvent event, RectF page, Runnable redraw, Runnable commit) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            if (page.isEmpty()) return false;
            active = true;
            tap = true;
            downX = event.getX();
            downY = event.getY();
            originalAngle = state[4];
            gesture.begin();
            view.getParent().requestDisallowInterceptTouchEvent(true);
            return true;
        }
        if (!active) return false;
        if (event.getPointerCount() > 1 || page.isEmpty() ||
                Math.hypot(event.getX()-downX,event.getY()-downY) >
                        android.view.ViewConfiguration.get(view.getContext()).getScaledTouchSlop()) tap = false;
        if (action == MotionEvent.ACTION_POINTER_DOWN || action == MotionEvent.ACTION_POINTER_UP) {
            gesture.pair();
            first = second = -1;
            for (int i=0; i<event.getPointerCount(); i++) {
                if (action == MotionEvent.ACTION_POINTER_UP && i == event.getActionIndex()) continue;
                if (first < 0) first = event.getPointerId(i);
                else { second = event.getPointerId(i); break; }
            }
        }
        boolean cancel = action == MotionEvent.ACTION_CANCEL || page.isEmpty();
        if (cancel) gesture.cancel(originalAngle);
        else if (event.getPointerCount() >= 2) {
            int a = event.findPointerIndex(first);
            int b = second < 0 ? -1 : event.findPointerIndex(second);
            if (a >= 0 && b >= 0) gesture.twist(event.getX(b)-event.getX(a),
                    event.getY(b)-event.getY(a), 16*view.getResources().getDisplayMetrics().density);
        } else if (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP) {
            gesture.move((event.getX()-page.left)/page.width(),(event.getY()-page.top)/page.height());
        }
        redraw.run();
        if (cancel || action == MotionEvent.ACTION_UP) {
            active = false;
            view.getParent().requestDisallowInterceptTouchEvent(false);
            if (!cancel) {

                commit.run();
            }
        }
        return true;
    }
}
