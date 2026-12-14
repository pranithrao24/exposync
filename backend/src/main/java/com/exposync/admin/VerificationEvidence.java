package com.exposync.admin;

import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSNull;
import org.apache.pdfbox.cos.COSNumber;
import org.apache.pdfbox.cos.COSObject;
import org.apache.pdfbox.cos.COSStream;
import org.apache.pdfbox.cos.COSString;
import org.apache.pdfbox.io.RandomAccessReadBuffer;
import org.apache.pdfbox.pdfparser.PDFParser;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import javax.imageio.ImageIO;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class VerificationEvidence {
    private static final Logger LOG = LoggerFactory.getLogger(VerificationEvidence.class);
    private static final int MAX_BYTES = 2 * 1024 * 1024;
    private static final long MAX_PIXELS = 12_000_000;
    private static final Set<String> PERMITTED_LINK_ANNOT_KEYS = Set.of(
            "Subtype", "Type", "Rect", "Border", "C", "H", "BS", "QuadPoints",
            "A", "Dest", "P", "StructParent", "Contents", "F", "NM", "M");
    private static final Set<String> PERMITTED_URI_SCHEMES = Set.of("http", "https", "mailto");
    private static final Set<String> UNSUPPORTED_PDF_KEYS = Set.of(
            "A", "AA", "OpenAction", "AcroForm", "XFA", "JavaScript", "JS", "EmbeddedFiles", "EF",
            "AF", "Collection", "RichMedia", "Annots", "Encrypt", "URI",
            "Launch", "SubmitForm", "ResetForm", "ImportData", "GoToR", "GoToE",
            "Sound", "Movie", "Rendition", "Named", "Thread", "3D");

    private VerificationEvidence() {}

    public static List<Document> read(String kind, MultipartFile institution, MultipartFile affiliation,
                                      MultipartFile representative) {
        return read(kind, institution, affiliation, representative, true);
    }

    public static List<Document> read(String kind, MultipartFile institution, MultipartFile affiliation,
                                      MultipartFile representative, boolean required) {
        if (!Set.of("college", "industry").contains(kind)) {
            throw invalid("UNKNOWN", "INVALID_KIND", 0);
        }
        var result = new ArrayList<Document>();
        add(result, kind.equals("college") ? "RECOGNITION" : "BUSINESS_REGISTRATION", institution, required);
        if (kind.equals("college")) add(result, "AFFILIATION", affiliation, required);
        else if (affiliation != null) throw invalid("AFFILIATION", "UNEXPECTED_CATEGORY", affiliation.getSize());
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
        if (file == null || file.isEmpty() || file.getSize() > MAX_BYTES) {
            throw invalid(category, "EMPTY_OR_OVERSIZE", file == null ? 0 : file.getSize());
        }
        long size = file.getSize();
        String filename = file.getOriginalFilename();
        if (filename == null || filename.contains("/") || filename.contains("\\")
                || filename.contains(":") || filename.chars().anyMatch(Character::isISOControl)) {
            throw invalid(category, "INVALID_FILENAME", size);
        }
        int dot = filename.lastIndexOf('.');
        if (dot <= 0) throw invalid(category, "UNSUPPORTED_EXTENSION", size);
        String mime = switch (filename.substring(dot + 1).toLowerCase(Locale.ROOT)) {
            case "jpg", "jpeg" -> MediaType.IMAGE_JPEG_VALUE;
            case "png" -> MediaType.IMAGE_PNG_VALUE;
            case "pdf" -> MediaType.APPLICATION_PDF_VALUE;
            default -> throw invalid(category, "UNSUPPORTED_EXTENSION", size);
        };
        if (!mime.equalsIgnoreCase(file.getContentType())) throw invalid(category, "MIME_MISMATCH", size);
        try {
            byte[] bytes = file.getBytes();
            if (bytes.length == 0 || bytes.length > MAX_BYTES) throw invalid(category, "EMPTY_OR_OVERSIZE", bytes.length);
            if (mime.equals(MediaType.APPLICATION_PDF_VALUE)) return new Document(category, pdf(category, bytes), mime);
            return new Document(category, normalizedImage(category, bytes, mime), MediaType.IMAGE_PNG_VALUE);
        } catch (IOException | IllegalArgumentException ex) {
            throw invalid(category, "CORRUPT_DOCUMENT", size);
        }
    }

    private static byte[] normalizedImage(String category, byte[] bytes, String mime) throws IOException {
        try (var input = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw invalid(category, "INVALID_IMAGE", bytes.length);
            var reader = readers.next();
            try {
                reader.setInput(input, true, true);
                String expected = mime.equals(MediaType.IMAGE_JPEG_VALUE) ? "JPEG" : "png";
                if (!expected.equalsIgnoreCase(reader.getFormatName())
                        || (long) reader.getWidth(0) * reader.getHeight(0) > MAX_PIXELS) {
                    throw invalid(category, "INVALID_IMAGE", bytes.length);
                }
                var output = new ByteArrayOutputStream();
                if (!ImageIO.write(reader.read(0), "png", output) || output.size() > MAX_BYTES) {
                    throw invalid(category, "EMPTY_OR_OVERSIZE", output.size());
                }
                return output.toByteArray();
            } finally {
                reader.dispose();
            }
        }
    }

    private static byte[] pdf(String category, byte[] bytes) throws IOException {
        String envelope = new String(bytes, StandardCharsets.ISO_8859_1);
        if (!envelope.startsWith("%PDF-") || !envelope.stripTrailing().endsWith("%%EOF")) {
            throw invalid(category, "INVALID_PDF_ENVELOPE", bytes.length);
        }
        byte[] sanitized;
        try (var source = new RandomAccessReadBuffer(bytes);
             var pdf = new PDFParser(source).parse(false)) {
            if (pdf.isEncrypted()) throw invalid(category, "ENCRYPTED_PDF", bytes.length);
            inspectPdf(category, bytes.length, pdf, true);
            int pages = pdf.getNumberOfPages();
            if (pages < 1 || pages > 25) throw invalid(category, "PAGE_LIMIT", bytes.length);
            stripPermittedNavigationAndLinks(pdf);
            var output = new ByteArrayOutputStream();
            pdf.save(output);
            if (output.size() > MAX_BYTES) throw invalid(category, "EMPTY_OR_OVERSIZE", output.size());
            sanitized = output.toByteArray();
        }
        revalidateSanitizedPdf(category, sanitized);
        return sanitized;
    }

    private static void stripPermittedNavigationAndLinks(PDDocument pdf) {
        pdf.getDocumentCatalog().getCOSObject().removeItem(COSName.OPEN_ACTION);
        for (PDPage page : pdf.getPages()) {
            page.getCOSObject().removeItem(COSName.ANNOTS);
        }
    }

    private static void revalidateSanitizedPdf(String category, byte[] sanitized) throws IOException {
        try (var source = new RandomAccessReadBuffer(sanitized);
             var reopened = new PDFParser(source).parse(false)) {
            if (reopened.isEncrypted()) throw invalid(category, "ENCRYPTED_PDF", sanitized.length);
            inspectPdf(category, sanitized.length, reopened, false);
            int pages = reopened.getNumberOfPages();
            if (pages < 1 || pages > 25) throw invalid(category, "PAGE_LIMIT", sanitized.length);
        }
    }

    private static void inspectPdf(String category, int sizeBytes, PDDocument pdf, boolean allowSanitizableLinks) {
        COSDictionary catalog = pdf.getDocumentCatalog().getCOSObject();
        var pending = new ArrayDeque<COSBase>();
        var seen = Collections.newSetFromMap(new IdentityHashMap<COSBase, Boolean>());
        pending.add(pdf.getDocument().getTrailer());
        while (!pending.isEmpty()) {
            COSBase value = pending.removeLast();
            if (!seen.add(value)) continue;
            if (seen.size() > 50_000 || pending.size() > 50_000) {
                throw invalid(category, "OBJECT_LIMIT", sizeBytes);
            }
            switch (value) {
                case COSObject object -> {
                    if (object.getObject() == null) throw invalid(category, "CORRUPT_DOCUMENT", sizeBytes);
                    pending.add(object.getObject());
                }
                case COSDictionary dictionary -> inspectDictionary(category, sizeBytes, dictionary, catalog, allowSanitizableLinks, pending);
                case COSArray array -> array.forEach(pending::add);
                default -> { }
            }
        }
    }

    private static void inspectDictionary(String category, int sizeBytes, COSDictionary dictionary,
                                          COSDictionary catalog, boolean allowSanitizableLinks,
                                          ArrayDeque<COSBase> pending) {
        boolean isCatalog = dictionary == catalog;
        boolean isPage = COSName.PAGE.equals(dictionary.getCOSName(COSName.TYPE));
        for (var entry : dictionary.entrySet()) {
            String key = entry.getKey().getName();
            COSBase entryValue = entry.getValue();
            if (allowSanitizableLinks && isCatalog && "OpenAction".equals(key)) {
                if (!isPermittedOpenAction(entryValue)) {
                    throw invalid(category, "UNSAFE_OPEN_ACTION", sizeBytes);
                }
                continue;
            }
            if (allowSanitizableLinks && isPage && "Annots".equals(key)) {
                if (!isPermittedAnnotations(entryValue)) {
                    throw invalid(category, "UNSUPPORTED_ANNOTATION", sizeBytes);
                }
                continue;
            }
            if (UNSUPPORTED_PDF_KEYS.contains(key) || (dictionary instanceof COSStream && "F".equals(key))
                    || ("Type".equals(key) && (COSName.getPDFName("EmbeddedFile").equals(entryValue)
                    || COSName.getPDFName("Filespec").equals(entryValue)))) {
                throw invalid(category, rejectionReasonForKey(key, entryValue), sizeBytes);
            }
            if (entryValue != null) pending.add(entryValue);
        }
    }

    private static String rejectionReasonForKey(String key, COSBase value) {
        if ("EmbeddedFiles".equals(key) || "EF".equals(key) || "AF".equals(key)
                || COSName.getPDFName("EmbeddedFile").equals(value)
                || COSName.getPDFName("Filespec").equals(value)) {
            return "EMBEDDED_FILE";
        }
        if ("JavaScript".equals(key) || "JS".equals(key) || "Launch".equals(key)
                || "A".equals(key) || "AA".equals(key) || "OpenAction".equals(key)) {
            return "PROHIBITED_ACTION";
        }
        return "UNSUPPORTED_PDF_FEATURE_" + key.toUpperCase(Locale.ROOT);
    }

    private static boolean isPermittedOpenAction(COSBase raw) {
        COSBase value = dereference(raw);
        if (value instanceof COSArray) return isPermittedDestination(value);
        if (!(value instanceof COSDictionary dict)) return false;
        if (!Set.of("S", "D", "Type").containsAll(keyNames(dict))) return false;
        if (!COSName.getPDFName("GoTo").equals(dict.getCOSName(COSName.S))) return false;
        return isPermittedDestination(dict.getItem(COSName.D));
    }

    private static boolean isPermittedAnnotations(COSBase raw) {
        COSBase value = dereference(raw);
        if (!(value instanceof COSArray array)) return false;
        if (array.size() > 500) return false;
        for (COSBase item : array) {
            COSBase resolved = dereference(item);
            if (!(resolved instanceof COSDictionary annot)) return false;
            if (!COSName.getPDFName("Link").equals(annot.getCOSName(COSName.SUBTYPE))) return false;
            for (String key : keyNames(annot)) {
                if (!PERMITTED_LINK_ANNOT_KEYS.contains(key)) return false;
            }
            COSBase flags = annot.getItem(COSName.F);
            if (flags != null && !(dereference(flags) instanceof COSNumber)) return false;
            COSBase borderStyle = annot.getItem(COSName.getPDFName("BS"));
            if (borderStyle != null && !isPermittedBorderStyle(borderStyle)) return false;
            COSBase action = annot.getItem(COSName.A);
            if (action != null && !isPermittedLinkAction(action)) return false;
            COSBase dest = annot.getItem(COSName.DEST);
            if (dest != null && !isPermittedDestination(dest)) return false;
        }
        return true;
    }

    private static boolean isPermittedBorderStyle(COSBase raw) {
        COSBase value = dereference(raw);
        if (!(value instanceof COSDictionary bs)) return false;
        return Set.of("Type", "W", "S", "D").containsAll(keyNames(bs));
    }

    private static boolean isPermittedLinkAction(COSBase raw) {
        COSBase value = dereference(raw);
        if (!(value instanceof COSDictionary action)) return false;
        COSName subtype = action.getCOSName(COSName.S);
        if (COSName.URI.equals(subtype)) {
            if (!Set.of("S", "URI", "Type", "IsMap").containsAll(keyNames(action))) return false;
            COSBase uriVal = dereference(action.getItem(COSName.URI));
            if (!(uriVal instanceof COSString uriStr)) return false;
            return isPermittedUri(uriStr.getString());
        }
        if (COSName.getPDFName("GoTo").equals(subtype)) {
            if (!Set.of("S", "D", "Type").containsAll(keyNames(action))) return false;
            return isPermittedDestination(action.getItem(COSName.D));
        }
        return false;
    }

    private static boolean isPermittedUri(String rawUri) {
        if (rawUri == null || rawUri.isBlank() || rawUri.length() > 2048) return false;
        try {
            String scheme = URI.create(rawUri.strip()).getScheme();
            return scheme != null && PERMITTED_URI_SCHEMES.contains(scheme.toLowerCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    private static boolean isPermittedDestination(COSBase raw) {
        COSBase value = dereference(raw);
        if (value instanceof COSName || value instanceof COSString) return true;
        if (!(value instanceof COSArray array) || array.size() == 0 || array.size() > 16) return false;
        for (COSBase elem : array) {
            if (!(elem instanceof COSObject || elem instanceof COSNumber
                    || elem instanceof COSName || elem instanceof COSNull)) {
                return false;
            }
        }
        return true;
    }

    private static COSBase dereference(COSBase base) {
        COSBase current = base;
        int depth = 0;
        while (current instanceof COSObject obj && depth++ < 8) {
            current = obj.getObject();
        }
        return current;
    }

    private static Set<String> keyNames(COSDictionary dict) {
        var names = new java.util.HashSet<String>();
        for (var entry : dict.entrySet()) {
            names.add(entry.getKey().getName());
        }
        return names;
    }

    private static ResponseStatusException invalid(String category, String reason, long sizeBytes) {
        LOG.warn("Rejected registration document: category={} reason={} sizeBytes={} correlationId={}",
                category, reason, sizeBytes, correlationId());
        return new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "Use a readable PDF, JPG, JPEG or PNG up to 2 MB. Interactive and encrypted PDFs are unsupported.");
    }

    private static String correlationId() {
        if (!(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs)) {
            return "none";
        }
        var req = attrs.getRequest();
        String id = req.getHeader("X-Railway-Request-Id");
        if (id == null || id.isBlank()) id = req.getHeader("X-Request-Id");
        if (id == null || id.isBlank()) return "none";
        String cleaned = id.strip();
        return cleaned.matches("[A-Za-z0-9._-]{1,64}") ? cleaned : "invalid";
    }

    public record Document(String category, byte[] content, String mediaType) {}
}
