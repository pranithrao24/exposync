package com.exposync.auth;

import com.exposync.security.AccessTokens;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AuthPersistenceTests {
    @Test
    void usesBcryptAndChecksTheUtf8ByteLimit() {
        var bcrypt = new BCryptPasswordEncoder(4);
        String password = "fixture-passphrase";
        String hash = bcrypt.encode(password);
        assertThat(hash).startsWith("$2a$").isNotEqualTo(password);
        assertThat(bcrypt.matches(password, hash)).isTrue();
        assertThat(bcrypt.encode(password)).isNotEqualTo(hash);
        assertThat(IdentityAccounts.validPassword("é".repeat(37))).isFalse();
        assertThat(IdentityAccounts.normalize("  A@EXAMPLE.TEST ")).isEqualTo("a@example.test");
    }

    @Test
    void malformedRefreshTokensAreRejectedBeforeDatabaseAccess() {
        JdbcClient jdbc = mock(JdbcClient.class);
        var auth = new AuthService(jdbc, new BCryptPasswordEncoder(4), mock(AccessTokens.class));
        assertThat(auth.refresh("invalid")).isEmpty();
        auth.logout(null);
        verifyNoInteractions(jdbc);
    }

    @Test
    void replayOfARotatedTokenRevokesItsEntireSession() throws Exception {
        JdbcClient jdbc = mock(JdbcClient.class, RETURNS_DEEP_STUBS);
        var auth = new AuthService(jdbc, new BCryptPasswordEncoder(4), mock(AccessTokens.class));
        String rawToken = "a".repeat(43);
        String digest = AuthService.digest(rawToken);
        String session = "dcb27a9a-69ce-41b9-a296-230d0761a987";
        when(jdbc.sql("SELECT session_id FROM auth_refresh_tokens WHERE digest = ?")
                .param(digest).query(String.class).optional()).thenReturn(Optional.of(session));
        when(jdbc.sql("SELECT id FROM auth_sessions WHERE id = ? FOR UPDATE")
                .param(session).query(String.class).optional()).thenReturn(Optional.of(session));

        JdbcClient.StatementSpec lookup = mock(JdbcClient.StatementSpec.class, RETURNS_DEEP_STUBS);
        doReturn(lookup).when(jdbc).sql(startsWith("SELECT s.id, s.user_id"));
        var result = mock(java.sql.ResultSet.class);
        when(result.getString("id")).thenReturn(session);
        when(result.getLong("user_id")).thenReturn(10L);
        when(result.getBoolean("active")).thenReturn(true);
        when(result.getBoolean("used")).thenReturn(true);

        @SuppressWarnings("unchecked")
        JdbcClient.MappedQuerySpec<Object> mapped = mock(JdbcClient.MappedQuerySpec.class);
        var parameterizedLookup = lookup.param(digest);
        doAnswer(invocation -> {
            org.springframework.jdbc.core.RowMapper<?> rowMapper = invocation.getArgument(0);
            Object stored = rowMapper.mapRow(result, 0);
            when(mapped.optional()).thenReturn(Optional.of(stored));
            return mapped;
        }).when(parameterizedLookup).query(org.mockito.ArgumentMatchers.<org.springframework.jdbc.core.RowMapper<Object>>any());

        assertThat(auth.refresh(rawToken)).isEmpty();
        verify(jdbc.sql("UPDATE auth_sessions SET revoked_at = UTC_TIMESTAMP(6) WHERE id = ? AND revoked_at IS NULL")
                .param(session)).update();
    }
}
