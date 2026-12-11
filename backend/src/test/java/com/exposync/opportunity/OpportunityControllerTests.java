package com.exposync.opportunity;

import com.exposync.auth.AuthService;
import com.exposync.opportunity.OpportunityModels.*;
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
@Import(OpportunityControllerTests.Fixtures.class)
class OpportunityControllerTests {
    private static final String SESSION = "dcb27a9a-69ce-41b9-a296-230d0761a987";
    private static final long ACTOR_ID = 10L;

    @Autowired MockMvc mvc;
    @Autowired AccessTokens tokens;
    @Autowired AuthService auth;
    @Autowired OpportunityOperations opportunityOperations;

    @BeforeEach
    void resetMocks() {
        reset(auth, opportunityOperations);
    }

    @Test
    void rejectsUnauthenticatedRequestsAcrossAllOpportunityEndpoints() throws Exception {
        mvc.perform(get("/api/v1/industry/opportunities")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/industry/opportunities").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/industry/sessions")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/student/opportunities")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/student/opportunities/1")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/college/opportunities")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/college/opportunities/1")).andExpect(status().isUnauthorized());
        verifyNoInteractions(opportunityOperations);
    }

    @ParameterizedTest
    @EnumSource(value = RoleCode.class, names = {"INDUSTRY_ADMIN", "INDUSTRY_SUPERVISOR", "INDUSTRY_MENTOR"}, mode = EnumSource.Mode.EXCLUDE)
    void rejectsNonIndustryRolesOnIndustryEndpoints(RoleCode role) throws Exception {
        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(role)));
        String bearer = bearer();

        mvc.perform(get("/api/v1/industry/opportunities").header("Authorization", bearer))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/industry/sessions").header("Authorization", bearer))
                .andExpect(status().isForbidden());
        verifyNoInteractions(opportunityOperations);
    }

    @ParameterizedTest
    @EnumSource(value = RoleCode.class, names = {"STUDENT"}, mode = EnumSource.Mode.EXCLUDE)
    void rejectsNonStudentRolesOnStudentDiscoveryEndpoints(RoleCode role) throws Exception {
        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(role)));
        String bearer = bearer();

        mvc.perform(get("/api/v1/student/opportunities").header("Authorization", bearer))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/student/opportunities/1").header("Authorization", bearer))
                .andExpect(status().isForbidden());
        verifyNoInteractions(opportunityOperations);
    }

    @ParameterizedTest
    @EnumSource(value = RoleCode.class, names = {"COLLEGE_ADMIN", "FACULTY_COORDINATOR"}, mode = EnumSource.Mode.EXCLUDE)
    void rejectsNonCollegeRolesOnCollegeDiscoveryEndpoints(RoleCode role) throws Exception {
        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(role)));
        String bearer = bearer();

        mvc.perform(get("/api/v1/college/opportunities").header("Authorization", bearer))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/college/opportunities/1").header("Authorization", bearer))
                .andExpect(status().isForbidden());
        verifyNoInteractions(opportunityOperations);
    }

    @ParameterizedTest
    @EnumSource(ExposureType.class)
    void industryAdminCanCreateOpportunitiesForAllFiveExposureTypes(ExposureType exposureType) throws Exception {
        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(RoleCode.INDUSTRY_ADMIN)));
        Opportunity created = sampleOpportunity(exposureType, OpportunityStatus.DRAFT);
        when(opportunityOperations.createOpportunity(eq(ACTOR_ID), any())).thenReturn(created);

        String body = """
                {
                  "title": "Precision CNC Workshop",
                  "exposureType": "%s",
                  "description": "Hands-on industrial exposure under qualified floor supervision.",
                  "deliveryMode": "ON_SITE",
                  "location": "Hyderabad Plant 2",
                  "pricingType": "FREE",
                  "basePrice": 0,
                  "currency": "INR",
                  "eligibilityCriteria": "3rd year engineering students",
                  "safetyNotes": "Safety shoes mandatory",
                  "status": "DRAFT"
                }
                """.formatted(exposureType.name());

        mvc.perform(post("/api/v1/industry/opportunities")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.exposureType").value(exposureType.name()))
                .andExpect(jsonPath("$.pricingType").value("FREE"))
                .andExpect(jsonPath("$.status").value("DRAFT"));

        verify(opportunityOperations).createOpportunity(eq(ACTOR_ID), any());
    }

    @Test
    void industryAdminCanManageOpportunityStatusAndSessions() throws Exception {
        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(RoleCode.INDUSTRY_ADMIN)));
        Opportunity published = sampleOpportunity(ExposureType.INDUSTRIAL_VISIT, OpportunityStatus.PUBLISHED);
        OpportunitySession session = sampleSession(SessionState.OPEN);
        when(opportunityOperations.updateOpportunityStatus(ACTOR_ID, 5L, OpportunityStatus.PUBLISHED)).thenReturn(published);
        when(opportunityOperations.createSession(eq(ACTOR_ID), eq(5L), any())).thenReturn(session);
        when(opportunityOperations.updateSessionStatus(ACTOR_ID, 5L, 9L, SessionState.OPEN)).thenReturn(session);

        mvc.perform(patch("/api/v1/industry/opportunities/5/status")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"PUBLISHED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PUBLISHED"));

        String sessionBody = """
                {
                  "title": "Morning Batch A",
                  "startAt": "2026-12-20T09:00:00Z",
                  "endAt": "2026-12-20T12:00:00Z",
                  "capacity": 30,
                  "pricingType": "PAID",
                  "price": 500.00,
                  "currency": "INR",
                  "state": "OPEN"
                }
                """;
        mvc.perform(post("/api/v1/industry/opportunities/5/sessions")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(sessionBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(9))
                .andExpect(jsonPath("$.pricingType").value("PAID"))
                .andExpect(jsonPath("$.state").value("OPEN"));

        mvc.perform(patch("/api/v1/industry/opportunities/5/sessions/9/status")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"state\":\"OPEN\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("OPEN"));
    }

    @Test
    void studentAndCollegeDiscoveryReturnPublishedPageAndDetails() throws Exception {
        Opportunity published = sampleOpportunity(ExposureType.PRACTICAL_TRAINING, OpportunityStatus.PUBLISHED);
        OpportunitySession session = sampleSession(SessionState.OPEN);
        OpportunityPage page = new OpportunityPage(List.of(published), 1, 0, 12);
        OpportunityDetails details = new OpportunityDetails(published, List.of(session));

        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(RoleCode.STUDENT)));
        when(opportunityOperations.listPublishedForStudent(eq(ACTOR_ID), any())).thenReturn(page);
        when(opportunityOperations.getPublishedForStudent(ACTOR_ID, 5L)).thenReturn(details);

        mvc.perform(get("/api/v1/student/opportunities?exposureType=PRACTICAL_TRAINING&availability=AVAILABLE_ONLY")
                        .header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.items[0].industryName").value("Edunet Private Limited"))
                .andExpect(jsonPath("$.items[0].availableSessionsCount").value(1))
                .andExpect(jsonPath("$.items[0].nextSessionStartAt").value("2026-12-20T09:00:00Z"));

        mvc.perform(get("/api/v1/student/opportunities/5").header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.opportunity.id").value(5))
                .andExpect(jsonPath("$.sessions[0].id").value(9));

        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(RoleCode.FACULTY_COORDINATOR)));
        when(opportunityOperations.listPublishedForCollege(eq(ACTOR_ID), any())).thenReturn(page);
        when(opportunityOperations.getPublishedForCollege(ACTOR_ID, 5L)).thenReturn(details);

        mvc.perform(get("/api/v1/college/opportunities").header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1));

        mvc.perform(get("/api/v1/college/opportunities/5").header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sessions[0].state").value("OPEN"));
    }

    private static Opportunity sampleOpportunity(ExposureType exposureType, OpportunityStatus status) {
        return new Opportunity(
                5L, 2L, "Edunet Private Limited", "Precision CNC Workshop",
                exposureType, "Hands-on industrial exposure under qualified floor supervision.",
                DeliveryMode.ON_SITE, "Hyderabad Plant 2", PricingType.FREE, new BigDecimal("0.00"),
                "INR", "3rd year engineering students", "Safety shoes mandatory", status,
                1L, 1L, "2026-12-20T09:00:00Z", "2026-12-11T10:00:00Z");
    }

    private static OpportunitySession sampleSession(SessionState state) {
        return new OpportunitySession(
                9L, 5L, "Morning Batch A", "2026-12-20T09:00:00Z", "2026-12-20T12:00:00Z",
                30, 0, PricingType.PAID, new BigDecimal("500.00"), "INR", state);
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

        @Bean OpportunityOperations opportunityOperations() {
            return mock(OpportunityOperations.class);
        }

        @Bean IndustryOpportunityController industryOpportunityController(OpportunityOperations opportunityOperations) {
            return new IndustryOpportunityController(opportunityOperations);
        }

        @Bean OpportunityDiscoveryController opportunityDiscoveryController(OpportunityOperations opportunityOperations) {
            return new OpportunityDiscoveryController(opportunityOperations);
        }
    }
}
