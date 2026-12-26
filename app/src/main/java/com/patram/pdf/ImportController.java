package com.patram.pdf;

import java.io.*;

final class ImportController {
    static MergeActivity.Source inspect(String name,File file,boolean images) throws IOException {
        int pages=images?1:PdfInput.pageCount(file);
        var thumb=images?PdfImages.decode(file,144):PdfPreview.render(file);
        return new MergeActivity.Source(name,file,Math.toIntExact(file.length()),pages,thumb);
    }
}
