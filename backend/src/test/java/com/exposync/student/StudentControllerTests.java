package com.exposync.student;

import com.exposync.auth.AuthService;
import com.exposync.security.AccessTokens;
import com.exposync.student.StudentModels.StudentActivity;
import com.exposync.student.StudentModels.StudentOverview;
import com.exposync.student.StudentModels.StudentProfile;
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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Optional;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"dev", "test"})
@Import(StudentControllerTests.Fixtures.class)
class StudentControllerTests {
    private static final String SESSION = "dcb27a9a-69ce-41b9-a296-230d0761a987";
    private static final long STUDENT_ID = 10L;

    @Autowired MockMvc mvc;
    @Autowired AccessTokens tokens;
    @Autowired AuthService auth;
    @Autowired StudentOperations studentOperations;

    @BeforeEach
    void resetMocks() {
        reset(auth, studentOperations);
    }

    @Test
    void rejectsUnauthenticatedRequests() throws Exception {
        mvc.perform(get("/api/v1/student/overview")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/student/profile")).andExpect(status().isUnauthorized());
        verifyNoInteractions(studentOperations);
    }

    @ParameterizedTest
    @EnumSource(value = RoleCode.class, names = "STUDENT", mode = EnumSource.Mode.EXCLUDE)
    void rejectsNonStudentRoles(RoleCode role) throws Exception {
        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(role)));
        String bearer = bearer();

        mvc.perform(get("/api/v1/student/overview").header("Authorization", bearer))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/student/profile").header("Authorization", bearer))
                .andExpect(status().isForbidden());

        verifyNoInteractions(studentOperations);
    }

    @Test
    void overviewReturnsAuthenticatedStudentsDataWithNoStoreHeaders() throws Exception {
        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(RoleCode.STUDENT)));
        when(studentOperations.overview(STUDENT_ID)).thenReturn(new StudentOverview(
                STUDENT_ID,
                "Asha Rao",
                "asha@college.edu",
                4L,
                "Telangana Institute of Technology",
                12L,
                "Computer Science",
                "23CS101",
                "ACTIVE",
                "APPROVED",
                null,
                null,
                null,
                null,
                List.of(),
                List.of(new StudentActivity(5L, "STUDENT_VERIFICATION_APPROVED", "VERIFICATION",
                        "College verification completed.", "2026-12-10 10:15:00"))));

        mvc.perform(get("/api/v1/student/overview?studentId=999")
                        .header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().json("""
                        {
                          "studentId": 10,
                          "fullName": "Asha Rao",
                          "email": "asha@college.edu",
                          "collegeId": 4,
                          "collegeName": "Telangana Institute of Technology",
                          "departmentId": 12,
                          "departmentName": "Computer Science",
                          "rollNumber": "23CS101",
                          "accountStatus": "ACTIVE",
                          "verificationStatus": "APPROVED",
                          "totalBookings": null,
                          "completedExposures": null,
                          "certificatesEarned": null,
                          "activeProjects": null,
                          "upcomingSessions": [],
                          "recentActivity": [
                            {
                              "id": 5,
                              "action": "STUDENT_VERIFICATION_APPROVED",
                              "module": "VERIFICATION",
                              "details": "College verification completed.",
                              "occurredAt": "2026-12-10 10:15:00"
                            }
                          ]
                        }
                        """, org.springframework.test.json.JsonCompareMode.STRICT));

        verify(studentOperations).overview(STUDENT_ID);
        verifyNoMoreInteractions(studentOperations);
    }

    @Test
    void profileReturnsAuthenticatedStudentsDataWithNoStoreHeaders() throws Exception {
        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(RoleCode.STUDENT)));
        when(studentOperations.profile(STUDENT_ID)).thenReturn(new StudentProfile(
                STUDENT_ID,
                "Asha Rao",
                "asha@college.edu",
                4L,
                "Telangana Institute of Technology",
                12L,
                "Computer Science",
                "23CS101",
                "ACTIVE",
                "APPROVED",
                true,
                "2026-12-09 08:30:00",
                null,
                null));

        mvc.perform(get("/api/v1/student/profile?studentId=999")
                        .header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().json("""
                        {
                          "studentId": 10,
                          "fullName": "Asha Rao",
                          "email": "asha@college.edu",
                          "collegeId": 4,
                          "collegeName": "Telangana Institute of Technology",
                          "departmentId": 12,
                          "departmentName": "Computer Science",
                          "rollNumber": "23CS101",
                          "accountStatus": "ACTIVE",
                          "verificationStatus": "APPROVED",
                          "emailVerified": true,
                          "registeredAt": "2026-12-09 08:30:00",
                          "emergencyContact": null,
                          "safetyConsent": null
                        }
                        """, org.springframework.test.json.JsonCompareMode.STRICT));

        verify(studentOperations).profile(STUDENT_ID);
        verifyNoMoreInteractions(studentOperations);
    }

    private String bearer() {
        return "Bearer " + tokens.issue(STUDENT_ID, SESSION, Instant.now());
    }

    private AuthService.Account account(RoleCode role) {
        return new AuthService.Account(STUDENT_ID, 4L, List.of(role), false, true);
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

        @Bean StudentOperations studentOperations() {
            return mock(StudentOperations.class);
        }

        @Bean StudentController studentController(StudentOperations studentOperations) {
            return new StudentController(studentOperations);
        }
    }
}
