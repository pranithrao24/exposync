package com.exposync.industry;

import com.exposync.auth.AuthService;
import com.exposync.auth.IdentityAccounts;
import com.exposync.auth.VerificationMail;
import com.exposync.industry.IndustryModels.*;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.net.URI;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import static org.springframework.http.HttpStatus.*;

@Service
@Profile("mysql & !provision-admin")
public class IndustryService implements IndustryOperations {
    private static final Set<String> STAFF_ROLES = Set.of("INDUSTRY_SUPERVISOR", "INDUSTRY_MENTOR");
    private static final Set<String> STAFF_STATUSES = Set.of("INVITED", "ACTIVE", "INACTIVE");

    private final JdbcClient jdbc;
    private final PasswordEncoder passwords;
    private final VerificationMail mail;
    private final ApplicationEventPublisher events;
    private final SecureRandom random = new SecureRandom();

    public IndustryService(JdbcClient jdbc, PasswordEncoder passwords, VerificationMail mail,
                          ApplicationEventPublisher events) {
        this.jdbc = jdbc;
        this.passwords = passwords;
        this.mail = mail;
        this.events = events;
    }

    @Override
    public Overview overview(long actorId) {
        Scope scope = scope(actorId, false);
        AccountView account = accountView(actorId, scope.industryId());
        Statistics stats = scope.industryAdmin() ? statistics(scope.industryId()) : null;
        return new Overview(scope.industryId(), account.industryName(), account.name(), account.email(),
                scope.industryAdmin() ? "INDUSTRY_ADMIN" : String.join(", ", scope.staffRoles()),
                scope.industryAdmin(), stats == null ? null : stats.activeSupervisors(),
                stats == null ? null : stats.activeMentors(), stats == null ? null : stats.pendingInvitations(),
                scope.industryAdmin() ? recentActivity(scope.industryId()) : List.of());
    }

    @Override
    public IndustryProfile profile(long actorId) {
        Scope scope = scope(actorId, false);
        return jdbc.sql("""
                SELECT o.id AS industry_id, o.name AS industry_name,
                       CASE WHEN o.suspended_at IS NOT NULL THEN 'SUSPENDED'
                            WHEN o.verified_at IS NOT NULL THEN 'VERIFIED' ELSE 'PENDING' END AS verification_status,
                       a.display_name AS account_name, u.email_normalized AS account_email,
                       p.industry_type, p.description, p.address, p.contact_email, p.contact_phone, p.website
                FROM organizations o
                JOIN account_registrations a ON a.organization_id = o.id AND a.user_id = ?
                JOIN users u ON u.id = a.user_id
                LEFT JOIN industry_profiles p ON p.industry_id = o.id
                WHERE o.id = ? AND o.kind = 'INDUSTRY'
                """).params(actorId, scope.industryId()).query(IndustryProfile.class).optional()
                .orElseThrow(() -> new ResponseStatusException(FORBIDDEN));
    }

    @Override
    @Transactional
    public IndustryProfile updateProfile(long actorId, ProfileUpdate update) {
        Scope scope = scope(actorId, true);
        lockIndustry(scope.industryId());
        String website = clean(update.website());
        validateWebsite(website);
        jdbc.sql("""
                INSERT INTO industry_profiles
                    (industry_id, industry_type, description, address, contact_email, contact_phone, website)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE industry_type = VALUES(industry_type),
                    description = VALUES(description), address = VALUES(address),
                    contact_email = VALUES(contact_email), contact_phone = VALUES(contact_phone),
                    website = VALUES(website)
                """).params(scope.industryId(), clean(update.industryType()), clean(update.description()),
                clean(update.address()), clean(update.contactEmail()), clean(update.contactPhone()), website).update();
        audit(scope.industryId(), actorId, "INDUSTRY_PROFILE_UPDATED", "INDUSTRY", scope.industryId(), null);
        return profile(actorId);
    }

    @Override
    public List<StaffMember> staff(long actorId, String rawSearch, String rawRole, String rawStatus) {
        Scope scope = scope(actorId, true);
        String role = filter(rawRole, STAFF_ROLES, "role");
        String status = filter(rawStatus, STAFF_STATUSES, "status");
        String pattern = "%" + normalizedSearch(rawSearch) + "%";
        var accepted = jdbc.sql("""
                SELECT s.user_id AS user_id, NULL AS invitation_id, a.display_name AS name,
                       u.email_normalized AS email, s.role_code AS role,
                       CASE WHEN s.is_active THEN 'ACTIVE' ELSE 'INACTIVE' END AS status,
                       u.status AS account_status, u.email_verified_at IS NOT NULL AS email_verified,
                       CAST(s.created_at AS CHAR) AS created_at
                FROM industry_staff s
                JOIN account_registrations a
                    ON a.organization_id = s.industry_id AND a.user_id = s.user_id
                JOIN users u ON u.id = s.user_id
                WHERE s.industry_id = ?
                    AND (? = '%%' OR LOWER(a.display_name) LIKE LOWER(?) OR LOWER(u.email_normalized) LIKE LOWER(?))
                    AND (? = '' OR s.role_code = ?)
                    AND (? = '' OR (CASE WHEN s.is_active THEN 'ACTIVE' ELSE 'INACTIVE' END) = ?)
                ORDER BY a.display_name, s.role_code, s.user_id
                """).params(scope.industryId(), pattern, pattern, pattern, role, role, status, status)
                .query(StaffMember.class).list();
        var invited = List.<StaffMember>of();
        if (status.isEmpty() || status.equals("INVITED")) {
            invited = jdbc.sql("""
                    SELECT NULL AS user_id, i.id AS invitation_id, i.display_name AS name,
                           i.email_normalized AS email, i.role_code AS role, 'INVITED' AS status,
                           'INVITED' AS account_status, TRUE AS email_verified,
                           CAST(i.created_at AS CHAR) AS created_at
                    FROM industry_staff_invitations i
                    WHERE i.industry_id = ? AND i.accepted_at IS NULL AND i.revoked_at IS NULL
                        AND i.expires_at > UTC_TIMESTAMP(6)
                        AND (? = '%%' OR LOWER(i.display_name) LIKE LOWER(?) OR LOWER(i.email_normalized) LIKE LOWER(?))
                        AND (? = '' OR i.role_code = ?)
                    ORDER BY i.display_name, i.role_code, i.id
                    """).params(scope.industryId(), pattern, pattern, pattern, role, role)
                    .query(StaffMember.class).list();
        }
        List<StaffMember> result = new ArrayList<>(accepted);
        result.addAll(invited);
        result.sort((first, second) -> {
            int name = String.CASE_INSENSITIVE_ORDER.compare(first.name(), second.name());
            return name != 0 ? name : first.role().compareTo(second.role());
        });
        return result;
    }

    @Override
    @Transactional
    public void inviteStaff(long actorId, StaffInvite invite) {
        Scope scope = scope(actorId, true);
        lockIndustry(scope.industryId());
        if (!mail.enabled()) {
            throw new ResponseStatusException(SERVICE_UNAVAILABLE,
                    "Industry staff invitations require configured email delivery.");
        }
        String name = requiredText(invite.displayName(), 120, "Staff name is required.");
        String role = validRole(invite.role());
        String email = IdentityAccounts.normalize(invite.email());
        if (email.isBlank() || email.length() > 254 || !email.matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")) {
            throw new ResponseStatusException(BAD_REQUEST, "Enter a valid staff email address.");
        }
        ExistingAccount existing = jdbc.sql("""
                SELECT a.organization_id, u.status, u.email_verified_at IS NOT NULL AS email_verified,
                       a.verified_at IS NOT NULL AS registration_verified
                FROM users u LEFT JOIN account_registrations a ON a.user_id = u.id
                WHERE u.email_normalized = ?
                """).param(email).query((row, n) -> new ExistingAccount(
                row.getObject("organization_id", Long.class), row.getString("status"),
                row.getBoolean("email_verified"), row.getBoolean("registration_verified"))).optional().orElse(null);
        if (existing != null && (!Long.valueOf(scope.industryId()).equals(existing.organizationId())
                || !"ACTIVE".equals(existing.status()) || !existing.emailVerified() || !existing.registrationVerified())) {
            throw new ResponseStatusException(CONFLICT,
                    "An existing account cannot be invited to this industry.");
        }
        if (existing != null && jdbc.sql("""
                SELECT user_id FROM industry_staff
                WHERE industry_id = ? AND user_id = (
                    SELECT id FROM users WHERE email_normalized = ?
                ) AND role_code = ?
                """).params(scope.industryId(), email, role).query(Long.class).optional().isPresent()) {
            throw new ResponseStatusException(CONFLICT, "That account already has this industry role.");
        }

        jdbc.sql("""
                UPDATE industry_staff_invitations
                SET pending_email = NULL, revoked_at = UTC_TIMESTAMP(6)
                WHERE pending_email = ? AND expires_at <= UTC_TIMESTAMP(6)
                """).param(email).update();
        if (jdbc.sql("SELECT id FROM industry_staff_invitations WHERE pending_email = ?")
                .param(email).query(Long.class).optional().isPresent()) {
            throw new ResponseStatusException(CONFLICT, "An active invitation already exists for that email.");
        }

        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        try {
            jdbc.sql("""
                    INSERT INTO industry_staff_invitations
                        (industry_id, invited_by, display_name, email_normalized, pending_email,
                         role_code, token_digest, expires_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, TIMESTAMPADD(HOUR, 24, UTC_TIMESTAMP(6)))
                    """).params(scope.industryId(), actorId, name, email, email, role, AuthService.digest(token)).update();
        } catch (DuplicateKeyException duplicate) {
            throw new ResponseStatusException(CONFLICT, "An active invitation already exists for that email.");
        }
        long invitationId = lastInsertedId();
        events.publishEvent(new VerificationMail.IndustryInvitation(email, token, 24, role));
        audit(scope.industryId(), actorId, "INDUSTRY_STAFF_INVITED", "INDUSTRY_INVITATION",
                invitationId, role);
    }

    @Override
    @Transactional
    public void setStaffActive(long actorId, long userId, String rawRole, boolean active) {
        Scope scope = scope(actorId, true);
        String role = validRole(rawRole);
        if (actorId == userId) throw new ResponseStatusException(CONFLICT, "Administrators cannot change their own staff status.");
        lockIndustry(scope.industryId());
        StaffAccount target = jdbc.sql("""
                SELECT u.status, u.email_verified_at IS NOT NULL AS email_verified
                FROM users u
                JOIN account_registrations a ON a.user_id = u.id AND a.organization_id = ?
                WHERE u.id = ? FOR UPDATE
                """).params(scope.industryId(), userId).query((row, n) ->
                new StaffAccount(row.getString("status"), row.getBoolean("email_verified"))).optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
        if (active && (!"ACTIVE".equals(target.status()) || !target.emailVerified())) {
            throw new ResponseStatusException(CONFLICT, "Only active, email-verified accounts can be reactivated.");
        }
        int updated = jdbc.sql("""
                UPDATE industry_staff SET is_active = ?
                WHERE industry_id = ? AND user_id = ? AND role_code = ? AND is_active <> ?
                """).params(active, scope.industryId(), userId, role, active).update();
        if (updated == 0) {
            boolean exists = jdbc.sql("""
                    SELECT user_id FROM industry_staff
                    WHERE industry_id = ? AND user_id = ? AND role_code = ?
                    """).params(scope.industryId(), userId, role).query(Long.class).optional().isPresent();
            if (!exists) throw new ResponseStatusException(NOT_FOUND);
            return;
        }
        revokeSessions(userId);
        audit(scope.industryId(), actorId, active ? "INDUSTRY_STAFF_ACTIVATED" : "INDUSTRY_STAFF_DEACTIVATED",
                "INDUSTRY_STAFF", userId, role);
    }

    @Override
    @Transactional
    public void revokeInvitation(long actorId, long invitationId) {
        Scope scope = scope(actorId, true);
        lockIndustry(scope.industryId());
        int updated = jdbc.sql("""
                UPDATE industry_staff_invitations
                SET pending_email = NULL, revoked_at = UTC_TIMESTAMP(6)
                WHERE id = ? AND industry_id = ? AND accepted_at IS NULL AND revoked_at IS NULL
                """).params(invitationId, scope.industryId()).update();
        if (updated == 0) throw new ResponseStatusException(NOT_FOUND, "Invitation not found or already used.");
        audit(scope.industryId(), actorId, "INDUSTRY_STAFF_INVITATION_REVOKED",
                "INDUSTRY_INVITATION", invitationId, null);
    }

    @Override
    @Transactional
    public void acceptInvitation(String rawToken, String password, Long existingUserId) {
        if (rawToken == null || !rawToken.matches("[A-Za-z0-9_-]{43}")) {
            throw new ResponseStatusException(BAD_REQUEST, "Invitation link is invalid or expired.");
        }
        String digest = AuthService.digest(rawToken);
        InvitationKey key = jdbc.sql("""
                SELECT id, industry_id FROM industry_staff_invitations
                WHERE token_digest = ? AND pending_email IS NOT NULL
                    AND accepted_at IS NULL AND revoked_at IS NULL AND expires_at > UTC_TIMESTAMP(6)
                """).param(digest).query((row, n) ->
                new InvitationKey(row.getLong("id"), row.getLong("industry_id"))).optional()
                .orElseThrow(() -> new ResponseStatusException(BAD_REQUEST, "Invitation link is invalid or expired."));
        lockIndustryApproved(key.industryId());
        InvitationRow invitation = jdbc.sql("""
                SELECT id, industry_id, invited_by, display_name, email_normalized, role_code
                FROM industry_staff_invitations
                WHERE id = ? AND token_digest = ? AND pending_email IS NOT NULL
                    AND accepted_at IS NULL AND revoked_at IS NULL AND expires_at > UTC_TIMESTAMP(6)
                FOR UPDATE
                """).params(key.id(), digest).query((row, n) -> new InvitationRow(
                row.getLong("id"), row.getLong("industry_id"), row.getLong("invited_by"),
                row.getString("display_name"), row.getString("email_normalized"), row.getString("role_code")))
                .optional().orElseThrow(() -> new ResponseStatusException(BAD_REQUEST, "Invitation link is invalid or expired."));

        Long userId = findExistingUser(invitation.email());
        if (userId == null) {
            if (existingUserId != null) {
                throw new ResponseStatusException(CONFLICT, "Sign out before accepting an invitation for a new account.");
            }
            if (!IdentityAccounts.validPassword(password)) {
                throw new ResponseStatusException(BAD_REQUEST, "Use a password of at least 12 characters.");
            }
            try {
                jdbc.sql("""
                        INSERT INTO users (email_normalized, password_hash, status, email_verified_at)
                        VALUES (?, ?, 'ACTIVE', UTC_TIMESTAMP(6))
                        """).params(invitation.email(), passwords.encode(password)).update();
            } catch (DuplicateKeyException duplicate) {
                throw new ResponseStatusException(CONFLICT,
                        "An account already uses this invitation. Sign in with that account and retry.");
            }
            userId = lastInsertedId();
            addRole(userId, invitation.role());
            jdbc.sql("""
                    INSERT INTO account_registrations
                        (user_id, organization_id, display_name, verified_at, verified_by)
                    VALUES (?, ?, ?, UTC_TIMESTAMP(6), ?)
                    """).params(userId, invitation.industryId(), invitation.displayName(), invitation.invitedBy()).update();
        } else {
            if (!userId.equals(existingUserId)) {
                throw new ResponseStatusException(CONFLICT,
                        "Sign in with the account that received this invitation, then reopen the invitation link.");
            }
            lockExistingUser(userId, invitation);
            boolean alreadyHasRole = jdbc.sql("""
                    SELECT ur.user_id FROM user_roles ur
                    JOIN roles r ON r.id = ur.role_id
                    WHERE ur.user_id = ? AND r.code = ?
                    """).params(userId, invitation.role()).query(Long.class).optional().isPresent();
            boolean alreadyMember = jdbc.sql("""
                    SELECT user_id FROM industry_staff
                    WHERE industry_id = ? AND user_id = ? AND role_code = ?
                    """).params(invitation.industryId(), userId, invitation.role())
                    .query(Long.class).optional().isPresent();
            if (alreadyMember) {
                throw new ResponseStatusException(CONFLICT, "That account already has this industry role.");
            }
            if (!alreadyHasRole) addRole(userId, invitation.role());
        }

        jdbc.sql("""
                INSERT INTO industry_staff (industry_id, user_id, role_code, granted_by)
                VALUES (?, ?, ?, ?)
                """).params(invitation.industryId(), userId, invitation.role(), invitation.invitedBy()).update();
        int accepted = jdbc.sql("""
                UPDATE industry_staff_invitations
                SET accepted_at = UTC_TIMESTAMP(6), pending_email = NULL
                WHERE id = ? AND accepted_at IS NULL AND revoked_at IS NULL AND expires_at > UTC_TIMESTAMP(6)
                """).param(invitation.id()).update();
        if (accepted != 1) throw new ResponseStatusException(CONFLICT, "Invitation state changed. Request a new link.");
        audit(invitation.industryId(), userId, "INDUSTRY_STAFF_ONBOARDED",
                "INDUSTRY_STAFF", userId, invitation.role());
    }

    private Scope scope(long actorId, boolean adminOnly) {
        Scope scope = jdbc.sql("""
                SELECT a.organization_id AS industry_id,
                       MAX(r.code = 'INDUSTRY_ADMIN') AS industry_admin,
                       GROUP_CONCAT(DISTINCT s.role_code ORDER BY s.role_code) AS staff_roles
                FROM users u
                JOIN account_registrations a ON a.user_id = u.id AND a.verified_at IS NOT NULL
                JOIN organizations o ON o.id = a.organization_id AND o.kind = 'INDUSTRY'
                    AND o.verified_at IS NOT NULL AND o.suspended_at IS NULL
                JOIN user_roles ur ON ur.user_id = u.id
                JOIN roles r ON r.id = ur.role_id
                LEFT JOIN industry_staff s ON s.industry_id = o.id AND s.user_id = u.id
                    AND s.role_code = r.code AND s.is_active = TRUE
                WHERE u.id = ? AND u.status = 'ACTIVE' AND u.email_verified_at IS NOT NULL
                    AND (r.code = 'INDUSTRY_ADMIN'
                         OR (r.code IN ('INDUSTRY_SUPERVISOR', 'INDUSTRY_MENTOR') AND s.user_id IS NOT NULL))
                GROUP BY a.organization_id
                """).param(actorId).query((row, n) -> {
            String roles = row.getString("staff_roles");
            return new Scope(row.getLong("industry_id"), row.getBoolean("industry_admin"),
                    roles == null || roles.isBlank() ? List.of() : List.of(roles.split(",")));
        }).optional().orElseThrow(() -> new ResponseStatusException(FORBIDDEN));
        if (adminOnly && !scope.industryAdmin()) throw new ResponseStatusException(FORBIDDEN);
        return scope;
    }

    private AccountView accountView(long actorId, long industryId) {
        return jdbc.sql("""
                SELECT o.name AS industry_name, a.display_name AS name, u.email_normalized AS email
                FROM organizations o
                JOIN account_registrations a ON a.organization_id = o.id AND a.user_id = ?
                JOIN users u ON u.id = a.user_id
                WHERE o.id = ? AND o.kind = 'INDUSTRY'
                """).params(actorId, industryId).query(AccountView.class).optional()
                .orElseThrow(() -> new ResponseStatusException(FORBIDDEN));
    }

    private Statistics statistics(long industryId) {
        return jdbc.sql("""
                SELECT COALESCE(SUM(s.role_code = 'INDUSTRY_SUPERVISOR' AND s.is_active = TRUE
                                   AND u.status = 'ACTIVE' AND u.email_verified_at IS NOT NULL), 0) AS supervisors,
                       COALESCE(SUM(s.role_code = 'INDUSTRY_MENTOR' AND s.is_active = TRUE
                                   AND u.status = 'ACTIVE' AND u.email_verified_at IS NOT NULL), 0) AS mentors,
                       (SELECT COUNT(*) FROM industry_staff_invitations i
                        WHERE i.industry_id = ? AND i.accepted_at IS NULL AND i.revoked_at IS NULL
                          AND i.expires_at > UTC_TIMESTAMP(6)) AS pending
                FROM industry_staff s JOIN users u ON u.id = s.user_id
                WHERE s.industry_id = ?
                """).params(industryId, industryId).query((row, n) -> new Statistics(
                row.getLong("supervisors"), row.getLong("mentors"), row.getLong("pending"))).single();
    }

    private List<Activity> recentActivity(long industryId) {
        return jdbc.sql("""
                SELECT id, action, target_type, target_id, details,
                       CAST(occurred_at AS CHAR) AS occurred_at
                FROM industry_audit_events
                WHERE industry_id = ?
                ORDER BY occurred_at DESC, id DESC
                LIMIT 8
                """).param(industryId).query(Activity.class).list();
    }

    private void lockExistingUser(long userId, InvitationRow invitation) {
        var account = jdbc.sql("""
                SELECT u.status, u.email_verified_at IS NOT NULL AS email_verified,
                       a.organization_id, a.verified_at IS NOT NULL AS registration_verified
                FROM users u
                LEFT JOIN account_registrations a ON a.user_id = u.id
                WHERE u.id = ? AND u.email_normalized = ?
                FOR UPDATE
                """).params(userId, invitation.email()).query((row, n) -> new ExistingAccount(
                row.getObject("organization_id", Long.class), row.getString("status"),
                row.getBoolean("email_verified"), row.getBoolean("registration_verified"))).optional()
                .orElseThrow(() -> new ResponseStatusException(FORBIDDEN));
        if (!Long.valueOf(invitation.industryId()).equals(account.organizationId())
                || !"ACTIVE".equals(account.status()) || !account.emailVerified() || !account.registrationVerified()) {
            throw new ResponseStatusException(FORBIDDEN,
                    "This account is not an active verified member of the invited industry.");
        }
    }

    private Long findExistingUser(String email) {
        return jdbc.sql("SELECT id FROM users WHERE email_normalized = ?")
                .param(email).query(Long.class).optional().orElse(null);
    }

    private void addRole(long userId, String role) {
        if (jdbc.sql("INSERT INTO user_roles (user_id, role_id) SELECT ?, id FROM roles WHERE code = ?")
                .params(userId, role).update() != 1) {
            throw new IllegalStateException("The required industry staff role is missing.");
        }
    }

    private void lockIndustry(long industryId) {
        jdbc.sql("""
                SELECT id FROM organizations
                WHERE id = ? AND kind = 'INDUSTRY' AND verified_at IS NOT NULL AND suspended_at IS NULL
                FOR UPDATE
                """)
                .param(industryId).query(Long.class).optional()
                .orElseThrow(() -> new ResponseStatusException(FORBIDDEN));
    }

    private void lockIndustryApproved(long industryId) {
        jdbc.sql("""
                SELECT id FROM organizations
                WHERE id = ? AND kind = 'INDUSTRY' AND verified_at IS NOT NULL AND suspended_at IS NULL
                FOR UPDATE
                """).param(industryId).query(Long.class).optional()
                .orElseThrow(() -> new ResponseStatusException(BAD_REQUEST, "Industry is not currently approved."));
    }

    private void revokeSessions(long userId) {
        jdbc.sql("""
                UPDATE auth_sessions SET revoked_at = UTC_TIMESTAMP(6)
                WHERE user_id = ? AND revoked_at IS NULL
                """).param(userId).update();
    }

    private void audit(long industryId, long actorId, String action, String targetType, long targetId, String details) {
        jdbc.sql("""
                INSERT INTO industry_audit_events (industry_id, actor_id, action, target_type, target_id, details)
                VALUES (?, ?, ?, ?, ?, ?)
                """).params(industryId, actorId, action, targetType, targetId, details).update();
    }

    private long lastInsertedId() {
        return jdbc.sql("SELECT LAST_INSERT_ID()").query(Long.class).single();
    }

    private static String validRole(String value) {
        String role = value == null ? "" : value.strip().toUpperCase(Locale.ROOT);
        if (!STAFF_ROLES.contains(role)) throw new ResponseStatusException(BAD_REQUEST, "Unsupported industry staff role.");
        return role;
    }

    private static String filter(String value, Set<String> supported, String field) {
        String filter = value == null ? "" : value.strip().toUpperCase(Locale.ROOT);
        if (!filter.isEmpty() && !supported.contains(filter)) {
            throw new ResponseStatusException(BAD_REQUEST, "Unsupported " + field + " filter.");
        }
        return filter;
    }

    private static String requiredText(String value, int maximum, String message) {
        String cleaned = clean(value);
        if (cleaned == null || cleaned.length() > maximum) throw new ResponseStatusException(BAD_REQUEST, message);
        return cleaned;
    }

    private static String clean(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    private static String normalizedSearch(String value) {
        return value == null ? "" : value.strip().toLowerCase(Locale.ROOT);
    }

    private static void validateWebsite(String website) {
        if (website == null) return;
        try {
            URI uri = URI.create(website);
            if (!Set.of("http", "https").contains(uri.getScheme())
                    || uri.getHost() == null || uri.getUserInfo() != null) throw new IllegalArgumentException();
        } catch (IllegalArgumentException invalid) {
            throw new ResponseStatusException(BAD_REQUEST, "Website must be an HTTP or HTTPS URL.");
        }
    }

    public record ProfileUpdate(String industryType, String description, String address,
                                String contactEmail, String contactPhone, String website) {}
    public record StaffInvite(String displayName, String email, String role) {}
    private record AccountView(String industryName, String name, String email) {}
    private record ExistingAccount(Long organizationId, String status, boolean emailVerified,
                                   boolean registrationVerified) {}
    private record StaffAccount(String status, boolean emailVerified) {}
    private record InvitationKey(long id, long industryId) {}
    private record InvitationRow(long id, long industryId, long invitedBy, String displayName,
                                 String email, String role) {}
}
