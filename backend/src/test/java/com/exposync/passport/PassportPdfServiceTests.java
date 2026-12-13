package com.exposync.passport;

import com.exposync.attendance.AttendanceModels.AttendanceStatus;
import com.exposync.attendance.AttendanceModels.AttendanceWindowStatus;
import com.exposync.booking.BookingModels.BookingStatus;
import com.exposync.booking.BookingModels.PaymentStatus;
import com.exposync.certificate.CertificateModels.CertificateStatus;
import com.exposync.certificate.CertificatePdfService;
import com.exposync.opportunity.OpportunityModels.ExposureType;
import com.exposync.passport.PassportModels.*;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class PassportPdfServiceTests {

    private PassportPdfService newService() {
        MockEnvironment env = new MockEnvironment()
                .withProperty("EXPOSYNC_PUBLIC_VERIFY_BASE_URL", "https://exposync.example/verify-certificate")
                .withProperty("EXPOSYNC_PUBLIC_PASSPORT_SHARE_BASE_URL", "https://exposync.example/shared-passport");
        return new PassportPdfService(new CertificatePdfService(env), env);
    }

    @Test
    void rendersEmptyPassportPdfGracefullyWithoutPrivateFields() throws Exception {
        PassportPdfService service = newService();
        PassportStudentIdentity identity = new PassportStudentIdentity(
                42L, "Jordan Vance", "private.student@example.edu", 1L,
                "ExpoSync Demo Institute of Technology", 10L, "Computer Science",
                "23CS999", false);
        PassportSummaryMetrics summary = new PassportSummaryMetrics(
                0, 0, 0, BigDecimal.ZERO, 0, BigDecimal.ZERO, 0, 0, Map.of());
        StudentPassportResponse passport = new StudentPassportResponse(
                identity, summary, new PassportPage<>(List.of(), 0, 0, 10, 0), List.of(), null);

        byte[] bytes = service.renderStudentPassportPdf(passport, List.of(), Map.of(), "2026-12-13T10:00:00Z");

        try (PDDocument doc = Loader.loadPDF(bytes)) {
            assertThat(doc.getNumberOfPages()).isEqualTo(1);
            String text = new PDFTextStripper().getText(doc);
            assertThat(text)
                    .contains("ExpoSync Exposure Passport")
                    .contains("Jordan Vance")
                    .contains("ExpoSync Demo Institute of Technology")
                    .contains("Computer Science")
                    .contains("No verified industrial exposures have been recorded yet.")
                    .contains("Page 1 of 1")
                    .doesNotContain("private.student@example.edu")
                    .doesNotContain("23CS999")
                    .doesNotContain("government-issued")
                    .doesNotContain("EX-SECRET");
        }
    }

    @Test
    void paginatesMultiExposurePassportExcludesRevokedCertsAndPrivateData() throws Exception {
        PassportPdfService service = newService();
        PassportStudentIdentity identity = new PassportStudentIdentity(
                42L, "Jordan Vance", "private.student@example.edu", 1L,
                "ExpoSync Demo Institute of Technology", 10L, "Computer Science",
                "23CS999", false);

        List<PassportExposureEntry> exposures = new ArrayList<>();
        List<PassportSkillItem> skills = new ArrayList<>();
        for (int i = 1; i <= 12; i++) {
            CertificateStatus certStatus = i == 2 ? CertificateStatus.REVOKED : CertificateStatus.ISSUED;
            String certSerial = "EXP-CERT-2026-0000000000" + String.format("%02d", i);
            Long certId = (long) (100 + i);
            PassportSkillItem skill = new PassportSkillItem(
                    i, "SK-" + i, "Precision CNC Milling " + i, "Manufacturing", 5,
                    "Internal skill note not for PDF", i, "Industrial Track " + i,
                    ExposureType.PRACTICAL_TRAINING, "Apex Manufacturing " + i, "2026-12-12T10:00:00Z");
            skills.add(skill);
            exposures.add(new PassportExposureEntry(
                    500L + i, 600L + i, "EXP-BK-2026-" + i,
                    i, "Industrial Track " + i, ExposureType.PRACTICAL_TRAINING,
                    700L + i, "Morning Session " + i, "2026-12-01T09:00:00Z", "2026-12-01T12:00:00Z",
                    800L + i, "Apex Manufacturing " + i, 1L, "ExpoSync Demo Institute of Technology",
                    10L, "Computer Science", "Jordan Vance", "23CS999",
                    BookingStatus.COMPLETED, PaymentStatus.NOT_REQUIRED,
                    AttendanceStatus.VERIFIED, AttendanceWindowStatus.FINALIZED,
                    180, 175, 900L + i, 1, new BigDecimal("4.80"), new BigDecimal("96.00"), "EXCELLENT",
                    "Internal remark must not leak", List.of(skill),
                    certId, certSerial, certStatus, true, "2026-12-12T10:00:00Z"));
        }

        PassportSummaryMetrics summary = new PassportSummaryMetrics(
                12, 12, 2100, new BigDecimal("35.00"), 2160, new BigDecimal("36.00"), 12, 11,
                Map.of(ExposureType.PRACTICAL_TRAINING, 12L));
        StudentPassportResponse passport = new StudentPassportResponse(
                identity, summary, new PassportPage<>(exposures, 12, 0, 50, 1), skills, "2026-12-12T10:00:00Z");

        byte[] pdf = service.renderStudentPassportPdf(
                passport,
                exposures,
                Map.of(101L, "https://exposync.example/verify-certificate?token=tok_valid_1"),
                "2026-12-13T10:00:00Z");

        try (PDDocument doc = Loader.loadPDF(pdf)) {
            assertThat(doc.getNumberOfPages()).isGreaterThan(1);
            String text = new PDFTextStripper().getText(doc);
            assertThat(text)
                    .contains("Industrial Track 1")
                    .contains("Industrial Track 12")
                    .contains("Apex Manufacturing 1")
                    .contains("EXP-CERT-2026-000000000001")
                    .contains("https://exposync.example/verify-certificate?token=tok_valid_1")
                    .contains("Precision CNC Milling 12")
                    .contains("Page 1 of " + doc.getNumberOfPages())
                    .doesNotContain("EXP-CERT-2026-000000000002")
                    .doesNotContain("private.student@example.edu")
                    .doesNotContain("23CS999")
                    .doesNotContain("Internal remark must not leak")
                    .doesNotContain("Internal skill note not for PDF")
                    .doesNotContain("EXP-BK-2026-1");
        }
    }

    @Test
    void rendersPublicSharedPdfWithMaskedNameAndMinimalScopeOmittingScores() throws Exception {
        PassportPdfService service = newService();
        PublicPassportResponse publicRes = new PublicPassportResponse(
                PassportShareScope.MINIMAL_VERIFIED,
                "2027-01-01T00:00:00Z",
                "2026-12-13T10:00:00Z",
                new PublicPassportIdentity("J*** V***", false, "ExpoSync College", "CSE"),
                new PassportSummaryMetrics(1, 1, 90, new BigDecimal("1.50"), 120, new BigDecimal("2.00"), 1, 1, Map.of()),
                List.of(new PublicPassportExposureItem(
                        "Embedded Systems Lab",
                        ExposureType.SUPERVISED_EQUIPMENT_USAGE,
                        "Apex Tech",
                        "Morning Shift",
                        "2026-12-10T09:00:00Z",
                        "2026-12-10T11:00:00Z",
                        120,
                        90,
                        null,
                        null,
                        null,
                        "EXP-CERT-2026-VALID123456",
                        CertificateStatus.ISSUED,
                        "https://exposync.example/verify-certificate?reference=EXP-CERT-2026-VALID123456",
                        "2026-12-11T09:00:00Z",
                        List.of(new PublicPassportSkillItem(
                                "Oscilloscope Diagnostics", "Hardware",
                                ExposureType.SUPERVISED_EQUIPMENT_USAGE, "Apex Tech", null, "2026-12-11T09:00:00Z")))),
                List.of(new PublicPassportSkillItem(
                        "Oscilloscope Diagnostics", "Hardware",
                        ExposureType.SUPERVISED_EQUIPMENT_USAGE, "Apex Tech", null, "2026-12-11T09:00:00Z")),
                "2026-12-11T09:00:00Z");

        byte[] pdf = service.renderPublicPassportPdf(publicRes, "2026-12-13T10:00:00Z");
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            String text = new PDFTextStripper().getText(doc);
            assertThat(text)
                    .contains("J*** V***")
                    .contains("Embedded Systems Lab")
                    .contains("Oscilloscope Diagnostics")
                    .contains("EXP-CERT-2026-VALID123456")
                    .doesNotContain("Jordan Vance")
                    .doesNotContain("Rating:")
                    .doesNotContain("Published Assessment Summary:");
        }
    }
}
