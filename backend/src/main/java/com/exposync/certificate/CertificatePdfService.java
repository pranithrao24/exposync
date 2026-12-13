package com.exposync.certificate;

import com.exposync.certificate.CertificateModels.CertificateRecord;
import com.exposync.certificate.CertificateModels.CertificateStatus;
import com.exposync.opportunity.OpportunityModels.ExposureType;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;

@Component
public class CertificatePdfService {
    public static final String DEFAULT_PUBLIC_VERIFY_BASE_URL = "http://localhost:5173/verify-certificate";
    private static final List<Path> UNICODE_FONT_CANDIDATES = List.of(
            Path.of("C:\\Windows\\Fonts\\arial.ttf"),
            Path.of("C:\\Windows\\Fonts\\segoeui.ttf"),
            Path.of("/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf"),
            Path.of("/usr/share/fonts/truetype/liberation/LiberationSans-Regular.ttf"));
    private static final List<Path> UNICODE_BOLD_FONT_CANDIDATES = List.of(
            Path.of("C:\\Windows\\Fonts\\arialbd.ttf"),
            Path.of("C:\\Windows\\Fonts\\segoeuib.ttf"),
            Path.of("/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf"),
            Path.of("/usr/share/fonts/truetype/liberation/LiberationSans-Bold.ttf"));

    private final String publicVerifyBaseUrl;
    private final Path regularTtf;
    private final Path boldTtf;

    public CertificatePdfService(Environment environment) {
        String configured = environment.getProperty("EXPOSYNC_PUBLIC_VERIFY_BASE_URL", "").strip();
        this.publicVerifyBaseUrl = validateBaseUrl(configured.isEmpty() ? DEFAULT_PUBLIC_VERIFY_BASE_URL : configured);
        this.regularTtf = firstReadable(UNICODE_FONT_CANDIDATES);
        this.boldTtf = firstReadable(UNICODE_BOLD_FONT_CANDIDATES);
    }

    public String buildVerificationUrl(String verificationToken) {
        return publicVerifyBaseUrl + "?token=" + verificationToken;
    }

    public String buildQrDataUrl(String verificationToken) {
        boolean[][] matrix = QrCodeEncoder.encode(buildVerificationUrl(verificationToken));
        return QrCodeEncoder.toPngDataUrl(matrix, 6, 4);
    }

    public byte[] renderCertificatePdf(CertificateRecord cert) {
        PDRectangle landscapeA4 = new PDRectangle(PDRectangle.A4.getHeight(), PDRectangle.A4.getWidth());
        float pageW = landscapeA4.getWidth();
        float pageH = landscapeA4.getHeight();

        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage(landscapeA4);
            doc.addPage(page);

            FontBundle fonts = loadFonts(doc);
            boolean[][] qrMatrix = QrCodeEncoder.encode(buildVerificationUrl(cert.verificationToken()));

            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                // Background & outer framing
                cs.setNonStrokingColor(new Color(248, 250, 252));
                cs.addRect(0, 0, pageW, pageH);
                cs.fill();

                cs.setNonStrokingColor(Color.WHITE);
                cs.addRect(26, 26, pageW - 52, pageH - 52);
                cs.fill();

                cs.setStrokingColor(new Color(15, 118, 110));
                cs.setLineWidth(2.4f);
                cs.addRect(26, 26, pageW - 52, pageH - 52);
                cs.stroke();

                cs.setStrokingColor(new Color(203, 213, 225));
                cs.setLineWidth(0.9f);
                cs.addRect(34, 34, pageW - 68, pageH - 68);
                cs.stroke();

                // Header accent bar
                cs.setNonStrokingColor(new Color(15, 23, 42));
                cs.addRect(34, pageH - 104, pageW - 68, 70);
                cs.fill();

                writeText(cs, fonts.bold, 20, new Color(255, 255, 255), 54, pageH - 68, "ExpoSync", fonts.supportsUnicode);
                writeText(cs, fonts.regular, 10, new Color(148, 163, 184), 54, pageH - 86,
                        "Verified Industrial Exposure Credential", fonts.supportsUnicode);

                String serialText = "Ref: " + cert.serialNumber();
                float serialWidth = safeTextWidth(fonts.bold, serialText, 11, fonts.supportsUnicode);
                writeText(cs, fonts.bold, 11, new Color(204, 251, 241),
                        pageW - 54 - serialWidth, pageH - 72, serialText, fonts.supportsUnicode);

                // Revocation banner if revoked
                if (cert.status() == CertificateStatus.REVOKED) {
                    cs.setNonStrokingColor(new Color(185, 28, 28));
                    cs.addRect(34, pageH - 134, pageW - 68, 24);
                    cs.fill();
                    writeText(cs, fonts.bold, 11, Color.WHITE, 54, pageH - 126,
                            "REVOKED - INVALID CREDENTIAL (Revoked " + safeStr(cert.revokedAt()) + ")",
                            fonts.supportsUnicode);
                }

                float cursorY = cert.status() == CertificateStatus.REVOKED ? pageH - 162 : pageH - 142;
                writeText(cs, fonts.bold, 12, new Color(15, 118, 110), 54, cursorY,
                        "CERTIFICATE OF INDUSTRIAL EXPOSURE", fonts.supportsUnicode);
                cursorY -= 21;

                writeText(cs, fonts.regular, 11, new Color(71, 85, 105), 54, cursorY,
                        "This confirms that", fonts.supportsUnicode);
                cursorY -= 24;

                // Adaptive sizing keeps upper identity + opportunity copy clear of footer metadata even at 160-char limits
                List<String> nameLines = wrapText(fonts.bold, cert.studentName(), 24, pageW - 140, fonts.supportsUnicode);
                float nameFontSize = nameLines.size() <= 1 ? 24f : (nameLines.size() == 2 ? 19f : 15.5f);
                if (nameLines.size() > 1) {
                    nameLines = wrapText(fonts.bold, cert.studentName(), nameFontSize, pageW - 140, fonts.supportsUnicode);
                }
                float nameLead = nameLines.size() <= 1 ? 26f : nameFontSize + 5f;
                for (String line : nameLines) {
                    writeText(cs, fonts.bold, nameFontSize, new Color(15, 23, 42), 54, cursorY, line, fonts.supportsUnicode);
                    cursorY -= nameLead;
                }

                String affiliation = "of " + cert.collegeName()
                        + (cert.departmentName() != null && !cert.departmentName().isBlank()
                        ? " (" + cert.departmentName() + ")"
                        : "");
                List<String> affLines = wrapText(fonts.regular, affiliation, 11.5f, pageW - 240, fonts.supportsUnicode);
                float affFontSize = affLines.size() > 1 ? 10.2f : 11.5f;
                if (affLines.size() > 1) {
                    affLines = wrapText(fonts.regular, affiliation, affFontSize, pageW - 240, fonts.supportsUnicode);
                }
                for (String line : affLines) {
                    writeText(cs, fonts.regular, affFontSize, new Color(51, 65, 85), 54, cursorY, line, fonts.supportsUnicode);
                    cursorY -= 14f;
                }
                cursorY -= 4f;

                String statement = "has successfully completed verified " + exposureLabel(cert.exposureType())
                        + " hosted by " + cert.industryName() + " under the program:";
                List<String> stmtLines = wrapText(fonts.regular, statement, 11.5f, pageW - 240, fonts.supportsUnicode);
                float stmtFontSize = stmtLines.size() > 1 ? 10.2f : 11.5f;
                if (stmtLines.size() > 1) {
                    stmtLines = wrapText(fonts.regular, statement, stmtFontSize, pageW - 240, fonts.supportsUnicode);
                }
                for (String line : stmtLines) {
                    writeText(cs, fonts.regular, stmtFontSize, new Color(51, 65, 85), 54, cursorY, line, fonts.supportsUnicode);
                    cursorY -= 14f;
                }
                cursorY -= 3f;

                List<String> oppLines = wrapText(fonts.bold, cert.opportunityTitle(), 15.5f, pageW - 240, fonts.supportsUnicode);
                float oppFontSize = oppLines.size() <= 1 ? 15.5f : (oppLines.size() == 2 ? 13.5f : 11.8f);
                if (oppLines.size() > 1) {
                    oppLines = wrapText(fonts.bold, cert.opportunityTitle(), oppFontSize, pageW - 240, fonts.supportsUnicode);
                }
                float oppLead = oppFontSize + 4.5f;
                for (String line : oppLines) {
                    writeText(cs, fonts.bold, oppFontSize, new Color(15, 118, 110), 54, cursorY, line, fonts.supportsUnicode);
                    cursorY -= oppLead;
                }

                // Details grid + QR column
                float qrSize = 114f;
                float qrX = pageW - 54 - qrSize;
                float qrY = 82f;
                drawQrMatrix(cs, qrMatrix, qrX, qrY, qrSize);
                writeText(cs, fonts.bold, 8.5f, new Color(15, 23, 42), qrX, qrY - 12,
                        "Scan QR to verify authenticity", fonts.supportsUnicode);

                float boxTop = Math.min(cursorY - 6f, 224f);
                float minMetaY = 68f;
                float leftW = qrX - 78;
                String durationText = cert.verifiedDurationMinutes() != null
                        ? cert.verifiedDurationMinutes() + " min attended (Scheduled " + cert.scheduledDurationMinutes() + " min)"
                        : "Scheduled " + cert.scheduledDurationMinutes() + " min (manual attendance verification)";

                List<String> metaLines = new ArrayList<>();
                metaLines.add("Completion Date: " + safeDateOnly(cert.completionDate()) + "   |   Issued: " + safeDateOnly(cert.issuedAt()));
                metaLines.add("Exposure Duration: " + durationText);
                metaLines.add("Assessment Outcome (v" + cert.assessmentVersion() + "): "
                        + cert.overallScore() + " / 5.00 (" + cert.overallPercentage() + "%) — " + cert.grade());
                if (cert.skillsSummary() != null && !cert.skillsSummary().isBlank()) {
                    metaLines.add("Verified Skills: " + cert.skillsSummary());
                }
                metaLines.add("Verification URL: " + buildVerificationUrl(cert.verificationToken()));

                float metaFontSize = 9.5f;
                float metaLead = 13.5f;
                List<String> wrappedMeta = wrapAllMetaLines(fonts.regular, metaLines, metaFontSize, leftW, fonts.supportsUnicode);
                if (boxTop - (wrappedMeta.size() * metaLead) < minMetaY) {
                    metaFontSize = 8.2f;
                    metaLead = 10.6f;
                    wrappedMeta = wrapAllMetaLines(fonts.regular, metaLines, metaFontSize, leftW, fonts.supportsUnicode);
                }
                if (boxTop - (wrappedMeta.size() * metaLead) < minMetaY) {
                    metaFontSize = 7.4f;
                    metaLead = 9.4f;
                    wrappedMeta = wrapAllMetaLines(fonts.regular, metaLines, metaFontSize, leftW, fonts.supportsUnicode);
                }

                float metaY = boxTop;
                for (String wrapped : wrappedMeta) {
                    if (metaY < minMetaY) break;
                    writeText(cs, fonts.regular, metaFontSize, new Color(30, 41, 59), 54, metaY, wrapped, fonts.supportsUnicode);
                    metaY -= metaLead;
                }

                // Footer disclaimer wrapped safely inside horizontal page frame
                cs.setStrokingColor(new Color(226, 232, 240));
                cs.setLineWidth(0.75f);
                cs.moveTo(54, 60);
                cs.lineTo(pageW - 54, 60);
                cs.stroke();

                String disclaimer = "Issued by " + cert.industryName() + " via ExpoSync Ledger (" + cert.title()
                        + "). Verified attendance & college-approved assessment required. Not a statutory seal.";
                List<String> footerLines = wrapText(fonts.regular, disclaimer, 7.5f, pageW - 108, fonts.supportsUnicode);
                float footerY = footerLines.size() > 1 ? 50f : 44f;
                for (int i = 0; i < Math.min(2, footerLines.size()); i++) {
                    writeText(cs, fonts.regular, 7.5f, new Color(100, 116, 139), 54, footerY - i * 9.5f,
                            footerLines.get(i), fonts.supportsUnicode);
                }
            }

            doc.save(out);
            return out.toByteArray();
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to generate certificate PDF.", ex);
        }
    }

    public FontBundle loadFonts(PDDocument doc) {
        if (regularTtf != null && boldTtf != null) {
            try {
                PDFont reg = PDType0Font.load(doc, regularTtf.toFile());
                PDFont bold = PDType0Font.load(doc, boldTtf.toFile());
                return new FontBundle(reg, bold, true);
            } catch (IOException ignored) {
                // Fallback below
            }
        }
        return new FontBundle(
                new PDType1Font(Standard14Fonts.FontName.HELVETICA),
                new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD),
                false);
    }

    private static void drawQrMatrix(PDPageContentStream cs, boolean[][] matrix, float x, float y, float totalSize)
            throws IOException {
        cs.setNonStrokingColor(Color.WHITE);
        cs.addRect(x, y, totalSize, totalSize);
        cs.fill();

        int count = matrix.length;
        float modSize = totalSize / (count + 8f); // ISO/IEC 18004 4-module white quiet zone on all sides
        float originX = x + 4f * modSize;
        float originY = y + totalSize - 4f * modSize;
        cs.setNonStrokingColor(Color.BLACK);
        for (int r = 0; r < count; r++) {
            for (int c = 0; c < count; c++) {
                if (matrix[r][c]) {
                    float px = originX + c * modSize;
                    float py = originY - (r + 1) * modSize;
                    cs.addRect(px, py, modSize, modSize);
                }
            }
        }
        cs.fill();
    }

    private static List<String> wrapAllMetaLines(
            PDFont font, List<String> entries, float fontSize, float maxWidth, boolean unicodeSupported)
            throws IOException {
        List<String> out = new ArrayList<>();
        for (String entry : entries) {
            out.addAll(wrapText(font, entry, fontSize, maxWidth, unicodeSupported));
        }
        return out;
    }

    public static void writeText(
            PDPageContentStream cs, PDFont font, float fontSize, Color color,
            float x, float y, String text, boolean unicodeSupported) throws IOException {
        String safe = sanitizeForFont(text, unicodeSupported);
        cs.beginText();
        cs.setFont(font, fontSize);
        cs.setNonStrokingColor(color);
        cs.newLineAtOffset(x, y);
        cs.showText(safe);
        cs.endText();
    }

    public static float safeTextWidth(PDFont font, String text, float fontSize, boolean unicodeSupported)
            throws IOException {
        return font.getStringWidth(sanitizeForFont(text, unicodeSupported)) / 1000f * fontSize;
    }

    public static List<String> wrapText(
            PDFont font, String raw, float fontSize, float maxWidth, boolean unicodeSupported) throws IOException {
        String cleaned = sanitizeForFont(raw, unicodeSupported);
        List<String> lines = new ArrayList<>();
        String[] words = cleaned.split("\\s+");
        StringBuilder current = new StringBuilder();
        for (String word : words) {
            if (word.isEmpty()) continue;
            if (current.isEmpty()) {
                current.append(word);
                continue;
            }
            String trial = current + " " + word;
            if (font.getStringWidth(trial) / 1000f * fontSize <= maxWidth) {
                current.append(' ').append(word);
            } else {
                lines.add(current.toString());
                current = new StringBuilder(word);
            }
        }
        if (!current.isEmpty()) {
            lines.add(current.toString());
        }
        return lines.isEmpty() ? List.of("") : lines;
    }

    public static String sanitizeForFont(String text, boolean unicodeSupported) {
        if (text == null) return "";
        String cleaned = text.replace('\r', ' ').replace('\n', ' ').strip();
        if (unicodeSupported) {
            return cleaned;
        }
        String normalized = Normalizer.normalize(cleaned, Normalizer.Form.NFKD).replaceAll("\\p{M}", "");
        StringBuilder sb = new StringBuilder(normalized.length());
        for (int i = 0; i < normalized.length(); i++) {
            char ch = normalized.charAt(i);
            sb.append((ch >= 0x20 && ch <= 0xFF) ? ch : '?');
        }
        return sb.toString();
    }

    public static String exposureLabel(ExposureType type) {
        return switch (type) {
            case INDUSTRIAL_VISIT -> "an Industrial Visit";
            case PRACTICAL_TRAINING -> "Practical Training";
            case PROFESSIONAL_SHADOWING -> "Professional Shadowing";
            case LIVE_INDUSTRY_PROJECT -> "a Live Industry Project";
            case SUPERVISED_EQUIPMENT_USAGE -> "Supervised Equipment Usage";
        };
    }

    public static String safeDateOnly(String iso) {
        if (iso == null || iso.isBlank()) return "-";
        return iso.length() >= 10 ? iso.substring(0, 10) : iso;
    }

    private static String safeStr(String s) {
        return s == null ? "" : s;
    }

    public static String validateCleanHttpUrl(String raw, String propertyName) {
        URI uri;
        try {
            uri = URI.create(raw);
        } catch (IllegalArgumentException invalid) {
            throw new IllegalStateException("Invalid " + propertyName + " configuration.");
        }
        String scheme = uri.getScheme();
        if (scheme == null || (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme))
                || uri.getHost() == null || uri.getRawUserInfo() != null || uri.getRawFragment() != null
                || uri.getRawQuery() != null) {
            throw new IllegalStateException(
                    propertyName + " must be a clean http(s) URL without query or fragment.");
        }
        return raw.endsWith("/") ? raw.substring(0, raw.length() - 1) : raw;
    }

    private static String validateBaseUrl(String raw) {
        return validateCleanHttpUrl(raw, "EXPOSYNC_PUBLIC_VERIFY_BASE_URL");
    }

    private static Path firstReadable(List<Path> paths) {
        for (Path p : paths) {
            if (Files.isRegularFile(p) && Files.isReadable(p)) {
                return p;
            }
        }
        return null;
    }

    public record FontBundle(PDFont regular, PDFont bold, boolean supportsUnicode) {}
}
