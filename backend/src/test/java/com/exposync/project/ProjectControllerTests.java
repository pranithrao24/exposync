package com.exposync.project;

import com.exposync.auth.AuthService;
import com.exposync.opportunity.OpportunityModels.ExposureType;
import com.exposync.project.ProjectModels.*;
import com.exposync.security.AccessTokens;
import com.exposync.user.RoleCode;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;

import java.io.ByteArrayOutputStream;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.http.HttpStatus.FORBIDDEN;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"dev", "test"})
@Import(ProjectControllerTests.Fixtures.class)
class ProjectControllerTests {
    private static final String SESSION = "9d4b7b56-0f4f-41f8-9c68-2d8968151d42";
    private static final long ACTOR_ID = 10L;

    @Autowired MockMvc mvc;
    @Autowired AccessTokens tokens;
    @Autowired AuthService auth;
    @Autowired ProjectOperations projectOperations;

    @BeforeEach
    void resetMocks() {
        reset(auth, projectOperations);
    }

    @Test
    void rejectsUnauthenticatedRequestsAcrossProjectEndpoints() throws Exception {
        mvc.perform(get("/api/v1/industry/projects")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/industry/projects")
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/industry/projects/1/publish")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/industry/projects/1/submissions/2/review")
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isUnauthorized());

        mvc.perform(get("/api/v1/college/projects")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/college/projects/requests")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/college/projects/1/nominations")
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isUnauthorized());

        mvc.perform(get("/api/v1/student/projects")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/student/projects/discover")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/student/projects/1/requests")
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/student/projects/1/submissions")
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isUnauthorized());

        mvc.perform(get("/api/v1/admin/projects")).andExpect(status().isUnauthorized());
    }

    @Test
    void enforcesRoleBoundariesAcrossIndustryCollegeStudentAndAdminProjectRoutes() throws Exception {
        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(RoleCode.STUDENT)));
        mvc.perform(get("/api/v1/industry/projects").header("Authorization", bearer()))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/college/projects").header("Authorization", bearer()))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/projects").header("Authorization", bearer()))
                .andExpect(status().isForbidden());

        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(RoleCode.COLLEGE_ADMIN)));
        mvc.perform(get("/api/v1/student/projects").header("Authorization", bearer()))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/industry/projects").header("Authorization", bearer()))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/projects").header("Authorization", bearer()))
                .andExpect(status().isForbidden());

        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(RoleCode.INDUSTRY_MENTOR)));
        mvc.perform(get("/api/v1/student/projects").header("Authorization", bearer()))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/college/projects").header("Authorization", bearer()))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/projects").header("Authorization", bearer()))
                .andExpect(status().isForbidden());

        verifyNoInteractions(projectOperations);
    }

    @Test
    void industryAdminCreatesProjectAndMentorForbiddenToCreateDelegatesToService() throws Exception {
        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(RoleCode.INDUSTRY_ADMIN)));
        when(projectOperations.createProject(eq(ACTOR_ID), any())).thenReturn(sampleProject(ProjectStatus.DRAFT));

        mvc.perform(post("/api/v1/industry/projects")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "title":"Industrial Telemetry Capstone",
                                  "description":"Design a production telemetry collector with safety dashboards.",
                                  "exposureType":"LIVE_INDUSTRY_PROJECT",
                                  "mode":"TEAM",
                                  "teamName":"Cohort Alpha",
                                  "mentorUserId":7,
                                  "objectives":"Implement resilient industrial sensor streaming pipelines.",
                                  "requirements":"Follow plant safety and clean API versioning.",
                                  "capacity":4,
                                  "startDate":"2026-12-20",
                                  "deadline":"2027-01-30"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.title").value("Industrial Telemetry Capstone"))
                .andExpect(jsonPath("$.status").value("DRAFT"));

        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(RoleCode.INDUSTRY_MENTOR)));
        when(projectOperations.createProject(eq(ACTOR_ID), any())).thenThrow(new ResponseStatusException(FORBIDDEN));

        mvc.perform(post("/api/v1/industry/projects")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "title":"Mentor Unauthorized Create",
                                  "description":"Attempting to create project as mentor.",
                                  "objectives":"Mentor create restriction check.",
                                  "startDate":"2026-12-20",
                                  "deadline":"2027-01-30"
                                }
                                """))
                .andExpect(status().isForbidden());
    }

    @Test
    void industryValidationRejectsInvalidProjectPayloadWithoutCallingService() throws Exception {
        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(RoleCode.INDUSTRY_ADMIN)));

        mvc.perform(post("/api/v1/industry/projects")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "title":"AB",
                                  "description":"short",
                                  "objectives":"short",
                                  "startDate":"",
                                  "deadline":""
                                }
                                """))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(projectOperations);
    }

    @Test
    void studentMultipartDeliverableAcceptsPdfAndRejectsUnsupportedFileExtension() throws Exception {
        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(RoleCode.STUDENT)));
        when(projectOperations.submitDeliverable(eq(ACTOR_ID), eq(5L), any()))
                .thenReturn(sampleSubmission(SubmissionStatus.SUBMITTED));

        byte[] validPdf = minimalPdf();
        var pdfFile = new MockMultipartFile("attachment", "report.pdf", MediaType.APPLICATION_PDF_VALUE, validPdf);

        mvc.perform(multipart("/api/v1/student/projects/5/submissions")
                        .file(pdfFile)
                        .param("milestoneId", "11")
                        .param("textContent", "Completed architecture prototype and telemetry validation report.")
                        .param("repositoryUrl", "https://github.com/exposync/demo-telemetry")
                        .header("Authorization", bearer()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.revision").value(1))
                .andExpect(jsonPath("$.status").value("SUBMITTED"));

        var invalidFile = new MockMultipartFile("attachment", "payload.exe", MediaType.APPLICATION_OCTET_STREAM_VALUE,
                "MZ".getBytes());

        mvc.perform(multipart("/api/v1/student/projects/5/submissions")
                        .file(invalidFile)
                        .param("milestoneId", "11")
                        .param("textContent", "Completed architecture prototype and telemetry validation report.")
                        .header("Authorization", bearer()))
                .andExpect(status().isBadRequest());

        verify(projectOperations, times(1)).submitDeliverable(eq(ACTOR_ID), eq(5L), any());
    }

    @Test
    void mentorReviewCollegeMonitorAndAttachmentDownloadReturnExpectedResponses() throws Exception {
        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(RoleCode.INDUSTRY_MENTOR)));
        when(projectOperations.reviewSubmission(ACTOR_ID, 5L, 21L, SubmissionDecision.REQUEST_REVISION,
                "Include latency benchmark measurements.")).thenReturn(sampleSubmission(SubmissionStatus.REVISION_REQUESTED));

        mvc.perform(post("/api/v1/industry/projects/5/submissions/21/review")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "decision":"REQUEST_REVISION",
                                  "feedback":"Include latency benchmark measurements."
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REVISION_REQUESTED"));

        when(projectOperations.downloadIndustryAttachment(ACTOR_ID, 5L, 21L))
                .thenReturn(new AttachmentDownload("report.pdf", MediaType.APPLICATION_PDF_VALUE, "%PDF-1.4".getBytes()));
        mvc.perform(get("/api/v1/industry/projects/5/submissions/21/attachment")
                        .header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(content().contentType(MediaType.APPLICATION_PDF));

        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(RoleCode.FACULTY_COORDINATOR)));
        when(projectOperations.listCollegeProjectMonitoring(eq(ACTOR_ID), any()))
                .thenReturn(new ProjectPage<>(List.of(new CollegeProjectMonitorRecord(
                        30L, 4L, "Demo Student", "student@exposync.example", "22CS001",
                        1L, "Computer Science and Engineering", 5L, "Industrial Telemetry Capstone",
                        "Independent Industry Project", ExposureType.LIVE_INDUSTRY_PROJECT,
                        "ExpoSync Demo Manufacturing Technologies", "Demo Mentor",
                        "2027-01-30", 50, "SUBMITTED", ProjectStatus.IN_REVIEW)), 1L, 0, 15));

        mvc.perform(get("/api/v1/college/projects")
                        .header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].studentName").value("Demo Student"))
                .andExpect(jsonPath("$.items[0].submissionStatus").value("SUBMITTED"));

        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(RoleCode.PLATFORM_ADMIN)));
        when(projectOperations.listAdminProjects(eq(ACTOR_ID), any()))
                .thenReturn(new ProjectPage<>(List.of(sampleProject(ProjectStatus.ACTIVE)), 1L, 0, 20));
        mvc.perform(get("/api/v1/admin/projects").header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].status").value("ACTIVE"));

        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(RoleCode.STUDENT)));
        when(projectOperations.downloadStudentAttachment(ACTOR_ID, 5L, 99L))
                .thenThrow(new ResponseStatusException(FORBIDDEN, "Attachment belongs to another student."));
        mvc.perform(get("/api/v1/student/projects/5/submissions/99/attachment").header("Authorization", bearer()))
                .andExpect(status().isForbidden());
    }

    private static byte[] minimalPdf() throws Exception {
        try (var doc = new PDDocument(); var out = new ByteArrayOutputStream()) {
            doc.addPage(new PDPage());
            doc.save(out);
            return out.toByteArray();
        }
    }

    private static Project sampleProject(ProjectStatus status) {
        return new Project(
                5L, "Industrial Telemetry Capstone",
                "Design a production telemetry collector with safety dashboards.",
                null, "Independent Industry Project", ExposureType.LIVE_INDUSTRY_PROJECT,
                2L, "ExpoSync Demo Manufacturing Technologies",
                7L, "Demo Mentor", "mentor@exposync.example",
                ProjectMode.TEAM, "Cohort Alpha",
                "Implement resilient industrial sensor streaming pipelines.",
                "Follow plant safety and clean API versioning.", null,
                4, 1, "2026-12-20", "2027-01-30", 0, status,
                List.of(), List.of(new ProjectMilestone(11L, 1, "Architecture Spec", null, "2026-12-28", MilestoneStatus.PENDING)),
                List.of(), List.of(), "2026-12-13T10:00:00Z");
    }

    private static ProjectSubmission sampleSubmission(SubmissionStatus status) {
        return new ProjectSubmission(
                21L, 5L, 11L, "Architecture Spec", 1,
                "Completed architecture prototype and telemetry validation report.",
                "report.pdf", "https://github.com/exposync/demo-telemetry", null, null,
                status, "Demo Student", "2026-12-13T10:30:00Z", List.of());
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

        @Bean ProjectOperations projectOperations() {
            return mock(ProjectOperations.class);
        }

        @Bean IndustryProjectController industryProjectController(ProjectOperations ops) {
            return new IndustryProjectController(ops);
        }

        @Bean CollegeProjectController collegeProjectController(ProjectOperations ops) {
            return new CollegeProjectController(ops);
        }

        @Bean StudentProjectController studentProjectController(ProjectOperations ops) {
            return new StudentProjectController(ops);
        }

        @Bean AdminProjectController adminProjectController(ProjectOperations ops) {
            return new AdminProjectController(ops);
        }
    }
}
