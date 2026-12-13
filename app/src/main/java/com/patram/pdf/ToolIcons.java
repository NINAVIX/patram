package com.patram.pdf;


final class ToolIcons {
    private ToolIcons() {}

    static int resource(HomeTool tool) {
        return switch (tool) {
            case MERGE -> R.drawable.tool_merge;
            case COMPRESS -> R.drawable.tool_compress;
            case SPLIT -> R.drawable.tool_split;
            case ORGANIZE -> R.drawable.tool_organize;
            case ROTATE -> R.drawable.tool_rotate;
            case VIEWER -> R.drawable.tool_viewer;
            case SIGN -> R.drawable.tool_sign;
            case IMAGES -> R.drawable.tool_images;
            case REPAIR -> R.drawable.tool_repair;
            case UNLOCK -> R.drawable.tool_unlock;
            case BATCH -> R.drawable.tool_batch;
            case REMOVE -> R.drawable.tool_remove;
            case EXTRACT -> R.drawable.tool_extract;
            case CROP -> R.drawable.tool_crop;
            case TEXT -> R.drawable.tool_text;
            case FORM -> R.drawable.tool_form;
            case NUMBERS -> R.drawable.tool_numbers;
            case WATERMARK -> R.drawable.tool_watermark;
            case PROTECT -> R.drawable.tool_protect;
            case METADATA -> R.drawable.tool_metadata;
            case BOOKMARKS -> R.drawable.tool_bookmarks;
            case EXPORTTEXT -> R.drawable.tool_exporttext;
            case ZIP -> R.drawable.tool_zip;
            case GRAYSCALE -> R.drawable.tool_grayscale;
            case EXTRACTIMAGES -> R.drawable.tool_extractimages;
            case PRINT -> R.drawable.tool_print;
            case COMPARE -> R.drawable.tool_compare;
            case JPG -> R.drawable.tool_jpg;
            case WORD -> R.drawable.tool_word;
            case EXCEL -> R.drawable.tool_excel;
            case WEB -> R.drawable.tool_web;
        };
    }
}
