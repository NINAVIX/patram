package com.patram.pdf;

import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.text.PDFTextStripper;
import com.tom_roush.pdfbox.text.TextPosition;
import java.io.File;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

final class OfficeExports {
    private static final String WORD = "application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml";
    private static final String EXCEL = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml";
    private static final String REL = "http://schemas.openxmlformats.org/officeDocument/2006/relationships/";
    private static final String XML = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>";

    private OfficeExports() {}

    static void convert(byte[] input, boolean workbook, File output, BooleanSupplier canceled,
                        IntConsumer progress) throws IOException {
        try (PDDocument pdf = PDDocument.load(input);
             ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(output.toPath()))) {
            int count = pdf.getNumberOfPages();
            String main = workbook ? "xl/workbook.xml" : "word/document.xml";
            StringBuilder types = new StringBuilder("<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                    + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>");
            override(types, main, workbook ? EXCEL : WORD);
            StringBuilder sheets = new StringBuilder();
            StringBuilder sheetRelations = new StringBuilder();
            for (int page = 1; workbook && page <= count; page++) {
                override(types, "xl/worksheets/sheet" + page + ".xml",
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml");
                sheets.append("<sheet name=\"Page ").append(page).append("\" sheetId=\"").append(page)
                        .append("\" r:id=\"rId").append(page).append("\"/>");
                sheetRelations.append(relation(page, "worksheet", "worksheets/sheet" + page + ".xml"));
            }
            part(zip, "[Content_Types].xml", types.append("</Types>").toString());
            part(zip, "_rels/.rels", relationships(relation(1, "officeDocument", main)));
            if (workbook) {
                part(zip, main, "<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" xmlns:r=\""
                        + REL.substring(0, REL.length() - 1) + "\"><sheets>" + sheets + "</sheets></workbook>");
                part(zip, "xl/_rels/workbook.xml.rels", relationships(sheetRelations.toString()));
            } else {
                zip.putNextEntry(new ZipEntry(main));
                write(zip, XML + "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:body>");
            }

            PDFTextStripper reader = workbook ? new TableTextStripper() : new PDFTextStripper();
            reader.setSortByPosition(true);
            boolean foundText = false;
            for (int page = 1; page <= count; page++) {
                if (canceled.getAsBoolean()) throw new InterruptedIOException();
                reader.setStartPage(page);
                reader.setEndPage(page);
                String content = reader.getText(pdf);
                foundText |= !content.trim().isEmpty();
                if (workbook) {
                    part(zip, "xl/worksheets/sheet" + page + ".xml", worksheet(content));
                } else {
                    if (page > 1) write(zip, "<w:p><w:r><w:br w:type=\"page\"/></w:r></w:p>");
                    for (String line : content.split("\\R", -1)) {
                        write(zip, "<w:p><w:r><w:t xml:space=\"preserve\">" + escape(line) + "</w:t></w:r></w:p>");
                    }
                }
                progress.accept(page);
            }
            if (!foundText) throw new NoSelectableText();
            if (!workbook) {
                write(zip, "<w:sectPr><w:pgSz w:w=\"12240\" w:h=\"15840\"/></w:sectPr></w:body></w:document>");
                zip.closeEntry();
            }
        }
    }

    private static final class TableTextStripper extends PDFTextStripper {
        private TextPosition previous;

        TableTextStripper() throws IOException {
            setWordSeparator("");
            setParagraphStart("");
            setParagraphEnd("");
        }

        @Override protected void writeLineSeparator() throws IOException {
            previous = null;
            super.writeLineSeparator();
        }

        @Override protected void startPage(com.tom_roush.pdfbox.pdmodel.PDPage page) throws IOException {
            previous = null;
            super.startPage(page);
        }

        @Override protected void writeString(String text, List<TextPosition> positions) throws IOException {
            for (TextPosition mark : positions) {
                if (previous != null) {
                    float gap = mark.getXDirAdj() - previous.getXDirAdj() - previous.getWidthDirAdj();
                    float space = Math.max(2, previous.getWidthOfSpace());
                    if (gap >= 2.5f * space) writeString("\t");
                    else if (gap >= .55f * space && !previous.getUnicode().endsWith(" ") && !mark.getUnicode().startsWith(" ")) {
                        writeString(" ");
                    }
                }
                writeString(mark.getUnicode());
                previous = mark;
            }
        }
    }

    private static String worksheet(String text) throws IOException {
        String[] lines = text.split("\\R", -1);
        if (lines.length > 1_048_576) throw new IOException("Excel row limit exceeded");
        StringBuilder result = new StringBuilder("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetData>");
        for (int row = 0; row < lines.length; row++) {
            if (lines[row].trim().isEmpty()) continue;
            result.append("<row r=\"").append(row + 1).append("\">");
            for (String cell : lines[row].split("\\t+", -1)) {
                result.append("<c t=\"inlineStr\"><is><t xml:space=\"preserve\">").append(escape(cell.trim()))
                        .append("</t></is></c>");
            }
            result.append("</row>");
        }
        return result.append("</sheetData></worksheet>").toString();
    }

    private static void override(StringBuilder types, String name, String type) {
        types.append("<Override PartName=\"/").append(name).append("\" ContentType=\"").append(type).append("\"/>");
    }

    private static String relation(int id, String kind, String target) {
        return "<Relationship Id=\"rId" + id + "\" Type=\"" + REL + kind + "\" Target=\"" + target + "\"/>";
    }

    private static String relationships(String body) {
        return "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                + body + "</Relationships>";
    }

    private static void part(ZipOutputStream zip, String name, String xml) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        write(zip, XML + xml);
        zip.closeEntry();
    }

    private static void write(ZipOutputStream zip, String value) throws IOException {
        zip.write(value.getBytes(StandardCharsets.UTF_8));
    }

    static String escape(String value) {
        StringBuilder clean = new StringBuilder(value.length());
        value.codePoints().forEach(c -> {
            if (c == 9 || c == 10 || c == 13 || c >= 32 && c <= 0xd7ff
                    || c >= 0xe000 && c <= 0xfffd || c >= 0x10000 && c <= 0x10ffff) clean.appendCodePoint(c);
        });
        return clean.toString().replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    static final class NoSelectableText extends IOException {}
}
