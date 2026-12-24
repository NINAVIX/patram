package com.patram.pdf;

/** Binds both menus to the same persisted preset without relying on their order. */
enum CompressionChoice {
    BASIC(PdfCompression.Preset.LIGHT, R.string.compression_basic, R.string.batch_basic),
    RECOMMENDED(PdfCompression.Preset.STRONG, R.string.compression_recommended, R.string.batch_recommended),
    EXTREME(PdfCompression.Preset.EXTREME, R.string.compression_extreme, R.string.batch_extreme);

    final PdfCompression.Preset preset;
    final int label, batchLabel;
    CompressionChoice(PdfCompression.Preset preset, int label, int batchLabel) {
        this.preset = preset;
        this.label = label;
        this.batchLabel = batchLabel;
    }

    static CompressionChoice restore(PdfCompression.Preset preset) {
        for (var choice : values()) if (choice.preset == preset) return choice;
        return RECOMMENDED;
    }
}
