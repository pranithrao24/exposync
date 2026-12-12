package com.exposync.auth;

import com.exposync.security.AccessTokens;
import com.exposync.user.RoleCode;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
@Profile("mysql & !provision-admin")
public class AuthService {
    private final JdbcClient jdbc;
    private final PasswordEncoder passwords;
    private final AccessTokens accessTokens;
    private final SecureRandom random = new SecureRandom();
    private final String dummyHash;

    public AuthService(JdbcClient jdbc, PasswordEncoder passwords, AccessTokens accessTokens) {
        this.jdbc = jdbc;
        this.passwords = passwords;
        this.accessTokens = accessTokens;
        this.dummyHash = passwords.encode(UUID.randomUUID().toString());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Optional<Session> login(String email, String password) {
        return verifiedPasswordCredentials(email, password)
                .flatMap(credentials -> lockAndLoadAccount(credentials.id(), credentials.hash()))
                .map(this::createSession);
    }

    Optional<Long> passwordUserId(String email, String password) {
        return verifiedPasswordCredentials(email, password).map(Credentials::id);
    }

    private Optional<Credentials> verifiedPasswordCredentials(String email, String password) {
        var candidate = jdbc.sql("SELECT id, password_hash FROM users WHERE email_normalized = ?")
                .param(IdentityAccounts.normalize(email))
                .query((row, n) -> new Credentials(row.getLong("id"), row.getString("password_hash"))).optional();
        String stored = candidate.map(Credentials::hash).orElse(null);
        boolean passwordValid = IdentityAccounts.validPassword(password);
        boolean matches = passwords.matches(passwordValid ? password : "", stored == null ? dummyHash : stored);
        return passwordValid && stored != null && matches ? candidate : Optional.empty();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Optional<Session> loginWithGoogle(String subject) {
        return googleUserId(subject).flatMap(this::lockAndLoadAccount).map(this::createSession);
    }

    Optional<Long> googleUserId(String subject) {
        if (subject == null || !subject.matches("[A-Za-z0-9._~-]{1,255}")) return Optional.empty();
        return jdbc.sql("SELECT id FROM users WHERE google_subject = ? AND email_verified_at IS NOT NULL")
                .param(subject).query(Long.class).optional();
    }

    public boolean reauthenticateForGoogleLink(String subject, String sessionId, String password) {
        if (accessAccount(subject, sessionId).isEmpty()) return false;
        long userId;
        try {
            userId = Long.parseLong(subject);
        } catch (NumberFormatException invalidSubject) {
            return false;
        }
        String stored = jdbc.sql("""
                SELECT password_hash FROM users
                WHERE id = ? AND status = 'ACTIVE' AND google_subject IS NULL
                """).param(userId).query(String.class).optional().orElse(null);
        boolean validPassword = IdentityAccounts.validPassword(password);
        boolean matches = passwords.matches(validPassword ? password : "", stored == null ? dummyHash : stored);
        return validPassword && stored != null && matches;
    }

    private Session createSession(Account account) {
        String sessionId = UUID.randomUUID().toString();
        jdbc.sql("""
                INSERT INTO auth_sessions (id, user_id, expires_at)
                VALUES (?, ?, DATE_ADD(UTC_TIMESTAMP(6), INTERVAL 7 DAY))
                """).params(sessionId, account.id()).update();
        return issue(account, sessionId, 604800);
    }

    private Optional<Account> lockAndLoadAccount(long userId) {
        return lockAndLoadAccount(userId, null);
    }

    private Optional<Account> lockAndLoadAccount(long userId, String expectedPasswordHash) {
        jdbc.sql("SELECT organization_id FROM account_registrations WHERE user_id=?").param(userId)
                .query(Long.class).optional().ifPresent(id -> jdbc.sql("SELECT id FROM organizations WHERE id=? FOR UPDATE")
                        .param(id).query(Long.class).single());
        var locked = jdbc.sql("SELECT id, password_hash FROM users WHERE id=? FOR UPDATE").param(userId)
                .query((row, n) -> new Credentials(row.getLong("id"), row.getString("password_hash"))).optional();
        if (locked.isEmpty() || (expectedPasswordHash != null && !expectedPasswordHash.equals(locked.get().hash()))) {
            return Optional.empty();
        }
        return activeAccount(userId);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Optional<Session> refresh(String rawToken) {
        Optional<StoredToken> locked = lockToken(rawToken);
        if (locked.isEmpty()) return Optional.empty();
        var token = locked.get();
        if (!token.active()) return Optional.empty();
        if (token.used()) {
            revoke(token.sessionId());
            return Optional.empty();
        }
        var account = activeAccount(token.userId());
        if (account.isEmpty()) {
            revoke(token.sessionId());
            return Optional.empty();
        }
        jdbc.sql("UPDATE auth_refresh_tokens SET used_at = UTC_TIMESTAMP(6) WHERE digest = ?")
                .param(digest(rawToken)).update();
        return Optional.of(issue(account.get(), token.sessionId(), token.remainingSeconds()));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void logout(String rawToken) {
        lockToken(rawToken).ifPresent(token -> revoke(token.sessionId()));
    }

    public Optional<Account> accessAccount(String subject, String sessionId) {
        if (subject == null || !subject.matches("[0-9]{1,19}")
                || sessionId == null || !sessionId.matches("[0-9a-f-]{36}")) return Optional.empty();
        long userId;
        try {
            userId = Long.parseLong(subject);
        } catch (NumberFormatException invalidSubject) {
            return Optional.empty();
        }
        return jdbc.sql("""
                SELECT user_id FROM auth_sessions
                WHERE id = ? AND user_id = ? AND revoked_at IS NULL AND expires_at > UTC_TIMESTAMP(6)
                """).params(sessionId, userId).query(Long.class).optional().flatMap(this::activeAccount);
    }

    Optional<Account> activeAccount(long userId) {
        return jdbc.sql("""
                SELECT u.id, a.organization_id, r.code,
                       u.google_subject IS NOT NULL AS google_linked,
                       u.password_hash IS NOT NULL AS password_available
                FROM users u
                JOIN user_roles ur ON ur.user_id = u.id
                JOIN roles r ON r.id = ur.role_id
                LEFT JOIN account_registrations a ON a.user_id = u.id
                LEFT JOIN organizations o ON o.id = a.organization_id
                LEFT JOIN college_faculty_coordinators fc
                    ON fc.user_id = u.id AND fc.college_id = o.id AND fc.is_active = TRUE
                LEFT JOIN college_departments fd
                    ON fd.id = fc.department_id AND fd.college_id = o.id AND fd.is_active = TRUE
                LEFT JOIN industry_staff industry_membership
                    ON industry_membership.industry_id = o.id AND industry_membership.user_id = u.id
                        AND industry_membership.role_code = r.code
                WHERE u.id = ? AND u.status = 'ACTIVE' AND u.email_verified_at IS NOT NULL
                AND (
                    (r.code = 'PLATFORM_ADMIN' AND a.user_id IS NULL)
                    OR (
                        a.verified_at IS NOT NULL AND o.verified_at IS NOT NULL AND o.suspended_at IS NULL
                        AND (
                            (o.kind = 'COLLEGE' AND (
                                r.code IN ('STUDENT','COLLEGE_ADMIN')
                                OR (r.code = 'FACULTY_COORDINATOR' AND fd.id IS NOT NULL)
                            ))
                            OR (
                                o.kind = 'INDUSTRY' AND (
                                    r.code = 'INDUSTRY_ADMIN'
                                    OR (r.code IN ('INDUSTRY_SUPERVISOR','INDUSTRY_MENTOR')
                                        AND industry_membership.is_active = TRUE)
                                )
                            )
                        )
                    )
                )
                ORDER BY r.code
                """).param(userId).query((row, n) -> new Account(row.getLong("id"),
                row.getObject("organization_id", Long.class), List.of(RoleCode.valueOf(row.getString("code"))),
                row.getBoolean("google_linked"), row.getBoolean("password_available")))
                .list().stream().reduce((first, next) -> new Account(first.id(), first.organizationId(),
                        java.util.stream.Stream.concat(first.roles().stream(), next.roles().stream()).toList(),
                        first.googleLinked(), first.passwordAvailable()));
    }

    private Optional<StoredToken> lockToken(String rawToken) {
        if (rawToken == null || !rawToken.matches("[A-Za-z0-9_-]{43}")) return Optional.empty();
        String digest = digest(rawToken);
        var session = jdbc.sql("SELECT session_id FROM auth_refresh_tokens WHERE digest = ?")
                .param(digest).query(String.class).optional();
        if (session.isEmpty()) return Optional.empty();
        if (jdbc.sql("SELECT id FROM auth_sessions WHERE id = ? FOR UPDATE").param(session.get())
                .query(String.class).optional().isEmpty()) return Optional.empty();
        return jdbc.sql("""
                SELECT s.id, s.user_id, s.revoked_at IS NULL AND s.expires_at > UTC_TIMESTAMP(6) AS active,
                       t.used_at IS NOT NULL AS used,
                       GREATEST(0, TIMESTAMPDIFF(SECOND, UTC_TIMESTAMP(6), s.expires_at)) AS remaining_seconds
                FROM auth_refresh_tokens t JOIN auth_sessions s ON s.id = t.session_id WHERE t.digest = ?
                """).param(digest).query((row, n) -> new StoredToken(row.getString("id"),
                        row.getLong("user_id"), row.getBoolean("active"), row.getBoolean("used"), row.getLong("remaining_seconds"))).optional();
    }

    private void revoke(String sessionId) {
        jdbc.sql("UPDATE auth_sessions SET revoked_at = UTC_TIMESTAMP(6) WHERE id = ? AND revoked_at IS NULL")
                .param(sessionId).update();
    }

    private Session issue(Account account, String sessionId, long remainingSeconds) {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String raw = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        jdbc.sql("INSERT INTO auth_refresh_tokens (digest, session_id) VALUES (?, ?)")
                .params(digest(raw), sessionId).update();
        return new Session(accessTokens.issue(account.id(), sessionId, Instant.now()), raw, account, remainingSeconds);
    }

    public static String digest(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.US_ASCII)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    public record Account(long id, Long organizationId, List<RoleCode> roles,
                          boolean googleLinked, boolean passwordAvailable) {}
    public record Session(String accessToken, String refreshToken, Account account, long remainingSeconds) {}
    private record Credentials(long id, String hash) {}
    private record StoredToken(String sessionId, long userId, boolean active, boolean used, long remainingSeconds) {}
}
