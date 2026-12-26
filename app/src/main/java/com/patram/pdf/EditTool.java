package com.patram.pdf;

/** Keep existing persisted IDs readable across upgrades. */
enum EditTool {
    SPLIT("Split"),
    ROTATE("Rotate"),
    ORGANIZE("Organize"),
    REMOVE("Remove pages"),
    EXTRACT("Extract pages"),
    CROP("Crop PDF"),
    TEXT("Add text"),
    WATERMARK("Watermark PDF"),
    NUMBERS("Add page numbers"),
    JPG("PDF to JPG"),
    PROTECT("Protect PDF"),
    UNLOCK("Remove password"),
    REPAIR("Repair PDF"),
    METADATA("Edit metadata"),
    BOOKMARK("Add bookmark"),
    EXPORT("Export text");

    final String key;
    EditTool(String key) { this.key=key; }
    static EditTool from(String key) {
        for(var tool:values()) if(tool.key.equals(key)) return tool;
        throw new IllegalArgumentException();
    }
}
