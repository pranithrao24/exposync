package com.exposync.certificate;

import com.exposync.auth.AuthService;
import com.exposync.certificate.CertificateModels.*;
import com.exposync.opportunity.OpportunityModels.ExposureType;
import com.exposync.passport.PassportModels.*;
import com.exposync.passport.PassportOperations;
import com.exposync.passport.StudentPassportController;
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
import java.util.Map;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"dev", "test"})
@Import(CredentialControllerTests.Fixtures.class)
class CredentialControllerTests {
    private static final String SESSION = "56d3d00e-2b8a-4e21-9b93-f08f8d9c0999";
    private static final long ACTOR_ID = 10L;

    @Autowired MockMvc mvc;
    @Autowired AccessTokens tokens;
    @Autowired AuthService auth;
    @Autowired PassportOperations passportOperations;
    @Autowired CertificateOperations certificateOperations;

    @BeforeEach
    void resetMocks() {
        reset(auth, passportOperations, certificateOperations);
    }

    @Test
    void protectsAllAuthenticatedCredentialEndpointsAndPermitsExactPublicVerifyRoute() throws Exception {
        mvc.perform(get("/api/v1/student/passport")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/student/passport/exposures")).andExpect(status().isUnauthorized());
        mvc.perform(put("/api/v1/student/passport/preferences")
                .contentType(MediaType.APPLICATION_JSON).content("{\"publicRecipientNameConsent\":true}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/student/certificates/eligibility")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/student/certificates")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/student/certificates/1")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/student/certificates/1/download")).andExpect(status().isUnauthorized());

        mvc.perform(get("/api/v1/college/credentials/exposures")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/college/credentials/summary")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/college/certificates")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/college/certificates/1")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/college/certificates/1/download")).andExpect(status().isUnauthorized());

        mvc.perform(get("/api/v1/industry/certificates/eligibility")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/industry/certificates")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/industry/certificates/summary")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/industry/certificates/1")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/industry/certificates")
                .contentType(MediaType.APPLICATION_JSON).content("{\"bookingParticipantId\":101}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/industry/certificates/1/reissue")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/industry/certificates/1/revoke")
                .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Invalidated evidence\"}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/industry/certificates/1/download")).andExpect(status().isUnauthorized());

        verifyNoInteractions(passportOperations, certificateOperations);

        // Public verification endpoint allows unauthenticated access cleanly
        CertificateVerificationResult publicRes = new CertificateVerificationResult(
                CertificateVerificationOutcome.VALID, "EXP-CERT-2026-AABBCC112233", "Certificate Title",
                "CNC Workshop", ExposureType.PRACTICAL_TRAINING, "Edunet", "VNR College", "A*** M***",
                "2026-12-10T12:00:00Z", "2026-12-11T09:00:00Z", null, CertificateStatus.ISSUED,
                null, null, true, "Certificate authenticity verified.");
        when(certificateOperations.verifyPublic(eq("EXP-CERT-2026-AABBCC112233"), any())).thenReturn(publicRes);
        mvc.perform(get("/api/v1/public/certificates/verify?reference=EXP-CERT-2026-AABBCC112233")
                        .header("X-Forwarded-For", "198.51.100.42"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.outcome").value("VALID"))
                .andExpect(jsonPath("$.recipientLabel").value("A*** M***"));
        org.mockito.Mockito.verify(certificateOperations)
                .verifyPublic("EXP-CERT-2026-AABBCC112233", "127.0.0.1");
    }

    @ParameterizedTest
    @EnumSource(value = RoleCode.class, names = {"STUDENT"}, mode = EnumSource.Mode.EXCLUDE)
    void rejectsNonStudentRolesOnStudentPassportAndCertificateEndpoints(RoleCode role) throws Exception {
        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(role)));
        mvc.perform(get("/api/v1/student/passport").header("Authorization", bearer()))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/student/certificates").header("Authorization", bearer()))
                .andExpect(status().isForbidden());
        verifyNoInteractions(passportOperations, certificateOperations);
    }

    @ParameterizedTest
    @EnumSource(value = RoleCode.class, names = {"COLLEGE_ADMIN", "FACULTY_COORDINATOR"}, mode = EnumSource.Mode.EXCLUDE)
    void rejectsNonCollegeRolesOnCollegeCredentialEndpoints(RoleCode role) throws Exception {
        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(role)));
        mvc.perform(get("/api/v1/college/credentials/exposures").header("Authorization", bearer()))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/college/certificates").header("Authorization", bearer()))
                .andExpect(status().isForbidden());
        verifyNoInteractions(passportOperations, certificateOperations);
    }

    @ParameterizedTest
    @EnumSource(value = RoleCode.class, names = {"INDUSTRY_ADMIN", "INDUSTRY_SUPERVISOR", "INDUSTRY_MENTOR"}, mode = EnumSource.Mode.EXCLUDE)
    void rejectsNonIndustryRolesOnIndustryCertificateEndpoints(RoleCode role) throws Exception {
        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(role)));
        mvc.perform(get("/api/v1/industry/certificates").header("Authorization", bearer()))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/industry/certificates")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bookingParticipantId\":101}"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(passportOperations, certificateOperations);
    }

    @Test
    void endpointsReturnExpectedPayloadsAndPdfHeaders() throws Exception {
        PassportStudentIdentity stuId = new PassportStudentIdentity(
                10L, "Aarav Mechanical", "aarav@college.edu", 1L, "VNR College", 10L, "Mechanical", "22ME001", false);
        PassportSummaryMetrics summary = new PassportSummaryMetrics(
                1, 1, 172, new BigDecimal("2.87"), 180, new BigDecimal("3.00"), 2, 1,
                Map.of(ExposureType.PRACTICAL_TRAINING, 1L));
        StudentPassportResponse passportRes = new StudentPassportResponse(
                stuId, summary, new PassportPage<>(List.of(), 0, 0, 10, 0), List.of(), "2026-12-11T09:00:00Z");
        CertificateRecord cert = new CertificateRecord(
                1L, "EXP-CERT-2026-AABBCC112233", "Certificate of Industrial Exposure",
                101L, 41L, 5L, "CNC Workshop", ExposureType.PRACTICAL_TRAINING, 2L, "Edunet",
                10L, "Aarav Mechanical", "aarav@college.edu", null, 1L, "VNR College",
                10L, "Mechanical", 9L, "Batch A", "2026-12-10T09:00:00Z", "2026-12-10T12:00:00Z",
                180, 172, 1, new BigDecimal("4.67"), new BigDecimal("93.33"), "EXCELLENT",
                "Safety (5/5)", CertificateSource.GENERATED, "2026-12-10T12:00:00Z",
                "2026-12-11T09:00:00Z", null, CertificateStatus.ISSUED, null, null, null,
                "Edunet Admin", null, true, "tok12345",
                "http://localhost:5173/verify-certificate?token=tok12345",
                "data:image/png;base64,abc", true, "Verified", true, true);
        CertificatePdfPayload pdfPayload = new CertificatePdfPayload("ExpoSync-EXP-CERT-2026-AABBCC112233.pdf", "%PDF-1.4\n".getBytes());

        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(RoleCode.STUDENT)));
        when(passportOperations.getStudentPassport(eq(ACTOR_ID), any())).thenReturn(passportRes);
        when(passportOperations.updateStudentPreferences(ACTOR_ID, true)).thenReturn(stuId);
        when(certificateOperations.listStudentCertificates(eq(ACTOR_ID), any()))
                .thenReturn(new CertificatePage<>(List.of(cert), 1, 0, 10, 1));
        when(certificateOperations.downloadStudentCertificatePdf(ACTOR_ID, 1L)).thenReturn(pdfPayload);

        mvc.perform(get("/api/v1/student/passport").header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.summary.totalVerifiedExposures").value(1));
        mvc.perform(put("/api/v1/student/passport/preferences")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"publicRecipientNameConsent\":true}"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/student/certificates").header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].serialNumber").value("EXP-CERT-2026-AABBCC112233"));
        mvc.perform(get("/api/v1/student/certificates/1/download").header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_PDF))
                .andExpect(header().string("Cache-Control", "no-store"));

        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(RoleCode.INDUSTRY_ADMIN)));
        when(certificateOperations.issueCertificate(ACTOR_ID, 101L, null, null, null)).thenReturn(cert);
        when(certificateOperations.revokeCertificate(ACTOR_ID, 1L, "Evidence updated by review"))
                .thenReturn(cert);
        mvc.perform(post("/api/v1/industry/certificates")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bookingParticipantId\":101}"))
                .andExpect(status().isCreated());
        mvc.perform(post("/api/v1/industry/certificates/1/revoke")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Evidence updated by review\"}"))
                .andExpect(status().isOk());
        mvc.perform(post("/api/v1/industry/certificates/1/revoke")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"no\"}"))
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

        @Bean PassportOperations passportOperations() {
            return mock(PassportOperations.class);
        }

        @Bean CertificateOperations certificateOperations() {
            return mock(CertificateOperations.class);
        }

        @Bean StudentPassportController studentPassportController(PassportOperations p) {
            return new StudentPassportController(p);
        }

        @Bean StudentCertificateController studentCertificateController(CertificateOperations c) {
            return new StudentCertificateController(c);
        }

        @Bean CollegeCredentialController collegeCredentialController(PassportOperations p, CertificateOperations c) {
            return new CollegeCredentialController(p, c);
        }

        @Bean IndustryCertificateController industryCertificateController(CertificateOperations c) {
            return new IndustryCertificateController(c);
        }

        @Bean PublicCertificateVerificationController publicCertificateVerificationController(CertificateOperations c) {
            return new PublicCertificateVerificationController(c);
        }
    }
}
