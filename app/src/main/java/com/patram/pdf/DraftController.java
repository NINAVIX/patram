package com.patram.pdf;

import android.view.View;
import androidx.appcompat.app.AlertDialog;
import java.io.File;
import java.util.function.Consumer;

/** Main-thread ownership of the active editor, pending recovery and in-flight export. */
final class DraftController {
    private final MergeActivity host;
    private Workspace interruptedEdit, exportingEdit;
    private AlertDialog trackedEditor;
    private Consumer<Workspace> captureEditor;
    private boolean prompting;

    DraftController(MergeActivity host) { this.host=host; }

    Workspace pending() { return interruptedEdit; }
    Workspace exporting() { return exportingEdit; }
    boolean editing() { return trackedEditor!=null && trackedEditor.isShowing(); }
    void resume(Workspace draft) { interruptedEdit=draft; }
    void discard() { interruptedEdit=null; }
    void completed() { exportingEdit=null; }

    void clear() {
        interruptedEdit=null;
        exportingEdit=null;
        trackedEditor=null;
        captureEditor=null;
        prompting=false;
    }

    void retain(File directory,File source) {
        if(captureEditor==null || source==null) return;
        Workspace snapshot=new Workspace(directory);
        captureEditor.accept(snapshot);
        snapshot.put("editing",source.getName());
        exportingEdit=snapshot;
    }

    boolean recoverExport() {
        if(exportingEdit==null) return false;
        interruptedEdit=exportingEdit;
        exportingEdit=null;
        return true;
    }

    void capture(Workspace w,File source) {
        if(editing() && captureEditor!=null && source!=null) {
            captureEditor.accept(w);
            w.put("editing",source.getName());
        } else {
            Workspace draft=exportingEdit!=null ? exportingEdit : interruptedEdit;
            if(draft!=null) w.state.putAll(draft.state);
        }
    }

    void offer(PatramStyle style,String name,Consumer<Workspace> resume) {
        Workspace draft=interruptedEdit;
        if(draft==null || prompting || host.isFinishing() || host.isDestroyed()) return;
        prompting=true;
        new PatramDialog(host,style).setTitle(R.string.ui_continue_editing)
                .setMessage(host.getString(draft.kind().title)+" · "+name)
                .setCancelable(false)
                .setNegativeButton(R.string.ui_discard_draft,(d,b)->{
                    prompting=false;
                    discard();
                    host.checkpoint();
                })
                .setPositiveButton(R.string.ui_continue_editing_label,(d,b)->{
                    prompting=false;
                    resume.accept(draft);
                }).show();
    }

    void track(AlertDialog dialog, Consumer<Workspace> capture) {
        trackedEditor = dialog;
        captureEditor = capture;
        dialog.getWindow().getDecorView().addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            private final Runnable autosave = new Runnable() {
                @Override public void run() {
                    if (host.isDestroyed() || trackedEditor != dialog || !dialog.isShowing()) return;
                    host.checkpoint();
                    dialog.getWindow().getDecorView().postDelayed(this, 2000);
                }
            };
            public void onViewAttachedToWindow(View view) {
                // Keep the previous checkpoint while an asynchronous editor is loading.
                if (trackedEditor == dialog) interruptedEdit = null;
                view.post(autosave);
            }
            public void onViewDetachedFromWindow(View view) {
                view.removeCallbacks(autosave);
                if (trackedEditor == dialog) {
                    trackedEditor = null;
                    captureEditor = null;
                    if (!host.isFinishing() && !host.isChangingConfigurations() && !host.isDestroyed()) host.checkpoint();
                }
            }
        });
    }
}
