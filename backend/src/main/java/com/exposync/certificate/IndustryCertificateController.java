package com.exposync.certificate;

import com.exposync.certificate.CertificateModels.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

@RestController
@Validated
@RequestMapping("/api/v1/industry/certificates")
@Profile("mysql & !provision-admin")
public class IndustryCertificateController {
    private final CertificateOperations certificates;

    public IndustryCertificateController(CertificateOperations certificates) {
        this.certificates = certificates;
    }

    @GetMapping("/eligibility")
    ResponseEntity<CertificatePage<CertificateEligibilityRecipient>> listEligibility(
            @RequestParam(defaultValue = "") @Size(max = 160) String search,
            @RequestParam(defaultValue = "") @Size(max = 32) String exposureType,
            @RequestParam(required = false) @Positive Long opportunityId,
            @RequestParam(required = false) @Positive Long sessionId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(certificates.listIndustryEligibility(actor(principal), new CertificateFilters(
                        search, exposureType, "", null, opportunityId, sessionId, page, size)));
    }

    @GetMapping
    ResponseEntity<CertificatePage<CertificateRecord>> listCertificates(
            @RequestParam(defaultValue = "") @Size(max = 160) String search,
            @RequestParam(defaultValue = "") @Size(max = 32) String exposureType,
            @RequestParam(defaultValue = "") @Size(max = 16) String status,
            @RequestParam(required = false) @Positive Long opportunityId,
            @RequestParam(required = false) @Positive Long sessionId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(certificates.listIndustryCertificates(actor(principal), new CertificateFilters(
                        search, exposureType, status, null, opportunityId, sessionId, page, size)));
    }

    @GetMapping("/summary")
    ResponseEntity<CertificateSummaryMetrics> getSummary(
            @RequestParam(required = false) @Positive Long opportunityId,
            @RequestParam(required = false) @Positive Long sessionId,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(certificates.getIndustrySummary(actor(principal), opportunityId, sessionId));
    }

    @GetMapping("/{certificateId}")
    ResponseEntity<CertificateRecord> getCertificate(
            @PathVariable @Positive long certificateId,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(certificates.getIndustryCertificate(actor(principal), certificateId));
    }

    @PostMapping
    ResponseEntity<CertificateRecord> issueCertificate(
            @Valid @RequestBody IssueCertificateRequest body,
            JwtAuthenticationToken principal) {
        CertificateRecord created = certificates.issueCertificate(
                actor(principal), body.bookingParticipantId(), body.title(), body.notes(), body.expiresAt());
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore()).body(created);
    }

    @PostMapping("/{certificateId}/reissue")
    ResponseEntity<CertificateRecord> reissueCertificate(
            @PathVariable @Positive long certificateId,
            @Valid @RequestBody(required = false) ReissueCertificateRequest body,
            JwtAuthenticationToken principal) {
        CertificateRecord reissued = certificates.reissueCertificate(
                actor(principal), certificateId, body == null ? null : body.title(), body == null ? null : body.notes());
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore()).body(reissued);
    }

    @PostMapping("/{certificateId}/revoke")
    ResponseEntity<CertificateRecord> revokeCertificate(
            @PathVariable @Positive long certificateId,
            @Valid @RequestBody RevokeCertificateRequest body,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(certificates.revokeCertificate(actor(principal), certificateId, body.reason()));
    }

    @GetMapping("/{certificateId}/download")
    ResponseEntity<byte[]> downloadCertificate(
            @PathVariable @Positive long certificateId,
            JwtAuthenticationToken principal) {
        return StudentCertificateController.pdfResponse(
                certificates.downloadIndustryCertificatePdf(actor(principal), certificateId));
    }

    private static long actor(JwtAuthenticationToken principal) {
        return Long.parseLong(principal.getName());
    }

    public record IssueCertificateRequest(
            @NotNull @Positive Long bookingParticipantId,
            @Size(min = 3, max = 160) String title,
            @Size(max = 500) String notes,
            @Size(max = 40) String expiresAt) {}

    public record ReissueCertificateRequest(
            @Size(min = 3, max = 160) String title,
            @Size(max = 500) String notes) {}

    public record RevokeCertificateRequest(@NotBlank @Size(min = 5, max = 500) String reason) {}
}
