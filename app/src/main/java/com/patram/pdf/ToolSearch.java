package com.patram.pdf;

import java.util.Locale;

final class ToolSearch {
    static boolean matches(String name, String query) {
        String aliases = switch (name) {
            case "Open PDF viewer" -> "read reader view fullscreen";
            case "Merge PDF" -> "combine join";
            case "Organize PDF" -> "reorder rearrange";
            case "Sign PDF" -> "signature";
            case "Remove password" -> "unlock decrypt";
            case "Protect PDF" -> "password encrypt lock";
            case "Grayscale PDF" -> "greyscale black white";
            case "Compress PDF" -> "shrink reduce size";
            case "PDF to JPG" -> "convert jpeg images";
            case "PDF to Word" -> "convert docx";
            case "PDF to Excel" -> "convert xlsx spreadsheet";
            case "Images to PDF", "Create PDF" -> "convert images jpg jpeg png photos";
            case "Web page to PDF" -> "convert html website";
            case "Remove pages" -> "delete pages";
            case "Repair PDF" -> "fix damaged";
            default -> "";
        };
        String terms = name.toLowerCase(Locale.ROOT) + " " + aliases;
        for (String word : query.trim().toLowerCase(Locale.ROOT).split("\\s+"))
            if (!terms.contains(word)) return false;
        return true;
    }
}
