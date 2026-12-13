package com.patram.pdf;

import org.junit.Test;
import static org.junit.Assert.*;

public class PageTextTest {
    @Test public void boundsClipboardInputAcrossWrites() throws Exception {
        PageText out = new PageText();
        out.write(new char[PageText.LIMIT - 1]);
        out.write("a");
        assertThrows(PageText.TooLong.class, () -> out.write("b"));
    }
}
