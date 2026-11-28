package com.patram.pdf;

import android.widget.Button;

final class ToolIcons {
    private ToolIcons() {}

    static void apply(Button button) {
        int resource = switch (button.getText().toString()) {
            case "Merge PDF" -> R.drawable.tool_merge;
            case "Compress PDF" -> R.drawable.tool_compress;
            case "Split PDF" -> R.drawable.tool_split;
            case "Organize PDF" -> R.drawable.tool_organize;
            case "Rotate PDF" -> R.drawable.tool_rotate;
            case "Open PDF viewer" -> R.drawable.tool_viewer;
            case "Sign PDF" -> R.drawable.tool_sign;
            case "Images to PDF" -> R.drawable.tool_images;
            case "Repair PDF" -> R.drawable.tool_repair;
            case "Remove password" -> R.drawable.tool_unlock;
            case "Convert PDF" -> R.drawable.tool_convert;
            case "Batch tools" -> R.drawable.tool_batch;
            case "Last batch results" -> R.drawable.tool_results;
            case "Remove pages" -> R.drawable.tool_remove;
            case "Extract pages" -> R.drawable.tool_extract;
            case "Crop PDF" -> R.drawable.tool_crop;
            case "Add text" -> R.drawable.tool_text;
            case "Fill PDF form" -> R.drawable.tool_form;
            case "Add page numbers" -> R.drawable.tool_numbers;
            case "Watermark PDF" -> R.drawable.tool_watermark;
            case "Protect PDF" -> R.drawable.tool_protect;
            case "Edit metadata" -> R.drawable.tool_metadata;
            case "Edit bookmarks" -> R.drawable.tool_bookmarks;
            case "Export text" -> R.drawable.tool_exporttext;
            case "PDF to ZIP" -> R.drawable.tool_zip;
            case "Grayscale PDF" -> R.drawable.tool_grayscale;
            case "Extract images" -> R.drawable.tool_extractimages;
            case "Print PDF" -> R.drawable.tool_print;
            case "Compare PDFs" -> R.drawable.tool_compare;
            case "PDF to JPG" -> R.drawable.tool_jpg;
            case "PDF to Word" -> R.drawable.tool_word;
            case "PDF to Excel" -> R.drawable.tool_excel;
            case "Web page to PDF" -> R.drawable.tool_web;
            default -> 0;
        };
        if (resource == 0) return;
        button.setCompoundDrawablesRelativeWithIntrinsicBounds(resource, 0, 0, 0);
        button.setCompoundDrawablePadding(Math.round(8 * button.getResources().getDisplayMetrics().density));
        button.setCompoundDrawableTintList(button.getTextColors());
    }
}
