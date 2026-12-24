package com.patram.pdf;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Metadata only. Never put document bytes, provider URIs or passwords in a checkpoint. */
final class Workspace {
    record Item(String name, File file, long size, int pages) {}
    final Map<String,String> state = new HashMap<>();
    final File directory;
    boolean incomplete;

    Workspace(File directory) { this.directory = directory; }

    String get(String key) { return state.getOrDefault(key, ""); }
    int number(String key, int fallback) {
        try { return Integer.parseInt(get(key)); }
        catch (NumberFormatException ignored) { return fallback; }
    }
    void put(String key, Object value) { state.put(key, String.valueOf(value)); }

    void add(String group, String name, File file, long size, int pages) {
        int index = number(group, 0);
        String key = group + index;
        put(key, file.getName());
        put(key + ".label", name);
        put(key + ".size", size);
        put(key + ".pages", pages);
        put(group, index + 1);
    }

    List<Item> read(String group, int limit) {
        List<Item> result = new ArrayList<>();
        int count = number(group, 0);
        if (count < 0 || count > limit) { incomplete = true; return result; }
        for (int i = 0; i < count; i++) {
            String key = group + i;
            String leaf = get(key);
            File file = new File(directory, leaf);
            try {
                long size = Long.parseLong(get(key + ".size"));
                int pages = number(key + ".pages", -1);
                if (!file.getName().equals(leaf) || !file.getCanonicalFile().equals(new File(directory.getCanonicalFile(),leaf))
                        || !file.isFile() || size < 0 || file.length() != size || pages < 1) {
                    incomplete = true;
                    continue;
                }
                result.add(new Item(get(key + ".label"), file, size, pages));
            } catch (IOException | NumberFormatException failure) { incomplete = true; }
        }
        return result;
    }

    void compression(PdfCompression.Preset preset, boolean flatten) {
        put("draft", "Compress PDF");
        put("draftCompression", preset.name());
        put("draftFlatten", preset == PdfCompression.Preset.EXTREME && flatten);
    }

    PdfCompression.Preset compressionPreset() {
        try { return PdfCompression.Preset.valueOf(get("draftCompression")); }
        catch (IllegalArgumentException invalid) { return PdfCompression.Preset.STRONG; }
    }

    boolean flattenCompression() {
        return compressionPreset() == PdfCompression.Preset.EXTREME && "true".equals(get("draftFlatten"));
    }

    boolean matchesDraft(boolean images, List<File> active) {
        if (get("draft").isEmpty() || active.isEmpty()
                || !get("editing").equals(active.get(0).getName())) return false;
        if ("Images to PDF".equals(get("draft"))) {
            return images && number("draftImages", -1) == active.size();
        }
        return !images && active.size() == 1;
    }

    void floats(float[] values) {
        for (int i = 0; i < values.length; i++) put("value" + i, values[i]);
    }

    float[] floats() {
        float[] result = new float[4];
        for (int i = 0; i < result.length; i++) {
            result[i] = Float.parseFloat(get("value" + i));
            if (!Float.isFinite(result[i])) throw new IllegalArgumentException();
        }
        return result;
    }
}

