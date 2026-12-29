package com.patram.pdf;

/** Version 2 IDs are persisted enum names. Never rename them when changing UI copy. */
enum DraftKind {
    FORM(HomeTool.FORM,"Fill PDF form"),
    METADATA(HomeTool.METADATA,"Edit metadata"),
    COMPRESS(HomeTool.COMPRESS,"Compress PDF"),
    CROP(HomeTool.CROP,"Crop PDF"),
    REMOVE(HomeTool.REMOVE,"Remove pages"),
    EXTRACT(HomeTool.EXTRACT,"Extract pages"),
    IMAGES(HomeTool.IMAGES,"Images to PDF"),
    TEXT(HomeTool.TEXT,"Add text"),
    WATERMARK(HomeTool.WATERMARK,"Watermark PDF"),
    NUMBERS(HomeTool.NUMBERS,"Add page numbers"),
    JPG(HomeTool.JPG,"PDF to JPG"),
    SPLIT(HomeTool.SPLIT,"Split"),
    ROTATE(HomeTool.ROTATE,"Rotate"),
    ORGANIZE(HomeTool.ORGANIZE,"Organize"),
    DRAW_SIGNATURE(HomeTool.SIGN,"Draw signature",R.string.draft_draw_signature),
    PLACE_SIGNATURE(HomeTool.SIGN,"Place signature",R.string.ui_place_signature),
    ADJUST_WATERMARK(HomeTool.WATERMARK,"Adjust watermark",R.string.ui_adjust_watermark),
    ADJUST_TEXT(HomeTool.TEXT,"Adjust text",R.string.ui_adjust_text),
    ADJUST_NUMBERS(HomeTool.NUMBERS,"Adjust numbers",R.string.draft_adjust_numbers);

    static final int VERSION=2;
    final HomeTool tool;
    final int title;
    private final String legacy;

    DraftKind(HomeTool tool,String legacy) { this(tool,legacy,tool.titleRes); }
    DraftKind(HomeTool tool,String legacy,int title) {
        this.tool=tool;
        this.legacy=legacy;
        this.title=title;
    }

    static DraftKind read(Workspace w) {
        String id=w.get("draft");
        int version=w.state.containsKey("draftVersion") ? w.number("draftVersion",-1) : 1;
        for(var kind:values()) {
            if(version==1 && kind.legacy.equals(id)) return kind;
            if(version==VERSION && kind.name().equals(id)) return kind;
        }
        return null;
    }
}
