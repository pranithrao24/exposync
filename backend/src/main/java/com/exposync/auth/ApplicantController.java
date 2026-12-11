package com.exposync.auth;

import com.exposync.admin.AdminModels.ApplicationDetails;
import com.exposync.admin.AdminService;
import com.exposync.admin.VerificationEvidence;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.util.Locale;

import static org.springframework.http.HttpStatus.UNAUTHORIZED;

@RestController
@RequestMapping("/api/v1/auth/application")
@Profile("mysql & !provision-admin")
class ApplicantController {
    private final AuthService auth;
    private final AdminService admin;

    ApplicantController(AuthService auth, AdminService admin) {
        this.auth = auth;
        this.admin = admin;
    }

    @PostMapping(value = "/login", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<Void> login(@Valid @RequestBody AuthController.Login body, HttpServletRequest request) {
        AuthController.requireAuthHeader(request);
        AuthController.recordAttempt("login:" + request.getRemoteAddr());
        long applicant = auth.passwordUserId(body.email(), body.password()).filter(admin::eligibleApplicant)
                .orElseThrow(() -> new ResponseStatusException(UNAUTHORIZED));
        ApplicantSession.open(request, applicant);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @GetMapping
    ResponseEntity<ApplicationDetails> details(HttpServletRequest request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(admin.applicationDetails(ApplicantSession.require(request)));
    }

    @PostMapping(value = "/submit", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    ResponseEntity<Void> submit(@Valid @RequestPart Correction correction,
                                @RequestPart(required = false) MultipartFile institution,
                                @RequestPart(required = false) MultipartFile affiliation,
                                @RequestPart(required = false) MultipartFile representative,
                                HttpServletRequest request) {
        long applicant = ApplicantSession.require(request);
        String kind = admin.application(applicant).kind().name().toLowerCase(Locale.ROOT);
        var documents = VerificationEvidence.read(kind, institution, affiliation, representative, false);
        admin.reviseApplication(applicant, correction.applicationRevision(), correction.organizationName().strip(),
                correction.displayName().strip(), documents);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @PostMapping("/logout")
    ResponseEntity<Void> logout(HttpServletRequest request) {
        AuthController.requireAuthHeader(request);
        ApplicantSession.clear(request);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    record Correction(@Positive int applicationRevision, @NotBlank @Size(max = 160) String organizationName,
                      @NotBlank @Size(max = 120) String displayName) {}
}
