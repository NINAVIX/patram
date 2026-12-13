package com.patram.pdf;

import org.junit.Test;
import static org.junit.Assert.*;

public class MarkTextTest {
    @Test public void acceptsIndianScriptsAndMixedText() {
        for (String label : new String[]{"नमस्ते भारत", "मराठी अक्षरे", "क्षेत्रज्ञ", "हिन्दी १२३",
                "বাংলা", "ਪੰਜਾਬੀ", "ગુજરાતી", "ଓଡ଼ିଆ", "தமிழ்", "తెలుగు", "ಕನ್ನಡ", "മലയാളം",
                "اردو", "Report • पुणे 2026", "क्\u200dष", "क्\u200cष", "Cafe\u0301"})
            assertTrue(label, MarkText.valid(label));
    }

    @Test public void rejectsMalformedInvisibleAndMultilineMarks() {
        for (String label : new String[]{"", " ", "\u200d", "\u093f", "a\nb", "a\tb", "x\u202ey", "\ud800"})
            assertFalse(MarkText.valid(label));
    }

    @Test public void lengthCountsCodePoints() {
        String supplementary = new String(Character.toChars(0x1f600));
        assertTrue(MarkText.valid(supplementary.repeat(120)));
        assertFalse(MarkText.valid(supplementary.repeat(121)));
    }

    @Test public void fittedIndicLineStaysInsideEveryCorner() {
        for (float x : new float[]{0,1}) for (float y : new float[]{0,1}) {
            MarkLayout fit = MarkLayout.fit(300,400,6,1.4f,-.6f,x,y,42);
            assertTrue(fit.baseline() - .6f*fit.size() >= -.001f);
            assertTrue(fit.baseline() + 1.4f*fit.size() <= 400.001f);
            assertTrue(fit.x() >= 0 && fit.x() + fit.width() <= 300.001f);
        }
    }
}
