package com.exposync.auth;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.mock.env.MockEnvironment;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AdministratorProvisioningTests {
    private static Validator validator;

    @BeforeAll
    static void setUpValidator() {
        validator = Validation.buildDefaultValidatorFactory().getValidator();
    }

    @Test
    void provisionsAdminFromEnvironmentWithoutInteractiveConsole() {
        IdentityAccounts accounts = mock(IdentityAccounts.class);
        MockEnvironment env = new MockEnvironment()
                .withProperty("EXPOSYNC_ADMIN_EMAIL", "  admin@exposync.example  ")
                .withProperty("EXPOSYNC_ADMIN_PASSWORD", "ValidPassphrase!2026");

        var runner = new AdministratorProvisioning(accounts, validator, env);
        runner.run(new DefaultApplicationArguments());

        verify(accounts).provisionAdmin("admin@exposync.example", "ValidPassphrase!2026");
        verifyNoMoreInteractions(accounts);
    }

    @Test
    void rejectsHeadlessExecutionWithoutConsoleOrEnvironmentCredentials() {
        IdentityAccounts accounts = mock(IdentityAccounts.class);
        var runner = new AdministratorProvisioning(accounts, validator, new MockEnvironment());

        if (System.console() == null) {
            assertThrows(IllegalStateException.class, () -> runner.run(new DefaultApplicationArguments()));
            verifyNoInteractions(accounts);
        }
    }

    @Test
    void rejectsIncompleteOrInvalidHeadlessCredentialsWithoutCallingAccounts() {
        IdentityAccounts accounts = mock(IdentityAccounts.class);

        var missingPassword = new AdministratorProvisioning(accounts, validator,
                new MockEnvironment().withProperty("EXPOSYNC_ADMIN_EMAIL", "admin@exposync.example"));
        assertThrows(IllegalArgumentException.class, () -> missingPassword.run(new DefaultApplicationArguments()));

        var missingEmail = new AdministratorProvisioning(accounts, validator,
                new MockEnvironment().withProperty("EXPOSYNC_ADMIN_PASSWORD", "ValidPassphrase!2026"));
        assertThrows(IllegalArgumentException.class, () -> missingEmail.run(new DefaultApplicationArguments()));

        var invalidEmail = new AdministratorProvisioning(accounts, validator,
                new MockEnvironment()
                        .withProperty("EXPOSYNC_ADMIN_EMAIL", "not-an-email")
                        .withProperty("EXPOSYNC_ADMIN_PASSWORD", "ValidPassphrase!2026"));
        assertThrows(IllegalArgumentException.class, () -> invalidEmail.run(new DefaultApplicationArguments()));

        var blankPassword = new AdministratorProvisioning(accounts, validator,
                new MockEnvironment()
                        .withProperty("EXPOSYNC_ADMIN_EMAIL", "admin@exposync.example")
                        .withProperty("EXPOSYNC_ADMIN_PASSWORD", "            "));
        assertThrows(IllegalArgumentException.class, () -> blankPassword.run(new DefaultApplicationArguments()));

        verifyNoInteractions(accounts);
    }

    @Test
    void propagatesDuplicateAdminFailureWithoutSwallowingConflict() {
        IdentityAccounts accounts = mock(IdentityAccounts.class);
        doThrow(new DuplicateKeyException("duplicate")).when(accounts).provisionAdmin(anyString(), anyString());

        var runner = new AdministratorProvisioning(accounts, validator,
                new MockEnvironment()
                        .withProperty("EXPOSYNC_ADMIN_EMAIL", "admin@exposync.example")
                        .withProperty("EXPOSYNC_ADMIN_PASSWORD", "ValidPassphrase!2026"));

        assertThrows(DuplicateKeyException.class, () -> runner.run(new DefaultApplicationArguments()));
    }

    @Test
    void remainsStrictlyScopedToProvisionAdminProfile() {
        Profile profile = AdministratorProvisioning.class.getAnnotation(Profile.class);
        assertNotNull(profile);
        assertArrayEquals(new String[]{"mysql & provision-admin"}, profile.value());

        ConditionalOnProperty demoDisabled = AdministratorProvisioning.class.getAnnotation(ConditionalOnProperty.class);
        assertNotNull(demoDisabled);
        assertEquals("false", demoDisabled.havingValue());
        assertTrue(demoDisabled.matchIfMissing());
    }
}
