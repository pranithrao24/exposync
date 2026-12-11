package com.exposync.certificate;

import com.exposync.assessment.AssessmentModels.AssessmentReviewDecision;
import com.exposync.assessment.AssessmentModels.AssessmentStatus;
import com.exposync.attendance.AttendanceModels.AttendanceStatus;
import com.exposync.attendance.AttendanceModels.AttendanceWindowStatus;
import com.exposync.booking.BookingModels.BookingStatus;
import com.exposync.booking.BookingModels.PaymentStatus;
import com.exposync.certificate.CertificateModels.*;
import com.exposync.certificate.CredentialEligibilityService.CollegeScope;
import com.exposync.certificate.CredentialEligibilityService.IndustryScope;
import com.exposync.certificate.CredentialEligibilityService.LockedEvidence;
import com.exposync.notification.NotificationEventSink;
import com.exposync.notification.NotificationModels.NotificationType;
import com.exposync.opportunity.OpportunityModels.ExposureType;
import com.exposync.opportunity.OpportunityModels.PricingType;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.Year;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

import static com.exposync.certificate.CredentialEligibilityService.*;
import static org.springframework.http.HttpStatus.*;

@Service
@Profile("mysql & !provision-admin")
public class CertificateService implements CertificateOperations {
    private static final int PUBLIC_VERIFY_RATE_LIMIT = 60;
    private static final long RATE_WINDOW_SECONDS = 60L;
    static final int MAX_PUBLIC_RATE_BUCKETS = 10_000;

    private final CredentialEligibilityService eligibility;
    private final CertificatePdfService pdfService;
    private final JdbcClient jdbc;
    private final NotificationEventSink notifications;
    private final SecureRandom random = new SecureRandom();
    private final ConcurrentHashMap<String, Deque<Instant>> publicRateWindows = new ConcurrentHashMap<>();

    public CertificateService(CredentialEligibilityService eligibility, CertificatePdfService pdfService) {
        this(eligibility, pdfService, NotificationEventSink.NOOP);
    }

    @Autowired
    public CertificateService(CredentialEligibilityService eligibility, CertificatePdfService pdfService,
                              NotificationEventSink notifications) {
        this.eligibility = eligibility;
        this.pdfService = pdfService;
        this.jdbc = eligibility.jdbc();
        this.notifications = notifications == null ? NotificationEventSink.NOOP : notifications;
    }

    // -------------------------------------------------------------------------
    // Student
    // -------------------------------------------------------------------------

    @Override
    public List<CertificateEligibilityRecipient> listStudentEligibility(long actorId) {
        eligibility.requireStudentScope(actorId);
        return jdbc.sql(ELIGIBILITY_SELECT + ELIGIBILITY_FROM + """
                 WHERE bp.student_user_id = ? AND bp.is_active = TRUE
                 ORDER BY es.start_at DESC, bp.id DESC
                """).param(actorId).query(CertificateService::eligibilityRow).list();
    }

    @Override
    public CertificatePage<CertificateRecord> listStudentCertificates(long actorId, CertificateFilters filters) {
        eligibility.requireStudentScope(actorId);
        return queryCertificates(actorId, null, null, null, null, true, filters);
    }

    @Override
    public CertificateRecord getStudentCertificate(long actorId, long certificateId) {
        eligibility.requireStudentScope(actorId);
        return queryCertificateSingle(" WHERE c.id = ? AND c.student_user_id = ?", List.of(certificateId, actorId), true);
    }

    @Override
    public CertificatePdfPayload downloadStudentCertificatePdf(long actorId, long certificateId) {
        CertificateRecord record = getStudentCertificate(actorId, certificateId);
        return renderPdfPayload(record);
    }

    // -------------------------------------------------------------------------
    // College (Read-Only Monitoring & Download)
    // -------------------------------------------------------------------------

    @Override
    public CertificatePage<CertificateRecord> listCollegeCertificates(long actorId, CertificateFilters filters) {
        CollegeScope scope = eligibility.requireCollegeScope(actorId);
        return queryCertificates(null, scope.collegeId(), scope.departmentId(), null, null, true, filters);
    }

    @Override
    public CertificateRecord getCollegeCertificate(long actorId, long certificateId) {
        CollegeScope scope = eligibility.requireCollegeScope(actorId);
        StringBuilder where = new StringBuilder(" WHERE c.id = ? AND c.college_id = ?");
        List<Object> params = new ArrayList<>();
        params.add(certificateId);
        params.add(scope.collegeId());
        if (scope.departmentId() != null) {
            where.append(" AND COALESCE(sp.department_id, b.department_id) = ?");
            params.add(scope.departmentId());
        }
        return queryCertificateSingle(where.toString(), params, true);
    }

    @Override
    public CertificatePdfPayload downloadCollegeCertificatePdf(long actorId, long certificateId) {
        CertificateRecord record = getCollegeCertificate(actorId, certificateId);
        return renderPdfPayload(record);
    }

    // -------------------------------------------------------------------------
    // Industry
    // -------------------------------------------------------------------------

    @Override
    public CertificatePage<CertificateEligibilityRecipient> listIndustryEligibility(long actorId, CertificateFilters filters) {
        IndustryScope scope = eligibility.requireIndustryScope(actorId);
        int page = clampPage(filters.page());
        int size = clampSize(filters.size(), 20);
        String search = normalizedSearch(filters.search());
        String exposureType = parseEnumFilter(filters.exposureType(), ExposureType.class, "exposure type");

        StringBuilder where = new StringBuilder(" WHERE b.industry_id = ? AND bp.is_active = TRUE");
        List<Object> params = new ArrayList<>();
        params.add(scope.industryId());

        if (!scope.isAdmin() && !scope.isSupervisor()) {
            where.append("""
                     AND EXISTS (
                         SELECT 1 FROM session_mentor_assignments sma
                         WHERE sma.session_id = b.session_id AND sma.mentor_user_id = ? AND sma.is_active = TRUE
                     )
                    """);
            params.add(actorId);
        }
        if (filters.sessionId() != null) {
            if (filters.sessionId() <= 0) throw new ResponseStatusException(BAD_REQUEST, "Invalid session filter.");
            eligibility.ensureIndustrySessionVisible(scope, actorId, filters.sessionId());
            where.append(" AND b.session_id = ?");
            params.add(filters.sessionId());
        }
        if (filters.opportunityId() != null) {
            if (filters.opportunityId() <= 0) throw new ResponseStatusException(BAD_REQUEST, "Invalid opportunity filter.");
            where.append(" AND b.opportunity_id = ?");
            params.add(filters.opportunityId());
        }
        if (!exposureType.isEmpty()) {
            where.append(" AND opp.exposure_type = ?");
            params.add(exposureType);
        }
        if (!search.isEmpty()) {
            String like = "%" + search + "%";
            where.append("""
                     AND (LOWER(reg.display_name) LIKE ? OR LOWER(u.email_normalized) LIKE ?
                          OR LOWER(b.booking_reference) LIKE ? OR LOWER(opp.title) LIKE ?
                          OR LOWER(col.name) LIKE ?)
                    """);
            params.addAll(List.of(like, like, like, like, like));
        }

        long total = jdbc.sql("SELECT COUNT(*) " + ELIGIBILITY_FROM + where)
                .params(params.toArray()).query(Long.class).single();

        List<Object> pageParams = new ArrayList<>(params);
        pageParams.add(size);
        pageParams.add((long) page * size);
        List<CertificateEligibilityRecipient> items = jdbc.sql(ELIGIBILITY_SELECT + ELIGIBILITY_FROM + where
                        + " ORDER BY es.end_at DESC, reg.display_name ASC, bp.id DESC LIMIT ? OFFSET ?")
                .params(pageParams.toArray()).query(CertificateService::eligibilityRow).list();
        int totalPages = total == 0 ? 0 : (int) Math.ceil((double) total / size);
        return new CertificatePage<>(items, total, page, size, totalPages);
    }

    @Override
    public CertificatePage<CertificateRecord> listIndustryCertificates(long actorId, CertificateFilters filters) {
        IndustryScope scope = eligibility.requireIndustryScope(actorId);
        if (filters.sessionId() != null) {
            if (filters.sessionId() <= 0) throw new ResponseStatusException(BAD_REQUEST, "Invalid session filter.");
            eligibility.ensureIndustrySessionVisible(scope, actorId, filters.sessionId());
        }
        return queryCertificates(null, null, null,
                scope.industryId(), !scope.isAdmin() && !scope.isSupervisor() ? actorId : null, false, filters);
    }

    @Override
    public CertificateSummaryMetrics getIndustrySummary(long actorId, Long opportunityId, Long sessionId) {
        IndustryScope scope = eligibility.requireIndustryScope(actorId);
        if (sessionId != null) {
            if (sessionId <= 0) throw new ResponseStatusException(BAD_REQUEST, "Invalid session filter.");
            eligibility.ensureIndustrySessionVisible(scope, actorId, sessionId);
        }
        StringBuilder certWhere = new StringBuilder(" WHERE c.industry_id = ?");
        List<Object> certParams = new ArrayList<>();
        certParams.add(scope.industryId());
        if (!scope.isAdmin() && !scope.isSupervisor()) {
            certWhere.append("""
                     AND EXISTS (
                         SELECT 1 FROM session_mentor_assignments sma
                         WHERE sma.session_id = c.session_id AND sma.mentor_user_id = ? AND sma.is_active = TRUE
                     )
                    """);
            certParams.add(actorId);
        }
        if (opportunityId != null) {
            certWhere.append(" AND c.opportunity_id = ?");
            certParams.add(opportunityId);
        }
        if (sessionId != null) {
            certWhere.append(" AND c.session_id = ?");
            certParams.add(sessionId);
        }

        CertCounts counts = jdbc.sql("""
                SELECT COUNT(*) AS total_issued,
                       COALESCE(SUM(CASE WHEN c.status IN ('ISSUED', 'REISSUED') THEN 1 ELSE 0 END), 0) AS active_valid,
                       COALESCE(SUM(CASE WHEN c.status = 'REVOKED' THEN 1 ELSE 0 END), 0) AS revoked_cnt
                FROM certificates c
                """ + certWhere).params(certParams.toArray())
                .query((r, n) -> new CertCounts(r.getLong("total_issued"), r.getLong("active_valid"), r.getLong("revoked_cnt")))
                .single();

        StringBuilder pendWhere = new StringBuilder("""
                 WHERE b.industry_id = ? AND bp.is_active = TRUE
                   AND b.booking_status IN ('CONFIRMED', 'COMPLETED')
                   AND ((b.pricing_type = 'FREE' AND b.payment_status = 'NOT_REQUIRED')
                        OR (b.pricing_type = 'PAID' AND b.payment_status = 'SUCCEEDED'))
                   AND es.state <> 'CANCELLED'
                   AND ar.status = 'VERIFIED' AND aw.status = 'FINALIZED'
                   AND a.is_current_version = TRUE AND a.status = 'PUBLISHED' AND a.results_published = TRUE
                   AND rv.decision = 'APPROVED'
                   AND NOT EXISTS (
                       SELECT 1 FROM certificates ac WHERE ac.booking_participant_id = bp.id AND ac.status IN ('ISSUED', 'REISSUED')
                   )
                """);
        List<Object> pendParams = new ArrayList<>();
        pendParams.add(scope.industryId());
        if (!scope.isAdmin() && !scope.isSupervisor()) {
            pendWhere.append("""
                     AND EXISTS (
                         SELECT 1 FROM session_mentor_assignments sma
                         WHERE sma.session_id = b.session_id AND sma.mentor_user_id = ? AND sma.is_active = TRUE
                     )
                    """);
            pendParams.add(actorId);
        }
        if (opportunityId != null) {
            pendWhere.append(" AND b.opportunity_id = ?");
            pendParams.add(opportunityId);
        }
        if (sessionId != null) {
            pendWhere.append(" AND b.session_id = ?");
            pendParams.add(sessionId);
        }
        long eligiblePending = jdbc.sql("""
                SELECT COUNT(*)
                FROM booking_participants bp
                JOIN bookings b ON b.id = bp.booking_id
                JOIN exposure_sessions es ON es.id = b.session_id
                JOIN attendance_windows aw ON aw.session_id = b.session_id
                JOIN attendance_records ar ON ar.booking_participant_id = bp.id
                JOIN assessments a ON a.booking_participant_id = bp.id
                JOIN assessment_reviews rv ON rv.assessment_id = a.id
                """ + pendWhere).params(pendParams.toArray()).query(Long.class).single();

        return new CertificateSummaryMetrics(counts.totalIssued(), counts.activeValid(), counts.revoked(), eligiblePending);
    }

    @Override
    public CertificateRecord getIndustryCertificate(long actorId, long certificateId) {
        IndustryScope scope = eligibility.requireIndustryScope(actorId);
        CertificateRecord record = queryCertificateSingle(" WHERE c.id = ? AND c.industry_id = ?", List.of(certificateId, scope.industryId()), false);
        if (!scope.isAdmin() && !scope.isSupervisor()) {
            eligibility.ensureMentorAssigned(actorId, record.sessionId());
        }
        return record;
    }

    @Override
    public CertificatePdfPayload downloadIndustryCertificatePdf(long actorId, long certificateId) {
        CertificateRecord record = getIndustryCertificate(actorId, certificateId);
        return renderPdfPayload(record);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CertificateRecord issueCertificate(
            long actorId, long bookingParticipantId, String title, String notes, String expiresAt) {
        IndustryScope scope = eligibility.requireIndustryScope(actorId);
        if (!scope.isAdmin()) {
            throw new ResponseStatusException(FORBIDDEN, "Only industry administrators may issue certificates.");
        }

        LockedEvidence evidence = eligibility.lockAndVerifyEvidence(bookingParticipantId, scope.industryId());
        boolean activeExists = jdbc.sql("""
                SELECT COUNT(*) FROM certificates
                WHERE booking_participant_id = ? AND status IN ('ISSUED', 'REISSUED')
                FOR UPDATE
                """).param(bookingParticipantId).query(Long.class).single() > 0;
        if (activeExists) {
            throw new ResponseStatusException(CONFLICT, "An active certificate has already been issued for this participant.");
        }

        return insertCertificateRecord(actorId, evidence, title, notes, expiresAt, null, "CERTIFICATE_ISSUED");
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CertificateRecord reissueCertificate(long actorId, long certificateId, String title, String notes) {
        IndustryScope scope = eligibility.requireIndustryScope(actorId);
        if (!scope.isAdmin()) {
            throw new ResponseStatusException(FORBIDDEN, "Only industry administrators may reissue certificates.");
        }

        TargetCert target = jdbc.sql("""
                SELECT id, booking_participant_id, industry_id, status
                FROM certificates
                WHERE id = ? AND industry_id = ?
                """).params(certificateId, scope.industryId())
                .query((r, n) -> new TargetCert(
                        r.getLong("id"), r.getLong("booking_participant_id"),
                        r.getLong("industry_id"), CertificateStatus.valueOf(r.getString("status"))))
                .optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Certificate not found in this industry."));

        LockedEvidence evidence = eligibility.lockAndVerifyEvidence(target.participantId(), scope.industryId());
        CertificateStatus lockedStatus = jdbc.sql("SELECT status FROM certificates WHERE id = ? FOR UPDATE")
                .param(certificateId).query((r, n) -> CertificateStatus.valueOf(r.getString("status"))).single();
        if (lockedStatus != CertificateStatus.REVOKED) {
            throw new ResponseStatusException(CONFLICT, "Revoke the active certificate before reissuing a replacement.");
        }

        boolean alreadyReplaced = jdbc.sql("""
                SELECT COUNT(*) FROM certificates
                WHERE booking_participant_id = ? AND status IN ('ISSUED', 'REISSUED')
                FOR UPDATE
                """).param(target.participantId()).query(Long.class).single() > 0;
        if (alreadyReplaced) {
            throw new ResponseStatusException(CONFLICT, "An active replacement certificate already exists for this participant.");
        }
        boolean replacedPrior = jdbc.sql("SELECT COUNT(*) FROM certificates WHERE replaces_certificate_id = ?")
                .param(certificateId).query(Long.class).single() > 0;
        if (replacedPrior) {
            throw new ResponseStatusException(CONFLICT, "This revoked certificate already has a replacement record.");
        }

        return insertCertificateRecord(actorId, evidence, title, notes, null, certificateId, "CERTIFICATE_REISSUED");
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CertificateRecord revokeCertificate(long actorId, long certificateId, String reason) {
        IndustryScope scope = eligibility.requireIndustryScope(actorId);
        if (!scope.isAdmin()) {
            throw new ResponseStatusException(FORBIDDEN, "Only industry administrators may revoke certificates.");
        }
        String cleanedReason = clean(reason);
        if (cleanedReason == null || cleanedReason.length() < 5 || cleanedReason.length() > 500) {
            throw new ResponseStatusException(BAD_REQUEST, "Revocation reason must be between 5 and 500 characters.");
        }

        TargetCert target = jdbc.sql("""
                SELECT id, booking_participant_id, industry_id, status
                FROM certificates
                WHERE id = ? AND industry_id = ?
                FOR UPDATE
                """).params(certificateId, scope.industryId())
                .query((r, n) -> new TargetCert(
                        r.getLong("id"), r.getLong("booking_participant_id"),
                        r.getLong("industry_id"), CertificateStatus.valueOf(r.getString("status"))))
                .optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Certificate not found in this industry."));

        if (target.status() == CertificateStatus.REVOKED) {
            throw new ResponseStatusException(CONFLICT, "Certificate has already been revoked.");
        }

        jdbc.sql("""
                UPDATE certificates
                SET status = 'REVOKED', revoked_at = UTC_TIMESTAMP(6),
                    revoked_by_user_id = ?, revocation_reason = ?
                WHERE id = ? AND status <> 'REVOKED'
                """).params(actorId, cleanedReason, certificateId).update();

        long studentUserId = jdbc.sql("SELECT student_user_id FROM certificates WHERE id = ?")
                .param(certificateId).query(Long.class).single();
        recordCredentialAudit(certificateId, studentUserId, actorId,
                "CERTIFICATE_REVOKED", target.status().name(), "REVOKED", cleanedReason);
        auditIndustry(scope.industryId(), actorId, "CERTIFICATE_REVOKED", "CERTIFICATE", certificateId, cleanedReason);
        notifications.emit(studentUserId, "cert-revoked-" + certificateId, NotificationType.CERTIFICATE_ISSUANCE,
                "Certificate revoked", "A certificate on your exposure record was revoked: " + cleanedReason,
                "/student/certificates", "View Certificates");

        return queryCertificateSingle(" WHERE c.id = ? AND c.industry_id = ?", List.of(certificateId, scope.industryId()), false);
    }

    // -------------------------------------------------------------------------
    // Public Verification
    // -------------------------------------------------------------------------

    @Override
    public CertificateVerificationResult verifyPublic(String referenceOrToken, String clientKey) {
        enforcePublicRateLimit(clientKey);
        String cleaned = clean(referenceOrToken);
        if (cleaned == null || cleaned.length() < 4 || cleaned.length() > 256) {
            throw new ResponseStatusException(BAD_REQUEST,
                    "Certificate reference or verification token must be between 4 and 256 characters.");
        }

        String digest = sha256Hex(cleaned);
        Optional<PublicVerifyRow> found = jdbc.sql("""
                SELECT c.id, c.serial_number, c.title, c.opportunity_title_snapshot, c.exposure_type_snapshot,
                       c.industry_name_snapshot, c.college_name_snapshot, c.student_name_snapshot,
                       COALESCE(ep.public_recipient_name_consent, FALSE) AS public_consent,
                       DATE_FORMAT(c.completion_date_snapshot, '%Y-%m-%dT%H:%i:%sZ') AS completion_date,
                       DATE_FORMAT(c.issued_at, '%Y-%m-%dT%H:%i:%sZ') AS issued_at,
                       DATE_FORMAT(c.expires_at, '%Y-%m-%dT%H:%i:%sZ') AS expires_at,
                       (c.expires_at IS NOT NULL AND c.expires_at <= UTC_TIMESTAMP(6)) AS is_expired,
                       c.status,
                       DATE_FORMAT(c.revoked_at, '%Y-%m-%dT%H:%i:%sZ') AS revoked_at,
                       c.revocation_reason,
                       (bp.is_active = TRUE
                        AND b.booking_status IN ('CONFIRMED', 'COMPLETED')
                        AND ((b.pricing_type = 'FREE' AND b.payment_status = 'NOT_REQUIRED')
                             OR (b.pricing_type = 'PAID' AND b.payment_status = 'SUCCEEDED'))
                        AND es.state <> 'CANCELLED'
                        AND ar.status = 'VERIFIED' AND aw.status = 'FINALIZED'
                        AND a.id = c.assessment_id AND a.is_current_version = TRUE
                        AND a.status = 'PUBLISHED' AND a.results_published = TRUE
                        AND rv.decision = 'APPROVED') AS evidence_intact
                FROM certificates c
                JOIN booking_participants bp ON bp.id = c.booking_participant_id
                JOIN bookings b ON b.id = c.booking_id
                JOIN exposure_sessions es ON es.id = c.session_id
                JOIN attendance_windows aw ON aw.session_id = c.session_id
                JOIN attendance_records ar ON ar.id = c.attendance_record_id
                JOIN assessments a ON a.id = c.assessment_id
                JOIN assessment_reviews rv ON rv.id = c.assessment_review_id
                LEFT JOIN exposure_passports ep ON ep.student_user_id = c.student_user_id
                WHERE c.verification_token_digest = ? OR c.serial_number = ?
                """).params(digest, cleaned).query(CertificateService::publicVerifyRow).optional();

        if (found.isEmpty()) {
            return new CertificateVerificationResult(
                    CertificateVerificationOutcome.NOT_FOUND, null, null, null, null, null, null,
                    null, null, null, null, null, null, null, false,
                    "No certificate matched this verification reference.");
        }

        PublicVerifyRow row = found.get();
        String recipientLabel = row.publicConsent()
                ? row.studentName()
                : maskRecipientName(row.studentName());

        if (row.status() == CertificateStatus.REVOKED) {
            return new CertificateVerificationResult(
                    CertificateVerificationOutcome.REVOKED, row.serialNumber(), row.title(),
                    row.opportunityTitle(), row.exposureType(), row.industryName(), row.collegeName(),
                    recipientLabel, row.completionDate(), row.issuedAt(), row.expiresAt(),
                    CertificateStatus.REVOKED, row.revokedAt(), row.revocationReason(),
                    row.evidenceIntact(), "This certificate has been revoked and is no longer valid.");
        }
        if (row.status() == CertificateStatus.EXPIRED || row.isExpired() || !row.evidenceIntact()) {
            CertificateStatus effectiveStatus = (row.isExpired() || row.status() == CertificateStatus.EXPIRED)
                    ? CertificateStatus.EXPIRED : row.status();
            return new CertificateVerificationResult(
                    CertificateVerificationOutcome.INVALID, row.serialNumber(), row.title(),
                    row.opportunityTitle(), row.exposureType(), row.industryName(), row.collegeName(),
                    recipientLabel, row.completionDate(), row.issuedAt(), row.expiresAt(),
                    effectiveStatus, null, null, row.evidenceIntact(),
                    row.isExpired()
                            ? "This certificate has expired."
                            : "Underlying verification evidence for this credential is no longer valid.");
        }

        return new CertificateVerificationResult(
                CertificateVerificationOutcome.VALID, row.serialNumber(), row.title(),
                row.opportunityTitle(), row.exposureType(), row.industryName(), row.collegeName(),
                recipientLabel, row.completionDate(), row.issuedAt(), row.expiresAt(),
                row.status(), null, null, true,
                "Certificate authenticity verified against current attendance, assessment, and college approval records.");
    }

    // -------------------------------------------------------------------------
    // Internal Helpers
    // -------------------------------------------------------------------------

    private CertificateRecord insertCertificateRecord(
            long actorId, LockedEvidence evidence, String rawTitle, String rawNotes,
            String rawExpiresAt, Long replacesId, String auditEvent) {
        String title = clean(rawTitle);
        if (title == null) {
            String candidate = "Certificate of Industrial Exposure - " + evidence.opportunityTitle();
            title = candidate.length() > 160 ? candidate.substring(0, 160) : candidate;
        } else if (title.length() < 3 || title.length() > 160) {
            throw new ResponseStatusException(BAD_REQUEST, "Certificate title must be between 3 and 160 characters.");
        }
        String notes = clean(rawNotes);
        if (notes != null && notes.length() > 500) {
            throw new ResponseStatusException(BAD_REQUEST, "Certificate notes must be 500 characters or fewer.");
        }
        Timestamp expiresTs = parseOptionalFutureTimestamp(rawExpiresAt);

        String serial = "EXP-CERT-" + Year.now(ZoneOffset.UTC).getValue() + "-" + randomHexUpper(6);
        String verificationToken = generateVerificationToken();
        String tokenDigest = sha256Hex(verificationToken);

        String skillsSummary = jdbc.sql("""
                SELECT sr.skill_name, sr.rating
                FROM assessment_skill_ratings sr
                WHERE sr.assessment_id = ?
                ORDER BY sr.rating DESC, sr.skill_name ASC
                """).param(evidence.assessmentId())
                .query((r, n) -> r.getString("skill_name") + " (" + r.getInt("rating") + "/5)")
                .list().stream().collect(Collectors.joining(", "));
        if (skillsSummary.length() > 1000) {
            skillsSummary = skillsSummary.substring(0, 997) + "...";
        }
        if (skillsSummary.isBlank()) skillsSummary = null;

        long newId;
        try {
            jdbc.sql("""
                    INSERT INTO certificates (
                        serial_number, verification_token, verification_token_digest,
                        booking_participant_id, booking_id, opportunity_id, session_id,
                        attendance_record_id, assessment_id, assessment_review_id,
                        college_id, department_id, industry_id, student_user_id, issued_by_user_id,
                        source, status, template_version, title,
                        student_name_snapshot, college_name_snapshot, department_name_snapshot,
                        industry_name_snapshot, opportunity_title_snapshot, exposure_type_snapshot,
                        session_title_snapshot, session_start_at_snapshot, session_end_at_snapshot,
                        completion_date_snapshot, scheduled_duration_minutes, verified_duration_minutes,
                        assessment_version_snapshot, overall_score_snapshot, overall_percentage_snapshot,
                        grade_snapshot, skills_summary_snapshot, notes, expires_at, replaces_certificate_id
                    ) VALUES (
                        ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?,
                        'GENERATED', 'ISSUED', 'EXP-PDF-V1', ?,
                        ?, ?, ?, ?, ?, ?, ?,
                        STR_TO_DATE(?, '%Y-%m-%dT%H:%i:%sZ'),
                        STR_TO_DATE(?, '%Y-%m-%dT%H:%i:%sZ'),
                        STR_TO_DATE(?, '%Y-%m-%dT%H:%i:%sZ'),
                        ?, ?, ?, ?, ?, ?, ?, ?, ?, ?
                    )
                    """).params(
                    serial, verificationToken, tokenDigest,
                    evidence.bookingParticipantId(), evidence.bookingId(), evidence.opportunityId(),
                    evidence.sessionId(), evidence.attendanceRecordId(), evidence.assessmentId(),
                    evidence.assessmentReviewId(), evidence.collegeId(), evidence.departmentId(),
                    evidence.industryId(), evidence.studentUserId(), actorId, title,
                    evidence.studentName(), evidence.collegeName(), evidence.departmentName(),
                    evidence.industryName(), evidence.opportunityTitle(), evidence.exposureType().name(),
                    evidence.sessionTitle(), evidence.sessionStartAt(), evidence.sessionEndAt(),
                    evidence.completionDate(), evidence.scheduledDurationMinutes(),
                    evidence.verifiedDurationMinutes(), evidence.assessmentVersion(),
                    evidence.overallScore(), evidence.overallPercentage(), evidence.grade(),
                    skillsSummary, notes, expiresTs, replacesId).update();
            newId = jdbc.sql("SELECT LAST_INSERT_ID()").query(Long.class).single();
        } catch (DuplicateKeyException duplicate) {
            throw new ResponseStatusException(CONFLICT, "An active certificate already exists for this participant.");
        }

        String details = replacesId != null
                ? "Reissued " + serial + " replacing revoked certificate #" + replacesId + "."
                : "Issued " + serial + " backed by verified attendance & published assessment v" + evidence.assessmentVersion() + ".";
        recordCredentialAudit(newId, evidence.studentUserId(), actorId, auditEvent, null, "ISSUED", details);
        auditIndustry(evidence.industryId(), actorId, auditEvent, "CERTIFICATE", newId, serial);
        notifications.emit(evidence.studentUserId(),
                (replacesId != null ? "cert-reissued-" : "cert-issued-") + newId,
                NotificationType.CERTIFICATE_ISSUANCE,
                replacesId != null ? "Replacement certificate issued" : "Certificate issued",
                evidence.industryName() + " issued verified credential " + serial + " for " + evidence.opportunityTitle() + ".",
                "/student/certificates", "View Certificate");

        return queryCertificateSingle(" WHERE c.id = ? AND c.industry_id = ?", List.of(newId, evidence.industryId()), false);
    }

    private CertificatePage<CertificateRecord> queryCertificates(
            Long studentId, Long collegeId, Long forcedDeptId, Long industryId, Long mentorScopeUserId,
            boolean includeRollNumber, CertificateFilters filters) {
        int page = clampPage(filters.page());
        int size = clampSize(filters.size(), 10);
        String search = normalizedSearch(filters.search());
        String exposureType = parseEnumFilter(filters.exposureType(), ExposureType.class, "exposure type");
        String status = parseEnumFilter(filters.status(), CertificateStatus.class, "certificate status");

        StringBuilder where = new StringBuilder(" WHERE 1=1");
        List<Object> params = new ArrayList<>();

        if (studentId != null) {
            where.append(" AND c.student_user_id = ?");
            params.add(studentId);
        }
        if (collegeId != null) {
            where.append(" AND c.college_id = ?");
            params.add(collegeId);
        }
        if (forcedDeptId != null) {
            where.append(" AND COALESCE(sp.department_id, b.department_id) = ?");
            params.add(forcedDeptId);
        } else if (filters.departmentId() != null) {
            if (filters.departmentId() <= 0) throw new ResponseStatusException(BAD_REQUEST, "Invalid department filter.");
            where.append(" AND COALESCE(sp.department_id, b.department_id) = ?");
            params.add(filters.departmentId());
        }
        if (industryId != null) {
            where.append(" AND c.industry_id = ?");
            params.add(industryId);
        }
        if (mentorScopeUserId != null) {
            where.append("""
                     AND EXISTS (
                         SELECT 1 FROM session_mentor_assignments sma
                         WHERE sma.session_id = c.session_id AND sma.mentor_user_id = ? AND sma.is_active = TRUE
                     )
                    """);
            params.add(mentorScopeUserId);
        }
        if (filters.opportunityId() != null) {
            if (filters.opportunityId() <= 0) throw new ResponseStatusException(BAD_REQUEST, "Invalid opportunity filter.");
            where.append(" AND c.opportunity_id = ?");
            params.add(filters.opportunityId());
        }
        if (filters.sessionId() != null) {
            if (filters.sessionId() <= 0) throw new ResponseStatusException(BAD_REQUEST, "Invalid session filter.");
            where.append(" AND c.session_id = ?");
            params.add(filters.sessionId());
        }
        if (!exposureType.isEmpty()) {
            where.append(" AND c.exposure_type_snapshot = ?");
            params.add(exposureType);
        }
        if (!status.isEmpty()) {
            where.append(" AND c.status = ?");
            params.add(status);
        }
        if (!search.isEmpty()) {
            String like = "%" + search + "%";
            where.append("""
                     AND (LOWER(c.serial_number) LIKE ? OR LOWER(c.title) LIKE ?
                          OR LOWER(c.student_name_snapshot) LIKE ? OR LOWER(c.opportunity_title_snapshot) LIKE ?
                          OR LOWER(c.industry_name_snapshot) LIKE ? OR LOWER(c.college_name_snapshot) LIKE ?)
                    """);
            params.addAll(List.of(like, like, like, like, like, like));
        }

        long total = jdbc.sql("SELECT COUNT(*) " + CERT_FROM + where)
                .params(params.toArray()).query(Long.class).single();

        List<Object> pageParams = new ArrayList<>(params);
        pageParams.add(size);
        pageParams.add((long) page * size);
        List<CertificateRecord> items = jdbc.sql(CERT_SELECT + CERT_FROM + where + " ORDER BY c.issued_at DESC, c.id DESC LIMIT ? OFFSET ?")
                .params(pageParams.toArray()).query((r, n) -> certificateRow(r, includeRollNumber)).list();
        int totalPages = total == 0 ? 0 : (int) Math.ceil((double) total / size);
        return new CertificatePage<>(items, total, page, size, totalPages);
    }

    private CertificateRecord queryCertificateSingle(String where, List<Object> params, boolean includeRollNumber) {
        return jdbc.sql(CERT_SELECT + CERT_FROM + where)
                .params(params.toArray()).query((r, n) -> certificateRow(r, includeRollNumber)).optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Certificate not found."));
    }

    private CertificatePdfPayload renderPdfPayload(CertificateRecord record) {
        byte[] pdfBytes = pdfService.renderCertificatePdf(record);
        return new CertificatePdfPayload("ExpoSync-" + record.serialNumber() + ".pdf", pdfBytes);
    }

    private CertificateRecord certificateRow(ResultSet r, boolean includeRollNumber) throws SQLException {
        String verificationToken = r.getString("verification_token");
        boolean evidenceValid = r.getBoolean("evidence_intact");
        return new CertificateRecord(
                r.getLong("id"), r.getString("serial_number"), r.getString("title"),
                r.getLong("booking_participant_id"), r.getLong("booking_id"),
                r.getLong("opportunity_id"), r.getString("opportunity_title_snapshot"),
                ExposureType.valueOf(r.getString("exposure_type_snapshot")),
                r.getLong("industry_id"), r.getString("industry_name_snapshot"),
                r.getLong("student_user_id"), r.getString("student_name_snapshot"),
                r.getString("student_email"), includeRollNumber ? r.getString("roll_number") : null,
                r.getLong("college_id"), r.getString("college_name_snapshot"),
                r.getObject("department_id", Long.class), r.getString("department_name_snapshot"),
                r.getLong("session_id"), r.getString("session_title_snapshot"),
                r.getString("session_start_at"), r.getString("session_end_at"),
                r.getInt("scheduled_duration_minutes"), r.getObject("verified_duration_minutes", Integer.class),
                r.getInt("assessment_version_snapshot"),
                r.getBigDecimal("overall_score_snapshot"), r.getBigDecimal("overall_percentage_snapshot"),
                r.getString("grade_snapshot"), r.getString("skills_summary_snapshot"),
                CertificateSource.valueOf(r.getString("source")),
                r.getString("completion_date"), r.getString("issued_at"), r.getString("expires_at"),
                CertificateStatus.valueOf(r.getString("status")),
                r.getString("revoked_at"), r.getString("revocation_reason"),
                r.getObject("replaces_certificate_id", Long.class),
                r.getString("issued_by_name"), r.getString("notes"),
                true, verificationToken,
                pdfService.buildVerificationUrl(verificationToken),
                pdfService.buildQrDataUrl(verificationToken),
                evidenceValid,
                "VERIFIED attendance, FINALIZED session window, PUBLISHED current assessment, college APPROVED review, and settled payment",
                true, true);
    }

    private static CertificateEligibilityRecipient eligibilityRow(ResultSet r, int ignored) throws SQLException {
        boolean participantActive = r.getBoolean("participant_active");
        PricingType pricingType = PricingType.valueOf(r.getString("pricing_type"));
        BookingStatus bookingStatus = BookingStatus.valueOf(r.getString("booking_status"));
        PaymentStatus paymentStatus = PaymentStatus.valueOf(r.getString("payment_status"));
        String sessionState = r.getString("session_state");
        AttendanceStatus attStatus = AttendanceStatus.valueOf(r.getString("attendance_status"));
        AttendanceWindowStatus winStatus = AttendanceWindowStatus.valueOf(r.getString("window_status"));
        String assRaw = r.getString("assessment_status");
        AssessmentStatus assStatus = assRaw == null ? null : AssessmentStatus.valueOf(assRaw);
        boolean published = r.getBoolean("results_published");
        String revRaw = r.getString("review_decision");
        AssessmentReviewDecision revDecision = revRaw == null ? null : AssessmentReviewDecision.valueOf(revRaw);
        Long existingCertId = r.getObject("existing_cert_id", Long.class);
        String existingCertStatusRaw = r.getString("existing_cert_status");
        CertificateStatus existingCertStatus = existingCertStatusRaw == null
                ? null : CertificateStatus.valueOf(existingCertStatusRaw);

        String ineligibility = CredentialEligibilityService.evaluateIneligibilityReason(
                participantActive, pricingType, bookingStatus, paymentStatus, sessionState,
                attStatus, winStatus, assStatus, published, revDecision);

        CertificateEligibilityStatus status = existingCertId != null
                ? CertificateEligibilityStatus.ISSUED
                : (ineligibility == null ? CertificateEligibilityStatus.ELIGIBLE : CertificateEligibilityStatus.INELIGIBLE);

        return new CertificateEligibilityRecipient(
                r.getLong("participant_id"), r.getLong("booking_id"), r.getString("booking_reference"),
                r.getLong("opportunity_id"), r.getString("opportunity_title"),
                ExposureType.valueOf(r.getString("exposure_type")),
                r.getLong("session_id"), r.getString("session_title"),
                r.getLong("student_user_id"), r.getString("student_name"), r.getString("student_email"),
                r.getLong("college_id"), r.getString("college_name"),
                r.getObject("department_id", Long.class), r.getString("department_name"),
                attStatus == AttendanceStatus.VERIFIED,
                winStatus == AttendanceWindowStatus.FINALIZED,
                (pricingType == PricingType.FREE && paymentStatus == PaymentStatus.NOT_REQUIRED)
                        || (pricingType == PricingType.PAID && paymentStatus == PaymentStatus.SUCCEEDED),
                assStatus == AssessmentStatus.PUBLISHED && published,
                revDecision == AssessmentReviewDecision.APPROVED,
                status, ineligibility, existingCertId, r.getString("existing_cert_serial"), existingCertStatus);
    }

    private static PublicVerifyRow publicVerifyRow(ResultSet r, int ignored) throws SQLException {
        return new PublicVerifyRow(
                r.getLong("id"), r.getString("serial_number"), r.getString("title"),
                r.getString("opportunity_title_snapshot"), ExposureType.valueOf(r.getString("exposure_type_snapshot")),
                r.getString("industry_name_snapshot"), r.getString("college_name_snapshot"),
                r.getString("student_name_snapshot"), r.getBoolean("public_consent"),
                r.getString("completion_date"), r.getString("issued_at"), r.getString("expires_at"),
                r.getBoolean("is_expired"), CertificateStatus.valueOf(r.getString("status")),
                r.getString("revoked_at"), r.getString("revocation_reason"), r.getBoolean("evidence_intact"));
    }

    private void enforcePublicRateLimit(String clientKey) {
        String key = (clientKey == null || clientKey.isBlank()) ? "unknown" : clientKey.strip();
        Instant now = Instant.now();
        Instant cutoff = now.minusSeconds(RATE_WINDOW_SECONDS);
        if (publicRateWindows.size() >= MAX_PUBLIC_RATE_BUCKETS && !publicRateWindows.containsKey(key)) {
            publicRateWindows.entrySet().removeIf(entry -> {
                synchronized (entry.getValue()) {
                    return entry.getValue().isEmpty() || entry.getValue().peekLast().isBefore(cutoff);
                }
            });
            if (publicRateWindows.size() >= MAX_PUBLIC_RATE_BUCKETS && !publicRateWindows.containsKey(key)) {
                throw new ResponseStatusException(TOO_MANY_REQUESTS,
                        "Public verification service is temporarily busy. Please retry shortly.");
            }
        }
        Deque<Instant> bucket = publicRateWindows.computeIfAbsent(key, ignored -> new ArrayDeque<>());
        synchronized (bucket) {
            while (!bucket.isEmpty() && bucket.peekFirst().isBefore(cutoff)) {
                bucket.pollFirst();
            }
            if (bucket.size() >= PUBLIC_VERIFY_RATE_LIMIT) {
                throw new ResponseStatusException(TOO_MANY_REQUESTS,
                        "Too many verification requests. Please wait a minute before retrying.");
            }
            bucket.addLast(now);
        }
    }

    int publicRateBucketCount() {
        return publicRateWindows.size();
    }

    private void recordCredentialAudit(
            Long certificateId, long studentUserId, long actorId, String eventType,
            String prevStatus, String nextStatus, String details) {
        jdbc.sql("""
                INSERT INTO credential_audit_events
                    (certificate_id, student_user_id, actor_id, event_type, previous_status, new_status, details)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """).params(certificateId, studentUserId, actorId, eventType, prevStatus, nextStatus, clean(details)).update();
    }

    private void auditIndustry(long industryId, long actorId, String action, String targetType, long targetId, String details) {
        jdbc.sql("""
                INSERT INTO industry_audit_events (industry_id, actor_id, action, target_type, target_id, details)
                VALUES (?, ?, ?, ?, ?, ?)
                """).params(industryId, actorId, action, targetType, targetId, clean(details)).update();
    }

    private Timestamp parseOptionalFutureTimestamp(String raw) {
        String cleaned = clean(raw);
        if (cleaned == null) return null;
        try {
            Instant instant = Instant.parse(cleaned);
            if (!instant.isAfter(Instant.now())) {
                throw new ResponseStatusException(BAD_REQUEST, "Certificate expiration timestamp must be in the future.");
            }
            return Timestamp.from(instant);
        } catch (DateTimeParseException invalid) {
            throw new ResponseStatusException(BAD_REQUEST, "expiresAt must be a valid UTC ISO-8601 timestamp.");
        }
    }

    private String randomHexUpper(int byteCount) {
        byte[] bytes = new byte[byteCount];
        random.nextBytes(bytes);
        return HexFormat.of().withUpperCase().formatHex(bytes);
    }

    private String generateVerificationToken() {
        byte[] bytes = new byte[24];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public static String sha256Hex(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.strip().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    private static final String ELIGIBILITY_SELECT = """
            SELECT bp.id AS participant_id, bp.is_active AS participant_active, b.id AS booking_id, b.booking_reference,
                   b.opportunity_id, opp.title AS opportunity_title, opp.exposure_type,
                   b.session_id, es.title AS session_title,
                   b.pricing_type, b.booking_status, b.payment_status, es.state AS session_state,
                   bp.student_user_id, reg.display_name AS student_name, u.email_normalized AS student_email,
                   b.college_id, col.name AS college_name,
                   COALESCE(sp.department_id, b.department_id) AS department_id, d.name AS department_name,
                   COALESCE(ar.status, 'EXPECTED') AS attendance_status,
                   COALESCE(aw.status, 'NOT_OPENED') AS window_status,
                   a.status AS assessment_status, COALESCE(a.results_published, FALSE) AS results_published,
                   rv.decision AS review_decision,
                   ac.id AS existing_cert_id, ac.serial_number AS existing_cert_serial, ac.status AS existing_cert_status
            """;

    private static final String ELIGIBILITY_FROM = """
            FROM booking_participants bp
            JOIN bookings b ON b.id = bp.booking_id
            JOIN industry_opportunities opp ON opp.id = b.opportunity_id
            JOIN exposure_sessions es ON es.id = b.session_id
            JOIN organizations col ON col.id = b.college_id
            JOIN account_registrations reg ON reg.organization_id = b.college_id AND reg.user_id = bp.student_user_id
            JOIN users u ON u.id = bp.student_user_id
            LEFT JOIN college_student_profiles sp ON sp.student_user_id = bp.student_user_id AND sp.college_id = b.college_id
            LEFT JOIN college_departments d ON d.id = COALESCE(sp.department_id, b.department_id) AND d.college_id = b.college_id
            LEFT JOIN attendance_windows aw ON aw.session_id = b.session_id
            LEFT JOIN attendance_records ar ON ar.booking_participant_id = bp.id
            LEFT JOIN assessments a ON a.booking_participant_id = bp.id AND a.is_current_version = TRUE
            LEFT JOIN assessment_reviews rv ON rv.assessment_id = a.id
            LEFT JOIN certificates ac ON ac.booking_participant_id = bp.id AND ac.status IN ('ISSUED', 'REISSUED')
            """;

    private static final String CERT_SELECT = """
            SELECT c.id, c.serial_number, c.verification_token, c.title,
                   c.booking_participant_id, c.booking_id, c.opportunity_id, c.opportunity_title_snapshot,
                   c.exposure_type_snapshot, c.industry_id, c.industry_name_snapshot,
                   c.student_user_id, c.student_name_snapshot, stu_u.email_normalized AS student_email,
                   sp.roll_number, c.college_id, c.college_name_snapshot,
                   COALESCE(c.department_id, b.department_id) AS department_id, c.department_name_snapshot,
                   c.session_id, c.session_title_snapshot,
                   DATE_FORMAT(c.session_start_at_snapshot, '%Y-%m-%dT%H:%i:%sZ') AS session_start_at,
                   DATE_FORMAT(c.session_end_at_snapshot, '%Y-%m-%dT%H:%i:%sZ') AS session_end_at,
                   c.scheduled_duration_minutes, c.verified_duration_minutes,
                   c.assessment_version_snapshot, c.overall_score_snapshot, c.overall_percentage_snapshot,
                   c.grade_snapshot, c.skills_summary_snapshot, c.source,
                   DATE_FORMAT(c.completion_date_snapshot, '%Y-%m-%dT%H:%i:%sZ') AS completion_date,
                   DATE_FORMAT(c.issued_at, '%Y-%m-%dT%H:%i:%sZ') AS issued_at,
                   DATE_FORMAT(c.expires_at, '%Y-%m-%dT%H:%i:%sZ') AS expires_at,
                   c.status,
                   DATE_FORMAT(c.revoked_at, '%Y-%m-%dT%H:%i:%sZ') AS revoked_at,
                   c.revocation_reason, c.replaces_certificate_id,
                   COALESCE(iss_reg.display_name, iss_u.email_normalized) AS issued_by_name, c.notes,
                   (bp.is_active = TRUE
                    AND b.booking_status IN ('CONFIRMED', 'COMPLETED')
                    AND ((b.pricing_type = 'FREE' AND b.payment_status = 'NOT_REQUIRED')
                         OR (b.pricing_type = 'PAID' AND b.payment_status = 'SUCCEEDED'))
                    AND es.state <> 'CANCELLED'
                    AND ar.status = 'VERIFIED' AND aw.status = 'FINALIZED'
                    AND a.id = c.assessment_id AND a.is_current_version = TRUE
                    AND a.status = 'PUBLISHED' AND a.results_published = TRUE
                    AND rv.decision = 'APPROVED') AS evidence_intact
            """;

    private static final String CERT_FROM = """
            FROM certificates c
            JOIN booking_participants bp ON bp.id = c.booking_participant_id
            JOIN bookings b ON b.id = c.booking_id
            JOIN exposure_sessions es ON es.id = c.session_id
            JOIN attendance_windows aw ON aw.session_id = c.session_id
            JOIN attendance_records ar ON ar.id = c.attendance_record_id
            JOIN assessments a ON a.id = c.assessment_id
            JOIN assessment_reviews rv ON rv.id = c.assessment_review_id
            JOIN users stu_u ON stu_u.id = c.student_user_id
            LEFT JOIN college_student_profiles sp ON sp.student_user_id = c.student_user_id AND sp.college_id = c.college_id
            JOIN users iss_u ON iss_u.id = c.issued_by_user_id
            LEFT JOIN account_registrations iss_reg ON iss_reg.organization_id = c.industry_id AND iss_reg.user_id = c.issued_by_user_id
            """;

    private record CertCounts(long totalIssued, long activeValid, long revoked) {}
    private record TargetCert(long id, long participantId, long industryId, CertificateStatus status) {}
    private record PublicVerifyRow(
            long id, String serialNumber, String title, String opportunityTitle, ExposureType exposureType,
            String industryName, String collegeName, String studentName, boolean publicConsent,
            String completionDate, String issuedAt, String expiresAt, boolean isExpired,
            CertificateStatus status, String revokedAt, String revocationReason, boolean evidenceIntact) {}
}
