package com.patram.pdf;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import java.util.List;
import java.util.function.Consumer;

final class HomePanel {
    record Recent(Uri uri, java.io.File staged, String name, int pages, long size, Bitmap thumbnail) {}
    private final Context context;
    private final PatramStyle style;
    private final SharedPreferences prefs;
    private final Consumer<HomeTool> launch;
    private final Consumer<Recent> select;
    private final List<Recent> files;
    private final List<HomeTool> favorites;
    private final LinearLayout grid, recent, tabs;
    private final TextView hint;
    private boolean frequent, busy;
    private int count;
    private final int[] palette = {0xffd6c7ff,0xffbcefcf,0xffffd1b6,0xffbde7ff,
            0xffffccdd,0xffffe39b,0xffc5d9ff,0xffc6f5e4};

    HomePanel(LinearLayout parent, PatramStyle style, List<Recent> files,
              Consumer<HomeTool> launch, Consumer<Recent> select) {
        context = parent.getContext();
        this.style = style;
        this.files = files;
        this.launch = launch;
        this.select = select;
        prefs = context.getSharedPreferences("home", Context.MODE_PRIVATE);
        favorites = HomeTool.favorites(prefs.getString("favorites", null));
        heading(parent, context.getString(R.string.ui_my_tools), context.getString(R.string.ui_customize), () -> catalog(true, false));
        tabs = row();
        HorizontalScrollView tabStrip = new HorizontalScrollView(context);
        tabStrip.addView(tabs);
        parent.addView(tabStrip);
        grid = column();
        parent.addView(grid);
        hint = text("", 12, style.muted);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0,dp(9),0,0);
        parent.addView(hint);
        heading(parent, context.getString(R.string.ui_recent_files), context.getString(R.string.ui_see_all), this::history);
        recent = column();
        parent.addView(recent);
    }

    private int dp(int size) { return Math.round(size * context.getResources().getDisplayMetrics().density); }
    private LinearLayout row() {
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        return row;
    }
    private LinearLayout column() {
        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        return column;
    }
    private TextView text(String label, int size, int color) {
        TextView t = new TextView(context);
        t.setText(label);
        t.setTextSize(size);
        t.setTextColor(color);
        return t;
    }
    private GradientDrawable fill(int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        return shape;
    }
    private TextView action(String title, Runnable click) {
        Button t = new Button(context, null, android.R.attr.borderlessButtonStyle);
        t.setText(title);
        t.setAllCaps(false);
        t.setTextSize(13);
        t.setLetterSpacing(0);
        t.setTextColor(style.accent);
        t.setMinimumWidth(0);
        t.setMinWidth(0);
        t.setMinHeight(dp(PatramStyle.TOUCH));
        t.setPadding(dp(6),0,dp(6),0);
        t.setOnClickListener(v -> { if (!busy) click.run(); });
        return t;
    }
    private void heading(LinearLayout parent, String label, String link, Runnable click) {
        LinearLayout row = row();
        TextView title = text(label,19,style.ink);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setLetterSpacing(-.025f);
        if (android.os.Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
        row.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        row.addView(action(link,click));
        parent.addView(row);
    }

    void remember(Recent file) {
        if (!enabled()) return;
        files.removeIf(old -> old.uri().equals(file.uri()));
        files.add(0,file);
        if (files.size()>12) files.remove(files.size()-1);
    }
    private boolean enabled() { return prefs.getBoolean("showRecent",true); }

    void update(boolean busy, int pdfCount, boolean images) {
        this.busy = busy;
        count = pdfCount;
        hint.setText(images ? context.getString(R.string.ui_tap_back_to_pdfs_to_return_to)
                : count == 0 ? context.getString(R.string.ui_select_a_pdf_to_enable_document_tools)
                : count == 1 ? context.getString(R.string.ui_use_manage_to_add_pdfs_for_merging)
                : context.getString(R.string.ui_keep_one_pdf_selected_to_edit_its));
        shortcuts();
        refreshFiles();
    }
    private void refreshFiles() {
        recent.removeAllViews();
        if (!enabled()) recent.addView(action(context.getString(R.string.ui_enable_recent_files), this::history));
        else if (files.isEmpty()) recent.addView(text(context.getString(R.string.ui_pdfs_you_select_this_session_will_appear),14,style.muted));
        else for (Recent file : files.subList(0,Math.min(3,files.size()))) addFile(recent,file,null);
    }

    private void chip(LinearLayout bar, String name, boolean active, Runnable click) {
        TextView t = action(name,click);
        t.setBackground(fill(active ? (style.dark ? 0xffc3f593 : 0xff153e33) : style.control, 24));
        t.setTextColor(active ? (style.dark ? 0xff173628 : 0xffffffff) : style.ink);
        t.setSelected(active);
        t.setMinHeight(dp(PatramStyle.TOUCH));
        t.setPadding(dp(PatramStyle.INSET),dp(7),dp(PatramStyle.INSET),dp(7));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2,-2);
        lp.setMarginEnd(dp(6));
        bar.addView(t,lp);
    }
    private void shortcuts() {
        tabs.removeAllViews();
        chip(tabs,context.getString(R.string.ui_favorites),!frequent,()->{ frequent=false; shortcuts(); });
        chip(tabs,context.getString(R.string.ui_frequent),frequent,()->{ frequent=true; shortcuts(); });
        chip(tabs,context.getString(R.string.ui_all_tools),false,()->catalog(false,false));
        grid.removeAllViews();
        List<HomeTool> list = frequent ? HomeTool.frequent(t -> prefs.getInt(t.name(),0)) : favorites;
        if (list.isEmpty()) {
            TextView empty = text(frequent ? context.getString(R.string.ui_tools_you_use_most_will_appear_here) : context.getString(R.string.ui_choose_customize_to_pin_up_to_eight),14,style.muted);
            empty.setPadding(0,dp(PatramStyle.PADDING),0,dp(PatramStyle.GAP));
            grid.addView(empty);
        }
        float scale = context.getResources().getConfiguration().fontScale;
        int columns = scale >= 1.6f ? 2 : scale > 1.15f ? 3 : 4;
        for (int i=0; i<list.size(); i+=columns) {
            LinearLayout line = row();
            line.setGravity(Gravity.TOP);
            line.setBaselineAligned(false);
            grid.addView(line);
            for (int j=0;j<columns;j++) {
                View view = i+j<list.size() ? tile(list.get(i+j)) : new Space(context);
                line.addView(view,new LinearLayout.LayoutParams(0,-2,1));
            }
        }
    }
    private ImageView icon(HomeTool tool, boolean available, int size) {
        ImageView image = new ImageView(context);
        image.setImageResource(ToolIcons.resource(tool));
        image.setColorFilter(available ? 0xff253437 : style.disabled);
        image.setBackground(fill(available ? palette[tool.ordinal()%palette.length]
                : style.dark ? 0xff232624 : 0xffe4e6e5, size/3));
        int inset=dp((size-24)/2);
        image.setPadding(inset,inset,inset,inset);
        return image;
    }
    private View tile(HomeTool tool) {
        boolean available = !busy && tool.available(count);
        LinearLayout box = column();
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(0,dp(PatramStyle.INSET),0,0);
        box.addView(icon(tool,available,52),new LinearLayout.LayoutParams(dp(52),dp(52)));
        TextView label = text(context.getString(tool.labelRes),12,available ? style.ink : style.muted);
        label.setGravity(Gravity.CENTER);
        label.setPadding(0,dp(5),0,0);
        box.addView(label);
        box.setContentDescription(context.getString(tool.titleRes) + (available || busy ? "" : ". " + context.getString(tool.requirementRes())));
        box.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        label.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        box.setOnClickListener(v -> run(tool));
        box.setEnabled(available);
        box.setFocusable(true);
        return box;
    }
    void run(HomeTool tool) {
        if (busy || !tool.available(count)) return;
        prefs.edit().putInt(tool.name(),Math.min(1000000,prefs.getInt(tool.name(),0)+1)).apply();
        if (frequent) shortcuts();
        launch.accept(tool);
    }

    void catalog(boolean customize, boolean focus) {
        if (busy) return;
        LinearLayout panel=column();
        panel.setPadding(dp(PatramStyle.PADDING),dp(6),dp(PatramStyle.PADDING),0);
        EditText search=new EditText(context);
        search.setSingleLine();
        search.setHint(context.getString(R.string.ui_search_pdf_tools));
        panel.addView(search);
        HorizontalScrollView strip=new HorizontalScrollView(context);
        LinearLayout filters=row();
        strip.addView(filters);
        panel.addView(strip);
        ScrollView scroll=new ScrollView(context);
        LinearLayout list=column();
        scroll.addView(list);
        panel.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        var dialog=new PatramDialog(context,style).setTitle(customize?context.getString(R.string.ui_customize_favorites):context.getString(R.string.ui_all_tools))
                .setView(panel).setPositiveButton(context.getString(R.string.ui_done),null).create();
        String[] category={"All"};
        Runnable refresh=()->{
            list.removeAllViews();
            for (HomeTool tool:HomeTool.values()) {
                if (!category[0].equals("All") && !category[0].equals(tool.category)) continue;
                String query=search.getText().toString();
                if (!ToolSearch.matches(tool.name,query) &&
                        !context.getString(tool.titleRes).toLowerCase(java.util.Locale.ROOT)
                                .contains(query.toLowerCase(java.util.Locale.ROOT))) continue;
                boolean available=tool.available(count);
                LinearLayout line=row();
                line.setPadding(0,dp(5),0,dp(5));
                line.addView(icon(tool,available || customize,40),new LinearLayout.LayoutParams(dp(40),dp(40)));
                TextView title=text(context.getString(tool.titleRes),14,available || customize ? style.ink : style.muted);
                title.setPadding(dp(10),dp(5),0,dp(5));
                LinearLayout caption=column();
                caption.addView(title);
                if (!available && !customize) {
                    TextView detail=text(context.getString(tool.requirementRes()),12,style.muted);
                    detail.setPadding(dp(10),0,0,0);
                    caption.addView(detail);
                }
                line.addView(caption,new LinearLayout.LayoutParams(0,-2,1));
                TextView star=action("",()->{});
                star.setTextSize(22);
                Runnable starState=()->{
                    boolean pinned=favorites.contains(tool);
                    star.setText(pinned?"★":"☆");
                    star.setContentDescription((pinned?context.getString(R.string.ui_unpin):context.getString(R.string.ui_pin))+context.getString(tool.titleRes));
                };
                starState.run();
                star.setOnClickListener(v->{
                    if (!favorites.remove(tool)) {
                        if (favorites.size()>=HomeTool.LIMIT) {
                            Toast.makeText(context,context.getString(R.string.ui_unpin_a_tool_first_you_can_pin),Toast.LENGTH_SHORT).show();
                            return;
                        }
                        favorites.add(tool);
                    }
                    prefs.edit().putString("favorites",android.text.TextUtils.join(",",favorites)).apply();
                    starState.run();
                    if (customize) frequent=false;
                    shortcuts();
                });
                line.addView(star,new LinearLayout.LayoutParams(dp(PatramStyle.TOUCH),-2));
                if (customize) line.setOnClickListener(v->star.performClick());
                else if (available) line.setOnClickListener(v->{ dialog.dismiss(); run(tool); });
                list.addView(line);
            }
            if (list.getChildCount()==0) list.addView(text(context.getString(R.string.ui_no_matching_tools_in_this_category),14,style.muted));
            scroll.scrollTo(0,0);
        };
        for (String group:List.of("All","Edit","Organize","Convert","More")) {
            chip(filters,group,group.equals("All"),()->{
                category[0]=group;
                for (int i=0;i<filters.getChildCount();i++) {
                    TextView tab=(TextView)filters.getChildAt(i);
                    boolean active=tab.getText().toString().equals(group);
                    tab.setSelected(active);
                    tab.setBackground(fill(active?style.accent:style.control,24));
                    tab.setTextColor(active?style.onAccent:style.ink);
                }
                refresh.run();
            });
        }
        search.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){}
            public void afterTextChanged(android.text.Editable s){ refresh.run(); }
        });
        refresh.run();
        dialog.show();
        var window=dialog.getWindow();
        if (window!=null) {
            window.setLayout(Math.min(dp(500),context.getResources().getDisplayMetrics().widthPixels),
                    (int)(context.getResources().getDisplayMetrics().heightPixels*.85f));
            window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE |
                    (focus ? android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
                           : android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN));
        }
        if (focus) search.requestFocus();
    }

    private void addFile(LinearLayout parent, Recent file, android.app.Dialog owner) {
        LinearLayout line=row();
        GradientDrawable bg=fill(style.surface,18);
        bg.setStroke(dp(1),style.outline);
        line.setBackground(bg);
        line.setPadding(dp(PatramStyle.INSET),dp(PatramStyle.GAP),dp(4),dp(PatramStyle.GAP));
        ImageView cover=new ImageView(context);
        if (file.thumbnail()!=null) cover.setImageBitmap(file.thumbnail());
        else { cover.setImageResource(R.drawable.tool_viewer); cover.setColorFilter(style.accent); }
        line.addView(cover,new LinearLayout.LayoutParams(dp(37),dp(PatramStyle.TOUCH)));
        LinearLayout meta=column();
        meta.setPadding(dp(PatramStyle.INSET),0,0,0);
        TextView name=text(file.name(),14,style.ink);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        name.setSingleLine();
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        meta.addView(name);
        meta.addView(text(ToolViews.pageSummary(context,file.pages(),file.size()),12,style.muted));
        line.addView(meta,new LinearLayout.LayoutParams(0,-2,1));
        Runnable pick=()->{ if(owner!=null)owner.dismiss(); select.accept(file); };
        line.setOnClickListener(v->{ if(!busy)pick.run(); });
        line.setEnabled(!busy);
        TextView more=action("⋮",()->new PatramDialog(context,style).setTitle(file.name())
                .setItems(new String[]{context.getString(R.string.ui_add_to_selection),context.getString(R.string.ui_remove_from_recents)},(dialog,i)->{
                    if (i==0) pick.run();
                    else {
                        files.remove(file);
                        if(owner!=null)owner.dismiss();
                        refreshFiles();
                    }
                }).show());
        more.setTextSize(22);
        more.setContentDescription(context.getString(R.string.ui_options_for)+file.name());
        line.addView(more,new LinearLayout.LayoutParams(dp(PatramStyle.TOUCH),-2));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
        lp.bottomMargin=dp(PatramStyle.GAP);
        parent.addView(line,lp);
    }

    private void history() {
        LinearLayout panel=column();
        panel.setPadding(dp(PatramStyle.PADDING),0,dp(PatramStyle.PADDING),0);
        var toggle=new com.google.android.material.materialswitch.MaterialSwitch(context);
        toggle.setText(R.string.show_recent_files);
        toggle.setChecked(enabled());
        panel.addView(toggle);
        panel.addView(text(context.getString(R.string.ui_only_pdfs_selected_in_this_session_appear),13,style.muted));
        ScrollView scroll=new ScrollView(context);
        LinearLayout list=column();
        scroll.addView(list);
        panel.addView(scroll);
        var dialog=new PatramDialog(context,style).setTitle(context.getString(R.string.ui_recent_files)).setView(panel)
                .setPositiveButton(context.getString(R.string.ui_done),null).setNeutralButton(context.getString(R.string.ui_clear_list),(d,i)->{files.clear();refreshFiles();}).create();
        for (Recent file:files) addFile(list,file,dialog);
        toggle.setOnCheckedChangeListener((v,on)->{
            prefs.edit().putBoolean("showRecent",on).apply();
            if (!on) {files.clear();list.removeAllViews();}
            refreshFiles();
        });
        dialog.show();
    }
}
