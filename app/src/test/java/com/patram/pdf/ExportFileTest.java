package com.patram.pdf;

import java.io.*;
import java.nio.file.Files;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class ExportFileTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();
    private final byte[] bytes = new byte[135001];

    private File source() throws IOException {
        File file = temp.newFile();
        bytes[66555] = 42;
        Files.write(file.toPath(), bytes);
        return file;
    }

    private static class Provider implements ExportFile.Destination {
        ByteArrayOutputStream saved = new ByteArrayOutputStream();
        public OutputStream write() { return saved; }
        public InputStream read() { return new ByteArrayInputStream(saved.toByteArray()); }
    }

    @Test public void verifiesExactBytesAcrossBuffers() throws Exception {
        Provider provider = new Provider();
        assertEquals(ExportFile.Result.VERIFIED, ExportFile.save(source(), bytes.length, provider));
        assertArrayEquals(bytes, provider.saved.toByteArray());
    }

    @Test public void rejectsCorruptionTruncationAndTrailingBytes() throws Exception {
        File input = source();
        for (int size : new int[]{bytes.length-1, bytes.length, bytes.length+1}) {
            Provider provider = new Provider() {
                public InputStream read() {
                    byte[] copy = java.util.Arrays.copyOf(bytes, size);
                    if (size == bytes.length) copy[1234] ^= 1;
                    return new ByteArrayInputStream(copy);
                }
            };
            assertEquals(ExportFile.Result.MISMATCH, ExportFile.save(input, bytes.length, provider));
            assertArrayEquals(bytes, Files.readAllBytes(input.toPath()));
        }
    }

    @Test public void writeOnlyProviderKeepsRecoveryCopy() throws Exception {
        File input = source();
        Provider provider = new Provider() {
            public InputStream read() { throw new SecurityException(); }
        };
        assertEquals(ExportFile.Result.UNREADABLE, ExportFile.save(input, bytes.length, provider));
        assertTrue(input.exists());
    }

    @Test public void closeFailureIsNotSuccess() throws Exception {
        File input = source();
        Provider provider = new Provider() {
            public OutputStream write() {
                return new ByteArrayOutputStream() {
                    public void close() throws IOException { throw new IOException(); }
                };
            }
        };
        try { ExportFile.save(input, bytes.length, provider); fail(); }
        catch (IOException expected) { assertTrue(input.exists()); }
    }

    @Test public void namesAndFormats() {
        assertEquals("Q1_report-signed.pdf", ExportFile.name("Q1/report.PDF", "signed.pdf"));
        String name = ExportFile.name("文".repeat(100) + ".pdf", "converted.xlsx");
        assertTrue(name.getBytes(java.nio.charset.StandardCharsets.UTF_8).length <= 180);
        assertTrue(name.endsWith("-converted.xlsx"));
        assertEquals("image/jpeg", ExportFile.mime("photo.JPG"));
        assertEquals("application/zip", ExportFile.mime("pages.zip"));
        assertTrue(ExportFile.mime(name).endsWith("spreadsheetml.sheet"));
    }
}
