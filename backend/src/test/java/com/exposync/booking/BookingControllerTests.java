package com.exposync.booking;

import com.exposync.auth.AuthService;
import com.exposync.booking.BookingModels.*;
import com.exposync.opportunity.OpportunityModels.ExposureType;
import com.exposync.opportunity.OpportunityModels.PricingType;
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
@Import(BookingControllerTests.Fixtures.class)
class BookingControllerTests {
    private static final String SESSION = "7df41b8d-8fb0-45f3-b9ab-091bb98e5307";
    private static final long ACTOR_ID = 10L;

    @Autowired MockMvc mvc;
    @Autowired AccessTokens tokens;
    @Autowired AuthService auth;
    @Autowired BookingOperations bookingOperations;

    @BeforeEach
    void resetMocks() {
        reset(auth, bookingOperations);
    }

    @Test
    void rejectsUnauthenticatedRequestsAcrossBookingAndParticipationEndpoints() throws Exception {
        mvc.perform(post("/api/v1/student/participation-requests")
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/student/participation-requests")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/student/participation-requests/approved")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/student/participation-requests/1/withdraw")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/student/bookings")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/student/bookings/1")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/student/bookings/1/cancel")
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isUnauthorized());

        mvc.perform(get("/api/v1/college/participation-requests")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/college/participation-requests/1/decision")
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/college/bookings")
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/college/bookings")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/college/bookings/1")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/college/bookings/1/submit")).andExpect(status().isUnauthorized());
        mvc.perform(put("/api/v1/college/bookings/1/participants")
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/college/bookings/1/cancel")
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isUnauthorized());

        mvc.perform(get("/api/v1/industry/participation-requests")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/industry/participation-requests/1/decision")
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/industry/bookings")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/industry/bookings/1")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/industry/sessions/9/bookings")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/industry/bookings/1/confirm")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/industry/bookings/1/decision")
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/industry/bookings/1/cancel")
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isUnauthorized());

        verifyNoInteractions(bookingOperations);
    }

    @ParameterizedTest
    @EnumSource(value = RoleCode.class, names = {"STUDENT"}, mode = EnumSource.Mode.EXCLUDE)
    void rejectsNonStudentRolesOnStudentBookingEndpoints(RoleCode role) throws Exception {
        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(role)));
        String bearer = bearer();

        mvc.perform(get("/api/v1/student/participation-requests").header("Authorization", bearer))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/student/bookings").header("Authorization", bearer))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/student/bookings/1/cancel").header("Authorization", bearer)
                .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Schedule clash\"}"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(bookingOperations);
    }

    @ParameterizedTest
    @EnumSource(value = RoleCode.class, names = {"COLLEGE_ADMIN", "FACULTY_COORDINATOR"}, mode = EnumSource.Mode.EXCLUDE)
    void rejectsNonCollegeRolesOnCollegeBookingEndpoints(RoleCode role) throws Exception {
        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(role)));
        String bearer = bearer();

        mvc.perform(get("/api/v1/college/participation-requests").header("Authorization", bearer))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/college/bookings").header("Authorization", bearer))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/college/bookings").header("Authorization", bearer)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"opportunityId\":5,\"sessionId\":9,\"participantCount\":1}"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(bookingOperations);
    }

    @ParameterizedTest
    @EnumSource(value = RoleCode.class, names = {"INDUSTRY_ADMIN", "INDUSTRY_SUPERVISOR", "INDUSTRY_MENTOR"}, mode = EnumSource.Mode.EXCLUDE)
    void rejectsNonIndustryRolesOnIndustryBookingEndpoints(RoleCode role) throws Exception {
        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(role)));
        String bearer = bearer();

        mvc.perform(get("/api/v1/industry/participation-requests").header("Authorization", bearer))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/industry/bookings").header("Authorization", bearer))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/industry/sessions/9/bookings").header("Authorization", bearer))
                .andExpect(status().isForbidden());
        verifyNoInteractions(bookingOperations);
    }

    @Test
    void studentParticipationAndBookingEndpointsReturnExpectedPayloads() throws Exception {
        ParticipationRequest submitted = sampleParticipation(ParticipationStatus.SUBMITTED);
        ParticipationRequest withdrawn = sampleParticipation(ParticipationStatus.WITHDRAWN);
        Booking booking = sampleBooking(BookingStatus.REQUESTED, PaymentStatus.NOT_REQUIRED);

        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(RoleCode.STUDENT)));
        when(bookingOperations.submitParticipationRequest(eq(ACTOR_ID), any())).thenReturn(submitted);
        when(bookingOperations.listStudentParticipationRequests(eq(ACTOR_ID), any()))
                .thenReturn(new ParticipationRequestPage(List.of(submitted), 1, 0, 10));
        when(bookingOperations.listApprovedStudentParticipationRequests(ACTOR_ID))
                .thenReturn(List.of(sampleParticipation(ParticipationStatus.APPROVED)));
        when(bookingOperations.withdrawParticipationRequest(ACTOR_ID, 31L)).thenReturn(withdrawn);
        when(bookingOperations.listStudentBookings(eq(ACTOR_ID), any()))
                .thenReturn(new BookingPage(List.of(booking), 1, 0, 10));
        when(bookingOperations.getStudentBooking(ACTOR_ID, 41L)).thenReturn(booking);
        when(bookingOperations.cancelStudentBooking(ACTOR_ID, 41L, "Academic exam conflict"))
                .thenReturn(sampleBooking(BookingStatus.CANCELLED, PaymentStatus.NOT_REQUIRED));

        mvc.perform(post("/api/v1/student/participation-requests")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "opportunityId": 5,
                                  "sessionId": 9,
                                  "reason": "Want hands-on CNC workshop experience with industry engineers.",
                                  "learningObjectives": "Understand production tolerances, tooling safety and QA workflows.",
                                  "eligibilityConfirmed": true,
                                  "safetyAcknowledged": true
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.status").value("SUBMITTED"));

        mvc.perform(get("/api/v1/student/participation-requests").header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(31));

        mvc.perform(get("/api/v1/student/participation-requests/approved").header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("APPROVED"));

        mvc.perform(post("/api/v1/student/participation-requests/31/withdraw").header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("WITHDRAWN"));

        mvc.perform(get("/api/v1/student/bookings").header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].bookingReference").value("EXP-1A2B3C4D5E"));

        mvc.perform(get("/api/v1/student/bookings/41").header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.participants[0].userId").value(10));

        mvc.perform(post("/api/v1/student/bookings/41/cancel")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Academic exam conflict\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bookingStatus").value("CANCELLED"));
    }

    @Test
    void collegeAndIndustryBookingEndpointsReturnExpectedPayloads() throws Exception {
        ParticipationRequest nominated = sampleParticipation(ParticipationStatus.NOMINATED);
        Booking requested = sampleBooking(BookingStatus.REQUESTED, PaymentStatus.NOT_REQUIRED);
        Booking confirmed = sampleBooking(BookingStatus.CONFIRMED, PaymentStatus.NOT_REQUIRED);

        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(RoleCode.COLLEGE_ADMIN)));
        when(bookingOperations.listCollegeParticipationRequests(eq(ACTOR_ID), any()))
                .thenReturn(new ParticipationRequestPage(List.of(nominated), 1, 0, 10));
        when(bookingOperations.decideCollegeParticipationRequest(
                ACTOR_ID, 31L, ParticipationDecisionAction.NOMINATE, "Recommended by placement cell"))
                .thenReturn(nominated);
        when(bookingOperations.createCollegeBooking(eq(ACTOR_ID), any())).thenReturn(requested);
        when(bookingOperations.listCollegeBookings(eq(ACTOR_ID), any()))
                .thenReturn(new BookingPage(List.of(requested), 1, 0, 10));
        when(bookingOperations.getCollegeBooking(ACTOR_ID, 41L)).thenReturn(requested);
        when(bookingOperations.submitCollegeBookingDraft(ACTOR_ID, 41L)).thenReturn(requested);
        when(bookingOperations.updateCollegeBookingParticipants(ACTOR_ID, 41L, List.of(10L, 11L))).thenReturn(requested);
        when(bookingOperations.cancelCollegeBooking(ACTOR_ID, 41L, "Transport postponed"))
                .thenReturn(sampleBooking(BookingStatus.CANCELLED, PaymentStatus.NOT_REQUIRED));

        mvc.perform(get("/api/v1/college/participation-requests").header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].status").value("NOMINATED"));

        mvc.perform(post("/api/v1/college/participation-requests/31/decision")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"NOMINATE\",\"remarks\":\"Recommended by placement cell\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("NOMINATED"));

        mvc.perform(post("/api/v1/college/bookings")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "opportunityId": 5,
                                  "sessionId": 9,
                                  "departmentName": "Mechanical Engineering",
                                  "participantCount": 2,
                                  "selectedStudentIds": [10, 11],
                                  "submitImmediately": true
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.bookingStatus").value("REQUESTED"));

        mvc.perform(get("/api/v1/college/bookings").header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1));

        mvc.perform(get("/api/v1/college/bookings/41").header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(41));

        mvc.perform(post("/api/v1/college/bookings/41/submit").header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bookingStatus").value("REQUESTED"));

        mvc.perform(put("/api/v1/college/bookings/41/participants")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"selectedStudentIds\":[10,11]}"))
                .andExpect(status().isOk());

        mvc.perform(post("/api/v1/college/bookings/41/cancel")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Transport postponed\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bookingStatus").value("CANCELLED"));

        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(RoleCode.INDUSTRY_ADMIN)));
        when(bookingOperations.listIndustryParticipationRequests(eq(ACTOR_ID), any()))
                .thenReturn(new ParticipationRequestPage(List.of(nominated), 1, 0, 10));
        when(bookingOperations.decideIndustryParticipationRequest(
                ACTOR_ID, 31L, ParticipationDecisionAction.APPROVE, "Eligible for CNC visit"))
                .thenReturn(sampleParticipation(ParticipationStatus.APPROVED));
        when(bookingOperations.listIndustryBookings(eq(ACTOR_ID), any()))
                .thenReturn(new BookingPage(List.of(requested), 1, 0, 10));
        when(bookingOperations.getIndustryBooking(ACTOR_ID, 41L)).thenReturn(requested);
        when(bookingOperations.listIndustrySessionBookings(ACTOR_ID, 9L)).thenReturn(List.of(requested));
        when(bookingOperations.decideIndustryBooking(ACTOR_ID, 41L, BookingDecisionAction.CONFIRM, "Seats confirmed"))
                .thenReturn(confirmed);
        when(bookingOperations.decideIndustryBooking(ACTOR_ID, 41L, BookingDecisionAction.REJECT, "Safety gear shortage"))
                .thenReturn(sampleBooking(BookingStatus.REJECTED, PaymentStatus.NOT_REQUIRED));
        when(bookingOperations.cancelIndustryBooking(ACTOR_ID, 41L, "Plant maintenance"))
                .thenReturn(sampleBooking(BookingStatus.CANCELLED, PaymentStatus.NOT_REQUIRED));

        mvc.perform(get("/api/v1/industry/participation-requests").header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(31));

        mvc.perform(post("/api/v1/industry/participation-requests/31/decision")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"APPROVE\",\"remarks\":\"Eligible for CNC visit\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"));

        mvc.perform(get("/api/v1/industry/bookings").header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(41));

        mvc.perform(get("/api/v1/industry/bookings/41").header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(41));

        mvc.perform(get("/api/v1/industry/sessions/9/bookings").header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].sessionId").value(9));

        mvc.perform(post("/api/v1/industry/bookings/41/confirm")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"remarks\":\"Seats confirmed\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bookingStatus").value("CONFIRMED"));

        mvc.perform(post("/api/v1/industry/bookings/41/decision")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"REJECT\",\"remarks\":\"Safety gear shortage\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bookingStatus").value("REJECTED"));

        mvc.perform(post("/api/v1/industry/bookings/41/cancel")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Plant maintenance\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bookingStatus").value("CANCELLED"));
    }

    @Test
    void rejectsInvalidControllerBodiesWithBadRequest() throws Exception {
        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(RoleCode.STUDENT)));
        mvc.perform(post("/api/v1/student/participation-requests")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"opportunityId\":null}"))
                .andExpect(status().isBadRequest());

        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(RoleCode.COLLEGE_ADMIN)));
        for (String payload : List.of(
                "{\"opportunityId\":5,\"sessionId\":9,\"participantCount\":0}",
                "{\"opportunityId\":5,\"sessionId\":0,\"participantCount\":1}",
                "{\"opportunityId\":5,\"sessionId\":-1,\"participantCount\":1}",
                "{\"opportunityId\":5,\"participantCount\":1}")) {
            mvc.perform(post("/api/v1/college/bookings")
                            .header("Authorization", bearer())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(payload))
                    .andExpect(status().isBadRequest());
        }

        verifyNoInteractions(bookingOperations);
    }

    private static ParticipationRequest sampleParticipation(ParticipationStatus status) {
        return new ParticipationRequest(
                31L, 5L, "Precision CNC Workshop", ExposureType.INDUSTRIAL_VISIT,
                2L, "Edunet Private Limited", 9L, "Morning Batch A",
                "2026-12-20T09:00:00Z", "2026-12-20T12:00:00Z",
                10L, "Aarav Sharma", "aarav@college.edu",
                3L, "VNR College", "Mechanical Engineering", "22ME014",
                "Want hands-on CNC workshop experience.", "Understand production tolerances.",
                null, true, true, status, null, null, null,
                "2026-12-11T10:00:00Z", "2026-12-11T10:05:00Z");
    }

    private static Booking sampleBooking(BookingStatus status, PaymentStatus paymentStatus) {
        return new Booking(
                41L, "EXP-1A2B3C4D5E", 5L, "Precision CNC Workshop", ExposureType.INDUSTRIAL_VISIT,
                2L, "Edunet Private Limited", 3L, "VNR College",
                9L, "Morning Batch A", "2026-12-20T09:00:00Z", "2026-12-20T12:00:00Z",
                30, 2, "Hyderabad Plant 2", 7L, "Mechanical Engineering", 2,
                List.of(new BookingParticipant(10L, "Aarav Sharma", "aarav@college.edu", "22ME014", "Mechanical Engineering", null)),
                PricingType.FREE, new BigDecimal("0.00"), new BigDecimal("0.00"), "INR",
                status, paymentStatus, "3rd year", "Safety shoes mandatory", null,
                null, null, null,
                List.of(new BookingHistoryEntry(1L, 10L, "College Admin", null, "REQUESTED", "Submitted", "2026-12-11T10:00:00Z")),
                "2026-12-11T10:00:00Z", "2026-12-11T10:05:00Z");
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

        @Bean BookingOperations bookingOperations() {
            return mock(BookingOperations.class);
        }

        @Bean StudentBookingController studentBookingController(BookingOperations bookingOperations) {
            return new StudentBookingController(bookingOperations);
        }

        @Bean CollegeBookingController collegeBookingController(BookingOperations bookingOperations) {
            return new CollegeBookingController(bookingOperations);
        }

        @Bean IndustryBookingController industryBookingController(BookingOperations bookingOperations) {
            return new IndustryBookingController(bookingOperations);
        }
    }
}
