package com.patram.pdf;

import java.io.*;
import java.util.function.IntConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.concurrent.Executor;
import java.nio.file.Files;

final class ExportController {
    interface Job {
        void write(File output,IntConsumer progress) throws IOException;
    }

    static void run(Executor worker,File directory,Job job,BooleanSupplier canceled,
                    IntConsumer progress,Consumer<File> ready,Consumer<Exception> failed) {
        worker.execute(()->{
            File output;
            try {
                output=prepare(directory,job,progress);
            } catch(IOException|RuntimeException failure) {
                if(!canceled.getAsBoolean()) Diagnostics.record(Diagnostics.Task.EXPORT,failure);
                failed.accept(failure);
                return;
            }
            ready.accept(output);
        });
    }

    static int error(Exception failure) {
        if(failure instanceof PdfInput.SignedDocument) return R.string.work_signed;
        if(failure instanceof OfficeExports.NoSelectableText) return R.string.ui_no_selectable_text_was_found_scanned_pages;
        if(failure instanceof PdfImages.CropLimit) return R.string.photo_limit;
        if(failure instanceof PdfImages.PngSizeLimit) return R.string.ui_this_png_exceeds_the_16_megapixel_full;
        return R.string.ui_export_failed_try_another_file_or_fewer;
    }

    static File preview(File cache,Workspace.Item item,BooleanSupplier canceled) throws IOException {
        File folder=new File(cache,"exports");
        Files.createDirectories(folder.toPath());
        return copyPreview(folder,item,canceled);
    }

    private static File copyPreview(File folder,Workspace.Item item,BooleanSupplier canceled) throws IOException {
        String extension=ExportFile.extension(item.name());
        File copy=TemporaryFiles.create(TemporaryFiles.Kind.PREVIEW,extension,folder);
        boolean complete=false;
        try {
            try(var in=Files.newInputStream(item.file().toPath());var out=Files.newOutputStream(copy.toPath())) {
                byte[] buffer=new byte[65536];
                for(int n;(n=in.read(buffer))!=-1;) {
                    if(canceled.getAsBoolean()) throw new InterruptedIOException();
                    out.write(buffer,0,n);
                }
            }
            if(copy.length()!=item.size()) throw new IOException();
            complete=true;
            return copy;
        } finally {
            if(!complete) copy.delete();
        }
    }

    static File prepare(File directory,Job job,IntConsumer report) throws IOException {
        File output=TemporaryFiles.create(TemporaryFiles.Kind.EXPORT, ".tmp",directory);
        boolean complete=false;
        try {
            job.write(output,report);
            complete=true;
            return output;
        } finally {
            if(!complete) output.delete();
        }
    }
}
