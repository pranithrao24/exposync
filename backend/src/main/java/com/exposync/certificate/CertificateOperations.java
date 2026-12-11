package com.exposync.certificate;

import com.exposync.certificate.CertificateModels.*;

import java.util.List;

public interface CertificateOperations {
    // Student
    List<CertificateEligibilityRecipient> listStudentEligibility(long actorId);

    CertificatePage<CertificateRecord> listStudentCertificates(long actorId, CertificateFilters filters);

    CertificateRecord getStudentCertificate(long actorId, long certificateId);

    CertificatePdfPayload downloadStudentCertificatePdf(long actorId, long certificateId);

    // College
    CertificatePage<CertificateRecord> listCollegeCertificates(long actorId, CertificateFilters filters);

    CertificateRecord getCollegeCertificate(long actorId, long certificateId);

    CertificatePdfPayload downloadCollegeCertificatePdf(long actorId, long certificateId);

    // Industry
    CertificatePage<CertificateEligibilityRecipient> listIndustryEligibility(long actorId, CertificateFilters filters);

    CertificatePage<CertificateRecord> listIndustryCertificates(long actorId, CertificateFilters filters);

    CertificateSummaryMetrics getIndustrySummary(long actorId, Long opportunityId, Long sessionId);

    CertificateRecord getIndustryCertificate(long actorId, long certificateId);

    CertificateRecord issueCertificate(
            long actorId, long bookingParticipantId, String title, String notes, String expiresAt);

    CertificateRecord reissueCertificate(long actorId, long certificateId, String title, String notes);

    CertificateRecord revokeCertificate(long actorId, long certificateId, String reason);

    CertificatePdfPayload downloadIndustryCertificatePdf(long actorId, long certificateId);

    // Public
    CertificateVerificationResult verifyPublic(String referenceOrToken, String clientKey);
}
