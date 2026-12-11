package com.exposync.certificate;

import com.exposync.assessment.AssessmentModels.AssessmentReviewDecision;
import com.exposync.assessment.AssessmentModels.AssessmentStatus;
import com.exposync.attendance.AttendanceModels.AttendanceStatus;
import com.exposync.attendance.AttendanceModels.AttendanceWindowStatus;
import com.exposync.booking.BookingModels.BookingStatus;
import com.exposync.booking.BookingModels.PaymentStatus;
import com.exposync.opportunity.OpportunityModels.ExposureType;
import com.exposync.opportunity.OpportunityModels.PricingType;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Locale;

import static org.springframework.http.HttpStatus.*;

@Service
@Profile("mysql & !provision-admin")
public class CredentialEligibilityService {
    private final JdbcClient jdbc;

    public CredentialEligibilityService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public JdbcClient jdbc() {
        return jdbc;
    }

    public long requireStudentScope(long actorId) {
        return jdbc.sql("""
                SELECT a.organization_id
                FROM users u
                JOIN user_roles ur ON ur.user_id = u.id
                JOIN roles r ON r.id = ur.role_id AND r.code = 'STUDENT'
                JOIN account_registrations a ON a.user_id = u.id AND a.verified_at IS NOT NULL
                JOIN organizations o ON o.id = a.organization_id AND o.kind = 'COLLEGE'
                    AND o.verified_at IS NOT NULL AND o.suspended_at IS NULL
                WHERE u.id = ? AND u.status = 'ACTIVE' AND u.email_verified_at IS NOT NULL
                """).param(actorId).query(Long.class).optional()
                .orElseThrow(() -> new ResponseStatusException(FORBIDDEN));
    }

    public CollegeScope requireCollegeScope(long actorId) {
        List<CollegeRoleRow> rows = jdbc.sql("""
                SELECT a.organization_id AS college_id, r.code,
                       CASE WHEN d.is_active = TRUE THEN f.department_id ELSE NULL END AS department_id
                FROM users u
                JOIN account_registrations a ON a.user_id = u.id AND a.verified_at IS NOT NULL
                JOIN organizations o ON o.id = a.organization_id AND o.kind = 'COLLEGE'
                    AND o.verified_at IS NOT NULL AND o.suspended_at IS NULL
                JOIN user_roles ur ON ur.user_id = u.id
                JOIN roles r ON r.id = ur.role_id
                LEFT JOIN college_faculty_coordinators f
                    ON f.user_id = u.id AND f.college_id = o.id AND f.is_active = TRUE
                LEFT JOIN college_departments d
                    ON d.id = f.department_id AND d.college_id = o.id
                WHERE u.id = ? AND u.status = 'ACTIVE' AND u.email_verified_at IS NOT NULL
                    AND (r.code = 'COLLEGE_ADMIN' OR (r.code = 'FACULTY_COORDINATOR' AND d.is_active = TRUE))
                """).param(actorId).query((row, n) -> new CollegeRoleRow(
                row.getLong("college_id"), row.getString("code"), row.getObject("department_id", Long.class))).list();
        if (rows.isEmpty()) throw new ResponseStatusException(FORBIDDEN);
        var admin = rows.stream().filter(r -> "COLLEGE_ADMIN".equals(r.code())).findFirst().orElse(null);
        if (admin != null) return new CollegeScope(admin.collegeId(), null);
        var coordinator = rows.stream().filter(r -> "FACULTY_COORDINATOR".equals(r.code())).findFirst()
                .orElseThrow(() -> new ResponseStatusException(FORBIDDEN));
        if (coordinator.departmentId() == null) throw new ResponseStatusException(FORBIDDEN);
        return new CollegeScope(coordinator.collegeId(), coordinator.departmentId());
    }

    public IndustryScope requireIndustryScope(long actorId) {
        List<IndustryRoleRow> rows = jdbc.sql("""
                SELECT a.organization_id AS industry_id, r.code
                FROM users u
                JOIN account_registrations a ON a.user_id = u.id AND a.verified_at IS NOT NULL
                JOIN organizations o ON o.id = a.organization_id AND o.kind = 'INDUSTRY'
                    AND o.verified_at IS NOT NULL AND o.suspended_at IS NULL
                JOIN user_roles ur ON ur.user_id = u.id
                JOIN roles r ON r.id = ur.role_id
                LEFT JOIN industry_staff s ON s.industry_id = o.id AND s.user_id = u.id
                    AND s.role_code = r.code AND s.is_active = TRUE
                WHERE u.id = ? AND u.status = 'ACTIVE' AND u.email_verified_at IS NOT NULL
                    AND (r.code = 'INDUSTRY_ADMIN'
                         OR (r.code IN ('INDUSTRY_SUPERVISOR', 'INDUSTRY_MENTOR') AND s.user_id IS NOT NULL))
                """).param(actorId).query((r, n) -> new IndustryRoleRow(
                r.getLong("industry_id"), r.getString("code"))).list();
        if (rows.isEmpty()) throw new ResponseStatusException(FORBIDDEN);
        boolean isAdmin = rows.stream().anyMatch(r -> "INDUSTRY_ADMIN".equals(r.code()));
        boolean isSupervisor = rows.stream().anyMatch(r -> "INDUSTRY_SUPERVISOR".equals(r.code()));
        boolean isMentor = rows.stream().anyMatch(r -> "INDUSTRY_MENTOR".equals(r.code()));
        return new IndustryScope(rows.getFirst().industryId(), isAdmin, isSupervisor, isMentor);
    }

    public void ensureMentorAssigned(long mentorUserId, long sessionId) {
        boolean assigned = jdbc.sql("""
                SELECT COUNT(*) FROM session_mentor_assignments
                WHERE session_id = ? AND mentor_user_id = ? AND is_active = TRUE
                """).params(sessionId, mentorUserId).query(Long.class).single() > 0;
        if (!assigned) {
            throw new ResponseStatusException(FORBIDDEN,
                    "You are not assigned as an evaluator mentor for this exposure session.");
        }
    }

    public void ensureIndustrySessionVisible(IndustryScope scope, long actorId, long sessionId) {
        boolean exists = jdbc.sql("SELECT COUNT(*) FROM exposure_sessions WHERE id = ? AND industry_id = ?")
                .params(sessionId, scope.industryId()).query(Long.class).single() > 0;
        if (!exists) {
            throw new ResponseStatusException(NOT_FOUND, "Exposure session not found in this industry.");
        }
        if (!scope.isAdmin() && !scope.isSupervisor()) {
            ensureMentorAssigned(actorId, sessionId);
        }
    }

    /**
     * Authoritatively locks and verifies all credential prerequisites in canonical order:
     * bookings -> booking_participants -> exposure_sessions -> attendance_windows -> attendance_records -> assessments.
     */
    public LockedEvidence lockAndVerifyEvidence(long bookingParticipantId, Long requiredIndustryId) {
        ParticipantIds ids = jdbc.sql("""
                SELECT bp.id AS participant_id, bp.booking_id, b.industry_id, b.college_id,
                       b.opportunity_id, b.session_id, bp.student_user_id
                FROM booking_participants bp
                JOIN bookings b ON b.id = bp.booking_id
                WHERE bp.id = ?
                """).param(bookingParticipantId).query((r, n) -> new ParticipantIds(
                r.getLong("participant_id"), r.getLong("booking_id"), r.getLong("industry_id"),
                r.getLong("college_id"), r.getLong("opportunity_id"), r.getLong("session_id"),
                r.getLong("student_user_id"))).optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Booking participant not found."));
        if (requiredIndustryId != null && ids.industryId() != requiredIndustryId) {
            throw new ResponseStatusException(NOT_FOUND, "Booking participant not found in this industry.");
        }

        // 1. bookings lock
        BookingRow booking = jdbc.sql("""
                SELECT id, pricing_type, booking_status, payment_status
                FROM bookings WHERE id = ? FOR UPDATE
                """).param(ids.bookingId()).query((r, n) -> new BookingRow(
                r.getLong("id"), PricingType.valueOf(r.getString("pricing_type")),
                BookingStatus.valueOf(r.getString("booking_status")),
                PaymentStatus.valueOf(r.getString("payment_status")))).single();

        // 2. booking_participants lock
        boolean participantActive = jdbc.sql("SELECT is_active FROM booking_participants WHERE id = ? FOR UPDATE")
                .param(bookingParticipantId).query(Boolean.class).single();

        // 3. exposure_sessions lock
        SessionSnapshotRow session = jdbc.sql("""
                SELECT es.id, es.state, es.title AS session_title, opp.title AS opportunity_title, opp.exposure_type,
                       ind.name AS industry_name, col.name AS college_name,
                       DATE_FORMAT(es.start_at, '%Y-%m-%dT%H:%i:%sZ') AS start_at_iso,
                       DATE_FORMAT(es.end_at, '%Y-%m-%dT%H:%i:%sZ') AS end_at_iso,
                       GREATEST(1, TIMESTAMPDIFF(MINUTE, es.start_at, es.end_at)) AS scheduled_minutes
                FROM exposure_sessions es
                JOIN industry_opportunities opp ON opp.id = es.opportunity_id
                JOIN organizations ind ON ind.id = es.industry_id
                JOIN organizations col ON col.id = ?
                WHERE es.id = ? FOR UPDATE
                """).params(ids.collegeId(), ids.sessionId()).query((r, n) -> new SessionSnapshotRow(
                r.getLong("id"), r.getString("state"), r.getString("session_title"),
                r.getString("opportunity_title"), ExposureType.valueOf(r.getString("exposure_type")),
                r.getString("industry_name"), r.getString("college_name"),
                r.getString("start_at_iso"), r.getString("end_at_iso"), r.getInt("scheduled_minutes"))).single();

        // 4. attendance_windows lock
        AttendanceWindowStatus windowStatus = jdbc.sql("SELECT status FROM attendance_windows WHERE session_id = ? FOR UPDATE")
                .param(ids.sessionId()).query((r, n) -> AttendanceWindowStatus.valueOf(r.getString("status")))
                .optional().orElse(AttendanceWindowStatus.NOT_OPENED);

        // 5. attendance_records lock
        AttendanceRow attendance = jdbc.sql("""
                SELECT id, status,
                       CASE WHEN check_in_at IS NOT NULL AND check_out_at IS NOT NULL AND check_out_at >= check_in_at
                            THEN LEAST(GREATEST(0, TIMESTAMPDIFF(MINUTE, check_in_at, check_out_at)), ?)
                            ELSE NULL END AS verified_minutes,
                       DATE_FORMAT(COALESCE(verified_at, check_out_at, check_in_at), '%Y-%m-%dT%H:%i:%sZ') AS completed_at_iso
                FROM attendance_records WHERE booking_participant_id = ? FOR UPDATE
                """).params(session.scheduledMinutes(), bookingParticipantId)
                .query((r, n) -> new AttendanceRow(
                        r.getLong("id"),
                        AttendanceStatus.valueOf(r.getString("status")),
                        r.getObject("verified_minutes", Integer.class),
                        r.getString("completed_at_iso")))
                .optional().orElse(null);

        // 6. assessments + review lock
        AssessmentEvidenceRow assessment = jdbc.sql("""
                SELECT a.id, a.version, a.status, a.results_published,
                       a.overall_score, a.overall_percentage, a.grade,
                       rv.id AS review_id, rv.decision AS review_decision,
                       DATE_FORMAT(a.finalized_at, '%Y-%m-%dT%H:%i:%sZ') AS finalized_at_iso
                FROM assessments a
                LEFT JOIN assessment_reviews rv ON rv.assessment_id = a.id
                WHERE a.booking_participant_id = ? AND a.is_current_version = TRUE
                FOR UPDATE
                """).param(bookingParticipantId).query((r, n) -> {
            String revDec = r.getString("review_decision");
            return new AssessmentEvidenceRow(
                    r.getLong("id"), r.getInt("version"), AssessmentStatus.valueOf(r.getString("status")),
                    r.getBoolean("results_published"), r.getBigDecimal("overall_score"),
                    r.getBigDecimal("overall_percentage"), r.getString("grade"),
                    r.getObject("review_id", Long.class),
                    revDec == null ? null : AssessmentReviewDecision.valueOf(revDec),
                    r.getString("finalized_at_iso"));
        }).optional().orElse(null);

        String ineligibility = evaluateIneligibilityReason(
                participantActive, booking.pricingType(), booking.status(), booking.paymentStatus(),
                session.state(), attendance == null ? AttendanceStatus.EXPECTED : attendance.status(),
                windowStatus, assessment == null ? null : assessment.status(),
                assessment != null && assessment.resultsPublished(),
                assessment == null ? null : assessment.reviewDecision());
        if (ineligibility != null) {
            throw new ResponseStatusException(CONFLICT, ineligibility);
        }

        StudentSnapshotRow student = jdbc.sql("""
                SELECT reg.display_name, COALESCE(sp.department_id, b.department_id) AS dept_id, d.name AS dept_name
                FROM bookings b
                JOIN account_registrations reg ON reg.organization_id = b.college_id AND reg.user_id = ?
                LEFT JOIN college_student_profiles sp ON sp.student_user_id = ? AND sp.college_id = b.college_id
                LEFT JOIN college_departments d ON d.id = COALESCE(sp.department_id, b.department_id) AND d.college_id = b.college_id
                WHERE b.id = ?
                """).params(ids.studentUserId(), ids.studentUserId(), ids.bookingId())
                .query((r, n) -> new StudentSnapshotRow(
                        r.getString("display_name"), r.getObject("dept_id", Long.class), r.getString("dept_name")))
                .single();

        return new LockedEvidence(
                ids.participantId(), ids.bookingId(), ids.opportunityId(), ids.sessionId(),
                ids.collegeId(), student.departmentId(), ids.industryId(), ids.studentUserId(),
                student.displayName(), session.collegeName(), student.departmentName(),
                session.industryName(), session.opportunityTitle(), session.exposureType(),
                session.sessionTitle(), session.startAtIso(), session.endAtIso(),
                attendance.completedAtIso() != null ? attendance.completedAtIso() : session.endAtIso(),
                session.scheduledMinutes(), attendance.verifiedMinutes(),
                attendance.id(), assessment.id(), assessment.reviewId(),
                assessment.version(), assessment.overallScore(), assessment.overallPercentage(), assessment.grade());
    }

    public static String evaluateIneligibilityReason(
            boolean participantActive,
            PricingType pricingType,
            BookingStatus bookingStatus,
            PaymentStatus paymentStatus,
            String sessionState,
            AttendanceStatus attendanceStatus,
            AttendanceWindowStatus windowStatus,
            AssessmentStatus assessmentStatus,
            boolean resultsPublished,
            AssessmentReviewDecision reviewDecision) {
        if (!participantActive) {
            return "Participant is no longer active on this booking.";
        }
        if ("CANCELLED".equals(sessionState)) {
            return "Credentials are unavailable for cancelled exposure sessions.";
        }
        if (bookingStatus != BookingStatus.CONFIRMED && bookingStatus != BookingStatus.COMPLETED) {
            return "Booking must be confirmed or completed before credential issuance.";
        }
        if (pricingType == PricingType.FREE && paymentStatus != PaymentStatus.NOT_REQUIRED) {
            return "Free booking has invalid payment state.";
        }
        if (pricingType == PricingType.PAID && paymentStatus != PaymentStatus.SUCCEEDED) {
            return "Paid booking requires verified payment settlement before credential eligibility.";
        }
        if (attendanceStatus != AttendanceStatus.VERIFIED) {
            return "Individual VERIFIED attendance is required (current attendance status: " + attendanceStatus.name() + ").";
        }
        if (windowStatus != AttendanceWindowStatus.FINALIZED) {
            return "Session attendance window must be FINALIZED before credential eligibility.";
        }
        if (assessmentStatus == null) {
            return "A published, college-approved current assessment is required.";
        }
        if (assessmentStatus != AssessmentStatus.PUBLISHED || !resultsPublished) {
            return "Current assessment must be PUBLISHED (current status: " + assessmentStatus.name() + ").";
        }
        if (reviewDecision != AssessmentReviewDecision.APPROVED) {
            return "Valid college assessment APPROVED review is required.";
        }
        return null;
    }

    public static String maskRecipientName(String fullName) {
        if (fullName == null || fullName.isBlank()) return "Verified Participant";
        String[] parts = fullName.strip().split("\\s+");
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            String part = parts[i];
            if (part.isEmpty()) continue;
            if (out.length() > 0) out.append(' ');
            int cp = part.codePointAt(0);
            out.appendCodePoint(cp).append("***");
        }
        return out.isEmpty() ? "Verified Participant" : out.toString();
    }

    public static <E extends Enum<E>> String parseEnumFilter(String raw, Class<E> enumType, String label) {
        String cleaned = clean(raw);
        if (cleaned == null) return "";
        try {
            return Enum.valueOf(enumType, cleaned.toUpperCase(Locale.ROOT)).name();
        } catch (IllegalArgumentException invalid) {
            throw new ResponseStatusException(BAD_REQUEST, "Unsupported " + label + " filter.");
        }
    }

    public static int clampPage(int page) {
        if (page < 0) throw new ResponseStatusException(BAD_REQUEST, "Page index must not be negative.");
        return page;
    }

    public static int clampSize(int size, int defaultSize) {
        return size <= 0 ? defaultSize : Math.min(size, 100);
    }

    public static String clean(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    public static String normalizedSearch(String value) {
        return value == null ? "" : value.strip().toLowerCase(Locale.ROOT);
    }

    public record CollegeScope(long collegeId, Long departmentId) {}
    public record CollegeRoleRow(long collegeId, String code, Long departmentId) {}
    public record IndustryScope(long industryId, boolean isAdmin, boolean isSupervisor, boolean isMentor) {}
    public record IndustryRoleRow(long industryId, String code) {}

    private record ParticipantIds(
            long participantId, long bookingId, long industryId, long collegeId,
            long opportunityId, long sessionId, long studentUserId) {}
    private record BookingRow(long id, PricingType pricingType, BookingStatus status, PaymentStatus paymentStatus) {}
    private record SessionSnapshotRow(
            long id, String state, String sessionTitle, String opportunityTitle, ExposureType exposureType,
            String industryName, String collegeName, String startAtIso, String endAtIso, int scheduledMinutes) {}
    private record AttendanceRow(long id, AttendanceStatus status, Integer verifiedMinutes, String completedAtIso) {}
    private record AssessmentEvidenceRow(
            long id, int version, AssessmentStatus status, boolean resultsPublished,
            BigDecimal overallScore, BigDecimal overallPercentage, String grade,
            Long reviewId, AssessmentReviewDecision reviewDecision, String finalizedAtIso) {}
    private record StudentSnapshotRow(String displayName, Long departmentId, String departmentName) {}

    public record LockedEvidence(
            long bookingParticipantId,
            long bookingId,
            long opportunityId,
            long sessionId,
            long collegeId,
            Long departmentId,
            long industryId,
            long studentUserId,
            String studentName,
            String collegeName,
            String departmentName,
            String industryName,
            String opportunityTitle,
            ExposureType exposureType,
            String sessionTitle,
            String sessionStartAt,
            String sessionEndAt,
            String completionDate,
            int scheduledDurationMinutes,
            Integer verifiedDurationMinutes,
            long attendanceRecordId,
            long assessmentId,
            long assessmentReviewId,
            int assessmentVersion,
            BigDecimal overallScore,
            BigDecimal overallPercentage,
            String grade) {}
}
