package com.patram.pdf;

import java.text.BreakIterator;
import java.util.ArrayList;
import java.util.Locale;

/** Glyph boxes relative to the displayed crop box, independent of zoom and scroll. */
final class TextMap {
    record Glyph(int start, int end, float left, float top, float right, float bottom, int angle) {}
    final ArrayList<Glyph> glyphs = new ArrayList<>();
    private final StringBuilder text = new StringBuilder();
    int first, last;

    void separator(String s) throws PageText.TooLong {
        if (text.length() + s.length() > PageText.LIMIT) throw new PageText.TooLong();
        text.append(s);
    }

    void add(String s, float x, float y, float advance, float height, int degrees,
             float width, float pageHeight) throws PageText.TooLong {
        if (s == null || s.isEmpty()) return;
        int start = text.length();
        separator(s);
        if (s.trim().isEmpty() || width <= 0 || pageHeight <= 0) return;
        int angle = Math.floorMod(degrees, 360);
        float dx = angle == 180 ? -1 : angle == 0 ? 1 : 0;
        float dy = angle == 90 ? 1 : angle == 270 ? -1 : 0;
        // PDFBox reports the baseline. Allow room for descenders below it.
        float x1 = x + dy * height, y1 = y - dx * height;
        float x2 = x + dx * advance - dy * height * .25f;
        float y2 = y + dy * advance + dx * height * .25f;
        glyphs.add(new Glyph(start, text.length(), Math.min(x1,x2)/width, Math.min(y1,y2)/pageHeight,
                Math.max(x1,x2)/width, Math.max(y1,y2)/pageHeight, angle));
    }

    int nearest(float x, float y, float width, float height, float tolerance) {
        int best = -1;
        float distance = tolerance * tolerance;
        for (int i = 0; i < glyphs.size(); i++) {
            Glyph g = glyphs.get(i);
            float dx = width * Math.max(0, Math.max(g.left-x, x-g.right));
            float dy = height * Math.max(0, Math.max(g.top-y, y-g.bottom));
            float d = dx*dx + dy*dy;
            if (d <= distance) { best = i; distance = d; }
            if (d == 0) break;
        }
        return best;
    }

    void selectWord(int index) {
        BreakIterator words = BreakIterator.getWordInstance(Locale.getDefault());
        words.setText(text.toString());
        int start = glyphs.get(index).start;
        int end = words.following(start);
        int begin = words.previous();
        first = last = index;
        while (first > 0 && glyphs.get(first-1).end > begin) first--;
        while (last+1 < glyphs.size() && glyphs.get(last+1).start < end) last++;
    }

    String selected() { return text.substring(glyphs.get(first).start, glyphs.get(last).end); }
}
