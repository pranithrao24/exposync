package com.exposync.assessment;

import com.exposync.assessment.AssessmentModels.*;
import com.exposync.notification.NotificationEventSink;
import com.exposync.notification.NotificationModels.NotificationType;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class AssessmentServiceTests {

    @Test
    @SuppressWarnings("unchecked")
    void enforcesVerifiedAttendanceAndFinalizedWindowAndRejectsInvalidStates() throws Exception {
        var ctx = new MockContext();
        var service = new AssessmentService(ctx.jdbc);

        // Expected / Checked-In / Checked-Out / Absent -> 409 CONFLICT on creation
        for (String attStatus : List.of("EXPECTED", "CHECKED_IN", "CHECKED_OUT", "ABSENT")) {
            ctx.attendanceStatus.set(attStatus);
            assertStatus(HttpStatus.CONFLICT, () -> service.createAssessment(
                    20L, 101L, fullCriteria(4), oneSkill(), "Good performance overall.", null, null));
        }

        // Cancelled booking -> 409 CONFLICT
        ctx.attendanceStatus.set("VERIFIED");
        ctx.bookingStatus.set("CANCELLED");
        assertStatus(HttpStatus.CONFLICT, () -> service.createAssessment(
                20L, 101L, fullCriteria(4), oneSkill(), "Good performance overall.", null, null));

        // Unsettled PAID booking -> 409 CONFLICT
        ctx.bookingStatus.set("CONFIRMED");
        ctx.pricingType.set("PAID");
        ctx.paymentStatus.set("PENDING");
        assertStatus(HttpStatus.CONFLICT, () -> service.createAssessment(
                20L, 101L, fullCriteria(4), oneSkill(), "Good performance overall.", null, null));

        // Publish rejected if attendance window is not FINALIZED even with VERIFIED + APPROVED
        ctx.pricingType.set("FREE");
        ctx.paymentStatus.set("NOT_REQUIRED");
        ctx.windowStatus.set("CLOSED");
        ctx.assessmentStatus.set("APPROVED");
        assertStatus(HttpStatus.CONFLICT, () -> service.publishAssessment(20L, 15L, "Ready"));

        // Publish rejected if college review is not APPROVED (e.g. SUBMITTED or DRAFT)
        ctx.windowStatus.set("FINALIZED");
        ctx.assessmentStatus.set("SUBMITTED");
        assertStatus(HttpStatus.CONFLICT, () -> service.publishAssessment(20L, 15L, "Bypass college attempt"));
    }

    @Test
    void enforcesRolePermissionsMentorAssignmentAndStatusImmutability() throws Exception {
        var ctx = new MockContext();
        var service = new AssessmentService(ctx.jdbc);

        // Unassigned INDUSTRY_MENTOR -> 403 FORBIDDEN on create, update, submit
        ctx.roleCode.set("INDUSTRY_MENTOR");
        ctx.mentorAssigned.set(false);
        assertStatus(HttpStatus.FORBIDDEN, () -> service.createAssessment(
                25L, 101L, fullCriteria(5), oneSkill(), "Valid mentor feedback.", null, null));
        assertStatus(HttpStatus.FORBIDDEN, () -> service.getIndustryAssessment(25L, 15L));

        // INDUSTRY_SUPERVISOR -> 403 FORBIDDEN on publish
        ctx.roleCode.set("INDUSTRY_SUPERVISOR");
        assertStatus(HttpStatus.FORBIDDEN, () -> service.publishAssessment(26L, 15L, "Supervisor publish attempt"));

        // INDUSTRY_MENTOR cannot assign other mentors -> 403 FORBIDDEN
        ctx.roleCode.set("INDUSTRY_MENTOR");
        assertStatus(HttpStatus.FORBIDDEN, () -> service.assignSessionMentor(25L, 9L, 27L));

        // Already PUBLISHED or SUBMITTED assessment rejects draft updates -> 409 CONFLICT
        ctx.roleCode.set("INDUSTRY_ADMIN");
        for (String immutableStatus : List.of("SUBMITTED", "APPROVED", "PUBLISHED")) {
            ctx.assessmentStatus.set(immutableStatus);
            assertStatus(HttpStatus.CONFLICT, () -> service.updateDraftAssessment(
                    20L, 15L, fullCriteria(3), oneSkill(), "Post-submit edit", null, null));
        }
    }

    @Test
    void validatesScoreBoundsRejectsDuplicatesAndComputesServerSideOverallScore() throws Exception {
        var ctx = new MockContext();
        var service = new AssessmentService(ctx.jdbc);
        ctx.attendanceStatus.set("VERIFIED");
        ctx.windowStatus.set("FINALIZED");

        // Score out of bounds (0 or 6) -> 400 BAD_REQUEST
        List<CriterionInput> tooLow = new ArrayList<>(fullCriteria(4));
        tooLow.set(0, new CriterionInput(AssessmentCriterionCode.TECHNICAL_UNDERSTANDING, 0, null));
        assertStatus(HttpStatus.BAD_REQUEST, () -> service.createAssessment(
                20L, 101L, tooLow, oneSkill(), "Feedback text", null, null));

        List<CriterionInput> tooHigh = new ArrayList<>(fullCriteria(4));
        tooHigh.set(0, new CriterionInput(AssessmentCriterionCode.TECHNICAL_UNDERSTANDING, 6, null));
        assertStatus(HttpStatus.BAD_REQUEST, () -> service.createAssessment(
                20L, 101L, tooHigh, oneSkill(), "Feedback text", null, null));

        // Duplicate criterion code -> 400 BAD_REQUEST
        List<CriterionInput> dupCrit = List.of(
                new CriterionInput(AssessmentCriterionCode.TECHNICAL_UNDERSTANDING, 4, null),
                new CriterionInput(AssessmentCriterionCode.TECHNICAL_UNDERSTANDING, 5, null));
        assertStatus(HttpStatus.BAD_REQUEST, () -> service.createAssessment(
                20L, 101L, dupCrit, oneSkill(), "Feedback text", null, null));

        // Invalid skill rating (6) -> 400 BAD_REQUEST
        assertStatus(HttpStatus.BAD_REQUEST, () -> service.createAssessment(
                20L, 101L, fullCriteria(4),
                List.of(new SkillRatingInput(null, "CNC Milling", "Technical", 6, null)),
                "Feedback text", null, null));

        // Duplicate assessment for same participant -> 409 CONFLICT
        ctx.assessmentCount.set(1L);
        assertStatus(HttpStatus.CONFLICT, () -> service.createAssessment(
                20L, 101L, fullCriteria(4), oneSkill(), "Feedback text", null, null));

        // Valid creation calculates total=27, overall=4.50 (EXCELLENT), percentage=90.00 server-side
        ctx.assessmentCount.set(0L);
        List<CriterionInput> scores = List.of(
                new CriterionInput(AssessmentCriterionCode.TECHNICAL_UNDERSTANDING, 5, null),
                new CriterionInput(AssessmentCriterionCode.PRACTICAL_PERFORMANCE, 5, null),
                new CriterionInput(AssessmentCriterionCode.PROFESSIONAL_BEHAVIOUR, 4, null),
                new CriterionInput(AssessmentCriterionCode.COMMUNICATION, 4, null),
                new CriterionInput(AssessmentCriterionCode.SAFETY_AWARENESS, 5, null),
                new CriterionInput(AssessmentCriterionCode.PARTICIPATION_ENGAGEMENT, 4, null));
        service.createAssessment(20L, 101L, scores, oneSkill(), "Consistent plant safety and output.", null, "Private");
        assertThat(ctx.insertedAssessmentParams.get()).contains(27, 30, new BigDecimal("4.50"), new BigDecimal("90.00"), "EXCELLENT");
    }

    @Test
    void enforcesIncompleteSubmissionAndCollegeReviewRules() throws Exception {
        var ctx = new MockContext();
        var service = new AssessmentService(ctx.jdbc);
        ctx.attendanceStatus.set("VERIFIED");

        // Submit fails when fewer than 6 criteria are recorded -> 400 BAD_REQUEST
        ctx.assessmentStatus.set("DRAFT");
        ctx.criterionRowsCount.set(3);
        assertStatus(HttpStatus.BAD_REQUEST, () -> service.submitAssessment(20L, 15L));

        // College review rejected on DRAFT / unpublished or non-SUBMITTED status -> 409 CONFLICT
        ctx.roleCode.set("COLLEGE_ADMIN");
        ctx.assessmentStatus.set("APPROVED");
        assertStatus(HttpStatus.CONFLICT, () -> service.reviewAssessment(
                30L, 15L, AssessmentReviewDecision.APPROVED, "Double review attempt"));

        // Faculty coordinator outside student's department -> 404 NOT_FOUND
        ctx.roleCode.set("FACULTY_COORDINATOR");
        ctx.coordinatorDepartmentId.set(99L);
        assertStatus(HttpStatus.NOT_FOUND, () -> service.reviewAssessment(
                31L, 15L, AssessmentReviewDecision.APPROVED, "Cross department attempt"));

        // Deactivated booking participant rejected even with VERIFIED attendance -> 409 CONFLICT
        ctx.roleCode.set("INDUSTRY_ADMIN");
        ctx.participantActive.set(false);
        assertStatus(HttpStatus.CONFLICT, () -> service.createAssessment(
                20L, 101L, fullCriteria(4), oneSkill(), "Feedback text", null, null));
        ctx.assessmentStatus.set("APPROVED");
        assertStatus(HttpStatus.CONFLICT, () -> service.publishAssessment(20L, 15L, "Publish inactive participant"));
    }

    @Test
    void enforcesRoundingAndGradeClassificationBoundaries() throws Exception {
        record GradeCase(int[] scores, int total, String overall, String pct, String grade) {}
        List<GradeCase> cases = List.of(
                new GradeCase(new int[]{5, 5, 4, 4, 5, 4}, 27, "4.50", "90.00", "EXCELLENT"),
                new GradeCase(new int[]{5, 5, 4, 4, 4, 4}, 26, "4.33", "86.67", "PROFICIENT"),
                new GradeCase(new int[]{4, 4, 4, 4, 4, 3}, 23, "3.83", "76.67", "PROFICIENT"),
                new GradeCase(new int[]{4, 4, 4, 4, 3, 3}, 22, "3.67", "73.33", "COMPETENT"),
                new GradeCase(new int[]{3, 3, 3, 3, 3, 2}, 17, "2.83", "56.67", "COMPETENT"),
                new GradeCase(new int[]{3, 3, 3, 3, 2, 2}, 16, "2.67", "53.33", "DEVELOPING"),
                new GradeCase(new int[]{2, 2, 2, 2, 2, 1}, 11, "1.83", "36.67", "DEVELOPING"),
                new GradeCase(new int[]{2, 2, 2, 2, 1, 1}, 10, "1.67", "33.33", "NEEDS_IMPROVEMENT"));

        var ctx = new MockContext();
        var service = new AssessmentService(ctx.jdbc);
        for (GradeCase c : cases) {
            ctx.insertedAssessmentParams.set(null);
            List<CriterionInput> inputs = new ArrayList<>();
            AssessmentCriterionCode[] codes = AssessmentCriterionCode.values();
            for (int i = 0; i < codes.length; i++) {
                inputs.add(new CriterionInput(codes[i], c.scores[i], null));
            }
            service.createAssessment(20L, 101L, inputs, oneSkill(), "Boundary evaluation.", null, null);
            assertThat(ctx.insertedAssessmentParams.get()).contains(
                    c.total, 30, new BigDecimal(c.overall), new BigDecimal(c.pct), c.grade);
        }
    }

    @Test
    void collegeReviewUsesEvaluatorUserIdAndEmitsAssessmentResultNotification() throws Exception {
        var ctx = new MockContext();
        ctx.roleCode.set("COLLEGE_ADMIN");
        ctx.assessmentStatus.set("SUBMITTED");
        NotificationEventSink notifications = mock(NotificationEventSink.class);
        var service = new AssessmentService(ctx.jdbc, notifications);

        CollegeAssessmentRecord reviewed = service.reviewAssessment(
                30L, 15L, AssessmentReviewDecision.APPROVED, "Verified by college.");

        assertThat(reviewed).isNotNull();
        verify(ctx.jdbc, never()).sql(argThat(q -> q != null && q.contains("a.created_by")));
        verify(ctx.jdbc, atLeastOnce()).sql(argThat(q -> q != null && q.contains("a.evaluator_user_id")));
        verify(notifications).emitToUsers(
                anyList(),
                eq("ass-rev-15-APPROVED"),
                eq(NotificationType.ASSESSMENT_RESULT),
                anyString(),
                anyString(),
                eq("/industry/assessments"),
                eq("View Assessments"));
    }

    private static List<CriterionInput> fullCriteria(int score) {
        return Arrays.stream(AssessmentCriterionCode.values())
                .map(c -> new CriterionInput(c, score, "Observation"))
                .toList();
    }

    private static List<SkillRatingInput> oneSkill() {
        return List.of(new SkillRatingInput("INDUSTRIAL_SAFETY", "Industrial Safety Compliance", "Safety", 5, "Compliant"));
    }

    private static void assertStatus(HttpStatus status, org.assertj.core.api.ThrowableAssert.ThrowingCallable action) {
        assertThatThrownBy(action)
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(status);
    }

    @SuppressWarnings("unchecked")
    private static final class MockContext {
        final JdbcClient jdbc = mock(JdbcClient.class);
        final AtomicReference<String> roleCode = new AtomicReference<>("INDUSTRY_ADMIN");
        final AtomicReference<Boolean> mentorAssigned = new AtomicReference<>(true);
        final AtomicReference<String> bookingStatus = new AtomicReference<>("CONFIRMED");
        final AtomicReference<String> pricingType = new AtomicReference<>("FREE");
        final AtomicReference<String> paymentStatus = new AtomicReference<>("NOT_REQUIRED");
        final AtomicReference<String> attendanceStatus = new AtomicReference<>("VERIFIED");
        final AtomicReference<String> windowStatus = new AtomicReference<>("FINALIZED");
        final AtomicReference<String> assessmentStatus = new AtomicReference<>("DRAFT");
        final AtomicReference<Long> assessmentCount = new AtomicReference<>(0L);
        final AtomicReference<Integer> criterionRowsCount = new AtomicReference<>(6);
        final AtomicReference<Long> coordinatorDepartmentId = new AtomicReference<>(10L);
        final AtomicReference<Boolean> participantActive = new AtomicReference<>(true);
        final AtomicReference<Object[]> insertedAssessmentParams = new AtomicReference<>();

        MockContext() throws Exception {
            when(jdbc.sql(anyString())).thenAnswer(inv -> {
                String sql = inv.getArgument(0, String.class);
                JdbcClient.StatementSpec spec = mock(JdbcClient.StatementSpec.class);
                when(spec.param(any())).thenReturn(spec);
                when(spec.params(any(Object[].class))).thenAnswer(pInv -> {
                    if (sql.contains("INSERT INTO assessments")) {
                        insertedAssessmentParams.set(pInv.getArguments());
                    }
                    return spec;
                });
                when(spec.params(anyList())).thenReturn(spec);
                when(spec.update()).thenReturn(1);

                JdbcClient.MappedQuerySpec<Long> longQuery = mock(JdbcClient.MappedQuerySpec.class);
                when(longQuery.single()).thenAnswer(ignored -> {
                    if (sql.contains("FROM session_mentor_assignments")) return mentorAssigned.get() ? 1L : 0L;
                    if (sql.contains("FROM assessments")) return assessmentCount.get();
                    if (sql.contains("LAST_INSERT_ID")) return 15L;
                    if (sql.contains("FROM skills")) return 2L;
                    return 1L;
                });
                when(longQuery.optional()).thenAnswer(ignored -> {
                    if (sql.contains("FROM skills")) return Optional.of(2L);
                    return Optional.of(1L);
                });
                when(spec.query(Long.class)).thenReturn(longQuery);

                JdbcClient.MappedQuerySpec<String> strQuery = mock(JdbcClient.MappedQuerySpec.class);
                when(strQuery.single()).thenReturn("OPEN");
                when(spec.query(String.class)).thenReturn(strQuery);

                JdbcClient.MappedQuerySpec<Boolean> boolQuery = mock(JdbcClient.MappedQuerySpec.class);
                when(boolQuery.single()).thenAnswer(ignored -> participantActive.get());
                when(spec.query(Boolean.class)).thenReturn(boolQuery);

                when(spec.query(any(RowMapper.class))).thenAnswer(qInv -> {
                    RowMapper<Object> mapper = qInv.getArgument(0);
                    JdbcClient.MappedQuerySpec<Object> query = mock(JdbcClient.MappedQuerySpec.class);
                    ResultSet rs = buildResultSet(sql);
                    when(query.list()).thenAnswer(ignored -> {
                        if (sql.contains("FROM assessment_criterion_scores")) {
                            List<Object> rows = new ArrayList<>();
                            int limit = Math.min(criterionRowsCount.get(), AssessmentCriterionCode.values().length);
                            for (int i = 0; i < limit; i++) {
                                ResultSet crs = mock(ResultSet.class);
                                when(crs.getString("criterion_code")).thenReturn(AssessmentCriterionCode.values()[i].name());
                                when(crs.getString("criterion_label")).thenReturn(AssessmentCriterionCode.values()[i].label());
                                when(crs.getInt("score")).thenReturn(4);
                                when(crs.getInt("max_score")).thenReturn(5);
                                rows.add(mapper.mapRow(crs, i));
                            }
                            return rows;
                        }
                        if (sql.contains("FROM assessment_audit_events") || sql.contains("FROM assessment_skill_ratings")) {
                            return List.of();
                        }
                        return List.of(mapper.mapRow(rs, 0));
                    });
                    when(query.optional()).thenAnswer(ignored -> {
                        if (sql.contains("FROM assessment_reviews")) return Optional.empty();
                        return Optional.ofNullable(mapper.mapRow(rs, 0));
                    });
                    when(query.single()).thenAnswer(ignored -> mapper.mapRow(rs, 0));
                    return query;
                });
                return spec;
            });
        }

        private ResultSet buildResultSet(String sql) throws Exception {
            ResultSet rs = mock(ResultSet.class);
            when(rs.getLong("industry_id")).thenReturn(2L);
            when(rs.getLong("college_id")).thenReturn(1L);
            when(rs.getString("code")).thenReturn(roleCode.get());
            when(rs.getObject("department_id", Long.class)).thenReturn(
                    sql.contains("college_faculty_coordinators") ? coordinatorDepartmentId.get() : 10L);
            when(rs.getLong("id")).thenReturn(15L);
            when(rs.getLong("participant_id")).thenReturn(101L);
            when(rs.getLong("booking_participant_id")).thenReturn(101L);
            when(rs.getLong("booking_id")).thenReturn(41L);
            when(rs.getLong("opportunity_id")).thenReturn(5L);
            when(rs.getLong("session_id")).thenReturn(9L);
            when(rs.getLong("student_user_id")).thenReturn(10L);
            when(rs.getLong("evaluator_user_id")).thenReturn(20L);
            when(rs.getInt("version")).thenReturn(1);
            when(rs.getInt("max_total_score")).thenReturn(30);
            when(rs.getObject("total_score", Integer.class)).thenReturn(28);
            when(rs.getBigDecimal("overall_score")).thenReturn(new BigDecimal("4.67"));
            when(rs.getBigDecimal("overall_percentage")).thenReturn(new BigDecimal("93.33"));
            when(rs.getBoolean("is_current_version")).thenReturn(true);
            when(rs.getString("pricing_type")).thenReturn(pricingType.get());
            when(rs.getString("booking_status")).thenReturn(bookingStatus.get());
            when(rs.getString("payment_status")).thenReturn(paymentStatus.get());
            when(rs.getString("state")).thenReturn("OPEN");
            when(rs.getString("exposure_type")).thenReturn("INDUSTRIAL_VISIT");
            when(rs.getString("attendance_status")).thenReturn(attendanceStatus.get());
            when(rs.getString("attendance_window_status")).thenReturn(windowStatus.get());
            when(rs.getString("mentor_feedback")).thenReturn("Consistent plant safety and output.");
            if (sql.contains("FROM attendance_windows")) {
                when(rs.getString("status")).thenReturn(windowStatus.get());
            } else if (sql.contains("FROM attendance_records")) {
                when(rs.getString("status")).thenReturn(attendanceStatus.get());
            } else {
                when(rs.getString("status")).thenReturn(assessmentStatus.get());
            }
            return rs;
        }
    }
}
