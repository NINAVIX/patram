package com.patram.pdf;

import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.view.DragEvent;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException;
import androidx.appcompat.app.AlertDialog;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MergeActivity extends Activity {
    private static final int PICK = 1;
    private static final int SAVE = 2;
    private static final int PICK_PASSWORD_OR_REPAIR = 3;
    private String directTool;
    private final InputFiles inputsOnDisk = new InputFiles();
    private File directInput;
    private static final int MAX_FILES = 10;
    private static final int MAX_BYTES = 25 * 1024 * 1024;
    private PatramStyle style;
    private int INK, GREEN, MUTED, PAPER;
    private int surface, control, dragHighlight, primaryLabel;
    private boolean dark;

    private record Source(String name, File file, int size, int pages, Bitmap thumbnail) {}

    private final List<Source> sources = new ArrayList<>();
    private final List<Source> imageSources = new ArrayList<>();
    private final List<Source> pdfSources = new ArrayList<>();
    private boolean imageMode;
    private Button mode;
    private TextView heading;
    private TextView description;
    private LinearLayout filenameContainer;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private LinearLayout rows;
    private Button choose;
    private Button merge;
    private Button createPdf;
    private android.widget.ImageButton themeButton;
    private TextView selectionHint;
    private EditText filename;
    private TextView status;
    private ProgressBar progress;
    private Button cancel;
    private Button retrySave;
    private final ExportQueue exportQueue = new ExportQueue();
    private volatile boolean canceled;
    private boolean cancelable;
    private final List<Button> pageTools = new ArrayList<>();
    private boolean busy;
    private Button quickTools, findTools, jumpTools;
    private static final int PDF_FILES = 20;
    private static final int PDF_BYTES = 50 * 1024 * 1024;
    private TextView limits;
    private List<PdfBatch.Entry> batchResults = new ArrayList<>();
    private Runnable reopenBatchResults;

    @Override
    protected void onCreate(Bundle state) {
        dark = getPreferences(MODE_PRIVATE).getBoolean("dark", false);
        applyAppearance();
        super.onCreate(state);
        PDFBoxResourceLoader.init(getApplicationContext());
        setContentView(buildScreen());
        restoreWorkspace();
        render();
    }

    private File workspaceDir;
    private WorkspaceStore store;
    private Button clearWorkspace;
    private Workspace interruptedEdit;
    private AlertDialog trackedEditor;
    private java.util.function.Consumer<Workspace> captureEditor;
    private static final java.util.concurrent.atomic.AtomicBoolean firstLaunch =
            new java.util.concurrent.atomic.AtomicBoolean(true);

    private Workspace exportingEdit;

    private void retainExportDraft() {
        if (captureEditor == null || sources.isEmpty()) return;
        exportingEdit = new Workspace(workspaceDir);
        captureEditor.accept(exportingEdit);
        exportingEdit.put("editing",sources.get(0).file().getName());
    }

    private void track(AlertDialog dialog, java.util.function.Consumer<Workspace> capture) {
        trackedEditor = dialog;
        captureEditor = capture;
        dialog.getWindow().getDecorView().addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            private final Runnable autosave = new Runnable() {
                @Override public void run() {
                    if (isDestroyed() || trackedEditor != dialog || !dialog.isShowing()) return;
                    checkpoint();
                    dialog.getWindow().getDecorView().postDelayed(this, 2000);
                }
            };
            public void onViewAttachedToWindow(View view) { view.post(autosave); }
            public void onViewDetachedFromWindow(View view) {
                view.removeCallbacks(autosave);
                if (trackedEditor == dialog) {
                    trackedEditor = null;
                    captureEditor = null;
                    if (!isFinishing() && !isChangingConfigurations() && !isDestroyed()) checkpoint();
                }
            }
        });
    }

    private void checkpoint() {
        if (store == null || isDestroyed()) return;
        Workspace w = new Workspace(workspaceDir);
        if (interruptedEdit != null) w.state.putAll(interruptedEdit.state);
        if (exportingEdit != null) w.state.putAll(exportingEdit.state);
        if (trackedEditor != null && trackedEditor.isShowing() && captureEditor != null) {
            captureEditor.accept(w);
            if (!sources.isEmpty()) w.put("editing", sources.get(0).file().getName());
        }
        w.put("images", imageMode);
        w.put("filename", filename.getText());
        if (directTool != null) w.put("direct", directTool);
        for (Source s : imageMode ? pdfSources : sources) w.add("pdf", s.name(), s.file(), s.size(), s.pages());
        for (Source s : imageMode ? sources : imageSources) w.add("image", s.name(), s.file(), s.size(), 1);
        exportQueue.save(w);
        for (PdfBatch.Entry entry : batchResults) {
            if (entry.output() != null) w.add("batch", entry.name(), entry.output(), entry.output().length(), entry.index()+1);
        }
        store.save(w);
    }

    private void restoreWorkspace() {
        store = new WorkspaceStore(this);
        workspaceDir = store.directory;
        Workspace w = store.load();
        imageMode = Boolean.parseBoolean(w.get("images"));
        if (w.state.containsKey("filename")) filename.setText(w.get("filename"));
        if ("Remove password".equals(w.get("direct")) || "Repair PDF".equals(w.get("direct")))
            directTool = w.get("direct");
        var retained = new java.util.HashSet<File>();
        for (String group : new String[]{"pdf","image"}) {
            boolean photo = group.equals("image");
            List<Source> target = photo == imageMode ? sources : photo ? imageSources : pdfSources;
            for (Workspace.Item item : w.read(group, photo ? MAX_FILES : PDF_FILES)) {
                if (item.size() > (photo ? MAX_BYTES : PDF_BYTES)) { w.incomplete = true; continue; }
                File file = item.file();
                retained.add(file);
                inputsOnDisk.adopt(file);
                target.add(new Source(item.name(), file, (int)item.size(), item.pages(), null));
            }
        }
        exportQueue.restore(w);
        for (Workspace.Item item : exportQueue.snapshot()) retained.add(item.file());
        for (Workspace.Item item : w.read("batch", PDF_FILES)) {
            retained.add(item.file());
            batchResults.add(new PdfBatch.Entry(item.pages()-1, item.name(), item.file(), null));
        }
        if (!batchResults.isEmpty()) reopenBatchResults = () -> showBatchResults(List.of(), null);
        if (w.matchesDraft(imageMode, sources.stream().map(Source::file).collect(java.util.stream.Collectors.toList()))) {
            interruptedEdit = new Workspace(workspaceDir);
            w.state.forEach((k,v) -> {
                if (k.startsWith("draft") || k.startsWith("value") || k.equals("editing"))
                    interruptedEdit.put(k,v);
            });
        }
        if (w.incomplete) status.setText(R.string.workspace_incomplete);
        else if (!retained.isEmpty()) status.setText(batchResults.isEmpty()
                ? R.string.workspace_restored : R.string.workspace_batch_restored);
        // Only sweep on cold startup, before this process starts writing new work.
        if (firstLaunch.getAndSet(false) && !w.incomplete) worker.execute(() -> PrivateStorage.inspect(this, true, true));
        List<Source> restored = new ArrayList<>(sources);
        restored.addAll(imageSources);
        restored.addAll(pdfSources);
        java.util.Set<Source> photos = new java.util.HashSet<>(imageMode ? sources : imageSources);
        worker.execute(() -> {
            java.util.Map<File,Bitmap> thumbs = new java.util.HashMap<>();
            for (Source item : restored) {
                if (isDestroyed()) return;
                try { thumbs.put(item.file(), photos.contains(item) ? PdfImages.decode(item.file(), 144) : PdfPreview.render(item.file())); }
                catch (IOException | RuntimeException ignored) { /* A thumbnail is optional. */ }
            }
            if (thumbs.isEmpty()) return;
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                for (List<Source> group : List.of(sources,imageSources,pdfSources)) {
                    group.replaceAll(item -> thumbs.containsKey(item.file())
                            ? new Source(item.name(),item.file(),item.size(),item.pages(),thumbs.get(item.file())) : item);
                }
                render();
            });
        });
    }

    private void keepOutput(File output, String name) {
        exportingEdit = null;
        exportQueue.add(output, name);
        checkpoint();
    }

    private void removeOutput(File file) {
        exportQueue.remove(file);
        checkpoint();
        worker.execute(file::delete);
    }

    private void showUnsaved() {
        List<Workspace.Item> unsaved = exportQueue.snapshot();
        String[] names = new String[unsaved.size()];
        for (int i=0; i<names.length; i++) {
            Workspace.Item item = unsaved.get(i);
            names[i] = item.name() + " · " + android.text.format.Formatter.formatFileSize(this,item.size());
        }
        new MaterialAlertDialogBuilder(this).setTitle("Unsaved exports · newest first")
                .setItems(names, (dialog, index) -> {
                    Workspace.Item item = unsaved.get(index);
                    new MaterialAlertDialogBuilder(this).setTitle(item.name())
                            .setMessage("Save a copy or discard this unsaved export. Your original stays unchanged.")
                            .setNegativeButton("Cancel", null)
                            .setNeutralButton("Discard export", (d,b) -> { removeOutput(item.file()); render(); })
                            .setPositiveButton("Save", (d,b) -> {
                                exportQueue.select(item); openSavePicker();
                            }).show();
                }).setNegativeButton("Close",null).show();
    }

    private void confirmClear() {
        new MaterialAlertDialogBuilder(this).setTitle("Clear workspace?")
                .setMessage("Remove all selected PDFs and images, editing drafts, unsaved exports and batch results from Patram? Originals and files already saved elsewhere will stay intact.")
                .setNegativeButton("Keep working", null).setPositiveButton("Clear workspace", (d,b) -> {
                    List<File> files = new ArrayList<>();
                    for (List<Source> group : List.of(sources,imageSources,pdfSources)) {
                        for (Source item : group) files.add(item.file());
                        group.clear();
                    }
                    List<Workspace.Item> exports = exportQueue.snapshot();
                    List<PdfBatch.Entry> batch = new ArrayList<>(batchResults);
                    batchResults.clear(); reopenBatchResults = null;
                    exportQueue.clear(); directTool=null;
                    interruptedEdit=null; exportingEdit=null; captureEditor=null; trackedEditor=null;
                    imageMode=false;
                    filename.setText(R.string.workspace_default_name);
                    status.setText(R.string.workspace_cleared);
                    render();
                    worker.execute(() -> {
                        inputsOnDisk.pinBatch(List.of());
                        for (File file : files) inputsOnDisk.release(file);
                        inputsOnDisk.release(directInput);
                        for (Workspace.Item item : exports) item.file().delete();
                        PdfBatch.delete(batch);
                    });
                }).show();
    }

    @Override protected void onPause() {
        checkpoint();
        super.onPause();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        checkpoint();
        super.onSaveInstanceState(state);
    }

    private Workspace restoring;
    private boolean prompting;

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused && interruptedEdit != null && ReaderSession.load(this)==null) offerContinue();
    }

    private void offerContinue() {
        if (interruptedEdit == null || prompting || busy || isFinishing() || isDestroyed()) return;
        if (!interruptedEdit.matchesDraft(imageMode, sources.stream().map(Source::file).collect(java.util.stream.Collectors.toList()))) return;
        prompting = true;
        new MaterialAlertDialogBuilder(this).setTitle("Continue editing?")
                .setMessage(interruptedEdit.get("draft") + " · " + sources.get(0).name())
                .setCancelable(false)
                .setNegativeButton("Discard draft", (d,b) -> {
                    prompting=false; interruptedEdit=null; checkpoint();
                })
                .setPositiveButton("Continue editing", (d,b) -> {
                    prompting=false;
                    Workspace draft=interruptedEdit;
                    interruptedEdit=null;
                    resumeDraft(draft);
                }).show();
    }

    private void resumeDraft(Workspace draft) {
        restoring=draft;
        try {
            Source source=sources.get(0);
            int page=restoring.number("draftPage",0);
            if (page<0 || page>=source.pages()) throw new IllegalArgumentException();
            String type=restoring.get("draft");
            switch (type) {
                case "Crop PDF" -> chooseVisualCrop();
                case "Remove pages", "Extract pages" -> choosePageEdit(type);
                case "Images to PDF" -> chooseImageLayout();
                case "Add text", "Watermark PDF", "Add page numbers", "PDF to JPG" -> chooseMarks(type);
                case "Split", "Rotate", "Organize" -> editPages(type);
                case "Draw signature" -> signPdf(source);
                case "Place signature" -> {
                    byte[] png=android.util.Base64.decode(restoring.get("draftInk"),android.util.Base64.NO_WRAP);
                    Bitmap signature=android.graphics.BitmapFactory.decodeByteArray(png,0,png.length);
                    if (signature==null) throw new IllegalArgumentException();
                    placeSignature(source,page,signature);
                }
                case "Adjust watermark", "Adjust text" -> {
                    List<Integer> pages = new ArrayList<>();
                    for (String part : restoring.get("draftPages").split(",")) {
                        int index=Integer.parseInt(part);
                        if (index<0 || index>=source.pages()) throw new IllegalArgumentException();
                        pages.add(index);
                    }
                    float[] values=restoring.floats();
                    adjustTextPlacement(source,pages,restoring.get("draftText"),
                            PdfMarks.Position.valueOf(restoring.get("draftPosition")),
                            values[2],values[3],type.equals("Adjust watermark"));
                }
                default -> throw new IllegalArgumentException();
            }
        } catch (RuntimeException failure) {
            showStatusMessage("Could not restore this edit. Your selected document is still available.");
        } finally { restoring=null; checkpoint(); }

    }


    private void applyAppearance() {
        setTheme(dark ? R.style.PatramDarkTheme : R.style.PatramTheme);
        style = new PatramStyle(dark);
        INK = style.ink;
        GREEN = style.accent;
        MUTED = style.muted;
        PAPER = style.canvas;
        surface = style.surface;
        control = style.control;
        dragHighlight = dark ? 0xff244e40 : 0xffc3f2dc;
        primaryLabel = style.onAccent;
    }

    private void changeAppearance(boolean enabled) {
        String name = filename.getText().toString();
        CharSequence message = status.getText();
        dark = enabled;
        getPreferences(MODE_PRIVATE).edit().putBoolean("dark", dark).apply();
        applyAppearance();
        getWindow().setStatusBarColor(PAPER);
        getWindow().setNavigationBarColor(PAPER);
        int lightBars = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        View decor = getWindow().getDecorView();
        int flags = decor.getSystemUiVisibility();
        decor.setSystemUiVisibility(dark ? flags & ~lightBars : flags | lightBars);
        setContentView(buildScreen());
        filename.setText(name);
        status.setText(message);
        render();
    }

    private View buildScreen() {
        android.widget.FrameLayout root = new android.widget.FrameLayout(this);
        root.setBackgroundColor(PAPER);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        root.addView(scroll, new android.widget.FrameLayout.LayoutParams(-1, -1));
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(PatramStyle.GUTTER), dp(8), dp(PatramStyle.GUTTER), dp(72));
        scroll.addView(content);
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets safe = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                root.setPadding(safe.left, safe.top, safe.right, safe.bottom);
            } else {
                root.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                        insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            }
            return insets;
        });
        TextView brand = text(getString(R.string.brand_name), 26, INK);
        brand.setLetterSpacing(-.04f);
        brand.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        ImageView mark = new ImageView(this);
        mark.setImageResource(R.drawable.patram_icon);
        header.addView(mark, new LinearLayout.LayoutParams(dp(36), dp(36)));
        brand.setPadding(dp(10), 0, 0, 0);
        header.addView(brand, new LinearLayout.LayoutParams(0, -2, 1));
        android.widget.ImageButton about = new android.widget.ImageButton(this);
        about.setImageResource(R.drawable.about_icon);
        about.setImageTintList(android.content.res.ColorStateList.valueOf(GREEN));
        about.setPadding(dp(10), dp(10), dp(10), dp(10));
        about.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(dark ? 0x40ffffff : 0x305b3894),
                background(control, 24), null));
        about.setOnClickListener(view -> startActivity(
                new Intent(this, AboutActivity.class).putExtra("dark", dark)));
        about.setContentDescription("About Patram");
        about.setTooltipText("About Patram");
        LinearLayout.LayoutParams aboutLayout = new LinearLayout.LayoutParams(dp(48), dp(48));
        aboutLayout.setMarginEnd(dp(12));
        header.addView(about, aboutLayout);
        themeButton = new android.widget.ImageButton(this);
        themeButton.setImageResource(dark ? R.drawable.theme_sun : R.drawable.theme_moon);
        themeButton.setImageTintList(android.content.res.ColorStateList.valueOf(GREEN));
        themeButton.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(dark ? 0x40ffffff : 0x305b3894),
                background(control, 24), null));
        String themeAction = getString(dark ? R.string.enable_light_theme : R.string.enable_dark_theme);
        themeButton.setContentDescription(themeAction);
        themeButton.setTooltipText(themeAction);
        themeButton.setOnClickListener(view -> changeAppearance(!dark));
        header.addView(themeButton, new LinearLayout.LayoutParams(dp(48), dp(48)));
        content.addView(header);
        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.VERTICAL);
        hero.setPadding(dp(18), dp(16), dp(18), dp(16));
        GradientDrawable panel = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                dark ? new int[]{0xff12372c, 0xff09211d} : new int[]{0xff104c40, 0xff126757});
        panel.setCornerRadius(dp(28));
        hero.setBackground(panel);
        addSpaced(content, hero, -2, 16);
        LinearLayout intro = new LinearLayout(this);
        intro.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout copy = new LinearLayout(this);
        copy.setOrientation(LinearLayout.VERTICAL);
        intro.addView(copy, new LinearLayout.LayoutParams(0, -2, 1));
        ImageView art = new ImageView(this);
        art.setImageResource(R.drawable.paper_stack);
        int artSize = getResources().getConfiguration().screenWidthDp < 360 ? 64 : 92;
        intro.addView(art, new LinearLayout.LayoutParams(dp(artSize), dp(84)));
        hero.addView(intro);
        heading = text("", 26, Color.WHITE);
        heading.setLetterSpacing(-.035f);
        heading.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        if (android.os.Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
        copy.addView(heading);
        description = text("", 14, 0xffd0eee2);
        description.setPadding(0, dp(4), dp(4), 0);
        copy.addView(description);
        mode = button("Images to PDF", false, () -> {
            if (imageMode && !sources.isEmpty()) {
                chooseImageLayout();
                return;
            }
            if (imageMode) {
                pickFiles();
                return;
            }
            switchInputMode();
            if (sources.isEmpty()) pickFiles();
        });
        choose = button("Choose PDF files", true, () -> {
            if (imageMode) switchInputMode();
            pickFiles();
        });
        choose.setTextColor(0xff153628);
        choose.setTextSize(16);
        choose.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        choose.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x38153628),
                background(0xffcefa80, 28), null));
        addSpaced(hero, choose, 54, 12);
        limits = text("", 12, 0xffd0eee2);
        limits.setGravity(Gravity.CENTER);
        limits.setPadding(0, dp(10), 0, 0);
        hero.addView(limits);

        rows = new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        rows.setPadding(0, dp(8), 0, 0);
        findTools = button("Search all tools", false, () -> showQuickTools(true));
        findTools.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.nav_search, 0, 0, 0);
        findTools.setCompoundDrawableTintList(findTools.getTextColors());
        findTools.setCompoundDrawablePadding(dp(6));
        findTools.setPadding(dp(12), dp(6), dp(12), dp(6));
        findTools.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        jumpTools = button("Jump to tools", false, () -> {
            View target = imageMode ? mode : rows;
            if (imageMode) {
                android.graphics.Rect bounds = new android.graphics.Rect();
                target.getDrawingRect(bounds);
                scroll.offsetDescendantRectToMyCoords(target, bounds);
                scroll.smoothScrollTo(0, bounds.top - dp(16));
            } else scroll.smoothScrollTo(0, target.getBottom());
        });
        LinearLayout shortcuts = new LinearLayout(this);
        shortcuts.addView(findTools, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams jumpLayout = new LinearLayout.LayoutParams(0, -2, 1);
        jumpLayout.setMarginStart(dp(8));
        shortcuts.addView(jumpTools, jumpLayout);
        addSpaced(content, shortcuts, 48, 10);
        content.addView(rows);
        createPdf = button("Add JPG or PNG images", false, this::pickFiles);
        addSpaced(content, createPdf, 48, 6);
        filenameContainer = new LinearLayout(this);
        filenameContainer.setOrientation(LinearLayout.VERTICAL);
        content.addView(filenameContainer);
        filename = toolInput(filenameContainer, "Output filename", "merged.pdf");
        filename.setSelectAllOnFocus(true);
        filename.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            public void onTextChanged(CharSequence text, int start, int before, int count) {}
            public void afterTextChanged(android.text.Editable text) {
                if (store != null && text == filename.getText()) store.saveFilename(text.toString());
            }
        });

        status = text("", 14, MUTED);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        status.setPadding(0, dp(6), 0, 0);
        content.addView(status);
        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        content.addView(progress);
        cancel = button("Cancel processing", false, () -> {
            canceled = true;
            cancel.setEnabled(false);
            status.setText("Canceling processing…");
        });
        addSpaced(content, cancel, 48, 6);
        retrySave = button("Unsaved exports", true, this::showUnsaved);
        addSpaced(content, retrySave, 48, 6);
        clearWorkspace = button("Clear workspace", false, this::confirmClear);
        addSpaced(content, clearWorkspace, 48, 6);

        section(content, "Read & edit");
        selectionHint = text("", 13, MUTED);
        selectionHint.setPadding(0, dp(3), 0, dp(4));
        content.addView(selectionHint);
        pageTools.clear();
        merge = button("Merge PDF", false, this::prepareMerge);
        addToolRow(content, button("Open PDF viewer", false, () -> viewPdf(sources.get(0))),
                button("Sign PDF", false, () -> signPdf(sources.get(0))));
        addToolRow(content, button("Crop PDF", false, () -> choosePageEdit("Crop PDF")),
                button("Add text", false, () -> chooseMarks("Add text")));
        section(content, "Organize");
        addToolRow(content, merge, button("Split PDF", false, () -> editPages("Split")));
        addToolRow(content, button("Rotate PDF", false, () -> editPages("Rotate")),
                button("Organize PDF", false, () -> editPages("Organize")));
        section(content, "Convert & compress");
        addToolRow(content, mode, button("PDF to JPG", false, () -> chooseMarks("PDF to JPG")));
        addToolRow(content, button("PDF to Word", false, () -> convertOffice(false)),
                button("PDF to Excel", false, () -> convertOffice(true)));
        Button compress = button("Compress PDF", false, this::chooseCompression);
        styleToolCard(compress);
        pageTools.add(compress);
        addSpaced(content, compress, 60, 8);
        quickTools = button("Quick tools", true, () -> showQuickTools(false));
        quickTools.setTextColor(0xff143727);
        quickTools.setTextSize(13);
        quickTools.setPadding(dp(12), 0, dp(12), 0);
        quickTools.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.quick_tools_icon, 0, 0, 0);
        quickTools.setCompoundDrawablePadding(dp(5));
        quickTools.setElevation(dp(5));
        quickTools.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x30361a2b), background(0xffcefa80, 25), null));
        android.widget.FrameLayout.LayoutParams quickLayout = new android.widget.FrameLayout.LayoutParams(
                -2, dp(48), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        quickLayout.bottomMargin = dp(8);
        root.addView(quickTools, quickLayout);
        return root;
    }

    private void switchInputMode() {
            List<Source> previous = imageMode ? imageSources : pdfSources;
            previous.clear();
            previous.addAll(sources);
            sources.clear();
            imageMode = !imageMode;
            List<Source> restored = imageMode ? imageSources : pdfSources;
            sources.addAll(restored);
            restored.clear();
            status.setText("");
            render();
    }

    private void section(LinearLayout parent, String label) {
        TextView title = text(label, PatramStyle.SECTION, INK);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setLetterSpacing(-.025f);
        title.setPadding(dp(2), dp(20), 0, dp(2));
        if (android.os.Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
        parent.addView(title);
    }

    private void addSpaced(LinearLayout parent, View view, int height, int space) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        if (height > 0) view.setMinimumHeight(dp(height));
        params.topMargin = dp(space);
        parent.addView(view, params);
    }

    private void addToolRow(LinearLayout parent, Button first, Button second) {
        styleToolCard(first);
        styleToolCard(second);
        LinearLayout row = new LinearLayout(this);
        LinearLayout.LayoutParams left = new LinearLayout.LayoutParams(0, -1, 1);
        left.setMarginEnd(dp(8));
        row.addView(first, left);
        row.addView(second, new LinearLayout.LayoutParams(0, -1, 1));
        addSpaced(parent, row, 62, 8);
        if (first != merge && first != mode) pageTools.add(first);
        pageTools.add(second);
    }

    private void styleToolCard(Button tile) {
        int accent = style.toolColor(tile.getText().toString());
        tile.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        tile.setPadding(dp(12), dp(10), dp(8), dp(10));
        tile.setStateListAnimator(null);
        tile.setElevation(0);
        tile.setLetterSpacing(0);
        tile.setTextSize(14);
        tile.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        int[][] states = {{-android.R.attr.state_enabled}, {}};
        tile.setTextColor(new android.content.res.ColorStateList(states,
                new int[]{style.disabled, dark ? accent : style.ink}));
        ToolIcons.apply(tile);
        GradientDrawable enabled = background(style.tileBackground(accent), PatramStyle.CARD);
        GradientDrawable disabled = background(style.inactive, PatramStyle.CARD);
        disabled.setStroke(dp(1), style.outline);
        android.graphics.drawable.StateListDrawable fills = new android.graphics.drawable.StateListDrawable();
        fills.addState(states[0], disabled);
        fills.addState(states[1], enabled);
        tile.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x25251c30), fills, null));
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private TextView text(String value, int size, int color) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        return view;
    }

    private GradientDrawable background(int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        return shape;
    }

    private Button button(String label, boolean primary, Runnable action) {
        MaterialButton button = new MaterialButton(this);
        button.setInsetTop(0);
        button.setInsetBottom(0);
        button.setBackgroundTintList(null);
        button.setAllCaps(false);
        button.setMinHeight(dp(PatramStyle.TOUCH));
        button.setLetterSpacing(0);
        button.setText(label);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setPadding(dp(4), 0, dp(4), 0);
        int disabledText = style.disabled;
        int disabledFill = style.inactive;
        int[][] states = {{-android.R.attr.state_enabled}, {}};
        button.setTextColor(new android.content.res.ColorStateList(states,
                new int[]{disabledText, primary ? primaryLabel : GREEN}));
        android.graphics.drawable.StateListDrawable fills = new android.graphics.drawable.StateListDrawable();
        fills.addState(states[0], background(disabledFill, 18));
        fills.addState(states[1], background(primary ? GREEN : control, 18));
        button.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(dark ? 0x32ffffff : 0x24000000), fills, null));
        button.setOnClickListener(view -> action.run());
        return button;
    }

    private void render() {
        limits.setText(imageMode ? "On-device · Up to 10 images, 25 MB total"
                : "On-device · Up to 20 PDFs, 50 MB total");
        setEnabled(quickTools, !busy);
        setEnabled(findTools, !busy);
        jumpTools.setVisibility(!busy && sources.size() >= 3 ? View.VISIBLE : View.GONE);
        quickTools.setAlpha(busy ? .5f : 1f);
        progress.setVisibility(busy ? View.VISIBLE : View.GONE);
        cancel.setVisibility(busy && cancelable ? View.VISIBLE : View.GONE);
        retrySave.setText(getString(R.string.unsaved_exports_count, exportQueue.size()));
        retrySave.setVisibility(!busy && !exportQueue.isEmpty() ? View.VISIBLE : View.GONE);
        clearWorkspace.setVisibility(!busy && (!exportQueue.isEmpty() || !batchResults.isEmpty()
                || !sources.isEmpty() || !imageSources.isEmpty() || !pdfSources.isEmpty()) ? View.VISIBLE : View.GONE);
        boolean singlePdf = !imageMode && sources.size() == 1;
        boolean canMerge = !imageMode && sources.size() >= 2;
        for (Button tool : pageTools) setEnabled(tool, !busy && singlePdf);
        heading.setText(imageMode ? "Images to PDF" : canMerge ? sources.size() + " PDFs selected"
                : singlePdf ? "PDF ready" : "PDF workspace");
        description.setText(imageMode ? "Arrange your photos before export."
                : canMerge ? "Drag files to set the merge order."
                : singlePdf ? "Choose a tool below or add another PDF."
                : "Read, edit and combine files on your device.");
        selectionHint.setText(imageMode ? "Choose a PDF to switch back to editing."
                : canMerge ? "Keep one PDF selected to edit it."
                : singlePdf ? "Add another PDF to merge files." : "Select one PDF to unlock editing.");
        mode.setText(imageMode && !sources.isEmpty() ? "Create PDF" : "Images to PDF");
        setEnabled(mode, !busy);
        themeButton.setEnabled(!busy);
        themeButton.setAlpha(busy ? .5f : 1f);
        createPdf.setVisibility(imageMode ? View.VISIBLE : View.GONE);
        setEnabled(createPdf, !busy && sources.size() < MAX_FILES);
        filenameContainer.setVisibility(canMerge ? View.VISIBLE : View.GONE);
        status.setVisibility(status.length() == 0 ? View.GONE : View.VISIBLE);
        rows.setVisibility(sources.isEmpty() ? View.GONE : View.VISIBLE);
        rows.removeAllViews();
        for (int index = 0; index < sources.size(); index++) {
            final int position = index;
            Source source = sources.get(index);
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(8), dp(8), dp(8), dp(8));
            row.setBackground(background(surface, 20));
            LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(-1, -2);
            layout.bottomMargin = dp(6);
            rows.addView(row, layout);
            if (source.thumbnail() != null) {
                ImageView image = new ImageView(this);
                image.setImageBitmap(source.thumbnail());
                image.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                row.addView(image, new LinearLayout.LayoutParams(dp(36), dp(48)));
            }
            TextView info = text((index + 1) + ". " + source.name()
                    + (imageMode ? "" : "\n" + source.pages() + (source.pages() == 1 ? " page" : " pages")), 13, INK);
            info.setPadding(dp(6), 0, dp(4), 0);
            info.setMaxLines(3);
            info.setEllipsize(android.text.TextUtils.TruncateAt.END);
            info.setOnLongClickListener(view -> !busy && sources.size() > 1
                    && view.startDragAndDrop(ClipData.newPlainText("PDF order", ""),
                    new View.DragShadowBuilder(row), source, 0));
            row.setOnDragListener((view, event) -> {
                if (busy || !(event.getLocalState() instanceof Source dragged)) return false;
                switch (event.getAction()) {
                    case DragEvent.ACTION_DRAG_STARTED:
                        return true;
                    case DragEvent.ACTION_DRAG_ENTERED:
                        row.setBackground(background(dragHighlight, 20));
                        return true;
                    case DragEvent.ACTION_DRAG_EXITED:
                    case DragEvent.ACTION_DRAG_ENDED:
                        row.setBackground(background(surface, 20));
                        return true;
                    case DragEvent.ACTION_DROP:
                        int previous = sources.indexOf(dragged);
                        if (previous >= 0 && previous != position) move(previous, position - previous);
                        return true;
                    default:
                        return true;
                }
            });
            row.addView(info, new LinearLayout.LayoutParams(0, -2, 1));
            addControl(row, "↑", "Move " + source.name() + " up", index > 0, () -> move(position, -1));
            addControl(row, "↓", "Move " + source.name() + " down", index + 1 < sources.size(), () -> move(position, 1));
            addControl(row, "×", "Remove " + source.name(), true, () -> {
                Source removed = sources.remove(position);
                worker.execute(() -> inputsOnDisk.release(removed.file()));
                status.setText(source.name() + " removed.");
                render();
            });
        }
        choose.setText(imageMode || sources.isEmpty() ? "Choose PDF files" : "Add PDF files");
        setEnabled(choose, !busy && (imageMode || sources.size() < PDF_FILES));
        choose.setAlpha(choose.isEnabled() ? 1f : .55f);
        setEnabled(merge, !busy && canMerge);
        filename.setEnabled(!busy);
        checkpoint();
    }

    private void addControl(LinearLayout row, String symbol, String label, boolean available, Runnable action) {
        Button button = button(symbol, false, action);
        button.setContentDescription(label);
        LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(dp(48), dp(48));
        layout.leftMargin = dp(3);
        row.addView(button, layout);
        setEnabled(button, !busy && available);
    }

    private static void setEnabled(Button button, boolean enabled) {
        button.setEnabled(enabled);
    }

    private void move(int position, int offset) {
        Source source = sources.remove(position);
        int destination = position + offset;
        sources.add(destination, source);
        status.setText(source.name() + " moved to position " + (destination + 1) + ".");
        render();
        LinearLayout row = (LinearLayout) rows.getChildAt(destination);
        int control = row.getChildCount() - (offset < 0 ? 3 : 2);
        if (!row.getChildAt(control).isEnabled()) control = row.getChildCount() - 1;
        row.getChildAt(control).requestFocus();
    }

    private void pickFiles() {
        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        picker.setType(imageMode ? "image/*" : "application/pdf");
        if (imageMode) picker.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"image/jpeg", "image/png"});
        picker.addCategory(Intent.CATEGORY_OPENABLE);
        picker.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        startActivityForResult(picker, PICK);
    }

    private void pickUtilityFile(String tool) {
        if (busy) return;
        directTool = tool;
        checkpoint();
        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("application/pdf")
                .addCategory(Intent.CATEGORY_OPENABLE);
        startActivityForResult(picker, PICK_PASSWORD_OR_REPAIR);
    }

    private void showQuickTools(boolean searching) {
        if (busy) return;
        var dialog = new android.app.Dialog(this);
        LinearLayout panel = toolFields();
        panel.setPadding(dp(16), dp(12), dp(16), dp(12));
        panel.setBackground(background(surface, 22));
        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        TextView title = text(searching ? "All tools" : "Quick tools", 21, INK);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        if (android.os.Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
        title.setPadding(0, 0, 0, 0);
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        bar.addView(button("Close", false, dialog::dismiss), new LinearLayout.LayoutParams(dp(76), dp(48)));
        panel.addView(bar);
        EditText search = toolInput(panel, "Search all tools", "");
        search.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        int count = imageMode ? 0 : sources.size();
        section(sheet, "Start with another file");
        addQuickRow(sheet, quickAction(dialog, "Repair PDF", true, () -> pickUtilityFile("Repair PDF")),
                quickAction(dialog, "Remove password", true, () -> pickUtilityFile("Remove password")));
        addSpaced(sheet, quickAction(dialog, "Convert PDF", true, this::showConversions), 48, 6);
        section(sheet, "Multiple PDFs");
        sheet.addView(text("Batch needs at least two PDFs. Compare needs exactly two.", 13, MUTED));
        addQuickRow(sheet, quickAction(dialog, "Compare PDFs", count == 2, this::comparePdfs),
                quickAction(dialog, "Batch tools", count >= 2, this::chooseBatch));
        if (reopenBatchResults != null)
            addSpaced(sheet, quickAction(dialog, "Last batch results", true, reopenBatchResults), 48, 6);
        section(sheet, "Single PDF");
        TextView selected = text(count == 1 ? "Use selected PDF" : "Select one PDF to enable these tools", 13, MUTED);
        selected.setPadding(0, dp(12), 0, 0);
        sheet.addView(selected);
        boolean single = count == 1;
        addQuickRow(sheet, quickAction(dialog, "Remove pages", single, () -> choosePageEdit("Remove pages")),
                quickAction(dialog, "Extract pages", single, () -> choosePageEdit("Extract pages")));
        addQuickRow(sheet, quickAction(dialog, "Crop PDF", single, () -> choosePageEdit("Crop PDF")),
                quickAction(dialog, "Add text", single, () -> chooseMarks("Add text")));
        addSpaced(sheet, quickAction(dialog, "Fill PDF form", single, this::chooseForm), 48, 6);
        addQuickRow(sheet, quickAction(dialog, "Add page numbers", single, () -> chooseMarks("Add page numbers")),
                quickAction(dialog, "Watermark PDF", single, () -> chooseMarks("Watermark PDF")));
        addQuickRow(sheet, quickAction(dialog, "Protect PDF", single, () -> utilityDialog("Protect PDF", sources.get(0).file())),
                quickAction(dialog, "Edit metadata", single, () -> utilityDialog("Edit metadata", sources.get(0).file())));
        addQuickRow(sheet, quickAction(dialog, "Edit bookmarks", single, () -> utilityDialog("Add bookmark", sources.get(0).file())),
                quickAction(dialog, "Export text", single, () -> utilityDialog("Export text", sources.get(0).file())));
        addQuickRow(sheet, quickAction(dialog, "PDF to ZIP", single, () -> utilityDialog("PDF to ZIP", sources.get(0).file())),
                quickAction(dialog, "Grayscale PDF", single, this::grayscalePdf));
        addQuickRow(sheet, quickAction(dialog, "Extract images", single, () -> runExport("embedded-images.zip", 1,
                        (output, report) -> PdfUtilities.extractImages(sources.get(0).file(), output, () -> canceled))),
                quickAction(dialog, "Print PDF", single, () -> printPdf(sources.get(0))));
        var tools = new java.util.LinkedHashMap<String,Button>();
        for (Button item : pageTools) tools.put(item.getText().toString(), item);
        tools.put("Merge PDF", merge);
        tools.put(mode.getText().toString(), mode);
        collectTools(sheet, tools);
        tools.put("Web page to PDF", quickAction(dialog, "Web page to PDF", true, this::chooseWebPage));
        ScrollView scroll = new ScrollView(this);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.addView(sheet);
        LinearLayout results = new LinearLayout(this);
        results.setOrientation(LinearLayout.VERTICAL);
        body.addView(results);
        scroll.addView(body);
        panel.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        var resultRows = new java.util.LinkedHashMap<String,LinearLayout>();
        Runnable filter = () -> {
            String query = search.getText().toString().trim();
            boolean showResults = searching || !query.isEmpty();
            sheet.setVisibility(showResults ? View.GONE : View.VISIBLE);
            scroll.scrollTo(0, 0);

            if (!showResults) return;
            results.removeAllViews();
            int matches = 0;
            for (var entry : tools.entrySet()) {
                String label = entry.getKey();
                if (!ToolSearch.matches(label, query)) continue;
                LinearLayout existing = resultRows.get(label);
                if (existing != null) { results.addView(existing); matches++; continue; }
                LinearLayout group = new LinearLayout(this);
                group.setOrientation(LinearLayout.VERTICAL);
                resultRows.put(label, group);
                results.addView(group);
                Button original = entry.getValue();
                Button result = quickAction(dialog, label, original.isEnabled(), () -> {
                    if (!busy && original.isEnabled()) original.performClick();
                });
                addSpaced(group, result, 48, 6);
                if (!original.isEnabled()) {
                    String hint = switch (label) {
                        case "Batch tools", "Merge PDF" -> "Select at least two PDFs";
                        case "Compare PDFs" -> "Select exactly two PDFs";
                        default -> "Select one PDF";
                    };
                    group.addView(text(hint, 13, MUTED));
                }
                matches++;
            }
            if (matches == 0) addSpaced(results, text("No matching tools. Try a shorter search.", 14, MUTED), 48, 10);
        };
        search.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence value, int start, int count, int after) {}
            public void onTextChanged(CharSequence value, int start, int before, int count) {}
            public void afterTextChanged(android.text.Editable value) { filter.run(); }
        });
        filter.run();
        dialog.setContentView(panel);
        dialog.show();
        var window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
            window.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            int width = getResources().getDisplayMetrics().widthPixels;
            int height = getResources().getDisplayMetrics().heightPixels;
            window.setLayout(Math.min(dp(420), width - dp(24)), Math.min(dp(searching ? 620 : 480), (int) (height * .85f)));
            window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE |
                    (searching ? android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
                            : android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN));
            if (searching) search.requestFocus();
        }
    }

    private void collectTools(LinearLayout group, java.util.Map<String,Button> tools) {
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child instanceof Button action) tools.put(action.getText().toString(), action);
            else if (child instanceof LinearLayout row) collectTools(row, tools);
        }
    }

    private Button quickAction(android.app.Dialog dialog, String name, boolean enabled, Runnable open) {
        Button action = button(name, false, () -> {
            dialog.dismiss();
            open.run();
        });
        styleToolCard(action);
        action.setEnabled(enabled);
        return action;
    }

    private void showConversions() {
        LinearLayout panel = toolFields();
        boolean singlePdf = !imageMode && sources.size() == 1;
        panel.addView(text(singlePdf ? "Convert the selected PDF or create a new one."
                : "Select one PDF on the home screen to enable PDF exports.", 14, MUTED));
        var dialog = new MaterialAlertDialogBuilder(this).setTitle("Convert PDF").setView(panel)
                .setNegativeButton("Close", null).create();
        addQuickRow(panel, quickAction(dialog, "Images to PDF", true, () -> mode.performClick()),
                quickAction(dialog, "PDF to JPG", singlePdf, () -> chooseMarks("PDF to JPG")));
        addQuickRow(panel, quickAction(dialog, "PDF to Word", singlePdf, () -> convertOffice(false)),
                quickAction(dialog, "PDF to Excel", singlePdf, () -> convertOffice(true)));
        addSpaced(panel, quickAction(dialog, "Web page to PDF", true, this::chooseWebPage), 48, 6);
        dialog.show();
    }

    private void convertOffice(boolean workbook) {
        Source source = sources.get(0);
        new MaterialAlertDialogBuilder(this).setTitle(workbook ? "PDF to Excel" : "PDF to Word")
                .setMessage(workbook
                        ? "Export selectable text to one sheet per page. Column breaks are estimated from spacing. Review the cells before using them."
                        : "Export selectable text into an editable Word document with page breaks. Complex layouts and graphics are omitted.")
                .setNegativeButton("Cancel", null).setPositiveButton("Convert", (dialog, which) ->
                        runExport(workbook ? "converted.xlsx" : "converted.docx", source.pages(),
                                (output, report) -> OfficeExports.convert(source.file(), workbook, output,
                                        () -> canceled, report))).show();
    }

    private void chooseWebPage() {
        LinearLayout panel = toolFields();
        EditText input = toolInput(panel, "HTTPS web address", "");
        panel.addView(text("Loads the page over the internet with scripting disabled. Use Android's Save as PDF option.", 13, MUTED));
        var dialog = new MaterialAlertDialogBuilder(this).setTitle("Web page to PDF").setView(panel)
                .setNegativeButton("Cancel", null).setPositiveButton("Open", null).create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String url = input.getText().toString().trim();
            if (!url.contains("://")) url = "https://" + url;
            try {
                var parsed = new java.net.URI(url);
                if (!"https".equalsIgnoreCase(parsed.getScheme()) || parsed.getHost() == null
                        || parsed.getUserInfo() != null) throw new IllegalArgumentException();
                dialog.dismiss();
                previewWebPage(parsed.toASCIIString());
            } catch (java.net.URISyntaxException | IllegalArgumentException invalid) {
                input.setError("Enter a valid HTTPS address.");
            }
        });
    }

    private void previewWebPage(String url) {
        var printManager = getSystemService(android.print.PrintManager.class);
        if (printManager == null) { showStatusMessage("Android printing is unavailable on this device."); return; }
        var dialog = new android.app.Dialog(this, android.R.style.Theme_Material_NoActionBar);
        LinearLayout panel = toolFields();
        panel.setBackgroundColor(PAPER);
        panel.setFitsSystemWindows(true);
        var web = new android.webkit.WebView(this);
        android.webkit.CookieManager cookies = android.webkit.CookieManager.getInstance();
        cookies.setAcceptCookie(false);
        cookies.setAcceptThirdPartyCookies(web, false);
        web.getSettings().setCacheMode(android.webkit.WebSettings.LOAD_NO_CACHE);
        web.getSettings().setDomStorageEnabled(false);
        web.getSettings().setGeolocationEnabled(false);
        web.getSettings().setJavaScriptEnabled(false);
        web.getSettings().setAllowFileAccess(false);
        web.getSettings().setAllowContentAccess(false);
        web.getSettings().setMixedContentMode(android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        web.getSettings().setBlockNetworkLoads(false);
        TextView state = text("Loading web page…", 14, INK);
        panel.addView(state);
        panel.addView(web, new LinearLayout.LayoutParams(-1, 0, 1));
        Button save = button("Print / Save as PDF", true, () ->
                printManager.print("Patram web page", web.createPrintDocumentAdapter("Web page"), null));
        save.setEnabled(false);
        boolean[] failed = {false};
        web.setWebViewClient(new android.webkit.WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(android.webkit.WebView view,
                    android.webkit.WebResourceRequest request) {
                return !"https".equalsIgnoreCase(request.getUrl().getScheme());
            }
            @Override public void onPageStarted(android.webkit.WebView view, String address, Bitmap icon) {
                failed[0] = false;
                save.setEnabled(false);
                state.setText("Loading web page…");
            }
            @Override public void onReceivedError(android.webkit.WebView view,
                    android.webkit.WebResourceRequest request, android.webkit.WebResourceError error) {
                if (request.isForMainFrame()) {
                    failed[0] = true;
                    save.setEnabled(false);
                    state.setText("Could not load this web page.");
                }
            }
            @Override public void onReceivedHttpError(android.webkit.WebView view,
                    android.webkit.WebResourceRequest request, android.webkit.WebResourceResponse error) {
                if (request.isForMainFrame()) {
                    failed[0] = true;
                    save.setEnabled(false);
                    state.setText("This website returned HTTP " + error.getStatusCode() + ".");
                }
            }
            @Override public void onPageFinished(android.webkit.WebView view, String address) {
                if (!failed[0]) {
                    state.setText("Web page ready");
                    save.setEnabled(true);
                }
            }
        });
        addSpaced(panel, save, 48, 8);
        addSpaced(panel, button("Close", false, dialog::dismiss), 48, 8);
        dialog.setContentView(panel);
        dialog.setOnDismissListener(ignored -> {
            web.stopLoading();
            web.clearHistory();
            web.clearCache(true);
            panel.removeView(web);
            web.destroy();
        });
        dialog.show();
        dialog.getWindow().setLayout(-1, -1);
        web.loadUrl(url);
    }

    private void addQuickRow(LinearLayout sheet, Button first, Button second) {
        LinearLayout row = new LinearLayout(this);
        LinearLayout.LayoutParams left = new LinearLayout.LayoutParams(0, -1, 1);
        left.setMarginEnd(dp(8));
        row.addView(first, left);
        row.addView(second, new LinearLayout.LayoutParams(0, -1, 1));
        addSpaced(sheet, row, 58, 8);
    }

    private void comparePdfs() {
        Source first = sources.get(0);
        Source second = sources.get(1);
        int count = Math.min(first.pages(), second.pages());
        runExport("comparison.txt", count, (output, report) -> {
            StringBuilder summary = new StringBuilder();
            summary.append("First PDF: ").append(first.pages()).append(" pages\nSecond PDF: ")
                    .append(second.pages()).append(" pages\n\n");
            for (int page = 0; page < count && !canceled; page++) {
                Bitmap a = PdfPreview.render(first.file(), page, 720, 900);
                Bitmap b = PdfPreview.render(second.file(), page, 720, 900);
                summary.append("Page ").append(page + 1).append(": ").append(a == null || b == null
                        ? "Preview unavailable" : a.sameAs(b) ? "Same at preview resolution" : "Visually different").append('\n');
                if (a != null) a.recycle();
                if (b != null) b.recycle();
                report.accept(page + 1);
            }
            Files.write(output.toPath(), summary.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        });
    }

    private void grayscalePdf() {
        Source source = sources.get(0);
        new MaterialAlertDialogBuilder(this).setTitle("Grayscale copy")
                .setMessage(R.string.gray_modes)
                .setNegativeButton("Cancel",null)
                .setNeutralButton("Flatten", (d,b) -> grayscaleExport(source,true))
                .setPositiveButton("Keep detail", (d,b) -> grayscaleExport(source,false)).show();
    }

    private void grayscaleExport(Source source, boolean flatten) {
        startWork("Preparing grayscale copy…",true);
        progress.setIndeterminate(false);
        progress.setMax(source.pages());
        progress.setProgress(0);
        worker.execute(() -> {
            File output=null;
            try {
                output=File.createTempFile("grayscale-", ".pdf", workspaceDir);
                java.util.function.IntConsumer report = n -> runOnUiThread(() -> {
                    if (!isDestroyed() && !canceled) progress.setProgress(n);
                });
                if (flatten) PdfImages.grayscale(source.file(),output,() -> canceled,report);
                else PdfGrayscale.write(source.file(),output,() -> canceled,report);
                File ready=output;
                Bitmap before=canceled ? null : PdfPreview.render(source.file(),0,1100,1500);
                Bitmap after=canceled ? null : PdfPreview.render(ready,0,1100,1500);
                runOnUiThread(() -> showComparison(source,ready,0,before,after,
                        flatten ? "Flattened grayscale" : "Grayscale"));
            } catch (IOException | RuntimeException failure) {
                if (output!=null) output.delete();
                runOnUiThread(() -> {
                    if (isDestroyed()) return;
                    boolean unsupported = failure instanceof PdfGrayscale.Unsupported && !canceled;
                    finishWork(canceled ? "Conversion canceled." : unsupported
                            ? "This PDF needs a flattened copy." : "Could not convert this PDF. Your original is intact.");
                    if (unsupported && !isFinishing()) {
                        new MaterialAlertDialogBuilder(this).setTitle("Flatten this copy?")
                                .setMessage(R.string.gray_unsupported)
                                .setNegativeButton("Cancel", null)
                                .setPositiveButton("Flatten", (d,b) -> grayscaleExport(source,true)).show();
                    }
                });
            }
        });
    }

    private void viewPdf(Source source) {
        File directory = new File(getFilesDir(), "reader");
        if (!directory.isDirectory() && !directory.mkdirs()) {
            showStatusMessage("Could not prepare the PDF reader.");
            return;
        }
        startWork("Opening reader…", false);
        worker.execute(() -> {
            File snapshot = null;
            try {
                File file = snapshot = File.createTempFile("selected-", ".pdf", directory);
                Files.copy(source.file().toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                Uri uri = androidx.core.content.FileProvider.getUriForFile(this, getPackageName() + ".files", file);
                runOnUiThread(() -> {
                    if (isDestroyed() || isFinishing()) { file.delete(); return; }
                    finishWork("");
                    startActivity(new Intent(this, ReaderActivity.class).setDataAndType(uri, "application/pdf")
                            .putExtra("display_name", source.name()).putExtra("dark", dark)
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
                });
            } catch (IOException | RuntimeException failure) {
                if (snapshot != null) snapshot.delete();
                runOnUiThread(() -> { if (!isDestroyed()) finishWork("Could not open the PDF reader."); });
            }
        });
    }
    private void signPdf(Source source) {
        LinearLayout fields = toolFields();
        fields.addView(text("Draw a visual signature. The unfinished signature is saved privately on this device until you cancel or export. It does not create a digital certificate.", 14, INK));
        EditText page = toolInput(fields, "Page number", "1");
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
            if (ink.length()>0) for (String point : ink.toString().split(";")) {
                String[] p=point.split(",");
                float x=Float.parseFloat(p[1]), y=Float.parseFloat(p[2]);
                if ("M".equals(p[0])) strokes.moveTo(x,y); else strokes.lineTo(x,y);
            }
        }
        View pad = new View(this) {
            @Override protected void onDraw(android.graphics.Canvas canvas) {
                canvas.drawColor(Color.WHITE);
                canvas.drawPath(strokes, pen);
            }
            @Override public boolean onTouchEvent(android.view.MotionEvent event) {
                switch (event.getActionMasked()) {
                    case android.view.MotionEvent.ACTION_DOWN:
                        strokes.moveTo(event.getX(), event.getY());
                        ink.append("M,").append(event.getX()).append(',').append(event.getY()).append(';');
                        return true;
                    case android.view.MotionEvent.ACTION_MOVE:
                        strokes.lineTo(event.getX(), event.getY());
                        ink.append("L,").append(event.getX()).append(',').append(event.getY()).append(';');
                        invalidate();
                        return true;
                    case android.view.MotionEvent.ACTION_UP:
                        performClick();
                        return true;
                    default:
                        return super.onTouchEvent(event);
                }
            }
            @Override public boolean performClick() { super.performClick(); return true; }
        };
        pad.setContentDescription("Signature drawing area");
        fields.addView(pad, new LinearLayout.LayoutParams(-1, dp(150)));
        addSpaced(fields, button("Clear signature", false, () -> {
            strokes.reset();
            ink.setLength(0);
            pad.invalidate();
        }), 48, 8);
        var dialog = new MaterialAlertDialogBuilder(this).setTitle("Sign PDF").setView(fields)
                .setNegativeButton("Cancel", null).setPositiveButton("Place signature", null).create();
        track(dialog,w -> {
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
            } catch (NumberFormatException failure) { page.setError("Enter a page in this PDF."); return; }
            if (strokes.isEmpty() || pad.getWidth() == 0) {
                page.setError("Draw your signature first.");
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
            dialog.dismiss();
            placeSignature(source, index, signature);
        });
    }

    private void placeSignature(Source source, int index, Bitmap signature) {
        LinearLayout fields = toolFields();
        TextView hint = text("Loading page " + (index + 1) + "…", 14, INK);
        fields.addView(hint);
        Bitmap[] previewPage = {null};
        android.graphics.RectF pageArea = new android.graphics.RectF();
        float[] position = {.65f, .82f, .28f, .10f};
        boolean resumed = restoring != null;
        if (resumed) System.arraycopy(restoring.floats(),0,position,0,4);
        View placement = new View(this) {
            private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG);
            @Override protected void onDraw(android.graphics.Canvas canvas) {
                Bitmap page = previewPage[0];
                if (page == null) return;
                float scale = Math.min((float) getWidth() / page.getWidth(), (float) getHeight() / page.getHeight());
                float w = page.getWidth() * scale, h = page.getHeight() * scale;
                pageArea.set((getWidth() - w) / 2, (getHeight() - h) / 2,
                        (getWidth() + w) / 2, (getHeight() + h) / 2);
                canvas.drawBitmap(page, null, pageArea, paint);
                float x = pageArea.left + position[0] * w, y = pageArea.top + position[1] * h;
                var target = new android.graphics.RectF(x, y, x + position[2] * w, y + position[3] * h);
                canvas.drawBitmap(signature, null, target, paint);
                paint.setStyle(android.graphics.Paint.Style.STROKE);
                paint.setStrokeWidth(dp(2));
                paint.setColor(0xff35905e);
                canvas.drawRect(target, paint);
                paint.setStyle(android.graphics.Paint.Style.FILL);
            }
            @Override public boolean onTouchEvent(android.view.MotionEvent event) {
                if (pageArea.isEmpty()) return false;
                switch (event.getActionMasked()) {
                    case android.view.MotionEvent.ACTION_DOWN:
                    case android.view.MotionEvent.ACTION_MOVE:
                        position[0] = Math.max(0, Math.min(1 - position[2],
                                (event.getX() - pageArea.left) / pageArea.width() - position[2] / 2));
                        position[1] = Math.max(0, Math.min(1 - position[3],
                                (event.getY() - pageArea.top) / pageArea.height() - position[3] / 2));
                        invalidate();
                        return true;
                    case android.view.MotionEvent.ACTION_UP:
                        performClick();
                        return true;
                    default: return super.onTouchEvent(event);
                }
            }
            @Override public boolean performClick() { super.performClick(); return true; }
        };
        placement.setContentDescription("PDF preview with signature placement");
        int height = Math.min(dp(460), (int) (getResources().getDisplayMetrics().heightPixels * .55f));
        fields.addView(placement, new LinearLayout.LayoutParams(-1, height));
        var dialog = new MaterialAlertDialogBuilder(this).setTitle("Place signature").setView(fields)
                .setNegativeButton("Cancel", null).setPositiveButton("Export", (ignored, button) ->
                        { retainExportDraft(); runExport("signed-copy.pdf", 1, (output, report) ->
                                PdfUtilities.sign(source.file(), index, signature, position[0], position[1],
                                        position[2], position[3], output)); }).create();
        String[] encoded = {null};
        track(dialog,w -> {
            w.put("draft","Place signature");
            w.put("draftPage",index);
            w.floats(position);
            if (encoded[0]==null) {
                var buffer=new java.io.ByteArrayOutputStream();
                signature.compress(Bitmap.CompressFormat.PNG,100,buffer);
                encoded[0]=android.util.Base64.encodeToString(buffer.toByteArray(),android.util.Base64.NO_WRAP);
            }
            w.put("draftInk",encoded[0]);
        });
        dialog.show();
        var export = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        export.setEnabled(false);
        worker.execute(() -> {
            Bitmap page = PdfPreview.render(source.file(), index, 1200, 1600);
            runOnUiThread(() -> {
                if (isDestroyed() || !dialog.isShowing()) {
                    if (page != null) page.recycle();
                    return;
                }
                if (page == null) {
                    hint.setText("This page could not be previewed.");
                    return;
                }
                previewPage[0] = page;
                float aspect = (float) signature.getHeight() * page.getWidth()
                        / ((float) signature.getWidth() * page.getHeight());
                if (!resumed) {
                    position[2] = Math.min(.28f, .15f / aspect);
                    position[3] = position[2] * aspect;
                }
                hint.setText("Page " + (index + 1) + " · Tap or drag to position the signature.");
                placement.invalidate();
                export.setEnabled(true);
            });
        });
    }

    private void printPdf(Source source) {
        android.print.PrintManager manager = getSystemService(android.print.PrintManager.class);
        if (manager == null) { showStatusMessage("Printing is unavailable on this device."); return; }
        manager.print(getString(R.string.app_name),
                new PdfPrintAdapter(source.file(), source.pages(), getCacheDir(), worker), null);
    }

    private void utilityDialog(String tool, File sourceFile) {
        if (tool.equals("PDF to ZIP")) {
            runExport("document.zip", 1, (output, report) -> PdfUtilities.archive(sourceFile, output));
            return;
        }
        if (tool.equals("Export text") || tool.equals("Repair PDF")) {
            runExport(tool.equals("Export text") ? "document.txt" : "repaired.pdf", 1,
                    (output, report) -> PdfUtilities.write(sourceFile, tool, "", "", output));
            return;
        }
        LinearLayout fields = toolFields();
        boolean password = tool.equals("Protect PDF") || tool.equals("Remove password");
        boolean bookmark = tool.equals("Add bookmark");
        EditText first = toolInput(fields, password ? "Owner password" : bookmark ? "Bookmark title (same title updates page)" : "Title", "");
        if (password) {
            first.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                    | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
            first.setSaveEnabled(false);
            first.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
            first.setImeOptions(first.getImeOptions() | android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        }
        EditText second = password ? null : toolInput(fields, bookmark ? "Page number" : "Author", bookmark ? "1" : "");
        var dialog = new MaterialAlertDialogBuilder(this).setTitle(tool).setView(fields)
                .setNegativeButton("Cancel", null).setPositiveButton("Export", null).create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String value = first.getText().toString();
            if ((password || bookmark) && value.isEmpty()) {
                first.setError(password ? "Enter a password." : "Enter a bookmark title.");
                return;
            }
            String extra = second == null ? "" : second.getText().toString().trim();
            if (bookmark) {
                try {
                    int page = Integer.parseInt(extra);
                    if (page < 1 || page > sources.get(0).pages()) throw new NumberFormatException();
                } catch (NumberFormatException exception) {
                    second.setError("Enter a page in this PDF.");
                    return;
                }
            }
            dialog.dismiss();
            runExport(tool.equals("Protect PDF") ? "protected.pdf" : tool.equals("Remove password")
                            ? "unlocked.pdf" : bookmark ? "bookmarked.pdf" : "metadata.pdf",
                    1, (output, report) -> PdfUtilities.write(sourceFile, tool, value, extra, output));
        });
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == PICK && result == RESULT_OK && data != null) {
            List<Uri> selected = new ArrayList<>();
            ClipData clip = data.getClipData();
            if (clip != null) {
                for (int index = 0; index < clip.getItemCount(); index++) selected.add(clip.getItemAt(index).getUri());
            } else if (data.getData() != null) {
                selected.add(data.getData());
            }
            if (!selected.isEmpty()) importFiles(selected);
        } else if (request == PICK_PASSWORD_OR_REPAIR && result == RESULT_OK && directTool != null
                && data != null && data.getData() != null) {
            Uri uri = data.getData();
            String tool = directTool;
            startWork("Reading PDF…", true);
            worker.execute(() -> {
                try {
                    inputsOnDisk.release(directInput);
                    File sourceFile = inputsOnDisk.stage(getCacheDir(), getContentResolver().openInputStream(uri),
                            MAX_BYTES, () -> canceled);
                    directInput = sourceFile;
                    runOnUiThread(() -> {
                        if (isDestroyed()) return;
                        finishWork(canceled ? "Reading canceled." : "PDF ready.");
                        if (!canceled) utilityDialog(tool, sourceFile);
                        else worker.execute(() -> inputsOnDisk.release(sourceFile));
                    });
                } catch (IOException | RuntimeException exception) {
                    runOnUiThread(() -> finishWork(canceled ? "Reading canceled." : "Could not read this PDF (25 MB limit)."));
                }
            });
        } else if (request == SAVE) {
            Workspace.Item output = exportQueue.pending();
            if (result == RESULT_OK && data != null && data.getData() != null && output != null) {
                startWork("Saving the result…", false);
                saveFile(output, data.getData());
            } else {
                finishWork(output == null && result == RESULT_OK
                        ? "This result is unavailable. Check Unsaved exports."
                        : "Save canceled. Your result is in Unsaved exports.");
            }
        }
    }

    private void importFiles(List<Uri> selected) {
        boolean images = imageMode;
        int fileLimit = images ? MAX_FILES : PDF_FILES;
        int byteLimit = images ? MAX_BYTES : PDF_BYTES;
        String itemType = images ? "image" : "PDF";
        startWork("Reading files…", true);
        progress.setIndeterminate(false);
        progress.setMax(selected.size());
        progress.setProgress(0);
        int existingCount = sources.size();
        int existingBytes = sources.stream().mapToInt(Source::size).sum();
        worker.execute(() -> {
            List<Source> added = new ArrayList<>();
            List<String> issues = new ArrayList<>();
            int remaining = byteLimit - existingBytes;
            for (int index = 0; index < selected.size() && !canceled; index++) {
                Uri uri = selected.get(index);
                if (existingCount + added.size() >= fileLimit) {
                    issues.add("The selection is limited to " + fileLimit + " files.");
                    break;
                }
                int item = index + 1;
                runOnUiThread(() -> {
                    if (isDestroyed() || canceled) return;
                    status.setText("Reading " + itemType + " " + item + " of " + selected.size() + "…");
                    progress.setProgress(item - 1);
                });
                String name = displayName(uri);
                File sourceFile;
                try {
                    sourceFile = inputsOnDisk.stage(workspaceDir, getContentResolver().openInputStream(uri),
                            remaining, () -> canceled);
                } catch (InputFiles.ReadCanceled exception) {
                    break;
                } catch (InputFiles.SizeLimitExceeded exception) {
                    issues.add(name + " exceeds the remaining space in the " + (byteLimit / 1048576) + " MB limit.");
                    continue;
                } catch (IOException | RuntimeException exception) {
                    issues.add(name + " could not be read. Try a local copy.");
                    continue;
                }
                boolean retained = false;
                try {
                    if (canceled) break;
                    int pages = images ? 1 : PdfInput.pageCount(sourceFile);
                    Bitmap thumbnail = images ? PdfImages.decode(sourceFile, 144) : PdfPreview.render(sourceFile);
                    int size = (int) sourceFile.length();
                    added.add(new Source(name, sourceFile, size, pages, thumbnail));
                    retained = true;
                    remaining -= size;
                } catch (InvalidPasswordException | PdfInput.EncryptedFile exception) {
                    issues.add(name + " is encrypted. Choose an unlocked copy.");
                } catch (PdfInput.UnsupportedFile exception) {
                    issues.add(name + " is not a PDF. Choose a PDF file.");
                } catch (IOException | RuntimeException exception) {
                    issues.add(name + (images ? " could not be opened. Choose a valid JPG or PNG."
                            : " is damaged or has no readable pages. Try another copy."));
                } finally {
                    if (!retained) inputsOnDisk.release(sourceFile);
                }
            }
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                if (canceled) {
                    worker.execute(() -> {
                        for (Source item : added) inputsOnDisk.release(item.file());
                    });
                    finishWork("Import canceled. Your previous selection is still available.");
                    return;
                }
                sources.addAll(added);
                String summary = sources.size() + " files selected.";
                finishWork(issues.isEmpty() ? summary : summary + "\n" + String.join("\n", issues));
            });
        });
    }

    private String displayName(Uri uri) { return DocumentAccess.displayName(getContentResolver(), uri, "Selected PDF"); }

    private void editPages(String tool) {
        Source source = sources.get(0);
        boolean split = tool.equals("Split");
        boolean remove = tool.equals("Remove pages");
        boolean extract = tool.equals("Extract pages");
        boolean rotate = tool.equals("Rotate");
        LinearLayout fields = new LinearLayout(this);
        fields.setOrientation(LinearLayout.VERTICAL);
        fields.setPadding(dp(20), 0, dp(20), dp(12));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(fields);
        TextView pageLabel = text("", 14, INK);
        fields.addView(pageLabel);
        PagePreviewView image = new PagePreviewView(this);
        image.setContentDescription("Selected page preview");
        fields.addView(image, new LinearLayout.LayoutParams(-1, dp(210)));
        LinearLayout navigation = new LinearLayout(this);
        fields.addView(navigation);
        int[] current = {0};
        android.widget.Spinner angle = new android.widget.Spinner(this);
        int[] degrees = {0};
        var wantedPage = new java.util.concurrent.atomic.AtomicInteger();
        fields.addView(button("Enlarge preview", false, () -> {
            if (image.getDrawable() == null) return;
            PagePreviewView enlarged = new PagePreviewView(this);
            enlarged.setImageBitmap(((android.graphics.drawable.BitmapDrawable) image.getDrawable()).getBitmap());
            enlarged.angle(degrees[0]);
            enlarged.setMinimumHeight(getResources().getDisplayMetrics().heightPixels / 2);
            enlarged.setContentDescription("Enlarged page " + (current[0] + 1));
            new MaterialAlertDialogBuilder(this).setTitle("Page " + (current[0] + 1))
                    .setView(enlarged).setPositiveButton("Close", null).show();
        }));
        Runnable showPage = () -> {
            int index = current[0];
            wantedPage.set(index);
            navigation.getChildAt(0).setEnabled(index > 0);
            navigation.getChildAt(1).setEnabled(index + 1 < source.pages());
            pageLabel.setText(getString(R.string.page_loading, index + 1, source.pages()));
            image.setImageDrawable(null);
            worker.execute(() -> {
                if (wantedPage.get() != index) return;
                Bitmap bitmap = PdfPreview.render(source.file(), index, 900, 1200);
                runOnUiThread(() -> {
                    if (isDestroyed() || !image.isAttachedToWindow() || current[0] != index) {
                        if (bitmap != null) bitmap.recycle();
                        return;
                    }
                    image.setImageBitmap(bitmap);
                    image.angle(degrees[0]);
                    pageLabel.setText(getString(bitmap == null ? R.string.page_preview_missing : R.string.page_ready,
                            index + 1, source.pages()));
                });
            });
        };
        fields.addView(text(split ? "Each comma-separated group becomes a PDF in the ZIP."
                : remove ? "Choose pages to remove. Keep at least one page."
                : extract ? "Select pages in the order you want to extract them."
                : rotate ? "Preview the rotation on selected pages." : "List pages in the new order. Omit pages to remove them.", 14, INK));
        EditText range = toolInput(fields, "Page numbers or ranges",
                remove || extract ? "" : source.pages() == 1 ? "1" : split ? "1,2-" + source.pages() : "1-" + source.pages());
        TextView summary = text("", 14, GREEN);
        summary.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        addSpaced(fields, summary, 0, 8);
        Button toggle = button("Select page", false, () -> {
            try {
                range.setText(PagePlan.toggle(range.getText().toString(), source.pages(), current[0]));
            } catch (IllegalArgumentException invalid) {
                range.setError("Use valid, non-overlapping ranges to toggle a page.");
            }
        });
        if (!split) fields.addView(toggle);
        if (!split) pagePresets(fields, range, source.pages(), extract || tool.equals("Organize"), () -> current[0]);
        android.widget.CheckBox separate = new com.google.android.material.checkbox.MaterialCheckBox(this);
        separate.setText("Save separate PDFs in a ZIP");
        separate.setChecked(true);
        if (split) {
            fields.addView(separate);
            fields.addView(button("Split at regular intervals", false, () -> splitInterval(range, source.pages(), separate)));
        }
        if (rotate) {
            android.widget.ArrayAdapter<String> options = new android.widget.ArrayAdapter<>(this,
                    android.R.layout.simple_spinner_dropdown_item, new String[]{"90° clockwise", "180°", "90° counterclockwise"});
            angle.setAdapter(options);
            fields.addView(angle);
        }
        AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setTitle(remove || extract ? tool : tool + " PDF").setView(scroll)
                .setNegativeButton("Cancel", null).setPositiveButton("Export", null).create();
        if (restoring != null) {
            current[0]=restoring.number("draftPage",0);
            range.setText(restoring.get("draftRange"));
            separate.setChecked(Boolean.parseBoolean(restoring.get("draftSeparate")));
            if (rotate) angle.setSelection(restoring.number("draftAngle",0));
        }
        track(dialog,w -> {
            w.put("draft",tool);
            w.put("draftPage",current[0]);
            w.put("draftRange",range.getText());
            w.put("draftSeparate",separate.isChecked());
            if (rotate) w.put("draftAngle",angle.getSelectedItemPosition());
        });
        dialog.setOnDismissListener(ignored -> wantedPage.set(-1));
        dialog.show();
        Runnable update = () -> {
            boolean zip = split && separate.isChecked();
            boolean valid = false;
            degrees[0] = 0;
            toggle.setText(getString(R.string.select_page_number, current[0] + 1));
            try {
                PagePlan plan = PagePlan.parse(range.getText().toString(), source.pages(), remove, zip);
                boolean included = plan.selected().contains(current[0]);
                if (included) toggle.setText(getString(R.string.deselect_page_number, current[0] + 1));
                if (rotate && included) degrees[0] = 90 * (angle.getSelectedItemPosition() + 1);
                valid = !plan.output().isEmpty();
                summary.setText(!valid ? "Keep at least one page."
                        : zip ? plan.groups().size() + " PDF files in ZIP"
                        : remove ? plan.selected().size() + " to remove · " + plan.output().size() + " remaining"
                        : rotate ? plan.selected().size() + " to rotate · " + (included ? "Rotation shown" : "Unchanged")
                        : plan.output().size() + " pages in output");
            } catch (IllegalArgumentException invalid) {
                summary.setText(range.length() == 0 ? "Select a page or enter a range."
                        : "Check page numbers (1–" + source.pages() + ")" + (zip ? "." : " and remove duplicates."));
            }
            image.angle(degrees[0]);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(valid);
        };
        range.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {}
            public void afterTextChanged(android.text.Editable s) { update.run(); }
        });
        separate.setOnCheckedChangeListener((v, checked) -> update.run());
        if (rotate) angle.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            public void onItemSelected(android.widget.AdapterView<?> parent, View v, int i, long id) { update.run(); }
            public void onNothingSelected(android.widget.AdapterView<?> parent) {}
        });
        for (int i = 0; i < 2; i++) {
            int step = i == 0 ? -1 : 1;
            navigation.addView(button(i == 0 ? "Previous" : "Next", false, () -> {
                current[0] += step;
                update.run();
                showPage.run();
            }), new LinearLayout.LayoutParams(0, dp(48), 1));
        }
        update.run();
        showPage.run();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            try {
                boolean zip = split && separate.isChecked();
                PagePlan plan = PagePlan.parse(range.getText().toString(), source.pages(), remove, zip);
                if (plan.output().isEmpty()) return;
                int rotation = 90 * (angle.getSelectedItemPosition() + 1);
                retainExportDraft();
                dialog.dismiss();
                exportPages(tool, source, plan.groups(), plan.output(), zip, rotation);
            } catch (IllegalArgumentException exception) {
                range.setError("Use page numbers from 1 to " + source.pages() + ", for example 1,3-5.");
            }
        });
    }

    private void exportPages(String tool, Source source, List<List<Integer>> groups,
                             List<Integer> selected, boolean zip, int degrees) {
        startWork(tool.equals("Rotate") ? "Rotating pages…" : "Preparing pages…", true);
        worker.execute(() -> {
            File output = null;
            try {
                output = File.createTempFile("pages-", zip ? ".zip" : ".pdf", workspaceDir);
                if (zip) {
                    PdfPages.split(source.file(), groups, output, () -> canceled);
                } else if (tool.equals("Rotate")) {
                    List<Integer> order = new ArrayList<>();
                    for (int i = 0; i < source.pages(); i++) order.add(i);
                    PdfPages.write(source.file(), order, new java.util.HashSet<>(selected), degrees, output);
                } else {
                    PdfPages.write(source.file(), selected, java.util.Collections.emptySet(), 0, output);
                }
                File verified = output;
                runOnUiThread(() -> offerOutput(verified, singleOutputName((tool.equals("Remove pages") ? "remaining-pages" : tool.equals("Extract pages") ? "extracted-pages" : tool.toLowerCase(java.util.Locale.ROOT))
                        + (zip ? ".zip" : ".pdf"))));
            } catch (IOException | RuntimeException exception) {
                if (output != null) output.delete();
                runOnUiThread(() -> finishWork(canceled ? "Export canceled." : "Export failed. Try another page selection."));
            }
        });
    }

    private void chooseCompression() {
        Source source = sources.get(0);
        new MaterialAlertDialogBuilder(this)
                .setTitle("Compress PDF on this device")
                .setItems(new String[]{"Light · Higher image quality", "Strong · Smaller images"}, (dialog, index) ->
                        compress(source, PdfCompression.Preset.values()[index]))
                .setNegativeButton("Cancel", null).show();
    }

    private void showStatusMessage(String message) {
        if (!isDestroyed()) {
            status.setText(message);
            status.setVisibility(View.VISIBLE);
        }
    }

    private void chooseBatch() {
        if (imageMode || sources.size() < 2) {
            showStatusMessage("Select at least two PDFs, then open batch tools.");
            return;
        }
        new MaterialAlertDialogBuilder(this).setTitle("Batch tools")
                .setItems(new String[]{"Compress · Light", "Compress · Strong", "Number all pages", "Watermark all pages"},
                        (dialog, index) -> {
                            List<PdfBatch.Input> inputs = new ArrayList<>();
                            for (Source file : sources) inputs.add(new PdfBatch.Input(file.name(), file.file()));
                            if (index < 2) {
                                var preset = PdfCompression.Preset.values()[index];
                                startBatch(inputs, (sourceFile, output) ->
                                        PdfCompression.write(sourceFile, preset, output, () -> canceled, page -> {}) >= 0);
                            } else {
                                configureBatchMark(inputs, index == 3);
                            }
                        }).setNegativeButton("Cancel", null).show();
    }

    private void configureBatchMark(List<PdfBatch.Input> inputs, boolean watermark) {
        LinearLayout fields = toolFields();
        EditText value = toolInput(fields, watermark ? "Watermark text" : "Starting number per PDF", watermark ? "" : "1");
        var dialog = new MaterialAlertDialogBuilder(this).setTitle(watermark ? "Batch watermark" : "Batch page numbers")
                .setView(fields).setNegativeButton("Cancel", null).setPositiveButton("Run batch", null).create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String label = value.getText().toString().trim();
            int start;
            try {
                start = watermark ? 1 : Integer.parseInt(label);
                if (start < 1) throw new NumberFormatException();
            } catch (NumberFormatException exception) {
                value.setError("Enter a positive whole number.");
                return;
            }
            if (watermark && !PdfMarks.supportsText(label)) {
                value.setError(getString(MarkText.valid(label) ? R.string.mark_font_missing : R.string.mark_invalid));
                return;
            }
            dialog.dismiss();
            startBatch(inputs, (sourceFile, output) -> {
                int count = PdfInput.pageCount(sourceFile);
                List<Integer> pages = new ArrayList<>();
                for (int page = 0; page < count; page++) pages.add(page);
                PdfMarks.write(sourceFile, pages, watermark ? label : null, start,
                        watermark ? PdfMarks.Position.CENTER : PdfMarks.Position.BOTTOM_CENTER,
                        watermark ? .25f : 1f, output, () -> canceled, page -> {});
                return true;
            });
        });
    }

    private void startBatch(List<PdfBatch.Input> inputs, PdfBatch.Operation operation) {
        List<Integer> indices = new ArrayList<>();
        for (int index = 0; index < inputs.size(); index++) indices.add(index);
        processBatch(inputs, operation, indices, true);
    }

    private void processBatch(List<PdfBatch.Input> inputs, PdfBatch.Operation operation, List<Integer> indices,
                              boolean fresh) {
        if (busy) return;
        if (fresh && !batchResults.isEmpty()) {
            new MaterialAlertDialogBuilder(this).setTitle("Replace last batch?")
                    .setMessage("This removes previous batch results. Save them first in Quick tools if you need them.")
                    .setNegativeButton("Keep batch",null)
                    .setPositiveButton("Replace", (d,b) -> {
                        PdfBatch.delete(batchResults);
                        batchResults.clear();
                        processBatch(inputs,operation,indices,true);
                    }).show();
            return;
        }
        if (fresh) {
            batchResults = new ArrayList<>();
            reopenBatchResults = null;
        }
        startWork("Processing batch on this device…", true);
        progress.setIndeterminate(false);
        progress.setMax(indices.size());
        progress.setProgress(0);
        worker.execute(() -> {
            try {
                if (fresh) {
                    List<File> batchFiles = new ArrayList<>();
                    for (PdfBatch.Input item : inputs) batchFiles.add(item.sourceFile());
                    inputsOnDisk.pinBatch(batchFiles);
                }
                var results = PdfBatch.process(inputs, indices, operation, workspaceDir, () -> canceled,
                        count -> runOnUiThread(() -> { if (!isDestroyed() && !canceled) progress.setProgress(count); }));
                runOnUiThread(() -> {
                    if (isDestroyed() || canceled) {
                        PdfBatch.delete(results);
                        finishWork("Batch canceled.");
                        return;
                    }
                    batchResults.removeIf(entry -> indices.contains(entry.index()));
                    batchResults.addAll(results);
                    batchResults.sort(java.util.Comparator.comparingInt(PdfBatch.Entry::index));
                    reopenBatchResults = () -> showBatchResults(inputs, operation);
                    finishWork("Batch finished. Review results.");
                    showBatchResults(inputs, operation);
                });
            } catch (IOException | RuntimeException exception) {
                runOnUiThread(() -> {
                    finishWork(canceled ? "Batch canceled." : "Could not finish the batch.");
                    if (!isDestroyed() && !batchResults.isEmpty()) showBatchResults(inputs, operation);
                });
            }
        });

    }

    private void showBatchResults(List<PdfBatch.Input> inputs, PdfBatch.Operation operation) {
        LinearLayout fields = toolFields();
        ScrollView scroll = new ScrollView(this);
        scroll.addView(fields);
        var dialog = new MaterialAlertDialogBuilder(this).setTitle("Batch results").setView(scroll)
                .setNegativeButton("Close", null).create();
        List<PdfBatch.Entry> snapshot = new ArrayList<>(batchResults);
        int successes = 0;
        for (PdfBatch.Entry entry : snapshot) {
            fields.addView(text(entry.name() + " · " + (entry.output() != null ? "Ready" : entry.issue()), 14, INK));
            if (entry.output() != null) {
                successes++;
                fields.addView(button("Save PDF", false, () -> {
                    dialog.dismiss();
                    runExport("batch-" + (entry.index() + 1) + ".pdf", 1, (output, report) ->
                            Files.copy(entry.output().toPath(), output.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING));
                }));
            } else if ("Processing failed".equals(entry.issue())) {
                fields.addView(button("Retry this file", false, () -> {
                    dialog.dismiss();
                    processBatch(inputs, operation, java.util.Collections.singletonList(entry.index()), false);
                }));
            }
        }
        if (successes > 0) {
            fields.addView(button("Save successful PDFs as ZIP", true, () -> {
                dialog.dismiss();
                runExport("patram-batch.zip", 1, (output, report) -> PdfBatch.zip(snapshot, output, () -> canceled));
            }));
        }
        dialog.show();
    }

    private void chooseImageLayout() {
        LinearLayout fields = toolFields();
        android.widget.Spinner paper = toolChoice(fields, "Paper size", "A4", "US Letter");
        android.widget.Spinner orientation = toolChoice(fields, "Orientation", "Portrait", "Landscape");
        android.widget.Spinner margin = toolChoice(fields, "Margins", "Standard", "None");
        if (restoring != null) {
            paper.setSelection(restoring.number("draftPaper",0));
            orientation.setSelection(restoring.number("draftOrientation",0));
            margin.setSelection(restoring.number("draftMargin",0));
        }
        AlertDialog layout = new MaterialAlertDialogBuilder(this).setTitle("Images to PDF").setView(fields)
                .setNegativeButton("Cancel", null).setPositiveButton("Create PDF", (dialog, button) -> {
                    var size = paper.getSelectedItemPosition() == 0
                            ? com.tom_roush.pdfbox.pdmodel.common.PDRectangle.A4
                            : com.tom_roush.pdfbox.pdmodel.common.PDRectangle.LETTER;
                    boolean landscape = orientation.getSelectedItemPosition() == 1;
                    int inset = margin.getSelectedItemPosition() == 0 ? 24 : 0;
                    List<File> images = new ArrayList<>();
                    for (Source source : sources) images.add(source.file());
                    retainExportDraft();
                    runExport("images.pdf", images.size(), (output, report) ->
                            PdfImages.toPdf(images, size, landscape, inset, output, () -> canceled, report));
                }).create();
        track(layout, w -> {
            w.put("draft","Images to PDF");
            w.put("draftPaper",paper.getSelectedItemPosition());
            w.put("draftOrientation",orientation.getSelectedItemPosition());
            w.put("draftMargin",margin.getSelectedItemPosition());
            w.put("draftImages",sources.size());
        });
        layout.show();
    }

    private LinearLayout toolFields() {
        LinearLayout fields = new LinearLayout(this);
        fields.setOrientation(LinearLayout.VERTICAL);
        fields.setPadding(dp(20), dp(8), dp(20), dp(8));
        return fields;
    }

    private android.widget.Spinner toolChoice(LinearLayout fields, String label, String... values) {
        TextView caption = text(label, 14, INK);
        fields.addView(caption);
        android.widget.Spinner picker = new android.widget.Spinner(this);
        picker.setId(View.generateViewId());
        caption.setLabelFor(picker.getId());
        picker.setAdapter(new android.widget.ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, values));
        fields.addView(picker, new LinearLayout.LayoutParams(-1, dp(48)));
        return picker;
    }

    private EditText toolInput(LinearLayout fields, String label, String initial) {
        TextInputLayout wrapper = new TextInputLayout(this);
        wrapper.setBoxBackgroundMode(TextInputLayout.BOX_BACKGROUND_OUTLINE);
        wrapper.setBoxCornerRadii(dp(16), dp(16), dp(16), dp(16));
        wrapper.setHint(label);
        EditText input = new TextInputEditText(wrapper.getContext());
        input.setSingleLine();
        input.setText(initial);
        wrapper.addView(input, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(8);
        fields.addView(wrapper, params);
        return input;
    }

    private void choosePageEdit(String tool) {
        if (tool.equals("Crop PDF")) chooseVisualCrop();
        else editPages(tool);
    }

    private void pagePresets(LinearLayout fields, EditText range, int count, boolean reverse,
                             java.util.function.IntSupplier current) {
        fields.addView(button("Page selection options", false, () -> {
            List<String> choices = new ArrayList<>();
            if (current != null) choices.add("Current page");
            choices.add("All");
            choices.add("Odd");
            if (count > 1) choices.add("Even");
            if (reverse && count > 1) choices.add("Reverse");
            choices.add("Clear");
            new MaterialAlertDialogBuilder(this).setTitle("Select pages")
                    .setItems(choices.toArray(new String[0]), (d, i) -> {
                        String choice = choices.get(i);
                        range.setText(switch (choice) {
                            case "Current page" -> Integer.toString(current.getAsInt() + 1);
                            case "Clear" -> "";
                            default -> choice.toLowerCase(java.util.Locale.ROOT);
                        });
                    }).show();
        }));
    }

    private void splitInterval(EditText range, int count, android.widget.CheckBox separate) {
        LinearLayout fields = toolFields();
        EditText size = toolInput(fields, "Pages per PDF", "1");
        size.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        var dialog = new MaterialAlertDialogBuilder(this).setTitle("Split at regular intervals")
                .setView(fields).setPositiveButton("Apply", null).setNegativeButton("Cancel", null).show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            try {
                range.setText(PagePlan.blocks(count, Integer.parseInt(size.getText().toString())));
                separate.setChecked(true);
                dialog.dismiss();
            } catch (IllegalArgumentException invalid) {
                size.setError("Enter a number from 1 to " + count);
            }
        });
    }

    private void chooseVisualCrop() {
        Source source = sources.get(0);
        LinearLayout fields = toolFields();
        fields.addView(text("Drag the corners to resize. Drag inside to move. Shaded content is hidden, not permanently deleted.", 13, MUTED));
        TextView pageLabel = text("Loading preview…", 14, INK);
        fields.addView(pageLabel);
        CropSelectionView selection = new CropSelectionView(this);
        int height = Math.min(dp(340), getResources().getDisplayMetrics().heightPixels / 3);
        fields.addView(selection, new LinearLayout.LayoutParams(-1, height));
        LinearLayout navigation = new LinearLayout(this);
        int[] page = {0}, generation = {0};
        boolean[] ready = {false}, closed = {false};
        EditText range = toolInput(fields, "Apply selection to pages", "1-" + source.pages());
        pagePresets(fields, range, source.pages(), false, () -> page[0]);
        fields.addView(text("The same relative selection is applied to each chosen page. Browse pages to check it first. Original PDF quality is preserved.", 12, MUTED));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(fields);
        AlertDialog dialog = new MaterialAlertDialogBuilder(this).setTitle("Crop PDF")
                .setView(scroll).setNegativeButton("Cancel", null).setPositiveButton("Export crop", null).create();
        if (restoring != null) {
            selection.restore(restoring.floats());
            range.setText(restoring.get("draftRange"));
            page[0]=restoring.number("draftPage",0);
        }
        track(dialog,w -> {
            w.put("draft","Crop PDF");
            w.put("draftPage",page[0]);
            w.put("draftRange",range.getText());
            w.floats(selection.bounds());
        });
        Runnable load = () -> {
            ready[0] = false;
            int requested = ++generation[0], index = page[0];
            pageLabel.setText("Loading page " + (index + 1) + "…");
            selection.setEnabled(false);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
            worker.execute(() -> {
                Bitmap bitmap = PdfPreview.render(source.file(), index, 1200, 1600);
                runOnUiThread(() -> {
                    if (closed[0] || isDestroyed() || generation[0] != requested) {
                        if (bitmap != null) bitmap.recycle();
                        return;
                    }
                    selection.setPage(bitmap);
                    ready[0] = bitmap != null;
                    selection.setEnabled(ready[0]);
                    pageLabel.setText(bitmap == null ? "Preview unavailable. Try another PDF." : "Page " + (index + 1) + " of " + source.pages());
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(ready[0]);
                });
            });
        };
        navigation.addView(button("Previous", false, () -> { if (ready[0] && page[0] > 0) { page[0]--; load.run(); } }), new LinearLayout.LayoutParams(0, -2, 1));
        navigation.addView(button("Next", false, () -> { if (ready[0] && page[0] < source.pages()-1) { page[0]++; load.run(); } }), new LinearLayout.LayoutParams(0, -2, 1));
        fields.addView(navigation, 3);
        fields.addView(button("Reset selection", false, selection::reset), 4);
        dialog.setOnDismissListener(ignored -> { closed[0]=true; selection.release(); });
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            if (!ready[0]) return;
            java.util.LinkedHashSet<Integer> selected = new java.util.LinkedHashSet<>();
            try { for (var group : PdfPages.ranges(range.getText().toString(), source.pages())) selected.addAll(group); }
            catch (IllegalArgumentException exception) { range.setError("Use pages 1 to " + source.pages()); return; }
            if (selected.isEmpty()) { range.setError("Choose at least one page."); return; }
            float[] bounds = selection.bounds();
            List<Integer> pages = new ArrayList<>(selected);
            retainExportDraft();
            dialog.dismiss();
            runExport("cropped.pdf", pages.size(), (output, report) ->
                    PdfEdits.cropSelection(source.file(), pages, bounds, output, () -> canceled, report));
        });
        load.run();
    }

    private void chooseForm() {
        Source source = sources.get(0);
        startWork("Reading form fields…", true);
        worker.execute(() -> {
            try {
                List<PdfEdits.Field> fields = PdfEdits.fields(source.file());
                runOnUiThread(() -> {
                    if (isDestroyed()) return;
                    boolean wasCanceled = canceled;
                    finishWork(wasCanceled ? "Canceled." : fields.isEmpty()
                            ? "No editable text fields or checkboxes found." : "Choose a field to edit.");
                    if (wasCanceled || fields.isEmpty()) return;
                    String[] names = fields.stream().map(PdfEdits.Field::name).toArray(String[]::new);
                    new MaterialAlertDialogBuilder(this).setTitle("Fill PDF form")
                            .setItems(names, (dialog, index) -> editFormField(source, fields.get(index)))
                            .setNegativeButton("Cancel", null).show();
                });
            } catch (IOException | RuntimeException exception) {
                runOnUiThread(() -> finishWork("Could not open this form. Choose a readable, unsigned PDF."));
            }
        });
    }

    private void editFormField(Source source, PdfEdits.Field field) {
        LinearLayout panel = toolFields();
        EditText input = field.checkbox() ? null : toolInput(panel, "New value", field.value());
        android.widget.CheckBox checkbox = new com.google.android.material.checkbox.MaterialCheckBox(this);
        if (field.checkbox()) {
            checkbox.setText("Checked");
            checkbox.setChecked(Boolean.parseBoolean(field.value()));
            panel.addView(checkbox);
        }
        new MaterialAlertDialogBuilder(this).setTitle(field.name()).setView(panel)
                .setNegativeButton("Cancel", null).setPositiveButton("Export copy", (dialog, which) -> {
                    String value = input == null ? Boolean.toString(checkbox.isChecked()) : input.getText().toString();
                    runExport("filled-form.pdf", 1, (output, report) -> PdfEdits.fill(source.file(), field, value, output));
                }).show();
    }

    private void chooseMarks(String tool) {
        Source source = sources.get(0);
        boolean jpg = tool.equals("PDF to JPG");
        boolean watermark = tool.equals("Watermark PDF");
        boolean addText = tool.equals("Add text");
        boolean textMark = watermark || addText;
        LinearLayout fields = toolFields();
        ScrollView scroll = new ScrollView(this);
        scroll.addView(fields);
        EditText range = toolInput(fields, "Pages (for example 1,3-5)", source.pages() == 1 ? "1" : "1-" + source.pages());
        pagePresets(fields, range, source.pages(), false, null);
        EditText value = jpg ? null : toolInput(fields, textMark ? "Text" : "Starting number", textMark ? "" : "1");
        if (textMark) fields.addView(text(getString(R.string.mark_languages), 13, MUTED));
        EditText size = addText ? toolInput(fields, "Font size (points)", "16") : null;
        android.widget.Spinner position = jpg ? null : toolChoice(fields, "Position",
                "Bottom center", "Bottom left", "Bottom right", "Center", "Top left", "Top center", "Top right");
        android.widget.Spinner opacity = watermark ? toolChoice(fields, "Opacity", "25%", "50%", "75%", "100%") : null;
        AlertDialog dialog = new MaterialAlertDialogBuilder(this).setTitle(tool).setView(scroll)
                .setNegativeButton("Cancel", null).setPositiveButton("Export", null).create();
        if (restoring != null) {
            range.setText(restoring.get("draftRange"));
            if (value!=null) value.setText(restoring.get("draftText"));
            if (size!=null) size.setText(restoring.get("draftSize"));
            if (position!=null) position.setSelection(restoring.number("draftPos",0));
            if (opacity!=null) opacity.setSelection(restoring.number("draftAlpha",0));
        }
        track(dialog,w -> {
            w.put("draft",tool);
            w.put("draftRange",range.getText());
            if (value!=null) w.put("draftText",value.getText());
            if (size!=null) w.put("draftSize",size.getText());
            if (position!=null) w.put("draftPos",position.getSelectedItemPosition());
            if (opacity!=null) w.put("draftAlpha",opacity.getSelectedItemPosition());
        });
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            List<Integer> pages = new ArrayList<>();
            try {
                for (List<Integer> group : PdfPages.ranges(range.getText().toString(), source.pages())) pages.addAll(group);
                if (new java.util.HashSet<>(pages).size() != pages.size()) throw new IllegalArgumentException();
            } catch (IllegalArgumentException exception) {
                range.setError("List each page only once, from 1 to " + source.pages() + ".");
                return;
            }
            if (jpg) {
                retainExportDraft();
                dialog.dismiss();
                String name = pages.size() == 1 ? "page-" + (pages.get(0) + 1) + ".jpg" : "pages.zip";
                runExport(name, pages.size(), (output, report) ->
                        PdfImages.toJpg(source.file(), pages, output, () -> canceled, report));
                return;
            }
            String label = value.getText().toString().trim();
            int start;
            try {
                start = textMark ? 1 : Integer.parseInt(label);
                if (start < 1) throw new NumberFormatException();
            } catch (NumberFormatException exception) {
                value.setError("Enter a positive whole number.");
                return;
            }
            if (textMark && !PdfMarks.supportsText(label)) {
                value.setError(getString(MarkText.valid(label) ? R.string.mark_font_missing : R.string.mark_invalid));
                return;
            }
            PdfMarks.Position[] positions = {PdfMarks.Position.BOTTOM_CENTER, PdfMarks.Position.BOTTOM_LEFT,
                    PdfMarks.Position.BOTTOM_RIGHT, PdfMarks.Position.CENTER, PdfMarks.Position.TOP_LEFT,
                    PdfMarks.Position.TOP_CENTER, PdfMarks.Position.TOP_RIGHT};
            PdfMarks.Position placement = positions[position.getSelectedItemPosition()];
            float alpha = watermark ? (opacity.getSelectedItemPosition() + 1) * 0.25f : 1f;
            float fontSize = watermark ? 42 : 12;
            if (addText) {
                try {
                    fontSize = Integer.parseInt(size.getText().toString().trim());
                    if (fontSize < 6 || fontSize > 96) throw new NumberFormatException();
                } catch (NumberFormatException exception) {
                    size.setError("Enter 6 to 96 points.");
                    return;
                }
            }
            float exportSize = fontSize;
            if (!textMark) retainExportDraft();
            dialog.dismiss();
            if (textMark) {
                adjustTextPlacement(source, pages, label, placement, exportSize, alpha, watermark);
                return;
            }
            previewMarkedExport(watermark ? "watermarked.pdf" : addText ? "edited.pdf" : "numbered.pdf", pages.get(0), (output, report) ->
                    PdfMarks.write(source.file(), pages, textMark ? label : null, start, placement, alpha, exportSize,
                            output, () -> canceled, report));
        });
    }

    private interface ExportJob {
        void write(File output, java.util.function.IntConsumer progress) throws IOException;
    }

    private void adjustTextPlacement(Source source, List<Integer> pages, String label,
                                     PdfMarks.Position position, float initialSize, float initialAlpha, boolean watermark) {
        LinearLayout fields = toolFields();
        fields.addView(text("Drag to position the text. Review the final PDF to check the exact lettering.", 13, MUTED));
        float[] settings = {.5f, .5f, initialSize, initialAlpha};
        switch (position) {
            case TOP_LEFT, BOTTOM_LEFT -> settings[0]=.15f;
            case TOP_RIGHT, BOTTOM_RIGHT -> settings[0]=.85f;
            default -> {}
        }
        switch (position) {
            case TOP_LEFT, TOP_CENTER, TOP_RIGHT -> settings[1]=.1f;
            case BOTTOM_LEFT, BOTTOM_CENTER, BOTTOM_RIGHT -> settings[1]=.9f;
            default -> {}
        }
        float initialX=settings[0], initialY=settings[1];
        int[] current = {0};
        if (restoring!=null) {
            System.arraycopy(restoring.floats(),0,settings,0,4);
            current[0]=Math.min(pages.size()-1,Math.max(0,restoring.number("draftIndex",0)));
        }
        java.util.concurrent.atomic.AtomicInteger generation = new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.atomic.AtomicBoolean closed = new java.util.concurrent.atomic.AtomicBoolean();
        TextView status = text("Preparing preview…", 14, INK);
        fields.addView(status);
        MarkLayout.History history = new MarkLayout.History();
        history.record(settings);
        android.widget.SeekBar sizeControl=new android.widget.SeekBar(this);
        android.widget.SeekBar alphaControl=new android.widget.SeekBar(this);
        Button undo=button("Undo",false,()->{});
        Button redo=button("Redo",false,()->{});
        Runnable syncHistory=()->{
            undo.setEnabled(history.canUndo());
            redo.setEnabled(history.canRedo());
        };
        Runnable commit=()->{
            history.record(settings);
            syncHistory.run();
        };
        MarkPlacementView previewView = new MarkPlacementView(this,label,settings,commit);
        fields.addView(previewView, new LinearLayout.LayoutParams(-1,
                Math.min(dp(360), getResources().getDisplayMetrics().heightPixels/3)));
        ScrollView scroll = new ScrollView(this); scroll.addView(fields);
        AlertDialog dialog = new MaterialAlertDialogBuilder(this).setTitle(watermark ? "Adjust watermark" : "Adjust text")
                .setView(scroll).setNegativeButton("Cancel", null).setPositiveButton("Review PDF", null).create();
        track(dialog,w -> {
            w.put("draft",watermark ? "Adjust watermark" : "Adjust text");
            w.put("draftText",label);
            w.put("draftPosition",position.name());
            w.put("draftPages",android.text.TextUtils.join(",",pages));
            w.put("draftIndex",current[0]);
            w.floats(settings);
        });
        Runnable loadPage = () -> {
            int request=generation.incrementAndGet(), page=pages.get(current[0]);
            previewView.release();
            status.setText(getString(R.string.mark_loading,page+1));
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
            worker.execute(() -> {
                if (closed.get() || generation.get()!=request) return;
                int[] dimensions=new int[2];
                Bitmap result=PdfPreview.render(source.file(),page,1200,1600,dimensions);
                runOnUiThread(() -> {
                    if (closed.get() || isDestroyed() || generation.get()!=request) {
                        if (result!=null) result.recycle();
                        return;
                    }
                    previewView.setPage(result,dimensions[0],dimensions[1]);
                    status.setText(result==null ? getString(R.string.mark_failed) :
                            getString(R.string.mark_page,page+1,source.pages()));
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(result!=null);
                });
            });
        };
        LinearLayout navigation=new LinearLayout(this);
        Button previous=button("Previous",false,()->{});
        Button next=button("Next",false,()->{});
        Runnable browse=()->{
            previous.setEnabled(current[0]>0);
            next.setEnabled(current[0]+1<pages.size());
            loadPage.run();
        };
        previous.setOnClickListener(v->{current[0]--;browse.run();});
        next.setOnClickListener(v->{current[0]++;browse.run();});
        navigation.addView(previous,new LinearLayout.LayoutParams(0,dp(48),1));
        navigation.addView(next,new LinearLayout.LayoutParams(0,dp(48),1));
        fields.addView(navigation);
        TextView sizeLabel=text("",14,INK);
        TextView opacityLabel=text("",14,INK);
        fields.addView(sizeLabel);
        sizeControl.setContentDescription("Text size");
        sizeControl.setMax(114);
        fields.addView(sizeControl,new LinearLayout.LayoutParams(-1,dp(48)));
        alphaControl.setMax(95);
        if (watermark) {
            fields.addView(opacityLabel);
            alphaControl.setContentDescription("Watermark opacity");
            fields.addView(alphaControl,new LinearLayout.LayoutParams(-1,dp(48)));
        }
        Runnable update=()->{
            sizeLabel.setText(getString(R.string.mark_size,Math.round(settings[2])));
            opacityLabel.setText(getString(R.string.mark_opacity,Math.round(settings[3]*100)));
            previewView.update();
            syncHistory.run();
        };
        android.widget.SeekBar.OnSeekBarChangeListener listener=new android.widget.SeekBar.OnSeekBarChangeListener(){
            private boolean tracking;
            public void onProgressChanged(android.widget.SeekBar bar,int value,boolean user){
                if (!user) return;
                if (bar==sizeControl) settings[2]=value+6;
                else settings[3]=(value+5)/100f;
                if (!tracking) commit.run();
                update.run();
            }
            public void onStartTrackingTouch(android.widget.SeekBar bar){tracking=true;}
            public void onStopTrackingTouch(android.widget.SeekBar bar){tracking=false;commit.run();}
        };
        sizeControl.setOnSeekBarChangeListener(listener);
        alphaControl.setOnSeekBarChangeListener(listener);
        Runnable sync=()->{
            sizeControl.setProgress(Math.round(settings[2])-6);
            alphaControl.setProgress(Math.round(settings[3]*100)-5);
            update.run();
        };
        undo.setOnClickListener(v->{history.step(-1,settings);sync.run();});
        redo.setOnClickListener(v->{history.step(1,settings);sync.run();});
        LinearLayout actions=new LinearLayout(this);
        actions.addView(undo,new LinearLayout.LayoutParams(0,dp(48),1));
        actions.addView(redo,new LinearLayout.LayoutParams(0,dp(48),1));
        actions.addView(button("Reset position",false,()->{
            settings[0]=initialX; settings[1]=initialY; commit.run(); update.run();
        }),new LinearLayout.LayoutParams(0,dp(48),1.6f));
        fields.addView(actions);
        sync.run();
        fields.addView(text("Placement applies to all selected pages. Long text is fitted to each page.",12,MUTED));
        dialog.setOnDismissListener(ignored -> {closed.set(true);generation.incrementAndGet();previewView.release();});
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            float x=settings[0],y=settings[1],size=settings[2],alpha=settings[3];
            retainExportDraft();
            dialog.dismiss();
            previewMarkedExport(watermark ? "watermarked.pdf" : "edited.pdf",pages.get(current[0]),(output,report) ->
                    PdfMarks.writeAt(source.file(),pages,label,x,y,size,alpha,output,() -> canceled,report));
        });
        browse.run();
    }

    private void previewMarkedExport(String name, int page, ExportJob job) {
        startWork("Preparing placement preview…", true);
        worker.execute(() -> {
            File output = null;
            try {
                output = File.createTempFile("placement-", ".pdf", workspaceDir);
                job.write(output, ignored -> {});
                if (canceled) { output.delete(); runOnUiThread(() -> finishWork("Canceled.")); return; }
                Bitmap bitmap = PdfPreview.render(output, page, 1200, 1600);
                File result = output;
                runOnUiThread(() -> {
                    if (isDestroyed() || canceled) { result.delete(); if (bitmap != null) bitmap.recycle(); finishWork("Canceled."); return; }
                    if (bitmap == null) { result.delete(); finishWork("Preview unavailable. Try another PDF."); return; }
                    Workspace draft=exportingEdit;
                    keepOutput(result, singleOutputName(name));
                    finishWork("Review placement before saving.");
                    ImageView image = new ImageView(this);
                    image.setImageBitmap(bitmap);
                    image.setAdjustViewBounds(true);
                    image.setScaleType(ImageView.ScaleType.FIT_CENTER);
                    image.setContentDescription("PDF placement preview, page " + (page + 1));
                    AlertDialog review = new MaterialAlertDialogBuilder(this).setTitle("Review · Page " + (page + 1))
                            .setView(image).setNegativeButton("Keep for later", null)
                            .setPositiveButton("Save copy", (dialog, which) -> openSavePicker()).create();
                    if (draft!=null) {
                        review.setButton(AlertDialog.BUTTON_NEUTRAL,"Edit again",(d,b) -> {
                            resumeDraft(draft);
                            if (trackedEditor!=null && trackedEditor.isShowing()) {
                                removeOutput(result);
                                render();
                            }
                        });
                    }
                    review.setOnDismissListener(ignored -> { image.setImageDrawable(null); bitmap.recycle(); });
                    review.show();
                });
            } catch (IOException | RuntimeException exception) {
                if (output != null) output.delete();
                runOnUiThread(() -> finishWork(canceled ? "Canceled." : "Could not prepare preview. Your original is intact."));
            }
        });
    }

    private String singleOutputName(String suggestion) {
        if (imageMode || sources.size() != 1) return suggestion;
        return ExportFile.name(sources.get(0).name(), suggestion);
    }

    private void runExport(String name, int count, ExportJob job) {
        String suggested = name.equals("repaired.pdf") || name.equals("unlocked.pdf")
                || name.startsWith("batch-") || name.equals("patram-batch.zip")
                ? name : singleOutputName(name);
        startWork("Preparing export on this device…", true);
        progress.setIndeterminate(false);
        progress.setMax(count);
        progress.setProgress(0);
        worker.execute(() -> {
            File output = null;
            try {
                output = File.createTempFile("export-", ".tmp", workspaceDir);
                job.write(output, completed -> runOnUiThread(() -> {
                    if (!isDestroyed() && !canceled) progress.setProgress(completed);
                }));
                File verified = output;
                runOnUiThread(() -> offerOutput(verified, suggested));
            } catch (IOException | RuntimeException exception) {
                if (output != null) output.delete();
                String message = exception instanceof OfficeExports.NoSelectableText
                        ? "No selectable text was found. Scanned pages need OCR before this conversion."
                        : exception instanceof PdfImages.PngSizeLimit
                        ? "This PNG exceeds the 16-megapixel full-resolution limit. Choose a smaller PNG or a JPG."
                        : "Export failed. Try another file or fewer pages. Your originals are intact.";
                runOnUiThread(() -> finishWork(canceled ? "Export canceled." : message));
            }
        });
    }

    private void compress(Source source, PdfCompression.Preset preset) {
        startWork("Compressing images on this device…", true);
        progress.setIndeterminate(false);
        progress.setMax(source.pages());
        progress.setProgress(0);
        worker.execute(() -> {
            File output = null;
            try {
                output = File.createTempFile("compressed-", ".pdf", workspaceDir);
                int changed = PdfCompression.write(source.file(), preset, output, () -> canceled,
                        page -> runOnUiThread(() -> {
                            if (!isDestroyed() && !canceled) progress.setProgress(page);
                        }));
                if (changed < 0) {
                    output.delete();
                    runOnUiThread(() -> finishWork(canceled ? "Compression canceled."
                            : "This preset could not make the PDF smaller. Your original is intact."));
                    return;
                }
                Bitmap before = canceled ? null : PdfPreview.render(source.file(), changed, 1100, 1500);
                Bitmap after = canceled ? null : PdfPreview.render(output, changed, 1100, 1500);
                File verified = output;
                runOnUiThread(() -> showComparison(source, verified, changed, before, after, "Compressed"));
            } catch (IOException | RuntimeException exception) {
                if (output != null) output.delete();
                runOnUiThread(() -> finishWork(canceled ? "Compression canceled."
                        : "This PDF could not be compressed. If it is signed, use an unsigned copy. Your original is intact."));
            }
        });
    }

    private void showComparison(Source source, File output, int page, Bitmap before, Bitmap after, String mode) {
        boolean compressed = mode.equals("Compressed");
        if (isDestroyed() || canceled) {
            output.delete();
            if (before != null) before.recycle();
            if (after != null) after.recycle();
            finishWork("Processing canceled.");
            return;
        }
        keepOutput(output, source.name().replaceFirst("(?i)\\.pdf$", "") + (compressed ? "-compressed.pdf" : "-grayscale.pdf"));
        long saved = source.size() - output.length();
        double percent = 100.0 * saved / source.size();
        String summary = compressed ? String.format(java.util.Locale.getDefault(),
                "%,d → %,d bytes · %.1f%% smaller", source.size(), output.length(), percent)
                : getString(R.string.gray_sizes,android.text.format.Formatter.formatFileSize(this,source.size()),
                        android.text.format.Formatter.formatFileSize(this,output.length()));
        finishWork(summary);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(20), dp(8), dp(20), dp(8));
        panel.addView(text(summary, 14, INK));
        if (before != null && after != null) {
            TextView label = text(mode + " · Page " + (page + 1), 14, INK);
            panel.addView(label);
            ImageView image = new ImageView(this);
            image.setImageBitmap(after);
            image.setContentDescription(label.getText());
            panel.addView(image, new LinearLayout.LayoutParams(-1, dp(280)));
            boolean[] original = {false};
            panel.addView(button("Switch original / result", false, () -> {
                original[0] = !original[0];
                image.setImageBitmap(original[0] ? before : after);
                label.setText((original[0] ? "Original" : mode) + " · Page " + (page + 1));
                image.setContentDescription(label.getText());
            }));
        } else {
            panel.addView(text("Page preview unavailable.", 14, MUTED));
        }
        ScrollView scroll = new ScrollView(this);
        scroll.addView(panel);
        new MaterialAlertDialogBuilder(this).setTitle(compressed ? "Compression result" : mode).setView(scroll)
                .setNegativeButton("Keep for later", null)
                .setPositiveButton("Save PDF", (dialog, button) -> openSavePicker()).show();
    }

    private void offerOutput(File output, String name) {
        if (isDestroyed() || canceled) {
            output.delete();
            finishWork("Processing canceled. Your selected PDFs are still available.");
            return;
        }
        keepOutput(output, name);
        openSavePicker();
    }

    private void prepareMerge() {
        String base = filename.getText().toString().trim().replaceFirst("(?i)\\.pdf$", "")
                .replaceAll("[\\p{Cntrl}<>:\"/\\\\|?*]", "_").replaceFirst("[. ]+$", "");
        if (base.isEmpty()) {
            filename.setError("Enter a filename.");
            filename.requestFocus();
            return;
        }
        String outputName = base + ".pdf";
        List<Source> ordered = new ArrayList<>(sources);
        startWork("Merging " + ordered.size() + " PDFs on this device…", true);
        worker.execute(() -> {
            File output = null;
            try {
                output = File.createTempFile("merged-", ".pdf", workspaceDir);
                List<File> documents = new ArrayList<>();
                for (Source source : ordered) documents.add(source.file());
                int expected = ordered.stream().mapToInt(Source::pages).sum();
                PdfMerge.write(documents, expected, output);
                File verified = output;
                runOnUiThread(() -> offerOutput(verified, outputName));
            } catch (IOException | RuntimeException exception) {
                if (output != null) output.delete();
                runOnUiThread(() -> finishWork(canceled ? "Merge canceled. Your selected PDFs are still available."
                        : "Merge failed. Try again or remove a file and retry. Your originals are intact."));
            }
        });
    }

    private void openSavePicker() {
        startWork("Choose where to save the result…", false);
        try {
            startActivityForResult(DocumentAccess.create(exportQueue.pending().name()), SAVE);
        } catch (RuntimeException exception) {
            finishWork("The save picker could not open. Try saving again.");
        }
    }

    private void saveFile(Workspace.Item item, Uri destination) {
        File output = item.file();
        if (!"content".equals(destination.getScheme())) {
            finishWork("Unable to save here. Check Unsaved exports.");
            return;
        }
        status.setText("Saving and verifying the result…");
        worker.execute(() -> {
            try {
                ExportFile.Result result = DocumentAccess.save(getContentResolver(), item, destination);
                String label = DocumentAccess.displayName(getContentResolver(), destination, item.name());
                runOnUiThread(() -> {
                    if (isDestroyed() || isFinishing()) return;
                    if (result != ExportFile.Result.VERIFIED) {
                        saveProblem(result == ExportFile.Result.UNREADABLE
                                ? "The file was written, but this location did not allow verification. Check the saved file before discarding your recovery copy."
                                : "The saved file does not match the export. Try a different location.");
                        return;
                    }
                    removeOutput(output);
                    finishWork("Saved " + label);
                    String mime = ExportFile.mime(item.name());
                    new MaterialAlertDialogBuilder(this).setTitle("File saved")
                            .setMessage(label + " · " + android.text.format.Formatter.formatFileSize(this, item.size()))
                            .setNegativeButton("Done", null)
                            .setNeutralButton("Share", (d,b) -> useExport(destination, mime, true))
                            .setPositiveButton("Open", (d,b) -> useExport(destination, mime, false)).show();
                });
            } catch (IOException | RuntimeException failure) {
                runOnUiThread(() -> saveProblem("Saving failed. The destination may contain a partial file."));
            }
        });
    }

    private void saveProblem(String message) {
        if (isDestroyed() || isFinishing()) return;
        finishWork("Recovery copy kept in Unsaved exports.");
        new MaterialAlertDialogBuilder(this).setTitle("Export kept")
                .setMessage(message + "\n\nYour result is in Unsaved exports.")
                .setNegativeButton("Keep for later", null)
                .setPositiveButton("Save elsewhere", (d,b) -> openSavePicker()).show();
    }

    private void useExport(Uri uri, String mime, boolean share) {
        try {
            startActivity(DocumentAccess.openOrShare(this, uri, mime, share, dark));
        } catch (RuntimeException unavailable) {
            android.widget.Toast.makeText(this, "File saved. Open it from your file manager.",
                    android.widget.Toast.LENGTH_LONG).show();
        }
    }

    private void startWork(String message, boolean canCancel) {
        busy = true;
        canceled = false;
        cancelable = canCancel;
        cancel.setEnabled(true);
        progress.setIndeterminate(true);
        status.setText(message);
        render();
    }

    private void finishWork(String message) {
        if (isDestroyed()) return;
        busy = false;
        if (exportingEdit != null) {
            interruptedEdit=exportingEdit;
            exportingEdit=null;
            if (hasWindowFocus()) offerContinue();
            else getWindow().getDecorView().post(() -> {
                if (hasWindowFocus()) offerContinue();
            });
        }
        status.setText(message);
        render();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (ReaderSession.load(this) != null) {
            startActivity(new Intent(this, ReaderActivity.class)
                    .putExtra("resume_session", true).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
        } else {
            offerContinue();
        }
    }

    @Override
    protected void onDestroy() {
        canceled = true;
        List<Source> retained = new ArrayList<>(sources);
        retained.addAll(pdfSources);
        retained.addAll(imageSources);
        worker.execute(() -> {
            for (Source item : retained) inputsOnDisk.retain(item.file());
            inputsOnDisk.close();
        });
        worker.shutdown();
        super.onDestroy();
    }
}

