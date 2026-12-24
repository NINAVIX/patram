package com.patram.pdf;

import android.graphics.Typeface;
import android.view.View;
import android.widget.*;
import androidx.appcompat.app.AlertDialog;
import java.io.File;
import java.io.IOException;
import com.patram.pdf.MergeActivity.Source;

final class CompressionPanel extends ToolViews {
    private final Source source;
    private final LinearLayout fields = toolFields();
    private final TextView size = text("", 24, style.ink);
    private final TextView savings = text("", 15, style.accent);
    private final ProgressBar spinner = new ProgressBar(host, null,
            android.R.attr.progressBarStyleHorizontal);
    private final android.widget.RadioGroup levels = new android.widget.RadioGroup(host);
    private final java.util.Map<CompressionChoice,RadioButton> choices = new java.util.EnumMap<>(CompressionChoice.class);
    private final android.widget.CheckBox flatten;
    private final Button preview;
    private final AlertDialog dialog;
    private volatile int generation;
    private Runnable pending;
    private File prepared;
    private int page;
    private boolean saving;
    private final long[] limits={0,100000,200000,1000000};
    private int mode, quality=75;
    private boolean initializing=true;
    private CompressionChoice level = CompressionChoice.RECOMMENDED;

    private final File workspaceDir;
    CompressionPanel(ToolViews ui, Source source, File workspaceDir, Workspace restoring) {
        super(ui.host, ui.style, ui.worker);
        this.workspaceDir = workspaceDir;
        this.source = source;
        var card = toolFields();
        card.setBackground(background(style.control, PatramStyle.CARD));
        card.setPadding(dp(18), dp(PatramStyle.PADDING), dp(18), dp(PatramStyle.PADDING));
        var filename = text(source.name(), 16, style.ink);
        filename.setMaxLines(2);
        filename.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        card.addView(filename);
        size.setTypeface(Typeface.DEFAULT_BOLD);
        size.setPadding(0, dp(PatramStyle.GAP), 0, dp(6));
        card.addView(size);
        savings.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        card.addView(savings);
        spinner.setIndeterminate(true);
        card.addView(spinner);
        fields.addView(card);
        var heading = text(getString(R.string.compression_level), 17, style.ink);
        heading.setTypeface(Typeface.DEFAULT_BOLD);
        heading.setPadding(0, dp(PatramStyle.SECTION), 0, dp(6));
        fields.addView(heading);
        for (var option : CompressionChoice.values()) {
            var choice = new com.google.android.material.radiobutton.MaterialRadioButton(host);
            choices.put(option, choice);
            choice.setId(View.generateViewId());
            choice.setText(option.label);
            choice.setTextColor(style.ink);
            choice.setTextSize(16);
            choice.setPadding(dp(PatramStyle.GAP), dp(PatramStyle.INSET), dp(PatramStyle.GAP), dp(PatramStyle.INSET));
            var params = new LinearLayout.LayoutParams(-1, -2);
            params.bottomMargin = dp(PatramStyle.GAP);
            levels.addView(choice, params);
        }
        fields.addView(levels);
        var target=new android.widget.Spinner(host);
        target.setContentDescription(getString(R.string.size_goal));
        var modes=new String[]{getString(R.string.no_target),"100 KB","200 KB","1 MB",getString(R.string.manual_quality)};
        var adapter=new android.widget.ArrayAdapter<String>(host,android.R.layout.simple_spinner_item,modes){
            @Override public View getView(int i,View old,android.view.ViewGroup parent){
                var v=(TextView)super.getView(i,old,parent);
                v.setTextColor(style.ink);
                return v;
            }
        };
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        target.setAdapter(adapter);
        target.setMinimumHeight(dp(48));
        fields.addView(text(getString(R.string.size_goal),16,style.ink));
        fields.addView(target);
        var qualityLabel=text("",15,style.ink);
        var slider=new android.widget.SeekBar(host);
        slider.setMin(10);
        slider.setMax(95);
        slider.setMinimumHeight(dp(48));
        slider.setContentDescription(getString(R.string.manual_quality));
        fields.addView(qualityLabel);
        fields.addView(slider);
        flatten = markCheck(fields, R.string.compact_try);
        var warning = text(getString(R.string.compact_warning), 14, style.muted);
        fields.addView(warning);
        warning.setVisibility(View.GONE);
        preview = button(getString(R.string.compression_preview), false, this::review);
        addSpaced(fields, preview, 48, 10);
        var scroll = new ScrollView(host);
        scroll.addView(fields);
        dialog = PatramDialog.preview(host, style).setTitle(R.string.compression_title)
                .setView(scroll).setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.compression_save, null).create();
        dialog.setOnDismissListener(d -> {
            discard();
            host.compressionClosed(dialog);
        });
        if (restoring != null) {
            try {
                int savedMode=Integer.parseInt(restoring.get("sizeMode"));
                int savedQuality=Integer.parseInt(restoring.get("jpegQuality"));
                if(savedMode>=0 && savedMode<modes.length && savedQuality>=10 && savedQuality<=95){
                    mode=savedMode;
                    quality=savedQuality;
                }
            } catch(NumberFormatException ignored) {}
            level = CompressionChoice.restore(restoring.compressionPreset());
            flatten.setChecked(restoring.flattenCompression());
            warning.setVisibility(flatten.isChecked() ? View.VISIBLE : View.GONE);
        }
        host.track(dialog, w -> {
            if (!saving) { w.compression(level.preset, flatten.isChecked()); w.put("sizeMode",mode); w.put("jpegQuality",quality); }
        });
        host.compressionOpened(dialog);
        dialog.show();
        dialog.getButton(-1).setOnClickListener(v -> save());
        levels.setOnCheckedChangeListener((group, id) -> {
            for (var option : choices.keySet()) {
                boolean selected = id == choices.get(option).getId();
                if (selected) level = option;
                var tile = background(selected ? style.control : style.surface, 18);
                tile.setStroke(dp(selected ? 2 : 1), selected ? style.accent : style.outline);
                choices.get(option).setBackground(tile);
            }
            flatten.setVisibility(level == CompressionChoice.EXTREME ? View.VISIBLE : View.GONE);
            if (level != CompressionChoice.EXTREME && flatten.isChecked()) flatten.setChecked(false);
            else estimate();
        });
        flatten.setOnCheckedChangeListener((box, checked) -> {
            warning.setVisibility(checked ? View.VISIBLE : View.GONE);
            estimate();
        });
        levels.check(choices.get(level).getId());
        slider.setProgress(quality);
        if(android.os.Build.VERSION.SDK_INT>=30)slider.setStateDescription(getString(R.string.quality_access,quality));
        qualityLabel.setText(getString(R.string.quality_level,quality));
        slider.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(android.widget.SeekBar b){}
            public void onStopTrackingTouch(android.widget.SeekBar b){}
            public void onProgressChanged(android.widget.SeekBar b,int value,boolean user){
                quality=value;
                if(android.os.Build.VERSION.SDK_INT>=30)b.setStateDescription(getString(R.string.quality_access,value));
                qualityLabel.setText(getString(R.string.quality_level,quality));
                if(user) estimate();
            }
        });
        Runnable sync=()->{
            levels.setVisibility(mode==0?View.VISIBLE:View.GONE);
            slider.setVisibility(mode==4?View.VISIBLE:View.GONE);
            qualityLabel.setVisibility(slider.getVisibility());
            flatten.setVisibility(mode==0 && level==CompressionChoice.EXTREME?View.VISIBLE:View.GONE);
            if(mode!=0) flatten.setChecked(false);
            estimate();
        };
        target.setSelection(mode);
        target.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){
            public void onNothingSelected(android.widget.AdapterView<?> p){}
            public void onItemSelected(android.widget.AdapterView<?> p,View v,int i,long id){
                if(i!=mode){mode=i;sync.run();}
            }
        });
        initializing=false;
        sync.run();
    }

    private void discard() {
        generation++;
        if (pending != null) fields.removeCallbacks(pending);
        pending = null;
        File old = prepared;
        prepared = null;
        if (old != null) old.delete();
    }

    private String bytes(long length) {
        return android.text.format.Formatter.formatFileSize(host, length);
    }

    private void estimate() {
        if(initializing) return;
        discard();
        int ticket = generation;
        boolean raster = flatten.isChecked();
        host.checkpoint();
        var preset = level.preset;
        int jpeg=mode==0?0:mode==4?quality:90;
        long limit=mode==4?0:limits[mode];
        dialog.getButton(-1).setEnabled(false);
        preview.setVisibility(View.GONE);
        spinner.setVisibility(View.VISIBLE);
        size.setText(getString(R.string.compression_original, bytes(source.size())));
        savings.setText(R.string.compression_busy);
        pending = () -> {
            if (ticket != generation || !dialog.isShowing() || host.isDestroyed()) return;
            worker.execute(() -> prepare(ticket, preset, raster,jpeg,limit));
        };
        fields.postDelayed(pending, 180);
    }

    private void prepare(int ticket, PdfCompression.Preset preset, boolean raster,int jpeg,long limit) {
        if (generation != ticket) return;
        File output = null;
        int reason = R.string.compression_problem;
        try {
            output = File.createTempFile("compressed-", ".pdf", workspaceDir);
            java.util.function.BooleanSupplier stop = () -> generation != ticket || worker.closed();
            java.util.function.IntConsumer progress = n -> {
                if (n % 5 == 0 || n == source.pages()) host.runOnUiThread(() -> {
                    if (!stop.getAsBoolean()) savings.setText(getString(R.string.compression_page, n, source.pages()));
                });
            };
            int changed = raster ? PdfImages.compactCopy(source.file(), output, stop, progress)
                    : jpeg>0 ? PdfCompression.custom(source.file(),jpeg,limit,output,stop,progress)
                    : PdfCompression.write(source.file(), preset, output, stop, progress);
            if (changed >= 0 && output.length() > 0 && output.length() < source.size()) {
                File verified = output;
                host.runOnUiThread(() -> ready(ticket, verified, changed));
                return;
            }
            reason = raster ? R.string.compression_flat_unchanged
                    : preset == PdfCompression.Preset.EXTREME ? R.string.compression_extreme_unchanged
                    : R.string.compression_unchanged;
        } catch (PdfCompression.SignedPdfException | PdfInput.SignedDocument signed) {
            reason = R.string.compression_signed;
        } catch (OutOfMemoryError memory) {
            if (generation == ticket) Diagnostics.record(Diagnostics.Task.COMPRESS, memory);
            reason = R.string.compression_memory;
        } catch (IOException | RuntimeException failure) {
            if (generation == ticket) Diagnostics.record(Diagnostics.Task.COMPRESS, failure);
        }
        if (output != null) output.delete();
        int message = reason;
        host.runOnUiThread(() -> {
            if (ticket != generation || !dialog.isShowing()) return;
            spinner.setVisibility(View.GONE);
            savings.setText(message);
        });
    }

    private void ready(int ticket, File file, int changed) {
        if (ticket != generation || !dialog.isShowing() || host.isDestroyed() || host.isFinishing()) {
            file.delete();
            return;
        }
        prepared = file;
        page = changed;
        spinner.setVisibility(View.GONE);
        size.setText(getString(R.string.compression_sizes, bytes(source.size()), bytes(file.length())));
        savings.setText(getString(R.string.compression_savings,
                100.0 * (source.size() - file.length()) / source.size(), bytes(source.size() - file.length())));
        if(mode>0 && mode<limits.length) savings.append(" "+getString(file.length()<=limits[mode]?R.string.target_met:R.string.target_miss));
        dialog.getButton(-1).setEnabled(true);
        preview.setVisibility(View.VISIBLE);
        preview.setEnabled(true);
    }

    private void review() {
        File file = prepared;
        if (file == null) return;
        var comparison = new PageComparison(this, source, file, page,
                getString(R.string.compression_result), size.getText().toString());
        var review = PatramDialog.preview(host, style).setTitle(R.string.compression_preview)
                .setView(comparison.scroll).setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.compression_save, (d, b) -> save()).create();
        comparison.open(review);
    }

    private void save() {
        if (prepared == null) return;
        saving = true;
        File file = prepared;
        prepared = null;
        host.keepOutput(file, source.name().replaceFirst("(?i)\\.pdf$", "") + "-compressed.pdf");
        dialog.dismiss();
        host.openSavePicker();
    }
}
