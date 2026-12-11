package com.exposync.certificate;

import com.exposync.certificate.CertificateModels.CertificateVerificationResult;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Validated
@RequestMapping("/api/v1/public/certificates")
@Profile("mysql & !provision-admin")
public class PublicCertificateVerificationController {
    private final CertificateOperations certificates;

    public PublicCertificateVerificationController(CertificateOperations certificates) {
        this.certificates = certificates;
    }

    @GetMapping("/verify")
    ResponseEntity<CertificateVerificationResult> verifyCertificate(
            @RequestParam @NotBlank @Size(min = 4, max = 256) String reference,
            HttpServletRequest request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(certificates.verifyPublic(reference, request.getRemoteAddr()));
    }
}
