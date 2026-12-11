package com.exposync.admin;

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
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class VerificationEvidence {
    private static final int MAX_BYTES = 2 * 1024 * 1024;
    private static final long MAX_PIXELS = 12_000_000;
    private static final Set<String> UNSUPPORTED_PDF_KEYS = Set.of(
            "A", "AA", "OpenAction", "AcroForm", "XFA", "JavaScript", "JS", "EmbeddedFiles", "EF",
            "AF", "Collection", "RichMedia", "Annots", "Encrypt", "URI");

    private VerificationEvidence() {}

    public static List<Document> read(String kind, MultipartFile institution, MultipartFile affiliation,
                                      MultipartFile representative) {
        return read(kind, institution, affiliation, representative, true);
    }

    public static List<Document> read(String kind, MultipartFile institution, MultipartFile affiliation,
                               MultipartFile representative, boolean required) {
        if (!Set.of("college", "industry").contains(kind)) throw invalid();
        var result = new ArrayList<Document>();
        add(result, kind.equals("college") ? "RECOGNITION" : "BUSINESS_REGISTRATION", institution, required);
        if (kind.equals("college")) add(result, "AFFILIATION", affiliation, required);
        else if (affiliation != null) throw invalid();
        add(result, "REPRESENTATIVE", representative, required);
        return List.copyOf(result);
    }

    private static void add(List<Document> documents, String category, MultipartFile file, boolean required) {
        if (required || file != null) documents.add(document(category, file));
    }

    static List<String> categories(AdminModels.OrganizationKind kind) {
        return switch (kind) {
            case COLLEGE -> List.of("RECOGNITION", "AFFILIATION", "REPRESENTATIVE");
            case INDUSTRY -> List.of("BUSINESS_REGISTRATION", "REPRESENTATIVE");
        };
    }

    private static Document document(String category, MultipartFile file) {
        if (file == null || file.isEmpty() || file.getSize() > MAX_BYTES) throw invalid();
        String filename = file.getOriginalFilename();
        if (filename == null || filename.contains("/") || filename.contains("\\")
                || filename.contains(":") || filename.chars().anyMatch(Character::isISOControl)) throw invalid();
        int dot = filename.lastIndexOf('.');
        if (dot <= 0) throw invalid();
        String mime = switch (filename.substring(dot + 1).toLowerCase(Locale.ROOT)) {
            case "jpg", "jpeg" -> MediaType.IMAGE_JPEG_VALUE;
            case "png" -> MediaType.IMAGE_PNG_VALUE;
            case "pdf" -> MediaType.APPLICATION_PDF_VALUE;
            default -> throw invalid();
        };
        if (!mime.equalsIgnoreCase(file.getContentType())) throw invalid();
        try {
            byte[] bytes = file.getBytes();
            if (bytes.length == 0 || bytes.length > MAX_BYTES) throw invalid();
            if (mime.equals(MediaType.APPLICATION_PDF_VALUE)) return new Document(category, pdf(bytes), mime);
            return new Document(category, normalizedImage(bytes, mime), MediaType.IMAGE_PNG_VALUE);
        } catch (IOException | IllegalArgumentException ex) {
            throw invalid();
        }
    }

    private static byte[] normalizedImage(byte[] bytes, String mime) throws IOException {
        try (var input = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw invalid();
            var reader = readers.next();
            try {
                reader.setInput(input, true, true);
                String expected = mime.equals(MediaType.IMAGE_JPEG_VALUE) ? "JPEG" : "png";
                if (!expected.equalsIgnoreCase(reader.getFormatName())
                        || (long) reader.getWidth(0) * reader.getHeight(0) > MAX_PIXELS) throw invalid();
                var output = new ByteArrayOutputStream();
                if (!ImageIO.write(reader.read(0), "png", output) || output.size() > MAX_BYTES) throw invalid();
                return output.toByteArray();
            } finally {
                reader.dispose();
            }
        }
    }

    private static byte[] pdf(byte[] bytes) throws IOException {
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
                        if (UNSUPPORTED_PDF_KEYS.contains(key) || (dictionary instanceof COSStream && key.equals("F"))
                                || (key.equals("Type") && (COSName.getPDFName("EmbeddedFile").equals(entry.getValue())
                                || COSName.getPDFName("Filespec").equals(entry.getValue())))) throw invalid();
                        if (entry.getValue() != null) pending.add(entry.getValue());
                    }
                }
                case COSArray array -> array.forEach(pending::add);
                default -> { }
            }
        }
    }

    private static ResponseStatusException invalid() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "Use a readable PDF, JPG, JPEG or PNG up to 2 MB. Interactive and encrypted PDFs are unsupported.");
    }

    public record Document(String category, byte[] content, String mediaType) {}
}
