package com.exposync.certificate;

import com.exposync.certificate.CertificateModels.*;
import com.exposync.passport.PassportModels.*;
import com.exposync.passport.PassportOperations;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

@RestController
@Validated
@RequestMapping("/api/v1/college")
@Profile("mysql & !provision-admin")
public class CollegeCredentialController {
    private final PassportOperations passport;
    private final CertificateOperations certificates;

    public CollegeCredentialController(PassportOperations passport, CertificateOperations certificates) {
        this.passport = passport;
        this.certificates = certificates;
    }

    @GetMapping("/credentials/exposures")
    ResponseEntity<CollegeCredentialOverviewResponse> listExposures(
            @RequestParam(defaultValue = "") @Size(max = 160) String search,
            @RequestParam(defaultValue = "") @Size(max = 32) String exposureType,
            @RequestParam(required = false) @Positive Long departmentId,
            @RequestParam(required = false) @Positive Long opportunityId,
            @RequestParam(required = false) @Positive Long sessionId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(passport.listCollegeCredentials(actor(principal), new PassportFilters(
                        search, exposureType, "", departmentId, opportunityId, sessionId, "", "", page, size)));
    }

    @GetMapping("/credentials/summary")
    ResponseEntity<CollegeCredentialSummary> getSummary(JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(passport.getCollegeCredentialSummary(actor(principal)));
    }

    @GetMapping("/certificates")
    ResponseEntity<CertificatePage<CertificateRecord>> listCertificates(
            @RequestParam(defaultValue = "") @Size(max = 160) String search,
            @RequestParam(defaultValue = "") @Size(max = 32) String exposureType,
            @RequestParam(defaultValue = "") @Size(max = 16) String status,
            @RequestParam(required = false) @Positive Long departmentId,
            @RequestParam(required = false) @Positive Long opportunityId,
            @RequestParam(required = false) @Positive Long sessionId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(certificates.listCollegeCertificates(actor(principal), new CertificateFilters(
                        search, exposureType, status, departmentId, opportunityId, sessionId, page, size)));
    }

    @GetMapping("/certificates/{certificateId}")
    ResponseEntity<CertificateRecord> getCertificate(
            @PathVariable @Positive long certificateId,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(certificates.getCollegeCertificate(actor(principal), certificateId));
    }

    @GetMapping("/certificates/{certificateId}/download")
    ResponseEntity<byte[]> downloadCertificate(
            @PathVariable @Positive long certificateId,
            JwtAuthenticationToken principal) {
        return StudentCertificateController.pdfResponse(
                certificates.downloadCollegeCertificatePdf(actor(principal), certificateId));
    }

    private static long actor(JwtAuthenticationToken principal) {
        return Long.parseLong(principal.getName());
    }
}
