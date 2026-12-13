package com.patram.pdf;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

final class SearchText {
    private static final Pattern SPACE = Pattern.compile("[\\s\\p{Z}]+");

    static String normalize(String text) {
        return Normalizer.normalize(SPACE.matcher(text).replaceAll(" ").trim(), Normalizer.Form.NFC)
                .toLowerCase(Locale.ROOT);
    }
}
