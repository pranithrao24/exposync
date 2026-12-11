package com.exposync.admin;

import com.exposync.user.RoleCode;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

import static com.exposync.admin.AdminModels.*;

@Repository
@Profile("mysql & !provision-admin")
public class AdminRepository {
    private static final String STATUS = """
            CASE WHEN o.suspended_at IS NOT NULL THEN 'SUSPENDED'
                 WHEN o.rejected_at IS NOT NULL THEN 'REJECTED'
                 WHEN o.verified_at IS NOT NULL THEN 'VERIFIED' ELSE 'PENDING' END
            """;
    private static final String ORGANIZATION = """
            SELECT o.id, o.name, o.kind, %s AS status, o.verified_at, o.application_revision,
                   (SELECT COUNT(DISTINCT a.user_id) FROM account_registrations a
                    JOIN user_roles ur ON ur.user_id=a.user_id JOIN roles r ON r.id=ur.role_id
                    WHERE a.organization_id=o.id AND r.code='STUDENT') AS student_count,
                   (SELECT COUNT(DISTINCT a.user_id) FROM account_registrations a
                    JOIN user_roles ur ON ur.user_id=a.user_id JOIN roles r ON r.id=ur.role_id
                    WHERE a.organization_id=o.id AND r.code IN ('FACULTY_COORDINATOR','INDUSTRY_SUPERVISOR','INDUSTRY_MENTOR')) AS staff_count
            """.formatted(STATUS);
    private static final String PEOPLE = """
            SELECT u.id, a.display_name AS name, u.email_normalized AS email, u.status,
                   u.email_verified_at IS NOT NULL AS email_verified, u.google_subject IS NOT NULL AS google_linked,
                   o.id AS organization_id, o.name AS organization, u.created_at,
                   a.verified_at IS NOT NULL AND o.verified_at IS NOT NULL AND o.suspended_at IS NULL AS institution_approved,
                   (SELECT GROUP_CONCAT(r.code ORDER BY r.code SEPARATOR ',') FROM user_roles ur JOIN roles r ON r.id=ur.role_id
                    WHERE ur.user_id=u.id) AS roles
            """;
    private static final String PEOPLE_FROM = """
            FROM users u LEFT JOIN account_registrations a ON a.user_id=u.id LEFT JOIN organizations o ON o.id=a.organization_id
            """;
    private static final String ROLE_TEST = """
            EXISTS (SELECT 1 FROM user_roles ur JOIN roles r ON r.id=ur.role_id WHERE ur.user_id=u.id AND r.code=%s)
            """;
    private final JdbcClient jdbc;

    public AdminRepository(JdbcClient jdbc) { this.jdbc = jdbc; }

    Page<Organization> organizations(OrganizationKind kind, OrganizationStatus status, String search, int page, int size) {
        String scope = """
                FROM organizations o WHERE (:kind IS NULL OR o.kind=:kind)
                  AND (:status IS NULL OR (%s)=:status)
                  AND (:search='' OR LOCATE(:search, LOWER(o.name))>0)
                """.formatted(STATUS);
        var count = organizationFilters("SELECT COUNT(*) " + scope, kind, status, search).query(Long.class).single();
        var rows = organizationFilters(ORGANIZATION + scope + " ORDER BY o.id DESC LIMIT :size OFFSET :offset", kind, status, search)
                .param("size", size).param("offset", (long) page * size).query(Organization.class).list();
        return new Page<>(rows, count, page, size);
    }

    private JdbcClient.StatementSpec organizationFilters(String sql, OrganizationKind kind, OrganizationStatus status, String search) {
        return jdbc.sql(sql).param("kind", kind == null ? null : kind.name())
                .param("status", status == null ? null : status.name()).param("search", search);
    }

    Optional<Organization> organization(long id) {
        return jdbc.sql(ORGANIZATION + " FROM organizations o WHERE o.id=?").param(id).query(Organization.class).optional();
    }

    List<Person> representatives(long id) {
        return jdbc.sql(PEOPLE + PEOPLE_FROM + """
                WHERE o.id=? AND EXISTS (SELECT 1 FROM user_roles ur JOIN roles r ON r.id=ur.role_id
                   WHERE ur.user_id=u.id AND ((o.kind='COLLEGE' AND r.code='COLLEGE_ADMIN')
                                          OR (o.kind='INDUSTRY' AND r.code='INDUSTRY_ADMIN')))
                ORDER BY u.id
                """).param(id).query(Person.class).list();
    }

    List<LegacyPending> legacyQueue() {
        return jdbc.sql("""
                SELECT o.id, o.name, o.kind, u.email_normalized AS email
                FROM organizations o JOIN account_registrations a ON a.organization_id=o.id
                JOIN users u ON u.id=a.user_id JOIN user_roles ur ON ur.user_id=u.id
                JOIN roles r ON r.id=ur.role_id
                WHERE o.verified_at IS NULL AND o.rejected_at IS NULL AND a.verified_at IS NULL
                  AND u.status='PENDING_VERIFICATION' AND u.email_verified_at IS NOT NULL
                  AND ((o.kind='COLLEGE' AND r.code='COLLEGE_ADMIN') OR (o.kind='INDUSTRY' AND r.code='INDUSTRY_ADMIN'))
                ORDER BY o.id LIMIT 100
                """).query(LegacyPending.class).list();
    }

    Page<Person> people(RoleCode role, AccountStatus status, String search, int page, int size) {
        String scope = PEOPLE_FROM + """
                WHERE (:status IS NULL OR u.status=:status)
                 AND (:search='' OR LOCATE(:search, LOWER(u.email_normalized))>0
                     OR LOCATE(:search, LOWER(a.display_name))>0 OR LOCATE(:search, LOWER(o.name))>0)
                 AND (:role IS NULL OR %s)
                """.formatted(ROLE_TEST.formatted(":role"));
        var count = peopleFilters("SELECT COUNT(*) " + scope, role, status, search).query(Long.class).single();
        var rows = peopleFilters(PEOPLE + scope + " ORDER BY u.id DESC LIMIT :size OFFSET :offset", role, status, search)
                .param("size", size).param("offset", (long) page * size).query(Person.class).list();
        return new Page<>(rows, count, page, size);
    }

    private JdbcClient.StatementSpec peopleFilters(String sql, RoleCode role, AccountStatus status, String search) {
        return jdbc.sql(sql).param("role", role == null ? null : role.name())
                .param("status", status == null ? null : status.name()).param("search", search);
    }

    Optional<Person> person(long id) {
        return jdbc.sql(PEOPLE + PEOPLE_FROM + " WHERE u.id=?").param(id).query(Person.class).optional();
    }

    List<Document> documents(long organization, int revision) {
        return jdbc.sql("""
                SELECT id, category, created_at, accepted, reviewed_at, review_reason, media_type, application_revision
                FROM organization_verification_documents WHERE organization_id=? AND application_revision=?
                ORDER BY category
                """).params(organization, revision).query(Document.class).list();
    }

    List<Document> previousDocuments(long organization, int revision) {
        return jdbc.sql("""
                SELECT id, category, created_at, accepted, reviewed_at, review_reason, media_type, application_revision
                FROM organization_verification_documents WHERE organization_id=? AND application_revision<?
                ORDER BY application_revision DESC, category
                """).params(organization, revision).query(Document.class).list();
    }

    Optional<Application> application(long user) {
        return jdbc.sql("""
                SELECT o.id AS organization_id, o.kind, o.name AS organization_name, a.display_name,
                       %s AS status, o.application_revision
                FROM account_registrations a JOIN organizations o ON o.id=a.organization_id JOIN users u ON u.id=a.user_id
                WHERE u.id=? AND u.status='PENDING_VERIFICATION' AND u.email_verified_at IS NOT NULL
                  AND a.verified_at IS NULL AND o.verified_at IS NULL AND o.suspended_at IS NULL
                  AND %s
                """.formatted(STATUS, ROLE_TEST.formatted(
                "CASE o.kind WHEN 'COLLEGE' THEN 'COLLEGE_ADMIN' ELSE 'INDUSTRY_ADMIN' END")))
                .param(user).query(Application.class).optional();
    }

    List<String> rejectionReasons(long organization) {
        return jdbc.sql("""
                SELECT reason FROM admin_audit_events
                WHERE target_type='ORGANIZATION' AND target_id=? AND action='ORGANIZATION_REJECT'
                ORDER BY id DESC
                """).param(organization).query(String.class).list();
    }

    void reviseApplication(long organization, long applicant, String organizationName, String displayName, int revision) {
        jdbc.sql("UPDATE organizations SET name=?, rejected_at=NULL, application_revision=? WHERE id=?")
                .params(organizationName, revision, organization).update();
        jdbc.sql("UPDATE account_registrations SET display_name=? WHERE user_id=? AND organization_id=?")
                .params(displayName, applicant, organization).update();
    }

    Page<Audit> audit(int page, int size) {
        var count = jdbc.sql("SELECT COUNT(*) FROM admin_audit_events").query(Long.class).single();
        var rows = jdbc.sql("SELECT * FROM admin_audit_events ORDER BY id DESC LIMIT ? OFFSET ?")
                .params(size, (long) page * size).query(Audit.class).list();
        return new Page<>(rows, count, page, size);
    }

    Overview overview() {
        var statistics = jdbc.sql("""
                SELECT
                (SELECT COUNT(*) FROM organizations WHERE kind='COLLEGE') AS colleges,
                (SELECT COUNT(*) FROM organizations WHERE kind='COLLEGE' AND verified_at IS NOT NULL) AS verified_colleges,
                (SELECT COUNT(*) FROM organizations WHERE kind='INDUSTRY') AS industries,
                (SELECT COUNT(*) FROM organizations WHERE kind='INDUSTRY' AND verified_at IS NOT NULL) AS verified_industries,
                (SELECT COUNT(*) FROM users u WHERE %s) AS students,
                (SELECT COUNT(*) FROM users u LEFT JOIN account_registrations a ON a.user_id=u.id
                 LEFT JOIN organizations o ON o.id=a.organization_id
                 WHERE u.status='ACTIVE' AND u.email_verified_at IS NOT NULL
                 AND ((a.user_id IS NULL AND %s)
                      OR (a.verified_at IS NOT NULL AND o.verified_at IS NOT NULL AND o.suspended_at IS NULL))) AS active_users,
                (SELECT COUNT(*) FROM organizations WHERE verified_at IS NULL AND rejected_at IS NULL) AS pending_organizations,
                (SELECT COUNT(*) FROM users WHERE status IN ('SUSPENDED','DISABLED')) AS restricted_users
                """.formatted(ROLE_TEST.formatted("'STUDENT'"), ROLE_TEST.formatted("'PLATFORM_ADMIN'")))
                .query(Statistics.class).single();
        var recent = jdbc.sql("""
                SELECT u.id, a.display_name AS name, o.kind AS type, u.created_at
                FROM account_registrations a JOIN users u ON u.id=a.user_id JOIN organizations o ON o.id=a.organization_id
                ORDER BY u.id DESC LIMIT 8
                """).query(Registration.class).list();
        return new Overview(statistics, recent, audit(0, 8).items());
    }

    void audit(long actor, String action, String type, long target, String outcome, String reason) {
        jdbc.sql("""
                INSERT INTO admin_audit_events (actor_id,action,target_type,target_id,outcome,reason) VALUES (?,?,?,?,?,?)
                """).params(actor, action, type, target, outcome, reason).update();
    }

    void attachEvidence(long organization, long actor, VerificationEvidence.Document document, int revision) {
        jdbc.sql("""
                INSERT INTO organization_verification_documents
                    (organization_id, uploaded_by, category, content, media_type, application_revision)
                VALUES (?, ?, ?, ?, ?, ?)
                """).params(organization, actor, document.category(), document.content(), document.mediaType(), revision).update();
    }

    void carryForwardEvidence(long organization, long document, int revision) {
        jdbc.sql("""
                INSERT INTO organization_verification_documents
                    (organization_id, uploaded_by, category, content, media_type, application_revision)
                SELECT organization_id, uploaded_by, category, content, media_type, ?
                FROM organization_verification_documents WHERE organization_id=? AND id=?
                """).params(revision, organization, document).update();
    }

    Optional<DocumentContent> documentContent(long organization, long document) {
        return jdbc.sql("SELECT content, media_type FROM organization_verification_documents WHERE organization_id=? AND id=?")
                .params(organization, document).query((row, index) -> new DocumentContent(row.getBytes(1), row.getString(2))).optional();
    }

    boolean reviewDocument(long organization, long document, long actor, boolean accepted, String reason, int revision) {
        return jdbc.sql("""
                UPDATE organization_verification_documents
                SET accepted=?, reviewed_at=UTC_TIMESTAMP(6), reviewed_by=?, review_reason=?
                WHERE organization_id=? AND id=? AND application_revision=?
                """).params(accepted, actor, reason, organization, document, revision).update() == 1;
    }

    boolean lockOrganization(long id) {
        return jdbc.sql("SELECT id FROM organizations WHERE id=? FOR UPDATE").param(id).query(Long.class).optional().isPresent();
    }

    void rejectOrganization(long id) {
        jdbc.sql("UPDATE organizations SET rejected_at=UTC_TIMESTAMP(6) WHERE id=?").param(id).update();
    }

    void suspendOrganization(long id) {
        jdbc.sql("UPDATE organizations SET suspended_at=UTC_TIMESTAMP(6) WHERE id=?").param(id).update();
        jdbc.sql("""
                UPDATE auth_sessions s JOIN account_registrations a ON a.user_id=s.user_id
                SET s.revoked_at=UTC_TIMESTAMP(6) WHERE a.organization_id=? AND s.revoked_at IS NULL
                """).param(id).update();
    }

    void reactivateOrganization(long id) {
        jdbc.sql("UPDATE organizations SET suspended_at=NULL WHERE id=?").param(id).update();
    }

    int approveOrganization(long actor, long id, OrganizationKind kind) {
        jdbc.sql("UPDATE organizations SET verified_at=UTC_TIMESTAMP(6), verified_by=? WHERE id=?")
                .params(actor, id).update();
        return jdbc.sql("""
                UPDATE account_registrations a JOIN users u ON u.id=a.user_id
                JOIN user_roles ur ON ur.user_id=u.id JOIN roles r ON r.id=ur.role_id
                SET a.verified_at=UTC_TIMESTAMP(6), a.verified_by=?, u.status='ACTIVE'
                WHERE a.organization_id=? AND a.verified_at IS NULL AND u.status='PENDING_VERIFICATION'
                  AND u.email_verified_at IS NOT NULL AND r.code=?
                """).params(actor, id, kind == OrganizationKind.COLLEGE ? "COLLEGE_ADMIN" : "INDUSTRY_ADMIN").update();
    }

    void lockAdminRole() {
        jdbc.sql("SELECT id FROM roles WHERE code='PLATFORM_ADMIN' FOR UPDATE").query(Long.class).single();
    }

    void lockAccount(long id) {
        jdbc.sql("SELECT id FROM users WHERE id=? FOR UPDATE").param(id).query(Long.class).single();
    }

    long countActiveAdmins() {
        return jdbc.sql("""
                SELECT COUNT(*) FROM users u JOIN user_roles ur ON ur.user_id=u.id
                JOIN roles r ON r.id=ur.role_id LEFT JOIN account_registrations a ON a.user_id=u.id
                WHERE u.status='ACTIVE' AND u.email_verified_at IS NOT NULL AND r.code='PLATFORM_ADMIN'
                AND a.user_id IS NULL
                """).query(Long.class).single();
    }

    void changeAccountStatus(long id, AccountStatus status) {
        jdbc.sql("UPDATE users SET status=? WHERE id=?").params(status.name(), id).update();
        if (status == AccountStatus.SUSPENDED) jdbc.sql("""
                UPDATE auth_sessions SET revoked_at=UTC_TIMESTAMP(6) WHERE user_id=? AND revoked_at IS NULL
                """).param(id).update();
    }

    List<Long> organizationAdminUsers(long organizationId, OrganizationKind kind) {
        String role = kind == OrganizationKind.COLLEGE ? "COLLEGE_ADMIN" : "INDUSTRY_ADMIN";
        return jdbc.sql("""
                SELECT a.user_id FROM account_registrations a
                JOIN users u ON u.id=a.user_id
                JOIN user_roles ur ON ur.user_id=a.user_id JOIN roles r ON r.id=ur.role_id
                WHERE a.organization_id=? AND r.code=? AND u.status NOT IN ('SUSPENDED', 'DISABLED')
                """).params(organizationId, role).query(Long.class).list();
    }
}
