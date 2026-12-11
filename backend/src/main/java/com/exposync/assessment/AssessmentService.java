package com.exposync.assessment;

import com.exposync.assessment.AssessmentModels.*;
import com.exposync.attendance.AttendanceModels.AttendanceStatus;
import com.exposync.attendance.AttendanceModels.AttendanceWindowStatus;
import com.exposync.booking.BookingModels.BookingStatus;
import com.exposync.booking.BookingModels.PaymentStatus;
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

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.*;

import static org.springframework.http.HttpStatus.*;

@Service
@Profile("mysql & !provision-admin")
public class AssessmentService implements AssessmentOperations {
    private static final int CRITERIA_COUNT = AssessmentCriterionCode.values().length;
    private static final int MAX_TOTAL_SCORE = CRITERIA_COUNT * 5;

    private final JdbcClient jdbc;
    private final NotificationEventSink notifications;

    public AssessmentService(JdbcClient jdbc) {
        this(jdbc, NotificationEventSink.NOOP);
    }

    @Autowired
    public AssessmentService(JdbcClient jdbc, NotificationEventSink notifications) {
        this.jdbc = jdbc;
        this.notifications = notifications == null ? NotificationEventSink.NOOP : notifications;
    }

    // -------------------------------------------------------------------------
    // Industry Endpoints
    // -------------------------------------------------------------------------

    @Override
    public AssessmentPage<AssessmentCandidate> listIndustryCandidates(long actorId, AssessmentFilters filters) {
        IndustryScope scope = requireIndustryScope(actorId);
        int page = clampPage(filters.page());
        int size = clampSize(filters.size(), 20);
        String search = normalizedSearch(filters.search());
        String exposureType = parseEnumFilter(filters.exposureType(), ExposureType.class, "exposure type");

        StringBuilder where = new StringBuilder("""
                 WHERE b.industry_id = ? AND bp.is_active = TRUE
                   AND b.booking_status IN ('CONFIRMED', 'COMPLETED')
                   AND es.state <> 'CANCELLED'
                """);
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
            ensureIndustrySessionVisible(scope, actorId, filters.sessionId());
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
        if (Boolean.TRUE.equals(filters.eligibleOnly())) {
            where.append("""
                     AND (b.pricing_type = 'FREE' OR b.payment_status = 'SUCCEEDED')
                     AND COALESCE(ar.status, 'EXPECTED') = 'VERIFIED'
                    """);
        }
        if (!search.isEmpty()) {
            String like = "%" + search + "%";
            where.append("""
                     AND (LOWER(reg.display_name) LIKE ? OR LOWER(u.email_normalized) LIKE ?
                          OR LOWER(COALESCE(sp.roll_number, '')) LIKE ? OR LOWER(b.booking_reference) LIKE ?
                          OR LOWER(opp.title) LIKE ? OR LOWER(col.name) LIKE ?)
                    """);
            params.addAll(List.of(like, like, like, like, like, like));
        }

        String fromClause = """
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
                """;

        long total = jdbc.sql("SELECT COUNT(*) " + fromClause + where)
                .params(params.toArray()).query(Long.class).single();

        List<Object> pageParams = new ArrayList<>(params);
        pageParams.add(size);
        pageParams.add((long) page * size);
        List<AssessmentCandidate> items = jdbc.sql("""
                SELECT bp.id AS participant_id, b.id AS booking_id, b.booking_reference,
                       b.opportunity_id, opp.title AS opportunity_title, opp.exposure_type,
                       b.session_id, es.title AS session_title,
                       DATE_FORMAT(es.start_at, '%Y-%m-%dT%H:%i:%sZ') AS session_start_at,
                       DATE_FORMAT(es.end_at, '%Y-%m-%dT%H:%i:%sZ') AS session_end_at,
                       b.college_id, col.name AS college_name, d.name AS department_name,
                       bp.student_user_id, reg.display_name AS student_name, u.email_normalized AS student_email,
                       sp.roll_number, b.pricing_type, b.booking_status, b.payment_status, es.state AS session_state,
                       COALESCE(ar.status, 'EXPECTED') AS attendance_status,
                       COALESCE(aw.status, 'NOT_OPENED') AS attendance_window_status,
                       a.id AS assessment_id, a.version AS assessment_version, a.status AS assessment_status
                """ + fromClause + where + " ORDER BY es.start_at DESC, reg.display_name ASC, bp.id ASC LIMIT ? OFFSET ?")
                .params(pageParams.toArray()).query(AssessmentService::candidateRow).list();
        return new AssessmentPage<>(items, total, page, size);
    }

    @Override
    public AssessmentPage<IndustryAssessmentItem> listIndustryAssessments(long actorId, AssessmentFilters filters) {
        IndustryScope scope = requireIndustryScope(actorId);
        int page = clampPage(filters.page());
        int size = clampSize(filters.size(), 10);
        String search = normalizedSearch(filters.search());
        String exposureType = parseEnumFilter(filters.exposureType(), ExposureType.class, "exposure type");
        String status = parseEnumFilter(filters.status(), AssessmentStatus.class, "assessment status");

        StringBuilder where = new StringBuilder(" WHERE a.industry_id = ? AND a.is_current_version = TRUE");
        List<Object> params = new ArrayList<>();
        params.add(scope.industryId());

        if (!scope.isAdmin() && !scope.isSupervisor()) {
            where.append("""
                     AND EXISTS (
                         SELECT 1 FROM session_mentor_assignments sma
                         WHERE sma.session_id = a.session_id AND sma.mentor_user_id = ? AND sma.is_active = TRUE
                     )
                    """);
            params.add(actorId);
        }
        if (filters.sessionId() != null) {
            if (filters.sessionId() <= 0) throw new ResponseStatusException(BAD_REQUEST, "Invalid session filter.");
            ensureIndustrySessionVisible(scope, actorId, filters.sessionId());
            where.append(" AND a.session_id = ?");
            params.add(filters.sessionId());
        }
        if (filters.opportunityId() != null) {
            if (filters.opportunityId() <= 0) throw new ResponseStatusException(BAD_REQUEST, "Invalid opportunity filter.");
            where.append(" AND a.opportunity_id = ?");
            params.add(filters.opportunityId());
        }
        if (!exposureType.isEmpty()) {
            where.append(" AND opp.exposure_type = ?");
            params.add(exposureType);
        }
        if (!status.isEmpty()) {
            where.append(" AND a.status = ?");
            params.add(status);
        }
        if (!search.isEmpty()) {
            String like = "%" + search + "%";
            where.append("""
                     AND (LOWER(stu_reg.display_name) LIKE ? OR LOWER(stu_u.email_normalized) LIKE ?
                          OR LOWER(COALESCE(sp.roll_number, '')) LIKE ? OR LOWER(b.booking_reference) LIKE ?
                          OR LOWER(opp.title) LIKE ? OR LOWER(col.name) LIKE ?)
                    """);
            params.addAll(List.of(like, like, like, like, like, like));
        }

        String fromClause = """
                FROM assessments a
                JOIN booking_participants bp ON bp.id = a.booking_participant_id
                JOIN bookings b ON b.id = a.booking_id
                JOIN industry_opportunities opp ON opp.id = a.opportunity_id
                JOIN exposure_sessions es ON es.id = a.session_id
                JOIN organizations col ON col.id = a.college_id
                JOIN account_registrations stu_reg ON stu_reg.organization_id = a.college_id AND stu_reg.user_id = a.student_user_id
                JOIN users stu_u ON stu_u.id = a.student_user_id
                LEFT JOIN college_student_profiles sp ON sp.student_user_id = a.student_user_id AND sp.college_id = a.college_id
                LEFT JOIN college_departments d ON d.id = COALESCE(sp.department_id, b.department_id) AND d.college_id = a.college_id
                JOIN users eval_u ON eval_u.id = a.evaluator_user_id
                LEFT JOIN account_registrations eval_reg ON eval_reg.organization_id = a.industry_id AND eval_reg.user_id = a.evaluator_user_id
                """;

        long total = jdbc.sql("SELECT COUNT(*) " + fromClause + where)
                .params(params.toArray()).query(Long.class).single();

        List<Object> pageParams = new ArrayList<>(params);
        pageParams.add(size);
        pageParams.add((long) page * size);
        List<IndustryAssessmentItem> items = jdbc.sql("""
                SELECT a.id, a.version, a.booking_participant_id, a.booking_id, b.booking_reference,
                       a.opportunity_id, opp.title AS opportunity_title, opp.exposure_type,
                       a.session_id, es.title AS session_title,
                       a.college_id, col.name AS college_name, d.name AS department_name,
                       a.student_user_id, stu_reg.display_name AS student_name, stu_u.email_normalized AS student_email,
                       sp.roll_number, COALESCE(eval_reg.display_name, eval_u.email_normalized) AS evaluator_name,
                       a.status, a.results_published, a.total_score, a.max_total_score,
                       a.overall_score, a.overall_percentage, a.grade,
                       DATE_FORMAT(a.submitted_at, '%Y-%m-%dT%H:%i:%sZ') AS submitted_at,
                       DATE_FORMAT(a.finalized_at, '%Y-%m-%dT%H:%i:%sZ') AS finalized_at,
                       DATE_FORMAT(a.updated_at, '%Y-%m-%dT%H:%i:%sZ') AS updated_at
                """ + fromClause + where + " ORDER BY a.updated_at DESC, a.id DESC LIMIT ? OFFSET ?")
                .params(pageParams.toArray()).query(AssessmentService::industryItemRow).list();
        return new AssessmentPage<>(items, total, page, size);
    }

    @Override
    public IndustryAssessmentDetail getIndustryAssessment(long actorId, long assessmentId) {
        IndustryScope scope = requireIndustryScope(actorId);
        IndustryAssessmentDetail base = loadIndustryDetailRow(scope.industryId(), assessmentId);
        if (!scope.isAdmin() && !scope.isSupervisor()) {
            ensureMentorAssigned(actorId, base.sessionId());
        }
        return enrichIndustryDetail(base);
    }

    @Override
    public SessionAssessmentSummary getIndustrySessionSummary(long actorId, long sessionId) {
        IndustryScope scope = requireIndustryScope(actorId);
        ensureIndustrySessionVisible(scope, actorId, sessionId);
        return computeSessionSummary(sessionId, scope.industryId(), null, null);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public MentorAssignmentView assignSessionMentor(long actorId, long sessionId, long mentorUserId) {
        IndustryScope scope = requireIndustryScope(actorId);
        if (!scope.isAdmin() && !scope.isSupervisor()) {
            throw new ResponseStatusException(FORBIDDEN, "Only industry administrators or supervisors may assign mentors.");
        }
        SessionRef session = lockIndustrySession(scope.industryId(), sessionId);
        boolean activeMentor = jdbc.sql("""
                SELECT COUNT(*) FROM industry_staff s
                JOIN users u ON u.id = s.user_id AND u.status = 'ACTIVE' AND u.email_verified_at IS NOT NULL
                JOIN account_registrations a ON a.organization_id = s.industry_id AND a.user_id = s.user_id AND a.verified_at IS NOT NULL
                JOIN user_roles ur ON ur.user_id = s.user_id
                JOIN roles r ON r.id = ur.role_id AND r.code = 'INDUSTRY_MENTOR'
                WHERE s.industry_id = ? AND s.user_id = ? AND s.role_code = 'INDUSTRY_MENTOR' AND s.is_active = TRUE
                """).params(scope.industryId(), mentorUserId).query(Long.class).single() > 0;
        if (!activeMentor) {
            throw new ResponseStatusException(NOT_FOUND, "Active industry mentor not found in this organization.");
        }

        jdbc.sql("""
                INSERT INTO session_mentor_assignments
                    (industry_id, opportunity_id, session_id, mentor_user_id, assigned_by, is_active)
                VALUES (?, ?, ?, ?, ?, TRUE)
                ON DUPLICATE KEY UPDATE is_active = TRUE, assigned_by = VALUES(assigned_by)
                """).params(scope.industryId(), session.opportunityId(), sessionId, mentorUserId, actorId).update();

        auditIndustry(scope.industryId(), actorId, "ASSESSMENT_MENTOR_ASSIGNED", "EXPOSURE_SESSION", sessionId,
                "mentorUserId=" + mentorUserId);
        return listSessionMentors(actorId, sessionId).stream()
                .filter(m -> m.mentorUserId() == mentorUserId).findFirst().orElseThrow();
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void removeSessionMentor(long actorId, long sessionId, long mentorUserId) {
        IndustryScope scope = requireIndustryScope(actorId);
        if (!scope.isAdmin() && !scope.isSupervisor()) {
            throw new ResponseStatusException(FORBIDDEN, "Only industry administrators or supervisors may manage mentors.");
        }
        lockIndustrySession(scope.industryId(), sessionId);
        int updated = jdbc.sql("""
                UPDATE session_mentor_assignments
                SET is_active = FALSE, assigned_by = ?
                WHERE industry_id = ? AND session_id = ? AND mentor_user_id = ? AND is_active = TRUE
                """).params(actorId, scope.industryId(), sessionId, mentorUserId).update();
        if (updated == 0) {
            throw new ResponseStatusException(NOT_FOUND, "Active mentor assignment not found for this session.");
        }
        auditIndustry(scope.industryId(), actorId, "ASSESSMENT_MENTOR_REMOVED", "EXPOSURE_SESSION", sessionId,
                "mentorUserId=" + mentorUserId);
    }

    @Override
    public List<MentorAssignmentView> listSessionMentors(long actorId, long sessionId) {
        IndustryScope scope = requireIndustryScope(actorId);
        ensureIndustrySessionVisible(scope, actorId, sessionId);
        return jdbc.sql("""
                SELECT sma.id, sma.session_id, sma.opportunity_id, sma.mentor_user_id,
                       COALESCE(reg.display_name, u.email_normalized) AS mentor_name,
                       u.email_normalized AS mentor_email, sma.is_active,
                       DATE_FORMAT(sma.updated_at, '%Y-%m-%dT%H:%i:%sZ') AS assigned_at
                FROM session_mentor_assignments sma
                JOIN users u ON u.id = sma.mentor_user_id
                LEFT JOIN account_registrations reg ON reg.organization_id = sma.industry_id AND reg.user_id = sma.mentor_user_id
                WHERE sma.session_id = ? AND sma.industry_id = ? AND sma.is_active = TRUE
                ORDER BY mentor_name ASC, sma.id ASC
                """).params(sessionId, scope.industryId()).query((r, n) -> new MentorAssignmentView(
                r.getLong("id"), r.getLong("session_id"), r.getLong("opportunity_id"),
                r.getLong("mentor_user_id"), r.getString("mentor_name"), r.getString("mentor_email"),
                r.getBoolean("is_active"), r.getString("assigned_at"))).list();
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public IndustryAssessmentDetail createAssessment(
            long actorId,
            long bookingParticipantId,
            List<CriterionInput> criterionScores,
            List<SkillRatingInput> skillRatings,
            String mentorFeedback,
            String improvementRecommendations,
            String internalNotes) {
        IndustryScope scope = requireIndustryScope(actorId);
        ParticipantState participant = loadParticipantInIndustry(scope.industryId(), bookingParticipantId);
        if (!scope.isAdmin() && !scope.isSupervisor()) {
            ensureMentorAssigned(actorId, participant.sessionId());
        }

        // Canonical lock hierarchy: bookings -> booking_participants -> exposure_sessions -> attendance_windows -> attendance_records -> assessments
        BookingLock booking = lockBooking(participant.bookingId());
        boolean participantActive = lockParticipantActive(bookingParticipantId);
        SessionRef session = lockIndustrySession(scope.industryId(), participant.sessionId());
        if (!scope.isAdmin() && !scope.isSupervisor()) {
            ensureMentorAssigned(actorId, participant.sessionId());
        }
        AttendanceWindowStatus windowStatus = lockAttendanceWindowStatus(participant.sessionId());
        AttendanceStatus attendanceStatus = lockAttendanceStatus(bookingParticipantId);

        if (!participantActive) {
            throw new ResponseStatusException(CONFLICT, "Participant is no longer active on this booking.");
        }

        String ineligibility = checkIneligibility(
                booking.pricingType(), booking.status(), booking.paymentStatus(), session.state(),
                attendanceStatus, windowStatus, false);
        if (ineligibility != null) {
            throw new ResponseStatusException(CONFLICT, ineligibility);
        }

        boolean alreadyExists = jdbc.sql("""
                SELECT COUNT(*) FROM assessments
                WHERE booking_participant_id = ? AND is_current_version = TRUE
                """).param(bookingParticipantId).query(Long.class).single() > 0;
        if (alreadyExists) {
            throw new ResponseStatusException(CONFLICT, "An assessment already exists for this participant.");
        }

        ValidatedEvaluation eval = validateEvaluationInputs(
                criterionScores, skillRatings, mentorFeedback, improvementRecommendations, internalNotes, false);

        long assessmentId;
        try {
            jdbc.sql("""
                    INSERT INTO assessments
                        (booking_participant_id, booking_id, opportunity_id, session_id, industry_id, college_id,
                         student_user_id, evaluator_user_id, version, is_current_version, status, results_published,
                         total_score, max_total_score, overall_score, overall_percentage, grade,
                         mentor_feedback, improvement_recommendations, internal_notes)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, 1, TRUE, 'DRAFT', FALSE, ?, ?, ?, ?, ?, ?, ?, ?)
                    """).params(
                    bookingParticipantId, participant.bookingId(), participant.opportunityId(),
                    participant.sessionId(), scope.industryId(), participant.collegeId(),
                    participant.studentUserId(), actorId,
                    eval.totalScore(), MAX_TOTAL_SCORE, eval.overallScore(), eval.overallPercentage(), eval.grade(),
                    eval.mentorFeedback(), eval.improvementRecommendations(), eval.internalNotes()).update();
            assessmentId = lastInsertedId();
        } catch (DuplicateKeyException duplicate) {
            throw new ResponseStatusException(CONFLICT, "An assessment already exists for this participant.");
        }

        replaceCriterionScores(assessmentId, eval.criteria());
        replaceSkillRatings(assessmentId, eval.skills());
        recordAudit(assessmentId, bookingParticipantId, participant.sessionId(), participant.studentUserId(),
                actorId, "CREATED", null, AssessmentStatus.DRAFT, "Draft assessment v1 created.");

        return enrichIndustryDetail(loadIndustryDetailRow(scope.industryId(), assessmentId));
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public IndustryAssessmentDetail updateDraftAssessment(
            long actorId,
            long assessmentId,
            List<CriterionInput> criterionScores,
            List<SkillRatingInput> skillRatings,
            String mentorFeedback,
            String improvementRecommendations,
            String internalNotes) {
        IndustryScope scope = requireIndustryScope(actorId);
        AssessmentLock target = lookupAssessmentInIndustry(scope.industryId(), assessmentId);
        if (!scope.isAdmin() && !scope.isSupervisor()) {
            ensureMentorAssigned(actorId, target.sessionId());
        }

        BookingLock booking = lockBooking(target.bookingId());
        boolean participantActive = lockParticipantActive(target.bookingParticipantId());
        SessionRef session = lockIndustrySession(scope.industryId(), target.sessionId());
        if (!scope.isAdmin() && !scope.isSupervisor()) {
            ensureMentorAssigned(actorId, target.sessionId());
        }
        AttendanceWindowStatus windowStatus = lockAttendanceWindowStatus(target.sessionId());
        AttendanceStatus attendanceStatus = lockAttendanceStatus(target.bookingParticipantId());
        AssessmentLock locked = lockAssessment(assessmentId);

        if (!participantActive) {
            throw new ResponseStatusException(CONFLICT, "Participant is no longer active on this booking.");
        }
        if (!locked.currentVersion()) {
            throw new ResponseStatusException(CONFLICT, "Historical assessment versions cannot be edited.");
        }
        if (locked.status() != AssessmentStatus.DRAFT) {
            throw new ResponseStatusException(CONFLICT, "Only DRAFT assessments can be edited.");
        }
        String ineligibility = checkIneligibility(
                booking.pricingType(), booking.status(), booking.paymentStatus(), session.state(),
                attendanceStatus, windowStatus, false);
        if (ineligibility != null) {
            throw new ResponseStatusException(CONFLICT, ineligibility);
        }

        ValidatedEvaluation eval = validateEvaluationInputs(
                criterionScores, skillRatings, mentorFeedback, improvementRecommendations, internalNotes, false);

        jdbc.sql("""
                UPDATE assessments
                SET evaluator_user_id = ?, total_score = ?, overall_score = ?, overall_percentage = ?, grade = ?,
                    mentor_feedback = ?, improvement_recommendations = ?, internal_notes = ?
                WHERE id = ?
                """).params(
                actorId, eval.totalScore(), eval.overallScore(), eval.overallPercentage(), eval.grade(),
                eval.mentorFeedback(), eval.improvementRecommendations(), eval.internalNotes(), assessmentId).update();

        replaceCriterionScores(assessmentId, eval.criteria());
        replaceSkillRatings(assessmentId, eval.skills());
        recordAudit(assessmentId, locked.bookingParticipantId(), locked.sessionId(), locked.studentUserId(),
                actorId, "DRAFT_UPDATED", AssessmentStatus.DRAFT, AssessmentStatus.DRAFT,
                "Draft evaluation updated.");

        return enrichIndustryDetail(loadIndustryDetailRow(scope.industryId(), assessmentId));
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public IndustryAssessmentDetail submitAssessment(long actorId, long assessmentId) {
        IndustryScope scope = requireIndustryScope(actorId);
        AssessmentLock target = lookupAssessmentInIndustry(scope.industryId(), assessmentId);
        if (!scope.isAdmin() && !scope.isSupervisor()) {
            ensureMentorAssigned(actorId, target.sessionId());
        }

        BookingLock booking = lockBooking(target.bookingId());
        boolean participantActive = lockParticipantActive(target.bookingParticipantId());
        SessionRef session = lockIndustrySession(scope.industryId(), target.sessionId());
        if (!scope.isAdmin() && !scope.isSupervisor()) {
            ensureMentorAssigned(actorId, target.sessionId());
        }
        AttendanceWindowStatus windowStatus = lockAttendanceWindowStatus(target.sessionId());
        AttendanceStatus attendanceStatus = lockAttendanceStatus(target.bookingParticipantId());
        AssessmentLock locked = lockAssessment(assessmentId);

        if (!participantActive) {
            throw new ResponseStatusException(CONFLICT, "Participant is no longer active on this booking.");
        }
        if (!locked.currentVersion() || locked.status() != AssessmentStatus.DRAFT) {
            throw new ResponseStatusException(CONFLICT, "Only current DRAFT assessments can be submitted for college review.");
        }
        String ineligibility = checkIneligibility(
                booking.pricingType(), booking.status(), booking.paymentStatus(), session.state(),
                attendanceStatus, windowStatus, false);
        if (ineligibility != null) {
            throw new ResponseStatusException(CONFLICT, ineligibility);
        }

        List<CriterionScoreView> criteria = loadCriterionScores(assessmentId);
        List<SkillRatingView> skills = loadSkillRatings(assessmentId);
        if (criteria.size() < CRITERIA_COUNT) {
            throw new ResponseStatusException(BAD_REQUEST,
                    "All " + CRITERIA_COUNT + " assessment criteria must be scored (1 to 5) before submission.");
        }
        if (skills.isEmpty()) {
            throw new ResponseStatusException(BAD_REQUEST, "At least one verified skill rating (1 to 5) is required before submission.");
        }
        if (locked.mentorFeedback() == null || locked.mentorFeedback().length() < 10) {
            throw new ResponseStatusException(BAD_REQUEST,
                    "Written mentor feedback (at least 10 characters) is required before submission.");
        }

        jdbc.sql("""
                UPDATE assessments
                SET status = 'SUBMITTED', submitted_by = ?, submitted_at = UTC_TIMESTAMP(6)
                WHERE id = ? AND status = 'DRAFT'
                """).params(actorId, assessmentId).update();

        recordAudit(assessmentId, locked.bookingParticipantId(), locked.sessionId(), locked.studentUserId(),
                actorId, "SUBMITTED", AssessmentStatus.DRAFT, AssessmentStatus.SUBMITTED,
                "Submitted assessment v" + locked.version() + " for college review.");
        auditIndustry(scope.industryId(), actorId, "ASSESSMENT_SUBMITTED", "ASSESSMENT", assessmentId,
                "v" + locked.version());
        List<Long> collegeReviewers = jdbc.sql("""
                SELECT DISTINCT u.id
                FROM assessments a
                JOIN bookings b ON b.id = a.booking_id
                LEFT JOIN college_student_profiles sp ON sp.student_user_id = a.student_user_id AND sp.college_id = a.college_id
                JOIN account_registrations reg ON reg.organization_id = a.college_id AND reg.verified_at IS NOT NULL
                JOIN users u ON u.id = reg.user_id AND u.status = 'ACTIVE' AND u.email_verified_at IS NOT NULL
                JOIN user_roles ur ON ur.user_id = u.id
                JOIN roles r ON r.id = ur.role_id
                LEFT JOIN college_faculty_coordinators fc
                    ON fc.user_id = u.id AND fc.college_id = a.college_id AND fc.is_active = TRUE
                WHERE a.id = ?
                  AND (r.code = 'COLLEGE_ADMIN'
                       OR (r.code = 'FACULTY_COORDINATOR'
                           AND COALESCE(sp.department_id, b.department_id) IS NOT NULL
                           AND fc.department_id = COALESCE(sp.department_id, b.department_id)))
                """).param(assessmentId).query(Long.class).list();
        notifications.emitToUsers(collegeReviewers, "ass-sub-" + assessmentId, NotificationType.ASSESSMENT_RESULT,
                "Assessment awaiting college review",
                "Industry submitted assessment v" + locked.version() + " for review.",
                "/college/assessments", "Review Assessments");

        return enrichIndustryDetail(loadIndustryDetailRow(scope.industryId(), assessmentId));
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public IndustryAssessmentDetail reviseReturnedAssessment(long actorId, long assessmentId) {
        IndustryScope scope = requireIndustryScope(actorId);
        AssessmentLock target = lookupAssessmentInIndustry(scope.industryId(), assessmentId);
        if (!scope.isAdmin() && !scope.isSupervisor()) {
            ensureMentorAssigned(actorId, target.sessionId());
        }

        BookingLock booking = lockBooking(target.bookingId());
        boolean participantActive = lockParticipantActive(target.bookingParticipantId());
        SessionRef session = lockIndustrySession(scope.industryId(), target.sessionId());
        if (!scope.isAdmin() && !scope.isSupervisor()) {
            ensureMentorAssigned(actorId, target.sessionId());
        }
        AttendanceWindowStatus windowStatus = lockAttendanceWindowStatus(target.sessionId());
        AttendanceStatus attendanceStatus = lockAttendanceStatus(target.bookingParticipantId());
        AssessmentLock locked = lockAssessment(assessmentId);

        if (!participantActive) {
            throw new ResponseStatusException(CONFLICT, "Participant is no longer active on this booking.");
        }
        if (!locked.currentVersion() || locked.status() != AssessmentStatus.RETURNED) {
            throw new ResponseStatusException(CONFLICT, "Only current RETURNED assessments can generate a new revision draft.");
        }
        String ineligibility = checkIneligibility(
                booking.pricingType(), booking.status(), booking.paymentStatus(), session.state(),
                attendanceStatus, windowStatus, false);
        if (ineligibility != null) {
            throw new ResponseStatusException(CONFLICT, ineligibility);
        }

        jdbc.sql("UPDATE assessments SET is_current_version = FALSE WHERE id = ? AND is_current_version = TRUE")
                .param(assessmentId).update();

        int nextVersion = locked.version() + 1;
        long newId;
        try {
            jdbc.sql("""
                    INSERT INTO assessments
                        (booking_participant_id, booking_id, opportunity_id, session_id, industry_id, college_id,
                         student_user_id, evaluator_user_id, version, is_current_version, previous_version_id,
                         status, results_published, total_score, max_total_score, overall_score, overall_percentage,
                         grade, mentor_feedback, improvement_recommendations, internal_notes)
                    SELECT booking_participant_id, booking_id, opportunity_id, session_id, industry_id, college_id,
                           student_user_id, ?, ?, TRUE, id,
                           'DRAFT', FALSE, total_score, max_total_score, overall_score, overall_percentage,
                           grade, mentor_feedback, improvement_recommendations, internal_notes
                    FROM assessments WHERE id = ?
                    """).params(actorId, nextVersion, assessmentId).update();
            newId = lastInsertedId();
        } catch (DuplicateKeyException duplicate) {
            throw new ResponseStatusException(CONFLICT, "A newer assessment revision already exists for this participant.");
        }

        jdbc.sql("""
                INSERT INTO assessment_criterion_scores (assessment_id, criterion_code, criterion_label, score, max_score, comment)
                SELECT ?, criterion_code, criterion_label, score, max_score, comment
                FROM assessment_criterion_scores WHERE assessment_id = ?
                """).params(newId, assessmentId).update();

        jdbc.sql("""
                INSERT INTO assessment_skill_ratings (assessment_id, skill_id, skill_name, rating, comment)
                SELECT ?, skill_id, skill_name, rating, comment
                FROM assessment_skill_ratings WHERE assessment_id = ?
                """).params(newId, assessmentId).update();

        recordAudit(newId, locked.bookingParticipantId(), locked.sessionId(), locked.studentUserId(),
                actorId, "REVISION_CREATED", AssessmentStatus.RETURNED, AssessmentStatus.DRAFT,
                "Created revision v" + nextVersion + " from returned assessment #" + assessmentId + ".");

        return enrichIndustryDetail(loadIndustryDetailRow(scope.industryId(), newId));
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public IndustryAssessmentDetail publishAssessment(long actorId, long assessmentId, String reason) {
        IndustryScope scope = requireIndustryScope(actorId);
        if (!scope.isAdmin()) {
            throw new ResponseStatusException(FORBIDDEN, "Only industry administrators may publish assessments.");
        }
        String cleanedReason = clean(reason);
        if (cleanedReason != null && cleanedReason.length() > 500) {
            throw new ResponseStatusException(BAD_REQUEST, "Publication note must be 500 characters or fewer.");
        }
        AssessmentLock target = lookupAssessmentInIndustry(scope.industryId(), assessmentId);

        BookingLock booking = lockBooking(target.bookingId());
        boolean participantActive = lockParticipantActive(target.bookingParticipantId());
        SessionRef session = lockIndustrySession(scope.industryId(), target.sessionId());
        AttendanceWindowStatus windowStatus = lockAttendanceWindowStatus(target.sessionId());
        AttendanceStatus attendanceStatus = lockAttendanceStatus(target.bookingParticipantId());
        AssessmentLock locked = lockAssessment(assessmentId);

        if (!participantActive) {
            throw new ResponseStatusException(CONFLICT, "Participant is no longer active on this booking.");
        }
        if (!locked.currentVersion()) {
            throw new ResponseStatusException(CONFLICT, "Historical assessment versions cannot be published.");
        }
        if (locked.status() == AssessmentStatus.PUBLISHED) {
            throw new ResponseStatusException(CONFLICT, "Assessment has already been published and locked.");
        }
        if (locked.status() != AssessmentStatus.APPROVED) {
            throw new ResponseStatusException(CONFLICT,
                    "Industry assessments require college APPROVED review before publication.");
        }
        String ineligibility = checkIneligibility(
                booking.pricingType(), booking.status(), booking.paymentStatus(), session.state(),
                attendanceStatus, windowStatus, true);
        if (ineligibility != null) {
            throw new ResponseStatusException(CONFLICT, ineligibility);
        }

        jdbc.sql("""
                UPDATE assessments
                SET status = 'PUBLISHED', results_published = TRUE, finalized_by = ?, finalized_at = UTC_TIMESTAMP(6)
                WHERE id = ? AND status = 'APPROVED'
                """).params(actorId, assessmentId).update();

        String details = cleanedReason != null
                ? cleanedReason
                : "Verified assessment published following college approval and finalized attendance.";
        recordAudit(assessmentId, locked.bookingParticipantId(), locked.sessionId(), locked.studentUserId(),
                actorId, "PUBLISHED", AssessmentStatus.APPROVED, AssessmentStatus.PUBLISHED, details);
        auditIndustry(scope.industryId(), actorId, "ASSESSMENT_PUBLISHED", "ASSESSMENT", assessmentId, details);
        notifications.emit(locked.studentUserId(), "ass-pub-" + assessmentId, NotificationType.ASSESSMENT_RESULT,
                "Assessment results published",
                "Your verified exposure assessment results (v" + locked.version() + ") are now available.",
                "/student/assessments", "View Assessment");

        return enrichIndustryDetail(loadIndustryDetailRow(scope.industryId(), assessmentId));
    }

    // -------------------------------------------------------------------------
    // College Endpoints
    // -------------------------------------------------------------------------

    @Override
    public CollegeAssessmentResponse listCollegeAssessments(long actorId, AssessmentFilters filters) {
        CollegeScope scope = requireCollegeScope(actorId);
        return queryCollegeAssessments(scope, null, filters);
    }

    @Override
    public CollegeAssessmentRecord getCollegeAssessment(long actorId, long assessmentId) {
        CollegeScope scope = requireCollegeScope(actorId);
        CollegeAssessmentRecord row = queryCollegeAssessmentSingle(scope, assessmentId);
        return enrichCollegeRecord(row);
    }

    @Override
    public CollegeAssessmentResponse listCollegeBookingAssessments(long actorId, long bookingId, AssessmentFilters filters) {
        CollegeScope scope = requireCollegeScope(actorId);
        StringBuilder bookingSql = new StringBuilder("SELECT COUNT(*) FROM bookings WHERE id = ? AND college_id = ?");
        List<Object> params = new ArrayList<>();
        params.add(bookingId);
        params.add(scope.collegeId());
        if (scope.departmentId() != null) {
            bookingSql.append("""
                     AND EXISTS (
                         SELECT 1 FROM booking_participants bp
                         LEFT JOIN college_student_profiles sp
                             ON sp.student_user_id = bp.student_user_id AND sp.college_id = bookings.college_id
                         WHERE bp.booking_id = bookings.id AND bp.is_active = TRUE
                           AND COALESCE(sp.department_id, bookings.department_id) = ?
                     )
                    """);
            params.add(scope.departmentId());
        }
        boolean exists = jdbc.sql(bookingSql.toString()).params(params.toArray()).query(Long.class).single() > 0;
        if (!exists) {
            throw new ResponseStatusException(NOT_FOUND, "Booking not found in this college.");
        }
        return queryCollegeAssessments(scope, bookingId, filters);
    }

    @Override
    public SessionAssessmentSummary getCollegeSessionSummary(long actorId, long sessionId) {
        CollegeScope scope = requireCollegeScope(actorId);
        StringBuilder existsSql = new StringBuilder("""
                SELECT COUNT(*) FROM bookings b
                JOIN booking_participants bp ON bp.booking_id = b.id AND bp.is_active = TRUE
                LEFT JOIN college_student_profiles sp ON sp.student_user_id = bp.student_user_id AND sp.college_id = b.college_id
                WHERE b.session_id = ? AND b.college_id = ?
                """);
        List<Object> params = new ArrayList<>();
        params.add(sessionId);
        params.add(scope.collegeId());
        if (scope.departmentId() != null) {
            existsSql.append(" AND COALESCE(sp.department_id, b.department_id) = ?");
            params.add(scope.departmentId());
        }
        if (jdbc.sql(existsSql.toString()).params(params.toArray()).query(Long.class).single() == 0) {
            throw new ResponseStatusException(NOT_FOUND, "Session assessments not found for this college.");
        }
        return computeSessionSummary(sessionId, null, scope.collegeId(), scope.departmentId());
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CollegeAssessmentRecord reviewAssessment(
            long actorId, long assessmentId, AssessmentReviewDecision decision, String rationale) {
        CollegeScope scope = requireCollegeScope(actorId);
        if (decision == null) {
            throw new ResponseStatusException(BAD_REQUEST, "Review decision (APPROVED, RETURNED, or REJECTED) is required.");
        }
        String cleanedRationale = requiredLengthText(
                rationale, 5, 1000, "College review rationale must be between 5 and 1000 characters.");

        AssessmentScopeRow scoped = jdbc.sql("""
                SELECT a.id, a.booking_id, a.session_id, a.booking_participant_id,
                       COALESCE(sp.department_id, b.department_id) AS department_id
                FROM assessments a
                JOIN bookings b ON b.id = a.booking_id
                JOIN booking_participants bp ON bp.id = a.booking_participant_id
                LEFT JOIN college_student_profiles sp ON sp.student_user_id = a.student_user_id AND sp.college_id = a.college_id
                WHERE a.id = ? AND a.college_id = ? AND a.status <> 'DRAFT'
                """).params(assessmentId, scope.collegeId())
                .query((r, n) -> new AssessmentScopeRow(
                        r.getLong("id"), r.getLong("booking_id"), r.getLong("session_id"),
                        r.getLong("booking_participant_id"), r.getObject("department_id", Long.class)))
                .optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Submitted assessment not found in this college."));

        if (scope.departmentId() != null && !scope.departmentId().equals(scoped.departmentId())) {
            throw new ResponseStatusException(NOT_FOUND, "Submitted assessment not found in this department.");
        }

        // Canonical lock order: bookings -> exposure_sessions -> assessments
        lockBooking(scoped.bookingId());
        lockSessionState(scoped.sessionId());
        AssessmentLock locked = lockAssessment(assessmentId);

        if (!locked.currentVersion()) {
            throw new ResponseStatusException(CONFLICT, "Historical assessment versions cannot be reviewed.");
        }
        if (locked.status() != AssessmentStatus.SUBMITTED && locked.status() != AssessmentStatus.COLLEGE_REVIEW) {
            throw new ResponseStatusException(CONFLICT,
                    "Only SUBMITTED or COLLEGE_REVIEW assessments can be reviewed.");
        }

        AssessmentStatus nextStatus = switch (decision) {
            case APPROVED -> AssessmentStatus.APPROVED;
            case RETURNED -> AssessmentStatus.RETURNED;
            case REJECTED -> AssessmentStatus.REJECTED;
        };

        try {
            jdbc.sql("""
                    INSERT INTO assessment_reviews (assessment_id, college_id, reviewer_user_id, decision, rationale)
                    VALUES (?, ?, ?, ?, ?)
                    """).params(assessmentId, scope.collegeId(), actorId, decision.name(), cleanedRationale).update();
        } catch (DuplicateKeyException duplicate) {
            throw new ResponseStatusException(CONFLICT, "A college review has already been recorded for this assessment.");
        }

        jdbc.sql("UPDATE assessments SET status = ? WHERE id = ?")
                .params(nextStatus.name(), assessmentId).update();

        recordAudit(assessmentId, locked.bookingParticipantId(), locked.sessionId(), locked.studentUserId(),
                actorId, "COLLEGE_" + decision.name(), locked.status(), nextStatus, cleanedRationale);
        jdbc.sql("""
                INSERT INTO college_audit_events (college_id, actor_id, action, target_type, target_id, details)
                VALUES (?, ?, ?, 'ASSESSMENT', ?, ?)
                """).params(scope.collegeId(), actorId, "ASSESSMENT_" + decision.name(), assessmentId, cleanedRationale).update();
        List<Long> industryRecipients = jdbc.sql("""
                SELECT DISTINCT u.id
                FROM assessments a
                JOIN account_registrations reg ON reg.organization_id = a.industry_id AND reg.verified_at IS NOT NULL
                JOIN users u ON u.id = reg.user_id AND u.status = 'ACTIVE' AND u.email_verified_at IS NOT NULL
                JOIN user_roles ur ON ur.user_id = u.id
                JOIN roles r ON r.id = ur.role_id
                WHERE a.id = ? AND (r.code = 'INDUSTRY_ADMIN' OR u.id = a.evaluator_user_id)
                """).param(assessmentId).query(Long.class).list();
        notifications.emitToUsers(industryRecipients, "ass-rev-" + assessmentId + "-" + decision.name(),
                NotificationType.ASSESSMENT_RESULT,
                "College review decision: " + decision.name(),
                "College marked assessment v" + locked.version() + " as " + decision.name() + ".",
                "/industry/assessments", "View Assessments");

        return enrichCollegeRecord(queryCollegeAssessmentSingle(scope, assessmentId));
    }

    // -------------------------------------------------------------------------
    // Student Endpoints (Finalized / PUBLISHED Only)
    // -------------------------------------------------------------------------

    @Override
    public AssessmentPage<StudentAssessmentResult> listStudentAssessments(long actorId, AssessmentFilters filters) {
        requireStudentScope(actorId);
        int page = clampPage(filters.page());
        int size = clampSize(filters.size(), 10);
        String search = normalizedSearch(filters.search());
        String exposureType = parseEnumFilter(filters.exposureType(), ExposureType.class, "exposure type");

        StringBuilder where = new StringBuilder("""
                 WHERE a.student_user_id = ? AND a.is_current_version = TRUE
                   AND a.status = 'PUBLISHED' AND a.results_published = TRUE
                   AND bp.is_active = TRUE AND b.booking_status IN ('CONFIRMED', 'COMPLETED')
                   AND (b.pricing_type = 'FREE' OR b.payment_status = 'SUCCEEDED')
                """);
        List<Object> params = new ArrayList<>();
        params.add(actorId);

        if (!exposureType.isEmpty()) {
            where.append(" AND opp.exposure_type = ?");
            params.add(exposureType);
        }
        if (!search.isEmpty()) {
            String like = "%" + search + "%";
            where.append("""
                     AND (LOWER(opp.title) LIKE ? OR LOWER(es.title) LIKE ? OR LOWER(ind.name) LIKE ?
                          OR LOWER(b.booking_reference) LIKE ?)
                    """);
            params.addAll(List.of(like, like, like, like));
        }

        String fromClause = """
                FROM assessments a
                JOIN booking_participants bp ON bp.id = a.booking_participant_id
                JOIN bookings b ON b.id = a.booking_id
                JOIN industry_opportunities opp ON opp.id = a.opportunity_id
                JOIN exposure_sessions es ON es.id = a.session_id
                JOIN organizations ind ON ind.id = a.industry_id
                LEFT JOIN attendance_windows aw ON aw.session_id = a.session_id
                LEFT JOIN attendance_records ar ON ar.booking_participant_id = bp.id
                """;

        long total = jdbc.sql("SELECT COUNT(*) " + fromClause + where)
                .params(params.toArray()).query(Long.class).single();

        List<Object> pageParams = new ArrayList<>(params);
        pageParams.add(size);
        pageParams.add((long) page * size);
        List<StudentAssessmentResult> rows = jdbc.sql("""
                SELECT a.id, a.version, a.booking_participant_id, a.booking_id, b.booking_reference,
                       a.opportunity_id, opp.title AS opportunity_title, opp.exposure_type,
                       a.session_id, es.title AS session_title,
                       DATE_FORMAT(es.start_at, '%Y-%m-%dT%H:%i:%sZ') AS session_start_at,
                       DATE_FORMAT(es.end_at, '%Y-%m-%dT%H:%i:%sZ') AS session_end_at,
                       a.industry_id, ind.name AS industry_name,
                       a.status, a.results_published, a.total_score, a.max_total_score,
                       a.overall_score, a.overall_percentage, a.grade,
                       a.mentor_feedback, a.improvement_recommendations,
                       COALESCE(ar.status, 'EXPECTED') AS attendance_status,
                       COALESCE(aw.status, 'NOT_OPENED') AS attendance_window_status,
                       b.pricing_type, b.booking_status, b.payment_status, es.state AS session_state,
                       DATE_FORMAT(a.finalized_at, '%Y-%m-%dT%H:%i:%sZ') AS finalized_at
                """ + fromClause + where + " ORDER BY a.finalized_at DESC, a.id DESC LIMIT ? OFFSET ?")
                .params(pageParams.toArray()).query(AssessmentService::studentAssessmentRow).list();

        List<StudentAssessmentResult> items = rows.stream().map(this::enrichStudentResult).toList();
        return new AssessmentPage<>(items, total, page, size);
    }

    @Override
    public StudentAssessmentResult getStudentAssessment(long actorId, long assessmentId) {
        requireStudentScope(actorId);
        StudentAssessmentResult base = jdbc.sql("""
                SELECT a.id, a.version, a.booking_participant_id, a.booking_id, b.booking_reference,
                       a.opportunity_id, opp.title AS opportunity_title, opp.exposure_type,
                       a.session_id, es.title AS session_title,
                       DATE_FORMAT(es.start_at, '%Y-%m-%dT%H:%i:%sZ') AS session_start_at,
                       DATE_FORMAT(es.end_at, '%Y-%m-%dT%H:%i:%sZ') AS session_end_at,
                       a.industry_id, ind.name AS industry_name,
                       a.status, a.results_published, a.total_score, a.max_total_score,
                       a.overall_score, a.overall_percentage, a.grade,
                       a.mentor_feedback, a.improvement_recommendations,
                       COALESCE(ar.status, 'EXPECTED') AS attendance_status,
                       COALESCE(aw.status, 'NOT_OPENED') AS attendance_window_status,
                       b.pricing_type, b.booking_status, b.payment_status, es.state AS session_state,
                       DATE_FORMAT(a.finalized_at, '%Y-%m-%dT%H:%i:%sZ') AS finalized_at
                FROM assessments a
                JOIN booking_participants bp ON bp.id = a.booking_participant_id
                JOIN bookings b ON b.id = a.booking_id
                JOIN industry_opportunities opp ON opp.id = a.opportunity_id
                JOIN exposure_sessions es ON es.id = a.session_id
                JOIN organizations ind ON ind.id = a.industry_id
                LEFT JOIN attendance_windows aw ON aw.session_id = a.session_id
                LEFT JOIN attendance_records ar ON ar.booking_participant_id = bp.id
                WHERE a.id = ? AND a.student_user_id = ? AND a.is_current_version = TRUE
                  AND a.status = 'PUBLISHED' AND a.results_published = TRUE
                  AND bp.is_active = TRUE AND b.booking_status IN ('CONFIRMED', 'COMPLETED')
                  AND (b.pricing_type = 'FREE' OR b.payment_status = 'SUCCEEDED')
                """).params(assessmentId, actorId).query(AssessmentService::studentAssessmentRow).optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Published assessment not found."));
        return enrichStudentResult(base);
    }

    @Override
    public List<StudentVerifiedSkill> listStudentVerifiedSkills(long actorId) {
        requireStudentScope(actorId);
        return jdbc.sql("""
                SELECT sr.assessment_id, sr.skill_id, s.code AS skill_code, sr.skill_name, s.category,
                       sr.rating, sr.comment, a.opportunity_id, opp.title AS opportunity_title,
                       opp.exposure_type, ind.name AS industry_name,
                       DATE_FORMAT(a.finalized_at, '%Y-%m-%dT%H:%i:%sZ') AS verified_at
                FROM assessment_skill_ratings sr
                JOIN skills s ON s.id = sr.skill_id
                JOIN assessments a ON a.id = sr.assessment_id
                JOIN booking_participants bp ON bp.id = a.booking_participant_id AND bp.is_active = TRUE
                JOIN bookings b ON b.id = a.booking_id AND b.booking_status IN ('CONFIRMED', 'COMPLETED')
                    AND (b.pricing_type = 'FREE' OR b.payment_status = 'SUCCEEDED')
                JOIN industry_opportunities opp ON opp.id = a.opportunity_id
                JOIN organizations ind ON ind.id = a.industry_id
                JOIN attendance_windows aw ON aw.session_id = a.session_id AND aw.status = 'FINALIZED'
                JOIN attendance_records ar ON ar.booking_participant_id = a.booking_participant_id AND ar.status = 'VERIFIED'
                WHERE a.student_user_id = ? AND a.is_current_version = TRUE
                  AND a.status = 'PUBLISHED' AND a.results_published = TRUE
                ORDER BY a.finalized_at DESC, sr.rating DESC, sr.skill_name ASC
                """).param(actorId).query((r, n) -> new StudentVerifiedSkill(
                r.getLong("assessment_id"), r.getLong("skill_id"), r.getString("skill_code"),
                r.getString("skill_name"), r.getString("category"), r.getInt("rating"),
                r.getString("comment"), r.getLong("opportunity_id"), r.getString("opportunity_title"),
                ExposureType.valueOf(r.getString("exposure_type")), r.getString("industry_name"),
                r.getString("verified_at"))).list();
    }

    // -------------------------------------------------------------------------
    // Internal Shared Helpers
    // -------------------------------------------------------------------------

    private CollegeAssessmentResponse queryCollegeAssessments(CollegeScope scope, Long bookingId, AssessmentFilters filters) {
        int page = clampPage(filters.page());
        int size = clampSize(filters.size(), 10);
        String search = normalizedSearch(filters.search());
        String exposureType = parseEnumFilter(filters.exposureType(), ExposureType.class, "exposure type");
        String status = parseEnumFilter(filters.status(), AssessmentStatus.class, "assessment status");
        if (AssessmentStatus.DRAFT.name().equals(status)) {
            return new CollegeAssessmentResponse(
                    new CollegeAssessmentSummary(0, 0, 0, 0, 0, 0),
                    new AssessmentPage<>(List.of(), 0, page, size));
        }

        StringBuilder where = new StringBuilder("""
                 WHERE a.college_id = ? AND a.is_current_version = TRUE AND a.status <> 'DRAFT'
                """);
        List<Object> params = new ArrayList<>();
        params.add(scope.collegeId());

        if (scope.departmentId() != null) {
            where.append(" AND COALESCE(sp.department_id, b.department_id) = ?");
            params.add(scope.departmentId());
        } else if (filters.departmentId() != null) {
            if (filters.departmentId() <= 0) throw new ResponseStatusException(BAD_REQUEST, "Invalid department filter.");
            where.append(" AND COALESCE(sp.department_id, b.department_id) = ?");
            params.add(filters.departmentId());
        }
        if (bookingId != null) {
            where.append(" AND a.booking_id = ?");
            params.add(bookingId);
        }
        if (filters.sessionId() != null) {
            if (filters.sessionId() <= 0) throw new ResponseStatusException(BAD_REQUEST, "Invalid session filter.");
            where.append(" AND a.session_id = ?");
            params.add(filters.sessionId());
        }
        if (filters.opportunityId() != null) {
            if (filters.opportunityId() <= 0) throw new ResponseStatusException(BAD_REQUEST, "Invalid opportunity filter.");
            where.append(" AND a.opportunity_id = ?");
            params.add(filters.opportunityId());
        }
        if (!exposureType.isEmpty()) {
            where.append(" AND opp.exposure_type = ?");
            params.add(exposureType);
        }
        if (!status.isEmpty()) {
            where.append(" AND a.status = ?");
            params.add(status);
        }
        if (!search.isEmpty()) {
            String like = "%" + search + "%";
            where.append("""
                     AND (LOWER(stu_reg.display_name) LIKE ? OR LOWER(stu_u.email_normalized) LIKE ?
                          OR LOWER(COALESCE(sp.roll_number, '')) LIKE ? OR LOWER(opp.title) LIKE ?
                          OR LOWER(ind.name) LIKE ? OR LOWER(b.booking_reference) LIKE ?)
                    """);
            params.addAll(List.of(like, like, like, like, like, like));
        }

        String fromClause = """
                FROM assessments a
                JOIN booking_participants bp ON bp.id = a.booking_participant_id
                JOIN bookings b ON b.id = a.booking_id
                JOIN industry_opportunities opp ON opp.id = a.opportunity_id
                JOIN exposure_sessions es ON es.id = a.session_id
                JOIN organizations ind ON ind.id = a.industry_id
                JOIN account_registrations stu_reg ON stu_reg.organization_id = a.college_id AND stu_reg.user_id = a.student_user_id
                JOIN users stu_u ON stu_u.id = a.student_user_id
                LEFT JOIN college_student_profiles sp ON sp.student_user_id = a.student_user_id AND sp.college_id = a.college_id
                LEFT JOIN college_departments d ON d.id = COALESCE(sp.department_id, b.department_id) AND d.college_id = a.college_id
                JOIN users eval_u ON eval_u.id = a.evaluator_user_id
                LEFT JOIN account_registrations eval_reg ON eval_reg.organization_id = a.industry_id AND eval_reg.user_id = a.evaluator_user_id
                """;

        CollegeAssessmentSummary summary = jdbc.sql("""
                SELECT COUNT(*) AS total,
                       COALESCE(SUM(CASE WHEN a.status IN ('SUBMITTED', 'COLLEGE_REVIEW') THEN 1 ELSE 0 END), 0) AS awaiting_review,
                       COALESCE(SUM(CASE WHEN a.status = 'APPROVED' THEN 1 ELSE 0 END), 0) AS approved,
                       COALESCE(SUM(CASE WHEN a.status = 'RETURNED' THEN 1 ELSE 0 END), 0) AS returned,
                       COALESCE(SUM(CASE WHEN a.status = 'REJECTED' THEN 1 ELSE 0 END), 0) AS rejected,
                       COALESCE(SUM(CASE WHEN a.status = 'PUBLISHED' THEN 1 ELSE 0 END), 0) AS published
                """ + fromClause + where).params(params.toArray())
                .query((r, n) -> new CollegeAssessmentSummary(
                        r.getLong("total"), r.getLong("awaiting_review"), r.getLong("approved"),
                        r.getLong("returned"), r.getLong("rejected"), r.getLong("published")))
                .single();

        List<Object> pageParams = new ArrayList<>(params);
        pageParams.add(size);
        pageParams.add((long) page * size);
        List<CollegeAssessmentRecord> baseRows = jdbc.sql(COLLEGE_RECORD_SELECT + fromClause + where
                        + " ORDER BY a.updated_at DESC, a.id DESC LIMIT ? OFFSET ?")
                .params(pageParams.toArray()).query(AssessmentService::collegeRecordRow).list();
        List<CollegeAssessmentRecord> items = baseRows.stream().map(this::enrichCollegeRecord).toList();
        return new CollegeAssessmentResponse(summary, new AssessmentPage<>(items, summary.totalAssessments(), page, size));
    }

    private CollegeAssessmentRecord queryCollegeAssessmentSingle(CollegeScope scope, long assessmentId) {
        StringBuilder sql = new StringBuilder(COLLEGE_RECORD_SELECT + """
                FROM assessments a
                JOIN booking_participants bp ON bp.id = a.booking_participant_id
                JOIN bookings b ON b.id = a.booking_id
                JOIN industry_opportunities opp ON opp.id = a.opportunity_id
                JOIN exposure_sessions es ON es.id = a.session_id
                JOIN organizations ind ON ind.id = a.industry_id
                JOIN account_registrations stu_reg ON stu_reg.organization_id = a.college_id AND stu_reg.user_id = a.student_user_id
                JOIN users stu_u ON stu_u.id = a.student_user_id
                LEFT JOIN college_student_profiles sp ON sp.student_user_id = a.student_user_id AND sp.college_id = a.college_id
                LEFT JOIN college_departments d ON d.id = COALESCE(sp.department_id, b.department_id) AND d.college_id = a.college_id
                JOIN users eval_u ON eval_u.id = a.evaluator_user_id
                LEFT JOIN account_registrations eval_reg ON eval_reg.organization_id = a.industry_id AND eval_reg.user_id = a.evaluator_user_id
                WHERE a.id = ? AND a.college_id = ? AND a.status <> 'DRAFT'
                """);
        List<Object> params = new ArrayList<>();
        params.add(assessmentId);
        params.add(scope.collegeId());
        if (scope.departmentId() != null) {
            sql.append(" AND COALESCE(sp.department_id, b.department_id) = ?");
            params.add(scope.departmentId());
        }
        return jdbc.sql(sql.toString()).params(params.toArray())
                .query(AssessmentService::collegeRecordRow).optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Assessment not found in this college."));
    }

    private SessionAssessmentSummary computeSessionSummary(
            long sessionId, Long industryId, Long collegeId, Long departmentId) {
        StringBuilder eligWhere = new StringBuilder("""
                 WHERE bp.session_id = ? AND bp.is_active = TRUE
                   AND b.booking_status IN ('CONFIRMED', 'COMPLETED')
                   AND (b.pricing_type = 'FREE' OR b.payment_status = 'SUCCEEDED')
                   AND COALESCE(ar.status, 'EXPECTED') = 'VERIFIED'
                """);
        List<Object> eligParams = new ArrayList<>();
        eligParams.add(sessionId);
        if (industryId != null) {
            eligWhere.append(" AND b.industry_id = ?");
            eligParams.add(industryId);
        }
        if (collegeId != null) {
            eligWhere.append(" AND b.college_id = ?");
            eligParams.add(collegeId);
        }
        if (departmentId != null) {
            eligWhere.append(" AND COALESCE(sp.department_id, b.department_id) = ?");
            eligParams.add(departmentId);
        }
        long eligibleCount = jdbc.sql("""
                SELECT COUNT(*)
                FROM booking_participants bp
                JOIN bookings b ON b.id = bp.booking_id
                LEFT JOIN college_student_profiles sp ON sp.student_user_id = bp.student_user_id AND sp.college_id = b.college_id
                LEFT JOIN attendance_records ar ON ar.booking_participant_id = bp.id
                """ + eligWhere).params(eligParams.toArray()).query(Long.class).single();

        StringBuilder assessWhere = new StringBuilder(" WHERE a.session_id = ? AND a.is_current_version = TRUE");
        List<Object> assessParams = new ArrayList<>();
        assessParams.add(sessionId);
        if (industryId != null) {
            assessWhere.append(" AND a.industry_id = ?");
            assessParams.add(industryId);
        }
        if (collegeId != null) {
            assessWhere.append(" AND a.college_id = ? AND a.status <> 'DRAFT'");
            assessParams.add(collegeId);
        }
        if (departmentId != null) {
            assessWhere.append(" AND COALESCE(sp.department_id, b.department_id) = ?");
            assessParams.add(departmentId);
        }

        return jdbc.sql("""
                SELECT COALESCE(SUM(CASE WHEN a.status = 'DRAFT' THEN 1 ELSE 0 END), 0) AS drafted,
                       COALESCE(SUM(CASE WHEN a.status = 'SUBMITTED' THEN 1 ELSE 0 END), 0) AS submitted,
                       COALESCE(SUM(CASE WHEN a.status = 'COLLEGE_REVIEW' THEN 1 ELSE 0 END), 0) AS college_review,
                       COALESCE(SUM(CASE WHEN a.status = 'APPROVED' THEN 1 ELSE 0 END), 0) AS approved,
                       COALESCE(SUM(CASE WHEN a.status = 'RETURNED' THEN 1 ELSE 0 END), 0) AS returned,
                       COALESCE(SUM(CASE WHEN a.status = 'REJECTED' THEN 1 ELSE 0 END), 0) AS rejected,
                       COALESCE(SUM(CASE WHEN a.status = 'PUBLISHED' THEN 1 ELSE 0 END), 0) AS published,
                       ROUND(AVG(CASE WHEN a.status = 'PUBLISHED' THEN a.overall_score ELSE NULL END), 2) AS avg_published
                FROM assessments a
                JOIN bookings b ON b.id = a.booking_id
                JOIN booking_participants bp ON bp.id = a.booking_participant_id
                LEFT JOIN college_student_profiles sp ON sp.student_user_id = a.student_user_id AND sp.college_id = a.college_id
                """ + assessWhere).params(assessParams.toArray()).query((r, n) -> new SessionAssessmentSummary(
                sessionId, eligibleCount, r.getLong("drafted"), r.getLong("submitted"),
                r.getLong("college_review"), r.getLong("approved"), r.getLong("returned"),
                r.getLong("rejected"), r.getLong("published"), r.getBigDecimal("avg_published"))).single();
    }

    private IndustryAssessmentDetail loadIndustryDetailRow(long industryId, long assessmentId) {
        return jdbc.sql("""
                SELECT a.id, a.version, a.is_current_version, a.previous_version_id,
                       a.booking_participant_id, a.booking_id, b.booking_reference,
                       a.opportunity_id, opp.title AS opportunity_title, opp.exposure_type,
                       a.session_id, es.title AS session_title,
                       a.industry_id, ind.name AS industry_name,
                       a.college_id, col.name AS college_name, COALESCE(sp.department_id, b.department_id) AS department_id, d.name AS department_name,
                       a.student_user_id, stu_reg.display_name AS student_name, stu_u.email_normalized AS student_email,
                       sp.roll_number, a.evaluator_user_id,
                       COALESCE(eval_reg.display_name, eval_u.email_normalized) AS evaluator_name,
                       a.status, a.results_published, a.total_score, a.max_total_score,
                       a.overall_score, a.overall_percentage, a.grade,
                       a.mentor_feedback, a.improvement_recommendations, a.internal_notes,
                       COALESCE(ar.status, 'EXPECTED') AS attendance_status,
                       COALESCE(aw.status, 'NOT_OPENED') AS attendance_window_status,
                       DATE_FORMAT(a.submitted_at, '%Y-%m-%dT%H:%i:%sZ') AS submitted_at,
                       DATE_FORMAT(a.finalized_at, '%Y-%m-%dT%H:%i:%sZ') AS finalized_at,
                       DATE_FORMAT(a.created_at, '%Y-%m-%dT%H:%i:%sZ') AS created_at,
                       DATE_FORMAT(a.updated_at, '%Y-%m-%dT%H:%i:%sZ') AS updated_at
                FROM assessments a
                JOIN booking_participants bp ON bp.id = a.booking_participant_id
                JOIN bookings b ON b.id = a.booking_id
                JOIN industry_opportunities opp ON opp.id = a.opportunity_id
                JOIN exposure_sessions es ON es.id = a.session_id
                JOIN organizations ind ON ind.id = a.industry_id
                JOIN organizations col ON col.id = a.college_id
                JOIN account_registrations stu_reg ON stu_reg.organization_id = a.college_id AND stu_reg.user_id = a.student_user_id
                JOIN users stu_u ON stu_u.id = a.student_user_id
                LEFT JOIN college_student_profiles sp ON sp.student_user_id = a.student_user_id AND sp.college_id = a.college_id
                LEFT JOIN college_departments d ON d.id = COALESCE(sp.department_id, b.department_id) AND d.college_id = a.college_id
                JOIN users eval_u ON eval_u.id = a.evaluator_user_id
                LEFT JOIN account_registrations eval_reg ON eval_reg.organization_id = a.industry_id AND eval_reg.user_id = a.evaluator_user_id
                LEFT JOIN attendance_windows aw ON aw.session_id = a.session_id
                LEFT JOIN attendance_records ar ON ar.booking_participant_id = a.booking_participant_id
                WHERE a.id = ? AND a.industry_id = ?
                """).params(assessmentId, industryId).query(AssessmentService::industryDetailRow).optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Assessment not found in this industry."));
    }

    private IndustryAssessmentDetail enrichIndustryDetail(IndustryAssessmentDetail base) {
        return new IndustryAssessmentDetail(
                base.id(), base.version(), base.currentVersion(), base.previousVersionId(),
                base.bookingParticipantId(), base.bookingId(), base.bookingReference(),
                base.opportunityId(), base.opportunityTitle(), base.exposureType(),
                base.sessionId(), base.sessionTitle(), base.industryId(), base.industryName(),
                base.collegeId(), base.collegeName(), base.departmentId(), base.departmentName(),
                base.studentUserId(), base.studentName(), base.studentEmail(), base.rollNumber(),
                base.evaluatorUserId(), base.evaluatorName(), base.status(), base.resultsPublished(),
                base.totalScore(), base.maxTotalScore(), base.overallScore(), base.overallPercentage(), base.grade(),
                base.mentorFeedback(), base.improvementRecommendations(), base.internalNotes(),
                base.attendanceStatus(), base.attendanceWindowStatus(),
                base.submittedAt(), base.finalizedAt(), base.createdAt(), base.updatedAt(),
                loadCriterionScores(base.id()), loadSkillRatings(base.id()),
                loadCollegeReview(base.id()), loadAuditHistory(base.id()));
    }

    private CollegeAssessmentRecord enrichCollegeRecord(CollegeAssessmentRecord base) {
        return new CollegeAssessmentRecord(
                base.id(), base.version(), base.bookingParticipantId(), base.bookingId(), base.bookingReference(),
                base.opportunityId(), base.opportunityTitle(), base.exposureType(),
                base.sessionId(), base.sessionTitle(), base.industryId(), base.industryName(),
                base.departmentId(), base.departmentName(),
                base.studentUserId(), base.studentName(), base.studentEmail(), base.rollNumber(),
                base.evaluatorName(), base.status(), base.resultsPublished(),
                base.totalScore(), base.maxTotalScore(), base.overallScore(), base.overallPercentage(), base.grade(),
                base.mentorFeedback(), base.improvementRecommendations(),
                base.submittedAt(), base.finalizedAt(),
                loadCriterionScores(base.id()), loadSkillRatings(base.id()), loadCollegeReview(base.id()));
    }

    private StudentAssessmentResult enrichStudentResult(StudentAssessmentResult base) {
        return new StudentAssessmentResult(
                base.id(), base.version(), base.bookingParticipantId(), base.bookingId(), base.bookingReference(),
                base.opportunityId(), base.opportunityTitle(), base.exposureType(),
                base.sessionId(), base.sessionTitle(), base.sessionStartAt(), base.sessionEndAt(),
                base.industryId(), base.industryName(), base.evaluatorName(),
                base.status(), base.resultsPublished(),
                base.totalScore(), base.maxTotalScore(), base.overallScore(), base.overallPercentage(), base.grade(),
                base.mentorFeedback(), base.improvementRecommendations(),
                base.attendanceStatus(), base.attendanceWindowStatus(), base.eligibleForCredentialEvidence(),
                base.finalizedAt(), loadCriterionScores(base.id()), loadSkillRatings(base.id()));
    }

    private ValidatedEvaluation validateEvaluationInputs(
            List<CriterionInput> criterionScores,
            List<SkillRatingInput> skillRatings,
            String mentorFeedback,
            String improvementRecommendations,
            String internalNotes,
            boolean strictForSubmit) {
        List<CriterionInput> rawCriteria = criterionScores == null ? List.of() : criterionScores;
        Map<AssessmentCriterionCode, CriterionInput> dedupCriteria = new EnumMap<>(AssessmentCriterionCode.class);
        for (CriterionInput item : rawCriteria) {
            if (item == null || item.criterionCode() == null || item.score() == null) {
                throw new ResponseStatusException(BAD_REQUEST, "Each criterion entry requires criterionCode and score.");
            }
            if (item.score() < 1 || item.score() > 5) {
                throw new ResponseStatusException(BAD_REQUEST,
                        "Criterion score for " + item.criterionCode().label() + " must be between 1 and 5.");
            }
            if (item.comment() != null && item.comment().strip().length() > 500) {
                throw new ResponseStatusException(BAD_REQUEST, "Criterion comment must be 500 characters or fewer.");
            }
            if (dedupCriteria.put(item.criterionCode(), new CriterionInput(
                    item.criterionCode(), item.score(), clean(item.comment()))) != null) {
                throw new ResponseStatusException(BAD_REQUEST,
                        "Duplicate criterion score submitted: " + item.criterionCode().name());
            }
        }
        if (strictForSubmit && dedupCriteria.size() < CRITERIA_COUNT) {
            throw new ResponseStatusException(BAD_REQUEST, "All " + CRITERIA_COUNT + " criteria must be scored.");
        }

        List<SkillRatingInput> rawSkills = skillRatings == null ? List.of() : skillRatings;
        if (rawSkills.size() > 15) {
            throw new ResponseStatusException(BAD_REQUEST, "At most 15 skill ratings may be recorded per assessment.");
        }
        Set<String> seenSkillCodes = new HashSet<>();
        List<NormalizedSkillInput> cleanedSkills = new ArrayList<>();
        for (SkillRatingInput s : rawSkills) {
            if (s == null || s.rating() == null || s.rating() < 1 || s.rating() > 5) {
                throw new ResponseStatusException(BAD_REQUEST, "Each skill rating must be an integer between 1 and 5.");
            }
            String skillName = requiredLengthText(
                    s.skillName(), 2, 100, "Skill name must be between 2 and 100 characters.");
            String category = clean(s.category());
            if (category != null && category.length() > 64) {
                throw new ResponseStatusException(BAD_REQUEST, "Skill category must be 64 characters or fewer.");
            }
            String comment = clean(s.comment());
            if (comment != null && comment.length() > 500) {
                throw new ResponseStatusException(BAD_REQUEST, "Skill comment must be 500 characters or fewer.");
            }
            String code = slugSkillCode(clean(s.skillCode()) != null ? s.skillCode() : skillName);
            if (!seenSkillCodes.add(code)) {
                throw new ResponseStatusException(BAD_REQUEST, "Duplicate skill rating submitted: " + skillName);
            }
            cleanedSkills.add(new NormalizedSkillInput(code, skillName, category, s.rating(), comment));
        }

        String cleanedFeedback = clean(mentorFeedback);
        if (cleanedFeedback != null && (cleanedFeedback.length() < 5 || cleanedFeedback.length() > 1500)) {
            throw new ResponseStatusException(BAD_REQUEST, "Mentor feedback must be between 5 and 1500 characters.");
        }
        String cleanedRecommendations = clean(improvementRecommendations);
        if (cleanedRecommendations != null && cleanedRecommendations.length() > 1000) {
            throw new ResponseStatusException(BAD_REQUEST, "Improvement recommendations must be 1000 characters or fewer.");
        }
        String cleanedInternalNotes = clean(internalNotes);
        if (cleanedInternalNotes != null && cleanedInternalNotes.length() > 1000) {
            throw new ResponseStatusException(BAD_REQUEST, "Internal notes must be 1000 characters or fewer.");
        }

        Integer totalScore = null;
        BigDecimal overallScore = null;
        BigDecimal overallPercentage = null;
        String grade = null;
        if (dedupCriteria.size() == CRITERIA_COUNT) {
            int sum = dedupCriteria.values().stream().mapToInt(CriterionInput::score).sum();
            totalScore = sum;
            overallScore = BigDecimal.valueOf(sum).divide(BigDecimal.valueOf(CRITERIA_COUNT), 2, RoundingMode.HALF_UP);
            overallPercentage = BigDecimal.valueOf(sum * 100L)
                    .divide(BigDecimal.valueOf(MAX_TOTAL_SCORE), 2, RoundingMode.HALF_UP);
            grade = deriveGrade(overallScore);
        }

        return new ValidatedEvaluation(
                List.copyOf(dedupCriteria.values()), cleanedSkills,
                totalScore, overallScore, overallPercentage, grade,
                cleanedFeedback, cleanedRecommendations, cleanedInternalNotes);
    }

    private void replaceCriterionScores(long assessmentId, List<CriterionInput> criteria) {
        jdbc.sql("DELETE FROM assessment_criterion_scores WHERE assessment_id = ?").param(assessmentId).update();
        for (CriterionInput item : criteria) {
            jdbc.sql("""
                    INSERT INTO assessment_criterion_scores
                        (assessment_id, criterion_code, criterion_label, score, max_score, comment)
                    VALUES (?, ?, ?, ?, 5, ?)
                    """).params(assessmentId, item.criterionCode().name(), item.criterionCode().label(),
                    item.score(), item.comment()).update();
        }
    }

    private void replaceSkillRatings(long assessmentId, List<NormalizedSkillInput> skills) {
        jdbc.sql("DELETE FROM assessment_skill_ratings WHERE assessment_id = ?").param(assessmentId).update();
        for (NormalizedSkillInput item : skills) {
            long skillId = resolveOrCreateSkill(item.code(), item.name(), item.category());
            jdbc.sql("""
                    INSERT INTO assessment_skill_ratings (assessment_id, skill_id, skill_name, rating, comment)
                    VALUES (?, ?, ?, ?, ?)
                    """).params(assessmentId, skillId, item.name(), item.rating(), item.comment()).update();
        }
    }

    private long resolveOrCreateSkill(String code, String name, String category) {
        Optional<Long> existing = jdbc.sql("SELECT id FROM skills WHERE code = ?")
                .param(code).query(Long.class).optional();
        if (existing.isPresent()) {
            return existing.get();
        }
        try {
            jdbc.sql("INSERT INTO skills (code, name, category) VALUES (?, ?, ?)")
                    .params(code, name, category).update();
            return lastInsertedId();
        } catch (DuplicateKeyException race) {
            return jdbc.sql("SELECT id FROM skills WHERE code = ?").param(code).query(Long.class).single();
        }
    }

    private List<CriterionScoreView> loadCriterionScores(long assessmentId) {
        return jdbc.sql("""
                SELECT criterion_code, criterion_label, score, max_score, comment
                FROM assessment_criterion_scores
                WHERE assessment_id = ?
                ORDER BY id ASC
                """).param(assessmentId).query((r, n) -> new CriterionScoreView(
                AssessmentCriterionCode.valueOf(r.getString("criterion_code")),
                r.getString("criterion_label"), r.getInt("score"), r.getInt("max_score"), r.getString("comment"))).list();
    }

    private List<SkillRatingView> loadSkillRatings(long assessmentId) {
        return jdbc.sql("""
                SELECT sr.id, sr.skill_id, s.code AS skill_code, sr.skill_name, s.category, sr.rating, sr.comment
                FROM assessment_skill_ratings sr
                JOIN skills s ON s.id = sr.skill_id
                WHERE sr.assessment_id = ?
                ORDER BY sr.id ASC
                """).param(assessmentId).query((r, n) -> new SkillRatingView(
                r.getLong("id"), r.getLong("skill_id"), r.getString("skill_code"),
                r.getString("skill_name"), r.getString("category"), r.getInt("rating"), r.getString("comment"))).list();
    }

    private CollegeReviewView loadCollegeReview(long assessmentId) {
        return jdbc.sql("""
                SELECT r.id, r.decision, r.rationale,
                       COALESCE(reg.display_name, u.email_normalized) AS reviewer_name,
                       DATE_FORMAT(r.reviewed_at, '%Y-%m-%dT%H:%i:%sZ') AS reviewed_at
                FROM assessment_reviews r
                JOIN users u ON u.id = r.reviewer_user_id
                LEFT JOIN account_registrations reg ON reg.organization_id = r.college_id AND reg.user_id = r.reviewer_user_id
                WHERE r.assessment_id = ?
                """).param(assessmentId).query((r, n) -> new CollegeReviewView(
                r.getLong("id"), AssessmentReviewDecision.valueOf(r.getString("decision")),
                r.getString("rationale"), r.getString("reviewer_name"), r.getString("reviewed_at"))).optional().orElse(null);
    }

    private List<AssessmentAuditView> loadAuditHistory(long assessmentId) {
        return jdbc.sql("""
                SELECT e.id, e.event_type, e.previous_status, e.new_status,
                       COALESCE((SELECT reg.display_name FROM account_registrations reg WHERE reg.user_id = e.actor_id LIMIT 1), u.email_normalized) AS actor_name,
                       e.details, DATE_FORMAT(e.occurred_at, '%Y-%m-%dT%H:%i:%sZ') AS occurred_at
                FROM assessment_audit_events e
                JOIN users u ON u.id = e.actor_id
                WHERE e.assessment_id = ?
                ORDER BY e.id ASC
                """).param(assessmentId).query((r, n) -> {
            String prev = r.getString("previous_status");
            return new AssessmentAuditView(
                    r.getLong("id"), r.getString("event_type"),
                    prev == null ? null : AssessmentStatus.valueOf(prev),
                    AssessmentStatus.valueOf(r.getString("new_status")),
                    r.getString("actor_name"), r.getString("details"), r.getString("occurred_at"));
        }).list();
    }

    private void recordAudit(
            long assessmentId, long participantId, long sessionId, long studentUserId,
            long actorId, String eventType, AssessmentStatus previous, AssessmentStatus next, String details) {
        jdbc.sql("""
                INSERT INTO assessment_audit_events
                    (assessment_id, booking_participant_id, session_id, student_user_id, actor_id,
                     event_type, previous_status, new_status, details)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """).params(
                assessmentId, participantId, sessionId, studentUserId, actorId,
                eventType, previous == null ? null : previous.name(), next.name(), clean(details)).update();
    }

    private void auditIndustry(long industryId, long actorId, String action, String targetType, long targetId, String details) {
        jdbc.sql("""
                INSERT INTO industry_audit_events (industry_id, actor_id, action, target_type, target_id, details)
                VALUES (?, ?, ?, ?, ?, ?)
                """).params(industryId, actorId, action, targetType, targetId, clean(details)).update();
    }

    private ParticipantState loadParticipantInIndustry(long industryId, long bookingParticipantId) {
        return jdbc.sql("""
                SELECT bp.id AS participant_id, bp.booking_id, b.opportunity_id, b.session_id,
                       b.college_id, bp.student_user_id
                FROM booking_participants bp
                JOIN bookings b ON b.id = bp.booking_id
                WHERE bp.id = ? AND b.industry_id = ? AND bp.is_active = TRUE
                """).params(bookingParticipantId, industryId)
                .query((r, n) -> new ParticipantState(
                        r.getLong("participant_id"), r.getLong("booking_id"),
                        r.getLong("opportunity_id"), r.getLong("session_id"),
                        r.getLong("college_id"), r.getLong("student_user_id")))
                .optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Booking participant not found in this industry."));
    }

    private void ensureIndustrySessionVisible(IndustryScope scope, long actorId, long sessionId) {
        boolean exists = jdbc.sql("SELECT COUNT(*) FROM exposure_sessions WHERE id = ? AND industry_id = ?")
                .params(sessionId, scope.industryId()).query(Long.class).single() > 0;
        if (!exists) {
            throw new ResponseStatusException(NOT_FOUND, "Exposure session not found in this industry.");
        }
        if (!scope.isAdmin() && !scope.isSupervisor()) {
            ensureMentorAssigned(actorId, sessionId);
        }
    }

    private void ensureMentorAssigned(long mentorUserId, long sessionId) {
        boolean assigned = jdbc.sql("""
                SELECT COUNT(*) FROM session_mentor_assignments
                WHERE session_id = ? AND mentor_user_id = ? AND is_active = TRUE
                """).params(sessionId, mentorUserId).query(Long.class).single() > 0;
        if (!assigned) {
            throw new ResponseStatusException(FORBIDDEN,
                    "You are not assigned as an evaluator mentor for this exposure session.");
        }
    }

    private AssessmentLock lookupAssessmentInIndustry(long industryId, long assessmentId) {
        return jdbc.sql("""
                SELECT id, booking_participant_id, booking_id, session_id, student_user_id,
                       version, is_current_version, status, mentor_feedback
                FROM assessments
                WHERE id = ? AND industry_id = ?
                """).params(assessmentId, industryId).query(AssessmentService::assessmentLockRow).optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Assessment not found in this industry."));
    }

    private AssessmentLock lockAssessment(long assessmentId) {
        return jdbc.sql("""
                SELECT id, booking_participant_id, booking_id, session_id, student_user_id,
                       version, is_current_version, status, mentor_feedback
                FROM assessments
                WHERE id = ? FOR UPDATE
                """).param(assessmentId).query(AssessmentService::assessmentLockRow).single();
    }

    private BookingLock lockBooking(long bookingId) {
        return jdbc.sql("SELECT id, pricing_type, booking_status, payment_status FROM bookings WHERE id = ? FOR UPDATE")
                .param(bookingId).query((r, n) -> new BookingLock(
                        r.getLong("id"), PricingType.valueOf(r.getString("pricing_type")),
                        BookingStatus.valueOf(r.getString("booking_status")),
                        PaymentStatus.valueOf(r.getString("payment_status")))).single();
    }

    private boolean lockParticipantActive(long bookingParticipantId) {
        return jdbc.sql("SELECT is_active FROM booking_participants WHERE id = ? FOR UPDATE")
                .param(bookingParticipantId).query(Boolean.class).single();
    }

    private SessionRef lockIndustrySession(long industryId, long sessionId) {
        return jdbc.sql("SELECT id, opportunity_id, state FROM exposure_sessions WHERE id = ? AND industry_id = ? FOR UPDATE")
                .params(sessionId, industryId)
                .query((r, n) -> new SessionRef(r.getLong("id"), r.getLong("opportunity_id"), r.getString("state")))
                .optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Exposure session not found in this industry."));
    }

    private String lockSessionState(long sessionId) {
        return jdbc.sql("SELECT state FROM exposure_sessions WHERE id = ? FOR UPDATE")
                .param(sessionId).query(String.class).single();
    }

    private AttendanceWindowStatus lockAttendanceWindowStatus(long sessionId) {
        return jdbc.sql("SELECT status FROM attendance_windows WHERE session_id = ? FOR UPDATE")
                .param(sessionId).query((r, n) -> AttendanceWindowStatus.valueOf(r.getString("status")))
                .optional().orElse(AttendanceWindowStatus.NOT_OPENED);
    }

    private AttendanceStatus lockAttendanceStatus(long bookingParticipantId) {
        return jdbc.sql("SELECT status FROM attendance_records WHERE booking_participant_id = ? FOR UPDATE")
                .param(bookingParticipantId).query((r, n) -> AttendanceStatus.valueOf(r.getString("status")))
                .optional().orElse(AttendanceStatus.EXPECTED);
    }

    private static String checkIneligibility(
            PricingType pricingType, BookingStatus bookingStatus, PaymentStatus paymentStatus,
            String sessionState, AttendanceStatus attendanceStatus,
            AttendanceWindowStatus windowStatus, boolean requireFinalizedAttendance) {
        if ("CANCELLED".equals(sessionState)) {
            return "Assessments are unavailable for cancelled exposure sessions.";
        }
        if (bookingStatus != BookingStatus.CONFIRMED && bookingStatus != BookingStatus.COMPLETED) {
            return "Booking must be confirmed or completed before creating assessments.";
        }
        if (pricingType == PricingType.PAID && paymentStatus != PaymentStatus.SUCCEEDED) {
            return "Paid booking requires verified payment settlement before assessment eligibility.";
        }
        if (attendanceStatus != AttendanceStatus.VERIFIED) {
            return "Individual VERIFIED attendance is required before assessment (current status: "
                    + attendanceStatus.name() + ").";
        }
        if (requireFinalizedAttendance && windowStatus != AttendanceWindowStatus.FINALIZED) {
            return "Session attendance must be finalized before publishing verified assessment results.";
        }
        return null;
    }

    private long requireStudentScope(long actorId) {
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

    private CollegeScope requireCollegeScope(long actorId) {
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

    private IndustryScope requireIndustryScope(long actorId) {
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

    private long lastInsertedId() {
        return jdbc.sql("SELECT LAST_INSERT_ID()").query(Long.class).single();
    }

    private static String deriveGrade(BigDecimal overall) {
        if (overall.compareTo(new BigDecimal("4.50")) >= 0) return "EXCELLENT";
        if (overall.compareTo(new BigDecimal("3.75")) >= 0) return "PROFICIENT";
        if (overall.compareTo(new BigDecimal("2.75")) >= 0) return "COMPETENT";
        if (overall.compareTo(new BigDecimal("1.75")) >= 0) return "DEVELOPING";
        return "NEEDS_IMPROVEMENT";
    }

    private static String slugSkillCode(String input) {
        String upper = input.strip().toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]+", "_");
        upper = upper.replaceAll("^_+|_+$", "");
        if (upper.isEmpty()) {
            throw new ResponseStatusException(BAD_REQUEST, "Skill name must contain alphanumeric characters.");
        }
        return upper.length() > 64 ? upper.substring(0, 64) : upper;
    }

    private static AssessmentCandidate candidateRow(ResultSet r, int ignored) throws SQLException {
        PricingType pricing = PricingType.valueOf(r.getString("pricing_type"));
        BookingStatus bookingStatus = BookingStatus.valueOf(r.getString("booking_status"));
        PaymentStatus paymentStatus = PaymentStatus.valueOf(r.getString("payment_status"));
        String sessionState = r.getString("session_state");
        AttendanceStatus attStatus = AttendanceStatus.valueOf(r.getString("attendance_status"));
        AttendanceWindowStatus winStatus = AttendanceWindowStatus.valueOf(r.getString("attendance_window_status"));
        String draftInelig = checkIneligibility(pricing, bookingStatus, paymentStatus, sessionState, attStatus, winStatus, false);
        String pubInelig = checkIneligibility(pricing, bookingStatus, paymentStatus, sessionState, attStatus, winStatus, true);
        String statusRaw = r.getString("assessment_status");
        return new AssessmentCandidate(
                r.getLong("participant_id"), r.getLong("booking_id"), r.getString("booking_reference"),
                r.getLong("opportunity_id"), r.getString("opportunity_title"),
                ExposureType.valueOf(r.getString("exposure_type")),
                r.getLong("session_id"), r.getString("session_title"),
                r.getString("session_start_at"), r.getString("session_end_at"),
                r.getLong("college_id"), r.getString("college_name"), r.getString("department_name"),
                r.getLong("student_user_id"), r.getString("student_name"), r.getString("student_email"),
                r.getString("roll_number"), bookingStatus, paymentStatus, attStatus, winStatus,
                draftInelig == null, pubInelig == null, draftInelig != null ? draftInelig : pubInelig,
                r.getObject("assessment_id", Long.class), r.getObject("assessment_version", Integer.class),
                statusRaw == null ? null : AssessmentStatus.valueOf(statusRaw));
    }

    private static IndustryAssessmentItem industryItemRow(ResultSet r, int ignored) throws SQLException {
        return new IndustryAssessmentItem(
                r.getLong("id"), r.getInt("version"), r.getLong("booking_participant_id"),
                r.getLong("booking_id"), r.getString("booking_reference"),
                r.getLong("opportunity_id"), r.getString("opportunity_title"),
                ExposureType.valueOf(r.getString("exposure_type")),
                r.getLong("session_id"), r.getString("session_title"),
                r.getLong("college_id"), r.getString("college_name"), r.getString("department_name"),
                r.getLong("student_user_id"), r.getString("student_name"), r.getString("student_email"),
                r.getString("roll_number"), r.getString("evaluator_name"),
                AssessmentStatus.valueOf(r.getString("status")), r.getBoolean("results_published"),
                r.getObject("total_score", Integer.class), r.getInt("max_total_score"),
                r.getBigDecimal("overall_score"), r.getBigDecimal("overall_percentage"), r.getString("grade"),
                r.getString("submitted_at"), r.getString("finalized_at"), r.getString("updated_at"));
    }

    private static IndustryAssessmentDetail industryDetailRow(ResultSet r, int ignored) throws SQLException {
        return new IndustryAssessmentDetail(
                r.getLong("id"), r.getInt("version"), r.getBoolean("is_current_version"),
                r.getObject("previous_version_id", Long.class),
                r.getLong("booking_participant_id"), r.getLong("booking_id"), r.getString("booking_reference"),
                r.getLong("opportunity_id"), r.getString("opportunity_title"),
                ExposureType.valueOf(r.getString("exposure_type")),
                r.getLong("session_id"), r.getString("session_title"),
                r.getLong("industry_id"), r.getString("industry_name"),
                r.getLong("college_id"), r.getString("college_name"),
                r.getObject("department_id", Long.class), r.getString("department_name"),
                r.getLong("student_user_id"), r.getString("student_name"), r.getString("student_email"),
                r.getString("roll_number"), r.getLong("evaluator_user_id"), r.getString("evaluator_name"),
                AssessmentStatus.valueOf(r.getString("status")), r.getBoolean("results_published"),
                r.getObject("total_score", Integer.class), r.getInt("max_total_score"),
                r.getBigDecimal("overall_score"), r.getBigDecimal("overall_percentage"), r.getString("grade"),
                r.getString("mentor_feedback"), r.getString("improvement_recommendations"), r.getString("internal_notes"),
                AttendanceStatus.valueOf(r.getString("attendance_status")),
                AttendanceWindowStatus.valueOf(r.getString("attendance_window_status")),
                r.getString("submitted_at"), r.getString("finalized_at"),
                r.getString("created_at"), r.getString("updated_at"),
                List.of(), List.of(), null, List.of());
    }

    private static CollegeAssessmentRecord collegeRecordRow(ResultSet r, int ignored) throws SQLException {
        return new CollegeAssessmentRecord(
                r.getLong("id"), r.getInt("version"), r.getLong("booking_participant_id"),
                r.getLong("booking_id"), r.getString("booking_reference"),
                r.getLong("opportunity_id"), r.getString("opportunity_title"),
                ExposureType.valueOf(r.getString("exposure_type")),
                r.getLong("session_id"), r.getString("session_title"),
                r.getLong("industry_id"), r.getString("industry_name"),
                r.getObject("department_id", Long.class), r.getString("department_name"),
                r.getLong("student_user_id"), r.getString("student_name"), r.getString("student_email"),
                r.getString("roll_number"), r.getString("evaluator_name"),
                AssessmentStatus.valueOf(r.getString("status")), r.getBoolean("results_published"),
                r.getObject("total_score", Integer.class), r.getInt("max_total_score"),
                r.getBigDecimal("overall_score"), r.getBigDecimal("overall_percentage"), r.getString("grade"),
                r.getString("mentor_feedback"), r.getString("improvement_recommendations"),
                r.getString("submitted_at"), r.getString("finalized_at"),
                List.of(), List.of(), null);
    }

    private static StudentAssessmentResult studentAssessmentRow(ResultSet r, int ignored) throws SQLException {
        PricingType pricing = PricingType.valueOf(r.getString("pricing_type"));
        BookingStatus bookingStatus = BookingStatus.valueOf(r.getString("booking_status"));
        PaymentStatus paymentStatus = PaymentStatus.valueOf(r.getString("payment_status"));
        String sessionState = r.getString("session_state");
        AttendanceStatus attStatus = AttendanceStatus.valueOf(r.getString("attendance_status"));
        AttendanceWindowStatus winStatus = AttendanceWindowStatus.valueOf(r.getString("attendance_window_status"));
        boolean credentialEligible = checkIneligibility(
                pricing, bookingStatus, paymentStatus, sessionState, attStatus, winStatus, true) == null;
        return new StudentAssessmentResult(
                r.getLong("id"), r.getInt("version"), r.getLong("booking_participant_id"),
                r.getLong("booking_id"), r.getString("booking_reference"),
                r.getLong("opportunity_id"), r.getString("opportunity_title"),
                ExposureType.valueOf(r.getString("exposure_type")),
                r.getLong("session_id"), r.getString("session_title"),
                r.getString("session_start_at"), r.getString("session_end_at"),
                r.getLong("industry_id"), r.getString("industry_name"),
                "Industry Evaluator",
                AssessmentStatus.valueOf(r.getString("status")), r.getBoolean("results_published"),
                r.getObject("total_score", Integer.class), r.getInt("max_total_score"),
                r.getBigDecimal("overall_score"), r.getBigDecimal("overall_percentage"), r.getString("grade"),
                r.getString("mentor_feedback"), r.getString("improvement_recommendations"),
                attStatus, winStatus, credentialEligible, r.getString("finalized_at"),
                List.of(), List.of());
    }

    private static AssessmentLock assessmentLockRow(ResultSet r, int ignored) throws SQLException {
        return new AssessmentLock(
                r.getLong("id"), r.getLong("booking_participant_id"), r.getLong("booking_id"),
                r.getLong("session_id"), r.getLong("student_user_id"),
                r.getInt("version"), r.getBoolean("is_current_version"),
                AssessmentStatus.valueOf(r.getString("status")), r.getString("mentor_feedback"));
    }

    private static <E extends Enum<E>> String parseEnumFilter(String raw, Class<E> enumType, String label) {
        String cleaned = clean(raw);
        if (cleaned == null) return "";
        try {
            return Enum.valueOf(enumType, cleaned.toUpperCase(Locale.ROOT)).name();
        } catch (IllegalArgumentException invalid) {
            throw new ResponseStatusException(BAD_REQUEST, "Unsupported " + label + " filter.");
        }
    }

    private static int clampPage(int page) {
        if (page < 0) throw new ResponseStatusException(BAD_REQUEST, "Page index must not be negative.");
        return page;
    }

    private static int clampSize(int size, int defaultSize) {
        return size <= 0 ? defaultSize : Math.min(size, 100);
    }

    private static String requiredLengthText(String raw, int min, int max, String message) {
        String cleaned = clean(raw);
        if (cleaned == null || cleaned.length() < min || cleaned.length() > max) {
            throw new ResponseStatusException(BAD_REQUEST, message);
        }
        return cleaned;
    }

    private static String clean(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    private static String normalizedSearch(String value) {
        return value == null ? "" : value.strip().toLowerCase(Locale.ROOT);
    }

    private static final String COLLEGE_RECORD_SELECT = """
            SELECT a.id, a.version, a.booking_participant_id, a.booking_id, b.booking_reference,
                   a.opportunity_id, opp.title AS opportunity_title, opp.exposure_type,
                   a.session_id, es.title AS session_title,
                   a.industry_id, ind.name AS industry_name, COALESCE(sp.department_id, b.department_id) AS department_id, d.name AS department_name,
                   a.student_user_id, stu_reg.display_name AS student_name, stu_u.email_normalized AS student_email,
                   sp.roll_number, COALESCE(eval_reg.display_name, eval_u.email_normalized) AS evaluator_name,
                   a.status, a.results_published, a.total_score, a.max_total_score,
                   a.overall_score, a.overall_percentage, a.grade,
                   a.mentor_feedback, a.improvement_recommendations,
                   DATE_FORMAT(a.submitted_at, '%Y-%m-%dT%H:%i:%sZ') AS submitted_at,
                   DATE_FORMAT(a.finalized_at, '%Y-%m-%dT%H:%i:%sZ') AS finalized_at
            """;

    private record IndustryScope(long industryId, boolean isAdmin, boolean isSupervisor, boolean isMentor) {}
    private record IndustryRoleRow(long industryId, String code) {}
    private record CollegeScope(long collegeId, Long departmentId) {}
    private record CollegeRoleRow(long collegeId, String code, Long departmentId) {}
    private record ParticipantState(
            long participantId, long bookingId, long opportunityId, long sessionId,
            long collegeId, long studentUserId) {}
    private record BookingLock(long id, PricingType pricingType, BookingStatus status, PaymentStatus paymentStatus) {}
    private record SessionRef(long id, long opportunityId, String state) {}
    private record AssessmentScopeRow(long id, long bookingId, long sessionId, long participantId, Long departmentId) {}
    private record AssessmentLock(
            long id, long bookingParticipantId, long bookingId, long sessionId, long studentUserId,
            int version, boolean currentVersion, AssessmentStatus status, String mentorFeedback) {}
    private record NormalizedSkillInput(String code, String name, String category, int rating, String comment) {}
    private record ValidatedEvaluation(
            List<CriterionInput> criteria, List<NormalizedSkillInput> skills,
            Integer totalScore, BigDecimal overallScore, BigDecimal overallPercentage, String grade,
            String mentorFeedback, String improvementRecommendations, String internalNotes) {}
}
