package com.exposync.certificate;

import com.exposync.assessment.AssessmentModels.AssessmentReviewDecision;
import com.exposync.assessment.AssessmentModels.AssessmentStatus;
import com.exposync.attendance.AttendanceModels.AttendanceStatus;
import com.exposync.attendance.AttendanceModels.AttendanceWindowStatus;
import com.exposync.booking.BookingModels.BookingStatus;
import com.exposync.booking.BookingModels.PaymentStatus;
import com.exposync.certificate.CertificateModels.*;
import com.exposync.opportunity.OpportunityModels.ExposureType;
import com.exposync.opportunity.OpportunityModels.PricingType;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.web.server.ResponseStatusException;

import java.sql.ResultSet;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class CredentialServiceTests {

    @Test
    void enforcesAllMandatoryCredentialEligibilityRulesExhaustively() {
        // Valid baseline FREE and PAID cases
        assertThat(CredentialEligibilityService.evaluateIneligibilityReason(
                true, PricingType.FREE, BookingStatus.COMPLETED, PaymentStatus.NOT_REQUIRED, "COMPLETED",
                AttendanceStatus.VERIFIED, AttendanceWindowStatus.FINALIZED,
                AssessmentStatus.PUBLISHED, true, AssessmentReviewDecision.APPROVED)).isNull();
        assertThat(CredentialEligibilityService.evaluateIneligibilityReason(
                true, PricingType.PAID, BookingStatus.CONFIRMED, PaymentStatus.SUCCEEDED, "OPEN",
                AttendanceStatus.VERIFIED, AttendanceWindowStatus.FINALIZED,
                AssessmentStatus.PUBLISHED, true, AssessmentReviewDecision.APPROVED)).isNull();

        // Inactive participant
        assertThat(CredentialEligibilityService.evaluateIneligibilityReason(
                false, PricingType.FREE, BookingStatus.COMPLETED, PaymentStatus.NOT_REQUIRED, "COMPLETED",
                AttendanceStatus.VERIFIED, AttendanceWindowStatus.FINALIZED,
                AssessmentStatus.PUBLISHED, true, AssessmentReviewDecision.APPROVED)).isNotNull();

        // Incomplete/unverified attendance states
        for (AttendanceStatus badAtt : List.of(
                AttendanceStatus.EXPECTED, AttendanceStatus.CHECKED_IN,
                AttendanceStatus.CHECKED_OUT, AttendanceStatus.ABSENT)) {
            assertThat(CredentialEligibilityService.evaluateIneligibilityReason(
                    true, PricingType.FREE, BookingStatus.COMPLETED, PaymentStatus.NOT_REQUIRED, "COMPLETED",
                    badAtt, AttendanceWindowStatus.FINALIZED,
                    AssessmentStatus.PUBLISHED, true, AssessmentReviewDecision.APPROVED)).isNotNull();
        }

        // Unfinalized attendance window
        assertThat(CredentialEligibilityService.evaluateIneligibilityReason(
                true, PricingType.FREE, BookingStatus.CONFIRMED, PaymentStatus.NOT_REQUIRED, "OPEN",
                AttendanceStatus.VERIFIED, AttendanceWindowStatus.CLOSED,
                AssessmentStatus.PUBLISHED, true, AssessmentReviewDecision.APPROVED)).isNotNull();

        // Unpublished or non-published assessments & missing College approval
        for (AssessmentStatus badAss : List.of(
                AssessmentStatus.DRAFT, AssessmentStatus.SUBMITTED, AssessmentStatus.COLLEGE_REVIEW,
                AssessmentStatus.APPROVED, AssessmentStatus.RETURNED, AssessmentStatus.REJECTED)) {
            assertThat(CredentialEligibilityService.evaluateIneligibilityReason(
                    true, PricingType.FREE, BookingStatus.COMPLETED, PaymentStatus.NOT_REQUIRED, "COMPLETED",
                    AttendanceStatus.VERIFIED, AttendanceWindowStatus.FINALIZED,
                    badAss, false, AssessmentReviewDecision.APPROVED)).isNotNull();
        }
        assertThat(CredentialEligibilityService.evaluateIneligibilityReason(
                true, PricingType.FREE, BookingStatus.COMPLETED, PaymentStatus.NOT_REQUIRED, "COMPLETED",
                AttendanceStatus.VERIFIED, AttendanceWindowStatus.FINALIZED,
                AssessmentStatus.PUBLISHED, true, AssessmentReviewDecision.RETURNED)).isNotNull();

        // Unsettled PAID or cancelled bookings
        assertThat(CredentialEligibilityService.evaluateIneligibilityReason(
                true, PricingType.PAID, BookingStatus.CONFIRMED, PaymentStatus.PENDING, "OPEN",
                AttendanceStatus.VERIFIED, AttendanceWindowStatus.FINALIZED,
                AssessmentStatus.PUBLISHED, true, AssessmentReviewDecision.APPROVED)).isNotNull();
        assertThat(CredentialEligibilityService.evaluateIneligibilityReason(
                true, PricingType.FREE, BookingStatus.CANCELLED, PaymentStatus.NOT_REQUIRED, "OPEN",
                AttendanceStatus.VERIFIED, AttendanceWindowStatus.FINALIZED,
                AssessmentStatus.PUBLISHED, true, AssessmentReviewDecision.APPROVED)).isNotNull();
    }

    @Test
    @SuppressWarnings("unchecked")
    void restrictsIssuanceReissuanceAndRevocationStrictlyToIndustryAdmin() throws Exception {
        JdbcClient jdbc = mock(JdbcClient.class);
        JdbcClient.StatementSpec spec = mock(JdbcClient.StatementSpec.class);
        when(jdbc.sql(anyString())).thenReturn(spec);
        when(spec.param(any())).thenReturn(spec);
        when(spec.params(any(Object[].class))).thenReturn(spec);

        ResultSet rs = mock(ResultSet.class);
        when(rs.getLong("industry_id")).thenReturn(2L);
        when(rs.getString("code")).thenReturn("INDUSTRY_SUPERVISOR");
        when(spec.query(any(RowMapper.class))).thenAnswer(inv -> {
            RowMapper<Object> mapper = inv.getArgument(0);
            JdbcClient.MappedQuerySpec<Object> query = mock(JdbcClient.MappedQuerySpec.class);
            when(query.list()).thenAnswer(ignored -> List.of(mapper.mapRow(rs, 0)));
            return query;
        });

        CredentialEligibilityService eligibility = new CredentialEligibilityService(jdbc);
        CertificatePdfService pdf = new CertificatePdfService(new MockEnvironment());
        CertificateService service = new CertificateService(eligibility, pdf);

        assertStatus(HttpStatus.FORBIDDEN, () -> service.issueCertificate(26L, 101L, null, null, null));
        assertStatus(HttpStatus.FORBIDDEN, () -> service.reissueCertificate(26L, 1L, null, null));
        assertStatus(HttpStatus.FORBIDDEN, () -> service.revokeCertificate(26L, 1L, "Unauthorized supervisor attempt"));

        when(rs.getString("code")).thenReturn("INDUSTRY_MENTOR");
        assertStatus(HttpStatus.FORBIDDEN, () -> service.issueCertificate(25L, 101L, null, null, null));
        assertStatus(HttpStatus.FORBIDDEN, () -> service.reissueCertificate(25L, 1L, null, null));
        assertStatus(HttpStatus.FORBIDDEN, () -> service.revokeCertificate(25L, 1L, "Unauthorized mentor attempt"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void enforcesPublicPrivacyMaskingInvalidEvidenceRevocationAndRateLimit() throws Exception {
        JdbcClient jdbc = mock(JdbcClient.class);
        JdbcClient.StatementSpec spec = mock(JdbcClient.StatementSpec.class);
        when(jdbc.sql(anyString())).thenReturn(spec);
        when(spec.param(any())).thenReturn(spec);
        when(spec.params(any(), any())).thenReturn(spec);

        AtomicReference<String> statusRef = new AtomicReference<>("ISSUED");
        AtomicBoolean consentRef = new AtomicBoolean(false);
        AtomicBoolean intactRef = new AtomicBoolean(true);
        AtomicBoolean presentRef = new AtomicBoolean(true);

        ResultSet rs = mock(ResultSet.class);
        when(rs.getLong("id")).thenReturn(1L);
        when(rs.getString("serial_number")).thenReturn("EXP-CERT-2026-AABBCC112233");
        when(rs.getString("title")).thenReturn("Certificate of Industrial Exposure");
        when(rs.getString("opportunity_title_snapshot")).thenReturn("CNC Robotics");
        when(rs.getString("exposure_type_snapshot")).thenReturn("PRACTICAL_TRAINING");
        when(rs.getString("industry_name_snapshot")).thenReturn("Edunet");
        when(rs.getString("college_name_snapshot")).thenReturn("VNR College");
        when(rs.getString("student_name_snapshot")).thenReturn("Aarav Mechanical");
        when(rs.getBoolean("public_consent")).thenAnswer(ignored -> consentRef.get());
        when(rs.getString("completion_date")).thenReturn("2026-12-10T12:00:00Z");
        when(rs.getString("issued_at")).thenReturn("2026-12-11T09:00:00Z");
        when(rs.getString("status")).thenAnswer(ignored -> statusRef.get());
        when(rs.getBoolean("is_expired")).thenReturn(false);
        when(rs.getString("revoked_at")).thenReturn("2026-12-11T11:00:00Z");
        when(rs.getString("revocation_reason")).thenReturn("Attendance invalidated.");
        when(rs.getBoolean("evidence_intact")).thenAnswer(ignored -> intactRef.get());

        when(spec.query(any(RowMapper.class))).thenAnswer(inv -> {
            RowMapper<Object> mapper = inv.getArgument(0);
            JdbcClient.MappedQuerySpec<Object> query = mock(JdbcClient.MappedQuerySpec.class);
            when(query.optional()).thenAnswer(ignored -> presentRef.get()
                    ? Optional.ofNullable(mapper.mapRow(rs, 0)) : Optional.empty());
            return query;
        });

        CertificateService service = new CertificateService(
                new CredentialEligibilityService(jdbc),
                new CertificatePdfService(new MockEnvironment()));

        // Default privacy consent=false masks recipient name
        CertificateVerificationResult masked = service.verifyPublic("EXP-CERT-2026-AABBCC112233", "10.0.0.1");
        assertThat(masked.outcome()).isEqualTo(CertificateVerificationOutcome.VALID);
        assertThat(masked.recipientLabel()).isEqualTo("A*** M***");

        // Opt-in consent=true exposes full name
        consentRef.set(true);
        assertThat(service.verifyPublic("EXP-CERT-2026-AABBCC112233", "10.0.0.1").recipientLabel())
                .isEqualTo("Aarav Mechanical");

        // Invalidated backing evidence rejects VALID -> INVALID
        intactRef.set(false);
        assertThat(service.verifyPublic("EXP-CERT-2026-AABBCC112233", "10.0.0.1").outcome())
                .isEqualTo(CertificateVerificationOutcome.INVALID);

        // Revoked certificate reports REVOKED cleanly
        intactRef.set(true);
        statusRef.set("REVOKED");
        CertificateVerificationResult rev = service.verifyPublic("EXP-CERT-2026-AABBCC112233", "10.0.0.1");
        assertThat(rev.outcome()).isEqualTo(CertificateVerificationOutcome.REVOKED);
        assertThat(rev.revocationReason()).isEqualTo("Attendance invalidated.");

        // Unknown token reports NOT_FOUND cleanly
        presentRef.set(false);
        assertThat(service.verifyPublic("UNKNOWN-TOKEN-XYZ", "10.0.0.2").outcome())
                .isEqualTo(CertificateVerificationOutcome.NOT_FOUND);

        // Rate limit enforced cleanly on burst (>60 calls/min per IP)
        for (int i = 0; i < 60; i++) {
            service.verifyPublic("UNKNOWN-TOKEN-XYZ", "10.0.0.9");
        }
        assertStatus(HttpStatus.TOO_MANY_REQUESTS, () -> service.verifyPublic("UNKNOWN-TOKEN-XYZ", "10.0.0.9"));

        // Distinct IP flood cannot exceed MAX_PUBLIC_RATE_BUCKETS in memory
        CertificateService floodService = new CertificateService(
                new CredentialEligibilityService(jdbc),
                new CertificatePdfService(new MockEnvironment()));
        for (int i = 0; i < CertificateService.MAX_PUBLIC_RATE_BUCKETS; i++) {
            floodService.verifyPublic("UNKNOWN-TOKEN-XYZ", "192.0.2." + i);
        }
        assertThat(floodService.publicRateBucketCount()).isEqualTo(CertificateService.MAX_PUBLIC_RATE_BUCKETS);
        assertStatus(HttpStatus.TOO_MANY_REQUESTS,
                () -> floodService.verifyPublic("UNKNOWN-TOKEN-XYZ", "203.0.113.99"));
        assertThat(floodService.publicRateBucketCount()).isEqualTo(CertificateService.MAX_PUBLIC_RATE_BUCKETS);
    }

    private static void assertStatus(HttpStatus status, org.assertj.core.api.ThrowableAssert.ThrowingCallable action) {
        assertThatThrownBy(action)
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(status);
    }
}
