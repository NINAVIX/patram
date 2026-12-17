package com.patram.pdf;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;

final class ExportFile {
    private ExportFile() {}

    static String extension(String name) {
        int dot=name.lastIndexOf('.');
        return dot>=0 && name.substring(dot).matches("[.][a-zA-Z0-9]{1,8}") ? name.substring(dot) : ".tmp";
    }

    static String mime(String name) {
        return switch (name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT)) {
            case "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
            case "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
            case "zip" -> "application/zip";
            case "jpg", "jpeg" -> "image/jpeg";
            case "txt" -> "text/plain";
            case "pdf" -> "application/pdf";
            default -> "application/octet-stream";
        };
    }

    static String name(String source, String suggestion) {
        String prefix = source.replaceFirst("(?i)\\.pdf$", "").trim();
        String full = prefix.isEmpty() ? suggestion : prefix + "-" + suggestion;
        full = full.replaceAll("[\\p{Cntrl}<>:\"/\\\\|?*\\u202a-\\u202e\\u2066-\\u2069]", "_")
                .replaceFirst("^[. ]+", "");
        // Preserve the operation and extension even for a long multi-byte source name.
        int bytes = 0;
        int split = full.length();
        while (split > 0) {
            int cp = full.codePointBefore(split);
            bytes += new String(Character.toChars(cp)).getBytes(StandardCharsets.UTF_8).length;
            if (bytes > 180) break;
            split -= Character.charCount(cp);
        }
        return full.substring(split);
    }

    interface Destination {
        OutputStream write() throws IOException;
        InputStream read() throws IOException;
    }

    enum Result { VERIFIED, UNREADABLE, MISMATCH }

    private static MessageDigest digest() {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
    }

    static Result save(File source, long expected, Destination destination) throws IOException {
        if (!source.isFile() || source.length() != expected) throw new IOException("Export changed");
        MessageDigest sent = digest();
        try (OutputStream out = destination.write()) {
            if (out == null) throw new IOException("No output stream");
            if (Files.copy(source.toPath(), new DigestOutputStream(out, sent)) != expected)
                throw new IOException("Incomplete export");
            out.flush();
        }
        try (InputStream in = destination.read()) {
            if (in == null) return Result.UNREADABLE;
            MessageDigest received = digest();
            byte[] buffer = new byte[65536];
            long remaining = expected;
            while (remaining > 0) {
                int count = in.read(buffer, 0, (int) Math.min(remaining, buffer.length));
                if (count <= 0) return Result.MISMATCH;
                received.update(buffer, 0, count);
                remaining -= count;
            }
            return in.read() == -1 && MessageDigest.isEqual(sent.digest(), received.digest())
                    ? Result.VERIFIED : Result.MISMATCH;
        } catch (IOException | RuntimeException unavailable) {
            return Result.UNREADABLE;
        }
    }
}
