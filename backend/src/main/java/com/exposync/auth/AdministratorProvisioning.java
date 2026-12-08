package com.exposync.auth;

import jakarta.validation.Validator;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.util.Arrays;

@Component
@Profile("mysql & provision-admin")
public class AdministratorProvisioning implements ApplicationRunner {
    private final IdentityAccounts accounts;
    private final Validator validator;

    public AdministratorProvisioning(IdentityAccounts accounts, Validator validator) {
        this.accounts = accounts;
        this.validator = validator;
    }

    @Override
    public void run(ApplicationArguments args) {
        var console = System.console();
        if (console == null) throw new IllegalStateException("Administrator provisioning requires an interactive console.");
        String address = console.readLine("Verified administrator email: ");
        if (!validator.validate(new AdminAddress(address)).isEmpty()) {
            throw new IllegalArgumentException("A valid administrator email is required.");
        }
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

    private record AdminAddress(@NotBlank @Email @Size(max = 254) String value) {}
}
