package com.patram.pdf;

import android.content.ClipData;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import java.io.IOException;
import java.io.OutputStream;

/** Android document provider and sharing boundary. No Activity or view references retained. */
final class DocumentAccess {
    private DocumentAccess() {}

    static String displayName(ContentResolver resolver, Uri uri, String fallback) {
        try (Cursor cursor = resolver.query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0)) return cursor.getString(0);
        } catch (RuntimeException ignored) {
            // Some providers do not return document metadata.
        }
        return fallback;
    }

    static Intent create(String pendingName) {
        Intent save = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        save.addCategory(Intent.CATEGORY_OPENABLE);
        save.setType(ExportFile.mime(pendingName));
        save.putExtra(Intent.EXTRA_TITLE, pendingName);
        return save;
    }

    static ExportFile.Result save(ContentResolver resolver, Workspace.Item item, Uri destination) throws IOException {
        return ExportFile.save(item.file(), item.size(), new ExportFile.Destination() {
            public OutputStream write() throws IOException {
                return resolver.openOutputStream(destination, "wt");
            }
            public java.io.InputStream read() throws IOException {
                return resolver.openInputStream(destination);
            }
        });
    }

    static Intent openOrShare(Context context, Uri uri, String mime, boolean share, boolean dark) {
        Intent action = new Intent(share ? Intent.ACTION_SEND : Intent.ACTION_VIEW);
        if (share) {
            action.setType(mime);
            action.putExtra(Intent.EXTRA_STREAM, uri);
        } else {
            action.setDataAndType(uri, mime);
            if ("application/pdf".equals(mime))
                action.setClass(context, ReaderActivity.class).putExtra("dark", dark)
                        .putExtra(ReaderActivity.EXTRA_FULLSCREEN, true);
        }
        action.setClipData(ClipData.newRawUri("Export", uri));
        action.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        return share ? Intent.createChooser(action, "Share file") : action;
    }
}
