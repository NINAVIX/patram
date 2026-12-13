package com.patram.pdf;

import org.junit.Test;
import static org.junit.Assert.*;

public class ToolSearchTest {
    @Test public void findsToolsByTaskAndFileType() {
        assertTrue(ToolSearch.matches("Open PDF viewer", "reader"));
        assertTrue(ToolSearch.matches("PDF to Word", "docx"));
        assertTrue(ToolSearch.matches("Grayscale PDF", "Black   white"));
        assertTrue(ToolSearch.matches("Merge PDF", "  PDF combine "));
        assertTrue(ToolSearch.matches("Create PDF", "Images"));
    }

    @Test public void requiresEveryWordAndHandlesEmptySearch() {
        assertFalse(ToolSearch.matches("PDF to Word", "PDF excel"));
        assertFalse(ToolSearch.matches("Sign PDF", ".*"));
        assertTrue(ToolSearch.matches("Crop PDF", " "));
    }
}
