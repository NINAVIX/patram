package com.patram.pdf;

import java.util.ArrayList;
import java.util.List;
import java.util.function.ToIntFunction;

/** Stable enum names are the preference keys. Labels can change independently. */
enum HomeTool {
    VIEWER("Open PDF viewer", "Read", "Edit", R.string.ui_open_pdf_viewer, R.string.ui_read),
    MERGE("Merge PDF", "Merge", "Organize", R.string.ui_merge_pdf, R.string.ui_merge),
    SPLIT("Split PDF", "Split", "Organize", R.string.ui_split_pdf, R.string.ui_split),
    COMPRESS("Compress PDF", "Compress", "More", R.string.ui_compress_pdf, R.string.ui_compress),
    CROP("Crop PDF", "Crop", "Edit", R.string.ui_crop_pdf, R.string.ui_crop),
    SIGN("Sign PDF", "Sign", "Edit", R.string.ui_sign_pdf, R.string.ui_sign),
    TEXT("Add text", "Add text", "Edit", R.string.ui_add_text, R.string.ui_add_text),
    IMAGES("Images to PDF", "Images to PDF", "Convert", R.string.ui_images_to_pdf, R.string.ui_images_to_pdf),
    ROTATE("Rotate PDF", "Rotate", "Organize", R.string.ui_rotate_pdf, R.string.ui_rotate),
    ORGANIZE("Organize PDF", "Organize", "Organize", R.string.ui_organize_pdf, R.string.ui_organize),
    EXTRACT("Extract pages", "Extract pages", "Organize", R.string.ui_extract_pages, R.string.ui_extract_pages),
    REMOVE("Remove pages", "Remove pages", "Organize", R.string.ui_remove_pages, R.string.ui_remove_pages),
    WATERMARK("Watermark PDF", "Watermark", "Edit", R.string.ui_watermark_pdf, R.string.ui_watermark),
    NUMBERS("Add page numbers", "Page numbers", "Edit", R.string.ui_add_page_numbers, R.string.ui_page_numbers),
    FORM("Fill PDF form", "Fill form", "Edit", R.string.ui_fill_pdf_form, R.string.ui_fill_form),
    BOOKMARKS("Edit bookmarks", "Bookmarks", "Edit", R.string.ui_edit_bookmarks, R.string.ui_bookmarks),
    METADATA("Edit metadata", "Metadata", "Edit", R.string.ui_edit_metadata, R.string.ui_metadata),
    REPAIR("Repair PDF", "Repair", "More", R.string.ui_repair_pdf, R.string.ui_repair),
    UNLOCK("Remove password", "Unlock", "More", R.string.ui_remove_password, R.string.ui_unlock),
    PROTECT("Protect PDF", "Protect", "More", R.string.ui_protect_pdf, R.string.ui_protect),
    JPG("PDF to JPG", "PDF to JPG", "Convert", R.string.ui_pdf_to_jpg, R.string.ui_pdf_to_jpg),
    WORD("PDF to Word", "PDF to Word", "Convert", R.string.ui_pdf_to_word, R.string.ui_pdf_to_word),
    EXCEL("PDF to Excel", "PDF to Excel", "Convert", R.string.ui_pdf_to_excel, R.string.ui_pdf_to_excel),
    WEB("Web page to PDF", "Web to PDF", "Convert", R.string.ui_web_page_to_pdf, R.string.ui_web_to_pdf),
    GRAYSCALE("Grayscale PDF", "Grayscale", "More", R.string.ui_grayscale_pdf, R.string.ui_grayscale),
    EXTRACTIMAGES("Extract images", "Extract images", "Convert", R.string.ui_extract_images, R.string.ui_extract_images),
    EXPORTTEXT("Export text", "Export text", "Convert", R.string.ui_export_text, R.string.ui_export_text),
    ZIP("PDF to ZIP", "PDF to ZIP", "Convert", R.string.ui_pdf_to_zip, R.string.ui_pdf_to_zip),
    PRINT("Print PDF", "Print", "More", R.string.ui_print_pdf, R.string.ui_print),
    COMPARE("Compare PDFs", "Compare", "Organize", R.string.ui_compare_pdfs, R.string.ui_compare),
    BATCH("Batch tools", "Batch tools", "Organize", R.string.ui_batch_tools, R.string.ui_batch_tools);

    // Stable English aliases for search and saved keys. Views use resource IDs.
    final String name, label, category;
    final int titleRes, labelRes;
    static final int LIMIT = 8;
    static final List<HomeTool> DEFAULTS = List.of(VIEWER, MERGE, SPLIT, COMPRESS, CROP, SIGN, TEXT, IMAGES);

    HomeTool(String name, String label, String category, int titleRes, int labelRes) {
        this.titleRes=titleRes;
        this.labelRes=labelRes;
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

    int requirementRes() {
        return switch(this) {
            case ZIP -> R.string.ui_select_one_or_more_pdfs;
            case COMPARE -> R.string.ui_select_exactly_two_pdfs;
            case MERGE, BATCH -> R.string.ui_select_at_least_two_pdfs;
            default -> R.string.ui_select_one_pdf;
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
