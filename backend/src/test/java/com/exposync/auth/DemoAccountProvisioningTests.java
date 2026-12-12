package com.exposync.auth;

import org.junit.jupiter.api.Test;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class DemoAccountProvisioningTests {
    private static final PasswordEncoder BCRYPT = new BCryptPasswordEncoder(4);

    @Test
    void enforcesStrictCliProfileAndMutualExclusionAnnotations() {
        Profile profile = DemoAccountProvisioning.class.getAnnotation(Profile.class);
        assertNotNull(profile);
        assertArrayEquals(new String[]{"mysql & provision-admin"}, profile.value());

        ConditionalOnProperty demoGate = DemoAccountProvisioning.class.getAnnotation(ConditionalOnProperty.class);
        assertNotNull(demoGate);
        assertEquals("exposync.demo.mode", demoGate.name()[0]);
        assertFalse(demoGate.matchIfMissing());
    }

    @Test
    void rejectsExecutionInsideWebContextOrAlongsideAdministratorProvisioning() {
        JdbcClient jdbc = mock(JdbcClient.class);
        TransactionTemplate tx = mock(TransactionTemplate.class);
        MockEnvironment env = new MockEnvironment().withProperty("exposync.demo.mode", "verify-registered-emails");

        WebApplicationContext webContext = mock(WebApplicationContext.class);
        var webRunner = new DemoAccountProvisioning(jdbc, BCRYPT, env, tx, webContext);
        assertThrows(IllegalStateException.class, () -> webRunner.run(new DefaultApplicationArguments()));

        ApplicationContext conflictContext = mock(ApplicationContext.class);
        when(conflictContext.getBeansOfType(AdministratorProvisioning.class))
                .thenReturn(Map.of("admin", mock(AdministratorProvisioning.class)));
        var conflictRunner = new DemoAccountProvisioning(jdbc, BCRYPT, env, tx, conflictContext);
        assertThrows(IllegalStateException.class, () -> conflictRunner.run(new DefaultApplicationArguments()));

        ApplicationContext recoveryBeanCtx = mock(ApplicationContext.class);
        when(recoveryBeanCtx.getBeansOfType(AdminPasswordRecovery.class))
                .thenReturn(Map.of("recover", mock(AdminPasswordRecovery.class)));
        var recoveryBeanRunner = new DemoAccountProvisioning(jdbc, BCRYPT, env, tx, recoveryBeanCtx);
        assertThrows(IllegalStateException.class, () -> recoveryBeanRunner.run(new DefaultApplicationArguments()));

        var recoveryPropRunner = new DemoAccountProvisioning(jdbc, BCRYPT,
                new MockEnvironment()
                        .withProperty("exposync.demo.mode", "verify-registered-emails")
                        .withProperty("exposync.admin.recover-user-id", "1"),
                tx, nonWebContextWithoutAdminRunner());
        assertThrows(IllegalStateException.class, () -> recoveryPropRunner.run(new DefaultApplicationArguments()));

        verifyNoInteractions(jdbc, tx);
    }

    @Test
    void rejectsUnsupportedDemoModesWithoutDatabaseWrites() {
        JdbcClient jdbc = mock(JdbcClient.class);
        TransactionTemplate tx = mock(TransactionTemplate.class);
        ApplicationContext ctx = nonWebContextWithoutAdminRunner();

        for (String invalidMode : new String[]{"", "false", "none", "auto-approve-all"}) {
            var env = new MockEnvironment().withProperty("exposync.demo.mode", invalidMode);
            var runner = new DemoAccountProvisioning(jdbc, BCRYPT, env, tx, ctx);
            assertThrows(IllegalArgumentException.class, () -> runner.run(new DefaultApplicationArguments()));
        }
        verifyNoInteractions(jdbc, tx);
    }

    @Test
    void rejectsMissingOrMalformedAdminUserIdBeforeOpeningTransaction() {
        JdbcClient jdbc = mock(JdbcClient.class);
        TransactionTemplate tx = mock(TransactionTemplate.class);
        ApplicationContext ctx = nonWebContextWithoutAdminRunner();

        for (String badAdminId : new String[]{"", "   ", "abc", "0", "-1"}) {
            var verifyEnv = new MockEnvironment()
                    .withProperty("exposync.demo.mode", "verify-registered-emails")
                    .withProperty("exposync.demo.emails", "college.admin@exposync.example")
                    .withProperty("exposync.demo.college-admin-user-id", "10")
                    .withProperty("exposync.demo.college-id", "20")
                    .withProperty("EXPOSYNC_DEMO_COLLEGE_ADMIN_PASSWORD", "CollegeAdmin!2026");
            if (!badAdminId.isEmpty()) {
                verifyEnv.setProperty("exposync.demo.admin-user-id", badAdminId);
            }
            assertThrows(IllegalArgumentException.class,
                    () -> new DemoAccountProvisioning(jdbc, BCRYPT, verifyEnv, tx, ctx)
                            .run(new DefaultApplicationArguments()));

            var staffEnv = new MockEnvironment()
                    .withProperty("exposync.demo.mode", "provision-staff")
                    .withProperty("exposync.demo.college-id", "20")
                    .withProperty("exposync.demo.industry-id", "21")
                    .withProperty("EXPOSYNC_DEMO_FACULTY_PASSWORD", "Faculty!Pass2026")
                    .withProperty("EXPOSYNC_DEMO_SUPERVISOR_PASSWORD", "Supervisor!Pass2026")
                    .withProperty("EXPOSYNC_DEMO_MENTOR_PASSWORD", "Mentor!Pass2026");
            if (!badAdminId.isEmpty()) {
                staffEnv.setProperty("exposync.demo.admin-user-id", badAdminId);
            }
            assertThrows(IllegalArgumentException.class,
                    () -> new DemoAccountProvisioning(jdbc, BCRYPT, staffEnv, tx, ctx)
                            .run(new DefaultApplicationArguments()));
        }
        verifyNoInteractions(jdbc, tx);
    }

    @Test
    void rejectsEmailVerificationUsingAllowlistedEmailAloneWithoutConfirmedIdsOrPassword() {
        JdbcClient jdbc = mock(JdbcClient.class);
        TransactionTemplate tx = mock(TransactionTemplate.class);
        ApplicationContext ctx = nonWebContextWithoutAdminRunner();

        // Allowlisted email + admin ID alone (no user ID, no org ID, no ownership password)
        var emailOnly = new MockEnvironment()
                .withProperty("exposync.demo.mode", "verify-registered-emails")
                .withProperty("exposync.demo.admin-user-id", "1")
                .withProperty("exposync.demo.emails", "college.admin@exposync.example");
        assertThrows(IllegalArgumentException.class,
                () -> new DemoAccountProvisioning(jdbc, BCRYPT, emailOnly, tx, ctx)
                        .run(new DefaultApplicationArguments()));

        // Missing college org ID
        var missingOrgId = new MockEnvironment()
                .withProperty("exposync.demo.mode", "verify-registered-emails")
                .withProperty("exposync.demo.admin-user-id", "1")
                .withProperty("exposync.demo.emails", "college.admin@exposync.example")
                .withProperty("exposync.demo.college-admin-user-id", "10")
                .withProperty("EXPOSYNC_DEMO_COLLEGE_ADMIN_PASSWORD", "CollegeAdmin!2026");
        assertThrows(IllegalArgumentException.class,
                () -> new DemoAccountProvisioning(jdbc, BCRYPT, missingOrgId, tx, ctx)
                        .run(new DefaultApplicationArguments()));

        // Missing ownership password
        var missingOwnershipPwd = new MockEnvironment()
                .withProperty("exposync.demo.mode", "verify-registered-emails")
                .withProperty("exposync.demo.admin-user-id", "1")
                .withProperty("exposync.demo.emails", "student@exposync.example")
                .withProperty("exposync.demo.student-user-id", "15")
                .withProperty("exposync.demo.student-college-id", "20");
        assertThrows(IllegalArgumentException.class,
                () -> new DemoAccountProvisioning(jdbc, BCRYPT, missingOwnershipPwd, tx, ctx)
                        .run(new DefaultApplicationArguments()));

        // Conflicting college-id vs student-college-id
        var mismatchedStudentCollege = new MockEnvironment()
                .withProperty("exposync.demo.mode", "verify-registered-emails")
                .withProperty("exposync.demo.admin-user-id", "1")
                .withProperty("exposync.demo.emails", "college.admin@exposync.example,student@exposync.example")
                .withProperty("exposync.demo.college-admin-user-id", "10")
                .withProperty("exposync.demo.college-id", "20")
                .withProperty("EXPOSYNC_DEMO_COLLEGE_ADMIN_PASSWORD", "CollegeAdmin!2026")
                .withProperty("exposync.demo.student-user-id", "15")
                .withProperty("exposync.demo.student-college-id", "99")
                .withProperty("EXPOSYNC_DEMO_STUDENT_PASSWORD", "StudentDemo!2026");
        assertThrows(IllegalArgumentException.class,
                () -> new DemoAccountProvisioning(jdbc, BCRYPT, mismatchedStudentCollege, tx, ctx)
                        .run(new DefaultApplicationArguments()));

        verifyNoInteractions(jdbc, tx);
    }

    @Test
    void rejectsExternalOrUnallowlistedEmailsBeforeOpeningTransaction() {
        JdbcClient jdbc = mock(JdbcClient.class);
        TransactionTemplate tx = mock(TransactionTemplate.class);
        ApplicationContext ctx = nonWebContextWithoutAdminRunner();

        for (String disallowed : new String[]{
                "attacker@evil.example",
                "admin@exposync.example",
                "faculty@exposync.example",
                "college.admin@exposync.example,external@other.example"
        }) {
            var env = new MockEnvironment()
                    .withProperty("exposync.demo.mode", "verify-registered-emails")
                    .withProperty("exposync.demo.admin-user-id", "1")
                    .withProperty("exposync.demo.emails", disallowed);
            var runner = new DemoAccountProvisioning(jdbc, BCRYPT, env, tx, ctx);
            assertThrows(IllegalArgumentException.class, () -> runner.run(new DefaultApplicationArguments()));
        }

        var missingTargets = new MockEnvironment()
                .withProperty("exposync.demo.mode", "verify-registered-emails")
                .withProperty("exposync.demo.admin-user-id", "1");
        assertThrows(IllegalArgumentException.class,
                () -> new DemoAccountProvisioning(jdbc, BCRYPT, missingTargets, tx, ctx)
                        .run(new DefaultApplicationArguments()));

        verifyNoInteractions(jdbc, tx);
    }

    @Test
    void rejectsMissingIdsOrWeakOrDuplicateStaffPasswordsBeforeTransaction() {
        JdbcClient jdbc = mock(JdbcClient.class);
        TransactionTemplate tx = mock(TransactionTemplate.class);
        ApplicationContext ctx = nonWebContextWithoutAdminRunner();

        var missingOrgIds = new MockEnvironment()
                .withProperty("exposync.demo.mode", "provision-staff")
                .withProperty("exposync.demo.admin-user-id", "1")
                .withProperty("EXPOSYNC_DEMO_FACULTY_PASSWORD", "Faculty!Pass2026")
                .withProperty("EXPOSYNC_DEMO_SUPERVISOR_PASSWORD", "Supervisor!Pass2026")
                .withProperty("EXPOSYNC_DEMO_MENTOR_PASSWORD", "Mentor!Pass2026#");
        assertThrows(IllegalArgumentException.class,
                () -> new DemoAccountProvisioning(jdbc, BCRYPT, missingOrgIds, tx, ctx)
                        .run(new DefaultApplicationArguments()));

        var weak = new MockEnvironment()
                .withProperty("exposync.demo.mode", "provision-staff")
                .withProperty("exposync.demo.admin-user-id", "1")
                .withProperty("exposync.demo.college-id", "20")
                .withProperty("exposync.demo.industry-id", "21")
                .withProperty("EXPOSYNC_DEMO_FACULTY_PASSWORD", "short")
                .withProperty("EXPOSYNC_DEMO_SUPERVISOR_PASSWORD", "Supervisor!Pass2026")
                .withProperty("EXPOSYNC_DEMO_MENTOR_PASSWORD", "Mentor!Pass2026#");
        assertThrows(IllegalArgumentException.class,
                () -> new DemoAccountProvisioning(jdbc, BCRYPT, weak, tx, ctx)
                        .run(new DefaultApplicationArguments()));

        var blank = new MockEnvironment()
                .withProperty("exposync.demo.mode", "provision-staff")
                .withProperty("exposync.demo.admin-user-id", "1")
                .withProperty("exposync.demo.college-id", "20")
                .withProperty("exposync.demo.industry-id", "21")
                .withProperty("EXPOSYNC_DEMO_FACULTY_PASSWORD", "                ")
                .withProperty("EXPOSYNC_DEMO_SUPERVISOR_PASSWORD", "Supervisor!Pass2026")
                .withProperty("EXPOSYNC_DEMO_MENTOR_PASSWORD", "Mentor!Pass2026#");
        assertThrows(IllegalArgumentException.class,
                () -> new DemoAccountProvisioning(jdbc, BCRYPT, blank, tx, ctx)
                        .run(new DefaultApplicationArguments()));

        var duplicatePasswords = new MockEnvironment()
                .withProperty("exposync.demo.mode", "provision-staff")
                .withProperty("exposync.demo.admin-user-id", "1")
                .withProperty("exposync.demo.college-id", "20")
                .withProperty("exposync.demo.industry-id", "21")
                .withProperty("EXPOSYNC_DEMO_FACULTY_PASSWORD", "SharedDemo!Pass2026")
                .withProperty("EXPOSYNC_DEMO_SUPERVISOR_PASSWORD", "SharedDemo!Pass2026")
                .withProperty("EXPOSYNC_DEMO_MENTOR_PASSWORD", "Mentor!Pass2026#");
        assertThrows(IllegalArgumentException.class,
                () -> new DemoAccountProvisioning(jdbc, BCRYPT, duplicatePasswords, tx, ctx)
                        .run(new DefaultApplicationArguments()));

        verifyNoInteractions(jdbc, tx);
    }

    @Test
    @SuppressWarnings("unchecked")
    void invokesTransactionBoundaryWhenValidatedInputsArePresent() {
        JdbcClient jdbc = mock(JdbcClient.class, RETURNS_DEEP_STUBS);
        when(jdbc.sql(anyString()).param(any()).query(any(org.springframework.jdbc.core.RowMapper.class)).optional())
                .thenReturn(java.util.Optional.empty());

        TransactionTemplate tx = mock(TransactionTemplate.class);
        when(tx.execute(any())).thenAnswer(inv -> {
            TransactionCallback<?> cb = inv.getArgument(0);
            return cb.doInTransaction(mock(TransactionStatus.class));
        });

        ApplicationContext ctx = nonWebContextWithoutAdminRunner();
        var env = new MockEnvironment()
                .withProperty("exposync.demo.mode", "verify-registered-emails")
                .withProperty("exposync.demo.admin-user-id", "99")
                .withProperty("exposync.demo.emails", "college.admin@exposync.example")
                .withProperty("exposync.demo.college-admin-user-id", "10")
                .withProperty("exposync.demo.college-id", "20")
                .withProperty("EXPOSYNC_DEMO_COLLEGE_ADMIN_PASSWORD", "CollegeAdmin!2026");

        var runner = new DemoAccountProvisioning(jdbc, BCRYPT, env, tx, ctx);
        IllegalStateException thrown = assertThrows(IllegalStateException.class,
                () -> runner.run(new DefaultApplicationArguments()));
        assertTrue(thrown.getMessage().contains("99"));
        verify(tx, times(1)).execute(any());
    }

    private static ApplicationContext nonWebContextWithoutAdminRunner() {
        ApplicationContext ctx = mock(ApplicationContext.class);
        when(ctx.getBeansOfType(AdministratorProvisioning.class)).thenReturn(Map.of());
        return ctx;
    }
}
