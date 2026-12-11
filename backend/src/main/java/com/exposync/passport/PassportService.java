package com.exposync.passport;

import com.exposync.attendance.AttendanceModels.AttendanceStatus;
import com.exposync.attendance.AttendanceModels.AttendanceWindowStatus;
import com.exposync.booking.BookingModels.BookingStatus;
import com.exposync.booking.BookingModels.PaymentStatus;
import com.exposync.certificate.CertificateModels.CertificateStatus;
import com.exposync.certificate.CredentialEligibilityService;
import com.exposync.certificate.CredentialEligibilityService.CollegeScope;
import com.exposync.opportunity.OpportunityModels.ExposureType;
import com.exposync.passport.PassportModels.*;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.*;

import static com.exposync.certificate.CredentialEligibilityService.*;
import static org.springframework.http.HttpStatus.BAD_REQUEST;

@Service
@Profile("mysql & !provision-admin")
public class PassportService implements PassportOperations {
    private static final String QUALIFYING_EXP_FROM = """
            FROM booking_participants bp
            JOIN bookings b ON b.id = bp.booking_id
            JOIN industry_opportunities opp ON opp.id = b.opportunity_id
            JOIN exposure_sessions es ON es.id = b.session_id
            JOIN organizations ind ON ind.id = b.industry_id
            JOIN organizations col ON col.id = b.college_id
            JOIN account_registrations reg ON reg.organization_id = b.college_id AND reg.user_id = bp.student_user_id
            LEFT JOIN college_student_profiles sp ON sp.student_user_id = bp.student_user_id AND sp.college_id = b.college_id
            LEFT JOIN college_departments d ON d.id = COALESCE(sp.department_id, b.department_id) AND d.college_id = b.college_id
            JOIN attendance_windows aw ON aw.session_id = b.session_id AND aw.status = 'FINALIZED'
            JOIN attendance_records ar ON ar.booking_participant_id = bp.id AND ar.status = 'VERIFIED'
            JOIN assessments a ON a.booking_participant_id = bp.id
                AND a.is_current_version = TRUE AND a.status = 'PUBLISHED' AND a.results_published = TRUE
            JOIN assessment_reviews rv ON rv.assessment_id = a.id AND rv.decision = 'APPROVED'
            LEFT JOIN certificates cert ON cert.booking_participant_id = bp.id AND cert.status IN ('ISSUED', 'REISSUED')
            """;

    private static final String QUALIFYING_PREDICATES = """
            WHERE bp.is_active = TRUE
              AND b.booking_status IN ('CONFIRMED', 'COMPLETED')
              AND ((b.pricing_type = 'FREE' AND b.payment_status = 'NOT_REQUIRED')
                   OR (b.pricing_type = 'PAID' AND b.payment_status = 'SUCCEEDED'))
              AND es.state <> 'CANCELLED'
            """;

    private final CredentialEligibilityService eligibility;
    private final JdbcClient jdbc;

    public PassportService(CredentialEligibilityService eligibility) {
        this.eligibility = eligibility;
        this.jdbc = eligibility.jdbc();
    }

    @Override
    public StudentPassportResponse getStudentPassport(long actorId, PassportFilters filters) {
        long collegeId = eligibility.requireStudentScope(actorId);
        PassportStudentIdentity identity = loadStudentIdentity(actorId, collegeId);
        PassportSummaryMetrics summary = computeStudentSummary(actorId);
        PassportPage<PassportExposureEntry> exposures = queryExposures(
                actorId, null, null, filters, true);
        List<PassportSkillItem> skills = loadStudentVerifiedSkills(actorId);
        String lastUpdatedAt = jdbc.sql("""
                SELECT DATE_FORMAT(MAX(ts), '%Y-%m-%dT%H:%i:%sZ') FROM (
                    SELECT MAX(updated_at) AS ts FROM exposure_passports WHERE student_user_id = ?
                    UNION ALL
                    SELECT MAX(finalized_at) AS ts FROM assessments WHERE student_user_id = ? AND status = 'PUBLISHED'
                    UNION ALL
                    SELECT MAX(issued_at) AS ts FROM certificates WHERE student_user_id = ?
                ) timeline
                """).params(actorId, actorId, actorId).query(String.class).optional().orElse(null);

        return new StudentPassportResponse(identity, summary, exposures, skills, lastUpdatedAt);
    }

    @Override
    public PassportPage<PassportExposureEntry> listStudentExposures(long actorId, PassportFilters filters) {
        eligibility.requireStudentScope(actorId);
        return queryExposures(actorId, null, null, filters, true);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public PassportStudentIdentity updateStudentPreferences(long actorId, boolean publicRecipientNameConsent) {
        long collegeId = eligibility.requireStudentScope(actorId);
        jdbc.sql("""
                INSERT INTO exposure_passports (student_user_id, college_id, public_recipient_name_consent)
                VALUES (?, ?, ?)
                ON DUPLICATE KEY UPDATE college_id = VALUES(college_id),
                                        public_recipient_name_consent = VALUES(public_recipient_name_consent)
                """).params(actorId, collegeId, publicRecipientNameConsent).update();

        jdbc.sql("""
                INSERT INTO credential_audit_events
                    (certificate_id, student_user_id, actor_id, event_type, previous_status, new_status, details)
                VALUES (NULL, ?, ?, 'PASSPORT_CONSENT_UPDATED', NULL, NULL, ?)
                """).params(actorId, actorId, "publicRecipientNameConsent=" + publicRecipientNameConsent).update();

        return loadStudentIdentity(actorId, collegeId);
    }

    @Override
    public CollegeCredentialOverviewResponse listCollegeCredentials(long actorId, PassportFilters filters) {
        CollegeScope scope = eligibility.requireCollegeScope(actorId);
        CollegeCredentialSummary summary = computeCollegeSummary(scope);
        PassportPage<PassportExposureEntry> exposures = queryExposures(
                null, scope.collegeId(), scope.departmentId(), filters, false);
        return new CollegeCredentialOverviewResponse(summary, exposures);
    }

    @Override
    public CollegeCredentialSummary getCollegeCredentialSummary(long actorId) {
        CollegeScope scope = eligibility.requireCollegeScope(actorId);
        return computeCollegeSummary(scope);
    }

    private PassportStudentIdentity loadStudentIdentity(long studentId, long collegeId) {
        return jdbc.sql("""
                SELECT u.id AS student_user_id, reg.display_name AS student_name, u.email_normalized AS student_email,
                       col.id AS college_id, col.name AS college_name,
                       sp.department_id, d.name AS department_name, sp.roll_number,
                       COALESCE(ep.public_recipient_name_consent, FALSE) AS public_consent
                FROM users u
                JOIN account_registrations reg ON reg.user_id = u.id AND reg.organization_id = ?
                JOIN organizations col ON col.id = reg.organization_id
                LEFT JOIN college_student_profiles sp ON sp.student_user_id = u.id AND sp.college_id = col.id
                LEFT JOIN college_departments d ON d.id = sp.department_id AND d.college_id = col.id
                LEFT JOIN exposure_passports ep ON ep.student_user_id = u.id
                WHERE u.id = ?
                """).params(collegeId, studentId).query((r, n) -> new PassportStudentIdentity(
                r.getLong("student_user_id"), r.getString("student_name"), r.getString("student_email"),
                r.getLong("college_id"), r.getString("college_name"),
                r.getObject("department_id", Long.class), r.getString("department_name"),
                r.getString("roll_number"), r.getBoolean("public_consent"))).single();
    }

    private PassportSummaryMetrics computeStudentSummary(long studentId) {
        SummaryAggregateRow agg = jdbc.sql("""
                SELECT COUNT(*) AS exposures,
                       COUNT(DISTINCT b.industry_id) AS industries,
                       COALESCE(SUM(CASE
                           WHEN ar.check_in_at IS NOT NULL AND ar.check_out_at IS NOT NULL AND ar.check_out_at >= ar.check_in_at
                           THEN LEAST(GREATEST(0, TIMESTAMPDIFF(MINUTE, ar.check_in_at, ar.check_out_at)),
                                      GREATEST(1, TIMESTAMPDIFF(MINUTE, es.start_at, es.end_at)))
                           ELSE 0 END), 0) AS verified_minutes,
                       COALESCE(SUM(GREATEST(1, TIMESTAMPDIFF(MINUTE, es.start_at, es.end_at))), 0) AS scheduled_minutes,
                       COUNT(DISTINCT CASE WHEN cert.status IN ('ISSUED', 'REISSUED') THEN cert.id ELSE NULL END) AS valid_certs
                """ + QUALIFYING_EXP_FROM + QUALIFYING_PREDICATES + " AND bp.student_user_id = ?")
                .param(studentId)
                .query((r, n) -> new SummaryAggregateRow(
                        r.getLong("exposures"), r.getLong("industries"),
                        r.getLong("verified_minutes"), r.getLong("scheduled_minutes"),
                        r.getLong("valid_certs")))
                .single();

        long skillsCount = jdbc.sql("""
                SELECT COUNT(DISTINCT s.code)
                FROM assessment_skill_ratings sr
                JOIN skills s ON s.id = sr.skill_id
                JOIN assessments a ON a.id = sr.assessment_id
                JOIN booking_participants bp ON bp.id = a.booking_participant_id AND bp.is_active = TRUE
                JOIN bookings b ON b.id = a.booking_id AND b.booking_status IN ('CONFIRMED', 'COMPLETED')
                    AND ((b.pricing_type = 'FREE' AND b.payment_status = 'NOT_REQUIRED')
                         OR (b.pricing_type = 'PAID' AND b.payment_status = 'SUCCEEDED'))
                JOIN exposure_sessions es ON es.id = a.session_id AND es.state <> 'CANCELLED'
                JOIN attendance_windows aw ON aw.session_id = a.session_id AND aw.status = 'FINALIZED'
                JOIN attendance_records ar ON ar.booking_participant_id = bp.id AND ar.status = 'VERIFIED'
                JOIN assessment_reviews rv ON rv.assessment_id = a.id AND rv.decision = 'APPROVED'
                WHERE bp.student_user_id = ? AND a.is_current_version = TRUE
                  AND a.status = 'PUBLISHED' AND a.results_published = TRUE
                """).param(studentId).query(Long.class).single();

        Map<ExposureType, Long> breakdown = new EnumMap<>(ExposureType.class);
        for (ExposureType type : ExposureType.values()) {
            breakdown.put(type, 0L);
        }
        jdbc.sql("""
                SELECT opp.exposure_type, COUNT(*) AS cnt
                """ + QUALIFYING_EXP_FROM + QUALIFYING_PREDICATES + " AND bp.student_user_id = ? GROUP BY opp.exposure_type")
                .param(studentId)
                .query((r, n) -> {
                    breakdown.put(ExposureType.valueOf(r.getString("exposure_type")), r.getLong("cnt"));
                    return null;
                }).list();

        return new PassportSummaryMetrics(
                agg.exposures(),
                agg.industries(),
                agg.verifiedMinutes(),
                minutesToHours(agg.verifiedMinutes()),
                agg.scheduledMinutes(),
                minutesToHours(agg.scheduledMinutes()),
                skillsCount,
                agg.validCerts(),
                breakdown);
    }

    private CollegeCredentialSummary computeCollegeSummary(CollegeScope scope) {
        String deptPredicate = scope.departmentId() == null ? "" : " AND COALESCE(sp.department_id, b.department_id) = ?";
        List<Object> params = new ArrayList<>();
        params.add(scope.collegeId());
        if (scope.departmentId() != null) params.add(scope.departmentId());

        ExposureStats expStats = jdbc.sql("""
                SELECT COUNT(*) AS exposures, COUNT(DISTINCT bp.student_user_id) AS students
                """ + QUALIFYING_EXP_FROM + QUALIFYING_PREDICATES + " AND b.college_id = ?" + deptPredicate)
                .params(params.toArray())
                .query((r, n) -> new ExposureStats(r.getLong("exposures"), r.getLong("students")))
                .single();

        StringBuilder certWhere = new StringBuilder(" WHERE c.college_id = ?");
        List<Object> certParams = new ArrayList<>();
        certParams.add(scope.collegeId());
        if (scope.departmentId() != null) {
            certWhere.append(" AND COALESCE(sp.department_id, b.department_id) = ?");
            certParams.add(scope.departmentId());
        }

        CertCounts certCounts = jdbc.sql("""
                SELECT COALESCE(SUM(CASE WHEN c.status IN ('ISSUED', 'REISSUED') THEN 1 ELSE 0 END), 0) AS valid_count,
                       COALESCE(SUM(CASE WHEN c.status = 'REVOKED' THEN 1 ELSE 0 END), 0) AS revoked_count
                FROM certificates c
                JOIN bookings b ON b.id = c.booking_id
                LEFT JOIN college_student_profiles sp ON sp.student_user_id = c.student_user_id AND sp.college_id = c.college_id
                """ + certWhere).params(certParams.toArray())
                .query((r, n) -> new CertCounts(r.getLong("valid_count"), r.getLong("revoked_count")))
                .single();

        return new CollegeCredentialSummary(
                expStats.exposures(), expStats.students(), certCounts.validCount(), certCounts.revokedCount());
    }

    private PassportPage<PassportExposureEntry> queryExposures(
            Long studentId, Long collegeId, Long forcedDeptId, PassportFilters filters, boolean includeMentorFeedback) {
        int page = clampPage(filters.page());
        int size = clampSize(filters.size(), 10);
        String search = normalizedSearch(filters.search());
        String exposureType = parseEnumFilter(filters.exposureType(), ExposureType.class, "exposure type");
        String industryName = normalizedSearch(filters.industryName());
        LocalDate fromDate = parseDate(filters.dateFrom(), "dateFrom");
        LocalDate toDate = parseDate(filters.dateTo(), "dateTo");
        if (fromDate != null && toDate != null && fromDate.isAfter(toDate)) {
            throw new ResponseStatusException(BAD_REQUEST, "dateFrom must be on or before dateTo.");
        }

        StringBuilder where = new StringBuilder(QUALIFYING_PREDICATES);
        List<Object> params = new ArrayList<>();
        if (studentId != null) {
            where.append(" AND bp.student_user_id = ?");
            params.add(studentId);
        }
        if (collegeId != null) {
            where.append(" AND b.college_id = ?");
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
        if (filters.opportunityId() != null) {
            if (filters.opportunityId() <= 0) throw new ResponseStatusException(BAD_REQUEST, "Invalid opportunity filter.");
            where.append(" AND b.opportunity_id = ?");
            params.add(filters.opportunityId());
        }
        if (filters.sessionId() != null) {
            if (filters.sessionId() <= 0) throw new ResponseStatusException(BAD_REQUEST, "Invalid session filter.");
            where.append(" AND b.session_id = ?");
            params.add(filters.sessionId());
        }
        if (!exposureType.isEmpty()) {
            where.append(" AND opp.exposure_type = ?");
            params.add(exposureType);
        }
        if (!industryName.isEmpty()) {
            where.append(" AND LOWER(ind.name) LIKE ?");
            params.add("%" + industryName + "%");
        }
        if (fromDate != null) {
            where.append(" AND DATE(es.end_at) >= ?");
            params.add(fromDate.toString());
        }
        if (toDate != null) {
            where.append(" AND DATE(es.end_at) <= ?");
            params.add(toDate.toString());
        }
        if (!search.isEmpty()) {
            String like = "%" + search + "%";
            where.append("""
                     AND (LOWER(opp.title) LIKE ? OR LOWER(es.title) LIKE ? OR LOWER(ind.name) LIKE ?
                          OR LOWER(b.booking_reference) LIKE ? OR LOWER(reg.display_name) LIKE ?
                          OR LOWER(COALESCE(sp.roll_number, '')) LIKE ?)
                    """);
            params.addAll(List.of(like, like, like, like, like, like));
        }

        long total = jdbc.sql("SELECT COUNT(*) " + QUALIFYING_EXP_FROM + where)
                .params(params.toArray()).query(Long.class).single();

        List<Object> pageParams = new ArrayList<>(params);
        pageParams.add(size);
        pageParams.add((long) page * size);
        List<PassportExposureEntry> rows = jdbc.sql("""
                SELECT bp.id AS booking_participant_id, b.id AS booking_id, b.booking_reference,
                       b.opportunity_id, opp.title AS opportunity_title, opp.exposure_type,
                       b.session_id, es.title AS session_title,
                       DATE_FORMAT(es.start_at, '%Y-%m-%dT%H:%i:%sZ') AS session_start_at,
                       DATE_FORMAT(es.end_at, '%Y-%m-%dT%H:%i:%sZ') AS session_end_at,
                       b.industry_id, ind.name AS industry_name,
                       b.college_id, col.name AS college_name,
                       COALESCE(sp.department_id, b.department_id) AS department_id, d.name AS department_name,
                       reg.display_name AS student_name, sp.roll_number,
                       b.booking_status, b.payment_status, ar.status AS attendance_status, aw.status AS window_status,
                       GREATEST(1, TIMESTAMPDIFF(MINUTE, es.start_at, es.end_at)) AS scheduled_minutes,
                       CASE WHEN ar.check_in_at IS NOT NULL AND ar.check_out_at IS NOT NULL AND ar.check_out_at >= ar.check_in_at
                            THEN LEAST(GREATEST(0, TIMESTAMPDIFF(MINUTE, ar.check_in_at, ar.check_out_at)),
                                       GREATEST(1, TIMESTAMPDIFF(MINUTE, es.start_at, es.end_at)))
                            ELSE NULL END AS verified_minutes,
                       a.id AS assessment_id, a.version AS assessment_version,
                       a.overall_score, a.overall_percentage, a.grade, a.mentor_feedback,
                       cert.id AS certificate_id, cert.serial_number AS certificate_serial, cert.status AS certificate_status,
                       DATE_FORMAT(a.finalized_at, '%Y-%m-%dT%H:%i:%sZ') AS verified_at
                """ + QUALIFYING_EXP_FROM + where + " ORDER BY es.end_at DESC, a.finalized_at DESC, bp.id DESC LIMIT ? OFFSET ?")
                .params(pageParams.toArray())
                .query((r, n) -> mapExposureRow(r, includeMentorFeedback)).list();

        List<PassportExposureEntry> enriched = rows.stream().map(entry -> new PassportExposureEntry(
                entry.bookingParticipantId(), entry.bookingId(), entry.bookingReference(),
                entry.opportunityId(), entry.opportunityTitle(), entry.exposureType(),
                entry.sessionId(), entry.sessionTitle(), entry.sessionStartAt(), entry.sessionEndAt(),
                entry.industryId(), entry.industryName(), entry.collegeId(), entry.collegeName(),
                entry.departmentId(), entry.departmentName(), entry.studentName(), entry.rollNumber(),
                entry.bookingStatus(), entry.paymentStatus(), entry.attendanceStatus(), entry.attendanceWindowStatus(),
                entry.scheduledDurationMinutes(), entry.verifiedDurationMinutes(),
                entry.assessmentId(), entry.assessmentVersion(), entry.overallScore(), entry.overallPercentage(),
                entry.grade(), entry.mentorFeedback(), loadSkillsForAssessment(entry.assessmentId()),
                entry.certificateId(), entry.certificateSerialNumber(), entry.certificateStatus(),
                entry.credentialEligible(), entry.verifiedAt())).toList();

        int totalPages = total == 0 ? 0 : (int) Math.ceil((double) total / size);
        return new PassportPage<>(enriched, total, page, size, totalPages);
    }

    private List<PassportSkillItem> loadSkillsForAssessment(long assessmentId) {
        return jdbc.sql("""
                SELECT sr.skill_id, s.code AS skill_code, sr.skill_name, s.category, sr.rating, sr.comment,
                       a.opportunity_id, opp.title AS opportunity_title, opp.exposure_type, ind.name AS industry_name,
                       DATE_FORMAT(a.finalized_at, '%Y-%m-%dT%H:%i:%sZ') AS verified_at
                FROM assessment_skill_ratings sr
                JOIN skills s ON s.id = sr.skill_id
                JOIN assessments a ON a.id = sr.assessment_id
                JOIN industry_opportunities opp ON opp.id = a.opportunity_id
                JOIN organizations ind ON ind.id = a.industry_id
                WHERE sr.assessment_id = ?
                ORDER BY sr.rating DESC, sr.skill_name ASC
                """).param(assessmentId).query(PassportService::skillItemRow).list();
    }

    private List<PassportSkillItem> loadStudentVerifiedSkills(long studentId) {
        return jdbc.sql("""
                SELECT sr.skill_id, s.code AS skill_code, sr.skill_name, s.category, sr.rating, sr.comment,
                       a.opportunity_id, opp.title AS opportunity_title, opp.exposure_type, ind.name AS industry_name,
                       DATE_FORMAT(a.finalized_at, '%Y-%m-%dT%H:%i:%sZ') AS verified_at
                FROM assessment_skill_ratings sr
                JOIN skills s ON s.id = sr.skill_id
                JOIN assessments a ON a.id = sr.assessment_id
                JOIN booking_participants bp ON bp.id = a.booking_participant_id AND bp.is_active = TRUE
                JOIN bookings b ON b.id = a.booking_id AND b.booking_status IN ('CONFIRMED', 'COMPLETED')
                    AND ((b.pricing_type = 'FREE' AND b.payment_status = 'NOT_REQUIRED')
                         OR (b.pricing_type = 'PAID' AND b.payment_status = 'SUCCEEDED'))
                JOIN exposure_sessions es ON es.id = a.session_id AND es.state <> 'CANCELLED'
                JOIN industry_opportunities opp ON opp.id = a.opportunity_id
                JOIN organizations ind ON ind.id = a.industry_id
                JOIN attendance_windows aw ON aw.session_id = a.session_id AND aw.status = 'FINALIZED'
                JOIN attendance_records ar ON ar.booking_participant_id = bp.id AND ar.status = 'VERIFIED'
                JOIN assessment_reviews rv ON rv.assessment_id = a.id AND rv.decision = 'APPROVED'
                WHERE bp.student_user_id = ? AND a.is_current_version = TRUE
                  AND a.status = 'PUBLISHED' AND a.results_published = TRUE
                ORDER BY a.finalized_at DESC, sr.rating DESC, sr.skill_name ASC
                """).param(studentId).query(PassportService::skillItemRow).list();
    }

    private static PassportExposureEntry mapExposureRow(ResultSet r, boolean includeMentorFeedback) throws SQLException {
        String certStatusRaw = r.getString("certificate_status");
        return new PassportExposureEntry(
                r.getLong("booking_participant_id"), r.getLong("booking_id"), r.getString("booking_reference"),
                r.getLong("opportunity_id"), r.getString("opportunity_title"),
                ExposureType.valueOf(r.getString("exposure_type")),
                r.getLong("session_id"), r.getString("session_title"),
                r.getString("session_start_at"), r.getString("session_end_at"),
                r.getLong("industry_id"), r.getString("industry_name"),
                r.getLong("college_id"), r.getString("college_name"),
                r.getObject("department_id", Long.class), r.getString("department_name"),
                r.getString("student_name"), r.getString("roll_number"),
                BookingStatus.valueOf(r.getString("booking_status")),
                PaymentStatus.valueOf(r.getString("payment_status")),
                AttendanceStatus.valueOf(r.getString("attendance_status")),
                AttendanceWindowStatus.valueOf(r.getString("window_status")),
                r.getInt("scheduled_minutes"),
                r.getObject("verified_minutes", Integer.class),
                r.getLong("assessment_id"), r.getInt("assessment_version"),
                r.getBigDecimal("overall_score"), r.getBigDecimal("overall_percentage"), r.getString("grade"),
                includeMentorFeedback ? r.getString("mentor_feedback") : null,
                List.of(),
                r.getObject("certificate_id", Long.class),
                r.getString("certificate_serial"),
                certStatusRaw == null ? null : CertificateStatus.valueOf(certStatusRaw),
                true,
                r.getString("verified_at"));
    }

    private static PassportSkillItem skillItemRow(ResultSet r, int ignored) throws SQLException {
        return new PassportSkillItem(
                r.getLong("skill_id"), r.getString("skill_code"), r.getString("skill_name"),
                r.getString("category"), r.getInt("rating"), r.getString("comment"),
                r.getLong("opportunity_id"), r.getString("opportunity_title"),
                ExposureType.valueOf(r.getString("exposure_type")),
                r.getString("industry_name"), r.getString("verified_at"));
    }

    private static BigDecimal minutesToHours(long minutes) {
        return BigDecimal.valueOf(minutes).divide(BigDecimal.valueOf(60), 2, RoundingMode.HALF_UP);
    }

    private static LocalDate parseDate(String raw, String label) {
        String cleaned = clean(raw);
        if (cleaned == null) return null;
        try {
            return LocalDate.parse(cleaned);
        } catch (DateTimeParseException invalid) {
            throw new ResponseStatusException(BAD_REQUEST, label + " must use YYYY-MM-DD format.");
        }
    }

    private record SummaryAggregateRow(
            long exposures, long industries, long verifiedMinutes, long scheduledMinutes, long validCerts) {}
    private record ExposureStats(long exposures, long students) {}
    private record CertCounts(long validCount, long revokedCount) {}
}
