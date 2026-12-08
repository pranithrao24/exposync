package com.exposync.auth;

import com.exposync.user.RoleCode;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

import static org.springframework.http.HttpStatus.BAD_REQUEST;
import static org.springframework.http.HttpStatus.CONFLICT;

@Service
@Profile("mysql")
public class IdentityAccounts {
    private final JdbcClient jdbc;
    private final PasswordEncoder passwords;

    public IdentityAccounts(JdbcClient jdbc, PasswordEncoder passwords) {
        this.jdbc = jdbc;
        this.passwords = passwords;
    }

    static String normalize(String email) {
        return email.strip().toLowerCase(Locale.ROOT);
    }

    static boolean validPassword(String password) {
        return password != null && password.length() >= 12
                && password.getBytes(StandardCharsets.UTF_8).length <= 72;
    }

    @Transactional
    public void register(RoleCode role, String email, String password, String displayName,
                         Long collegeId, String organizationName) {
        if (!validPassword(password) || displayName == null || displayName.isBlank()) {
            throw new ResponseStatusException(BAD_REQUEST, "Invalid registration details");
        }
        long organizationId = switch (role) {
            case STUDENT -> verifiedCollege(collegeId);
            case COLLEGE_ADMIN -> createOrganization("COLLEGE", organizationName);
            case INDUSTRY_ADMIN -> createOrganization("INDUSTRY", organizationName);
            default -> throw new ResponseStatusException(BAD_REQUEST, "Invalid registration type");
        };
        long userId = createUser(email, password, role, false);
        jdbc.sql("""
                INSERT INTO account_registrations (user_id, organization_id, display_name) VALUES (?, ?, ?)
                """).params(userId, organizationId, displayName.strip()).update();
    }

    @Transactional
    public void provisionAdmin(String email, String password) {
        if (!validPassword(password)) throw new IllegalArgumentException("Use a password of at least 12 characters and at most 72 UTF-8 bytes.");
        createUser(email, password, RoleCode.PLATFORM_ADMIN, true);
    }

    private long createUser(String email, String password, RoleCode role, boolean administrator) {
        String normalized = normalize(email);
        if (normalized.length() > 254 || normalized.isBlank()) {
            throw new ResponseStatusException(BAD_REQUEST, "Invalid email");
        }
        if (jdbc.sql("SELECT COUNT(*) FROM users WHERE email_normalized = ?").param(normalized).query(Long.class).single() > 0) {
            throw new ResponseStatusException(CONFLICT, "Account could not be created");
        }
        jdbc.sql("""
                INSERT INTO users (email_normalized, password_hash, status, email_verified_at)
                VALUES (?, ?, ?, IF(?, UTC_TIMESTAMP(6), NULL))
                """).params(normalized, passwords.encode(password),
                        administrator ? "ACTIVE" : "PENDING_VERIFICATION", administrator).update();
        long id = lastInsertedId();
        if (jdbc.sql("INSERT INTO user_roles (user_id, role_id) SELECT ?, id FROM roles WHERE code = ?")
                .params(id, role.name()).update() != 1) {
            throw new IllegalStateException("The required role is missing");
        }
        return id;
    }

    private long createOrganization(String kind, String name) {
        if (name == null || name.isBlank() || name.length() > 160) {
            throw new ResponseStatusException(BAD_REQUEST, "Organization name is required");
        }
        jdbc.sql("INSERT INTO organizations (kind, name) VALUES (?, ?)").params(kind, name.strip()).update();
        return lastInsertedId();
    }

    private long verifiedCollege(Long collegeId) {
        if (collegeId == null) throw new ResponseStatusException(BAD_REQUEST, "Select a verified college");
        return jdbc.sql("SELECT id FROM organizations WHERE id = ? AND kind = 'COLLEGE' AND verified_at IS NOT NULL")
                .param(collegeId).query(Long.class).optional()
                .orElseThrow(() -> new ResponseStatusException(BAD_REQUEST, "Select a verified college"));
    }

    private long lastInsertedId() {
        return jdbc.sql("SELECT LAST_INSERT_ID()").query(Long.class).single();
    }
}
