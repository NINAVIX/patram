package com.patram.pdf;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.view.View;
import android.widget.*;
import androidx.appcompat.app.AlertDialog;
import java.util.List;
import com.patram.pdf.MergeActivity.Source;

final class SignaturePanel extends ToolViews {
    SignaturePanel(ToolViews ui,Source source,List<PdfUtilities.Ink> prior,Workspace restoring) {
        super(ui.host,ui.style,ui.worker);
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
                    case android.view.MotionEvent.ACTION_UP:
                        // The lift position may be beyond the last delivered MOVE.
                        strokes.lineTo(event.getX(),event.getY());
                        ink.append("L,").append(event.getX()).append(',').append(event.getY()).append(';');
                        invalidate();
                        getParent().requestDisallowInterceptTouchEvent(false);
                        updateStrokes.run();
                        performClick();
                        return true;
                    case android.view.MotionEvent.ACTION_CANCEL:
                        getParent().requestDisallowInterceptTouchEvent(false);
                        updateStrokes.run();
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
            list.addView(text(getString(R.string.photo_loading),14,style.ink));
            picker.show();
            var closed=new java.util.concurrent.atomic.AtomicBoolean();
            picker.setOnDismissListener(d->closed.set(true));
            worker.execute(()->{
                try {
                    var library=new SignatureLibrary(host);
                    var keys=library.keys();
                    host.runOnUiThread(()->{
                        if(!active(picker)) return;
                        list.removeAllViews();
                        if(keys.isEmpty()) list.addView(text(getString(R.string.signature_empty),14,style.ink));
                        for(int i=0;i<keys.size();i++) {
                            String key=keys.get(i);
                            var row=new LinearLayout(host);
                            var sample=new ImageView(host);
                            sample.setBackgroundColor(Color.WHITE);
                            sample.setEnabled(false);
                            sample.setContentDescription(getString(R.string.signature_item,i+1));
                            row.addView(sample,new LinearLayout.LayoutParams(0,dp(72),1));
                            sample.setOnClickListener(t->prepare(dialog,source,index,prior,null,false,library,key,picker));
                            row.addView(button(getString(R.string.signature_delete),false,()->{
                                new PatramDialog(host,style).setTitle(R.string.signature_confirm)
                                        .setNegativeButton(android.R.string.cancel,null)
                                        .setPositiveButton(R.string.signature_delete,(d,b)->worker.execute(()->{
                                            try {
                                                library.delete(key);
                                                host.runOnUiThread(()->{
                                                    if(!active(picker)) return;
                                                    list.removeView(row);
                                                    if(list.getChildCount()==0) picker.dismiss();
                                                });
                                            } catch(java.io.IOException|RuntimeException e) {
                                                host.runOnUiThread(()->error(picker,R.string.signature_error));
                                            }
                                        })).show();
                            }));
                            addSpaced(list,row,0,8);
                            worker.execute(()->{
                                if(closed.get() || worker.closed()) return;
                                Bitmap thumb=null;
                                try { thumb=decode(library.read(key),true); }
                                catch(java.io.IOException|RuntimeException|OutOfMemoryError ignored) {}
                                Bitmap result=thumb;
                                host.runOnUiThread(()->{
                                    if(!active(picker) || row.getParent()==null) {
                                        if(result!=null) result.recycle();
                                        return;
                                    }
                                    if(result==null) {
                                        sample.setImageResource(android.R.drawable.ic_dialog_alert);
                                        sample.setContentDescription(getString(R.string.signature_error));
                                    } else {
                                        sample.setImageBitmap(result);
                                        sample.setEnabled(true);
                                    }
                                });
                            });
                        }
                    });
                } catch(java.io.IOException|RuntimeException|OutOfMemoryError e) {
                    host.runOnUiThread(()->{
                        error(picker,R.string.signature_error);
                        if(active(picker)) picker.dismiss();
                    });
                }
            });
        });
        if (!prior.isEmpty()) dialog.setButton(AlertDialog.BUTTON_NEUTRAL,getString(R.string.ink_finish),(d,b)->{
            host.finishSignatures(source,prior);
        });
        host.track(dialog,w -> {
            MergeActivity.saveInk(w,prior);
            w.draft(DraftKind.DRAW_SIGNATURE);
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
            prepare(dialog,source,index,prior,signature,remember.isChecked(),null,null,null);
        });
    }

    private boolean active(AlertDialog dialog) {
        return !host.isDestroyed() && !host.isFinishing() && dialog.isShowing();
    }

    private void error(AlertDialog dialog,int message) {
        if(active(dialog)) Toast.makeText(host,message,Toast.LENGTH_LONG).show();
    }

    private static Bitmap decode(byte[] data,boolean thumbnail) throws java.io.IOException {
        var opts=new android.graphics.BitmapFactory.Options();
        opts.inJustDecodeBounds=true;
        android.graphics.BitmapFactory.decodeByteArray(data,0,data.length,opts);
        if(opts.outWidth<=0 || opts.outHeight<=0 || (long)opts.outWidth*opts.outHeight>16000000)
            throw new java.io.IOException();
        opts.inJustDecodeBounds=false;
        opts.inSampleSize=1;
        if(thumbnail) while(Math.max(opts.outWidth,opts.outHeight)/opts.inSampleSize>512) opts.inSampleSize*=2;
        Bitmap result=android.graphics.BitmapFactory.decodeByteArray(data,0,data.length,opts);
        if(result==null) throw new java.io.IOException();
        return result;
    }

    private void prepare(AlertDialog dialog,Source source,int index,List<PdfUtilities.Ink> prior,
                         Bitmap drawing,boolean remember,SignatureLibrary library,String key,AlertDialog picker) {
        var progress=new PatramDialog(host,style).setMessage(R.string.signature_preparing).setCancelable(false).show();
        worker.execute(()->{
            try {
                byte[] png;
                if(drawing!=null) {
                    var buffer=new java.io.ByteArrayOutputStream();
                    if(!drawing.compress(Bitmap.CompressFormat.PNG,100,buffer)) throw new java.io.IOException();
                    png=buffer.toByteArray();
                } else png=library.read(key);
                String encoded=java.util.Base64.getEncoder().encodeToString(png);
                if(remember) new SignatureLibrary(host).save(png);
                Bitmap selected=drawing!=null ? drawing : decode(png,false);
                host.runOnUiThread(()->{
                    if(active(progress)) progress.dismiss();
                    if(!active(dialog) || (picker!=null && !active(picker))) {
                        selected.recycle();
                        return;
                    }
                    if(picker!=null) picker.dismiss();
                    host.placeSignature(source,index,selected,prior,encoded);
                    dialog.dismiss();
                });
            } catch(java.io.IOException|RuntimeException|OutOfMemoryError failure) {
                if(drawing!=null) drawing.recycle();
                host.runOnUiThread(()->{
                    if(active(progress)) progress.dismiss();
                    error(dialog,failure instanceof SignatureLibrary.Full?R.string.signature_full:R.string.signature_error);
                });
            }
        });
    }
}
