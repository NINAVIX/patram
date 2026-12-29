package com.patram.pdf;

import android.view.View;
import android.widget.*;
import androidx.appcompat.app.AlertDialog;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import com.patram.pdf.MergeActivity.Source;

/** Form loading, editable field controls and password-free checkpoints. */
final class FormController extends ToolViews {
    FormController(ToolViews ui) { super(ui.host,ui.style,ui.worker); }

    void open(Source source,Workspace draft) {
        host.startWork(getString(R.string.ui_reading_form_fields), true);
        worker.execute(() -> {
            try {
                List<PdfEdits.Field> fields = PdfEdits.fields(source.file());
                host.runOnUiThread(() -> {
                    if (host.isDestroyed()) return;
                    boolean wasCanceled = host.isCanceled();
                    if (wasCanceled || fields.isEmpty()) {
                        host.finishNotice(wasCanceled ? getString(R.string.ui_canceled) : getString(R.string.ui_no_editable_text_fields_or_checkboxes_found));
                        return;
                    }
                    host.finishWork("");
                    editForm(source,fields,draft);
                });
            } catch (IOException | RuntimeException exception) {
                host.runOnUiThread(() -> host.finishNotice(getString(R.string.ui_could_not_open_this_form_choose_a)));
            }
        });
    }

    private void editForm(Source source,List<PdfEdits.Field> fields,Workspace draft) {
        LinearLayout panel=toolFields();
        panel.addView(text(getString(R.string.form_review),14,style.ink));
        List<View> editable=new ArrayList<>();
        List<java.util.function.Supplier<String>> inputs=new ArrayList<>();
        for (var field: fields) {
            String key="draftField"+inputs.size();
            String initial=!field.password() && draft!=null && draft.state.containsKey(key)?draft.get(key):field.value();
            if (field.checkbox()) {
                var box=new com.google.android.material.checkbox.MaterialCheckBox(host);
                box.setText(field.name());
                box.setChecked(Boolean.parseBoolean(initial));
                panel.addView(box);
                editable.add(box);
                inputs.add(()->Boolean.toString(box.isChecked()));
            } else {
                EditText input=host.toolInput(panel,field.name(),initial);
                if(field.password()) input.setInputType(android.text.InputType.TYPE_CLASS_TEXT |
                        android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
                else editable.add(input);
                input.setSaveEnabled(false);
                inputs.add(()->input.getText().toString());
            }
        }
        if(!editable.isEmpty()) host.editHistory(panel,editable.toArray(new View[0]));
        ScrollView scroll=new ScrollView(host);
        scroll.addView(panel);
        var dialog=new PatramDialog(host,style).setTitle(R.string.form_title).setView(scroll)
                .setNegativeButton(android.R.string.cancel,null).setPositiveButton(R.string.form_save,null).create();
        host.track(dialog,w->{
            w.draft(DraftKind.FORM);
            for(int i=0;i<inputs.size();i++) {
                String value=inputs.get(i).get();
                if(!fields.get(i).password() && !value.equals(fields.get(i).value())) w.put("draftField"+i,value);
            }
        });
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view->{
            List<PdfEdits.Field> changes=new ArrayList<>();
            for (int i=0;i<fields.size();i++) {
                var original=fields.get(i);
                String value=inputs.get(i).get();
                if (!value.equals(original.value()))
                    changes.add(new PdfEdits.Field(original.name(),value,original.checkbox()));
            }
            if (changes.isEmpty()) {
                android.widget.Toast.makeText(host,R.string.form_unchanged,android.widget.Toast.LENGTH_SHORT).show();
                return;
            }
            host.retainExportDraft();
            dialog.dismiss();
            host.runExport("filled-form.pdf",changes.size(),(output,report)->
                    PdfEdits.fill(source.file(),changes,output,()->host.isCanceled(),report));
        });
    }
}
