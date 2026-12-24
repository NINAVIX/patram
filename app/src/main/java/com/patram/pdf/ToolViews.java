package com.patram.pdf;

import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.widget.*;
import com.google.android.material.button.MaterialButton;

/** Shared factories for editor and preview controls. */
class ToolViews {
    final MergeActivity host;
    final PatramStyle style;
    final ActivityWorker worker;

    ToolViews(MergeActivity host, PatramStyle style, ActivityWorker worker) {
        this.host = host;
        this.style = style;
        this.worker = worker;
    }

    final String pageSummary(int pages, long bytes) {
        return pageSummary(host,pages,bytes);
    }

    static String pageSummary(android.content.Context context, int pages, long bytes) {
        return context.getResources().getQuantityString(R.plurals.ui_page_size,pages,pages,
                android.text.format.Formatter.formatFileSize(context,bytes));
    }

    final String getString(int id, Object... args) {
        return args.length == 0 ? host.getString(id) : host.getString(id, args);
    }

    final void addSpaced(LinearLayout parent, View view, int height, int space) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        if (height > 0) view.setMinimumHeight(dp(height));
        params.topMargin = dp(space);
        parent.addView(view, params);
    }

    final int dp(float value) {
        return Math.round(value * host.getResources().getDisplayMetrics().density);
    }

    final TextView text(String value, int size, int color) {
        TextView view = new TextView(host);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        return view;
    }

    final GradientDrawable background(int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        return shape;
    }

    final Button button(String label, boolean primary, Runnable action) {
        MaterialButton button = new MaterialButton(host);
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
                new int[]{disabledText, primary ? style.onAccent : style.accent}));
        android.graphics.drawable.StateListDrawable fills = new android.graphics.drawable.StateListDrawable();
        fills.addState(states[0], background(disabledFill, PatramStyle.BUTTON_RADIUS));
        fills.addState(states[1], background(primary ? style.accent : style.control, PatramStyle.BUTTON_RADIUS));
        button.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(style.dark ? 0x32ffffff : 0x24000000), fills, null));
        button.setOnClickListener(view -> action.run());
        return button;
    }

    final LinearLayout toolFields() {
        LinearLayout fields = new LinearLayout(host);
        fields.setOrientation(LinearLayout.VERTICAL);
        fields.setPadding(dp(PatramStyle.SECTION), dp(PatramStyle.GAP), dp(PatramStyle.SECTION), dp(PatramStyle.GAP));
        return fields;
    }

    final android.widget.CheckBox markCheck(LinearLayout fields,int label) {
        var box=new com.google.android.material.checkbox.MaterialCheckBox(host);
        box.setText(label);
        fields.addView(box);
        return box;
    }

    final void previewArea(LinearLayout fields, View canvas) {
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

}
