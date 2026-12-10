package com.exposync.verification;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.*;
import static org.springframework.http.HttpStatus.NOT_FOUND;

class VerificationControllerTests {
    private static final long REVIEWER_ID = 11;
    private static final long COLLEGE_ID = 21;
    private static final long STUDENT_ID = 42;
    private final JdbcClient jdbc = mock(JdbcClient.class, RETURNS_DEEP_STUBS);
    private final VerificationController controller = new VerificationController(jdbc);

    @Test
    void studentQueueIsPendingEmailVerifiedAndScopedToReviewersCollege() {
        var college = mock(JdbcClient.StatementSpec.class, RETURNS_DEEP_STUBS);
        doReturn(college).when(jdbc).sql(startsWith("SELECT a.organization_id"));
        when(college.param(REVIEWER_ID).query(Long.class).optional()).thenReturn(Optional.of(COLLEGE_ID));

        var queue = mock(JdbcClient.StatementSpec.class, RETURNS_DEEP_STUBS);
        doReturn(queue).when(jdbc).sql(startsWith("SELECT a.user_id AS id"));
        var student = new VerificationController.Pending(STUDENT_ID, "Fixture Student", "STUDENT", "student@example.test");
        when(queue.param(COLLEGE_ID).query(VerificationController.Pending.class).list()).thenReturn(List.of(student));
        clearInvocations(jdbc, college, queue);

        assertThat(controller.students(principal())).containsExactly(student);

        var statements = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(jdbc, times(2)).sql(statements.capture());
        assertThat(statements.getAllValues()).anySatisfy(sql ->
                assertThat(sql).contains("a.organization_id = ?", "a.verified_at IS NULL",
                        "u.status = 'PENDING_VERIFICATION'", "u.email_verified_at IS NOT NULL",
                        "r.code = 'STUDENT'"));
        verify(queue).param(COLLEGE_ID);
    }

    @Test
    void studentApprovalRequiresTheReviewersCollegeAndVerifiedEmail() {
        var college = mock(JdbcClient.StatementSpec.class, RETURNS_DEEP_STUBS);
        doReturn(college).when(jdbc).sql(startsWith("SELECT a.organization_id"));
        when(college.param(REVIEWER_ID).query(Long.class).optional()).thenReturn(Optional.of(COLLEGE_ID));

        var approval = mock(JdbcClient.StatementSpec.class, RETURNS_DEEP_STUBS);
        doReturn(approval).when(jdbc).sql(startsWith("UPDATE account_registrations a JOIN users"));
        when(approval.params(REVIEWER_ID, STUDENT_ID, COLLEGE_ID).update()).thenReturn(1, 0);
        clearInvocations(jdbc, college, approval);
        var confirmation = new VerificationController.Confirmation(true);

        assertThat(controller.approveStudent(STUDENT_ID, confirmation, principal()).getStatusCode().value()).isEqualTo(204);
        var failure = catchThrowable(() -> controller.approveStudent(STUDENT_ID, confirmation, principal()));
        assertThat(failure).isInstanceOf(ResponseStatusException.class);
        assertThat(((ResponseStatusException) failure).getStatusCode()).isEqualTo(NOT_FOUND);

        var statement = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(jdbc, times(4)).sql(statement.capture());
        assertThat(statement.getAllValues()).anySatisfy(sql ->
                assertThat(sql).contains("a.organization_id = ?", "u.email_verified_at IS NOT NULL",
                        "u.status = 'PENDING_VERIFICATION'", "r.code = 'STUDENT'"));
        verify(approval, times(2)).params(REVIEWER_ID, STUDENT_ID, COLLEGE_ID);
    }

    private JwtAuthenticationToken principal() {
        Instant now = Instant.now();
        Jwt jwt = Jwt.withTokenValue("fixture")
                .header("alg", "none")
                .subject(Long.toString(REVIEWER_ID))
                .issuedAt(now)
                .expiresAt(now.plusSeconds(60))
                .build();
        return new JwtAuthenticationToken(jwt);
    }
}
