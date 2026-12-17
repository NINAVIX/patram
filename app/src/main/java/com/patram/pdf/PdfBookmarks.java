package com.patram.pdf;

import com.tom_roush.pdfbox.cos.*;
import com.tom_roush.pdfbox.pdmodel.*;
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.*;
import java.io.*;
import java.util.*;

final class PdfBookmarks {
    static final class Entry {
        final int id, originalPage;
        final List<Entry> children=new ArrayList<>();
        String title;
        int page;
        Entry(int id,String title,int page) {
            this.id=id;
            this.title=title==null ? "" : title;
            this.page=originalPage=page;
        }
    }
    private static List<Entry> read(PDDocument doc,PDOutlineNode parent,List<PDOutlineItem> originals,
                                    Set<COSDictionary> seen,int level) throws IOException {
        List<Entry> result=new ArrayList<>();
        if (parent==null) return result;
        if (level>128) throw new IOException("Outline too deep");
        for (PDOutlineItem item:parent.children()) {
            if (!seen.add(item.getCOSObject())) throw new IOException("Cyclic outline");
            int page=-1;
            try {
                var destination=item.findDestinationPage(doc);
                if (destination!=null) page=doc.getPages().indexOf(destination);
            } catch (IOException | RuntimeException ignored) {
                // Preserve named, external and non-page actions verbatim when untouched.
            }
            Entry entry=new Entry(originals.size(),item.getTitle(),page);
            originals.add(item);
            entry.children.addAll(read(doc,item,originals,seen,level+1));
            result.add(entry);
        }
        return result;
    }
    static String key(File file) throws IOException {
        try {
            var digest=java.security.MessageDigest.getInstance("SHA-256");
            try(var stream=new BufferedInputStream(new FileInputStream(file))) {
                byte[] buffer=new byte[65536];
                int n;
                while((n=stream.read(buffer))!=-1) digest.update(buffer,0,n);
            }
            return "pages-"+new java.math.BigInteger(1,digest.digest()).toString(16);
        } catch(java.security.NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
    }

    static List<Entry> outline(File file) throws IOException {
        try(var doc=PdfInput.open(file)) {
            return read(doc,doc.getDocumentCatalog().getDocumentOutline(),new ArrayList<>(),new HashSet<>(),0);
        }
    }

    static List<Entry> load(File file) throws IOException {
        try (var doc=PdfInput.open(file)) {
            PdfInput.requireUnsigned(doc);
            return read(doc,doc.getDocumentCatalog().getDocumentOutline(),new ArrayList<>(),new HashSet<>(),0);
        }
    }
    static void move(List<Entry> siblings,int index,int target) {
        if (index<0 || index>=siblings.size() || target<0 || target>=siblings.size())
            throw new IllegalArgumentException();
        siblings.add(target,siblings.remove(index));
    }
    private static void append(PDDocument doc,PDOutlineNode parent,List<Entry> entries,
                               List<PDOutlineItem> originals) throws IOException {
        for (Entry entry:entries) {
            var item=new PDOutlineItem();
            boolean open=true;
            if (entry.id>=0) {
                var old=originals.get(entry.id);
                open=old.isNodeOpen();
                var dictionary=old.getCOSObject();
                for (COSName key:dictionary.keySet()) {
                    if (!List.of(COSName.PARENT,COSName.NEXT,COSName.PREV,COSName.FIRST,COSName.LAST,
                            COSName.COUNT).contains(key)) item.getCOSObject().setItem(key,dictionary.getItem(key));
                }
            }
            item.setTitle(entry.title);
            if (entry.id<0 || entry.page!=entry.originalPage) {
                if (entry.page<0 || entry.page>=doc.getNumberOfPages()) throw new IOException("Invalid destination");
                item.getCOSObject().removeItem(COSName.A);
                item.setDestination(doc.getPage(entry.page));
            }
            parent.addLast(item);
            append(doc,item,entry.children,originals);
            if (open) item.openNode();
        }
    }
    static void write(File input,List<Entry> entries,File output) throws IOException {
        try (var doc=PdfInput.open(input)) {
            PdfInput.requireUnsigned(doc);
            var catalog=doc.getDocumentCatalog();
            List<PDOutlineItem> originals=new ArrayList<>();
            read(doc,catalog.getDocumentOutline(),originals,new HashSet<>(),0);
            if (entries.isEmpty()) catalog.getCOSObject().removeItem(COSName.OUTLINES);
            else {
                var root=new PDDocumentOutline();
                append(doc,root,entries,originals);
                root.openNode();
                catalog.setDocumentOutline(root);
            }
            doc.save(output);
        }
    }
}
