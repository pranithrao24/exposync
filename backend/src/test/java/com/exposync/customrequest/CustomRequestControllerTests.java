package com.exposync.customrequest;

import com.exposync.auth.AuthService;
import com.exposync.customrequest.CustomRequestModels.*;
import com.exposync.opportunity.OpportunityModels.DeliveryMode;
import com.exposync.opportunity.OpportunityModels.ExposureType;
import com.exposync.opportunity.OpportunityModels.PricingType;
import com.exposync.security.AccessTokens;
import com.exposync.user.RoleCode;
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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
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
@Import(CustomRequestControllerTests.Fixtures.class)
class CustomRequestControllerTests {
    private static final String SESSION = "4d1157be-22ef-40f6-9b4a-c4f275c6e711";
    private static final long ACTOR_ID = 10L;

    @Autowired MockMvc mvc;
    @Autowired AccessTokens tokens;
    @Autowired AuthService auth;
    @Autowired CustomRequestOperations customRequestOperations;

    @BeforeEach
    void resetMocks() {
        reset(auth, customRequestOperations);
    }

    @Test
    void rejectsUnauthenticatedAndCrossPortalRequestsAcrossCustomRequestEndpoints() throws Exception {
        mvc.perform(get("/api/v1/college/industries")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/college/custom-requests")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/college/custom-requests")
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/industry/custom-requests")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/industry/custom-requests/1/decision")
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/industry/custom-requests/1/schedule")
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/admin/custom-requests")).andExpect(status().isUnauthorized());

        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(RoleCode.STUDENT)));
        mvc.perform(get("/api/v1/college/industries").header("Authorization", bearer())).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/college/custom-requests").header("Authorization", bearer())).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/industry/custom-requests").header("Authorization", bearer())).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/custom-requests").header("Authorization", bearer())).andExpect(status().isForbidden());

        verifyNoInteractions(customRequestOperations);
    }

    @Test
    void collegeCreatesCustomRequestAndRejectsInvalidPayload() throws Exception {
        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(RoleCode.COLLEGE_ADMIN)));
        when(customRequestOperations.listVerifiedIndustries(ACTOR_ID))
                .thenReturn(List.of(new IndustryOption(2L, "ExpoSync Demo Manufacturing Technologies")));
        when(customRequestOperations.createCollegeRequest(eq(ACTOR_ID), any()))
                .thenReturn(sampleRequest(CustomRequestStatus.SUBMITTED, null, null));

        mvc.perform(get("/api/v1/college/industries").header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("ExpoSync Demo Manufacturing Technologies"));

        mvc.perform(post("/api/v1/college/custom-requests")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "industryId":2,
                                  "title":"Robotics Calibration Cohort",
                                  "exposureType":"PRACTICAL_TRAINING",
                                  "departmentId":1,
                                  "participantCount":25,
                                  "preferredStartDate":"2027-01-15",
                                  "preferredEndDate":"2027-01-20",
                                  "learningObjectives":"Hands-on robotic kinematics and PLC interlock checks."
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.status").value("SUBMITTED"));

        mvc.perform(post("/api/v1/college/custom-requests")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "industryId":2,
                                  "title":"AB",
                                  "exposureType":"PRACTICAL_TRAINING",
                                  "participantCount":0,
                                  "preferredStartDate":"",
                                  "preferredEndDate":"",
                                  "learningObjectives":"short"
                                }
                                """))
                .andExpect(status().isBadRequest());

        verify(customRequestOperations, times(1)).createCollegeRequest(eq(ACTOR_ID), any());
    }

    @Test
    void industryAdminDecidesProposesAndSchedulesAndSupervisorForbiddenToMutate() throws Exception {
        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(RoleCode.INDUSTRY_ADMIN)));
        when(customRequestOperations.decideIndustryRequest(
                ACTOR_ID, 12L, CustomRequestDecisionAction.APPROVE, "Approved for January slot."))
                .thenReturn(sampleRequest(CustomRequestStatus.APPROVED, null, null));
        when(customRequestOperations.scheduleApprovedRequest(eq(ACTOR_ID), eq(12L), any()))
                .thenReturn(sampleRequest(CustomRequestStatus.SCHEDULED, 44L, 88L));

        mvc.perform(post("/api/v1/industry/custom-requests/12/decision")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "action":"APPROVE",
                                  "remarks":"Approved for January slot."
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"));

        mvc.perform(post("/api/v1/industry/custom-requests/12/schedule")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "startAt":"2027-01-18T09:00:00Z",
                                  "endAt":"2027-01-18T16:00:00Z",
                                  "deliveryMode":"ON_SITE",
                                  "location":"Bay 3 Automation Floor",
                                  "capacity":30,
                                  "pricingType":"FREE"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SCHEDULED"))
                .andExpect(jsonPath("$.resultingOpportunityId").value(44))
                .andExpect(jsonPath("$.resultingSessionId").value(88));

        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(RoleCode.INDUSTRY_SUPERVISOR)));
        when(customRequestOperations.decideIndustryRequest(eq(ACTOR_ID), eq(12L), any(), any()))
                .thenThrow(new ResponseStatusException(FORBIDDEN));

        mvc.perform(post("/api/v1/industry/custom-requests/12/decision")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "action":"APPROVE",
                                  "remarks":"Supervisor attempting mutation."
                                }
                                """))
                .andExpect(status().isForbidden());

        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(RoleCode.PLATFORM_ADMIN)));
        when(customRequestOperations.listAdminRequests(eq(ACTOR_ID), any()))
                .thenReturn(new CustomRequestPage(List.of(sampleRequest(CustomRequestStatus.SCHEDULED, 44L, 88L)), 1L, 0, 20));
        mvc.perform(get("/api/v1/admin/custom-requests").header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].resultingSessionId").value(88));
    }

    private static CustomExposureRequest sampleRequest(
            CustomRequestStatus status, Long oppId, Long sessionId) {
        return new CustomExposureRequest(
                12L, 1L, "ExpoSync Demo Institute of Technology",
                2L, "ExpoSync Demo Manufacturing Technologies", "Demo College Admin",
                "Robotics Calibration Cohort", ExposureType.PRACTICAL_TRAINING, null,
                1L, "Computer Science and Engineering", 25,
                "2027-01-15", "2027-01-20",
                "Hands-on robotic kinematics and PLC interlock checks.", null, null,
                status, "Approved for January slot.", "Demo Industry Admin", "2026-12-13T11:00:00Z",
                "2027-01-18T09:00:00Z", "2027-01-18T16:00:00Z",
                DeliveryMode.ON_SITE, "Bay 3 Automation Floor", 30,
                PricingType.FREE, new BigDecimal("0.00"), "INR", null,
                "ACCEPTED", null, "2026-12-13T11:10:00Z",
                oppId, sessionId, sessionId == null ? null : "2026-12-13T11:15:00Z",
                List.of(), "2026-12-13T10:45:00Z", "2026-12-13T11:15:00Z");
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

        @Bean CustomRequestOperations customRequestOperations() {
            return mock(CustomRequestOperations.class);
        }

        @Bean CollegeCustomRequestController collegeCustomRequestController(CustomRequestOperations ops) {
            return new CollegeCustomRequestController(ops);
        }

        @Bean IndustryCustomRequestController industryCustomRequestController(CustomRequestOperations ops) {
            return new IndustryCustomRequestController(ops);
        }

        @Bean AdminCustomRequestController adminCustomRequestController(CustomRequestOperations ops) {
            return new AdminCustomRequestController(ops);
        }
    }
}
