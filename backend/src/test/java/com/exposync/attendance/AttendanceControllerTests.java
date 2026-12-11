package com.exposync.attendance;

import com.exposync.attendance.AttendanceModels.*;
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

import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"dev", "test"})
@Import(AttendanceControllerTests.Fixtures.class)
class AttendanceControllerTests {
    private static final String SESSION = "c27b89c4-b08d-490b-aa5a-f6923f3dc210";
    private static final long ACTOR_ID = 10L;

    @Autowired MockMvc mvc;
    @Autowired AccessTokens tokens;
    @Autowired AuthService auth;
    @Autowired AttendanceOperations attendanceOperations;

    @BeforeEach
    void resetMocks() {
        reset(auth, attendanceOperations);
    }

    @Test
    void rejectsUnauthenticatedRequestsAcrossAllAttendanceEndpoints() throws Exception {
        mvc.perform(get("/api/v1/student/attendance")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/student/attendance/1")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/student/bookings/41/attendance/qr?sessionId=9")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/student/bookings/41/attendance/qr?sessionId=9")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/student/bookings/41/attendance/qr/refresh?sessionId=9")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/student/attendance/qr-submit")
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isUnauthorized());

        mvc.perform(get("/api/v1/college/attendance")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/college/bookings/41/attendance")).andExpect(status().isUnauthorized());

        mvc.perform(post("/api/v1/industry/sessions/9/attendance/window/open")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/industry/sessions/9/attendance/window/close")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/industry/sessions/9/attendance/finalize")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/industry/sessions/9/attendance/qr")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/industry/sessions/9/attendance/qr/regenerate")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/industry/sessions/9/attendance/qr/revoke")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/industry/attendance/roster")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/industry/sessions/9/attendance")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/industry/sessions/9/attendance/verify-qr")
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/industry/attendance/1/manual")
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/industry/attendance/1/correction-decision")
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isUnauthorized());

        verifyNoInteractions(attendanceOperations);
    }

    @ParameterizedTest
    @EnumSource(value = RoleCode.class, names = {"STUDENT"}, mode = EnumSource.Mode.EXCLUDE)
    void rejectsNonStudentRolesOnStudentAttendanceEndpoints(RoleCode role) throws Exception {
        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(role)));
        mvc.perform(get("/api/v1/student/attendance").header("Authorization", bearer()))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/student/attendance/qr-submit").header("Authorization", bearer())
                .contentType(MediaType.APPLICATION_JSON).content("{\"token\":\"valid_len_token_1234\"}"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(attendanceOperations);
    }

    @ParameterizedTest
    @EnumSource(value = RoleCode.class, names = {"COLLEGE_ADMIN", "FACULTY_COORDINATOR"}, mode = EnumSource.Mode.EXCLUDE)
    void rejectsNonCollegeRolesOnCollegeAttendanceEndpoints(RoleCode role) throws Exception {
        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(role)));
        mvc.perform(get("/api/v1/college/attendance").header("Authorization", bearer()))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/college/bookings/41/attendance").header("Authorization", bearer()))
                .andExpect(status().isForbidden());
        verifyNoInteractions(attendanceOperations);
    }

    @ParameterizedTest
    @EnumSource(value = RoleCode.class, names = {"INDUSTRY_ADMIN", "INDUSTRY_SUPERVISOR", "INDUSTRY_MENTOR"}, mode = EnumSource.Mode.EXCLUDE)
    void rejectsNonIndustryRolesOnIndustryAttendanceEndpoints(RoleCode role) throws Exception {
        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(role)));
        mvc.perform(get("/api/v1/industry/attendance/roster").header("Authorization", bearer()))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/industry/sessions/9/attendance/qr").header("Authorization", bearer()))
                .andExpect(status().isForbidden());
        verifyNoInteractions(attendanceOperations);
    }

    @Test
    void studentCollegeAndIndustryEndpointsReturnExpectedPayloads() throws Exception {
        StudentAttendanceRecord stuRec = new StudentAttendanceRecord(
                101L, 41L, "EXP-1A2B3C4D5E", 5L, "CNC Workshop", ExposureType.INDUSTRIAL_VISIT,
                2L, "Edunet", 9L, "Batch A", "2026-12-20T09:00:00Z", "2026-12-20T12:00:00Z",
                "Plant 2", BookingStatus.CONFIRMED, PaymentStatus.NOT_REQUIRED, true, null,
                AttendanceStatus.CHECKED_IN, AttendanceMethod.SESSION_QR,
                "2026-12-20T09:05:00Z", null, null, true, AttendanceWindowStatus.OPEN, List.of());
        AttendanceQrToken qrMetadata = new AttendanceQrToken(
                null, null, AttendanceMethod.PARTICIPANT_QR, 41L, 9L,
                "2026-12-20T09:00:00Z", "2026-12-20T09:05:00Z", false, AttendanceWindowStatus.OPEN);
        AttendanceQrToken qrToken = new AttendanceQrToken(
                "opaque_qr_token_value", null, AttendanceMethod.SESSION_QR, null, 9L,
                "2026-12-20T09:00:00Z", "2026-12-20T09:05:00Z", false, AttendanceWindowStatus.OPEN);
        QrVerificationResult verifyResult = new QrVerificationResult(
                true, null, "Aarav Mechanical", "EXP-1A2B3C4D5E", AttendanceStatus.CHECKED_IN,
                "2026-12-20T09:05:00Z", "Check-in verified successfully.");
        SessionAttendanceSummary summary = new SessionAttendanceSummary(
                1L, 1L, 0L, 0L, 0L, 100.0, AttendanceWindowStatus.OPEN);
        IndustryAttendanceRosterItem rosterItem = new IndustryAttendanceRosterItem(
                101L, 41L, "EXP-1A2B3C4D5E", 10L, "Aarav Mechanical", "aarav@college.edu",
                "22ME001", "VNR College", "Mechanical Engineering", 5L, "CNC Workshop",
                ExposureType.INDUSTRIAL_VISIT, 9L, AttendanceStatus.CHECKED_IN, AttendanceMethod.MANUAL,
                "2026-12-20T09:05:00Z", null, null, null, null, List.of());
        AttendanceWindow window = new AttendanceWindow(
                1L, 9L, 5L, "CNC Workshop", AttendanceWindowStatus.OPEN,
                "2026-12-20T09:00:00Z", null, null, summary);

        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(RoleCode.STUDENT)));
        when(attendanceOperations.listStudentAttendance(eq(ACTOR_ID), any()))
                .thenReturn(new AttendancePage<>(List.of(stuRec), 1, 0, 10));
        when(attendanceOperations.getStudentAttendance(ACTOR_ID, 101L)).thenReturn(stuRec);
        when(attendanceOperations.getStudentParticipantQrStatus(ACTOR_ID, 41L, 9L)).thenReturn(qrMetadata);
        when(attendanceOperations.issueStudentParticipantQr(ACTOR_ID, 41L, 9L, false)).thenReturn(qrToken);
        when(attendanceOperations.issueStudentParticipantQr(ACTOR_ID, 41L, 9L, true)).thenReturn(qrToken);
        when(attendanceOperations.submitStudentSessionQr(ACTOR_ID, "opaque_qr_token_value", QrAction.CHECK_IN))
                .thenReturn(verifyResult);

        mvc.perform(get("/api/v1/student/attendance").header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.items[0].attendanceStatus").value("CHECKED_IN"));
        mvc.perform(get("/api/v1/student/attendance/101").header("Authorization", bearer()))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/student/bookings/41/attendance/qr?sessionId=9").header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.token").doesNotExist());
        mvc.perform(post("/api/v1/student/bookings/41/attendance/qr?sessionId=9").header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.token").value("opaque_qr_token_value"));
        mvc.perform(post("/api/v1/student/bookings/41/attendance/qr/refresh?sessionId=9").header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"));
        mvc.perform(post("/api/v1/student/attendance/qr-submit")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"opaque_qr_token_value\",\"action\":\"CHECK_IN\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.verified").value(true));

        // Bad validation on short token
        mvc.perform(post("/api/v1/student/attendance/qr-submit")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"short\"}"))
                .andExpect(status().isBadRequest());

        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(RoleCode.COLLEGE_ADMIN)));
        when(attendanceOperations.listCollegeAttendance(eq(ACTOR_ID), any()))
                .thenReturn(new CollegeAttendanceResponse(summary, new AttendancePage<>(List.of(), 0, 0, 10)));
        when(attendanceOperations.listCollegeBookingAttendance(eq(ACTOR_ID), eq(41L), any()))
                .thenReturn(new CollegeAttendanceResponse(summary, new AttendancePage<>(List.of(), 0, 0, 10)));

        mvc.perform(get("/api/v1/college/attendance").header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.totalRegistered").value(1));
        mvc.perform(get("/api/v1/college/bookings/41/attendance").header("Authorization", bearer()))
                .andExpect(status().isOk());

        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(RoleCode.INDUSTRY_ADMIN)));
        when(attendanceOperations.openAttendanceWindow(ACTOR_ID, 9L)).thenReturn(window);
        when(attendanceOperations.closeAttendanceWindow(ACTOR_ID, 9L)).thenReturn(window);
        when(attendanceOperations.finalizeSessionAttendance(ACTOR_ID, 9L)).thenReturn(window);
        when(attendanceOperations.issueSessionQr(ACTOR_ID, 9L, false)).thenReturn(qrToken);
        when(attendanceOperations.issueSessionQr(ACTOR_ID, 9L, true)).thenReturn(qrToken);
        when(attendanceOperations.revokeSessionQr(ACTOR_ID, 9L)).thenReturn(qrToken);
        when(attendanceOperations.listIndustrySessionRoster(eq(ACTOR_ID), eq(9L), any()))
                .thenReturn(new IndustryRosterResponse(summary, new AttendancePage<>(List.of(rosterItem), 1, 0, 20)));
        when(attendanceOperations.verifyParticipantQr(ACTOR_ID, 9L, "participant_token_1234", QrAction.CHECK_IN))
                .thenReturn(verifyResult);
        when(attendanceOperations.markManualAttendance(ACTOR_ID, 101L, AttendanceStatus.CHECKED_IN, "Marked manually by floor supervisor"))
                .thenReturn(rosterItem);
        when(attendanceOperations.decideAttendanceCorrection(ACTOR_ID, 101L, AttendanceCorrectionStatus.APPROVED, "Verified sign-in log"))
                .thenReturn(rosterItem);

        mvc.perform(post("/api/v1/industry/sessions/9/attendance/window/open").header("Authorization", bearer()))
                .andExpect(status().isOk());
        mvc.perform(post("/api/v1/industry/sessions/9/attendance/window/close").header("Authorization", bearer()))
                .andExpect(status().isOk());
        mvc.perform(post("/api/v1/industry/sessions/9/attendance/finalize").header("Authorization", bearer()))
                .andExpect(status().isOk());
        mvc.perform(post("/api/v1/industry/sessions/9/attendance/qr").header("Authorization", bearer()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.token").value("opaque_qr_token_value"));
        mvc.perform(post("/api/v1/industry/sessions/9/attendance/qr/regenerate").header("Authorization", bearer()))
                .andExpect(status().isCreated());
        mvc.perform(post("/api/v1/industry/sessions/9/attendance/qr/revoke").header("Authorization", bearer()))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/industry/sessions/9/attendance").header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.roster.items[0].studentName").value("Aarav Mechanical"));
        mvc.perform(post("/api/v1/industry/sessions/9/attendance/verify-qr")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"participant_token_1234\",\"action\":\"CHECK_IN\"}"))
                .andExpect(status().isOk());
        mvc.perform(post("/api/v1/industry/attendance/101/manual")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetStatus\":\"CHECKED_IN\",\"reason\":\"Marked manually by floor supervisor\"}"))
                .andExpect(status().isOk());
        mvc.perform(post("/api/v1/industry/attendance/101/correction-decision")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"APPROVED\",\"reason\":\"Verified sign-in log\"}"))
                .andExpect(status().isOk());

        // Short manual audit reason rejected
        mvc.perform(post("/api/v1/industry/attendance/101/manual")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetStatus\":\"ABSENT\",\"reason\":\"no\"}"))
                .andExpect(status().isBadRequest());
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

        @Bean AttendanceOperations attendanceOperations() {
            return mock(AttendanceOperations.class);
        }

        @Bean StudentAttendanceController studentAttendanceController(AttendanceOperations attendanceOperations) {
            return new StudentAttendanceController(attendanceOperations);
        }

        @Bean CollegeAttendanceController collegeAttendanceController(AttendanceOperations attendanceOperations) {
            return new CollegeAttendanceController(attendanceOperations);
        }

        @Bean IndustryAttendanceController industryAttendanceController(AttendanceOperations attendanceOperations) {
            return new IndustryAttendanceController(attendanceOperations);
        }
    }
}
