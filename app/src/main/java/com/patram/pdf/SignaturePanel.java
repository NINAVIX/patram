package com.patram.pdf;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.view.View;
import android.widget.*;
import androidx.appcompat.app.AlertDialog;
import java.util.ArrayList;
import java.util.List;
import com.patram.pdf.MergeActivity.Source;

final class SignaturePanel extends ToolViews {
    SignaturePanel(ToolViews ui,Source source,List<PdfUtilities.Ink> prior,Workspace restoring) {
        super(ui.host,ui.style,ui.worker);
        List<String> saved=new ArrayList<>();
        LinearLayout fields = toolFields();
        fields.addView(text(getString(R.string.ui_draw_a_visual_signature_the_unfinished_signature), 14, style.ink));
        EditText page = host.toolInput(fields, getString(R.string.ui_page_number), prior.isEmpty()?"1":String.valueOf(prior.get(prior.size()-1).page()+1));
        android.graphics.Path strokes = new android.graphics.Path();
        android.graphics.Paint pen = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        pen.setColor(Color.BLACK);
        pen.setStrokeWidth(dp(3));
        pen.setStrokeCap(android.graphics.Paint.Cap.ROUND);
        pen.setStrokeJoin(android.graphics.Paint.Join.ROUND);
        pen.setStyle(android.graphics.Paint.Style.STROKE);
        StringBuilder ink = new StringBuilder();
        if (restoring!=null) {
            page.setText(restoring.get("draftRange"));
            ink.append(restoring.get("draftInk"));
        }
        var redos=new java.util.ArrayDeque<String>();
        Runnable redrawStrokes=()->{
            strokes.reset();
            if (ink.length()>0) for (String point : ink.toString().split(";")) {
                String[] p=point.split(",");
                float x=Float.parseFloat(p[1]), y=Float.parseFloat(p[2]);
                if ("M".equals(p[0])) strokes.moveTo(x,y); else strokes.lineTo(x,y);
            }
        };
        redrawStrokes.run();
        Button undoStroke=button(getString(R.string.ui_undo),false,()->{}),redoStroke=button(getString(R.string.ui_redo),false,()->{});
        Runnable updateStrokes=()->{
            undoStroke.setEnabled(ink.length()>0);
            redoStroke.setEnabled(!redos.isEmpty());
        };
        View pad = new View(host) {
            @Override protected void onDraw(android.graphics.Canvas canvas) {
                canvas.drawColor(Color.WHITE);
                canvas.drawPath(strokes, pen);
            }
            @Override public boolean onTouchEvent(android.view.MotionEvent event) {
                switch (event.getActionMasked()) {
                    case android.view.MotionEvent.ACTION_DOWN:
                        getParent().requestDisallowInterceptTouchEvent(true);
                        redos.clear();
                        strokes.moveTo(event.getX(), event.getY());
                        ink.append("M,").append(event.getX()).append(',').append(event.getY()).append(';');
                        return true;
                    case android.view.MotionEvent.ACTION_MOVE:
                        strokes.lineTo(event.getX(), event.getY());
                        ink.append("L,").append(event.getX()).append(',').append(event.getY()).append(';');
                        invalidate();
                        return true;
                    case android.view.MotionEvent.ACTION_CANCEL:
                    case android.view.MotionEvent.ACTION_UP:
                        getParent().requestDisallowInterceptTouchEvent(false);
                        updateStrokes.run();
                        if (event.getActionMasked()==android.view.MotionEvent.ACTION_UP) performClick();
                        return true;
                    default:
                        return super.onTouchEvent(event);
                }
            }
            @Override public boolean performClick() { super.performClick(); return true; }
        };
        pad.setContentDescription(getString(R.string.ui_signature_drawing_area));
        previewArea(fields, pad);
        LinearLayout strokeBar=new LinearLayout(host);
        strokeBar.addView(undoStroke,new LinearLayout.LayoutParams(0,-2,1));
        strokeBar.addView(redoStroke,new LinearLayout.LayoutParams(0,-2,1));
        fields.addView(strokeBar);
        undoStroke.setOnClickListener(v->{
            int start=ink.lastIndexOf("M,");
            if (start<0) return;
            redos.push(ink.substring(start));
            ink.setLength(start);
            redrawStrokes.run(); updateStrokes.run(); pad.invalidate();
        });
        redoStroke.setOnClickListener(v->{
            if (!redos.isEmpty()) ink.append(redos.pop());
            redrawStrokes.run(); updateStrokes.run(); pad.invalidate();
        });
        updateStrokes.run();
        addSpaced(fields, button(getString(R.string.ui_clear_signature), false, () -> {
            if (ink.length()>0) redos.push(ink.toString());
            strokes.reset();
            ink.setLength(0);
            updateStrokes.run();
            pad.invalidate();
        }), 48, 8);
        var library=host.getSharedPreferences("private_signatures",android.content.Context.MODE_PRIVATE);
        var remember=markCheck(fields,R.string.signature_keep);
        var libraryButton=button(getString(R.string.signature_library),false,()->{});
        fields.addView(libraryButton);
        ScrollView signaturePanel=new ScrollView(host);
        signaturePanel.addView(fields);
        var dialog = PatramDialog.preview(host, style).setTitle(getString(R.string.ui_sign_pdf)).setView(signaturePanel)
                .setNegativeButton(getString(R.string.ui_cancel), null).setPositiveButton(getString(R.string.ui_place_signature), null).create();
        libraryButton.setOnClickListener(v->{
            int index;
            try {
                index=Integer.parseInt(page.getText().toString().trim())-1;
                if(index<0 || index>=source.pages()) throw new NumberFormatException();
            } catch(NumberFormatException e){page.setError(getString(R.string.ui_enter_a_page_in_this_pdf));return;}
            var list=toolFields();
            var scroll=new ScrollView(host);
            scroll.addView(list);
            var picker=new PatramDialog(host,style).setTitle(R.string.signature_library).setView(scroll)
                    .setNegativeButton(R.string.ui_close,null).create();
            for(var key:new java.util.TreeSet<>(library.getAll().keySet())) {
                String encoded=library.getString(key,"");
                byte[] data=android.util.Base64.decode(encoded,android.util.Base64.NO_WRAP);
                var opts=new android.graphics.BitmapFactory.Options();
                opts.inSampleSize=4;
                var thumb=android.graphics.BitmapFactory.decodeByteArray(data,0,data.length,opts);
                var row=new LinearLayout(host);
                var sample=new android.widget.ImageView(host);
                sample.setBackgroundColor(Color.WHITE);
                sample.setImageBitmap(thumb);
                sample.setContentDescription(getString(R.string.ui_place_signature));
                row.addView(sample,new LinearLayout.LayoutParams(0,dp(72),1));
                sample.setOnClickListener(t->{
                    Bitmap selected=android.graphics.BitmapFactory.decodeByteArray(data,0,data.length);
                    if(selected==null)return;
                    picker.dismiss();
                    dialog.dismiss();
                    host.placeSignature(source,index,selected,prior);
                });
                row.addView(button(getString(R.string.signature_delete),false,()->{
                    new PatramDialog(host,style).setTitle(R.string.signature_confirm)
                            .setNegativeButton(android.R.string.cancel,null)
                            .setPositiveButton(R.string.signature_delete,(d,b)->{
                                library.edit().remove(key).apply();
                                list.removeView(row);
                                if(list.getChildCount()==0)picker.dismiss();
                            }).show();
                }));
                addSpaced(list,row,0,8);
            }
            if(list.getChildCount()==0) list.addView(text(getString(R.string.signature_empty),14,style.ink));
            picker.show();
        });
        if (!prior.isEmpty()) dialog.setButton(AlertDialog.BUTTON_NEUTRAL,getString(R.string.ink_finish),(d,b)->{
            host.finishSignatures(source,prior);
        });
        host.track(dialog,w -> {
            MergeActivity.saveInk(w,prior,saved);
            w.put("draft","Draw signature");
            w.put("draftRange",page.getText());
            w.put("draftInk",ink);
        });
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            int index;
            try {
                index = Integer.parseInt(page.getText().toString().trim()) - 1;
                if (index < 0 || index >= source.pages()) throw new NumberFormatException();
            } catch (NumberFormatException failure) { page.setError(getString(R.string.ui_enter_a_page_in_this_pdf)); return; }
            if (strokes.isEmpty() || pad.getWidth() == 0) {
                page.setError(getString(R.string.ui_draw_your_signature_first));
                return;
            }
            android.graphics.RectF bounds = new android.graphics.RectF();
            strokes.computeBounds(bounds, true);
            bounds.inset(-dp(4), -dp(4));
            Bitmap signature = Bitmap.createBitmap(Math.max(1, (int) Math.ceil(bounds.width())),
                    Math.max(1, (int) Math.ceil(bounds.height())), Bitmap.Config.ARGB_8888);
            android.graphics.Canvas canvas = new android.graphics.Canvas(signature);
            canvas.translate(-bounds.left, -bounds.top);
            canvas.drawPath(strokes, pen);
            if(remember.isChecked()){
                if(library.getAll().size()>=10){
                    android.widget.Toast.makeText(host,R.string.signature_full,android.widget.Toast.LENGTH_LONG).show();
                    signature.recycle();
                    return;
                }
                library.edit().putString(java.util.UUID.randomUUID().toString(),MergeActivity.encodeInk(signature)).apply();
            }
            dialog.dismiss();
            host.placeSignature(source, index, signature,prior);
        });
    }

}
