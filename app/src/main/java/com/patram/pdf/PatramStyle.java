package com.patram.pdf;

/** Colors for programmatic views. The PDF page and exported content are independent. */
final class PatramStyle {
    static final int GAP = 8, INSET = 12, PADDING = 16, GUTTER = 18, SECTION = 20;
    static final int BUTTON_RADIUS = 18, CARD = 22, TOUCH = 48;
    final int ink, muted, accent, canvas, surface, control, outline, onAccent, disabled, inactive;
    final boolean dark;

    PatramStyle(boolean dark) {
        this.dark = dark;
        ink = dark ? 0xfff3faf6 : 0xff102a24;
        muted = dark ? 0xffabbfb6 : 0xff52665f;
        accent = dark ? 0xff97e5c1 : 0xff12634f;
        canvas = dark ? 0xff000000 : 0xfff3f6f3;
        surface = dark ? 0xff101916 : 0xffffffff;
        control = dark ? 0xff132c24 : 0xffdeefe6;
        outline = dark ? 0xff283931 : 0xffdce7e1;
        onAccent = dark ? 0xff10352b : 0xffffffff;
        disabled = dark ? 0xff9ca7a2 : 0xff57615e;
        inactive = dark ? 0xff131615 : 0xffedf1ef;
    }

    int toolColor(String name) {
        return switch (name) {
            case "Merge PDF", "Rotate PDF", "Organize PDF", "Open PDF viewer", "Compare PDFs" -> 0xffd9c2ff;
            case "Compress PDF", "Grayscale PDF", "PDF to ZIP", "Print PDF", "Batch tools", "Last batch results" -> 0xffb7eed7;
            case "Split PDF", "Remove pages", "Extract pages", "Crop PDF", "Extract images" -> 0xffffc4df;
            case "Protect PDF", "Remove password", "Repair PDF", "Edit metadata", "Edit bookmarks" -> 0xffffdc9d;
            case "Sign PDF", "Watermark PDF", "Add text", "Add page numbers", "Fill PDF form" -> 0xffffc5ad;
            default -> 0xffbae5ff;
        };
    }

    int tileBackground(int color) {
        return dark ? 0xff000000 | ((color & 0x00fcfcfc) >>> 2) : color;
    }
}
