package com.patram.pdf;

import android.content.res.ColorStateList;
import com.google.android.material.button.MaterialButton;

final class NavigationIcon {
    static void apply(MaterialButton button, int icon, PatramStyle style) {
        int unit = Math.round(24 * button.getResources().getDisplayMetrics().density);
        button.setText(null);
        button.setPadding(0, 0, 0, 0);
        button.setInsetTop(0);
        button.setInsetBottom(0);
        button.setCornerRadius(unit);
        button.setIconResource(icon);
        button.setIconSize(unit);
        button.setIconPadding(0);
        button.setIconGravity(MaterialButton.ICON_GRAVITY_TEXT_START);
        int[][] states = {{-android.R.attr.state_enabled}, {}};
        button.setIconTint(new ColorStateList(states, new int[]{style.disabled, style.accent}));
        button.setBackgroundTintList(new ColorStateList(states, new int[]{style.inactive, style.control}));
        button.setStateListAnimator(null);
        button.setElevation(0);
    }
}
