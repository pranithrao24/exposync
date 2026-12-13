package com.exposync;

import com.exposync.auth.AuthController;
import com.exposync.auth.AuthService;
import com.exposync.auth.IdentityAccounts;
import com.exposync.auth.PortalController;
import com.exposync.security.AccessTokens;
import com.exposync.user.RoleCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockCookie;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Optional;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"dev", "test"})
@Import(AuthSecurityTests.Fixtures.class)
class AuthSecurityTests {
    private static final String SESSION = "dcb27a9a-69ce-41b9-a296-230d0761a987";
    private static final String LOGIN = """
            {"email":"reader@example.test","password":"fixture-passphrase"}
            """;
    @Autowired MockMvc mvc;
    @Autowired AccessTokens tokens;
    @Autowired AuthService auth;
    @Autowired IdentityAccounts identity;

    @BeforeEach
    void resetMocks() {
        reset(auth, identity);
    }

    @ParameterizedTest
    @CsvSource({"STUDENT,student", "COLLEGE_ADMIN,college", "FACULTY_COORDINATOR,college",
            "INDUSTRY_ADMIN,industry", "INDUSTRY_SUPERVISOR,industry", "INDUSTRY_MENTOR,industry",
            "PLATFORM_ADMIN,admin"})
    void eachRoleCanAccessOnlyItsPortal(RoleCode role, String allowed) throws Exception {
        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(role)));
        String bearer = bearer();
        for (String portal : List.of("student", "college", "industry", "admin")) {
            mvc.perform(get("/api/v1/portals/" + portal).header("Authorization", bearer))
                    .andExpect(status().is(allowed.equals(portal) ? 200 : 403));
        }
    }

    @Test
    void rejectsMissingExpiredTamperedAndRevokedAccess() throws Exception {
        String url = "/api/v1/portals/student";
        mvc.perform(get(url)).andExpect(status().isUnauthorized());
        String expired = tokens.issue(10, SESSION, Instant.now().minusSeconds(600));
        mvc.perform(get(url).header("Authorization", "Bearer " + expired)).andExpect(status().isUnauthorized());
        mvc.perform(get(url).header("Authorization", bearer() + "X")).andExpect(status().isUnauthorized());
        verifyNoInteractions(auth);
        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.empty());
        mvc.perform(get(url).header("Authorization", bearer())).andExpect(status().isUnauthorized());
    }

    @Test
    void loginRequiresCsrfHeaderAndPendingAccountReceivesNoTokens() throws Exception {
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content(LOGIN))
                .andExpect(status().isForbidden());
        verifyNoInteractions(auth);
        when(auth.login("reader@example.test", "fixture-passphrase")).thenReturn(Optional.empty());
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content(LOGIN)
                        .header("X-ExpoSync-Auth", "1"))
                .andExpect(status().isUnauthorized()).andExpect(header().doesNotExist("Set-Cookie"));
    }

    @Test
    void administrativeDataAndActionsRequirePlatformAdmin() throws Exception {
        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(RoleCode.COLLEGE_ADMIN)));
        for (String path : List.of("/admin/overview", "/admin/users/1", "/admin/audit", "/admin/organizations/1/documents/2",
                "/admin/subscription-plans", "/admin/subscriptions", "/admin/subscriptions/summary", "/admin/subscriptions/1")) {
            mvc.perform(get("/api/v1" + path)).andExpect(status().isUnauthorized());
            mvc.perform(get("/api/v1" + path).header("Authorization", bearer())).andExpect(status().isForbidden());
        }
        mvc.perform(post("/api/v1/admin/organizations/1/decision").header("Authorization", bearer())
                .contentType(MediaType.APPLICATION_JSON).content("{\"action\":\"APPROVE\",\"reason\":\"Fixture\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void studentDashboardRoutesRequireStudentRole() throws Exception {
        for (String path : List.of("/api/v1/student/overview", "/api/v1/student/profile",
                "/api/v1/student/opportunities", "/api/v1/student/opportunities/1",
                "/api/v1/student/participation-requests", "/api/v1/student/participation-requests/approved",
                "/api/v1/student/bookings", "/api/v1/student/bookings/1",
                "/api/v1/student/payments", "/api/v1/student/bookings/1/payment",
                "/api/v1/student/attendance", "/api/v1/student/attendance/1",
                "/api/v1/student/assessments", "/api/v1/student/assessments/1", "/api/v1/student/skills",
                "/api/v1/student/passport", "/api/v1/student/passport/exposures",
                "/api/v1/student/certificates", "/api/v1/student/certificates/eligibility",
                "/api/v1/student/messages/conversations", "/api/v1/student/messages/recipients", "/api/v1/student/messages/unread-count",
                "/api/v1/student/reviews", "/api/v1/student/reviews/eligible")) {
            mvc.perform(get(path)).andExpect(status().isUnauthorized());
            for (RoleCode role : List.of(RoleCode.COLLEGE_ADMIN, RoleCode.FACULTY_COORDINATOR,
                    RoleCode.INDUSTRY_ADMIN, RoleCode.INDUSTRY_SUPERVISOR, RoleCode.INDUSTRY_MENTOR,
                    RoleCode.PLATFORM_ADMIN)) {
                when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(role)));
                mvc.perform(get(path).header("Authorization", bearer())).andExpect(status().isForbidden());
            }
            when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(RoleCode.STUDENT)));
            mvc.perform(get(path).header("Authorization", bearer())).andExpect(status().isNotFound());
        }
    }

    @Test
    void collegeDashboardRoutesRequireACollegeRole() throws Exception {
        for (String path : List.of("/api/v1/college/overview", "/api/v1/college/opportunities",
                "/api/v1/college/opportunities/1", "/api/v1/college/participation-requests",
                "/api/v1/college/bookings", "/api/v1/college/bookings/1",
                "/api/v1/college/payments", "/api/v1/college/bookings/1/payment",
                "/api/v1/college/attendance", "/api/v1/college/bookings/1/attendance",
                "/api/v1/college/assessments", "/api/v1/college/assessments/1",
                "/api/v1/college/bookings/1/assessments",
                "/api/v1/college/credentials/exposures", "/api/v1/college/credentials/summary",
                "/api/v1/college/certificates",
                "/api/v1/college/messages/conversations", "/api/v1/college/messages/recipients", "/api/v1/college/messages/unread-count",
                "/api/v1/college/reviews",
                "/api/v1/college/subscription", "/api/v1/college/subscription/plans",
                "/api/v1/college/subscription/entitlements", "/api/v1/college/subscription/payments")) {
            mvc.perform(get(path)).andExpect(status().isUnauthorized());
            when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(RoleCode.STUDENT)));
            mvc.perform(get(path).header("Authorization", bearer())).andExpect(status().isForbidden());
            when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(RoleCode.COLLEGE_ADMIN)));
            mvc.perform(get(path).header("Authorization", bearer())).andExpect(status().isNotFound());
            when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(RoleCode.FACULTY_COORDINATOR)));
            mvc.perform(get(path).header("Authorization", bearer())).andExpect(status().isNotFound());
        }
    }

    @Test
    void industryDashboardRoutesRequireAnIndustryRole() throws Exception {
        for (String path : List.of("/api/v1/industry/overview", "/api/v1/industry/opportunities",
                "/api/v1/industry/sessions", "/api/v1/industry/participation-requests",
                "/api/v1/industry/bookings", "/api/v1/industry/bookings/1",
                "/api/v1/industry/sessions/1/bookings",
                "/api/v1/industry/payments", "/api/v1/industry/bookings/1/payment",
                "/api/v1/industry/attendance/roster", "/api/v1/industry/sessions/1/attendance",
                "/api/v1/industry/assessments", "/api/v1/industry/assessments/1",
                "/api/v1/industry/assessments/candidates", "/api/v1/industry/sessions/1/assessments/summary",
                "/api/v1/industry/certificates", "/api/v1/industry/certificates/eligibility",
                "/api/v1/industry/messages/conversations", "/api/v1/industry/messages/recipients", "/api/v1/industry/messages/unread-count",
                "/api/v1/industry/reviews",
                "/api/v1/industry/subscription", "/api/v1/industry/subscription/plans",
                "/api/v1/industry/subscription/entitlements", "/api/v1/industry/subscription/payments")) {
            mvc.perform(get(path)).andExpect(status().isUnauthorized());
            when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(RoleCode.STUDENT)));
            mvc.perform(get(path).header("Authorization", bearer())).andExpect(status().isForbidden());
            for (RoleCode role : List.of(RoleCode.INDUSTRY_ADMIN, RoleCode.INDUSTRY_SUPERVISOR, RoleCode.INDUSTRY_MENTOR)) {
                when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(role)));
                mvc.perform(get(path).header("Authorization", bearer())).andExpect(status().isNotFound());
            }
        }
        mvc.perform(get("/api/v1/public/certificates/verify?reference=EXP-CERT-TEST")).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/notifications/summary")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/messages/conversations/1")).andExpect(status().isUnauthorized());
        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(RoleCode.PLATFORM_ADMIN)));
        mvc.perform(get("/api/v1/messages/conversations/1").header("Authorization", bearer())).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/opportunities/1/reviews").header("Authorization", bearer())).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/reviews").header("Authorization", bearer())).andExpect(status().isNotFound());
    }

    @Test
    void authenticatedAccountReturnsOnlySafeAuthenticationMetadata() throws Exception {
        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(
                new AuthService.Account(10, 4L, List.of(RoleCode.STUDENT), true, false)));
        mvc.perform(get("/api/v1/auth/me")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/auth/me").header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().json("""
                        {"id":10,"organizationId":4,"roles":["STUDENT"],"googleLinked":true,"passwordAvailable":false}
                        """, org.springframework.test.json.JsonCompareMode.STRICT));
    }

    @Test
    void refreshUsesHttpOnlyCookieAndLogoutRevokesIt() throws Exception {
        when(auth.refresh("previous")).thenReturn(Optional.of(new AuthService.Session("access", "rotated", account(RoleCode.STUDENT), 600)));
        mvc.perform(post("/api/v1/auth/refresh").cookie(new MockCookie("exposync_refresh", "previous")))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/auth/refresh").header("X-ExpoSync-Auth", "1")
                        .cookie(new MockCookie("exposync_refresh", "previous")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.accessToken").value("access"))
                .andExpect(jsonPath("$.refreshToken").doesNotExist())
                .andExpect(jsonPath("$.account.googleLinked").value(false))
                .andExpect(jsonPath("$.account.passwordAvailable").value(true))
                .andExpect(header().string("Set-Cookie", containsString("HttpOnly")))
                .andExpect(header().string("Set-Cookie", containsString("SameSite=Strict")));
        mvc.perform(post("/api/v1/auth/logout").header("X-ExpoSync-Auth", "1")
                        .cookie(new MockCookie("exposync_refresh", "rotated")))
                .andExpect(status().isNoContent()).andExpect(header().string("Set-Cookie", containsString("Max-Age=0")));
        verify(auth).logout("rotated");
    }

    @Test
    void registrationEndpointAssignsOnlyItsOwnRole() throws Exception {
        String body = """
                {"email":"reader@example.test","password":"fixture-passphrase","displayName":"Student",
                "collegeId":4,"role":"PLATFORM_ADMIN","status":"ACTIVE"}
                """;
        mvc.perform(post("/api/v1/auth/register/student").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isAccepted());
        verify(identity).register(RoleCode.STUDENT, "reader@example.test", "fixture-passphrase", "Student", 4L, null);
        mvc.perform(post("/api/v1/auth/register/admin").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isNotFound());
    }

    @Test
    void rejectsCredentialedCorsPreflightFromAnUntrustedOrigin() throws Exception {
        mvc.perform(options("/api/v1/auth/refresh").header("Origin", "https://example.test")
                        .header("Access-Control-Request-Method", "POST").header("Access-Control-Request-Headers", "X-ExpoSync-Auth"))
                .andExpect(status().isForbidden()).andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }

    private String bearer() {
        return "Bearer " + tokens.issue(10, SESSION, Instant.now());
    }

    private AuthService.Account account(RoleCode role) {
        return new AuthService.Account(10, 4L, List.of(role), false, true);
    }

    @TestConfiguration
    static class Fixtures {
        @Bean AccessTokens testTokens() {
            byte[] key = new byte[32];
            new SecureRandom().nextBytes(key);
            return new AccessTokens(Base64.getEncoder().encodeToString(key));
        }
        @Bean AuthService authService() { return mock(AuthService.class); }
        @Bean IdentityAccounts identityAccounts() { return mock(IdentityAccounts.class); }
        @Bean AuthController authController(AuthService auth, IdentityAccounts identity, Environment env) {
            return new AuthController(auth, identity, mock(JdbcClient.class), env);
        }
        @Bean PortalController portalController() { return new PortalController(); }
    }
}
