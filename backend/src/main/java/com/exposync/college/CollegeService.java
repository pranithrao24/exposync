package com.exposync.college;

import com.exposync.auth.AuthService;
import com.exposync.auth.IdentityAccounts;
import com.exposync.auth.VerificationMail;
import com.exposync.college.CollegeModels.*;
import com.exposync.notification.NotificationEventSink;
import com.exposync.notification.NotificationModels.NotificationType;
import org.springframework.beans.factory.annotation.Autowired;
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
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import static org.springframework.http.HttpStatus.*;

@Service
@Profile("mysql & !provision-admin")
public class CollegeService implements CollegeOperations {
    private static final Set<String> VERIFICATION_STATUSES =
            Set.of("EMAIL_UNVERIFIED", "PENDING", "APPROVED", "REJECTED");

    private final JdbcClient jdbc;
    private final PasswordEncoder passwords;
    private final VerificationMail mail;
    private final ApplicationEventPublisher events;
    private final NotificationEventSink notifications;
    private final SecureRandom random = new SecureRandom();

    public CollegeService(JdbcClient jdbc, PasswordEncoder passwords, VerificationMail mail,
                          ApplicationEventPublisher events) {
        this(jdbc, passwords, mail, events, NotificationEventSink.NOOP);
    }

    @Autowired
    public CollegeService(JdbcClient jdbc, PasswordEncoder passwords, VerificationMail mail,
                          ApplicationEventPublisher events, NotificationEventSink notifications) {
        this.jdbc = jdbc;
        this.passwords = passwords;
        this.mail = mail;
        this.events = events;
        this.notifications = notifications == null ? NotificationEventSink.NOOP : notifications;
    }

    public Overview overview(long actorId) {
        Scope scope = scope(actorId, false);
        var institution = jdbc.sql("""
                SELECT o.name, a.display_name, u.email_normalized
                FROM organizations o
                JOIN account_registrations a ON a.organization_id = o.id
                JOIN users u ON u.id = a.user_id
                WHERE o.id = ? AND a.user_id = ?
                """).params(scope.collegeId(), actorId)
                .query((row, n) -> new String[] {
                        row.getString("name"), row.getString("display_name"), row.getString("email_normalized")
                }).optional().orElseThrow(() -> new ResponseStatusException(FORBIDDEN));

        Statistics stats = statistics(scope);
        return new Overview(scope.collegeId(), institution[0], institution[1], institution[2],
                stats.departments(), stats.students(), stats.verifiedStudents(), stats.pendingStudents(),
                stats.activeCoordinators(), recentActivity(scope));
    }

    public CollegeProfile profile(long actorId) {
        Scope scope = scope(actorId, true);
        return jdbc.sql("""
                SELECT o.id AS college_id, o.name AS college_name,
                       CASE WHEN o.suspended_at IS NOT NULL THEN 'SUSPENDED'
                            WHEN o.verified_at IS NOT NULL THEN 'VERIFIED' ELSE 'PENDING' END AS verification_status,
                       p.address, p.contact_email, p.contact_phone, p.website
                FROM organizations o
                LEFT JOIN college_profiles p ON p.college_id = o.id
                WHERE o.id = ? AND o.kind = 'COLLEGE'
                """).param(scope.collegeId()).query(CollegeProfile.class).optional()
                .orElseThrow(() -> new ResponseStatusException(FORBIDDEN));
    }

    @Transactional
    public CollegeProfile updateProfile(long actorId, ProfileUpdate update) {
        Scope scope = scope(actorId, true);
        String website = clean(update.website());
        if (website != null) {
            try {
                URI uri = URI.create(website);
                if (!Set.of("http", "https").contains(uri.getScheme())
                        || uri.getHost() == null || uri.getUserInfo() != null) {
                    throw new IllegalArgumentException();
                }
            } catch (IllegalArgumentException invalid) {
                throw new ResponseStatusException(BAD_REQUEST, "Website must be an HTTP or HTTPS URL.");
            }
        }
        jdbc.sql("""
                INSERT INTO college_profiles (college_id, address, contact_email, contact_phone, website)
                VALUES (?, ?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE address = VALUES(address), contact_email = VALUES(contact_email),
                    contact_phone = VALUES(contact_phone), website = VALUES(website)
                """).params(scope.collegeId(), clean(update.address()), clean(update.contactEmail()),
                clean(update.contactPhone()), website).update();
        audit(scope, actorId, "COLLEGE_PROFILE_UPDATED", "COLLEGE", scope.collegeId(), null);
        return profile(actorId);
    }

    public List<Department> departments(long actorId, String search) {
        Scope scope = scope(actorId, false);
        String pattern = "%" + normalizedSearch(search) + "%";
        String scopePredicate = scope.departmentId() == null ? "" : " AND d.id = ?";
        var statement = jdbc.sql("""
                SELECT d.id, d.name, d.is_active AS active,
                       (SELECT COUNT(*) FROM college_student_profiles s
                        WHERE s.college_id = d.college_id AND s.department_id = d.id) AS student_count,
                       (SELECT COUNT(*) FROM college_faculty_coordinators f
                        WHERE f.college_id = d.college_id AND f.department_id = d.id AND f.is_active = TRUE)
                        AS active_coordinator_count
                FROM college_departments d
                WHERE d.college_id = ? AND (? = '%%' OR LOWER(d.name) LIKE LOWER(?))
                """ + scopePredicate + " ORDER BY d.name, d.id");
        if (scope.departmentId() == null) {
            return statement.params(scope.collegeId(), pattern, pattern).query(Department.class).list();
        }
        return statement.params(scope.collegeId(), pattern, pattern, scope.departmentId())
                .query(Department.class).list();
    }

    @Transactional
    public Department createDepartment(long actorId, String rawName) {
        Scope scope = scope(actorId, true);
        String name = departmentName(rawName);
        try {
            jdbc.sql("""
                    INSERT INTO college_departments (college_id, name, normalized_name)
                    VALUES (?, ?, ?)
                    """).params(scope.collegeId(), name, normalizeName(name)).update();
        } catch (DuplicateKeyException duplicate) {
            throw new ResponseStatusException(CONFLICT, "A department with that name already exists.");
        }
        long id = lastInsertedId();
        audit(scope, actorId, "DEPARTMENT_CREATED", "DEPARTMENT", id, null);
        return department(scope.collegeId(), id);
    }

    @Transactional
    public Department renameDepartment(long actorId, long id, String rawName) {
        Scope scope = scope(actorId, true);
        requireDepartment(scope.collegeId(), id, false);
        String name = departmentName(rawName);
        try {
            jdbc.sql("""
                    UPDATE college_departments SET name = ?, normalized_name = ?
                    WHERE college_id = ? AND id = ?
                    """).params(name, normalizeName(name), scope.collegeId(), id).update();
        } catch (DuplicateKeyException duplicate) {
            throw new ResponseStatusException(CONFLICT, "A department with that name already exists.");
        }
        audit(scope, actorId, "DEPARTMENT_RENAMED", "DEPARTMENT", id, null);
        return department(scope.collegeId(), id);
    }

    @Transactional
    public Department setDepartmentActive(long actorId, long id, boolean active) {
        Scope scope = scope(actorId, true);
        requireDepartment(scope.collegeId(), id, false);
        jdbc.sql("UPDATE college_departments SET is_active = ? WHERE college_id = ? AND id = ?")
                .params(active, scope.collegeId(), id).update();
        audit(scope, actorId, active ? "DEPARTMENT_ACTIVATED" : "DEPARTMENT_DEACTIVATED",
                "DEPARTMENT", id, null);
        return department(scope.collegeId(), id);
    }

    public StudentPage students(long actorId, String search, String verificationStatus,
                                Long departmentId, int page, int size) {
        Scope scope = scope(actorId, false);
        if (page < 0 || size < 1 || size > 100) throw new ResponseStatusException(BAD_REQUEST);
        String status = verificationStatus == null ? "" : verificationStatus.strip().toUpperCase(Locale.ROOT);
        if (!status.isEmpty() && !VERIFICATION_STATUSES.contains(status)) {
            throw new ResponseStatusException(BAD_REQUEST, "Unsupported verification status.");
        }
        if (departmentId != null) requireDepartment(scope.collegeId(), departmentId, false);
        List<Object> baseParams = new ArrayList<>();
        baseParams.add(scope.collegeId());
        StringBuilder where = new StringBuilder(" WHERE directory.college_id = ? ");
        if (scope.departmentId() != null) {
            where.append(" AND directory.department_id = ? ");
            baseParams.add(scope.departmentId());
        }
        if (departmentId != null) {
            where.append(" AND directory.department_id = ? ");
            baseParams.add(departmentId);
        }
        String normalized = normalizedSearch(search);
        if (!normalized.isEmpty()) {
            where.append("""
                     AND (LOWER(directory.name) LIKE ? OR LOWER(directory.email) LIKE ?
                          OR LOWER(COALESCE(directory.roll_number, '')) LIKE ?
                          OR LOWER(COALESCE(directory.department_name, '')) LIKE ?)
                    """);
            String pattern = "%" + normalized + "%";
            baseParams.addAll(List.of(pattern, pattern, pattern, pattern));
        }
        if (!status.isEmpty()) {
            where.append(" AND directory.verification_status = ? ");
            baseParams.add(status);
        }

        String source = studentDirectorySource();
        long total = jdbc.sql("SELECT COUNT(*) FROM (" + source + ") directory" + where)
                .params(baseParams.toArray()).query(Long.class).single();
        List<Object> rowParams = new ArrayList<>(baseParams);
        rowParams.add(size);
        rowParams.add((long) page * size);
        List<Student> items = jdbc.sql("SELECT directory.* FROM (" + source + ") directory" + where
                        + " ORDER BY directory.name, directory.student_user_id LIMIT ? OFFSET ?")
                .params(rowParams.toArray()).query(CollegeService::studentRow).list();
        return new StudentPage(items, page, size, total);
    }

    public StudentDetails student(long actorId, long studentId) {
        Scope scope = scope(actorId, false);
        Student student = findStudent(scope, studentId)
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
        List<Review> history = jdbc.sql("""
                SELECT r.decision, r.reason, reviewer.display_name AS reviewer_name,
                       CAST(r.occurred_at AS CHAR) AS occurred_at
                FROM college_student_verification_reviews r
                JOIN account_registrations reviewer ON reviewer.user_id = r.reviewer_id
                WHERE r.college_id = ? AND r.student_user_id = ?
                ORDER BY r.id DESC
                """).params(scope.collegeId(), studentId).query(Review.class).list();
        return new StudentDetails(student, history);
    }

    @Transactional
    public Student updateStudent(long actorId, long studentId, StudentUpdate update) {
        Scope scope = scope(actorId, true);
        requireStudent(scope, studentId, true);
        Long departmentId = update.departmentId();
        Long currentDepartment = findStudent(scope, studentId)
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND)).departmentId();
        if (departmentId != null) {
            requireDepartment(scope.collegeId(), departmentId, !departmentId.equals(currentDepartment));
        }
        String rollNumber = clean(update.rollNumber());
        try {
            jdbc.sql("""
                    UPDATE college_student_profiles SET department_id = ?, roll_number = ?
                    WHERE college_id = ? AND student_user_id = ?
                    """).params(departmentId, rollNumber, scope.collegeId(), studentId).update();
        } catch (DuplicateKeyException duplicate) {
            throw new ResponseStatusException(CONFLICT, "That roll number is already assigned in this college.");
        }
        audit(scope, actorId, "STUDENT_PROFILE_UPDATED", "STUDENT", studentId, null);
        return findStudent(scope, studentId).orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
    }

    public List<Coordinator> coordinators(long actorId, String search) {
        Scope scope = scope(actorId, true);
        String pattern = "%" + normalizedSearch(search) + "%";
        var accepted = jdbc.sql("""
                SELECT f.user_id AS user_id, NULL AS invitation_id, a.display_name AS name,
                       u.email_normalized AS email, f.department_id, d.name AS department_name,
                       CASE WHEN f.is_active THEN 'ACTIVE' ELSE 'INACTIVE' END AS status
                FROM college_faculty_coordinators f
                JOIN account_registrations a ON a.user_id = f.user_id AND a.organization_id = f.college_id
                JOIN users u ON u.id = f.user_id
                JOIN college_departments d ON d.id = f.department_id AND d.college_id = f.college_id
                WHERE f.college_id = ? AND (? = '%%' OR LOWER(a.display_name) LIKE LOWER(?)
                    OR LOWER(u.email_normalized) LIKE LOWER(?))
                """).params(scope.collegeId(), pattern, pattern, pattern).query(Coordinator.class).list();
        var invited = jdbc.sql("""
                SELECT NULL AS user_id, i.id AS invitation_id, i.display_name AS name,
                       i.email_normalized AS email, i.department_id, d.name AS department_name,
                       'INVITED' AS status
                FROM college_faculty_invitations i
                JOIN college_departments d ON d.id = i.department_id AND d.college_id = i.college_id
                WHERE i.college_id = ? AND i.accepted_at IS NULL AND i.revoked_at IS NULL
                    AND i.expires_at > UTC_TIMESTAMP(6)
                    AND (? = '%%' OR LOWER(i.display_name) LIKE LOWER(?) OR LOWER(i.email_normalized) LIKE LOWER(?))
                """).params(scope.collegeId(), pattern, pattern, pattern).query(Coordinator.class).list();
        var result = new ArrayList<Coordinator>(accepted);
        result.addAll(invited);
        result.sort(Comparator.comparing(Coordinator::name, String.CASE_INSENSITIVE_ORDER));
        return result;
    }

    @Transactional
    public void inviteCoordinator(long actorId, CoordinatorInvite invite) {
        Scope scope = scope(actorId, true);
        if (!mail.enabled()) {
            throw new ResponseStatusException(SERVICE_UNAVAILABLE,
                    "Faculty invitations require configured email delivery.");
        }
        requireDepartment(scope.collegeId(), invite.departmentId(), true);
        String name = requiredText(invite.displayName(), 120, "Coordinator name is required.");
        String email = IdentityAccounts.normalize(invite.email());
        if (email.isBlank() || email.length() > 254 || !email.matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")) {
            throw new ResponseStatusException(BAD_REQUEST, "Enter a valid coordinator email address.");
        }
        if (jdbc.sql("SELECT id FROM users WHERE email_normalized = ?").param(email)
                .query(Long.class).optional().isPresent()) {
            throw new ResponseStatusException(CONFLICT, "An account already uses that email address.");
        }
        jdbc.sql("""
                UPDATE college_faculty_invitations
                SET pending_email = NULL, revoked_at = UTC_TIMESTAMP(6)
                WHERE pending_email = ? AND expires_at <= UTC_TIMESTAMP(6)
                """).param(email).update();
        if (jdbc.sql("SELECT id FROM college_faculty_invitations WHERE pending_email = ?")
                .param(email).query(Long.class).optional().isPresent()) {
            throw new ResponseStatusException(CONFLICT, "An active invitation already exists for that email.");
        }

        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        jdbc.sql("""
                INSERT INTO college_faculty_invitations
                    (college_id, department_id, invited_by, display_name, email_normalized, pending_email,
                     token_digest, expires_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, TIMESTAMPADD(HOUR, 24, UTC_TIMESTAMP(6)))
                """).params(scope.collegeId(), invite.departmentId(), actorId, name, email, email,
                AuthService.digest(token)).update();
        events.publishEvent(new VerificationMail.Invitation(email, token, 24));
        audit(scope, actorId, "FACULTY_COORDINATOR_INVITED", "FACULTY_INVITATION", lastInsertedId(), null);
    }

    @Transactional
    public void moveCoordinator(long actorId, long coordinatorId, long departmentId) {
        Scope scope = scope(actorId, true);
        requireDepartment(scope.collegeId(), departmentId, true);
        requireCoordinator(scope.collegeId(), coordinatorId);
        jdbc.sql("""
                UPDATE college_faculty_coordinators SET department_id = ?
                WHERE college_id = ? AND user_id = ?
                """).params(departmentId, scope.collegeId(), coordinatorId).update();
        revokeSessions(coordinatorId);
        audit(scope, actorId, "FACULTY_COORDINATOR_REASSIGNED", "FACULTY_COORDINATOR", coordinatorId, null);
    }

    @Transactional
    public void setCoordinatorActive(long actorId, long coordinatorId, boolean active) {
        Scope scope = scope(actorId, true);
        requireCoordinator(scope.collegeId(), coordinatorId);
        int updated = jdbc.sql("""
                UPDATE college_faculty_coordinators SET is_active = ?
                WHERE college_id = ? AND user_id = ? AND is_active <> ?
                """).params(active, scope.collegeId(), coordinatorId, active).update();
        if (updated > 0) {
            revokeSessions(coordinatorId);
            audit(scope, actorId, active ? "FACULTY_COORDINATOR_ACTIVATED" : "FACULTY_COORDINATOR_DEACTIVATED",
                    "FACULTY_COORDINATOR", coordinatorId, null);
        }
    }

    @Transactional
    public void acceptInvitation(String rawToken, String password) {
        if (rawToken == null || !rawToken.matches("[A-Za-z0-9_-]{43}")
                || !IdentityAccounts.validPassword(password)) {
            throw new ResponseStatusException(BAD_REQUEST, "Invitation link or password is invalid.");
        }
        String digest = AuthService.digest(rawToken);
        var invite = jdbc.sql("""
                SELECT i.id, i.college_id, i.department_id, i.invited_by, i.display_name, i.email_normalized
                FROM college_faculty_invitations i
                JOIN organizations o ON o.id = i.college_id AND o.kind = 'COLLEGE'
                    AND o.verified_at IS NOT NULL AND o.suspended_at IS NULL
                JOIN college_departments d ON d.id = i.department_id AND d.college_id = i.college_id
                    AND d.is_active = TRUE
                WHERE i.token_digest = ? AND i.pending_email IS NOT NULL
                    AND i.accepted_at IS NULL AND i.revoked_at IS NULL AND i.expires_at > UTC_TIMESTAMP(6)
                FOR UPDATE
                """).param(digest).query((row, n) -> new InvitationRow(row.getLong("id"),
                row.getLong("college_id"), row.getLong("department_id"), row.getLong("invited_by"),
                row.getString("display_name"), row.getString("email_normalized"))).optional()
                .orElseThrow(() -> new ResponseStatusException(BAD_REQUEST, "Invitation link is invalid or expired."));
        try {
            jdbc.sql("""
                    INSERT INTO users (email_normalized, password_hash, status, email_verified_at)
                    VALUES (?, ?, 'ACTIVE', UTC_TIMESTAMP(6))
                    """).params(invite.email(), passwords.encode(password)).update();
        } catch (DuplicateKeyException duplicate) {
            throw new ResponseStatusException(CONFLICT, "An account already uses this invitation email.");
        }
        long userId = lastInsertedId();
        if (jdbc.sql("INSERT INTO user_roles (user_id, role_id) SELECT ?, id FROM roles WHERE code = 'FACULTY_COORDINATOR'")
                .param(userId).update() != 1) {
            throw new IllegalStateException("The faculty coordinator role is missing.");
        }
        jdbc.sql("""
                INSERT INTO account_registrations (user_id, organization_id, display_name, verified_at, verified_by)
                VALUES (?, ?, ?, UTC_TIMESTAMP(6), ?)
                """).params(userId, invite.collegeId(), invite.displayName(), invite.invitedBy()).update();
        jdbc.sql("""
                INSERT INTO college_faculty_coordinators (user_id, college_id, department_id)
                VALUES (?, ?, ?)
                """).params(userId, invite.collegeId(), invite.departmentId()).update();
        int accepted = jdbc.sql("""
                UPDATE college_faculty_invitations SET accepted_at = UTC_TIMESTAMP(6), pending_email = NULL
                WHERE id = ? AND accepted_at IS NULL AND revoked_at IS NULL AND expires_at > UTC_TIMESTAMP(6)
                """).param(invite.id()).update();
        if (accepted != 1) throw new ResponseStatusException(CONFLICT, "Invitation state changed. Request a new link.");
        Scope scope = new Scope(invite.collegeId(), invite.departmentId(), false);
        audit(scope, userId, "FACULTY_COORDINATOR_ONBOARDED", "FACULTY_COORDINATOR", userId, null);
    }

    @Transactional
    public void approveStudent(long actorId, long studentId, boolean confirmed) {
        if (!confirmed) throw new ResponseStatusException(BAD_REQUEST,
                "Confirm the applicant identity and affiliation before approval.");
        Scope scope = scope(actorId, false);
        requireActionableStudent(scope, studentId);
        int updated = jdbc.sql("""
                UPDATE account_registrations a JOIN users u ON u.id = a.user_id
                JOIN user_roles ur ON ur.user_id = u.id JOIN roles r ON r.id = ur.role_id
                SET a.verified_at = UTC_TIMESTAMP(6), a.verified_by = ?, u.status = 'ACTIVE'
                WHERE a.user_id = ? AND a.organization_id = ? AND a.verified_at IS NULL
                    AND u.status = 'PENDING_VERIFICATION' AND u.email_verified_at IS NOT NULL
                    AND r.code = 'STUDENT'
                """).params(actorId, studentId, scope.collegeId()).update();
        if (updated == 0) throw new ResponseStatusException(NOT_FOUND);
        jdbc.sql("""
                INSERT INTO college_student_verification_reviews
                    (college_id, student_user_id, reviewer_id, decision)
                VALUES (?, ?, ?, 'APPROVED')
                """).params(scope.collegeId(), studentId, actorId).update();
        audit(scope, actorId, "STUDENT_VERIFICATION_APPROVED", "STUDENT", studentId, null);
        notifications.emit(studentId, "stu-verify-approved-" + scope.collegeId() + "-" + studentId,
                NotificationType.STUDENT_APPROVAL, "College verification approved",
                "Your student registration has been verified by your college.",
                "/student", "Open Student Portal");
    }

    @Transactional
    public void rejectStudent(long actorId, long studentId, String rawReason) {
        Scope scope = scope(actorId, false);
        String reason = requiredText(rawReason, 500, "A rejection reason is required.");
        requireActionableStudent(scope, studentId);
        jdbc.sql("""
                INSERT INTO college_student_verification_reviews
                    (college_id, student_user_id, reviewer_id, decision, reason)
                VALUES (?, ?, ?, 'REJECTED', ?)
                """).params(scope.collegeId(), studentId, actorId, reason).update();
        audit(scope, actorId, "STUDENT_VERIFICATION_REJECTED", "STUDENT", studentId, reason);
        notifications.emit(studentId, "stu-verify-rejected-" + scope.collegeId() + "-" + studentId,
                NotificationType.STUDENT_APPROVAL, "College verification rejected",
                "Your college student verification was rejected: " + reason,
                "/student", "View Status");
    }

    private Statistics statistics(Scope scope) {
        String departmentPredicate = scope.departmentId() == null ? "" : " AND s.department_id = ?";
        List<Object> studentParams = new ArrayList<>();
        studentParams.add(scope.collegeId());
        if (scope.departmentId() != null) studentParams.add(scope.departmentId());
        StatisticsRow students = jdbc.sql("""
                SELECT COUNT(*) AS total,
                       COALESCE(SUM(a.verified_at IS NOT NULL), 0) AS verified,
                       COALESCE(SUM(a.verified_at IS NULL AND u.status = 'PENDING_VERIFICATION'
                           AND u.email_verified_at IS NOT NULL
                           AND NOT EXISTS (
                               SELECT 1 FROM college_student_verification_reviews r
                               WHERE r.college_id = a.organization_id AND r.student_user_id = a.user_id
                                 AND r.id = (SELECT MAX(last_review.id) FROM college_student_verification_reviews last_review
                                             WHERE last_review.college_id = a.organization_id
                                               AND last_review.student_user_id = a.user_id)
                                 AND r.decision = 'REJECTED'
                           )), 0) AS pending
                FROM account_registrations a
                JOIN users u ON u.id = a.user_id
                JOIN user_roles ur ON ur.user_id = u.id
                JOIN roles r ON r.id = ur.role_id AND r.code = 'STUDENT'
                LEFT JOIN college_student_profiles s ON s.student_user_id = a.user_id
                WHERE a.organization_id = ?
                """ + departmentPredicate).params(studentParams.toArray())
                .query((row, n) -> new StatisticsRow(row.getLong("total"), row.getLong("verified"), row.getLong("pending")))
                .single();

        String departmentPredicateForCounts = scope.departmentId() == null ? "" : " AND id = ?";
        List<Object> departmentParams = new ArrayList<>();
        departmentParams.add(scope.collegeId());
        if (scope.departmentId() != null) departmentParams.add(scope.departmentId());
        long departments = jdbc.sql("SELECT COUNT(*) FROM college_departments WHERE college_id = ?"
                        + departmentPredicateForCounts)
                .params(departmentParams.toArray()).query(Long.class).single();

        String coordinatorPredicate = scope.departmentId() == null ? "" : " AND department_id = ?";
        List<Object> coordinatorParams = new ArrayList<>();
        coordinatorParams.add(scope.collegeId());
        if (scope.departmentId() != null) coordinatorParams.add(scope.departmentId());
        long coordinators = jdbc.sql("""
                SELECT COUNT(*) FROM college_faculty_coordinators
                WHERE college_id = ? AND is_active = TRUE
                """ + coordinatorPredicate).params(coordinatorParams.toArray()).query(Long.class).single();
        return new Statistics(departments, students.total(), students.verified(), students.pending(), coordinators);
    }

    private List<Activity> recentActivity(Scope scope) {
        if (scope.departmentId() == null) {
            return jdbc.sql("""
                    SELECT id, action, target_type, target_id, details, CAST(occurred_at AS CHAR) AS occurred_at
                    FROM college_audit_events WHERE college_id = ?
                    ORDER BY occurred_at DESC, id DESC LIMIT 8
                    """).param(scope.collegeId()).query(Activity.class).list();
        }
        return jdbc.sql("""
                SELECT e.id, e.action, e.target_type, e.target_id, e.details,
                       CAST(e.occurred_at AS CHAR) AS occurred_at
                FROM college_audit_events e
                WHERE e.college_id = ? AND (
                    (e.target_type = 'DEPARTMENT' AND e.target_id = ?)
                    OR (e.target_type = 'STUDENT' AND EXISTS (
                        SELECT 1 FROM college_student_profiles s
                        WHERE s.student_user_id = e.target_id AND s.college_id = e.college_id
                          AND s.department_id = ?
                    ))
                    OR (e.target_type = 'FACULTY_COORDINATOR' AND EXISTS (
                        SELECT 1 FROM college_faculty_coordinators f
                        WHERE f.user_id = e.target_id AND f.college_id = e.college_id
                          AND f.department_id = ?
                    ))
                )
                ORDER BY e.occurred_at DESC, e.id DESC LIMIT 8
                """).params(scope.collegeId(), scope.departmentId(), scope.departmentId(), scope.departmentId())
                .query(Activity.class).list();
    }

    private List<Student> studentRows(Scope scope, long studentId) {
        String source = studentDirectorySource();
        return jdbc.sql("SELECT directory.* FROM (" + source + ") directory "
                        + "WHERE directory.college_id = ? AND directory.student_user_id = ?"
                        + (scope.departmentId() == null ? "" : " AND directory.department_id = ?"))
                .params(scope.departmentId() == null
                        ? new Object[]{scope.collegeId(), studentId}
                        : new Object[]{scope.collegeId(), studentId, scope.departmentId()})
                .query(CollegeService::studentRow).list();
    }

    private java.util.Optional<Student> findStudent(Scope scope, long studentId) {
        return studentRows(scope, studentId).stream().findFirst();
    }

    private String studentDirectorySource() {
        return """
                SELECT a.organization_id AS college_id, a.user_id AS student_user_id, a.display_name AS name,
                       u.email_normalized AS email, s.roll_number, s.department_id, d.name AS department_name,
                       u.email_verified_at IS NOT NULL AS email_verified, u.status AS account_status,
                       CASE WHEN a.verified_at IS NOT NULL THEN 'APPROVED'
                            WHEN last_review.decision = 'REJECTED' THEN 'REJECTED'
                            WHEN u.email_verified_at IS NULL THEN 'EMAIL_UNVERIFIED'
                            ELSE 'PENDING' END AS verification_status,
                       CAST(u.created_at AS CHAR) AS registered_at
                FROM account_registrations a
                JOIN organizations o ON o.id = a.organization_id AND o.kind = 'COLLEGE'
                JOIN users u ON u.id = a.user_id
                JOIN user_roles ur ON ur.user_id = u.id
                JOIN roles r ON r.id = ur.role_id AND r.code = 'STUDENT'
                LEFT JOIN college_student_profiles s ON s.student_user_id = a.user_id
                LEFT JOIN college_departments d ON d.id = s.department_id AND d.college_id = a.organization_id
                LEFT JOIN college_student_verification_reviews last_review
                    ON last_review.id = (
                        SELECT MAX(review.id) FROM college_student_verification_reviews review
                        WHERE review.college_id = a.organization_id AND review.student_user_id = a.user_id
                    )
                """;
    }

    private void requireActionableStudent(Scope scope, long studentId) {
        String departmentPredicate = scope.departmentId() == null ? "" : " AND s.department_id = ?";
        List<Object> params = new ArrayList<>(List.of(scope.collegeId(), studentId));
        if (scope.departmentId() != null) params.add(scope.departmentId());
        var pending = jdbc.sql("""
                SELECT a.user_id
                FROM account_registrations a JOIN users u ON u.id = a.user_id
                JOIN user_roles ur ON ur.user_id = u.id JOIN roles r ON r.id = ur.role_id
                LEFT JOIN college_student_profiles s ON s.student_user_id = a.user_id
                WHERE a.organization_id = ? AND a.user_id = ? AND a.verified_at IS NULL
                    AND u.status = 'PENDING_VERIFICATION' AND u.email_verified_at IS NOT NULL
                    AND r.code = 'STUDENT'
                    AND NOT EXISTS (
                        SELECT 1 FROM college_student_verification_reviews review
                        WHERE review.college_id = a.organization_id AND review.student_user_id = a.user_id
                          AND review.id = (
                              SELECT MAX(last_review.id) FROM college_student_verification_reviews last_review
                              WHERE last_review.college_id = a.organization_id
                                AND last_review.student_user_id = a.user_id
                          ) AND review.decision = 'REJECTED'
                    )
                """ + departmentPredicate + " FOR UPDATE")
                .params(params.toArray()).query(Long.class).optional();
        if (pending.isEmpty()) throw new ResponseStatusException(NOT_FOUND);
    }

    private void requireStudent(Scope scope, long studentId, boolean lock) {
        String sql = """
                SELECT a.user_id FROM account_registrations a
                JOIN user_roles ur ON ur.user_id = a.user_id
                JOIN roles r ON r.id = ur.role_id AND r.code = 'STUDENT'
                WHERE a.organization_id = ? AND a.user_id = ?
                """ + (lock ? " FOR UPDATE" : "");
        if (jdbc.sql(sql).params(scope.collegeId(), studentId).query(Long.class).optional().isEmpty()) {
            throw new ResponseStatusException(NOT_FOUND);
        }
    }

    private void requireCoordinator(long collegeId, long coordinatorId) {
        if (jdbc.sql("""
                SELECT user_id FROM college_faculty_coordinators
                WHERE college_id = ? AND user_id = ?
                """).params(collegeId, coordinatorId).query(Long.class).optional().isEmpty()) {
            throw new ResponseStatusException(NOT_FOUND);
        }
    }

    private Department department(long collegeId, long id) {
        return jdbc.sql("""
                SELECT d.id, d.name, d.is_active AS active,
                       (SELECT COUNT(*) FROM college_student_profiles s
                        WHERE s.college_id = d.college_id AND s.department_id = d.id) AS student_count,
                       (SELECT COUNT(*) FROM college_faculty_coordinators f
                        WHERE f.college_id = d.college_id AND f.department_id = d.id AND f.is_active = TRUE)
                       AS active_coordinator_count
                FROM college_departments d WHERE d.college_id = ? AND d.id = ?
                """).params(collegeId, id).query(Department.class).optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
    }

    private void requireDepartment(long collegeId, long departmentId, boolean mustBeActive) {
        String active = mustBeActive ? " AND is_active = TRUE" : "";
        if (jdbc.sql("SELECT id FROM college_departments WHERE college_id = ? AND id = ?" + active)
                .params(collegeId, departmentId).query(Long.class).optional().isEmpty()) {
            throw new ResponseStatusException(NOT_FOUND, "Department not found or unavailable.");
        }
    }

    private Scope scope(long userId, boolean adminOnly) {
        List<RoleScope> roles = jdbc.sql("""
                SELECT a.organization_id AS college_id, r.code,
                       CASE WHEN d.is_active = TRUE THEN f.department_id ELSE NULL END AS department_id
                FROM users u
                JOIN account_registrations a ON a.user_id = u.id AND a.verified_at IS NOT NULL
                JOIN organizations o ON o.id = a.organization_id AND o.kind = 'COLLEGE'
                    AND o.verified_at IS NOT NULL AND o.suspended_at IS NULL
                JOIN user_roles ur ON ur.user_id = u.id
                JOIN roles r ON r.id = ur.role_id
                LEFT JOIN college_faculty_coordinators f
                    ON f.user_id = u.id AND f.college_id = o.id AND f.is_active = TRUE
                LEFT JOIN college_departments d
                    ON d.id = f.department_id AND d.college_id = o.id
                WHERE u.id = ? AND u.status = 'ACTIVE' AND u.email_verified_at IS NOT NULL
                    AND (r.code = 'COLLEGE_ADMIN' OR (r.code = 'FACULTY_COORDINATOR' AND d.is_active = TRUE))
                """).param(userId).query((row, n) -> new RoleScope(row.getLong("college_id"),
                row.getString("code"), row.getObject("department_id", Long.class))).list();
        if (roles.isEmpty()) throw new ResponseStatusException(FORBIDDEN);
        RoleScope admin = roles.stream().filter(role -> role.code().equals("COLLEGE_ADMIN")).findFirst().orElse(null);
        if (admin != null) return new Scope(admin.collegeId(), null, true);
        if (adminOnly) throw new ResponseStatusException(FORBIDDEN);
        RoleScope faculty = roles.stream().filter(role -> role.code().equals("FACULTY_COORDINATOR"))
                .findFirst().orElseThrow(() -> new ResponseStatusException(FORBIDDEN));
        if (faculty.departmentId() == null) throw new ResponseStatusException(FORBIDDEN);
        return new Scope(faculty.collegeId(), faculty.departmentId(), false);
    }

    private void audit(Scope scope, long actorId, String action, String targetType, long targetId, String details) {
        jdbc.sql("""
                INSERT INTO college_audit_events (college_id, actor_id, action, target_type, target_id, details)
                VALUES (?, ?, ?, ?, ?, ?)
                """).params(scope.collegeId(), actorId, action, targetType, targetId, details).update();
    }

    private void revokeSessions(long userId) {
        jdbc.sql("""
                UPDATE auth_sessions SET revoked_at = UTC_TIMESTAMP(6)
                WHERE user_id = ? AND revoked_at IS NULL
                """).param(userId).update();
    }

    private long lastInsertedId() {
        return jdbc.sql("SELECT LAST_INSERT_ID()").query(Long.class).single();
    }

    private static Student studentRow(java.sql.ResultSet row, int ignored) throws java.sql.SQLException {
        return new Student(row.getLong("student_user_id"), row.getString("name"), row.getString("email"),
                row.getString("roll_number"), row.getObject("department_id", Long.class),
                row.getString("department_name"), row.getBoolean("email_verified"),
                row.getString("account_status"), row.getString("verification_status"),
                row.getString("registered_at"));
    }

    private static String departmentName(String raw) {
        return requiredText(raw, 120, "Department name is required.");
    }

    private static String normalizeName(String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    private static String requiredText(String value, int maximum, String message) {
        String cleaned = clean(value);
        if (cleaned == null || cleaned.length() > maximum) {
            throw new ResponseStatusException(BAD_REQUEST, message);
        }
        return cleaned;
    }

    private static String clean(String value) {
        if (value == null || value.isBlank()) return null;
        return value.strip();
    }

    private static String normalizedSearch(String value) {
        return value == null ? "" : value.strip().toLowerCase(Locale.ROOT);
    }

    public record ProfileUpdate(String address, String contactEmail, String contactPhone, String website) {}
    public record StudentUpdate(String rollNumber, Long departmentId) {}
    public record CoordinatorInvite(String email, String displayName, long departmentId) {}
    public record InvitationAccept(String token, String password) {}

    private record RoleScope(long collegeId, String code, Long departmentId) {}
    private record StatisticsRow(long total, long verified, long pending) {}
    private record InvitationRow(long id, long collegeId, long departmentId, long invitedBy,
                                 String displayName, String email) {}
}
