package com.exposync.security;

import com.exposync.auth.AuthService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class MaintenanceModeFilterTests {

    @TestConfiguration
    static class Fixtures {
        @Bean
        AuthService authService() {
            return mock(AuthService.class);
        }

        @Bean
        AccessTokens accessTokens() {
            byte[] key = new byte[32];
            new SecureRandom().nextBytes(key);
            return new AccessTokens(Base64.getEncoder().encodeToString(key));
        }

        @Bean
        JdbcClient jdbcClient() {
            return mock(JdbcClient.class);
        }
    }

    @Nested
    @SpringBootTest
    @AutoConfigureMockMvc
    @ActiveProfiles({"dev", "test"})
    @Import(Fixtures.class)
    class DefaultDisabledTests {
        @Autowired
        private MockMvc mvc;

        @Test
        void maintenanceIsDisabledByDefaultAndSecurityBehaviorUnchanged() throws Exception {
            mvc.perform(get("/api/v1/health"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("UP"));

            mvc.perform(get("/api/v1/auth/me"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(header().doesNotExist("Retry-After"));
        }
    }

    @Nested
    @SpringBootTest
    @AutoConfigureMockMvc
    @ActiveProfiles({"dev", "test"})
    @TestPropertySource(properties = "exposync.maintenance.mode=false")
    @Import(Fixtures.class)
    class ExplicitlyDisabledTests {
        @Autowired
        private MockMvc mvc;

        @Test
        void explicitlyDisabledPreservesNormalEndpointsAndSecurity() throws Exception {
            mvc.perform(get("/api/v1/health"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("UP"));

            mvc.perform(get("/api/v1/auth/me"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(header().doesNotExist("Retry-After"));
        }
    }

    @Nested
    @SpringBootTest
    @AutoConfigureMockMvc
    @ActiveProfiles({"dev", "test"})
    @TestPropertySource(properties = "exposync.maintenance.mode=true")
    @Import(Fixtures.class)
    class EnabledMaintenanceTests {
        @Autowired
        private MockMvc mvc;

        @Autowired
        private AuthService authService;

        @Autowired
        private AccessTokens accessTokens;

        @Autowired
        private JdbcClient jdbcClient;

        @BeforeEach
        void resetMocks() {
            reset(authService, jdbcClient);
        }

        @Test
        void healthEndpointsRemainAvailableUnderMaintenance() throws Exception {
            mvc.perform(get("/api/v1/health"))
                    .andExpect(status().isOk())
                    .andExpect(header().doesNotExist("Retry-After"))
                    .andExpect(jsonPath("$.status").value("UP"));

            // In dev/test profile without DataSource, DatabaseReadinessController returns 503 {"status":"DOWN"}
            // without MAINTENANCE_MODE or Retry-After, proving the request passed through the maintenance filter.
            mvc.perform(get("/api/v1/health/db"))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(header().doesNotExist("Retry-After"))
                    .andExpect(jsonPath("$.status").value("DOWN"))
                    .andExpect(jsonPath("$.code").doesNotExist());
        }

        @Test
        void blocksUnauthenticatedAndAuthenticatedRequestsBeforeAuthService() throws Exception {
            String token = accessTokens.issue(1L, "sid-1", Instant.now().plusSeconds(300));

            mvc.perform(get("/api/v1/auth/colleges"))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(header().string("Retry-After", "300"))
                    .andExpect(jsonPath("$.status").value(503))
                    .andExpect(jsonPath("$.code").value("MAINTENANCE_MODE"));

            mvc.perform(get("/api/v1/auth/me")
                            .header("Authorization", "Bearer " + token))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(header().string("Retry-After", "300"))
                    .andExpect(jsonPath("$.code").value("MAINTENANCE_MODE"));

            verifyNoInteractions(authService, jdbcClient);
        }

        @Test
        void blocksAuthBookingRegistrationPublicAndWebhookRoutes() throws Exception {
            mvc.perform(post("/api/v1/auth/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"email\":\"user@example.test\",\"password\":\"secret\"}"))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(header().string("Retry-After", "300"))
                    .andExpect(jsonPath("$.code").value("MAINTENANCE_MODE"));

            mvc.perform(post("/api/v1/auth/refresh"))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(header().string("Retry-After", "300"))
                    .andExpect(jsonPath("$.code").value("MAINTENANCE_MODE"));

            mvc.perform(post("/api/v1/auth/logout"))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.code").value("MAINTENANCE_MODE"));

            mvc.perform(post("/api/v1/auth/register/student")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{}"))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.code").value("MAINTENANCE_MODE"));

            mvc.perform(post("/api/v1/college/bookings")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{}"))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.code").value("MAINTENANCE_MODE"));

            mvc.perform(get("/api/v1/public/certificates/verify").param("code", "CERT-1"))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.code").value("MAINTENANCE_MODE"));

            mvc.perform(get("/api/v1/public/passport").param("token", "tok-1"))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.code").value("MAINTENANCE_MODE"));

            mvc.perform(get("/api/v1/public/passport/pdf").param("token", "tok-1"))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.code").value("MAINTENANCE_MODE"));

            mvc.perform(post("/api/v1/payments/webhooks/razorpay")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{}"))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.code").value("MAINTENANCE_MODE"));

            verifyNoInteractions(authService, jdbcClient);
        }

        @Test
        void blocksAllHttpMethodsOnBusinessAndHealthPaths() throws Exception {
            mvc.perform(get("/api/v1/college/opportunities"))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.code").value("MAINTENANCE_MODE"));
            mvc.perform(post("/api/v1/college/opportunities"))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.code").value("MAINTENANCE_MODE"));
            mvc.perform(put("/api/v1/college/bookings/1"))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.code").value("MAINTENANCE_MODE"));
            mvc.perform(patch("/api/v1/college/bookings/1"))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.code").value("MAINTENANCE_MODE"));
            mvc.perform(delete("/api/v1/college/bookings/1"))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.code").value("MAINTENANCE_MODE"));
            mvc.perform(post("/api/v1/health"))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.code").value("MAINTENANCE_MODE"));

            verifyNoInteractions(authService, jdbcClient);
        }

        @ParameterizedTest
        @ValueSource(strings = {
                "/api/v1/health/",
                "/api/v1/health/db/",
                "/api/v1/health/db/extra",
                "/api/v1/healthcheck",
                "/api/v1/health;jsessionid=abc",
                "/api/v1/health/../auth/colleges"
        })
        void similarLookingHealthPathsCannotBypassMaintenance(String path) throws Exception {
            mvc.perform(get(path))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(header().string("Retry-After", "300"))
                    .andExpect(jsonPath("$.code").value("MAINTENANCE_MODE"));

            verifyNoInteractions(authService, jdbcClient);
        }
    }
}
