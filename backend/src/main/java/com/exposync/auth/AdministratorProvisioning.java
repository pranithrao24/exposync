package com.exposync.auth;

import jakarta.validation.Validator;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.web.context.WebApplicationContext;

import java.util.Arrays;

/**
 * Provisions a platform administrator account either interactively via console
 * or headlessly for one-time cloud container execution.
 */
@Component
@Profile("mysql & provision-admin")
@ConditionalOnExpression("('${exposync.demo.mode:false}'.trim().isEmpty() || '${exposync.demo.mode:false}'.trim().equalsIgnoreCase('false')) && '${exposync.admin.recover-user-id:false}'.trim().equalsIgnoreCase('false')")
public class AdministratorProvisioning implements ApplicationRunner {
    private static final String ADMIN_EMAIL_ENV = "EXPOSYNC_ADMIN_EMAIL";
    private static final String ADMIN_PASSWORD_ENV = "EXPOSYNC_ADMIN_PASSWORD";

    private final IdentityAccounts accounts;
    private final Validator validator;
    private final Environment environment;
    private final ApplicationContext context;

    public AdministratorProvisioning(IdentityAccounts accounts, Validator validator, Environment environment) {
        this(accounts, validator, environment, null);
    }

    @Autowired
    AdministratorProvisioning(IdentityAccounts accounts,
                              Validator validator,
                              Environment environment,
                              ApplicationContext context) {
        this.accounts = accounts;
        this.validator = validator;
        this.environment = environment;
        this.context = context;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (context instanceof WebApplicationContext) {
            throw new IllegalStateException("Administrator provisioning cannot run inside a web server context.");
        }
        String demoMode = environment.getProperty("exposync.demo.mode", "").strip();
        String recoverUserId = environment.getProperty("exposync.admin.recover-user-id", "").strip();
        if ((context != null && (!context.getBeansOfType(DemoAccountProvisioning.class).isEmpty()
                || !context.getBeansOfType(AdminPasswordRecovery.class).isEmpty()))
                || (!demoMode.isEmpty() && !"false".equalsIgnoreCase(demoMode))
                || (!recoverUserId.isEmpty() && !"false".equalsIgnoreCase(recoverUserId))
                || !environment.getProperty("exposync.admin.recover-email", "").isBlank()
                || !environment.getProperty("exposync.admin.recover-confirm", "").isBlank()) {
            throw new IllegalStateException("Administrator provisioning cannot run alongside demo provisioning or password recovery.");
        }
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
