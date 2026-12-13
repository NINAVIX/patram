package com.patram.pdf;

import org.junit.Test;
import static org.junit.Assert.*;

public class PatramStyleTest {
    private double channel(int value) {
        double c = (value & 255) / 255.0;
        return c <= .04045 ? c / 12.92 : Math.pow((c + .055) / 1.055, 2.4);
    }

    private double luminance(int color) {
        return .2126 * channel(color >> 16) + .7152 * channel(color >> 8) + .0722 * channel(color);
    }

    private void readable(int foreground, int background) {
        double a = luminance(foreground), b = luminance(background);
        assertTrue((Math.max(a,b) + .05) / (Math.min(a,b) + .05) >= 4.5);
    }

    @Test public void sharedControlsHaveReadableContrast() {
        for (boolean dark : new boolean[]{false,true}) {
            PatramStyle p = new PatramStyle(dark);
            readable(p.ink, p.canvas);
            readable(p.muted, p.surface);
            readable(p.muted, p.canvas);
            readable(p.accent, p.control);
            readable(p.onAccent, p.accent);
            readable(p.disabled, p.inactive);
            if (dark) assertEquals(0xff000000, p.canvas);
        }
    }

    @Test public void everyToolPaletteHasReadableLabels() {
        for (boolean dark : new boolean[]{true,false}) {
            PatramStyle p = new PatramStyle(dark);
            for (String tool : new String[]{"Merge PDF","Compress PDF","Split PDF","Repair PDF","Sign PDF","PDF to Word"}) {
                int color = p.toolColor(tool);
                readable(dark ? color : p.ink, p.tileBackground(color));
            }
        }
    }
}
