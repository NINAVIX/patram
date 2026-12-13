package com.patram.pdf;

/** Keep join controls and combining marks in the original order for Android's shaper. */
final class MarkText {
    private MarkText() {}

    static boolean valid(String text) {
        if (text == null || text.isEmpty() || text.codePointCount(0, text.length()) > 120) return false;
        boolean visible = false;
        for (int i = 0; i < text.length();) {
            int cp = text.codePointAt(i);
            i += Character.charCount(cp);
            switch (Character.getType(cp)) {
                case Character.SURROGATE, Character.CONTROL, Character.PARAGRAPH_SEPARATOR,
                        Character.LINE_SEPARATOR -> { return false; }
                case Character.FORMAT -> {
                    if (cp != 0x200c && cp != 0x200d) return false;
                }
                case Character.SPACE_SEPARATOR, Character.NON_SPACING_MARK,
                        Character.COMBINING_SPACING_MARK, Character.ENCLOSING_MARK -> {}
                default -> visible = true;
            }
        }
        return visible;
    }
}
