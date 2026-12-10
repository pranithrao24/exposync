package com.exposync.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

import static org.springframework.http.HttpStatus.TOO_MANY_REQUESTS;

@RestController
@RequestMapping("/api/v1/auth/email")
@Profile("mysql & !provision-admin")
class EmailVerificationController {
    private final EmailVerificationService verification;
    private final VerificationMail mail;
    private final Map<String, Window> windows = new HashMap<>();

    EmailVerificationController(EmailVerificationService verification, VerificationMail mail) {
        this.verification = verification;
        this.mail = mail;
    }

    @PostMapping(value = "/resend", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<Void> resend(@Valid @RequestBody EmailRequest body, HttpServletRequest request) {
        if (!allow("resend:" + request.getRemoteAddr(), 10)) return limited();
        // The response is independent of account existence, cooldown and delivery.
        if (mail.enabled()) mail.enqueue(() -> verification.resend(body.email()));
        return ResponseEntity.accepted().cacheControl(CacheControl.noStore()).build();
    }

    @PostMapping(value = "/verify", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<Void> verify(@RequestBody TokenRequest body, HttpServletRequest request) {
        if (!allow("verify:" + request.getRemoteAddr(), 30)) return limited();
        var result = verification.verify(body.token()) ? ResponseEntity.noContent() : ResponseEntity.badRequest();
        return result.cacheControl(CacheControl.noStore()).build();
    }

    private synchronized boolean allow(String key, int maximum) {
        long now = Instant.now().getEpochSecond();
        Window window = windows.get(key);
        if (window == null || window.end() <= now) {
            if (windows.size() >= 4096) windows.values().removeIf(item -> item.end() <= now);
            if (windows.size() >= 4096 && !windows.containsKey(key)) return false;
            windows.put(key, new Window(now + 60, 1));
            return true;
        }
        if (window.count() >= maximum) return false;
        windows.put(key, new Window(window.end(), window.count() + 1));
        return true;
    }

    private static ResponseEntity<Void> limited() {
        return ResponseEntity.status(TOO_MANY_REQUESTS).cacheControl(CacheControl.noStore()).build();
    }

    record EmailRequest(@NotBlank @Email @Size(max = 254) String email) {}

    record TokenRequest(String token) {
        @Override
        public String toString() {
            return "ExpoSync verification request";
        }
    }

    private record Window(long end, int count) {}
}
