package com.exposync.auth;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.web.context.WebApplicationContext;

import java.util.Map;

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
    void remainsStrictlyScopedToProvisionAdminProfileAndMutuallyExclusive() {
        Profile profile = AdministratorProvisioning.class.getAnnotation(Profile.class);
        assertNotNull(profile);
        assertArrayEquals(new String[]{"mysql & provision-admin"}, profile.value());

        ConditionalOnExpression condition = AdministratorProvisioning.class.getAnnotation(ConditionalOnExpression.class);
        assertNotNull(condition);
        assertTrue(condition.value().contains("exposync.demo.mode"));
        assertTrue(condition.value().contains("exposync.admin.recover-user-id"));

        IdentityAccounts accounts = mock(IdentityAccounts.class);
        WebApplicationContext webContext = mock(WebApplicationContext.class);
        var webRunner = new AdministratorProvisioning(accounts, validator, new MockEnvironment(), webContext);
        assertThrows(IllegalStateException.class, () -> webRunner.run(new DefaultApplicationArguments()));

        ApplicationContext conflictContext = mock(ApplicationContext.class);
        when(conflictContext.getBeansOfType(DemoAccountProvisioning.class)).thenReturn(Map.of());
        when(conflictContext.getBeansOfType(AdminPasswordRecovery.class))
                .thenReturn(Map.of("recover", mock(AdminPasswordRecovery.class)));
        var recoveryConflictRunner = new AdministratorProvisioning(accounts, validator, new MockEnvironment(), conflictContext);
        assertThrows(IllegalStateException.class, () -> recoveryConflictRunner.run(new DefaultApplicationArguments()));

        var propConflictRunner = new AdministratorProvisioning(accounts, validator,
                new MockEnvironment().withProperty("exposync.admin.recover-user-id", "1"));
        assertThrows(IllegalStateException.class, () -> propConflictRunner.run(new DefaultApplicationArguments()));

        verifyNoInteractions(accounts);
    }
}
