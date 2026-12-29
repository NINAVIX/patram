package com.patram.pdf;

import com.tom_roush.pdfbox.pdmodel.PDDocument;
import java.io.*;
import java.util.*;
import java.util.function.BooleanSupplier;

/** One worker-owned size cache per Images to PDF dialog. No image data is retained. */
final class PhotoEstimate {
    record Page(File input, ImageEdit edit, PhotoLayout layout) {}
    interface Measure { long bytes(Page page) throws IOException; }
    private final Map<Page,Long> sizes=new HashMap<>();
    private int overhead;

    void remember(Page page,long bytes) {
        if(bytes>0) sizes.put(page,bytes);
    }

    long total(List<Page> pages,Measure measure,BooleanSupplier stop) throws IOException {
        sizes.keySet().retainAll(new HashSet<>(pages));
        // Each one-page measurement includes its own catalog, trailer and cross-reference table.
        if(pages.size()>1 && overhead==0) {
            try(var blank=new PDDocument(); var buffer=new ByteArrayOutputStream()) {
                blank.save(buffer);
                overhead=buffer.size();
            }
        }
        long bytes=overhead;
        for(Page page:pages) {
            if(stop.getAsBoolean()) throw new InterruptedIOException();
            Long size=sizes.get(page);
            if(size==null) {
                size=measure.bytes(page);
                if(stop.getAsBoolean()) throw new InterruptedIOException();
                if(size<=0) throw new IOException("Empty preview");
                remember(page,size);
            }
            bytes+=Math.max(0,size-overhead);
        }
        return bytes;
    }
}
