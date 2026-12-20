package com.patram.pdf;

import android.print.PrintAttributes;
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
    static final int PICK_PDF = 1;
    static final int PICK_IMAGES = 4;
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
    private TextView heading;
    private TextView description;
    private LinearLayout filenameContainer;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private LinearLayout rows;
    private ScrollView homeScroll;
    private Button choose;
    private Button createPdf, finishImages;
    private android.widget.ImageButton themeButton;

    private EditText filename;
    private TextView status;
    private ProgressBar progress;
    private Button retrySave;
    private final ExportQueue exportQueue = new ExportQueue();
    private volatile boolean canceled;

    private boolean busy;
    private Button findTools, clearSelection, addFiles, batchHistory;
    private HomePanel home;
    private boolean managing;
    private final List<HomePanel.Recent> recents = new ArrayList<>();
    private static final int PDF_FILES = 20;
    private static final int PDF_BYTES = 50 * 1024 * 1024;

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
                if (k.startsWith("draft") || k.startsWith("value") || k.equals("editing")
                        || k.startsWith("ink.") || k.equals("inkCount") || k.startsWith("crop") || k.equals("overlayAngle"))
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
        new PatramDialog(this,style).setTitle("Unsaved exports · newest first")
                .setItems(names, (dialog, index) -> {
                    exportActions(unsaved.get(index),"");
                }).setNegativeButton("Close",null).show();
    }

    private void confirmClear() {
        new PatramDialog(this,style).setTitle("Clear workspace?")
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
                    imageMode=false; managing=false; recents.clear();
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
        new PatramDialog(this,style).setTitle("Continue editing?")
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
        if (!draft.get("draftImage").isEmpty()) loadWatermark(null,draft);
        else resumeDraft(draft,null);
    }

    private void resumeDraft(Workspace draft,WatermarkImage photo) {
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
                case "Add text", "Watermark PDF", "Add page numbers", "PDF to JPG" -> chooseMarks(type,photo);
                case "Split", "Rotate", "Organize" -> editPages(type);
                case "Draw signature" -> signPdf(source);
                case "Place signature" -> {
                    byte[] png=android.util.Base64.decode(restoring.get("draftInk"),android.util.Base64.NO_WRAP);
                    Bitmap signature=android.graphics.BitmapFactory.decodeByteArray(png,0,png.length);
                    if (signature==null) throw new IllegalArgumentException();
                    placeSignature(source,page,signature,priorInk(restoring));
                }
                case "Adjust watermark", "Adjust text", "Adjust numbers" -> {
                    List<Integer> pages = new ArrayList<>();
                    for (String part : restoring.get("draftPages").split(",")) {
                        int index=Integer.parseInt(part);
                        if (index<0 || index>=source.pages()) throw new IllegalArgumentException();
                        pages.add(index);
                    }
                    float[] values=restoring.floats();
                    adjustTextPlacement(source,pages,restoring.get("draftText"),
                            PdfMarks.Position.valueOf(restoring.get("draftPosition")),
                            values[2],values[3],type.equals("Adjust watermark"),
                            new MarkDesign(draft.number("draftFont",0),draft.number("draftFace",0),
                                    draft.number("draftColor",MarkDesign.COLORS[0]),Boolean.parseBoolean(draft.get("draftRepeat")),
                                    photo==null ? null:photo.bitmap(),draft.get("draftPattern"),draft.number("draftStart",1),
                                    draft.number("draftMargin",0)),photo);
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
        // Preserve in-memory files and recents without layering dark and light attributes.
        var fresh=getResources().newTheme();
        fresh.applyStyle(dark ? R.style.PatramDarkTheme : R.style.PatramTheme,true);
        getTheme().setTo(fresh);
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
        homeScroll=scroll;
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        root.addView(scroll, new android.widget.FrameLayout.LayoutParams(-1, -1));
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(PatramStyle.GUTTER), dp(8), dp(PatramStyle.GUTTER), dp(16));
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
        aboutLayout.setMarginStart(dp(10));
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
        header.addView(about, aboutLayout);
        content.addView(header);
        findTools = button("Search PDF tools", false, () -> home.catalog(false,true));
        findTools.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.nav_search,0,0,0);
        findTools.setTextColor(MUTED);
        androidx.core.widget.TextViewCompat.setCompoundDrawableTintList(findTools, findTools.getTextColors());
        findTools.setCompoundDrawablePadding(dp(10));
        findTools.setPadding(dp(16),0,dp(86),0);
        findTools.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        GradientDrawable searchFill = background(surface,24);
        searchFill.setStroke(dp(1),style.outline);
        findTools.setBackground(searchFill);
        android.widget.FrameLayout search = new android.widget.FrameLayout(this);
        search.addView(findTools,new android.widget.FrameLayout.LayoutParams(-1,-2));
        TextView badge = text(HomeTool.values().length + " tools",11,MUTED);
        badge.setPadding(dp(9),dp(3),dp(9),dp(3));
        badge.setBackground(background(control,16));
        var badgeLayout = new android.widget.FrameLayout.LayoutParams(-2,-2,Gravity.END|Gravity.CENTER_VERTICAL);
        badgeLayout.setMarginEnd(dp(12));
        search.addView(badge,badgeLayout);
        addSpaced(content,search,48,12);

        LinearLayout hero = new LinearLayout(this);
        hero.setGravity(Gravity.CENTER_VERTICAL);
        hero.setPadding(dp(18),dp(10),dp(4),dp(10));
        hero.setBackground(background(0xff103f34,28));
        addSpaced(content,hero,148,13);
        LinearLayout copy = new LinearLayout(this);
        copy.setOrientation(LinearLayout.VERTICAL);
        hero.addView(copy,new LinearLayout.LayoutParams(0,-2,1));
        ImageView art = new ImageView(this);
        art.setImageResource(R.drawable.paper_stack);
        int artSize = getResources().getConfiguration().fontScale > 1.25f ? 0 : getResources().getConfiguration().screenWidthDp < 360 ? 92 : 136;
        hero.addView(art,new LinearLayout.LayoutParams(dp(artSize),dp(128)));
        heading = text("",24,Color.WHITE);
        heading.setMaxLines(2);
        heading.setEllipsize(android.text.TextUtils.TruncateAt.END);
        heading.setLetterSpacing(-.035f);
        heading.setTypeface(Typeface.DEFAULT_BOLD);
        if (android.os.Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
        copy.addView(heading);
        description = text("",13,0xffc3ded4);
        description.setPadding(0,dp(4),0,dp(14));
        copy.addView(description);
        LinearLayout actions = new LinearLayout(this);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        copy.addView(actions);
        choose = button("Select PDF", true, () -> {
            if (imageMode) { switchInputMode(); return; }
            if (sources.isEmpty()) pickFiles();
            else { managing = !managing; render(); }
        });
        choose.setTextColor(0xff153628);
        choose.setTextSize(14);
        choose.setTypeface(Typeface.DEFAULT_BOLD);
        choose.setPadding(dp(8),dp(4),dp(8),dp(4));
        choose.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x38153628), background(0xffcdf89d,26),null));
        actions.addView(choose,new LinearLayout.LayoutParams(0,-2,1));
        clearSelection=button("×",false,this::clearSelectedFiles);
        clearSelection.setTextColor(Color.WHITE);
        clearSelection.setTextSize(22);
        clearSelection.setBackground(background(0xff326052,24));
        clearSelection.setContentDescription("Clear selected files");
        var clearLayout=new LinearLayout.LayoutParams(dp(48),dp(48));
        clearLayout.setMarginStart(dp(6));
        actions.addView(clearSelection,clearLayout);

        addFiles=button("Add PDF files",false,this::pickFiles);
        addSpaced(content,addFiles,48,8);
        rows = new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        rows.setPadding(0, dp(8), 0, 0);
        content.addView(rows);
        createPdf = button("Add JPG or PNG images", false, this::pickFiles);
        addSpaced(content, createPdf, 48, 6);
        finishImages = button("Create PDF", true, () -> home.run(HomeTool.IMAGES));
        addSpaced(content, finishImages, 48, 6);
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
        retrySave = button("Unsaved exports", true, this::showUnsaved);
        addSpaced(content, retrySave, 48, 6);
        clearWorkspace = button("Clear workspace", false, this::confirmClear);
        addSpaced(content, clearWorkspace, 48, 6);

        batchHistory=button("Last batch results",false,()->{
            if (reopenBatchResults!=null) reopenBatchResults.run();
        });
        addSpaced(content,batchHistory,48,6);
        home = new HomePanel(content,style,recents,this::launchTool,this::selectRecent);
        CoffeeCard.add(content);
        return root;
    }

    private void selectRecent(HomePanel.Recent file) {
        if (busy) return;
        if (imageMode) switchInputMode();
        for (Source item : sources) {
            if (item.file().equals(file.staged())) {
                managing=true;
                render();
                revealSelection();
                return;
            }
        }
        importFiles(List.of(file.uri()));
    }

    private void revealSelection() {
        var scroll=homeScroll;
        scroll.post(()->{ if(scroll==homeScroll) scroll.scrollTo(0,0); });
    }

    private void clearSelectedFiles() {
        if (busy || sources.isEmpty()) return;
        new PatramDialog(this,style).setTitle("Clear selection?")
                .setMessage("Remove the selected files and their editing draft. Original files and unsaved exports stay intact.")
                .setNegativeButton("Cancel",null).setPositiveButton("Clear",(d,i)->{
                    List<Source> removed=new ArrayList<>(sources);
                    sources.clear();
                    interruptedEdit=null;
                    managing=false;
                    status.setText("");
                    worker.execute(()->{for (Source item:removed) inputsOnDisk.release(item.file());});
                    render();
                }).show();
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
            revealSelection();
    }

    private void addSpaced(LinearLayout parent, View view, int height, int space) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        if (height > 0) view.setMinimumHeight(dp(height));
        params.topMargin = dp(space);
        parent.addView(view, params);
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
        boolean expanded = imageMode || managing && !sources.isEmpty();
        findTools.setEnabled(!busy);
        addFiles.setVisibility(managing && !imageMode && !sources.isEmpty() ? View.VISIBLE : View.GONE);
        addFiles.setEnabled(!busy && sources.size()<PDF_FILES);
        batchHistory.setVisibility(!busy && reopenBatchResults!=null ? View.VISIBLE : View.GONE);
        clearSelection.setVisibility(sources.isEmpty()?View.GONE:View.VISIBLE);
        clearSelection.setEnabled(!busy);
        home.update(busy,imageMode?0:sources.size(),imageMode);
        retrySave.setText(getString(R.string.unsaved_exports_count, exportQueue.size()));
        retrySave.setVisibility(!busy && !exportQueue.isEmpty() ? View.VISIBLE : View.GONE);
        clearWorkspace.setVisibility(!busy && (expanded || sources.isEmpty()) && (!exportQueue.isEmpty() || !batchResults.isEmpty()
                || !sources.isEmpty() || !imageSources.isEmpty() || !pdfSources.isEmpty()) ? View.VISIBLE : View.GONE);
        boolean singlePdf = !imageMode && sources.size() == 1;
        boolean canMerge = !imageMode && sources.size() >= 2;
        heading.setTextSize(singlePdf || canMerge || imageMode ? 19 : 24);
        heading.setText(imageMode ? "Images to PDF" : canMerge ? sources.size()+" PDFs selected"
                : singlePdf ? sources.get(0).name() : "Open a PDF");
        description.setText(imageMode ? "Arrange your photos."
                : canMerge ? "Ready to merge, batch or ZIP"
                : singlePdf ? sources.get(0).pages() + (sources.get(0).pages()==1?" page · ":" pages · ")
                    +android.text.format.Formatter.formatFileSize(this,sources.get(0).size())
                : "Read, edit or convert.");
        themeButton.setEnabled(!busy);
        themeButton.setAlpha(busy ? .5f : 1f);
        finishImages.setVisibility(imageMode && !sources.isEmpty() ? View.VISIBLE : View.GONE);
        finishImages.setEnabled(!busy);
        createPdf.setVisibility(imageMode ? View.VISIBLE : View.GONE);
        setEnabled(createPdf, !busy && sources.size() < MAX_FILES);
        filenameContainer.setVisibility(canMerge && expanded ? View.VISIBLE : View.GONE);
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
            if(expanded) {
            addControl(row, "↑", "Move " + source.name() + " up", index > 0, () -> move(position, -1));
            addControl(row, "↓", "Move " + source.name() + " down", index + 1 < sources.size(), () -> move(position, 1));
            }
            addControl(row, "×", "Remove " + source.name(), true, () -> {
                Source removed = sources.remove(position);
                worker.execute(() -> inputsOnDisk.release(removed.file()));
                status.setText(getString(R.string.source_removed, source.name()));
                render();
            });
        }
        choose.setText(imageMode ? "Back to PDFs" : sources.isEmpty() ? "＋  Select PDF" : managing ? "Done" : "Manage");
        choose.setEnabled(!busy);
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
        status.setText(getString(R.string.source_moved, source.name(), destination + 1));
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
        startActivityForResult(picker, imageMode ? PICK_IMAGES : PICK_PDF);
    }

    private void pickUtilityFile(String tool) {
        if (busy) return;
        directTool = tool;
        checkpoint();
        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("application/pdf")
                .addCategory(Intent.CATEGORY_OPENABLE);
        startActivityForResult(picker, PICK_PASSWORD_OR_REPAIR);
    }

    private void openImages() {
        if (!imageMode) switchInputMode();
        if (sources.isEmpty()) pickFiles();
        else chooseImageLayout();
    }

    private void extractEmbedded() {
        File input=sources.get(0).file();
        runReported("embedded-images.zip",false,output->{
            var images=PdfUtilities.extractImages(input,output,()->canceled);
            String detail=images.exported+images.skipped()==0 ? getString(R.string.images_missing)
                    : getString(R.string.images_report,images.exported,images.skipped(),images.oversized,
                            images.masks,images.unreadable);
            return new Report(images.exported>0,detail);
        });
    }

    private record Report(boolean keep,String message) {}
    private interface ReportJob { Report write(File file) throws IOException; }

    private void runReported(String name,boolean repair,ReportJob job) {
        String suggested=repair ? name : singleOutputName(name);
        startWork("Preparing export on this device…",true);
        worker.execute(()->{
            File output=null;
            try {
                output=File.createTempFile("export-",".tmp",workspaceDir);
                Report report=job.write(output);
                File result=output;
                runOnUiThread(()->{
                    if (!report.keep()) {
                        result.delete();
                        finishNotice(report.message());
                    } else offerOutput(result,suggested,report.message());
                });
            } catch (IOException | RuntimeException failure) {
                if (output!=null) output.delete();
                int reason=failure instanceof PdfInput.SignedDocument ? R.string.work_signed
                        : failure instanceof InvalidPasswordException || failure instanceof PdfInput.EncryptedFile
                        ? R.string.repair_locked : failure instanceof PdfRepair.InvalidPages ? R.string.repair_pages
                        : failure instanceof PdfRepair.VerificationFailed ? R.string.repair_verify
                        : repair ? R.string.repair_bad : R.string.images_failed;
                runOnUiThread(()->finishNotice(getString(reason)));
            }
        });
    }

    private void launchTool(HomeTool tool) {
        if (busy || !tool.available(imageMode ? 0 : sources.size())) return;
        switch (tool) {
            case VIEWER -> viewPdf(sources.get(0));
            case MERGE -> showPageGrid(PageBoard.Mode.MERGE,null,null,false);
            case SPLIT -> editPages("Split");
            case COMPRESS -> chooseCompression();
            case CROP -> chooseVisualCrop();
            case SIGN -> signPdf(sources.get(0));
            case TEXT -> chooseMarks("Add text");
            case IMAGES -> openImages();
            case ROTATE -> editPages("Rotate");
            case ORGANIZE -> editPages("Organize");
            case EXTRACT -> choosePageEdit("Extract pages");
            case REMOVE -> choosePageEdit("Remove pages");
            case WATERMARK -> chooseWatermark();
            case NUMBERS -> chooseMarks("Add page numbers");
            case FORM -> chooseForm();
            case BOOKMARKS -> editBookmarks(sources.get(0));
            case METADATA -> utilityDialog("Edit metadata", sources.get(0).file());
            case REPAIR -> pickUtilityFile("Repair PDF");
            case UNLOCK -> pickUtilityFile("Remove password");
            case PROTECT -> utilityDialog("Protect PDF", sources.get(0).file());
            case JPG -> chooseMarks("PDF to JPG");
            case WORD -> convertOffice(false);
            case EXCEL -> convertOffice(true);
            case WEB -> chooseWebPage();
            case GRAYSCALE -> grayscalePdf();
            case EXTRACTIMAGES -> extractEmbedded();
            case EXPORTTEXT -> utilityDialog("Export text", sources.get(0).file());
            case ZIP -> {
                var files=new ArrayList<PdfBatch.Entry>();
                for(Source item:sources) files.add(new PdfBatch.Entry(files.size(),item.name(),item.file(),null));
                nameArchive(files,"documents");
            }
            case PRINT -> printPdf(sources.get(0));
            case COMPARE -> comparePdfs();
            case BATCH -> chooseBatch();
        }
    }

    private void convertOffice(boolean workbook) {
        Source source = sources.get(0);
        new PatramDialog(this,style).setTitle(workbook ? "PDF to Excel" : "PDF to Word")
                .setMessage(workbook ? R.string.excel_info : R.string.word_info)
                .setNegativeButton("Cancel", null).setPositiveButton("Convert", (dialog, which) ->
                        runExport(workbook ? "converted.xlsx" : "converted.docx", source.pages(),
                                (output, report) -> OfficeExports.convert(source.file(), workbook, output,
                                        () -> canceled, report))).show();
    }

    private void chooseWebPage() {
        LinearLayout panel = toolFields();
        EditText input = toolInput(panel, "HTTPS web address", "");
        panel.addView(text("Loads the page over the internet with scripting disabled. Use Android's Save as PDF option.", 13, MUTED));
        var dialog = new PatramDialog(this,style).setTitle("Web page to PDF").setView(panel)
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

    private void webPrintOptions(android.webkit.WebView web,android.print.PrintManager manager) {
        var fields=toolFields();
        var paper=toolChoice(fields,getString(R.string.web_paper),"A4","A3","A5","US Letter","US Legal");
        var orientation=toolChoice(fields,getString(R.string.web_orientation),
                getString(R.string.web_portrait),getString(R.string.web_landscape));
        var margin=toolInput(fields,getString(R.string.web_margin),"10");
        margin.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        fields.addView(text(getString(R.string.web_hint),14,INK));
        var scroll=new android.widget.ScrollView(this);
        scroll.addView(fields);
        var dialog=new PatramDialog(this,style).setTitle(R.string.web_layout).setView(scroll)
                .setNegativeButton(android.R.string.cancel,null).setPositiveButton(android.R.string.ok,null).create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            int mils;
            try {
                mils=WebLayout.margin(margin.getText().toString());
            } catch(IllegalArgumentException invalid) {
                margin.setError(getString(R.string.web_margin));
                return;
            }
            var size=switch(paper.getSelectedItemPosition()) {
                case 1 -> PrintAttributes.MediaSize.ISO_A3;
                case 2 -> PrintAttributes.MediaSize.ISO_A5;
                case 3 -> PrintAttributes.MediaSize.NA_LETTER;
                case 4 -> PrintAttributes.MediaSize.NA_LEGAL;
                default -> PrintAttributes.MediaSize.ISO_A4;
            };
            var attrs=new PrintAttributes.Builder()
                    .setMediaSize(orientation.getSelectedItemPosition()==1?size.asLandscape():size.asPortrait())
                    .setMinMargins(new PrintAttributes.Margins(mils,mils,mils,mils)).build();
            dialog.dismiss();
            manager.print("Patram web page",web.createPrintDocumentAdapter("Web page"),attrs);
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
                webPrintOptions(web,printManager));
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
                state.setText(R.string.web_loading);
            }
            @Override public void onReceivedError(android.webkit.WebView view,
                    android.webkit.WebResourceRequest request, android.webkit.WebResourceError error) {
                if (request.isForMainFrame()) {
                    failed[0] = true;
                    save.setEnabled(false);
                    state.setText(R.string.web_error);
                }
            }
            @Override public void onReceivedHttpError(android.webkit.WebView view,
                    android.webkit.WebResourceRequest request, android.webkit.WebResourceResponse error) {
                if (request.isForMainFrame()) {
                    failed[0] = true;
                    save.setEnabled(false);
                    state.setText(getString(R.string.web_http, error.getStatusCode()));
                }
            }
            @Override public void onPageFinished(android.webkit.WebView view, String address) {
                if (!failed[0]) {
                    state.setText(R.string.web_ready);
                    save.setEnabled(true);
                }
            }
        });
        panel.setPadding(0,0,0,0);
        state.setPadding(dp(20),dp(14),dp(20),dp(10));
        panel.addView(PatramDialog.actions(this, style, button("Close", false, dialog::dismiss), save));
        dialog.setContentView(panel);
        dialog.setOnDismissListener(ignored -> {
            web.stopLoading();
            web.clearHistory();
            web.clearCache(true);
            panel.removeView(web);
            web.destroy();
        });
        dialog.show();
        PatramDialog.fillWindow(dialog);
        web.loadUrl(url);
    }

    private void comparePdfs() {
        Source left=sources.get(0),right=sources.get(1);
        int count=Math.max(left.pages(),right.pages());
        var fields=toolFields();
        TextView state=text("",14,INK);
        state.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        fields.addView(state);
        LinearLayout labels=new LinearLayout(this),panes=new LinearLayout(this);
        fields.addView(labels);
        previewArea(fields, panes);
        ImageView[] views={new ImageView(this),new ImageView(this)};
        for(int i=0;i<2;i++) {
            String name=(i==0?left:right).name();
            TextView title=text(name,12,MUTED);
            title.setMaxLines(2);
            title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            labels.addView(title,new LinearLayout.LayoutParams(0,-2,1));
            views[i].setContentDescription(name);
            var params=new LinearLayout.LayoutParams(0,-1,1);
            params.setMargins(dp(2),dp(6),dp(2),dp(6));
            panes.addView(views[i],params);
        }
        var highlight=markCheck(fields,R.string.compare_highlight);
        highlight.setChecked(true);
        var nav=new LinearLayout(this);
        fields.addView(nav);
        var jump=toolInput(fields,getString(R.string.compare_jump),"1");
        jump.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        var scroll=new ScrollView(this);
        scroll.addView(fields);
        var dialog=PatramDialog.preview(this, style).setTitle(R.string.compare_title).setView(scroll)
                .setNegativeButton(android.R.string.cancel,null)
                .setPositiveButton(R.string.compare_report,(d,b)->compareReport()).create();
        int[] index={0};
        Bitmap[] images=new Bitmap[4];
        Runnable clear=()->{
            for (var view:views) view.setImageDrawable(null);
            for (int i=0;i<images.length;i++) {
                if (images[i]!=null) images[i].recycle();
                images[i]=null;
            }
        };
        Runnable display=()->{
            for(int i=0;i<2;i++) views[i].setImageBitmap(highlight.isChecked() && images[i+2]!=null ? images[i+2]:images[i]);
        };
        highlight.setOnCheckedChangeListener((v,c)->display.run());
        var generation=new java.util.concurrent.atomic.AtomicInteger();
        Runnable load=()->{
            int page=index[0],ticket=generation.incrementAndGet();
            clear.run();
            jump.setText(String.valueOf(page+1));
            nav.getChildAt(0).setEnabled(page>0);
            nav.getChildAt(2).setEnabled(page+1<count);
            state.setText(getString(R.string.page_loading,page+1,count));
            worker.execute(()->{
                if (generation.get()!=ticket) return;
                Bitmap[] pair=new Bitmap[4];
                int result;
                try {
                    pair[0]=page<left.pages()?PdfPreview.render(left.file(),page,720,900):null;
                    pair[1]=page<right.pages()?PdfPreview.render(right.file(),page,720,900):null;
                    if (page>=left.pages()) result=R.string.compare_left_missing;
                    else if (page>=right.pages()) result=R.string.compare_right_missing;
                    else if (pair[0]==null || pair[1]==null) result=R.string.grid_no_preview;
                    else {
                        var diff=PageDifference.between(pair[0],pair[1]);
                        result=diff.changed.isEmpty()?R.string.compare_equal:R.string.compare_changed;
                        if (!diff.changed.isEmpty()) {
                            pair[2]=diff.highlighted(pair[0],true);
                            pair[3]=diff.highlighted(pair[1],false);
                        }
                    }
                } catch (RuntimeException | OutOfMemoryError failure) { result=R.string.grid_no_preview; }
                int message=result;
                runOnUiThread(()->{
                    if (ticket!=generation.get() || !dialog.isShowing() || isDestroyed()) {
                        for(var bitmap:pair) if(bitmap!=null) bitmap.recycle();
                        return;
                    }
                    System.arraycopy(pair,0,images,0,4);
                    display.run();
                    state.setText(getString(R.string.compare_status,page+1,count,getString(message)));
                });
            });
        };
        nav.addView(button(getString(R.string.compare_prev),false,()->{index[0]--;load.run();}),new LinearLayout.LayoutParams(0,-2,1));
        nav.addView(button(getString(R.string.compare_go),true,()->{
            try {
                int value=Integer.parseInt(jump.getText().toString());
                if (value<1 || value>count) throw new NumberFormatException();
                index[0]=value-1; load.run();
            } catch(NumberFormatException invalid){jump.setError(getString(R.string.grid_invalid,count));}
        }),new LinearLayout.LayoutParams(0,-2,1));
        nav.addView(button(getString(R.string.compare_next),false,()->{index[0]++;load.run();}),new LinearLayout.LayoutParams(0,-2,1));
        dialog.setOnDismissListener(d->{ generation.incrementAndGet(); clear.run(); });
        dialog.show();
        load.run();
    }

    private void compareReport() {
        Source first = sources.get(0);
        Source second = sources.get(1);
        int count = Math.max(first.pages(), second.pages());
        runExport("comparison.txt", count, (output, report) -> {
            StringBuilder summary = new StringBuilder();
            summary.append("First PDF: ").append(first.pages()).append(" pages\nSecond PDF: ")
                    .append(second.pages()).append(" pages\n\n");
            for (int page = 0; page < count && !canceled; page++) {
                if (page>=first.pages() || page>=second.pages()) {
                    summary.append("Page ").append(page+1).append(": ").append(getString(page>=first.pages()
                            ?R.string.compare_left_missing:R.string.compare_right_missing)).append('\n');
                    report.accept(page+1);
                    continue;
                }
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
        new PatramDialog(this,style).setTitle("Grayscale copy")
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
                    if (unsupported) finishWork("This PDF needs a flattened copy.");
                    else finishNotice(canceled ? "Conversion canceled." : "Could not convert this PDF. Your original is intact.");
                    if (unsupported && !isFinishing()) {
                        new PatramDialog(this,style).setTitle("Flatten this copy?")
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
                runOnUiThread(() -> { if (!isDestroyed()) finishNotice("Could not open the PDF reader."); });
            }
        });
    }
    private void editBookmarks(Source source) {
        startWork(getString(R.string.book_loading),true);
        worker.execute(()->{
            try {
                var entries=PdfBookmarks.load(source.file());
                runOnUiThread(()->{
                    if (isDestroyed() || isFinishing()) return;
                    if (canceled) { finishNotice(""); return; }
                    finishWork("");
                    bookmarkList(source,entries,entries,getString(R.string.book_title));
                });
            } catch (IOException | RuntimeException error) {
                runOnUiThread(()->finishNotice(getString(error instanceof PdfInput.SignedDocument
                        ? R.string.work_signed : R.string.book_failed)));
            }
        });
    }

    private void bookmarkList(Source source,List<PdfBookmarks.Entry> root,List<PdfBookmarks.Entry> entries,String title) {
        LinearLayout panel=toolFields();
        android.widget.ListView list=new android.widget.ListView(this);
        var names=new android.widget.ArrayAdapter<String>(this,android.R.layout.simple_list_item_1);
        list.setAdapter(names);
        TextView empty=text(getString(R.string.book_empty),14,MUTED);
        panel.addView(empty);
        panel.addView(list,new LinearLayout.LayoutParams(-1,getResources().getDisplayMetrics().heightPixels/3));
        Runnable refresh=()->{
            names.clear();
            for (var entry:entries) names.add(entry.title+(entry.page<0 ? "" : " · "+getString(R.string.grid_page,entry.page+1))
                    +(entry.children.isEmpty() ? "" : "  ▸ "+entry.children.size()));
            empty.setVisibility(entries.isEmpty()?View.VISIBLE:View.GONE);
        };
        refresh.run();
        list.setOnItemClickListener((parent,v,index,id)->{
            var entry=entries.get(index);
            LinearLayout actions=toolFields();
            var menu=new PatramDialog(this,style).setTitle(entry.title).setView(actions)
                    .setNegativeButton(android.R.string.cancel,null).create();
            actions.addView(button(getString(R.string.book_edit),true,()->{
                menu.dismiss(); bookmarkFields(source,entries,entry,refresh);
            }));
            for (int direction:new int[]{-1,1}) {
                int to=index+direction;
                Button move=button(getString(direction<0 ? R.string.book_up : R.string.book_down),false,()->{
                    PdfBookmarks.move(entries,index,to);
                    refresh.run(); list.setSelection(to); menu.dismiss();
                });
                move.setEnabled(to>=0 && to<entries.size());
                actions.addView(move);
            }
            actions.addView(button(getString(R.string.book_children),false,()->{
                menu.dismiss(); bookmarkList(source,root,entry.children,entry.title);
            }));
            actions.addView(button(getString(R.string.book_delete),false,()->
                    new PatramDialog(this,style).setMessage(R.string.book_confirm)
                            .setNegativeButton(android.R.string.cancel,null)
                            .setPositiveButton(R.string.book_delete,(d,b)->{
                                entries.remove(index); refresh.run(); menu.dismiss();
                            }).show()));
            menu.show();
        });
        var builder=new PatramDialog(this,style).setTitle(title).setView(panel)
                .setNeutralButton(R.string.book_add,null)
                .setNegativeButton(root==entries ? android.R.string.cancel : android.R.string.ok,null);
        if (root==entries) builder.setPositiveButton(R.string.form_save,(d,b)->
                runExport("bookmarked.pdf",1,(output,report)->PdfBookmarks.write(source.file(),root,output)));
        var dialog=builder.show();
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->bookmarkFields(source,entries,null,refresh));
        dialog.getWindow().getDecorView().getViewTreeObserver().addOnWindowFocusChangeListener(focused->{
            if (focused && dialog.isShowing()) refresh.run();
        });
    }

    private void bookmarkFields(Source source,List<PdfBookmarks.Entry> entries,PdfBookmarks.Entry entry,Runnable refresh) {
        LinearLayout panel=toolFields();
        EditText title=toolInput(panel,getString(R.string.book_label),entry==null?"":entry.title);
        EditText page=toolInput(panel,getString(R.string.book_dest),entry==null?"1":entry.page<0?"":String.valueOf(entry.page+1));
        page.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        var dialog=new PatramDialog(this,style).setTitle(entry==null?R.string.book_add:R.string.book_edit)
                .setView(panel).setNegativeButton(android.R.string.cancel,null).setPositiveButton(android.R.string.ok,null).show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String name=title.getText().toString().trim();
            if (name.isEmpty()) {title.setError(getString(R.string.book_missing));return;}
            int index=-1;
            if (entry==null || entry.page>=0 || page.length()>0) {
                try {
                    index=Integer.parseInt(page.getText().toString())-1;
                    if(index<0 || index>=source.pages()) throw new NumberFormatException();
                } catch (NumberFormatException error) {page.setError(getString(R.string.grid_invalid,source.pages()));return;}
            }
            if (entry==null) entries.add(new PdfBookmarks.Entry(-1,name,index));
            else {entry.title=name; entry.page=index;}
            refresh.run(); dialog.dismiss();
        });
    }


    private static String encodeInk(Bitmap ink) {
        var buffer=new java.io.ByteArrayOutputStream();
        ink.compress(Bitmap.CompressFormat.PNG,100,buffer);
        return android.util.Base64.encodeToString(buffer.toByteArray(),android.util.Base64.NO_WRAP);
    }
    private static List<PdfUtilities.Ink> priorInk(Workspace w) {
        List<PdfUtilities.Ink> marks=new ArrayList<>();
        if (w!=null) for (int i=0;i<w.number("inkCount",0);i++) {
            String key="ink."+i;
            byte[] data=android.util.Base64.decode(w.get(key),android.util.Base64.NO_WRAP);
            Bitmap ink=android.graphics.BitmapFactory.decodeByteArray(data,0,data.length);
            if (ink==null) throw new IllegalArgumentException();
            float[] p=new float[5];
            for(int j=0;j<5;j++) p[j]=Float.parseFloat(w.get(key+"."+j));
            marks.add(new PdfUtilities.Ink(w.number(key+".page",0),ink,p));
        }
        return marks;
    }
    private static void saveInk(Workspace w,List<PdfUtilities.Ink> marks,List<String> encoded) {
        w.put("inkCount",marks.size());
        for(int i=0;i<marks.size();i++) {
            var mark=marks.get(i);
            String key="ink."+i;
            if (encoded.size()<=i) encoded.add(encodeInk(mark.bitmap()));
            w.put(key,encoded.get(i));
            w.put(key+".page",mark.page());
            for(int j=0;j<5;j++) w.put(key+"."+j,mark.placement()[j]);
        }
    }

    private void signPdf(Source source) { signPdf(source,priorInk(restoring)); }
    private void signPdf(Source source,List<PdfUtilities.Ink> prior) {
        List<String> saved=new ArrayList<>();
        LinearLayout fields = toolFields();
        fields.addView(text("Draw a visual signature. The unfinished signature is saved privately on this device until you cancel or export. It does not create a digital certificate.", 14, INK));
        EditText page = toolInput(fields, "Page number", prior.isEmpty()?"1":String.valueOf(prior.get(prior.size()-1).page()+1));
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
        Button undoStroke=button("Undo",false,()->{}),redoStroke=button("Redo",false,()->{});
        Runnable updateStrokes=()->{
            undoStroke.setEnabled(ink.length()>0);
            redoStroke.setEnabled(!redos.isEmpty());
        };
        View pad = new View(this) {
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
        pad.setContentDescription("Signature drawing area");
        previewArea(fields, pad);
        LinearLayout strokeBar=new LinearLayout(this);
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
        addSpaced(fields, button("Clear signature", false, () -> {
            if (ink.length()>0) redos.push(ink.toString());
            strokes.reset();
            ink.setLength(0);
            updateStrokes.run();
            pad.invalidate();
        }), 48, 8);
        ScrollView signaturePanel=new ScrollView(this);
        signaturePanel.addView(fields);
        var dialog = PatramDialog.preview(this, style).setTitle("Sign PDF").setView(signaturePanel)
                .setNegativeButton("Cancel", null).setPositiveButton("Place signature", null).create();
        if (!prior.isEmpty()) dialog.setButton(AlertDialog.BUTTON_NEUTRAL,getString(R.string.ink_finish),(d,b)->{
            retainExportDraft();
            runExport("signed-copy.pdf",prior.size(),(out,report)->PdfUtilities.sign(source.file(),prior,out,()->canceled,report));
        });
        track(dialog,w -> {
            saveInk(w,prior,saved);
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
            placeSignature(source, index, signature,prior);
        });
    }

    private Runnable rotationControls(LinearLayout fields, float[] state, Runnable redraw, Runnable commit) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        TextView value = text("",14,INK);
        android.widget.SeekBar slider = new android.widget.SeekBar(this);
        slider.setContentDescription(getString(R.string.overlay_rotation));
        slider.setMax(360);
        Runnable sync = () -> {
            int degrees = Math.round(state[4]);
            slider.setProgress(180 + degrees);
            value.setText(getString(R.string.overlay_angle,degrees));
            if (android.os.Build.VERSION.SDK_INT >= 30) slider.setStateDescription(value.getText());
        };
        row.addView(value,new LinearLayout.LayoutParams(0,-2,1));
        row.addView(button(getString(R.string.overlay_reset),false,()->{
            state[4]=0;
            sync.run();
            redraw.run();
            commit.run();
        }));
        fields.addView(row);
        fields.addView(slider,new LinearLayout.LayoutParams(-1,dp(48)));
        slider.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener(){
            private boolean tracking;
            public void onProgressChanged(android.widget.SeekBar bar,int progress,boolean user){
                if (!user) return;
                state[4]=progress-180;
                sync.run();
                redraw.run();
                if (!tracking) commit.run();
            }
            public void onStartTrackingTouch(android.widget.SeekBar bar){tracking=true;}
            public void onStopTrackingTouch(android.widget.SeekBar bar){tracking=false;commit.run();}
        });
        sync.run();
        return sync;
    }

    private void coordinates(float[] initial,java.util.function.Consumer<float[]> apply) {
        var fields=toolFields();
        boolean crop=initial.length==4;
        int[] labels=crop?new int[]{R.string.edit_left,R.string.edit_top,R.string.edit_right,R.string.edit_bottom}
                :new int[]{R.string.edit_x,R.string.edit_y};
        EditText[] values=new EditText[initial.length];
        if(crop) fields.addView(text(getString(R.string.edit_free),14,MUTED));
        for(int i=0;i<initial.length;i++) {
            values[i]=toolInput(fields,getString(labels[i]),String.valueOf(Math.round(initial[i]*100)));
            values[i].setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        }
        var scroll=new ScrollView(this);
        scroll.addView(fields);
        var dialog=new PatramDialog(this,style).setTitle(crop?R.string.edit_crop:R.string.edit_position)
                .setView(scroll).setPositiveButton(R.string.grid_apply,null)
                .setNegativeButton(android.R.string.cancel,null).create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            float[] result=new float[initial.length];
            for(int i=0;i<result.length;i++) {
                try {
                    int n=Integer.parseInt(values[i].getText().toString());
                    if(n<0 || n>100 || i>=2 && n<Math.round(result[i-2]*100)+4)
                        throw new NumberFormatException();
                    result[i]=n/100f;
                } catch(NumberFormatException invalid) {
                    values[i].setError(getString(R.string.edit_invalid));
                    values[i].requestFocus();
                    return;
                }
            }
            apply.accept(result);
            dialog.dismiss();
        });
    }

    // Size against the actual scroll viewport, after the title and action bar
    // have been measured. Recalculate on rotation, split screen and IME resize.
    private void previewArea(LinearLayout fields, View canvas) {
        fields.addView(canvas, new LinearLayout.LayoutParams(-1, dp(160)));
        fields.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> {
            if (canvas.getParent() != fields || !(fields.getParent() instanceof ScrollView scroll)) return;
            int height = scroll.getHeight();
            if (height <= 0) return;
            // Keep the first control row fully visible below the page when space permits.
            int reserved = canvas.getTop() + fields.getPaddingBottom();
            for (int i=fields.indexOfChild(canvas)+1; i<fields.getChildCount(); i++) {
                View control = fields.getChildAt(i);
                if (control.getVisibility() == View.GONE) continue;
                reserved += control.getBottom() - canvas.getBottom();
                break;
            }
            int target = Math.max(dp(144), height - Math.min(reserved, height / 2));
            var params = canvas.getLayoutParams();
            if (params.height != target) {
                params.height = target;
                canvas.setLayoutParams(params);
            }
        });
    }

    private void expandPreview(LinearLayout fields,View preview) {
        fields.addView(button(getString(R.string.edit_expand),false,()->{
            if(preview.getParent()!=fields) return;
            int index=fields.indexOfChild(preview);
            var params=preview.getLayoutParams();
            var full=new android.app.Dialog(this,android.R.style.Theme_Material_NoActionBar_Fullscreen);
            full.setTitle(R.string.edit_expand);
            var panel=new LinearLayout(this);
            panel.setOrientation(LinearLayout.VERTICAL);
            panel.setFitsSystemWindows(true);
            fields.removeView(preview);
            panel.addView(preview,new LinearLayout.LayoutParams(-1,0,1));
            panel.setBackgroundColor(PAPER);
            panel.addView(PatramDialog.actions(this, style,
                    button(getString(R.string.edit_return),true,full::dismiss)));
            full.setContentView(panel);
            full.setOnDismissListener(d->{
                panel.removeView(preview);
                if(!isDestroyed() && !isFinishing()) {
                    fields.addView(preview,index,params);
                    preview.invalidate();
                }
            });
            full.show();
            PatramDialog.fillWindow(full);
        }));
    }

    private Runnable cropHistory(LinearLayout fields,CropSelectionView view,
            java.util.function.IntSupplier key,java.util.function.Supplier<float[]> snapshot,
            java.util.function.Consumer<float[]> restore) {
        var histories=new java.util.HashMap<Integer,MarkLayout.History>();
        var row=new LinearLayout(this);
        Button undo=button(getString(R.string.edit_undo),false,()->{});
        Button redo=button(getString(R.string.edit_redo),false,()->{});
        fields.addView(row);
        Runnable record=()->{
            var history=histories.computeIfAbsent(key.getAsInt(),i->new MarkLayout.History());
            history.record(snapshot.get());
            undo.setEnabled(history.canUndo());
            redo.setEnabled(history.canRedo());
        };
        for(Button control:List.of(undo,redo)) {
            control.setEnabled(false);
            row.addView(control,new LinearLayout.LayoutParams(0,-2,1));
            control.setOnClickListener(v->{
                var history=histories.get(key.getAsInt());
                if(history==null || !view.isEnabled()) return;
                float[] value=snapshot.get();
                history.step(control==undo?-1:1,value);
                restore.accept(value);
                undo.setEnabled(history.canUndo());
                redo.setEnabled(history.canRedo());
            });
        }
        fields.addView(button(getString(R.string.edit_crop),false,()->{
            if(view.loaded()) coordinates(view.bounds(),view::manual);
        }));
        view.onCommit(record);
        return record;
    }

    private void placeSignature(Source source,int index,Bitmap signature,List<PdfUtilities.Ink> prior) {
        List<String> saved=new ArrayList<>();
        MarkLayout.History history=new MarkLayout.History();
        Button undo=button("Undo",false,()->{}),redo=button("Redo",false,()->{});
        Runnable syncHistory=()->{undo.setEnabled(history.canUndo());redo.setEnabled(history.canRedo());};
        LinearLayout fields = toolFields();
        TextView hint = text("Loading page " + (index + 1) + "…", 14, INK);
        fields.addView(hint);
        Bitmap[] previewPage = {null};
        android.graphics.RectF pageArea = new android.graphics.RectF();
        float[] position = {.65f, .82f, .28f, .10f, 0};
        boolean resumed = restoring != null;
        if (resumed) {
            System.arraycopy(restoring.floats(),0,position,0,4);
            position[4]=restoring.number("overlayAngle",0);
        }
        Runnable commit=()->{history.record(position);syncHistory.run();};
        OverlayTouch touch = new OverlayTouch(position,true);
        Runnable[] rotationSync = {()->{}};
        View placement = new View(this) {
            private final android.graphics.RectF target = new android.graphics.RectF();
            private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG);
            @Override protected void onDraw(android.graphics.Canvas canvas) {
                Bitmap page = previewPage[0];
                if (page == null) return;
                float scale = Math.min((float) getWidth() / page.getWidth(), (float) getHeight() / page.getHeight());
                float w = page.getWidth() * scale, h = page.getHeight() * scale;
                pageArea.set((getWidth() - w) / 2, (getHeight() - h) / 2,
                        (getWidth() + w) / 2, (getHeight() + h) / 2);
                canvas.drawBitmap(page, null, pageArea, paint);
                touch.guides(canvas,pageArea,true);
                for (var placed:prior) if (placed.page()==index) {
                    float[] p=placed.placement();
                    var priorBox=MarkLayout.contain(w,h,(p[0]+p[2]/2)*w,(p[1]+p[3]/2)*h,p[2]*w,p[3]*h,p[4]);
                    float x=pageArea.left+priorBox.x(),y=pageArea.top+priorBox.y();
                    float dx=p[2]*w*priorBox.scale()/2,dy=p[3]*h*priorBox.scale()/2;
                    target.set(x-dx,y-dy,x+dx,y+dy);
                    canvas.save();
                    canvas.rotate(p[4],x,y);
                    canvas.drawBitmap(placed.bitmap(),null,target,paint);
                    canvas.restore();
                }
                var box=MarkLayout.contain(w,h,(position[0]+position[2]/2)*w,(position[1]+position[3]/2)*h,
                        position[2]*w,position[3]*h,position[4]);
                float x=pageArea.left+box.x(), y=pageArea.top+box.y();
                float dx=position[2]*w*box.scale()/2, dy=position[3]*h*box.scale()/2;
                target.set(x-dx,y-dy,x+dx,y+dy);
                canvas.save();
                canvas.clipRect(pageArea);
                canvas.rotate(position[4],x,y);
                canvas.drawBitmap(signature, null, target, paint);
                paint.setStyle(android.graphics.Paint.Style.STROKE);
                paint.setStrokeWidth(dp(2));
                paint.setColor(0xff35905e);
                canvas.drawRect(target, paint);
                canvas.restore();
                paint.setStyle(android.graphics.Paint.Style.FILL);
            }
            @Override public boolean onTouchEvent(android.view.MotionEvent event) {
                boolean handled = touch.handle(this,event,pageArea,()->{
                    rotationSync[0].run();
                    invalidate();
                },commit);
                if (handled && event.getActionMasked()==android.view.MotionEvent.ACTION_UP && touch.isTap()) performClick();
                return handled;
            }
            @Override public boolean performClick() { super.performClick(); return true; }
        };
        placement.setContentDescription(getString(R.string.overlay_gesture));
        previewArea(fields, placement);
        expandPreview(fields,placement);
        fields.addView(button(getString(R.string.edit_position),false,()->{
            if(previewPage[0]==null) return;
            coordinates(new float[]{position[0]+position[2]/2,position[1]+position[3]/2},p->{
                position[0]=p[0]-position[2]/2;
                position[1]=p[1]-position[3]/2;
                placement.invalidate();
                commit.run();
            });
        }));
        rotationSync[0] = rotationControls(fields,position,placement::invalidate,commit);
        LinearLayout historyRow=new LinearLayout(this);
        for (Button control:List.of(undo,redo)) {
            historyRow.addView(control,new LinearLayout.LayoutParams(0,-2,1));
            control.setOnClickListener(v->{
                history.step(control==undo?-1:1,position);
                rotationSync[0].run(); placement.invalidate(); syncHistory.run();
            });
        }
        fields.addView(historyRow);
        syncHistory.run();
        ScrollView scroll = new ScrollView(this);
        scroll.addView(fields);
        var dialog = PatramDialog.preview(this, style).setTitle("Place signature").setView(scroll)
                .setNegativeButton(android.R.string.cancel,null)
                .setNeutralButton(R.string.ink_add,(d,b)->{
                    var next=new ArrayList<>(prior);
                    next.add(new PdfUtilities.Ink(index,signature,position));
                    signPdf(source,next);
                }).setPositiveButton("Export",(d,b)->{
                    retainExportDraft();
                    var all=new ArrayList<>(prior);
                    all.add(new PdfUtilities.Ink(index,signature,position));
                    runExport("signed-copy.pdf",all.size(),(out,report)->
                            PdfUtilities.sign(source.file(),all,out,()->canceled,report));
                }).create();
        String[] encoded = {null};
        track(dialog,w -> {
            saveInk(w,prior,saved);
            w.put("draft","Place signature");
            w.put("draftPage",index);
            w.floats(position);
            w.put("overlayAngle",Math.round(position[4]));
            if (encoded[0]==null) encoded[0]=encodeInk(signature);
            w.put("draftInk",encoded[0]);
        });
        dialog.show();
        var export = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        export.setEnabled(false);
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setEnabled(false);
        dialog.setOnDismissListener(d->{if(previewPage[0]!=null) previewPage[0].recycle();previewPage[0]=null;});
        worker.execute(() -> {
            Bitmap page = PdfPreview.render(source.file(), index, 1200, 1600);
            runOnUiThread(() -> {
                if (isDestroyed() || !dialog.isShowing()) {
                    if (page != null) page.recycle();
                    return;
                }
                if (page == null) {
                    hint.setText(R.string.preview_failed);
                    return;
                }
                previewPage[0] = page;
                float aspect = (float) signature.getHeight() * page.getWidth()
                        / ((float) signature.getWidth() * page.getHeight());
                if (!resumed) {
                    position[2] = Math.min(.28f, .15f / aspect);
                    position[3] = position[2] * aspect;
                }
                commit.run();
                dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setEnabled(true);
                hint.setText(getString(R.string.sign_page, index + 1));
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
        if (tool.equals("Repair PDF")) {
            runReported("repaired.pdf",true,output -> new Report(true,getString(R.string.repair_ok,
                    PdfRepair.rebuild(sourceFile,output,()->canceled))));
            return;
        }
        if (tool.equals("Export text")) {
            runExport("document.txt",1,(output,report)->PdfUtilities.write(sourceFile,tool,"","",output));
            return;
        }
        if (tool.equals("Edit metadata")) readMetadata(sourceFile);
        else utilityFields(tool,sourceFile,null);
    }

    private void readMetadata(File file) {
        startWork(getString(R.string.metadata_reading), true);
        worker.execute(() -> {
            try {
                var metadata = PdfUtilities.metadata(file);
                runOnUiThread(() -> {
                    if (isDestroyed() || isFinishing()) return;
                    if (canceled) { finishNotice(getString(R.string.work_canceled)); return; }
                    finishWork("");
                    utilityFields("Edit metadata",file,metadata);
                });
            } catch (IOException | RuntimeException error) {
                runOnUiThread(() -> finishNotice(getString(error instanceof PdfInput.SignedDocument
                        ? R.string.work_signed : R.string.metadata_failed)));
            }
        });
    }

    private EditText passwordInput(LinearLayout fields, int label) {
        EditText input = toolInput(fields, getString(label), "");
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        input.setSaveEnabled(false);
        input.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        input.setImeOptions(input.getImeOptions() | android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        TextInputLayout wrapper = (TextInputLayout)fields.getChildAt(fields.getChildCount()-1);
        wrapper.setSaveEnabled(false);
        wrapper.setEndIconMode(TextInputLayout.END_ICON_PASSWORD_TOGGLE);
        return input;
    }

    private void utilityFields(String tool, File sourceFile, PdfUtilities.Metadata metadata) {
        LinearLayout fields = toolFields();
        boolean protect = tool.equals("Protect PDF");
        boolean unlock = tool.equals("Remove password");
        boolean bookmark = tool.equals("Add bookmark");
        EditText first = protect || unlock
                ? passwordInput(fields, protect ? R.string.protect_password : R.string.unlock_owner)
                : toolInput(fields, bookmark ? "Bookmark title (same title updates page)" : getString(R.string.metadata_title),
                        metadata == null ? "" : metadata.title());
        EditText second = unlock ? null : protect ? passwordInput(fields,R.string.protect_confirm)
                : toolInput(fields, bookmark ? "Page number" : getString(R.string.metadata_author),
                        bookmark ? "1" : metadata.author());
        ScrollView scroll = new ScrollView(this);
        scroll.addView(fields);
        var dialog = new PatramDialog(this,style).setTitle(tool).setView(scroll)
                .setNegativeButton("Cancel", null).setPositiveButton("Export", null).create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String value = first.getText().toString();
            if ((protect || unlock || bookmark) && value.isEmpty()) {
                first.setError(bookmark ? "Enter a bookmark title." : getString(R.string.protect_empty));
                first.requestFocus();
                return;
            }
            if (protect && !value.contentEquals(second.getText())) {
                second.setError(getString(R.string.protect_mismatch));
                second.requestFocus();
                return;
            }
            String extra = protect || unlock ? "" : second.getText().toString();
            if (bookmark) {
                try {
                    int page = Integer.parseInt(extra.trim());
                    if (page < 1 || page > sources.get(0).pages()) throw new NumberFormatException();
                } catch (NumberFormatException exception) {
                    second.setError("Enter a page in this PDF.");
                    return;
                }
            }
            dialog.dismiss();
            runExport(protect ? "protected.pdf" : unlock ? "unlocked.pdf"
                            : bookmark ? "bookmarked.pdf" : "metadata.pdf",
                    1, (output, report) -> PdfUtilities.write(sourceFile, tool, value, bookmark ? extra.trim() : extra, output),
                    unlock ? () -> utilityDialog(tool, sourceFile) : null);
        });
    }

    private void unlockFailure(Exception error, Runnable retry) {
        if (isDestroyed() || isFinishing()) return;
        if (canceled) { finishNotice(getString(R.string.work_canceled)); return; }
        int reason = error instanceof InvalidPasswordException ? R.string.unlock_wrong
                : error instanceof PdfUtilities.OwnerRequired ? R.string.unlock_permission
                : error instanceof PdfUtilities.NotEncrypted ? R.string.unlock_plain
                : error instanceof PdfInput.SignedDocument ? R.string.work_signed : R.string.unlock_failed;
        finishWork(getString(reason));
        var dialog = new PatramDialog(this,style).setTitle("Remove password").setMessage(reason);
        if (reason == R.string.unlock_wrong || reason == R.string.unlock_permission) {
            dialog.setNegativeButton(android.R.string.cancel,null)
                    .setPositiveButton(R.string.unlock_retry,(d,b) -> retry.run());
        } else dialog.setPositiveButton(android.R.string.ok,null);
        dialog.show();
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request==PICK_WATERMARK) {
            if (result==RESULT_OK && data!=null && data.getData()!=null && sources.size()==1)
                loadWatermark(data.getData(),null);
            return;
        }
        if (request == PICK_PDF || request == PICK_IMAGES) {
            if (result != RESULT_OK || data == null) {
                if (request == PICK_IMAGES && imageMode && sources.isEmpty()) switchInputMode();
                return;
            }
            List<Uri> selected = new ArrayList<>();
            ClipData clip = data.getClipData();
            if (clip != null) {
                for (int index = 0; index < clip.getItemCount(); index++) selected.add(clip.getItemAt(index).getUri());
            } else if (data.getData() != null) {
                selected.add(data.getData());
            }
            if (!selected.isEmpty()) {
                if (request == PICK_IMAGES) importSelection(selected, true);
                else importFiles(selected);
            } else if (request == PICK_IMAGES && imageMode && sources.isEmpty()) {
                switchInputMode();
            }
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
                        if (canceled) finishNotice("Reading canceled."); else finishWork("PDF ready.");
                        if (!canceled) utilityDialog(tool, sourceFile);
                        else worker.execute(() -> inputsOnDisk.release(sourceFile));
                    });
                } catch (IOException | RuntimeException exception) {
                    runOnUiThread(() -> finishNotice(canceled ? "Reading canceled." : "Could not read this PDF (25 MB limit)."));
                }
            });
        } else if (request == SAVE) {
            Workspace.Item output = exportQueue.pending();
            if (result == RESULT_OK && data != null && data.getData() != null && output != null) {
                startWork("Saving the result…", false);
                saveFile(output, data.getData());
            } else {
                if (output==null) finishNotice(getString(R.string.export_missing));
                else {
                    finishWork(getString(R.string.export_recovery));
                    exportActions(output,"");
                }
            }
        }
    }

    private void importFiles(List<Uri> selected) {
        importSelection(selected, false);
    }

    private void importSelection(List<Uri> selected, boolean images) {
        // A restored workspace can be showing the other list when a picker returns.
        if (imageMode != images) switchInputMode();
        int fileLimit = images ? MAX_FILES : PDF_FILES;
        int byteLimit = images ? MAX_BYTES : PDF_BYTES;
        String itemType = images ? "image" : "PDF";
        startWork("Reading files…", true);
        progress.setIndeterminate(selected.size() == 1);
        progress.setMax(selected.size());
        progress.setProgress(0);
        int existingCount = sources.size();
        int existingBytes = sources.stream().mapToInt(Source::size).sum();
        worker.execute(() -> {
            List<Source> added = new ArrayList<>();
            List<HomePanel.Recent> opened = new ArrayList<>();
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
                    workMessage(getString(R.string.read_progress, itemType, item, selected.size()));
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
                    if (!images) opened.add(new HomePanel.Recent(uri,sourceFile,name,pages,size,thumbnail));
                    retained = true;
                    remaining -= size;
                } catch (InvalidPasswordException | PdfInput.EncryptedFile exception) {
                    if (!images && selected.size() == 1 && sourceFile.length() <= MAX_BYTES) {
                        retained = true;
                        inputsOnDisk.release(directInput);
                        directInput = sourceFile;
                        runOnUiThread(() -> {
                            if (isDestroyed()) return;
                            if (canceled) {
                                worker.execute(() -> inputsOnDisk.release(sourceFile));
                                finishNotice("Import canceled. Your previous selection is still available.");
                                return;
                            }
                            directTool = "Remove password";
                            finishWork("");
                            utilityDialog(directTool, sourceFile);
                        });
                        return;
                    }
                    issues.add(getString(sourceFile.length() > MAX_BYTES
                            ? R.string.unlock_too_large : R.string.unlock_separately, name));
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
                    finishNotice("Import canceled. Your previous selection is still available.");
                    return;
                }
                sources.addAll(added);
                for (var entry:opened) home.remember(entry);
                if (!added.isEmpty()) {
                    if(!images) managing=false;
                    revealSelection();
                }
                String summary = sources.size() + " files selected.";
                finishNotice(issues.isEmpty() ? "" : summary + "\n" + String.join("\n", issues));
            });
        });
    }

    private String displayName(Uri uri) { return DocumentAccess.displayName(getContentResolver(), uri, "Selected PDF"); }

    private void showPageGrid(PageBoard.Mode mode,EditText range,android.widget.CheckBox separate,boolean reset) {
        boolean merge=mode==PageBoard.Mode.MERGE;
        Source source=sources.get(0);
        int count=merge ? sources.size() : source.pages();
        PageBoard board;
        try {
            board=new PageBoard(mode,count,merge ? "" : reset ? "all" : range.getText().toString());
        } catch (IllegalArgumentException invalid) {
            new PatramDialog(this,style).setMessage(R.string.grid_reset)
                    .setNegativeButton(android.R.string.cancel,null)
                    .setPositiveButton(R.string.grid_reset_yes,(d,b)->showPageGrid(mode,range,separate,true)).show();
            return;
        }
        int hint=switch(mode) {
            case MERGE -> R.string.grid_merge_hint;
            case ORGANIZE -> R.string.grid_sort_hint;
            case EXTRACT -> R.string.grid_extract_hint;
            case REMOVE -> R.string.grid_remove_hint;
            case SPLIT -> R.string.grid_cut_hint;
        };
        var dialog=new android.app.Dialog(this,android.R.style.Theme_Material_NoActionBar);
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        LinearLayout panel=toolFields();
        panel.setBackgroundColor(PAPER);
        panel.setFitsSystemWindows(true);
        TextView summary=text("",16,INK);
        summary.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        panel.addView(summary);
        panel.addView(text(getString(hint),13,MUTED));
        Button apply=button(getString(merge ? R.string.grid_merge_go : R.string.grid_apply),true,()->{
            if (!board.valid()) return;
            dialog.dismiss();
            if (merge) {
                List<Source> original=new ArrayList<>(sources);
                sources.clear();
                for (int id:board.order) sources.add(original.get(id));
                render();
                checkpoint();
                prepareMerge();
            } else {
                if (mode==PageBoard.Mode.SPLIT) separate.setChecked(true);
                range.setText(board.range());
                range.setError(null);
            }
        });
        ThumbnailGrid[] holder=new ThumbnailGrid[1];
        Runnable update=()->{
            summary.setText(merge ? getString(R.string.grid_merge) : mode==PageBoard.Mode.SPLIT
                    ? getString(R.string.grid_parts,board.count()) : getString(R.string.grid_summary,board.count(),count));
            apply.setEnabled(board.valid());
            holder[0].refresh();
        };
        java.util.function.IntFunction<String> label=id->{
            if (merge) return getString(R.string.grid_file,board.order.indexOf(id)+1,sources.get(id).name());
            if (mode==PageBoard.Mode.ORGANIZE && !board.marked(id) ||
                    mode==PageBoard.Mode.REMOVE && board.marked(id)) return getString(R.string.grid_excluded,id+1);
            if (mode==PageBoard.Mode.SPLIT && board.marked(id)) return getString(R.string.grid_cut,id+1);
            if (mode==PageBoard.Mode.EXTRACT && board.marked(id))
                return getString(R.string.grid_num,id+1,board.rank(id));
            return getString(R.string.grid_page,id+1);
        };
        // Snapshot the files before background rendering so changes to the home list cannot affect the grid.
        List<Source> docs=new ArrayList<>(sources);
        holder[0]=new ThumbnailGrid(this,board,worker,id->{
            Source item=merge ? docs.get(id) : source;
            return merge && item.thumbnail()!=null ? item.thumbnail() :
                    PdfPreview.render(item.file(), merge ? 0 : id,216,288);
        },label,id->{
            if (board.draggable()) moveInGrid(board,id,label.apply(id),update);
            else { board.toggle(id); update.run(); }
        },INK,surface,GREEN,primaryLabel);
        var historyRow=new LinearLayout(this);
        var undo=button(getString(R.string.edit_undo),false,()->{board.step(true);update.run();});
        var redo=button(getString(R.string.edit_redo),false,()->{board.step(false);update.run();});
        historyRow.addView(undo,new LinearLayout.LayoutParams(0,-2,1));
        historyRow.addView(redo,new LinearLayout.LayoutParams(0,-2,1));
        board.historyChanged=()->{
            undo.setEnabled(board.canUndo());
            redo.setEnabled(board.canRedo());
        };
        board.historyChanged.run();
        panel.addView(historyRow);
        panel.addView(holder[0],new LinearLayout.LayoutParams(-1,0,1));
        panel.setPadding(0,0,0,0);
        summary.setPadding(dp(20),dp(14),dp(20),dp(10));
        historyRow.setPadding(dp(20),0,dp(20),dp(8));
        panel.addView(PatramDialog.actions(this, style,
                button(getString(android.R.string.cancel),false,dialog::dismiss),apply));
        dialog.setContentView(panel);
        dialog.setOnDismissListener(d->holder[0].closeGrid());
        dialog.show();
        PatramDialog.fillWindow(dialog);
        update.run();
    }

    private void moveInGrid(PageBoard board,int id,String name,Runnable update) {
        LinearLayout panel=toolFields();
        int from=board.order.indexOf(id);
        EditText target=toolInput(panel,getString(R.string.grid_move),String.valueOf(from+1));
        target.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        target.selectAll();
        var builder=new PatramDialog(this,style).setTitle(name).setView(panel)
                .setNegativeButton(android.R.string.cancel,null).setPositiveButton(R.string.grid_apply,null);
        if (board.mode==PageBoard.Mode.ORGANIZE) {
            builder.setNeutralButton(board.marked(id) ? R.string.grid_skip : R.string.grid_restore,
                    (d,b)->{ board.toggle(id); update.run(); });
        }
        var prompt=builder.show();
        prompt.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            try {
                int to=Integer.parseInt(target.getText().toString())-1;
                board.move(from,to);
                prompt.dismiss();
                update.run();
            } catch (IllegalArgumentException invalid) {
                target.setError(getString(R.string.grid_invalid,board.order.size()));
            }
        });
    }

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
        previewArea(fields, image);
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

            enlarged.setContentDescription("Enlarged page " + (current[0] + 1));
            PatramDialog.preview(this, style).setTitle("Page " + (current[0] + 1))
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
        separate.setText(R.string.separate_zip);
        separate.setChecked(true);
        if (!rotate) {
            PageBoard.Mode mode=split ? PageBoard.Mode.SPLIT : remove ? PageBoard.Mode.REMOVE
                    : extract ? PageBoard.Mode.EXTRACT : PageBoard.Mode.ORGANIZE;
            fields.addView(button(getString(split ? R.string.grid_split : R.string.grid_show),true,
                    ()->showPageGrid(mode,range,separate,false)),0);
        }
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
        AlertDialog dialog = PatramDialog.preview(this, style)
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
                runOnUiThread(() -> finishNotice(canceled ? "Export canceled." : exception instanceof PdfInput.SignedDocument ? getString(R.string.work_signed) : "Export failed. Try another page selection."));
            }
        });
    }

    private void chooseCompression() {
        new CompressionPanel(sources.get(0));
    }

    private void showStatusMessage(String message) {
        if (!isDestroyed() && !isFinishing()) {
            status.setText(message);
            status.setVisibility(View.VISIBLE);
            new PatramDialog(this,style).setMessage(message)
                    .setPositiveButton(android.R.string.ok,null).show();
        }
    }

    private void nameArchive(List<PdfBatch.Entry> files,String initial) {
        var fields=toolFields();
        var name=toolInput(fields,getString(R.string.archive_name),initial);
        var dialog=new PatramDialog(this,style).setTitle(R.string.archive_title)
                .setView(fields).setNegativeButton(android.R.string.cancel,null)
                .setPositiveButton(R.string.archive_create,null).create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            try {
                String fileName=PdfBatch.archiveName(name.getText().toString());
                dialog.dismiss();
                runExport(fileName,1,(output,report)->PdfBatch.zip(files,output,()->canceled),null,true);
            } catch(IllegalArgumentException invalid) { name.setError(getString(R.string.archive_invalid)); }
        });
    }

    private void chooseBatch() {
        if (imageMode || sources.size() < 2) {
            showStatusMessage("Select at least two PDFs, then open batch tools.");
            return;
        }
        new PatramDialog(this,style).setTitle("Batch tools")
                .setItems(new String[]{"Compress · Light", "Compress · Strong", "Number all pages", "Watermark all pages",
                        getString(R.string.batch_gray),getString(R.string.batch_right),getString(R.string.batch_left),getString(R.string.batch_flip)},
                        (dialog, index) -> {
                            List<PdfBatch.Input> inputs = new ArrayList<>();
                            for (Source file : sources) inputs.add(new PdfBatch.Input(file.name(), file.file()));
                            if (index < 2) {
                                var preset = PdfCompression.Preset.values()[index];
                                startBatch(inputs, (sourceFile, output) ->
                                        PdfCompression.write(sourceFile, preset, output, () -> canceled, page -> {}) >= 0);
                            } else if(index<4) {
                                configureBatchMark(inputs, index == 3);
                            } else {
                                startBatch(inputs,(input,output)->{
                                    if(index==4) {
                                        PdfInput.requireUnsigned(input);
                                        PdfGrayscale.write(input,output,()->canceled,n->{});
                                    }
                                    else PdfBatch.rotate(input,output,index==5?90:index==6?270:180,()->canceled);
                                    return true;
                                });
                            }
                        }).setNegativeButton("Cancel", null).show();
    }

    private void configureBatchMark(List<PdfBatch.Input> inputs, boolean watermark) {
        LinearLayout fields = toolFields();
        EditText value = toolInput(fields, watermark ? "Watermark text" : "Starting number per PDF", watermark ? "" : "1");
        var dialog = new PatramDialog(this,style).setTitle(watermark ? "Batch watermark" : "Batch page numbers")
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
            new PatramDialog(this,style).setTitle("Replace last batch?")
                    .setMessage("This removes previous batch results. Save them first in Last batch results if you need them.")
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
                        finishNotice("Batch canceled.");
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
                    finishNotice(canceled ? "Batch canceled." : "Could not finish the batch.");

                });
            }
        });

    }

    private void showBatchResults(List<PdfBatch.Input> inputs, PdfBatch.Operation operation) {
        LinearLayout fields = toolFields();
        ScrollView scroll = new ScrollView(this);
        scroll.addView(fields);
        var dialog = new PatramDialog(this,style).setTitle("Batch results").setView(scroll)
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
            } else if (operation!=null && "Processing failed".equals(entry.issue())) {
                fields.addView(button("Retry this file", false, () -> {
                    dialog.dismiss();
                    processBatch(inputs, operation, java.util.Collections.singletonList(entry.index()), false);
                }));
            }
        }
        if (successes > 0) {
            fields.addView(button("Save successful PDFs as ZIP", true, () -> {
                dialog.dismiss();
                nameArchive(snapshot,"patram-batch");
            }));
        }
        dialog.show();
    }

    private void editPhoto(Source source,ImageEdit initial,java.util.function.Consumer<ImageEdit> apply) {
        var fields=toolFields();
        fields.addView(text(getString(R.string.photo_hint),13,MUTED));
        var preview=new CropSelectionView(this);
        previewArea(fields, preview);
        ImageEdit[] edit={initial};
        Bitmap[] current={null};
        preview.onChange(()->{
            float[] b=preview.bounds();
            edit[0]=new ImageEdit(edit[0].turns(),b[0],b[1],b[2],b[3]);
        });
        Runnable rotate=()->{
            if (current[0]==null) return;
            var matrix=new android.graphics.Matrix();
            matrix.postRotate(90);
            Bitmap old=current[0];
            Bitmap rotated=Bitmap.createBitmap(old,0,0,old.getWidth(),old.getHeight(),matrix,false);
            edit[0]=edit[0].clockwise();
            current[0]=rotated;
            preview.setPage(rotated);
            preview.restore(edit[0].bounds());
        };
        expandPreview(fields,preview);
        Runnable record=cropHistory(fields,preview,()->0,()->{
            float[] b=edit[0].bounds();
            return new float[]{b[0],b[1],b[2],b[3],edit[0].turns()};
        },value->{
            if(current[0]==null) return;
            while(edit[0].turns()!=(int)value[4]) rotate.run();
            edit[0]=new ImageEdit((int)value[4],value[0],value[1],value[2],value[3]);
            preview.restore(value);
        });
        fields.addView(button(getString(R.string.photo_rotate),false,()->{
            if(current[0]!=null) { rotate.run(); record.run(); }
        }));
        fields.addView(button(getString(R.string.photo_reset),false,()->{
            if (current[0]==null) return;
            while (edit[0].turns()!=0) rotate.run();
            preview.reset();
        }));
        ScrollView scroll=new ScrollView(this);
        scroll.addView(fields);
        var dialog=PatramDialog.preview(this, style).setTitle(source.name()).setView(scroll)
                .setNegativeButton(android.R.string.cancel,null)
                .setPositiveButton(R.string.grid_apply,(d,b)->apply.accept(edit[0])).create();
        dialog.setOnDismissListener(d->{preview.release();current[0]=null;});
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
        worker.execute(()->{
            try {
                Bitmap bitmap=PdfImages.decode(source.file(),1200);
                runOnUiThread(()->{
                    if (!dialog.isShowing() || isDestroyed()) {bitmap.recycle();return;}
                    current[0]=bitmap;
                    preview.setPage(bitmap);
                    edit[0]=ImageEdit.ORIGINAL;
                    for(int turn=0;turn<initial.turns();turn++) rotate.run();
                    edit[0]=initial;
                    preview.restore(initial.bounds());
                    record.run();
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
                });
            } catch(IOException | RuntimeException | OutOfMemoryError failure) {
                runOnUiThread(()->{
                    if(dialog.isShowing() && !isDestroyed()) {dialog.dismiss();showStatusMessage(getString(R.string.grid_no_preview));}
                });
            }
        });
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
        List<ImageEdit> edits=new ArrayList<>();
        fields.addView(text(getString(R.string.photo_title),14,INK));
        for(int i=0;i<sources.size();i++) {
            int index=i;
            Source source=sources.get(i);
            edits.add(ImageEdit.load(restoring,i));
            String name=getString(R.string.photo_edit,i+1,source.name());
            LinearLayout row=new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            ImageView thumbnail=new ImageView(this);
            thumbnail.setImageBitmap(source.thumbnail());
            row.addView(thumbnail,new LinearLayout.LayoutParams(dp(54),dp(64)));
            Button change=button(name,false,()->{});
            Runnable update=()->{
                var edit=edits.get(index);
                thumbnail.setRotation(edit.turns()*90);
                change.setText(edit.equals(ImageEdit.ORIGINAL)?name:getString(R.string.photo_changed,name));
            };
            update.run();
            change.setOnClickListener(v->editPhoto(source,edits.get(index),result->{
                edits.set(index,result); update.run(); checkpoint();
            }));
            row.addView(change,new LinearLayout.LayoutParams(0,-2,1));
            fields.addView(row);
        }
        ScrollView review=new ScrollView(this);
        review.addView(fields);
        AlertDialog layout = PatramDialog.preview(this, style).setTitle("Images to PDF").setView(review)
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
                            PdfImages.toPdf(images, edits, size, landscape, inset, output, () -> canceled, report));
                }).create();
        track(layout, w -> {
            w.put("draft","Images to PDF");
            w.put("draftPaper",paper.getSelectedItemPosition());
            w.put("draftOrientation",orientation.getSelectedItemPosition());
            w.put("draftMargin",margin.getSelectedItemPosition());
            w.put("draftImages",sources.size());
            for(int i=0;i<edits.size();i++) edits.get(i).save(w,i);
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
        TextView caption = text(label+"  ▾", 14, GREEN);
        caption.setPadding(dp(4),dp(10),0,dp(6));
        fields.addView(caption);
        android.widget.Spinner picker = new android.widget.Spinner(this);
        picker.setId(View.generateViewId());
        caption.setLabelFor(picker.getId());
        picker.setAdapter(new android.widget.ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, values));
        picker.setMinimumHeight(dp(54));
        picker.setPadding(dp(14),dp(4),dp(10),dp(4));
        var field=background(surface,18);
        field.setStroke(dp(1),style.outline);
        picker.setBackground(field);
        var dropdown=background(surface,20);
        dropdown.setStroke(dp(1),style.outline);
        picker.setPopupBackgroundDrawable(dropdown);
        fields.addView(picker, new LinearLayout.LayoutParams(-1,-2));
        return picker;
    }

    private EditText toolInput(LinearLayout fields, String label, String initial) {
        TextInputLayout wrapper = new TextInputLayout(this);
        wrapper.setBoxBackgroundMode(TextInputLayout.BOX_BACKGROUND_OUTLINE);
        wrapper.setBoxCornerRadii(dp(16), dp(16), dp(16), dp(16));
        wrapper.setBoxBackgroundColor(surface);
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
            new PatramDialog(this,style).setTitle("Select pages")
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
        var dialog = new PatramDialog(this,style).setTitle("Split at regular intervals")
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
        previewArea(fields, selection);
        LinearLayout navigation = new LinearLayout(this);
        int[] page = {0}, generation = {0};
        boolean[] ready = {false}, closed = {false};
        CropPlan plan=CropPlan.restore(restoring);
        int[] size={1,1};
        var independent=new com.google.android.material.checkbox.MaterialCheckBox(this);
        independent.setText(R.string.crop_each);
        independent.setChecked(plan.separate);
        fields.addView(independent);
        String[] ratios=CropPlan.LABELS.clone();
        ratios[0]=getString(R.string.crop_free);
        Button aspect=button(getString(R.string.crop_aspect),false,()->
                new PatramDialog(this,style).setTitle(R.string.crop_aspect)
                        .setItems(ratios,(d,i)->selection.preset(i)).show());
        fields.addView(aspect);
        Button reset=button(getString(R.string.crop_reset),false,selection::reset);
        fields.addView(reset);
        expandPreview(fields,selection);
        Runnable recordCrop=cropHistory(fields,selection,()->plan.separate?page[0]:-1,()->{
            var crop=plan.get(page[0]);
            float[] b=java.util.Arrays.copyOf(crop.bounds(),5);
            b[4]=crop.preset();
            return b;
        },value->{
            var crop=new CropPlan.Crop(java.util.Arrays.copyOf(value,4),(int)value[4]);
            plan.set(page[0],crop);
            selection.show(crop,size[0],size[1]);
            aspect.setText(getString(R.string.crop_aspect_value,ratios[crop.preset()]));
        });
        Runnable showCrop=()->{
            recordCrop.run();
            var crop=plan.get(page[0]);
            selection.show(crop,size[0],size[1]);
            aspect.setText(getString(R.string.crop_aspect_value,ratios[crop.preset()]));
        };
        selection.onChange(()->{
            plan.set(page[0],selection.crop());
            aspect.setText(getString(R.string.crop_aspect_value,ratios[selection.crop().preset()]));
        });
        independent.setOnCheckedChangeListener((v,checked)->{
            plan.separate=checked;
            showCrop.run();
        });
        EditText range = toolInput(fields, getString(R.string.crop_range), "1-" + source.pages());
        pagePresets(fields, range, source.pages(), false, () -> page[0]);
        fields.addView(text(getString(R.string.crop_help), 12, MUTED));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(fields);
        AlertDialog dialog = PatramDialog.preview(this, style).setTitle("Crop PDF")
                .setView(scroll).setNegativeButton("Cancel", null).setPositiveButton("Export crop", null).create();
        if (restoring != null) {
            range.setText(restoring.get("draftRange"));
            page[0]=restoring.number("draftPage",0);
        }
        track(dialog,w -> {
            w.put("draft","Crop PDF");
            w.put("draftPage",page[0]);
            w.put("draftRange",range.getText());
            plan.save(w);
        });
        Runnable load = () -> {
            ready[0] = false;
            int requested = ++generation[0], index = page[0];
            pageLabel.setText(getString(R.string.preview_loading_page, index + 1));
            selection.setEnabled(false);
            reset.setEnabled(false);
            aspect.setEnabled(false);
            independent.setEnabled(false);
            navigation.getChildAt(0).setEnabled(false);
            navigation.getChildAt(1).setEnabled(false);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
            worker.execute(() -> {
                int[] dimensions=new int[2];
                Bitmap bitmap = PdfPreview.render(source.file(), index, 1200, 1600,dimensions);
                runOnUiThread(() -> {
                    if (closed[0] || isDestroyed() || generation[0] != requested) {
                        if (bitmap != null) bitmap.recycle();
                        return;
                    }
                    selection.setPage(bitmap);
                    ready[0] = bitmap != null;
                    selection.setEnabled(ready[0]);
                    reset.setEnabled(ready[0]);
                    aspect.setEnabled(ready[0]);
                    independent.setEnabled(ready[0]);
                    navigation.getChildAt(0).setEnabled(index>0);
                    navigation.getChildAt(1).setEnabled(index+1<source.pages());
                    if (bitmap!=null) {
                        size[0]=dimensions[0]; size[1]=dimensions[1];
                        showCrop.run();
                    }
                    pageLabel.setText(bitmap == null ? "Preview unavailable. Try another PDF." : "Page " + (index + 1) + " of " + source.pages());
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(ready[0]);
                });
            });
        };
        navigation.addView(button("Previous", false, () -> { if (page[0] > 0) { page[0]--; load.run(); } }), new LinearLayout.LayoutParams(0, -2, 1));
        navigation.addView(button("Next", false, () -> { if (page[0] < source.pages()-1) { page[0]++; load.run(); } }), new LinearLayout.LayoutParams(0, -2, 1));
        fields.addView(navigation, 3);

        dialog.setOnDismissListener(ignored -> { closed[0]=true; selection.release(); });
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            if (!ready[0]) return;
            java.util.LinkedHashSet<Integer> selected = new java.util.LinkedHashSet<>();
            try { for (var group : PdfPages.ranges(range.getText().toString(), source.pages())) selected.addAll(group); }
            catch (IllegalArgumentException exception) { range.setError("Use pages 1 to " + source.pages()); return; }
            if (selected.isEmpty()) { range.setError("Choose at least one page."); return; }
            var choices=plan.selected(selected);
            if (choices.isEmpty()) { range.setError(getString(R.string.crop_no_changes)); return; }
            retainExportDraft();
            dialog.dismiss();
            runExport("cropped.pdf", choices.size(), (output, report) ->
                    PdfEdits.cropPages(source.file(), choices, output, () -> canceled, report));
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
                    if (wasCanceled || fields.isEmpty()) {
                        finishNotice(wasCanceled ? "Canceled." : "No editable text fields or checkboxes found.");
                        return;
                    }
                    finishWork("");
                    editForm(source,fields);
                });
            } catch (IOException | RuntimeException exception) {
                runOnUiThread(() -> finishNotice("Could not open this form. Choose a readable, unsigned PDF."));
            }
        });
    }

    private void editForm(Source source,List<PdfEdits.Field> fields) {
        LinearLayout panel=toolFields();
        panel.addView(text(getString(R.string.form_review),14,INK));
        List<java.util.function.Supplier<String>> inputs=new ArrayList<>();
        for (var field: fields) {
            if (field.checkbox()) {
                var box=new com.google.android.material.checkbox.MaterialCheckBox(this);
                box.setText(field.name());
                box.setChecked(Boolean.parseBoolean(field.value()));
                panel.addView(box);
                inputs.add(()->Boolean.toString(box.isChecked()));
            } else {
                EditText input=toolInput(panel,field.name(),field.value());
                input.setSaveEnabled(false);
                inputs.add(()->input.getText().toString());
            }
        }
        ScrollView scroll=new ScrollView(this);
        scroll.addView(panel);
        var dialog=new PatramDialog(this,style).setTitle(R.string.form_title).setView(scroll)
                .setNegativeButton(android.R.string.cancel,null).setPositiveButton(R.string.form_save,null).show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view->{
            List<PdfEdits.Field> changes=new ArrayList<>();
            for (int i=0;i<fields.size();i++) {
                var original=fields.get(i);
                String value=inputs.get(i).get();
                if (!value.equals(original.value()))
                    changes.add(new PdfEdits.Field(original.name(),value,original.checkbox()));
            }
            if (changes.isEmpty()) {
                android.widget.Toast.makeText(this,R.string.form_unchanged,android.widget.Toast.LENGTH_SHORT).show();
                return;
            }
            dialog.dismiss();
            runExport("filled-form.pdf",changes.size(),(output,report)->
                    PdfEdits.fill(source.file(),changes,output,()->canceled,report));
        });
    }

    private static final int PICK_WATERMARK=31;
    private record WatermarkImage(File file,Bitmap bitmap) {}

    private void chooseWatermark() {
        new PatramDialog(this,style).setTitle(R.string.mark_type)
                .setItems(new String[]{getString(R.string.mark_text),getString(R.string.mark_image)},(d,index)->{
                    if (index==0) chooseMarks("Watermark PDF");
                    else {
                        Intent pick=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                                .setType("image/*").putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"image/png","image/jpeg"});
                        try { startActivityForResult(pick,PICK_WATERMARK); }
                        catch (android.content.ActivityNotFoundException e) { showStatusMessage(getString(R.string.mark_image_error)); }
                    }
                }).show();
    }

    private void loadWatermark(Uri uri,Workspace draft) {
        startWork(getString(R.string.mark_image_loading),true);
        worker.execute(()->{
            File file=null;
            try {
                if (draft!=null) {
                    String leaf=draft.get("draftImage");
                    if (!leaf.matches("patram-input-[0-9]+[.]tmp")) throw new IOException();
                    file=new File(workspaceDir,leaf);
                } else file=inputsOnDisk.stage(workspaceDir,getContentResolver().openInputStream(uri),MAX_BYTES,()->canceled);
                var photo=new WatermarkImage(file,PdfImages.decode(file,2048));
                if (draft==null) inputsOnDisk.retain(file);
                runOnUiThread(()->{
                    if (isDestroyed() || isFinishing() || canceled) {
                        photo.bitmap().recycle();
                        finishNotice(getString(R.string.work_canceled));
                        return;
                    }
                    finishWork("");
                    if (draft!=null) resumeDraft(draft,photo);
                    else chooseMarks("Watermark PDF",photo);
                });
            } catch (IOException | RuntimeException | OutOfMemoryError error) {
                if (draft==null && file!=null) inputsOnDisk.release(file);
                runOnUiThread(()->finishNotice(getString(R.string.mark_image_error)));
            }
        });
    }

    private android.widget.CheckBox markCheck(LinearLayout fields,int label) {
        var box=new com.google.android.material.checkbox.MaterialCheckBox(this);
        box.setText(label);
        fields.addView(box);
        return box;
    }

    private void chooseMarks(String tool) { chooseMarks(tool,null); }
    private void chooseMarks(String tool,WatermarkImage photo) {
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
        EditText value = jpg || photo!=null ? null : toolInput(fields, textMark ? "Text" : "Starting number", textMark ? "" : "1");
        if (textMark && photo==null) fields.addView(text(getString(R.string.mark_languages), 13, MUTED));
        var resolution=jpg ? toolChoice(fields,getString(R.string.jpg_resolution),"72 dpi","150 dpi","200 dpi","300 dpi","600 dpi") : null;
        var quality=jpg ? toolChoice(fields,getString(R.string.jpg_quality),"60%","75%","85%","95%","100%") : null;
        if (jpg) {
            resolution.setSelection(restoring==null?3:restoring.number("draftDpi",3));
            quality.setSelection(restoring==null?4:restoring.number("draftQuality",4));
            fields.addView(text(getString(R.string.jpg_limit),13,MUTED));
        }
        boolean numbers=!textMark && !jpg;
        boolean styled=!jpg && photo==null;
        EditText pattern=numbers ? toolInput(fields,getString(R.string.mark_format),"Page {n} of {total}") : null;
        if (numbers) fields.addView(text(getString(R.string.mark_template),13,MUTED));
        EditText margin=numbers ? toolInput(fields,getString(R.string.mark_inset),"24") : null;
        var font=styled ? toolChoice(fields,getString(R.string.mark_face),getResources().getStringArray(R.array.mark_fonts)) : null;
        var color=styled ? toolChoice(fields,getString(R.string.mark_color),getResources().getStringArray(R.array.mark_colors)) : null;
        var bold=styled ? markCheck(fields,R.string.mark_bold) : null;
        var italic=styled ? markCheck(fields,R.string.mark_italic) : null;
        var repeat=watermark ? markCheck(fields,R.string.mark_tiles) : null;
        EditText size = addText ? toolInput(fields, "Font size (points)", "16") : null;
        android.widget.Spinner position = jpg ? null : toolChoice(fields, "Position",
                "Bottom center", "Bottom left", "Bottom right", "Center", "Top left", "Top center", "Top right");
        android.widget.Spinner opacity = watermark ? toolChoice(fields, "Opacity", "25%", "50%", "75%", "100%") : null;
        if (watermark) position.setSelection(3);
        AlertDialog dialog = new PatramDialog(this,style).setTitle(tool).setView(scroll)
                .setNegativeButton("Cancel", null).setPositiveButton(jpg ? "Export" : getString(R.string.mark_next), null).create();
        if (restoring != null) {
            range.setText(restoring.get("draftRange"));
            if (styled) {
                font.setSelection(restoring.number("draftFont",0));
                color.setSelection(restoring.number("draftPalette",0));
                bold.setChecked((restoring.number("draftFace",0)&1)!=0);
                italic.setChecked((restoring.number("draftFace",0)&2)!=0);
            }
            if (repeat!=null) repeat.setChecked(Boolean.parseBoolean(restoring.get("draftRepeat")));
            if (numbers && restoring.state.containsKey("draftPattern")) {
                pattern.setText(restoring.get("draftPattern"));
                margin.setText(restoring.get("draftMargin"));
            }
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
            if (jpg) {
                w.put("draftDpi",resolution.getSelectedItemPosition());
                w.put("draftQuality",quality.getSelectedItemPosition());
            }
            if (photo!=null) w.put("draftImage",photo.file().getName());
            if (styled) {
                w.put("draftFont",font.getSelectedItemPosition());
                w.put("draftPalette",color.getSelectedItemPosition());
                w.put("draftFace",(bold.isChecked()?1:0)+(italic.isChecked()?2:0));
            }
            if (repeat!=null) w.put("draftRepeat",repeat.isChecked());
            if (numbers) { w.put("draftPattern",pattern.getText()); w.put("draftMargin",margin.getText()); }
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
                var options=new JpgOptions(JpgOptions.DPI[resolution.getSelectedItemPosition()],
                        JpgOptions.QUALITY[quality.getSelectedItemPosition()]);
                runExport(name, pages.size(), (output, report) ->
                        PdfImages.toJpg(source.file(), pages, options, output, () -> canceled, report));
                return;
            }
            String label = photo==null ? value.getText().toString().trim() : "";
            int start;
            try {
                start = textMark ? 1 : Integer.parseInt(label);
                if (start < 1) throw new NumberFormatException();
            } catch (NumberFormatException exception) {
                value.setError("Enter a positive whole number.");
                return;
            }
            if (textMark && photo==null && !PdfMarks.supportsText(label)) {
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
            int inset=0;
            String format=numbers ? pattern.getText().toString() : "";
            if (numbers) {
                try {
                    inset=Integer.parseInt(margin.getText().toString().trim());
                    if (inset<0 || inset>120) throw new NumberFormatException();
                } catch (NumberFormatException e) { margin.setError(getString(R.string.mark_inset_error)); return; }
                if (!format.contains("{n}") && !format.contains("{page}")) {
                    pattern.setError(getString(R.string.mark_bad_pattern)); return;
                }
            }
            var design=new MarkDesign(styled?font.getSelectedItemPosition():0,
                    styled?(bold.isChecked()?1:0)+(italic.isChecked()?2:0):0,
                    styled?MarkDesign.COLORS[color.getSelectedItemPosition()]:MarkDesign.COLORS[0],
                    watermark && repeat.isChecked(),photo==null?null:photo.bitmap(),format,start,inset);
            if (numbers && !PdfMarks.supportsText(design.label(label,pages.size()-1,pages.size(),source.pages()-1))) {
                pattern.setError(getString(R.string.mark_bad_pattern));return;
            }
            dialog.dismiss();
            adjustTextPlacement(source,pages,label,placement,fontSize,alpha,watermark,design,photo);
        });
    }

    private interface ExportJob {
        void write(File output, java.util.function.IntConsumer progress) throws IOException;
    }

    private void adjustTextPlacement(Source source, List<Integer> pages, String label,
                                     PdfMarks.Position position, float initialSize, float initialAlpha, boolean watermark,MarkDesign design,WatermarkImage photo) {
        LinearLayout fields = toolFields();
        fields.addView(text(getString(R.string.overlay_gesture), 13, MUTED));
        float[] settings = {.5f, .5f, initialSize, initialAlpha, 0};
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
        if (design.numbering()) {
            for (int i=0;i<2;i++) if(settings[i]!=.5f) settings[i]=settings[i]<.5f?0:1;
        }
        float initialX=settings[0], initialY=settings[1];
        int[] current = {0};
        if (restoring!=null) {
            System.arraycopy(restoring.floats(),0,settings,0,4);
            settings[4]=restoring.number("overlayAngle",0);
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
        MarkPlacementView previewView = new MarkPlacementView(this,design.label(label,0,pages.size(),pages.get(0)),settings,commit,design);
        previewArea(fields, previewView);
        ScrollView scroll = new ScrollView(this); scroll.addView(fields);
        expandPreview(fields,previewView);
        AlertDialog dialog = PatramDialog.preview(this, style).setTitle(design.numbering()?getString(R.string.mark_numbering):watermark ? "Adjust watermark" : "Adjust text")
                .setView(scroll).setNegativeButton("Cancel", null).setPositiveButton("Review PDF", null).create();
        track(dialog,w -> {
            w.put("draft",design.numbering()?"Adjust numbers":watermark ? "Adjust watermark" : "Adjust text");
            if (photo!=null) w.put("draftImage",photo.file().getName());
            w.put("draftFont",design.family());
            w.put("draftFace",design.face());
            w.put("draftColor",design.color());
            w.put("draftRepeat",design.repeat());
            w.put("draftPattern",design.pattern());
            w.put("draftStart",design.start());
            w.put("draftMargin",design.margin());
            w.put("draftText",label);
            w.put("draftPosition",position.name());
            w.put("draftPages",android.text.TextUtils.join(",",pages));
            w.put("draftIndex",current[0]);
            w.floats(settings);
            w.put("overlayAngle",Math.round(settings[4]));
        });
        Runnable loadPage = () -> {
            int request=generation.incrementAndGet(), page=pages.get(current[0]);
            previewView.release();
            if (design.numbering()) previewView.setLabel(design.label(label,current[0],pages.size(),page));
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
        navigation.addView(previous,new LinearLayout.LayoutParams(0,-2,1));
        navigation.addView(next,new LinearLayout.LayoutParams(0,-2,1));
        fields.addView(navigation);
        Runnable syncAngle=rotationControls(fields,settings,previewView::update,commit);

        TextView sizeLabel=text("",14,INK);
        TextView opacityLabel=text("",14,INK);
        fields.addView(sizeLabel);
        sizeControl.setContentDescription(photo==null ? "Text size" : getString(R.string.mark_image_scale));
        sizeControl.setMax(114);
        fields.addView(sizeControl,new LinearLayout.LayoutParams(-1,dp(48)));
        alphaControl.setMax(95);
        if (watermark) {
            fields.addView(opacityLabel);
            alphaControl.setContentDescription("Watermark opacity");
            fields.addView(alphaControl,new LinearLayout.LayoutParams(-1,dp(48)));
        }
        Runnable update=()->{
            sizeLabel.setText(photo==null ? getString(R.string.mark_size,Math.round(settings[2])) : getString(R.string.mark_image_value,Math.round(settings[2]*100/120)));
            opacityLabel.setText(getString(R.string.mark_opacity,Math.round(settings[3]*100)));
            if(android.os.Build.VERSION.SDK_INT>=30) {
                sizeControl.setStateDescription(sizeLabel.getText());
                alphaControl.setStateDescription(opacityLabel.getText());
            }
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
            syncAngle.run();
            sizeControl.setProgress(Math.round(settings[2])-6);
            alphaControl.setProgress(Math.round(settings[3]*100)-5);
            update.run();
        };
        previewView.syncRotation=sync;
        fields.addView(button(getString(R.string.edit_position),false,()->
                coordinates(new float[]{settings[0],settings[1]},p->{
                    settings[0]=p[0]; settings[1]=p[1];
                    commit.run(); sync.run();
                })));
        undo.setOnClickListener(v->{history.step(-1,settings);sync.run();});
        redo.setOnClickListener(v->{history.step(1,settings);sync.run();});
        LinearLayout actions=new LinearLayout(this);
        actions.addView(undo,new LinearLayout.LayoutParams(0,-2,1));
        actions.addView(redo,new LinearLayout.LayoutParams(0,-2,1));
        actions.addView(button("Reset position",false,()->{
            settings[0]=initialX; settings[1]=initialY; commit.run(); update.run();
        }),new LinearLayout.LayoutParams(0,-2,1.6f));
        fields.addView(actions);
        sync.run();
        fields.addView(text("Placement applies to all selected pages. Long text is fitted to each page.",12,MUTED));
        dialog.setOnDismissListener(ignored -> {closed.set(true);generation.incrementAndGet();previewView.release();});
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            float[] snapshot=settings.clone();
            retainExportDraft();
            dialog.dismiss();
            previewMarkedExport(design.numbering()?"numbered.pdf":watermark ? "watermarked.pdf" : "edited.pdf",
                    pages.get(current[0]),(output,report) ->
                            StyledStamp.write(source.file(),pages,label,design,snapshot,output,()->canceled,report));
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
                if (canceled) { output.delete(); runOnUiThread(() -> finishNotice("Canceled.")); return; }
                Bitmap bitmap = PdfPreview.render(output, page, 1200, 1600);
                File result = output;
                runOnUiThread(() -> {
                    if (isDestroyed() || canceled) { result.delete(); if (bitmap != null) bitmap.recycle(); finishNotice("Canceled."); return; }
                    if (bitmap == null) { result.delete(); finishNotice("Preview unavailable. Try another PDF."); return; }
                    Workspace draft=exportingEdit;
                    keepOutput(result, singleOutputName(name));
                    finishWork("Review placement before saving.");
                    ImageView image = new ImageView(this);
                    image.setImageBitmap(bitmap);
                    image.setScaleType(ImageView.ScaleType.FIT_CENTER);
                    image.setContentDescription("PDF placement preview, page " + (page + 1));
                    AlertDialog review = PatramDialog.preview(this, style).setTitle("Review · Page " + (page + 1))
                            .setView(image).setNegativeButton("Keep for later", null)
                            .setPositiveButton(R.string.export_options, (dialog, which) -> exportActions(exportQueue.pending(),"")).create();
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
                runOnUiThread(() -> finishNotice(canceled ? "Canceled." : "Could not prepare preview. Your original is intact."));
            }
        });
    }

    private String singleOutputName(String suggestion) {
        if (imageMode || sources.size() != 1) return suggestion;
        return ExportFile.name(sources.get(0).name(), suggestion);
    }

    private void runExport(String name, int count, ExportJob job) {
        runExport(name,count,job,null);
    }

    private void runExport(String name, int count, ExportJob job, Runnable retryUnlock) {
        runExport(name,count,job,retryUnlock,false);
    }

    private void runExport(String name,int count,ExportJob job,Runnable retryUnlock,boolean exactName) {
        String suggested = exactName || name.equals("repaired.pdf") || name.equals("unlocked.pdf")
                || name.startsWith("batch-") || name.equals("patram-batch.zip")
                ? name : singleOutputName(name);
        startWork("Preparing export on this device…", true);
        progress.setMax(count);
        progress.setProgress(0);
        worker.execute(() -> {
            File output = null;
            try {
                output = File.createTempFile("export-", ".tmp", workspaceDir);
                job.write(output, completed -> runOnUiThread(() -> {
                    if (!isDestroyed() && !canceled && count > 1) {
                        progress.setIndeterminate(false);
                        progress.setProgress(completed);
                    }
                }));
                File verified = output;
                runOnUiThread(() -> offerOutput(verified, suggested));
            } catch (IOException | RuntimeException exception) {
                if (output != null) output.delete();
                if (retryUnlock != null) {
                    runOnUiThread(() -> unlockFailure(exception,retryUnlock));
                    return;
                }
                String message = exception instanceof PdfInput.SignedDocument
                        ? getString(R.string.work_signed)
                        : exception instanceof OfficeExports.NoSelectableText
                        ? "No selectable text was found. Scanned pages need OCR before this conversion."
                        : exception instanceof PdfImages.CropLimit ? getString(R.string.photo_limit)
                        : exception instanceof PdfImages.PngSizeLimit
                        ? "This PNG exceeds the 16-megapixel full-resolution limit. Choose a smaller PNG or a JPG."
                        : "Export failed. Try another file or fewer pages. Your originals are intact.";
                runOnUiThread(() -> finishNotice(canceled ? "Export canceled." : message));
            }
        });
    }

    private AlertDialog compressionDialog;

    private void dismissCompression() {
        if (compressionDialog != null) {
            compressionDialog.dismiss();
            compressionDialog = null;
        }
    }

    private final class CompressionPanel {
        private final Source source;
        private final LinearLayout fields = toolFields();
        private final TextView size = text("", 24, INK);
        private final TextView savings = text("", 15, GREEN);
        private final ProgressBar spinner = new ProgressBar(MergeActivity.this, null,
                android.R.attr.progressBarStyleHorizontal);
        private final android.widget.RadioGroup levels = new android.widget.RadioGroup(MergeActivity.this);
        private final android.widget.RadioButton[] choices = new android.widget.RadioButton[3];
        private final android.widget.CheckBox flatten;
        private final Button preview;
        private final AlertDialog dialog;
        private volatile int generation;
        private File prepared;
        private int page;
        private int level = 1;

        CompressionPanel(Source source) {
            this.source = source;
            var card = toolFields();
            card.setBackground(background(style.control, 22));
            card.setPadding(dp(18), dp(16), dp(18), dp(16));
            var filename = text(source.name(), 16, INK);
            filename.setMaxLines(2);
            filename.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
            card.addView(filename);
            size.setTypeface(Typeface.DEFAULT_BOLD);
            size.setPadding(0, dp(8), 0, dp(6));
            card.addView(size);
            savings.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            card.addView(savings);
            spinner.setIndeterminate(true);
            card.addView(spinner);
            fields.addView(card);
            var heading = text(getString(R.string.compression_level), 17, INK);
            heading.setTypeface(Typeface.DEFAULT_BOLD);
            heading.setPadding(0, dp(20), 0, dp(6));
            fields.addView(heading);
            int[] labels = {R.string.compression_basic, R.string.compression_recommended, R.string.compression_extreme};
            for (int i = 0; i < choices.length; i++) {
                var choice = new com.google.android.material.radiobutton.MaterialRadioButton(MergeActivity.this);
                choices[i] = choice;
                choice.setId(View.generateViewId());
                choice.setText(labels[i]);
                choice.setTextColor(INK);
                choice.setTextSize(16);
                choice.setPadding(dp(8), dp(12), dp(8), dp(12));
                var params = new LinearLayout.LayoutParams(-1, -2);
                params.bottomMargin = dp(8);
                levels.addView(choice, params);
            }
            fields.addView(levels);
            flatten = markCheck(fields, R.string.compact_try);
            var warning = text(getString(R.string.compact_warning), 14, MUTED);
            fields.addView(warning);
            warning.setVisibility(View.GONE);
            preview = button(getString(R.string.compression_preview), false, this::review);
            addSpaced(fields, preview, 48, 10);
            var scroll = new ScrollView(MergeActivity.this);
            scroll.addView(fields);
            dialog = PatramDialog.preview(MergeActivity.this, style).setTitle(R.string.compression_title)
                    .setView(scroll).setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(R.string.compression_save, null).create();
            dialog.setOnDismissListener(d -> {
                discard();
                if (compressionDialog == dialog) compressionDialog = null;
            });
            compressionDialog = dialog;
            dialog.show();
            dialog.getButton(-1).setOnClickListener(v -> save());
            levels.setOnCheckedChangeListener((group, id) -> {
                for (int i = 0; i < choices.length; i++) {
                    boolean selected = id == choices[i].getId();
                    if (selected) level = i;
                    var tile = background(selected ? style.control : style.surface, 18);
                    tile.setStroke(dp(selected ? 2 : 1), selected ? GREEN : style.outline);
                    choices[i].setBackground(tile);
                }
                flatten.setVisibility(level == 2 ? View.VISIBLE : View.GONE);
                if (level != 2 && flatten.isChecked()) flatten.setChecked(false);
                else estimate();
            });
            flatten.setOnCheckedChangeListener((box, checked) -> {
                warning.setVisibility(checked ? View.VISIBLE : View.GONE);
                estimate();
            });
            levels.check(choices[level].getId());
        }

        private void discard() {
            generation++;
            File old = prepared;
            prepared = null;
            if (old != null) old.delete();
        }

        private String bytes(long length) {
            return android.text.format.Formatter.formatFileSize(MergeActivity.this, length);
        }

        private void estimate() {
            discard();
            int ticket = generation;
            boolean raster = flatten.isChecked();
            var preset = PdfCompression.Preset.values()[level];
            dialog.getButton(-1).setEnabled(false);
            preview.setVisibility(View.GONE);
            spinner.setVisibility(View.VISIBLE);
            size.setText(getString(R.string.compression_original, bytes(source.size())));
            savings.setText(R.string.compression_busy);
            fields.postDelayed(() -> {
                if (ticket != generation || !dialog.isShowing() || isDestroyed()) return;
                worker.execute(() -> prepare(ticket, preset, raster));
            }, 180);
        }

        private void prepare(int ticket, PdfCompression.Preset preset, boolean raster) {
            if (generation != ticket) return;
            File output = null;
            int reason = R.string.compression_problem;
            try {
                output = File.createTempFile("compressed-", ".pdf", workspaceDir);
                java.util.function.BooleanSupplier stop = () -> generation != ticket;
                java.util.function.IntConsumer progress = n -> {
                    if (n % 5 == 0 || n == source.pages()) runOnUiThread(() -> {
                        if (!stop.getAsBoolean()) savings.setText(getString(R.string.compression_page, n, source.pages()));
                    });
                };
                int changed = raster ? PdfImages.compactCopy(source.file(), output, stop, progress)
                        : PdfCompression.write(source.file(), preset, output, stop, progress);
                if (changed >= 0 && output.length() > 0 && output.length() < source.size()) {
                    File verified = output;
                    runOnUiThread(() -> ready(ticket, verified, changed));
                    return;
                }
                reason = R.string.compression_unchanged;
            } catch (PdfCompression.SignedPdfException | PdfInput.SignedDocument signed) {
                reason = R.string.compression_signed;
            } catch (OutOfMemoryError memory) {
                reason = R.string.compression_memory;
            } catch (IOException | RuntimeException failure) {
                // The original stays untouched. Discard any partial output below.
            }
            if (output != null) output.delete();
            int message = reason;
            runOnUiThread(() -> {
                if (ticket != generation || !dialog.isShowing()) return;
                spinner.setVisibility(View.GONE);
                savings.setText(message);
            });
        }

        private void ready(int ticket, File file, int changed) {
            if (ticket != generation || !dialog.isShowing() || isDestroyed() || isFinishing()) {
                file.delete();
                return;
            }
            prepared = file;
            page = changed;
            spinner.setVisibility(View.GONE);
            size.setText(getString(R.string.compression_sizes, bytes(source.size()), bytes(file.length())));
            savings.setText(getString(R.string.compression_savings,
                    100.0 * (source.size() - file.length()) / source.size(), bytes(source.size() - file.length())));
            dialog.getButton(-1).setEnabled(true);
            preview.setVisibility(View.VISIBLE);
            preview.setEnabled(true);
        }

        private void review() {
            File file = prepared;
            if (file == null) return;
            int ticket = generation, index = page;
            preview.setEnabled(false);
            worker.execute(() -> {
                Bitmap before = PdfPreview.render(source.file(), index, 1100, 1500);
                Bitmap after = generation == ticket ? PdfPreview.render(file, index, 1100, 1500) : null;
                runOnUiThread(() -> {
                    if (generation != ticket || isDestroyed() || !dialog.isShowing()) return;
                    preview.setEnabled(true);
                    var view = comparisonPanel(getString(R.string.compression_result), index, before, after, size.getText().toString());
                    PatramDialog.preview(MergeActivity.this, style).setTitle(R.string.compression_preview)
                            .setView(view).setNegativeButton(android.R.string.cancel, null)
                            .setPositiveButton(R.string.compression_save, (d, b) -> save()).show();
                });
            });
        }

        private void save() {
            if (prepared == null) return;
            File file = prepared;
            prepared = null;
            keepOutput(file, source.name().replaceFirst("(?i)\\.pdf$", "") + "-compressed.pdf");
            dialog.dismiss();
            openSavePicker();
        }
    }


    private void showComparison(Source source, File output, int page, Bitmap before, Bitmap after, String mode) {
        if (isDestroyed() || canceled) {
            output.delete();
            if (before != null) before.recycle();
            if (after != null) after.recycle();
            finishNotice("Processing canceled.");
            return;
        }
        keepOutput(output, source.name().replaceFirst("(?i)\\.pdf$", "") + "-grayscale.pdf");
        String summary = getString(R.string.gray_sizes,android.text.format.Formatter.formatFileSize(this,source.size()),
                        android.text.format.Formatter.formatFileSize(this,output.length()));
        finishWork(summary);
        ScrollView scroll = comparisonPanel(mode, page, before, after, summary);
        PatramDialog.preview(this, style).setTitle(mode).setView(scroll)
                .setNegativeButton("Keep for later", null)
                .setNeutralButton(R.string.export_options,(d,b)->exportActions(exportQueue.pending(),""))
                .setPositiveButton("Save PDF", (dialog, button) -> openSavePicker()).show();
    }

    private ScrollView comparisonPanel(String mode, int page, Bitmap before, Bitmap after, String summary) {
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
            previewArea(panel, image);
            boolean[] original = {false};
            panel.addView(button("Switch original / result", false, () -> {
                original[0] = !original[0];
                image.setImageBitmap(original[0] ? before : after);
                label.setText(getString(R.string.preview_mode, original[0] ? getString(R.string.preview_original) : mode, page + 1));
                image.setContentDescription(label.getText());
            }));
        } else {
            panel.addView(text("Page preview unavailable.", 14, MUTED));
        }
        ScrollView scroll = new ScrollView(this);
        scroll.addView(panel);
        return scroll;
    }

    private void offerOutput(File output, String name) {
        offerOutput(output,name,"");
    }

    private void offerOutput(File output,String name,String detail) {
        if (isDestroyed() || isFinishing() || canceled || output.length()==0) {
            output.delete();
            finishNotice(getString(canceled ? R.string.work_canceled : R.string.export_missing));
            return;
        }
        keepOutput(output,name);
        finishWork(getString(R.string.export_ready));
        exportActions(exportQueue.pending(),detail);
    }

    private void exportActions(Workspace.Item item, String detail) {
        if (isDestroyed() || isFinishing() || item == null) return;
        LinearLayout panel=toolFields();
        String size=android.text.format.Formatter.formatFileSize(this,item.size());
        panel.addView(text(item.name()+" · "+size,14,INK));
        if (!detail.isEmpty()) panel.addView(text(detail,14,INK));
        panel.addView(text(getString(R.string.export_recovery),13,MUTED));
        ScrollView scroll=new ScrollView(this);
        scroll.addView(panel);
        var dialog=new PatramDialog(this,style).setTitle(R.string.export_ready).setView(scroll)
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
                new PatramDialog(this,style).setMessage(R.string.export_confirm)
                        .setNegativeButton(android.R.string.cancel,null)
                        .setPositiveButton(R.string.export_discard,(d,b)->{
                            dialog.dismiss();
                            removeOutput(item.file());
                            render();
                        }).show()),48,6);
        dialog.show();
    }

    private void previewExport(Workspace.Item item,boolean share) {
        if (!item.file().isFile() || item.file().length()!=item.size()) {
            showStatusMessage(getString(R.string.export_missing));
            return;
        }
        startWork(getString(R.string.export_prepare),true);
        worker.execute(()->{
            File copy=null;
            try {
                File folder=new File(getCacheDir(),"exports");
                if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException();
                String extension=ExportFile.extension(item.name());
                copy=File.createTempFile("preview-",extension,folder);
                try (var in=Files.newInputStream(item.file().toPath());var out=Files.newOutputStream(copy.toPath())) {
                    byte[] buffer=new byte[65536];
                    for (int n; (n=in.read(buffer))!=-1;) {
                        if (canceled) throw new java.io.InterruptedIOException();
                        out.write(buffer,0,n);
                    }
                }
                if (copy.length()!=item.size()) throw new IOException();
                Uri uri=androidx.core.content.FileProvider.getUriForFile(this,getPackageName()+".files",copy,item.name());
                File snapshot=copy;
                runOnUiThread(()->{
                    if (isDestroyed() || isFinishing() || canceled) {
                        snapshot.delete();
                        finishNotice(getString(R.string.work_canceled));
                        return;
                    }
                    finishWork(getString(R.string.export_recovery));
                    useExport(uri,ExportFile.mime(item.name()),share);
                });
            } catch (IOException | RuntimeException error) {
                if (copy!=null) copy.delete();
                runOnUiThread(()->finishNotice(getString(R.string.export_unavailable)));
            }
        });
    }

    private void prepareMerge() {
        String base = filename.getText().toString().trim().replaceFirst("(?i)\\.pdf$", "")
                .replaceAll("[\\p{Cntrl}<>:\"/\\\\|?*]", "_").replaceFirst("[. ]+$", "");
        if (base.isEmpty()) {
            managing=true;
            render();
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
                runOnUiThread(() -> finishNotice(canceled ? "Merge canceled. Your selected PDFs are still available."
                        : exception instanceof PdfInput.SignedDocument ? getString(R.string.work_signed_merge)
                        : "Merge failed. Try again or remove a file and retry. Your originals are intact."));
            }
        });
    }

    private void openSavePicker() {
        var item=exportQueue.pending();
        if (item==null || !item.file().isFile() || item.file().length()!=item.size()) {
            showStatusMessage(getString(R.string.export_missing));
            return;
        }
        beginWork("Choose where to save the result…");
        try {
            startActivityForResult(DocumentAccess.create(exportQueue.pending().name()), SAVE);
        } catch (RuntimeException exception) {
            finishNotice("The save picker could not open. Try saving again.");
        }
    }

    private void saveFile(Workspace.Item item, Uri destination) {
        File output = item.file();
        if (!"content".equals(destination.getScheme())) {
            finishNotice("Unable to save here. Check Unsaved exports.");
            return;
        }
        workMessage(getString(R.string.saving_verified));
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
                    new PatramDialog(this,style).setTitle("File saved")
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
        new PatramDialog(this,style).setTitle("Export kept")
                .setMessage(message + "\n\nYour result is in Unsaved exports.")
                .setNegativeButton("Keep for later", null)
                .setNeutralButton(R.string.export_options,(d,b)->exportActions(exportQueue.pending(),""))
                .setPositiveButton(R.string.export_retry, (d,b) -> openSavePicker()).show();
    }

    private void useExport(Uri uri, String mime, boolean share) {
        try {
            startActivity(DocumentAccess.openOrShare(this, uri, mime, share, dark));
        } catch (RuntimeException unavailable) {
            android.widget.Toast.makeText(this, getString(R.string.export_unavailable),
                    android.widget.Toast.LENGTH_LONG).show();
        }
    }

    private AlertDialog workDialog;

    private void dismissWork() {
        if (workDialog != null) {
            workDialog.dismiss();
            workDialog = null;
        }
    }

    private void beginWork(String message) {
        dismissWork();
        busy = true;
        canceled = false;
        status.setText(message);
        render();
    }

    private void startWork(String message, boolean canCancel) {
        startWork(message,canCancel,0);
    }

    private void startWork(String message, boolean canCancel, int title) {
        beginWork(message);
        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setIndeterminate(true);
        LinearLayout panel = toolFields();
        panel.addView(progress);
        var builder = new PatramDialog(this,style).setMessage(message)
                .setView(panel).setCancelable(false);
        if (title != 0) builder.setTitle(title);
        if (canCancel) builder.setNegativeButton(android.R.string.cancel,null);
        workDialog = builder.show();
        if (canCancel) {
            var stop = workDialog.getButton(AlertDialog.BUTTON_NEGATIVE);
            stop.setOnClickListener(v -> {
                canceled = true;
                stop.setEnabled(false);
                progress.setIndeterminate(true);
                status.setText(R.string.cancel_work);
                workDialog.setMessage(getString(R.string.cancel_work));
            });
        }
    }

    private void workMessage(String message) {
        if (workDialog == null || canceled) return;
        status.setText(message);
        workDialog.setMessage(message);
    }

    private void finishNotice(String message) {
        if (isDestroyed() || isFinishing()) return;
        boolean stopped = canceled;
        finishWork(message);
        if (message.isEmpty()) return;
        new PatramDialog(this,style)
                .setTitle(stopped ? R.string.work_stopped : R.string.work_notice)
                .setMessage(stopped ? getString(R.string.work_canceled) : message)
                .setPositiveButton(android.R.string.ok,null).show();
    }

    private void finishWork(String message) {
        if (isDestroyed()) return;
        dismissWork();
        busy = false;
        if (exportingEdit != null) {
            interruptedEdit=exportingEdit;
            exportingEdit=null;
            getWindow().getDecorView().post(() -> {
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
        dismissWork();
        dismissCompression();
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
