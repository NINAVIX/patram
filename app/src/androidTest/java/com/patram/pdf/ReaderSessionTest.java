package com.patram.pdf;

import android.content.Context;
import android.os.Bundle;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.File;
import org.junit.Test;
import static org.junit.Assert.*;

public class ReaderSessionTest {
    @Test public void readerRestoresViewportAndForgetsMissingDocument() throws Exception {
        // Use the instrumentation package, isolated from the user's reader history.
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        File parent=new File(context.getFilesDir(),"reader");
        assertTrue(parent.isDirectory() || parent.mkdirs());
        File copy=File.createTempFile("session-", ".pdf", parent);
        try {
            Bundle state=new Bundle();
            state.putString("file",copy.getAbsolutePath());
            state.putInt("page",3);
            state.putInt("anchor_page",2);
            state.putFloat("anchor_offset",.72f);
            state.putFloat("zoom",2.5f);
            state.putInt("viewport_columns",2);
            state.putFloat("pan_fraction",.21f);
            state.putFloat("pan_y_fraction",-.12f);
            state.putBoolean("fullscreen",true);
            state.putString("bookmarks","0,3,5");
            state.putBoolean("invert",true);
            ReaderSession.save(context,state);
            Bundle restored=ReaderSession.load(context);
            assertNotNull(restored);
            assertEquals(3,restored.getInt("page"));
            assertEquals(2,restored.getInt("anchor_page"));
            assertEquals(.72f,restored.getFloat("anchor_offset"),0);
            assertEquals(2.5f,restored.getFloat("zoom"),0);
            assertEquals(2,restored.getInt("viewport_columns"));
            assertEquals(.21f,restored.getFloat("pan_fraction"),0);
            assertEquals(-.12f,restored.getFloat("pan_y_fraction"),0);
            assertTrue(restored.getBoolean("fullscreen"));
            assertEquals("0,3,5",restored.getString("bookmarks"));
            assertTrue(restored.getBoolean("invert"));
            assertTrue(copy.delete());
            assertNull(ReaderSession.load(context));
        } finally {
            ReaderSession.clear(context,copy);
            copy.delete();
        }
    }
}
