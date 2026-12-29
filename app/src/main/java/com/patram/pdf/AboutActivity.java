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
    private PatramStyle style;
    private int ink, muted, accent, canvas, surface;
    private LinearLayout content;

    @Override protected void onCreate(Bundle state) {
        dark = getIntent().getBooleanExtra("dark", false);
        setTheme(dark ? R.style.PatramDarkTheme : R.style.PatramTheme);
        super.onCreate(state);
        style = new PatramStyle(dark);
        ink = style.ink;
        muted = style.muted;
        accent = style.accent;
        canvas = style.canvas;
        surface = style.surface;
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
        toolbar.setPadding(dp(PatramStyle.PADDING), dp(PatramStyle.GAP), dp(PatramStyle.SECTION), dp(PatramStyle.GAP));
        MaterialButton back = new MaterialButton(this);
        NavigationIcon.apply(back, R.drawable.nav_back, style);
        back.setContentDescription(getString(R.string.ui_back));
        back.setOnClickListener(view -> finish());
        toolbar.addView(back, new LinearLayout.LayoutParams(dp(PatramStyle.TOUCH), dp(PatramStyle.TOUCH)));
        LinearLayout.LayoutParams titleLayout = new LinearLayout.LayoutParams(-2, -2);
        titleLayout.setMarginStart(dp(PatramStyle.SECTION));
        toolbar.addView(text(getString(R.string.ui_about), 22, ink, true), titleLayout);
        root.addView(toolbar);
        ScrollView scroll = new ScrollView(this);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(PatramStyle.GUTTER), dp(PatramStyle.INSET), dp(PatramStyle.GUTTER), dp(32));
        scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.VERTICAL);
        hero.setGravity(Gravity.CENTER);
        hero.setPadding(dp(24), dp(26), dp(24), dp(26));
        GradientDrawable heroBackground = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                dark ? new int[]{0xff103e32, 0xff091e19} : new int[]{0xffccefdc, 0xffe9f9ce});
        heroBackground.setCornerRadius(dp(28));
        hero.setBackground(heroBackground);
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.patram_icon);
        hero.addView(logo, new LinearLayout.LayoutParams(dp(88), dp(88)));
        TextView name = text("Patram", 30, ink, true);
        name.setPadding(0, dp(PatramStyle.PADDING), 0, dp(4));
        hero.addView(name);
        hero.addView(text(getString(R.string.ui_pdf_tools_that_work_offline), 15, muted, false));
        String version;
        try { version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName; }
        catch (android.content.pm.PackageManager.NameNotFoundException exception) { version = ""; }
        TextView versionView = text(getString(R.string.ui_version) + version, 12, accent, true);
        GradientDrawable badge = new GradientDrawable();
        badge.setColor(dark ? 0xff183e33 : 0xddffffff);
        badge.setCornerRadius(dp(PatramStyle.SECTION));
        versionView.setBackground(badge);
        versionView.setPadding(dp(14), dp(PatramStyle.GAP), dp(14), dp(PatramStyle.GAP));
        LinearLayout.LayoutParams versionLayout = new LinearLayout.LayoutParams(-2, -2);
        versionLayout.topMargin = dp(PatramStyle.PADDING);
        hero.addView(versionView, versionLayout);
        content.addView(hero);

        section(getString(R.string.ui_about_me));
        LinearLayout developer = card();
        LinearLayout identity = new LinearLayout(this);
        identity.setGravity(Gravity.CENTER_VERTICAL);
        ImageView developerLogo = new ImageView(this);
        developerLogo.setImageResource(R.drawable.ninavi_profile);
        developerLogo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        developerLogo.setContentDescription(getString(R.string.ui_ninavi_profile_image));
        GradientDrawable profileShape = new GradientDrawable();
        profileShape.setColor(Color.TRANSPARENT);
        profileShape.setCornerRadius(dp(PatramStyle.SECTION));
        developerLogo.setBackground(profileShape);
        developerLogo.setClipToOutline(true);
        LinearLayout.LayoutParams profileLayout = new LinearLayout.LayoutParams(dp(32), dp(32));
        profileLayout.setMarginEnd(dp(PatramStyle.GAP));
        identity.addView(developerLogo, profileLayout);
        TextView credit=text("",14,ink,false);
        credit.setText(getText(R.string.developer_bio));
        credit.setAutoSizeTextTypeUniformWithConfiguration(12,15,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        if(getResources().getConfiguration().fontScale<=1.05f && getResources().getConfiguration().screenWidthDp>=360) credit.setMaxLines(1);
        identity.addView(credit,new LinearLayout.LayoutParams(0,-2,1));
        developer.addView(identity,new LinearLayout.LayoutParams(-1,-2));
        addLink(developer, getString(R.string.ui_website), R.string.developer_url);

        section(getString(R.string.ui_made_for_your_documents));
        LinearLayout values = card();
        values.addView(text(getString(R.string.ui_on_device_processing), 16, ink, true));
        TextView description = text(getString(R.string.ui_work_with_local_pdfs_keep_your_originals), 14, muted, false);
        description.setPadding(0, dp(PatramStyle.GAP), 0, 0);
        values.addView(description);

        section(getString(R.string.ui_support));
        CoffeeCard.add(content);
        if(!getString(R.string.support_upi_id).trim().isEmpty()) {
            var copy=new MaterialButton(this);
            copy.setAllCaps(false);
            copy.setIconResource(R.drawable.donate_heart);
            copy.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xFFD90936));
            copy.setTextColor(0xFFFFFFFF);
            copy.setIconTint(android.content.res.ColorStateList.valueOf(0xFFFFFFFF));
            copy.setText(getString(R.string.donate_upi,getString(R.string.support_upi_id)));
            copy.setMinHeight(dp(56));
            copy.setCornerRadius(dp(22));
            copy.setOnClickListener(view->copyUpiId());
            content.addView(copy,new LinearLayout.LayoutParams(-1,-2));
        }
        if (!getString(R.string.youtube_url).trim().isEmpty()
                || !getString(R.string.community_url).trim().isEmpty()) {
            section(getString(R.string.ui_social));
            LinearLayout social = card();
            if (!getString(R.string.youtube_url).trim().isEmpty()) {
                MaterialButton youtube = new MaterialButton(this);
                youtube.setBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.TRANSPARENT));
                youtube.setText(R.string.youtube_ninavi);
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
            addLink(social, getString(R.string.ui_join_the_community), R.string.community_url);
        }
        section(getString(R.string.ui_storage_privacy));
        LinearLayout storage = card();
        var settings=PrivateStorage.maintenance(this);
        var cleanup=new com.google.android.material.materialswitch.MaterialSwitch(this);
        cleanup.setText(R.string.auto_cleanup);
        cleanup.setTextColor(style.ink);
        cleanup.setMinHeight(dp(48));
        cleanup.setChecked(PrivateStorage.automaticEnabled(this));
        cleanup.setOnCheckedChangeListener((v,value)->settings.edit().putBoolean("cleanup",value).apply());
        storage.addView(cleanup);
        storage.addView(text(getString(R.string.auto_explain),14,style.muted,false));
        TextView usage = text(getString(R.string.ui_checking_storage), 14, muted, false);
        storage.addView(usage);
        action(storage, getString(R.string.ui_privacy_notice), () -> showNotice(getString(R.string.ui_privacy_notice), "privacy.txt"));
        refreshStorage(usage, false);
        action(storage, getString(R.string.ui_clear_temporary_files), () -> new PatramDialog(this,style)
                .setTitle(getString(R.string.ui_clear_temporary_files_question))
                .setMessage(getString(R.string.ui_remove_unused_copies_from_earlier_sessions_originals))
                .setNegativeButton(getString(R.string.ui_cancel), null)
                .setPositiveButton(getString(R.string.ui_clear), (dialog, which) -> refreshStorage(usage, true)).show());
        var resume = new com.google.android.material.materialswitch.MaterialSwitch(this);
        resume.setText(R.string.resume_reading);
        resume.setTextColor(ink);
        resume.setChecked(ReaderSession.remember(this));
        storage.addView(resume);
        storage.addView(text(getString(R.string.ui_only_the_last_active_reader_session_is), 13, muted, false));
        resume.setOnCheckedChangeListener((button, enabled) -> {
            ReaderSession.remember(this, enabled);
            refreshStorage(usage, false);
        });
        action(storage, getString(R.string.ui_clear_reading_history), () -> {
            ReaderSession.forget(this);
            refreshStorage(usage, false);
            android.widget.Toast.makeText(this, getString(R.string.ui_saved_reading_position_cleared), android.widget.Toast.LENGTH_SHORT).show();
        });

        section(getString(R.string.ui_app));
        LinearLayout app = card();
        action(app,getString(R.string.help_title),()->new PatramDialog(this,style)
                .setTitle(R.string.help_title).setMessage(getString(R.string.help_body))
                .setPositiveButton(android.R.string.ok,null).show());
        final String installed=version;
        action(app,getString(R.string.check_updates),()->checkRelease(installed));
        addLink(app, getString(R.string.ui_source_code_on_github), R.string.project_url);
        action(app, getString(R.string.ui_report_a_problem), () -> reportProblem());
        action(app, getString(R.string.ui_open_source_licenses), () -> new PatramDialog(this,style)
                .setTitle(getString(R.string.ui_open_source_licenses))
                .setItems(new String[]{getString(R.string.ui_patram_apache_2_0), getString(R.string.ui_pdfbox_android_apache_2_0),
                        getString(R.string.ui_bouncy_castle), getString(R.string.ui_material_components_apache_2_0),
                        getString(R.string.ui_androidx_apache_2_0)}, (dialog, index) -> {
                    if (index == 2) showLicense("Bouncy Castle", "BouncyCastle-LICENSE.html");
                    else showLicense(index == 1 ? getString(R.string.ui_pdfbox_android) : getString(R.string.ui_apache_license_2_0), "PdfBox-Android-LICENSE.txt");
                }).setNegativeButton(getString(R.string.ui_close), null).show());
        TextView footer = text(getString(R.string.ui_built_with_care_for_everyday_paperwork), 13, muted, false);
        footer.setGravity(Gravity.CENTER);
        footer.setPadding(0, dp(28), 0, 0);
        content.addView(footer);
        setContentView(root);
    }

    private void showLicense(String title, String asset) {
        showNotice(title, "notices/" + asset);
    }

    private void showNotice(String title, String asset) {
        try (var input = getAssets().open(asset)) {
            java.util.Scanner scanner = new java.util.Scanner(input, StandardCharsets.UTF_8.name()).useDelimiter("\\A");
            String license = scanner.hasNext() ? scanner.next() : "";
            if (asset.endsWith(".html")) license = android.text.Html.fromHtml(license, 0).toString();
            new PatramDialog(this,style).setTitle(title).setMessage(license)
                    .setPositiveButton(getString(R.string.ui_close), null).show();
        } catch (IOException exception) {
            new PatramDialog(this,style).setMessage(getString(R.string.ui_could_not_open_this_notice))
                    .setPositiveButton(getString(R.string.ui_close), null).show();
        }
    }

    private void addLink(LinearLayout parent, String label, int resource) {
        String url = getString(resource).trim();
        if (url.isEmpty()) return;
        action(parent, label + " ↗", () -> openLink(url));
    }

    private void reportProblem() {
        String code = Diagnostics.lastCode();
        new PatramDialog(this,style).setTitle(getString(R.string.ui_report_a_problem_label))
                .setMessage(getString(R.string.ui_opens_github_in_your_browser_you_choose)
                        + (code == null ? "" : getString(R.string.last_error_code,code)))
                .setNegativeButton(getString(R.string.ui_cancel), null)
                .setPositiveButton(getString(R.string.ui_open_github), (dialog, which) -> openLink(getString(R.string.issues_url))).show();
    }

    private void copyUpiId() {
        getSystemService(android.content.ClipboardManager.class).setPrimaryClip(
                android.content.ClipData.newPlainText("UPI ID", getString(R.string.support_upi_id).trim()));
        android.widget.Toast.makeText(this, getString(R.string.ui_upi_id_copied_open_your_payment_app),
                android.widget.Toast.LENGTH_LONG).show();
    }

    private void openLink(String url) {
            try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); }
            catch (android.content.ActivityNotFoundException exception) {
                new PatramDialog(this,style).setMessage(getString(R.string.ui_install_a_browser_to_open_this_link))
                        .setPositiveButton(getString(R.string.ui_close), null).show();
            }
    }

    private boolean checking;
    private final ActivityWorker releases=new ActivityWorker();

    private void checkRelease(String installed) {
        android.widget.Toast.makeText(this,R.string.checking_release,android.widget.Toast.LENGTH_SHORT).show();
        if(checking)return;
        checking=true;
        releases.execute(()->{
            try {
                String tag=ReleaseCheck.latest();
                boolean newer=ReleaseCheck.newer(tag,installed);
                runOnUiThread(()->releaseResult(newer?R.string.update_available:R.string.update_current,tag));
            } catch(java.io.IOException | RuntimeException unavailable){
                runOnUiThread(()->releaseResult(R.string.update_failed,null));
            }
        });
    }

    private void releaseResult(int message,String tag){
        checking=false;
        if(isDestroyed()||isFinishing())return;
        var dialog=new PatramDialog(this,style).setTitle(R.string.check_updates)
                .setMessage(getString(message,tag)).setNegativeButton(R.string.ui_close,null);
        if(message==R.string.update_available)dialog.setPositiveButton(R.string.view_release,
                (d,i)->openLink("https://github.com/NINAVIX/patram/releases/tag/"+tag));
        dialog.show();
    }

    private final ActivityWorker storageWorker = new ActivityWorker();

    @Override protected void onDestroy() {
        releases.cancel();
        storageWorker.finish(null);
        super.onDestroy();
    }

    private void refreshStorage(TextView label, boolean remove) {
        storageWorker.execute(() -> {
            TemporaryFiles result = PrivateStorage.inspect(getApplicationContext(), false, remove);
            runOnUiThread(() -> {
                if (isDestroyed() || isFinishing()) return;
                label.setText(getString(R.string.storage_summary, android.text.format.Formatter.formatFileSize(this, result.total),
                        android.text.format.Formatter.formatFileSize(this, result.available)));
                if (remove) android.widget.Toast.makeText(this,
                        getString(R.string.ui_freed) + android.text.format.Formatter.formatFileSize(this, result.freed)
                        + (result.failures > 0 ? getString(R.string.ui_some_files_could_not_be_removed) : ""),
                        android.widget.Toast.LENGTH_LONG).show();
            });
        });
    }

    private void action(LinearLayout parent, String label, Runnable clicked) {
        MaterialButton button = new MaterialButton(this);
        button.setBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.TRANSPARENT));
        button.setText(label);
        button.setLetterSpacing(0);
        button.setPadding(dp(PatramStyle.GAP), dp(PatramStyle.GAP), dp(PatramStyle.GAP), dp(PatramStyle.GAP));
        button.setStateListAnimator(null);
        button.setElevation(0);
        button.setTextColor(accent);
        button.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        button.setMinHeight(dp(52));
        button.setOnClickListener(view -> clicked.run());
        parent.addView(button, new LinearLayout.LayoutParams(-1, -2));
    }

    private void section(String label) {
        TextView title = text(label, PatramStyle.SECTION, ink, true);
        title.setLetterSpacing(-.025f);
        title.setPadding(dp(2), dp(PatramStyle.SECTION), 0, dp(10));
        if (android.os.Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
        content.addView(title);
    }

    private LinearLayout card() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(PatramStyle.PADDING), dp(18), dp(PatramStyle.PADDING));
        GradientDrawable background = new GradientDrawable();
        background.setColor(surface);
        background.setCornerRadius(dp(PatramStyle.CARD));
        background.setStroke(dp(1), style.outline);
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

