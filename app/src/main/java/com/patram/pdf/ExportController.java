package com.patram.pdf;

import java.io.*;
import java.util.function.IntConsumer;

final class ExportController {
    static File prepare(File directory,MergeActivity.ExportJob job,IntConsumer report) throws IOException {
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
