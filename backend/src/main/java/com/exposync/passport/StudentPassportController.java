package com.exposync.passport;

import com.exposync.passport.PassportModels.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

@RestController
@Validated
@RequestMapping("/api/v1/student/passport")
@Profile("mysql & !provision-admin")
public class StudentPassportController {
    private final PassportOperations passport;

    public StudentPassportController(PassportOperations passport) {
        this.passport = passport;
    }

    @GetMapping
    ResponseEntity<StudentPassportResponse> getPassport(
            @RequestParam(defaultValue = "") @Size(max = 160) String search,
            @RequestParam(defaultValue = "") @Size(max = 32) String exposureType,
            @RequestParam(defaultValue = "") @Size(max = 160) String industryName,
            @RequestParam(defaultValue = "") @Size(max = 16) String dateFrom,
            @RequestParam(defaultValue = "") @Size(max = 16) String dateTo,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(passport.getStudentPassport(actor(principal), new PassportFilters(
                        search, exposureType, industryName, null, null, null, dateFrom, dateTo, page, size)));
    }

    @GetMapping("/exposures")
    ResponseEntity<PassportPage<PassportExposureEntry>> listExposures(
            @RequestParam(defaultValue = "") @Size(max = 160) String search,
            @RequestParam(defaultValue = "") @Size(max = 32) String exposureType,
            @RequestParam(defaultValue = "") @Size(max = 160) String industryName,
            @RequestParam(defaultValue = "") @Size(max = 16) String dateFrom,
            @RequestParam(defaultValue = "") @Size(max = 16) String dateTo,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(passport.listStudentExposures(actor(principal), new PassportFilters(
                        search, exposureType, industryName, null, null, null, dateFrom, dateTo, page, size)));
    }

    @PutMapping("/preferences")
    ResponseEntity<PassportStudentIdentity> updatePreferences(
            @Valid @RequestBody PassportPreferenceRequest body,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(passport.updateStudentPreferences(actor(principal), body.publicRecipientNameConsent()));
    }

    private static long actor(JwtAuthenticationToken principal) {
        return Long.parseLong(principal.getName());
    }

    public record PassportPreferenceRequest(@NotNull Boolean publicRecipientNameConsent) {}
}
