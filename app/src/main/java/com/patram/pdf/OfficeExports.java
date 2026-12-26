package com.patram.pdf;

import com.tom_roush.pdfbox.pdmodel.PDDocument;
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

    static void convert(File input, boolean workbook, File output, BooleanSupplier canceled,
                        IntConsumer progress) throws IOException {
        try (PDDocument pdf = PdfInput.open(input);
             ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(output.toPath()))) {
            if (!pdf.getCurrentAccessPermission().canExtractContent()) throw new IOException("Content extraction disabled");
            int count = pdf.getNumberOfPages();
            String main = workbook ? "xl/workbook.xml" : "word/document.xml";
            StringBuilder types = new StringBuilder("<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                    + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>");
            if (!workbook) types.append("<Default Extension=\"png\" ContentType=\"image/png\"/>");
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
            }
            OfficeLayout reader=new OfficeLayout();
            boolean found=false;
            File body=workbook?null:TemporaryFiles.create(TemporaryFiles.Kind.EXPORT,".tmp",output.getParentFile());
            StringBuilder media=new StringBuilder();
            int imageId=0;
            try {
                try (var document=workbook?null:Files.newBufferedWriter(body.toPath(),StandardCharsets.UTF_8)) {
                    if (!workbook) document.write(XML+"<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\""
                            +" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\""
                            +" xmlns:wp=\"http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing\""
                            +" xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\""
                            +" xmlns:pic=\"http://schemas.openxmlformats.org/drawingml/2006/picture\"><w:body>");
                    for (int page=1;page<=count;page++) {
                        if (canceled.getAsBoolean()) throw new InterruptedIOException();
                        reader.setStartPage(page);
                        reader.setEndPage(page);
                        reader.getText(pdf);
                        var blocks=reader.take();
                        found|=!blocks.isEmpty();
                        if (workbook) {
                            part(zip,"xl/worksheets/sheet"+page+".xml",worksheet(blocks));
                        } else {
                            var source=pdf.getPage(page-1);
                            var pictures=new OfficePictures(source,canceled).find();
                            OfficePictures.embed(input,page-1,pictures,imageId,zip,canceled);
                            found|=!pictures.isEmpty();
                            var box=source.getCropBox();
                            float width=source.getRotation()%180==0?box.getWidth():box.getHeight();
                            float height=source.getRotation()%180==0?box.getHeight():box.getWidth();
                            float scale=Math.min(540/width,706/height);
                            int picture=0;
                            for(var block:blocks) {
                                while (picture<pictures.size() && pictures.get(picture).y()<=block.rows().get(0).y()) {
                                    document.write(pictureXml(pictures.get(picture++),++imageId,scale,media));
                                }
                                document.write(wordBlock(block,scale));
                            }
                            while (picture<pictures.size()) document.write(pictureXml(pictures.get(picture++),++imageId,scale,media));
                            if(page<count) document.write("<w:p><w:r><w:br w:type=\"page\"/></w:r></w:p>");
                        }
                        progress.accept(page);
                    }
                    if (!found) throw new NoSelectableText();
                    if (!workbook) document.write("<w:sectPr><w:pgSz w:w=\"12240\" w:h=\"15840\"/>"
                            +"<w:pgMar w:top=\"720\" w:right=\"720\" w:bottom=\"720\" w:left=\"720\""
                            +" w:header=\"360\" w:footer=\"360\" w:gutter=\"0\"/></w:sectPr></w:body></w:document>");
                }
                if (!workbook) {
                    if(imageId>0) part(zip,"word/_rels/document.xml.rels",relationships(media.toString()));
                    zip.putNextEntry(new ZipEntry(main));
                    Files.copy(body.toPath(),zip);
                    zip.closeEntry();
                }
            } finally { if(body!=null) body.delete(); }
        }
    }

    private static String pictureXml(OfficePictures.Box box,int id,float scale,StringBuilder media) {
        media.append(relation(id,"image","media/image"+id+".png"));
        String size=" cx=\""+Math.round(box.width()*scale*12700)+"\" cy=\""+Math.round(box.height()*scale*12700)+"\"";
        return "<w:p><w:pPr><w:spacing w:before=\"0\" w:after=\"0\"/><w:ind w:left=\""+Math.round(box.x()*scale*20)
                +"\"/></w:pPr><w:r><w:drawing><wp:inline><wp:extent"+size+"/><wp:docPr id=\""+id+"\" name=\"Image "+id
                +"\"/><a:graphic><a:graphicData uri=\"http://schemas.openxmlformats.org/drawingml/2006/picture\">"
                +"<pic:pic><pic:nvPicPr><pic:cNvPr id=\""+id+"\" name=\"Image "+id+"\"/><pic:cNvPicPr/></pic:nvPicPr>"
                +"<pic:blipFill><a:blip r:embed=\"rId"+id+"\"/><a:stretch><a:fillRect/></a:stretch></pic:blipFill>"
                +"<pic:spPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext"+size+"/></a:xfrm>"
                +"<a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></pic:spPr></pic:pic></a:graphicData>"
                +"</a:graphic></wp:inline></w:drawing></w:r></w:p>";
    }

    static String wordBlock(OfficeLayout.Block block,float scale) {
        StringBuilder out=new StringBuilder();
        boolean table=block.table();
        if (table) {
            out.append("<w:tbl><w:tblPr><w:tblW w:w=\"5000\" w:type=\"pct\"/></w:tblPr><w:tblGrid>");
            for (int i=0;i<block.columns().size();i++) {
                float x=block.columns().get(i);
                float next=i+1<block.columns().size()?block.columns().get(i+1):540/scale;
                out.append("<w:gridCol w:w=\"").append(Math.max(240,Math.round((next-x)*scale*20))).append("\"/>");
            }
            out.append("</w:tblGrid>");
        }
        for (var row:block.rows()) {
            if (table) out.append("<w:tr>");
            for (var cell:block.aligned(row)) {
                if (table) out.append("<w:tc>");
                if (cell==null) out.append("<w:p/>");
                else {
                    out.append("<w:p><w:pPr><w:spacing w:after=\"0\"/>");
                    if (!table) out.append("<w:ind w:left=\"").append(Math.max(0,Math.round(cell.x()*scale*20))).append("\"/>");
                    out.append("</w:pPr><w:r><w:rPr>");
                    if (cell.bold()) out.append("<w:b/>");
                    if (cell.italic()) out.append("<w:i/>");
                    out.append("<w:sz w:val=\"").append(Math.max(10,Math.round(cell.size()*2*scale)))
                            .append("\"/></w:rPr><w:t xml:space=\"preserve\">").append(escape(cell.text())).append("</w:t></w:r></w:p>");
                }
                if(table) out.append("</w:tc>");
            }
            if (table) out.append("</w:tr>");
        }
        if (table) out.append("</w:tbl><w:p/>");
        return out.toString();
    }

    static String column(int index) {
        StringBuilder name=new StringBuilder();
        for (int i=index+1;i>0;i=(i-1)/26) name.append((char)('A'+(i-1)%26));
        return name.reverse().toString();
    }

    static String worksheet(List<OfficeLayout.Block> blocks) throws IOException {
        StringBuilder result=new StringBuilder("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">");
        List<Integer> widths=new ArrayList<>();
        StringBuilder data=new StringBuilder("<sheetData>");
        int rowNum=0;
        for (var block:blocks) for (var row:block.rows()) {
            if (++rowNum>1_048_576 || block.columns().size()>16384) throw new IOException("Excel dimensions exceeded");
            data.append("<row r=\"").append(rowNum).append("\">");
            int index=-1;
            for (var cell:block.aligned(row)) {
                index++;
                if (cell==null) continue;
                String text=cell.text().trim();
                if (text.length()>32767) throw new IOException("Excel cell limit exceeded");
                while (widths.size()<=index) widths.add(10);
                widths.set(index,Math.max(widths.get(index),Math.min(65,text.length()+3)));
                data.append("<c r=\"").append(column(index)).append(rowNum).append("\"");
                if (text.length()<=15 && text.matches("-?(0|[1-9][0-9]*)([.][0-9]+)?"))
                    data.append("><v>").append(text).append("</v></c>");
                else data.append(" t=\"inlineStr\"><is><t xml:space=\"preserve\">").append(escape(text)).append("</t></is></c>");
            }
            data.append("</row>");
        }
        if (!widths.isEmpty()) {
            result.append("<cols>");
            for (int i=0;i<widths.size();i++) result.append("<col min=\"").append(i+1).append("\" max=\"")
                    .append(i+1).append("\" width=\"").append(widths.get(i)).append("\" customWidth=\"1\"/>");
            result.append("</cols>");
        }
        return result.append(data).append("</sheetData></worksheet>").toString();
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
        zip.write((XML+xml).getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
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
