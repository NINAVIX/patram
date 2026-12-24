package com.patram.pdf;

import org.junit.Test;
import static org.junit.Assert.*;

public class ReleaseCheckTest {
    @Test public void compareNumericVersions() {
        assertTrue(ReleaseCheck.newer("v1.10.0","1.9.9"));
        assertFalse(ReleaseCheck.newer("v1.6.6","1.6.6"));
        assertFalse(ReleaseCheck.newer("v1.99.9","2.0.0"));
        assertTrue(ReleaseCheck.newer("v1.6.7","1.6.6"));
    }

    @Test public void rejectMalformedReleaseTags() {
        for(String tag:new String[]{"latest","v1.0","1.0.0-beta","v2.0.0/path","1.3.99999999999"})
            assertThrows(IllegalArgumentException.class,()->ReleaseCheck.newer(tag,"1.0.0"));
    }
}
