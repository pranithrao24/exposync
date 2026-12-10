package com.exposync.verification;

import com.exposync.college.CollegeModels.Student;
import com.exposync.college.CollegeModels.StudentPage;
import com.exposync.college.CollegeOperations;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class VerificationControllerTests {
    private static final long REVIEWER_ID = 11;
    private static final long STUDENT_ID = 42;
    private final CollegeOperations college = mock(CollegeOperations.class);
    private final VerificationController controller = new VerificationController(college);

    @Test
    void studentQueueKeepsTheExistingResponseShapeAndUsesTheCollegeScopedPendingDirectory() {
        var student = new Student(STUDENT_ID, "Fixture Student", "student@example.test",
                null, null, null, true, "PENDING_VERIFICATION", "PENDING", "2026-01-01T00:00:00");
        when(college.students(REVIEWER_ID, "", "PENDING", null, 0, 100))
                .thenReturn(new StudentPage(List.of(student), 0, 100, 1));

        assertThat(controller.students(principal()))
                .containsExactly(new VerificationController.Pending(STUDENT_ID, "Fixture Student",
                        "STUDENT", "student@example.test"));
        verify(college).students(REVIEWER_ID, "", "PENDING", null, 0, 100);
    }

    @Test
    void approvalDelegatesTheExistingIdentityConfirmationContract() {
        var response = controller.approveStudent(STUDENT_ID,
                new VerificationController.Confirmation(true), principal());

        assertThat(response.getStatusCode().value()).isEqualTo(204);
        verify(college).approveStudent(REVIEWER_ID, STUDENT_ID, true);
    }

    @Test
    void rejectionRecordsTheSubmittedReason() {
        var response = controller.rejectStudent(STUDENT_ID,
                new VerificationController.Rejection("Affiliation could not be confirmed."), principal());

        assertThat(response.getStatusCode().value()).isEqualTo(204);
        verify(college).rejectStudent(REVIEWER_ID, STUDENT_ID, "Affiliation could not be confirmed.");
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
