package com.patram.pdf;

import android.content.*;
import android.graphics.Typeface;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

final class PatramDialog extends MaterialAlertDialogBuilder {
    private final PatramStyle colors;
    private final float density;
    private int px(int n) {return Math.round(n*density);}

    PatramDialog(Context context,PatramStyle style) {
        this(context, style, 0);
    }

    static PatramDialog preview(Context context, PatramStyle style) {
        return new PatramDialog(context, style, R.style.PatramPreviewWindow);
    }

    private PatramDialog(Context context, PatramStyle style, int theme) {
        super(context, theme);
        fullscreen = theme == R.style.PatramPreviewWindow;
        colors=style;
        density=context.getResources().getDisplayMetrics().density;
        var shell=new GradientDrawable(GradientDrawable.Orientation.TL_BR,style.dark
                ?new int[]{0xff102421,0xff090e11,0xff10131d}
                :new int[]{0xffeafff7,0xfff8fbff,0xfff2efff});
        shell.setCornerRadius(px(30));
        shell.setStroke(px(1),style.dark?0xff325651:0xffc2ded7);
        setBackground(shell);
        if (fullscreen) configurePreview();
    }

    private final boolean fullscreen;
    private CharSequence previewTitle;
    private View previewBody;

    @Override public PatramDialog setTitle(int id) {
        return setTitle(getContext().getText(id));
    }

    @Override public PatramDialog setTitle(CharSequence title) {
        if (fullscreen) previewTitle = title;
        else super.setTitle(title);
        return this;
    }

    @Override public PatramDialog setView(View view) {
        if (fullscreen) previewBody = view;
        // Let AlertDialog detect text editors and configure the input method.
        super.setView(view);
        return this;
    }

    private void configurePreview() {

        setBackground(new ColorDrawable(colors.canvas));
        setBackgroundInsetStart(0);
        setBackgroundInsetEnd(0);
        setBackgroundInsetTop(0);
        setBackgroundInsetBottom(0);
    }

    @Override public androidx.appcompat.app.AlertDialog create() {
        var dialog = super.create();
        if (fullscreen) {
            dialog.setCanceledOnTouchOutside(false);
            dialog.setOnShowListener(ignored -> {
                layoutPreview(dialog);
                fillWindow(dialog);
            });
        }
        return dialog;
    }

    // Retain the dialog's actual buttons so validation, export and dismiss listeners survive.
    private void layoutPreview(androidx.appcompat.app.AlertDialog dialog) {
        var body = new FrameLayout(dialog.getContext());
        if (previewBody.getParent() instanceof ViewGroup parent) parent.removeView(previewBody);
        body.addView(previewBody,new FrameLayout.LayoutParams(-1,-1));
        var heading = new TextView(dialog.getContext());
        heading.setText(previewTitle);
        androidx.core.view.ViewCompat.setAccessibilityHeading(heading,true);
        var panel = new LinearLayout(dialog.getContext());
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackgroundColor(colors.canvas);
        heading.setPadding(px(PatramStyle.SECTION), px(14), px(PatramStyle.SECTION), px(10));
        heading.setTextSize(21);
        heading.setTypeface(Typeface.DEFAULT_BOLD);
        heading.setTextColor(colors.ink);
        heading.setMaxLines(2);
        heading.setEllipsize(android.text.TextUtils.TruncateAt.END);
        panel.addView(heading, new LinearLayout.LayoutParams(-1,-2));
        if (body.getChildAt(0) instanceof ScrollView scroll) {
            if (scroll.getChildAt(0) instanceof LinearLayout fields) {
                fields.setPadding(px(PatramStyle.SECTION),px(PatramStyle.GAP),px(PatramStyle.SECTION),px(PatramStyle.GAP));
                spaceControls(fields);
                for (int i=0;i<fields.getChildCount();i++) {
                    if (fields.getChildAt(i) instanceof LinearLayout row
                            && row.getOrientation()==LinearLayout.HORIZONTAL
                            && row.getChildAt(0) instanceof Button) spaceControls(row);
                }
            }
        } else body.setPadding(px(PatramStyle.SECTION),px(PatramStyle.GAP),px(PatramStyle.SECTION),px(PatramStyle.GAP));
        panel.addView(body, new LinearLayout.LayoutParams(-1,0,1));
        // Let the footer scroll independently if enlarged labels or the keyboard
        // would otherwise push the document off the screen.
        ScrollView footer = new ScrollView(dialog.getContext()) {
            @Override protected void onMeasure(int width, int height) {
                int cap = Math.max(px(56), MeasureSpec.getSize(height) / 2);
                super.onMeasure(width, MeasureSpec.makeMeasureSpec(cap,MeasureSpec.AT_MOST));
            }
        };
        footer.addView(actions(dialog.getContext(),colors,
                dialog.getButton(DialogInterface.BUTTON_NEGATIVE),
                dialog.getButton(DialogInterface.BUTTON_NEUTRAL),
                dialog.getButton(DialogInterface.BUTTON_POSITIVE)));
        panel.addView(footer,new LinearLayout.LayoutParams(-1,-2));
        dialog.setContentView(panel);
    }

    private void spaceControls(LinearLayout group) {
        var gap = new GradientDrawable();
        gap.setColor(0);
        gap.setSize(px(8),px(8));
        group.setDividerDrawable(gap);
        group.setShowDividers(LinearLayout.SHOW_DIVIDER_MIDDLE);
    }

    static LinearLayout actions(Context context, PatramStyle style, Button... buttons) {
        var row = new LinearLayout(context) {
            @Override protected void onMeasure(int width, int height) {
                int count = getChildCount();
                int available = MeasureSpec.getSize(width) - getPaddingLeft() - getPaddingRight();
                int gap = getPaddingTop();
                boolean stack = false;
                for (int i=0;i<count;i++) {
                    Button button = (Button)getChildAt(i);
                    int slot = (available-(count-1)*gap)/count - button.getPaddingLeft()-button.getPaddingRight();
                    if (button.getPaint().measureText(button.getText().toString()) > slot*1.65f) stack = true;
                }
                setOrientation(stack ? VERTICAL : HORIZONTAL);
                for (int i=0;i<count;i++) {
                    LayoutParams lp = (LayoutParams)getChildAt(i).getLayoutParams();
                    lp.width = stack ? -1 : 0;
                    lp.height = stack ? -2 : -1;
                    lp.weight = stack ? 0 : 1;
                    lp.topMargin = stack && i>0 ? gap : 0;
                    lp.setMarginStart(!stack && i>0 ? gap : 0);
                    lp.resolveLayoutDirection(getLayoutDirection());
                }
                super.onMeasure(width,height);
            }
        };
        float density = context.getResources().getDisplayMetrics().density;
        int gap = Math.round(PatramStyle.GAP*density), edge = Math.round(PatramStyle.SECTION*density);
        row.setPadding(edge,gap,edge,Math.round(14*density));
        row.setBackgroundColor(style.canvas);
        row.setGravity(Gravity.CENTER_VERTICAL);
        int[][] states = {{-android.R.attr.state_enabled}, {}};
        for (int i=0; i<buttons.length; i++) {
            Button button = buttons[i];
            if (button == null || button.getVisibility() == View.GONE) continue;
            if (button.getParent() instanceof ViewGroup parent) parent.removeView(button);
            boolean primary = i == buttons.length-1;
            button.setAllCaps(false);
            button.setSingleLine(false);
            button.setEllipsize(null);
            button.setGravity(Gravity.CENTER);
            button.setMinWidth(0);
            button.setMinimumWidth(0);
            button.setMinHeight(Math.round(PatramStyle.TOUCH*density));
            button.setMinimumHeight(Math.round(PatramStyle.TOUCH*density));
            button.setTextSize(14);
            button.setLetterSpacing(0);
            button.setTextColor(new android.content.res.ColorStateList(states,
                    new int[]{style.disabled,primary ? style.onAccent : style.accent}));
            var shape = new GradientDrawable();
            shape.setCornerRadius(PatramStyle.BUTTON_RADIUS*density);
            shape.setColor(new android.content.res.ColorStateList(states,
                    new int[]{style.inactive,primary ? style.accent : style.control}));
            button.setBackgroundTintList(null);
            button.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(
                    0x24888888),shape,null));
            button.setPadding(gap,gap,gap,gap);
            var params = new LinearLayout.LayoutParams(0,-1,1);
            if (row.getChildCount()>0) params.setMarginStart(gap);
            row.addView(button,params);
        }
        return row;
    }

    static void fillWindow(android.app.Dialog dialog) {
        Window window = dialog.getWindow();
        if (window == null) return;
        window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        if (dialog instanceof androidx.appcompat.app.AlertDialog) {
            androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false);
            var content = window.findViewById(android.R.id.content);
            androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(content, (view, insets) -> {
                var safe = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.displayCutout()
                        | androidx.core.view.WindowInsetsCompat.Type.ime());
                view.setPadding(safe.left, safe.top, safe.right, safe.bottom);
                return insets;
            });
            androidx.core.view.ViewCompat.requestApplyInsets(content);
        }
        var controller = androidx.core.view.WindowCompat.getInsetsController(window, window.getDecorView());
        controller.setSystemBarsBehavior(androidx.core.view.WindowInsetsControllerCompat
                .BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        controller.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars());
    }

    @Override public PatramDialog setItems(CharSequence[] labels,DialogInterface.OnClickListener listener) {
        return options(labels,i->true,listener);
    }

    PatramDialog options(CharSequence[] labels,java.util.function.IntPredicate enabled,
                          DialogInterface.OnClickListener listener) {
        setAdapter(new BaseAdapter(){
            public int getCount(){return labels.length;}
            public Object getItem(int i){return labels[i];}
            public long getItemId(int i){return i;}
            public boolean areAllItemsEnabled(){return false;}
            public boolean isEnabled(int i){return enabled.test(i);}
            public View getView(int i,View recycled,ViewGroup parent) {
                var row=new LinearLayout(parent.getContext());
                row.setPadding(px(PatramStyle.PADDING),px(3),px(PatramStyle.PADDING),px(3));
                var tile=new LinearLayout(parent.getContext());
                tile.setGravity(Gravity.CENTER_VERTICAL);
                tile.setMinimumHeight(px(54));
                tile.setPadding(px(14),px(10),px(14),px(10));
                var bg=new GradientDrawable();
                bg.setColor(colors.dark?0xff182326:0xffffffff);
                bg.setCornerRadius(px(18));
                bg.setStroke(px(1),colors.outline);
                tile.setBackground(bg);
                tile.setForeground(new RippleDrawable(android.content.res.ColorStateList.valueOf(0x335be5bd),null,bg.getConstantState().newDrawable()));
                var stripe=new View(parent.getContext());
                var marker=new GradientDrawable();
                marker.setCornerRadius(px(3));
                int[] accents=colors.dark?new int[]{0xff68f2bf,0xffb8a3ff,0xffffbb76,0xff70d7ff}
                        :new int[]{0xff008366,0xff7251ce,0xffbf5421,0xff1872ae};
                marker.setColor(isEnabled(i)?accents[i%4]:colors.disabled);
                stripe.setBackground(marker);
                tile.addView(stripe,new LinearLayout.LayoutParams(px(4),px(22)));
                var label=new TextView(parent.getContext());
                label.setText(labels[i]);
                label.setTextColor(isEnabled(i)?colors.ink:colors.disabled);
                label.setTextSize(16);
                label.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
                label.setPadding(px(PatramStyle.INSET),0,px(PatramStyle.GAP),0);
                tile.addView(label,new LinearLayout.LayoutParams(0,-2,1));
                var arrow=new TextView(parent.getContext());
                arrow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                arrow.setText("›");
                arrow.setTextSize(22);
                arrow.setTextColor(colors.muted);
                tile.addView(arrow);
                row.addView(tile,new LinearLayout.LayoutParams(-1,-2));
                return row;
            }
        },listener);
        return this;
    }
}
