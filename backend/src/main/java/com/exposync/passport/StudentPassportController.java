package com.exposync.passport;

import com.exposync.passport.PassportModels.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;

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

    @GetMapping("/export/pdf")
    ResponseEntity<byte[]> downloadPassportPdf(JwtAuthenticationToken principal) {
        PassportPdfPayload payload = passport.downloadStudentPassportPdf(actor(principal));
        return pdfResponse(payload, false);
    }

    @PostMapping("/shares")
    ResponseEntity<PassportShareCreatedResponse> createShareLink(
            @Valid @RequestBody(required = false) CreatePassportShareRequest body,
            JwtAuthenticationToken principal) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .header("Referrer-Policy", "no-referrer")
                .body(passport.createShareLink(actor(principal), body));
    }

    @GetMapping("/shares")
    ResponseEntity<List<PassportShareSummary>> listShareLinks(JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(passport.listShareLinks(actor(principal)));
    }

    @PostMapping("/shares/{shareId}/revoke")
    ResponseEntity<PassportShareSummary> revokeShareLink(
            @PathVariable @Positive long shareId,
            @Valid @RequestBody(required = false) RevokePassportShareRequest body,
            JwtAuthenticationToken principal) {
        String reason = body == null ? null : body.reason();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(passport.revokeShareLink(actor(principal), shareId, reason));
    }

    static ResponseEntity<byte[]> pdfResponse(PassportPdfPayload payload, boolean noReferrer) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_PDF);
        headers.setCacheControl(CacheControl.noStore());
        headers.setContentDisposition(ContentDisposition.attachment().filename(payload.fileName()).build());
        if (noReferrer) {
            headers.set("Referrer-Policy", "no-referrer");
        }
        return new ResponseEntity<>(payload.pdfBytes(), headers, HttpStatus.OK);
    }

    private static long actor(JwtAuthenticationToken principal) {
        return Long.parseLong(principal.getName());
    }

    public record PassportPreferenceRequest(@NotNull Boolean publicRecipientNameConsent) {}
}
