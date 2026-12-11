package com.exposync.subscription;

import com.exposync.auth.AuthService;
import com.exposync.booking.BookingModels.PaymentStatus;
import com.exposync.security.AccessTokens;
import com.exposync.subscription.SubscriptionModels.*;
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
import org.springframework.http.HttpStatus;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"dev", "test"})
@Import(SubscriptionControllerTests.Fixtures.class)
class SubscriptionControllerTests {
    private static final String SESSION = "7a1d84e9-1c23-49b0-a82c-10a6bf8d2c19";
    private static final long ACTOR_ID = 10L;

    @Autowired MockMvc mvc;
    @Autowired AccessTokens tokens;
    @Autowired AuthService auth;
    @Autowired SubscriptionOperations subscriptionOperations;

    @BeforeEach
    void resetMocks() {
        reset(auth, subscriptionOperations);
    }

    @Test
    void rejectsUnauthenticatedRequestsAcrossAllSubscriptionEndpoints() throws Exception {
        mvc.perform(get("/api/v1/admin/subscription-plans")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/admin/subscription-plans")
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isUnauthorized());
        mvc.perform(put("/api/v1/admin/subscription-plans/1")
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isUnauthorized());
        mvc.perform(patch("/api/v1/admin/subscription-plans/1/status")
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/admin/subscriptions")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/admin/subscriptions/summary")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/admin/subscriptions/1")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/admin/subscriptions/1/action")
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isUnauthorized());

        mvc.perform(get("/api/v1/college/subscription/plans")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/college/subscription")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/college/subscription/entitlements")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/college/subscription/change")
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/college/subscription/cancel")
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/college/subscription/payments")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/college/subscription/1/payments/initiate")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/college/subscription/payments/1/verify")
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isUnauthorized());

        mvc.perform(get("/api/v1/industry/subscription/plans")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/industry/subscription")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/industry/subscription/entitlements")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/industry/subscription/change")
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/industry/subscription/cancel")
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/industry/subscription/payments")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/industry/subscription/1/payments/initiate")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/industry/subscription/payments/1/verify")
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isUnauthorized());

        verifyNoInteractions(subscriptionOperations);
    }

    @ParameterizedTest
    @EnumSource(value = RoleCode.class, names = {"PLATFORM_ADMIN"}, mode = EnumSource.Mode.EXCLUDE)
    void rejectsNonPlatformAdminRolesOnAdminSubscriptionEndpoints(RoleCode role) throws Exception {
        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(role)));
        String bearer = bearer();

        mvc.perform(get("/api/v1/admin/subscription-plans").header("Authorization", bearer))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/admin/subscription-plans").header("Authorization", bearer)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"DEMO\",\"name\":\"Demo\",\"audience\":\"BOTH\",\"billingInterval\":\"FREE_TIER\",\"freeTier\":true}"))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/subscriptions").header("Authorization", bearer))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/admin/subscriptions/1/action").header("Authorization", bearer)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"action\":\"ACTIVATE\",\"reason\":\"Blocked\"}"))
                .andExpect(status().isForbidden());

        verifyNoInteractions(subscriptionOperations);
    }

    @ParameterizedTest
    @EnumSource(value = RoleCode.class, names = {"COLLEGE_ADMIN", "FACULTY_COORDINATOR"}, mode = EnumSource.Mode.EXCLUDE)
    void rejectsNonCollegeRolesOnCollegeSubscriptionEndpoints(RoleCode role) throws Exception {
        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(role)));
        String bearer = bearer();

        mvc.perform(get("/api/v1/college/subscription").header("Authorization", bearer))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/college/subscription/change").header("Authorization", bearer)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"action\":\"ACTIVATE\",\"planId\":1}"))
                .andExpect(status().isForbidden());

        verifyNoInteractions(subscriptionOperations);
    }

    @ParameterizedTest
    @EnumSource(value = RoleCode.class, names = {"INDUSTRY_ADMIN", "INDUSTRY_SUPERVISOR", "INDUSTRY_MENTOR"}, mode = EnumSource.Mode.EXCLUDE)
    void rejectsNonIndustryRolesOnIndustrySubscriptionEndpoints(RoleCode role) throws Exception {
        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(role)));
        String bearer = bearer();

        mvc.perform(get("/api/v1/industry/subscription").header("Authorization", bearer))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/industry/subscription/change").header("Authorization", bearer)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"action\":\"ACTIVATE\",\"planId\":3}"))
                .andExpect(status().isForbidden());

        verifyNoInteractions(subscriptionOperations);
    }

    @Test
    void platformAdminCreatesUpdatesTogglesPlansAndAdministersSubscriptions() throws Exception {
        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(RoleCode.PLATFORM_ADMIN)));
        SubscriptionPlanRecord plan = samplePlan(5L, "COLLEGE_ANNUAL_DEMO", true);
        when(subscriptionOperations.createAdminPlan(eq(ACTOR_ID), any())).thenReturn(plan);
        when(subscriptionOperations.setAdminPlanActive(ACTOR_ID, 5L, false, "Retired"))
                .thenReturn(new SubscriptionPlanRecord(5L, "COLLEGE_ANNUAL_DEMO", "College Annual",
                        null, PlanAudience.COLLEGE, new BigDecimal("9999.00"), "INR", BillingInterval.YEARLY,
                        12, false, 0, false, List.of("Feature A"), null, 200, 30,
                        "2026-12-11T10:00:00Z", "2026-12-11T10:05:00Z"));
        when(subscriptionOperations.getAdminSummary())
                .thenReturn(new SubscriptionAdminSummary(4, 2, 0, 1, 1, 0, 2, 2, 1, 1));
        when(subscriptionOperations.administerSubscription(ACTOR_ID, 12L, AdminSubscriptionAction.SUSPEND, "Policy breach"))
                .thenReturn(sampleSubscription(12L, OrganizationKind.COLLEGE, SubscriptionStatus.CANCELLED));

        mvc.perform(post("/api/v1/admin/subscription-plans")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "code": "COLLEGE_ANNUAL_DEMO",
                                  "name": "College Annual",
                                  "audience": "COLLEGE",
                                  "priceAmount": 9999.00,
                                  "currency": "INR",
                                  "billingInterval": "YEARLY",
                                  "durationMonths": 12,
                                  "freeTier": false,
                                  "maxBookingsPerMonth": 200,
                                  "maxStaffSeats": 30,
                                  "features": ["Feature A"]
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("COLLEGE_ANNUAL_DEMO"));

        mvc.perform(patch("/api/v1/admin/subscription-plans/5/status")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"active\":false,\"reason\":\"Retired\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false));

        mvc.perform(get("/api/v1/admin/subscriptions/summary")
                        .header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalActive").value(2));

        mvc.perform(post("/api/v1/admin/subscriptions/12/action")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"SUSPEND\",\"reason\":\"Policy breach\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
    }

    @Test
    void validatesBadRequestsAndReturnsProperStatusCodesOnAdminEndpoints() throws Exception {
        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(RoleCode.PLATFORM_ADMIN)));
        mvc.perform(post("/api/v1/admin/subscription-plans")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"A\",\"name\":\"\",\"audience\":\"COLLEGE\",\"billingInterval\":\"MONTHLY\",\"freeTier\":false}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/admin/subscriptions/12/action")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"ACTIVATE\",\"reason\":\"   \"}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(subscriptionOperations);
    }

    @Test
    void collegeAndIndustrySubscriptionsSupportActivationPaymentsAndReadOnlyStaff() throws Exception {
        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(RoleCode.COLLEGE_ADMIN)));
        OrganizationSubscriptionRecord activeCollege = sampleSubscription(11L, OrganizationKind.COLLEGE, SubscriptionStatus.ACTIVE);
        when(subscriptionOperations.changeCollegeSubscription(ACTOR_ID, SubscriptionChangeAction.ACTIVATE, 1L))
                .thenReturn(activeCollege);

        mvc.perform(post("/api/v1/college/subscription/change")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"ACTIVATE\",\"planId\":1}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        when(subscriptionOperations.initiateCollegePayment(ACTOR_ID, 12L))
                .thenThrow(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                        "Razorpay Test Mode credentials are not configured."));
        mvc.perform(post("/api/v1/college/subscription/12/payments/initiate")
                        .header("Authorization", bearer()))
                .andExpect(status().isServiceUnavailable());

        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(RoleCode.INDUSTRY_MENTOR)));
        when(subscriptionOperations.getIndustryEntitlements(ACTOR_ID))
                .thenReturn(new SubscriptionEntitlementSummary(
                        8L, "Acme Robotics", OrganizationKind.INDUSTRY, SubscriptionStatus.ACTIVE,
                        "INDUSTRY_FREE_STARTER", "Industry Free Initial Tier", true, true,
                        List.of("Publish opportunities"), 2, null, null, null, 3, null,
                        "2026-12-11T10:00:00Z", null, "Free initial policy"));
        mvc.perform(get("/api/v1/industry/subscription/entitlements")
                        .header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.freeInitialAccess").value(true));

        when(subscriptionOperations.verifyIndustryPayment(eq(ACTOR_ID), eq(99L), any()))
                .thenReturn(new SubscriptionTransactionRecord(
                        99L, "SUBPAY-1", 15L, "SUB-1", 8L, "Acme Robotics", OrganizationKind.INDUSTRY,
                        "Industry Pro Monthly (Demo)", new BigDecimal("2499.00"), 249900L, "INR",
                        SubscriptionStatus.ACTIVE, PaymentStatus.SUCCEEDED, "RAZORPAY_TEST", "rzp_test_demo",
                        "order_1", "pay_1", 1, null, false, null, true, "Acme Admin",
                        "2026-12-11T10:01:00Z", "2026-12-11T10:01:00Z", "2026-12-11T10:00:00Z",
                        "2026-12-11T10:01:00Z", List.of()));
        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(RoleCode.INDUSTRY_ADMIN)));
        mvc.perform(post("/api/v1/industry/subscription/payments/99/verify")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"providerOrderId\":\"order_1\",\"providerPaymentId\":\"pay_1\",\"providerSignature\":\"sig_1\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentStatus").value("SUCCEEDED"));
    }

    private String bearer() {
        return "Bearer " + tokens.issue(ACTOR_ID, SESSION, Instant.now().plusSeconds(300));
    }

    private static AuthService.Account account(RoleCode role) {
        return new AuthService.Account(ACTOR_ID, 3L, List.of(role), true, true);
    }

    private static SubscriptionPlanRecord samplePlan(long id, String code, boolean active) {
        return new SubscriptionPlanRecord(
                id, code, "College Annual", "Annual demo", PlanAudience.COLLEGE,
                new BigDecimal("9999.00"), "INR", BillingInterval.YEARLY, 12, false, 0, active,
                List.of("Feature A"), null, 200, 30,
                "2026-12-11T10:00:00Z", "2026-12-11T10:00:00Z");
    }

    private static OrganizationSubscriptionRecord sampleSubscription(long id, OrganizationKind kind, SubscriptionStatus status) {
        return new OrganizationSubscriptionRecord(
                id, "SUB-000" + id, 3L, "Org Name", kind, 1L, "CODE", "Starter Plan", status,
                "2026-12-11T10:00:00Z", null, null, true, BigDecimal.ZERO.setScale(2), "INR",
                BillingInterval.FREE_TIER, kind == OrganizationKind.INDUSTRY ? 1 : null, null,
                kind == OrganizationKind.COLLEGE ? 2 : null, null, 1, null, null, null,
                "2026-12-11T10:00:00Z");
    }

    @TestConfiguration
    static class Fixtures {
        @Bean AuthService authService() { return mock(AuthService.class); }
        @Bean SubscriptionOperations subscriptionOperations() { return mock(SubscriptionOperations.class); }
        @Bean AdminSubscriptionController adminSubscriptionController(SubscriptionOperations ops) {
            return new AdminSubscriptionController(ops);
        }
        @Bean CollegeSubscriptionController collegeSubscriptionController(SubscriptionOperations ops) {
            return new CollegeSubscriptionController(ops);
        }
        @Bean IndustrySubscriptionController industrySubscriptionController(SubscriptionOperations ops) {
            return new IndustrySubscriptionController(ops);
        }
        @Bean AccessTokens accessTokens() {
            byte[] secret = new byte[32];
            new SecureRandom().nextBytes(secret);
            return new AccessTokens(Base64.getEncoder().encodeToString(secret));
        }
    }
}
