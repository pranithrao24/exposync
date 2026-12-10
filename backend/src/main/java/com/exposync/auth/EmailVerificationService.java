package com.exposync.auth;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.util.Base64;

@Service
@Profile("mysql")
public class EmailVerificationService {
    private final JdbcClient jdbc;
    private final ApplicationEventPublisher events;
    private final VerificationMail mail;
    private final SecureRandom random = new SecureRandom();
    private final int lifetimeMinutes;

    public EmailVerificationService(JdbcClient jdbc, ApplicationEventPublisher events, VerificationMail mail,
                                    @Value("${EXPOSYNC_EMAIL_TOKEN_MINUTES:30}") int lifetimeMinutes) {
        if (lifetimeMinutes < 1 || lifetimeMinutes > 120) {
            throw new IllegalArgumentException("Email verification lifetime must be between 1 and 120 minutes.");
        }
        this.jdbc = jdbc;
        this.events = events;
        this.mail = mail;
        this.lifetimeMinutes = lifetimeMinutes;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void issueForRegistration(long userId, String normalizedEmail) {
        if (mail.enabled()) issue(userId, normalizedEmail);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void resend(String email) {
        if (!mail.enabled()) return;
        String normalized = IdentityAccounts.normalize(email);
        var user = jdbc.sql("""
                SELECT id FROM users
                WHERE email_normalized = ? AND status = 'PENDING_VERIFICATION' AND email_verified_at IS NULL
                FOR UPDATE
                """).param(normalized).query(Long.class).optional();
        if (user.isEmpty()) return;
        long id = user.get();
        boolean limited = jdbc.sql("""
                SELECT COUNT(*) >= 5 OR COALESCE(MAX(created_at) >
                    TIMESTAMPADD(SECOND, -60, UTC_TIMESTAMP(6)), FALSE)
                FROM email_verification_tokens
                WHERE user_id = ? AND created_at > TIMESTAMPADD(HOUR, -1, UTC_TIMESTAMP(6))
                """).param(id).query(Boolean.class).single();
        if (!limited) issue(id, normalized);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public boolean verify(String rawToken) {
        if (rawToken == null || !rawToken.matches("[A-Za-z0-9_-]{43}")) return false;
        String digest = AuthService.digest(rawToken);
        var user = jdbc.sql("SELECT user_id FROM email_verification_tokens WHERE digest = ?")
                .param(digest).query(Long.class).optional();
        if (user.isEmpty()) return false;

        long id = user.get();
        var currentEmail = jdbc.sql("""
                SELECT email_normalized FROM users
                WHERE id = ? AND status = 'PENDING_VERIFICATION' AND email_verified_at IS NULL
                FOR UPDATE
                """).param(id).query(String.class).optional();
        if (currentEmail.isEmpty()) return false;
        String email = currentEmail.get();
        int consumed = jdbc.sql("""
                UPDATE email_verification_tokens SET consumed_at = UTC_TIMESTAMP(6)
                WHERE digest = ? AND user_id = ? AND email_normalized = ?
                  AND consumed_at IS NULL AND invalidated_at IS NULL AND expires_at > UTC_TIMESTAMP(6)
                """).params(digest, id, email).update();
        if (consumed != 1) return false;

        int verified = jdbc.sql("""
                UPDATE users SET email_verified_at = UTC_TIMESTAMP(6)
                WHERE id = ? AND email_normalized = ? AND email_verified_at IS NULL
                  AND status = 'PENDING_VERIFICATION'
                """).params(id, email).update();
        if (verified != 1) throw new IllegalStateException("Email verification state changed unexpectedly.");
        invalidate(id);
        return true;
    }

    private void issue(long id, String email) {
        invalidate(id);
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String raw = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        jdbc.sql("""
                INSERT INTO email_verification_tokens (digest, user_id, email_normalized, expires_at)
                VALUES (?, ?, ?, TIMESTAMPADD(MINUTE, ?, UTC_TIMESTAMP(6)))
                """).params(AuthService.digest(raw), id, email, lifetimeMinutes).update();
        events.publishEvent(new VerificationMail.Link(email, raw, lifetimeMinutes));
    }

    private void invalidate(long id) {
        jdbc.sql("""
                UPDATE email_verification_tokens SET invalidated_at = UTC_TIMESTAMP(6)
                WHERE user_id = ? AND consumed_at IS NULL AND invalidated_at IS NULL
                """).param(id).update();
    }
}
