package com.patram.pdf;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.GestureDetector;
import android.view.View;
import android.view.WindowInsets;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.text.PDFTextStripper;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class ReaderActivity extends androidx.activity.ComponentActivity {
    private static final int OPEN = 1, SAVE = 2;
    private static final long MAX_BYTES = 100L * 1024 * 1024;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private volatile boolean closed;
    private PdfRenderer renderer;
    private File document;
    private int page, pageCount;
    private volatile int generation;
    private String name = "document.pdf";
    private String lastQuery = "";
    private boolean dark, fullscreen, ready, searching;
    private LinearLayout root, toolbar, navigation;
    private TextView title, indicator, status;
    private MaterialButton previous, next, menu;
    private SeekBar seek;
    private PageView image;
    private Bundle pendingViewport;
    private final android.util.LruCache<Integer, Bitmap> pages = new android.util.LruCache<>(32 * 1024 * 1024) {
        @Override protected int sizeOf(Integer key, Bitmap value) { return value.getAllocationByteCount(); }
    };
    private final java.util.Set<Integer> pendingPages = new java.util.HashSet<>();
    private final java.util.Set<Integer> failedPages = new java.util.HashSet<>();

    @Override protected void onCreate(Bundle state) {
        if (state == null && getIntent().getBooleanExtra("resume_session", false)) {
            state = ReaderSession.load(this);
        }
        dark = state != null ? state.getBoolean("dark")
                : getIntent().getBooleanExtra("dark", getPreferences(MODE_PRIVATE).getBoolean("dark",
                        getSharedPreferences("MergeActivity", MODE_PRIVATE).getBoolean("dark", false)));
        setTheme(dark ? R.style.PatramDarkTheme : R.style.PatramTheme);
        super.onCreate(state);
        getOnBackPressedDispatcher().addCallback(this, new androidx.activity.OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() {
                if (fullscreen) setFullscreen(false);
                else finish();
            }
        });
        PDFBoxResourceLoader.init(getApplicationContext());
        if (state != null) {
            page = state.getInt("page");
            fullscreen = state.getBoolean("fullscreen");
            name = state.getString("name", name);
            pendingViewport = new Bundle(state);
        }
        buildScreen();
        String saved = state == null ? null : state.getString("file");
        File directory = new File(getFilesDir(), "reader");
        if (!directory.isDirectory() && !directory.mkdirs()) { fail("Could not prepare the reader."); return; }
        // Accept older cache checkpoints as well as the durable reader directory.
        File restored = saved == null ? null : new File(saved);
        if (ReaderSession.readableFile(this, restored)) {
            document = restored;
            openRenderer();
            return;
        }
        Uri uri = getIntent().getData();
        if (uri == null) pickDocument();
        else importDocument(uri, getIntent().getStringExtra("display_name"));
    }

    private void buildScreen() {
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                var safe = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                root.setPadding(safe.left, safe.top, safe.right, safe.bottom);
            } else {
                root.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                        insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            }
            return insets;
        });
        toolbar = new LinearLayout(this);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        toolbar.setPadding(dp(8), dp(5), dp(8), dp(5));
        toolbar.addView(button("‹", "Back", this::finish), new LinearLayout.LayoutParams(dp(48), dp(52)));
        title = new TextView(this);
        title.setTextSize(16);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        title.setPadding(dp(10), 0, dp(10), 0);
        title.setSingleLine();
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        toolbar.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        menu = button("⋮", "Reader menu", this::showMenu);
        toolbar.addView(menu, new LinearLayout.LayoutParams(dp(48), dp(52)));
        root.addView(toolbar);
        image = new PageView();
        android.widget.FrameLayout readingArea = new android.widget.FrameLayout(this);
        readingArea.addView(image, new android.widget.FrameLayout.LayoutParams(-1, -1));
        root.addView(readingArea, new LinearLayout.LayoutParams(-1, 0, 1));
        status = new TextView(this);
        status.setTextSize(13);
        status.setPadding(dp(16), dp(8), dp(16), dp(8));
        status.setGravity(Gravity.CENTER);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        status.setText("Opening PDF…");
        readingArea.addView(status, new android.widget.FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        navigation = new LinearLayout(this);
        navigation.setPadding(dp(8), dp(6), dp(8), dp(6));
        navigation.setGravity(Gravity.CENTER_VERTICAL);
        previous = button("‹", "Previous page", () -> go(page - 1));
        navigation.addView(previous, new LinearLayout.LayoutParams(dp(48), dp(52)));
        indicator = new TextView(this);
        indicator.setTextSize(13);
        indicator.setPadding(dp(4), 0, dp(4), 0);
        indicator.setGravity(Gravity.CENTER);
        indicator.setMinHeight(dp(48));
        indicator.setOnClickListener(view -> jump());
        navigation.addView(indicator, new LinearLayout.LayoutParams(-2, -2));
        seek = new SeekBar(this);
        seek.setContentDescription("Page position");
        navigation.addView(seek, new LinearLayout.LayoutParams(0, dp(48), 1));
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int value, boolean user) {
                if (user) indicator.setText((value + 1) + " / " + pageCount);
            }
            @Override public void onStartTrackingTouch(SeekBar bar) { }
            @Override public void onStopTrackingTouch(SeekBar bar) { go(bar.getProgress()); }
        });
        next = button("›", "Next page", () -> go(page + 1));
        navigation.addView(next, new LinearLayout.LayoutParams(dp(48), dp(52)));
        root.addView(navigation);
        setContentView(root);
        colors();
        controls();
        setFullscreen(fullscreen);
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (!intent.getBooleanExtra("resume_session", false)) return;
        Bundle active = ReaderSession.load(this);
        if (active != null && (document == null
                || !document.getAbsolutePath().equals(active.getString("file")))) {
            // Reordering an older reader must resume the latest document.
            startActivity(new Intent(this, ReaderActivity.class).putExtra("resume_session", true));
            finish();
        }
    }

    private MaterialButton button(String text, String description, Runnable action) {
        MaterialButton button = new MaterialButton(this);
        button.setText(text);
        button.setTextSize(22);
        button.setPadding(0, 0, 0, 0);
        button.setInsetTop(0);
        button.setInsetBottom(0);
        button.setBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.TRANSPARENT));
        button.setContentDescription(description);
        button.setTooltipText(description);
        button.setOnClickListener(view -> action.run());
        return button;
    }

    private void colors() {
        setTheme(dark ? R.style.PatramDarkTheme : R.style.PatramTheme);
        int ink = dark ? 0xffedfaf3 : 0xff102a24;
        root.setBackgroundColor(dark ? Color.BLACK : 0xfff3f6f3);
        title.setTextColor(ink);
        indicator.setTextColor(ink);
        indicator.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        var tint = android.content.res.ColorStateList.valueOf(dark ? 0xff97e5c1 : 0xff12634f);
        seek.setProgressTintList(tint);
        seek.setThumbTintList(tint);
        status.setTextColor(dark ? 0xff97e5c1 : 0xff12634f);
        for (MaterialButton button : new MaterialButton[]{previous, next, menu, (MaterialButton) toolbar.getChildAt(0)}) {
            button.setTextColor(tint);
            button.setCornerRadius(dp(24));
            button.setBackgroundTintList(android.content.res.ColorStateList.valueOf(
                    dark ? 0xff132c24 : 0xffdeefe6));
        }
        image.setBackgroundColor(dark ? Color.BLACK : 0xffdae4df);
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            getWindow().getInsetsController().setSystemBarsAppearance(dark ? 0 :
                    android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                            | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
                    android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                            | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
        }
    }

    private void controls() {
        title.setText(name);
        previous.setEnabled(ready && page > 0);
        next.setEnabled(ready && page + 1 < pageCount);
        seek.setEnabled(ready);
        indicator.setEnabled(ready);
        indicator.setText(ready ? (page + 1) + " / " + pageCount : "—");
        indicator.setContentDescription(ready ? "Page " + (page + 1) + " of " + pageCount + ". Go to page" : "No PDF open");
        seek.setMax(Math.max(0, pageCount - 1));
        seek.setProgress(page);
        image.setContentDescription(ready ? "PDF page " + (page + 1) + ". Swipe vertically to scroll. Pinch or double tap to zoom."
                : "PDF document area");
    }

    private void importDocument(Uri uri, String suppliedName) {
        ready = false;
        page = 0;
        generation++;
        clearPages();
        controls();
        status.setVisibility(View.VISIBLE);
        status.setText("Opening PDF…");
        worker.execute(() -> {
            File copied = null;
            try {
                File directory = new File(getFilesDir(), "reader");
                Bundle active = ReaderSession.load(this);
                String activePath = active == null ? null : active.getString("file");
                File[] oldFiles = directory.listFiles();
                if (oldFiles != null) for (File old : oldFiles) {
                    if (!old.equals(document) && !old.getAbsolutePath().equals(activePath)
                            && old.lastModified() < System.currentTimeMillis() - 2L * 24 * 60 * 60 * 1000) old.delete();
                }
                String scheme = uri.getScheme();
                if (!"content".equals(scheme) && !"file".equals(scheme)) throw new IOException();
                if ("file".equals(scheme)) {
                    File requested = new File(uri.getPath()).getCanonicalFile();
                    File external = android.os.Environment.getExternalStorageDirectory().getCanonicalFile();
                    if (!requested.getPath().startsWith(external.getPath() + File.separator)) throw new IOException();
                }
                String displayName = suppliedName;
                if (displayName == null && "content".equals(scheme)) {
                    try (var cursor = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                        if (cursor != null && cursor.moveToFirst()) displayName = cursor.getString(0);
                    }
                }
                if (displayName == null || displayName.isBlank()) displayName = "document.pdf";
                copied = File.createTempFile("read-", ".pdf", directory);
                try (InputStream input = getContentResolver().openInputStream(uri);
                     OutputStream output = new java.io.FileOutputStream(copied)) {
                    if (input == null) throw new IOException();
                    byte[] buffer = new byte[32768];
                    long total = 0;
                    int count;
                    while ((count = input.read(buffer)) != -1) {
                        if (closed) throw new IOException();
                        total += count;
                        if (total > MAX_BYTES) throw new PdfInput.SizeLimitExceeded();
                        output.write(buffer, 0, count);
                    }
                }
                closeRenderer();
                document = copied;
                String resolvedName = displayName;
                runOnUiThread(() -> { if (!closed) { name = resolvedName; title.setText(name); } });
                openRendererOnWorker();
            } catch (IOException | RuntimeException failure) {
                if (copied != null) copied.delete();
                fail(failure instanceof PdfInput.SizeLimitExceeded ? "This reader supports PDFs up to 100 MB."
                        : "Could not open this PDF. It may be damaged, password-protected, or unavailable.");
            }
        });
    }

    private void openRenderer() { worker.execute(this::openRendererOnWorker); }

    private void openRendererOnWorker() {
        ParcelFileDescriptor descriptor = null;
        try {
            descriptor = ParcelFileDescriptor.open(document, ParcelFileDescriptor.MODE_READ_ONLY);
            renderer = new PdfRenderer(descriptor);
            descriptor = null; // PdfRenderer owns the descriptor after successful construction.
            int count = renderer.getPageCount();
            double[] ratios = new double[count];
            for (int i = 0; i < count && !closed; i++) {
                try (PdfRenderer.Page source = renderer.openPage(i)) {
                    ratios[i] = (double) source.getHeight() / source.getWidth();
                }
            }
            if (count == 0) throw new IOException();
            runOnUiThread(() -> {
                if (closed) return;
                pageCount = count;
                ready = true;
                page = Math.max(0, Math.min(page, count - 1));
                image.setPages(ratios);
                controls();
                Bundle viewport = pendingViewport;
                pendingViewport = null;
                int savedPage = page;
                image.post(() -> {
                    if (closed) return;
                    if (viewport != null) image.restore(viewport);
                    else image.jump(savedPage);
                    persistSession();
                });
            });
        } catch (IOException | RuntimeException failure) {
            closeRenderer();
            fail("Could not open this PDF. Password-protected files must be unlocked first.");
        } finally {
            if (descriptor != null) try { descriptor.close(); } catch (IOException ignored) { }
        }
    }

    private void go(int target) {
        if (!ready || target < 0 || target >= pageCount) return;
        page = target;
        image.jump(target);
        controls();
    }

    private void clearPages() {
        generation++;
        pendingPages.clear();
        failedPages.clear();
        pages.evictAll();
        image.invalidate();
    }

    private void renderPage() {
        if (!ready || closed || image.getWidth() == 0) return;
        int request = generation;
        int width = Math.max(1, Math.min(3072, Math.round(image.paperWidth() * image.zoom)));
        for (int index : image.visiblePages()) {
            if (pages.get(index) != null || pendingPages.contains(index) || failedPages.contains(index)) continue;
            pendingPages.add(index);
            worker.execute(() -> {
                Bitmap rendered = null;
                try {
                    if (closed || renderer == null || request != generation) return;
                    try (PdfRenderer.Page source = renderer.openPage(index)) {
                        double scale = Math.min((double) width / source.getWidth(), 4096.0 / source.getHeight());
                        scale = Math.min(scale, Math.sqrt(4_000_000.0 / source.getWidth() / source.getHeight()));
                        int w = Math.max(1, (int) Math.floor(source.getWidth() * scale));
                        int h = Math.max(1, (int) Math.floor(source.getHeight() * scale));
                        rendered = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                        rendered.eraseColor(Color.WHITE);
                        source.render(rendered, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                    }
                } catch (RuntimeException | OutOfMemoryError failure) {
                    if (rendered != null) rendered.recycle();
                    rendered = null;
                }
                Bitmap result = rendered;
                runOnUiThread(() -> {
                    if (closed || request != generation) { if (result != null) result.recycle(); return; }
                    pendingPages.remove(index);
                    if (result == null) {
                        failedPages.add(index);
                        status.setText("Could not render page " + (index + 1) + ".");
                        status.setVisibility(View.VISIBLE);
                    } else {
                        pages.put(index, result);
                        status.setVisibility(View.GONE);
                    }
                    image.invalidate();
                });
            });
        }
    }
    private void showMenu() {
        PopupMenu popup = new PopupMenu(this, menu);
        String[] labels = {"Open PDF", "Find text", "Go to page", "Fit page", "Full screen",
                dark ? "Light theme" : "AMOLED dark theme", "Share PDF", "Save a copy", "Print", "Document info"};
        for (int i = 0; i < labels.length; i++) popup.getMenu().add(0, i, i, labels[i]).setEnabled(
                i == 0 || i == 4 || i == 5 || ready);
        popup.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 0: pickDocument(); break;
                case 1: find(); break;
                case 2: jump(); break;
                case 3: image.reset(); renderPage(); break;
                case 4: setFullscreen(!fullscreen); break;
                case 5:
                    dark = !dark;
                    getPreferences(MODE_PRIVATE).edit().putBoolean("dark", dark).apply();
                    colors();
                    break;
                case 6: share(); break;
                case 7: saveCopy(); break;
                case 8: print(); break;
                case 9: new MaterialAlertDialogBuilder(this).setTitle("Document info")
                        .setMessage(name + "\n" + pageCount + " pages\n"
                                + String.format(Locale.getDefault(), "%.2f MB", document.length() / 1048576.0))
                        .setPositiveButton("Close", null).show(); break;
                default: return false;
            }
            return true;
        });
        popup.show();
    }

    private void jump() {
        if (!ready) return;
        EditText input = new EditText(this);
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        input.setText(Integer.toString(page + 1));
        input.selectAll();
        var dialog = new MaterialAlertDialogBuilder(this).setTitle("Go to page · 1–" + pageCount)
                .setView(input).setNegativeButton("Cancel", null).setPositiveButton("Go", null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(-1).setOnClickListener(view -> {
            try {
                int target = Integer.parseInt(input.getText().toString().trim()) - 1;
                if (target < 0 || target >= pageCount) throw new NumberFormatException();
                go(target);
                dialog.dismiss();
            } catch (NumberFormatException failure) { input.setError("Enter a page in this PDF."); }
        }));
        dialog.show();
    }

    private void find() {
        if (searching) { toast("Search is still running."); return; }
        EditText input = new EditText(this);
        input.setSingleLine();
        input.setHint("Search selectable text");
        input.setText(lastQuery);
        new MaterialAlertDialogBuilder(this).setTitle("Find in document").setView(input)
                .setNegativeButton("Cancel", null).setPositiveButton("Find", (dialog, which) -> {
                    String query = input.getText().toString().trim();
                    if (query.isEmpty()) return;
                    lastQuery = query;
                    searching = true;
                    File searchedFile = document;
                    status.setVisibility(View.VISIBLE);
                    status.setText("Searching…");
                    worker.execute(() -> {
                        List<Integer> matches = new ArrayList<>();
                        String error = null;
                        try (PDDocument pdf = PDDocument.load(searchedFile,
                                com.tom_roush.pdfbox.io.MemoryUsageSetting.setupTempFileOnly().setTempDir(getCacheDir()))) {
                            if (!pdf.getCurrentAccessPermission().canExtractContent()) throw new IOException();
                            PDFTextStripper stripper = new PDFTextStripper();
                            for (int i = 0; i < pdf.getNumberOfPages() && !closed; i++) {
                                stripper.setStartPage(i + 1);
                                stripper.setEndPage(i + 1);
                                if (stripper.getText(pdf).toLowerCase(Locale.ROOT).contains(query.toLowerCase(Locale.ROOT))) matches.add(i);
                                if (matches.size() == 200) break;
                            }
                        } catch (IOException | RuntimeException failure) { error = "Could not search this PDF."; }
                        String message = error;
                        runOnUiThread(() -> {
                            searching = false;
                            if (closed || !ready || !searchedFile.equals(document)) return;
                            status.setVisibility(View.GONE);
                            if (message != null) { toast(message); return; }
                            if (matches.isEmpty()) { toast("No matching selectable text. Scans need a text layer."); return; }
                            String[] pages = matches.stream().map(i -> "Page " + (i + 1)).toArray(String[]::new);
                            new MaterialAlertDialogBuilder(this).setTitle("Matching pages" + (matches.size() == 200 ? " · first 200" : ""))
                                    .setItems(pages, (result, index) -> go(matches.get(index)))
                                    .setNegativeButton("Close", null).show();
                        });
                    });
                }).show();
    }

    private void setFullscreen(boolean value) {
        fullscreen = value;
        toolbar.setVisibility(value ? View.GONE : View.VISIBLE);
        navigation.setVisibility(value ? View.GONE : View.VISIBLE);
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            var controller = getWindow().getInsetsController();
            controller.setSystemBarsBehavior(android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            if (value) controller.hide(WindowInsets.Type.systemBars());
            else controller.show(WindowInsets.Type.systemBars());
        } else {
            getWindow().getDecorView().setSystemUiVisibility(value ? View.SYSTEM_UI_FLAG_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY : 0);
        }
    }

    private void pickDocument() {
        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("application/pdf").addCategory(Intent.CATEGORY_OPENABLE);
        try { startActivityForResult(picker, OPEN); }
        catch (android.content.ActivityNotFoundException failure) { fail("A file picker is unavailable on this device."); }
    }

    private Uri sharedUri() {
        return androidx.core.content.FileProvider.getUriForFile(this, getPackageName() + ".files", document, name);
    }

    private void share() {
        Intent intent = new Intent(Intent.ACTION_SEND).setType("application/pdf").putExtra(Intent.EXTRA_STREAM, sharedUri());
        intent.setClipData(android.content.ClipData.newRawUri(name, sharedUri()));
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try { startActivity(Intent.createChooser(intent, "Share PDF")); }
        catch (android.content.ActivityNotFoundException failure) { toast("No app is available to share PDFs."); }
    }

    private void saveCopy() {
        try { startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/pdf")
                .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE, name), SAVE); }
        catch (android.content.ActivityNotFoundException failure) { toast("A save picker is unavailable on this device."); }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (result != RESULT_OK || data == null || data.getData() == null) {
            if (request == OPEN && !ready) status.setText("Choose a PDF from the reader menu.");
            return;
        }
        if (request == OPEN) importDocument(data.getData(), null);
        if (request == SAVE && ready) {
            Uri destination = data.getData();
            File source = document;
            worker.execute(() -> {
                try (var input = new java.io.FileInputStream(source);
                     var output = getContentResolver().openOutputStream(destination, "wt")) {
                    if (output == null) throw new IOException();
                    byte[] buffer = new byte[32768];
                    int count;
                    while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
                } catch (IOException | RuntimeException failure) {
                    runOnUiThread(() -> toast("Save failed. The destination may contain a partial copy. Try saving again."));
                    return;
                }
                runOnUiThread(() -> toast("PDF copy saved."));
            });
        }
    }

    private void print() {
        var manager = getSystemService(android.print.PrintManager.class);
        if (manager == null) { toast("Printing is unavailable."); return; }
        File source = document;
        int total = pageCount;
        manager.print(name, new android.print.PrintDocumentAdapter() {
            @Override public void onLayout(android.print.PrintAttributes old, android.print.PrintAttributes attributes,
                    android.os.CancellationSignal signal, LayoutResultCallback callback, Bundle extras) {
                if (signal.isCanceled()) callback.onLayoutCancelled();
                else callback.onLayoutFinished(new android.print.PrintDocumentInfo.Builder(name)
                        .setContentType(android.print.PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).setPageCount(total).build(), true);
            }
            @Override public void onWrite(android.print.PageRange[] ranges, ParcelFileDescriptor destination,
                    android.os.CancellationSignal signal, WriteResultCallback callback) {
                worker.execute(() -> {
                    try (PDDocument pdf = PDDocument.load(source,
                                 com.tom_roush.pdfbox.io.MemoryUsageSetting.setupTempFileOnly().setTempDir(getCacheDir()));
                         PDDocument selected = new PDDocument(
                                 com.tom_roush.pdfbox.io.MemoryUsageSetting.setupTempFileOnly().setTempDir(getCacheDir()));
                         var output = new ParcelFileDescriptor.AutoCloseOutputStream(destination)) {
                        if (!pdf.getCurrentAccessPermission().canPrint()) throw new IOException();
                        for (int i = 0; i < total; i++) {
                            if (signal.isCanceled()) { callback.onWriteCancelled(); return; }
                            for (android.print.PageRange range : ranges) {
                                if (i >= range.getStart() && i <= range.getEnd()) { selected.importPage(pdf.getPage(i)); break; }
                            }
                        }
                        selected.save(output);
                        callback.onWriteFinished(ranges);
                    } catch (IOException | RuntimeException failure) { callback.onWriteFailed("Could not print this PDF."); }
                });
            }
        }, null);
    }

    private void fail(String message) {
        runOnUiThread(() -> {
            if (closed) return;
            ready = false;
            ReaderSession.clear(this, document);
            clearPages();
            controls();
            status.setText(message);
            status.setVisibility(View.VISIBLE);
            setFullscreen(false);
        });
    }

    private void toast(String message) {
        if (!closed) Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        captureState(state);
    }

    private void captureState(Bundle state) {
        if (ready && document != null) state.putString("file", document.getAbsolutePath());
        state.putString("name", name);
        state.putInt("page", page);
        state.putBoolean("dark", dark);
        state.putBoolean("fullscreen", fullscreen);
        image.capture(state);
    }

    private void persistSession() {
        if (!ready || closed || isFinishing() || document == null) return;
        Bundle state = new Bundle();
        captureState(state);
        ReaderSession.save(this, state);
    }

    @Override protected void onResume() {
        super.onResume();
        persistSession();
    }

    @Override protected void onPause() {
        image.scroller.forceFinished(true);
        persistSession();
        super.onPause();
    }

    @Override public void finish() {
        ReaderSession.clear(this, document);
        super.finish();
    }

    private void closeRenderer() {
        if (renderer != null) { renderer.close(); renderer = null; }
    }

    @Override protected void onDestroy() {
        closed = true;
        generation++;
        clearPages();
        worker.execute(this::closeRenderer);
        worker.shutdown();
        super.onDestroy();
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    private final class PageView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final android.widget.OverScroller scroller = new android.widget.OverScroller(ReaderActivity.this);
        private final ScaleGestureDetector scale;
        private final GestureDetector gestures;
        private double[] ratios = {}, tops = {};
        private double position, totalHeight;
        private float zoom = 1, panX;
        private boolean scaling;

        PageView() {
            super(ReaderActivity.this);
            scale = new ScaleGestureDetector(ReaderActivity.this, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                @Override public boolean onScaleBegin(ScaleGestureDetector detector) {
                    scaling = true;
                    scroller.forceFinished(true);
                    return true;
                }
                @Override public boolean onScale(ScaleGestureDetector detector) {
                    changeZoom(Math.max(1, Math.min(5, zoom * detector.getScaleFactor())), detector.getFocusY());
                    return true;
                }
                @Override public void onScaleEnd(ScaleGestureDetector detector) {
                    scaling = false;
                    clearPages();
                    viewportChanged();
                }
            });
            gestures = new GestureDetector(ReaderActivity.this, new GestureDetector.SimpleOnGestureListener() {
                @Override public boolean onDown(MotionEvent event) { scroller.forceFinished(true); return true; }
                @Override public boolean onScroll(MotionEvent first, MotionEvent last, float dx, float dy) {
                    if (scaling) return true;
                    position += dy / zoom;
                    panX -= dx;
                    clamp();
                    viewportChanged();
                    return true;
                }
                @Override public boolean onDoubleTap(MotionEvent event) {
                    changeZoom(zoom > 1 ? 1 : 2.5f, event.getY());
                    clearPages();
                    viewportChanged();
                    return true;
                }
                @Override public boolean onSingleTapConfirmed(MotionEvent event) { return performClick(); }
                @Override public boolean onFling(MotionEvent first, MotionEvent last, float vx, float vy) {
                    if (scaling) return true;
                    scroller.fling(0, (int) position, 0, (int) (-vy / zoom), 0, 0, 0, (int) maxScroll());
                    postInvalidateOnAnimation();
                    return true;
                }
            });
        }

        void setPages(double[] values) {
            ratios = values;
            calculatePages();
        }

        void capture(Bundle state) {
            if (tops.length == 0) return;
            int anchor = pageAt(position);
            state.putInt("anchor_page", anchor);
            state.putFloat("anchor_offset", (float) ((position - tops[anchor])
                    / (paperWidth() * ratios[anchor] + dp(12))));
            state.putFloat("zoom", zoom);
            state.putFloat("pan_fraction", panX / paperWidth());
        }

        void restore(Bundle state) {
            if (!state.containsKey("anchor_page") || tops.length == 0) { jump(page); return; }
            int anchor = Math.max(0, Math.min(tops.length - 1, state.getInt("anchor_page")));
            float savedZoom = state.getFloat("zoom", 1);
            float offset = state.getFloat("anchor_offset", 0);
            float pan = state.getFloat("pan_fraction", 0);
            zoom = Float.isFinite(savedZoom) ? Math.max(1, Math.min(5, savedZoom)) : 1;
            position = tops[anchor] + (Float.isFinite(offset) ? offset : 0)
                    * (paperWidth() * ratios[anchor] + dp(12));
            panX = (Float.isFinite(pan) ? pan : 0) * paperWidth();
            clamp();
            viewportChanged();
        }

        float paperWidth() { return Math.max(1, getWidth() - dp(24)); }

        private void calculatePages() {
            tops = new double[ratios.length];
            totalHeight = dp(12);
            for (int i = 0; i < ratios.length; i++) {
                tops[i] = totalHeight;
                totalHeight += paperWidth() * ratios[i] + dp(12);
            }
            clamp();
        }

        void jump(int target) {
            scroller.forceFinished(true);
            zoom = 1;
            panX = 0;
            if (target < tops.length) position = tops[target] - dp(12);
            clamp();
            viewportChanged();
        }

        void reset() {
            changeZoom(1, 0);
            panX = 0;
            if (page < tops.length) position = tops[page] - dp(12);
            clamp();
            clearPages();
            viewportChanged();
        }

        private void changeZoom(float value, float focusY) {
            double focus = position + focusY / zoom;
            zoom = value;
            position = focus - focusY / zoom;
            clamp();
            invalidate();
        }

        private double maxScroll() { return Math.max(0, totalHeight - getHeight() / zoom); }

        private void clamp() {
            position = Math.max(0, Math.min(maxScroll(), position));
            float limit = Math.max(0, (paperWidth() * zoom - getWidth()) / 2);
            panX = Math.max(-limit, Math.min(limit, panX));
        }

        private int pageAt(double offset) {
            int index = java.util.Arrays.binarySearch(tops, offset);
            return Math.max(0, Math.min(tops.length - 1, index >= 0 ? index : -index - 2));
        }

        List<Integer> visiblePages() {
            List<Integer> visible = new ArrayList<>();
            if (tops.length == 0) return visible;
            int first = pageAt(position);
            double bottom = position + getHeight() / zoom;
            for (int i = first; i < tops.length && tops[i] < bottom && visible.size() < 8; i++) visible.add(i);
            return visible;
        }

        private void viewportChanged() {
            if (ready && tops.length > 0) {
                int current = pageAt(position + getHeight() / (2 * zoom));
                if (current != page) { page = current; controls(); }
                if (!scaling) renderPage();
            }
            invalidate();
        }

        @Override public void computeScroll() {
            if (scroller.computeScrollOffset()) {
                position = scroller.getCurrY();
                viewportChanged();
                postInvalidateOnAnimation();
            }
        }

        @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
            double fraction = oldW <= dp(24) ? 0 : position / (oldW - dp(24));
            calculatePages();
            if (oldW > 0 && w != oldW) position = fraction * paperWidth();
            clamp();
            post(this::viewportChanged);
        }

        @Override protected void onDraw(Canvas canvas) {
            if (tops.length == 0) return;
            int first = pageAt(position);
            double bottom = position + getHeight() / zoom;
            float width = paperWidth() * zoom;
            float left = (getWidth() - width) / 2 + panX;
            for (int i = first; i < tops.length && tops[i] < bottom; i++) {
                float top = (float) ((tops[i] - position) * zoom);
                float height = (float) (paperWidth() * ratios[i] * zoom);
                android.graphics.RectF area = new android.graphics.RectF(left, top, left + width, top + height);
                paint.setColor(Color.WHITE);
                canvas.drawRect(area, paint);
                Bitmap rendered = pages.get(i);
                if (rendered != null) canvas.drawBitmap(rendered, null, area, paint);
                else {
                    paint.setColor(0xff746b80);
                    paint.setTextSize(dp(14));
                    canvas.drawText(failedPages.contains(i) ? "Page unavailable" : "Page " + (i + 1),
                            left + dp(16), Math.max(dp(24), top + dp(30)), paint);
                }
            }
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            scale.onTouchEvent(event);
            gestures.onTouchEvent(event);
            return true;
        }

        @Override public boolean performClick() {
            super.performClick();
            setFullscreen(!fullscreen);
            return true;
        }

        @Override public boolean canScrollVertically(int direction) {
            return direction < 0 ? position > 0 : position < maxScroll();
        }
    }
}

