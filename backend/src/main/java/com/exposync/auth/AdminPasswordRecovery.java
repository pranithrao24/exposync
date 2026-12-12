package com.exposync.auth;

import com.exposync.user.RoleCode;
import jakarta.validation.Validator;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Explicitly gated, one-time CLI utility to recover the password of an existing,
 * operator-confirmed active PLATFORM_ADMIN account when email delivery is disabled.
 * Never activates during normal web startup and exposes no HTTP endpoints.
 */
@Component
@Profile("mysql & provision-admin")
@ConditionalOnProperty(name = "exposync.admin.recover-user-id")
public class AdminPasswordRecovery implements ApplicationRunner {
    static final String PROP_USER_ID = "exposync.admin.recover-user-id";
    static final String PROP_EMAIL = "exposync.admin.recover-email";
    static final String PROP_CONFIRM = "exposync.admin.recover-confirm";
    static final String CONFIRM_TOKEN = "CONFIRM_PASSWORD_RECOVERY";

    static final String ENV_PASSWORD = "EXPOSYNC_RECOVER_ADMIN_PASSWORD";
    static final String ENV_PASSWORD_CONFIRM = "EXPOSYNC_RECOVER_ADMIN_PASSWORD_CONFIRM";

    static final String AUDIT_ACTION = "ADMIN_PASSWORD_RECOVERED";
    static final String AUDIT_REASON =
            "Operator-authorized CLI administrator password recovery; active sessions revoked.";

    private final JdbcClient jdbc;
    private final PasswordEncoder passwords;
    private final Validator validator;
    private final Environment environment;
    private final TransactionTemplate transactions;
    private final ApplicationContext context;

    public AdminPasswordRecovery(JdbcClient jdbc,
                                 PasswordEncoder passwords,
                                 Validator validator,
                                 Environment environment,
                                 TransactionTemplate transactions,
                                 ApplicationContext context) {
        this.jdbc = jdbc;
        this.passwords = passwords;
        this.validator = validator;
        this.environment = environment;
        this.transactions = transactions;
        this.context = context;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (context instanceof WebApplicationContext) {
            throw new IllegalStateException("Administrator password recovery cannot run inside a web server context.");
        }
        ensureMutuallyExclusive();
        rejectPasswordCliArguments(args);

        long targetUserId = parsePositiveId(environment.getProperty(PROP_USER_ID), PROP_USER_ID);
        String normalizedEmail = validateAndNormalizeEmail(environment.getProperty(PROP_EMAIL));
        requireConfirmation(environment.getProperty(PROP_CONFIRM));

        String envPassword = environment.getProperty(ENV_PASSWORD, "");
        String envConfirm = environment.getProperty(ENV_PASSWORD_CONFIRM, "");
        if (!envPassword.isEmpty() || !envConfirm.isEmpty()) {
            recoverFromEnvironment(targetUserId, normalizedEmail, envPassword, envConfirm);
            return;
        }

        var console = System.console();
        if (console == null) {
            throw new IllegalStateException(
                    "Administrator password recovery requires an interactive console or "
                            + ENV_PASSWORD + " and " + ENV_PASSWORD_CONFIRM + ".");
        }

        char[] password = console.readPassword("New administrator password: ");
        if (password == null) {
            throw new IllegalArgumentException("A non-blank administrator password is required.");
        }
        try {
            char[] confirmation = console.readPassword("Confirm new administrator password: ");
            if (confirmation == null) {
                throw new IllegalArgumentException("Password confirmation is required.");
            }
            try {
                if (!Arrays.equals(password, confirmation)) {
                    throw new IllegalArgumentException("Administrator password confirmation does not match.");
                }
                String newPassword = new String(password);
                validatePasswordStrength(newPassword);
                int revoked = recoverInTransaction(targetUserId, normalizedEmail, newPassword);
                console.printf("Administrator password recovered for user ID %d; %d active session(s) revoked.%n",
                        targetUserId, revoked);
            } finally {
                Arrays.fill(confirmation, '\0');
            }
        } finally {
            Arrays.fill(password, '\0');
        }
    }

    private void ensureMutuallyExclusive() {
        String demoMode = environment.getProperty("exposync.demo.mode", "").strip();
        if (!context.getBeansOfType(AdministratorProvisioning.class).isEmpty()
                || !context.getBeansOfType(DemoAccountProvisioning.class).isEmpty()
                || (!demoMode.isEmpty() && !"false".equalsIgnoreCase(demoMode))
                || !environment.getProperty("EXPOSYNC_ADMIN_EMAIL", "").isBlank()
                || !environment.getProperty("EXPOSYNC_ADMIN_PASSWORD", "").isEmpty()) {
            throw new IllegalStateException(
                    "Administrator password recovery cannot run alongside administrator or demo provisioning.");
        }
    }

    private void rejectPasswordCliArguments(ApplicationArguments args) {
        if (args == null) {
            return;
        }
        for (String arg : args.getSourceArgs()) {
            if (arg == null) {
                continue;
            }
            String optionKey = arg.contains("=") ? arg.substring(0, arg.indexOf('=')) : arg;
            if (optionKey.toLowerCase(Locale.ROOT).contains("password")) {
                throw new IllegalArgumentException(
                        "Passwords must not be supplied via command-line arguments; use the interactive console or environment variables.");
            }
        }
        for (String optionName : args.getOptionNames()) {
            if (optionName != null && optionName.toLowerCase(Locale.ROOT).contains("password")) {
                throw new IllegalArgumentException(
                        "Passwords must not be supplied via command-line arguments; use the interactive console or environment variables.");
            }
        }
    }

    private void recoverFromEnvironment(long targetUserId,
                                        String normalizedEmail,
                                        String newPassword,
                                        String confirmPassword) {
        if (newPassword.isEmpty() || confirmPassword.isEmpty()) {
            throw new IllegalArgumentException(
                    "Both " + ENV_PASSWORD + " and " + ENV_PASSWORD_CONFIRM + " must be provided together.");
        }
        if (!MessageDigest.isEqual(
                newPassword.getBytes(StandardCharsets.UTF_8),
                confirmPassword.getBytes(StandardCharsets.UTF_8))) {
            throw new IllegalArgumentException("Administrator password confirmation does not match.");
        }
        validatePasswordStrength(newPassword);
        int revoked = recoverInTransaction(targetUserId, normalizedEmail, newPassword);
        System.out.println("Administrator password recovered for user ID " + targetUserId
                + "; " + revoked + " active session(s) revoked.");
    }

    private int recoverInTransaction(long targetUserId, String normalizedEmail, String newPassword) {
        Integer revokedCount = transactions.execute(status -> {
            LockedAdmin admin = jdbc.sql("""
                    SELECT id, email_normalized, password_hash, status,
                           email_verified_at IS NOT NULL AS email_verified
                    FROM users
                    WHERE id = ?
                    FOR UPDATE
                    """)
                    .param(targetUserId)
                    .query((row, n) -> new LockedAdmin(
                            row.getLong("id"),
                            row.getString("email_normalized"),
                            row.getString("password_hash"),
                            row.getString("status"),
                            row.getBoolean("email_verified")))
                    .optional()
                    .orElseThrow(() -> new IllegalStateException(
                            "Target administrator user ID " + targetUserId + " does not exist."));

            if (!normalizedEmail.equals(admin.emailNormalized())) {
                throw new IllegalStateException(
                        "Target administrator user ID " + targetUserId + " does not match the provided email.");
            }
            if (!"ACTIVE".equals(admin.status())) {
                throw new IllegalStateException(
                        "Target administrator user ID " + targetUserId + " must have ACTIVE status.");
            }
            if (!admin.emailVerified()) {
                throw new IllegalStateException(
                        "Target administrator user ID " + targetUserId + " must have a verified email.");
            }

            List<String> roles = jdbc.sql("""
                    SELECT r.code
                    FROM user_roles ur
                    JOIN roles r ON r.id = ur.role_id
                    WHERE ur.user_id = ?
                    FOR UPDATE
                    """)
                    .param(targetUserId)
                    .query(String.class)
                    .list();
            if (roles.size() != 1 || !RoleCode.PLATFORM_ADMIN.name().equals(roles.getFirst())) {
                throw new IllegalStateException(
                        "Target user ID " + targetUserId + " must hold the sole PLATFORM_ADMIN role.");
            }

            boolean hasOrgRegistration = jdbc.sql("""
                    SELECT user_id FROM account_registrations WHERE user_id = ? FOR UPDATE
                    """)
                    .param(targetUserId)
                    .query(Long.class)
                    .optional()
                    .isPresent();
            if (hasOrgRegistration) {
                throw new IllegalStateException(
                        "Target administrator user ID " + targetUserId
                                + " cannot be associated with an organization registration.");
            }

            if (admin.passwordHash() != null && passwords.matches(newPassword, admin.passwordHash())) {
                throw new IllegalArgumentException(
                        "New administrator password must differ from the current password.");
            }

            String encodedHash = passwords.encode(newPassword);
            int updatedUsers = jdbc.sql("""
                    UPDATE users
                    SET password_hash = ?
                    WHERE id = ?
                      AND email_normalized = ?
                      AND status = 'ACTIVE'
                      AND email_verified_at IS NOT NULL
                    """)
                    .param(encodedHash)
                    .param(targetUserId)
                    .param(normalizedEmail)
                    .update();
            if (updatedUsers != 1) {
                throw new IllegalStateException(
                        "Failed to update password for target administrator user ID " + targetUserId + ".");
            }

            int revokedSessions = jdbc.sql("""
                    UPDATE auth_sessions
                    SET revoked_at = UTC_TIMESTAMP(6)
                    WHERE user_id = ? AND revoked_at IS NULL
                    """)
                    .param(targetUserId)
                    .update();

            int insertedAudit = jdbc.sql("""
                    INSERT INTO admin_audit_events (actor_id, action, target_type, target_id, outcome, reason)
                    VALUES (?, ?, 'USER', ?, 'SUCCESS', ?)
                    """)
                    .param(targetUserId)
                    .param(AUDIT_ACTION)
                    .param(targetUserId)
                    .param(AUDIT_REASON)
                    .update();
            if (insertedAudit != 1) {
                throw new IllegalStateException("Failed to record administrator password recovery audit event.");
            }

            return revokedSessions;
        });
        return revokedCount == null ? 0 : revokedCount;
    }

    private long parsePositiveId(String raw, String propertyName) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("Missing required property " + propertyName + ".");
        }
        try {
            long value = Long.parseLong(raw.strip());
            if (value <= 0) {
                throw new IllegalArgumentException(propertyName + " must be a positive integer.");
            }
            return value;
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException(propertyName + " must be a positive integer.");
        }
    }

    private String validateAndNormalizeEmail(String rawEmail) {
        String address = rawEmail == null ? "" : rawEmail.strip();
        if (!validator.validate(new RecoveryAddress(address)).isEmpty()) {
            throw new IllegalArgumentException("A valid administrator email is required for " + PROP_EMAIL + ".");
        }
        return IdentityAccounts.normalize(address);
    }

    private void requireConfirmation(String rawConfirm) {
        if (rawConfirm == null || !CONFIRM_TOKEN.equals(rawConfirm.strip())) {
            throw new IllegalArgumentException(
                    "Explicit confirmation " + PROP_CONFIRM + "=" + CONFIRM_TOKEN + " is required.");
        }
    }

    private void validatePasswordStrength(String password) {
        if (password == null || password.isBlank() || !IdentityAccounts.validPassword(password)) {
            throw new IllegalArgumentException(
                    "Password must be non-blank, at least 12 characters, and at most 72 UTF-8 bytes.");
        }
    }

    private record RecoveryAddress(@NotBlank @Email @Size(max = 254) String value) {}

    private record LockedAdmin(long id,
                               String emailNormalized,
                               String passwordHash,
                               String status,
                               boolean emailVerified) {}
}
