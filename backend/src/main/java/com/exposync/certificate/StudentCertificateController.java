package com.exposync.certificate;

import com.exposync.certificate.CertificateModels.*;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.context.annotation.Profile;
import org.springframework.http.*;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@Validated
@RequestMapping("/api/v1/student/certificates")
@Profile("mysql & !provision-admin")
public class StudentCertificateController {
    private final CertificateOperations certificates;

    public StudentCertificateController(CertificateOperations certificates) {
        this.certificates = certificates;
    }

    @GetMapping("/eligibility")
    ResponseEntity<List<CertificateEligibilityRecipient>> listEligibility(JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(certificates.listStudentEligibility(actor(principal)));
    }

    @GetMapping
    ResponseEntity<CertificatePage<CertificateRecord>> listCertificates(
            @RequestParam(defaultValue = "") @Size(max = 160) String search,
            @RequestParam(defaultValue = "") @Size(max = 32) String exposureType,
            @RequestParam(defaultValue = "") @Size(max = 16) String status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(certificates.listStudentCertificates(actor(principal), new CertificateFilters(
                        search, exposureType, status, null, null, null, page, size)));
    }

    @GetMapping("/{certificateId}")
    ResponseEntity<CertificateRecord> getCertificate(
            @PathVariable @Positive long certificateId,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(certificates.getStudentCertificate(actor(principal), certificateId));
    }

    @GetMapping("/{certificateId}/download")
    ResponseEntity<byte[]> downloadCertificate(
            @PathVariable @Positive long certificateId,
            JwtAuthenticationToken principal) {
        CertificatePdfPayload payload = certificates.downloadStudentCertificatePdf(actor(principal), certificateId);
        return pdfResponse(payload);
    }

    static ResponseEntity<byte[]> pdfResponse(CertificatePdfPayload payload) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_PDF);
        headers.setCacheControl(CacheControl.noStore());
        headers.setContentDisposition(ContentDisposition.attachment().filename(payload.fileName()).build());
        return new ResponseEntity<>(payload.pdfBytes(), headers, HttpStatus.OK);
    }

    private static long actor(JwtAuthenticationToken principal) {
        return Long.parseLong(principal.getName());
    }
}
