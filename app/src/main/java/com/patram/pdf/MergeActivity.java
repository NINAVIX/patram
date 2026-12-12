package com.patram.pdf;

import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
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
import java.io.InputStream;
import java.io.OutputStream;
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
    private static final int MAX_FILES = 10;
    private static final int MAX_BYTES = 25 * 1024 * 1024;
    private int INK, GREEN, MUTED, PAPER;
    private int surface, control, dragHighlight, primaryLabel;
    private boolean dark;

    private record Source(String name, byte[] bytes, int pages, Bitmap thumbnail) {}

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
    private File pendingOutput;
    private String pendingName;
    private volatile boolean canceled;
    private boolean cancelable;
    private final List<Button> pageTools = new ArrayList<>();
    private boolean busy;
    private Button quickTools;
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
        render();
    }

    private void applyAppearance() {
        setTheme(dark ? R.style.PatramDarkTheme : R.style.PatramTheme);
        INK = dark ? 0xfff3faf6 : 0xff102a24;
        GREEN = dark ? 0xff97e5c1 : 0xff12634f;
        MUTED = dark ? 0xffabbfb6 : 0xff52665f;
        PAPER = dark ? Color.BLACK : 0xfff3f6f3;
        surface = dark ? 0xff101916 : Color.WHITE;
        control = dark ? 0xff132c24 : 0xffdeefe6;
        dragHighlight = dark ? 0xff244e40 : 0xffc3f2dc;
        primaryLabel = dark ? 0xff10352b : Color.WHITE;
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
        content.setPadding(dp(18), dp(8), dp(18), dp(72));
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
                background(dark ? 0xff14392e : 0xffd4eee1, 24), null));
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
        panel.setCornerRadius(dp(30));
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
        content.addView(rows);
        createPdf = button("Add JPG or PNG images", false, this::pickFiles);
        addSpaced(content, createPdf, 48, 6);
        filenameContainer = new LinearLayout(this);
        filenameContainer.setOrientation(LinearLayout.VERTICAL);
        content.addView(filenameContainer);
        filename = toolInput(filenameContainer, "Output filename", "merged.pdf");
        filename.setSelectAllOnFocus(true);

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
        retrySave = button("Save result", true, this::openSavePicker);
        addSpaced(content, retrySave, 48, 6);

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
        quickTools = button("Quick tools", true, this::showQuickTools);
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
            discardOutput();
            List<Source> previous = imageMode ? imageSources : pdfSources;
            previous.clear();
            previous.addAll(sources);
            sources.clear();
            imageMode = !imageMode;
            sources.addAll(imageMode ? imageSources : pdfSources);
            status.setText("");
            render();
    }

    private void section(LinearLayout parent, String label) {
        TextView title = text(label, 20, INK);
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
        int accent = switch (tile.getText().toString()) {
            case "Merge PDF", "Rotate PDF", "Open PDF viewer" -> 0xffd9c2ff;
            case "Compress PDF", "Grayscale PDF", "PDF to ZIP" -> 0xffb7eed7;
            case "Split PDF", "PDF to JPG", "Extract images" -> 0xffffc4df;
            case "Protect PDF", "Remove password", "Repair PDF" -> 0xffffdc9d;
            case "Sign PDF", "Watermark PDF", "Edit bookmarks" -> 0xffffc5ad;
            default -> 0xffbae5ff;
        };
        tile.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        tile.setPadding(dp(12), dp(10), dp(8), dp(10));
        tile.setStateListAnimator(null);
        tile.setElevation(0);
        tile.setLetterSpacing(0);
        tile.setTextSize(14);
        tile.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        int[][] states = {{-android.R.attr.state_enabled}, {}};
        tile.setTextColor(new android.content.res.ColorStateList(states,
                new int[]{dark ? 0xff9ca7a2 : 0xff57615e, dark ? accent : 0xff172823}));
        ToolIcons.apply(tile);
        GradientDrawable enabled = background(dark
                ? android.graphics.Color.rgb(Color.red(accent)/4, Color.green(accent)/4, Color.blue(accent)/4)
                : accent, 20);
        GradientDrawable disabled = background(dark ? 0xff131615 : Color.WHITE, 20);
        disabled.setStroke(dp(1), dark ? 0xff242a27 : 0xffe2e9e5);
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
        button.setText(label);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setPadding(dp(4), 0, dp(4), 0);
        int disabledText = dark ? 0xff9ca7a2 : 0xff57615e;
        int disabledFill = dark ? 0xff171c1a : 0xfff1edf2;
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
        quickTools.setAlpha(busy ? .5f : 1f);
        progress.setVisibility(busy ? View.VISIBLE : View.GONE);
        cancel.setVisibility(busy && cancelable ? View.VISIBLE : View.GONE);
        retrySave.setVisibility(!busy && pendingOutput != null ? View.VISIBLE : View.GONE);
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
                discardOutput();
                sources.remove(position);
                status.setText(source.name() + " removed.");
                render();
            });
        }
        choose.setText(imageMode || sources.isEmpty() ? "Choose PDF files" : "Add PDF files");
        setEnabled(choose, !busy && (imageMode || sources.size() < PDF_FILES));
        choose.setAlpha(choose.isEnabled() ? 1f : .55f);
        setEnabled(merge, !busy && canMerge);
        filename.setEnabled(!busy);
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
        discardOutput();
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
        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("application/pdf")
                .addCategory(Intent.CATEGORY_OPENABLE);
        startActivityForResult(picker, PICK_PASSWORD_OR_REPAIR);
    }

    private void showQuickTools() {
        if (busy) return;
        var dialog = new android.app.Dialog(this);
        LinearLayout sheet = toolFields();
        sheet.setPadding(dp(20), dp(16), dp(20), dp(16));
        sheet.setBackground(background(surface, 22));
        TextView title = text("Quick tools", 24, INK);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        if (android.os.Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
        title.setPadding(0, 0, 0, dp(12));
        sheet.addView(title);
        int count = imageMode ? 0 : sources.size();
        sheet.addView(text("Choose a separate PDF", 13, MUTED));
        addQuickRow(sheet, quickAction(dialog, "Repair PDF", true, () -> pickUtilityFile("Repair PDF")),
                quickAction(dialog, "Remove password", true, () -> pickUtilityFile("Remove password")));
        addSpaced(sheet, quickAction(dialog, "Convert PDF", true, this::showConversions), 48, 6);
        addSpaced(sheet, quickAction(dialog, "Batch tools", count >= 2, this::chooseBatch), 48, 6);
        addSpaced(sheet, quickAction(dialog, "Last batch results", reopenBatchResults != null,
                () -> { if (reopenBatchResults != null) reopenBatchResults.run(); }), 48, 6);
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
        addQuickRow(sheet, quickAction(dialog, "Protect PDF", single, () -> utilityDialog("Protect PDF", sources.get(0).bytes())),
                quickAction(dialog, "Edit metadata", single, () -> utilityDialog("Edit metadata", sources.get(0).bytes())));
        addQuickRow(sheet, quickAction(dialog, "Edit bookmarks", single, () -> utilityDialog("Add bookmark", sources.get(0).bytes())),
                quickAction(dialog, "Export text", single, () -> utilityDialog("Export text", sources.get(0).bytes())));
        addQuickRow(sheet, quickAction(dialog, "PDF to ZIP", single, () -> utilityDialog("PDF to ZIP", sources.get(0).bytes())),
                quickAction(dialog, "Grayscale PDF", single, this::grayscalePdf));
        addQuickRow(sheet, quickAction(dialog, "Extract images", single, () -> runExport("embedded-images.zip", 1,
                        (output, report) -> PdfUtilities.extractImages(sources.get(0).bytes(), output, () -> canceled))),
                quickAction(dialog, "Print PDF", single, () -> printPdf(sources.get(0))));
        Button compare = quickAction(dialog, "Compare PDFs", count == 2, this::comparePdfs);
        if (count != 2) compare.setContentDescription("Compare PDFs. Select exactly two PDFs.");
        addQuickRow(sheet, compare, button("Close", false, dialog::dismiss));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(sheet);
        dialog.setContentView(scroll);
        dialog.show();
        var window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
            window.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            int width = getResources().getDisplayMetrics().widthPixels;
            int height = getResources().getDisplayMetrics().heightPixels;
            window.setLayout(Math.min(dp(420), width - dp(24)), Math.min(dp(462), (int) (height * .68f)));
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
                                (output, report) -> OfficeExports.convert(source.bytes(), workbook, output,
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
                Bitmap a = preview(first.bytes(), page, 720, 900);
                Bitmap b = preview(second.bytes(), page, 720, 900);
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
                .setMessage("Export a sharp 300 DPI grayscale copy with lossless image encoding. Selectable text, links, and interactive fields will be flattened. The copy may be larger.")
                .setNegativeButton("Cancel", null).setPositiveButton("Export", (dialog, which) ->
                        runExport("grayscale.pdf", source.pages(), (output, report) ->
                                PdfImages.grayscale(source.bytes(), output, () -> canceled, report))).show();
    }

    private void viewPdf(Source source) {
        File directory = new File(getCacheDir(), "reader");
        if (!directory.isDirectory() && !directory.mkdirs()) {
            showStatusMessage("Could not prepare the PDF reader.");
            return;
        }
        startWork("Opening reader…", false);
        worker.execute(() -> {
            try {
                File file = File.createTempFile("selected-", ".pdf", directory);
                Files.write(file.toPath(), source.bytes());
                Uri uri = androidx.core.content.FileProvider.getUriForFile(this, getPackageName() + ".files", file);
                runOnUiThread(() -> {
                    if (isDestroyed()) return;
                    finishWork("");
                    startActivity(new Intent(this, ReaderActivity.class).setDataAndType(uri, "application/pdf")
                            .putExtra("display_name", source.name()).putExtra("dark", dark)
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
                });
            } catch (IOException | RuntimeException failure) {
                runOnUiThread(() -> { if (!isDestroyed()) finishWork("Could not open the PDF reader."); });
            }
        });
    }
    private void signPdf(Source source) {
        LinearLayout fields = toolFields();
        fields.addView(text("Draw a visual signature. It does not create a digital certificate.", 14, INK));
        EditText page = toolInput(fields, "Page number", "1");
        android.graphics.Path strokes = new android.graphics.Path();
        android.graphics.Paint pen = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        pen.setColor(Color.BLACK);
        pen.setStrokeWidth(dp(3));
        pen.setStrokeCap(android.graphics.Paint.Cap.ROUND);
        pen.setStrokeJoin(android.graphics.Paint.Join.ROUND);
        pen.setStyle(android.graphics.Paint.Style.STROKE);
        View pad = new View(this) {
            @Override protected void onDraw(android.graphics.Canvas canvas) {
                canvas.drawColor(Color.WHITE);
                canvas.drawPath(strokes, pen);
            }
            @Override public boolean onTouchEvent(android.view.MotionEvent event) {
                switch (event.getActionMasked()) {
                    case android.view.MotionEvent.ACTION_DOWN:
                        strokes.moveTo(event.getX(), event.getY());
                        return true;
                    case android.view.MotionEvent.ACTION_MOVE:
                        strokes.lineTo(event.getX(), event.getY());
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
            pad.invalidate();
        }), 48, 8);
        var dialog = new MaterialAlertDialogBuilder(this).setTitle("Sign PDF").setView(fields)
                .setNegativeButton("Cancel", null).setPositiveButton("Place signature", null).create();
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
                        runExport("signed-copy.pdf", 1, (output, report) ->
                                PdfUtilities.sign(source.bytes(), index, signature, position[0], position[1],
                                        position[2], position[3], output))).create();
        dialog.show();
        var export = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        export.setEnabled(false);
        worker.execute(() -> {
            Bitmap page = preview(source.bytes(), index, 1200, 1600);
            runOnUiThread(() -> {
                if (isDestroyed() || !dialog.isShowing()) return;
                if (page == null) {
                    hint.setText("This page could not be previewed.");
                    return;
                }
                previewPage[0] = page;
                float aspect = (float) signature.getHeight() * page.getWidth()
                        / ((float) signature.getWidth() * page.getHeight());
                position[2] = Math.min(.28f, .15f / aspect);
                position[3] = position[2] * aspect;
                hint.setText("Page " + (index + 1) + " · Tap or drag to position the signature.");
                placement.invalidate();
                export.setEnabled(true);
            });
        });
    }

    private void printPdf(Source source) {
        android.print.PrintManager manager = getSystemService(android.print.PrintManager.class);
        if (manager == null) { showStatusMessage("Printing is unavailable on this device."); return; }
        manager.print(getString(R.string.app_name), new android.print.PrintDocumentAdapter() {
            @Override public void onLayout(android.print.PrintAttributes oldAttributes, android.print.PrintAttributes attributes,
                    android.os.CancellationSignal signal, LayoutResultCallback callback, Bundle extras) {
                if (signal.isCanceled()) { callback.onLayoutCancelled(); return; }
                callback.onLayoutFinished(new android.print.PrintDocumentInfo.Builder("document.pdf")
                        .setContentType(android.print.PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                        .setPageCount(source.pages()).build(), !attributes.equals(oldAttributes));
            }
            @Override public void onWrite(android.print.PageRange[] ranges, ParcelFileDescriptor destination,
                    android.os.CancellationSignal signal, WriteResultCallback callback) {
                worker.execute(() -> {
                    File copy = null;
                    try (OutputStream stream = new ParcelFileDescriptor.AutoCloseOutputStream(destination)) {
                        if (signal.isCanceled()) { callback.onWriteCancelled(); return; }
                        var pages = new java.util.TreeSet<Integer>();
                        for (var range : ranges) {
                            for (int i = range.getStart(); i < source.pages() && i <= range.getEnd(); i++) pages.add(i);
                        }
                        if (pages.size() == source.pages()) stream.write(source.bytes());
                        else {
                            copy = File.createTempFile("print-", ".pdf", getCacheDir());
                            PdfPages.write(source.bytes(), new ArrayList<>(pages), java.util.Collections.emptySet(), 0, copy);
                            Files.copy(copy.toPath(), stream);
                        }
                    } catch (IOException | RuntimeException failure) {
                        callback.onWriteFailed("Could not prepare the selected pages.");
                        return;
                    } finally {
                        if (copy != null) copy.delete();
                    }
                    if (signal.isCanceled()) callback.onWriteCancelled();
                    else callback.onWriteFinished(ranges);
                });
            }
        }, null);
    }

    private void utilityDialog(String tool, byte[] bytes) {
        if (tool.equals("PDF to ZIP")) {
            runExport("document.zip", 1, (output, report) -> PdfUtilities.archive(bytes, output));
            return;
        }
        if (tool.equals("Export text") || tool.equals("Repair PDF")) {
            runExport(tool.equals("Export text") ? "document.txt" : "repaired.pdf", 1,
                    (output, report) -> PdfUtilities.write(bytes, tool, "", "", output));
            return;
        }
        LinearLayout fields = toolFields();
        boolean password = tool.equals("Protect PDF") || tool.equals("Remove password");
        boolean bookmark = tool.equals("Add bookmark");
        EditText first = toolInput(fields, password ? "Owner password" : bookmark ? "Bookmark title (same title updates page)" : "Title", "");
        if (password) first.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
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
                    1, (output, report) -> PdfUtilities.write(bytes, tool, value, extra, output));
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
                try (InputStream input = getContentResolver().openInputStream(uri)) {
                    byte[] bytes = PdfInput.readLimited(input, MAX_BYTES, () -> canceled);
                    runOnUiThread(() -> {
                        if (isDestroyed()) return;
                        finishWork(canceled ? "Reading canceled." : "PDF ready.");
                        if (!canceled) utilityDialog(tool, bytes);
                    });
                } catch (IOException | RuntimeException exception) {
                    runOnUiThread(() -> finishWork(canceled ? "Reading canceled." : "Could not read this PDF (25 MB limit)."));
                }
            });
        } else if (request == SAVE) {
            File output = pendingOutput;
            if (result == RESULT_OK && data != null && data.getData() != null && output != null) {
                saveFile(output, data.getData());
            } else {
                finishWork(output == null && result == RESULT_OK
                        ? "The temporary result expired. Select the files and merge again."
                        : "Save canceled. You can choose a destination again.");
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
        int existingBytes = sources.stream().mapToInt(source -> source.bytes().length).sum();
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
                byte[] bytes;
                try (InputStream input = getContentResolver().openInputStream(uri)) {
                    bytes = PdfInput.readLimited(input, remaining, () -> canceled);
                } catch (PdfInput.ReadCanceled exception) {
                    break;
                } catch (PdfInput.SizeLimitExceeded exception) {
                    issues.add(name + " exceeds the remaining space in the " + (byteLimit / 1048576) + " MB limit.");
                    continue;
                } catch (IOException | RuntimeException exception) {
                    issues.add(name + " could not be read. Try a local copy.");
                    continue;
                }
                try {
                    if (images) {
                        if (!canceled) {
                            added.add(new Source(name, bytes, 1, PdfImages.decode(bytes, 144)));
                            remaining -= bytes.length;
                        }
                        continue;
                    }
                    int pages = PdfInput.pageCount(bytes);
                    if (!canceled) {
                        added.add(new Source(name, bytes, pages, preview(bytes)));
                        remaining -= bytes.length;
                    }
                } catch (InvalidPasswordException | PdfInput.EncryptedFile exception) {
                    issues.add(name + " is encrypted. Choose an unlocked copy.");
                } catch (PdfInput.UnsupportedFile exception) {
                    issues.add(name + " is not a PDF. Choose a PDF file.");
                } catch (IOException | RuntimeException exception) {
                    issues.add(name + (images ? " could not be opened. Choose a valid JPG or PNG."
                            : " is damaged or has no readable pages. Try another copy."));
                }
            }
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                if (canceled) {
                    finishWork("Import canceled. Your previous selection is still available.");
                    return;
                }
                if (!added.isEmpty()) discardOutput();
                sources.addAll(added);
                String summary = sources.size() + " files selected.";
                finishWork(issues.isEmpty() ? summary : summary + "\n" + String.join("\n", issues));
            });
        });
    }

    private String displayName(Uri uri) {
        try (Cursor cursor = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0)) return cursor.getString(0);
        } catch (RuntimeException ignored) {
            // Some providers do not return document metadata.
        }
        return "Selected PDF";
    }

    private Bitmap preview(byte[] bytes) {
        return preview(bytes, 0, 144, 192);
    }

    private Bitmap preview(byte[] bytes, int index, int width, int height) {
        File copy = null;
        try {
            copy = File.createTempFile("preview-", ".pdf", getCacheDir());
            Files.write(copy.toPath(), bytes);
            try (ParcelFileDescriptor descriptor = ParcelFileDescriptor.open(copy, ParcelFileDescriptor.MODE_READ_ONLY);
                 PdfRenderer renderer = new PdfRenderer(descriptor);
                 PdfRenderer.Page page = renderer.openPage(index)) {
                float scale = Math.min((float) width / page.getWidth(), (float) height / page.getHeight());
                Bitmap bitmap = Bitmap.createBitmap(Math.max(1, Math.round(page.getWidth() * scale)),
                        Math.max(1, Math.round(page.getHeight() * scale)), Bitmap.Config.ARGB_8888);
                bitmap.eraseColor(Color.WHITE);
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                return bitmap;
            }
        } catch (IOException | RuntimeException exception) {
            return null;
        } finally {
            if (copy != null) copy.delete();
        }
    }

    private void editPages(String tool) {
        Source source = sources.get(0);
        boolean split = tool.equals("Split");
        boolean rotate = tool.equals("Rotate");
        LinearLayout fields = new LinearLayout(this);
        fields.setOrientation(LinearLayout.VERTICAL);
        fields.setPadding(dp(20), 0, dp(20), dp(12));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(fields);
        TextView pageLabel = text("", 14, INK);
        fields.addView(pageLabel);
        ImageView image = new ImageView(this);
        image.setContentDescription("Selected page preview");
        fields.addView(image, new LinearLayout.LayoutParams(-1, dp(210)));
        LinearLayout navigation = new LinearLayout(this);
        fields.addView(navigation);
        int[] current = {0};
        fields.addView(button("Enlarge preview", false, () -> {
            if (image.getDrawable() == null) return;
            ImageView enlarged = new ImageView(this);
            enlarged.setImageDrawable(image.getDrawable());
            enlarged.setAdjustViewBounds(true);
            enlarged.setContentDescription("Enlarged page " + (current[0] + 1));
            new MaterialAlertDialogBuilder(this).setTitle("Page " + (current[0] + 1))
                    .setView(enlarged).setPositiveButton("Close", null).show();
        }));
        Runnable showPage = () -> {
            int index = current[0];
            pageLabel.setText("Loading page " + (index + 1) + " of " + source.pages() + "…");
            image.setImageDrawable(null);
            worker.execute(() -> {
                Bitmap bitmap = preview(source.bytes(), index, 900, 1200);
                runOnUiThread(() -> {
                    if (isDestroyed() || !image.isAttachedToWindow() || current[0] != index) return;
                    image.setImageBitmap(bitmap);
                    pageLabel.setText("Page " + (index + 1) + " of " + source.pages()
                            + (bitmap == null ? " · Preview unavailable" : ""));
                });
            });
        };
        navigation.addView(button("Previous", false, () -> {
            if (current[0] > 0) { current[0]--; showPage.run(); }
        }), new LinearLayout.LayoutParams(0, dp(48), 1));
        navigation.addView(button("Next", false, () -> {
            if (current[0] + 1 < source.pages()) { current[0]++; showPage.run(); }
        }), new LinearLayout.LayoutParams(0, dp(48), 1));
        fields.addView(text(split ? "Enter one range per output, separated by commas."
                : rotate ? "Enter the pages to rotate." : "List pages in the new order. Omit pages to remove them.", 14, INK));
        EditText range = toolInput(fields, "Page numbers or ranges",
                source.pages() == 1 ? "1" : split ? "1,2-" + source.pages() : "1-" + source.pages());
        fields.addView(button("Add previewed page", false, () -> {
            String value = range.getText().toString().trim();
            range.setText(value.isEmpty() ? String.valueOf(current[0] + 1) : value + "," + (current[0] + 1));
        }));
        android.widget.CheckBox separate = new com.google.android.material.checkbox.MaterialCheckBox(this);
        separate.setText("Save separate PDFs in a ZIP");
        separate.setChecked(true);
        if (split) fields.addView(separate);
        android.widget.Spinner angle = new android.widget.Spinner(this);
        if (rotate) {
            android.widget.ArrayAdapter<String> options = new android.widget.ArrayAdapter<>(this,
                    android.R.layout.simple_spinner_dropdown_item, new String[]{"90° clockwise", "180°", "90° counterclockwise"});
            angle.setAdapter(options);
            fields.addView(angle);
        }
        AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setTitle(tool + " PDF").setView(scroll)
                .setNegativeButton("Cancel", null).setPositiveButton("Export", null).create();
        dialog.show();
        showPage.run();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            try {
                List<List<Integer>> groups = PdfPages.ranges(range.getText().toString(), source.pages());
                List<Integer> selected = new ArrayList<>();
                for (List<Integer> group : groups) selected.addAll(group);
                boolean zip = split && separate.isChecked();
                if (!zip && !rotate && new java.util.HashSet<>(selected).size() != selected.size()) {
                    range.setError("List each page only once.");
                    return;
                }
                int degrees = 90 * (angle.getSelectedItemPosition() + 1);
                dialog.dismiss();
                exportPages(tool, source, groups, selected, zip, degrees);
            } catch (IllegalArgumentException exception) {
                range.setError("Use page numbers from 1 to " + source.pages() + ", for example 1,3-5.");
            }
        });
    }

    private void exportPages(String tool, Source source, List<List<Integer>> groups,
                             List<Integer> selected, boolean zip, int degrees) {
        discardOutput();
        startWork(tool.equals("Rotate") ? "Rotating pages…" : "Preparing pages…", true);
        worker.execute(() -> {
            File output = null;
            try {
                output = File.createTempFile("pages-", zip ? ".zip" : ".pdf", getCacheDir());
                if (zip) {
                    PdfPages.split(source.bytes(), groups, output, () -> canceled);
                } else if (tool.equals("Rotate")) {
                    List<Integer> order = new ArrayList<>();
                    for (int i = 0; i < source.pages(); i++) order.add(i);
                    PdfPages.write(source.bytes(), order, new java.util.HashSet<>(selected), degrees, output);
                } else {
                    PdfPages.write(source.bytes(), selected, java.util.Collections.emptySet(), 0, output);
                }
                File verified = output;
                runOnUiThread(() -> offerOutput(verified, tool.toLowerCase(java.util.Locale.ROOT)
                        + (zip ? ".zip" : ".pdf")));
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
                            for (Source file : sources) inputs.add(new PdfBatch.Input(file.name(), file.bytes()));
                            if (index < 2) {
                                var preset = PdfCompression.Preset.values()[index];
                                startBatch(inputs, (bytes, output) ->
                                        PdfCompression.write(bytes, preset, output, () -> canceled, page -> {}) >= 0);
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
            if (watermark && (label.isEmpty() || label.length() > 120 || !PdfMarks.supportsText(label))) {
                value.setError("Enter 1–120 supported characters.");
                return;
            }
            dialog.dismiss();
            startBatch(inputs, (bytes, output) -> {
                int count = PdfInput.pageCount(bytes);
                List<Integer> pages = new ArrayList<>();
                for (int page = 0; page < count; page++) pages.add(page);
                PdfMarks.write(bytes, pages, watermark ? label : null, start,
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
        if (fresh) {
            PdfBatch.delete(batchResults);
            batchResults = new ArrayList<>();
            reopenBatchResults = null;
        }
        startWork("Processing batch on this device…", true);
        progress.setIndeterminate(false);
        progress.setMax(indices.size());
        progress.setProgress(0);
        worker.execute(() -> {
            try {
                var results = PdfBatch.process(inputs, indices, operation, getCacheDir(), () -> canceled,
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
        new MaterialAlertDialogBuilder(this).setTitle("Images to PDF").setView(fields)
                .setNegativeButton("Cancel", null).setPositiveButton("Create PDF", (dialog, button) -> {
                    var size = paper.getSelectedItemPosition() == 0
                            ? com.tom_roush.pdfbox.pdmodel.common.PDRectangle.A4
                            : com.tom_roush.pdfbox.pdmodel.common.PDRectangle.LETTER;
                    boolean landscape = orientation.getSelectedItemPosition() == 1;
                    int inset = margin.getSelectedItemPosition() == 0 ? 24 : 0;
                    List<byte[]> images = new ArrayList<>();
                    for (Source source : sources) images.add(source.bytes());
                    runExport("images.pdf", images.size(), (output, report) ->
                            PdfImages.toPdf(images, size, landscape, inset, output, () -> canceled, report));
                }).show();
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
        if (tool.equals("Crop PDF")) { chooseVisualCrop(); return; }
        Source source = sources.get(0);
        boolean crop = tool.equals("Crop PDF");
        boolean remove = tool.equals("Remove pages");
        LinearLayout fields = toolFields();
        EditText range = toolInput(fields, "Pages (for example 1,3-5)", crop ? "1-" + source.pages() : "");
        EditText margin = crop ? toolInput(fields, "Trim each edge (points)", "18") : null;
        if (crop) fields.addView(text("Cropping hides content outside the new page boundary.", 13, MUTED));
        var dialog = new MaterialAlertDialogBuilder(this).setTitle(tool).setView(fields)
                .setNegativeButton("Cancel", null).setPositiveButton("Export", null).create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            java.util.LinkedHashSet<Integer> selected = new java.util.LinkedHashSet<>();
            try {
                for (var group : PdfPages.ranges(range.getText().toString(), source.pages())) selected.addAll(group);
            } catch (IllegalArgumentException exception) {
                range.setError("Use pages 1 to " + source.pages() + ".");
                return;
            }
            List<Integer> pages = new ArrayList<>(selected);
            if (remove) {
                pages.clear();
                for (int i = 0; i < source.pages(); i++) if (!selected.contains(i)) pages.add(i);
                if (pages.isEmpty()) {
                    range.setError("Keep at least one page.");
                    return;
                }
            }
            if (crop) {
                float points;
                try {
                    points = Float.parseFloat(margin.getText().toString().trim());
                    if (!Float.isFinite(points) || points <= 0) throw new NumberFormatException();
                } catch (NumberFormatException exception) {
                    margin.setError("Enter a positive margin.");
                    return;
                }
                dialog.dismiss();
                runExport("cropped.pdf", pages.size(), (output, report) ->
                        PdfEdits.crop(source.bytes(), pages, points, output, () -> canceled, report));
            } else {
                dialog.dismiss();
                runExport(remove ? "remaining-pages.pdf" : "extracted-pages.pdf", 1, (output, report) ->
                        PdfPages.write(source.bytes(), pages, java.util.Collections.emptySet(), 0, output));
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
        fields.addView(text("The same relative selection is applied to each chosen page. Browse pages to check it first. Original PDF quality is preserved.", 12, MUTED));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(fields);
        AlertDialog dialog = new MaterialAlertDialogBuilder(this).setTitle("Crop PDF")
                .setView(scroll).setNegativeButton("Cancel", null).setPositiveButton("Export crop", null).create();
        Runnable load = () -> {
            ready[0] = false;
            int requested = ++generation[0], index = page[0];
            pageLabel.setText("Loading page " + (index + 1) + "…");
            selection.setEnabled(false);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
            worker.execute(() -> {
                Bitmap bitmap = preview(source.bytes(), index, 1200, 1600);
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
            dialog.dismiss();
            runExport("cropped.pdf", pages.size(), (output, report) ->
                    PdfEdits.cropSelection(source.bytes(), pages, bounds, output, () -> canceled, report));
        });
        load.run();
    }

    private void chooseForm() {
        Source source = sources.get(0);
        startWork("Reading form fields…", true);
        worker.execute(() -> {
            try {
                List<PdfEdits.Field> fields = PdfEdits.fields(source.bytes());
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
                    runExport("filled-form.pdf", 1, (output, report) -> PdfEdits.fill(source.bytes(), field, value, output));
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
        EditText value = jpg ? null : toolInput(fields, textMark ? "Text" : "Starting number", textMark ? "" : "1");
        EditText size = addText ? toolInput(fields, "Font size (points)", "16") : null;
        android.widget.Spinner position = jpg ? null : toolChoice(fields, "Position",
                "Bottom center", "Bottom left", "Bottom right", "Center", "Top left", "Top center", "Top right");
        android.widget.Spinner opacity = watermark ? toolChoice(fields, "Opacity", "25%", "50%", "75%", "100%") : null;
        AlertDialog dialog = new MaterialAlertDialogBuilder(this).setTitle(tool).setView(scroll)
                .setNegativeButton("Cancel", null).setPositiveButton("Export", null).create();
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
                dialog.dismiss();
                String name = pages.size() == 1 ? "page-" + (pages.get(0) + 1) + ".jpg" : "pages.zip";
                runExport(name, pages.size(), (output, report) ->
                        PdfImages.toJpg(source.bytes(), pages, output, () -> canceled, report));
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
            if (textMark && (label.isEmpty() || label.length() > 120 || !PdfMarks.supportsText(label))) {
                value.setError("Enter 1–120 supported characters, such as Confidential.");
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
            dialog.dismiss();
            if (textMark) {
                adjustTextPlacement(source, pages, label, placement, exportSize, alpha, watermark);
                return;
            }
            previewMarkedExport(watermark ? "watermarked.pdf" : addText ? "edited.pdf" : "numbered.pdf", pages.get(0), (output, report) ->
                    PdfMarks.write(source.bytes(), pages, textMark ? label : null, start, placement, alpha, exportSize,
                            output, () -> canceled, report));
        });
    }

    private interface ExportJob {
        void write(File output, java.util.function.IntConsumer progress) throws IOException;
    }

    private void adjustTextPlacement(Source source, List<Integer> pages, String label,
                                     PdfMarks.Position position, float initialSize, float initialAlpha, boolean watermark) {
        LinearLayout fields = toolFields();
        fields.addView(text("Touch or drag on the PDF to position the text. Adjust size below; review each selected page before saving.", 13, MUTED));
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
        java.util.concurrent.atomic.AtomicInteger generation = new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.atomic.AtomicBoolean closed = new java.util.concurrent.atomic.AtomicBoolean();
        Runnable[] refresh = {null};
        TextView status = text("Preparing preview…", 14, INK);
        fields.addView(status);
        MarkPlacementView previewView = new MarkPlacementView(this, (x,y) -> { settings[0]=x; settings[1]=y; refresh[0].run(); });
        previewView.setAnchor(settings[0],settings[1]);
        fields.addView(previewView, new LinearLayout.LayoutParams(-1,
                Math.min(dp(360), getResources().getDisplayMetrics().heightPixels/3)));
        ScrollView scroll = new ScrollView(this); scroll.addView(fields);
        AlertDialog dialog = new MaterialAlertDialogBuilder(this).setTitle(watermark ? "Adjust watermark" : "Adjust text")
                .setView(scroll).setNegativeButton("Cancel", null).setPositiveButton("Save copy", null).create();
        refresh[0] = () -> {
            int request = generation.incrementAndGet(), page=pages.get(current[0]);
            float x=settings[0],y=settings[1],size=settings[2],alpha=settings[3];
            previewView.setEnabled(false);
            status.setText("Updating page " + (page+1) + "…");
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
            worker.execute(() -> {
                if (closed.get() || generation.get()!=request) return;
                Bitmap bitmap=null; File temporary=null;
                try {
                    temporary=File.createTempFile("mark-preview-", ".pdf",getCacheDir());
                    PdfMarks.writeAt(source.bytes(), List.of(page), label, x,y,size,alpha,temporary,
                            () -> closed.get() || generation.get()!=request, ignored -> {});
                    if (!closed.get() && generation.get()==request)
                        bitmap=preview(Files.readAllBytes(temporary.toPath()),page,1200,1600);
                } catch (IOException | RuntimeException ignored) {
                } finally { if (temporary!=null) temporary.delete(); }
                Bitmap result=bitmap;
                runOnUiThread(() -> {
                    if (closed.get() || isDestroyed() || generation.get()!=request) { if(result!=null)result.recycle(); return; }
                    previewView.setPage(result);
                    previewView.setAnchor(x,y);
                    previewView.setEnabled(result!=null);
                    status.setText(result==null ? "Preview unavailable. Try a readable, unsigned PDF." :
                            "Page " + (page+1) + " · " + Math.round(size) + " pt · " + Math.round(alpha*100) + "% opacity");
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(result!=null);
                });
            });
        };
        LinearLayout navigation = new LinearLayout(this);
        navigation.addView(button("Previous",false, () -> { if(current[0]>0){current[0]--;refresh[0].run();} }),new LinearLayout.LayoutParams(0,-2,1));
        navigation.addView(button("Next",false, () -> { if(current[0]<pages.size()-1){current[0]++;refresh[0].run();} }),new LinearLayout.LayoutParams(0,-2,1));
        fields.addView(navigation);
        TextView sizeLabel = text("Text size · " + Math.round(initialSize) + " pt",14,INK);
        fields.addView(sizeLabel);
        android.widget.SeekBar sizeControl=new android.widget.SeekBar(this);
        sizeControl.setContentDescription("Text size"); sizeControl.setMax(114); sizeControl.setProgress(Math.round(initialSize)-6);
        fields.addView(sizeControl,new LinearLayout.LayoutParams(-1,dp(48)));
        sizeControl.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(android.widget.SeekBar bar,int value,boolean user){settings[2]=value+6;sizeLabel.setText("Text size · "+(value+6)+" pt");if(user)dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);}
            public void onStartTrackingTouch(android.widget.SeekBar bar){generation.incrementAndGet(); dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);}
            public void onStopTrackingTouch(android.widget.SeekBar bar){refresh[0].run();}
        });
        if(watermark){
            TextView opacityLabel=text("Opacity · "+Math.round(initialAlpha*100)+"%",14,INK); fields.addView(opacityLabel);
            android.widget.SeekBar alphaControl=new android.widget.SeekBar(this);
            alphaControl.setContentDescription("Watermark opacity");alphaControl.setMax(95);alphaControl.setProgress(Math.round(initialAlpha*100)-5);
            fields.addView(alphaControl,new LinearLayout.LayoutParams(-1,dp(48)));
            alphaControl.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener(){
                public void onProgressChanged(android.widget.SeekBar bar,int value,boolean user){settings[3]=(value+5)/100f;opacityLabel.setText("Opacity · "+(value+5)+"%");if(user)dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);}
                public void onStartTrackingTouch(android.widget.SeekBar bar){generation.incrementAndGet(); dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);}
                public void onStopTrackingTouch(android.widget.SeekBar bar){refresh[0].run();}
            });
        }
        fields.addView(button("Reset position",false, () -> { settings[0]=initialX;settings[1]=initialY;refresh[0].run(); }));
        fields.addView(text("Placement is shared across selected pages. Text is automatically fitted to each page. Originals are kept.",12,MUTED));
        dialog.setOnDismissListener(ignored -> {closed.set(true);generation.incrementAndGet();previewView.release();});
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            float x=settings[0],y=settings[1],size=settings[2],alpha=settings[3];
            dialog.dismiss();
            runExport(watermark ? "watermarked.pdf" : "edited.pdf",pages.size(),(output,report) ->
                    PdfMarks.writeAt(source.bytes(),pages,label,x,y,size,alpha,output,() -> canceled,report));
        });
        refresh[0].run();
    }

    private void previewMarkedExport(String name, int page, ExportJob job) {
        discardOutput();
        startWork("Preparing placement preview…", true);
        worker.execute(() -> {
            File output = null;
            try {
                output = File.createTempFile("placement-", ".pdf", getCacheDir());
                job.write(output, ignored -> {});
                if (canceled) { output.delete(); runOnUiThread(() -> finishWork("Canceled.")); return; }
                Bitmap bitmap = preview(Files.readAllBytes(output.toPath()), page, 1200, 1600);
                File result = output;
                runOnUiThread(() -> {
                    if (isDestroyed() || canceled) { result.delete(); if (bitmap != null) bitmap.recycle(); finishWork("Canceled."); return; }
                    finishWork("Review placement before saving.");
                    if (bitmap == null) { result.delete(); finishWork("Preview unavailable. Try another PDF."); return; }
                    ImageView image = new ImageView(this);
                    image.setImageBitmap(bitmap);
                    image.setAdjustViewBounds(true);
                    image.setScaleType(ImageView.ScaleType.FIT_CENTER);
                    image.setContentDescription("PDF placement preview, page " + (page + 1));
                    boolean[] accepted = {false};
                    AlertDialog review = new MaterialAlertDialogBuilder(this).setTitle("Review · Page " + (page + 1))
                            .setView(image).setNegativeButton("Cancel", null)
                            .setPositiveButton("Save copy", (dialog, which) -> { accepted[0]=true; offerOutput(result,name); }).create();
                    review.setOnDismissListener(ignored -> { image.setImageDrawable(null); bitmap.recycle(); if (!accepted[0]) result.delete(); });
                    review.show();
                });
            } catch (IOException | RuntimeException exception) {
                if (output != null) output.delete();
                runOnUiThread(() -> finishWork(canceled ? "Canceled." : "Could not prepare preview. Your original is intact."));
            }
        });
    }

    private void runExport(String name, int count, ExportJob job) {
        discardOutput();
        startWork("Preparing export on this device…", true);
        progress.setIndeterminate(false);
        progress.setMax(count);
        progress.setProgress(0);
        worker.execute(() -> {
            File output = null;
            try {
                output = File.createTempFile("export-", ".tmp", getCacheDir());
                job.write(output, completed -> runOnUiThread(() -> {
                    if (!isDestroyed() && !canceled) progress.setProgress(completed);
                }));
                File verified = output;
                runOnUiThread(() -> offerOutput(verified, name));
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
        discardOutput();
        startWork("Compressing images on this device…", true);
        progress.setIndeterminate(false);
        progress.setMax(source.pages());
        progress.setProgress(0);
        worker.execute(() -> {
            File output = null;
            try {
                output = File.createTempFile("compressed-", ".pdf", getCacheDir());
                int changed = PdfCompression.write(source.bytes(), preset, output, () -> canceled,
                        page -> runOnUiThread(() -> {
                            if (!isDestroyed() && !canceled) progress.setProgress(page);
                        }));
                if (changed < 0) {
                    output.delete();
                    runOnUiThread(() -> finishWork(canceled ? "Compression canceled."
                            : "This preset could not make the PDF smaller. Your original is intact."));
                    return;
                }
                byte[] result = Files.readAllBytes(output.toPath());
                Bitmap before = canceled ? null : preview(source.bytes(), changed, 1100, 1500);
                Bitmap after = canceled ? null : preview(result, changed, 1100, 1500);
                File verified = output;
                runOnUiThread(() -> showCompressionResult(source, verified, changed, before, after));
            } catch (IOException | RuntimeException exception) {
                if (output != null) output.delete();
                runOnUiThread(() -> finishWork(canceled ? "Compression canceled."
                        : "This PDF could not be compressed. If it is signed, use an unsigned copy. Your original is intact."));
            }
        });
    }

    private void showCompressionResult(Source source, File output, int page, Bitmap before, Bitmap after) {
        if (isDestroyed() || canceled) {
            output.delete();
            finishWork("Compression canceled.");
            return;
        }
        pendingOutput = output;
        pendingName = source.name().replaceFirst("(?i)\\.pdf$", "") + "-compressed.pdf";
        long saved = source.bytes().length - output.length();
        double percent = 100.0 * saved / source.bytes().length;
        String summary = String.format(java.util.Locale.getDefault(),
                "%,d → %,d bytes · %.1f%% smaller", source.bytes().length, output.length(), percent);
        finishWork(summary);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(20), dp(8), dp(20), dp(8));
        panel.addView(text(summary, 14, INK));
        if (before != null && after != null) {
            TextView label = text("Compressed · Page " + (page + 1), 14, INK);
            panel.addView(label);
            ImageView image = new ImageView(this);
            image.setImageBitmap(after);
            image.setContentDescription(label.getText());
            panel.addView(image, new LinearLayout.LayoutParams(-1, dp(280)));
            boolean[] original = {false};
            panel.addView(button("Switch original / compressed", false, () -> {
                original[0] = !original[0];
                image.setImageBitmap(original[0] ? before : after);
                label.setText((original[0] ? "Original" : "Compressed") + " · Page " + (page + 1));
                image.setContentDescription(label.getText());
            }));
        } else {
            panel.addView(text("Page preview unavailable.", 14, MUTED));
        }
        ScrollView scroll = new ScrollView(this);
        scroll.addView(panel);
        new MaterialAlertDialogBuilder(this).setTitle("Compression result").setView(scroll)
                .setNegativeButton("Keep for later", null)
                .setPositiveButton("Save PDF", (dialog, button) -> openSavePicker()).show();
    }

    private void offerOutput(File output, String name) {
        if (isDestroyed() || canceled) {
            output.delete();
            finishWork("Processing canceled. Your selected PDFs are still available.");
            return;
        }
        pendingOutput = output;
        pendingName = name;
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
        discardOutput();
        List<Source> ordered = new ArrayList<>(sources);
        startWork("Merging " + ordered.size() + " PDFs on this device…", true);
        worker.execute(() -> {
            File output = null;
            try {
                output = File.createTempFile("merged-", ".pdf", getCacheDir());
                List<byte[]> documents = new ArrayList<>();
                for (Source source : ordered) documents.add(source.bytes());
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

    private void discardOutput() {
        if (pendingOutput != null) pendingOutput.delete();
        pendingOutput = null;
        pendingName = null;
    }

    private void openSavePicker() {
        startWork("Choose where to save the result…", false);
        Intent save = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        save.addCategory(Intent.CATEGORY_OPENABLE);
        save.setType(pendingName.endsWith(".docx") ? "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
                : pendingName.endsWith(".xlsx") ? "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                : pendingName.endsWith(".zip") ? "application/zip"
                : pendingName.endsWith(".jpg") ? "image/jpeg"
                : pendingName.endsWith(".txt") ? "text/plain" : "application/pdf");
        save.putExtra(Intent.EXTRA_TITLE, pendingName);
        try {
            startActivityForResult(save, SAVE);
        } catch (RuntimeException exception) {
            finishWork("The save picker could not open. Try saving again.");
        }
    }

    private void saveFile(File output, Uri destination) {
        status.setText("Saving the result…");
        worker.execute(() -> {
            boolean saved = false;
            try (OutputStream target = getContentResolver().openOutputStream(destination, "wt")) {
                if (target == null) throw new IOException("Provider returned no output");
                Files.copy(output.toPath(), target);
                target.flush();
                saved = true;
            } catch (IOException | RuntimeException exception) {
                saved = false;
            }
            boolean success = saved;
            runOnUiThread(() -> {
                if (success) discardOutput();
                finishWork(success ? "Result saved. Your originals are intact."
                        : "Saving failed. The destination may contain a partial file. Tap Save result to choose another location.");
            });
        });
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
        status.setText(message);
        render();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (ReaderSession.load(this) != null) {
            startActivity(new Intent(this, ReaderActivity.class)
                    .putExtra("resume_session", true).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
        }
    }

    @Override
    protected void onDestroy() {
        canceled = true;
        if (pendingOutput != null) {
            File output = pendingOutput;
            worker.execute(output::delete);
        }
        List<PdfBatch.Entry> cached = new ArrayList<>(batchResults);
        worker.execute(() -> PdfBatch.delete(cached));
        worker.shutdown();
        super.onDestroy();
    }
}

