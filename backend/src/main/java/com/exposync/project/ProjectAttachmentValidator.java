package com.exposync.project;

import com.exposync.project.ProjectModels.ValidatedAttachment;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSObject;
import org.apache.pdfbox.cos.COSStream;
import org.apache.pdfbox.io.RandomAccessReadBuffer;
import org.apache.pdfbox.pdfparser.PDFParser;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import javax.imageio.ImageIO;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.HexFormat;
import java.util.IdentityHashMap;
import java.util.Locale;
import java.util.Set;

public final class ProjectAttachmentValidator {
    public static final int MAX_BYTES = 2 * 1024 * 1024;
    private static final long MAX_PIXELS = 12_000_000;
    private static final Set<String> UNSUPPORTED_PDF_KEYS = Set.of(
            "A", "AA", "OpenAction", "AcroForm", "XFA", "JavaScript", "JS", "EmbeddedFiles", "EF",
            "AF", "Collection", "RichMedia", "Annots", "Encrypt", "URI");

    private ProjectAttachmentValidator() {}

    public static ValidatedAttachment readOptional(MultipartFile file) {
        if (file == null) return null;
        if (file.isEmpty() || file.getSize() > MAX_BYTES) throw invalid();

        String rawName = file.getOriginalFilename();
        if (rawName == null) throw invalid();
        String filename = rawName.strip();
        if (filename.isEmpty() || filename.length() > 255
                || filename.contains("/") || filename.contains("\\") || filename.contains(":")
                || filename.chars().anyMatch(Character::isISOControl)) {
            throw invalid();
        }

        int dot = filename.lastIndexOf('.');
        if (dot <= 0) throw invalid();
        String ext = filename.substring(dot + 1).toLowerCase(Locale.ROOT);
        String expectedMime = switch (ext) {
            case "jpg", "jpeg" -> MediaType.IMAGE_JPEG_VALUE;
            case "png" -> MediaType.IMAGE_PNG_VALUE;
            case "pdf" -> MediaType.APPLICATION_PDF_VALUE;
            default -> throw invalid();
        };

        String declaredMime = file.getContentType();
        if (declaredMime != null && !declaredMime.isBlank() && !expectedMime.equalsIgnoreCase(declaredMime)) {
            throw invalid();
        }

        try {
            byte[] rawBytes = file.getBytes();
            if (rawBytes.length == 0 || rawBytes.length > MAX_BYTES) throw invalid();
            byte[] normalizedBytes;
            String storedMime;
            if (MediaType.APPLICATION_PDF_VALUE.equals(expectedMime)) {
                normalizedBytes = sanitizePdf(rawBytes);
                storedMime = MediaType.APPLICATION_PDF_VALUE;
            } else {
                normalizedBytes = sanitizeImage(rawBytes, expectedMime);
                storedMime = MediaType.IMAGE_PNG_VALUE;
            }
            return new ValidatedAttachment(
                    filename,
                    storedMime,
                    normalizedBytes.length,
                    sha256Hex(normalizedBytes),
                    normalizedBytes);
        } catch (IOException | IllegalArgumentException ex) {
            throw invalid();
        }
    }

    private static byte[] sanitizeImage(byte[] bytes, String mime) throws IOException {
        try (var input = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw invalid();
            var reader = readers.next();
            try {
                reader.setInput(input, true, true);
                String expected = MediaType.IMAGE_JPEG_VALUE.equals(mime) ? "JPEG" : "png";
                if (!expected.equalsIgnoreCase(reader.getFormatName())
                        || (long) reader.getWidth(0) * reader.getHeight(0) > MAX_PIXELS) {
                    throw invalid();
                }
                var output = new ByteArrayOutputStream();
                if (!ImageIO.write(reader.read(0), "png", output) || output.size() > MAX_BYTES) {
                    throw invalid();
                }
                return output.toByteArray();
            } finally {
                reader.dispose();
            }
        }
    }

    private static byte[] sanitizePdf(byte[] bytes) throws IOException {
        String envelope = new String(bytes, StandardCharsets.ISO_8859_1);
        if (!envelope.startsWith("%PDF-") || !envelope.stripTrailing().endsWith("%%EOF")) throw invalid();
        try (var source = new RandomAccessReadBuffer(bytes);
             var pdf = new PDFParser(source).parse(false)) {
            if (pdf.isEncrypted()) throw invalid();
            inspectPdf(pdf.getDocument().getTrailer());
            int pages = pdf.getNumberOfPages();
            if (pages < 1 || pages > 25) throw invalid();
            var output = new ByteArrayOutputStream();
            pdf.save(output);
            if (output.size() > MAX_BYTES) throw invalid();
            return output.toByteArray();
        }
    }

    private static void inspectPdf(COSBase root) {
        var pending = new ArrayDeque<COSBase>();
        var seen = Collections.newSetFromMap(new IdentityHashMap<COSBase, Boolean>());
        pending.add(root);
        while (!pending.isEmpty()) {
            COSBase value = pending.removeLast();
            if (!seen.add(value)) continue;
            if (seen.size() > 50_000 || pending.size() > 50_000) throw invalid();
            switch (value) {
                case COSObject object -> {
                    if (object.getObject() == null) throw invalid();
                    pending.add(object.getObject());
                }
                case COSDictionary dictionary -> {
                    for (var entry : dictionary.entrySet()) {
                        String key = entry.getKey().getName();
                        if (UNSUPPORTED_PDF_KEYS.contains(key)
                                || (dictionary instanceof COSStream && key.equals("F"))
                                || (key.equals("Type")
                                    && (COSName.getPDFName("EmbeddedFile").equals(entry.getValue())
                                        || COSName.getPDFName("Filespec").equals(entry.getValue())))) {
                            throw invalid();
                        }
                        if (entry.getValue() != null) pending.add(entry.getValue());
                    }
                }
                case COSArray array -> array.forEach(pending::add);
                default -> { }
            }
        }
    }

    private static String sha256Hex(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static ResponseStatusException invalid() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "Use a readable PDF, JPG, JPEG or PNG up to 2 MB. Interactive and encrypted PDFs are unsupported.");
    }
}
