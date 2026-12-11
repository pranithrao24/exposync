package com.exposync.auth;

import com.exposync.user.RoleCode;
import com.exposync.admin.VerificationEvidence.Document;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.List;

import static org.springframework.http.HttpStatus.BAD_REQUEST;

@Service
@Profile("mysql")
public class IdentityAccounts {
    private final JdbcClient jdbc;
    private final PasswordEncoder passwords;
    private final EmailVerificationService verification;

    public IdentityAccounts(JdbcClient jdbc, PasswordEncoder passwords, EmailVerificationService verification) {
        this.jdbc = jdbc;
        this.passwords = passwords;
        this.verification = verification;
    }

    public static String normalize(String email) {
        return email.strip().toLowerCase(Locale.ROOT);
    }

    public static boolean validPassword(String password) {
        return password != null && password.length() >= 12
                && password.getBytes(StandardCharsets.UTF_8).length <= 72;
    }

    @Transactional
    public void register(RoleCode role, String email, String password, String displayName,
                         Long collegeId, String organizationName) {
        register(role, email, password, displayName, collegeId, organizationName, List.of());
    }

    @Transactional
    public void register(RoleCode role, String email, String password, String displayName,
                         Long collegeId, String organizationName, List<Document> evidence) {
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
        if (role == RoleCode.STUDENT) storeStudentProfile(organizationId, userId);
        storeEvidence(organizationId, userId, evidence);
        verification.issueForRegistration(userId, normalize(email));
    }

    void validateGoogleRegistration(RoleCode role, String displayName, Long collegeId, String organizationName) {
        if (role != RoleCode.STUDENT && role != RoleCode.COLLEGE_ADMIN && role != RoleCode.INDUSTRY_ADMIN) {
            throw new ResponseStatusException(BAD_REQUEST, "Invalid registration type");
        }
        if (displayName == null || displayName.isBlank() || displayName.length() > 120) {
            throw new ResponseStatusException(BAD_REQUEST, "Invalid registration details");
        }
        switch (role) {
            case STUDENT -> verifiedCollege(collegeId);
            case COLLEGE_ADMIN -> validateOrganizationName(organizationName);
            case INDUSTRY_ADMIN -> validateOrganizationName(organizationName);
            default -> throw new ResponseStatusException(BAD_REQUEST, "Invalid registration type");
        }
    }

    @Transactional
    void registerGoogle(RoleCode role, GoogleIdentityVerifier.VerifiedIdentity google,
                        String displayName, Long collegeId, String organizationName, List<Document> evidence) {
        validateGoogleRegistration(role, displayName, collegeId, organizationName);
        if (google == null || google.subject() == null
                || !google.subject().matches("[A-Za-z0-9._~-]{1,255}")
                || google.email() == null || google.email().isBlank() || google.email().length() > 254) {
            throw new ResponseStatusException(BAD_REQUEST, "Google identity is invalid");
        }
        long organizationId = switch (role) {
            case STUDENT -> verifiedCollege(collegeId);
            case COLLEGE_ADMIN -> createOrganization("COLLEGE", organizationName);
            case INDUSTRY_ADMIN -> createOrganization("INDUSTRY", organizationName);
            default -> throw new ResponseStatusException(BAD_REQUEST, "Invalid registration type");
        };
        jdbc.sql("""
                INSERT INTO users (email_normalized, password_hash, google_subject, status, email_verified_at)
                VALUES (?, NULL, ?, 'PENDING_VERIFICATION', UTC_TIMESTAMP(6))
                """).params(normalize(google.email()), google.subject()).update();
        long userId = lastInsertedId();
        if (jdbc.sql("INSERT INTO user_roles (user_id, role_id) SELECT ?, id FROM roles WHERE code = ?")
                .params(userId, role.name()).update() != 1) {
            throw new IllegalStateException("The required role is missing");
        }
        jdbc.sql("""
                INSERT INTO account_registrations (user_id, organization_id, display_name) VALUES (?, ?, ?)
                """).params(userId, organizationId, displayName.strip()).update();
        if (role == RoleCode.STUDENT) storeStudentProfile(organizationId, userId);
        storeEvidence(organizationId, userId, evidence);
    }

    private void storeEvidence(long organization, long user, List<Document> evidence) {
        for (var document : evidence) {
            jdbc.sql("""
                    INSERT INTO organization_verification_documents (organization_id, uploaded_by, category, content, media_type)
                    VALUES (?, ?, ?, ?, ?)
                    """).params(organization, user, document.category(), document.content(), document.mediaType()).update();
        }
    }

    private void storeStudentProfile(long college, long user) {
        jdbc.sql("""
                INSERT INTO college_student_profiles (student_user_id, college_id)
                VALUES (?, ?)
                """).params(user, college).update();
    }

    @Transactional
    void linkGoogle(long userId, String googleSubject) {
        int updated = jdbc.sql("""
                UPDATE users SET google_subject = ?
                WHERE id = ? AND status = 'ACTIVE' AND email_verified_at IS NOT NULL
                    AND password_hash IS NOT NULL AND google_subject IS NULL
                """).params(googleSubject, userId).update();
        if (updated != 1) {
            throw new ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT,
                    "This Google account could not be linked.");
        }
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
        validateOrganizationName(name);
        jdbc.sql("INSERT INTO organizations (kind, name) VALUES (?, ?)").params(kind, name.strip()).update();
        long id = lastInsertedId();
        if ("COLLEGE".equals(kind)) {
            jdbc.sql("INSERT INTO college_profiles (college_id) VALUES (?)").param(id).update();
        } else if ("INDUSTRY".equals(kind)) {
            jdbc.sql("INSERT INTO industry_profiles (industry_id) VALUES (?)").param(id).update();
        }
        return id;
    }

    private static void validateOrganizationName(String name) {
        if (name == null || name.isBlank() || name.length() > 160) {
            throw new ResponseStatusException(BAD_REQUEST, "Organization name is required");
        }
    }

    private long verifiedCollege(Long collegeId) {
        if (collegeId == null) throw new ResponseStatusException(BAD_REQUEST, "Select a verified college");
        return jdbc.sql("SELECT id FROM organizations WHERE id = ? AND kind = 'COLLEGE' AND verified_at IS NOT NULL AND suspended_at IS NULL")
                .param(collegeId).query(Long.class).optional()
                .orElseThrow(() -> new ResponseStatusException(BAD_REQUEST, "Select a verified college"));
    }

    private long lastInsertedId() {
        return jdbc.sql("SELECT LAST_INSERT_ID()").query(Long.class).single();
    }
}
