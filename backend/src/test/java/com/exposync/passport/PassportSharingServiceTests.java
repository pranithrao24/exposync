package com.exposync.passport;

import com.exposync.certificate.CertificatePdfService;
import com.exposync.certificate.CertificateService;
import com.exposync.certificate.CredentialEligibilityService;
import com.exposync.passport.PassportModels.*;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.web.server.ResponseStatusException;

import java.sql.ResultSet;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class PassportSharingServiceTests {

    private PassportService newService(JdbcClient jdbc) {
        MockEnvironment env = new MockEnvironment()
                .withProperty("EXPOSYNC_PUBLIC_VERIFY_BASE_URL", "https://exposync.example/verify-certificate")
                .withProperty("EXPOSYNC_PUBLIC_PASSPORT_SHARE_BASE_URL", "https://exposync.example/shared-passport");
        PassportPdfService pdf = new PassportPdfService(new CertificatePdfService(env), env);
        return new PassportService(new CredentialEligibilityService(jdbc), pdf);
    }

    @Test
    @SuppressWarnings("unchecked")
    void createsHighEntropyHashedShareTokenAndNeverReturnsPlaintextAgainOnList() throws Exception {
        JdbcClient jdbc = mock(JdbcClient.class);
        PassportService service = newService(jdbc);

        JdbcClient.StatementSpec scopeSpec = mockStudentScopeSpec(4L);
        JdbcClient.StatementSpec insertSpec = mock(JdbcClient.StatementSpec.class);
        JdbcClient.StatementSpec selectSpec = mock(JdbcClient.StatementSpec.class);
        JdbcClient.StatementSpec listSpec = mock(JdbcClient.StatementSpec.class);
        JdbcClient.StatementSpec auditSpec = mock(JdbcClient.StatementSpec.class);

        when(jdbc.sql(anyString())).thenAnswer(inv -> {
            String sql = inv.getArgument(0);
            if (sql.contains("FROM users u") && sql.contains("a.organization_id")) return scopeSpec;
            if (sql.contains("INSERT INTO passport_share_links")) return insertSpec;
            if (sql.contains("WHERE id = ? AND student_user_id = ?")) return selectSpec;
            if (sql.contains("WHERE student_user_id = ?") && sql.contains("ORDER BY created_at DESC")) return listSpec;
            if (sql.contains("INSERT INTO credential_audit_events")) return auditSpec;
            throw new AssertionError("Unexpected SQL: " + sql);
        });

        List<Object[]> capturedInserts = new ArrayList<>();
        when(insertSpec.params(any(Object[].class))).thenAnswer(inv -> {
            capturedInserts.add(inv.getArguments());
            return insertSpec;
        });
        when(insertSpec.update(any(KeyHolder.class))).thenAnswer(inv -> {
            GeneratedKeyHolder kh = inv.getArgument(0);
            kh.getKeyList().add(Map.of("GENERATED_KEY", 77L));
            return 1;
        });

        ResultSet rs = mockShareResultSet(77L, "exp_ps_ABCDEF...", "MINIMAL_VERIFIED",
                "Campus Recruitment", null, false, null, null, null, 0L, "2026-12-13T10:00:00Z");
        when(selectSpec.params(77L, 10L)).thenReturn(selectSpec);
        when(selectSpec.query(any(RowMapper.class))).thenAnswer(inv -> {
            RowMapper<Object> mapper = inv.getArgument(0);
            Object mapped = mapper.mapRow(rs, 0);
            JdbcClient.MappedQuerySpec<Object> query = mock(JdbcClient.MappedQuerySpec.class);
            when(query.optional()).thenReturn(Optional.ofNullable(mapped));
            return query;
        });

        when(listSpec.param(10L)).thenReturn(listSpec);
        when(listSpec.query(any(RowMapper.class))).thenAnswer(inv -> {
            RowMapper<Object> mapper = inv.getArgument(0);
            Object mapped = mapper.mapRow(rs, 0);
            JdbcClient.MappedQuerySpec<Object> query = mock(JdbcClient.MappedQuerySpec.class);
            when(query.list()).thenReturn(List.of(mapped));
            return query;
        });

        when(auditSpec.params(any(Object[].class))).thenReturn(auditSpec);
        when(auditSpec.update()).thenReturn(1);

        PassportShareCreatedResponse created = service.createShareLink(
                10L, new CreatePassportShareRequest(PassportShareScope.MINIMAL_VERIFIED, "  Campus   Recruitment ", null));

        assertThat(created.id()).isEqualTo(77L);
        assertThat(created.shareToken()).startsWith("exp_ps_").hasSize(50);
        assertThat(created.verificationUrl()).isEqualTo("https://exposync.example/shared-passport?token=" + created.shareToken());
        assertThat(created.active()).isTrue();
        assertThat(created.status()).isEqualTo(PassportShareStatus.ACTIVE);

        Object[] insertArgs = capturedInserts.getFirst();
        String storedDigest = (String) insertArgs[2];
        assertThat(storedDigest).isEqualTo(CertificateService.sha256Hex(created.shareToken()));
        assertThat(storedDigest).isNotEqualTo(created.shareToken());

        List<PassportShareSummary> listed = service.listShareLinks(10L);
        assertThat(listed).hasSize(1);
        assertThat(listed.getFirst().maskedToken()).doesNotContain(created.shareToken());
        assertThat(listed.getFirst().status()).isEqualTo(PassportShareStatus.ACTIVE);
    }

    @Test
    @SuppressWarnings("unchecked")
    void revokesOwnShareAndRejectsCrossStudentOrAlreadyRevokedShares() throws Exception {
        JdbcClient jdbc = mock(JdbcClient.class);
        PassportService service = newService(jdbc);
        JdbcClient.StatementSpec scopeSpec = mockStudentScopeSpec(4L);
        JdbcClient.StatementSpec selectSpec = mock(JdbcClient.StatementSpec.class);
        JdbcClient.StatementSpec updateSpec = mock(JdbcClient.StatementSpec.class);
        JdbcClient.StatementSpec auditSpec = mock(JdbcClient.StatementSpec.class);

        when(jdbc.sql(anyString())).thenAnswer(inv -> {
            String sql = inv.getArgument(0);
            if (sql.contains("FROM users u") && sql.contains("a.organization_id")) return scopeSpec;
            if (sql.contains("UPDATE passport_share_links")) return updateSpec;
            if (sql.contains("WHERE id = ? AND student_user_id = ?")) return selectSpec;
            if (sql.contains("INSERT INTO credential_audit_events")) return auditSpec;
            throw new AssertionError("Unexpected SQL: " + sql);
        });

        ResultSet activeRs = mockShareResultSet(77L, "exp_ps_ABCDEF...", "MINIMAL_VERIFIED",
                "Portfolio", null, false, null, null, null, 2L, "2026-12-13T10:00:00Z");
        ResultSet revokedRs = mockShareResultSet(77L, "exp_ps_ABCDEF...", "MINIMAL_VERIFIED",
                "Portfolio", null, false, "2026-12-13T11:00:00Z", "No longer hiring", null, 2L, "2026-12-13T10:00:00Z");

        when(selectSpec.params(77L, 10L)).thenReturn(selectSpec);
        when(selectSpec.params(88L, 10L)).thenReturn(selectSpec);
        final int[] callIdx = {0};
        when(selectSpec.query(any(RowMapper.class))).thenAnswer(inv -> {
            RowMapper<Object> mapper = inv.getArgument(0);
            int idx = callIdx[0]++;
            Object mapped;
            if (idx == 0) {
                mapped = mapper.mapRow(activeRs, 0);
            } else if (idx == 1 || idx == 2) {
                mapped = mapper.mapRow(revokedRs, 0);
            } else {
                mapped = null;
            }
            JdbcClient.MappedQuerySpec<Object> query = mock(JdbcClient.MappedQuerySpec.class);
            when(query.optional()).thenReturn(Optional.ofNullable(mapped));
            return query;
        });

        when(updateSpec.params(any(Object[].class))).thenReturn(updateSpec);
        when(updateSpec.update()).thenReturn(1);
        when(auditSpec.params(any(Object[].class))).thenReturn(auditSpec);
        when(auditSpec.update()).thenReturn(1);

        PassportShareSummary revoked = service.revokeShareLink(10L, 77L, "  No longer hiring ");
        assertThat(revoked.status()).isEqualTo(PassportShareStatus.REVOKED);
        assertThat(revoked.active()).isFalse();
        assertThat(revoked.revocationReason()).isEqualTo("No longer hiring");

        // Second revoke conflicts cleanly
        assertThatThrownBy(() -> service.revokeShareLink(10L, 77L, "Again"))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(e -> ((ResponseStatusException) e).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);

        // Another student's share returns generic 404
        assertThatThrownBy(() -> service.revokeShareLink(10L, 88L, "Steal"))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(e -> ((ResponseStatusException) e).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    @SuppressWarnings("unchecked")
    void enforcesGenericInvalidTokenRejectionAndPublicRateLimits() {
        JdbcClient jdbc = mock(JdbcClient.class);
        JdbcClient.StatementSpec lookupSpec = mock(JdbcClient.StatementSpec.class);
        JdbcClient.MappedQuerySpec<Object> lookupQuery = mock(JdbcClient.MappedQuerySpec.class);

        when(jdbc.sql(anyString())).thenReturn(lookupSpec);
        when(lookupSpec.param(any())).thenReturn(lookupSpec);
        when(lookupSpec.query(any(RowMapper.class))).thenReturn(lookupQuery);
        when(lookupQuery.optional()).thenReturn(Optional.empty());

        PassportService service = newService(jdbc);

        assertThatThrownBy(() -> service.viewPublicPassport("   ", "198.51.100.1"))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(e -> ((ResponseStatusException) e).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);

        assertThatThrownBy(() -> service.viewPublicPassport("exp_ps_invalid_or_revoked_or_expired", "198.51.100.1"))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(e -> ((ResponseStatusException) e).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);

        // Enforce rate limit (60 calls/min per IP -> 61st returns 429)
        for (int i = 0; i < 60; i++) {
            assertThatThrownBy(() -> service.viewPublicPassport("exp_ps_invalid_token_probe", "198.51.100.99"))
                    .isInstanceOf(ResponseStatusException.class)
                    .extracting(e -> ((ResponseStatusException) e).getStatusCode())
                    .isEqualTo(HttpStatus.NOT_FOUND);
        }
        assertThatThrownBy(() -> service.viewPublicPassport("exp_ps_invalid_token_probe", "198.51.100.99"))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(e -> ((ResponseStatusException) e).getStatusCode())
                .isEqualTo(HttpStatus.TOO_MANY_REQUESTS);

        // Distinct IP flood cannot exceed MAX_PUBLIC_RATE_BUCKETS in memory
        PassportService boundedFlood = newService(jdbc);
        for (int i = 0; i < PassportService.MAX_PUBLIC_RATE_BUCKETS; i++) {
            final int ipIdx = i;
            assertThatThrownBy(() -> boundedFlood.viewPublicPassport("exp_ps_invalid_token_probe", "198.18.0." + ipIdx))
                    .isInstanceOf(ResponseStatusException.class)
                    .extracting(e -> ((ResponseStatusException) e).getStatusCode())
                    .isEqualTo(HttpStatus.NOT_FOUND);
        }
        assertThat(boundedFlood.publicRateBucketCount()).isEqualTo(PassportService.MAX_PUBLIC_RATE_BUCKETS);
        assertThatThrownBy(() -> boundedFlood.viewPublicPassport("exp_ps_invalid_token_probe", "203.0.113.250"))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(e -> ((ResponseStatusException) e).getStatusCode())
                .isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(boundedFlood.publicRateBucketCount()).isEqualTo(PassportService.MAX_PUBLIC_RATE_BUCKETS);
    }

    @SuppressWarnings("unchecked")
    private static JdbcClient.StatementSpec mockStudentScopeSpec(long collegeId) {
        JdbcClient.StatementSpec spec = mock(JdbcClient.StatementSpec.class);
        JdbcClient.MappedQuerySpec<Long> query = mock(JdbcClient.MappedQuerySpec.class);
        when(spec.param(10L)).thenReturn(spec);
        when(spec.query(Long.class)).thenReturn(query);
        when(query.optional()).thenReturn(Optional.of(collegeId));
        return spec;
    }

    private static ResultSet mockShareResultSet(
            long id, String prefix, String scope, String label, String expiresAt, boolean expired,
            String revokedAt, String revReason, String lastAccessedAt, long accessCount, String createdAt)
            throws Exception {
        ResultSet rs = mock(ResultSet.class);
        when(rs.getLong("id")).thenReturn(id);
        when(rs.getString("token_prefix")).thenReturn(prefix);
        when(rs.getString("visibility_scope")).thenReturn(scope);
        when(rs.getString("label")).thenReturn(label);
        when(rs.getString("expires_at")).thenReturn(expiresAt);
        when(rs.getBoolean("is_expired")).thenReturn(expired);
        when(rs.getString("revoked_at")).thenReturn(revokedAt);
        when(rs.getString("revocation_reason")).thenReturn(revReason);
        when(rs.getString("last_accessed_at")).thenReturn(lastAccessedAt);
        when(rs.getLong("access_count")).thenReturn(accessCount);
        when(rs.getString("created_at")).thenReturn(createdAt);
        return rs;
    }
}
