package com.patram.pdf;

import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.PDPage;
import com.tom_roush.pdfbox.pdmodel.encryption.*;
import com.tom_roush.pdfbox.pdmodel.interactive.digitalsignature.PDSignature;
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDAcroForm;
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDSignatureField;
import java.io.File;
import java.nio.file.Files;
import java.util.List;
import java.util.Set;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class ToolSafeguardsTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();
    private File source, output;

    @Before public void setup() throws Exception {
        source = folder.newFile("source.pdf");
        output = folder.newFile("output.pdf");
        try (PDDocument doc = new PDDocument()) {
            doc.addPage(new PDPage());
            doc.addPage(new PDPage());
            doc.getDocumentInformation().setTitle("Original title");
            doc.getDocumentInformation().setAuthor("Original author");
            doc.getDocumentInformation().setSubject("Keep this");
            doc.save(source);
        }
    }

    @Test public void metadataEditPreservesOtherValues() throws Exception {
        var old = PdfUtilities.metadata(source);
        assertEquals("Original title",old.title());
        assertEquals("Original author",old.author());
        PdfUtilities.write(source,"Edit metadata","Updated",old.author(),output);
        assertEquals(new PdfUtilities.Metadata("Updated","Original author"),PdfUtilities.metadata(output));
        try (var pdf = PdfInput.open(output)) {
            assertEquals("Keep this",pdf.getDocumentInformation().getSubject());
        }
    }

    @Test public void distinguishPlainWrongAndReaderPasswords() throws Exception {
        assertThrows(PdfUtilities.NotEncrypted.class,
                () -> PdfUtilities.write(source,"Remove password","any","",output));
        File protectedFile = folder.newFile("protected.pdf");
        try (var doc = PdfInput.open(source)) {
            var access = new AccessPermission();
            access.setCanModify(false);
            var policy = new StandardProtectionPolicy("owner-key","reader-key",access);
            policy.setEncryptionKeyLength(256);
            doc.protect(policy);
            doc.save(protectedFile);
        }
        assertThrows(InvalidPasswordException.class,
                () -> PdfUtilities.write(protectedFile,"Remove password","wrong","",output));
        assertThrows(PdfUtilities.OwnerRequired.class,
                () -> PdfUtilities.write(protectedFile,"Remove password","reader-key","",output));
        assertEquals(0, output.length());
        PdfUtilities.write(protectedFile,"Remove password","owner-key","",output);
        assertEquals(2,PdfInput.pageCount(output));
    }

    @Test public void signedInputBlockedBeforeAnyOutput() throws Exception {
        File signed = folder.newFile("signature-field.pdf");
        try (var doc = PdfInput.open(source)) {
            var form = new PDAcroForm(doc);
            doc.getDocumentCatalog().setAcroForm(form);
            var field = new PDSignatureField(form);
            form.getFields().add(field);
            field.setValue(new PDSignature());
            doc.save(signed);
        }
        byte[] original = Files.readAllBytes(signed.toPath());
        assertThrows(PdfInput.SignedDocument.class, () -> PdfMerge.write(List.of(source,signed),4,output));
        assertThrows(PdfInput.SignedDocument.class, () -> PdfPages.write(signed,List.of(0,1),Set.of(1),90,output));
        assertThrows(PdfInput.SignedDocument.class, () -> PdfPages.write(signed,List.of(1,0),Set.of(),0,output));
        assertThrows(PdfInput.SignedDocument.class, () -> PdfPages.write(signed,List.of(0),Set.of(),0,output));
        assertThrows(PdfInput.SignedDocument.class, () -> PdfPages.split(signed,List.of(List.of(0)),output,()->false));
        assertEquals(0,output.length());
        assertArrayEquals(original,Files.readAllBytes(signed.toPath()));
    }
}
