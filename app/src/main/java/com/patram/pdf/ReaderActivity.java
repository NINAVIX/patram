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

import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class ReaderActivity extends androidx.activity.ComponentActivity {
    private static final int OPEN = 1, SAVE = 2;
    private static final long MAX_BYTES = DocumentLimits.READER_BYTES;
    private final ActivityWorker worker = new ActivityWorker();
    private volatile boolean closed;
    private PdfRenderer renderer;
    private File document;
    private String bookmarkKey;
    private int page, pageCount;
    private volatile int generation;
    // Published snapshots are never mutated after being handed to the renderer.
    private volatile List<Integer> wanted = List.of();
    private String name = "document.pdf";
    private final ActivityWorker searchWorker = new ActivityWorker();
    private volatile int searchId;
    private List<Integer> results = List.of();
    private int match;
    private LinearLayout searchBar;
    private MaterialButton earlier, later, closeSearch;
    private TextView resultCount;
    private boolean inverted, comfort;
    private int columns; // 0 continuous vertical, 1 horizontal, 2 facing pages

    private void setReadingMode(int mode) {
        columns = mode;
        getPreferences(MODE_PRIVATE).edit().putInt("reading_columns", mode).apply();
        image.setPages(image.ratios);
        clearPages();
        go(page);
        persistSession();
    }
    private final java.util.SortedSet<Integer> bookmarks = new java.util.TreeSet<>();
    private String lastQuery = "";
    private boolean dark, fullscreen, ready, searching;
    private LinearLayout root, toolbar, navigation, readerDock;
    private TextView title, indicator, status;
    private MaterialButton menu;
    private boolean scrubbing;
    private SeekBar seek;
    private PageView image;
    private Bundle pendingViewport;
    // Keep at least two zoomed page previews within the cache budget on smaller heaps.
    private final int cacheBytes = (int) Math.max(4L << 20,
            Math.min(32L << 20, Runtime.getRuntime().maxMemory() / 8));
    private final android.util.LruCache<Integer, Bitmap> pages = new android.util.LruCache<>(cacheBytes) {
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
                if (image != null && image.dismissSelection()) return;
                if (fullscreen) setFullscreen(false);
                else if (searching || !results.isEmpty()) clearSearch();
                else finish();
            }
        });
        PDFBoxResourceLoader.init(getApplicationContext());
        if (state != null) {
            page = state.getInt("page");
            fullscreen = state.getBoolean("fullscreen");
            inverted = state.getBoolean("invert");
            name = state.getString("name", name);
            pendingViewport = new Bundle(state);
        }
        columns = getPreferences(MODE_PRIVATE).getInt("reading_columns",0);
        int savedMode=state==null ? -1 : state.getInt("viewport_columns",-1);
        if (savedMode>=0 && savedMode<=2) columns=savedMode;
        comfort = getPreferences(MODE_PRIVATE).getBoolean("comfort",false);
        if (comfort) inverted = false;
        buildScreen();
        String saved = state == null ? null : state.getString("file");
        File directory = new File(getFilesDir(), "reader");
        if (!directory.isDirectory() && !directory.mkdirs()) { fail(getString(R.string.ui_could_not_prepare_the_reader)); return; }
        // Accept older cache checkpoints as well as the durable reader directory.
        File restored = saved == null ? null : new File(saved);
        if (ReaderSession.readableFile(this, restored)) {
            document = restored;
            PrivateStorage.track(this, document);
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
        toolbar.setPadding(dp(PatramStyle.GAP), dp(5), dp(PatramStyle.GAP), dp(5));
        toolbar.addView(button(getString(R.string.reader_ui_back), this::finish), new LinearLayout.LayoutParams(dp(PatramStyle.TOUCH), dp(PatramStyle.TOUCH)));
        title = new TextView(this);
        title.setTextSize(16);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        title.setPadding(dp(10), 0, dp(10), 0);
        title.setSingleLine();
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        toolbar.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        menu = button(getString(R.string.reader_ui_menu), this::showMenu);
        toolbar.addView(menu, new LinearLayout.LayoutParams(dp(PatramStyle.TOUCH), dp(PatramStyle.TOUCH)));
        root.addView(toolbar);
        image = new PageView();
        image.setFocusable(true);
        androidx.core.view.ViewCompat.addAccessibilityAction(image,getString(R.string.strip_previous),(v,args)->movePage(-1));
        androidx.core.view.ViewCompat.addAccessibilityAction(image,getString(R.string.strip_next),(v,args)->movePage(1));
        image.setClickable(true);
        image.setOnLongClickListener(v -> {
            if (!ready) return false;
            copyPage(page);
            return true;
        });
        android.widget.FrameLayout readingArea = new android.widget.FrameLayout(this);
        readingArea.addView(image, new android.widget.FrameLayout.LayoutParams(-1, -1));
        root.addView(readingArea, new LinearLayout.LayoutParams(-1, 0, 1));
        status = new TextView(this);
        status.setTextSize(13);
        status.setPadding(dp(PatramStyle.PADDING), dp(PatramStyle.GAP), dp(PatramStyle.PADDING), dp(PatramStyle.GAP));
        status.setGravity(Gravity.CENTER);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        status.setText(R.string.opening_pdf);
        readingArea.addView(status, new android.widget.FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        navigation = new LinearLayout(this);
        compactDock=getResources().getConfiguration().screenHeightDp<500;
        previousPage=shortcut(R.drawable.nav_previous,R.string.strip_previous,()->movePage(-1),true);
        nextPage=shortcut(R.drawable.nav_next,R.string.strip_next,()->movePage(1),true);
        navigation.addView(previousPage,new LinearLayout.LayoutParams(dp(48),-2));
        navigation.setGravity(Gravity.CENTER_VERTICAL);
        indicator = new TextView(this);
        indicator.setTextSize(14);
        indicator.setFontFeatureSettings("tnum");
        indicator.setPadding(dp(4), 0, dp(4), 0);
        indicator.setGravity(Gravity.CENTER);
        // TextView.setLines replaces its own minimum. Keep the View touch target independent.
        indicator.setMinimumHeight(dp(PatramStyle.TOUCH));
        indicator.setMinWidth(dp(PatramStyle.TOUCH));
        navigation.addOnLayoutChangeListener((view,l,t,r,b,ol,ot,or,ob)->{
            if(r-l!=or-ol) sizeProgressLabel(r-l);
        });
        indicator.setOnClickListener(view -> jump());

        seek = new PageSlider();
        seek.setContentDescription(getString(R.string.reader_ui_position));
        navigation.addView(seek, new LinearLayout.LayoutParams(0, dp(PatramStyle.TOUCH), 1));
        navigation.addView(indicator,new LinearLayout.LayoutParams(-2,-2));
        navigation.addView(nextPage,new LinearLayout.LayoutParams(dp(48),-2));
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int value, boolean user) {
                if (user) {
                    if (scrubbing) indicator.setText(progressLabel(value));
                    else go(value); // Keyboard and accessibility actions have no touch callbacks.
                }
            }
            @Override public void onStartTrackingTouch(SeekBar bar) { scrubbing = true; image.scroller.forceFinished(true); }
            @Override public void onStopTrackingTouch(SeekBar bar) { scrubbing = false; go(bar.getProgress()); }
        });
        searchBar = new LinearLayout(this);
        searchBar.setGravity(Gravity.CENTER_VERTICAL);
        searchBar.setPadding(dp(PatramStyle.GAP), dp(4), dp(PatramStyle.GAP), dp(4));
        earlier = button(getString(R.string.reader_ui_prev_result), () -> showMatch(match - 1));
        later = button(getString(R.string.reader_ui_next_result), () -> showMatch(match + 1));
        closeSearch = button(getString(R.string.reader_ui_close_search), this::clearSearch);
        resultCount = new TextView(this);
        resultCount.setGravity(Gravity.CENTER);
        resultCount.setOnClickListener(v -> listMatches());
        resultCount.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        resultCount.setMinHeight(dp(PatramStyle.TOUCH));
        searchBar.addView(resultCount, new LinearLayout.LayoutParams(0, -2, 1));
        for (var item : new MaterialButton[]{earlier, later, closeSearch})
            searchBar.addView(item, new LinearLayout.LayoutParams(dp(PatramStyle.TOUCH), dp(PatramStyle.TOUCH)));
        root.addView(searchBar);
        var dock = new LinearLayout(this);
        dock.setOrientation(LinearLayout.VERTICAL);
        dock.setPadding(dp(8),dp(7),dp(8),dp(4));
        var panel=new android.graphics.drawable.GradientDrawable();
        panel.setColor(dark?0xff141219:0xfffcfaff);
        float r=dp(24);
        panel.setCornerRadii(new float[]{r,r,r,r,0,0,0,0});
        dock.setBackground(panel);
        dock.setElevation(dp(4));
        strip=new androidx.recyclerview.widget.RecyclerView(this);
        strip.setLayoutManager(new androidx.recyclerview.widget.LinearLayoutManager(this,
                androidx.recyclerview.widget.RecyclerView.HORIZONTAL,false));
        strip.setItemAnimator(null);
        strip.setContentDescription(getString(R.string.reader_drawer));
        dock.addView(strip,new LinearLayout.LayoutParams(-1,dp(compactDock?48:64)));
        var actions=new LinearLayout(this);
        markAction=shortcut(R.drawable.tool_bookmarks,R.string.strip_save,this::toggleMark,false);
        comfortAction=shortcut(R.drawable.theme_moon,R.string.strip_comfort,this::toggleComfort,false);
        var focus=shortcut(R.drawable.reader_focus,R.string.strip_focus,()->setFullscreen(true),false);
        for (var action:new TextView[]{markAction,comfortAction,focus})
            actions.addView(action,new LinearLayout.LayoutParams(0,-2,1));
        if (compactDock) {
            var line=new LinearLayout(this);
            line.addView(navigation,new LinearLayout.LayoutParams(0,-2,1));
            line.addView(actions,new LinearLayout.LayoutParams(dp(144),-2));
            dock.addView(line);
        } else {
            dock.addView(navigation);
            dock.addView(actions);
        }
        readerDock=dock;
        root.addView(dock);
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

    private MaterialButton button(String description, Runnable action) {
        MaterialButton button = new MaterialButton(this);

        button.setPadding(0, 0, 0, 0);
        button.setInsetTop(0);
        button.setInsetBottom(0);
        button.setBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.TRANSPARENT));
        button.setContentDescription(description);
        button.setTooltipText(description);
        button.setOnClickListener(view -> action.run());
        return button;
    }

    /** Native SeekBar handles taps, dragging, keyboard and TalkBack. */
    private final class PageSlider extends androidx.appcompat.widget.AppCompatSeekBar {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        PageSlider() {
            super(ReaderActivity.this);
            setPadding(dp(PatramStyle.PADDING), 0, dp(PatramStyle.PADDING), 0);
            setBackground(null);
            setThumb(null);
            setProgressDrawable(null);
            setKeyProgressIncrement(1);
        }

        @Override protected synchronized void onDraw(Canvas canvas) {
            float left = getPaddingLeft(), right = getWidth() - getPaddingRight();
            if (right <= left) return;
            if (getLayoutDirection() == LAYOUT_DIRECTION_RTL) canvas.scale(-1, 1, getWidth()/2f, 0);
            float y = getHeight()/2f;
            float x = left + (right-left) * getProgress() / Math.max(1f, getMax());
            int accent = dockAccent();
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(dp(5));
            paint.setColor(dark ? 0x42d2c4ff : 0x306043ac);
            canvas.drawLine(left,y,right,y,paint);
            paint.setColor(accent);
            canvas.drawLine(left,y,x,y,paint);
            paint.setColor(dark ? 0x36c9b7ff : 0x266043ac);
            canvas.drawCircle(x,y,dp(isPressed() ? 16 : 13),paint);
            paint.setColor(accent);
            canvas.drawCircle(x,y,dp(9),paint);
            paint.setColor(dark ? 0xff123c35 : Color.WHITE);
            canvas.drawCircle(x,y,dp(6),paint);
            paint.setColor(0xddffffff);
            canvas.drawCircle(x-dp(2),y-dp(2),dp(2),paint);
        }
    }

    private void colors() {
        PatramStyle style = new PatramStyle(dark);
        int ink = style.ink;

        title.setTextColor(ink);
        indicator.setTextColor(ink);
        indicator.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        root.setBackgroundColor(dark?Color.BLACK:0xffeae9f3);
        seek.invalidate();
        status.setTextColor(style.accent);
        status.setBackgroundColor(style.surface);
        NavigationIcon.apply(menu, R.drawable.nav_menu, style);
        NavigationIcon.apply((MaterialButton) toolbar.getChildAt(0), R.drawable.nav_back, style);
        for (var icon:new MaterialButton[]{menu,(MaterialButton) toolbar.getChildAt(0)}) {
            icon.setIconTint(android.content.res.ColorStateList.valueOf(ink));
            icon.setBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.TRANSPARENT));
        }
        NavigationIcon.apply(earlier, R.drawable.nav_previous, style);
        NavigationIcon.apply(later, R.drawable.nav_next, style);
        NavigationIcon.apply(closeSearch, R.drawable.nav_close, style);
        searchBar.setBackgroundColor(style.surface);
        resultCount.setTextColor(style.accent);
        image.setBackgroundColor(comfort ? 0xff493c2b : dark || inverted ? Color.BLACK : 0xffeae9f3);
        image.invalidate();
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            getWindow().getInsetsController().setSystemBarsAppearance(dark ? 0 :
                    android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                            | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
                    android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                            | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
        }
    }

    private void controls() {
        updateDock();
        title.setText(name);
        seek.setEnabled(ready && pageCount > 1);
        indicator.setEnabled(ready);
        if (!scrubbing) indicator.setText(ready ? progressLabel(page) : "—");
        indicator.setContentDescription(ready ? getString(R.string.reader_progress_access,page+1,pageCount,percent(page)) : getString(R.string.reader_ui_no_document));
        seek.setMax(Math.max(0, pageCount - 1));
        if (!scrubbing) seek.setProgress(page);
        if(android.os.Build.VERSION.SDK_INT>=30)seek.setStateDescription(ready?progressLabel(page):null);
        image.setContentDescription(ready && columns==2 && image.firstPage()!=image.lastPage()
                ? getString(R.string.reader_pair_access,image.firstPage()+1,image.lastPage()+1,pageCount)
                : ready ? getString(R.string.reader_ui_page_actions, page + 1)
                : getString(R.string.reader_ui_area));
    }

    private void importDocument(Uri uri, String suppliedName) {
        closeStrip();
        closeBrowser();
        clearSearch();
        lastQuery = "";
        bookmarks.clear();
        ready = false;
        page = 0;
        pendingViewport = null;
        generation++;
        clearPages();
        controls();
        status.setVisibility(View.VISIBLE);
        status.setText(R.string.opening_pdf);
        worker.execute(() -> {
            File copied = null;
            try {
                File directory = new File(getFilesDir(), "reader");
                // Only reuse an exact FileProvider URI for a completed editor snapshot.
                // All other incoming documents still go through the bounded import below.
                File selected = null;
                String leaf = uri.getLastPathSegment();
                if (leaf != null && leaf.matches("selected-[0-9]+[.]pdf")) {
                    File candidate = new File(directory, leaf);
                    if (candidate.isFile() && candidate.length() <= MAX_BYTES &&
                            uri.equals(androidx.core.content.FileProvider.getUriForFile(
                                    this, getPackageName() + ".files", candidate))) selected = candidate;
                }
                if (selected != null) PrivateStorage.track(this, selected);
                PrivateStorage.inspect(this, true, true);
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
                if (selected != null) {
                    closeRenderer();
                    document = selected;
                    PrivateStorage.track(this, document);
                    String label = displayName;
                    runOnUiThread(() -> { if (!closed) { name = label; title.setText(name); } });
                    openRendererOnWorker();
                    return;
                }
                copied = TemporaryFiles.create(TemporaryFiles.Kind.READ, ".pdf", directory);
                try (InputStream input = getContentResolver().openInputStream(uri);
                     OutputStream output = new java.io.FileOutputStream(copied)) {
                    if (input == null) throw new IOException();
                    byte[] buffer = new byte[32768];
                    long total = 0;
                    int count;
                    while ((count = input.read(buffer)) != -1) {
                        if (closed) throw new IOException();
                        total += count;
                        if (total > MAX_BYTES) throw new InputFiles.SizeLimitExceeded();
                        output.write(buffer, 0, count);
                    }
                }
                closeRenderer();
                document = copied;
                PrivateStorage.track(this, document);
                String resolvedName = displayName;
                runOnUiThread(() -> { if (!closed) { name = resolvedName; title.setText(name); } });
                openRendererOnWorker();
            } catch (IOException | RuntimeException failure) {
                Diagnostics.record(Diagnostics.Task.IMPORT, failure);
                if (copied != null) copied.delete();
                fail(failure instanceof InputFiles.SizeLimitExceeded ? getString(R.string.ui_this_reader_supports_pdfs_up_to_100)
                        : getString(R.string.ui_could_not_open_this_pdf_it_may));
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
            if (count == 0 || closed) throw new IOException();
            String key=PdfBookmarks.key(document);
            String stored=getPreferences(MODE_PRIVATE).getString(key,null);
            int start = pendingViewport == null || columns!=0 ? page : pendingViewport.getInt("anchor_page",page);
            java.util.function.IntToDoubleFunction measure=index -> {
                try (PdfRenderer.Page source = renderer.openPage(index)) {
                    return (double) source.getHeight() / source.getWidth();
                }
            };
            double[] ratios = ReaderLayout.initial(count, start, measure);
            if(columns==2 && start>=0 && start<count && (start^1)<count)
                ratios[start^1]=measure.applyAsDouble(start^1);
            runOnUiThread(() -> {
                if (closed) return;
                pageCount = count;
                sizeProgressLabel(navigation.getWidth());
                ready = true;
                page = Math.max(0, Math.min(page, count - 1));
                image.setPages(ratios);
                controls();
                Bundle viewport = pendingViewport;
                pendingViewport = null;
                bookmarkKey=key;
                bookmarks.clear();
                if(stored!=null) bookmarks.addAll(ReaderLayout.bookmarks(stored,count));
                else if(viewport!=null && !getPreferences(MODE_PRIVATE).getBoolean("marksCleared",false)) {
                    bookmarks.addAll(ReaderLayout.bookmarks(viewport.getString("bookmarks",""),count));
                    if(!bookmarks.isEmpty()) saveBookmarks();
                }
                updateDock();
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
            fail(getString(R.string.ui_could_not_open_this_pdf_password_protected));
        } finally {
            if (descriptor != null) try { descriptor.close(); } catch (IOException ignored) { }
        }
    }

    private boolean movePage(int direction) {
        if(!ready)return false;
        int target=ReaderLayout.adjacent(page,columns,direction,pageCount);
        if(target<0 || target>=pageCount)return false;
        go(target);
        return true;
    }

    private void go(int target) {
        if (!ready || target < 0 || target >= pageCount) return;
        page = target;
        image.jump(target);
        controls();
    }

    private void clearPages() {
        image.dismissSelection();
        generation++;
        wanted = List.of();
        pendingPages.clear();
        failedPages.clear();
        pages.evictAll();
        image.invalidate();
    }

    private boolean stopped;

    @Override protected void onStop() {
        stopped = true;
        closeStrip();
        clearPages();
        super.onStop();
    }

    @Override protected void onStart() {
        super.onStart();
        if (stopped) {
            stopped = false;
            updateDock();
            renderPage();
        }
    }

    private void renderPage() {
        if (stopped || !ready || closed || image.getWidth() == 0) return;
        int request = generation;
        int width = Math.max(1, Math.min(3072, Math.round(image.paperWidth() * image.zoom)));
        List<Integer> visible = image.visiblePages();
        if (visible.isEmpty()) return;
        int previewPixels = ReaderLayout.pixelBudget(cacheBytes, visible.size());
        List<Integer> targets = new ArrayList<>(visible);
        // Measure the requested page before refining estimates on neighboring pages.
        if (targets.remove(Integer.valueOf(page))) targets.add(0,page);
        int nextPage = visible.get(visible.size()-1) + 1;
        if (nextPage < pageCount) targets.add(nextPage);
        wanted = targets;
        // Promote visible pages above stale cache entries. Rebalance when more pages fit.
        for (int index : visible) {
            Bitmap cached = pages.get(index);
            if (cached != null && cached.getAllocationByteCount() > previewPixels * 4) pages.remove(index);
        }
        if (!pendingPages.isEmpty()) return;
        for (int index : targets) {
            if (index == nextPage && pages.size() >= cacheBytes / 2) break;
            if (pages.get(index) != null || pendingPages.contains(index) || failedPages.contains(index)) continue;
            pendingPages.add(index);
            worker.execute(() -> {
                if (!wanted.contains(index)) {
                    runOnUiThread(() -> {
                        if (closed || request != generation) return;
                        pendingPages.remove(index);
                        renderPage();
                    });
                    return;
                }
                double ratio = 0;
                Bitmap rendered = null;
                try {
                    if (closed || renderer == null || request != generation) return;
                    try (PdfRenderer.Page source = renderer.openPage(index)) {
                        ratio = (double) source.getHeight()/source.getWidth();
                        double scale = Math.min((double) width / source.getWidth(), 4096.0 / source.getHeight());
                        scale = Math.min(scale, Math.sqrt((double) previewPixels / source.getWidth() / source.getHeight()));
                        int w = Math.max(1, (int) Math.floor(source.getWidth() * scale));
                        int h = Math.max(1, (int) Math.floor(source.getHeight() * scale));
                        rendered = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                        rendered.eraseColor(Color.WHITE);
                        source.render(rendered, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                    }
                } catch (RuntimeException | OutOfMemoryError failure) {
                    if (!closed && request == generation) Diagnostics.record(Diagnostics.Task.RENDER, failure);
                    if (rendered != null) rendered.recycle();
                    rendered = null;
                }
                double measured = ratio;
                Bitmap result = rendered;
                runOnUiThread(() -> {
                    if (closed || request != generation) { if (result != null) result.recycle(); return; }
                    pendingPages.remove(index);
                    if (!wanted.contains(index)) {
                        if (result != null) result.recycle();
                        renderPage();
                        return;
                    }
                    boolean visibleNow = image.visiblePages().contains(index);
                    if (!visibleNow && (result == null || pages.size()+result.getAllocationByteCount()>cacheBytes)) {
                        if (result != null) result.recycle();
                        if (image.visiblePages().stream().anyMatch(i -> pages.get(i) == null && !failedPages.contains(i))) renderPage();
                        return;
                    }
                    if (result == null) {
                        failedPages.add(index);
                        status.setText(getString(R.string.render_failed, index + 1));
                        status.setVisibility(View.VISIBLE);
                    } else {
                        pages.put(index, result);
                        if (visibleNow) status.setVisibility(View.GONE);
                        boolean changed = image.measured(index, measured);
                        if (changed) image.viewportChanged();
                    }
                    if (!image.scaling && (visibleNow || result != null)) renderPage();
                    image.invalidate();
                });
            });
            // Submit the next render only after this bitmap reaches the UI cache.
            break;
        }
    }
    private void copyPage(int index) {
        if (!ready || closed || index < 0 || index >= pageCount) return;
        File source = document;
        TextView text = new TextView(this);
        text.setTextSize(17);
        text.setTextColor(dark ? Color.WHITE : Color.BLACK);
        text.setPadding(dp(24), dp(PatramStyle.INSET), dp(24), dp(PatramStyle.INSET));
        text.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        text.setText(R.string.copy_loading);
        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.addView(text);
        var dialog = new PatramDialog(this,new PatramStyle(dark))
                .setTitle(getString(R.string.copy_title, index + 1))
                .setView(scroll).setNegativeButton(android.R.string.cancel, null).show();
        java.util.concurrent.atomic.AtomicBoolean canceled = new java.util.concurrent.atomic.AtomicBoolean();
        dialog.setOnDismissListener(d -> canceled.set(true));
        searchWorker.execute(() -> {
            if (closed || canceled.get()) return;
            String result = null;
            int error = R.string.copy_empty;
            try (PDDocument pdf = PDDocument.load(source,
                    com.tom_roush.pdfbox.io.MemoryUsageSetting.setupTempFileOnly().setTempDir(getCacheDir()))) {
                result = PageText.extract(pdf, index);
            } catch (SecurityException denied) {
                error = R.string.copy_denied;
            } catch (PageText.TooLong large) {
                error = R.string.copy_large;
            } catch (IOException | RuntimeException failure) {
                error = R.string.copy_failed;
            }
            String content = result;
            int message = error;
            runOnUiThread(() -> {
                if (closed || isFinishing() || !dialog.isShowing()) return;
                if (source != document) { dialog.dismiss(); return; }
                if (content == null || content.isEmpty()) { text.setText(message); return; }
                text.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_NONE);
                text.setText(content);
                text.setTextIsSelectable(true);
            });
        });
    }

    private void copySelection(String content) {
        android.content.ClipData clip = android.content.ClipData.newPlainText(getString(R.string.copy_page), content);
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            android.os.PersistableBundle extras = new android.os.PersistableBundle();
            extras.putBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE, true);
            clip.getDescription().setExtras(extras);
        }
        try {
            getSystemService(android.content.ClipboardManager.class).setPrimaryClip(clip);
            if (android.os.Build.VERSION.SDK_INT < 33) toast(getString(R.string.copy_done));
        } catch (RuntimeException unavailable) { toast(getString(R.string.copy_failed)); }
    }

    private void saveBookmarks() {
        getPreferences(MODE_PRIVATE).edit().putString(bookmarkKey,android.text.TextUtils.join(",",bookmarks)).apply();
    }

    private void openOutline() {
        File file=document;
        int count=pageCount;
        searchWorker.execute(()->{
            try {
                var labels=new ArrayList<String>();
                var targets=new ArrayList<Integer>();
                outlineRows(PdfBookmarks.outline(file),"",count,labels,targets);
                runOnUiThread(()->{
                    if(closed || isFinishing() || document!=file || !ready) return;
                    if(labels.isEmpty()) { toast(getString(R.string.reader_no_outline)); return; }
                    new PatramDialog(this,new PatramStyle(dark)).setTitle(R.string.reader_outline)
                            .setItems(labels.toArray(new String[0]),(dialog,index)->go(targets.get(index)))
                            .setNegativeButton(android.R.string.cancel,null).show();
                });
            } catch(IOException | RuntimeException failure) {
                runOnUiThread(()->{ if(!closed && document==file) toast(getString(R.string.reader_outline_error)); });
            }
        });
    }

    private static void outlineRows(java.util.List<PdfBookmarks.Entry> entries,String indent,int count,
                                    ArrayList<String> labels,ArrayList<Integer> targets) {
        for(var item:entries) {
            if(item.page>=0 && item.page<count) {
                labels.add(indent+item.title+"  ·  "+(item.page+1));
                targets.add(item.page);
            }
            outlineRows(item.children,indent.length()<12?indent+"  ":indent,count,labels,targets);
        }
    }

    private final java.text.DecimalFormat progressFormat = new java.text.DecimalFormat("0.##");
    private boolean stackedProgress;

    // A changing label must never resize the slider or change the viewport used to compute progress.
    private void sizeProgressLabel(int rowWidth) {
        if(rowWidth<=0 || pageCount<=0) return;
        int padding=indicator.getPaddingLeft()+indicator.getPaddingRight()+dp(4);
        int available=Math.max(dp(48),rowWidth-dp(96)-dp(88));
        int budget=Math.min(available,Math.max(dp(104),rowWidth/2));
        String sample=progressFormat.format(99.99);
        var paint=new Paint(indicator.getPaint());
        paint.setTextScaleX(1f);
        int single=padding+(int)Math.ceil(paint.measureText(getString(R.string.reader_progress,pageCount,pageCount,sample)));
        stackedProgress=single>budget;
        int width=single;
        if(stackedProgress) {
            String[] lines=getString(R.string.reader_progress_stacked,pageCount,pageCount,sample).split("\n");
            width=padding;
            for(String line:lines) width=Math.max(width,padding+(int)Math.ceil(paint.measureText(line)));
        }
        indicator.setWidth(Math.min(available,Math.max(dp(48),width)));
        indicator.setTextScaleX(width>available ? (float)(available-padding)/(width-padding) : 1f);
        indicator.setLines(stackedProgress?2:1);
        if(ready) indicator.setText(progressLabel(scrubbing?seek.getProgress():page));
    }
    private String percent(int index) {
        double read=index+1;
        if (!scrubbing && image.tops.length==pageCount && pageCount>0) {
            if (columns!=0) read=image.spreadProgress();
            else {
                double edge=image.position+image.getHeight()/image.zoom;
                int i=image.pageAt(edge);
                read=ReaderLayout.readThrough(i,edge-image.tops[i],image.ratios[i]*image.paperWidth());
            }
        }
        return progressFormat.format(ReaderLayout.percentage(read,pageCount));
    }

    private String progressLabel(int index) {
        return getString(stackedProgress?R.string.reader_progress_stacked:R.string.reader_progress,
                index+1,pageCount,percent(index));
    }

    private android.app.Dialog pageBrowser;
    private ActivityWorker browserWorker;

    private void closeBrowser() {
        if (browserWorker!=null) browserWorker.cancel();
        browserWorker=null;
        if (pageBrowser!=null) {
            pageBrowser.setOnDismissListener(null);
            pageBrowser.dismiss();
            pageBrowser=null;
        }
    }

    private void browse() {
        if (!ready) return;
        var style = new PatramStyle(dark);
        var grid = new android.widget.GridView(this);
        grid.setNumColumns(1);
        grid.setHorizontalSpacing(dp(6));
        grid.setVerticalSpacing(dp(10));
        grid.setPadding(dp(8),dp(8),dp(8),dp(8));
        grid.setBackgroundColor(style.surface);
        var window = new android.app.Dialog(this,android.R.style.Theme_Material_NoActionBar_Fullscreen);
        var panel = new android.widget.LinearLayout(this);
        panel.setOrientation(android.widget.LinearLayout.VERTICAL);
        panel.setBackgroundColor(style.surface);
        panel.setOnApplyWindowInsetsListener((v,insets)->{
            v.setPadding(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());
            return insets;
        });
        var close = new android.widget.Button(this);
        close.setText(R.string.ui_close);
        close.setOnClickListener(v->window.dismiss());
        panel.addView(close);
        panel.addView(grid,new android.widget.LinearLayout.LayoutParams(-1,0,1));
        window.setContentView(panel);
        window.setCanceledOnTouchOutside(true);
        File file=document;
        int count=pageCount;
        closeBrowser();
        var queue=new ActivityWorker();
        browserWorker=queue;
        pageBrowser=window;
        window.setOnDismissListener(d->{
            queue.cancel();
            if(pageBrowser==window) {
                pageBrowser=null;
                browserWorker=null;
            }
        });
        int width=Math.min(dp(144),512), height=Math.min(dp(180),640);
        var thumbnails=new android.util.LruCache<Integer,Bitmap>(Math.min(cacheBytes/4,8*1024*1024)){
            @Override protected int sizeOf(Integer key,Bitmap value){return value.getAllocationByteCount();}
        };
        var loading=new java.util.HashSet<Integer>();
        var bindings=java.util.Collections.synchronizedMap(new java.util.WeakHashMap<android.widget.LinearLayout,Integer>());
        grid.setAdapter(new android.widget.BaseAdapter(){
            public int getCount(){return count;}
            public Object getItem(int i){return i;}
            public long getItemId(int i){return i;}
            public View getView(int index,View recycled,android.view.ViewGroup parent){
                var cell = recycled instanceof android.widget.LinearLayout row ? row :
                        new android.widget.LinearLayout(ReaderActivity.this);
                if (recycled == null) {
                    cell.setOrientation(android.widget.LinearLayout.VERTICAL);
                    cell.addView(new android.widget.ImageView(ReaderActivity.this),
                            new android.widget.LinearLayout.LayoutParams(-1,dp(180)));
                    var title = new TextView(ReaderActivity.this);
                    title.setGravity(Gravity.CENTER);
                    title.setTextColor(style.ink);
                    cell.addView(title);
                }
                cell.setBackgroundColor(index==page?style.control:style.surface);
                var pic = (android.widget.ImageView)cell.getChildAt(0);
                var label = (TextView)cell.getChildAt(1);
                label.setText(getString(R.string.page_counter,index+1,count));
                cell.setSelected(index==page);
                cell.setFocusable(true);
                label.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                cell.setContentDescription(getString(R.string.reader_page_open,index+1,count));
                cell.setOnClickListener(v->{window.dismiss();go(index);});
                Bitmap cached = thumbnails.get(index);
                pic.setImageBitmap(cached);
                bindings.put(cell,index);
                if (cached == null && loading.add(index)) {
                    queue.execute(()->{
                        if (queue.closed()) return;
                        boolean needed = bindings.containsValue(index);
                        Bitmap bitmap = needed ? PdfPreview.render(file,index,width,height) : null;
                        runOnUiThread(()->{
                            loading.remove(index);
                            if (queue.closed()) {
                                if (bitmap!=null) bitmap.recycle();
                                return;
                            }
                            if (!needed) {
                                if (bindings.containsValue(index)) notifyDataSetChanged();
                                return;
                            }
                            if (bitmap!=null) thumbnails.put(index,bitmap);
                            bindings.forEach((row,bound)->{
                                if (bound == index) {
                                    if (bitmap!=null) ((android.widget.ImageView)row.getChildAt(0)).setImageBitmap(bitmap);
                                    else ((TextView)row.getChildAt(1)).setText(R.string.reader_preview_error);
                                }
                            });
                        });
                    });
                }
                return cell;
            }
        });
        window.show();
        var w=window.getWindow();
        w.setGravity(Gravity.START);
        w.setLayout(Math.min(dp(234),getResources().getDisplayMetrics().widthPixels*3/4),-1);
        grid.setSelection(page);
    }

    private void toggleMark() {
        if (!bookmarks.remove(page)) bookmarks.add(page);
        persistSession();
        saveBookmarks();
        toast(getString(bookmarks.contains(page)?R.string.reader_saved_page:R.string.reader_removed_page));
        updateDock();
    }

    private void toggleComfort() {
        comfort = !comfort;
        inverted = false;
        getPreferences(MODE_PRIVATE).edit().putBoolean("comfort",comfort).apply();
        colors();
        image.invalidate();
        persistSession();
        updateDock();
    }

    private androidx.recyclerview.widget.RecyclerView strip;
    private ReaderStrip thumbnailsAdapter;
    private TextView markAction, comfortAction, previousPage, nextPage;
    private boolean compactDock;
    private int dockAccent() { return dark ? 0xffc9b7ff : 0xff6043ac; }

    private TextView shortcut(int icon,int label,Runnable click,boolean arrow) {
        TextView item=new TextView(this);
        item.setGravity(Gravity.CENTER);
        item.setMinHeight(dp(48));
        item.setTextSize(12);
        item.setTextColor(dockAccent());
        var drawable=androidx.appcompat.content.res.AppCompatResources.getDrawable(this,icon).mutate();
        drawable.setTint(dockAccent());
        item.setCompoundDrawablesWithIntrinsicBounds(null,drawable,null,null);
        item.setCompoundDrawablePadding(dp(2));
        item.setContentDescription(getString(label));
        if (!arrow && !compactDock) item.setText(label);
        item.setOnClickListener(v->click.run());
        item.setBackgroundResource(android.R.drawable.list_selector_background);
        return item;
    }

    private void closeStrip() {
        if (thumbnailsAdapter==null) return;
        thumbnailsAdapter.close();
        strip.setAdapter(null);
        thumbnailsAdapter=null;
    }

    private void updateDock() {
        boolean saved=bookmarks.contains(page);
        previousPage.setEnabled(ready && ReaderLayout.adjacent(page,columns,-1,pageCount)>=0);
        nextPage.setEnabled(ready && ReaderLayout.adjacent(page,columns,1,pageCount)>=0);
        previousPage.setAlpha(previousPage.isEnabled()?1f:.3f);
        nextPage.setAlpha(nextPage.isEnabled()?1f:.3f);
        markAction.setEnabled(ready);
        markAction.setSelected(saved);
        markAction.setContentDescription(getString(saved?R.string.reader_ui_remove_bookmark:R.string.reader_ui_bookmark));
        if (!compactDock) markAction.setText(saved?R.string.strip_saved:R.string.strip_save);
        comfortAction.setSelected(comfort);
        comfortAction.setContentDescription(getString(comfort?R.string.reader_normal:R.string.reader_comfort));
        for (TextView action:new TextView[]{markAction,comfortAction}) {
            var bg=new android.graphics.drawable.GradientDrawable();
            bg.setCornerRadius(dp(20));
            bg.setColor(action.isSelected()? (dark?0xff392e53:0xffe9e1ff):Color.TRANSPARENT);
            action.setBackground(bg);
        }
        if (!ready || stopped || fullscreen || closed) { closeStrip(); return; }
        if (thumbnailsAdapter==null) {
            thumbnailsAdapter=new ReaderStrip(document,pageCount,dockAccent(),dark?Color.WHITE:0xff322d42,this::go);
            strip.setAdapter(thumbnailsAdapter);
        }
        thumbnailsAdapter.select(strip,page);
    }

    private void showMenu() {

        String[] labels = {getString(R.string.reader_ui_open_pdf), getString(R.string.reader_ui_find_text), getString(R.string.reader_ui_jump), getString(R.string.reader_ui_fit_width), getString(R.string.reader_ui_fullscreen),
                dark ? getString(R.string.reader_ui_light) : getString(R.string.reader_ui_dark), getString(R.string.reader_ui_share), getString(R.string.reader_ui_save_copy), getString(R.string.reader_ui_print), getString(R.string.reader_ui_info),
                bookmarks.contains(page) ? getString(R.string.reader_ui_remove_bookmark) : getString(R.string.reader_ui_bookmark),
                getString(R.string.reader_ui_bookmarks, bookmarks.size()),
                inverted ? getString(R.string.reader_ui_restore) : getString(R.string.reader_ui_invert), getString(R.string.copy_page),getString(R.string.reader_outline), getString(R.string.reader_drawer), getString(R.string.reader_spread),
                getString(R.string.reader_horizontal),getString(R.string.reader_vertical),
                getString(comfort ? R.string.reader_normal : R.string.reader_comfort),getString(R.string.clear_reader_marks)};
        int active = 18-columns;
        labels[active] = getString(R.string.reader_active,labels[active]);
        new PatramDialog(this,new PatramStyle(dark)).options(labels,
                i->i==0 || i==4 || i==5 || ready,(dialog,index)->{
            switch (index) {
                case 0: pickDocument(); break;
                case 10: toggleMark(); break;
                case 11:
                    if (bookmarks.isEmpty()) { toast(getString(R.string.reader_empty_marks)); break; }
                    var entries = new ArrayList<>(bookmarks);
                    new PatramDialog(this,new PatramStyle(dark)).setTitle(getString(R.string.reader_ui_bookmarks,bookmarks.size()))
                            .setItems(entries.stream().map(i -> getString(R.string.ui_page) + (i + 1)).toArray(String[]::new),
                                    (d, i) -> go(entries.get(i)))
                            .setNegativeButton(getString(R.string.ui_close), null).show();
                    break;
                case 15: browse(); break;
                case 16: case 17: case 18: setReadingMode(18-index); break;
                case 19: toggleComfort(); break;
                case 20:
                    new PatramDialog(this,new PatramStyle(dark)).setTitle(R.string.clear_reader_marks)
                            .setMessage(R.string.clear_reader_confirm)
                            .setNegativeButton(android.R.string.cancel,null)
                            .setPositiveButton(R.string.clear_reader_marks,(d,b)->{
                                var prefs=getPreferences(MODE_PRIVATE);
                                var edit=prefs.edit();
                                for(String key:prefs.getAll().keySet()) if(key.startsWith("pages-"))edit.remove(key);
                                edit.putBoolean("marksCleared",true).apply();
                                bookmarks.clear();
                                ReaderSession.clearBookmarks(this);
                                persistSession();
                                updateDock();
                                toast(getString(R.string.reader_marks_cleared));
                            }).show();
                    break;
                case 14: openOutline(); break;
                case 13: copyPage(page); break;
                case 12:
                    inverted = !inverted;
                    comfort = false;
                    updateDock();
                    getPreferences(MODE_PRIVATE).edit().putBoolean("comfort",false).apply();
                    colors();
                    persistSession();
                    break;
                case 1: find(); break;
                case 2: jump(); break;
                case 3: image.reset(); renderPage(); break;
                case 4: setFullscreen(!fullscreen); break;
                case 5:
                    dark = !dark;
                    getPreferences(MODE_PRIVATE).edit().putBoolean("dark", dark).apply();
                    persistSession();
                    recreate();
                    break;
                case 6: share(); break;
                case 7: saveCopy(); break;
                case 8: print(); break;
                case 9: new PatramDialog(this,new PatramStyle(dark)).setTitle(getString(R.string.reader_ui_info))
                        .setMessage(name + "\n" + pageCount + " pages\n"
                                + String.format(Locale.getDefault(), "%.2f MB", document.length() / 1048576.0))
                        .setPositiveButton(getString(R.string.ui_close), null).show(); break;
            }
        }).setTitle(R.string.reader_ui_menu).setNegativeButton(android.R.string.cancel,null).show();
    }

    private void jump() {
        if (!ready) return;
        EditText input = new EditText(this);
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        input.setText(getString(R.string.jump_number, page + 1));
        input.selectAll();
        var dialog = new PatramDialog(this,new PatramStyle(dark)).setTitle(getString(R.string.ui_go_to_page_1) + pageCount)
                .setView(input).setNegativeButton(getString(R.string.ui_cancel), null).setPositiveButton(getString(R.string.ui_go), null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(-1).setOnClickListener(view -> {
            try {
                int target = Integer.parseInt(input.getText().toString().trim()) - 1;
                if (target < 0 || target >= pageCount) throw new NumberFormatException();
                go(target);
                dialog.dismiss();
            } catch (NumberFormatException failure) { input.setError(getString(R.string.ui_enter_a_page_in_this_pdf)); }
        }));
        dialog.show();
    }

    private void find() {
        if (searching) clearSearch();
        EditText input = new EditText(this);
        input.setSingleLine();
        input.setHint(getString(R.string.ui_search_selectable_text));
        input.setText(lastQuery);
        new PatramDialog(this,new PatramStyle(dark)).setTitle(getString(R.string.ui_find_in_document)).setView(input)
                .setNegativeButton(getString(R.string.ui_cancel), null).setPositiveButton(getString(R.string.ui_find), (dialog, which) -> {
                    String query = input.getText().toString().trim();
                    if (SearchText.normalize(query).isEmpty()) return;
                    clearSearch();
                    lastQuery = query;
                    searching = true;
                    int id = searchId;
                    File file = document;
                    updateSearchBar();
                    searchWorker.execute(() -> {
                        try (PDDocument pdf = PDDocument.load(file,
                                com.tom_roush.pdfbox.io.MemoryUsageSetting.setupTempFileOnly().setTempDir(getCacheDir()))) {
                            var hits = new ReaderSearch(query, () -> closed || id != searchId).scan(pdf);
                            runOnUiThread(() -> {
                                if (closed || id != searchId || !ready) return;
                                searching = false;
                                if (hits.isEmpty()) {
                                    clearSearch();
                                    toast(getString(R.string.ui_no_matching_selectable_text_scans_need_a));
                                    return;
                                }
                                results = hits;
                                int start = 0;
                                while (start < hits.size() && hits.get(start) < page) start++;
                                showMatch(start);
                            });
                        } catch (IOException | RuntimeException failure) {
                            runOnUiThread(() -> {
                                if (closed || id != searchId) return;
                                clearSearch();
                                toast(getString(R.string.ui_could_not_search_this_pdf));
                            });
                        }
                    });
                }).show();
    }

    private void clearSearch() {
        searchId++;
        results = List.of();
        searching = false;
        updateSearchBar();
    }

    private void showMatch(int index) {
        if (results.isEmpty()) return;
        match = Math.floorMod(index, results.size());
        updateSearchBar();
        // Search results must be visible even if the previous page was panned.
        image.reset();
        go(results.get(match));
    }

    private void listMatches() {
        if (results.isEmpty()) return;
        new PatramDialog(this,new PatramStyle(dark)).setTitle(results.size() == ReaderSearch.LIMIT
                ? getString(R.string.ui_first_200_matching_pages) : getString(R.string.ui_matching_pages))
                .setItems(results.stream().map(i -> getString(R.string.ui_page) + (i + 1)).toArray(String[]::new),
                        (d, i) -> showMatch(i))
                .setNegativeButton(getString(R.string.ui_close), null).show();
    }

    private void updateSearchBar() {
        searchBar.setVisibility(!fullscreen && (searching || !results.isEmpty()) ? View.VISIBLE : View.GONE);
        resultCount.setEnabled(!results.isEmpty());
        resultCount.setText(searching ? getString(R.string.reader_searching) : results.isEmpty() ? ""
                : getString(R.string.reader_result, match + 1, results.size(), results.get(match) + 1));
        earlier.setEnabled(results.size() > 1);
        later.setEnabled(results.size() > 1);
    }

    private void setFullscreen(boolean value) {
        fullscreen = value;
        updateSearchBar();
        toolbar.setVisibility(value ? View.GONE : View.VISIBLE);
        readerDock.setVisibility(value ? View.GONE : View.VISIBLE);
        updateDock();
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

    private final androidx.activity.result.ActivityResultLauncher<Intent> openPicker =
            registerForActivityResult(new androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult(),
                    r->handleDocumentResult(OPEN,r.getResultCode(),r.getData()));
    private final androidx.activity.result.ActivityResultLauncher<Intent> savePicker =
            registerForActivityResult(new androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult(),
                    r->handleDocumentResult(SAVE,r.getResultCode(),r.getData()));

    private void pickDocument() {
        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("application/pdf").addCategory(Intent.CATEGORY_OPENABLE);
        try { openPicker.launch(picker); }
        catch (android.content.ActivityNotFoundException failure) { fail(getString(R.string.ui_a_file_picker_is_unavailable_on_this)); }
    }

    private Uri sharedUri() {
        return androidx.core.content.FileProvider.getUriForFile(this, getPackageName() + ".files", document, name);
    }

    private void share() {
        Intent intent = new Intent(Intent.ACTION_SEND).setType("application/pdf").putExtra(Intent.EXTRA_STREAM, sharedUri());
        intent.setClipData(android.content.ClipData.newRawUri(name, sharedUri()));
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try { startActivity(Intent.createChooser(intent, getString(R.string.reader_ui_share))); }
        catch (android.content.ActivityNotFoundException failure) { toast(getString(R.string.ui_no_app_is_available_to_share_pdfs)); }
    }

    private void saveCopy() {
        try { savePicker.launch(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/pdf")
                .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE, name)); }
        catch (android.content.ActivityNotFoundException failure) { toast(getString(R.string.ui_a_save_picker_is_unavailable_on_this)); }
    }

    private void handleDocumentResult(int request, int result, Intent data) {
        if (result != RESULT_OK || data == null || data.getData() == null) {
            if (request == OPEN && !ready) status.setText(R.string.choose_reader);
            return;
        }
        if (request == OPEN) importDocument(data.getData(), null);
        if (request == SAVE && ready) {
            Uri destination = data.getData();
            if (!"content".equals(destination.getScheme())) { toast(getString(R.string.ui_choose_another_save_location)); return; }
            Workspace.Item item = new Workspace.Item(name, document, document.length(), pageCount);
            worker.execute(() -> {
                try {
                    var verification = DocumentAccess.save(getContentResolver(), item, destination);
                    runOnUiThread(() -> toast(switch (verification) {
                        case VERIFIED -> getString(R.string.ui_pdf_copy_saved);
                        case UNREADABLE -> getString(R.string.ui_copy_written_this_location_did_not_allow);
                        case MISMATCH -> getString(R.string.ui_copy_differs_from_the_original_try_a);
                    }));
                } catch (IOException | RuntimeException failure) {
                    runOnUiThread(() -> toast(getString(R.string.ui_save_failed_the_destination_may_contain_a)));
                }
            });
        }
    }

    private void print() {
        var manager = getSystemService(android.print.PrintManager.class);
        if (manager == null) { toast(getString(R.string.ui_printing_is_unavailable)); return; }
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
                    } catch (IOException | RuntimeException failure) { callback.onWriteFailed(getString(R.string.ui_could_not_print_this_pdf)); }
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
        state.putBoolean("invert", inverted);
        state.putString("bookmarks", android.text.TextUtils.join(",", bookmarks));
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
        closeStrip();
        closeBrowser();
        searchWorker.cancel();
        generation++;
        clearPages();
        worker.finish(this::closeRenderer);
        super.onDestroy();
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    private final class PageView extends View {
        private final android.graphics.ColorMatrixColorFilter negative = new android.graphics.ColorMatrixColorFilter(
                new float[]{-1,0,0,0,255, 0,-1,0,0,255, 0,0,-1,0,255, 0,0,0,1,0});
        private final android.graphics.RectF area = new android.graphics.RectF();
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final android.widget.OverScroller scroller = new android.widget.OverScroller(ReaderActivity.this);
        private final ScaleGestureDetector scale;
        private final GestureDetector gestures;
        private double[] ratios = {}, tops = {};
        private double position, totalHeight;
        private int requestedPage = -1;
        private boolean alignJump;
        private float zoom = 1, panX;
        private boolean scaling;

        private final Paint highlight = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Rect selectionRect = new android.graphics.Rect();
        private TextMap selected;
        private int selectedPage = -1, drag, anchorFirst, anchorLast;
        private volatile int selectionId;
        private android.view.ActionMode actions;
        private float offsetX, offsetY, lastTouchX, lastTouchY;
        private boolean holding, fingerDown, tapClearsSelection;

        private int firstPage() { return columns==2 ? page-page%2 : page; }
        private int lastPage() { return Math.min(firstPage()+columns-1,ratios.length-1); }
        private float gutter() { return columns==2 && lastPage()>firstPage() ? dp(8) : 0; }
        private float sheetWidth() {
            if (columns==0 || ratios.length==0) return paperWidth();
            return ReaderLayout.fitWidth(paperWidth()-gutter(),getHeight()-dp(24),
                    ratios[firstPage()],ratios[lastPage()],lastPage()>firstPage());
        }
        private float groupWidth() { return gutter()==0 ? sheetWidth() : 2*sheetWidth()+gutter(); }
        private float leftEdge(int i) {
            return (getWidth()-groupWidth()*zoom)/2 + panX +
                    (columns==2 && i>firstPage() ? (sheetWidth()+gutter())*zoom : 0);
        }
        private float panY;
        private final android.graphics.ColorMatrixColorFilter warm = new android.graphics.ColorMatrixColorFilter(
                new float[]{.96f,0,0,0,10, 0,.90f,0,0,6, 0,0,.74f,0,2, 0,0,0,1,0});
        private float downX, downY;
        private boolean swipe;
        private float topEdge(int i) { return columns==0 ? (float)((tops[i]-position)*zoom) : (getHeight()-pageHeight(i))/2 + panY; }
        private float pageHeight(int i) { return (float)(ratios[i]*sheetWidth()*zoom); }

        private float spreadHeight() { return Math.max(pageHeight(firstPage()),pageHeight(lastPage())); }

        private double spreadProgress() {
            float width=sheetWidth()*zoom;
            for(int i=lastPage();i>=firstPage();i--) {
                float x=leftEdge(i), y=topEdge(i), height=pageHeight(i);
                if(x<getWidth() && x+width>0 && y<getHeight() && y+height>0)
                    return ReaderLayout.pageProgress(i,getWidth()-x,getHeight()-y,width,height);
            }
            return firstPage();
        }

        private boolean dismissSelection() {
            boolean active = selected != null || holding;
            selectionId++;
            selected = null;
            selectedPage = -1;
            holding = false;
            drag = 0;
            if (actions != null) actions.finish();
            invalidate();
            return active;
        }

        private void beginSelection(MotionEvent event) {
            if (!ready || scaling || tops.length == 0 || stopped) return;
            float x = event.getX(), y = event.getY();
            int i = columns==0 ? pageAt(position + y/zoom) :
                    x>=leftEdge(lastPage()) ? lastPage() : firstPage();
            float w = sheetWidth()*zoom, h = pageHeight(i);
            float u = (x-leftEdge(i))/w, v = (y-topEdge(i))/h;
            if (u < 0 || u > 1 || v < 0 || v > 1 || pages.get(i) == null) return;
            dismissSelection();
            holding = true;
            lastTouchX = x;
            lastTouchY = y;
            int id = selectionId;
            File source = document;
            searchWorker.execute(() -> {
                if (closed || id != selectionId) return;
                int error = R.string.copy_empty;
                try (PDDocument pdf = PDDocument.load(source,
                        com.tom_roush.pdfbox.io.MemoryUsageSetting.setupTempFileOnly().setTempDir(getCacheDir()))) {
                    TextMap map = PageText.positions(pdf, i);
                    int hit = map.nearest(u,v,w,h,dp(7));
                    if (hit >= 0) map.selectWord(hit);
                    if (!map.glyphs.isEmpty()) {
                        runOnUiThread(() -> {
                            if (closed || id != selectionId || source != document || !ready) { return; }
                            if (hit < 0) { dismissSelection(); return; }
                            selected = map;
                            selectedPage = i;
                            anchorFirst = map.first;
                            anchorLast = map.last;
                            performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
                            extend(lastTouchX,lastTouchY);
                            if (!fingerDown) finishDrag();
                        });
                        return;
                    }
                } catch (SecurityException denied) { error = R.string.copy_denied; }
                catch (PageText.TooLong large) { error = R.string.copy_large; }
                catch (IOException | RuntimeException failure) { error = R.string.copy_failed; }
                int message = error;
                runOnUiThread(() -> {
                    if (!closed && id == selectionId) { dismissSelection(); toast(getString(message)); }
                });
            });
        }

        private float handleX(boolean start) {
            var g = selected.glyphs.get(start ? selected.first : selected.last);
            float edge = switch (g.angle()) {
                case 180 -> start ? g.right() : g.left();
                case 90 -> g.left();
                case 270 -> g.right();
                default -> start ? g.left() : g.right();
            };
            return leftEdge(selectedPage)+edge*sheetWidth()*zoom;
        }

        private float handleY(boolean start) {
            var g = selected.glyphs.get(start ? selected.first : selected.last);
            float edge = switch (g.angle()) {
                case 90 -> start ? g.top() : g.bottom();
                case 270 -> start ? g.bottom() : g.top();
                case 180 -> g.top();
                default -> g.bottom();
            };
            return topEdge(selectedPage)+edge*pageHeight(selectedPage);
        }

        private void drawSelection(Canvas canvas) {
            float w = sheetWidth()*zoom, h = pageHeight(selectedPage);
            float x = leftEdge(selectedPage), y = topEdge(selectedPage);
            highlight.setColor(inverted ? 0x805acfff : 0x665399ff);
            for (int j=selected.first; j<=selected.last; j++) {
                var g = selected.glyphs.get(j);
                canvas.drawRect(x+w*g.left(),y+h*g.top(),x+w*g.right(),y+h*g.bottom(),highlight);
            }
            highlight.setColor(0xff176de0);
            for (int n=0;n<2;n++) {
                float hx=handleX(n==0), hy=handleY(n==0);
                canvas.drawRect(hx-dp(1),hy-dp(5),hx+dp(1),hy+dp(9),highlight);
                canvas.drawCircle(hx,hy+dp(9),dp(8),highlight);
            }
        }

        private void extend(float x,float y) {
            float w=sheetWidth()*zoom,h=pageHeight(selectedPage);
            int at=selected.nearest((x-leftEdge(selectedPage))/w,(y-topEdge(selectedPage))/h,w,h,Float.MAX_VALUE);
            if (at < 0) return;
            if (drag == 1) selected.first=Math.min(at,selected.last);
            else if (drag == 2) selected.last=Math.max(at,selected.first);
            else {
                selected.first=Math.min(anchorFirst,at);
                selected.last=Math.max(anchorLast,at);
            }
            invalidate();
        }

        private void finishDrag() {
            holding=false;
            drag=0;
            var g=selected.glyphs.get(selected.first);
            int x=Math.round(handleX(true)), y=Math.round(topEdge(selectedPage)+g.top()*pageHeight(selectedPage));
            selectionRect.set(Math.max(0,x-dp(8)),Math.max(0,y),Math.min(getWidth(),x+dp(48)),
                    Math.round(topEdge(selectedPage)+g.bottom()*pageHeight(selectedPage))+dp(18));
            if (actions!=null) { actions.invalidateContentRect(); actions.hide(0); return; }
            actions=startActionMode(new android.view.ActionMode.Callback2() {
                @Override public boolean onCreateActionMode(android.view.ActionMode mode, android.view.Menu menu) {
                    menu.add(0,android.R.id.copy,0,android.R.string.copy)
                            .setShowAsAction(android.view.MenuItem.SHOW_AS_ACTION_IF_ROOM);
                    return true;
                }
                @Override public boolean onPrepareActionMode(android.view.ActionMode mode, android.view.Menu menu) { return false; }
                @Override public boolean onActionItemClicked(android.view.ActionMode mode, android.view.MenuItem item) {
                    if (selected == null || item.getItemId()!=android.R.id.copy) return false;
                    copySelection(selected.selected());
                    mode.finish();
                    return true;
                }
                @Override public void onDestroyActionMode(android.view.ActionMode mode) {
                    if (mode==actions) { actions=null; dismissSelection(); }
                }
                @Override public void onGetContentRect(android.view.ActionMode mode,View view,android.graphics.Rect out) {
                    out.set(selectionRect);
                }
            },android.view.ActionMode.TYPE_FLOATING);
        }

        private boolean selectionTouch(MotionEvent event) {
            int action=event.getActionMasked();
            float x=event.getX(), y=event.getY();
            if (action==MotionEvent.ACTION_DOWN) {
                fingerDown=true;
                tapClearsSelection=selected!=null || holding;
                if (selected!=null) {
                    double a=Math.hypot(x-handleX(true),y-handleY(true)-dp(9));
                    double b=Math.hypot(x-handleX(false),y-handleY(false)-dp(9));
                    if (Math.min(a,b)<=dp(22)) {
                        drag=a<=b?1:2;
                        offsetX=handleX(drag==1)-x;
                        offsetY=handleY(drag==1)-y-dp(3);
                        if (actions!=null) actions.hide(3000);
                        return true;
                    }
                }
                dismissSelection();
            }
            if (action==MotionEvent.ACTION_UP || action==MotionEvent.ACTION_CANCEL) fingerDown=false;
            if (action==MotionEvent.ACTION_CANCEL || action==MotionEvent.ACTION_POINTER_DOWN) {
                dismissSelection();
                return false;
            }
            if (!holding && drag==0) return false;
            if (action==MotionEvent.ACTION_MOVE) {
                lastTouchX=x; lastTouchY=y;
                if (selected!=null) extend(x+(drag==0?0:offsetX),y+(drag==0?0:offsetY));
            }
            if (action==MotionEvent.ACTION_UP && selected!=null) finishDrag();
            return true;
        }

        PageView() {
            super(ReaderActivity.this);
            scale = new ScaleGestureDetector(ReaderActivity.this, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                @Override public boolean onScaleBegin(ScaleGestureDetector detector) {
                    scaling = true;
                    scroller.forceFinished(true);
                    return true;
                }
                @Override public boolean onScale(ScaleGestureDetector detector) {
                    changeZoom(Math.max(1, Math.min(5, zoom * detector.getScaleFactor())), detector.getFocusX(), detector.getFocusY());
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
                    if (columns!=0) {
                        panX -= dx;
                        panY -= dy;
                        clamp();
                        updateProgress();
                        invalidate();
                        return true;
                    }
                    if (dy != 0) requestedPage = -1;
                    position += dy / zoom;
                    panX -= dx;
                    clamp();
                    viewportChanged();
                    return true;
                }
                @Override public boolean onDoubleTap(MotionEvent event) {
                    changeZoom(zoom > 1 ? 1 : 2.5f, event.getX(), event.getY());
                    clearPages();
                    viewportChanged();
                    return true;
                }
                @Override public void onLongPress(MotionEvent event) {
                    beginSelection(event);
                }
                @Override public boolean onSingleTapConfirmed(MotionEvent event) { return tapClearsSelection || performClick(); }
                @Override public boolean onFling(MotionEvent first, MotionEvent last, float vx, float vy) {
                    if (scaling || columns!=0) return true;
                    scroller.fling(0, (int) position, 0, (int) (-vy / zoom), 0, 0, 0, (int) maxScroll());
                    postInvalidateOnAnimation();
                    return true;
                }
            });
        }

        void setPages(double[] values) {
            requestedPage = -1;
            alignJump = false;
            zoom = 1;
            panX = 0;
            panY = 0;
            position = 0;
            ratios = values;
            calculatePages();
        }

        boolean measured(int index, double ratio) {
            if (ratios[index] == ratio) return false;
            int anchor = pageAt(position);
            double previous = position;
            position = ReaderLayout.correct(tops, ratios, index, ratio, anchor, position, paperWidth());
            totalHeight = tops[tops.length-1] + paperWidth()*ratios[ratios.length-1] + dp(12);
            alignRequestedPage();
            clamp();
            if (position != previous) scroller.forceFinished(true);
            return true;
        }

        void capture(Bundle state) {
            if (tops.length == 0) return;
            state.putInt("viewport_columns",columns);
            state.putFloat("zoom",zoom);
            if (columns!=0) {
                state.putFloat("pan_fraction",panX/(groupWidth()*zoom));
                state.putFloat("pan_y_fraction",panY/Math.max(1,spreadHeight()));
                return;
            }
            int anchor = pageAt(position);
            state.putInt("anchor_page", anchor);
            state.putFloat("anchor_offset", (float) ((position - tops[anchor])
                    / (paperWidth() * ratios[anchor] + dp(12))));
            state.putFloat("pan_fraction", panX / paperWidth());
        }

        void restore(Bundle state) {
            if (tops.length==0 || (columns==0 && !state.containsKey("anchor_page"))
                    || (columns!=0 && state.getInt("viewport_columns",-1)!=columns)) { jump(page); return; }
            int anchor = Math.max(0, Math.min(tops.length - 1, state.getInt("anchor_page")));
            float savedZoom = state.getFloat("zoom", 1);
            float offset = state.getFloat("anchor_offset", 0);
            float pan = state.getFloat("pan_fraction", 0);
            zoom = Float.isFinite(savedZoom) ? Math.max(1, Math.min(5, savedZoom)) : 1;
            alignJump = false;
            requestedPage = page;
            if(columns!=0) {
                panX=ReaderLayout.restorePan(pan,groupWidth()*zoom);
                panY=ReaderLayout.restorePan(state.getFloat("pan_y_fraction",0),spreadHeight());
                clamp();
                viewportChanged();
                return;
            }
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
            dismissSelection();
            scroller.forceFinished(true);
            if (columns!=0) {
                panX = panY = 0;
                zoom = 1;
            }
            requestedPage = target;
            alignJump = true;
            alignRequestedPage();
            clamp();
            viewportChanged();
        }

        private void alignRequestedPage() {
            if (columns==0 && alignJump && requestedPage>=0 && requestedPage<tops.length)
                position = ReaderLayout.jumpPosition(tops[requestedPage],dp(12),zoom,maxScroll());
        }

        void reset() {
            changeZoom(1, getWidth()/2f, 0);
            panX = 0;
            requestedPage = page;
            alignJump = true;
            alignRequestedPage();
            clamp();
            clearPages();
            viewportChanged();
        }

        private void changeZoom(float value, float focusX, float focusY) {
            panX = ReaderLayout.zoomPan(panX, getWidth()/2f, focusX, zoom, value);
            if (columns!=0) {
                panY = ReaderLayout.zoomPan(panY,getHeight()/2f,focusY,zoom,value);
                zoom = value;
                clamp();
                invalidate();
                return;
            }
            requestedPage = -1;
            double focus = position + focusY / zoom;
            zoom = value;
            position = focus - focusY / zoom;
            clamp();
            invalidate();
        }

        private double maxScroll() { return Math.max(0, totalHeight - getHeight() / zoom); }

        private void clamp() {
            position = Math.max(0, Math.min(maxScroll(), position));
            if (columns!=0 && ratios.length>0) {
                float yLimit=Math.max(0,(Math.max(pageHeight(firstPage()),pageHeight(lastPage()))-getHeight())/2);
                panY=Math.max(-yLimit,Math.min(yLimit,panY));
            }
            float limit = Math.max(0, (groupWidth() * zoom - getWidth()) / 2);
            panX = Math.max(-limit, Math.min(limit, panX));
        }

        private int pageAt(double offset) {
            return ReaderLayout.pageAt(tops, offset);
        }

        List<Integer> visiblePages() {
            if (columns!=0 && ratios.length>0) return firstPage()==lastPage() ?
                    List.of(firstPage()) : List.of(firstPage(),lastPage());
            return ReaderLayout.visible(tops, position, position + getHeight() / zoom);
        }

        private void updateProgress() {
            if (!ready || scrubbing) return;
            String label=progressLabel(page);
            if(label.contentEquals(indicator.getText())) return;
            indicator.setText(label);
            indicator.setContentDescription(getString(R.string.reader_progress_access,page+1,pageCount,percent(page)));
            if (android.os.Build.VERSION.SDK_INT>=30) seek.setStateDescription(label);
        }

        private void viewportChanged() {
            if (ready && tops.length > 0) {
                int current = columns!=0 ? page : ReaderLayout.current(tops, position, maxScroll(), dp(12), requestedPage);
                if (current != page) { page = current; controls(); }
                else updateProgress();
                if (!scaling) renderPage();
            }
            invalidate();
        }

        @Override public void computeScroll() {
            if (scroller.computeScrollOffset()) {
                requestedPage = -1;
                position = scroller.getCurrY();
                viewportChanged();
                postInvalidateOnAnimation();
            }
        }

        @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
            dismissSelection();
            int anchor = pageAt(position);
            boolean resize = oldW > dp(24) && w != oldW && tops.length > 0;
            double oldWidth = Math.max(1,oldW-dp(24));
            double offset = resize ? (position-tops[anchor])/(oldWidth*ratios[anchor]+dp(12)) : 0;
            calculatePages();
            if (resize) {
                position = ReaderLayout.resizePosition(tops,anchor,offset,paperWidth(),ratios[anchor],dp(12));
                panX *= (float)(paperWidth()/oldWidth);
                clearPages();
            }
            alignRequestedPage();
            clamp();
            post(this::viewportChanged);
        }

        @Override protected void onDraw(Canvas canvas) {
            if (tops.length == 0) return;
            paint.setColorFilter(inverted ? negative : comfort ? warm : null);
            float width = sheetWidth() * zoom;
            for (int i : visiblePages()) {
                float left = leftEdge(i);
                float top = topEdge(i);
                float height = pageHeight(i);
                area.set(left, top, left + width, top + height);
                paint.setColor(Color.WHITE);
                canvas.drawRect(area, paint);
                Bitmap rendered = pages.get(i);
                if (rendered != null) canvas.drawBitmap(rendered, null, area, paint);
                else {
                    paint.setColor(0xff746b80);
                    paint.setTextSize(dp(14));
                    canvas.drawText(failedPages.contains(i) ? getString(R.string.ui_page_unavailable) : getString(R.string.ui_page) + (i + 1),
                            left + dp(16), Math.max(dp(24), top + dp(30)), paint);
                }
            }
            if (selected != null) drawSelection(canvas);
        }

        // GestureDetector calls performClick only once a double tap has been ruled out.
        @android.annotation.SuppressLint("ClickableViewAccessibility")
        @Override public boolean onTouchEvent(MotionEvent event) {
            if (event.getActionMasked()==MotionEvent.ACTION_DOWN) {
                downX=event.getX();
                downY=event.getY();
                swipe=columns!=0 && zoom==1 && selected==null;
            }
            if (event.getPointerCount()>1 || holding || scaling) swipe=false;
            boolean wasHolding = holding;
            if (selectionTouch(event)) {
                if (wasHolding && event.getActionMasked()==MotionEvent.ACTION_UP) {
                    scale.onTouchEvent(event);
                    gestures.onTouchEvent(event);
                }
                return true;
            }
            scale.onTouchEvent(event);
            gestures.onTouchEvent(event);
            if (swipe && event.getActionMasked()==MotionEvent.ACTION_UP && zoom==1) {
                float distance=downX-event.getX();
                if (Math.abs(distance)>Math.max(dp(36),Math.abs(downY-event.getY())))
                    movePage(distance>0 ? 1 : -1);
            }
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

