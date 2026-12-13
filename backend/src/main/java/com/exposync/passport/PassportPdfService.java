package com.exposync.passport;

import com.exposync.certificate.CertificateModels.CertificateStatus;
import com.exposync.certificate.CertificatePdfService;
import com.exposync.certificate.CertificatePdfService.FontBundle;
import com.exposync.opportunity.OpportunityModels.ExposureType;
import com.exposync.passport.PassportModels.PassportExposureEntry;
import com.exposync.passport.PassportModels.PassportSkillItem;
import com.exposync.passport.PassportModels.PassportSummaryMetrics;
import com.exposync.passport.PassportModels.PublicPassportExposureItem;
import com.exposync.passport.PassportModels.PublicPassportResponse;
import com.exposync.passport.PassportModels.PublicPassportSkillItem;
import com.exposync.passport.PassportModels.StudentPassportResponse;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Component
public class PassportPdfService {
    public static final String DEFAULT_PUBLIC_SHARE_BASE_URL = "http://localhost:5173/shared-passport";

    private static final Color SLATE_DARK = new Color(15, 23, 42);
    private static final Color TEAL_ACCENT = new Color(15, 118, 110);
    private static final Color SLATE_TEXT = new Color(51, 65, 85);
    private static final Color SLATE_MUTED = new Color(100, 116, 139);
    private static final Color BORDER_LIGHT = new Color(203, 213, 225);
    private static final Color BG_SOFT = new Color(248, 250, 252);
    private static final Color BG_PILL = new Color(240, 253, 250);

    private static final float PAGE_W = PDRectangle.A4.getWidth();
    private static final float PAGE_H = PDRectangle.A4.getHeight();
    private static final float MARGIN = 42f;
    private static final float CONTENT_W = PAGE_W - (2 * MARGIN);
    private static final float BOTTOM_FLOOR = 56f;

    private final CertificatePdfService certificatePdf;
    private final String publicShareBaseUrl;

    public PassportPdfService(CertificatePdfService certificatePdf, Environment environment) {
        this.certificatePdf = certificatePdf;
        String configured = environment.getProperty("EXPOSYNC_PUBLIC_PASSPORT_SHARE_BASE_URL", "").strip();
        this.publicShareBaseUrl = CertificatePdfService.validateCleanHttpUrl(
                configured.isEmpty() ? DEFAULT_PUBLIC_SHARE_BASE_URL : configured,
                "EXPOSYNC_PUBLIC_PASSPORT_SHARE_BASE_URL");
    }

    public String buildShareUrl(String rawToken) {
        return publicShareBaseUrl + "?token=" + rawToken;
    }

    public String buildPublicCertificateReferenceUrl(String serialNumber) {
        if (serialNumber == null || serialNumber.isBlank()) {
            return null;
        }
        String base = certificatePdf.buildVerificationUrl("").replace("?token=", "");
        return base + "?reference=" + serialNumber;
    }

    public String buildAuthenticatedCertificateUrl(String verificationToken) {
        if (verificationToken == null || verificationToken.isBlank()) {
            return null;
        }
        return certificatePdf.buildVerificationUrl(verificationToken);
    }

    public byte[] renderStudentPassportPdf(
            StudentPassportResponse passport,
            List<PassportExposureEntry> allVerifiedExposures,
            Map<Long, String> validCertificateUrlsByCertId,
            String generatedAtUtc) {
        List<PdfExposureRow> rows = allVerifiedExposures.stream()
                .map(e -> {
                    boolean activeCert = e.certificateId() != null
                            && e.certificateSerialNumber() != null
                            && (e.certificateStatus() == CertificateStatus.ISSUED
                                || e.certificateStatus() == CertificateStatus.REISSUED);
                    String certSerial = activeCert ? e.certificateSerialNumber() : null;
                    String certUrl = activeCert ? validCertificateUrlsByCertId.get(e.certificateId()) : null;
                    List<String> skillNames = e.skills().stream().map(PassportSkillItem::skillName).toList();
                    return new PdfExposureRow(
                            e.opportunityTitle(),
                            e.exposureType(),
                            e.industryName(),
                            e.sessionTitle(),
                            e.sessionStartAt(),
                            e.sessionEndAt(),
                            e.scheduledDurationMinutes(),
                            e.verifiedDurationMinutes(),
                            e.grade(),
                            e.overallScore(),
                            e.overallPercentage(),
                            certSerial,
                            certUrl,
                            skillNames);
                })
                .toList();
        List<PdfSkillRow> skillRows = passport.skills().stream()
                .map(s -> new PdfSkillRow(s.skillName(), s.category(), s.industryName(), s.rating()))
                .toList();

        return renderDocument(new PdfPassportDocument(
                "ExpoSync Exposure Passport",
                "Authenticated Verified Industrial Exposure Record",
                generatedAtUtc,
                passport.student().studentName(),
                passport.student().collegeName(),
                passport.student().departmentName(),
                true,
                passport.summary(),
                rows,
                skillRows));
    }

    public byte[] renderPublicPassportPdf(PublicPassportResponse publicPassport, String generatedAtUtc) {
        boolean includeScores = publicPassport.visibilityScope() == PassportModels.PassportShareScope.FULL_PORTFOLIO;
        List<PdfExposureRow> rows = publicPassport.exposures().stream()
                .map(e -> new PdfExposureRow(
                        e.opportunityTitle(),
                        e.exposureType(),
                        e.industryName(),
                        e.sessionTitle(),
                        e.sessionStartAt(),
                        e.sessionEndAt(),
                        e.scheduledDurationMinutes(),
                        e.verifiedDurationMinutes(),
                        e.grade(),
                        e.overallScore(),
                        e.overallPercentage(),
                        e.certificateSerialNumber(),
                        e.certificateVerificationUrl(),
                        e.skills().stream().map(PublicPassportSkillItem::skillName).toList()))
                .toList();
        List<PdfSkillRow> skillRows = publicPassport.skills().stream()
                .map(s -> new PdfSkillRow(s.skillName(), s.category(), s.industryName(), s.rating()))
                .toList();

        return renderDocument(new PdfPassportDocument(
                "ExpoSync Shared Exposure Passport",
                "Verified Industrial Exposure Dossier (" + publicPassport.visibilityScope().name() + ")",
                generatedAtUtc,
                publicPassport.student().studentDisplayName(),
                publicPassport.student().collegeName(),
                publicPassport.student().departmentName(),
                includeScores,
                publicPassport.summary(),
                rows,
                skillRows));
    }

    private byte[] renderDocument(PdfPassportDocument model) {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            FontBundle fonts = certificatePdf.loadFonts(doc);
            PageCanvas canvas = new PageCanvas(doc, fonts, model.title(), model.generatedAtUtc());

            // Top banner & identity card
            canvas.drawHeaderBanner(model.title(), model.subtitle(), model.generatedAtUtc());
            canvas.drawIdentityCard(model.studentDisplayName(), model.collegeName(), model.departmentName());
            canvas.drawSummaryGrid(model.summary());

            // Exposures section
            canvas.drawSectionHeading("Verified Industrial Exposures");
            if (model.exposures().isEmpty()) {
                canvas.drawNoticeBox(
                        "No verified industrial exposures have been recorded yet. "
                        + "Verified exposures appear here once attendance is finalized and a college-approved "
                        + "industry assessment is published.");
            } else {
                for (int i = 0; i < model.exposures().size(); i++) {
                    canvas.drawExposureEntry(i + 1, model.exposures().get(i), model.includeAssessmentScores());
                }
            }

            // Skills section
            if (!model.skills().isEmpty()) {
                canvas.drawSectionHeading("Verified Skills Ledger");
                for (PdfSkillRow skill : model.skills()) {
                    canvas.drawSkillRow(skill, model.includeAssessmentScores());
                }
            }

            canvas.finishAndStampFooters();
            doc.save(out);
            return out.toByteArray();
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to render exposure passport PDF.", ex);
        }
    }

    private static final class PageCanvas {
        private final PDDocument doc;
        private final FontBundle fonts;
        private final String headerTitle;
        private final String generatedAtUtc;
        private final List<PDPage> pages = new ArrayList<>();
        private PDPageContentStream cs;
        private float cursorY;

        PageCanvas(PDDocument doc, FontBundle fonts, String headerTitle, String generatedAtUtc) throws IOException {
            this.doc = doc;
            this.fonts = fonts;
            this.headerTitle = headerTitle;
            this.generatedAtUtc = generatedAtUtc;
            startNewPage(true);
        }

        private void startNewPage(boolean firstPage) throws IOException {
            if (cs != null) {
                cs.close();
            }
            PDPage page = new PDPage(PDRectangle.A4);
            doc.addPage(page);
            pages.add(page);
            cs = new PDPageContentStream(doc, page);
            if (firstPage) {
                cursorY = PAGE_H - MARGIN;
            } else {
                // Continuation compact bar
                cs.setNonStrokingColor(SLATE_DARK);
                cs.addRect(MARGIN, PAGE_H - 58f, CONTENT_W, 24f);
                cs.fill();
                write(fonts.bold(), 9.5f, Color.WHITE, MARGIN + 10f, PAGE_H - 49.5f, headerTitle);
                String genLabel = "Generated: " + generatedAtUtc;
                float w = width(fonts.regular(), genLabel, 8.5f);
                write(fonts.regular(), 8.5f, new Color(203, 213, 225), MARGIN + CONTENT_W - 10f - w,
                        PAGE_H - 49.5f, genLabel);
                cursorY = PAGE_H - 76f;
            }
        }

        private void ensureSpace(float neededHeight) throws IOException {
            if (cursorY - neededHeight < BOTTOM_FLOOR) {
                startNewPage(false);
            }
        }

        void drawHeaderBanner(String title, String subtitle, String generated) throws IOException {
            float boxH = 66f;
            ensureSpace(boxH + 12f);
            cs.setNonStrokingColor(SLATE_DARK);
            cs.addRect(MARGIN, cursorY - boxH, CONTENT_W, boxH);
            cs.fill();

            cs.setNonStrokingColor(TEAL_ACCENT);
            cs.addRect(MARGIN, cursorY - boxH, 6f, boxH);
            cs.fill();

            write(fonts.bold(), 17f, Color.WHITE, MARGIN + 18f, cursorY - 27f, title);
            write(fonts.regular(), 9.5f, new Color(203, 213, 225), MARGIN + 18f, cursorY - 43f, subtitle);
            write(fonts.regular(), 8.5f, new Color(153, 246, 228), MARGIN + 18f, cursorY - 57f,
                    "Generated (UTC): " + generated);

            cursorY -= (boxH + 14f);
        }

        void drawIdentityCard(String studentName, String collegeName, String departmentName) throws IOException {
            List<String> lines = new ArrayList<>();
            lines.add("Student: " + safe(studentName));
            lines.add("Institution: " + safe(collegeName));
            lines.add("Department: " + (departmentName == null || departmentName.isBlank()
                    ? "Not assigned" : departmentName));

            List<String> wrapped = new ArrayList<>();
            for (String line : lines) {
                wrapped.addAll(wrap(fonts.regular(), line, 10f, CONTENT_W - 24f));
            }
            float boxH = 22f + wrapped.size() * 14f;
            ensureSpace(boxH + 12f);

            cs.setNonStrokingColor(BG_SOFT);
            cs.addRect(MARGIN, cursorY - boxH, CONTENT_W, boxH);
            cs.fill();
            cs.setStrokingColor(BORDER_LIGHT);
            cs.setLineWidth(0.8f);
            cs.addRect(MARGIN, cursorY - boxH, CONTENT_W, boxH);
            cs.stroke();

            float y = cursorY - 17f;
            for (int i = 0; i < wrapped.size(); i++) {
                PDFont f = i == 0 ? fonts.bold() : fonts.regular();
                write(f, 10f, SLATE_DARK, MARGIN + 12f, y, wrapped.get(i));
                y -= 14f;
            }
            cursorY -= (boxH + 14f);
        }

        void drawSummaryGrid(PassportSummaryMetrics summary) throws IOException {
            float boxH = 54f;
            ensureSpace(boxH + 14f);

            cs.setNonStrokingColor(BG_PILL);
            cs.addRect(MARGIN, cursorY - boxH, CONTENT_W, boxH);
            cs.fill();
            cs.setStrokingColor(TEAL_ACCENT);
            cs.setLineWidth(0.8f);
            cs.addRect(MARGIN, cursorY - boxH, CONTENT_W, boxH);
            cs.stroke();

            float colW = CONTENT_W / 4f;
            drawMetricCell(MARGIN + 10f, cursorY, "Verified Exposures",
                    String.valueOf(summary.totalVerifiedExposures()));
            drawMetricCell(MARGIN + colW + 10f, cursorY, "Industries Engaged",
                    String.valueOf(summary.industriesEngaged()));
            drawMetricCell(MARGIN + 2 * colW + 10f, cursorY, "Verified / Scheduled Hrs",
                    formatDecimal(summary.totalVerifiedHours()) + " / " + formatDecimal(summary.totalScheduledHours()));
            drawMetricCell(MARGIN + 3 * colW + 10f, cursorY, "Skills / Valid Certs",
                    summary.verifiedSkillsCount() + " / " + summary.issuedValidCertificatesCount());

            cursorY -= (boxH + 16f);
        }

        private void drawMetricCell(float x, float topY, String label, String value) throws IOException {
            write(fonts.regular(), 8f, SLATE_MUTED, x, topY - 17f, label);
            write(fonts.bold(), 12.5f, SLATE_DARK, x, topY - 36f, value);
        }

        void drawSectionHeading(String heading) throws IOException {
            ensureSpace(28f);
            write(fonts.bold(), 12f, TEAL_ACCENT, MARGIN, cursorY - 11f, heading);
            cs.setStrokingColor(BORDER_LIGHT);
            cs.setLineWidth(0.9f);
            cs.moveTo(MARGIN, cursorY - 17f);
            cs.lineTo(MARGIN + CONTENT_W, cursorY - 17f);
            cs.stroke();
            cursorY -= 25f;
        }

        void drawNoticeBox(String message) throws IOException {
            List<String> lines = wrap(fonts.regular(), message, 9.5f, CONTENT_W - 24f);
            float boxH = 20f + lines.size() * 13.5f;
            ensureSpace(boxH + 10f);
            cs.setNonStrokingColor(BG_SOFT);
            cs.addRect(MARGIN, cursorY - boxH, CONTENT_W, boxH);
            cs.fill();
            cs.setStrokingColor(BORDER_LIGHT);
            cs.setLineWidth(0.75f);
            cs.addRect(MARGIN, cursorY - boxH, CONTENT_W, boxH);
            cs.stroke();

            float y = cursorY - 16f;
            for (String line : lines) {
                write(fonts.regular(), 9.5f, SLATE_TEXT, MARGIN + 12f, y, line);
                y -= 13.5f;
            }
            cursorY -= (boxH + 12f);
        }

        void drawExposureEntry(int index, PdfExposureRow entry, boolean includeAssessmentScores) throws IOException {
            List<String> headerLines = wrap(fonts.bold(),
                    index + ". " + safe(entry.opportunityTitle()) + " (" + exposureShortLabel(entry.exposureType()) + ")",
                    10.5f, CONTENT_W - 20f);
            List<String> detailLines = new ArrayList<>();

            String startDate = CertificatePdfService.safeDateOnly(entry.sessionStartAt());
            String endDate = CertificatePdfService.safeDateOnly(entry.sessionEndAt());
            String durationText = entry.verifiedDurationMinutes() != null
                    ? entry.verifiedDurationMinutes() + " min verified (" + entry.scheduledDurationMinutes() + " min scheduled)"
                    : entry.scheduledDurationMinutes() + " min scheduled (verified timing manual/unrecorded)";
            detailLines.addAll(wrap(fonts.regular(),
                    "Industry: " + safe(entry.industryName()) + "  |  Session: " + safe(entry.sessionTitle())
                    + "  |  Dates: " + startDate + " to " + endDate,
                    9f, CONTENT_W - 20f));
            detailLines.addAll(wrap(fonts.regular(), "Duration: " + durationText, 9f, CONTENT_W - 20f));

            if (includeAssessmentScores && entry.grade() != null && !entry.grade().isBlank()) {
                String scorePart = entry.overallScore() != null
                        ? " | Score: " + entry.overallScore().toPlainString()
                        : "";
                String pctPart = entry.overallPercentage() != null
                        ? " (" + entry.overallPercentage().toPlainString() + "%)"
                        : "";
                detailLines.addAll(wrap(fonts.regular(),
                        "Published Assessment Summary: Grade " + entry.grade() + scorePart + pctPart,
                        9f, CONTENT_W - 20f));
            }
            if (!entry.skills().isEmpty()) {
                detailLines.addAll(wrap(fonts.regular(),
                        "Verified Skills: " + String.join(", ", entry.skills()),
                        9f, CONTENT_W - 20f));
            }
            if (entry.certificateSerialNumber() != null && !entry.certificateSerialNumber().isBlank()) {
                String certLine = "Issued Certificate Ref: " + entry.certificateSerialNumber()
                        + (entry.certificateVerificationUrl() != null
                            ? "  |  Verify: " + entry.certificateVerificationUrl()
                            : "");
                detailLines.addAll(wrap(fonts.regular(), certLine, 8.5f, CONTENT_W - 20f));
            }

            float cardH = 16f + (headerLines.size() * 13.5f) + (detailLines.size() * 12f) + 6f;
            ensureSpace(cardH + 8f);

            cs.setNonStrokingColor(Color.WHITE);
            cs.addRect(MARGIN, cursorY - cardH, CONTENT_W, cardH);
            cs.fill();
            cs.setStrokingColor(BORDER_LIGHT);
            cs.setLineWidth(0.75f);
            cs.addRect(MARGIN, cursorY - cardH, CONTENT_W, cardH);
            cs.stroke();

            float y = cursorY - 15f;
            for (String hl : headerLines) {
                write(fonts.bold(), 10.5f, SLATE_DARK, MARGIN + 10f, y, hl);
                y -= 13.5f;
            }
            for (String dl : detailLines) {
                write(fonts.regular(), 9f, SLATE_TEXT, MARGIN + 10f, y, dl);
                y -= 12f;
            }
            cursorY -= (cardH + 8f);
        }

        void drawSkillRow(PdfSkillRow skill, boolean includeRating) throws IOException {
            String ratingPart = (includeRating && skill.rating() != null)
                    ? "  |  Rating: " + skill.rating() + "/5"
                    : "";
            String categoryPart = (skill.category() != null && !skill.category().isBlank())
                    ? " [" + skill.category() + "]"
                    : "";
            String line = "• " + safe(skill.skillName()) + categoryPart
                    + " — Verified by " + safe(skill.industryName()) + ratingPart;
            List<String> wrapped = wrap(fonts.regular(), line, 9f, CONTENT_W - 8f);
            float needed = wrapped.size() * 12.5f + 4f;
            ensureSpace(needed);
            for (String part : wrapped) {
                write(fonts.regular(), 9f, SLATE_TEXT, MARGIN + 4f, cursorY - 10f, part);
                cursorY -= 12.5f;
            }
            cursorY -= 2f;
        }

        void finishAndStampFooters() throws IOException {
            if (cs != null) {
                cs.close();
                cs = null;
            }
            int totalPages = pages.size();
            for (int i = 0; i < totalPages; i++) {
                PDPage page = pages.get(i);
                try (PDPageContentStream footer = new PDPageContentStream(
                        doc, page, PDPageContentStream.AppendMode.APPEND, true)) {
                    footer.setStrokingColor(BORDER_LIGHT);
                    footer.setLineWidth(0.6f);
                    footer.moveTo(MARGIN, 38f);
                    footer.lineTo(MARGIN + CONTENT_W, 38f);
                    footer.stroke();

                    String left = "ExpoSync Exposure Passport  |  Generated " + generatedAtUtc
                            + "  |  Institutional verification record";
                    String safeLeft = CertificatePdfService.sanitizeForFont(left, fonts.supportsUnicode());
                    footer.beginText();
                    footer.setFont(fonts.regular(), 7.5f);
                    footer.setNonStrokingColor(SLATE_MUTED);
                    footer.newLineAtOffset(MARGIN, 26f);
                    footer.showText(safeLeft);
                    footer.endText();

                    String right = "Page " + (i + 1) + " of " + totalPages;
                    float rw = CertificatePdfService.safeTextWidth(
                            fonts.regular(), right, 7.5f, fonts.supportsUnicode());
                    footer.beginText();
                    footer.setFont(fonts.regular(), 7.5f);
                    footer.setNonStrokingColor(SLATE_MUTED);
                    footer.newLineAtOffset(MARGIN + CONTENT_W - rw, 26f);
                    footer.showText(right);
                    footer.endText();
                }
            }
        }

        private void write(PDFont font, float size, Color color, float x, float y, String text) throws IOException {
            CertificatePdfService.writeText(cs, font, size, color, x, y, text, fonts.supportsUnicode());
        }

        private float width(PDFont font, String text, float size) throws IOException {
            return CertificatePdfService.safeTextWidth(font, text, size, fonts.supportsUnicode());
        }

        private List<String> wrap(PDFont font, String raw, float size, float maxWidth) throws IOException {
            return CertificatePdfService.wrapText(font, raw, size, maxWidth, fonts.supportsUnicode());
        }
    }

    private static String exposureShortLabel(ExposureType type) {
        return switch (type) {
            case INDUSTRIAL_VISIT -> "Industrial Visit";
            case PRACTICAL_TRAINING -> "Practical Training";
            case PROFESSIONAL_SHADOWING -> "Professional Shadowing";
            case LIVE_INDUSTRY_PROJECT -> "Live Industry Project";
            case SUPERVISED_EQUIPMENT_USAGE -> "Supervised Equipment Usage";
        };
    }

    private static String formatDecimal(BigDecimal value) {
        return value == null ? "0.00" : value.toPlainString();
    }

    private static String safe(String s) {
        return s == null ? "" : s;
    }

    private record PdfExposureRow(
            String opportunityTitle,
            ExposureType exposureType,
            String industryName,
            String sessionTitle,
            String sessionStartAt,
            String sessionEndAt,
            int scheduledDurationMinutes,
            Integer verifiedDurationMinutes,
            String grade,
            BigDecimal overallScore,
            BigDecimal overallPercentage,
            String certificateSerialNumber,
            String certificateVerificationUrl,
            List<String> skills) {}

    private record PdfSkillRow(
            String skillName,
            String category,
            String industryName,
            Integer rating) {}

    private record PdfPassportDocument(
            String title,
            String subtitle,
            String generatedAtUtc,
            String studentDisplayName,
            String collegeName,
            String departmentName,
            boolean includeAssessmentScores,
            PassportSummaryMetrics summary,
            List<PdfExposureRow> exposures,
            List<PdfSkillRow> skills) {}
}
