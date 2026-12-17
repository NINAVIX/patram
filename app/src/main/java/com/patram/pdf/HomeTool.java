package com.patram.pdf;

import java.util.ArrayList;
import java.util.List;
import java.util.function.ToIntFunction;

/** Stable enum names are the preference keys. Labels can change independently. */
enum HomeTool {
    VIEWER("Open PDF viewer", "Read", "Edit"),
    MERGE("Merge PDF", "Merge", "Organize"),
    SPLIT("Split PDF", "Split", "Organize"),
    COMPRESS("Compress PDF", "Compress", "More"),
    CROP("Crop PDF", "Crop", "Edit"),
    SIGN("Sign PDF", "Sign", "Edit"),
    TEXT("Add text", "Add text", "Edit"),
    IMAGES("Images to PDF", "Images to PDF", "Convert"),
    ROTATE("Rotate PDF", "Rotate", "Organize"),
    ORGANIZE("Organize PDF", "Organize", "Organize"),
    EXTRACT("Extract pages", "Extract pages", "Organize"),
    REMOVE("Remove pages", "Remove pages", "Organize"),
    WATERMARK("Watermark PDF", "Watermark", "Edit"),
    NUMBERS("Add page numbers", "Page numbers", "Edit"),
    FORM("Fill PDF form", "Fill form", "Edit"),
    BOOKMARKS("Edit bookmarks", "Bookmarks", "Edit"),
    METADATA("Edit metadata", "Metadata", "Edit"),
    REPAIR("Repair PDF", "Repair", "More"),
    UNLOCK("Remove password", "Unlock", "More"),
    PROTECT("Protect PDF", "Protect", "More"),
    JPG("PDF to JPG", "PDF to JPG", "Convert"),
    WORD("PDF to Word", "PDF to Word", "Convert"),
    EXCEL("PDF to Excel", "PDF to Excel", "Convert"),
    WEB("Web page to PDF", "Web to PDF", "Convert"),
    GRAYSCALE("Grayscale PDF", "Grayscale", "More"),
    EXTRACTIMAGES("Extract images", "Extract images", "Convert"),
    EXPORTTEXT("Export text", "Export text", "Convert"),
    ZIP("PDF to ZIP", "PDF to ZIP", "Convert"),
    PRINT("Print PDF", "Print", "More"),
    COMPARE("Compare PDFs", "Compare", "Organize"),
    BATCH("Batch tools", "Batch tools", "Organize");

    final String name, label, category;
    static final int LIMIT = 8;
    static final List<HomeTool> DEFAULTS = List.of(VIEWER, MERGE, SPLIT, COMPRESS, CROP, SIGN, TEXT, IMAGES);

    HomeTool(String name, String label, String category) {
        this.name = name;
        this.label = label;
        this.category = category;
    }

    boolean available(int pdfCount) {
        return switch (this) {
            case REPAIR, UNLOCK, IMAGES, WEB -> true;
            case ZIP -> pdfCount >= 1;
            case COMPARE -> pdfCount == 2;
            case MERGE, BATCH -> pdfCount >= 2;
            default -> pdfCount == 1;
        };
    }

    String requirement() {
        return switch (this) {
            case ZIP -> "Select one or more PDFs";
            case COMPARE -> "Select exactly two PDFs";
            case MERGE, BATCH -> "Select at least two PDFs";
            default -> "Select one PDF";
        };
    }

    static List<HomeTool> favorites(String saved) {
        if (saved == null) return new ArrayList<>(DEFAULTS);
        List<HomeTool> result = new ArrayList<>();
        for (String key : saved.split(",")) {
            try {
                HomeTool tool = valueOf(key);
                if (!result.contains(tool)) result.add(tool);
                if (result.size() == LIMIT) break;
            } catch (IllegalArgumentException ignored) { /* Removed tool or empty list. */ }
        }
        return result;
    }

    static List<HomeTool> frequent(ToIntFunction<HomeTool> count) {
        List<HomeTool> result = new ArrayList<>();
        for (HomeTool tool : values()) if (count.applyAsInt(tool) > 0) result.add(tool);
        result.sort(java.util.Comparator.comparingInt(count).reversed());
        return result.subList(0, Math.min(LIMIT, result.size()));
    }
}
