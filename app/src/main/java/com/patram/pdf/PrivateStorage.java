package com.patram.pdf;

import android.content.Context;
import android.os.SystemClock;
import java.io.File;
import java.util.HashSet;
import java.util.WeakHashMap;

final class PrivateStorage {
    private static final WeakHashMap<ReaderActivity,File> readers = new WeakHashMap<>();

    static synchronized void track(ReaderActivity owner, File document) {
        readers.put(owner, document);
    }

    static android.content.SharedPreferences maintenance(Context context) {
        return context.getSharedPreferences("maintenance",Context.MODE_PRIVATE);
    }

    static boolean automaticEnabled(Context context) {
        return maintenance(context).getBoolean("cleanup",true);
    }

    static synchronized TemporaryFiles inspect(Context context, boolean automatic, boolean remove) {
        TemporaryFiles result = new TemporaryFiles();
        if (automatic && !automaticEnabled(context)) return result;
        Workspace workspace = new WorkspaceStore(context).load();
        File editor = workspace.directory;
        HashSet<File> keep = new HashSet<>(readers.values());
        for (String leaf : workspace.state.values()) {
            if (leaf.equals(new File(leaf).getName()))
                keep.add(new File(editor, leaf));
        }
        var session = ReaderSession.load(context);
        if (session != null) keep.add(new File(session.getString("file")));
        long now = System.currentTimeMillis();
        // In-flight jobs may not yet have a checkpoint. Leave this process's work alone.
        long start = now - (SystemClock.elapsedRealtime() - android.os.Process.getStartElapsedRealtime()) - 2000;
        long workLimit = automatic ? Math.min(start, now - TemporaryFiles.DAY) : start;
        long readerLimit = automatic ? Math.min(start, now - 2 * TemporaryFiles.DAY) : start;
        result.scan(editor, false, keep, workLimit, remove);
        result.scan(context.getCacheDir(), false, keep, workLimit, remove);
        result.scan(new File(context.getFilesDir(), "reader"), true, keep, readerLimit, remove);
        result.scan(new File(context.getCacheDir(), "reader"), true, keep, readerLimit, remove);
        result.scan(new File(context.getCacheDir(), "exports"),false,keep,workLimit,remove);
        return result;
    }
}
