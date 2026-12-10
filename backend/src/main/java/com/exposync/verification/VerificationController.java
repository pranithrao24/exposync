package com.exposync.verification;

import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/api/v1/verification")
@Profile("mysql & !provision-admin")
public class VerificationController {
    private final JdbcClient jdbc;

    public VerificationController(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping("/students")
    List<Pending> students(JwtAuthenticationToken principal) {
        long organization = collegeOf(principal);
        return jdbc.sql("""
                SELECT a.user_id AS id, a.display_name AS name, 'STUDENT' AS kind, u.email_normalized AS email
                FROM account_registrations a JOIN users u ON u.id = a.user_id
                JOIN user_roles ur ON ur.user_id = u.id JOIN roles r ON r.id = ur.role_id
                WHERE a.organization_id = ? AND a.verified_at IS NULL
                    AND u.status = 'PENDING_VERIFICATION' AND u.email_verified_at IS NOT NULL AND r.code = 'STUDENT'
                ORDER BY a.user_id LIMIT 100
                """).param(organization).query(Pending.class).list();
    }

    @PostMapping("/students/{id}/approve")
    @Transactional
    public ResponseEntity<Void> approveStudent(@PathVariable long id, @RequestBody Confirmation confirmation,
                                               JwtAuthenticationToken principal) {
        requireConfirmation(confirmation);
        long organization = collegeOf(principal);
        int updated = jdbc.sql("""
                UPDATE account_registrations a JOIN users u ON u.id = a.user_id
                JOIN user_roles ur ON ur.user_id = u.id JOIN roles r ON r.id = ur.role_id
                SET a.verified_at = UTC_TIMESTAMP(6), a.verified_by = ?,
                    u.status = 'ACTIVE'
                WHERE a.user_id = ? AND a.organization_id = ? AND a.verified_at IS NULL
                    AND u.status = 'PENDING_VERIFICATION' AND u.email_verified_at IS NOT NULL AND r.code = 'STUDENT'
                """).params(Long.parseLong(principal.getName()), id, organization).update();
        if (updated == 0) throw new ResponseStatusException(NOT_FOUND);
        return ResponseEntity.noContent().build();
    }

    private long collegeOf(JwtAuthenticationToken principal) {
        return jdbc.sql("""
                SELECT a.organization_id FROM account_registrations a JOIN organizations o ON o.id = a.organization_id
                WHERE a.user_id = ? AND a.verified_at IS NOT NULL AND o.kind = 'COLLEGE' AND o.verified_at IS NOT NULL AND o.suspended_at IS NULL
                """).param(Long.parseLong(principal.getName())).query(Long.class).optional()
                .orElseThrow(() -> new ResponseStatusException(FORBIDDEN));
    }

    private static void requireConfirmation(Confirmation confirmation) {
        if (confirmation == null || !confirmation.identityAndEmailVerified()) {
            throw new ResponseStatusException(BAD_REQUEST, "Confirm the applicant identity and affiliation before approval");
        }
    }

    public record Pending(long id, String name, String kind, String email) {}
    public record Confirmation(boolean identityAndEmailVerified) {}
}
