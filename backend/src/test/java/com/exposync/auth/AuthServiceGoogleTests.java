package com.exposync.auth;

import com.exposync.security.AccessTokens;
import com.exposync.user.RoleCode;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.*;

class AuthServiceGoogleTests {
    private static final String SESSION = "dcb27a9a-69ce-41b9-a296-230d0761a987";

    @Test
    void googleLoginRejectsAccountWithoutActiveApprovedRoles() {
        JdbcClient jdbc = mock(JdbcClient.class, RETURNS_DEEP_STUBS);
        JdbcClient.StatementSpec accountLookup = mock(JdbcClient.StatementSpec.class);
        doReturn(accountLookup).when(jdbc).sql(startsWith("SELECT u.id, a.organization_id, r.code"));
        JdbcClient.StatementSpec accountQuery = mock(JdbcClient.StatementSpec.class);
        doReturn(accountQuery).when(accountLookup).param(10L);
        JdbcClient.MappedQuerySpec<?> accountRows = mock(JdbcClient.MappedQuerySpec.class);
        doReturn(accountRows).when(accountQuery).query(any(RowMapper.class));
        doReturn(List.of()).when(accountRows).list();
        when(jdbc.sql("SELECT id FROM users WHERE google_subject = ? AND email_verified_at IS NOT NULL")
                .param("google-subject").query(Long.class).optional()).thenReturn(Optional.of(10L));
        var tokens = mock(AccessTokens.class);
        var auth = new AuthService(jdbc, mock(PasswordEncoder.class), tokens);

        assertThat(auth.loginWithGoogle("google-subject")).isEmpty();
        verifyNoInteractions(tokens);
    }

    @Test
    void accountLinkRequiresActiveSessionAndMatchingPassword() {
        JdbcClient jdbc = mock(JdbcClient.class, RETURNS_DEEP_STUBS);
        when(jdbc.sql("""
                SELECT user_id FROM auth_sessions
                WHERE id = ? AND user_id = ? AND revoked_at IS NULL AND expires_at > UTC_TIMESTAMP(6)
                """).params(SESSION, 10L).query(Long.class).optional()).thenReturn(Optional.of(10L));

        JdbcClient.StatementSpec accountLookup = mock(JdbcClient.StatementSpec.class);
        doReturn(accountLookup).when(jdbc).sql(startsWith("SELECT u.id, a.organization_id, r.code"));
        JdbcClient.StatementSpec accountQuery = mock(JdbcClient.StatementSpec.class);
        doReturn(accountQuery).when(accountLookup).param(10L);
        JdbcClient.MappedQuerySpec<?> accountRows = mock(JdbcClient.MappedQuerySpec.class);
        doReturn(accountRows).when(accountQuery).query(any(RowMapper.class));
        doReturn(List.of(new AuthService.Account(10L, 4L, List.of(RoleCode.STUDENT), false, true)))
                .when(accountRows).list();
        when(jdbc.sql("""
                SELECT password_hash FROM users
                WHERE id = ? AND status = 'ACTIVE' AND google_subject IS NULL
                """).param(10L).query(String.class).optional()).thenReturn(Optional.of("bcrypt-hash"));

        PasswordEncoder passwords = mock(PasswordEncoder.class);
        when(passwords.encode(any())).thenReturn("dummy-hash");
        when(passwords.matches("correct-password", "bcrypt-hash")).thenReturn(true);
        when(passwords.matches("wrong-password", "bcrypt-hash")).thenReturn(false);
        var auth = new AuthService(jdbc, passwords, mock(AccessTokens.class));

        assertThat(auth.reauthenticateForGoogleLink("10", SESSION, "correct-password")).isTrue();
        assertThat(auth.reauthenticateForGoogleLink("10", SESSION, "wrong-password")).isFalse();
    }
}
