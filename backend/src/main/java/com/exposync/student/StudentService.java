package com.exposync.student;

import com.exposync.student.StudentModels.EmergencyContact;
import com.exposync.student.StudentModels.SafetyConsent;
import com.exposync.student.StudentModels.StudentActivity;
import com.exposync.student.StudentModels.StudentOverview;
import com.exposync.student.StudentModels.StudentProfile;
import com.exposync.student.StudentModels.SubmitSafetyConsentRequest;
import com.exposync.student.StudentModels.UpdateEmergencyContactRequest;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

import static org.springframework.http.HttpStatus.BAD_REQUEST;
import static org.springframework.http.HttpStatus.FORBIDDEN;

@Service
@Profile("mysql & !provision-admin")
public class StudentService implements StudentOperations {
    private static final Pattern SAFE_PHONE_CHARS = Pattern.compile("^[+]?[0-9(][0-9\\s().-]*[0-9)]$");
    private static final Pattern SAFE_POLICY_VERSION = Pattern.compile("^[A-Za-z0-9._-]+$");
    private static final Pattern CONTROL_CHARS = Pattern.compile("\\p{Cntrl}");

    private final JdbcClient jdbc;

    public StudentService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public StudentOverview overview(long actorId) {
        StudentRecord student = loadStudent(actorId);
        List<StudentActivity> recentActivity = recentActivity(student.collegeId(), actorId);
        long activeProjects = countActiveProjects(actorId);
        return new StudentOverview(
                student.studentId(),
                student.fullName(),
                student.email(),
                student.collegeId(),
                student.collegeName(),
                student.departmentId(),
                student.departmentName(),
                student.rollNumber(),
                student.accountStatus(),
                student.verificationStatus(),
                null,
                null,
                null,
                activeProjects,
                List.of(),
                recentActivity);
    }

    @Override
    public StudentProfile profile(long actorId) {
        StudentRecord student = loadStudent(actorId);
        EmergencyContact emergencyContact = findEmergencyContact(actorId).orElse(null);
        SafetyConsent safetyConsent = findLatestSafetyConsent(actorId).orElse(null);
        return new StudentProfile(
                student.studentId(),
                student.fullName(),
                student.email(),
                student.collegeId(),
                student.collegeName(),
                student.departmentId(),
                student.departmentName(),
                student.rollNumber(),
                student.accountStatus(),
                student.verificationStatus(),
                student.emailVerified(),
                student.registeredAt(),
                emergencyContact,
                safetyConsent);
    }

    @Override
    @Transactional
    public EmergencyContact updateEmergencyContact(long actorId, UpdateEmergencyContactRequest request) {
        if (request == null) {
            throw new ResponseStatusException(BAD_REQUEST, "Emergency contact payload is required.");
        }
        StudentRecord student = loadStudent(actorId);
        String contactName = normalizeText(request.contactName(), "Contact name", 2, 120);
        String relationship = normalizeText(request.relationship(), "Relationship", 2, 80);
        String phone = normalizePhone(request.phone());

        jdbc.sql("""
                INSERT INTO student_emergency_contacts (student_user_id, college_id, contact_name, relationship, phone)
                VALUES (?, ?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE
                    college_id = ?,
                    contact_name = ?,
                    relationship = ?,
                    phone = ?,
                    updated_at = UTC_TIMESTAMP(6)
                """)
                .params(actorId, student.collegeId(), contactName, relationship, phone,
                        student.collegeId(), contactName, relationship, phone)
                .update();

        EmergencyContact saved = findEmergencyContact(actorId)
                .orElseThrow(() -> new IllegalStateException("Saved emergency contact could not be loaded."));
        recordCollegeAudit(student.collegeId(), actorId, "STUDENT_EMERGENCY_CONTACT_UPDATED",
                "Student emergency contact details updated.");
        return saved;
    }

    @Override
    @Transactional
    public SafetyConsent submitSafetyConsent(long actorId, SubmitSafetyConsentRequest request) {
        if (request == null || request.accepted() == null) {
            throw new ResponseStatusException(BAD_REQUEST, "Safety consent decision is required.");
        }
        StudentRecord student = loadStudent(actorId);
        String policyVersion = normalizePolicyVersion(request.policyVersion());
        boolean accepted = request.accepted();

        if (accepted) {
            jdbc.sql("""
                    INSERT INTO student_safety_consents (
                        student_user_id, college_id, policy_version, accepted, accepted_at, withdrawn_at
                    )
                    VALUES (?, ?, ?, TRUE, UTC_TIMESTAMP(6), NULL)
                    ON DUPLICATE KEY UPDATE
                        college_id = ?,
                        accepted = TRUE,
                        accepted_at = UTC_TIMESTAMP(6),
                        withdrawn_at = NULL,
                        updated_at = UTC_TIMESTAMP(6)
                    """)
                    .params(actorId, student.collegeId(), policyVersion, student.collegeId())
                    .update();
        } else {
            jdbc.sql("""
                    INSERT INTO student_safety_consents (
                        student_user_id, college_id, policy_version, accepted, accepted_at, withdrawn_at
                    )
                    VALUES (?, ?, ?, FALSE, NULL, UTC_TIMESTAMP(6))
                    ON DUPLICATE KEY UPDATE
                        college_id = ?,
                        accepted = FALSE,
                        accepted_at = NULL,
                        withdrawn_at = UTC_TIMESTAMP(6),
                        updated_at = UTC_TIMESTAMP(6)
                    """)
                    .params(actorId, student.collegeId(), policyVersion, student.collegeId())
                    .update();
        }

        ConsentRow saved = jdbc.sql("""
                SELECT id,
                       policy_version,
                       accepted,
                       CAST(accepted_at AS CHAR) AS accepted_at
                FROM student_safety_consents
                WHERE student_user_id = ?
                  AND policy_version = ?
                """)
                .params(actorId, policyVersion)
                .query(ConsentRow.class)
                .optional()
                .orElseThrow(() -> new IllegalStateException("Saved safety consent could not be loaded."));

        jdbc.sql("""
                INSERT INTO student_safety_consent_events (
                    consent_id, student_user_id, college_id, policy_version, accepted, recorded_at
                )
                VALUES (?, ?, ?, ?, ?, UTC_TIMESTAMP(6))
                """)
                .params(saved.id(), actorId, student.collegeId(), saved.policyVersion(), accepted)
                .update();

        String action = accepted ? "STUDENT_SAFETY_CONSENT_ACCEPTED" : "STUDENT_SAFETY_CONSENT_WITHDRAWN";
        String details = accepted
                ? "Student safety consent accepted for policy version " + saved.policyVersion() + "."
                : "Student safety consent withdrawn for policy version " + saved.policyVersion() + ".";
        recordCollegeAudit(student.collegeId(), actorId, action, details);

        return new SafetyConsent(
                saved.policyVersion(),
                saved.accepted(),
                saved.accepted() ? saved.acceptedAt() : null);
    }

    private StudentRecord loadStudent(long actorId) {
        return jdbc.sql("""
                SELECT u.id AS student_id,
                       a.display_name AS full_name,
                       u.email_normalized AS email,
                       o.id AS college_id,
                       o.name AS college_name,
                       s.department_id AS department_id,
                       d.name AS department_name,
                       s.roll_number AS roll_number,
                       u.status AS account_status,
                       CASE WHEN a.verified_at IS NOT NULL THEN 'APPROVED'
                            WHEN last_review.decision = 'REJECTED' THEN 'REJECTED'
                            WHEN u.email_verified_at IS NULL THEN 'EMAIL_UNVERIFIED'
                            ELSE 'PENDING' END AS verification_status,
                       u.email_verified_at IS NOT NULL AS email_verified,
                       CAST(u.created_at AS CHAR) AS registered_at
                FROM users u
                JOIN user_roles ur ON ur.user_id = u.id
                JOIN roles r ON r.id = ur.role_id AND r.code = 'STUDENT'
                JOIN account_registrations a ON a.user_id = u.id AND a.verified_at IS NOT NULL
                JOIN organizations o ON o.id = a.organization_id
                    AND o.kind = 'COLLEGE' AND o.verified_at IS NOT NULL AND o.suspended_at IS NULL
                LEFT JOIN college_student_profiles s
                    ON s.student_user_id = u.id AND s.college_id = o.id
                LEFT JOIN college_departments d
                    ON d.id = s.department_id AND d.college_id = o.id
                LEFT JOIN college_student_verification_reviews last_review
                    ON last_review.id = (
                        SELECT MAX(review.id) FROM college_student_verification_reviews review
                        WHERE review.college_id = o.id AND review.student_user_id = u.id
                    )
                WHERE u.id = ?
                  AND u.status = 'ACTIVE'
                  AND u.email_verified_at IS NOT NULL
                """).param(actorId).query((row, n) -> new StudentRecord(
                row.getLong("student_id"),
                row.getString("full_name"),
                row.getString("email"),
                row.getLong("college_id"),
                row.getString("college_name"),
                row.getObject("department_id", Long.class),
                row.getString("department_name"),
                row.getString("roll_number"),
                row.getString("account_status"),
                row.getString("verification_status"),
                row.getBoolean("email_verified"),
                row.getString("registered_at"))).optional()
                .orElseThrow(() -> new ResponseStatusException(FORBIDDEN));
    }

    private List<StudentActivity> recentActivity(long collegeId, long studentId) {
        return jdbc.sql("""
                SELECT id,
                       CONCAT('STUDENT_VERIFICATION_', decision) AS action,
                       'VERIFICATION' AS module,
                       reason AS details,
                       CAST(occurred_at AS CHAR) AS occurred_at
                FROM college_student_verification_reviews
                WHERE college_id = ? AND student_user_id = ?
                ORDER BY occurred_at DESC, id DESC
                LIMIT 8
                """).params(collegeId, studentId).query(StudentActivity.class).list();
    }

    private long countActiveProjects(long studentId) {
        return jdbc.sql("""
                SELECT COUNT(*)
                FROM project_participants pp
                JOIN industry_projects p ON p.id = pp.project_id
                WHERE pp.student_user_id = ?
                  AND pp.assignment_status = 'ACTIVE'
                  AND p.status IN ('ACTIVE', 'IN_REVIEW', 'REVISION_REQUESTED')
                """).param(studentId).query(Long.class).single();
    }

    private Optional<EmergencyContact> findEmergencyContact(long studentId) {
        return jdbc.sql("""
                SELECT id, contact_name, relationship, phone
                FROM student_emergency_contacts
                WHERE student_user_id = ?
                """)
                .param(studentId)
                .query(EmergencyContact.class)
                .optional();
    }

    private Optional<SafetyConsent> findLatestSafetyConsent(long studentId) {
        return jdbc.sql("""
                SELECT policy_version,
                       accepted,
                       CASE WHEN accepted THEN CAST(accepted_at AS CHAR) ELSE NULL END AS accepted_at
                FROM student_safety_consents
                WHERE student_user_id = ?
                ORDER BY updated_at DESC, id DESC
                LIMIT 1
                """)
                .param(studentId)
                .query(SafetyConsent.class)
                .optional();
    }

    private void recordCollegeAudit(long collegeId, long actorId, String action, String details) {
        jdbc.sql("""
                INSERT INTO college_audit_events (college_id, actor_id, action, target_type, target_id, details)
                VALUES (?, ?, ?, 'STUDENT', ?, ?)
                """)
                .params(collegeId, actorId, action, actorId, details)
                .update();
    }

    private static String normalizeText(String raw, String label, int minLen, int maxLen) {
        if (raw == null || CONTROL_CHARS.matcher(raw).find()) {
            throw new ResponseStatusException(BAD_REQUEST, label + " must not contain control characters.");
        }
        String trimmed = raw.trim().replaceAll("\\s+", " ");
        if (trimmed.length() < minLen || trimmed.length() > maxLen) {
            throw new ResponseStatusException(BAD_REQUEST,
                    label + " must be between " + minLen + " and " + maxLen + " characters.");
        }
        return trimmed;
    }

    private static String normalizePhone(String raw) {
        if (raw == null || CONTROL_CHARS.matcher(raw).find()) {
            throw new ResponseStatusException(BAD_REQUEST, "Phone number is invalid.");
        }
        String trimmed = raw.trim().replaceAll("\\s+", " ");
        if (trimmed.length() < 7 || trimmed.length() > 40 || !SAFE_PHONE_CHARS.matcher(trimmed).matches()) {
            throw new ResponseStatusException(BAD_REQUEST,
                    "Phone number must be a valid contact number with 7 to 15 digits.");
        }
        String digits = trimmed.replaceAll("\\D", "");
        if (digits.length() < 7 || digits.length() > 15) {
            throw new ResponseStatusException(BAD_REQUEST,
                    "Phone number must contain between 7 and 15 digits.");
        }
        return trimmed;
    }

    private static String normalizePolicyVersion(String raw) {
        if (raw == null) {
            throw new ResponseStatusException(BAD_REQUEST, "Policy version is required.");
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty() || trimmed.length() > 32 || !SAFE_POLICY_VERSION.matcher(trimmed).matches()) {
            throw new ResponseStatusException(BAD_REQUEST, "Policy version format is invalid.");
        }
        return trimmed;
    }

    private record ConsentRow(
            long id,
            String policyVersion,
            boolean accepted,
            String acceptedAt) {}

    private record StudentRecord(
            long studentId,
            String fullName,
            String email,
            long collegeId,
            String collegeName,
            Long departmentId,
            String departmentName,
            String rollNumber,
            String accountStatus,
            String verificationStatus,
            boolean emailVerified,
            String registeredAt) {}
}
