package com.patram.pdf;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import java.io.File;
import java.io.IOException;

/** Checkpoints the active reader so launcher returns can recover its screen. */
final class ReaderSession {
    private ReaderSession() {}

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("reader_session", Context.MODE_PRIVATE);
    }

    static boolean readableFile(Context context, File file) {
        if (file == null || !file.isFile()) return false;
        try {
            File parent = file.getCanonicalFile().getParentFile();
            return parent.equals(new File(context.getFilesDir(), "reader").getCanonicalFile())
                    || parent.equals(new File(context.getCacheDir(), "reader").getCanonicalFile());
        } catch (IOException failure) {
            return false;
        }
    }

    static synchronized Bundle load(Context context) {
        if (!remember(context)) return null;
        SharedPreferences saved = preferences(context);
        String path = saved.getString("file", null);
        if (path == null) return null;
        if (!readableFile(context, new File(path))) {
            saved.edit().clear().apply();
            return null;
        }
        Bundle state = new Bundle();
        state.putString("file", path);
        state.putString("name", saved.getString("name", "document.pdf"));
        state.putInt("page", saved.getInt("page", 0));
        state.putInt("anchor_page", saved.getInt("anchor_page", 0));
        state.putFloat("anchor_offset", saved.getFloat("anchor_offset", 0));
        state.putFloat("zoom", saved.getFloat("zoom", 1));
        state.putFloat("pan_fraction", saved.getFloat("pan_fraction", 0));
        state.putFloat("pan_y_fraction", saved.getFloat("pan_y_fraction", 0));
        state.putInt("viewport_columns",saved.getInt("viewport_columns",-1));
        state.putBoolean("dark", saved.getBoolean("dark", false));
        state.putBoolean("invert", saved.getBoolean("invert", false));
        state.putString("bookmarks", saved.getString("bookmarks", ""));
        state.putBoolean("fullscreen", saved.getBoolean("fullscreen", false));
        return state;
    }

    static boolean remember(Context context) {
        return context.getSharedPreferences("privacy", Context.MODE_PRIVATE).getBoolean("resume", true);
    }

    static synchronized void remember(Context context, boolean enabled) {
        context.getSharedPreferences("privacy", Context.MODE_PRIVATE).edit().putBoolean("resume", enabled).apply();
        if (!enabled) forget(context);
    }

    static synchronized void clearBookmarks(Context context) {
        preferences(context).edit().remove("bookmarks").apply();
    }

    static synchronized void forget(Context context) {
        preferences(context).edit().clear().apply();
    }

    static synchronized void save(Context context, Bundle state) {
        if (!remember(context)) return;
        preferences(context).edit()
                .putString("file", state.getString("file"))
                .putString("name", state.getString("name"))
                .putInt("page", state.getInt("page"))
                .putInt("anchor_page", state.getInt("anchor_page"))
                .putFloat("anchor_offset", state.getFloat("anchor_offset"))
                .putFloat("zoom", state.getFloat("zoom", 1))
                .putFloat("pan_fraction", state.getFloat("pan_fraction"))
                .putFloat("pan_y_fraction",state.getFloat("pan_y_fraction"))
                .putInt("viewport_columns",state.getInt("viewport_columns",-1))
                .putBoolean("dark", state.getBoolean("dark"))
                .putBoolean("invert", state.getBoolean("invert"))
                .putString("bookmarks", state.getString("bookmarks", ""))
                .putBoolean("fullscreen", state.getBoolean("fullscreen"))
                .apply();
    }

    static synchronized void clear(Context context, File document) {
        SharedPreferences saved = preferences(context);
        if (document != null && document.getAbsolutePath().equals(saved.getString("file", null))) {
            saved.edit().clear().apply();
        }
    }
}
