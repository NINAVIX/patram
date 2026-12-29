package com.patram.pdf;

import android.net.Uri;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import java.io.File;
import java.io.IOException;
import java.util.List;

/** Save, retry, open and share controls for the activity's persistent export queue. */
final class ExportPanel extends ToolViews {
    static final int SAVE=2;
    private final ExportQueue exportQueue;

    ExportPanel(ToolViews ui,ExportQueue queue) {
        super(ui.host,ui.style,ui.worker);
        exportQueue=queue;
    }

    void showUnsaved() {
        List<Workspace.Item> unsaved = exportQueue.snapshot();
        String[] names = new String[unsaved.size()];
        for (int i=0; i<names.length; i++) {
            Workspace.Item item = unsaved.get(i);
            names[i] = item.name() + " · " + android.text.format.Formatter.formatFileSize(host,item.size());
        }
        new PatramDialog(host,style).setTitle(getString(R.string.ui_unsaved_exports_newest_first))
                .setItems(names, (dialog, index) -> {
                    exportActions(unsaved.get(index),"");
                }).setNegativeButton(getString(R.string.ui_close),null).show();
    }

    void exportActions(Workspace.Item item, String detail) {
        if (host.isDestroyed() || host.isFinishing() || item == null) return;
        LinearLayout panel=toolFields();
        String size=android.text.format.Formatter.formatFileSize(host,item.size());
        panel.addView(text(item.name()+" · "+size,14,style.ink));
        if (!detail.isEmpty()) panel.addView(text(detail,14,style.ink));
        panel.addView(text(getString(R.string.export_recovery),13,style.muted));
        ScrollView scroll=new ScrollView(host);
        scroll.addView(panel);
        var dialog=new PatramDialog(host,style).setTitle(R.string.export_ready).setView(scroll)
                .setNegativeButton(R.string.export_keep,null).create();
        addSpaced(panel,button(getString(R.string.export_save),true,()->{
            dialog.dismiss();
            exportQueue.select(item);
            openSavePicker();
        }),48,10);
        for (boolean share : new boolean[]{false,true}) {
            addSpaced(panel,button(getString(share ? R.string.export_share : R.string.export_open),false,()->{
                dialog.dismiss();
                previewExport(item,share);
            }),48,6);
        }
        addSpaced(panel,button(getString(R.string.export_discard),false,()->
                new PatramDialog(host,style).setMessage(R.string.export_confirm)
                        .setNegativeButton(android.R.string.cancel,null)
                        .setPositiveButton(R.string.export_discard,(d,b)->{
                            dialog.dismiss();
                            host.removeOutput(item.file());
                            host.render();
                        }).show()),48,6);
        dialog.show();
    }

    private void previewExport(Workspace.Item item,boolean share) {
        if (!item.file().isFile() || item.file().length()!=item.size()) {
            host.showStatusMessage(getString(R.string.export_missing));
            return;
        }
        host.startWork(getString(R.string.export_prepare),true);
        worker.execute(()->{
            File copy=null;
            try {
                copy=ExportController.preview(host.getCacheDir(),item,host::isCanceled);
                Uri uri=androidx.core.content.FileProvider.getUriForFile(host,host.getPackageName()+".files",copy,item.name());
                File snapshot=copy;
                host.runOnUiThread(()->{
                    if (host.isDestroyed() || host.isFinishing() || host.isCanceled()) {
                        snapshot.delete();
                        host.finishNotice(getString(R.string.work_canceled));
                        return;
                    }
                    host.finishWork(getString(R.string.export_recovery));
                    useExport(uri,ExportFile.mime(item.name()),share);
                });
            } catch (IOException | RuntimeException error) {
                if (copy!=null) copy.delete();
                host.runOnUiThread(()->host.finishNotice(getString(R.string.export_unavailable)));
            }
        });
    }

    void openSavePicker() {
        var item=exportQueue.pending();
        if (item==null || !item.file().isFile() || item.file().length()!=item.size()) {
            host.showStatusMessage(getString(R.string.export_missing));
            return;
        }
        host.beginWork(getString(R.string.ui_choose_where_to_save_the_result));
        try {
            host.startActivityForResult(DocumentAccess.create(exportQueue.pending().name()), SAVE);
        } catch (RuntimeException exception) {
            host.finishNotice(getString(R.string.ui_the_save_picker_could_not_open_try));
        }
    }

    void saveFile(Workspace.Item item, Uri destination) {
        File output = item.file();
        if (!"content".equals(destination.getScheme())) {
            host.finishNotice(getString(R.string.ui_unable_to_save_here_check_unsaved_exports));
            return;
        }
        host.workMessage(getString(R.string.saving_verified));
        worker.execute(() -> {
            try {
                ExportFile.Result result = DocumentAccess.save(host.getContentResolver(),item,destination);
                String label = DocumentAccess.displayName(host.getContentResolver(), destination, item.name());
                host.runOnUiThread(() -> {
                    if (host.isDestroyed() || host.isFinishing()) return;
                    if (result != ExportFile.Result.VERIFIED) {
                        saveProblem(result == ExportFile.Result.UNREADABLE
                                ? getString(R.string.ui_the_file_was_written_but_this_location)
                                : getString(R.string.ui_the_saved_file_does_not_match_the));
                        return;
                    }
                    host.removeOutput(output);
                    host.finishWork(getString(R.string.ui_saved) + label);
                    String mime = ExportFile.mime(item.name());
                    new PatramDialog(host,style).setTitle(getString(R.string.ui_file_saved))
                            .setMessage(label + " · " + android.text.format.Formatter.formatFileSize(host, item.size()))
                            .setNegativeButton(getString(R.string.ui_done), null)
                            .setNeutralButton(getString(R.string.ui_share), (d,b) -> useExport(destination, mime, true))
                            .setPositiveButton(getString(R.string.ui_open), (d,b) -> useExport(destination, mime, false)).show();
                });
            } catch (IOException | RuntimeException failure) {
                Diagnostics.record(Diagnostics.Task.SAVE, failure);
                host.runOnUiThread(() -> saveProblem(getString(R.string.ui_saving_failed_the_destination_may_contain_a)));
            }
        });
    }

    private void saveProblem(String message) {
        if (host.isDestroyed() || host.isFinishing()) return;
        host.finishWork(getString(R.string.ui_recovery_copy_kept_in_unsaved_exports));
        new PatramDialog(host,style).setTitle(getString(R.string.ui_export_kept))
                .setMessage(message + "\n\n" + getString(R.string.ui_recovery_copy_kept_in_unsaved_exports))
                .setNegativeButton(getString(R.string.ui_keep_for_later), null)
                .setNeutralButton(R.string.export_options,(d,b)->exportActions(exportQueue.pending(),""))
                .setPositiveButton(R.string.export_retry, (d,b) -> openSavePicker()).show();
    }

    private void useExport(Uri uri, String mime, boolean share) {
        try {
            host.startActivity(DocumentAccess.openOrShare(host, uri, mime, share, style.dark));
        } catch (RuntimeException unavailable) {
            android.widget.Toast.makeText(host, getString(R.string.export_unavailable),
                    android.widget.Toast.LENGTH_LONG).show();
        }
    }
}
