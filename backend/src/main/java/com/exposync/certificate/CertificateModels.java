package com.exposync.certificate;

import com.exposync.opportunity.OpportunityModels.ExposureType;

import java.math.BigDecimal;
import java.util.List;

public final class CertificateModels {
    private CertificateModels() {}

    public enum CertificateStatus {
        ISSUED, REISSUED, REVOKED, EXPIRED
    }

    public enum CertificateSource {
        GENERATED
    }

    public enum CertificateEligibilityStatus {
        ELIGIBLE, INELIGIBLE, ISSUED
    }

    public enum CertificateVerificationOutcome {
        VALID, INVALID, REVOKED, NOT_FOUND
    }

    public record CertificateRecord(
            long id,
            String serialNumber,
            String title,
            long bookingParticipantId,
            long bookingId,
            long opportunityId,
            String opportunityTitle,
            ExposureType exposureType,
            long industryId,
            String industryName,
            long studentId,
            String studentName,
            String studentEmail,
            String rollNumber,
            long collegeId,
            String collegeName,
            Long departmentId,
            String departmentName,
            long sessionId,
            String sessionTitle,
            String sessionStartAt,
            String sessionEndAt,
            int scheduledDurationMinutes,
            Integer verifiedDurationMinutes,
            int assessmentVersion,
            BigDecimal overallScore,
            BigDecimal overallPercentage,
            String grade,
            String skillsSummary,
            CertificateSource source,
            String completionDate,
            String issuedAt,
            String expiresAt,
            CertificateStatus status,
            String revokedAt,
            String revocationReason,
            Long replacesCertificateId,
            String issuedByName,
            String notes,
            boolean downloadAvailable,
            String verificationToken,
            String verificationUrl,
            String verificationQrDataUrl,
            boolean underlyingEvidenceValid,
            String eligibilityCriteriaSummary,
            boolean attendanceVerified,
            boolean assessmentApproved) {}

    public record CertificateEligibilityRecipient(
            long participantId,
            long bookingId,
            String bookingReference,
            long opportunityId,
            String opportunityTitle,
            ExposureType exposureType,
            long sessionId,
            String sessionLabel,
            long studentId,
            String studentName,
            String studentEmail,
            long collegeId,
            String collegeName,
            Long departmentId,
            String departmentName,
            boolean attendanceVerified,
            boolean attendanceFinalized,
            boolean paymentSettled,
            boolean assessmentPublished,
            boolean collegeApproved,
            CertificateEligibilityStatus eligibilityStatus,
            String ineligibleReason,
            Long existingCertificateId,
            String existingCertificateSerial,
            CertificateStatus existingCertificateStatus) {}

    public record CertificateVerificationResult(
            CertificateVerificationOutcome outcome,
            String serialNumber,
            String certificateTitle,
            String opportunityTitle,
            ExposureType exposureType,
            String issuingOrganization,
            String collegeName,
            String recipientLabel,
            String completionDate,
            String issuedAt,
            String expiresAt,
            CertificateStatus status,
            String revokedAt,
            String revocationReason,
            boolean underlyingEvidenceValid,
            String message) {}

    public record CertificateSummaryMetrics(
            long totalIssued,
            long activeValid,
            long revokedCount,
            long eligiblePendingIssuance) {}

    public record CertificateFilters(
            String search,
            String exposureType,
            String status,
            Long departmentId,
            Long opportunityId,
            Long sessionId,
            int page,
            int size) {}

    public record CertificatePage<T>(
            List<T> items,
            long totalElements,
            int page,
            int size,
            int totalPages) {}

    public record CertificatePdfPayload(
            String fileName,
            byte[] pdfBytes) {}
}
