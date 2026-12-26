package com.patram.pdf;

import org.junit.Test;
import static org.junit.Assert.*;

public class ToolReviewTest {
    @Test public void decimalSizes(){
        assertEquals(125000,CompressionPanel.parseTarget("125",5));
        assertEquals(1500000,CompressionPanel.parseTarget("1.5",6));
        assertEquals(1500,CompressionPanel.parseTarget("1,5",5));
    }
    @Test public void refuseInvalidSizes(){
        for(String s:new String[]{"","-1","0","1e6","0.0001","999999999999","1.2.3"})
            assertEquals(-1,CompressionPanel.parseTarget(s,6));
    }
    @Test public void restoreCustomSizes(){
        for(int mode:new int[]{5,6}) {
            Workspace w=new Workspace(new java.io.File("."));
            w.compression(PdfCompression.Preset.EXTREME,false,mode,75);
            w.put("draftAmount","1.75");
            assertEquals(mode,w.recoverDraft().compressionMode());
            assertEquals("1.75",w.recoverDraft().get("draftAmount"));
        }
    }
}
