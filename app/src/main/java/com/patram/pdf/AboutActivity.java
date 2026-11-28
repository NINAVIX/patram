package com.patram.pdf;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

public final class AboutActivity extends Activity {
    private boolean dark;
    private int ink, muted, accent, canvas, surface;
    private LinearLayout content;

    @Override protected void onCreate(Bundle state) {
        dark = getIntent().getBooleanExtra("dark", false);
        setTheme(dark ? R.style.PatramDarkTheme : R.style.PatramTheme);
        super.onCreate(state);
        ink = dark ? 0xfffaf7ff : 0xff20192d;
        muted = dark ? 0xffbfb7cb : 0xff645a72;
        accent = dark ? 0xffccb7ff : 0xff5b3894;
        canvas = dark ? Color.BLACK : 0xfffffaff;
        surface = dark ? 0xff17121e : Color.WHITE;
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(canvas);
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
        LinearLayout toolbar = new LinearLayout(this);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        toolbar.setPadding(dp(16), dp(8), dp(20), dp(8));
        MaterialButton back = new MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        back.setText("‹");
        back.setTextSize(26);
        back.setPadding(0, 0, 0, 0);
        back.setBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.TRANSPARENT));
        back.setContentDescription("Back");
        back.setOnClickListener(view -> finish());
        toolbar.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));
        LinearLayout.LayoutParams titleLayout = new LinearLayout.LayoutParams(-2, -2);
        titleLayout.setMarginStart(dp(20));
        toolbar.addView(text("About", 22, ink, true), titleLayout);
        root.addView(toolbar);
        ScrollView scroll = new ScrollView(this);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(20), dp(12), dp(20), dp(32));
        scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.VERTICAL);
        hero.setGravity(Gravity.CENTER);
        hero.setPadding(dp(24), dp(26), dp(24), dp(26));
        GradientDrawable heroBackground = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                dark ? new int[]{0xff251b38, 0xff16101f} : new int[]{0xffeadcff, 0xfff7edff});
        heroBackground.setCornerRadius(dp(28));
        hero.setBackground(heroBackground);
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.patram_icon);
        hero.addView(logo, new LinearLayout.LayoutParams(dp(88), dp(88)));
        TextView name = text("Patram", 30, ink, true);
        name.setPadding(0, dp(16), 0, dp(4));
        hero.addView(name);
        hero.addView(text("PDF tools, thoughtfully made.", 15, muted, false));
        String version;
        try { version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName; }
        catch (android.content.pm.PackageManager.NameNotFoundException exception) { version = ""; }
        TextView versionView = text("Version " + version, 12, accent, true);
        versionView.setPadding(dp(14), dp(8), dp(14), dp(8));
        LinearLayout.LayoutParams versionLayout = new LinearLayout.LayoutParams(-2, -2);
        versionLayout.topMargin = dp(16);
        hero.addView(versionView, versionLayout);
        content.addView(hero);

        section("About me");
        LinearLayout developer = card();
        LinearLayout identity = new LinearLayout(this);
        identity.setGravity(Gravity.CENTER_VERTICAL);
        ImageView developerLogo = new ImageView(this);
        developerLogo.setImageResource(R.drawable.ninavi_profile);
        developerLogo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        developerLogo.setContentDescription("NINAVI profile image");
        GradientDrawable profileShape = new GradientDrawable();
        profileShape.setColor(Color.TRANSPARENT);
        profileShape.setCornerRadius(dp(20));
        developerLogo.setBackground(profileShape);
        developerLogo.setClipToOutline(true);
        LinearLayout.LayoutParams profileLayout = new LinearLayout.LayoutParams(dp(62), dp(62));
        profileLayout.setMarginEnd(dp(20));
        identity.addView(developerLogo, profileLayout);
        identity.addView(text(getString(R.string.developer_name), 18, ink, true),
                new LinearLayout.LayoutParams(0, -2, 1));
        developer.addView(identity, new LinearLayout.LayoutParams(-1, -2));
        TextView bio = text(getString(R.string.developer_bio), 14, muted, false);
        bio.setPadding(0, dp(8), 0, dp(4));
        developer.addView(bio);
        addLink(developer, "Website", R.string.developer_url);

        section("Made for your documents");
        LinearLayout values = card();
        values.addView(text("On-device processing", 16, ink, true));
        TextView description = text("Work with local PDFs, keep your originals, and save a new copy. Every tool is available without an account or subscription.", 14, muted, false);
        description.setPadding(0, dp(8), 0, 0);
        values.addView(description);

        if (!getString(R.string.support_upi_id).trim().isEmpty()) {
            section("Support");
            LinearLayout support = card();
            GradientDrawable donationBackground = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    new int[]{0xffffc5de, 0xffffe2b1});
            donationBackground.setCornerRadius(dp(28));
            support.setBackground(donationBackground);
            support.setPadding(dp(22), dp(22), dp(22), dp(18));
            support.addView(text("Support Patram", 22, 0xff392035, true));
            TextView supportText = text("Help NINAVI keep building free PDF tools.", 14, 0xff664356, false);
            supportText.setPadding(0, dp(8), 0, dp(8));
            support.addView(supportText);
            MaterialButton donate = new MaterialButton(this);
            donate.setText("Donate with UPI  ↗");
            donate.setAllCaps(false);
            donate.setTextSize(16);
            donate.setTextColor(Color.WHITE);
            donate.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xffa91856));
            donate.setCornerRadius(dp(24));
            donate.setIconResource(R.drawable.donate_heart);
            donate.setIconTint(android.content.res.ColorStateList.valueOf(Color.WHITE));
            donate.setIconPadding(dp(10));
            donate.setOnClickListener(view -> donate());
            support.addView(donate, new LinearLayout.LayoutParams(-1, dp(56)));
            TextView upi = text(getString(R.string.support_upi_id) + "  ·  Tap to copy", 13, 0xff664356, false);
            upi.setGravity(Gravity.CENTER);
            upi.setMinHeight(dp(48));
            upi.setOnClickListener(view -> {
                getSystemService(android.content.ClipboardManager.class).setPrimaryClip(
                        android.content.ClipData.newPlainText("UPI ID", getString(R.string.support_upi_id)));
                android.widget.Toast.makeText(this, "UPI ID copied", android.widget.Toast.LENGTH_SHORT).show();
            });
            support.addView(upi);
        }
        if (!getString(R.string.youtube_url).trim().isEmpty()
                || !getString(R.string.community_url).trim().isEmpty()) {
            section("Social");
            LinearLayout social = card();
            if (!getString(R.string.youtube_url).trim().isEmpty()) {
                MaterialButton youtube = new MaterialButton(this);
                youtube.setBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.TRANSPARENT));
                youtube.setText("YouTube · @ninavi ↗");
                youtube.setAllCaps(false);
                youtube.setTextColor(accent);
                youtube.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
                youtube.setIconResource(R.drawable.youtube_logo);
                youtube.setIconTint(null);
                youtube.setIconSize(dp(28));
                youtube.setIconPadding(dp(12));
                youtube.setMinHeight(dp(52));
                youtube.setOnClickListener(view -> openLink(getString(R.string.youtube_url)));
                social.addView(youtube, new LinearLayout.LayoutParams(-1, -2));
            }
            addLink(social, "Join the community", R.string.community_url);
        }
        section("App");
        LinearLayout app = card();
        addLink(app, "Source code on GitHub", R.string.project_url);
        action(app, "Report a problem ↗", () -> reportProblem());
        action(app, "Open-source licenses", () -> new MaterialAlertDialogBuilder(this)
                .setTitle("Open-source licenses")
                .setItems(new String[]{"Patram · Apache 2.0", "PDFBox Android · Apache 2.0",
                        "Bouncy Castle", "Material Components · Apache 2.0",
                        "AndroidX · Apache 2.0"}, (dialog, index) -> {
                    if (index == 2) showLicense("Bouncy Castle", "BouncyCastle-LICENSE.html");
                    else showLicense(index == 1 ? "PDFBox Android" : "Apache License 2.0", "PdfBox-Android-LICENSE.txt");
                }).setNegativeButton("Close", null).show());
        TextView footer = text("Built with care for everyday paperwork.", 13, muted, false);
        footer.setGravity(Gravity.CENTER);
        footer.setPadding(0, dp(28), 0, 0);
        content.addView(footer);
        setContentView(root);
    }

    private void showLicense(String title, String asset) {
        try (var input = getAssets().open("notices/" + asset)) {
            java.util.Scanner scanner = new java.util.Scanner(input, StandardCharsets.UTF_8.name()).useDelimiter("\\A");
            String license = scanner.hasNext() ? scanner.next() : "";
            if (asset.endsWith(".html")) license = android.text.Html.fromHtml(license, 0).toString();
            new MaterialAlertDialogBuilder(this).setTitle(title).setMessage(license)
                    .setPositiveButton("Close", null).show();
        } catch (IOException exception) {
            new MaterialAlertDialogBuilder(this).setMessage("Could not open the license.")
                    .setPositiveButton("Close", null).show();
        }
    }

    private void addLink(LinearLayout parent, String label, int resource) {
        String url = getString(resource).trim();
        if (url.isEmpty()) return;
        action(parent, label + " ↗", () -> openLink(url));
    }

    private void reportProblem() {
        String version;
        try { version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName; }
        catch (android.content.pm.PackageManager.NameNotFoundException exception) { version = "Unknown"; }
        // Only basic app/device information is prefilled; documents and logs stay local.
        Uri report = Uri.parse(getString(R.string.issues_url)).buildUpon()
                .appendQueryParameter("app_version", version)
                .appendQueryParameter("android_version", android.os.Build.VERSION.RELEASE)
                .appendQueryParameter("device", android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL)
                .build();
        new MaterialAlertDialogBuilder(this).setTitle("Report a problem")
                .setMessage("Opens GitHub in your browser. A GitHub account is needed to submit a report. App version, Android version and device model are prefilled for you to review. Do not attach confidential documents or passwords.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Open GitHub", (dialog, which) -> openLink(report.toString())).show();
    }

    private void donate() {
        String address = getString(R.string.support_upi_id).trim();
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(24), dp(8), dp(24), dp(8));
        panel.addView(text("UPI ID: " + address, 16, ink, true));
        panel.addView(text("Choose an amount to open a payment app, or copy the ID and pay manually. Verify the recipient in your payment app.", 14, muted, false));
        com.google.android.material.textfield.TextInputLayout wrapper =
                new com.google.android.material.textfield.TextInputLayout(this);
        wrapper.setHint("Donation amount (INR)");
        com.google.android.material.textfield.TextInputEditText amount =
                new com.google.android.material.textfield.TextInputEditText(wrapper.getContext());
        amount.setInputType(android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
        amount.setSingleLine(true);
        amount.setText("1");
        wrapper.addView(amount);
        panel.addView(wrapper);
        MaterialButton pay = new MaterialButton(this);
        pay.setText("Pay by any UPI app");
        pay.setAllCaps(false);
        pay.setOnClickListener(view -> {
            try {
                String link = UpiPaymentRequest.build(address, getString(R.string.support_payee_name),
                        amount.getText().toString(), "Support " + getString(R.string.brand_name));
                wrapper.setError(null);
                launchUpiPayment(link);
            } catch (IllegalArgumentException exception) { wrapper.setError(exception.getMessage()); }
        });
        panel.addView(pay, new LinearLayout.LayoutParams(-1, dp(56)));
        panel.addView(text("This is a personal UPI ID. Some apps may reject payment links. If that happens, copy the ID and enter it directly in your UPI app. Patram cannot confirm payment status.", 12, muted, false));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(panel);
        new MaterialAlertDialogBuilder(this).setTitle("Donate with UPI").setView(scroll)
                .setNegativeButton("Close", null)
                .setPositiveButton("Copy UPI ID", (dialog, which) -> {
                    getSystemService(android.content.ClipboardManager.class).setPrimaryClip(
                            android.content.ClipData.newPlainText("UPI ID", address));
                    android.widget.Toast.makeText(this, "UPI ID copied. Open your payment app to continue.",
                            android.widget.Toast.LENGTH_LONG).show();
                }).show();
    }

    private void launchUpiPayment(String link) {
        Intent payment = new Intent(Intent.ACTION_VIEW, Uri.parse(link));
        if (getPackageManager().queryIntentActivities(payment,
                android.content.pm.PackageManager.MATCH_DEFAULT_ONLY).isEmpty()) {
            new MaterialAlertDialogBuilder(this).setTitle("No UPI app available")
                    .setMessage("Install a UPI app or use Copy UPI ID to pay from another device.")
                    .setPositiveButton("Close", null).show();
            return;
        }
        try { startActivity(Intent.createChooser(payment, "Pay by any UPI app")); }
        catch (android.content.ActivityNotFoundException | SecurityException exception) {
            new MaterialAlertDialogBuilder(this).setTitle("Could not open payment app")
                    .setMessage("Use Copy UPI ID and enter it directly in your payment app.")
                    .setPositiveButton("Close", null).show();
        }
    }

    private void openLink(String url) {
            try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); }
            catch (android.content.ActivityNotFoundException exception) {
                new MaterialAlertDialogBuilder(this).setMessage(url.startsWith("upi:")
                        ? "Install a UPI payment app to donate. UPI ID: " + getString(R.string.support_upi_id)
                        : "Install a browser to open this link.")
                        .setPositiveButton("Close", null).show();
            }
    }

    private void action(LinearLayout parent, String label, Runnable clicked) {
        MaterialButton button = new MaterialButton(this);
        button.setBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.TRANSPARENT));
        button.setText(label);
        button.setTextColor(accent);
        button.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        button.setMinHeight(dp(52));
        button.setOnClickListener(view -> clicked.run());
        parent.addView(button, new LinearLayout.LayoutParams(-1, -2));
    }

    private void section(String label) {
        TextView title = text(label, 14, accent, true);
        title.setPadding(dp(4), dp(24), 0, dp(10));
        if (android.os.Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
        content.addView(title);
    }

    private LinearLayout card() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(16), dp(18), dp(16));
        GradientDrawable background = new GradientDrawable();
        background.setColor(surface);
        background.setCornerRadius(dp(24));
        background.setStroke(dp(1), dark ? 0xff30263d : 0xffeee5f4);
        card.setBackground(background);
        content.addView(card, new LinearLayout.LayoutParams(-1, -2));
        return card;
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView text = new TextView(this);
        text.setText(value);
        text.setTextSize(size);
        text.setTextColor(color);
        text.setLineSpacing(dp(3), 1);
        if (bold) text.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return text;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}

