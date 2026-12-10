package com.exposync.auth;

import com.exposync.admin.VerificationEvidence;
import com.exposync.user.RoleCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/api/v1/auth/google")
@Profile("mysql & !provision-admin")
public class GoogleOAuthController {
    private static final String AUTHORIZATION_URL = "/api/v1/oauth2/authorization/google";
    private final GoogleOAuthProperties properties;
    private final GoogleOAuthFlow flow;
    private final IdentityAccounts identity;
    private final AuthService auth;
    private final Map<String, Attempts> attempts = new HashMap<>();

    public GoogleOAuthController(GoogleOAuthProperties properties, GoogleOAuthFlow flow,
                                 IdentityAccounts identity, AuthService auth) {
        this.properties = properties;
        this.flow = flow;
        this.identity = identity;
        this.auth = auth;
    }

    @GetMapping("/status")
    ResponseEntity<Status> status() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new Status(properties.enabled(), properties.browserOrigin()));
    }

    @PostMapping("/login/start")
    ResponseEntity<AuthorizationStart> loginStart(HttpServletRequest request) {
        requireEnabled();
        recordAttempt(request);
        flow.beginLogin(request);
        return startResponse();
    }

    @PostMapping(value = "/register/start", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<AuthorizationStart> registerStart(@Valid @RequestBody RegistrationStart body,
                                                       HttpServletRequest request) {
        requireEnabled();
        recordAttempt(request);
        RoleCode role = switch (body.kind()) {
            case "student" -> RoleCode.STUDENT;
            case "college" -> RoleCode.COLLEGE_ADMIN;
            case "industry" -> RoleCode.INDUSTRY_ADMIN;
            default -> throw new ResponseStatusException(NOT_FOUND);
        };
        identity.validateGoogleRegistration(role, body.displayName(), body.collegeId(), body.organizationName());
        flow.beginRegistration(request, role, body.displayName().strip(), body.collegeId(),
                body.organizationName() == null ? null : body.organizationName().strip());
        return startResponse();
    }

    @PostMapping(value = "/register/start", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    ResponseEntity<AuthorizationStart> registerWithEvidence(@Valid @RequestPart("registration") RegistrationStart body,
                                                            @RequestPart MultipartFile institution,
                                                            @RequestPart(required = false) MultipartFile affiliation,
                                                            @RequestPart MultipartFile representative,
                                                            HttpServletRequest request) {
        requireEnabled();
        recordAttempt(request);
        var role = switch (body.kind()) {
            case "college" -> RoleCode.COLLEGE_ADMIN;
            case "industry" -> RoleCode.INDUSTRY_ADMIN;
            default -> throw new ResponseStatusException(BAD_REQUEST);
        };
        identity.validateGoogleRegistration(role, body.displayName(), null, body.organizationName());
        flow.beginRegistration(request, role, body.displayName().strip(), null, body.organizationName().strip(),
                VerificationEvidence.read(body.kind(), institution, affiliation, representative));
        return startResponse();
    }

    @PostMapping("/link/start")
    ResponseEntity<AuthorizationStart> linkStart(@Valid @RequestBody LinkRequest body,
                                                  JwtAuthenticationToken principal,
                                                  HttpServletRequest request) {
        requireEnabled();
        recordAttempt(request);
        String userId = principal.getToken().getSubject();
        String sessionId = principal.getToken().getClaimAsString("sid");
        if (!auth.reauthenticateForGoogleLink(userId, sessionId, body.password())) {
            throw new ResponseStatusException(UNAUTHORIZED, "Re-enter your password to link a Google account.");
        }
        flow.beginLink(request, userId, sessionId);
        return startResponse();
    }

    private ResponseEntity<AuthorizationStart> startResponse() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new AuthorizationStart(AUTHORIZATION_URL));
    }

    private void requireEnabled() {
        if (!properties.enabled()) throw new ResponseStatusException(SERVICE_UNAVAILABLE, "Google Sign-In is not configured.");
    }

    private synchronized void recordAttempt(HttpServletRequest request) {
        long now = Instant.now().getEpochSecond();
        String address = request.getRemoteAddr();
        Attempts current = attempts.get(address);
        if (current == null || current.resetAt() <= now) {
            if (attempts.size() >= 4096) attempts.values().removeIf(entry -> entry.resetAt() <= now);
            if (attempts.size() >= 4096 && !attempts.containsKey(address)) {
                throw new ResponseStatusException(TOO_MANY_REQUESTS);
            }
            attempts.put(address, new Attempts(now + 60, 1));
        } else if (current.count() >= 10) {
            throw new ResponseStatusException(TOO_MANY_REQUESTS);
        } else {
            attempts.put(address, new Attempts(current.resetAt(), current.count() + 1));
        }
    }

    public record Status(boolean enabled, String browserOrigin) {}
    public record AuthorizationStart(String authorizationUrl) {}
    public record RegistrationStart(@NotBlank @Pattern(regexp = "student|college|industry") String kind,
                                    @NotBlank @Size(max = 120) String displayName,
                                    Long collegeId, @Size(max = 160) String organizationName) {}
    public record LinkRequest(@NotBlank @Size(max = 72) String password) {}
    private record Attempts(long resetAt, int count) {}
}
