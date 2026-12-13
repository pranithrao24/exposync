package com.exposync.passport;

import com.exposync.passport.PassportModels.PassportPdfPayload;
import com.exposync.passport.PassportModels.PublicPassportResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

@RestController
@Validated
@RequestMapping("/api/v1/public/passport")
@Profile("mysql & !provision-admin")
public class PublicPassportController {
    private static final String INVALID_LINK_MESSAGE =
            "This shared exposure passport link is invalid or no longer available.";

    private final PassportOperations passport;

    public PublicPassportController(PassportOperations passport) {
        this.passport = passport;
    }

    @GetMapping
    ResponseEntity<PublicPassportResponse> viewSharedPassport(
            @RequestParam @NotBlank @Size(min = 1, max = 256) String token,
            HttpServletRequest request) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header("Referrer-Policy", "no-referrer")
                .body(passport.viewPublicPassport(token, request.getRemoteAddr()));
    }

    @GetMapping("/pdf")
    ResponseEntity<byte[]> downloadSharedPassportPdf(
            @RequestParam @NotBlank @Size(min = 1, max = 256) String token,
            HttpServletRequest request) {
        PassportPdfPayload payload = passport.downloadPublicPassportPdf(token, request.getRemoteAddr());
        return StudentPassportController.pdfResponse(payload, true);
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<Map<String, String>> handleStatus(ResponseStatusException ex) {
        String message = ex.getStatusCode() == HttpStatus.NOT_FOUND
                ? INVALID_LINK_MESSAGE
                : (ex.getReason() != null ? ex.getReason() : "Request rejected.");
        return ResponseEntity.status(ex.getStatusCode())
                .cacheControl(CacheControl.noStore())
                .header("Referrer-Policy", "no-referrer")
                .body(Map.of("message", message));
    }

    @ExceptionHandler(ConstraintViolationException.class)
    ResponseEntity<Map<String, String>> handleValidation(ConstraintViolationException ex) {
        return ResponseEntity.badRequest()
                .cacheControl(CacheControl.noStore())
                .header("Referrer-Policy", "no-referrer")
                .body(Map.of("message", "A valid share token is required."));
    }
}
