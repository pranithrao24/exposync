package com.exposync.auth;

import com.exposync.security.AccessTokens;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AdminPasswordRecoveryTests {
    private static final PasswordEncoder BCRYPT = new BCryptPasswordEncoder(4);
    private static Validator validator;

    @BeforeAll
    static void setUpValidator() {
        validator = Validation.buildDefaultValidatorFactory().getValidator();
    }

    @Test
    void enforcesStrictCliProfileAndConditionalPropertyActivation() {
        Profile profile = AdminPasswordRecovery.class.getAnnotation(Profile.class);
        assertNotNull(profile);
        assertArrayEquals(new String[]{"mysql & provision-admin"}, profile.value());

        ConditionalOnProperty gate = AdminPasswordRecovery.class.getAnnotation(ConditionalOnProperty.class);
        assertNotNull(gate);
        assertEquals("exposync.admin.recover-user-id", gate.name()[0]);
        assertFalse(gate.matchIfMissing());
    }

    @Test
    void doesNotActivateDuringNormalWebProfileOrNormalAdminProvisioning() {
        ApplicationContextRunner baseRunner = new ApplicationContextRunner()
                .withBean(IdentityAccounts.class, () -> mock(IdentityAccounts.class))
                .withBean(Validator.class, () -> validator)
                .withBean(JdbcClient.class, () -> mock(JdbcClient.class))
                .withBean(PasswordEncoder.class, () -> BCRYPT)
                .withBean(TransactionTemplate.class, () -> mock(TransactionTemplate.class))
                .withUserConfiguration(
                        AdministratorProvisioning.class,
                        DemoAccountProvisioning.class,
                        AdminPasswordRecovery.class);

        baseRunner.withPropertyValues("spring.profiles.active=mysql")
                .run(ctx -> {
                    assertFalse(ctx.containsBean("adminPasswordRecovery"));
                    assertFalse(ctx.containsBean("administratorProvisioning"));
                    assertFalse(ctx.containsBean("demoAccountProvisioning"));
                });

        baseRunner.withPropertyValues("spring.profiles.active=mysql,provision-admin")
                .run(ctx -> {
                    assertTrue(ctx.containsBean("administratorProvisioning"));
                    assertFalse(ctx.containsBean("adminPasswordRecovery"));
                    assertFalse(ctx.containsBean("demoAccountProvisioning"));
                });

        baseRunner.withPropertyValues(
                        "spring.profiles.active=mysql,provision-admin",
                        "exposync.admin.recover-user-id=1")
                .run(ctx -> {
                    assertTrue(ctx.containsBean("adminPasswordRecovery"));
                    assertFalse(ctx.containsBean("administratorProvisioning"));
                    assertFalse(ctx.containsBean("demoAccountProvisioning"));
                });
    }

    @Test
    void rejectsExecutionInsideWebContextOrAlongsideOtherProvisioners() {
        JdbcClient jdbc = mock(JdbcClient.class);
        TransactionTemplate tx = mock(TransactionTemplate.class);
        MockEnvironment env = validEnv("NewStrongAdmin!2026");

        WebApplicationContext webContext = mock(WebApplicationContext.class);
        var webRunner = new AdminPasswordRecovery(jdbc, BCRYPT, validator, env, tx, webContext);
        assertThrows(IllegalStateException.class, () -> webRunner.run(new DefaultApplicationArguments()));

        ApplicationContext adminConflict = mock(ApplicationContext.class);
        when(adminConflict.getBeansOfType(AdministratorProvisioning.class))
                .thenReturn(Map.of("admin", mock(AdministratorProvisioning.class)));
        var adminConflictRunner = new AdminPasswordRecovery(jdbc, BCRYPT, validator, env, tx, adminConflict);
        assertThrows(IllegalStateException.class, () -> adminConflictRunner.run(new DefaultApplicationArguments()));

        ApplicationContext demoConflict = mock(ApplicationContext.class);
        when(demoConflict.getBeansOfType(DemoAccountProvisioning.class))
                .thenReturn(Map.of("demo", mock(DemoAccountProvisioning.class)));
        var demoConflictRunner = new AdminPasswordRecovery(jdbc, BCRYPT, validator, env, tx, demoConflict);
        assertThrows(IllegalStateException.class, () -> demoConflictRunner.run(new DefaultApplicationArguments()));

        MockEnvironment demoPropEnv = validEnv("NewStrongAdmin!2026")
                .withProperty("exposync.demo.mode", "verify-registered-emails");
        var demoPropRunner = new AdminPasswordRecovery(jdbc, BCRYPT, validator, demoPropEnv, tx, cleanCliContext());
        assertThrows(IllegalStateException.class, () -> demoPropRunner.run(new DefaultApplicationArguments()));

        MockEnvironment adminEnvConflict = validEnv("NewStrongAdmin!2026")
                .withProperty("EXPOSYNC_ADMIN_EMAIL", "admin@exposync.example");
        var adminEnvRunner = new AdminPasswordRecovery(jdbc, BCRYPT, validator, adminEnvConflict, tx, cleanCliContext());
        assertThrows(IllegalStateException.class, () -> adminEnvRunner.run(new DefaultApplicationArguments()));

        verifyNoInteractions(jdbc, tx);
    }

    @Test
    void rejectsPasswordPassedViaCommandLineArgumentsWithoutLeakingSecret() {
        JdbcClient jdbc = mock(JdbcClient.class);
        TransactionTemplate tx = mock(TransactionTemplate.class);
        MockEnvironment env = validEnv("NewStrongAdmin!2026");
        var runner = new AdminPasswordRecovery(jdbc, BCRYPT, validator, env, tx, cleanCliContext());

        String secret = "CliSecretShouldNeverBeAccepted!2026";
        for (String arg : new String[]{
                "--EXPOSYNC_RECOVER_ADMIN_PASSWORD=" + secret,
                "--exposync.admin.password=" + secret,
                "--password=" + secret}) {
            IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                    () -> runner.run(new DefaultApplicationArguments(arg)));
            assertFalse(ex.getMessage().contains(secret));
        }
        verifyNoInteractions(jdbc, tx);
    }

    @Test
    void rejectsMissingOrMalformedIdsEmailsAndConfirmationsBeforeDatabaseAccess() {
        JdbcClient jdbc = mock(JdbcClient.class);
        TransactionTemplate tx = mock(TransactionTemplate.class);
        ApplicationContext ctx = cleanCliContext();

        for (String badId : new String[]{"", "   ", "abc", "0", "-5"}) {
            MockEnvironment env = new MockEnvironment()
                    .withProperty("exposync.admin.recover-email", "admin@exposync.example")
                    .withProperty("exposync.admin.recover-confirm", AdminPasswordRecovery.CONFIRM_TOKEN)
                    .withProperty("EXPOSYNC_RECOVER_ADMIN_PASSWORD", "NewStrongAdmin!2026")
                    .withProperty("EXPOSYNC_RECOVER_ADMIN_PASSWORD_CONFIRM", "NewStrongAdmin!2026");
            if (!badId.isEmpty()) {
                env.setProperty("exposync.admin.recover-user-id", badId);
            }
            assertThrows(IllegalArgumentException.class,
                    () -> new AdminPasswordRecovery(jdbc, BCRYPT, validator, env, tx, ctx)
                            .run(new DefaultApplicationArguments()));
        }

        for (String badEmail : new String[]{"", "   ", "not-an-email"}) {
            MockEnvironment env = new MockEnvironment()
                    .withProperty("exposync.admin.recover-user-id", "1")
                    .withProperty("exposync.admin.recover-confirm", AdminPasswordRecovery.CONFIRM_TOKEN)
                    .withProperty("EXPOSYNC_RECOVER_ADMIN_PASSWORD", "NewStrongAdmin!2026")
                    .withProperty("EXPOSYNC_RECOVER_ADMIN_PASSWORD_CONFIRM", "NewStrongAdmin!2026");
            if (!badEmail.isEmpty()) {
                env.setProperty("exposync.admin.recover-email", badEmail);
            }
            assertThrows(IllegalArgumentException.class,
                    () -> new AdminPasswordRecovery(jdbc, BCRYPT, validator, env, tx, ctx)
                            .run(new DefaultApplicationArguments()));
        }

        for (String badConfirm : new String[]{"", "YES", "confirm_password_recovery"}) {
            MockEnvironment env = new MockEnvironment()
                    .withProperty("exposync.admin.recover-user-id", "1")
                    .withProperty("exposync.admin.recover-email", "admin@exposync.example")
                    .withProperty("EXPOSYNC_RECOVER_ADMIN_PASSWORD", "NewStrongAdmin!2026")
                    .withProperty("EXPOSYNC_RECOVER_ADMIN_PASSWORD_CONFIRM", "NewStrongAdmin!2026");
            if (!badConfirm.isEmpty()) {
                env.setProperty("exposync.admin.recover-confirm", badConfirm);
            }
            assertThrows(IllegalArgumentException.class,
                    () -> new AdminPasswordRecovery(jdbc, BCRYPT, validator, env, tx, ctx)
                            .run(new DefaultApplicationArguments()));
        }

        verifyNoInteractions(jdbc, tx);
    }

    @Test
    void rejectsMissingMismatchedShortBlankAndOver72BytePasswords() {
        JdbcClient jdbc = mock(JdbcClient.class);
        TransactionTemplate tx = mock(TransactionTemplate.class);
        ApplicationContext ctx = cleanCliContext();

        MockEnvironment missingConfirm = new MockEnvironment()
                .withProperty("exposync.admin.recover-user-id", "1")
                .withProperty("exposync.admin.recover-email", "admin@exposync.example")
                .withProperty("exposync.admin.recover-confirm", AdminPasswordRecovery.CONFIRM_TOKEN)
                .withProperty("EXPOSYNC_RECOVER_ADMIN_PASSWORD", "NewStrongAdmin!2026");
        assertThrows(IllegalArgumentException.class,
                () -> new AdminPasswordRecovery(jdbc, BCRYPT, validator, missingConfirm, tx, ctx)
                        .run(new DefaultApplicationArguments()));

        MockEnvironment mismatched = new MockEnvironment()
                .withProperty("exposync.admin.recover-user-id", "1")
                .withProperty("exposync.admin.recover-email", "admin@exposync.example")
                .withProperty("exposync.admin.recover-confirm", AdminPasswordRecovery.CONFIRM_TOKEN)
                .withProperty("EXPOSYNC_RECOVER_ADMIN_PASSWORD", "NewStrongAdmin!2026")
                .withProperty("EXPOSYNC_RECOVER_ADMIN_PASSWORD_CONFIRM", "DifferentAdmin!2026");
        assertThrows(IllegalArgumentException.class,
                () -> new AdminPasswordRecovery(jdbc, BCRYPT, validator, mismatched, tx, ctx)
                        .run(new DefaultApplicationArguments()));

        String over72Utf8 = "é".repeat(37); // 74 UTF-8 bytes
        for (String weakPassword : new String[]{"shortPass1!", "            ", over72Utf8}) {
            MockEnvironment weakEnv = validEnv(weakPassword);
            assertThrows(IllegalArgumentException.class,
                    () -> new AdminPasswordRecovery(jdbc, BCRYPT, validator, weakEnv, tx, ctx)
                            .run(new DefaultApplicationArguments()));
        }

        verifyNoInteractions(jdbc, tx);
    }

    @Test
    void rejectsNonexistentMismatchedInactiveUnverifiedWrongRoleMultiRoleAndOrgBoundTargets() throws Exception {
        String existingHash = BCRYPT.encode("CurrentAdmin!2026");
        String newPassword = "NewRecoveredAdmin!2026";

        // 1. Nonexistent user
        JdbcClient missingJdbc = mock(JdbcClient.class, RETURNS_DEEP_STUBS);
        when(missingJdbc.sql(contains("FROM users")).param(1L).query(any(RowMapper.class)).optional())
                .thenReturn(Optional.empty());
        assertThrows(IllegalStateException.class,
                () -> runWithDb(missingJdbc, validEnv(newPassword)));

        // 2. Email mismatch
        JdbcClient emailMismatchJdbc = stubLockedAdmin(1L, "other@exposync.example", existingHash, "ACTIVE", true,
                List.of("PLATFORM_ADMIN"), false);
        assertThrows(IllegalStateException.class,
                () -> runWithDb(emailMismatchJdbc, validEnv(newPassword)));

        // 3. Inactive status
        JdbcClient inactiveJdbc = stubLockedAdmin(1L, "admin@exposync.example", existingHash, "SUSPENDED", true,
                List.of("PLATFORM_ADMIN"), false);
        assertThrows(IllegalStateException.class,
                () -> runWithDb(inactiveJdbc, validEnv(newPassword)));

        // 4. Unverified email
        JdbcClient unverifiedJdbc = stubLockedAdmin(1L, "admin@exposync.example", existingHash, "ACTIVE", false,
                List.of("PLATFORM_ADMIN"), false);
        assertThrows(IllegalStateException.class,
                () -> runWithDb(unverifiedJdbc, validEnv(newPassword)));

        // 5. Wrong role
        JdbcClient wrongRoleJdbc = stubLockedAdmin(1L, "admin@exposync.example", existingHash, "ACTIVE", true,
                List.of("COLLEGE_ADMIN"), false);
        assertThrows(IllegalStateException.class,
                () -> runWithDb(wrongRoleJdbc, validEnv(newPassword)));

        // 6. Multiple roles
        JdbcClient multiRoleJdbc = stubLockedAdmin(1L, "admin@exposync.example", existingHash, "ACTIVE", true,
                List.of("PLATFORM_ADMIN", "COLLEGE_ADMIN"), false);
        assertThrows(IllegalStateException.class,
                () -> runWithDb(multiRoleJdbc, validEnv(newPassword)));

        // 7. Bound to organization registration
        JdbcClient orgBoundJdbc = stubLockedAdmin(1L, "admin@exposync.example", existingHash, "ACTIVE", true,
                List.of("PLATFORM_ADMIN"), true);
        assertThrows(IllegalStateException.class,
                () -> runWithDb(orgBoundJdbc, validEnv(newPassword)));

        // 8. Reuse of current password
        JdbcClient reuseJdbc = stubLockedAdmin(1L, "admin@exposync.example", existingHash, "ACTIVE", true,
                List.of("PLATFORM_ADMIN"), false);
        assertThrows(IllegalArgumentException.class,
                () -> runWithDb(reuseJdbc, validEnv("CurrentAdmin!2026")));
    }

    @Test
    void recoversPasswordRevokesSessionsAndAuditsWithoutLeakingSecrets() throws Exception {
        String existingHash = BCRYPT.encode("OldAdminPassword!2026");
        String newPassword = "FreshRecoveredAdmin!2026";
        JdbcClient jdbc = stubLockedAdmin(1L, "admin@exposync.example", existingHash, "ACTIVE", true,
                List.of("PLATFORM_ADMIN"), false);

        var updateUserSpec = mock(JdbcClient.StatementSpec.class, RETURNS_DEEP_STUBS);
        var capturedHash = new String[1];
        when(jdbc.sql(contains("UPDATE users"))).thenReturn(updateUserSpec);
        when(updateUserSpec.param(any())).thenAnswer(inv -> {
            Object arg = inv.getArgument(0);
            if (arg instanceof String s && s.startsWith("$2")) {
                capturedHash[0] = s;
            }
            return updateUserSpec;
        });
        when(updateUserSpec.update()).thenReturn(1);

        var revokeSpec = mock(JdbcClient.StatementSpec.class, RETURNS_DEEP_STUBS);
        when(jdbc.sql(contains("UPDATE auth_sessions"))).thenReturn(revokeSpec);
        when(revokeSpec.param(1L).update()).thenReturn(2);

        var auditSpec = mock(JdbcClient.StatementSpec.class, RETURNS_DEEP_STUBS);
        when(jdbc.sql(contains("INSERT INTO admin_audit_events"))).thenReturn(auditSpec);
        when(auditSpec.param(1L).param(AdminPasswordRecovery.AUDIT_ACTION).param(1L)
                .param(AdminPasswordRecovery.AUDIT_REASON).update()).thenReturn(1);

        MockEnvironment normalizedCaseEnv = new MockEnvironment()
                .withProperty("exposync.admin.recover-user-id", "1")
                .withProperty("exposync.admin.recover-email", "  ADMIN@ExpoSync.EXAMPLE ")
                .withProperty("exposync.admin.recover-confirm", AdminPasswordRecovery.CONFIRM_TOKEN)
                .withProperty("EXPOSYNC_RECOVER_ADMIN_PASSWORD", newPassword)
                .withProperty("EXPOSYNC_RECOVER_ADMIN_PASSWORD_CONFIRM", newPassword);

        PrintStream originalOut = System.out;
        ByteArrayOutputStream capturedOut = new ByteArrayOutputStream();
        try {
            System.setOut(new PrintStream(capturedOut, true, StandardCharsets.UTF_8));
            runWithDb(jdbc, normalizedCaseEnv);
        } finally {
            System.setOut(originalOut);
        }

        assertNotNull(capturedHash[0]);
        assertTrue(BCRYPT.matches(newPassword, capturedHash[0]));
        assertNotEquals(existingHash, capturedHash[0]);
        verify(revokeSpec.param(1L)).update();
        verify(auditSpec.param(1L).param(AdminPasswordRecovery.AUDIT_ACTION).param(1L)
                .param(AdminPasswordRecovery.AUDIT_REASON)).update();

        String stdout = capturedOut.toString(StandardCharsets.UTF_8);
        assertTrue(stdout.contains("user ID 1"));
        assertTrue(stdout.contains("2 active session(s) revoked"));
        assertFalse(stdout.contains(newPassword));
        assertFalse(stdout.contains(capturedHash[0]));
    }

    @Test
    void concurrentPasswordChangeCausesInFlightLoginToRejectAfterForUpdate() throws Exception {
        String oldPassword = "OldAdminPassword!2026";
        String oldHash = BCRYPT.encode(oldPassword);
        String newHash = BCRYPT.encode("RecoveredAdmin!2026");

        JdbcClient jdbc = mock(JdbcClient.class, RETURNS_DEEP_STUBS);
        var auth = new AuthService(jdbc, BCRYPT, mock(AccessTokens.class));

        JdbcClient.StatementSpec initialSpec = mock(JdbcClient.StatementSpec.class, RETURNS_DEEP_STUBS);
        doReturn(initialSpec).when(jdbc).sql("SELECT id, password_hash FROM users WHERE email_normalized = ?");
        ResultSet initialRs = mock(ResultSet.class);
        when(initialRs.getLong("id")).thenReturn(1L);
        when(initialRs.getString("password_hash")).thenReturn(oldHash);
        JdbcClient.StatementSpec initialParam = mock(JdbcClient.StatementSpec.class);
        when(initialSpec.param("admin@exposync.example")).thenReturn(initialParam);
        doAnswer(inv -> {
            RowMapper<?> mapper = inv.getArgument(0);
            Object mapped = mapper.mapRow(initialRs, 0);
            var spec = mock(JdbcClient.MappedQuerySpec.class);
            when(spec.optional()).thenReturn(Optional.ofNullable(mapped));
            return spec;
        }).when(initialParam).query(any(RowMapper.class));

        when(jdbc.sql("SELECT organization_id FROM account_registrations WHERE user_id=?")
                .param(1L).query(Long.class).optional()).thenReturn(Optional.empty());

        JdbcClient.StatementSpec lockSpec = mock(JdbcClient.StatementSpec.class, RETURNS_DEEP_STUBS);
        doReturn(lockSpec).when(jdbc).sql("SELECT id, password_hash FROM users WHERE id=? FOR UPDATE");
        ResultSet lockRs = mock(ResultSet.class);
        when(lockRs.getLong("id")).thenReturn(1L);
        when(lockRs.getString("password_hash")).thenReturn(newHash);
        JdbcClient.StatementSpec lockParam = mock(JdbcClient.StatementSpec.class);
        when(lockSpec.param(1L)).thenReturn(lockParam);
        doAnswer(inv -> {
            RowMapper<?> mapper = inv.getArgument(0);
            Object mapped = mapper.mapRow(lockRs, 0);
            var spec = mock(JdbcClient.MappedQuerySpec.class);
            when(spec.optional()).thenReturn(Optional.ofNullable(mapped));
            return spec;
        }).when(lockParam).query(any(RowMapper.class));

        assertTrue(auth.login("admin@exposync.example", oldPassword).isEmpty());
        verify(jdbc, never()).sql(contains("INSERT INTO auth_sessions"));
    }

    @Test
    void transactionFailurePropagatesSoChangesRollBack() throws Exception {
        String existingHash = BCRYPT.encode("OldAdminPassword!2026");
        JdbcClient jdbc = stubLockedAdmin(1L, "admin@exposync.example", existingHash, "ACTIVE", true,
                List.of("PLATFORM_ADMIN"), false);

        var updateUserSpec = mock(JdbcClient.StatementSpec.class, RETURNS_DEEP_STUBS);
        when(jdbc.sql(contains("UPDATE users"))).thenReturn(updateUserSpec);
        when(updateUserSpec.param(any()).param(any()).param(any()).update()).thenReturn(1);

        var revokeSpec = mock(JdbcClient.StatementSpec.class, RETURNS_DEEP_STUBS);
        when(jdbc.sql(contains("UPDATE auth_sessions"))).thenReturn(revokeSpec);
        when(revokeSpec.param(1L).update()).thenReturn(1);

        var auditSpec = mock(JdbcClient.StatementSpec.class, RETURNS_DEEP_STUBS);
        when(jdbc.sql(contains("INSERT INTO admin_audit_events"))).thenReturn(auditSpec);
        when(auditSpec.param(1L).param(AdminPasswordRecovery.AUDIT_ACTION).param(1L)
                .param(AdminPasswordRecovery.AUDIT_REASON).update()).thenReturn(0);

        assertThrows(IllegalStateException.class,
                () -> runWithDb(jdbc, validEnv("FreshRecoveredAdmin!2026")));
    }

    private static void runWithDb(JdbcClient jdbc, MockEnvironment env) {
        TransactionTemplate tx = mock(TransactionTemplate.class);
        when(tx.execute(any())).thenAnswer(inv -> {
            TransactionCallback<?> cb = inv.getArgument(0);
            return cb.doInTransaction(mock(TransactionStatus.class));
        });
        new AdminPasswordRecovery(jdbc, BCRYPT, validator, env, tx, cleanCliContext())
                .run(new DefaultApplicationArguments());
    }

    @SuppressWarnings("unchecked")
    private static JdbcClient stubLockedAdmin(long id,
                                            String emailNormalized,
                                            String passwordHash,
                                            String status,
                                            boolean emailVerified,
                                            List<String> roles,
                                            boolean hasOrgRegistration) throws Exception {
        JdbcClient jdbc = mock(JdbcClient.class, RETURNS_DEEP_STUBS);

        JdbcClient.StatementSpec userLookup = mock(JdbcClient.StatementSpec.class, RETURNS_DEEP_STUBS);
        doReturn(userLookup).when(jdbc).sql(contains("FROM users"));
        ResultSet rs = mock(ResultSet.class);
        when(rs.getLong("id")).thenReturn(id);
        when(rs.getString("email_normalized")).thenReturn(emailNormalized);
        when(rs.getString("password_hash")).thenReturn(passwordHash);
        when(rs.getString("status")).thenReturn(status);
        when(rs.getBoolean("email_verified")).thenReturn(emailVerified);
        JdbcClient.StatementSpec userParam = mock(JdbcClient.StatementSpec.class);
        when(userLookup.param(id)).thenReturn(userParam);
        doAnswer(inv -> {
            RowMapper<?> mapper = inv.getArgument(0);
            Object mapped = mapper.mapRow(rs, 0);
            var spec = mock(JdbcClient.MappedQuerySpec.class);
            when(spec.optional()).thenReturn(Optional.ofNullable(mapped));
            return spec;
        }).when(userParam).query(any(RowMapper.class));

        when(jdbc.sql(contains("FROM user_roles ur")).param(id).query(String.class).list()).thenReturn(roles);
        when(jdbc.sql(contains("FROM account_registrations")).param(id).query(Long.class).optional())
                .thenReturn(hasOrgRegistration ? Optional.of(10L) : Optional.empty());
        return jdbc;
    }

    private static MockEnvironment validEnv(String password) {
        return new MockEnvironment()
                .withProperty("exposync.admin.recover-user-id", "1")
                .withProperty("exposync.admin.recover-email", "admin@exposync.example")
                .withProperty("exposync.admin.recover-confirm", AdminPasswordRecovery.CONFIRM_TOKEN)
                .withProperty("EXPOSYNC_RECOVER_ADMIN_PASSWORD", password)
                .withProperty("EXPOSYNC_RECOVER_ADMIN_PASSWORD_CONFIRM", password);
    }

    private static ApplicationContext cleanCliContext() {
        ApplicationContext ctx = mock(ApplicationContext.class);
        when(ctx.getBeansOfType(AdministratorProvisioning.class)).thenReturn(Map.of());
        when(ctx.getBeansOfType(DemoAccountProvisioning.class)).thenReturn(Map.of());
        return ctx;
    }
}
