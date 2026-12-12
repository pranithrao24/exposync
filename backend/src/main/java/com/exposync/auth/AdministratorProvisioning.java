package com.exposync.auth;

import jakarta.validation.Validator;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.Arrays;

/**
 * Provisions a platform administrator account either interactively via console
 * or headlessly for one-time cloud container execution.
 */
@Component
@Profile("mysql & provision-admin")
@ConditionalOnProperty(name = "exposync.demo.mode", havingValue = "false", matchIfMissing = true)
public class AdministratorProvisioning implements ApplicationRunner {
    private static final String ADMIN_EMAIL_ENV = "EXPOSYNC_ADMIN_EMAIL";
    private static final String ADMIN_PASSWORD_ENV = "EXPOSYNC_ADMIN_PASSWORD";

    private final IdentityAccounts accounts;
    private final Validator validator;
    private final Environment environment;

    @Autowired
    public AdministratorProvisioning(IdentityAccounts accounts, Validator validator, Environment environment) {
        this.accounts = accounts;
        this.validator = validator;
        this.environment = environment;
    }

    @Override
    public void run(ApplicationArguments args) {
        String envEmail = environment.getProperty(ADMIN_EMAIL_ENV, "");
        String envPassword = environment.getProperty(ADMIN_PASSWORD_ENV, "");
        if (!envEmail.isBlank() || !envPassword.isEmpty()) {
            provisionFromEnvironment(envEmail, envPassword);
            return;
        }
        var console = System.console();
        if (console == null) {
            throw new IllegalStateException(
                    "Administrator provisioning requires an interactive console or EXPOSYNC_ADMIN_EMAIL and EXPOSYNC_ADMIN_PASSWORD.");
        }
        String address = console.readLine("Verified administrator email: ");
        validateAddress(address);
        char[] password = console.readPassword("Administrator password: ");
        if (password == null) throw new IllegalArgumentException("A password is required.");
        try {
            char[] confirmation = console.readPassword("Confirm password: ");
            try {
                if (!Arrays.equals(password, confirmation)) throw new IllegalArgumentException("Passwords do not match.");
                accounts.provisionAdmin(address, new String(password));
            } finally {
                if (confirmation != null) Arrays.fill(confirmation, '\0');
            }
            console.printf("Administrator account provisioned.%n");
        } finally {
            Arrays.fill(password, '\0');
        }
    }

    private void provisionFromEnvironment(String rawEmail, String password) {
        if (rawEmail.isBlank() || password.isEmpty()) {
            throw new IllegalArgumentException(
                    "Both EXPOSYNC_ADMIN_EMAIL and EXPOSYNC_ADMIN_PASSWORD must be provided together.");
        }
        String address = rawEmail.strip();
        validateAddress(address);
        if (password.isBlank()) {
            throw new IllegalArgumentException("A non-blank administrator password is required.");
        }
        accounts.provisionAdmin(address, password);
        System.out.println("Administrator account provisioned.");
    }

    private void validateAddress(String address) {
        if (!validator.validate(new AdminAddress(address)).isEmpty()) {
            throw new IllegalArgumentException("A valid administrator email is required.");
        }
    }

    private record AdminAddress(@NotBlank @Email @Size(max = 254) String value) {}
}
