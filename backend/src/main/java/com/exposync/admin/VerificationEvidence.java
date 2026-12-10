package com.exposync.admin;

import org.springframework.http.HttpStatus;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import javax.imageio.ImageIO;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.Set;

public final class VerificationEvidence {
    private static final int MAX_BYTES = 2 * 1024 * 1024;
    private static final long MAX_PIXELS = 12_000_000;
    private static final Set<String> FORMATS = Set.of("JPEG", "png");

    private VerificationEvidence() {}

    public static List<Document> read(String kind, MultipartFile institution, MultipartFile affiliation,
                                      MultipartFile representative) {
        return switch (kind) {
            case "college" -> List.of(document("RECOGNITION", institution), document("AFFILIATION", affiliation),
                    document("REPRESENTATIVE", representative));
            case "industry" -> List.of(document("BUSINESS_REGISTRATION", institution),
                    document("REPRESENTATIVE", representative));
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid evidence application.");
        };
    }

    private static Document document(String category, MultipartFile file) {
        if (file == null || file.isEmpty() || file.getSize() > MAX_BYTES) throw invalid();
        try (var input = ImageIO.createImageInputStream(new ByteArrayInputStream(file.getBytes()))) {
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw invalid();
            var reader = readers.next();
            try {
                reader.setInput(input, true, true);
                if (!FORMATS.contains(reader.getFormatName())
                        || (long) reader.getWidth(0) * reader.getHeight(0) > MAX_PIXELS) throw invalid();
                var output = new ByteArrayOutputStream();
                if (!ImageIO.write(reader.read(0), "png", output) || output.size() > MAX_BYTES) throw invalid();
                return new Document(category, output.toByteArray());
            } finally {
                reader.dispose();
            }
        } catch (IOException ex) {
            throw invalid();
        }
    }

    private static ResponseStatusException invalid() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "Each document must be a readable PNG or JPEG image within the size limit.");
    }

    public record Document(String category, byte[] content) {}
}
