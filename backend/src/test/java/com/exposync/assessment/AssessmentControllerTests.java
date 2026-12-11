package com.exposync.assessment;

import com.exposync.assessment.AssessmentModels.*;
import com.exposync.attendance.AttendanceModels.AttendanceStatus;
import com.exposync.attendance.AttendanceModels.AttendanceWindowStatus;
import com.exposync.auth.AuthService;
import com.exposync.booking.BookingModels.BookingStatus;
import com.exposync.booking.BookingModels.PaymentStatus;
import com.exposync.opportunity.OpportunityModels.ExposureType;
import com.exposync.security.AccessTokens;
import com.exposync.user.RoleCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"dev", "test"})
@Import(AssessmentControllerTests.Fixtures.class)
class AssessmentControllerTests {
    private static final String SESSION = "a63e52a0-49f1-4a7b-b95e-f217f8470811";
    private static final long ACTOR_ID = 10L;

    @Autowired MockMvc mvc;
    @Autowired AccessTokens tokens;
    @Autowired AuthService auth;
    @Autowired AssessmentOperations assessmentOperations;

    @BeforeEach
    void resetMocks() {
        reset(auth, assessmentOperations);
    }

    @Test
    void rejectsUnauthenticatedRequestsAcrossAllAssessmentEndpoints() throws Exception {
        mvc.perform(get("/api/v1/student/assessments")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/student/assessments/1")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/student/skills")).andExpect(status().isUnauthorized());

        mvc.perform(get("/api/v1/college/assessments")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/college/assessments/1")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/college/bookings/41/assessments")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/college/sessions/9/assessments/summary")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/college/assessments/1/review")
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isUnauthorized());

        mvc.perform(get("/api/v1/industry/assessments/candidates")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/industry/sessions/9/assessments/candidates")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/industry/sessions/9/mentors")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/industry/sessions/9/mentors")
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isUnauthorized());
        mvc.perform(delete("/api/v1/industry/sessions/9/mentors/25")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/industry/assessments")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/industry/assessments/1")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/industry/sessions/9/assessments/summary")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/industry/assessments")
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isUnauthorized());
        mvc.perform(put("/api/v1/industry/assessments/1")
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/industry/assessments/1/submit")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/industry/assessments/1/revise")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/industry/assessments/1/publish")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/industry/assessments/1/finalize")).andExpect(status().isUnauthorized());

        verifyNoInteractions(assessmentOperations);
    }

    @ParameterizedTest
    @EnumSource(value = RoleCode.class, names = {"STUDENT"}, mode = EnumSource.Mode.EXCLUDE)
    void rejectsNonStudentRolesOnStudentAssessmentEndpoints(RoleCode role) throws Exception {
        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(role)));
        mvc.perform(get("/api/v1/student/assessments").header("Authorization", bearer()))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/student/assessments/1").header("Authorization", bearer()))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/student/skills").header("Authorization", bearer()))
                .andExpect(status().isForbidden());
        verifyNoInteractions(assessmentOperations);
    }

    @ParameterizedTest
    @EnumSource(value = RoleCode.class, names = {"COLLEGE_ADMIN", "FACULTY_COORDINATOR"}, mode = EnumSource.Mode.EXCLUDE)
    void rejectsNonCollegeRolesOnCollegeAssessmentEndpoints(RoleCode role) throws Exception {
        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(role)));
        mvc.perform(get("/api/v1/college/assessments").header("Authorization", bearer()))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/college/assessments/1/review")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"APPROVED\",\"rationale\":\"Approved cleanly\"}"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(assessmentOperations);
    }

    @ParameterizedTest
    @EnumSource(value = RoleCode.class, names = {"INDUSTRY_ADMIN", "INDUSTRY_SUPERVISOR", "INDUSTRY_MENTOR"}, mode = EnumSource.Mode.EXCLUDE)
    void rejectsNonIndustryRolesOnIndustryAssessmentEndpoints(RoleCode role) throws Exception {
        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(role)));
        mvc.perform(get("/api/v1/industry/assessments").header("Authorization", bearer()))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/industry/assessments")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bookingParticipantId\":101}"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(assessmentOperations);
    }

    @Test
    void studentCollegeAndIndustryEndpointsReturnExpectedPayloadsAndValidateBodies() throws Exception {
        CriterionScoreView scoreView = new CriterionScoreView(
                AssessmentCriterionCode.TECHNICAL_UNDERSTANDING, "Technical Understanding", 5, 5, "Strong");
        SkillRatingView skillView = new SkillRatingView(
                1L, 2L, "INDUSTRIAL_SAFETY", "Industrial Safety Compliance", "Safety", 5, "Followed all PPE");
        IndustryAssessmentDetail detail = new IndustryAssessmentDetail(
                15L, 1, true, null, 101L, 41L, "EXP-1A2B3C", 5L, "CNC Visit", ExposureType.INDUSTRIAL_VISIT,
                9L, "Batch A", 2L, "Edunet", 1L, "VNR College", 10L, "Mechanical", 10L, "Aarav",
                "aarav@college.edu", "22ME001", 20L, "Edunet Admin", AssessmentStatus.DRAFT, false,
                28, 30, new BigDecimal("4.67"), new BigDecimal("93.33"), "EXCELLENT",
                "Excellent hands-on work", "Keep documenting CAD checks", "Internal check",
                AttendanceStatus.VERIFIED, AttendanceWindowStatus.FINALIZED,
                null, null, "2026-12-20T13:00:00Z", "2026-12-20T13:00:00Z",
                List.of(scoreView), List.of(skillView), null, List.of());
        IndustryAssessmentItem item = new IndustryAssessmentItem(
                15L, 1, 101L, 41L, "EXP-1A2B3C", 5L, "CNC Visit", ExposureType.INDUSTRIAL_VISIT,
                9L, "Batch A", 1L, "VNR College", "Mechanical", 10L, "Aarav", "aarav@college.edu",
                "22ME001", "Edunet Admin", AssessmentStatus.DRAFT, false,
                28, 30, new BigDecimal("4.67"), new BigDecimal("93.33"), "EXCELLENT",
                null, null, "2026-12-20T13:00:00Z");
        AssessmentCandidate candidate = new AssessmentCandidate(
                101L, 41L, "EXP-1A2B3C", 5L, "CNC Visit", ExposureType.INDUSTRIAL_VISIT,
                9L, "Batch A", "2026-12-20T09:00:00Z", "2026-12-20T12:00:00Z",
                1L, "VNR College", "Mechanical", 10L, "Aarav", "aarav@college.edu", "22ME001",
                BookingStatus.COMPLETED, PaymentStatus.NOT_REQUIRED, AttendanceStatus.VERIFIED,
                AttendanceWindowStatus.FINALIZED, true, true, null, 15L, 1, AssessmentStatus.DRAFT);
        SessionAssessmentSummary sessSummary = new SessionAssessmentSummary(
                9L, 1, 1, 0, 0, 0, 0, 0, 0, null);
        MentorAssignmentView mentorView = new MentorAssignmentView(
                1L, 9L, 5L, 25L, "Mentor One", "mentor@ind.edu", true, "2026-12-20T08:00:00Z");
        CollegeAssessmentRecord colRecord = new CollegeAssessmentRecord(
                15L, 1, 101L, 41L, "EXP-1A2B3C", 5L, "CNC Visit", ExposureType.INDUSTRIAL_VISIT,
                9L, "Batch A", 2L, "Edunet", 10L, "Mechanical", 10L, "Aarav", "aarav@college.edu",
                "22ME001", "Edunet Admin", AssessmentStatus.SUBMITTED, false,
                28, 30, new BigDecimal("4.67"), new BigDecimal("93.33"), "EXCELLENT",
                "Excellent hands-on work", "Keep documenting CAD checks",
                "2026-12-20T13:05:00Z", null, List.of(scoreView), List.of(skillView), null);
        StudentAssessmentResult stuResult = new StudentAssessmentResult(
                15L, 1, 101L, 41L, "EXP-1A2B3C", 5L, "CNC Visit", ExposureType.INDUSTRIAL_VISIT,
                9L, "Batch A", "2026-12-20T09:00:00Z", "2026-12-20T12:00:00Z",
                2L, "Edunet", "Industry Evaluator", AssessmentStatus.PUBLISHED, true,
                28, 30, new BigDecimal("4.67"), new BigDecimal("93.33"), "EXCELLENT",
                "Excellent hands-on work", "Keep documenting CAD checks",
                AttendanceStatus.VERIFIED, AttendanceWindowStatus.FINALIZED, true,
                "2026-12-20T14:00:00Z", List.of(scoreView), List.of(skillView));
        StudentVerifiedSkill stuSkill = new StudentVerifiedSkill(
                15L, 2L, "INDUSTRIAL_SAFETY", "Industrial Safety Compliance", "Safety", 5,
                "Followed all PPE", 5L, "CNC Visit", ExposureType.INDUSTRIAL_VISIT, "Edunet", "2026-12-20T14:00:00Z");

        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(RoleCode.STUDENT)));
        when(assessmentOperations.listStudentAssessments(eq(ACTOR_ID), any()))
                .thenReturn(new AssessmentPage<>(List.of(stuResult), 1, 0, 10));
        when(assessmentOperations.getStudentAssessment(ACTOR_ID, 15L)).thenReturn(stuResult);
        when(assessmentOperations.listStudentVerifiedSkills(ACTOR_ID)).thenReturn(List.of(stuSkill));

        mvc.perform(get("/api/v1/student/assessments").header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.items[0].grade").value("EXCELLENT"));
        mvc.perform(get("/api/v1/student/assessments/15").header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.eligibleForCredentialEvidence").value(true));
        mvc.perform(get("/api/v1/student/skills").header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].skillCode").value("INDUSTRIAL_SAFETY"));

        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(RoleCode.COLLEGE_ADMIN)));
        CollegeAssessmentSummary colSummary = new CollegeAssessmentSummary(1, 1, 0, 0, 0, 0);
        when(assessmentOperations.listCollegeAssessments(eq(ACTOR_ID), any()))
                .thenReturn(new CollegeAssessmentResponse(colSummary, new AssessmentPage<>(List.of(colRecord), 1, 0, 10)));
        when(assessmentOperations.getCollegeAssessment(ACTOR_ID, 15L)).thenReturn(colRecord);
        when(assessmentOperations.listCollegeBookingAssessments(eq(ACTOR_ID), eq(41L), any()))
                .thenReturn(new CollegeAssessmentResponse(colSummary, new AssessmentPage<>(List.of(colRecord), 1, 0, 10)));
        when(assessmentOperations.getCollegeSessionSummary(ACTOR_ID, 9L)).thenReturn(sessSummary);
        when(assessmentOperations.reviewAssessment(ACTOR_ID, 15L, AssessmentReviewDecision.APPROVED, "Verified by coordinator"))
                .thenReturn(colRecord);

        mvc.perform(get("/api/v1/college/assessments").header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.awaitingReviewCount").value(1));
        mvc.perform(get("/api/v1/college/assessments/15").header("Authorization", bearer()))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/college/bookings/41/assessments").header("Authorization", bearer()))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/college/sessions/9/assessments/summary").header("Authorization", bearer()))
                .andExpect(status().isOk());
        mvc.perform(post("/api/v1/college/assessments/15/review")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"APPROVED\",\"rationale\":\"Verified by coordinator\"}"))
                .andExpect(status().isOk());
        mvc.perform(post("/api/v1/college/assessments/15/review")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"APPROVED\",\"rationale\":\"no\"}"))
                .andExpect(status().isBadRequest());

        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(RoleCode.INDUSTRY_ADMIN)));
        when(assessmentOperations.listIndustryCandidates(eq(ACTOR_ID), any()))
                .thenReturn(new AssessmentPage<>(List.of(candidate), 1, 0, 20));
        when(assessmentOperations.listSessionMentors(ACTOR_ID, 9L)).thenReturn(List.of(mentorView));
        when(assessmentOperations.assignSessionMentor(ACTOR_ID, 9L, 25L)).thenReturn(mentorView);
        when(assessmentOperations.listIndustryAssessments(eq(ACTOR_ID), any()))
                .thenReturn(new AssessmentPage<>(List.of(item), 1, 0, 10));
        when(assessmentOperations.getIndustryAssessment(ACTOR_ID, 15L)).thenReturn(detail);
        when(assessmentOperations.getIndustrySessionSummary(ACTOR_ID, 9L)).thenReturn(sessSummary);
        when(assessmentOperations.createAssessment(eq(ACTOR_ID), eq(101L), any(), any(), any(), any(), any()))
                .thenReturn(detail);
        when(assessmentOperations.updateDraftAssessment(eq(ACTOR_ID), eq(15L), any(), any(), any(), any(), any()))
                .thenReturn(detail);
        when(assessmentOperations.submitAssessment(ACTOR_ID, 15L)).thenReturn(detail);
        when(assessmentOperations.reviseReturnedAssessment(ACTOR_ID, 15L)).thenReturn(detail);
        when(assessmentOperations.publishAssessment(ACTOR_ID, 15L, "Approved and ready")).thenReturn(detail);

        mvc.perform(get("/api/v1/industry/assessments/candidates").header("Authorization", bearer()))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/industry/sessions/9/assessments/candidates").header("Authorization", bearer()))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/industry/sessions/9/mentors").header("Authorization", bearer()))
                .andExpect(status().isOk());
        mvc.perform(post("/api/v1/industry/sessions/9/mentors")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"mentorUserId\":25}"))
                .andExpect(status().isCreated());
        mvc.perform(delete("/api/v1/industry/sessions/9/mentors/25").header("Authorization", bearer()))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/industry/assessments").header("Authorization", bearer()))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/industry/assessments/15").header("Authorization", bearer()))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/industry/sessions/9/assessments/summary").header("Authorization", bearer()))
                .andExpect(status().isOk());
        mvc.perform(post("/api/v1/industry/assessments")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bookingParticipantId\":101}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.overallScore").value(4.67));
        mvc.perform(put("/api/v1/industry/assessments/15")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"mentorFeedback\":\"Updated feedback note\"}"))
                .andExpect(status().isOk());
        mvc.perform(post("/api/v1/industry/assessments/15/submit").header("Authorization", bearer()))
                .andExpect(status().isOk());
        mvc.perform(post("/api/v1/industry/assessments/15/revise").header("Authorization", bearer()))
                .andExpect(status().isCreated());
        mvc.perform(post("/api/v1/industry/assessments/15/publish")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Approved and ready\"}"))
                .andExpect(status().isOk());
        mvc.perform(post("/api/v1/industry/assessments/15/finalize")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Approved and ready\"}"))
                .andExpect(status().isOk());
    }

    private String bearer() {
        return "Bearer " + tokens.issue(ACTOR_ID, SESSION, Instant.now());
    }

    private AuthService.Account account(RoleCode role) {
        return new AuthService.Account(ACTOR_ID, 2L, List.of(role), false, true);
    }

    @TestConfiguration
    static class Fixtures {
        @Bean AccessTokens testTokens() {
            byte[] key = new byte[32];
            new SecureRandom().nextBytes(key);
            return new AccessTokens(Base64.getEncoder().encodeToString(key));
        }

        @Bean AuthService authService() {
            return mock(AuthService.class);
        }

        @Bean AssessmentOperations assessmentOperations() {
            return mock(AssessmentOperations.class);
        }

        @Bean StudentAssessmentController studentAssessmentController(AssessmentOperations ops) {
            return new StudentAssessmentController(ops);
        }

        @Bean CollegeAssessmentController collegeAssessmentController(AssessmentOperations ops) {
            return new CollegeAssessmentController(ops);
        }

        @Bean IndustryAssessmentController industryAssessmentController(AssessmentOperations ops) {
            return new IndustryAssessmentController(ops);
        }
    }
}
