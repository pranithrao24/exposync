package com.exposync.student;

import com.exposync.student.StudentModels.EmergencyContact;
import com.exposync.student.StudentModels.SafetyConsent;
import com.exposync.student.StudentModels.StudentActivity;
import com.exposync.student.StudentModels.SubmitSafetyConsentRequest;
import com.exposync.student.StudentModels.UpdateEmergencyContactRequest;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.server.ResponseStatusException;

import java.sql.ResultSet;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class StudentServiceTests {
    @Test
    @SuppressWarnings("unchecked")
    void throwsForbiddenWhenStudentIsMissingOrNotApproved() {
        JdbcClient jdbc = mock(JdbcClient.class);
        JdbcClient.StatementSpec spec = mock(JdbcClient.StatementSpec.class);
        JdbcClient.MappedQuerySpec<Object> querySpec = mock(JdbcClient.MappedQuerySpec.class);

        when(jdbc.sql(anyString())).thenReturn(spec);
        when(spec.param(any())).thenReturn(spec);
        when(spec.query(any(RowMapper.class))).thenReturn(querySpec);
        when(querySpec.optional()).thenReturn(Optional.empty());

        var service = new StudentService(jdbc);

        assertThatThrownBy(() -> service.overview(42L))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(error -> assertThat(((ResponseStatusException) error).getStatusCode())
                        .isEqualTo(HttpStatus.FORBIDDEN));

        assertThatThrownBy(() -> service.profile(42L))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(error -> assertThat(((ResponseStatusException) error).getStatusCode())
                        .isEqualTo(HttpStatus.FORBIDDEN));

        assertThatThrownBy(() -> service.updateEmergencyContact(
                42L, new UpdateEmergencyContactRequest("Kiran Rao", "Parent", "+91 98765 43210")))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(error -> assertThat(((ResponseStatusException) error).getStatusCode())
                        .isEqualTo(HttpStatus.FORBIDDEN));

        assertThatThrownBy(() -> service.submitSafetyConsent(
                42L, new SubmitSafetyConsentRequest("2026-v1", true)))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(error -> assertThat(((ResponseStatusException) error).getStatusCode())
                        .isEqualTo(HttpStatus.FORBIDDEN));
    }

    @Test
    @SuppressWarnings("unchecked")
    void returnsRealProfileAndAvailableExposureSummaryWithoutFabricatingCounts() throws Exception {
        JdbcClient jdbc = mock(JdbcClient.class);
        JdbcClient.StatementSpec studentSpec = mock(JdbcClient.StatementSpec.class);
        JdbcClient.StatementSpec activitySpec = mock(JdbcClient.StatementSpec.class);
        JdbcClient.StatementSpec projectCountSpec = mock(JdbcClient.StatementSpec.class);
        JdbcClient.StatementSpec contactSpec = mock(JdbcClient.StatementSpec.class);
        JdbcClient.StatementSpec consentSpec = mock(JdbcClient.StatementSpec.class);
        JdbcClient.MappedQuerySpec<StudentActivity> activityQuery = mock(JdbcClient.MappedQuerySpec.class);
        JdbcClient.MappedQuerySpec<Long> projectCountQuery = mock(JdbcClient.MappedQuerySpec.class);
        JdbcClient.MappedQuerySpec<EmergencyContact> contactQuery = mock(JdbcClient.MappedQuerySpec.class);
        JdbcClient.MappedQuerySpec<SafetyConsent> consentQuery = mock(JdbcClient.MappedQuerySpec.class);

        when(jdbc.sql(anyString())).thenAnswer(invocation -> {
            String sql = invocation.getArgument(0);
            if (sql.contains("FROM users u")) return studentSpec;
            if (sql.contains("FROM project_participants")) return projectCountSpec;
            if (sql.contains("FROM student_emergency_contacts")) return contactSpec;
            if (sql.contains("FROM student_safety_consents")) return consentSpec;
            return activitySpec;
        });

        ResultSet row = mock(ResultSet.class);
        when(row.getLong("student_id")).thenReturn(10L);
        when(row.getString("full_name")).thenReturn("Asha Rao");
        when(row.getString("email")).thenReturn("asha@college.edu");
        when(row.getLong("college_id")).thenReturn(4L);
        when(row.getString("college_name")).thenReturn("Telangana Institute of Technology");
        when(row.getObject("department_id", Long.class)).thenReturn(12L);
        when(row.getString("department_name")).thenReturn("Computer Science");
        when(row.getString("roll_number")).thenReturn("23CS101");
        when(row.getString("account_status")).thenReturn("ACTIVE");
        when(row.getString("verification_status")).thenReturn("APPROVED");
        when(row.getBoolean("email_verified")).thenReturn(true);
        when(row.getString("registered_at")).thenReturn("2026-12-09 08:30:00");

        when(studentSpec.param(10L)).thenReturn(studentSpec);
        when(studentSpec.query(any(RowMapper.class))).thenAnswer(invocation -> {
            RowMapper<Object> mapper = invocation.getArgument(0);
            Object mapped = mapper.mapRow(row, 0);
            JdbcClient.MappedQuerySpec<Object> resultSpec = mock(JdbcClient.MappedQuerySpec.class);
            when(resultSpec.optional()).thenReturn(Optional.ofNullable(mapped));
            return resultSpec;
        });

        var activity = new StudentActivity(7L, "STUDENT_VERIFICATION_APPROVED", "VERIFICATION",
                null, "2026-12-10 11:00:00");
        when(activitySpec.params(4L, 10L)).thenReturn(activitySpec);
        when(activitySpec.query(StudentActivity.class)).thenReturn(activityQuery);
        when(activityQuery.list()).thenReturn(List.of(activity));

        when(projectCountSpec.param(10L)).thenReturn(projectCountSpec);
        when(projectCountSpec.query(Long.class)).thenReturn(projectCountQuery);
        when(projectCountQuery.single()).thenReturn(2L);

        when(contactSpec.param(10L)).thenReturn(contactSpec);
        when(contactSpec.query(EmergencyContact.class)).thenReturn(contactQuery);
        when(contactQuery.optional()).thenReturn(Optional.empty());

        when(consentSpec.param(10L)).thenReturn(consentSpec);
        when(consentSpec.query(SafetyConsent.class)).thenReturn(consentQuery);
        when(consentQuery.optional()).thenReturn(Optional.empty());

        var service = new StudentService(jdbc);

        var overview = service.overview(10L);
        assertThat(overview.studentId()).isEqualTo(10L);
        assertThat(overview.fullName()).isEqualTo("Asha Rao");
        assertThat(overview.collegeName()).isEqualTo("Telangana Institute of Technology");
        assertThat(overview.departmentName()).isEqualTo("Computer Science");
        assertThat(overview.rollNumber()).isEqualTo("23CS101");
        assertThat(overview.accountStatus()).isEqualTo("ACTIVE");
        assertThat(overview.verificationStatus()).isEqualTo("APPROVED");
        assertThat(overview.totalBookings()).isNull();
        assertThat(overview.completedExposures()).isNull();
        assertThat(overview.certificatesEarned()).isNull();
        assertThat(overview.activeProjects()).isEqualTo(2L);
        assertThat(overview.upcomingSessions()).isEmpty();
        assertThat(overview.recentActivity()).containsExactly(activity);

        var profile = service.profile(10L);
        assertThat(profile.studentId()).isEqualTo(10L);
        assertThat(profile.fullName()).isEqualTo("Asha Rao");
        assertThat(profile.email()).isEqualTo("asha@college.edu");
        assertThat(profile.collegeId()).isEqualTo(4L);
        assertThat(profile.collegeName()).isEqualTo("Telangana Institute of Technology");
        assertThat(profile.departmentId()).isEqualTo(12L);
        assertThat(profile.departmentName()).isEqualTo("Computer Science");
        assertThat(profile.rollNumber()).isEqualTo("23CS101");
        assertThat(profile.accountStatus()).isEqualTo("ACTIVE");
        assertThat(profile.verificationStatus()).isEqualTo("APPROVED");
        assertThat(profile.emailVerified()).isTrue();
        assertThat(profile.registeredAt()).isEqualTo("2026-12-09 08:30:00");
        assertThat(profile.emergencyContact()).isNull();
        assertThat(profile.safetyConsent()).isNull();

        ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        verify(jdbc, times(6)).sql(sqlCaptor.capture());
        String studentQuery = sqlCaptor.getAllValues().get(0);
        assertThat(studentQuery)
                .contains("r.code = 'STUDENT'")
                .contains("a.verified_at IS NOT NULL")
                .contains("o.kind = 'COLLEGE'")
                .contains("o.verified_at IS NOT NULL")
                .contains("o.suspended_at IS NULL")
                .contains("u.status = 'ACTIVE'")
                .contains("u.email_verified_at IS NOT NULL");
    }

    @Test
    @SuppressWarnings("unchecked")
    void returnsPersistedEmergencyContactAndSafetyConsentInProfile() throws Exception {
        JdbcClient jdbc = mock(JdbcClient.class);
        JdbcClient.StatementSpec studentSpec = mockApprovedStudentLookup(jdbc, 10L, 4L);
        JdbcClient.StatementSpec contactSpec = mock(JdbcClient.StatementSpec.class);
        JdbcClient.StatementSpec consentSpec = mock(JdbcClient.StatementSpec.class);
        JdbcClient.MappedQuerySpec<EmergencyContact> contactQuery = mock(JdbcClient.MappedQuerySpec.class);
        JdbcClient.MappedQuerySpec<SafetyConsent> consentQuery = mock(JdbcClient.MappedQuerySpec.class);

        when(jdbc.sql(anyString())).thenAnswer(invocation -> {
            String sql = invocation.getArgument(0);
            if (sql.contains("FROM users u")) return studentSpec;
            if (sql.contains("FROM student_emergency_contacts")) return contactSpec;
            if (sql.contains("FROM student_safety_consents")) return consentSpec;
            throw new AssertionError("Unexpected SQL: " + sql);
        });

        EmergencyContact expectedContact = new EmergencyContact(5L, "Kiran Rao", "Parent", "+91 98765 43210");
        SafetyConsent expectedConsent = new SafetyConsent("2026-v1", true, "2026-12-13 09:00:00.000000");

        when(contactSpec.param(10L)).thenReturn(contactSpec);
        when(contactSpec.query(EmergencyContact.class)).thenReturn(contactQuery);
        when(contactQuery.optional()).thenReturn(Optional.of(expectedContact));

        when(consentSpec.param(10L)).thenReturn(consentSpec);
        when(consentSpec.query(SafetyConsent.class)).thenReturn(consentQuery);
        when(consentQuery.optional()).thenReturn(Optional.of(expectedConsent));

        var profile = new StudentService(jdbc).profile(10L);
        assertThat(profile.emergencyContact()).isEqualTo(expectedContact);
        assertThat(profile.safetyConsent()).isEqualTo(expectedConsent);
    }

    @Test
    @SuppressWarnings("unchecked")
    void updatesEmergencyContactNormalizingWhitespaceAndAuditingWithoutPii() throws Exception {
        JdbcClient jdbc = mock(JdbcClient.class);
        JdbcClient.StatementSpec studentSpec = mockApprovedStudentLookup(jdbc, 10L, 4L);
        JdbcClient.StatementSpec upsertSpec = mock(JdbcClient.StatementSpec.class);
        JdbcClient.StatementSpec selectSpec = mock(JdbcClient.StatementSpec.class);
        JdbcClient.StatementSpec auditSpec = mock(JdbcClient.StatementSpec.class);
        JdbcClient.MappedQuerySpec<EmergencyContact> contactQuery = mock(JdbcClient.MappedQuerySpec.class);

        when(jdbc.sql(anyString())).thenAnswer(invocation -> {
            String sql = invocation.getArgument(0);
            if (sql.contains("FROM users u")) return studentSpec;
            if (sql.contains("INSERT INTO student_emergency_contacts")) return upsertSpec;
            if (sql.contains("FROM student_emergency_contacts")) return selectSpec;
            if (sql.contains("INSERT INTO college_audit_events")) return auditSpec;
            throw new AssertionError("Unexpected SQL: " + sql);
        });

        when(upsertSpec.params(any(Object[].class))).thenReturn(upsertSpec);
        when(upsertSpec.update()).thenReturn(1);

        EmergencyContact saved = new EmergencyContact(12L, "Kiran Rao", "Guardian", "+91 98765 43210");
        when(selectSpec.param(10L)).thenReturn(selectSpec);
        when(selectSpec.query(EmergencyContact.class)).thenReturn(contactQuery);
        when(contactQuery.optional()).thenReturn(Optional.of(saved));

        when(auditSpec.params(any(Object[].class))).thenReturn(auditSpec);
        when(auditSpec.update()).thenReturn(1);

        var result = new StudentService(jdbc).updateEmergencyContact(
                10L, new UpdateEmergencyContactRequest("  Kiran   Rao ", "  Guardian  ", " +91  98765   43210 "));

        assertThat(result).isEqualTo(saved);
        verify(upsertSpec).params(
                10L, 4L, "Kiran Rao", "Guardian", "+91 98765 43210",
                4L, "Kiran Rao", "Guardian", "+91 98765 43210");
        verify(auditSpec).params(
                4L, 10L, "STUDENT_EMERGENCY_CONTACT_UPDATED", 10L, "Student emergency contact details updated.");
    }

    @Test
    @SuppressWarnings("unchecked")
    void rejectsInvalidEmergencyContactInputs() throws Exception {
        JdbcClient jdbc = mock(JdbcClient.class);
        JdbcClient.StatementSpec studentSpec = mockApprovedStudentLookup(jdbc, 10L, 4L);
        when(jdbc.sql(anyString())).thenReturn(studentSpec);

        var service = new StudentService(jdbc);

        assertThatThrownBy(() -> service.updateEmergencyContact(
                10L, new UpdateEmergencyContactRequest("A", "Parent", "+91 98765 43210")))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(e -> assertThat(((ResponseStatusException) e).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));

        assertThatThrownBy(() -> service.updateEmergencyContact(
                10L, new UpdateEmergencyContactRequest("Kiran\nRao", "Parent", "+91 98765 43210")))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(e -> assertThat(((ResponseStatusException) e).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));

        assertThatThrownBy(() -> service.updateEmergencyContact(
                10L, new UpdateEmergencyContactRequest("Kiran Rao", "Parent", "123456")))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(e -> assertThat(((ResponseStatusException) e).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));

        assertThatThrownBy(() -> service.updateEmergencyContact(
                10L, new UpdateEmergencyContactRequest("Kiran Rao", "Parent", "not-a-phone")))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(e -> assertThat(((ResponseStatusException) e).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));

        assertThatThrownBy(() -> service.updateEmergencyContact(
                10L, new UpdateEmergencyContactRequest("Kiran Rao", "Parent", "+1234567890123456")))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(e -> assertThat(((ResponseStatusException) e).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    @SuppressWarnings("unchecked")
    void acceptsAndWithdrawsSafetyConsentWithServerTimestampsAndAuditHistory() throws Exception {
        JdbcClient jdbc = mock(JdbcClient.class);
        JdbcClient.StatementSpec studentSpec = mockApprovedStudentLookup(jdbc, 10L, 4L);
        JdbcClient.StatementSpec upsertSpec = mock(JdbcClient.StatementSpec.class);
        JdbcClient.StatementSpec selectSpec = mock(JdbcClient.StatementSpec.class);
        JdbcClient.StatementSpec eventSpec = mock(JdbcClient.StatementSpec.class);
        JdbcClient.StatementSpec auditSpec = mock(JdbcClient.StatementSpec.class);
        JdbcClient.MappedQuerySpec<Object> consentQuery = mock(JdbcClient.MappedQuerySpec.class);

        when(jdbc.sql(anyString())).thenAnswer(invocation -> {
            String sql = invocation.getArgument(0);
            if (sql.contains("FROM users u")) return studentSpec;
            if (sql.contains("INSERT INTO student_safety_consents")) return upsertSpec;
            if (sql.contains("FROM student_safety_consents")) return selectSpec;
            if (sql.contains("INSERT INTO student_safety_consent_events")) return eventSpec;
            if (sql.contains("INSERT INTO college_audit_events")) return auditSpec;
            throw new AssertionError("Unexpected SQL: " + sql);
        });

        when(upsertSpec.params(any(Object[].class))).thenReturn(upsertSpec);
        when(upsertSpec.update()).thenReturn(1);
        when(selectSpec.params(any(Object[].class))).thenReturn(selectSpec);
        when(selectSpec.query(any(Class.class))).thenReturn((JdbcClient.MappedQuerySpec) consentQuery);
        when(eventSpec.params(any(Object[].class))).thenReturn(eventSpec);
        when(eventSpec.update()).thenReturn(1);
        when(auditSpec.params(any(Object[].class))).thenReturn(auditSpec);
        when(auditSpec.update()).thenReturn(1);

        var rowClass = StudentService.class.getDeclaredClasses()[0];
        // Stub ConsentRow dynamically via reflection? Simpler: check ConsentRow exact order and instantiate via reflection.
        var ctor = java.util.Arrays.stream(StudentService.class.getDeclaredClasses())
                .filter(c -> c.getSimpleName().equals("ConsentRow"))
                .findFirst()
                .orElseThrow()
                .getDeclaredConstructors()[0];
        ctor.setAccessible(true);
        Object acceptedRow = ctor.newInstance(3L, "2026-v1", true, "2026-12-13 09:10:00.000000");
        Object withdrawnRow = ctor.newInstance(3L, "2026-v1", false, null);

        when(consentQuery.optional()).thenReturn(Optional.of(acceptedRow), Optional.of(withdrawnRow));

        var service = new StudentService(jdbc);

        SafetyConsent accepted = service.submitSafetyConsent(10L, new SubmitSafetyConsentRequest(" 2026-v1 ", true));
        assertThat(accepted).isEqualTo(new SafetyConsent("2026-v1", true, "2026-12-13 09:10:00.000000"));
        verify(auditSpec).params(4L, 10L, "STUDENT_SAFETY_CONSENT_ACCEPTED", 10L,
                "Student safety consent accepted for policy version 2026-v1.");

        SafetyConsent withdrawn = service.submitSafetyConsent(10L, new SubmitSafetyConsentRequest("2026-v1", false));
        assertThat(withdrawn).isEqualTo(new SafetyConsent("2026-v1", false, null));
        verify(auditSpec).params(4L, 10L, "STUDENT_SAFETY_CONSENT_WITHDRAWN", 10L,
                "Student safety consent withdrawn for policy version 2026-v1.");
        verify(eventSpec).params(3L, 10L, 4L, "2026-v1", true);
        verify(eventSpec).params(3L, 10L, 4L, "2026-v1", false);
    }

    @Test
    @SuppressWarnings("unchecked")
    void auditsRepeatedConsentSubmissionsAndMultiplePolicyVersions() throws Exception {
        JdbcClient jdbc = mock(JdbcClient.class);
        JdbcClient.StatementSpec studentSpec = mockApprovedStudentLookup(jdbc, 10L, 4L);
        JdbcClient.StatementSpec upsertSpec = mock(JdbcClient.StatementSpec.class);
        JdbcClient.StatementSpec selectSpec = mock(JdbcClient.StatementSpec.class);
        JdbcClient.StatementSpec eventSpec = mock(JdbcClient.StatementSpec.class);
        JdbcClient.StatementSpec auditSpec = mock(JdbcClient.StatementSpec.class);
        JdbcClient.MappedQuerySpec<Object> consentQuery = mock(JdbcClient.MappedQuerySpec.class);

        when(jdbc.sql(anyString())).thenAnswer(invocation -> {
            String sql = invocation.getArgument(0);
            if (sql.contains("FROM users u")) return studentSpec;
            if (sql.contains("INSERT INTO student_safety_consents")) return upsertSpec;
            if (sql.contains("FROM student_safety_consents")) return selectSpec;
            if (sql.contains("INSERT INTO student_safety_consent_events")) return eventSpec;
            if (sql.contains("INSERT INTO college_audit_events")) return auditSpec;
            throw new AssertionError("Unexpected SQL: " + sql);
        });

        when(upsertSpec.params(any(Object[].class))).thenReturn(upsertSpec);
        when(upsertSpec.update()).thenReturn(1);
        when(selectSpec.params(any(Object[].class))).thenReturn(selectSpec);
        when(selectSpec.query(any(Class.class))).thenReturn((JdbcClient.MappedQuerySpec) consentQuery);
        when(eventSpec.params(any(Object[].class))).thenReturn(eventSpec);
        when(eventSpec.update()).thenReturn(1);
        when(auditSpec.params(any(Object[].class))).thenReturn(auditSpec);
        when(auditSpec.update()).thenReturn(1);

        var ctor = java.util.Arrays.stream(StudentService.class.getDeclaredClasses())
                .filter(c -> c.getSimpleName().equals("ConsentRow"))
                .findFirst()
                .orElseThrow()
                .getDeclaredConstructors()[0];
        ctor.setAccessible(true);
        Object v1First = ctor.newInstance(3L, "2026-v1", true, "2026-12-13 09:00:00.000000");
        Object v1Repeat = ctor.newInstance(3L, "2026-v1", true, "2026-12-13 09:05:00.000000");
        Object v2First = ctor.newInstance(4L, "2026-v2", true, "2026-12-13 09:10:00.000000");
        when(consentQuery.optional()).thenReturn(Optional.of(v1First), Optional.of(v1Repeat), Optional.of(v2First));

        var service = new StudentService(jdbc);
        service.submitSafetyConsent(10L, new SubmitSafetyConsentRequest("2026-v1", true));
        service.submitSafetyConsent(10L, new SubmitSafetyConsentRequest("2026-v1", true));
        SafetyConsent v2 = service.submitSafetyConsent(10L, new SubmitSafetyConsentRequest("2026-v2", true));

        assertThat(v2.policyVersion()).isEqualTo("2026-v2");
        verify(eventSpec, times(2)).params(3L, 10L, 4L, "2026-v1", true);
        verify(eventSpec, times(1)).params(4L, 10L, 4L, "2026-v2", true);
        verify(auditSpec, times(3)).update();
    }

    @Test
    @SuppressWarnings("unchecked")
    void rejectsInvalidSafetyConsentInputs() throws Exception {
        JdbcClient jdbc = mock(JdbcClient.class);
        JdbcClient.StatementSpec studentSpec = mockApprovedStudentLookup(jdbc, 10L, 4L);
        when(jdbc.sql(anyString())).thenReturn(studentSpec);

        var service = new StudentService(jdbc);

        assertThatThrownBy(() -> service.submitSafetyConsent(10L, new SubmitSafetyConsentRequest("2026-v1", null)))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(e -> assertThat(((ResponseStatusException) e).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));

        assertThatThrownBy(() -> service.submitSafetyConsent(10L, new SubmitSafetyConsentRequest("   ", true)))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(e -> assertThat(((ResponseStatusException) e).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));

        assertThatThrownBy(() -> service.submitSafetyConsent(10L, new SubmitSafetyConsentRequest("2026;DROP", true)))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(e -> assertThat(((ResponseStatusException) e).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @SuppressWarnings("unchecked")
    private static JdbcClient.StatementSpec mockApprovedStudentLookup(
            JdbcClient jdbc, long studentId, long collegeId) throws Exception {
        JdbcClient.StatementSpec studentSpec = mock(JdbcClient.StatementSpec.class);
        ResultSet row = mock(ResultSet.class);
        when(row.getLong("student_id")).thenReturn(studentId);
        when(row.getString("full_name")).thenReturn("Asha Rao");
        when(row.getString("email")).thenReturn("asha@college.edu");
        when(row.getLong("college_id")).thenReturn(collegeId);
        when(row.getString("college_name")).thenReturn("Telangana Institute of Technology");
        when(row.getObject("department_id", Long.class)).thenReturn(12L);
        when(row.getString("department_name")).thenReturn("Computer Science");
        when(row.getString("roll_number")).thenReturn("23CS101");
        when(row.getString("account_status")).thenReturn("ACTIVE");
        when(row.getString("verification_status")).thenReturn("APPROVED");
        when(row.getBoolean("email_verified")).thenReturn(true);
        when(row.getString("registered_at")).thenReturn("2026-12-09 08:30:00");

        when(studentSpec.param(studentId)).thenReturn(studentSpec);
        when(studentSpec.query(any(RowMapper.class))).thenAnswer(invocation -> {
            RowMapper<Object> mapper = invocation.getArgument(0);
            Object mapped = mapper.mapRow(row, 0);
            JdbcClient.MappedQuerySpec<Object> resultSpec = mock(JdbcClient.MappedQuerySpec.class);
            when(resultSpec.optional()).thenReturn(Optional.ofNullable(mapped));
            return resultSpec;
        });
        return studentSpec;
    }
}
