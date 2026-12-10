package com.exposync.auth;

import com.exposync.user.RoleCode;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.*;

class IdentityAccountsGoogleTests {
    @Test
    void rejectsPublicRegistrationForInternalRolesWithoutDatabaseChanges() {
        JdbcClient jdbc = mock(JdbcClient.class);
        var identity = new IdentityAccounts(jdbc, mock(org.springframework.security.crypto.password.PasswordEncoder.class),
                mock(EmailVerificationService.class));

        assertThatThrownBy(() -> identity.validateGoogleRegistration(
                RoleCode.PLATFORM_ADMIN, "Fixture", null, null)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> identity.validateGoogleRegistration(
                RoleCode.FACULTY_COORDINATOR, "Fixture", null, null)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> identity.validateGoogleRegistration(
                RoleCode.INDUSTRY_SUPERVISOR, "Fixture", null, null)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> identity.validateGoogleRegistration(
                RoleCode.INDUSTRY_MENTOR, "Fixture", null, null)).isInstanceOf(ResponseStatusException.class);
        verifyNoInteractions(jdbc);
    }

    @Test
    void linksOnlyAnActivePasswordAccountWithoutReplacingAnExistingSubject() {
        JdbcClient jdbc = mock(JdbcClient.class, RETURNS_DEEP_STUBS);
        var update = mock(JdbcClient.StatementSpec.class, RETURNS_DEEP_STUBS);
        doReturn(update).when(jdbc).sql(startsWith("UPDATE users SET google_subject"));
        when(update.params("google-subject", 12L).update()).thenReturn(1, 0);
        var identity = new IdentityAccounts(jdbc, mock(org.springframework.security.crypto.password.PasswordEncoder.class),
                mock(EmailVerificationService.class));
        clearInvocations(jdbc, update);

        identity.linkGoogle(12L, "google-subject");
        assertThatThrownBy(() -> identity.linkGoogle(12L, "google-subject"))
                .isInstanceOf(ResponseStatusException.class);

        verify(jdbc, times(2)).sql(startsWith("UPDATE users SET google_subject"));
        verify(update, times(2)).params("google-subject", 12L);
    }
}
