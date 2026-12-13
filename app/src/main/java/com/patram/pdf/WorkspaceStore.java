package com.patram.pdf;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.File;
import java.util.HashMap;
import java.util.Map;

/** Storage boundary shared by editor recovery and cleanup. */
final class WorkspaceStore {
    final File directory;
    private final SharedPreferences preferences;
    private Map<String,String> last;

    WorkspaceStore(Context context) {
        directory = context.getDir("editor", Context.MODE_PRIVATE);
        preferences = context.getSharedPreferences("editor_workspace_v1", Context.MODE_PRIVATE);
    }

    Workspace load() {
        Workspace workspace = new Workspace(directory);
        preferences.getAll().forEach((key, value) -> {
            if (value instanceof String text) workspace.put(key, text);
        });
        return workspace;
    }

    void save(Workspace workspace) {
        if (workspace.state.equals(last)) return;
        var edit = preferences.edit().clear();
        workspace.state.forEach(edit::putString);
        edit.apply();
        last = new HashMap<>(workspace.state);
    }

    void saveFilename(String name) {
        preferences.edit().putString("filename", name).apply();
        last = null;
    }
}
