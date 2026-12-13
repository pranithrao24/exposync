package com.exposync.student;

import com.exposync.student.StudentModels.StudentActivity;
import com.exposync.student.StudentModels.StudentOverview;
import com.exposync.student.StudentModels.StudentProfile;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

import static org.springframework.http.HttpStatus.FORBIDDEN;

@Service
@Profile("mysql & !provision-admin")
public class StudentService implements StudentOperations {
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
                null,
                null);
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
