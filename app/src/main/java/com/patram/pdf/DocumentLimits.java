package com.patram.pdf;

final class DocumentLimits {
    private DocumentLimits() {}
    static final int MIB=1024*1024;
    static final int EDIT_BYTES=50*MIB, IMAGE_BYTES=25*MIB, REPAIR_BYTES=25*MIB;
    static final int READER_BYTES=100*MIB, PDF_FILES=20, IMAGE_FILES=10;
    static final long IMAGE_PIXELS=16_000_000L;
    static final int PREVIEW_PIXELS=4_000_000;
}
