package com.exposync.passport;

import com.exposync.auth.AuthService;
import com.exposync.opportunity.OpportunityModels.ExposureType;
import com.exposync.passport.PassportModels.*;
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
import java.util.Map;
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
@Import(PassportControllerTests.Fixtures.class)
class PassportControllerTests {
    private static final String SESSION = "9e7b1111-2a3b-4c5d-8e9f-001122334455";
    private static final long STUDENT_ID = 10L;

    @Autowired MockMvc mvc;
    @Autowired AccessTokens tokens;
    @Autowired AuthService auth;
    @Autowired PassportOperations passportOperations;

    @BeforeEach
    void resetMocks() {
        reset(auth, passportOperations);
    }

    @Test
    void rejectsUnauthenticatedStudentPassportExportAndShareManagement() throws Exception {
        mvc.perform(get("/api/v1/student/passport/export/pdf")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/student/passport/shares")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/student/passport/shares")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"visibilityScope\":\"MINIMAL_VERIFIED\"}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/student/passport/shares/1/revoke")).andExpect(status().isUnauthorized());
        verifyNoInteractions(passportOperations);
    }

    @ParameterizedTest
    @EnumSource(value = RoleCode.class, names = "STUDENT", mode = EnumSource.Mode.EXCLUDE)
    void rejectsNonStudentRolesOnPassportExportAndShareManagement(RoleCode role) throws Exception {
        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(role)));
        String bearer = bearer();

        mvc.perform(get("/api/v1/student/passport/export/pdf").header("Authorization", bearer))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/student/passport/shares").header("Authorization", bearer))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/student/passport/shares")
                        .header("Authorization", bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"visibilityScope\":\"FULL_PORTFOLIO\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/student/passport/shares/1/revoke")
                        .header("Authorization", bearer))
                .andExpect(status().isForbidden());
        verifyNoInteractions(passportOperations);
    }

    @Test
    void authenticatedStudentCanExportPdfCreateListAndRevokeShares() throws Exception {
        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(RoleCode.STUDENT)));
        when(passportOperations.downloadStudentPassportPdf(STUDENT_ID))
                .thenReturn(new PassportPdfPayload("exposync-exposure-passport.pdf", "%PDF-1.4\n".getBytes()));
        when(passportOperations.createShareLink(eq(STUDENT_ID), any()))
                .thenReturn(new PassportShareCreatedResponse(
                        5L, "exp_ps_sampletoken1234567890",
                        "http://localhost:5173/shared-passport?token=exp_ps_sampletoken1234567890",
                        "exp_ps_samplet...", PassportShareScope.MINIMAL_VERIFIED,
                        "Campus Drive", PassportShareStatus.ACTIVE, true,
                        "2026-12-31T23:59:59Z", "2026-12-13T10:00:00Z", null));
        when(passportOperations.listShareLinks(STUDENT_ID))
                .thenReturn(List.of(new PassportShareSummary(
                        5L, "exp_ps_samplet...", PassportShareScope.MINIMAL_VERIFIED,
                        "Campus Drive", PassportShareStatus.ACTIVE, true,
                        "2026-12-31T23:59:59Z", "2026-12-13T10:00:00Z", null, null, null, 0L)));
        when(passportOperations.revokeShareLink(STUDENT_ID, 5L, "Replaced link"))
                .thenReturn(new PassportShareSummary(
                        5L, "exp_ps_samplet...", PassportShareScope.MINIMAL_VERIFIED,
                        "Campus Drive", PassportShareStatus.REVOKED, false,
                        "2026-12-31T23:59:59Z", "2026-12-13T10:00:00Z",
                        "2026-12-13T10:05:00Z", "Replaced link", null, 0L));

        mvc.perform(get("/api/v1/student/passport/export/pdf").header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_PDF))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Content-Disposition",
                        "attachment; filename=\"exposync-exposure-passport.pdf\""));

        mvc.perform(post("/api/v1/student/passport/shares")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"visibilityScope\":\"MINIMAL_VERIFIED\",\"label\":\"Campus Drive\"}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Referrer-Policy", "no-referrer"))
                .andExpect(jsonPath("$.shareToken").value("exp_ps_sampletoken1234567890"));

        mvc.perform(get("/api/v1/student/passport/shares").header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$[0].maskedToken").value("exp_ps_samplet..."))
                .andExpect(jsonPath("$[0].shareToken").doesNotExist());

        mvc.perform(post("/api/v1/student/passport/shares/5/revoke")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Replaced link\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.status").value("REVOKED"))
                .andExpect(jsonPath("$.active").value(false));
    }

    @Test
    void publicPassportEndpointsEnforceSecurityHeadersAndGenericInvalidTokenResponses() throws Exception {
        PublicPassportResponse validPublic = new PublicPassportResponse(
                PassportShareScope.MINIMAL_VERIFIED,
                "2026-12-31T23:59:59Z",
                "2026-12-13T10:00:00Z",
                new PublicPassportIdentity("J*** V***", false, "ExpoSync College", "CSE"),
                new PassportSummaryMetrics(1, 1, 60, BigDecimal.ONE, 60, BigDecimal.ONE, 1, 1,
                        Map.of(ExposureType.INDUSTRIAL_VISIT, 1L)),
                List.of(),
                List.of(),
                "2026-12-12T10:00:00Z");

        when(passportOperations.viewPublicPassport(eq("exp_ps_valid"), any())).thenReturn(validPublic);
        when(passportOperations.downloadPublicPassportPdf(eq("exp_ps_valid"), any()))
                .thenReturn(new PassportPdfPayload("exposync-shared-exposure-passport.pdf", "%PDF-1.4\n".getBytes()));
        when(passportOperations.viewPublicPassport(eq("exp_ps_revoked"), any()))
                .thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "revoked"));
        when(passportOperations.downloadPublicPassportPdf(eq("exp_ps_revoked"), any()))
                .thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "expired"));

        mvc.perform(get("/api/v1/public/passport?token=exp_ps_valid"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Referrer-Policy", "no-referrer"))
                .andExpect(jsonPath("$.student.studentDisplayName").value("J*** V***"));

        mvc.perform(get("/api/v1/public/passport/pdf?token=exp_ps_valid"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_PDF))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Referrer-Policy", "no-referrer"));

        mvc.perform(get("/api/v1/public/passport?token=exp_ps_revoked"))
                .andExpect(status().isNotFound())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Referrer-Policy", "no-referrer"))
                .andExpect(jsonPath("$.message").value("This shared exposure passport link is invalid or no longer available."));

        mvc.perform(get("/api/v1/public/passport/pdf?token=exp_ps_revoked"))
                .andExpect(status().isNotFound())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Referrer-Policy", "no-referrer"))
                .andExpect(jsonPath("$.message").value("This shared exposure passport link is invalid or no longer available."));

        mvc.perform(get("/api/v1/public/passport?token="))
                .andExpect(status().isBadRequest())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Referrer-Policy", "no-referrer"));
    }

    private String bearer() {
        return "Bearer " + tokens.issue(STUDENT_ID, SESSION, Instant.now());
    }

    private AuthService.Account account(RoleCode role) {
        return new AuthService.Account(STUDENT_ID, 1L, List.of(role), false, true);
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

        @Bean PassportOperations passportOperations() {
            return mock(PassportOperations.class);
        }

        @Bean StudentPassportController studentPassportController(PassportOperations p) {
            return new StudentPassportController(p);
        }

        @Bean PublicPassportController publicPassportController(PassportOperations p) {
            return new PublicPassportController(p);
        }
    }
}
