package com.exposync.auth;

import com.exposync.user.RoleCode;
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

import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Explicitly gated CLI-only provisioning helper for the seven authorized fictional demo accounts.
 * Requires operator-confirmed database identifiers and registration password ownership proof,
 * and never activates during normal web runtime or standard admin provisioning.
 */
@Component
@Profile("mysql & provision-admin")
@ConditionalOnProperty(name = "exposync.demo.mode")
public class DemoAccountProvisioning implements ApplicationRunner {
    static final String MODE_VERIFY_EMAILS = "verify-registered-emails";
    static final String MODE_PROVISION_STAFF = "provision-staff";

    static final String DEMO_COLLEGE_ADMIN = "college.admin@exposync.example";
    static final String DEMO_INDUSTRY_ADMIN = "industry.admin@exposync.example";
    static final String DEMO_STUDENT = "student@exposync.example";
    static final String DEMO_FACULTY = "faculty@exposync.example";
    static final String DEMO_SUPERVISOR = "supervisor@exposync.example";
    static final String DEMO_MENTOR = "mentor@exposync.example";

    static final String DEMO_COLLEGE_NAME = "ExpoSync Demo Institute of Technology";
    static final String DEMO_DEPARTMENT_NAME = "Computer Science and Engineering";
    static final String DEMO_INDUSTRY_NAME = "ExpoSync Demo Manufacturing Technologies";

    private static final String PROP_ADMIN_USER_ID = "exposync.demo.admin-user-id";
    private static final String PROP_COLLEGE_ADMIN_USER_ID = "exposync.demo.college-admin-user-id";
    private static final String PROP_COLLEGE_ID = "exposync.demo.college-id";
    private static final String PROP_INDUSTRY_ADMIN_USER_ID = "exposync.demo.industry-admin-user-id";
    private static final String PROP_INDUSTRY_ID = "exposync.demo.industry-id";
    private static final String PROP_STUDENT_USER_ID = "exposync.demo.student-user-id";
    private static final String PROP_STUDENT_COLLEGE_ID = "exposync.demo.student-college-id";

    private static final String ENV_COLLEGE_ADMIN_PASSWORD = "EXPOSYNC_DEMO_COLLEGE_ADMIN_PASSWORD";
    private static final String ENV_INDUSTRY_ADMIN_PASSWORD = "EXPOSYNC_DEMO_INDUSTRY_ADMIN_PASSWORD";
    private static final String ENV_STUDENT_PASSWORD = "EXPOSYNC_DEMO_STUDENT_PASSWORD";
    private static final String ENV_FACULTY_PASSWORD = "EXPOSYNC_DEMO_FACULTY_PASSWORD";
    private static final String ENV_SUPERVISOR_PASSWORD = "EXPOSYNC_DEMO_SUPERVISOR_PASSWORD";
    private static final String ENV_MENTOR_PASSWORD = "EXPOSYNC_DEMO_MENTOR_PASSWORD";

    private static final String DEMO_EMAIL_AUDIT_REASON =
            "Authorized demo provisioning email verification exception (not mailbox verification).";
    private static final String DEMO_STAFF_AUDIT_DETAILS =
            "Authorized one-time demo staff provisioning (email delivery disabled).";

    private static final Set<String> ALLOWED_EMAIL_VERIFY_TARGETS = Set.of(
            DEMO_COLLEGE_ADMIN, DEMO_INDUSTRY_ADMIN, DEMO_STUDENT);

    private final JdbcClient jdbc;
    private final PasswordEncoder passwords;
    private final Environment environment;
    private final TransactionTemplate transactions;
    private final ApplicationContext context;

    public DemoAccountProvisioning(JdbcClient jdbc,
                                   PasswordEncoder passwords,
                                   Environment environment,
                                   TransactionTemplate transactions,
                                   ApplicationContext context) {
        this.jdbc = jdbc;
        this.passwords = passwords;
        this.environment = environment;
        this.transactions = transactions;
        this.context = context;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (context instanceof WebApplicationContext) {
            throw new IllegalStateException("Demo provisioning cannot run inside a web server context.");
        }
        if (!context.getBeansOfType(AdministratorProvisioning.class).isEmpty()) {
            throw new IllegalStateException("Demo provisioning cannot run alongside administrator provisioning.");
        }
        String recoverUserId = environment.getProperty("exposync.admin.recover-user-id", "").strip();
        if (!context.getBeansOfType(AdminPasswordRecovery.class).isEmpty()
                || (!recoverUserId.isEmpty() && !"false".equalsIgnoreCase(recoverUserId))
                || !environment.getProperty("exposync.admin.recover-email", "").isBlank()
                || !environment.getProperty("exposync.admin.recover-confirm", "").isBlank()) {
            throw new IllegalStateException("Demo provisioning cannot run alongside administrator password recovery.");
        }
        String mode = environment.getProperty("exposync.demo.mode", "").strip();
        switch (mode) {
            case MODE_VERIFY_EMAILS -> verifyRegisteredDemoEmails();
            case MODE_PROVISION_STAFF -> provisionDemoStaff();
            default -> throw new IllegalArgumentException(
                    "Unsupported exposync.demo.mode. Use verify-registered-emails or provision-staff.");
        }
    }

    void verifyRegisteredDemoEmails() {
        long adminUserId = requirePositiveId(PROP_ADMIN_USER_ID);
        List<VerifyTarget> targets = resolveVerifyTargets();
        int updated = transactions.execute(status -> {
            requirePlatformAdminId(adminUserId);
            int verifiedCount = 0;
            for (VerifyTarget target : targets) {
                verifiedCount += verifyAllowlistedDemoEmail(target, adminUserId);
            }
            return verifiedCount;
        });
        System.out.println("Demo email verification completed (" + updated + " account(s) updated).");
    }

    void provisionDemoStaff() {
        long adminUserId = requirePositiveId(PROP_ADMIN_USER_ID);
        long collegeId = requirePositiveId(PROP_COLLEGE_ID);
        long industryId = requirePositiveId(PROP_INDUSTRY_ID);

        String facultyPassword = requiredPassword(ENV_FACULTY_PASSWORD);
        String supervisorPassword = requiredPassword(ENV_SUPERVISOR_PASSWORD);
        String mentorPassword = requiredPassword(ENV_MENTOR_PASSWORD);
        if (Set.of(facultyPassword, supervisorPassword, mentorPassword).size() != 3) {
            throw new IllegalArgumentException("Each demo staff account requires a distinct strong password.");
        }

        int created = transactions.execute(status -> {
            requirePlatformAdminId(adminUserId);
            VerifiedCollege college = requireVerifiedDemoCollege(collegeId);
            VerifiedIndustry industry = requireVerifiedDemoIndustry(industryId);

            int inserted = 0;
            if (provisionFacultyCoordinator(college, facultyPassword)) inserted++;
            if (provisionIndustryStaff(industry, DEMO_SUPERVISOR,
                    "Demo Industry Supervisor", RoleCode.INDUSTRY_SUPERVISOR, supervisorPassword)) inserted++;
            if (provisionIndustryStaff(industry, DEMO_MENTOR,
                    "Demo Industry Mentor", RoleCode.INDUSTRY_MENTOR, mentorPassword)) inserted++;
            return inserted;
        });
        System.out.println("Demo staff provisioning completed (" + created + " account(s) created).");
    }

    private List<VerifyTarget> resolveVerifyTargets() {
        String configured = environment.getProperty("exposync.demo.emails", "").strip();
        if (configured.isEmpty()) {
            configured = environment.getProperty("EXPOSYNC_DEMO_EMAILS", "").strip();
        }
        if (configured.isEmpty()) {
            throw new IllegalArgumentException(
                    "Specify explicit target addresses via exposync.demo.emails from the authorized demo allowlist.");
        }
        Set<String> uniqueEmails = new LinkedHashSet<>();
        for (String raw : configured.split(",")) {
            String normalized = IdentityAccounts.normalize(raw);
            if (normalized.isEmpty()) continue;
            if (!ALLOWED_EMAIL_VERIFY_TARGETS.contains(normalized)) {
                throw new IllegalArgumentException(
                        "Email address is not in the authorized demo verification allowlist: " + normalized);
            }
            uniqueEmails.add(normalized);
        }
        if (uniqueEmails.isEmpty()) {
            throw new IllegalArgumentException("At least one authorized demo email is required.");
        }

        Long sharedCollegeId = uniqueEmails.contains(DEMO_COLLEGE_ADMIN) ? requirePositiveId(PROP_COLLEGE_ID) : null;
        return uniqueEmails.stream().map(email -> switch (email) {
            case DEMO_COLLEGE_ADMIN -> new VerifyTarget(
                    email,
                    requirePositiveId(PROP_COLLEGE_ADMIN_USER_ID),
                    sharedCollegeId,
                    requiredPassword(ENV_COLLEGE_ADMIN_PASSWORD));
            case DEMO_INDUSTRY_ADMIN -> new VerifyTarget(
                    email,
                    requirePositiveId(PROP_INDUSTRY_ADMIN_USER_ID),
                    requirePositiveId(PROP_INDUSTRY_ID),
                    requiredPassword(ENV_INDUSTRY_ADMIN_PASSWORD));
            case DEMO_STUDENT -> {
                long studentCollegeId = requirePositiveId(PROP_STUDENT_COLLEGE_ID);
                if (sharedCollegeId != null && sharedCollegeId != studentCollegeId) {
                    throw new IllegalArgumentException(
                            PROP_STUDENT_COLLEGE_ID + " does not match " + PROP_COLLEGE_ID + ".");
                }
                yield new VerifyTarget(
                        email,
                        requirePositiveId(PROP_STUDENT_USER_ID),
                        studentCollegeId,
                        requiredPassword(ENV_STUDENT_PASSWORD));
            }
            default -> throw new IllegalArgumentException("Unauthorized demo email: " + email);
        }).toList();
    }

    private int verifyAllowlistedDemoEmail(VerifyTarget target, long platformAdminId) {
        DemoAccountRow account = jdbc.sql("""
                SELECT id, email_normalized, password_hash, status,
                       google_subject IS NOT NULL AS has_google,
                       email_verified_at IS NOT NULL AS email_verified
                FROM users
                WHERE id = ?
                FOR UPDATE
                """).param(target.userId()).query((row, n) -> new DemoAccountRow(
                row.getLong("id"), row.getString("email_normalized"), row.getString("password_hash"),
                row.getString("status"), row.getBoolean("has_google"), row.getBoolean("email_verified"))).optional()
                .orElseThrow(() -> new IllegalStateException(
                        "Operator-confirmed demo account ID was not found: " + target.userId()));

        if (!target.email().equals(account.email())) {
            throw new IllegalStateException(
                    "Operator-confirmed user ID does not match expected demo email: " + target.email());
        }
        if (account.passwordHash() == null || account.hasGoogle()) {
            throw new IllegalStateException(
                    "Conflicting authentication configuration for demo email: " + target.email());
        }
        if (!passwords.matches(target.expectedPassword(), account.passwordHash())) {
            throw new IllegalStateException(
                    "Registered account credentials do not match operator registration for: " + target.email());
        }
        if (!"PENDING_VERIFICATION".equals(account.status()) && !"ACTIVE".equals(account.status())) {
            throw new IllegalStateException("Unexpected account status for demo email: " + target.email());
        }

        List<String> roles = userRoles(account.id());
        RoleCode expectedRole = switch (target.email()) {
            case DEMO_COLLEGE_ADMIN -> RoleCode.COLLEGE_ADMIN;
            case DEMO_INDUSTRY_ADMIN -> RoleCode.INDUSTRY_ADMIN;
            case DEMO_STUDENT -> RoleCode.STUDENT;
            default -> throw new IllegalArgumentException("Unauthorized demo email: " + target.email());
        };
        if (!List.of(expectedRole.name()).equals(roles)) {
            throw new IllegalStateException("Conflicting role binding for demo email: " + target.email());
        }

        RegistrationBinding binding = jdbc.sql("""
                SELECT a.organization_id, a.verified_at IS NOT NULL AS registration_verified,
                       o.kind, o.name, o.verified_at IS NOT NULL AS org_verified,
                       o.rejected_at IS NOT NULL AS org_rejected, o.suspended_at IS NOT NULL AS org_suspended
                FROM account_registrations a
                JOIN organizations o ON o.id = a.organization_id
                WHERE a.user_id = ?
                FOR UPDATE
                """).param(account.id()).query((row, n) -> new RegistrationBinding(
                row.getLong("organization_id"), row.getBoolean("registration_verified"),
                row.getString("kind"), row.getString("name"),
                row.getBoolean("org_verified"), row.getBoolean("org_rejected"),
                row.getBoolean("org_suspended"))).optional()
                .orElseThrow(() -> new IllegalStateException("Missing organization registration for: " + target.email()));

        if (binding.organizationId() != target.organizationId()) {
            throw new IllegalStateException(
                    "Operator-confirmed organization ID does not match registered binding for: " + target.email());
        }
        if (binding.orgRejected() || binding.orgSuspended()) {
            throw new IllegalStateException("Bound organization is rejected or suspended for: " + target.email());
        }

        Long collegeAdminActorId = null;
        if (DEMO_COLLEGE_ADMIN.equals(target.email())) {
            validatePendingOrganizationBinding(account.id(), binding, "COLLEGE", DEMO_COLLEGE_NAME,
                    List.of("RECOGNITION", "AFFILIATION", "REPRESENTATIVE"), account.emailVerified());
        } else if (DEMO_INDUSTRY_ADMIN.equals(target.email())) {
            validatePendingOrganizationBinding(account.id(), binding, "INDUSTRY", DEMO_INDUSTRY_NAME,
                    List.of("BUSINESS_REGISTRATION", "REPRESENTATIVE"), account.emailVerified());
        } else {
            validateStudentBinding(account.id(), binding, account.emailVerified());
            collegeAdminActorId = requireVerifiedCollegeAdminId(binding.organizationId());
        }

        if (account.emailVerified()) {
            return 0;
        }
        int updated = jdbc.sql("""
                UPDATE users SET email_verified_at = UTC_TIMESTAMP(6)
                WHERE id = ? AND email_normalized = ? AND status = 'PENDING_VERIFICATION' AND email_verified_at IS NULL
                """).params(account.id(), target.email()).update();
        if (updated != 1) {
            throw new IllegalStateException("Could not verify email state cleanly for: " + target.email());
        }
        jdbc.sql("""
                INSERT INTO admin_audit_events (actor_id, action, target_type, target_id, outcome, reason)
                VALUES (?, 'DEMO_EMAIL_VERIFIED', 'USER', ?, 'SUCCESS', ?)
                """).params(platformAdminId, account.id(), DEMO_EMAIL_AUDIT_REASON).update();
        if (DEMO_STUDENT.equals(target.email()) && collegeAdminActorId != null) {
            jdbc.sql("""
                    INSERT INTO college_audit_events (college_id, actor_id, action, target_type, target_id, details)
                    VALUES (?, ?, 'DEMO_STUDENT_EMAIL_VERIFIED', 'STUDENT', ?, ?)
                    """).params(binding.organizationId(), collegeAdminActorId, account.id(), DEMO_EMAIL_AUDIT_REASON).update();
        }
        return 1;
    }

    private void validatePendingOrganizationBinding(long repUserId, RegistrationBinding binding, String expectedKind,
                                                    String expectedName, List<String> requiredCategories,
                                                    boolean alreadyEmailVerified) {
        if (!expectedKind.equals(binding.kind()) || !expectedName.equals(binding.orgName())) {
            throw new IllegalStateException("Unexpected organization binding for demo administrator.");
        }
        long matchingOrgCount = jdbc.sql("""
                SELECT COUNT(*) FROM organizations WHERE kind = ? AND name = ? AND rejected_at IS NULL
                """).params(expectedKind, expectedName).query(Long.class).single();
        if (matchingOrgCount != 1) {
            throw new IllegalStateException("Conflicting organizations exist with demo name: " + expectedName);
        }
        if (!alreadyEmailVerified && (binding.registrationVerified() || binding.orgVerified())) {
            throw new IllegalStateException("Conflicting pre-verified state for pending demo organization.");
        }
        List<String> categories = jdbc.sql("""
                SELECT category FROM organization_verification_documents
                WHERE organization_id = ? AND uploaded_by = ?
                """).params(binding.organizationId(), repUserId).query(String.class).list();
        if (!new HashSet<>(categories).containsAll(requiredCategories)) {
            throw new IllegalStateException("Required verification evidence uploaded by target user is missing.");
        }
    }

    private void validateStudentBinding(long studentId, RegistrationBinding binding, boolean alreadyEmailVerified) {
        if (!"COLLEGE".equals(binding.kind()) || !DEMO_COLLEGE_NAME.equals(binding.orgName())
                || !binding.orgVerified()) {
            throw new IllegalStateException("Demo student must belong to the verified demo college.");
        }
        if (!alreadyEmailVerified && binding.registrationVerified()) {
            throw new IllegalStateException("Conflicting pre-approved state for demo student.");
        }
        boolean profileExists = jdbc.sql("""
                SELECT student_user_id FROM college_student_profiles WHERE student_user_id = ? AND college_id = ?
                """).params(studentId, binding.organizationId()).query(Long.class).optional().isPresent();
        if (!profileExists) {
            throw new IllegalStateException("Student profile record is missing for demo student.");
        }
    }

    private boolean provisionFacultyCoordinator(VerifiedCollege college, String rawPassword) {
        DemoAccountRow existing = findUserByEmailForUpdate(DEMO_FACULTY);
        if (existing != null) {
            verifyExistingFacultyConsistency(existing, college);
            return false;
        }
        long userId = createActiveVerifiedUser(DEMO_FACULTY, rawPassword, RoleCode.FACULTY_COORDINATOR,
                college.collegeId(), "Demo Faculty Coordinator", college.adminUserId());
        jdbc.sql("""
                INSERT INTO college_faculty_coordinators (user_id, college_id, department_id, is_active)
                VALUES (?, ?, ?, TRUE)
                """).params(userId, college.collegeId(), college.departmentId()).update();
        jdbc.sql("""
                INSERT INTO college_audit_events (college_id, actor_id, action, target_type, target_id, details)
                VALUES (?, ?, 'DEMO_FACULTY_PROVISIONED', 'FACULTY_COORDINATOR', ?, ?)
                """).params(college.collegeId(), college.adminUserId(), userId, DEMO_STAFF_AUDIT_DETAILS).update();
        return true;
    }

    private boolean provisionIndustryStaff(VerifiedIndustry industry, String email,
                                         String displayName, RoleCode role, String rawPassword) {
        DemoAccountRow existing = findUserByEmailForUpdate(email);
        if (existing != null) {
            verifyExistingIndustryStaffConsistency(existing, industry, role);
            return false;
        }
        long userId = createActiveVerifiedUser(email, rawPassword, role,
                industry.industryId(), displayName, industry.adminUserId());
        jdbc.sql("""
                INSERT INTO industry_staff (industry_id, user_id, role_code, is_active, granted_by)
                VALUES (?, ?, ?, TRUE, ?)
                """).params(industry.industryId(), userId, role.name(), industry.adminUserId()).update();
        jdbc.sql("""
                INSERT INTO industry_audit_events (industry_id, actor_id, action, target_type, target_id, details)
                VALUES (?, ?, 'DEMO_STAFF_PROVISIONED', 'INDUSTRY_STAFF', ?, ?)
                """).params(industry.industryId(), industry.adminUserId(), userId,
                role.name() + ": " + DEMO_STAFF_AUDIT_DETAILS).update();
        return true;
    }

    private long createActiveVerifiedUser(String email, String rawPassword, RoleCode role,
                                          long organizationId, String displayName, long verifiedByUserId) {
        jdbc.sql("""
                INSERT INTO users (email_normalized, password_hash, status, email_verified_at)
                VALUES (?, ?, 'ACTIVE', UTC_TIMESTAMP(6))
                """).params(email, passwords.encode(rawPassword)).update();
        long userId = jdbc.sql("SELECT LAST_INSERT_ID()").query(Long.class).single();
        if (jdbc.sql("INSERT INTO user_roles (user_id, role_id) SELECT ?, id FROM roles WHERE code = ?")
                .params(userId, role.name()).update() != 1) {
            throw new IllegalStateException("Required role is missing: " + role.name());
        }
        jdbc.sql("""
                INSERT INTO account_registrations (user_id, organization_id, display_name, verified_at, verified_by)
                VALUES (?, ?, ?, UTC_TIMESTAMP(6), ?)
                """).params(userId, organizationId, displayName, verifiedByUserId).update();
        return userId;
    }

    private void verifyExistingFacultyConsistency(DemoAccountRow existing, VerifiedCollege college) {
        if (!"ACTIVE".equals(existing.status()) || !existing.emailVerified() || existing.passwordHash() == null) {
            throw new IllegalStateException("Conflicting user status for demo faculty coordinator.");
        }
        if (!List.of(RoleCode.FACULTY_COORDINATOR.name()).equals(userRoles(existing.id()))) {
            throw new IllegalStateException("Conflicting roles on existing account: " + DEMO_FACULTY);
        }
        boolean matched = jdbc.sql("""
                SELECT f.user_id FROM college_faculty_coordinators f
                JOIN account_registrations a ON a.user_id = f.user_id AND a.organization_id = f.college_id
                WHERE f.user_id = ? AND f.college_id = ? AND f.department_id = ?
                  AND f.is_active = TRUE AND a.verified_at IS NOT NULL
                """).params(existing.id(), college.collegeId(), college.departmentId()).query(Long.class)
                .optional().isPresent();
        if (!matched) {
            throw new IllegalStateException("Existing faculty coordinator conflicts with demo college/department.");
        }
    }

    private void verifyExistingIndustryStaffConsistency(DemoAccountRow existing, VerifiedIndustry industry, RoleCode role) {
        if (!"ACTIVE".equals(existing.status()) || !existing.emailVerified() || existing.passwordHash() == null) {
            throw new IllegalStateException("Conflicting user status for demo industry staff: " + role.name());
        }
        if (!List.of(role.name()).equals(userRoles(existing.id()))) {
            throw new IllegalStateException("Conflicting roles on existing demo industry staff: " + role.name());
        }
        boolean matched = jdbc.sql("""
                SELECT s.user_id FROM industry_staff s
                JOIN account_registrations a ON a.user_id = s.user_id AND a.organization_id = s.industry_id
                WHERE s.user_id = ? AND s.industry_id = ? AND s.role_code = ?
                  AND s.is_active = TRUE AND a.verified_at IS NOT NULL
                """).params(existing.id(), industry.industryId(), role.name()).query(Long.class)
                .optional().isPresent();
        if (!matched) {
            throw new IllegalStateException("Existing industry staff account conflicts with demo industry.");
        }
    }

    private long requirePlatformAdminId(long adminUserId) {
        DemoAccountRow admin = jdbc.sql("""
                SELECT u.id, u.email_normalized, u.password_hash, u.status,
                       u.google_subject IS NOT NULL AS has_google,
                       u.email_verified_at IS NOT NULL AS email_verified
                FROM users u
                WHERE u.id = ?
                FOR UPDATE
                """).param(adminUserId).query((row, n) -> new DemoAccountRow(
                row.getLong("id"), row.getString("email_normalized"), row.getString("password_hash"),
                row.getString("status"), row.getBoolean("has_google"), row.getBoolean("email_verified"))).optional()
                .orElseThrow(() -> new IllegalStateException(
                        "Confirmed platform administrator user ID does not exist: " + adminUserId));

        if (!"ACTIVE".equals(admin.status()) || !admin.emailVerified()) {
            throw new IllegalStateException("Confirmed platform administrator account must be ACTIVE and verified.");
        }
        if (!List.of(RoleCode.PLATFORM_ADMIN.name()).equals(userRoles(admin.id()))) {
            throw new IllegalStateException("Confirmed administrator user ID lacks standalone PLATFORM_ADMIN role.");
        }
        boolean boundToOrganization = jdbc.sql("""
                SELECT user_id FROM account_registrations WHERE user_id = ?
                """).param(admin.id()).query(Long.class).optional().isPresent();
        if (boundToOrganization) {
            throw new IllegalStateException("Platform administrator account must not be bound to an organization.");
        }
        return admin.id();
    }

    private VerifiedCollege requireVerifiedDemoCollege(long collegeId) {
        String orgName = jdbc.sql("""
                SELECT name FROM organizations
                WHERE id = ? AND kind = 'COLLEGE' AND verified_at IS NOT NULL AND suspended_at IS NULL
                FOR UPDATE
                """).param(collegeId).query(String.class).optional()
                .orElseThrow(() -> new IllegalStateException(
                        "Confirmed demo college ID is missing, unverified, or suspended: " + collegeId));
        if (!DEMO_COLLEGE_NAME.equals(orgName)) {
            throw new IllegalStateException("Confirmed college ID does not match authorized demo college name.");
        }
        long adminUserId = requireVerifiedCollegeAdminId(collegeId);
        long departmentId = jdbc.sql("""
                SELECT id FROM college_departments
                WHERE college_id = ? AND normalized_name = ? AND is_active = TRUE
                """).params(collegeId, DEMO_DEPARTMENT_NAME.toLowerCase(Locale.ROOT)).query(Long.class).optional()
                .orElseThrow(() -> new IllegalStateException(
                        "Active department '" + DEMO_DEPARTMENT_NAME + "' must exist in the verified demo college."));
        return new VerifiedCollege(collegeId, adminUserId, departmentId);
    }

    private long requireVerifiedCollegeAdminId(long collegeId) {
        return jdbc.sql("""
                SELECT u.id FROM users u
                JOIN account_registrations a ON a.user_id = u.id AND a.organization_id = ?
                JOIN user_roles ur ON ur.user_id = u.id
                JOIN roles r ON r.id = ur.role_id AND r.code = 'COLLEGE_ADMIN'
                WHERE u.email_normalized = ? AND u.status = 'ACTIVE' AND u.email_verified_at IS NOT NULL
                  AND a.verified_at IS NOT NULL
                """).params(collegeId, DEMO_COLLEGE_ADMIN).query(Long.class).optional()
                .orElseThrow(() -> new IllegalStateException(
                        "Verified college administrator " + DEMO_COLLEGE_ADMIN + " is required for college ID " + collegeId + "."));
    }

    private VerifiedIndustry requireVerifiedDemoIndustry(long industryId) {
        String orgName = jdbc.sql("""
                SELECT name FROM organizations
                WHERE id = ? AND kind = 'INDUSTRY' AND verified_at IS NOT NULL AND suspended_at IS NULL
                FOR UPDATE
                """).param(industryId).query(String.class).optional()
                .orElseThrow(() -> new IllegalStateException(
                        "Confirmed demo industry ID is missing, unverified, or suspended: " + industryId));
        if (!DEMO_INDUSTRY_NAME.equals(orgName)) {
            throw new IllegalStateException("Confirmed industry ID does not match authorized demo industry name.");
        }
        long adminUserId = jdbc.sql("""
                SELECT u.id FROM users u
                JOIN account_registrations a ON a.user_id = u.id AND a.organization_id = ?
                JOIN user_roles ur ON ur.user_id = u.id
                JOIN roles r ON r.id = ur.role_id AND r.code = 'INDUSTRY_ADMIN'
                WHERE u.email_normalized = ? AND u.status = 'ACTIVE' AND u.email_verified_at IS NOT NULL
                  AND a.verified_at IS NOT NULL
                """).params(industryId, DEMO_INDUSTRY_ADMIN).query(Long.class).optional()
                .orElseThrow(() -> new IllegalStateException(
                        "Verified industry administrator " + DEMO_INDUSTRY_ADMIN + " is required for industry ID " + industryId + "."));
        return new VerifiedIndustry(industryId, adminUserId);
    }

    private DemoAccountRow findUserByEmailForUpdate(String email) {
        return jdbc.sql("""
                SELECT id, email_normalized, password_hash, status,
                       google_subject IS NOT NULL AS has_google,
                       email_verified_at IS NOT NULL AS email_verified
                FROM users WHERE email_normalized = ? FOR UPDATE
                """).param(email).query((row, n) -> new DemoAccountRow(
                row.getLong("id"), row.getString("email_normalized"), row.getString("password_hash"),
                row.getString("status"), row.getBoolean("has_google"), row.getBoolean("email_verified"))).optional().orElse(null);
    }

    private List<String> userRoles(long userId) {
        return jdbc.sql("""
                SELECT r.code FROM user_roles ur JOIN roles r ON r.id = ur.role_id
                WHERE ur.user_id = ? ORDER BY r.code
                """).param(userId).query(String.class).list();
    }

    private long requirePositiveId(String propertyName) {
        String raw = environment.getProperty(propertyName, "").strip();
        if (raw.isEmpty()) {
            throw new IllegalArgumentException("Missing required positive identifier property: " + propertyName);
        }
        long parsed;
        try {
            parsed = Long.parseLong(raw);
        } catch (NumberFormatException invalid) {
            throw new IllegalArgumentException("Invalid numeric identifier for " + propertyName + ".");
        }
        if (parsed <= 0) {
            throw new IllegalArgumentException("Identifier must be positive for " + propertyName + ".");
        }
        return parsed;
    }

    private String requiredPassword(String envVar) {
        String value = environment.getProperty(envVar, "");
        if (value.isBlank() || !IdentityAccounts.validPassword(value)) {
            throw new IllegalArgumentException(
                    "Invalid or missing non-blank 12-72 byte password in environment variable " + envVar + ".");
        }
        return value;
    }

    private record VerifyTarget(String email, long userId, long organizationId, String expectedPassword) {}
    private record DemoAccountRow(long id, String email, String passwordHash, String status,
                                  boolean hasGoogle, boolean emailVerified) {}
    private record RegistrationBinding(long organizationId, boolean registrationVerified,
                                       String kind, String orgName, boolean orgVerified,
                                       boolean orgRejected, boolean orgSuspended) {}
    private record VerifiedCollege(long collegeId, long adminUserId, long departmentId) {}
    private record VerifiedIndustry(long industryId, long adminUserId) {}
}
