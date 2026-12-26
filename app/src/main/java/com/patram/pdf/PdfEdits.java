package com.patram.pdf;

import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle;
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDCheckBox;
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDTextField;
import java.io.File;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;

final class PdfEdits {
    private PdfEdits() {}

    static void crop(File sourceFile, List<Integer> pages, float margin, File output,
                     BooleanSupplier canceled, IntConsumer progress) throws IOException {
        if (!Float.isFinite(margin) || margin <= 0) throw new IOException("Use a positive crop margin.");
        try (PDDocument pdf = PdfInput.open(sourceFile)) {
            requireUnsigned(pdf);
            int finished = 0;
            for (int index : pages) {
                if (canceled.getAsBoolean()) throw new InterruptedIOException();
                var page = pdf.getPage(index);
                var box = page.getCropBox();
                if (margin * 2 >= Math.min(box.getWidth(), box.getHeight())) {
                    throw new IOException("The crop margin is too large for page " + (index + 1) + ".");
                }
                page.setCropBox(new PDRectangle(box.getLowerLeftX() + margin, box.getLowerLeftY() + margin,
                        box.getWidth() - 2 * margin, box.getHeight() - 2 * margin));
                progress.accept(++finished);
            }
            pdf.save(output);
        }
    }

    record Field(String name, String value, boolean checkbox, boolean password) {
        Field(String name,String value,boolean checkbox){this(name,value,checkbox,false);}
    }

    static void cropSelection(File sourceFile, List<Integer> pages, float[] selection, File output,
                              BooleanSupplier canceled, IntConsumer progress) throws IOException {
        java.util.Map<Integer,CropPlan.Crop> choices=new java.util.LinkedHashMap<>();
        validateCrop(selection);
        for (int page:pages) choices.put(page,new CropPlan.Crop(selection,0));
        cropPages(sourceFile,choices,output,canceled,progress);
    }

    private static void validateCrop(float[] selection) throws IOException {
        if (selection.length != 4 || !Float.isFinite(selection[0]) || !Float.isFinite(selection[1])
                || !Float.isFinite(selection[2]) || !Float.isFinite(selection[3])
                || selection[0] < 0 || selection[1] < 0 || selection[2] > 1 || selection[3] > 1
                || selection[2] - selection[0] < .01f || selection[3] - selection[1] < .01f)
            throw new IOException("Invalid crop selection");
    }

    static void cropPages(File sourceFile,java.util.Map<Integer,CropPlan.Crop> choices,File output,
                          BooleanSupplier canceled, IntConsumer progress) throws IOException {
        if (choices.isEmpty()) throw new IOException("Empty crop");
        try (PDDocument pdf = PdfInput.open(sourceFile)) {
            requireUnsigned(pdf);
            int finished = 0;
            for (int index : choices.keySet()) {
                if (canceled.getAsBoolean()) throw new InterruptedIOException();
                var page = pdf.getPage(index);
                var box = page.getCropBox();
                float minX=1, minY=1, maxX=0, maxY=0;
                int rotation = Math.floorMod(page.getRotation(), 360);
                boolean side=rotation==90 || rotation==270;
                float[] selection=choices.get(index).fit(side ? box.getHeight() : box.getWidth(),
                        side ? box.getWidth() : box.getHeight());
                validateCrop(selection);
                for (float x : new float[]{selection[0], selection[2]}) {
                    for (float y : new float[]{selection[1], selection[3]}) {
                        float u, v;
                        switch (rotation) {
                            case 90 -> { u=y; v=x; }
                            case 180 -> { u=1-x; v=y; }
                            case 270 -> { u=1-y; v=1-x; }
                            default -> { u=x; v=1-y; }
                        }
                        minX=Math.min(minX,u); maxX=Math.max(maxX,u);
                        minY=Math.min(minY,v); maxY=Math.max(maxY,v);
                    }
                }
                page.setCropBox(new PDRectangle(box.getLowerLeftX()+minX*box.getWidth(),
                        box.getLowerLeftY()+minY*box.getHeight(),
                        (maxX-minX)*box.getWidth(), (maxY-minY)*box.getHeight()));
                progress.accept(++finished);
            }
            pdf.save(output);
        }
    }

    static List<Field> fields(File sourceFile) throws IOException {
        try (PDDocument pdf = PdfInput.open(sourceFile)) {
            requireUnsigned(pdf);
            var form = pdf.getDocumentCatalog().getAcroForm();
            List<Field> fields = new ArrayList<>();
            if (form == null || form.hasXFA()) return fields;
            for (var field : form.getFieldTree()) {
                if (field.isReadOnly()) continue;
                if (field instanceof PDTextField text) {
                    fields.add(new Field(field.getFullyQualifiedName(), field.getValueAsString(), false,text.isPassword()));
                } else if (field instanceof PDCheckBox box) {
                    fields.add(new Field(field.getFullyQualifiedName(), Boolean.toString(box.isChecked()), true));
                }
            }
            return fields;
        }
    }

    static void fill(File sourceFile, List<Field> changes, File output, BooleanSupplier canceled,
                     IntConsumer progress) throws IOException {
        if (changes.isEmpty()) throw new IOException("No changes");
        try (PDDocument pdf = PdfInput.open(sourceFile)) {
            PdfInput.requireUnsigned(pdf);
            var form = pdf.getDocumentCatalog().getAcroForm();
            if (form == null || form.hasXFA()) throw new IOException("Unsupported form");
            int completed=0;
            for (Field info : changes) {
                if (canceled.getAsBoolean()) throw new InterruptedIOException();
                var field = form.getField(info.name());
                if (field == null || field.isReadOnly()) throw new IOException("Field is unavailable");
                if (info.checkbox() && field instanceof PDCheckBox box) {
                    if (Boolean.parseBoolean(info.value())) box.check();
                    else box.unCheck();
                } else if (!info.checkbox() && field instanceof PDTextField text) {
                    text.setValue(info.value());
                } else throw new IOException("Unsupported form field");
                progress.accept(++completed);
            }
            if (canceled.getAsBoolean()) throw new InterruptedIOException();
            pdf.save(output);
        }
        if (!fields(output).containsAll(changes)) throw new IOException("Field verification failed");
    }

    private static void requireUnsigned(PDDocument pdf) throws IOException {
        if (!pdf.getSignatureDictionaries().isEmpty()) throw new IOException("Digitally signed PDF");
    }
}
