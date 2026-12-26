package com.patram.pdf;

import java.util.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;
import static org.junit.Assert.*;
import static com.patram.pdf.HomeTool.*;

@RunWith(Parameterized.class)
public class ToolMatrixTest { @org.junit.BeforeClass public static void initPhone(){ com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().getTargetContext()); }
    @Parameterized.Parameters(name="{0} - {1}")
    public static Object[][] tools() {
        Object[][] cases={
            {VIEWER,"reader",1},{MERGE,"combine",2},{SPLIT,"divide",1},
            {COMPRESS,"shrink",1},{CROP,"trim",1},{SIGN,"signature",1},
            {TEXT,"annotate",1},{IMAGES,"photos",0},{ROTATE,"turn",1},
            {ORGANIZE,"reorder",1},{EXTRACT,"range",1},{REMOVE,"delete",1},
            {WATERMARK,"stamp",1},{NUMBERS,"numbering",1},{FORM,"fields",1},
            {BOOKMARKS,"outline",1},{METADATA,"author",1},{REPAIR,"fix",0},
            {UNLOCK,"decrypt",0},{PROTECT,"encrypt",1},{JPG,"jpeg",1},
            {WORD,"docx",1},{EXCEL,"spreadsheet",1},{WEB,"html",0},
            {GRAYSCALE,"greyscale",1},{EXTRACTIMAGES,"pictures",1},
            {EXPORTTEXT,"txt",1},{ZIP,"archive",1},{PRINT,"printer",1},
            {COMPARE,"differences",2},{BATCH,"bulk",2}
        };
        var missing=EnumSet.allOf(HomeTool.class);
        for(var row:cases) assertTrue(missing.remove(row[0]));
        assertTrue(missing.toString(),missing.isEmpty());
        return cases;
    }
    private final HomeTool tool;
    private final String query;
    private final int required;

    public ToolMatrixTest(HomeTool tool,String query,int required) {
        this.tool=tool;
        this.query=query;
        this.required=required;
    }
    @Test public void discoverSelectPinAndRestore() {
        assertTrue(ToolSearch.matches(tool.name," "+query.toUpperCase(Locale.ROOT)+" "));
        assertTrue(ToolSearch.matches(tool.name,tool.label));
        assertFalse(ToolSearch.matches(tool.name,"unknown-tool-999"));
        assertTrue(tool.available(required));
        if(required>0) assertFalse(tool.available(required-1));
        assertEquals(List.of(tool),HomeTool.favorites(tool.name()+","+tool.name()));
        assertEquals(List.of(tool),HomeTool.frequent(candidate->candidate==tool?1:0));
    }
}

