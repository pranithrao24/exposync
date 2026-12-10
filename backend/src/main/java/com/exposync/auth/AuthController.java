package com.exposync.auth;

import com.exposync.admin.VerificationEvidence;
import com.exposync.user.RoleCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.*;
import org.springframework.core.env.Environment;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/auth")
@Profile("mysql & !provision-admin")
public class AuthController {
    static final String COOKIE = "exposync_refresh";
    private final AuthService auth;
    private final IdentityAccounts identity;
    private final JdbcClient jdbc;
    private final AuthCookies cookies;
    private final Map<String, Attempts> attempts = new HashMap<>();

    public AuthController(AuthService auth, IdentityAccounts identity, JdbcClient jdbc, Environment environment) {
        this(auth, identity, jdbc, new AuthCookies(environment));
    }

    @Autowired
    public AuthController(AuthService auth, IdentityAccounts identity, JdbcClient jdbc, AuthCookies cookies) {
        this.auth = auth;
        this.identity = identity;
        this.jdbc = jdbc;
        this.cookies = cookies;
    }

    @GetMapping("/colleges")
    List<CollegeOption> colleges() {
        return jdbc.sql("SELECT id, name FROM organizations WHERE kind = 'COLLEGE' AND verified_at IS NOT NULL AND suspended_at IS NULL ORDER BY name, id")
                .query(CollegeOption.class).list();
    }

    @PostMapping(value = "/register/{kind}", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<Void> register(@PathVariable String kind, @Valid @RequestBody Registration body, HttpServletRequest request) {
        recordAttempt("register:" + request.getRemoteAddr());
        var role = switch (kind) {
            case "student" -> RoleCode.STUDENT;
            case "college" -> RoleCode.COLLEGE_ADMIN;
            case "industry" -> RoleCode.INDUSTRY_ADMIN;
            default -> throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        };
        try {
            identity.register(role, body.email(), body.password(), body.displayName(), body.collegeId(), body.organizationName());
        } catch (DuplicateKeyException duplicate) {
            // Existing addresses receive the same public registration response.
        }
        return ResponseEntity.accepted().build();
    }

    @PostMapping(value = "/register/{kind}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    ResponseEntity<Void> registerWithEvidence(@PathVariable String kind, @Valid @RequestPart("registration") Registration body,
                                              @RequestPart MultipartFile institution,
                                              @RequestPart(required = false) MultipartFile affiliation,
                                              @RequestPart MultipartFile representative, HttpServletRequest request) {
        recordAttempt("register:" + request.getRemoteAddr());
        var role = switch (kind) {
            case "college" -> RoleCode.COLLEGE_ADMIN;
            case "industry" -> RoleCode.INDUSTRY_ADMIN;
            default -> throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        };
        var evidence = VerificationEvidence.read(kind, institution, affiliation, representative);
        try {
            identity.register(role, body.email(), body.password(), body.displayName(), null, body.organizationName(), evidence);
        } catch (DuplicateKeyException duplicate) {
            // The response preserves registration email privacy.
        }
        return ResponseEntity.accepted().build();
    }

    @PostMapping(value = "/login", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<?> login(@Valid @RequestBody Login body, HttpServletRequest request) {
        requireAuthHeader(request);
        recordAttempt("login:" + request.getRemoteAddr());
        return auth.login(body.email(), body.password()).<ResponseEntity<?>>map(this::sessionResponse)
                .orElseGet(() -> ResponseEntity.status(HttpStatus.UNAUTHORIZED).cacheControl(CacheControl.noStore())
                        .body(Map.of("message", "Invalid credentials or account awaiting verification.")));
    }

    @PostMapping("/refresh")
    ResponseEntity<?> refresh(@CookieValue(name = COOKIE, required = false) String token, HttpServletRequest request) {
        requireAuthHeader(request);
        return auth.refresh(token).<ResponseEntity<?>>map(this::sessionResponse)
                .orElseGet(() -> ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                        .header(HttpHeaders.SET_COOKIE, cookies.clearRefresh().toString())
                        .cacheControl(CacheControl.noStore()).build());
    }

    @PostMapping("/logout")
    ResponseEntity<Void> logout(@CookieValue(name = COOKIE, required = false) String token, HttpServletRequest request) {
        requireAuthHeader(request);
        auth.logout(token);
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, cookies.clearRefresh().toString())
                .cacheControl(CacheControl.noStore()).build();
    }

    @GetMapping("/me")
    ResponseEntity<AuthService.Account> me(JwtAuthenticationToken principal) {
        var token = principal.getToken();
        var account = auth.accessAccount(token.getSubject(), token.getClaimAsString("sid"))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(account);
    }

    static void requireAuthHeader(HttpServletRequest request) {
        if (!"1".equals(request.getHeader("X-ExpoSync-Auth"))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
    }

    private synchronized void recordAttempt(String address) {
        long now = Instant.now().getEpochSecond();
        var current = attempts.get(address);
        if (current == null || current.resetAt() <= now) {
            if (attempts.size() >= 4096) attempts.values().removeIf(entry -> entry.resetAt() <= now);
            if (attempts.size() >= 4096 && !attempts.containsKey(address)) {
                throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
            }
            attempts.put(address, new Attempts(now + 60, 1));
        } else if (current.count() >= 10) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
        } else {
            attempts.put(address, new Attempts(current.resetAt(), current.count() + 1));
        }
    }

    private ResponseEntity<SessionResponse> sessionResponse(AuthService.Session session) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .header(HttpHeaders.SET_COOKIE, cookies.refresh(session.refreshToken(),
                        java.time.Duration.ofSeconds(session.remainingSeconds())).toString())
                .body(new SessionResponse(session.accessToken(), session.account()));
    }

    public record CollegeOption(long id, String name) {}
    record SessionResponse(String accessToken, AuthService.Account account) {}
    record Login(@NotBlank @Email @Size(max = 254) String email, @NotBlank @Size(max = 72) String password) {}
    record Registration(@NotBlank @Email @Size(max = 254) String email,
                        @NotBlank @Size(max = 72) String password,
                        @NotBlank @Size(max = 120) String displayName,
                        Long collegeId, @Size(max = 160) String organizationName) {}
    private record Attempts(long resetAt, int count) {}
}
