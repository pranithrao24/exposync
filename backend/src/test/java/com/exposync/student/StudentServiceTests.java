package com.exposync.student;

import com.exposync.student.StudentModels.StudentActivity;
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
    }

    @Test
    @SuppressWarnings("unchecked")
    void returnsRealProfileAndAvailableExposureSummaryWithoutFabricatingCounts() throws Exception {
        JdbcClient jdbc = mock(JdbcClient.class);
        JdbcClient.StatementSpec studentSpec = mock(JdbcClient.StatementSpec.class);
        JdbcClient.StatementSpec activitySpec = mock(JdbcClient.StatementSpec.class);
        JdbcClient.StatementSpec projectCountSpec = mock(JdbcClient.StatementSpec.class);
        JdbcClient.MappedQuerySpec<StudentActivity> activityQuery = mock(JdbcClient.MappedQuerySpec.class);
        JdbcClient.MappedQuerySpec<Long> projectCountQuery = mock(JdbcClient.MappedQuerySpec.class);

        when(jdbc.sql(anyString())).thenAnswer(invocation -> {
            String sql = invocation.getArgument(0);
            if (sql.contains("FROM users u")) return studentSpec;
            if (sql.contains("FROM project_participants")) return projectCountSpec;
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
        verify(jdbc, times(4)).sql(sqlCaptor.capture());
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
}
